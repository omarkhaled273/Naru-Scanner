package com.naru.scanner.ui

import android.net.Uri
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.naru.scanner.data.Library
import com.naru.scanner.data.PublicFolder
import com.naru.scanner.i18n.I18n
import com.naru.scanner.scan.CameraScreen
import com.naru.scanner.scan.CropScreen
import com.naru.scanner.scan.ReviewScreen
import com.naru.scanner.ui.editor.EditorScreen
import com.naru.scanner.pro.Pro
import com.naru.scanner.ui.pro.ProScreen
import com.naru.scanner.ui.home.HomeScreen
import com.naru.scanner.ui.organize.OrganizeScreen
import com.naru.scanner.ui.tool.ToolScreen
import com.naru.scanner.ui.viewer.ViewerScreen
import com.naru.scanner.util.toast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

object Routes {
    const val HOME = "home"
    const val CAMERA = "camera"
    const val PRO = "pro"
    const val PRIVACY = "privacy"
    const val VIEWER_PATTERN = "viewer?path={path}"
    private fun enc(f: File) = Uri.encode(f.absolutePath)
    fun viewer(f: File) = "viewer?path=${enc(f)}"
    fun organize(f: File) = "organize?path=${enc(f)}"
    fun edit(f: File) = "edit?path=${enc(f)}"
    fun tool(t: Tool, f: File? = null) = if (f == null) "tool/${t.id}" else "tool/${t.id}?path=${enc(f)}"
}

/** بيفتح الأداة المناسبة لملف معيّن. */
fun NavHostController.openTool(t: Tool, f: File?) {
    if (t.pro && !Pro.active) { navigate(Routes.PRO); return }
    when {
        t == Tool.SCAN -> navigate(Routes.CAMERA)
        t == Tool.ORGANIZE && f != null -> navigate(Routes.organize(f))
        t == Tool.EDIT && f != null -> navigate(Routes.edit(f))
        else -> navigate(Routes.tool(t, f))
    }
}

/** بعد ما الأداة تخلص: يفتح الملف الناتج ويشيل شاشة الأداة من الرجوع. */
fun NavHostController.openResult(f: File) {
    val current = currentBackStackEntry?.destination?.route
    navigate(Routes.viewer(f)) {
        if (current != null) popUpTo(current) { inclusive = true }
    }
}

@Composable
fun NaruNavHost(incomingPdf: Uri?, onIncomingHandled: () -> Unit) {
    val nav = rememberNavController()
    val ctx = LocalContext.current

    LaunchedEffect(incomingPdf) {
        val uri = incomingPdf ?: return@LaunchedEffect
        // بنعرضه من نسخة مؤقتة: مفيش نسخة بتتحفظ إلا لو عدّلت وحفظت
        val f = withContext(Dispatchers.IO) { runCatching { Library.openExternal(ctx, uri) }.getOrNull() }
        onIncomingHandled()
        if (f != null) {
            nav.navigate(Routes.viewer(f))
        } else {
            ctx.toast(I18n.s.cantOpen)
        }
    }

    val pathArg = listOf(navArgument("path") {
        type = NavType.StringType
        nullable = true
        defaultValue = null
    })

    NavHost(
        navController = nav,
        startDestination = Routes.HOME,
        enterTransition = { fadeIn(tween(220)) + scaleIn(tween(260), initialScale = 0.96f) },
        exitTransition = { fadeOut(tween(160)) },
        popEnterTransition = { fadeIn(tween(220)) },
        popExitTransition = { fadeOut(tween(160)) + scaleOut(tween(200), targetScale = 0.96f) },
    ) {
        composable(Routes.HOME) { HomeScreen(nav) }
        composable(Routes.CAMERA) { CameraScreen(nav) }
        composable(Routes.PRO) { ProScreen(nav) }
        composable(Routes.PRIVACY) { com.naru.scanner.ui.legal.PrivacyScreen(nav) }
        composable("review") { ReviewScreen(nav) }
        composable("crop/{id}", arguments = listOf(navArgument("id") { type = NavType.LongType })) { e ->
            CropScreen(nav, e.arguments?.getLong("id") ?: -1L)
        }
        composable(Routes.VIEWER_PATTERN, arguments = pathArg) { e ->
            val path = e.arguments?.getString("path")
            if (path != null) ViewerScreen(nav, File(path))
        }
        composable("organize?path={path}", arguments = pathArg) { e ->
            val path = e.arguments?.getString("path")
            if (path != null) OrganizeScreen(nav, File(path))
        }
        composable("edit?path={path}", arguments = pathArg) { e ->
            val path = e.arguments?.getString("path")
            if (path != null) EditorScreen(nav, File(path))
        }
        composable(
            "tool/{tool}?path={path}",
            arguments = listOf(navArgument("tool") { type = NavType.StringType }) + pathArg,
        ) { e ->
            val tool = Tool.byId(e.arguments?.getString("tool"))
            val path = e.arguments?.getString("path")
            if (tool != null) ToolScreen(nav, tool, path?.let { File(it) })
        }
    }
}

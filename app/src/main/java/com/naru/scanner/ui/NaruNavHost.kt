package com.naru.scanner.ui

import android.net.Uri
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
import com.naru.scanner.ui.annotate.AnnotateScreen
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
    private fun enc(f: File) = Uri.encode(f.absolutePath)
    fun viewer(f: File) = "viewer?path=${enc(f)}"
    fun organize(f: File) = "organize?path=${enc(f)}"
    fun edit(f: File) = "edit?path=${enc(f)}"
    fun tool(t: Tool, f: File? = null) = if (f == null) "tool/${t.id}" else "tool/${t.id}?path=${enc(f)}"
}

/** بيفتح الأداة المناسبة لملف معيّن. */
fun NavHostController.openTool(t: Tool, f: File?) {
    when {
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
        val f = withContext(Dispatchers.IO) { runCatching { Library.importUri(ctx, uri) }.getOrNull() }
        onIncomingHandled()
        if (f != null) nav.navigate(Routes.viewer(f)) else ctx.toast("مقدرتش أفتح الملف")
    }

    val pathArg = listOf(navArgument("path") {
        type = NavType.StringType
        nullable = true
        defaultValue = null
    })

    NavHost(navController = nav, startDestination = Routes.HOME) {
        composable(Routes.HOME) {
            HomeScreen(nav)
        }
        composable("viewer?path={path}", arguments = pathArg) { e ->
            val path = e.arguments?.getString("path")
            if (path == null) nav.popBackStack() else ViewerScreen(nav, File(path))
        }
        composable("organize?path={path}", arguments = pathArg) { e ->
            val path = e.arguments?.getString("path")
            if (path == null) nav.popBackStack() else OrganizeScreen(nav, File(path))
        }
        composable("edit?path={path}", arguments = pathArg) { e ->
            val path = e.arguments?.getString("path")
            if (path == null) nav.popBackStack() else AnnotateScreen(nav, File(path))
        }
        composable(
            "tool/{tool}?path={path}",
            arguments = listOf(navArgument("tool") { type = NavType.StringType }) + pathArg,
        ) { e ->
            val tool = Tool.byId(e.arguments?.getString("tool"))
            val path = e.arguments?.getString("path")
            if (tool == null) nav.popBackStack() else ToolScreen(nav, tool, path?.let { File(it) })
        }
    }
}

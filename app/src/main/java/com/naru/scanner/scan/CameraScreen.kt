package com.naru.scanner.scan

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.PointF
import android.util.Size
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.FlashOff
import androidx.compose.material.icons.outlined.FlashOn
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.TouchApp
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.navigation.NavHostController
import com.naru.scanner.i18n.LocalStr
import com.naru.scanner.pdf.IdKind
import com.naru.scanner.settings.Prefs
import com.naru.scanner.ui.common.LeaveDialog
import com.naru.scanner.util.prettyStamp
import com.naru.scanner.util.toast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.Executors

private fun rotateQuad(q: Quad, deg: Int): Quad {
    fun r(p: PointF): PointF = when (deg) {
        90 -> PointF(1f - p.y, p.x)
        180 -> PointF(1f - p.x, 1f - p.y)
        270 -> PointF(p.y, 1f - p.x)
        else -> PointF(p.x, p.y)
    }
    return Quad.ordered(q.points.map { r(it) })
}

/** البعد البؤري للعدسة ÷ قطر الحساس (عشان نحسب نسبة الورقة الحقيقية). */
@androidx.annotation.OptIn(markerClass = [androidx.camera.camera2.interop.ExperimentalCamera2Interop::class])
private fun lensFocal(cam: Camera): Float = runCatching {
    val info = androidx.camera.camera2.interop.Camera2CameraInfo.from(cam.cameraInfo)
    val fl = info.getCameraCharacteristic(android.hardware.camera2.CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.firstOrNull() ?: 0f
    val size = info.getCameraCharacteristic(android.hardware.camera2.CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE)
    if (fl <= 0f || size == null) 0f else {
        val r = fl / kotlin.math.hypot(size.width, size.height)
        if (r in 0.3f..3f) r else 0f
    }
}.getOrDefault(0f)

private fun blend(a: Quad, b: Quad, t: Float): Quad {
    fun m(p: PointF, q: PointF) = PointF(p.x + (q.x - p.x) * t, p.y + (q.y - p.y) * t)
    return Quad(m(a.tl, b.tl), m(a.tr, b.tr), m(a.br, b.br), m(a.bl, b.bl))
}

/** اتصوّر كل المطلوب للبطاقة (بيتقرا من الجلسة نفسها عشان يبقى محدّث جوه الكاميرا). */
private fun cardsDone(): Boolean = ScanSession.idKind?.let { ScanSession.pages.size >= it.faces && ScanSession.retakeId == null } ?: false

/** إطار بمقاس الكارت في نص الكادر (نسبي من 0 لـ 1). */
private fun guideQuad(card: Float, frame: Float): Quad {
    val w = if (card > 1.45f) 0.88f else 0.92f
    val h = (w * frame / card).coerceAtMost(0.8f)
    val x = (1f - w) / 2f
    val y = (1f - h) / 2f
    return Quad(PointF(x, y), PointF(x + w, y), PointF(x + w, y + h), PointF(x, y + h))
}

@Composable
fun CameraScreen(nav: NavHostController) {
    val ctx = LocalContext.current
    val s = LocalStr.current
    var granted by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
    LaunchedEffect(Unit) { if (!granted) permission.launch(Manifest.permission.CAMERA) }

    if (!granted) {
        Box(Modifier.fillMaxSize().background(Color.Black).statusBarsPadding(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text(s.cameraPermission, color = Color.White, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(24.dp))
                Button(onClick = { permission.launch(Manifest.permission.CAMERA) }) { Text(s.grantPermission) }
                IconButton(onClick = { nav.popBackStack() }) { Icon(Icons.Outlined.Close, s.back, tint = Color.White) }
            }
        }
        return
    }
    CameraContent(nav)
}

@Composable
private fun CameraContent(nav: NavHostController) {
    val ctx = LocalContext.current
    val s = LocalStr.current
    val lifecycle = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val main = remember { ContextCompat.getMainExecutor(ctx) }

    val previewView = remember {
        PreviewView(ctx).apply {
            // بنعرض الكادر كامل (4:3) من غير قص، فاللي بتشوفه هو اللي هيتصوّر بالظبط
            scaleType = PreviewView.ScaleType.FIT_CENTER
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
    }
    val ratio43 = remember {
        ResolutionSelector.Builder().setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY).build()
    }
    val capture = remember {
        ImageCapture.Builder()
            .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
            .setJpegQuality(100)
            .setResolutionSelector(
                ResolutionSelector.Builder()
                    .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
                    .setResolutionStrategy(ResolutionStrategy.HIGHEST_AVAILABLE_STRATEGY)
                    .build(),
            )
            .build()
    }
    val analysis = remember {
        ImageAnalysis.Builder()
            .setResolutionSelector(
                ResolutionSelector.Builder()
                    .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
                    .setResolutionStrategy(ResolutionStrategy(Size(640, 480), ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER))
                    .build(),
            )
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
            .build()
    }
    var camera by remember { mutableStateOf<Camera?>(null) }
    var torch by remember { mutableStateOf(false) }
    var auto by remember { mutableStateOf(Prefs.autoCapture) }
    var busy by remember { mutableStateOf(false) }
    var liveQuad by remember { mutableStateOf<Quad?>(null) }
    var frameAspect by remember { mutableFloatStateOf(0.75f) }
    var stableSince by remember { mutableLongStateOf(0L) }
    var cooldownUntil by remember { mutableLongStateOf(0L) }
    var autoProgress by remember { mutableFloatStateOf(0f) }
    var focusPoint by remember { mutableStateOf<Offset?>(null) }
    var askDiscard by remember { mutableStateOf(false) }
    var zoomLabel by remember { mutableStateOf<Float?>(null) }
    val flash = remember { Animatable(0f) }
    val pages = ScanSession.pages
    // وضع البطاقة: وش وبعدين ضهر
    val idKind = ScanSession.idKind
    val idFull = cardsDone()
    // بعد تصوير الوش: التصوير التلقائي مستني البطاقة تتقلب (تختفي أو تتحرك)
    var waitFlip by remember { mutableStateOf(false) }
    val guide = idKind?.let { k -> guideQuad(k.aspect, frameAspect) }

    fun takePicture() {
        if (busy) return
        if (cardsDone()) { nav.navigate("idcard"); return }
        busy = true
        autoProgress = 0f
        val frameGuide = ScanSession.idKind?.let { k -> guideQuad(k.aspect, frameAspect) }
        val hint = liveQuad ?: frameGuide
        val focal = camera?.let { cam -> lensFocal(cam) * (cam.cameraInfo.zoomState.value?.zoomRatio ?: 1f) } ?: 0f
        val f = File(ScanSession.dir(ctx), "cap_" + System.currentTimeMillis() + ".jpg")
        scope.launch(Dispatchers.Main) { flash.snapTo(0.85f); flash.animateTo(0f, tween(380)) }
        capture.takePicture(
            ImageCapture.OutputFileOptions.Builder(f).build(),
            main,
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(output: ImageCapture.OutputFileResults) {
                    scope.launch(Dispatchers.Main) {
                        val wasRetake = ScanSession.retakeId != null
                        runCatching { ScanSession.addFile(ctx, f, hint, focal, frameGuide) }
                        busy = false
                        cooldownUntil = System.currentTimeMillis() + 2200
                        stableSince = 0L
                        waitFlip = ScanSession.idKind != null
                        val k = ScanSession.idKind
                        if (wasRetake || (k != null && ScanSession.pages.size >= k.faces)) nav.navigate(ScanSession.reviewRoute)
                    }
                }

                override fun onError(exception: ImageCaptureException) {
                    busy = false
                    ctx.toast(s.noCamera)
                }
            },
        )
    }

    fun onFrame(q: Quad?, aspect: Float) {
        frameAspect = aspect
        val prev = liveQuad
        liveQuad = when {
            q == null -> null
            prev == null -> q
            q.maxDelta(prev) > 0.08f -> q
            else -> blend(prev, q, 0.45f)
        }
        if (waitFlip && (q == null || prev == null || q.maxDelta(prev) > 0.10f)) waitFlip = false
        val now = System.currentTimeMillis()
        if (q != null && prev != null && q.maxDelta(prev) < 0.018f) {
            if (stableSince == 0L) stableSince = now
        } else {
            stableSince = 0L
        }
        val canAuto = auto && !busy && !waitFlip && !cardsDone() && now > cooldownUntil && stableSince > 0L
        autoProgress = if (canAuto) ((now - stableSince) / 1300f).coerceIn(0f, 1f) else 0f
        if (canAuto && autoProgress >= 1f) takePicture()
    }

    DisposableEffect(lifecycle) {
        val executor = Executors.newSingleThreadExecutor()
        analysis.setAnalyzer(executor) { image ->
            try {
                val frame = image.toBitmap()
                val card = ScanSession.idKind
                val rot = image.imageInfo.rotationDegrees
                val aspect = if (rot % 180 == 0) image.width.toFloat() / image.height else image.height.toFloat() / image.width
                // الكارت لازم يكون في مكان الإطار (الإطار بيتلف لاتجاه حساس الكاميرا)
                val q = if (card != null) DocDetector.detectCard(frame, card.aspect, 320, rotateQuad(guideQuad(card.aspect, aspect), (360 - rot) % 360)) else DocDetector.detect(frame, 320)
                frame.recycle()
                val rq = q?.let { rotateQuad(it, rot) }
                main.execute { onFrame(rq, aspect) }
            } catch (t: Throwable) {
                // نتجاهل الفريم
            } finally {
                image.close()
            }
        }
        val future = ProcessCameraProvider.getInstance(ctx)
        var provider: ProcessCameraProvider? = null
        future.addListener({
            runCatching {
                val p = future.get()
                provider = p
                val preview = Preview.Builder().setResolutionSelector(ratio43).build()
                preview.setSurfaceProvider(previewView.surfaceProvider)
                p.unbindAll()
                camera = p.bindToLifecycle(lifecycle, CameraSelector.DEFAULT_BACK_CAMERA, preview, capture, analysis)
            }.onFailure { ctx.toast(s.noCamera) }
        }, main)
        onDispose {
            runCatching { provider?.unbindAll() }
            analysis.clearAnalyzer()
            executor.shutdown()
        }
    }

    LaunchedEffect(zoomLabel) {
        if (zoomLabel != null) {
            kotlinx.coroutines.delay(1200)
            zoomLabel = null
        }
    }

    LaunchedEffect(focusPoint) {
        if (focusPoint != null) {
            kotlinx.coroutines.delay(900)
            focusPoint = null
        }
    }

    fun leave() {
        if (ScanSession.retakeId != null) { nav.popBackStack(); return }
        if (ScanSession.unsaved) askDiscard = true else { if (pages.isNotEmpty()) ScanSession.clear(ctx); nav.popBackStack() }
    }
    BackHandler(enabled = pages.isNotEmpty() && ScanSession.retakeId == null) { leave() }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(factory = { previewView }, modifier = Modifier.fillMaxSize())

        // حدود الورقة لايف
        val accent = MaterialTheme.colorScheme.primary
        val detectedAlpha by animateFloatAsState(if (liveQuad != null) 1f else 0f, tween(220), label = "q")
        Canvas(
            Modifier
                .fillMaxSize()
                .pointerInput(camera) {
                    detectTransformGestures { _, _, zoom, _ ->
                        val cam = camera ?: return@detectTransformGestures
                        val zs = cam.cameraInfo.zoomState.value ?: return@detectTransformGestures
                        if (zoom != 1f) {
                            val z = (zs.zoomRatio * zoom).coerceIn(zs.minZoomRatio, zs.maxZoomRatio.coerceAtMost(8f))
                            cam.cameraControl.setZoomRatio(z)
                            zoomLabel = z
                        }
                    }
                }
                .pointerInput(camera) {
                    detectTapGestures { pos ->
                        val cam = camera ?: return@detectTapGestures
                        val point = previewView.meteringPointFactory.createPoint(pos.x, pos.y)
                        cam.cameraControl.startFocusAndMetering(FocusMeteringAction.Builder(point).build())
                        focusPoint = pos
                    }
                },
        ) {
            val q = liveQuad
            if (q != null && detectedAlpha > 0f) {
                val vw = size.width
                val vh = size.height
                val dispW: Float
                val dispH: Float
                // نفس حسابات FIT_CENTER بتاعة المعاينة
                if (vw / vh > frameAspect) { dispH = vh; dispW = vh * frameAspect } else { dispW = vw; dispH = vw / frameAspect }
                val ox = (vw - dispW) / 2f
                val oy = (vh - dispH) / 2f
                val pts = q.points.map { Offset(ox + it.x * dispW, oy + it.y * dispH) }
                val path = Path().apply {
                    moveTo(pts[0].x, pts[0].y)
                    for (i in 1 until 4) lineTo(pts[i].x, pts[i].y)
                    close()
                }
                drawPath(path, accent.copy(alpha = 0.22f * detectedAlpha))
                drawPath(path, accent.copy(alpha = detectedAlpha), style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                pts.forEach {
                    drawCircle(Color.White.copy(alpha = detectedAlpha), radius = 7.dp.toPx(), center = it)
                    drawCircle(accent.copy(alpha = detectedAlpha), radius = 4.5.dp.toPx(), center = it)
                }
            }
            if (q == null && guide != null) {
                val vw = size.width
                val vh = size.height
                val dw = if (vw / vh > frameAspect) vh * frameAspect else vw
                val dh = if (vw / vh > frameAspect) vh else vw / frameAspect
                val ox = (vw - dw) / 2f
                val oy = (vh - dh) / 2f
                val tl = Offset(ox + guide.tl.x * dw, oy + guide.tl.y * dh)
                val br = Offset(ox + guide.br.x * dw, oy + guide.br.y * dh)
                drawRoundRect(
                    Color.White.copy(alpha = 0.9f), topLeft = tl, size = androidx.compose.ui.geometry.Size(br.x - tl.x, br.y - tl.y),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius((br.x - tl.x) * 0.037f),
                    style = Stroke(width = 2.5.dp.toPx(), pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(16.dp.toPx(), 9.dp.toPx()))),
                )
            }
            focusPoint?.let {
                drawCircle(Color.White, radius = 34.dp.toPx(), center = it, style = Stroke(width = 2.dp.toPx()))
            }
        }

        zoomLabel?.let { z ->
            Surface(
                color = Color.Black.copy(alpha = 0.6f), shape = RoundedCornerShape(50),
                modifier = Modifier.align(Alignment.Center),
            ) {
                Text(String.format(java.util.Locale.US, "%.1f×", z), color = Color.White, style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
            }
        }

        // فلاش الالتقاط
        if (flash.value > 0f) Box(Modifier.fillMaxSize().background(Color.White.copy(alpha = flash.value)))

        // الشريط العلوي
        Row(
            Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            GlassButton(onClick = { leave() }) {
                Icon(Icons.Outlined.Close, s.back, tint = Color.White)
            }
            Spacer(Modifier.weight(1f))
            GlassPill(onClick = { auto = !auto; Prefs.autoCapture = auto }) {
                Icon(if (auto) Icons.Outlined.AutoAwesome else Icons.Outlined.TouchApp, null, tint = if (auto) accent else Color.White, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(if (auto) s.auto else s.manual, color = Color.White, style = MaterialTheme.typography.labelLarge)
            }
            Spacer(Modifier.width(8.dp))
            GlassButton(onClick = {
                torch = !torch
                camera?.cameraControl?.enableTorch(torch)
            }) {
                Icon(if (torch) Icons.Outlined.FlashOn else Icons.Outlined.FlashOff, s.flash, tint = if (torch) accent else Color.White)
            }
        }

        // حالة الاكتشاف
        val again = ScanSession.retakeId?.let { id -> pages.indexOfFirst { it.id == id } } ?: -1
        val front = if (again >= 0) again == 0 && !ScanSession.frontMissing else pages.isEmpty() || ScanSession.frontMissing
        val status = when {
            busy -> s.capturing
            idFull -> s.idReady
            idKind != null && idKind.faces == 1 -> if (auto && autoProgress > 0f) s.holdSteady else s.idPassportHint
            idKind != null && waitFlip -> s.idFlip
            idKind != null && !(auto && autoProgress > 0f) -> if (front) s.idFrontHint else s.idBackHint
            liveQuad == null -> s.detecting
            auto && autoProgress > 0f -> s.holdSteady
            else -> s.pageFound
        }
        Surface(
            color = Color.Black.copy(alpha = 0.55f),
            shape = RoundedCornerShape(50),
            modifier = Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 64.dp),
        ) {
            Text(status, color = Color.White, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
        }

        // نوع الكارت
        if (idKind != null && pages.isEmpty()) {
            Row(
                Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 112.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                listOf(IdKind.CARD to s.idCardKind, IdKind.PASSPORT to s.idPassportKind).forEach { (k, label) ->
                    Text(
                        label, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold,
                        color = if (k == idKind) MaterialTheme.colorScheme.onPrimary else Color.White,
                        modifier = Modifier.clip(RoundedCornerShape(50)).background(if (k == idKind) accent else Color.Black.copy(alpha = 0.55f))
                            .clickable { ScanSession.begin(ctx, k) }.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }
            }
        }

        // الأزرار تحت
        BottomControls(
            modifier = Modifier.align(Alignment.BottomCenter),
            busy = busy,
            autoProgress = autoProgress,
            onShutter = { takePicture() },
            onGalleryPicked = { uris ->
                if (uris.isNotEmpty()) scope.launch(Dispatchers.Main) {
                    busy = true
                    // البطاقة: وش وضهر بس
                    val list = if (idKind == null) uris else uris.take(if (ScanSession.retakeId != null) 1 else (idKind.faces - pages.size).coerceAtLeast(0))
                    list.forEach { ScanSession.addUri(ctx, it) }
                    busy = false
                    if (pages.isNotEmpty()) nav.navigate(ScanSession.reviewRoute)
                }
            },
            onReview = { if (pages.isNotEmpty()) nav.navigate(ScanSession.reviewRoute) },
        )
    }

    if (askDiscard) {
        LeaveDialog(
            title = s.leaveScanTitle, text = s.leaveScanBody,
            onDraft = {
                askDiscard = false
                busy = true
                scope.launch(Dispatchers.Main) {
                    val name = ScanSession.docName.ifBlank { (if (idKind == null) s.scanName else if (idKind == IdKind.PASSPORT) s.idPassportKind else s.idCardKind) + " " + prettyStamp() }
                    runCatching { ScanSession.saveDraft(ctx, name) }
                        .onSuccess { ctx.toast(s.draftSaved); nav.popBackStack() }
                        .onFailure { busy = false; ctx.toast(s.problemWith(it.message ?: "")) }
                }
            },
            onDiscard = { askDiscard = false; ScanSession.clear(ctx); nav.popBackStack() },
            onDismiss = { askDiscard = false },
        )
    }
}

@Composable
private fun BottomControls(
    modifier: Modifier,
    busy: Boolean,
    autoProgress: Float,
    onShutter: () -> Unit,
    onGalleryPicked: (List<android.net.Uri>) -> Unit,
    onReview: () -> Unit,
) {
    val ctx = LocalContext.current
    val s = LocalStr.current
    val pages = ScanSession.pages
    val accent = MaterialTheme.colorScheme.primary
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(30)) { onGalleryPicked(it) }
    Box(
        modifier
            .fillMaxWidth()
            .background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.75f))))
            .navigationBarsPadding()
            .padding(top = 28.dp, bottom = 22.dp, start = 28.dp, end = 28.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(72.dp)) {
                GlassButton(size = 52, onClick = { gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) {
                    Icon(Icons.Outlined.PhotoLibrary, s.gallery, tint = Color.White)
                }
                Text(s.gallery, color = Color.White.copy(alpha = 0.8f), style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(top = 4.dp))
            }
            Spacer(Modifier.weight(1f))
            // زرار التصوير + حلقة التقاط تلقائي
            Box(
                Modifier.size(84.dp).clip(CircleShape).clickable(enabled = !busy, onClick = onShutter),
                contentAlignment = Alignment.Center,
            ) {
                Canvas(Modifier.fillMaxSize()) {
                    drawCircle(Color.White, radius = size.minDimension / 2f - 3.dp.toPx(), style = Stroke(width = 4.dp.toPx()))
                    if (autoProgress > 0f) {
                        drawArc(
                            accent, startAngle = -90f, sweepAngle = 360f * autoProgress, useCenter = false,
                            style = Stroke(width = 5.dp.toPx(), cap = StrokeCap.Round),
                        )
                    }
                }
                Box(Modifier.size(64.dp).clip(CircleShape).background(if (busy) Color.White.copy(alpha = 0.5f) else Color.White))
                if (busy) CircularProgressIndicator(Modifier.size(28.dp), color = accent, strokeWidth = 3.dp)
            }
            Spacer(Modifier.weight(1f))
            Box(Modifier.width(72.dp), contentAlignment = Alignment.Center) {
                val last = pages.lastOrNull()
                androidx.compose.animation.AnimatedVisibility(visible = last != null, enter = scaleIn() + fadeIn(), exit = fadeOut()) {
                    if (last != null) {
                        val thumb by produceState<android.graphics.Bitmap?>(null, last.id) {
                            value = ScanSession.preview(ctx, last, 220)
                        }
                        Box(Modifier.clickable(onClick = onReview)) {
                            Box(
                                Modifier
                                    .size(56.dp, 70.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .border(2.dp, Color.White, RoundedCornerShape(10.dp))
                                    .background(Color.DarkGray),
                            ) {
                                thumb?.let {
                                    Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                                }
                            }
                            Surface(
                                color = accent, shape = CircleShape,
                                modifier = Modifier.align(Alignment.TopEnd).offset(x = 8.dp, y = (-8).dp),
                            ) {
                                Text(
                                    "${pages.size}",
                                    color = MaterialTheme.colorScheme.onPrimary,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun GlassButton(size: Int = 44, onClick: () -> Unit, content: @Composable () -> Unit) {
    Box(
        Modifier.size(size.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.45f)).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { content() }
}

@Composable
fun GlassPill(onClick: () -> Unit, content: @Composable () -> Unit) {
    Row(
        Modifier.clip(RoundedCornerShape(50)).background(Color.Black.copy(alpha = 0.45f)).clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) { content() }
}

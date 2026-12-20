package com.naru.scanner.scan

import android.app.Activity
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions
import com.google.mlkit.vision.documentscanner.GmsDocumentScanning
import com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult
import com.naru.scanner.util.findActivity
import com.naru.scanner.util.toast

/**
 * ماسح المستندات: كاميرا + اكتشاف حدود الورقة + قص وتعديل الزاوية + فلاتر + كذا صفحة.
 * بيرجع الصفحات كصور JPEG بأعلى جودة، واحنا بنبني منها الـ PDF بنفسنا من غير ضغط زيادة.
 */
@Composable
fun rememberDocumentScanner(onPages: (List<Uri>) -> Unit): () -> Unit {
    val ctx = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { res ->
        if (res.resultCode == Activity.RESULT_OK) {
            val result = GmsDocumentScanningResult.fromActivityResultIntent(res.data)
            val uris = result?.pages?.map { it.imageUri }.orEmpty()
            if (uris.isNotEmpty()) onPages(uris)
        }
    }
    return remember<() -> Unit>(ctx, launcher) {
        {
            val activity = ctx.findActivity()
            if (activity == null) {
                ctx.toast("الماسح مش متاح دلوقتي")
            } else {
                val options = GmsDocumentScannerOptions.Builder()
                    .setGalleryImportAllowed(true)
                    .setPageLimit(100)
                    .setResultFormats(GmsDocumentScannerOptions.RESULT_FORMAT_JPEG)
                    .setScannerMode(GmsDocumentScannerOptions.SCANNER_MODE_FULL)
                    .build()
                GmsDocumentScanning.getClient(options)
                    .getStartScanIntent(activity)
                    .addOnSuccessListener { sender ->
                        launcher.launch(IntentSenderRequest.Builder(sender).build())
                    }
                    .addOnFailureListener {
                        ctx.toast("الماسح محتاج خدمات Google Play. جرّب أداة «صور ← PDF» بدلها.")
                    }
            }
        }
    }
}

package com.naru.scanner

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.mutableStateOf
import androidx.core.content.IntentCompat
import com.naru.scanner.ui.NaruNavHost
import com.naru.scanner.ui.theme.NaruTheme

class MainActivity : ComponentActivity() {

    /** ملف PDF اتفتح من تطبيق تاني (فتح بواسطة / مشاركة). */
    private val incoming = mutableStateOf<Uri?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) handleIntent(intent)
        com.naru.scanner.ads.Ads.start(this)
        setContent {
            NaruTheme {
                NaruNavHost(
                    incomingPdf = incoming.value,
                    onIncomingHandled = { incoming.value = null },
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // لو اشترك من جهاز تاني أو الاشتراك خلص
        com.naru.scanner.pro.Billing.refresh()
    }

    override fun onStop() {
        super.onStop()
        // الخزنة بتتقفل أول ما تخرج من التطبيق (مش مع لفّ الشاشة)
        if (!isChangingConfigurations) com.naru.scanner.data.Vault.lock(applicationContext)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        intent ?: return
        val uri: Uri? = when (intent.action) {
            Intent.ACTION_VIEW -> intent.data
            Intent.ACTION_SEND -> IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
            else -> null
        }
        if (uri != null) incoming.value = uri
    }
}

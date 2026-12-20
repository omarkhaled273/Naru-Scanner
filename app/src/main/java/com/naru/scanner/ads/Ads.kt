package com.naru.scanner.ads

import android.app.Activity
import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import com.google.android.gms.ads.AdLoader
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.MobileAds
import com.google.android.gms.ads.nativead.NativeAd
import com.google.android.gms.ads.nativead.NativeAdOptions
import com.google.android.gms.ads.nativead.NativeAdView
import com.google.android.ump.ConsentInformation
import com.google.android.ump.ConsentRequestParameters
import com.google.android.ump.UserMessagingPlatform
import com.naru.scanner.BuildConfig
import com.naru.scanner.i18n.LocalStr
import com.naru.scanner.pro.Pro
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * الإعلانات: Native بس في الرئيسية والمستندات (مفيش Pop-up ولا فيديو بكامل الشاشة).
 * بتطلب موافقة المستخدم الأول لو القانون بيطلب (أوروبا مثلاً). مستخدمين Pro مابيشوفوش إعلانات.
 */
object Ads {
    private var ready by mutableStateOf(false)
    private var started = false

    val enabled: Boolean get() = ready && !Pro.active

    /** في أوروبا وبريطانيا وغيرها: لازم زرار يرجّع المستخدم لاختيارات الخصوصية (شرط جوجل). */
    var privacyOptionsRequired by mutableStateOf(false)
        private set

    fun showPrivacyOptions(activity: Activity) {
        runCatching { UserMessagingPlatform.showPrivacyOptionsForm(activity) { _ -> } }
    }

    fun start(activity: Activity) {
        if (Pro.active) return
        runCatching {
            val info = UserMessagingPlatform.getConsentInformation(activity)
            info.requestConsentInfoUpdate(
                activity, ConsentRequestParameters.Builder().build(),
                {
                    privacyOptionsRequired = info.privacyOptionsRequirementStatus ==
                        ConsentInformation.PrivacyOptionsRequirementStatus.REQUIRED
                    UserMessagingPlatform.loadAndShowConsentFormIfRequired(activity) { _ ->
                        if (info.canRequestAds()) init(activity.applicationContext)
                    }
                },
                { _ -> if (info.canRequestAds()) init(activity.applicationContext) },
            )
            if (info.canRequestAds()) init(activity.applicationContext)
        }
    }

    private fun init(ctx: Context) {
        if (started) return
        started = true
        CoroutineScope(Dispatchers.IO).launch {
            runCatching { MobileAds.initialize(ctx) {} }
            withContext(Dispatchers.Main) { ready = true }
        }
    }
}

private fun Context.dp(v: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, resources.displayMetrics)

private class AdViews(
    val root: NativeAdView,
    val icon: ImageView,
    val badge: TextView,
    val headline: TextView,
    val body: TextView,
    val cta: Button,
)

private fun buildView(ctx: Context): AdViews {
    val root = NativeAdView(ctx)
    val row = LinearLayout(ctx).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        val p = ctx.dp(12f).toInt()
        setPadding(p, p, p, p)
    }
    val icon = ImageView(ctx).apply {
        layoutParams = LinearLayout.LayoutParams(ctx.dp(48f).toInt(), ctx.dp(48f).toInt())
        scaleType = ImageView.ScaleType.CENTER_CROP
        clipToOutline = true
        background = GradientDrawable().apply { cornerRadius = ctx.dp(12f) }
    }
    val texts = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
            marginStart = ctx.dp(12f).toInt(); marginEnd = ctx.dp(10f).toInt()
        }
    }
    val top = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
    val badge = TextView(ctx).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
        typeface = Typeface.DEFAULT_BOLD
        val ph = ctx.dp(6f).toInt(); val pv = ctx.dp(1f).toInt()
        setPadding(ph, pv, ph, pv)
    }
    val headline = TextView(ctx).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        typeface = Typeface.DEFAULT_BOLD
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = ctx.dp(6f).toInt() }
    }
    top.addView(badge)
    top.addView(headline)
    val body = TextView(ctx).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        maxLines = 2
        ellipsize = TextUtils.TruncateAt.END
    }
    texts.addView(top)
    texts.addView(body)
    val cta = Button(ctx).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        isAllCaps = false
        minHeight = 0; minimumHeight = 0
        val ph = ctx.dp(14f).toInt(); val pv = ctx.dp(6f).toInt()
        setPadding(ph, pv, ph, pv)
        stateListAnimator = null
    }
    row.addView(icon)
    row.addView(texts)
    row.addView(cta)
    root.addView(row)
    root.iconView = icon
    root.headlineView = headline
    root.bodyView = body
    root.callToActionView = cta
    return AdViews(root, icon, badge, headline, body, cta)
}

/** إعلان Native شكله زي كارت من كروت التطبيق. مابيظهرش خالص لحد ما يتحمّل. */
@Composable
fun NativeAdCard(modifier: Modifier = Modifier) {
    if (!Ads.enabled) return
    val ctx = LocalContext.current
    val s = LocalStr.current
    var ad by remember { mutableStateOf<NativeAd?>(null) }
    DisposableEffect(Unit) {
        var alive = true
        var loaded: NativeAd? = null
        runCatching {
            AdLoader.Builder(ctx, BuildConfig.ADMOB_NATIVE)
                .forNativeAd { n -> if (alive) { loaded = n; ad = n } else n.destroy() }
                .withNativeAdOptions(NativeAdOptions.Builder().setAdChoicesPlacement(NativeAdOptions.ADCHOICES_TOP_LEFT).build())
                .build()
                .loadAd(AdRequest.Builder().build())
        }
        onDispose {
            alive = false
            loaded?.destroy()
        }
    }
    val n = ad ?: return
    val cs = MaterialTheme.colorScheme
    val surface = cs.surfaceContainer.toArgb()
    val onSurface = cs.onSurface.toArgb()
    val sub = cs.onSurfaceVariant.toArgb()
    val primary = cs.primary.toArgb()
    val onPrimary = cs.onPrimary.toArgb()
    val label = s.adLabel
    AndroidView(
        factory = { c -> buildView(c).also { it.root.tag = it }.root },
        update = { v ->
            val a = v.tag as AdViews
            v.background = GradientDrawable().apply { cornerRadius = v.context.dp(20f); setColor(surface) }
            a.badge.text = label
            a.badge.setTextColor(onPrimary)
            a.badge.background = GradientDrawable().apply { cornerRadius = v.context.dp(6f); setColor(primary) }
            a.headline.text = n.headline
            a.headline.setTextColor(onSurface)
            a.body.text = n.body ?: ""
            a.body.setTextColor(sub)
            a.body.visibility = if (n.body.isNullOrBlank()) View.GONE else View.VISIBLE
            val ic = n.icon?.drawable
            a.icon.setImageDrawable(ic)
            a.icon.visibility = if (ic == null) View.GONE else View.VISIBLE
            a.cta.text = n.callToAction ?: ""
            a.cta.visibility = if (n.callToAction.isNullOrBlank()) View.GONE else View.VISIBLE
            a.cta.setTextColor(onPrimary)
            a.cta.background = GradientDrawable().apply { cornerRadius = v.context.dp(50f); setColor(primary) }
            a.root.setNativeAd(n)
        },
        modifier = modifier.fillMaxWidth(),
    )
}

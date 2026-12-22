package com.naru.scanner.ui.legal

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import com.naru.scanner.i18n.LocalStr
import com.naru.scanner.ui.common.NaruTopBar

/** سياسة الخصوصية (جوجل بلاي بيطلب إنها تبقى جوه التطبيق كمان). */
object Privacy {
    const val EFFECTIVE_AR = "22 ديسمبر 2026"
    const val EFFECTIVE_EN = "December 22, 2026"
    const val GOOGLE_PRIVACY = "https://policies.google.com/privacy"
    const val GOOGLE_PARTNERS = "https://policies.google.com/technologies/partner-sites"

    fun sections(ar: Boolean): List<Pair<String, String>> = if (ar) listOf(
        "مقدمة" to "Naru Scanner تطبيق لمسح المستندات وأدوات PDF. السياسة دي بتوضح إيه البيانات اللي التطبيق بيتعامل معاها وإزاي. مفيش حسابات ولا تسجيل دخول في التطبيق، ومعندناش سيرفرات بتستقبل ملفاتك.",
        "مستنداتك وصورك" to "كل المسح والتعديل وأدوات PDF بتشتغل على موبايلك بس. الصور والملفات مابتترفعش لينا ولا لأي حد. الملفات بتتحفظ جوه التطبيق وفي فولدر Naru Scanner على موبايلك، ومابتخرجش منه غير لو أنت شاركتها بنفسك. قراءة النص من الصور (OCR) كمان بتتم على الموبايل من غير إنترنت. وملفات الخزنة بتتشفّر على موبايلك، والرقم السري مابيتبعتش لحد.",
        "الكاميرا" to "التطبيق بيستخدم الكاميرا علشان المسح بس، والصور بتتعالج على الموبايل. تقدر تقفل إذن الكاميرا في أي وقت من إعدادات الموبايل.",
        "الصور والملفات من موبايلك" to "لما تختار صورة أو ملف PDF، التطبيق بيقرأ الحاجة اللي اخترتها بس. التطبيق مابيطلبش صلاحية يقرأ كل صورك.",
        "الإعلانات (النسخة المجانية)" to "النسخة المجانية فيها إعلانات Native من Google AdMob في الصفحة الرئيسية وصفحة المستندات بس. علشان تعرض الإعلانات وتقيسها، جوجل ممكن تجمع بيانات زي معرّف الإعلانات (Advertising ID)، وعنوان الـ IP والموقع التقريبي منه، ونوع الجهاز، وتفاعلك مع الإعلانات، وبيانات الأعطال. في الدول اللي بتطلب موافقة (زي أوروبا وبريطانيا)، التطبيق بيسألك الأول، وتقدر تغيّر اختيارك من الإعدادات. ومشتركين Pro مابيشوفوش إعلانات خالص. تقدر تعرف أكتر من سياسة خصوصية جوجل: $GOOGLE_PRIVACY وإزاي جوجل بتستخدم البيانات من التطبيقات: $GOOGLE_PARTNERS",
        "المشتريات والاشتراك" to "الدفع بيتم بالكامل عن طريق Google Play. إحنا مش بنشوف بيانات الدفع ولا الكارت. التطبيق بيعرف من جوجل بلاي بس إذا كان عندك اشتراك أو شراء شغال، علشان يفتحلك Pro. تقدر تلغي الاشتراك في أي وقت من Google Play.",
        "اللي مش بنعمله" to "مش بنبيع بياناتك. مش بنستخدم أدوات تحليلات خاصة بينا. ومش بنجمع اسمك أو إيميلك أو رقمك.",
        "الأطفال" to "التطبيق مش موجّه للأطفال تحت 13 سنة.",
        "حذف البيانات" to "بياناتك كلها على موبايلك. تقدر تمسح أي ملف من جوه التطبيق (بيفضل في سلة المحذوفات 30 يوم أو لحد ما تفرّغها)، ولو مسحت التطبيق كل بياناته بتتمسح. الملفات اللي في فولدر Naru Scanner بتفضل لحد ما تمسحها بنفسك.",
        "التغييرات والتواصل" to "لو السياسة دي اتغيّرت، هنحدّث النسخة اللي هنا والتاريخ اللي تحت. ولو عندك أي سؤال، ابعتلنا على إيميل المطوّر الموجود في صفحة Naru Scanner على Google Play.",
    ) else listOf(
        "Introduction" to "Naru Scanner is a document scanner and PDF toolkit. This policy explains what data the app handles and how. The app has no accounts or sign-in, and we have no servers that receive your files.",
        "Your documents and photos" to "All scanning, editing and PDF tools run on your device only. Your images and files are never uploaded to us or anyone else. Files are stored inside the app and in the Naru Scanner folder on your phone, and leave it only when you share them yourself. Reading text from images (OCR) also happens on the device, offline. Files in the private vault are encrypted on your phone, and your PIN is never sent anywhere.",
        "Camera" to "The camera is used only for scanning, and images are processed on the device. You can revoke camera access at any time in your phone settings.",
        "Photos and files from your phone" to "When you pick an image or a PDF, the app reads only the item you picked. The app does not ask for access to all your photos.",
        "Ads (free version)" to "The free version shows Google AdMob native ads on the Home and Files screens only. To serve and measure ads, Google may collect data such as the advertising ID, IP address and approximate location derived from it, device type, ad interactions and crash data. Where consent is required (such as the EEA and UK), the app asks first, and you can change your choice in Settings. Pro subscribers see no ads at all. Learn more in Google's Privacy Policy: $GOOGLE_PRIVACY and how Google uses data from apps: $GOOGLE_PARTNERS",
        "Purchases and subscriptions" to "Payments are handled entirely by Google Play. We never see your payment or card details. The app only learns from Google Play whether you have an active subscription or purchase, to unlock Pro. You can cancel a subscription at any time in Google Play.",
        "What we don't do" to "We don't sell your data. We don't use our own analytics. We don't collect your name, email or phone number.",
        "Children" to "The app is not directed to children under 13.",
        "Deleting data" to "All your data is on your device. You can delete any file inside the app (it stays in Trash for 30 days, or until you empty it), and uninstalling the app deletes its data. Files in the Naru Scanner folder stay until you delete them yourself.",
        "Changes and contact" to "If this policy changes, we'll update it here along with the date below. For any question, email the developer address shown on the Naru Scanner page on Google Play.",
    )
}

@Composable
fun PrivacyScreen(nav: NavHostController) {
    val s = LocalStr.current
    val ctx = LocalContext.current
    Scaffold(topBar = { NaruTopBar(title = s.privacyPolicy, onBack = { nav.popBackStack() }) }) { pad ->
        Column(
            Modifier.fillMaxSize().padding(pad).verticalScroll(rememberScrollState()).padding(horizontal = 18.dp).navigationBarsPadding()
                .testTag("privacy"),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Privacy.sections(s.ar).forEach { (title, body) ->
                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(MaterialTheme.colorScheme.surfaceContainer).padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Text(
                Privacy.GOOGLE_PRIVACY, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary,
                textDecoration = TextDecoration.Underline,
                modifier = Modifier.clickable {
                    runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(Privacy.GOOGLE_PRIVACY)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                }.padding(vertical = 4.dp),
            )
            Text(
                (if (s.ar) "آخر تحديث: " + Privacy.EFFECTIVE_AR else "Last updated: " + Privacy.EFFECTIVE_EN),
                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 24.dp),
            )
        }
    }
}

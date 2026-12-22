import org.jetbrains.kotlin.compose.compiler.gradle.ComposeFeatureFlag
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.naru.scanner"
    // جوجل بلاي بيطلب Android 16 (API 36) للتطبيقات الجديدة من 31 أغسطس 2026
    compileSdk = 36

    defaultConfig {
        applicationId = "com.naru.scanner"
        minSdk = 26
        targetSdk = 36
        // كل بناء على GitHub رقمه أكبر من اللي قبله (جوجل بلاي بيطلب كده)
        versionCode = 100 + (System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 0)
        versionName = "1.1"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        // نسخة المتجر: من غير زرار تجربة Pro
        val store = (project.findProperty("naru.store") as String?) == "true"
        buildConfigField("boolean", "TEST_UNLOCK", if (store) "false" else "true")
        // AdMob: نسخة المتجر بإعلاناتك الحقيقية، ونسخة GitHub بإعلانات جوجل التجريبية (آمنة للتجربة)
        val admobApp = (project.findProperty("naru.admobAppId") as String?)
            ?: if (store) "ca-app-pub-4986843562930669~3001705767" else "ca-app-pub-3940256099942544~3347511713"
        val admobNative = (project.findProperty("naru.admobNative") as String?)
            ?: if (store) "ca-app-pub-4986843562930669/5555716910" else "ca-app-pub-3940256099942544/2247696110"
        manifestPlaceholders["admobAppId"] = admobApp
        buildConfigField("String", "ADMOB_NATIVE", "\"$admobNative\"")
        // مكتبة قراءة النص: معالجات الموبايلات + المحاكي
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64") }
    }

    // debug: مفتاح تجريبي ثابت (نفس اللي في Naru DM).
    // release: مفتاحك الخاص من أسرار GitHub: NARU_KEYSTORE_B64 و NARU_KEY_PASS (مش موجود في الـ repo).
    val releaseStore: String? = System.getenv("NARU_KEYSTORE")?.takeIf { file(it).exists() }
    val releasePass: String? = System.getenv("NARU_KEY_PASS")?.takeIf { it.isNotBlank() }
    signingConfigs {
        getByName("debug") {
            storeFile = file("debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
        if (releaseStore != null && releasePass != null) {
            create("release") {
                storeFile = file(releaseStore)
                storeType = "PKCS12"
                storePassword = releasePass
                keyAlias = "naru"
                keyPassword = releasePass
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        // نسخة GitHub: مكتبات مضغوطة (تحميل أصغر). نسخة المتجر: من غير ضغط (شرط صفحات 16 KB)
        jniLibs.useLegacyPackaging = (project.findProperty("naru.store") as String?) != "true"
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
            excludes += "/META-INF/{DEPENDENCIES,LICENSE*,NOTICE*}"
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

// نفس سلوك إعادة الرسم بتاع Compose القديم (من غير Strong Skipping) علشان الشاشات تفضل زي ما اختبرناها
composeCompiler {
    featureFlags.add(ComposeFeatureFlag.StrongSkipping.disabled())
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.06.00"))

    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-compose:1.9.0")
    implementation("androidx.navigation:navigation-compose:2.7.7")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.exifinterface:exifinterface:1.3.7")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")

    // كاميرا الماسح (محرك Naru الخاص: أعلى دقة ومن غير معالجة جوجل)
    // 1.4+: المكتبة الـ native بتدعم صفحات 16 KB (شرط جوجل بلاي لأندرويد 15+)
    implementation("androidx.camera:camera-core:1.4.2")
    implementation("androidx.camera:camera-camera2:1.4.2")
    implementation("androidx.camera:camera-lifecycle:1.4.2")
    implementation("androidx.camera:camera-view:1.4.2")
    // محرك PDF: استخراج الصور الأصلية، الدمج، التقسيم، الحماية، التعديل
    implementation("com.tom-roush:pdfbox-android:2.0.27.0")
    // الدفع من Google Play (اشتراك شهري/سنوي + شراء مرة واحدة). جوجل بيطلب نسخة 8 أو أحدث
    implementation("com.android.billingclient:billing-ktx:8.0.0")
    // مكتبة الإعلانات بتشيل ListenableFuture اللي CameraX محتاجها: بنرجّعها
    implementation("com.google.guava:guava:33.2.1-android")
    // قراءة النص من الصور على الموبايل (عربي + إنجليزي). ملفات اللغة في assets/tessdata
    implementation("cz.adaptech.tesseract4android:tesseract4android:4.9.0")
    // إعلانات Native خفيفة (AdMob) + موافقة المستخدم (UMP)
    implementation("com.google.android.gms:play-services-ads:25.4.0")
    implementation("com.google.android.ump:user-messaging-platform:3.2.0")

    // اختبارات على محاكي أندرويد حقيقي (GitHub Actions)
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation(platform("androidx.compose:compose-bom:2024.06.00"))
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}

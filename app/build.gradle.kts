plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.naru.scanner"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.naru.scanner"
        minSdk = 26
        targetSdk = 34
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
    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }
    composeOptions {
        kotlinCompilerExtensionVersion = "1.5.14"
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
            excludes += "/META-INF/{DEPENDENCIES,LICENSE*,NOTICE*}"
        }
    }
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
    implementation("androidx.camera:camera-core:1.3.4")
    implementation("androidx.camera:camera-camera2:1.3.4")
    implementation("androidx.camera:camera-lifecycle:1.3.4")
    implementation("androidx.camera:camera-view:1.3.4")
    // محرك PDF: استخراج الصور الأصلية، الدمج، التقسيم، الحماية، التعديل
    implementation("com.tom-roush:pdfbox-android:2.0.27.0")
    // الدفع من Google Play (اشتراك شهري/سنوي + شراء مرة واحدة)
    implementation("com.android.billingclient:billing-ktx:7.0.0")
    // مكتبة الإعلانات بتشيل ListenableFuture اللي CameraX محتاجها: بنرجّعها
    implementation("com.google.guava:guava:33.2.1-android")
    // إعلانات Native خفيفة (AdMob) + موافقة المستخدم (UMP)
    implementation("com.google.android.gms:play-services-ads:23.1.0")
    implementation("com.google.android.ump:user-messaging-platform:2.2.0")

    // اختبارات على محاكي أندرويد حقيقي (GitHub Actions)
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation(platform("androidx.compose:compose-bom:2024.06.00"))
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}

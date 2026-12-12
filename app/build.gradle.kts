plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    // غيّر الـ namespace والـ applicationId لاسم فريد بتاعك قبل النشر على Google Play
    // مثال: com.ahmed.sufyan
    namespace = "app.sufyan"
    compileSdk = 36

    defaultConfig {
        applicationId = "app.sufyan"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "1.0"
    }

    // التوقيع للنشر: بيتقرا من متغيرات البيئة (بيستخدمها GitHub Actions)
    val keystorePath: String? = System.getenv("KEYSTORE_FILE")
    signingConfigs {
        // مفتاح تجربة ثابت داخل المشروع عشان كل نسخة تتثبّت فوق اللي قبلها
        getByName("debug") {
            storeFile = file("debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
        create("release") {
            if (keystorePath != null && file(keystorePath).exists()) {
                storeFile = file(keystorePath)
                storePassword = System.getenv("KEYSTORE_PASSWORD")
                keyAlias = System.getenv("KEY_ALIAS")
                keyPassword = System.getenv("KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            if (keystorePath != null && file(keystorePath).exists()) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
}

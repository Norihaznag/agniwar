plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}
val testBannerId = "ca-app-pub-3940256099942544/9214589741"
val productionBannerId = "ca-app-pub-2134625850039327/5040600226"
val useTestAds = System.getenv("AGNIWAR_USE_TEST_ADS") != "false"
val selectedBannerId = if (useTestAds) testBannerId else productionBannerId
android {
    namespace = "com.agniwar.app"
    compileSdk = 36
    defaultConfig {
        applicationId = "com.agniwar.app"
        minSdk = 24
        targetSdk = 36
        versionCode = 2
        versionName = "1.1.0"
        buildConfigField("String", "ADMOB_BANNER_AD_UNIT_ID", "\"" + selectedBannerId + "\"")
    }
    buildFeatures { buildConfig = true }
    signingConfigs {
        create("release") {
            val storeFilePath = System.getenv("AGNIWAR_KEYSTORE_PATH")
            storeFile = storeFilePath?.let { file(it) }
            storePassword = System.getenv("AGNIWAR_STORE_PASSWORD")
            keyAlias = System.getenv("AGNIWAR_KEY_ALIAS")
            keyPassword = System.getenv("AGNIWAR_KEY_PASSWORD")
        }
    }
    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
        release {
            signingConfig = signingConfigs.getByName("release")
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}
configurations.configureEach {
    resolutionStrategy.force("androidx.browser:browser:1.10.0")
}

dependencies {
    implementation("androidx.browser:browser:1.10.0")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("com.google.android.libraries.ads.mobile.sdk:ads-mobile-sdk:1.7.0")
    implementation("com.google.android.ump:user-messaging-platform:4.0.0")
}

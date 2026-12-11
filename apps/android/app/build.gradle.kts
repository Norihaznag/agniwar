plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}
android {
    namespace = "com.agniwar.app"
    compileSdk = 36
    defaultConfig {
        applicationId = "com.agniwar.app"
        minSdk = 24
        targetSdk = 35
        versionCode = 3
        versionName = "2.0.0"
    }
    sourceSets["main"].jniLibs.srcDirs("src/main/jniLibs")
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

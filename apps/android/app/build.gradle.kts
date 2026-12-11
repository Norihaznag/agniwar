plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val releaseStoreFile = System.getenv("AGNIWAR_KEYSTORE_PATH")
val releaseStorePassword = System.getenv("AGNIWAR_STORE_PASSWORD")
val releaseKeyAlias = System.getenv("AGNIWAR_KEY_ALIAS")
val releaseKeyPassword = System.getenv("AGNIWAR_KEY_PASSWORD")
val releaseBuildRequested = gradle.startParameter.taskNames.any { it.contains("release", ignoreCase = true) }

if (releaseBuildRequested && listOf(
        releaseStoreFile,
        releaseStorePassword,
        releaseKeyAlias,
        releaseKeyPassword
    ).any { it.isNullOrBlank() }
) {
    throw GradleException("Release signing is missing. Set AGNIWAR_KEYSTORE_PATH, AGNIWAR_STORE_PASSWORD, AGNIWAR_KEY_ALIAS and AGNIWAR_KEY_PASSWORD.")
}

android {
    namespace = "com.agniwar.app"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.agniwar.app"
        minSdk = 24
        targetSdk = 36
        versionCode = 4
        versionName = "2.1.0"
    }

    signingConfigs {
        create("release") {
            if (!releaseStoreFile.isNullOrBlank()) {
                storeFile = file(releaseStoreFile)
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }

    buildTypes {
        getByName("release") {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("release")
        }
    }

    sourceSets["main"].jniLibs.srcDirs("src/main/jniLibs")

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    implementation("com.google.zxing:core:3.5.3")
}

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "io.github.penghuichou.msime.lite"
    compileSdk = 35

    defaultConfig {
        applicationId = "io.github.penghuichou.msime.lite"
        minSdk = 28
        targetSdk = 35
        versionCode = (findProperty("msimeLiteVersionCode") as String?)?.toIntOrNull() ?: 2
        versionName = (findProperty("msimeLiteVersionName") as String?) ?: "0.3.0"

        ndk {
            abiFilters += listOf("arm64-v8a")
        }
    }

    val keystorePath = System.getenv("MSIME_LITE_KEYSTORE_FILE")?.trim().orEmpty()
    val keystorePass = System.getenv("MSIME_LITE_KEYSTORE_PASSWORD")?.trim().orEmpty()
    val keyAliasName = System.getenv("MSIME_LITE_KEY_ALIAS")?.trim().orEmpty().ifEmpty { "msime-lite" }
    val keyPass = System.getenv("MSIME_LITE_KEY_PASSWORD")?.trim().orEmpty().ifEmpty { keystorePass }
    val hasReleaseKeystore = keystorePath.isNotEmpty() && keystorePass.isNotEmpty() && file(keystorePath).isFile

    signingConfigs {
        if (hasReleaseKeystore) {
            create("release") {
                storeFile = file(keystorePath)
                storePassword = keystorePass
                keyAlias = keyAliasName
                keyPassword = keyPass
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            signingConfig = if (hasReleaseKeystore) {
                signingConfigs.getByName("release")
            } else {
                signingConfigs.getByName("debug")
            }
        }
        debug {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    packaging {
        jniLibs {
            useLegacyPackaging = false
        }
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
}

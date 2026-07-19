plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
}

val releaseSigningValues = mapOf(
    "storeFile" to providers.environmentVariable("TAPREPEAT_KEYSTORE_FILE").orNull,
    "storePassword" to providers.environmentVariable("TAPREPEAT_KEYSTORE_PASSWORD").orNull,
    "keyAlias" to providers.environmentVariable("TAPREPEAT_KEY_ALIAS").orNull,
    "keyPassword" to providers.environmentVariable("TAPREPEAT_KEY_PASSWORD").orNull,
)
val hasAnyReleaseSigningValue = releaseSigningValues.values.any { !it.isNullOrBlank() }
val hasCompleteReleaseSigningValues = releaseSigningValues.values.all { !it.isNullOrBlank() }

check(!hasAnyReleaseSigningValue || hasCompleteReleaseSigningValues) {
    "Release signing requires all TAPREPEAT_KEYSTORE_* and TAPREPEAT_KEY_* environment variables."
}

android {
    namespace = "net.kitagy.taprepeat"
    compileSdk = 35
    buildToolsVersion = "35.0.0"

    defaultConfig {
        applicationId = "net.kitagy.taprepeat"
        minSdk = 24
        targetSdk = 35
        versionCode = 1
        versionName = "1.0.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        if (hasCompleteReleaseSigningValues) {
            create("release") {
                storeFile = file(checkNotNull(releaseSigningValues["storeFile"]))
                storePassword = checkNotNull(releaseSigningValues["storePassword"])
                keyAlias = checkNotNull(releaseSigningValues["keyAlias"])
                keyPassword = checkNotNull(releaseSigningValues["keyPassword"])
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.findByName("release")
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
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
        buildConfig = true
        viewBinding = true
    }

    bundle {
        language {
            enableSplit = false
        }
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.material)

    testImplementation(libs.junit)
}

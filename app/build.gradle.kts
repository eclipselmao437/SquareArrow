import java.io.File

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.detekt)
}

val ciRunNumber = System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 1
val computedVersionCode = ciRunNumber + 100

val releaseKeystorePath = System.getenv("KEYSTORE_PATH")
val releaseKeystorePassword = System.getenv("KEYSTORE_PASSWORD")
val releaseKeyAlias = System.getenv("KEY_ALIAS")
val releaseKeyPassword = System.getenv("KEY_PASSWORD")

val isReleaseTaskRequested = gradle.startParameter.taskNames.any { task ->
    task.contains("Release", ignoreCase = true)
}

if (isReleaseTaskRequested) {
    val missing = buildList {
        if (releaseKeystorePath.isNullOrBlank()) add("KEYSTORE_PATH")
        if (releaseKeystorePassword.isNullOrBlank()) add("KEYSTORE_PASSWORD")
        if (releaseKeyAlias.isNullOrBlank()) add("KEY_ALIAS")
        if (releaseKeyPassword.isNullOrBlank()) add("KEY_PASSWORD")
    }
    if (missing.isNotEmpty()) {
        throw GradleException(
            "Release signing requires environment variables: ${missing.joinToString(", ")}. " +
                "Refusing to fall back to debug signing."
        )
    }
    if (!File(releaseKeystorePath!!).isFile) {
        throw GradleException("KEYSTORE_PATH does not point to an existing file: $releaseKeystorePath")
    }
}

android {
    namespace = "com.squarearrow"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.squarearrow"
        minSdk = 26
        targetSdk = 36
        versionCode = computedVersionCode
        versionName = "0.1.$computedVersionCode"
    }

    signingConfigs {
        if (!releaseKeystorePath.isNullOrBlank() &&
            !releaseKeystorePassword.isNullOrBlank() &&
            !releaseKeyAlias.isNullOrBlank() &&
            !releaseKeyPassword.isNullOrBlank()
        ) {
            create("release") {
                storeFile = File(releaseKeystorePath)
                storePassword = releaseKeystorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            isMinifyEnabled = false
        }
        release {
            // R8 stays off until M3 launch.
            isMinifyEnabled = false
            isShrinkResources = false
            signingConfig = signingConfigs.findByName("release")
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
    }

    lint {
        abortOnError = true
        checkReleaseBuilds = false
    }
}

detekt {
    buildUponDefaultConfig = true
    config.setFrom(files("$rootDir/config/detekt/detekt.yml"))
}

dependencies {
    implementation(project(":detector"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.google.material)

    testImplementation(libs.junit)
}

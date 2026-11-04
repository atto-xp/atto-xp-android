plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val axpApp = providers.gradleProperty("axpApp").getOrElse("counter")
val axpGuest = providers.gradleProperty("axpGuestLl").orNull
val axpSmokeC = providers.gradleProperty("axpSmokeC").orNull

android {
    namespace = "org.attoxp.android"
    compileSdk = 34
    providers.environmentVariable("AXP_NDK_VERSION").orNull?.let { ndkVersion = it }

    defaultConfig {
        applicationId = "org.attoxp.android.app"
        minSdk = 24
        targetSdk = 34
        versionCode = 1
        versionName = "0.1.0"
        ndk { abiFilters += listOf("arm64-v8a", "x86_64") }
        externalNativeBuild {
            cmake {
                val args = mutableListOf("-DAXP_APP=$axpApp")
                axpGuest?.let { args += "-DAXP_GUEST_LL=$it" }
                axpSmokeC?.let { args += "-DAXP_SMOKE_C=$it" }
                arguments += args
            }
        }
    }
    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

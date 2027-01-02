plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val axpApp = providers.gradleProperty("axpApp").getOrElse("counter")
val axpGuest = providers.gradleProperty("axpGuestLl").orNull
// An app that is an Atto process: see scripts/build-atto-app.sh.
val axpAttoApp = providers.gradleProperty("axpAttoApp").orNull
val axpAttoInclude = providers.gradleProperty("axpAttoInclude").orNull
val axpAbis = providers.gradleProperty("axpAbis").getOrElse("arm64-v8a,x86_64").split(",")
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
        ndk { abiFilters += axpAbis }
        externalNativeBuild {
            cmake {
                val args = mutableListOf("-DAXP_APP=$axpApp")
                axpGuest?.let { args += "-DAXP_GUEST_LL=$it" }
                axpSmokeC?.let { args += "-DAXP_SMOKE_C=$it" }
                axpAttoApp?.let { args += listOf("-DAXP_ATTO_APP=$it", "-DAXP_ATTO_INCLUDE=$axpAttoInclude") }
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

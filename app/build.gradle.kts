// Modified from BTMicFix: platform Java UI and no third-party runtime dependencies.
plugins { id("com.android.application") }

// Updates and downloads come from this site only. Overridden with a local server in update tests.
val siteUrl = providers.gradleProperty("siteUrl").getOrElse("https://bt-mic-switch.vercel.app")

android {
    namespace = "com.btmicfix"
    compileSdk = 35
    defaultConfig {
        // Override only for an update to the previous privately distributed test build.
        applicationId = providers.gradleProperty("localApplicationId")
            .getOrElse("io.github.billy85276.btmicswitch")
        minSdk = 31
        targetSdk = 35
        // The override builds an "older" copy for update tests; never publish such a build.
        versionCode = providers.gradleProperty("testVersionCode").getOrElse("10").toInt()
        versionName = "1.4.0"
        resValue("string", "package_name", applicationId!!)
        buildConfigField("String", "SITE_URL", "\"$siteUrl\"")
        manifestPlaceholders["cleartext"] = siteUrl.startsWith("http://").toString()
    }
    val signingStore = System.getenv("BMR_SIGNING_STORE")
    if (!signingStore.isNullOrBlank()) {
        signingConfigs {
            create("localRelease") {
                storeFile = file(signingStore)
                storePassword = file(requireNotNull(System.getenv("BMR_SIGNING_PASSWORD_FILE")))
                    .readText().trim()
                keyAlias = "bluetooth-mic-router"
                keyPassword = storePassword
            }
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = false
            if (!signingStore.isNullOrBlank()) signingConfig = signingConfigs.getByName("localRelease")
        }
    }
    buildFeatures { buildConfig = true; resValues = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    lint {
        // SDK 35 is pinned for the verified Android 12+ sideload release.
        disable += "OldTargetApi"
        warningsAsErrors = true
    }
}

// No runtime dependencies: all application classes use the Android/Java platform.

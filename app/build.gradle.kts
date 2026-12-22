import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "app.bedtimemode"
    compileSdk = 36
    buildToolsVersion = "36.0.0"

    defaultConfig {
        // "Bedtime RW+": a fork of Bedtime Mode Reworked with its own app ID, so it installs next
        // to the original (separate settings, Do Not Disturb rule and Quick Settings tiles).
        applicationId = "io.github.shakmax26.bedtimemode"
        minSdk = 29
        targetSdk = 36
        versionCode = 14
        versionName = "1.5.1"
        // GitHub repo used for in-app update checks (owner/name).
        buildConfigField("String", "GITHUB_REPO", "\"Shakmax-26/bedtime-mode-reworked\"")
    }

    // Two stores, each with its own app ID: the GitHub release (self-updater + "Buy me a coffee")
    // and the Google Play build (Play does the updates; no donate link, no install permission).
    // The fork isn't on Google Play; the play flavor only gets an ID that can't clash with the
    // original's Play app.
    flavorDimensions += "store"
    productFlavors {
        create("github") {
            dimension = "store"
            buildConfigField("boolean", "SELF_UPDATE", "true")
            buildConfigField("boolean", "DONATE", "true")
        }
        create("play") {
            dimension = "store"
            applicationId = "io.github.shakmax26.bedtimemode.play"
            buildConfigField("boolean", "SELF_UPDATE", "false")
            buildConfigField("boolean", "DONATE", "false")
        }
    }

    // Release signing comes from keystore.properties (never committed). Every published APK
    // must be signed with the same key or in-app updates will be rejected by Android.
    // The Play build is signed with a separate upload key (play.* entries); Google re-signs it.
    val keystoreProps = rootProject.file("keystore.properties")
    signingConfigs {
        if (keystoreProps.exists()) {
            val props = Properties().apply { keystoreProps.inputStream().use { load(it) } }
            create("release") {
                storeFile = file(props.getProperty("storeFile"))
                storePassword = props.getProperty("storePassword")
                keyAlias = props.getProperty("keyAlias")
                keyPassword = props.getProperty("keyPassword")
            }
            if (props.getProperty("play.storeFile") != null) create("playUpload") {
                storeFile = file(props.getProperty("play.storeFile"))
                storePassword = props.getProperty("play.storePassword")
                keyAlias = props.getProperty("play.keyAlias")
                keyPassword = props.getProperty("play.keyPassword")
            }
        }
    }

    buildTypes {
        // Test builds install as a separate app ("Bedtime RW+ Debug") so the real one and its
        // settings are never touched.
        debug {
            applicationIdSuffix = ".debug"
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
        }
    }
    // Release signing per store (a build type's signingConfig would override these; debug keeps
    // the debug key).
    val fallback = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
    productFlavors.getByName("github").signingConfig = fallback
    productFlavors.getByName("play").signingConfig = signingConfigs.findByName("playUpload") ?: fallback
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    // Plain JVM tests for the schedule / engine logic; Android calls (Log etc.) return defaults.
    testOptions {
        unitTests.isReturnDefaultValues = true
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.compose.ui:ui-tooling-preview")
    debugImplementation("androidx.compose.ui:ui-tooling")
    testImplementation("junit:junit:4.13.2")
    // The real org.json for JVM tests (android.jar only has stubs that return nothing).
    testImplementation("org.json:json:20240303")
}

import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

// Release signing (docs/RELEASE_SIGNING.md). Credentials never live in git: either environment variables
// BL_KEYSTORE_FILE / BL_KEYSTORE_PASSWORD / BL_KEY_ALIAS / BL_KEY_PASSWORD, or an untracked properties file
// (default ./release-keystore.properties, or the path in BL_SIGNING_PROPERTIES) with storeFile/storePassword/keyAlias/keyPassword.
val signingProps = Properties().apply {
    val f = System.getenv("BL_SIGNING_PROPERTIES")?.let(::file) ?: rootProject.file("release-keystore.properties")
    if (f.exists()) f.inputStream().use { load(it) }
    System.getenv("BL_KEYSTORE_FILE")?.let { setProperty("storeFile", it) }
    System.getenv("BL_KEYSTORE_PASSWORD")?.let { setProperty("storePassword", it) }
    System.getenv("BL_KEY_ALIAS")?.let { setProperty("keyAlias", it) }
    System.getenv("BL_KEY_PASSWORD")?.let { setProperty("keyPassword", it) }
}

android {
    namespace = "com.buildledger.app"
    compileSdk { version = release(37) { minorApiLevel = 2 } }
    defaultConfig {
        applicationId = "com.buildledger.app"
        minSdk = 29
        targetSdk = 37
        versionCode = 12
        versionName = "2.1.5"
        testInstrumentationRunner = "com.buildledger.app.HiltTestRunner"
    }
    signingConfigs {
        if (signingProps.isNotEmpty()) {
            create("release") {
                storeFile = rootProject.file(signingProps.getProperty("storeFile"))
                storePassword = signingProps.getProperty("storePassword")
                keyAlias = signingProps.getProperty("keyAlias")
                keyPassword = signingProps.getProperty("keyPassword")
            }
        }
    }
    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
        // Device verification build: debuggable with the debug-only route shortcut, but a separate application id, so it
        // installs alongside the owner's app with its own isolated database and files. Verification never opens real records.
        create("verify") {
            initWith(getByName("debug"))
            applicationIdSuffix = ".verify"
            versionNameSuffix = "-verify"
            matchingFallbacks += listOf("debug")
        }
        release {
            // Phones only: x86/x86_64 native code (ML Kit OCR, SQLCipher) is for emulators and adds ~27 MB.
            ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfigs.findByName("release")?.let { signingConfig = it }
        }
    }
    // Same app id and key: the owner can move from one to the other and keeps all data.
    flavorDimensions += "services"
    productFlavors {
        create("offline") { dimension = "services"; isDefault = true }
        create("google") {
            dimension = "services"
            // The project's public web client id (docs/GOOGLE_SETUP.md); not a secret. Empty: the app says that sign-in isn't available.
            buildConfigField("String", "GOOGLE_CLIENT_ID", "\"${providers.gradleProperty("BL_GOOGLE_CLIENT_ID").orElse(providers.environmentVariable("BL_GOOGLE_CLIENT_ID")).getOrElse("")}\"")
        }
    }
    // Instrumentation runs against the isolated verify build, never the owner's debug install.
    testBuildType = "verify"
    testOptions { unitTests.isIncludeAndroidResources = true }
    buildFeatures { compose = true; buildConfig = true }
    androidResources { localeFilters += "en" } // English only: no translations, also not from libraries
    packaging { resources.excludes += "/META-INF/{AL2.0,LGPL2.1}" }
    // Android's own checks over all modules: above all calls that Android 10 doesn't have. `scripts/gw :app:lintOfflineRelease`
    lint { checkDependencies = true; textReport = true; htmlReport = false; xmlReport = false; textOutput = file("build/reports/lint.txt") }
}

// The production app has its own id since 2.0.0: it is signed with a new key (docs/RELEASE_SIGNING.md), so Android would never take it
// as an update of com.buildledger.app (1.0.0 to 1.2.0). Under its own id it installs beside the old app, whose records stay untouched.
androidComponents {
    onVariants(selector().withBuildType("release")) { it.applicationId.set("com.buildledger.home") }
}

dependencies {
    implementation(project(":core:common"))
    implementation(project(":core:model"))
    implementation(project(":core:data"))
    implementation(project(":core:database"))
    implementation(project(":core:security"))
    implementation(project(":core:backup"))
    implementation(project(":core:reporting"))
    implementation(project(":core:designsystem"))
    implementation(project(":core:ui"))
    implementation(project(":core:navigation"))
    "googleImplementation"(project(":core:google"))
    listOf(
        "onboarding", "dashboard", "projects", "work", "workforce", "ledger", "expenses",
        "calculators", "tiles", "materials", "site", "vault", "importer", "reports", "settings", "plan",
    ).forEach { implementation(project(":feature:$it")) }

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.splashscreen)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.process)
    implementation(libs.androidx.hilt.navigation.compose)
    implementation(libs.androidx.hilt.work)
    ksp(libs.androidx.hilt.compiler)
    implementation(libs.androidx.work.runtime)
    implementation(libs.androidx.biometric)
    implementation(libs.androidx.profileinstaller)
    implementation(libs.kotlinx.coroutines.android)

    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.ext.junit)
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.compose.ui.test.junit4)
    testImplementation(libs.compose.ui.test.manifest)
    androidTestImplementation(project(":core:testing"))
    androidTestImplementation(libs.androidx.test.core)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.rules)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.uiautomator)
    androidTestImplementation(libs.sqlcipher.android)
    androidTestImplementation(libs.hilt.android.testing)
    androidTestImplementation(platform(libs.compose.bom))
    androidTestImplementation(libs.compose.ui.test.junit4)
    kspAndroidTest(libs.hilt.compiler)
}

import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

// Copies the community printer database (printers/*.json at repo root, excluding _template.json)
// into generated assets so AssetPrinterDb reads them from assets/printers/ inside the APK.
val genPrinterAssets = layout.buildDirectory.dir("generated/printerDbAssets")
val syncPrinterDb = tasks.register<Sync>("syncPrinterDb") {
    from(rootProject.layout.projectDirectory.dir("printers")) {
        include("*.json")
        exclude("_*")
    }
    into(genPrinterAssets.map { it.dir("printers") })
}

android {
    namespace = "com.printrev.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.printrev.app"
        minSdk = 26
        targetSdk = 35
        versionCode = 11
        versionName = "0.10.0"
        vectorDrawables { useSupportLibrary = true }
    }

    sourceSets {
        getByName("main").assets.srcDir(genPrinterAssets)
    }

    // Release signing: from keystore.properties (on your PC) or from environment variables (GitHub Actions
    // secrets). Neither is in the repository. Without them the release build falls back to the debug key,
    // unless -Pprintrev.unsigned=true is passed (for F-Droid / reproducible builds).
    val keyProps = Properties().apply {
        val f = rootProject.file("keystore.properties")
        if (f.isFile) f.inputStream().use { load(it) }
    }
    fun signingValue(prop: String, env: String): String? =
        keyProps.getProperty(prop)?.takeIf { it.isNotBlank() } ?: System.getenv(env)?.takeIf { it.isNotBlank() }
    val storePath = signingValue("storeFile", "PRINTREV_KEYSTORE_FILE")
    val hasReleaseKey = storePath != null && file(storePath).isFile
    val unsignedRelease = (findProperty("printrev.unsigned") as String?)?.toBoolean() == true
    signingConfigs {
        if (hasReleaseKey) create("release") {
            storeFile = file(storePath!!)
            storePassword = signingValue("storePassword", "PRINTREV_KEYSTORE_PASSWORD")
            keyAlias = signingValue("keyAlias", "PRINTREV_KEY_ALIAS")
            keyPassword = signingValue("keyPassword", "PRINTREV_KEY_PASSWORD")
            enableV1Signing = false
            enableV2Signing = true
            enableV3Signing = true
        }
    }

    buildTypes {
        release {
            // R8 shrinks code and drops unused icons/resources: keeps the APK small.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = when {
                hasReleaseKey -> signingConfigs.getByName("release")
                unsignedRelease -> null
                else -> signingConfigs.getByName("debug")
            }
            // No git commit id inside the APK: the same source gives the same bytes (reproducible builds).
            vcsInfo { include = false }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true; buildConfig = true }
    packaging {
        // bouncycastle (inside pdfbox) carries post-quantum key tables PrintRev never uses.
        resources { excludes += setOf("META-INF/AL2.0", "META-INF/LGPL2.1", "META-INF/*.kotlin_module", "org/bouncycastle/pqc/**") }
        // The translator's native library is large; stored compressed, the download is about a third.
        jniLibs { useLegacyPackaging = true; excludes += "lib/x86/**" }
    }
    // One APK per processor type keeps the download small (most phones: arm64-v8a), plus one that runs anywhere.
    splits {
        abi {
            isEnable = true
            reset()
            include("arm64-v8a", "armeabi-v7a", "x86_64")
            isUniversalApk = true
        }
    }
    dependenciesInfo { includeInApk = false; includeInBundle = false }
    lint { abortOnError = false; checkReleaseBuilds = false }
}

dependencies {
    implementation(project(":core"))
    implementation(project(":ipp"))
    implementation(project(":scan"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.androidx.exifinterface)
    // Apache-2.0 PDF library: merge, split and reorder pages without turning them into pictures, and read their text.
    implementation(libs.pdfbox.android)
    // MIT: runs the offline translation and text-reading models on the phone.
    implementation(libs.onnxruntime.android)
    implementation(project(":translate"))
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.graphics)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons)
    debugImplementation(libs.compose.ui.tooling)
}

// Sync the printer database and run pure-Kotlin unit tests every time the app is built.
tasks.matching { it.name.startsWith("merge") && it.name.endsWith("Assets") }.configureEach { dependsOn(syncPrinterDb) }
tasks.named("preBuild") { dependsOn(syncPrinterDb, ":core:test", ":ipp:test", ":scan:test", ":translate:test") }

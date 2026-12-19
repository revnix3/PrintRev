plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
}
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
java { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
dependencies {
    api(libs.kotlinx.serialization.json)
    // The app ships onnxruntime-android, which has the same ai.onnxruntime API. Here it is only compiled against,
    // and the desktop build runs the tests.
    compileOnly(libs.onnxruntime.jvm)
    testImplementation(libs.onnxruntime.jvm)
    testImplementation(libs.junit)
}
// Tests that need downloaded models look for them in -Dprintrev.models=/path; without it they are skipped.
tasks.test { systemProperty("printrev.models", System.getProperty("printrev.models") ?: ""); systemProperty("ocr.debug", System.getProperty("ocr.debug") ?: ""); systemProperty("beams", System.getProperty("beams") ?: "3") }

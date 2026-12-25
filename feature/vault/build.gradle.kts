plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}
dependencies {
    // ReportExporter.loadPhoto: bounded, EXIF-rotated decoding for "Save as PDF" (218).
    implementation(project(":core:reporting"))
    implementation(libs.coil.compose)
    implementation(libs.androidx.activity.compose)
}

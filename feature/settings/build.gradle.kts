plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}
dependencies {
    implementation(project(":core:backup"))
    implementation(project(":core:security"))
    implementation(project(":core:reporting"))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.biometric)
}

plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}
dependencies {
    // The tile calculators (157–166, 168) reuse the generic calculator screen.
    implementation(project(":feature:calculators"))
    implementation(project(":core:reporting"))
    implementation(libs.androidx.activity.compose)
}

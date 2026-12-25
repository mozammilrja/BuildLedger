plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.serialization)
}
dependencies {
    api(libs.androidx.navigation.compose)
    api(libs.kotlinx.serialization.json)
}

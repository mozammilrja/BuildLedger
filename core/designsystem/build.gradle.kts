plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.compose)
}
dependencies {
    api(platform(libs.compose.bom))
    api(libs.compose.ui)
    api(libs.compose.foundation)
    api(libs.compose.material3)
    implementation(project(":core:common"))
    api(project(":core:model"))
}

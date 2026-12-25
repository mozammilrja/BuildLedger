plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.compose)
}
dependencies {
    api(libs.androidx.navigation.compose)
    api(project(":core:designsystem"))
    api(project(":core:model"))
    api(project(":core:finance"))
    api(project(":core:calculations"))
    implementation(project(":core:security"))
    implementation(libs.coil.compose)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.camera.core)
    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.lifecycle)
    implementation(libs.androidx.camera.view)
    implementation(libs.androidx.lifecycle.runtime.compose)
    api(libs.androidx.lifecycle.viewmodel.compose)
}

plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
    alias(libs.plugins.kotlin.serialization)
}
dependencies {
    api(project(":core:model"))
    api(project(":core:finance"))
    api(project(":core:calculations"))
    api(project(":core:parsing"))
    api(project(":core:database"))
    api(project(":core:security"))
    api(libs.androidx.datastore.preferences)
    implementation(libs.androidx.exifinterface)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.work.runtime)
    implementation(libs.androidx.hilt.work)
    ksp(libs.androidx.hilt.compiler)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.mlkit.text.recognition)
    implementation(libs.sqlcipher.android)
    testImplementation(project(":core:testing"))
}

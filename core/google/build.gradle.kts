plugins { alias(libs.plugins.android.library) }
// The only module with Google sign-in libraries. The offline build doesn't contain it.
dependencies {
    api(project(":core:backup"))
    implementation(libs.androidx.credentials)
    implementation(libs.androidx.credentials.play)
    implementation(libs.googleid)
    implementation(libs.play.services.auth)
    implementation(libs.kotlinx.coroutines.play.services)
}

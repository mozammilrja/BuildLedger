plugins { alias(libs.plugins.kotlin.jvm) }
dependencies {
    api(project(":core:model"))
    api(project(":core:cloud"))
    api(libs.junit)
    api(libs.kotlinx.coroutines.test)
}

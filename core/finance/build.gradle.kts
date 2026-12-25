plugins { alias(libs.plugins.kotlin.jvm) }
dependencies {
    api(project(":core:model"))
    testImplementation(project(":core:testing"))
}

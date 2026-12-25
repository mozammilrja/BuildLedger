import com.android.build.api.dsl.ApplicationExtension
import com.android.build.api.dsl.LibraryExtension
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.dsl.KotlinJvmProjectExtension

plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.ksp) apply false
    alias(libs.plugins.hilt) apply false
    alias(libs.plugins.room) apply false
}

/** Shared build conventions so module scripts only declare what is specific to them. */
subprojects {
    val modulePath = path
    pluginManager.withPlugin("org.jetbrains.kotlin.jvm") {
        extensions.configure<JavaPluginExtension> {
            sourceCompatibility = JavaVersion.VERSION_17
            targetCompatibility = JavaVersion.VERSION_17
        }
        extensions.configure<KotlinJvmProjectExtension> { compilerOptions { jvmTarget.set(JvmTarget.JVM_17) } }
        dependencies { "testImplementation"(libs.junit) }
        // Coverage for the pure-Kotlin logic modules (finance, calculations, parsing, model, common).
        apply(plugin = "jacoco")
        tasks.named<JacocoReport>("jacocoTestReport") {
            dependsOn(tasks.named("test"))
            reports { xml.required.set(true); html.required.set(true); csv.required.set(true) }
        }
    }
    pluginManager.withPlugin("com.android.library") {
        extensions.configure<LibraryExtension> {
            namespace = "com.buildledger." + modulePath.removePrefix(":").replace(':', '.')
            compileSdk { version = release(37) { minorApiLevel = 2 } }
            defaultConfig {
                minSdk = 31
                testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
            }
            compileOptions {
                sourceCompatibility = JavaVersion.VERSION_17
                targetCompatibility = JavaVersion.VERSION_17
            }
            testOptions { unitTests.isReturnDefaultValues = true }
        }
        dependencies {
            "testImplementation"(libs.junit)
            "testImplementation"(libs.kotlinx.coroutines.test)
            "androidTestImplementation"(libs.androidx.test.runner)
            "androidTestImplementation"(libs.androidx.test.ext.junit)
            "androidTestImplementation"(libs.kotlinx.coroutines.test)
        }
    }
    pluginManager.withPlugin("com.android.application") {
        extensions.configure<ApplicationExtension> {
            compileOptions {
                sourceCompatibility = JavaVersion.VERSION_17
                targetCompatibility = JavaVersion.VERSION_17
            }
        }
    }
    pluginManager.withPlugin("org.jetbrains.kotlin.plugin.compose") {
        dependencies {
            "implementation"(platform(libs.compose.bom))
            "implementation"(libs.compose.ui)
            "implementation"(libs.compose.foundation)
            "implementation"(libs.compose.material3)
            "implementation"(libs.compose.ui.tooling.preview)
            "debugImplementation"(libs.compose.ui.tooling)
            "androidTestImplementation"(platform(libs.compose.bom))
            "androidTestImplementation"(libs.compose.ui.test.junit4)
            "debugImplementation"(libs.compose.ui.test.manifest)
        }
    }
    pluginManager.withPlugin("com.google.dagger.hilt.android") {
        dependencies {
            "implementation"(libs.hilt.android)
            "ksp"(libs.hilt.compiler)
        }
    }
    // Every feature module gets the same foundation: design system, shared UI, navigation and data.
    if (modulePath.startsWith(":feature:")) {
        pluginManager.withPlugin("com.android.library") {
            dependencies {
                "implementation"(project(":core:common"))
                "implementation"(project(":core:model"))
                "implementation"(project(":core:finance"))
                "implementation"(project(":core:data"))
                "implementation"(project(":core:designsystem"))
                "implementation"(project(":core:ui"))
                "implementation"(project(":core:navigation"))
                "implementation"(libs.androidx.navigation.compose)
                "implementation"(libs.androidx.lifecycle.runtime.compose)
                "implementation"(libs.androidx.lifecycle.viewmodel.compose)
                "implementation"(libs.androidx.hilt.navigation.compose)
                "implementation"(libs.kotlinx.coroutines.android)
                "testImplementation"(project(":core:testing"))
                "testImplementation"(libs.turbine)
            }
        }
    }
}

/** Fails the build when code uses a Material Symbols icon that isn't in the bundled subset (would render blank). */
val checkIcons by tasks.registering(Exec::class) {
    group = "verification"
    description = "Checks that every icon used in code exists in the bundled Material Symbols subset"
    commandLine("python3", "-I", "${rootDir}/scripts/check_icons.py")
    outputs.upToDateWhen { false }
}
project(":app") { tasks.matching { it.name == "preBuild" }.configureEach { dependsOn(checkIcons) } }

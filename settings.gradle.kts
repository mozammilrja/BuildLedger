pluginManagement {
    repositories { google(); mavenCentral(); gradlePluginPortal() }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories { google(); mavenCentral() }
}
rootProject.name = "BuildLedger"

include(":app")
// Pure Kotlin (JVM) modules: no Android dependency, fast unit tests.
listOf("common", "model", "finance", "calculations", "parsing", "testing", "cloud").forEach { include(":core:$it") }
// Android library modules.
listOf("database", "data", "security", "backup", "reporting", "designsystem", "ui", "navigation", "google").forEach { include(":core:$it") }
// Feature modules (grouped by design module; see docs/ARCHITECTURE.md).
listOf(
    "onboarding", "dashboard", "projects", "work", "workforce", "ledger", "expenses",
    "calculators", "tiles", "materials", "site", "vault", "importer", "reports", "settings", "plan",
).forEach { include(":feature:$it") }

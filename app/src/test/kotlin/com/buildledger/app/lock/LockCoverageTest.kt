package com.buildledger.app.lock

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Every place that can open a window of its own must hide it while the app is locked. */
class LockCoverageTest {
    private val root = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "settings.gradle.kts").exists() }
    private val sources = listOf("app", "core", "feature").flatMap { File(root, it).walkTopDown().filter { f ->
        f.extension == "kt" && "/src/main/" in f.path && "/build/" !in f.path }.toList() }
    private val opensWindow = Regex("""(?<![\w.])(Dialog|AlertDialog|BasicAlertDialog|DatePickerDialog|TimePickerDialog|ModalBottomSheet|Popup|DropdownMenu|ExposedDropdownMenu|dialog(<\w+>)?|bottomSheet(<\w+>)?|Toast\.makeText)\s*\(""")

    @Test fun onlyLockAwareComponentsOpenWindows() {
        assertTrue(sources.size > 100)
        val found = sources.filter { f -> f.readLines().any { l -> opensWindow.containsMatchIn(l.substringBefore("//")) && !l.trimStart().startsWith("*") && !l.trimStart().startsWith("/*") } }.map { it.name }.toSet()
        // The lock itself, the design system's dialog / sheet / date picker, and the navigation dialog helper.
        assertEquals(setOf("MainActivity.kt", "Feedback.kt", "Inputs.kt", "LockAwareDialog.kt"), found)
    }

    @Test fun onlyOneActivity_andNoWidgetOrOverlay() {
        val manifests = File(root, "app/src").walkTopDown().filter { it.name == "AndroidManifest.xml" }.joinToString { it.readText() }
        assertEquals(1, Regex("<activity\\b").findAll(manifests).count())
        assertTrue("APPWIDGET" !in manifests && "SYSTEM_ALERT_WINDOW" !in manifests)
    }
}

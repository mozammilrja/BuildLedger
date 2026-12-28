package com.buildledger.app

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.view.PixelCopy
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.view.inspector.WindowInspector
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import com.buildledger.core.data.prefs.UserPreferencesRepository
import com.buildledger.core.model.ThemePreference
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import javax.inject.Inject

/**
 * Opens every screen with the sample house and photographs it, to be looked through afterwards. The pictures are taken from inside: only this app's own windows
 * are copied, so no status bar, notification or other app can ever be in them. Runs only when asked for:
 * `am instrument -w -e class com.buildledger.app.GalleryTest -e gallery light|dark [-e fresh yes] …`. The result is in files/gallery/<theme>; a second run goes
 * on where an interrupted one stopped.
 */
@HiltAndroidTest
@RunWith(AndroidJUnit4::class)
class GalleryTest {
    @get:Rule(order = 0) val hilt = HiltAndroidRule(this)
    @get:Rule(order = 1) val ui = createEmptyComposeRule()
    @Inject lateinit var prefs: UserPreferencesRepository
    @Inject lateinit var sample: SampleHouse
    private val inst = InstrumentationRegistry.getInstrumentation()

    private fun texts(n: SemanticsNode, to: MutableList<String>) { n.config.getOrNull(SemanticsProperties.ContentDescription)?.filter { it in WAITING }?.let { to += it }; n.config.getOrNull(SemanticsProperties.Text)?.forEach { to += it.text }; n.config.getOrNull(SemanticsProperties.EditableText)?.let { to += it.text }; n.children.forEach { texts(it, to) } }

    /** Not a test: leaves the complete sample house in the test app, for a person to look at and try. `-e example yes` */
    @Test fun leaveTheSampleHouse() { assumeTrue("only when asked for", InstrumentationRegistry.getArguments().getString("example") == "yes"); hilt.inject(); runBlocking { sample.settings(); sample.build(); sample.addCosts() } }

    @Test @SdkSuppress(minSdkVersion = 34) fun everyScreen() {
        val a = InstrumentationRegistry.getArguments(); val theme = a.getString("gallery"); assumeTrue("only when asked for", theme != null)
        val dir = File(inst.targetContext.filesDir, "gallery/$theme"); if (a.getString("fresh") == "yes") dir.deleteRecursively(); dir.mkdirs(); val index = File(dir, "index.txt"); val done = if (index.exists()) index.readLines().map { it.substringBefore('|') }.toSet() else emptySet()
        hilt.inject(); val was = runBlocking { prefs.current().theme }; val problems = ArrayList<String>()
        try {
            // `-e first yes`: wages recorded without the worker, as the first versions did.
            runBlocking { sample.build(); if (a.getString("first") == "yes") sample.asInTheFirstVersions(); prefs.setTheme(if (theme == "dark") ThemePreference.DARK else ThemePreference.LIGHT) }
            val ctx = ApplicationProvider.getApplicationContext<Context>(); fun intent(r: kotlin.reflect.KClass<*>) = Intent(ctx, MainActivity::class.java).putExtra("bl_route", r.simpleName).putExtra("bl_args", sample.args(r))
            var costs = false; val only = a.getString("only")?.split(',')
            ActivityScenario.launch<MainActivity>(intent(SampleHouse.ROUTES.first())).use { scenario ->
                for (r in SampleHouse.ROUTES) {
                    val name = r.simpleName!!; if (name in done || only != null && name.take(4) !in only) continue
                    if (!costs && name >= SampleHouse.COSTS_FROM) { runBlocking { sample.addCosts() }; costs = true }
                    val rows = sample.changes(); scenario.onActivity { it.startActivity(intent(r)) }
                    // Photos are decrypted and lists loaded in the background; the picture is taken when nothing moves any more.
                    Thread.sleep(250); runCatching { ui.waitForIdle() }; Thread.sleep(250); ui.untilLoaded(); runCatching { ui.waitForIdle() }
                    var roots = ui.onAllNodes(isRoot()).fetchSemanticsNodes(atLeastOneRootRequired = false); val words = ArrayList<String>(); roots.forEach { texts(it, words) }; val since = System.nanoTime()
                    // Reports and drawings are made while one waits.
                    while (words.any { w -> WAITING.any { it in w } } && System.nanoTime() - since < 8_000_000_000) { Thread.sleep(100); roots = ui.onAllNodes(isRoot()).fetchSemanticsNodes(atLeastOneRootRequired = false); words.clear(); roots.forEach { texts(it, words) } }
                    val waited = (System.nanoTime() - since) / 1_000_000; if (waited > 100) Thread.sleep(200); if (words.any { w -> WAITING.any { it in w } }) problems += "$name is still at work after 8 s"
                    val (b, bar) = WindowPictures(inst).picture(); File(dir, "$name.jpg").outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 88, it) }
                    if (words.size < 2) problems += "$name shows nothing"; words.firstOrNull { "Not here any more" in it || "went wrong" in it }?.let { problems += "$name: $it" }
                    index.appendText("$name|windows ${roots.size}|bar $bar|texts ${words.size}|written ${sample.changes() - rows}|waited $waited ms|${words.take(6).joinToString(" / ") { it.replace('\n', ' ').take(40) }}\n")
                }
            }
        } finally { runBlocking { sample.remove(); prefs.setTheme(was) } }
        assertTrue(problems.joinToString("\n"), problems.isEmpty())
        if (a.getString("only") == null) assertEquals("pictures", SampleHouse.ROUTES.size, dir.listFiles { f -> f.extension == "jpg" }!!.size)
    }

    private companion object { val WAITING = listOf("Building report", "Rendering", "Loading") }
}

/** Takes the pictures. In a class of its own, because Android 10 to 13 can't even load one that mentions what this needs. */
@androidx.annotation.RequiresApi(34)
private class WindowPictures(private val inst: android.app.Instrumentation) {
    private val worker = Executors.newSingleThreadExecutor()
    private fun <T> onMain(block: () -> T): T { var r: Result<T>? = null; inst.runOnMainSync { r = runCatching(block) }; return r!!.getOrThrow() }

    /** The app's windows as they lie on top of each other, half size. */
    fun picture(): Pair<Bitmap, Int> {
        val views = onMain { WindowInspector.getGlobalWindowViews().filter { it.isAttachedToWindow && it.isShown && it.width > 0 && it.height > 0 } }; var out: Bitmap? = null; var bar = 0
        for (v: View in views) {
            val got = CompletableFuture<PixelCopy.Result>(); PixelCopy.request(PixelCopy.Request.Builder.ofWindow(v).build(), worker) { got.complete(it) }; val r = got.get(5, TimeUnit.SECONDS); check(r.status == PixelCopy.SUCCESS) { "no picture of a window: ${r.status}" }
            val copy = r.bitmap.copy(Bitmap.Config.ARGB_8888, false); val at = IntArray(2); val params = onMain { v.getLocationOnScreen(at); v.layoutParams as? WindowManager.LayoutParams }
            val whole = out ?: onMain { bar = v.rootWindowInsets?.getInsets(WindowInsets.Type.statusBars())?.top ?: 0; Bitmap.createBitmap(at[0] + v.width, at[1] + v.height, Bitmap.Config.ARGB_8888) }.also { out = it }
            Canvas(whole).run {
                if (params != null && params.flags and WindowManager.LayoutParams.FLAG_DIM_BEHIND != 0) drawColor(Color.argb((params.dimAmount * 255).toInt(), 0, 0, 0))
                // A window's surface is larger than its view by the room for its shadow.
                drawBitmap(copy, at[0] - (copy.width - v.width) / 2f, at[1] - (copy.height - v.height) / 2f, null)
            }
        }
        val b = checkNotNull(out) { "no window" }; return Bitmap.createScaledBitmap(b, b.width / 2, b.height / 2, true) to bar / 2
    }
}

package com.buildledger.app

import android.app.Activity
import android.app.Instrumentation
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.style.Hyphens
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.buildledger.core.data.prefs.UserPreferencesRepository
import com.buildledger.core.designsystem.component.dividedAt
import com.buildledger.core.security.PinHasher
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import javax.inject.Inject
import kotlin.math.min

/**
 * Every screen, and with `-e windows yes` every window that opens from it, on the size of display it finds: small and large phones, foldables, tablets, upright and sideways, large
 * system text. Nothing may be broken in the middle of a word, cut off, beyond the edge, out of reach, on top of something else or too small to touch. The sizes are set from outside:
 * scripts/emulator_devices.sh. Runs only when asked for: `-e device <name> [-e range S001-S060] [-e windows yes|known]`. `yes` presses every button to find the windows and writes them down;
 * `known` opens those, which takes a third of the time.
 */
@HiltAndroidTest
@RunWith(AndroidJUnit4::class)
class EveryDeviceTest {
    @get:Rule(order = 0) val hilt = HiltAndroidRule(this)
    @get:Rule(order = 1) val ui = createEmptyComposeRule()
    @Inject lateinit var sample: SampleHouse
    @Inject lateinit var prefs: UserPreferencesRepository
    private val inst = InstrumentationRegistry.getInstrumentation(); private val ctx = ApplicationProvider.getApplicationContext<Context>(); private val args = InstrumentationRegistry.getArguments()
    private val density get() = ctx.resources.displayMetrics.density

    private fun words(n: SemanticsNode): String = (n.config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString() ?: n.config.getOrNull(SemanticsProperties.Text)?.joinToString { it.text } ?: n.config.getOrNull(SemanticsProperties.EditableText)?.text).orEmpty().ifEmpty { n.children.firstNotNullOfOrNull { words(it).ifEmpty { null } }.orEmpty() }
    private fun each(n: SemanticsNode, above: List<SemanticsNode> = emptyList(), f: (SemanticsNode, List<SemanticsNode>) -> Unit) { if (!n.layoutInfo.isPlaced) return; f(n, above); n.children.forEach { each(it, above + n, f) } }
    private fun sideways(above: List<SemanticsNode>) = above.any { it.config.contains(SemanticsProperties.HorizontalScrollAxisRange) }
    private fun scrolls(above: List<SemanticsNode>) = above.any { it.config.contains(SemanticsProperties.VerticalScrollAxisRange) }
    /** Codes, addresses and checksums have no place where they could be divided. */
    private fun unbreakable(text: String, at: Int): Boolean { var a = at; var b = at; while (a > 0 && !text[a - 1].isWhitespace()) a--; while (b < text.length && !text[b].isWhitespace()) b++; return b - a > 22 }

    private fun wrong(front: Boolean): Set<String> { val out = sortedSetOf<String>()
        fun roots(whole: Boolean) = ui.onAllNodes(isRoot(), useUnmergedTree = whole).fetchSemanticsNodes(atLeastOneRootRequired = false).let { if (front) it.takeLast(1) else it }
        val all = roots(true); val merged = roots(false)
        ui.runOnIdle {
            for (root in all) { val w = root.size.width; val h = root.size.height; val texts = ArrayList<SemanticsNode>()
                each(root) { n, above -> val t = words(n).take(40); val shown = n.boundsInRoot; val x = n.positionInRoot.x; val y = n.positionInRoot.y
                    val own = n.config.contains(SemanticsProperties.Text) || n.config.contains(SemanticsProperties.EditableText) || n.config.contains(SemanticsActions.OnClick)
                    if (own && !sideways(above) && (x < -1.5f || x + n.size.width > w + 1.5f)) out += "beyond the edge: '$t' ${(x / density).toInt()}..${((x + n.size.width) / density).toInt()} of ${(w / density).toInt()}"
                    // On a tablet a line, a card or a button across everything is hard to read and looks lost.
                    if (own && !sideways(above) && n.size.width > 800 * density && !whole(n, root)) out += "too wide: '$t' ${(n.size.width / density).toInt()} dp"
                    if (own && !scrolls(above) && !sideways(above) && (y + n.size.height > h + 1.5f)) out += "out of reach: '$t' ends at ${((y + n.size.height) / density).toInt()} of ${(h / density).toInt()}"
                    n.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.let { get -> val l = ArrayList<TextLayoutResult>(); get(l); l.firstOrNull()?.let { r -> val s = r.layoutInput.text.text; val icon = s.any { it in '\uE000'..'\uF8FF' }
                        // Where long words are hyphenated, a line may end inside one of letters.
                        if (!icon) r.dividedAt()?.let { e -> if (!unbreakable(s, e) && !(r.layoutInput.style.hyphens == Hyphens.Auto && s[e].isLetter() && s[e - 1].isLetter())) out += "broken word: '${s.substring(maxOf(0, e - 12), e)}|${s.substring(e, min(s.length, e + 8))}'" }
                        val cut = r.lineCount > 0 && (r.isLineEllipsized(r.lineCount - 1) || !sideways(above) && (0 until r.lineCount).any { r.getLineRight(it) - r.getLineLeft(it) > n.size.width + 2 * density })
                        if (cut && !icon && !n.config.contains(SemanticsProperties.EditableText) && (s.length < 24 || '₹' in s && s.length < 40)) out += "cut off: '${s.take(40)}'" } }
                    if (n.config.contains(SemanticsProperties.Text) && shown.width > 2 && shown.height > 2) texts += n }
                for (i in texts.indices) for (j in i + 1 until texts.size) { val a = texts[i].boundsInRoot; val b = texts[j].boundsInRoot; val o = a.intersect(b); if (o.width > 3 * density && o.height > 5 * density && words(texts[i]) != words(texts[j])) out += "text on text: '${words(texts[i]).take(24)}' and '${words(texts[j]).take(24)}'" }
                // Two texts next to each other need a gap, or they read as one word. What counts is where the letters of each line begin and end.
                // Only lines that can be seen: what has been scrolled behind a bar touches nothing.
                val lines = texts.flatMap { n -> val l = ArrayList<TextLayoutResult>(); n.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(l); l.firstOrNull()?.let { r -> (0 until r.lineCount).filter { r.getLineRight(it) > r.getLineLeft(it) }.map { i -> val s = r.layoutInput.text.text.substring(r.getLineStart(i), r.getLineEnd(i, visibleEnd = false)).trim('\n')
                    Triple(n, s, Rect(n.positionInRoot.x + r.getLineLeft(i), n.positionInRoot.y + r.getLineTop(i), n.positionInRoot.x + r.getLineRight(i), n.positionInRoot.y + r.getLineBottom(i))) }.filter { (_, _, b) -> b.intersect(n.boundsInRoot).let { v -> v.width > b.width * 0.9f && v.height > b.height * 0.7f } } }.orEmpty() }
                for ((n, a, p) in lines) for ((m, b, q) in lines) { val gap = q.left - p.right; if (n.id != m.id && gap > -3 * density && gap < 3 * density && !a.last().isWhitespace() && !b.first().isWhitespace() && min(p.bottom, q.bottom) - maxOf(p.top, q.top) > 5 * density) out += "no gap: '${a.takeLast(24)}' and '${b.take(24)}'" }
                // A list has to show something: at least two rows' height. Where nothing has to be scrolled because everything is there, it doesn't matter.
                val room = buildList { each(root) { n, _ -> n.config.getOrNull(SemanticsProperties.VerticalScrollAxisRange)?.let { if (it.maxValue() > 0f) add(n.boundsInRoot.height) } } }.maxOrNull(); if (room != null && room / density < 96) out += "only ${(room / density).toInt()} dp to read"
            }
            // A month has seven days next to each other. On a phone narrower than Android's calendar they can't be 48 dp each.
            val calendar = merged.any { r -> var is7 = false; each(r) { n, _ -> if (words(n) == "Change to next month") is7 = true }; is7 } && merged.any { it.size.width / density < 368 }; val least = if (calendar) 40f else 47.5f
            for (root in merged) { val b = ArrayList<Pair<SemanticsNode, List<SemanticsNode>>>()
                each(root) { n, above -> if (n.config.getOrNull(SemanticsActions.OnClick) != null && !n.config.contains(SemanticsProperties.Disabled) && n.boundsInRoot.width > 0) { b += n to above; val t = n.touchBoundsInRoot
                    if (n.boundsInRoot.width >= n.size.width - 1 && n.boundsInRoot.height >= n.size.height - 1 && (t.width / density < least || t.height / density < least)) out += "too small: '${words(n).take(24)}' ${(t.width / density).toInt()}x${(t.height / density).toInt()}" } }
                for (i in b.indices) for (j in i + 1 until b.size) { val (p, pa) = b[i]; val (q, qa) = b[j]; if (p in qa || q in pa || whole(p, root) || whole(q, root)) continue; val o = p.boundsInRoot.intersect(q.boundsInRoot); if (o.width > 6 * density && o.height > 6 * density) out += "on top of each other: '${words(p).take(24)}' and '${words(q).take(24)}'" }
            }
        }
        return out
    }

    /** The dark area around an open window: it covers everything on purpose, and lies behind it. */
    private fun whole(n: SemanticsNode, root: SemanticsNode) = n.size.width >= root.size.width * 0.9f && n.size.height >= root.size.height * 0.8f

    /** Looks, scrolls on by most of what is visible, and looks again, down to the end. */
    private fun look(front: Boolean): Set<String> { val out = sortedSetOf<String>(); out += wrong(front)
        repeat(12) {
            val roots = ui.onAllNodes(isRoot(), useUnmergedTree = true).fetchSemanticsNodes(atLeastOneRootRequired = false).let { if (front) it.takeLast(1) else it }; var moved = false
            ui.runOnIdle { roots.forEach { r -> each(r) { n, _ -> val v = n.config.getOrNull(SemanticsProperties.VerticalScrollAxisRange); if (!moved && v != null && v.value() < v.maxValue()) { n.config.getOrNull(SemanticsActions.ScrollBy)?.action?.invoke(0f, n.boundsInRoot.height * 0.8f); moved = true } } } }
            if (!moved) return out; runCatching { ui.waitForIdle() }; Thread.sleep(30); out += wrong(front)
        }
        return out }

    private fun settle() { Thread.sleep(120); runCatching { ui.waitForIdle() }; ui.untilLoaded(); Thread.sleep(30); runCatching { ui.waitForIdle() } }
    private fun buttons() = ui.onAllNodes(isRoot()).fetchSemanticsNodes(atLeastOneRootRequired = false).flatMap { r -> buildList { each(r) { n, _ -> if (n.config.getOrNull(SemanticsActions.OnClick)?.action != null && !n.config.contains(SemanticsProperties.Disabled) && !n.config.contains(SemanticsActions.SetText)) add(n) } } }
    /** The house with the longest names, and with `-e text 150` the app's own text size, on top of Android's. */
    private fun house() = runBlocking { sample.settings(); prefs.setEase(textScale = args.getString("text")?.toInt() ?: 100); sample.build(); sample.addCosts(); sample.longNames() }
    private fun locked() = ui.onAllNodes(hasContentDescription("digits entered", substring = true)).fetchSemanticsNodes(atLeastOneRootRequired = false).isNotEmpty()
    private fun windows() = ui.onAllNodes(isRoot()).fetchSemanticsNodes(atLeastOneRootRequired = false).size

    @Test fun everyScreen_fitsThisDevice() {
        val device = args.getString("device"); assumeTrue("only when asked for", device != null); val range = args.getString("range") ?: "S002-S999"; val windows = args.getString("windows") ?: "no"; val open = windows != "no"; val list = java.io.File(inst.targetContext.filesDir, "windows.txt"); val known = if (windows == "known") list.readLines().groupBy({ it.substringBefore('\t') }, { it.substringAfter('\t') }) else emptyMap(); val seenNow = ArrayList<String>(); val found = sortedMapOf<String, MutableSet<String>>(); var looked = 0; var opened = 0; val missing = ArrayList<String>(); hilt.inject()
        val guard = object : Instrumentation.ActivityMonitor() { override fun onStartActivity(i: Intent) = if (i.isOurs()) null else Instrumentation.ActivityResult(Activity.RESULT_CANCELED, null) }; inst.addMonitor(guard)
        try {
            house(); var written = sample.changes(); val routes = SampleHouse.ROUTES.filter { r -> range.split(',').any { r.simpleName!!.take(4) in it.substringBefore('-')..it.substringAfter('-') } }
            ActivityScenario.launch<MainActivity>(Intent(ctx, MainActivity::class.java)).use { scenario ->
                for (r in routes) { val id = r.simpleName!!.take(4); fun show() { if (sample.changes() != written) { runBlocking { sample.remove() }; house() }; scenario.openAnew(ui, r, sample.args(r), quick = !open); settle(); written = sample.changes() }
                    if (windows == "known" && id !in known) continue
                    show(); looked++; if (ui.stillLoading()) found.getOrPut("still loading after 5 s") { sortedSetOf() } += id; look(false).forEach { found.getOrPut(it) { sortedSetOf() } += id }
                    fun opened(name: String, before: Int) { if (windows() > before) { opened++; seenNow += "$id\t$name"; look(true).forEach { found.getOrPut(it) { sortedSetOf() } += "$id>${name.take(22)}" } } }
                    if (windows == "known") for (name in known.getValue(id).distinct()) { show(); val before = windows(); fun button() = buttons().firstOrNull { words(it) == name }
                        if (button() == null) runCatching { ui.onNode(androidx.compose.ui.test.hasScrollToNodeAction()).performScrollToNode(hasText(name) or hasContentDescription(name)); ui.waitForIdle() }
                        val b = button() ?: run { missing += "$id>$name"; continue }; inst.runOnMainSync { b.config[SemanticsActions.OnClick].action!!() }; Thread.sleep(90); settle(); opened(name, before) }
                    else if (open) { show(); val names = buttons().map(::words); val seen = HashMap<String, Int>()
                        for ((i, name) in names.withIndex()) { if (name in LEAVE || i > 40) continue; val before = windows(); val b = buttons().getOrNull(i)?.takeIf { words(it) == name } ?: continue
                            // Of rows that are alike one is enough.
                            if (seen.merge("${b.parent?.id}|${b.size}", 1, Int::plus)!! > 1 && b.size.width > b.size.height * 3) continue
                            inst.runOnMainSync { b.config[SemanticsActions.OnClick].action!!() }; Thread.sleep(90); settle()
                            opened(name, before); show() } } }
            }
            // The lock isn't a page. It lies over every page, and all its keys have to be there at once: nobody looks for the 0 by scrolling. For four digits, for eight, and for a PIN of an earlier version.
            if ("LOCK" in range.split(',') && !open) for (digits in listOf(4, 8, 0)) { runBlocking { prefs.setAppLock(true, PinHasher.hash("48264826"), digits); prefs.setBiometric(false) }; val id = "LOCK$digits"
                ActivityScenario.launch<MainActivity>(Intent(ctx, MainActivity::class.java)).use { ui.waitUntil("the lock", 10_000) { locked() }; settle()
                    val keys = buttons().filter { words(it) in KEYS }; if (keys.size != 12 || keys.any { it.boundsInRoot.height < it.size.height - 1 || it.boundsInRoot.width < it.size.width - 1 }) found.getOrPut("keys of the lock not all visible: ${keys.filter { it.boundsInRoot.height >= it.size.height - 1 }.map(::words)}") { sortedSetOf() } += id
                    looked++; look(true).forEach { found.getOrPut(it) { sortedSetOf() } += id }
                    // Opened with the keys, then the page of the lock while it is on, and the window for another PIN.
                    if (digits == 8) { "48264826".forEach { k -> inst.runOnMainSync { buttons().first { words(it) == "$k" }.config[SemanticsActions.OnClick].action!!() }; runCatching { ui.waitForIdle() } }
                        ui.waitUntil("opened", 10_000) { !locked() }
                        it.openAnew(ui, com.buildledger.core.navigation.S255AppLockBiometrics::class, "{}"); settle(); looked++; look(false).forEach { f -> found.getOrPut(f) { sortedSetOf() } += "S255 on" }
                        ui.onNode(hasText("Change PIN")).performScrollTo(); inst.runOnMainSync { buttons().first { b -> words(b).startsWith("Change PIN") }.config[SemanticsActions.OnClick].action!!() }; ui.waitUntil("the window", 5_000) { windows() > 1 }; settle(); opened++
                        look(true).forEach { f -> found.getOrPut(f) { sortedSetOf() } += "S255>Change PIN" } } }
                runBlocking { prefs.setAppLock(false, "") } }
        } finally { inst.removeMonitor(guard); runBlocking { prefs.setAppLock(false, ""); sample.remove(); sample.settings(); prefs.setEase(textScale = 100) } }
        if (windows == "yes" && seenNow.isNotEmpty()) list.writeText(((if (list.exists()) list.readLines() else emptyList()).filter { it.substringBefore('\t') !in seenNow.map { s -> s.substringBefore('\t') } } + seenNow).joinToString("\n"))
        val report = found.entries.joinToString("\n") { (k, v) -> "$k  [${v.joinToString()}]" }; java.io.File(inst.targetContext.filesDir, "device.txt").writeText("== $device: $looked screens, $opened windows, ${found.size} findings\n$report\n${if (missing.isEmpty()) "" else "not found again: ${missing.size}: ${missing.take(30).joinToString()}"}\n"); Log.i("BLDevice", "$device: $looked screens, ${found.size} findings")
        assertTrue("$device: $looked screens, $opened windows\n$report", found.isEmpty() && looked > 0)
    }

    private companion object { val KEYS = ("0123456789".map { "$it" } + "Delete the last digit" + "Fingerprint or screen lock").toSet()
        val LEAVE = setOf("Back", "Home", "Work", "Ledger", "Tools", "More", "Restart now", "Load demo project") }
}

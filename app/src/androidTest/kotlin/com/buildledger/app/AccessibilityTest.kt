package com.buildledger.app

import android.content.Context
import android.content.Intent
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.buildledger.core.data.prefs.UserPreferencesRepository
import com.buildledger.core.navigation.ADDED_ROUTE_CLASSES
import com.buildledger.core.navigation.ALL_ROUTE_CLASSES
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import javax.inject.Inject

/**
 * Opens every screen with the sample project and looks at it the way TalkBack and a person with weak sight would: each thing that can be tapped says what
 * it is and is large enough, no icon character is read out, and with the largest text nothing is cut off sideways.
 */
@HiltAndroidTest
@RunWith(AndroidJUnit4::class)
class AccessibilityTest {
    @get:Rule(order = 0) val hilt = HiltAndroidRule(this)
    @get:Rule(order = 1) val ui = createEmptyComposeRule()
    @Inject lateinit var prefs: UserPreferencesRepository
    @Inject lateinit var sample: SampleHouse

    @Before fun setUp(): Unit = runBlocking { hilt.inject(); sample.build(); sample.addCosts() }
    @After fun tearDown(): Unit = runBlocking { sample.remove(); prefs.setEase(simple = false, textScale = 100, highContrast = false, reduceMotion = false) }

    private fun spoken(n: SemanticsNode): String {
        val own = n.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().joinToString() + n.config.getOrNull(SemanticsProperties.Text).orEmpty().joinToString { it.text } + (n.config.getOrNull(SemanticsProperties.EditableText)?.text ?: "")
        return own
    }
    private fun visit(n: SemanticsNode, f: (SemanticsNode) -> Unit) { if (!n.layoutInfo.isPlaced) return; f(n); n.children.forEach { visit(it, f) } }

    private fun audit(part: Int, large: Boolean) {
        val all = ALL_ROUTE_CLASSES + ADDED_ROUTE_CLASSES; val routes = all.chunked((all.size + PARTS - 1) / PARTS)[part]; val problems = sortedMapOf<String, MutableSet<String>>(); var looked = 0
        runBlocking { prefs.setEase(textScale = if (large) 150 else 100) }
        val ctx = ApplicationProvider.getApplicationContext<Context>(); fun intent(r: kotlin.reflect.KClass<*>) = Intent(ctx, MainActivity::class.java).putExtra("bl_route", r.simpleName).putExtra("bl_args", sample.args(r))
        val density = ctx.resources.displayMetrics.density
        ActivityScenario.launch<MainActivity>(intent(routes.first())).use { scenario ->
            for (r in routes) {
                val name = r.simpleName!!.take(4)
                if (name in SKIPPED) continue
                scenario.onActivity { it.startActivity(intent(r)) }
                Thread.sleep(150); runCatching { ui.waitForIdle() }; ui.untilLoaded()
                fun problem(kind: String, what: String) { problems.getOrPut(kind) { sortedSetOf() } += "$name $what" }
                val roots = ui.onAllNodes(isRoot()).fetchSemanticsNodes(atLeastOneRootRequired = false); if (roots.isEmpty()) { problem("empty", ""); continue }
                looked++
                // On the app's own thread, never in the middle of a layout. The next row of a long list is prepared before it is placed: it isn't on the screen and has no position yet.
                ui.runOnIdle { roots.forEach { root -> visit(root) { n ->
                    val words = spoken(n); val clickable = n.config.getOrNull(SemanticsActions.OnClick) != null && !n.config.contains(SemanticsProperties.Disabled)
                    if (words.any { it in '\uE000'..'\uF8FF' }) problem("icon read out", words.take(20))
                    val role = n.config.getOrNull(SemanticsProperties.Role)
                    if (clickable && (role == Role.Tab || role == Role.RadioButton) && n.config.getOrNull(SemanticsProperties.Selected) == null) problem("chosen or not?", words.take(24))
                    if (clickable && words.isBlank()) problem("no name", "${n.config.getOrNull(SemanticsProperties.Role)} ${n.boundsInRoot}")
                    if (clickable && n.boundsInRoot.width > 0) { val t = n.touchBoundsInRoot; val w = t.width / density; val h = t.height / density
                        // Only what is shown whole: something scrolled half away is measured too small.
                        if (n.boundsInRoot.width >= n.size.width - 1 && n.boundsInRoot.height >= n.size.height - 1 && (w < 47.5f || h < 47.5f)) problem("too small", "'${words.take(24)}' ${w.toInt()}x${h.toInt()} at ${n.boundsInRoot}") }
                    if (large) n.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.let { get -> val l = ArrayList<TextLayoutResult>(); get(l); l.firstOrNull()?.let { t -> if (t.lineCount == 1 && t.isLineEllipsized(0) && t.layoutInput.maxLines == 1 && words.length < 24) problem("cut off", words) } }
                } } }
            }
        }
        assertTrue("looked at $looked of ${routes.size} screens\n" + problems.entries.joinToString("\n") { (k, v) -> "$k (${v.size}): ${v.joinToString("; ")}" }, problems.isEmpty() && looked >= routes.size - SKIPPED.size)
    }
    @Test fun normalText_1() = audit(0, false)
    @Test fun normalText_2() = audit(1, false)
    @Test fun normalText_3() = audit(2, false)
    @Test fun normalText_4() = audit(3, false)
    @Test fun largestText_1() = audit(0, true)
    @Test fun largestText_2() = audit(1, true)
    @Test fun largestText_3() = audit(2, true)
    @Test fun largestText_4() = audit(3, true)

    private companion object { const val PARTS = 4
        /** The splash screen leaves by itself. */
        val SKIPPED = setOf("S001") }
}

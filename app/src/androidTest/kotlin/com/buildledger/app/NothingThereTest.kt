package com.buildledger.app

import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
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
 * Pages show the shape of their contents until the records are read. Where there are none, because nothing was ever entered or because somebody removed them, nothing would come: every
 * page has to say so instead of waiting for ever, and none may close the app.
 */
@HiltAndroidTest
@RunWith(AndroidJUnit4::class)
class NothingThereTest {
    @get:Rule(order = 0) val hilt = HiltAndroidRule(this)
    @get:Rule(order = 1) val ui = createEmptyComposeRule()
    @Inject lateinit var sample: SampleHouse
    @Before fun setUp() = hilt.inject()
    @After fun tearDown(): Unit = runBlocking { sample.remove(); sample.settings() }

    private fun words(n: SemanticsNode): Int = n.config.getOrNull(SemanticsProperties.Text).orEmpty().sumOf { it.text.length } + n.children.sumOf(::words)
    private fun open(args: Map<kotlin.reflect.KClass<*>, String>) { val waiting = ArrayList<String>(); val blank = ArrayList<String>()
        ActivityScenario.launch(MainActivity::class.java).use { app -> for (r in SampleHouse.ROUTES) { app.openAnew(ui, r, args.getValue(r), quick = true); Thread.sleep(60); runCatching { ui.waitForIdle() }; ui.untilLoaded(1_500)
            // The page of one room or one building waits a little longer before it says that it is gone.
            if (ui.stillLoading()) { ui.mainClock.advanceTimeBy(8_000); ui.waitForIdle() }; if (ui.stillLoading()) waiting += r.simpleName!!
            if (ui.onAllNodes(isRoot()).fetchSemanticsNodes(atLeastOneRootRequired = false).sumOf(::words) < 8) blank += r.simpleName!! } }
        assertTrue("waiting for ever: $waiting, blank: $blank", waiting.isEmpty() && blank.isEmpty())
    }
    private fun args() = SampleHouse.ROUTES.associateWith(sample::args)

    @Test fun nothingWasEverEntered(): Unit = runBlocking { sample.settings(); sample.build(); sample.addCosts(); val old = args(); sample.remove(); open(old) }
    @Test fun theRecordsWereRemoved_butThereIsAProject(): Unit = runBlocking { sample.settings(); sample.build(); sample.addCosts(); val old = args(); sample.remove(); sample.build(); open(old) }
}

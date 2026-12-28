package com.buildledger.core.designsystem

import androidx.compose.material3.SnackbarHostState
import com.buildledger.core.designsystem.component.sayNow
import com.buildledger.core.designsystem.component.saysAtOnce
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * A message is on the screen as soon as it is said. Nobody takes one away here, as on a phone whose owner has asked Android for more time to read:
 * the owner's phone still said "App lock is on" when the PIN had just been typed wrong (27/12/2026).
 */
class MessagesTest {
    private val host = SnackbarHostState()
    private suspend fun shows(text: String) = withTimeout(2_000) { while (host.currentSnackbarData?.visuals?.message != text) { yield(); delay(1) } }

    @Test fun theNewestMessage_takesThePlaceOfTheOneBefore(): Unit = runBlocking {
        val messages = MutableSharedFlow<String>(extraBufferCapacity = 4); val page = launch { host.saysAtOnce(messages) }; while (messages.subscriptionCount.value == 0) yield()
        for (text in listOf("The two PINs don't match", "Use 4 digits", "App lock is on", "The current PIN is wrong", "The current PIN is wrong")) { messages.emit(text); shows(text) }
        // The last one counts, however fast they come.
        messages.tryEmit("one"); messages.tryEmit("two"); messages.tryEmit("three"); shows("three"); delay(50); assertEquals("three", host.currentSnackbarData?.visuals?.message)
        host.currentSnackbarData?.dismiss(); delay(50); assertNull("nothing old comes back", host.currentSnackbarData); page.cancel()
    }

    @Test fun aSingleMessage_makesTheOneBeforeGo(): Unit = runBlocking {
        val said = listOf("Photo saved", "No app can open this", "Document saved").map { text -> launch { host.sayNow(text) }.also { shows(text) } }
        host.currentSnackbarData?.dismiss(); withTimeout(2_000) { said.forEach { it.join() } }; assertNull(host.currentSnackbarData)
    }
}

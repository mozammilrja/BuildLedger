package com.buildledger.core.designsystem.component

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import com.buildledger.core.designsystem.BlTheme
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest

/** The messages of the screens that are there, the front one last. */
private val hosts = mutableStateListOf<SnackbarHostState>()

/** Shows what is said as soon as it is said, in the place of the message before. Otherwise somebody who has corrected a mistake goes on reading about it, for as long as Android shows a message to them. */
@Composable
fun BlMessages(messages: Flow<String>, host: SnackbarHostState) = LaunchedEffect(messages, host) { host.saysAtOnce(messages) }

internal suspend fun SnackbarHostState.saysAtOnce(messages: Flow<String>) = messages.collectLatest { showSnackbar(it) }

/** The same for a single message: the one before makes room. */
suspend fun SnackbarHostState.sayNow(text: String) { currentSnackbarData?.dismiss(); showSnackbar(text) }

/** A screen shows the messages of [host] at its lower edge. A sheet or dialog lies over that place, so [BlWindowMessage] shows them in it as well. */
@Composable
fun BlSpeaks(host: SnackbarHostState) = DisposableEffect(host) { hosts += host; onDispose { hosts -= host } }

/** What the screen underneath is saying at the moment, for example why something couldn't be saved. */
@Composable
internal fun BlWindowMessage(modifier: Modifier = Modifier) {
    val said = hosts.lastOrNull()?.currentSnackbarData?.visuals?.message ?: return
    BlText(said, BlTheme.type.bodyMd, modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }, color = BlTheme.colors.warning)
}

package com.buildledger.core.designsystem.component

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import com.buildledger.core.designsystem.BlTheme

/** The messages of the screens that are there, the front one last. */
private val hosts = mutableStateListOf<SnackbarHostState>()

/** A screen shows the messages of [host] at its lower edge. A sheet or dialog lies over that place, so [BlWindowMessage] shows them in it as well. */
@Composable
fun BlSpeaks(host: SnackbarHostState) = DisposableEffect(host) { hosts += host; onDispose { hosts -= host } }

/** What the screen underneath is saying at the moment, for example why something couldn't be saved. */
@Composable
internal fun BlWindowMessage(modifier: Modifier = Modifier) {
    val said = hosts.lastOrNull()?.currentSnackbarData?.visuals?.message ?: return
    BlText(said, BlTheme.type.bodyMd, modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }, color = BlTheme.colors.warning)
}

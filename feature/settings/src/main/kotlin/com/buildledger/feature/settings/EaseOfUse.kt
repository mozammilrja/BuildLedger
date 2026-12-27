package com.buildledger.feature.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.buildledger.core.ui.VoiceEngines
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavController
import com.buildledger.core.data.prefs.UserPreferencesRepository
import com.buildledger.core.designsystem.BlTheme
import com.buildledger.core.designsystem.component.BlCard
import com.buildledger.core.designsystem.component.BlIcon
import com.buildledger.core.designsystem.component.BlInfoNote
import com.buildledger.core.designsystem.component.BlOverline
import com.buildledger.core.designsystem.component.BlScreen
import com.buildledger.core.designsystem.component.BlSwitchRow
import com.buildledger.core.designsystem.component.BlText
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import androidx.compose.ui.unit.dp
import javax.inject.Inject

@HiltViewModel
class EaseViewModel @Inject constructor(private val prefs: UserPreferencesRepository) : ViewModel() {
    val settings = prefs.preferences.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    fun voice(on: Boolean) = viewModelScope.launch { prefs.setVoiceEntry(on) }
    fun set(simple: Boolean? = null, textScale: Int? = null, highContrast: Boolean? = null, reduceMotion: Boolean? = null) = viewModelScope.launch { prefs.setEase(simple, textScale, highContrast, reduceMotion) }
}

/** 268 — Simple or Advanced Mode, text size, contrast, movement. */
@Composable
fun EaseOfUseScreen(nav: NavController, vm: EaseViewModel = hiltViewModel()) {
    val settings by vm.settings.collectAsStateWithLifecycle(); val context = LocalContext.current
    BlScreen(stringResource(R.string.ease_title), subtitle = stringResource(R.string.ease_subtitle), onBack = { nav.popBackStack() }, loading = settings == null) {
        val s = settings ?: return@BlScreen
        BlOverline(stringResource(R.string.ease_mode))
        Choice(stringResource(R.string.ease_simple), stringResource(R.string.ease_simple_hint), s.simpleMode) { vm.set(simple = true) }
        Choice(stringResource(R.string.ease_advanced), stringResource(R.string.ease_advanced_hint), !s.simpleMode) { vm.set(simple = false) }
        BlInfoNote(stringResource(R.string.ease_same))
        BlOverline(stringResource(R.string.ease_text))
        BlCard(Modifier.fillMaxWidth()) {
            BlText(stringResource(R.string.ease_text_sample), BlTheme.type.titleMd)
            BlText(stringResource(R.string.ease_text_hint), BlTheme.type.bodySm, color = BlTheme.colors.onSurfaceSecondary)
        }
        listOf(100 to R.string.ease_text_normal, 115 to R.string.ease_text_large, 130 to R.string.ease_text_larger, 150 to R.string.ease_text_largest).forEach { (v, label) -> Choice(stringResource(label), null, s.textScale == v) { vm.set(textScale = v) } }
        BlCard(Modifier.fillMaxWidth()) {
            val works = remember { VoiceEngines.current.available(context) }
            BlSwitchRow(stringResource(R.string.ease_voice), s.voiceEntry, { vm.voice(it) }, subtitle = stringResource(if (works) R.string.ease_voice_hint else R.string.ease_voice_missing), enabled = works || s.voiceEntry)
        }
        BlCard(Modifier.fillMaxWidth()) {
            BlSwitchRow(stringResource(R.string.ease_contrast), s.highContrast, { vm.set(highContrast = it) }, subtitle = stringResource(R.string.ease_contrast_hint))
            BlSwitchRow(stringResource(R.string.ease_motion), s.reduceMotion, { vm.set(reduceMotion = it) }, subtitle = stringResource(R.string.ease_motion_hint))
        }
    }
}

@Composable
private fun Choice(title: String, hint: String?, on: Boolean, choose: () -> Unit) {
    val c = BlTheme.colors
    BlCard(Modifier.fillMaxWidth(), onClick = choose, selected = on, borderColor = if (on) c.primary else c.border) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) { BlText(title, BlTheme.type.titleMd); if (hint != null) BlText(hint, BlTheme.type.bodySm, color = c.onSurfaceSecondary) }
            if (on) BlIcon("check_circle", size = 22.dp, tint = c.primary, filled = true)
        }
    }
}

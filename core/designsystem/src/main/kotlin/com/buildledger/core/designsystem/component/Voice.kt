package com.buildledger.core.designsystem.component

import androidx.compose.runtime.staticCompositionLocalOf

/** Listens and gives back what was said. Null: voice entry is off, and no field shows a microphone. The keyboard's own voice typing doesn't need it. */
fun interface VoiceEntry { fun listen(field: String, onText: (String) -> Unit) }
val LocalVoiceEntry = staticCompositionLocalOf<VoiceEntry?> { null }

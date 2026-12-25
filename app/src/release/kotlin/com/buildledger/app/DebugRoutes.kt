package com.buildledger.app

import android.content.Intent

/** Release build: the debug-only direct-screen shortcut does not exist; intent extras are ignored and nothing is logged. */
object DebugRoutes {
    @Suppress("UNUSED_PARAMETER")
    fun fromIntent(intent: Intent?): Any? = null
    @Suppress("UNUSED_PARAMETER")
    fun log(message: String, error: Boolean = false) = Unit
}

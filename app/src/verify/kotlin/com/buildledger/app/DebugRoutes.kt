package com.buildledger.app

import android.content.Intent
import com.buildledger.core.navigation.ALL_ROUTE_CLASSES
import kotlinx.serialization.InternalSerializationApi
import kotlinx.serialization.json.Json
import kotlinx.serialization.serializer

/**
 * Debug builds only: lets verification scripts open a screen directly, e.g.
 * `adb shell am start -n com.buildledger.app.debug/com.buildledger.app.MainActivity --es bl_route S031 --es bl_args '{"accountId":3}'`.
 * This file exists only in the debug source set; release builds compile the no-op in src/release.
 */
object DebugRoutes {
    const val TAG = "BLDebugRoute"
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    @OptIn(InternalSerializationApi::class)
    fun fromIntent(intent: Intent?): Any? {
        if (intent == null) return null
        val id = intent.getStringExtra("bl_route") ?: return null
        val cls = (ALL_ROUTE_CLASSES + com.buildledger.core.navigation.ADDED_ROUTE_CLASSES).firstOrNull { it.simpleName == id || it.simpleName?.startsWith(id) == true } ?: return null
        val args = intent.getStringExtra("bl_args") ?: "{}"
        return runCatching { json.decodeFromString(cls.serializer(), args) }
            .onFailure { android.util.Log.e(TAG, "route $id: bad args '$args': ${it.message}") }
            .getOrNull()
    }

    /** Goes up each time a screen was opened this way, for tests that wait for it. */
    @Volatile var opened = 0; private set

    fun log(message: String, error: Boolean = false) { if (message.startsWith("navigated")) opened++; if (error) android.util.Log.e(TAG, message) else android.util.Log.i(TAG, message) }
}

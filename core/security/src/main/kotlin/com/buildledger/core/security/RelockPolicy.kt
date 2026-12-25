package com.buildledger.core.security

/** When the app locks again on returning to the foreground. All times are from the monotonic clock, in ms; 0 = didn't happen. */
object RelockPolicy {
    /** A file picker or camera started by the app may take this long. */
    const val RESULT_GRACE_MS = 2 * 60_000L
    /** The system's PIN/pattern screen covers the app while it unlocks it: coming back from that isn't a new visit. */
    const val UNLOCK_GRACE_MS = 5_000L

    fun shouldRelock(now: Long, backgroundedAt: Long, lockAfterMs: Long, resultLaunchedAt: Long = 0, unlockedAt: Long = 0): Boolean {
        if (backgroundedAt <= 0) return false
        val away = now - backgroundedAt
        if (resultLaunchedAt in 1..backgroundedAt && away < RESULT_GRACE_MS) return false
        if (unlockedAt >= backgroundedAt && now - unlockedAt < UNLOCK_GRACE_MS) return false
        return away > lockAfterMs
    }
}

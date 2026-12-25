package com.buildledger.core.security

/**
 * PIN retry limits: 5 free attempts, then an escalating wait (30 s, 1 min, 2 min ... capped at 30 min).
 * Device credential (BiometricPrompt with DEVICE_CREDENTIAL) is always offered as the recovery path.
 */
object LockoutPolicy {
    const val FREE_ATTEMPTS = 5
    fun lockoutMillis(failedAttempts: Int): Long {
        if (failedAttempts < FREE_ATTEMPTS) return 0
        val step = failedAttempts - FREE_ATTEMPTS
        return (30_000L shl step.coerceAtMost(6)).coerceAtMost(30 * 60_000L)
    }
}

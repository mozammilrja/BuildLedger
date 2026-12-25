package com.buildledger.core.security

import com.buildledger.core.security.RelockPolicy.shouldRelock
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RelockPolicyTest {
    @Test fun immediateAndDelayedLock() {
        assertTrue(shouldRelock(1_001, 1_000, 0)); assertFalse(shouldRelock(500, 0, 0))
        assertFalse(shouldRelock(60_000, 1_000, 60_000)); assertTrue(shouldRelock(62_000, 1_000, 60_000))
    }
    @Test fun pickerGrace_isShort_andOnlyForTheBackgroundItCaused() {
        assertFalse(shouldRelock(60_000, 1_000, 0, resultLaunchedAt = 900))
        assertTrue(shouldRelock(122_000, 1_000, 0, resultLaunchedAt = 900))
        assertTrue(shouldRelock(2_000, 1_000, 0, resultLaunchedAt = 1_500))
    }
    @Test fun unlockingOnTheSystemScreen_doesNotRelockAtOnce_butLaterReturnsDo() {
        assertFalse(shouldRelock(5_100, 1_000, 0, unlockedAt = 5_000))
        assertTrue(shouldRelock(60_000, 1_000, 0, unlockedAt = 5_000))
        assertTrue(shouldRelock(9_000, 8_000, 0, unlockedAt = 5_000)) // backgrounded again after unlocking
    }
}

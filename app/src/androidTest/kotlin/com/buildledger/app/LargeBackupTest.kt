package com.buildledger.app

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.buildledger.core.security.BackupCrypto
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** A backup much larger than the memory an app gets: a few hundred site photos. */
@RunWith(AndroidJUnit4::class)
class LargeBackupTest {
    @Test fun backupLargerThanMemory_roundTrips() {
        val dir = InstrumentationRegistry.getInstrumentation().targetContext.cacheDir; val f = File(dir, "large.blbak"); val block = ByteArray(1 shl 20) { (it * 7).toByte() }; val mb = 400
        try {
            f.outputStream().use { o -> BackupCrypto.encrypt("correct horse".toCharArray(), o) { out -> repeat(mb) { out.write(block) } } }
            var n = 0L; f.inputStream().buffered().use { i -> BackupCrypto.decrypt("correct horse".toCharArray(), i) { s -> val b = ByteArray(1 shl 16); while (true) { val r = s.read(b); if (r < 0) break; n += r } } }
            assertEquals(mb * (1L shl 20), n)
        } finally { f.delete() }
    }
}

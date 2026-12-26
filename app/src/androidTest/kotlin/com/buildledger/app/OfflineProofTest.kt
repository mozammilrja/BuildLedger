package com.buildledger.app

import android.Manifest
import android.content.pm.PackageManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket

/**
 * The Offline edition can't reach a network, whatever its code or a library in it tries: Android itself refuses, in any mode of the phone. Everything the other tests
 * of this edition do therefore works without the internet.
 */
@RunWith(AndroidJUnit4::class)
class OfflineProofTest {
    @Test fun androidRefusesEveryConnection() {
        assumeTrue("the Google edition may use the network", BuildConfig.FLAVOR == "offline"); val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val asked = ctx.packageManager.getPackageInfo(ctx.packageName, PackageManager.GET_PERMISSIONS).requestedPermissions.orEmpty().toList()
        assertEquals(emptyList<String>(), asked.filter { it in setOf(Manifest.permission.INTERNET, Manifest.permission.ACCESS_NETWORK_STATE, Manifest.permission.ACCESS_WIFI_STATE, Manifest.permission.CHANGE_NETWORK_STATE) })
        // Refused before anything is sent, so nothing leaves the phone here either.
        fun refused(what: String, tryIt: () -> Unit) { try { tryIt(); fail("$what worked") } catch (e: Exception) { val why = generateSequence<Throwable>(e) { it.cause }.joinToString { "$it" }; assertTrue("$what: $why", "EPERM" in why || "EACCES" in why || "SecurityException" in why || "Permission denied" in why) } }
        refused("a connection, even to the phone itself") { Socket().use { it.connect(InetSocketAddress("127.0.0.1", 9), 1_000) } }
        refused("looking up a name") { InetAddress.getByName("example.com") }
    }
}

package com.buildledger.core.data.sync

import android.content.Context
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

/**
 * This installation's random id: it says which phone made a change. Kept outside the database and never backed up, so a phone that restores a backup
 * gets its own id instead of posing as the old one. It says nothing about the phone or its owner.
 */
object DeviceId {
    @Synchronized
    fun get(context: Context): String {
        val f = File(context.noBackupFilesDir, "device.id")
        f.takeIf(File::exists)?.readText()?.trim()?.takeIf { it.length == 32 }?.let { return it }
        return create(f)
    }

    /**
     * After this phone's data went back in time or was emptied (restore, reset): its counters start again, so it has to count as a new phone. Under the old
     * id, others would take its new changes for old ones.
     */
    @Synchronized
    fun renew(context: Context): String = create(File(context.noBackupFilesDir, "device.id"))

    private fun create(f: File): String {
        val id = UUID.randomUUID().toString().replace("-", "")
        f.parentFile?.mkdirs()
        val tmp = File(f.path + ".tmp"); FileOutputStream(tmp).use { it.write(id.toByteArray()); it.fd.sync() }
        check(tmp.renameTo(f)) { "Could not store the device id" }
        return id
    }
}

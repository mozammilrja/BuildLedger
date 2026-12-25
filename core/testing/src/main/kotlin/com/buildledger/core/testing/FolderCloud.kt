package com.buildledger.core.testing

import com.buildledger.core.cloud.CloudException
import com.buildledger.core.cloud.CloudFile
import com.buildledger.core.cloud.CloudProblem
import com.buildledger.core.cloud.CloudStore
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

/** Cloud storage in a folder, shared by simulated phones. Like Drive it never replaces a file and may hold one name twice. */
class FolderCloud(private val dir: File) : CloudStore {
    /** Fails every call with this problem. */
    @Volatile var problem: CloudProblem? = null
    /** Uploads that still work before the connection is lost; -1 = no limit. */
    @Volatile var uploadsLeft = -1
    /** The same for all writing calls, deletions included. */
    @Volatile var writesLeft = -1
    private fun write() { if (writesLeft == 0) throw CloudException(CloudProblem.OFFLINE, "Connection lost"); if (writesLeft > 0) writesLeft-- }
    val uploads = AtomicInteger()
    private val n = AtomicInteger()
    init { dir.mkdirs() }

    private fun check() { problem?.let { throw CloudException(it, "Fault for the test: $it") } }
    fun all(): List<CloudFile> = dir.listFiles().orEmpty().filter { !it.name.endsWith(".new") }.sortedBy { it.name.substringBefore('~').toInt() }.map { CloudFile(it.name, it.name.substringAfter('~').replace('~', '/'), it.length(), it.lastModified()) }
    fun raw(f: CloudFile) = File(dir, f.id)

    override suspend fun list(prefix: String): List<CloudFile> { check(); return all().filter { it.name.startsWith(prefix) } }
    @Synchronized private fun next() = n.updateAndGet { maxOf(it, dir.listFiles().orEmpty().maxOfOrNull { f -> f.name.substringBefore('~').toInt() } ?: 0) + 1 }
    override suspend fun upload(name: String, source: File): CloudFile {
        check(); write(); if (uploadsLeft == 0) throw CloudException(CloudProblem.OFFLINE, "Connection lost"); if (uploadsLeft > 0) uploadsLeft--
        val f = File(dir, "${next()}~${name.replace('/', '~')}"); val tmp = File(f.path + ".new"); source.copyTo(tmp, true); tmp.renameTo(f); uploads.incrementAndGet()
        return CloudFile(f.name, name, f.length(), f.lastModified())
    }
    override suspend fun download(file: CloudFile, target: File) { check(); val f = raw(file); if (!f.exists()) throw CloudException(CloudProblem.OTHER, "Not found"); f.copyTo(target, true) }
    override suspend fun delete(file: CloudFile) { check(); write(); raw(file).delete() }
}

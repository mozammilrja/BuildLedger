package com.buildledger.core.cloud

import java.io.File
import java.io.IOException

/** One stored file. [name] is the path BuildLedger gave it, [id] whatever the service calls it. */
data class CloudFile(val id: String, val name: String, val size: Long, val createdAt: Long)

enum class CloudProblem { OFFLINE, SIGN_IN_NEEDED, STORAGE_FULL, BUSY, DAMAGED,
    /** The recovery password was changed on another phone: the new one is needed here once. */ RECOVERY_CHANGED, OTHER }

class CloudException(val problem: CloudProblem, message: String, cause: Throwable? = null) : IOException(message, cause) {
    /** Worth trying again later without the owner doing anything. */
    val temporary get() = problem == CloudProblem.OFFLINE || problem == CloudProblem.BUSY
}

/**
 * Somewhere to keep encrypted files. It only needs what every storage service has: list, write a new file, read, delete. Nothing is ever changed in
 * place, so two phones can't overwrite each other. Everything handed over is already encrypted.
 */
interface CloudStore {
    /** All files whose name starts with [prefix]. The same name can appear twice when an upload was repeated; the contents are then the same. */
    suspend fun list(prefix: String): List<CloudFile>
    /** Stores [source] as a new file and returns only when the service has all of it, unaltered. */
    suspend fun upload(name: String, source: File): CloudFile
    /** Writes the whole file to [target]; a broken download leaves nothing there. */
    suspend fun download(file: CloudFile, target: File)
    /** Deleting what is already gone is fine. */
    suspend fun delete(file: CloudFile)
}

/** Short-lived access to the storage. Never stored, never logged. */
interface AccessTokens {
    /** Throws [CloudException] with SIGN_IN_NEEDED when the owner has to agree again. */
    suspend fun token(): String
    /** The service refused [token]: don't hand it out again. */
    suspend fun rejected(token: String)
}

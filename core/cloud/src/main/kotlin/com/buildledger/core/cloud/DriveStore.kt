package com.buildledger.core.cloud

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URI
import java.net.URLEncoder
import java.security.MessageDigest
import java.time.Instant
import kotlin.random.Random

/**
 * Google Drive's hidden app folder (scope `drive.appdata`) through its public REST interface. It can't see any other file of the account.
 *
 * Uploads are resumable: after a lost connection it asks how much arrived and sends only the rest. Refusals that pass (too many requests, server errors)
 * are tried again with growing pauses.
 */
class DriveStore(
    private val tokens: AccessTokens,
    private val base: String = "https://www.googleapis.com",
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val firstPauseMs: Long = 1_000,
    private val chunk: Int = 4 * 1024 * 1024,
) : CloudStore {
    init { require(chunk % (256 * 1024) == 0) { "Drive takes multiples of 256 KB" } }

    private class Reply(val status: Int, val body: String, val headers: (String) -> String?)
    private class Refused(val status: Int, val reason: String) : IOException("HTTP $status $reason")

    override suspend fun list(prefix: String): List<CloudFile> {
        val all = ArrayList<CloudFile>(); var page: String? = null
        do {
            val query = "spaces=appDataFolder&pageSize=1000&q=${enc("trashed = false")}&fields=${enc("nextPageToken,files(id,name,size,createdTime)")}" + page?.let { "&pageToken=${enc(it)}" }.orEmpty()
            val json = json(retrying { call("GET", "$base/drive/v3/files?$query") }.body)
            (json["files"] as? JsonArray)?.mapTo(all) { file(it.jsonObject) }
            page = json["nextPageToken"]?.jsonPrimitive?.contentOrNull
        } while (page != null)
        return all.filter { it.name.startsWith(prefix) }
    }

    override suspend fun upload(name: String, source: File): CloudFile {
        val total = source.length(); require(total > 0) { "Nothing to upload" }
        val meta = buildJsonObject { put("name", name); put("parents", JsonArray(listOf(JsonPrimitive("appDataFolder")))) }.toString().toByteArray()
        val start = retrying { call("POST", "$base/upload/drive/v3/files?uploadType=resumable&fields=${enc("id,name,size,createdTime,md5Checksum")}", meta,
            mapOf("Content-Type" to "application/json; charset=UTF-8", "X-Upload-Content-Length" to "$total", "X-Upload-Content-Type" to "application/octet-stream")) }
        val session = start.headers("Location") ?: throw CloudException(CloudProblem.OTHER, "Drive didn't accept the upload")
        // The access token goes along: never to another server.
        if (origin(session) != origin(base)) throw CloudException(CloudProblem.OTHER, "Drive answered with an unexpected address")
        var sent = 0L; var ask = false
        val done = retrying(progress = { sent }) {
            if (ask) call("PUT", session, ByteArray(0), mapOf("Content-Range" to "bytes */$total")).let { r -> if (r.status != 308) return@retrying r; sent = received(r) }
            ask = true // until this pass ends well, the next one has to ask what arrived
            RandomAccessFile(source, "r").use { f ->
                while (true) {
                    val part = ByteArray(minOf(chunk.toLong(), total - sent).toInt()); f.seek(sent); f.readFully(part)
                    val r = call("PUT", session, part, mapOf("Content-Range" to "bytes $sent-${sent + part.size - 1}/$total"))
                    if (r.status != 308) return@retrying r
                    sent = received(r)
                }
                @Suppress("UNREACHABLE_CODE") error("unreachable")
            }
        }
        val json = json(done.body); val stored = file(json)
        val md5 = json["md5Checksum"]?.jsonPrimitive?.contentOrNull
        if (stored.size != total || (md5 != null && !md5.equals(md5(source), ignoreCase = true))) { delete(stored); throw CloudException(CloudProblem.DAMAGED, "The upload arrived damaged and was removed") }
        return stored
    }

    override suspend fun download(file: CloudFile, target: File) {
        val part = File(target.path + ".part"); part.delete(); target.delete()
        try {
            retrying(progress = { part.length() }) {
                val have = part.length()
                if (have < file.size) call("GET", "$base/drive/v3/files/${enc(file.id)}?alt=media", headers = if (have > 0) mapOf("Range" to "bytes=$have-") else emptyMap()) { status, input ->
                    // Without 206 the server sends everything again: start over.
                    java.io.FileOutputStream(part, status == 206).use { out -> input.copyTo(out, 64 * 1024); out.fd.sync() }
                }
                if (part.length() < file.size) throw IOException("The download stopped early")
            }
            if (part.length() != file.size) throw CloudException(CloudProblem.DAMAGED, "The downloaded file has the wrong size")
            if (!part.renameTo(target)) throw IOException("Couldn't store the download")
        } finally { part.delete() }
    }

    override suspend fun delete(file: CloudFile) {
        try { retrying { call("DELETE", "$base/drive/v3/files/${enc(file.id)}") } } catch (e: CloudException) { if ((e.cause as? Refused)?.status != 404) throw e }
    }

    /** Up to six tries in a row without progress. */
    private suspend fun <T> retrying(progress: () -> Long = { 0 }, block: suspend () -> T): T {
        var tries = 0; var pause = firstPauseMs; var at = progress(); var renewed = false
        while (true) {
            val error = try { return block() } catch (e: CloudException) { throw e } catch (e: IOException) { e }
            if (progress() > at) { at = progress(); tries = 0; pause = firstPauseMs }
            val r = error as? Refused
            if (r?.status == 401) { if (renewed) throw CloudException(CloudProblem.SIGN_IN_NEEDED, "Google asks you to sign in again", r); renewed = true; continue }
            val busy = r != null && (r.status == 429 || r.status >= 500 || r.status == 408 || r.reason in setOf("rateLimitExceeded", "userRateLimitExceeded"))
            if (r != null && !busy) throw when {
                r.reason == "storageQuotaExceeded" -> CloudException(CloudProblem.STORAGE_FULL, "Your Google storage is full", r)
                r.status == 403 -> CloudException(CloudProblem.SIGN_IN_NEEDED, "Google refused access to the backup folder", r)
                else -> CloudException(CloudProblem.OTHER, "Google Drive refused the request (${r.status})", r)
            }
            if (++tries >= 6) throw if (busy) CloudException(CloudProblem.BUSY, "Google Drive is busy. It will be tried again later.", error) else CloudException(CloudProblem.OFFLINE, "No connection to Google Drive", error)
            delay(pause + Random.nextLong(pause / 2 + 1)); pause = (pause * 2).coerceAtMost(32_000)
        }
    }

    private suspend fun call(method: String, url: String, body: ByteArray? = null, headers: Map<String, String> = emptyMap(), onBody: ((Int, java.io.InputStream) -> Unit)? = null): Reply {
        val token = tokens.token()
        return withContext(io) {
            ensureActive()
            val c = URI(url).toURL().openConnection() as HttpURLConnection
            try {
                c.requestMethod = method; c.connectTimeout = 20_000; c.readTimeout = 60_000; c.useCaches = false; c.instanceFollowRedirects = false
                c.setRequestProperty("Authorization", "Bearer $token"); headers.forEach(c::setRequestProperty)
                if (body != null) { c.doOutput = true; c.setFixedLengthStreamingMode(body.size); c.outputStream.use { it.write(body) } }
                val status = c.responseCode
                if (status in 200..299 || status == 308) {
                    val text = if (onBody != null) { c.inputStream.use { onBody(status, it) }; "" } else if (status == 204 || status == 308) "" else c.inputStream.use { it.readBytes().decodeToString() }
                    Reply(status, text, c::getHeaderField)
                } else {
                    val reason = c.errorStream?.use { it.readBytes().decodeToString() }?.let(::reason).orEmpty()
                    if (status == 401) tokens.rejected(token)
                    throw Refused(status, reason)
                }
            } finally { c.disconnect() }
        }
    }

    private fun received(r: Reply): Long = r.headers("Range")?.substringAfter('-')?.toLongOrNull()?.plus(1) ?: 0
    private fun reason(body: String): String = runCatching { json(body)["error"]!!.jsonObject["errors"]!!.jsonArray.first().jsonObject["reason"]!!.jsonPrimitive.content }.getOrDefault("")
    private fun json(body: String): JsonObject = try { Json.parseToJsonElement(body).jsonObject } catch (e: RuntimeException) { throw IOException("Unreadable answer") }
    private fun file(j: JsonObject) = CloudFile(j["id"]!!.jsonPrimitive.content, j["name"]!!.jsonPrimitive.content, j["size"]?.jsonPrimitive?.content?.toLong() ?: 0,
        j["createdTime"]?.jsonPrimitive?.contentOrNull?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() } ?: 0)
    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
    private fun origin(url: String) = URI(url).let { "${it.scheme}://${it.host}:${it.port}" }
    private fun md5(f: File): String { val md = MessageDigest.getInstance("MD5"); f.inputStream().use { i -> val b = ByteArray(64 * 1024); while (true) { val n = i.read(b); if (n < 0) break; md.update(b, 0, n) } }; return md.digest().joinToString("") { "%02x".format(it) } }
}

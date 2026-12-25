package com.buildledger.core.cloud

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.InetSocketAddress
import java.security.MessageDigest
import java.util.concurrent.Executors
import kotlin.random.Random

/** Drive's documented behaviour on a real local HTTP server, with faults on request. */
class DriveStoreTest {
    @get:Rule val tmp = TemporaryFolder()
    private val files = LinkedHashMap<String, Pair<String, ByteArray>>()
    private val sessions = HashMap<String, Triple<String, Int, java.io.ByteArrayOutputStream>>()
    private var goodToken = "t1"
    private var refuse: ((HttpExchange) -> Pair<Int, String>?) = { null }
    /** Bytes of an upload part that are kept before the connection dies; once. */
    private var cutUploadAfter = -1
    private var loseFinalAnswer = false
    private var cutDownloadAfter = -1
    private var corrupt = false
    private var uploadedBytes = 0L
    private val pool = Executors.newCachedThreadPool()
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply { executor = pool; createContext("/") { x -> try { serve(x) } finally { x.close() } }; start() }
    private val base get() = "http://127.0.0.1:${server.address.port}"
    @After fun stop() { server.stop(0); pool.shutdownNow() }

    private fun HttpExchange.send(status: Int, body: String = "") { val b = body.toByteArray(); sendResponseHeaders(status, if (b.isEmpty()) -1 else b.size.toLong()); if (b.isNotEmpty()) responseBody.write(b) }
    private fun meta(id: String) = files[id]!!.let { (n, b) -> """{"id":"$id","name":"$n","size":"${b.size}","createdTime":"2026-12-25T10:00:00.000Z","md5Checksum":"${MessageDigest.getInstance("MD5").digest(b).joinToString("") { "%02x".format(it) }}"}""" }
    private fun query(x: HttpExchange) = x.requestURI.query.orEmpty().split('&').associate { it.substringBefore('=') to it.substringAfter('=') }

    private fun serve(x: HttpExchange) {
        if (x.requestHeaders.getFirst("Authorization") != "Bearer $goodToken") { x.requestBody.readBytes(); return x.send(401, """{"error":{"errors":[{"reason":"authError"}]}}""") }
        refuse(x)?.let { (s, r) -> x.requestBody.readBytes(); return x.send(s, """{"error":{"errors":[{"reason":"$r"}]}}""") }
        val path = x.requestURI.path
        when {
            path == "/upload/drive/v3/files" -> {
                val name = Regex("\"name\":\"([^\"]+)\"").find(x.requestBody.readBytes().decodeToString())!!.groupValues[1]
                val s = "s${sessions.size}"; sessions[s] = Triple(name, x.requestHeaders.getFirst("X-Upload-Content-Length").toInt(), java.io.ByteArrayOutputStream())
                x.responseHeaders.add("Location", "$base/session/$s"); x.send(200)
            }
            path.startsWith("/session/") -> {
                val id = path.substringAfterLast('/'); val (name, total, got) = sessions[id]!!
                val range = x.requestHeaders.getFirst("Content-Range")
                if (!range.startsWith("bytes */")) {
                    assertEquals("parts arrive in order", got.size().toString(), range.substringAfter("bytes ").substringBefore('-'))
                    if (cutUploadAfter >= 0) { got.write(x.requestBody.readNBytes(cutUploadAfter)); cutUploadAfter = -1; return } // no answer: the line is dead
                    val b = x.requestBody.readBytes(); uploadedBytes += b.size; got.write(b)
                }
                if (got.size() < total) { if (got.size() > 0) x.responseHeaders.add("Range", "bytes=0-${got.size() - 1}"); return x.send(308) }
                if ("f$id" !in files) files["f$id"] = name to got.toByteArray().also { if (corrupt) it[0] = (it[0] + 1).toByte() }
                if (loseFinalAnswer) { loseFinalAnswer = false; return }
                x.send(200, meta("f$id"))
            }
            path == "/drive/v3/files" -> {
                val from = query(x)["pageToken"]?.toInt() ?: 0; val page = files.keys.drop(from).take(2)
                x.send(200, """{${if (from + 2 < files.size) "\"nextPageToken\":\"${from + 2}\"," else ""}"files":[${page.joinToString(",") { meta(it) }}]}""")
            }
            x.requestMethod == "DELETE" -> if (files.remove(path.substringAfterLast('/')) == null) x.send(404) else x.send(204)
            else -> {
                val b = files[path.substringAfterLast('/')]?.second ?: return x.send(404)
                val from = x.requestHeaders.getFirst("Range")?.substringAfter('=')?.substringBefore('-')?.toInt() ?: 0
                x.sendResponseHeaders(if (from > 0) 206 else 200, (b.size - from).toLong())
                if (cutDownloadAfter >= 0) { x.responseBody.write(b, from, cutDownloadAfter); x.responseBody.flush(); cutDownloadAfter = -1; return }
                x.responseBody.write(b, from, b.size - from)
            }
        }
    }

    private val tokens = object : AccessTokens {
        var current = "t1"; var next: String? = null
        override suspend fun token() = current
        override suspend fun rejected(token: String) { next?.let { current = it } }
    }
    private val drive by lazy { DriveStore(tokens, base, firstPauseMs = 1, chunk = 256 * 1024) }
    private fun data(size: Int) = Random(size).nextBytes(size)
    private fun file(b: ByteArray): File = tmp.newFile().apply { writeBytes(b) }
    private fun problem(block: suspend () -> Unit) = runBlocking { try { block(); null } catch (e: CloudException) { e.problem } }

    @Test fun uploadListDownloadDelete() = runBlocking {
        val sizes = listOf(1, 256 * 1024, 256 * 1024 + 1, 700_000, 5); val put = sizes.mapIndexed { i, s -> drive.upload("v1/a/$i", file(data(s))) }
        drive.upload("v1/b/x", file(data(9)))
        assertEquals("all pages, own prefix only", sizes.indices.map { "v1/a/$it" }, drive.list("v1/a/").map { it.name })
        put.forEachIndexed { i, f -> val t = File(tmp.root, "d$i"); drive.download(f, t); assertArrayEquals(data(sizes[i]), t.readBytes()) }
        drive.delete(put[0]); drive.delete(put[0]); assertEquals(4, drive.list("v1/a/").size)
    }

    @Test fun interruptedUpload_continuesWhereItStopped() = runBlocking {
        val b = data(1_000_000); cutUploadAfter = 100_000
        val f = drive.upload("x", file(b)); assertArrayEquals(b, files[f.id]!!.second); assertEquals("only the rest was sent again", 900_000L, uploadedBytes)
        // The file arrived but its confirmation got lost: no second copy.
        loseFinalAnswer = true; drive.upload("y", file(data(10))); assertEquals(1, drive.list("y").size)
    }

    @Test fun interruptedDownload_continues_andLeavesNothingHalf() = runBlocking {
        val b = data(500_000); val f = drive.upload("x", file(b)); val t = File(tmp.root, "t"); cutDownloadAfter = 200_000
        drive.download(f, t); assertArrayEquals(b, t.readBytes())
        files.clear(); assertEquals(CloudProblem.OTHER, problem { drive.download(f, t) }); assertFalse(t.exists()); assertFalse(File(t.path + ".part").exists())
    }

    @Test fun expiredToken_isRenewedOnce_thenAsksToSignIn() {
        goodToken = "t2"; tokens.next = "t2"; assertEquals(null, problem { drive.list("") })
        goodToken = "t3"; assertEquals(CloudProblem.SIGN_IN_NEEDED, problem { drive.list("") })
    }

    @Test fun refusals_areToldApart() {
        var n = 0
        refuse = { if (n++ < 3) 503 to "backendError" else null }; assertEquals("passing trouble is waited out", null, problem { drive.list("") })
        n = 0; refuse = { if (n++ < 2) 403 to "userRateLimitExceeded" else null }; assertEquals(null, problem { drive.list("") })
        refuse = { 429 to "rateLimitExceeded" }; assertEquals(CloudProblem.BUSY, problem { drive.list("") })
        refuse = { 403 to "storageQuotaExceeded" }; assertEquals(CloudProblem.STORAGE_FULL, problem { drive.upload("x", file(data(5))) })
        refuse = { 403 to "insufficientPermissions" }; assertEquals(CloudProblem.SIGN_IN_NEEDED, problem { drive.list("") })
        refuse = { null }; corrupt = true; assertEquals(CloudProblem.DAMAGED, problem { drive.upload("x", file(data(5))) }); assertTrue("the damaged copy is gone", files.isEmpty())
        server.stop(0); assertEquals(CloudProblem.OFFLINE, problem { drive.list("") })
    }
}

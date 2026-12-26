package com.buildledger.core.security

import java.io.InputStream

/** The next [n] bytes, fewer only at the end. Android has `readNBytes` since Android 13 only; on Android 12 the call would crash. */
internal fun InputStream.upTo(n: Int): ByteArray {
    val out = ByteArray(n); var at = 0
    while (at < n) { val got = read(out, at, n - at); if (got < 0) break; at += got }
    return if (at == n) out else out.copyOf(at)
}

/** Reads to the end and forgets it: only then is an encrypted stream known to be complete and unchanged. */
internal fun InputStream.drain() { val b = ByteArray(1 shl 16); while (read(b) >= 0) Unit }

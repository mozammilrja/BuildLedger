package com.buildledger.core.security

import java.security.MessageDigest
import java.security.SecureRandom

/**
 * A recovery key the owner writes down: 160 random bits as nine groups of four letters and digits. The last group is a checksum, so a
 * misread character is noticed at once. No I, L, O or U; I/L are read as 1 and O as 0.
 */
object RecoveryKey {
    private const val ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ"
    private const val BYTES = 20

    fun generate(random: SecureRandom = SecureRandom()): String = format(ByteArray(BYTES).also(random::nextBytes))

    internal fun format(secret: ByteArray): String = (encode(secret) + checksum(secret)).chunked(4).joinToString("-")

    /** The secret, or null when [text] isn't a complete, correctly typed recovery key. */
    fun parse(text: CharSequence): ByteArray? {
        val chars = text.filter { it.isLetterOrDigit() }.map { c -> when (val u = c.uppercaseChar()) { 'I', 'L' -> '1'; 'O' -> '0'; else -> u } }.joinToString("")
        if (chars.length != 36 || chars.any { it !in ALPHABET }) return null
        var acc = 0; var bits = 0; val out = ArrayList<Byte>(BYTES)
        chars.take(32).forEach { c -> acc = (acc shl 5) or ALPHABET.indexOf(c); bits += 5; if (bits >= 8) { bits -= 8; out += (acc shr bits).toByte(); acc = acc and ((1 shl bits) - 1) } }
        val secret = out.toByteArray()
        return secret.takeIf { checksum(it) == chars.drop(32) }
    }

    private fun encode(b: ByteArray): String = buildString {
        var acc = 0; var bits = 0
        b.forEach { x -> acc = (acc shl 8) or (x.toInt() and 0xFF); bits += 8; while (bits >= 5) { bits -= 5; append(ALPHABET[(acc shr bits) and 31]); acc = acc and ((1 shl bits) - 1) } }
    }
    private fun checksum(secret: ByteArray): String = encode(MessageDigest.getInstance("SHA-256").digest("BuildLedger recovery key".toByteArray() + secret).copyOf(5)).take(4)
}

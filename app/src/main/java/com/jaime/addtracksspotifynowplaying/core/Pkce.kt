package com.jaime.addtracksspotifynowplaying.core

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

/**
 * PKCE (RFC 7636) for the Spotify Authorization Code flow (no client credentials in the app).
 *
 * Spotify: the verifier is "a high-entropy cryptographic random string with a length between 43 and
 * 128 characters ... letters, digits, underscores, periods, hyphens, or tildes"; the challenge is the
 * SHA-256 of the verifier, base64url-encoded without padding; method `S256`
 * (developer.spotify.com/documentation/web-api/tutorials/code-pkce-flow).
 */
object Pkce {

    const val METHOD = "S256"

    private val ENCODER = Base64.getUrlEncoder().withoutPadding()
    private const val UNRESERVED = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-._~"

    /** 64 random bytes -> 86 base64url characters (only A-Z a-z 0-9 - _). */
    fun newVerifier(random: SecureRandom = SecureRandom()): String =
        ENCODER.encodeToString(ByteArray(64).also(random::nextBytes))

    fun isValidVerifier(verifier: String): Boolean = verifier.length in 43..128 && verifier.all { it in UNRESERVED }

    /** BASE64URL(SHA256(ASCII(verifier))), no padding. */
    fun challenge(verifier: String): String {
        require(isValidVerifier(verifier)) { "invalid code_verifier" }
        val digest = MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII))
        return ENCODER.encodeToString(digest)
    }

    /** Random `state` (128 bits) to bind the callback to the request. */
    fun newState(random: SecureRandom = SecureRandom()): String =
        ENCODER.encodeToString(ByteArray(16).also(random::nextBytes))

    /** Constant-time comparison; a missing value never matches. */
    fun stateMatches(expected: String?, returned: String?): Boolean =
        expected != null && returned != null && MessageDigest.isEqual(expected.toByteArray(), returned.toByteArray())
}

/** One login attempt; kept in saved state until the callback arrives (survives process death). */
data class PendingLogin(val verifier: String, val state: String) {
    val challenge: String get() = Pkce.challenge(verifier)

    companion object {
        fun create(random: SecureRandom = SecureRandom()) = PendingLogin(Pkce.newVerifier(random), Pkce.newState(random))
    }
}

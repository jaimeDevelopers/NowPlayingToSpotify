package com.jaime.addtracksspotifynowplaying.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PkceTest {

    @Test
    fun rfc7636AppendixBTestVector() {
        assertEquals(
            "E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM",
            Pkce.challenge("dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"),
        )
    }

    @Test
    fun verifierIsLongRandomAndUsesOnlyAllowedCharacters() {
        val verifiers = (1..200).map { Pkce.newVerifier() }
        verifiers.forEach { v ->
            assertEquals(86, v.length)
            assertTrue(v, Pkce.isValidVerifier(v))
            assertTrue(v, v.all { it.isLetterOrDigit() || it == '-' || it == '_' })
        }
        assertEquals(verifiers.size, verifiers.toSet().size)
    }

    @Test
    fun challengeIsBase64UrlWithoutPadding() {
        repeat(100) {
            val c = Pkce.challenge(Pkce.newVerifier())
            assertEquals(43, c.length) // 32-byte SHA-256 -> 43 chars without '='
            assertFalse(c.contains('=') || c.contains('+') || c.contains('/'))
        }
        assertEquals("S256", Pkce.METHOD)
    }

    @Test
    fun verifierLengthLimits() {
        assertFalse(Pkce.isValidVerifier("a".repeat(42)))
        assertTrue(Pkce.isValidVerifier("a".repeat(43)))
        assertTrue(Pkce.isValidVerifier("a".repeat(128)))
        assertFalse(Pkce.isValidVerifier("a".repeat(129)))
        assertFalse(Pkce.isValidVerifier("a".repeat(50) + " "))
    }

    @Test
    fun stateValidation() {
        val p = PendingLogin.create()
        assertTrue(Pkce.stateMatches(p.state, p.state))
        assertFalse(Pkce.stateMatches(p.state, p.state + "x"))
        assertFalse(Pkce.stateMatches(p.state, null))
        assertFalse(Pkce.stateMatches(null, p.state))
        assertFalse(Pkce.stateMatches(null, null))
        assertNotEquals(PendingLogin.create().state, PendingLogin.create().state)
        assertEquals(22, p.state.length)
    }
}

package com.jaime.addtracksspotifynowplaying.ui.spotify

import com.jaime.addtracksspotifynowplaying.core.PendingLogin
import com.jaime.addtracksspotifynowplaying.core.Pkce
import com.jaime.addtracksspotifynowplaying.data.spotify.SpotifyConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The authorize request the app sends through android-auth (browser path = toUri; the native path gets the same values). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AuthorizeRequestTest {

    private val pending = PendingLogin("dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk", "state-123")

    @Test
    fun authorizeUrlHasPkceStateAndNoSecret() {
        val request = buildAuthorizationRequest(pending)
        val uri = request.toUri()
        assertEquals("https", uri.scheme)
        assertEquals("accounts.spotify.com", uri.host)
        assertEquals("/authorize", uri.path)
        assertEquals(SpotifyConfig.CLIENT_ID, uri.getQueryParameter("client_id"))
        assertEquals("code", uri.getQueryParameter("response_type"))
        assertEquals("spotify-sdk://auth", uri.getQueryParameter("redirect_uri"))
        assertEquals("state-123", uri.getQueryParameter("state"))
        assertEquals("S256", uri.getQueryParameter("code_challenge_method"))
        assertEquals("E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM", uri.getQueryParameter("code_challenge"))
        assertEquals(SpotifyConfig.SCOPES.joinToString(" "), uri.getQueryParameter("scope"))
        assertNull("the verifier never leaves the app in the authorize request", uri.getQueryParameter("code_verifier"))
        assertNull(uri.getQueryParameter("client_secret"))
        // The library hands the same PKCE data to the Spotify app (native login).
        assertEquals(Pkce.METHOD, request.pkceInformation?.codeChallengeMethod)
        assertEquals(pending.challenge, request.pkceInformation?.challenge)
    }
}

package com.jaime.addtracksspotifynowplaying.ui.spotify

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import com.jaime.addtracksspotifynowplaying.core.PendingLogin
import com.jaime.addtracksspotifynowplaying.core.Pkce
import com.spotify.sdk.android.auth.PKCEInformation
import android.util.Log
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import com.jaime.addtracksspotifynowplaying.R
import com.jaime.addtracksspotifynowplaying.appContainer
import com.jaime.addtracksspotifynowplaying.data.spotify.SpotifyConfig
import com.spotify.sdk.android.auth.AuthorizationClient
import com.spotify.sdk.android.auth.AuthorizationRequest
import com.spotify.sdk.android.auth.AuthorizationResponse
import kotlinx.coroutines.launch

/**
 * Spotify login: Authorization Code + PKCE through android-auth (Spotify app, else browser). The
 * library forwards our code_challenge (both paths) and returns the code for a CODE request; the app
 * exchanges it with the verifier (no client credentials). Verifier and state live in saved state, so they
 * survive process death until the callback. Returns the function that starts the login; the result
 * is handled on the app scope so it survives navigation.
 */
@Composable
fun rememberSpotifyLogin(): () -> Unit {
    val activity = LocalActivity.current
    val container = LocalContext.current.appContainer
    var verifier by rememberSaveable { mutableStateOf<String?>(null) }
    var state by rememberSaveable { mutableStateOf<String?>(null) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val response = AuthorizationClient.getResponse(result.resultCode, result.data)
        val pendingVerifier = verifier
        val stateOk = Pkce.stateMatches(state, response.state)
        verifier = null
        state = null
        // Never log the code, the verifier or the state.
        Log.i("SpotifyLogin", "Auth result: resultCode=${result.resultCode} type=${response.type} error=${response.error} stateOk=$stateOk")
        val code = response.code
        container.appScope.launch {
            when {
                response.type == AuthorizationResponse.Type.CODE && code != null && pendingVerifier != null && stateOk ->
                    container.actions.completeLogin(code, pendingVerifier)
                response.type == AuthorizationResponse.Type.CODE ->
                    container.toast(container.string(R.string.toast_login_failed, container.string(R.string.login_state_mismatch)))
                response.type == AuthorizationResponse.Type.CANCELLED || response.type == AuthorizationResponse.Type.EMPTY ->
                    container.toast(container.string(R.string.toast_login_failed, container.string(R.string.toast_login_cancelled)))
                else -> {
                    val reason = response.error ?: container.string(R.string.toast_login_cancelled)
                    container.toast(container.string(R.string.toast_login_failed, reason))
                }
            }
        }
    }
    return {
        activity?.let {
            val pending = PendingLogin.create()
            verifier = pending.verifier
            state = pending.state
            launcher.launch(AuthorizationClient.createLoginActivityIntent(it, buildAuthorizationRequest(pending)))
        }
    }
}

/** The authorize request (also used by tests): CODE + PKCE S256 + state, no secret involved. */
fun buildAuthorizationRequest(pending: PendingLogin): AuthorizationRequest =
    AuthorizationRequest.Builder(SpotifyConfig.CLIENT_ID, AuthorizationResponse.Type.CODE, SpotifyConfig.REDIRECT_URI)
        .setShowDialog(false)
        .setScopes(SpotifyConfig.SCOPES)
        .setState(pending.state)
        .setPkceInformation(PKCEInformation(pending.verifier, pending.challenge, Pkce.METHOD))
        .build()

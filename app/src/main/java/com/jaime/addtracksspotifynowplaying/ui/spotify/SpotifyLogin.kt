package com.jaime.addtracksspotifynowplaying.ui.spotify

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
 * Spotify login (Authorization Code flow, unchanged) usable from any screen. Returns the function
 * that starts it; the result is handled on the app scope so it survives navigation.
 */
@Composable
fun rememberSpotifyLogin(): () -> Unit {
    val activity = LocalActivity.current
    val container = LocalContext.current.appContainer
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val response = AuthorizationClient.getResponse(result.resultCode, result.data)
        // Never log the code itself.
        Log.i("SpotifyLogin", "Auth result: resultCode=${result.resultCode} type=${response.type} error=${response.error}")
        val code = response.code
        container.appScope.launch {
            if (response.type == AuthorizationResponse.Type.CODE && code != null) {
                container.actions.completeLogin(code)
            } else {
                val reason = response.error ?: container.string(R.string.toast_login_cancelled)
                container.toast(container.string(R.string.toast_login_failed, reason))
            }
        }
    }
    return {
        activity?.let {
            val request = AuthorizationRequest.Builder(
                SpotifyConfig.CLIENT_ID,
                AuthorizationResponse.Type.CODE,
                SpotifyConfig.REDIRECT_URI,
            ).setShowDialog(false).setScopes(SpotifyConfig.SCOPES).build()
            launcher.launch(AuthorizationClient.createLoginActivityIntent(it, request))
        }
    }
}

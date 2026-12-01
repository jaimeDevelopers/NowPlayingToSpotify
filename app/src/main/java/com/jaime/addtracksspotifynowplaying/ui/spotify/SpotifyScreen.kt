package com.jaime.addtracksspotifynowplaying.ui.spotify

import android.app.Activity
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jaime.addtracksspotifynowplaying.R
import com.jaime.addtracksspotifynowplaying.data.spotify.SpotifyConfig
import com.spotify.sdk.android.auth.AuthorizationClient
import com.spotify.sdk.android.auth.AuthorizationRequest
import com.spotify.sdk.android.auth.AuthorizationResponse

/** Original LoginSpotify activity: connect, set the playlist name, synchronize. */
@Composable
fun SpotifyScreen(viewModel: SpotifyViewModel, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val saved by viewModel.savedPlaylistName.collectAsStateWithLifecycle()
    var name by rememberSaveable { mutableStateOf<String?>(null) }
    var hadFocus by rememberSaveable { mutableStateOf(false) }

    // Fill the field once the stored name is known (original onCreate/onResume).
    LaunchedEffect(saved) { if (name == null) name = saved }

    // Clearing focus must not trigger the focus-loss save a second time.
    fun clearFocusQuietly() {
        hadFocus = false
        focusManager.clearFocus()
    }

    fun commit() {
        name = viewModel.update(name.orEmpty())
        clearFocusQuietly()
    }

    val loginLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val response = AuthorizationClient.getResponse(result.resultCode, result.data)
        // Never log the code itself.
        Log.i("SpotifyLogin", "Auth result: resultCode=${result.resultCode} type=${response.type} error=${response.error}")
        if (response.type == AuthorizationResponse.Type.CODE) {
            response.code?.let(viewModel::onAuthCode) ?: viewModel.onAuthError(response.error)
        } else {
            viewModel.onAuthError(response.error)
        }
    }

    Column(
        modifier.verticalScroll(rememberScrollState()).padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            stringResource(R.string.spotify_instructions),
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.padding(16.dp),
        )
        OutlinedTextField(
            value = name.orEmpty(),
            onValueChange = { name = it },
            label = { Text(stringResource(R.string.playlist_name)) },
            singleLine = true,
            textStyle = MaterialTheme.typography.bodyLarge.copy(fontSize = 20.sp, textAlign = TextAlign.Center),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { commit() }),
            trailingIcon = {
                IconButton(onClick = { commit() }) {
                    Icon(
                        painterResource(R.drawable.ic_baseline_check_circle_24),
                        contentDescription = stringResource(R.string.save_playlist_name),
                    )
                }
            },
            modifier = Modifier.fillMaxWidth().onFocusChanged { state ->
                // Original: leaving the field saves the name and syncs.
                if (hadFocus && !state.isFocused) name = viewModel.update(name.orEmpty())
                hadFocus = state.isFocused
            },
        )
        OutlinedButton(
            onClick = {
                viewModel.synchronize(name.orEmpty()) { name = it }
                clearFocusQuietly()
            },
            modifier = Modifier.fillMaxWidth().padding(8.dp),
        ) { Text(stringResource(R.string.synchronize)) }
        OutlinedButton(
            onClick = {
                val activity = context as? Activity ?: return@OutlinedButton
                val request = AuthorizationRequest.Builder(
                    SpotifyConfig.CLIENT_ID,
                    AuthorizationResponse.Type.CODE,
                    SpotifyConfig.REDIRECT_URI,
                ).setShowDialog(false).setScopes(SpotifyConfig.SCOPES).build()
                loginLauncher.launch(AuthorizationClient.createLoginActivityIntent(activity, request))
            },
            modifier = Modifier.fillMaxWidth().padding(8.dp),
        ) { Text(stringResource(R.string.connect)) }
    }
}

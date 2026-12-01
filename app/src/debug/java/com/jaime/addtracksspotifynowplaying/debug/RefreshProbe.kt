package com.jaime.addtracksspotifynowplaying.debug

import com.jaime.addtracksspotifynowplaying.AppContainer
import com.jaime.addtracksspotifynowplaying.data.spotify.SpotifyConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * DEBUG ONLY. Answers "can a refresh token from the old confidential flow be refreshed with
 * client_id only (PKCE-style, no secret)?" against the real accounts service. Logs ONLY the HTTP
 * status, the `error` code and whether a refresh token came back — never tokens or the body.
 * If it succeeds, the returned tokens are saved so the session keeps working.
 */
internal object RefreshProbe {

    suspend fun run(container: AppContainer): String = withContext(Dispatchers.IO) {
        val refreshToken = container.settings.current().refreshToken ?: return@withContext "no refresh token stored"
        val body = FormBody.Builder()
            .add("grant_type", "refresh_token")
            .add("refresh_token", refreshToken)
            .add("client_id", SpotifyConfig.CLIENT_ID)
            .build() // deliberately NO client_secret and NO Authorization header
        val request = Request.Builder().url(SpotifyConfig.ACCOUNTS_BASE_URL.trimEnd('/') + "/api/token").post(body).build()
        OkHttpClient().newCall(request).execute().use { response ->
            val text = response.body.string()
            val json = runCatching { Json.parseToJsonElement(text).jsonObject }.getOrNull()
            if (response.isSuccessful && json != null) {
                val access = json["access_token"]?.jsonPrimitive?.contentOrNull
                val rotated = json["refresh_token"]?.jsonPrimitive?.contentOrNull
                if (access != null) container.settings.saveTokens(access, rotated ?: refreshToken)
                "HTTP ${response.code}: refreshed WITHOUT secret (tokens saved; new refresh token returned: ${rotated != null})"
            } else {
                val error = json?.get("error")?.jsonPrimitive?.contentOrNull
                val description = json?.get("error_description")?.jsonPrimitive?.contentOrNull
                "HTTP ${response.code}: error=$error description=$description"
            }
        }
    }
}

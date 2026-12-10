package com.example.youtube

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.ServerSocket
import java.net.URLDecoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.TimeUnit

class YouTubeOAuthHelper(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    fun loadClientId(): String = prefs.getString(KEY_CLIENT_ID, "").orEmpty()

    fun saveClientId(clientId: String): String {
        val cleaned = clientId.trim()
        prefs.edit().putString(KEY_CLIENT_ID, cleaned).apply()
        return cleaned
    }

    fun loadAccessToken(): String = prefs.getString(KEY_ACCESS_TOKEN, "").orEmpty()

    fun saveAccessToken(token: String): String {
        val cleaned = token.trim().removePrefix("Bearer ").trim()
        prefs.edit().putString(KEY_ACCESS_TOKEN, cleaned).apply()
        return cleaned
    }

    fun clearAccessToken() {
        prefs.edit().remove(KEY_ACCESS_TOKEN).apply()
    }

    fun loadDriveAccessToken(): String = prefs.getString(KEY_DRIVE_ACCESS_TOKEN, "").orEmpty()

    fun saveDriveAccessToken(token: String): String {
        val cleaned = token.trim().removePrefix("Bearer ").trim()
        prefs.edit().putString(KEY_DRIVE_ACCESS_TOKEN, cleaned).apply()
        return cleaned
    }

    fun clearDriveAccessToken() {
        prefs.edit().remove(KEY_DRIVE_ACCESS_TOKEN).apply()
    }

    /**
     * Native Android Loopback OAuth 2.0 PKCE Sign-In.
     * Defaults to `https://www.googleapis.com/auth/youtube.upload` for YouTube OAuth,
     * and also supports `https://www.googleapis.com/auth/drive.readonly` for Google Drive 1-tap sync.
     */
    suspend fun signInWithGoogleLoopbackPkce(
        context: Context,
        clientId: String,
        scope: String = YOUTUBE_UPLOAD_SCOPE,
        saveToDriveTokenStore: Boolean = false,
        onStatus: (String) -> Unit = {}
    ): Result<String> = withContext(Dispatchers.IO) {
        val cleanClientId = clientId.trim()
        if (cleanClientId.isBlank()) {
            return@withContext Result.failure(
                IllegalArgumentException("Enter your Google OAuth 2.0 Client ID first (Android/Desktop/Web client with loopback redirect).")
            )
        }

        val codeVerifier = generateCodeVerifier()
        val codeChallenge = generateCodeChallenge(codeVerifier)
        val serverSocket = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).apply {
            soTimeout = 120_000
        }
        val port = serverSocket.localPort
        val redirectUri = "http://127.0.0.1:$port"
        val isDriveFlow = scope.contains(DRIVE_READONLY_SCOPE)

        try {
            val authUrl = Uri.parse("https://accounts.google.com/o/oauth2/v2/auth").buildUpon()
                .appendQueryParameter("client_id", cleanClientId)
                .appendQueryParameter("redirect_uri", redirectUri)
                .appendQueryParameter("response_type", "code")
                .appendQueryParameter("scope", scope)
                .appendQueryParameter("code_challenge", codeChallenge)
                .appendQueryParameter("code_challenge_method", "S256")
                .appendQueryParameter("access_type", "offline")
                .appendQueryParameter("prompt", "consent")
                .build()
                .toString()

            onStatus("Opening Google Sign-In in browser...")
            withContext(Dispatchers.Main) {
                val browserIntent = Intent(Intent.ACTION_VIEW, Uri.parse(authUrl)).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(browserIntent)
            }

            onStatus("Waiting for Google consent callback on $redirectUri...")
            val socket = serverSocket.accept()
            var authCode: String? = null
            var authError: String? = null

            socket.use { client ->
                val reader = BufferedReader(InputStreamReader(client.getInputStream()))
                val requestLine = reader.readLine().orEmpty()
                val queryPart = requestLine.substringAfter("?", "").substringBefore(" ")
                val params = parseQueryParams(queryPart)
                authCode = params["code"]
                authError = params["error"]

                val permissionDesc = if (isDriveFlow) {
                    "Google Drive read-only access granted. Return to Deshi Katha Studio to sync today's episode."
                } else {
                    "YouTube Upload permission granted. Return to Deshi Katha Studio to upload."
                }
                val htmlBody = if (!authCode.isNullOrBlank()) {
                    "<html><body style='font-family:sans-serif;text-align:center;padding:40px;background:#0F0E17;color:#FFFDF8;'>" +
                        "<h2 style='color:#F59E0B;'>Deshi Katha Studio Connected!</h2>" +
                        "<p>$permissionDesc</p></body></html>"
                } else {
                    "<html><body style='font-family:sans-serif;text-align:center;padding:40px;background:#0F0E17;color:#FFFDF8;'>" +
                        "<h2 style='color:#EF4444;'>Sign-In Cancelled</h2>" +
                        "<p>${authError ?: "No authorization code received."}</p></body></html>"
                }
                val response = "HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=UTF-8\r\nContent-Length: ${htmlBody.toByteArray().size}\r\nConnection: close\r\n\r\n$htmlBody"
                client.getOutputStream().write(response.toByteArray(Charsets.UTF_8))
                client.getOutputStream().flush()
            }

            if (!authError.isNullOrBlank() || authCode.isNullOrBlank()) {
                return@withContext Result.failure(
                    IllegalStateException("Google Sign-In failed: ${authError ?: "Cancelled or timed out"}")
                )
            }

            onStatus("Exchanging OAuth code for Google access token...")
            val formBody = FormBody.Builder()
                .add("code", authCode!!)
                .add("client_id", cleanClientId)
                .add("redirect_uri", redirectUri)
                .add("code_verifier", codeVerifier)
                .add("grant_type", "authorization_code")
                .build()

            val tokenRequest = Request.Builder()
                .url("https://oauth2.googleapis.com/token")
                .post(formBody)
                .build()

            httpClient.newCall(tokenRequest).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                val json = runCatching { JSONObject(raw) }.getOrNull()
                val accessToken = json?.optString("access_token")?.takeIf(String::isNotBlank)
                if (resp.isSuccessful && accessToken != null) {
                    saveClientId(cleanClientId)
                    if (saveToDriveTokenStore || isDriveFlow) {
                        saveDriveAccessToken(accessToken)
                    }
                    if (scope.contains(YOUTUBE_UPLOAD_SCOPE)) {
                        saveAccessToken(accessToken)
                    }
                    Result.success(accessToken)
                } else {
                    val err = json?.optString("error_description")?.takeIf(String::isNotBlank)
                        ?: json?.optString("error")?.takeIf(String::isNotBlank)
                        ?: "HTTP ${resp.code}"
                    Result.failure(IllegalStateException("OAuth token exchange failed: $err"))
                }
            }
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            runCatching { serverSocket.close() }
        }
    }

    private fun parseQueryParams(query: String): Map<String, String> {
        if (query.isBlank()) return emptyMap()
        return query.split("&").mapNotNull { pair ->
            val idx = pair.indexOf('=')
            if (idx <= 0) null
            else {
                val k = URLDecoder.decode(pair.substring(0, idx), "UTF-8")
                val v = URLDecoder.decode(pair.substring(idx + 1), "UTF-8")
                k to v
            }
        }.toMap()
    }

    private fun generateCodeVerifier(): String {
        val bytes = ByteArray(48)
        SecureRandom().nextBytes(bytes)
        return Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)
    }

    private fun generateCodeChallenge(verifier: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII))
        return Base64.encodeToString(digest, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)
    }

    companion object {
        private const val PREFS_NAME = "gramtoon_youtube_prefs"
        private const val KEY_CLIENT_ID = "oauth_client_id"
        private const val KEY_ACCESS_TOKEN = "oauth_access_token"
        private const val KEY_DRIVE_ACCESS_TOKEN = "oauth_drive_access_token"
        const val YOUTUBE_UPLOAD_SCOPE = "https://www.googleapis.com/auth/youtube.upload"
        const val DRIVE_READONLY_SCOPE = "https://www.googleapis.com/auth/drive.readonly"
    }
}

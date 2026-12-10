package com.example.youtube

import com.example.model.YouTubeMetadata
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okio.BufferedSink
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.InterruptedIOException
import java.util.concurrent.TimeUnit

data class YouTubeUploadResult(
    val success: Boolean,
    val videoId: String? = null,
    val videoUrl: String? = null,
    val message: String
)

class YouTubeUploadClient {

    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(180, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .build()

    /**
     * Real YouTube Data API v3 **Resumable Upload** (`uploadType=resumable&part=snippet,status`).
     * Streams the MP4/WebM file cleanly from disk with live byte-level progress callbacks so
     * multi-hundred-MB 4K videos never overflow device RAM.
     */
    suspend fun uploadVideo(
        accessToken: String,
        videoFile: File,
        metadata: YouTubeMetadata,
        privacyStatus: String,
        scheduledPublishIso: String? = null,
        locationDescription: String = ViralSeoTagEngine.DEFAULT_YOUTUBE_LOCATION,
        defaultLanguage: String = ViralSeoTagEngine.DEFAULT_YOUTUBE_LANGUAGE,
        defaultAudioLanguage: String = ViralSeoTagEngine.DEFAULT_YOUTUBE_AUDIO_LANGUAGE,
        categoryId: String = ViralSeoTagEngine.DEFAULT_YOUTUBE_CATEGORY_ID,
        onRegisterCall: (Call?) -> Unit = {},
        isCancelled: () -> Boolean = { false },
        onProgress: (Float) -> Unit = {}
    ): YouTubeUploadResult = withContext(Dispatchers.IO) {
        val cleanToken = accessToken.trim().removePrefix("Bearer ").trim()
        if (cleanToken.isBlank()) {
            return@withContext YouTubeUploadResult(
                success = false,
                message = "Sign in with Google or paste a Bearer token (youtube.upload scope) first."
            )
        }
        if (!videoFile.exists() || videoFile.length() == 0L) {
            return@withContext YouTubeUploadResult(
                success = false,
                message = "Rendered video file is missing."
            )
        }
        if (isCancelled()) {
            return@withContext YouTubeUploadResult(success = false, message = "Upload cancelled")
        }

        val mimeType = if (videoFile.name.endsWith(".webm", ignoreCase = true)) {
            "video/webm"
        } else {
            "video/mp4"
        }
        val fileLength = videoFile.length()

        val snippet = JSONObject().apply {
            put("title", metadata.title.ifBlank { "Deshi Katha Comedy Episode" }.take(100))
            put("description", metadata.description)
            put("tags", JSONArray(metadata.tags))
            put("categoryId", categoryId.ifBlank { "23" }) // Comedy category on YouTube
            put("defaultLanguage", defaultLanguage.ifBlank { "hi" })
            put("defaultAudioLanguage", defaultAudioLanguage.ifBlank { "hi" })
        }
        val status = JSONObject().apply {
            val effectivePrivacy = if (!scheduledPublishIso.isNullOrBlank()) "private" else privacyStatus.lowercase()
            put("privacyStatus", effectivePrivacy)
            if (!scheduledPublishIso.isNullOrBlank()) {
                put("publishAt", scheduledPublishIso)
            }
            put("selfDeclaredMadeForKids", false)
        }
        val recordingDetails = JSONObject().apply {
            put("locationDescription", locationDescription.ifBlank { "India" })
        }
        val payloadJson = JSONObject().apply {
            put("snippet", snippet)
            put("status", status)
            put("recordingDetails", recordingDetails)
        }.toString()

        // Step 1: Initiate YouTube Resumable Upload Session
        onProgress(0.03f)
        val initRequest = Request.Builder()
            .url("https://www.googleapis.com/upload/youtube/v3/videos?uploadType=resumable&part=snippet,status,recordingDetails")
            .header("Authorization", "Bearer $cleanToken")
            .header("X-Upload-Content-Length", fileLength.toString())
            .header("X-Upload-Content-Type", mimeType)
            .post(payloadJson.toRequestBody("application/json; charset=UTF-8".toMediaType()))
            .build()

        val initCall = client.newCall(initRequest)
        onRegisterCall(initCall)
        val uploadSessionUrl: String = try {
            initCall.execute().use { initResp ->
                if (!initResp.isSuccessful) {
                    val raw = initResp.body?.string().orEmpty()
                    val errMsg = runCatching {
                        JSONObject(raw).optJSONObject("error")?.optString("message")
                    }.getOrNull() ?: "HTTP ${initResp.code}: ${initResp.message}"
                    return@withContext YouTubeUploadResult(
                        success = false,
                        message = "YouTube session init failed: $errMsg"
                    )
                }
                initResp.header("Location")?.takeIf(String::isNotBlank)
                    ?: return@withContext YouTubeUploadResult(
                        success = false,
                        message = "YouTube API did not return a resumable upload Location URL."
                    )
            }
        } catch (e: Exception) {
            onRegisterCall(null)
            return@withContext if (isCancelled() || initCall.isCanceled()) {
                YouTubeUploadResult(success = false, message = "Upload cancelled")
            } else {
                YouTubeUploadResult(
                    success = false,
                    message = "Upload init failed: ${e.localizedMessage ?: "Network error"}"
                )
            }
        }

        // Step 2: Stream Video Bytes via PUT with live byte progress callbacks
        val streamingBody = object : RequestBody() {
            override fun contentType(): MediaType = mimeType.toMediaType()
            override fun contentLength(): Long = fileLength
            override fun writeTo(sink: BufferedSink) {
                val buffer = ByteArray(64 * 1024)
                var uploaded = 0L
                var lastReportedPct = -1
                videoFile.inputStream().use { input ->
                    while (true) {
                        if (isCancelled()) {
                            throw InterruptedIOException("Upload cancelled")
                        }
                        val read = input.read(buffer)
                        if (read <= 0) break
                        sink.write(buffer, 0, read)
                        uploaded += read
                        val frac = (uploaded.toFloat() / fileLength.coerceAtLeast(1L)).coerceIn(0.04f, 0.98f)
                        val pctInt = (frac * 100f).toInt()
                        if (pctInt != lastReportedPct) {
                            lastReportedPct = pctInt
                            onProgress(frac)
                        }
                    }
                }
            }
        }

        val uploadRequest = Request.Builder()
            .url(uploadSessionUrl)
            .header("Content-Length", fileLength.toString())
            .header("Content-Type", mimeType)
            .put(streamingBody)
            .build()

        val uploadCall = client.newCall(uploadRequest)
        onRegisterCall(uploadCall)
        return@withContext try {
            uploadCall.execute().use { response ->
                val raw = response.body?.string().orEmpty()
                if (response.isSuccessful) {
                    onProgress(1f)
                    val json = runCatching { JSONObject(raw) }.getOrNull()
                    val videoId = json?.optString("id")?.takeIf(String::isNotBlank)
                    val videoUrl = videoId?.let { "https://youtu.be/$it" }
                    YouTubeUploadResult(
                        success = true,
                        videoId = videoId,
                        videoUrl = videoUrl,
                        message = if (!scheduledPublishIso.isNullOrBlank()) {
                            "Scheduled on YouTube (${videoUrl ?: "OK"})"
                        } else {
                            "Uploaded to YouTube (${videoUrl ?: "OK"})"
                        }
                    )
                } else {
                    val errMsg = runCatching {
                        JSONObject(raw).optJSONObject("error")?.optString("message")
                    }.getOrNull() ?: "HTTP ${response.code}: ${response.message}"
                    YouTubeUploadResult(success = false, message = "YouTube API error: $errMsg")
                }
            }
        } catch (e: Exception) {
            if (isCancelled() || uploadCall.isCanceled()) {
                YouTubeUploadResult(success = false, message = "Upload cancelled")
            } else {
                YouTubeUploadResult(success = false, message = "Upload failed: ${e.localizedMessage ?: "Network error"}")
            }
        } finally {
            onRegisterCall(null)
        }
    }

    /**
     * Sets a custom thumbnail on an uploaded YouTube video/Short via YouTube Data API v3 `thumbnails.set`.
     */
    suspend fun uploadThumbnail(
        accessToken: String,
        videoId: String,
        imageFile: File,
        onRegisterCall: (Call?) -> Unit = {},
        isCancelled: () -> Boolean = { false }
    ): YouTubeUploadResult = withContext(Dispatchers.IO) {
        val cleanToken = accessToken.trim().removePrefix("Bearer ").trim()
        val cleanVideoId = videoId.trim()
        if (cleanToken.isBlank() || cleanVideoId.isBlank() || !imageFile.exists() || imageFile.length() == 0L) {
            return@withContext YouTubeUploadResult(success = false, message = "Skipped thumbnail upload (missing token, videoId, or file).")
        }
        if (isCancelled()) {
            return@withContext YouTubeUploadResult(success = false, message = "Upload cancelled")
        }
        val mimeType = if (imageFile.name.endsWith(".png", ignoreCase = true)) "image/png" else "image/jpeg"
        val bytes = runCatching { imageFile.readBytes() }.getOrElse {
            return@withContext YouTubeUploadResult(success = false, message = "Failed to read thumbnail image.")
        }
        val request = Request.Builder()
            .url("https://www.googleapis.com/upload/youtube/v3/thumbnails/set?videoId=$cleanVideoId&uploadType=media")
            .header("Authorization", "Bearer $cleanToken")
            .post(bytes.toRequestBody(mimeType.toMediaType()))
            .build()

        val call = client.newCall(request)
        onRegisterCall(call)
        return@withContext try {
            call.execute().use { resp ->
                if (resp.isSuccessful) {
                    YouTubeUploadResult(
                        success = true,
                        videoId = cleanVideoId,
                        videoUrl = "https://youtube.com/shorts/$cleanVideoId",
                        message = "Custom 9:16 Thumbnail attached!"
                    )
                } else {
                    YouTubeUploadResult(
                        success = false,
                        videoId = cleanVideoId,
                        message = "Video uploaded, thumbnail returned HTTP ${resp.code}"
                    )
                }
            }
        } catch (e: Exception) {
            YouTubeUploadResult(
                success = false,
                videoId = cleanVideoId,
                message = "Video uploaded, thumbnail failed: ${e.localizedMessage ?: "Network error"}"
            )
        } finally {
            onRegisterCall(null)
        }
    }
}

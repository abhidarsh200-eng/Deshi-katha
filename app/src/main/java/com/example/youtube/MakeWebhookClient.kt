package com.example.youtube

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okio.BufferedSink
import org.json.JSONObject
import java.io.File
import java.io.InterruptedIOException
import java.util.concurrent.TimeUnit

data class MakeWebhookUploadResult(
    val success: Boolean,
    val statusCode: Int = 0,
    val youtubeUrl: String? = null,
    val youtubeVideoId: String? = null,
    val message: String
)

data class CloudinaryUploadResult(
    val success: Boolean,
    val secureUrl: String? = null,
    val message: String,
    val usedChunkedUpload: Boolean = false,
    val chunkCount: Int = 1
)

data class CloudinaryChunkRange(
    val chunkIndex: Int,
    val totalChunks: Int,
    val startByte: Long,
    val endByteInclusive: Long,
    val totalBytes: Long
) {
    val byteLength: Long
        get() = (endByteInclusive - startByte + 1L).coerceAtLeast(1L)

    val contentRangeHeader: String
        get() = "bytes $startByte-$endByteInclusive/$totalBytes"
}

/**
 * Handles:
 * 1. Optional direct unsigned video uploads to Cloudinary (`https://api.cloudinary.com/v1_1/<cloudName>/video/upload`)
 *    to obtain a permanent direct `secure_url` automatically with zero manual link pasting.
 * 2. Sending JSON payloads (`videoUrl`, `title`, `description`, `tags`, `privacy`) to a
 *    permanently saved Make.com Custom Webhook URL (`Content-Type: application/json`),
 *    also converting Google Drive share links into direct download URLs when used manually.
 */
class MakeWebhookClient {

    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(600, TimeUnit.SECONDS)
        .readTimeout(300, TimeUnit.SECONDS)
        .build()

    suspend fun uploadVideoToCloudinaryUnsigned(
        cloudName: String,
        uploadPreset: String,
        videoFile: File,
        onRegisterCall: (Call?) -> Unit = {},
        isCancelled: () -> Boolean = { false },
        onProgress: (Float) -> Unit = {}
    ): CloudinaryUploadResult = withContext(Dispatchers.IO) {
        val cleanCloud = cloudName.trim()
        val cleanPreset = uploadPreset.trim()
        if (cleanCloud.isBlank() || cleanPreset.isBlank()) {
            return@withContext CloudinaryUploadResult(
                success = false,
                message = "Enter both Cloudinary Cloud Name and Unsigned Upload Preset first."
            )
        }
        if (!videoFile.exists() || videoFile.length() == 0L) {
            return@withContext CloudinaryUploadResult(
                success = false,
                message = "Rendered video file is missing for Cloudinary upload."
            )
        }
        if (isCancelled()) {
            return@withContext CloudinaryUploadResult(
                success = false,
                message = "Upload cancelled"
            )
        }

        val mimeType = if (videoFile.name.endsWith(".webm", ignoreCase = true)) {
            "video/webm"
        } else {
            "video/mp4"
        }
        val uploadFileName = if (mimeType.contains("mp4", ignoreCase = true)) {
            "episode.mp4"
        } else {
            "episode.webm"
        }
        val fileLength = videoFile.length().coerceAtLeast(1L)
        val endpoint = "https://api.cloudinary.com/v1_1/$cleanCloud/video/upload"

        // Safety net for >90 MB files: automatically upload in 20 MB chunks using X-Unique-Upload-Id + Content-Range
        if (shouldUseChunkedCloudinaryUpload(fileLength)) {
            return@withContext uploadVideoToCloudinaryChunkedUnsigned(
                endpoint = endpoint,
                cleanPreset = cleanPreset,
                videoFile = videoFile,
                mimeType = mimeType,
                uploadFileName = uploadFileName,
                fileLength = fileLength,
                onRegisterCall = onRegisterCall,
                isCancelled = isCancelled,
                onProgress = onProgress
            )
        }

        val streamingBody = object : RequestBody() {
            override fun contentType(): MediaType = mimeType.toMediaType()
            override fun contentLength(): Long = fileLength
            override fun writeTo(sink: BufferedSink) {
                val buffer = ByteArray(64 * 1024)
                var uploaded = 0L
                var lastPct = -1
                var lastEmitMs = 0L
                videoFile.inputStream().use { input ->
                    while (true) {
                        if (isCancelled()) {
                            throw InterruptedIOException("Upload cancelled")
                        }
                        val read = input.read(buffer)
                        if (read <= 0) break
                        sink.write(buffer, 0, read)
                        uploaded += read
                        val frac = (uploaded.toFloat() / fileLength.toFloat()).coerceIn(0.02f, 0.96f)
                        val pct = (frac * 100f).toInt()
                        val nowMs = android.os.SystemClock.elapsedRealtime()
                        if (pct != lastPct && (nowMs - lastEmitMs >= 300L || pct >= 96)) {
                            lastPct = pct
                            lastEmitMs = nowMs
                            onProgress(frac)
                        }
                    }
                }
            }
        }

        val formBody = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart("upload_preset", cleanPreset)
            .addFormDataPart("file", uploadFileName, streamingBody)
            .build()

        onProgress(0.02f)
        val request = Request.Builder()
            .url(endpoint)
            .post(formBody)
            .build()

        val call = client.newCall(request)
        onRegisterCall(call)
        return@withContext try {
            call.execute().use { response ->
                val rawBody = response.body?.string().orEmpty()
                if (response.isSuccessful) {
                    val json = runCatching { JSONObject(rawBody) }.getOrNull()
                    val rawSecureUrl = json?.optString("secure_url")?.trim()?.takeIf { it.startsWith("http", ignoreCase = true) }
                        ?: json?.optString("url")?.trim()?.takeIf { it.startsWith("http", ignoreCase = true) }
                    if (rawSecureUrl != null) {
                        onProgress(1f)
                        CloudinaryUploadResult(
                            success = true,
                            secureUrl = rawSecureUrl,
                            message = "Uploaded to Cloudinary ($uploadFileName)"
                        )
                    } else {
                        CloudinaryUploadResult(
                            success = false,
                            message = "Cloudinary response missing secure_url."
                        )
                    }
                } else if (response.code == 413) {
                    // Automatic HTTP 413 fallback to 20 MB chunked upload
                    uploadVideoToCloudinaryChunkedUnsigned(
                        endpoint = endpoint,
                        cleanPreset = cleanPreset,
                        videoFile = videoFile,
                        mimeType = mimeType,
                        uploadFileName = uploadFileName,
                        fileLength = fileLength,
                        onRegisterCall = onRegisterCall,
                        isCancelled = isCancelled,
                        onProgress = onProgress
                    )
                } else {
                    val errMsg = runCatching {
                        JSONObject(rawBody).optJSONObject("error")?.optString("message")
                    }.getOrNull()?.takeIf { it.isNotBlank() }
                        ?: "HTTP ${response.code}: ${response.message}"
                    CloudinaryUploadResult(
                        success = false,
                        message = "Cloudinary upload failed: $errMsg"
                    )
                }
            }
        } catch (e: Exception) {
            if (isCancelled() || call.isCanceled()) {
                CloudinaryUploadResult(
                    success = false,
                    message = "Upload cancelled"
                )
            } else {
                CloudinaryUploadResult(
                    success = false,
                    message = "Cloudinary upload failed: ${e.localizedMessage ?: "Network error"}"
                )
            }
        } finally {
            onRegisterCall(null)
        }
    }

    /**
     * Uploads large video files (>90 MB) in 20 MB chunks using Cloudinary's
     * `X-Unique-Upload-Id` and `Content-Range: bytes start-end/total` headers.
     */
    private fun uploadVideoToCloudinaryChunkedUnsigned(
        endpoint: String,
        cleanPreset: String,
        videoFile: File,
        mimeType: String,
        uploadFileName: String,
        fileLength: Long,
        onRegisterCall: (Call?) -> Unit,
        isCancelled: () -> Boolean,
        onProgress: (Float) -> Unit
    ): CloudinaryUploadResult {
        val chunks = buildCloudinaryChunkRanges(fileLength, CLOUDINARY_CHUNK_SIZE_BYTES)
        val uniqueUploadId = "dk_${System.currentTimeMillis()}_${java.util.UUID.randomUUID().toString().replace("-", "").take(12)}"
        var finalSecureUrl: String? = null

        onProgress(0.02f)
        try {
            for (chunk in chunks) {
                if (isCancelled()) {
                    return CloudinaryUploadResult(
                        success = false,
                        message = "Upload cancelled",
                        usedChunkedUpload = true,
                        chunkCount = chunks.size
                    )
                }

                val chunkBody = object : RequestBody() {
                    override fun contentType(): MediaType = mimeType.toMediaType()
                    override fun contentLength(): Long = chunk.byteLength
                    override fun writeTo(sink: BufferedSink) {
                        val buffer = ByteArray(64 * 1024)
                        var remainingInChunk = chunk.byteLength
                        var uploadedInChunk = 0L
                        var lastPct = -1
                        var lastEmitMs = 0L
                        java.io.RandomAccessFile(videoFile, "r").use { raf ->
                            raf.seek(chunk.startByte)
                            while (remainingInChunk > 0L) {
                                if (isCancelled()) {
                                    throw InterruptedIOException("Upload cancelled")
                                }
                                val toRead = minOf(buffer.size.toLong(), remainingInChunk).toInt()
                                val read = raf.read(buffer, 0, toRead)
                                if (read <= 0) break
                                sink.write(buffer, 0, read)
                                remainingInChunk -= read.toLong()
                                uploadedInChunk += read.toLong()
                                val totalUploadedSoFar = chunk.startByte + uploadedInChunk
                                val frac = (totalUploadedSoFar.toFloat() / fileLength.toFloat()).coerceIn(0.02f, 0.96f)
                                val pct = (frac * 100f).toInt()
                                val nowMs = android.os.SystemClock.elapsedRealtime()
                                if (pct != lastPct && (nowMs - lastEmitMs >= 300L || pct >= 96)) {
                                    lastPct = pct
                                    lastEmitMs = nowMs
                                    onProgress(frac)
                                }
                            }
                        }
                    }
                }

                val formBody = MultipartBody.Builder()
                    .setType(MultipartBody.FORM)
                    .addFormDataPart("upload_preset", cleanPreset)
                    .addFormDataPart("file", uploadFileName, chunkBody)
                    .build()

                val request = Request.Builder()
                    .url(endpoint)
                    .header("X-Unique-Upload-Id", uniqueUploadId)
                    .header("Content-Range", chunk.contentRangeHeader)
                    .post(formBody)
                    .build()

                val call = client.newCall(request)
                onRegisterCall(call)
                call.execute().use { response ->
                    val rawBody = response.body?.string().orEmpty()
                    if (!response.isSuccessful) {
                        val errMsg = runCatching {
                            JSONObject(rawBody).optJSONObject("error")?.optString("message")
                        }.getOrNull()?.takeIf { it.isNotBlank() }
                            ?: "HTTP ${response.code}: ${response.message}"
                        return CloudinaryUploadResult(
                            success = false,
                            message = "Cloudinary chunk ${chunk.chunkIndex + 1}/${chunks.size} upload failed: $errMsg",
                            usedChunkedUpload = true,
                            chunkCount = chunks.size
                        )
                    }
                    val json = runCatching { JSONObject(rawBody) }.getOrNull()
                    val candidateUrl = json?.optString("secure_url")?.trim()?.takeIf { it.startsWith("http", ignoreCase = true) }
                        ?: json?.optString("url")?.trim()?.takeIf { it.startsWith("http", ignoreCase = true) }
                    if (candidateUrl != null) {
                        finalSecureUrl = candidateUrl
                    }
                }
            }

            return if (finalSecureUrl != null) {
                onProgress(1f)
                CloudinaryUploadResult(
                    success = true,
                    secureUrl = finalSecureUrl,
                    message = "Uploaded to Cloudinary in ${chunks.size} chunks ($uploadFileName)",
                    usedChunkedUpload = true,
                    chunkCount = chunks.size
                )
            } else {
                CloudinaryUploadResult(
                    success = false,
                    message = "Cloudinary chunked upload response missing secure_url.",
                    usedChunkedUpload = true,
                    chunkCount = chunks.size
                )
            }
        } catch (e: Exception) {
            return if (isCancelled()) {
                CloudinaryUploadResult(
                    success = false,
                    message = "Upload cancelled",
                    usedChunkedUpload = true,
                    chunkCount = chunks.size
                )
            } else {
                CloudinaryUploadResult(
                    success = false,
                    message = "Cloudinary chunked upload failed: ${e.localizedMessage ?: "Network error"}",
                    usedChunkedUpload = true,
                    chunkCount = chunks.size
                )
            }
        } finally {
            onRegisterCall(null)
        }
    }

    /**
     * Unsigned image upload to Cloudinary (`https://api.cloudinary.com/v1_1/<cloudName>/image/upload`)
     * for 9:16 Shorts Thumbnails so Make.com receives a permanent `thumbnailUrl`.
     */
    suspend fun uploadImageToCloudinaryUnsigned(
        cloudName: String,
        uploadPreset: String,
        imageFile: File,
        onRegisterCall: (Call?) -> Unit = {},
        isCancelled: () -> Boolean = { false }
    ): CloudinaryUploadResult = withContext(Dispatchers.IO) {
        val cleanCloud = cloudName.trim()
        val cleanPreset = uploadPreset.trim()
        if (cleanCloud.isBlank() || cleanPreset.isBlank()) {
            return@withContext CloudinaryUploadResult(
                success = false,
                message = "Cloudinary Cloud Name and Upload Preset required for thumbnail upload."
            )
        }
        if (!imageFile.exists() || imageFile.length() == 0L) {
            return@withContext CloudinaryUploadResult(
                success = false,
                message = "Thumbnail file missing."
            )
        }
        if (isCancelled()) {
            return@withContext CloudinaryUploadResult(success = false, message = "Upload cancelled")
        }

        val mimeType = if (imageFile.name.endsWith(".png", ignoreCase = true)) "image/png" else "image/jpeg"
        val bytes = runCatching { imageFile.readBytes() }.getOrElse {
            return@withContext CloudinaryUploadResult(success = false, message = "Failed to read thumbnail bytes.")
        }
        val formBody = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart("upload_preset", cleanPreset)
            .addFormDataPart("file", imageFile.name, bytes.toRequestBody(mimeType.toMediaType()))
            .build()

        val endpoint = "https://api.cloudinary.com/v1_1/$cleanCloud/image/upload"
        val request = Request.Builder().url(endpoint).post(formBody).build()
        val call = client.newCall(request)
        onRegisterCall(call)
        return@withContext try {
            call.execute().use { response ->
                val rawBody = response.body?.string().orEmpty()
                if (response.isSuccessful) {
                    val json = runCatching { JSONObject(rawBody) }.getOrNull()
                    val secureUrl = json?.optString("secure_url")?.trim()?.takeIf { it.startsWith("http", ignoreCase = true) }
                        ?: json?.optString("url")?.trim()?.takeIf { it.startsWith("http", ignoreCase = true) }
                    if (secureUrl != null) {
                        CloudinaryUploadResult(success = true, secureUrl = secureUrl, message = "Thumbnail uploaded")
                    } else {
                        CloudinaryUploadResult(success = false, message = "Cloudinary thumbnail response missing secure_url.")
                    }
                } else {
                    CloudinaryUploadResult(success = false, message = "Thumbnail upload HTTP ${response.code}")
                }
            }
        } catch (e: Exception) {
            if (isCancelled() || call.isCanceled()) {
                CloudinaryUploadResult(success = false, message = "Upload cancelled")
            } else {
                CloudinaryUploadResult(success = false, message = "Thumbnail upload failed: ${e.localizedMessage ?: "Network error"}")
            }
        } finally {
            onRegisterCall(null)
        }
    }

    suspend fun sendUrlToAutomation(
        webhookUrl: String,
        rawVideoFileUrl: String,
        title: String,
        description: String,
        tags: List<String>,
        privacy: String,
        scheduleTime: String = "",
        madeForKids: Boolean = false,
        isShort: Boolean = false,
        alsoInstagram: Boolean = false,
        instagramCaption: String = "",
        thumbnailUrl: String? = null,
        country: String = ViralSeoTagEngine.DEFAULT_YOUTUBE_COUNTRY,
        location: String = ViralSeoTagEngine.DEFAULT_YOUTUBE_LOCATION,
        defaultLanguage: String = ViralSeoTagEngine.DEFAULT_YOUTUBE_LANGUAGE,
        defaultAudioLanguage: String = ViralSeoTagEngine.DEFAULT_YOUTUBE_AUDIO_LANGUAGE,
        categoryId: String = ViralSeoTagEngine.DEFAULT_YOUTUBE_CATEGORY_ID,
        onRegisterCall: (Call?) -> Unit = {},
        isCancelled: () -> Boolean = { false },
        onProgress: (Float) -> Unit = {}
    ): MakeWebhookUploadResult = withContext(Dispatchers.IO) {
        val cleanWebhookUrl = webhookUrl.trim()
        if (!cleanWebhookUrl.startsWith("https://", ignoreCase = true) &&
            !cleanWebhookUrl.startsWith("http://", ignoreCase = true)
        ) {
            return@withContext MakeWebhookUploadResult(
                success = false,
                message = "Enter a valid Make.com Webhook URL (https://hook...make.com/...) first."
            )
        }

        val convertedUrl = convertToDirectDownloadUrl(rawVideoFileUrl).trim()
        if (convertedUrl.isBlank() ||
            (!convertedUrl.startsWith("https://", ignoreCase = true) &&
                !convertedUrl.startsWith("http://", ignoreCase = true))
        ) {
            return@withContext MakeWebhookUploadResult(
                success = false,
                message = "Cloudinary MP4 URL is missing or empty — stopped before calling Make.com webhook."
            )
        }

        if (isCancelled()) {
            return@withContext MakeWebhookUploadResult(
                success = false,
                message = "Upload cancelled"
            )
        }

        val payloadModel = try {
            buildWebhookPayload(
                rawVideoFileUrl = convertedUrl,
                title = title,
                description = description,
                tags = tags,
                privacy = privacy,
                scheduleTime = scheduleTime,
                madeForKids = madeForKids,
                isShort = isShort,
                alsoInstagram = alsoInstagram,
                instagramCaption = instagramCaption,
                thumbnailUrl = thumbnailUrl,
                country = country,
                location = location,
                defaultLanguage = defaultLanguage,
                defaultAudioLanguage = defaultAudioLanguage,
                categoryId = categoryId
            )
        } catch (e: IllegalArgumentException) {
            return@withContext MakeWebhookUploadResult(
                success = false,
                message = e.message ?: "Cloudinary MP4 URL is missing or empty — stopped before calling Make.com webhook."
            )
        }
        val jsonPayload = payloadModel.toJsonString()

        onProgress(0.35f)
        val request = Request.Builder()
            .url(cleanWebhookUrl)
            .header("Content-Type", "application/json")
            .post(jsonPayload.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()

        onProgress(0.65f)
        val call = client.newCall(request)
        onRegisterCall(call)
        return@withContext try {
            call.execute().use { response ->
                val rawBody = response.body?.string().orEmpty()
                if (response.isSuccessful) {
                    onProgress(1f)
                    val parsedUrl = extractYouTubeUrlFromResponse(rawBody)
                    val parsedId = extractVideoIdFromYouTubeUrl(parsedUrl)
                    val destLabel = if (isShort && alsoInstagram) {
                        "🎉 Published to Deshi Katha YouTube + Instagram Reels!"
                    } else {
                        "🎉 Published to Deshi Katha YouTube!"
                    }
                    MakeWebhookUploadResult(
                        success = true,
                        statusCode = response.code,
                        youtubeUrl = parsedUrl,
                        youtubeVideoId = parsedId,
                        message = destLabel
                    )
                } else {
                    MakeWebhookUploadResult(
                        success = false,
                        statusCode = response.code,
                        message = "Webhook error HTTP ${response.code}: ${response.message}"
                    )
                }
            }
        } catch (e: Exception) {
            if (isCancelled() || call.isCanceled()) {
                MakeWebhookUploadResult(
                    success = false,
                    message = "Upload cancelled"
                )
            } else {
                MakeWebhookUploadResult(
                    success = false,
                    message = "Webhook send failed: ${e.localizedMessage ?: "Network error"}"
                )
            }
        } finally {
            onRegisterCall(null)
        }
    }

    data class MakeWebhookPayload(
        val url: String,
        val video_url: String,
        val videoUrl: String,
        val title: String,
        val description: String,
        val tags: String,
        val privacy: String,
        val privacyStatus: String,
        val scheduleTime: String,
        val publishAt: String?,
        val madeForKids: Boolean,
        val is_short: Boolean,
        val isShort: Boolean,
        val also_instagram: Boolean,
        val thumbnail_url: String,
        val thumbnailUrl: String?,
        val instagram_caption: String?,
        val country: String = ViralSeoTagEngine.DEFAULT_YOUTUBE_COUNTRY,
        val location: String = ViralSeoTagEngine.DEFAULT_YOUTUBE_LOCATION,
        val defaultLanguage: String = ViralSeoTagEngine.DEFAULT_YOUTUBE_LANGUAGE,
        val defaultAudioLanguage: String = ViralSeoTagEngine.DEFAULT_YOUTUBE_AUDIO_LANGUAGE,
        val categoryId: String = ViralSeoTagEngine.DEFAULT_YOUTUBE_CATEGORY_ID
    ) {
        fun toJsonString(): String {
            return runCatching {
                JSONObject().apply {
                    put("url", url)
                    put("video_url", video_url)
                    put("videoUrl", videoUrl)
                    put("thumbnail_url", thumbnail_url)
                    if (!thumbnailUrl.isNullOrEmpty()) {
                        put("thumbnailUrl", thumbnailUrl)
                    }
                    put("title", title)
                    put("description", description)
                    put("tags", tags)
                    put("privacy", privacy)
                    put("privacyStatus", privacyStatus)
                    put("scheduleTime", scheduleTime)
                    if (!publishAt.isNullOrEmpty()) {
                        put("publishAt", publishAt)
                    }
                    put("madeForKids", madeForKids)
                    put("isShort", isShort)
                    put("is_short", is_short)
                    put("also_instagram", also_instagram)
                    if (instagram_caption != null) {
                        put("instagram_caption", instagram_caption)
                    }
                    put("country", country)
                    put("location", location)
                    put("defaultLanguage", defaultLanguage)
                    put("defaultAudioLanguage", defaultAudioLanguage)
                    put("categoryId", categoryId)
                }.toString()
            }.getOrElse {
                buildString {
                    append("{")
                    append("\"url\":\"").append(escapeJson(url)).append("\",")
                    append("\"video_url\":\"").append(escapeJson(video_url)).append("\",")
                    append("\"videoUrl\":\"").append(escapeJson(videoUrl)).append("\",")
                    append("\"thumbnail_url\":\"").append(escapeJson(thumbnail_url)).append("\",")
                    if (!thumbnailUrl.isNullOrEmpty()) {
                        append("\"thumbnailUrl\":\"").append(escapeJson(thumbnailUrl)).append("\",")
                    }
                    append("\"title\":\"").append(escapeJson(title)).append("\",")
                    append("\"description\":\"").append(escapeJson(description)).append("\",")
                    append("\"tags\":\"").append(escapeJson(tags)).append("\",")
                    append("\"privacy\":\"").append(escapeJson(privacy)).append("\",")
                    append("\"privacyStatus\":\"").append(escapeJson(privacyStatus)).append("\",")
                    append("\"scheduleTime\":\"").append(escapeJson(scheduleTime)).append("\",")
                    if (!publishAt.isNullOrEmpty()) {
                        append("\"publishAt\":\"").append(escapeJson(publishAt)).append("\",")
                    }
                    append("\"madeForKids\":").append(madeForKids).append(",")
                    append("\"isShort\":").append(isShort).append(",")
                    append("\"is_short\":").append(is_short).append(",")
                    append("\"also_instagram\":").append(also_instagram).append(",")
                    if (instagram_caption != null) {
                        append("\"instagram_caption\":\"").append(escapeJson(instagram_caption)).append("\",")
                    }
                    append("\"country\":\"").append(escapeJson(country)).append("\",")
                    append("\"location\":\"").append(escapeJson(location)).append("\",")
                    append("\"defaultLanguage\":\"").append(escapeJson(defaultLanguage)).append("\",")
                    append("\"defaultAudioLanguage\":\"").append(escapeJson(defaultAudioLanguage)).append("\",")
                    append("\"categoryId\":\"").append(escapeJson(categoryId)).append("\"")
                    append("}")
                }
            }
        }

        private fun escapeJson(value: String): String = buildString(value.length + 16) {
            for (ch in value) {
                when (ch) {
                    '\\' -> append("\\\\")
                    '"' -> append("\\\"")
                    '\n' -> append("\\n")
                    '\r' -> append("\\r")
                    '\t' -> append("\\t")
                    else -> append(ch)
                }
            }
        }
    }

    companion object {
        const val CHUNKED_UPLOAD_THRESHOLD_BYTES = 90L * 1024L * 1024L // 90 MB threshold
        const val CLOUDINARY_CHUNK_SIZE_BYTES = 20L * 1024L * 1024L // 20 MB per chunk

        fun shouldUseChunkedCloudinaryUpload(fileSizeBytes: Long): Boolean {
            return fileSizeBytes > CHUNKED_UPLOAD_THRESHOLD_BYTES
        }

        /**
         * Splits [totalBytes] into 20 MB [CloudinaryChunkRange] windows with exact `Content-Range`
         * (`bytes start-end/total`) header values for Cloudinary's chunked upload protocol.
         */
        fun buildCloudinaryChunkRanges(
            totalBytes: Long,
            chunkSizeBytes: Long = CLOUDINARY_CHUNK_SIZE_BYTES
        ): List<CloudinaryChunkRange> {
            val safeTotal = totalBytes.coerceAtLeast(1L)
            val safeChunkSize = chunkSizeBytes.coerceAtLeast(5L * 1024L * 1024L)
            val totalChunks = ((safeTotal + safeChunkSize - 1L) / safeChunkSize).toInt().coerceAtLeast(1)
            val ranges = ArrayList<CloudinaryChunkRange>(totalChunks)
            var cursor = 0L
            var idx = 0
            while (cursor < safeTotal) {
                val endInclusive = minOf(cursor + safeChunkSize - 1L, safeTotal - 1L)
                ranges.add(
                    CloudinaryChunkRange(
                        chunkIndex = idx,
                        totalChunks = totalChunks,
                        startByte = cursor,
                        endByteInclusive = endInclusive,
                        totalBytes = safeTotal
                    )
                )
                cursor = endInclusive + 1L
                idx++
            }
            return ranges
        }

        /**
         * Builds the Make.com webhook payload:
         * - Always includes `url`, `video_url`, and `thumbnail_url` for both Main 16:9 Long Video and 9:16 Auto-Shorts.
         * - Throws IllegalArgumentException if the Cloudinary MP4 URL (`rawVideoFileUrl`) is missing or empty.
         * - For Main 16:9 Long Video (`isShort == false`): passes `is_short: false` and `also_instagram: false`
         *   so Make.com routes it ONLY to YouTube.
         * - For 9:16 Auto-Shorts (`isShort == true`): passes `is_short: true`, `also_instagram: <toggle state>`,
         *   `url`, `video_url`, `thumbnail_url`, and `instagram_caption`.
         */
        fun buildWebhookPayload(
            rawVideoFileUrl: String,
            title: String,
            description: String,
            tags: List<String>,
            privacy: String,
            scheduleTime: String = "",
            madeForKids: Boolean = false,
            isShort: Boolean = false,
            alsoInstagram: Boolean = false,
            instagramCaption: String = "",
            thumbnailUrl: String? = null,
            country: String = ViralSeoTagEngine.DEFAULT_YOUTUBE_COUNTRY,
            location: String = ViralSeoTagEngine.DEFAULT_YOUTUBE_LOCATION,
            defaultLanguage: String = ViralSeoTagEngine.DEFAULT_YOUTUBE_LANGUAGE,
            defaultAudioLanguage: String = ViralSeoTagEngine.DEFAULT_YOUTUBE_AUDIO_LANGUAGE,
            categoryId: String = ViralSeoTagEngine.DEFAULT_YOUTUBE_CATEGORY_ID
        ): MakeWebhookPayload {
            val convertedUrl = convertToDirectDownloadUrl(rawVideoFileUrl).trim()
            if (convertedUrl.isBlank() ||
                (!convertedUrl.startsWith("https://", ignoreCase = true) &&
                    !convertedUrl.startsWith("http://", ignoreCase = true))
            ) {
                throw IllegalArgumentException(
                    "Cloudinary MP4 URL is missing or empty — stopped before calling Make.com webhook."
                )
            }
            val cleanTitle = title.trim().ifBlank { "Deshi Katha Comedy Episode" }.take(100)
            val cleanSchedule = scheduleTime.trim()
            val effectivePrivacy = if (cleanSchedule.isNotEmpty()) {
                "private"
            } else {
                privacy.trim().lowercase().ifBlank { "unlisted" }
            }
            val sanitizedTagsCsv = sanitizeTagsForWebhook(tags)
            val cleanThumbUrl = thumbnailUrl?.trim()?.takeIf { it.startsWith("http", ignoreCase = true) }
            val effectiveAlsoInstagram = if (isShort) alsoInstagram else false
            val resolvedIgCaption = if (isShort) {
                instagramCaption.trim().ifBlank {
                    val leadHook = cleanTitle
                        .replace("#Shorts", "", ignoreCase = true)
                        .replace("#DeshiKatha", "", ignoreCase = true)
                        .trim()
                        .ifBlank { "फुलेरा पंचायत में मज़ाकिया कांड!" }
                    "😂 $leadHook\n\n" +
                        "💬 कमेंट में अपनी राय बताओ!\n" +
                        "🎬 पूरा एपिसोड YouTube पर (Link in Bio) — @deshikatha को फॉलो करें!\n\n" +
                        "#DeshiKatha #PanchayatComedy #Banrakas #SachivJi #Phulera #HindiComedy #DesiAnimation #ReelsIndia #ViralReels"
                }
            } else {
                null
            }

            return MakeWebhookPayload(
                url = convertedUrl,
                video_url = convertedUrl,
                videoUrl = convertedUrl,
                title = cleanTitle,
                description = description,
                tags = sanitizedTagsCsv,
                privacy = effectivePrivacy,
                privacyStatus = effectivePrivacy,
                scheduleTime = cleanSchedule,
                publishAt = cleanSchedule.takeIf { it.isNotEmpty() },
                madeForKids = madeForKids,
                is_short = isShort,
                isShort = isShort,
                also_instagram = effectiveAlsoInstagram,
                thumbnail_url = cleanThumbUrl.orEmpty(),
                thumbnailUrl = cleanThumbUrl,
                instagram_caption = resolvedIgCaption,
                country = country.trim().ifBlank { ViralSeoTagEngine.DEFAULT_YOUTUBE_COUNTRY },
                location = location.trim().ifBlank { ViralSeoTagEngine.DEFAULT_YOUTUBE_LOCATION },
                defaultLanguage = defaultLanguage.trim().ifBlank { ViralSeoTagEngine.DEFAULT_YOUTUBE_LANGUAGE },
                defaultAudioLanguage = defaultAudioLanguage.trim().ifBlank { ViralSeoTagEngine.DEFAULT_YOUTUBE_AUDIO_LANGUAGE },
                categoryId = categoryId.trim().ifBlank { ViralSeoTagEngine.DEFAULT_YOUTUBE_CATEGORY_ID }
            )
        }

        private val DRIVE_FILE_REGEX = Regex(
            "https?://drive\\.google\\.com/file/d/([a-zA-Z0-9_-]+)(?:[/?#].*)?",
            RegexOption.IGNORE_CASE
        )
        private val DRIVE_OPEN_REGEX = Regex(
            "https?://drive\\.google\\.com/open\\?(?:.*&)?id=([a-zA-Z0-9_-]+)(?:&.*)?",
            RegexOption.IGNORE_CASE
        )
        private val YOUTU_BE_REGEX = Regex(
            "https?://(?:www\\.)?youtu\\.be/([A-Za-z0-9_-]{6,})(?:\\?[^\\s\"'<>]*)?",
            RegexOption.IGNORE_CASE
        )
        private val YOUTUBE_WATCH_REGEX = Regex(
            "https?://(?:www\\.)?youtube\\.com/watch\\?(?:[^\\s\"'<>]*&)?v=([A-Za-z0-9_-]{6,})(?:[^\\s\"'<>]*)?",
            RegexOption.IGNORE_CASE
        )

        private val MULTI_SPACE_REGEX = Regex("\\s+")
        const val MAX_WEBHOOK_TAGS_CHARS = 449
        const val DEFAULT_HINDI_COMEDY_TAGS =
            "Deshi Katha, Panchayat, Panchayat Season 5, Phulera, Sachiv Ji, Pradhan Ji, " +
                "Banrakas, Binod, Dekh Raha Hai Binod, Manju Devi, Rinki, Vikas, Prahlad Cha, " +
                "Hindi Comedy Animation, Desi Cartoon Story, Village Comedy Hindi, Gaon Ki Kahani, " +
                "Funny Hindi Story, Hindi Horror Comedy, Panchayat Animation"

        /**
         * Sanitizes tags into a SINGLE comma-separated string (`tag1,tag2,...`) for Make.com's `split(1.tags; ,)`.
         * - Falls back to default Hindi comedy tags if empty
         * - Splits on commas/newlines, strips `#` symbols, trims extra spaces, removes duplicates & empties
         * - Joins with `,` strictly under 450 characters (<500 YouTube API limit)
         */
        fun sanitizeTagsForWebhook(rawTags: List<String>): String {
            val cleanedTokens = collectSanitizedTagTokens(rawTags)
            val effectiveTokens = if (cleanedTokens.isEmpty()) {
                collectSanitizedTagTokens(listOf(DEFAULT_HINDI_COMEDY_TAGS))
            } else {
                cleanedTokens
            }

            val joined = StringBuilder()
            for (tag in effectiveTokens) {
                val candidateLen = if (joined.isEmpty()) tag.length else joined.length + 1 + tag.length
                if (candidateLen <= MAX_WEBHOOK_TAGS_CHARS) {
                    if (joined.isNotEmpty()) joined.append(',')
                    joined.append(tag)
                }
            }
            return joined.toString()
        }

        private fun collectSanitizedTagTokens(inputs: List<String>): List<String> {
            val result = mutableListOf<String>()
            val seenLower = HashSet<String>()
            for (entry in inputs) {
                entry.split(',', '\n', '\r').forEach { part ->
                    val cleaned = part
                        .replace("#", "")
                        .replace(MULTI_SPACE_REGEX, " ")
                        .trim()
                    if (cleaned.isNotEmpty() && cleaned.length <= MAX_WEBHOOK_TAGS_CHARS) {
                        val key = cleaned.lowercase()
                        if (seenLower.add(key)) {
                            result.add(cleaned)
                        }
                    }
                }
            }
            return result
        }

        /**
         * Automatically converts Google Drive share links (`https://drive.google.com/file/d/<ID>/view...`)
         * into direct download URLs (`https://drive.google.com/uc?export=download&id=<ID>`).
         * Preserves raw Cloudinary `secure_url` values directly with zero on-the-fly transcoding.
         */
        fun convertToDirectDownloadUrl(rawUrl: String): String {
            val trimmed = rawUrl.trim()
            if (trimmed.isEmpty()) return ""

            DRIVE_FILE_REGEX.find(trimmed)?.groupValues?.getOrNull(1)?.let { fileId ->
                return "https://drive.google.com/uc?export=download&id=$fileId"
            }
            DRIVE_OPEN_REGEX.find(trimmed)?.groupValues?.getOrNull(1)?.let { fileId ->
                return "https://drive.google.com/uc?export=download&id=$fileId"
            }
            return trimmed
        }

        fun isGoogleDriveShareLink(rawUrl: String): Boolean {
            val trimmed = rawUrl.trim()
            return DRIVE_FILE_REGEX.containsMatchIn(trimmed) || DRIVE_OPEN_REGEX.containsMatchIn(trimmed)
        }

        internal fun extractYouTubeUrlFromResponse(rawBody: String): String? {
            if (rawBody.isBlank()) return null

            val fromJson = runCatching {
                val json = JSONObject(rawBody)
                val direct = listOf(
                    "youtubeUrl",
                    "youtube_url",
                    "videoUrl",
                    "video_url",
                    "url",
                    "link",
                    "youtubeLink"
                ).firstNotNullOfOrNull { key ->
                    json.optString(key).trim().takeIf { it.startsWith("http", ignoreCase = true) }
                }
                if (direct != null) {
                    direct
                } else {
                    val id = listOf("videoId", "video_id", "youtubeId", "id")
                        .firstNotNullOfOrNull { key ->
                            json.optString(key).trim().takeIf { it.isNotBlank() && !it.startsWith("http", ignoreCase = true) }
                        }
                    id?.let { "https://youtu.be/$it" }
                }
            }.getOrNull()

            if (!fromJson.isNullOrBlank()) {
                return normalizeToShortYouTubeUrlIfPossible(fromJson)
            }

            YOUTU_BE_REGEX.find(rawBody)?.value?.let { return it }
            YOUTUBE_WATCH_REGEX.find(rawBody)?.groupValues?.getOrNull(1)?.let { id ->
                return "https://youtu.be/$id"
            }
            return null
        }

        private fun normalizeToShortYouTubeUrlIfPossible(url: String): String {
            val trimmed = url.trim()
            YOUTUBE_WATCH_REGEX.find(trimmed)?.groupValues?.getOrNull(1)?.let { id ->
                return "https://youtu.be/$id"
            }
            return trimmed
        }

        internal fun extractVideoIdFromYouTubeUrl(url: String?): String? {
            if (url.isNullOrBlank()) return null
            YOUTU_BE_REGEX.find(url)?.groupValues?.getOrNull(1)?.let { return it }
            YOUTUBE_WATCH_REGEX.find(url)?.groupValues?.getOrNull(1)?.let { return it }
            return null
        }
    }
}

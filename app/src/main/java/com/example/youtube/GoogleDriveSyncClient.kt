package com.example.youtube

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.TimeUnit

data class DriveFileEntry(
    val id: String,
    val name: String,
    val mimeType: String,
    val modifiedTime: String,
    val sizeBytes: Long,
    val fileExtension: String = "",
    val webContentLink: String = "",
    val inlineContent: String? = null
) {
    val resolvedExtension: String
        get() = fileExtension.lowercase().ifBlank {
            name.substringAfterLast('.', "").lowercase()
        }

    /**
     * Resolves the direct download URL for a Drive file returned by Make.com:
     * 1. Prefers `webContentLink` (converting any Drive `/file/d/<id>/view` link to direct `uc?export=download&id=<id>`).
     * 2. Falls back to `https://drive.google.com/uc?export=download&id=${file.id}`.
     */
    val resolvedDownloadUrl: String
        get() {
            val candidate = webContentLink.trim()
            if (candidate.startsWith("https://", ignoreCase = true) ||
                candidate.startsWith("http://", ignoreCase = true)
            ) {
                return MakeWebhookClient.convertToDirectDownloadUrl(candidate)
            }
            val cleanId = id.trim()
            return if (cleanId.isNotEmpty()) {
                "https://drive.google.com/uc?export=download&id=$cleanId"
            } else {
                ""
            }
        }
}

data class DriveLatestEpisodeSelection(
    val mediaFile: DriveFileEntry?,
    val directorJsonFile: DriveFileEntry?,
    val thumbnailFile: DriveFileEntry?
) {
    val hasAnyEpisodeAsset: Boolean
        get() = mediaFile != null || directorJsonFile != null || thumbnailFile != null
}

data class DriveEpisodeDownloadResult(
    val folderId: String,
    val folderName: String,
    val selection: DriveLatestEpisodeSelection,
    val downloadedMediaFile: File?,
    val downloadedJsonText: String?,
    val downloadedThumbnailFile: File?,
    val downloadWarnings: List<String> = emptyList()
)

class DriveAuthException(val httpCode: Int, message: String) : IOException(message)

/**
 * Zero-Login Make.com Drive Sync Webhook client (+ optional direct Drive v3 fallback)
 * for 1-Tap Daily Sync from the user's `Deshi Katha Daily` folder.
 * Streams media & thumbnails in 64 KB chunks to disk to preserve Android memory & stability.
 */
class GoogleDriveSyncClient {

    private val client = OkHttpClient.Builder()
        .connectTimeout(25, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    /**
     * Zero-Login Episode Fetch (`📥 Load Latest Episode (Drive)`) via the user's Make.com
     * "Deshi Katha Fetch Episode" webhook URL:
     * 1. Calls `driveSyncWebhookUrl` via GET (and automatically falls back to POST if the webhook expects POST).
     * 2. Parses `{ files: [...] }` JSON and finds the newest `.mp4`, `.json`, and `.jpg`/`.png` files
     *    using `webContentLink` or `https://drive.google.com/uc?export=download&id=${file.id}`.
     * 3. Streams the `.json`, `.mp4`, and thumbnail blobs directly into local storage with friendly
     *    CORS / sharing fallback messages if any individual file fails.
     */
    suspend fun fetchLatestEpisodeFromWebhook(
        context: Context,
        webhookUrl: String,
        folderName: String = DEFAULT_DAILY_FOLDER_NAME,
        onStatus: (String) -> Unit = {}
    ): DriveEpisodeDownloadResult = withContext(Dispatchers.IO) {
        val cleanUrl = webhookUrl.trim()
        if (!cleanUrl.startsWith("https://", ignoreCase = true) &&
            !cleanUrl.startsWith("http://", ignoreCase = true)
        ) {
            throw IOException("Paste your Make.com 'Drive Sync Webhook URL' (https://hook...make.com/...) above first.")
        }

        onStatus("Fetching latest episode list from Make.com Drive Sync Webhook...")
        val rawJson = callDriveSyncWebhook(cleanUrl, folderName)
        val parsedFiles = parseFilesJsonArray(rawJson)
        if (parsedFiles.isEmpty()) {
            throw IOException(
                "Make.com webhook returned no files. Ensure your Make.com 'Deshi Katha Fetch Episode' scenario returns { \"files\": [ ... ] } from '$folderName'."
            )
        }

        val selection = selectLatestEpisodeFiles(parsedFiles)
        if (!selection.hasAnyEpisodeAsset) {
            throw IOException(
                "No .mp4, .json, or thumbnail (.jpg/.png) found in Make.com webhook response from '$folderName'."
            )
        }

        val syncDir = File(context.filesDir, "deshi_katha_project_db/drive_sync").apply {
            mkdirs()
        }
        syncDir.listFiles()?.forEach { old -> runCatching { old.delete() } }

        val warnings = mutableListOf<String>()

        val localJsonText: String? = selection.directorJsonFile?.let { jsonEntry ->
            val inline = jsonEntry.inlineContent?.trim()?.takeIf { it.startsWith("{") || it.startsWith("[") }
            if (inline != null) {
                inline
            } else {
                onStatus("Downloading ${jsonEntry.name}...")
                val tmpJsonFile = File(syncDir, sanitizeFileName(jsonEntry.name, "director_pack.json"))
                runCatching {
                    downloadDirectFileStreaming(jsonEntry, tmpJsonFile)
                    val text = tmpJsonFile.readText(Charsets.UTF_8).trim()
                    if (looksLikeHtmlLoginOrErrorPage(text)) {
                        throw IOException(buildFriendlyDownloadFallbackMessage(jsonEntry))
                    }
                    text
                }.getOrElse { err ->
                    warnings.add(err.localizedMessage ?: buildFriendlyDownloadFallbackMessage(jsonEntry))
                    null
                }
            }
        }

        val localMediaFile: File? = selection.mediaFile?.let { mediaEntry ->
            onStatus("Streaming ${mediaEntry.name} from Drive...")
            val destMedia = File(syncDir, sanitizeFileName(mediaEntry.name, "episode_media.mp4"))
            runCatching {
                downloadDirectFileStreaming(mediaEntry, destMedia)
                if (!destMedia.exists() || destMedia.length() < 128L || isHtmlFileHeader(destMedia)) {
                    destMedia.delete()
                    throw IOException(buildFriendlyDownloadFallbackMessage(mediaEntry))
                }
                destMedia
            }.getOrElse { err ->
                warnings.add(err.localizedMessage ?: buildFriendlyDownloadFallbackMessage(mediaEntry))
                null
            }
        }

        val localThumbFile: File? = selection.thumbnailFile?.let { thumbEntry ->
            onStatus("Downloading thumbnail ${thumbEntry.name}...")
            val destThumb = File(syncDir, sanitizeFileName(thumbEntry.name, "thumbnail.png"))
            runCatching {
                downloadDirectFileStreaming(thumbEntry, destThumb)
                if (!destThumb.exists() || destThumb.length() < 64L || isHtmlFileHeader(destThumb)) {
                    destThumb.delete()
                    throw IOException(buildFriendlyDownloadFallbackMessage(thumbEntry))
                }
                destThumb
            }.getOrElse { err ->
                warnings.add(err.localizedMessage ?: buildFriendlyDownloadFallbackMessage(thumbEntry))
                null
            }
        }

        if (localJsonText.isNullOrBlank() && localMediaFile == null && localThumbFile == null) {
            val detail = warnings.firstOrNull()
                ?: "Could not download episode files. Set Google Drive folder '$folderName' sharing to 'Anyone with the link (Viewer)' or return webContentLink from Make.com."
            throw IOException(detail)
        }

        DriveEpisodeDownloadResult(
            folderId = "make_webhook_sync",
            folderName = folderName,
            selection = selection,
            downloadedMediaFile = localMediaFile,
            downloadedJsonText = localJsonText,
            downloadedThumbnailFile = localThumbFile,
            downloadWarnings = warnings
        )
    }

    private fun callDriveSyncWebhook(webhookUrl: String, folderName: String): String {
        val getReq = Request.Builder()
            .url(webhookUrl)
            .get()
            .header("Accept", "application/json")
            .build()

        val getAttempt = runCatching {
            client.newCall(getReq).execute().use { resp ->
                val body = resp.body?.string().orEmpty().trim()
                if (resp.isSuccessful && body.isNotEmpty() && !body.equals("Accepted", ignoreCase = true)) {
                    return body
                }
                Pair(resp.code, body)
            }
        }.getOrNull()

        // Fallback to POST if Make.com webhook is configured for POST or GET returned empty/non-JSON
        val postPayload = """{"action":"fetch_latest_episode","folder":"$folderName"}"""
        val postReq = Request.Builder()
            .url(webhookUrl)
            .post(postPayload.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .header("Accept", "application/json")
            .build()

        client.newCall(postReq).execute().use { resp ->
            val body = resp.body?.string().orEmpty().trim()
            if (!resp.isSuccessful) {
                throw IOException(
                    "Drive Sync Webhook returned HTTP ${resp.code}. Verify your Make.com 'Deshi Katha Fetch Episode' webhook URL is active."
                )
            }
            if (body.equals("Accepted", ignoreCase = true)) {
                throw IOException(
                    "Make.com webhook returned 'Accepted' without file JSON. Add a 'Webhook response' module at the end of your Make.com scenario returning { \"files\": [...] }."
                )
            }
            return if (body.isNotEmpty()) body else getAttempt?.second.orEmpty()
        }
    }

    private fun downloadDirectFileStreaming(
        entry: DriveFileEntry,
        destFile: File
    ) {
        val initialUrl = entry.resolvedDownloadUrl
        if (initialUrl.isBlank()) {
            throw IOException(buildFriendlyDownloadFallbackMessage(entry))
        }

        executeStreamingDownloadWithVirusScanConfirm(initialUrl, entry, destFile)
    }

    private fun executeStreamingDownloadWithVirusScanConfirm(
        downloadUrl: String,
        entry: DriveFileEntry,
        destFile: File
    ) {
        val req = Request.Builder()
            .url(downloadUrl)
            .get()
            .header("User-Agent", "DeshiKathaStudio/1.0 Android")
            .build()

        val tmp = File(destFile.parentFile, "${destFile.name}.part")
        var confirmRedirectUrl: String? = null

        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw IOException(
                    "${buildFriendlyDownloadFallbackMessage(entry)} (HTTP ${resp.code})"
                )
            }
            val contentType = resp.header("Content-Type").orEmpty().lowercase()
            val bodyStream = resp.body?.byteStream()
                ?: throw IOException(buildFriendlyDownloadFallbackMessage(entry))

            bodyStream.use { input ->
                BufferedOutputStream(FileOutputStream(tmp), 64 * 1024).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        output.write(buffer, 0, read)
                    }
                    output.flush()
                }
            }

            // If Google Drive returned a small HTML virus-scan confirmation page for a large MP4, follow confirm=t
            if (contentType.contains("text/html") && tmp.length() in 1..65_536L && entry.id.isNotBlank()) {
                val htmlPreview = runCatching { tmp.readText(Charsets.UTF_8) }.getOrNull().orEmpty()
                if (htmlPreview.contains("confirm=", ignoreCase = true) ||
                    htmlPreview.contains("uc-download-link", ignoreCase = true) ||
                    htmlPreview.contains("Virus scan warning", ignoreCase = true)
                ) {
                    confirmRedirectUrl =
                        "https://drive.usercontent.google.com/download?id=${entry.id.trim()}&export=download&confirm=t"
                }
            }
        }

        val retryConfirm = confirmRedirectUrl
        if (retryConfirm != null && retryConfirm != downloadUrl) {
            tmp.delete()
            val confirmReq = Request.Builder()
                .url(retryConfirm)
                .get()
                .header("User-Agent", "DeshiKathaStudio/1.0 Android")
                .build()
            client.newCall(confirmReq).execute().use { resp ->
                if (!resp.isSuccessful) {
                    throw IOException(buildFriendlyDownloadFallbackMessage(entry))
                }
                val bodyStream = resp.body?.byteStream()
                    ?: throw IOException(buildFriendlyDownloadFallbackMessage(entry))
                bodyStream.use { input ->
                    BufferedOutputStream(FileOutputStream(tmp), 64 * 1024).use { output ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            output.write(buffer, 0, read)
                        }
                        output.flush()
                    }
                }
            }
        }

        if (destFile.exists()) destFile.delete()
        if (!tmp.renameTo(destFile)) {
            tmp.copyTo(destFile, overwrite = true)
            tmp.delete()
        }
    }

    private fun looksLikeHtmlLoginOrErrorPage(text: String): Boolean {
        val trimmed = text.trimStart()
        return trimmed.startsWith("<!DOCTYPE html", ignoreCase = true) ||
            trimmed.startsWith("<html", ignoreCase = true) ||
            trimmed.contains("ServiceLogin", ignoreCase = true)
    }

    private fun isHtmlFileHeader(file: File): Boolean {
        return runCatching {
            val headerBytes = ByteArray(256)
            val readCount = file.inputStream().use { it.read(headerBytes) }
            if (readCount <= 0) return false
            val header = String(headerBytes, 0, readCount, Charsets.UTF_8).trimStart()
            header.startsWith("<!DOCTYPE html", ignoreCase = true) ||
                header.startsWith("<html", ignoreCase = true)
        }.getOrDefault(false)
    }

    suspend fun fetchLatestEpisodeFromDailyFolder(
        context: Context,
        accessToken: String,
        folderName: String = DEFAULT_DAILY_FOLDER_NAME,
        onStatus: (String) -> Unit = {}
    ): DriveEpisodeDownloadResult = withContext(Dispatchers.IO) {
        val cleanToken = accessToken.trim().removePrefix("Bearer ").trim()
        if (cleanToken.isBlank()) {
            throw DriveAuthException(401, "Paste your Make.com Drive Sync Webhook URL first.")
        }

        onStatus("Searching Google Drive for '$folderName'...")
        val folder = findDailyFolder(cleanToken, folderName)
            ?: throw IOException("Folder '$folderName' not found in your Google Drive. Create '$folderName' and upload your .mp4, .json, and thumbnail.")

        onStatus("Listing latest episode files in '${folder.name}'...")
        val children = listFilesInFolder(cleanToken, folder.id)
        val selection = selectLatestEpisodeFiles(children)
        if (!selection.hasAnyEpisodeAsset) {
            throw IOException("No .mp4 voiceover or .json Director file found inside '${folder.name}'.")
        }

        val syncDir = File(context.filesDir, "deshi_katha_project_db/drive_sync").apply {
            mkdirs()
        }
        syncDir.listFiles()?.forEach { old -> runCatching { old.delete() } }

        val localJsonText = selection.directorJsonFile?.let { jsonEntry ->
            onStatus("Downloading ${jsonEntry.name}...")
            val tmpJsonFile = File(syncDir, sanitizeFileName(jsonEntry.name, "director_pack.json"))
            downloadDriveFileStreaming(cleanToken, jsonEntry.id, tmpJsonFile)
            tmpJsonFile.readText(Charsets.UTF_8)
        }

        val localMediaFile = selection.mediaFile?.let { mediaEntry ->
            onStatus("Streaming ${mediaEntry.name} from Drive...")
            val destMedia = File(syncDir, sanitizeFileName(mediaEntry.name, "episode_media.mp4"))
            downloadDriveFileStreaming(cleanToken, mediaEntry.id, destMedia)
            destMedia
        }

        val localThumbFile = selection.thumbnailFile?.let { thumbEntry ->
            onStatus("Downloading thumbnail ${thumbEntry.name}...")
            val destThumb = File(syncDir, sanitizeFileName(thumbEntry.name, "thumbnail.png"))
            downloadDriveFileStreaming(cleanToken, thumbEntry.id, destThumb)
            destThumb
        }

        DriveEpisodeDownloadResult(
            folderId = folder.id,
            folderName = folder.name,
            selection = selection,
            downloadedMediaFile = localMediaFile,
            downloadedJsonText = localJsonText,
            downloadedThumbnailFile = localThumbFile
        )
    }

    private fun findDailyFolder(accessToken: String, folderName: String): DriveFileEntry? {
        val exactQuery = buildFolderSearchQuery(folderName)
        val exactMatches = executeFilesQuery(
            accessToken = accessToken,
            query = exactQuery,
            fields = "files(id,name,mimeType,modifiedTime)",
            pageSize = 10
        )
        if (exactMatches.isNotEmpty()) {
            return exactMatches.sortedByDescending { it.modifiedTime }.first()
        }

        val fallbackQuery = "mimeType = 'application/vnd.google-apps.folder' and trashed = false"
        val recentFolders = executeFilesQuery(
            accessToken = accessToken,
            query = fallbackQuery,
            fields = "files(id,name,mimeType,modifiedTime)",
            pageSize = 100
        )
        return recentFolders.firstOrNull {
            it.name.trim().equals(folderName.trim(), ignoreCase = true)
        }
    }

    private fun listFilesInFolder(accessToken: String, folderId: String): List<DriveFileEntry> {
        val query = buildFolderChildrenQuery(folderId)
        return executeFilesQuery(
            accessToken = accessToken,
            query = query,
            fields = "files(id,name,mimeType,size,modifiedTime,fileExtension,webContentLink)",
            pageSize = 100
        )
    }

    private fun executeFilesQuery(
        accessToken: String,
        query: String,
        fields: String,
        pageSize: Int
    ): List<DriveFileEntry> {
        val url = DRIVE_FILES_URL.toHttpUrl().newBuilder()
            .addQueryParameter("q", query)
            .addQueryParameter("orderBy", "modifiedTime desc")
            .addQueryParameter("pageSize", pageSize.toString())
            .addQueryParameter("fields", fields)
            .addQueryParameter("supportsAllDrives", "true")
            .addQueryParameter("includeItemsFromAllDrives", "true")
            .build()

        val req = Request.Builder()
            .url(url)
            .get()
            .addHeader("Authorization", "Bearer $accessToken")
            .build()

        client.newCall(req).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (resp.code == 401 || resp.code == 403) {
                val apiMsg = parseDriveErrorMessage(raw) ?: "Google Drive authorization expired or missing read scope."
                throw DriveAuthException(resp.code, apiMsg)
            }
            if (!resp.isSuccessful) {
                val apiMsg = parseDriveErrorMessage(raw) ?: "Google Drive API error (HTTP ${resp.code})"
                throw IOException(apiMsg)
            }
            return parseFilesJsonArray(raw)
        }
    }

    private fun downloadDriveFileStreaming(
        accessToken: String,
        fileId: String,
        destFile: File
    ) {
        val url = "$DRIVE_FILES_URL/$fileId".toHttpUrl().newBuilder()
            .addQueryParameter("alt", "media")
            .addQueryParameter("supportsAllDrives", "true")
            .build()

        val req = Request.Builder()
            .url(url)
            .get()
            .addHeader("Authorization", "Bearer $accessToken")
            .build()

        val tmp = File(destFile.parentFile, "${destFile.name}.part")
        client.newCall(req).execute().use { resp ->
            if (resp.code == 401 || resp.code == 403) {
                val raw = resp.body?.string().orEmpty()
                throw DriveAuthException(
                    resp.code,
                    parseDriveErrorMessage(raw) ?: "Google Drive download unauthorized (HTTP ${resp.code})."
                )
            }
            if (!resp.isSuccessful) {
                val raw = resp.body?.string().orEmpty()
                throw IOException(parseDriveErrorMessage(raw) ?: "Failed to download file (HTTP ${resp.code}).")
            }
            val bodyStream = resp.body?.byteStream()
                ?: throw IOException("Empty download stream from Google Drive.")

            bodyStream.use { input ->
                BufferedOutputStream(FileOutputStream(tmp), 64 * 1024).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        output.write(buffer, 0, read)
                    }
                    output.flush()
                }
            }
        }
        if (destFile.exists()) destFile.delete()
        if (!tmp.renameTo(destFile)) {
            tmp.copyTo(destFile, overwrite = true)
            tmp.delete()
        }
    }

    private fun parseDriveErrorMessage(rawJson: String): String? {
        return runCatching {
            val root = JSONObject(rawJson)
            root.optJSONObject("error")?.optString("message")?.takeIf { it.isNotBlank() }
        }.getOrNull()
    }

    private fun sanitizeFileName(rawName: String, fallback: String): String {
        val cleaned = rawName.replace(Regex("[^A-Za-z0-9._-]"), "_").trim('_')
        return cleaned.ifBlank { fallback }
    }

    companion object {
        const val DEFAULT_DAILY_FOLDER_NAME = "Deshi Katha Daily"
        private const val DRIVE_FILES_URL = "https://www.googleapis.com/drive/v3/files"

        private val AUDIO_FALLBACK_EXTS = setOf("mp3", "wav", "m4a", "ogg", "aac")
        private val THUMBNAIL_EXTS = setOf("jpg", "jpeg", "png", "webp")

        fun buildFriendlyDownloadFallbackMessage(
            entry: DriveFileEntry,
            reason: String = ""
        ): String {
            val reasonPart = if (reason.isNotBlank()) " [$reason]" else ""
            return "Could not download '${entry.name}' directly (${entry.resolvedDownloadUrl})$reasonPart. Ensure your 'Deshi Katha Daily' Google Drive folder/files are shared as 'Anyone with the link → Viewer' or include webContentLink in Make.com."
        }

        fun buildFolderSearchQuery(folderName: String = DEFAULT_DAILY_FOLDER_NAME): String {
            val escaped = folderName.trim().replace("'", "\\'")
            return "mimeType = 'application/vnd.google-apps.folder' and name = '$escaped' and trashed = false"
        }

        fun buildFolderChildrenQuery(folderId: String): String {
            val escaped = folderId.trim().replace("'", "\\'")
            return "'$escaped' in parents and trashed = false"
        }

        /**
         * Parses `{ "files": [ ... ] }` (or top-level `[ ... ]`, nested `{ "data": { "files": [ ... ] } }`,
         * or shorthand `{ "mp4_url": "...", "json_url": "...", "thumbnail_url": "..." }`) returned by
         * the Make.com "Deshi Katha Fetch Episode" webhook.
         * Uses `org.json` on Android runtime and a pure-Kotlin fallback when running in pure JVM unit tests.
         */
        fun parseFilesJsonArray(rawJson: String): List<DriveFileEntry> {
            val trimmed = rawJson.trim()
            if (trimmed.isEmpty()) return emptyList()

            return runCatching {
                parseFilesWithOrgJson(trimmed)
            }.getOrElse {
                parseFilesWithPureKotlinFallback(trimmed)
            }
        }

        private fun parseFilesWithOrgJson(trimmed: String): List<DriveFileEntry> {
            if (trimmed.startsWith("[")) {
                val arr = JSONArray(trimmed)
                val direct = parseJsonArrayEntries(arr)
                if (direct.isNotEmpty()) return direct
                for (i in 0 until arr.length()) {
                    val item = arr.optJSONObject(i) ?: continue
                    val nested = parseFilesWithOrgJson(item.toString())
                    if (nested.isNotEmpty()) return nested
                }
                return emptyList()
            }

            val root = JSONObject(trimmed)
            val arr = root.optJSONArray("files")
                ?: root.optJSONArray("items")
                ?: root.optJSONObject("data")?.optJSONArray("files")
                ?: root.optJSONObject("result")?.optJSONArray("files")
            if (arr != null) {
                return parseJsonArrayEntries(arr)
            }

            // Support shorthand top-level keys if Make.com returns `{ "mp4_url": "...", "json_url": "...", "thumbnail_url": "..." }`
            val shorthand = mutableListOf<DriveFileEntry>()
            val mp4Url = root.firstNonBlank("mp4_url", "video_url", "videoUrl", "mp4Url")
            if (mp4Url.isNotBlank()) {
                shorthand.add(
                    DriveFileEntry(
                        id = extractDriveFileIdFromUrl(mp4Url).ifBlank { "mp4_latest" },
                        name = root.firstNonBlank("mp4_name", "video_name").ifBlank { "latest_episode.mp4" },
                        mimeType = "video/mp4",
                        modifiedTime = root.firstNonBlank("modifiedTime", "updatedAt"),
                        sizeBytes = 0L,
                        fileExtension = "mp4",
                        webContentLink = mp4Url
                    )
                )
            }
            val jsonUrl = root.firstNonBlank("json_url", "jsonUrl", "director_json_url")
            val inlineJson = root.optJSONObject("director_json")?.toString()
                ?: root.firstNonBlank("director_json", "json_content").takeIf { it.isNotBlank() }
            if (jsonUrl.isNotBlank() || !inlineJson.isNullOrBlank()) {
                shorthand.add(
                    DriveFileEntry(
                        id = extractDriveFileIdFromUrl(jsonUrl).ifBlank { "json_latest" },
                        name = root.firstNonBlank("json_name").ifBlank { "latest_episode.json" },
                        mimeType = "application/json",
                        modifiedTime = root.firstNonBlank("modifiedTime", "updatedAt"),
                        sizeBytes = 0L,
                        fileExtension = "json",
                        webContentLink = jsonUrl,
                        inlineContent = inlineJson
                    )
                )
            }
            val thumbUrl = root.firstNonBlank("thumbnail_url", "thumbnailUrl", "thumb_url", "image_url")
            if (thumbUrl.isNotBlank()) {
                val ext = if (thumbUrl.lowercase().contains(".jpg") || thumbUrl.lowercase().contains(".jpeg")) "jpg" else "png"
                shorthand.add(
                    DriveFileEntry(
                        id = extractDriveFileIdFromUrl(thumbUrl).ifBlank { "thumb_latest" },
                        name = root.firstNonBlank("thumbnail_name", "thumb_name").ifBlank { "latest_thumbnail.$ext" },
                        mimeType = if (ext == "jpg") "image/jpeg" else "image/png",
                        modifiedTime = root.firstNonBlank("modifiedTime", "updatedAt"),
                        sizeBytes = 0L,
                        fileExtension = ext,
                        webContentLink = thumbUrl
                    )
                )
            }
            if (shorthand.isNotEmpty()) return shorthand

            parseSingleOrgJsonObject(root)?.let { return listOf(it) }
            return emptyList()
        }

        private fun parseJsonArrayEntries(arr: JSONArray): List<DriveFileEntry> {
            val entries = ArrayList<DriveFileEntry>(arr.length())
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                parseSingleOrgJsonObject(obj)?.let(entries::add)
            }
            return entries
        }

        private fun parseSingleOrgJsonObject(obj: JSONObject): DriveFileEntry? {
            val rawLink = obj.firstNonBlank(
                "webContentLink",
                "web_content_link",
                "downloadUrl",
                "download_url",
                "directUrl",
                "direct_url",
                "url"
            )
            val id = obj.firstNonBlank("id", "fileId", "file_id").ifBlank {
                extractDriveFileIdFromUrl(rawLink)
            }
            val name = obj.firstNonBlank("name", "title", "fileName", "file_name")
            if (id.isBlank() && rawLink.isBlank()) return null
            if (name.isBlank()) return null

            val mimeType = obj.firstNonBlank("mimeType", "mime_type")
            val modifiedTime = obj.firstNonBlank("modifiedTime", "modified_time", "createdTime", "created_time")
            val sizeBytes = obj.optString("size", "0").toLongOrNull() ?: obj.optLong("size", 0L)
            val fileExt = obj.firstNonBlank("fileExtension", "file_extension", "extension")
            val inlineContent = obj.firstNonBlank("content", "jsonContent", "inlineContent").takeIf { it.isNotBlank() }

            return DriveFileEntry(
                id = id,
                name = name,
                mimeType = mimeType,
                modifiedTime = modifiedTime,
                sizeBytes = sizeBytes,
                fileExtension = fileExt,
                webContentLink = rawLink,
                inlineContent = inlineContent
            )
        }

        private fun JSONObject.firstNonBlank(vararg keys: String): String {
            for (k in keys) {
                val v = optString(k, "").trim()
                if (v.isNotEmpty() && !v.equals("null", ignoreCase = true)) {
                    return v
                }
            }
            return ""
        }

        private fun parseFilesWithPureKotlinFallback(rawJson: String): List<DriveFileEntry> {
            val entries = mutableListOf<DriveFileEntry>()
            val objectPattern = Regex("\\{[^{}]*\\}")
            for (match in objectPattern.findAll(rawJson)) {
                val block = match.value
                val rawLink = extractJsonStringField(
                    block,
                    "webContentLink",
                    "web_content_link",
                    "downloadUrl",
                    "download_url",
                    "directUrl",
                    "direct_url",
                    "url"
                )
                val id = extractJsonStringField(block, "id", "fileId", "file_id").ifBlank {
                    extractDriveFileIdFromUrl(rawLink)
                }
                val name = extractJsonStringField(block, "name", "title", "fileName", "file_name")
                if ((id.isNotBlank() || rawLink.isNotBlank()) && name.isNotBlank()) {
                    val mimeType = extractJsonStringField(block, "mimeType", "mime_type")
                    val modifiedTime = extractJsonStringField(
                        block,
                        "modifiedTime",
                        "modified_time",
                        "createdTime",
                        "created_time"
                    )
                    val sizeBytes = extractJsonStringField(block, "size").toLongOrNull() ?: 0L
                    val fileExt = extractJsonStringField(block, "fileExtension", "file_extension", "extension")
                    entries.add(
                        DriveFileEntry(
                            id = id,
                            name = name,
                            mimeType = mimeType,
                            modifiedTime = modifiedTime,
                            sizeBytes = sizeBytes,
                            fileExtension = fileExt,
                            webContentLink = rawLink
                        )
                    )
                }
            }
            return entries
        }

        private fun extractJsonStringField(block: String, vararg keys: String): String {
            for (key in keys) {
                val regex = Regex("\"${Regex.escape(key)}\"\\s*:\\s*\"([^\"]*)\"")
                val found = regex.find(block)?.groupValues?.getOrNull(1)?.trim()
                if (!found.isNullOrEmpty()) return found
            }
            return ""
        }

        private fun extractDriveFileIdFromUrl(url: String): String {
            if (url.isBlank()) return ""
            Regex("[?&]id=([a-zA-Z0-9_-]+)").find(url)?.groupValues?.getOrNull(1)?.let { return it }
            Regex("/file/d/([a-zA-Z0-9_-]+)").find(url)?.groupValues?.getOrNull(1)?.let { return it }
            return ""
        }

        /**
         * Selects the newest `.mp4` (with `.mp3`/`.wav`/`.m4a` fallback only when no `.mp4` exists),
         * newest `.json`, and newest `.jpg`/`.png`/`.webp` thumbnail ordered by `modifiedTime desc`.
         */
        fun selectLatestEpisodeFiles(files: List<DriveFileEntry>): DriveLatestEpisodeSelection {
            val sorted = files
                .filter { it.mimeType != "application/vnd.google-apps.folder" }
                .sortedWith(compareByDescending<DriveFileEntry> { it.modifiedTime })

            val newestMp4 = sorted.firstOrNull {
                it.resolvedExtension == "mp4" || it.mimeType.equals("video/mp4", ignoreCase = true)
            }
            val newestFallbackAudio = if (newestMp4 == null) {
                sorted.firstOrNull { entry ->
                    entry.resolvedExtension in AUDIO_FALLBACK_EXTS ||
                        entry.mimeType.startsWith("audio/", ignoreCase = true)
                }
            } else null

            val newestJson = sorted.firstOrNull {
                it.resolvedExtension == "json" || it.mimeType.equals("application/json", ignoreCase = true)
            }
            val newestThumb = sorted.firstOrNull { entry ->
                entry.resolvedExtension in THUMBNAIL_EXTS ||
                    entry.mimeType.startsWith("image/", ignoreCase = true)
            }

            return DriveLatestEpisodeSelection(
                mediaFile = newestMp4 ?: newestFallbackAudio,
                directorJsonFile = newestJson,
                thumbnailFile = newestThumb
            )
        }
    }
}

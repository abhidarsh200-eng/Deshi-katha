package com.example.ai

import android.util.Log
import com.example.data.AssetRegistry
import com.example.engine.EdgeTtsTimelineBridge
import com.example.engine.ScriptEntityDetector
import com.example.model.CameraCue
import com.example.model.CharacterAction
import com.example.model.CharacterRig
import com.example.model.Emotion
import com.example.model.LightingMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

private const val TAG = "OpenRouterDirector"

/**
 * Smart AI Director powered by OpenRouter Free API (`https://openrouter.ai/api/v1/chat/completions`).
 *
 * - Primary model: `"openrouter/free"`
 * - On 404/429 (model unavailable or rate-limited), dynamically fetches the live free model catalog
 *   from `https://openrouter.ai/api/v1/models`, selects models whose `id` ends with `:free` and
 *   `pricing.prompt == "0"`, and retries automatically.
 * - Headers include `Authorization: Bearer <key>`, `Content-Type: application/json`,
 *   `HTTP-Referer`, and `X-Title: GramToon Studio`.
 * - Enforces strict Panchayat-style 2D comedy editing discipline:
 *   1. `prop: "none"` by default (empty hands unless explicitly requested).
 *   2. Locked `bg` & `light` per `scene_id` (zero random background flickering).
 *   3. Distinct cast (`left_character != right_character`) and accurate `active_speaker` matching
 *      across both English and Hindi/Devanagari names.
 *   4. Clean cinematic framing (`wide_2shot`, `medium_closeup_speaker`, `reaction_closeup_listener`)
 *      and sparing punchline SFX.
 */
class OpenRouterDirectorService {

    class OpenRouterAuthException(message: String) : IOException(message)
    class OpenRouterUnavailableException(val httpCode: Int, message: String) : IOException(message)

    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(25, TimeUnit.SECONDS)
        .readTimeout(95, TimeUnit.SECONDS)
        .writeTimeout(25, TimeUnit.SECONDS)
        .build()

    data class DirectedBeat(
        val sceneId: Int,
        val backgroundId: String,
        val lighting: LightingMode,
        val leftCharacterId: String,
        val rightCharacterId: String,
        val activeSpeakerId: String,
        val text: String,
        val emotion: Emotion,
        val action: CharacterAction,
        val propId: String?,
        val cameraCue: CameraCue,
        val explicitWideShot: Boolean,
        val sfxId: String?,
        val explicitSfx: Boolean
    )

    data class DirectionResult(
        val beats: List<DirectedBeat>,
        val sceneCount: Int,
        val batchesUsed: Int,
        val modelUsed: String
    )

    suspend fun directEpisodeWithOpenRouter(
        apiKey: String,
        scriptText: String,
        totalAudioDurationSec: Float,
        customRigs: List<CharacterRig> = emptyList(),
        onProgress: (String) -> Unit = {}
    ): DirectionResult = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim()
        require(cleanKey.isNotBlank()) {
            "OpenRouter API key is required. Open AI Director Settings to paste your key from openrouter.ai."
        }
        val cleanScript = scriptText.trim()
        require(cleanScript.isNotBlank()) {
            "Paste a Hinglish/Hindi script or story before running OpenRouter AI Director."
        }

        val chunks = splitScriptIntoSafeChunks(cleanScript, maxLinesPerChunk = 34)
        val combinedBeats = mutableListOf<DirectedBeat>()
        var sceneIdOffset = 0
        var lastModelUsed = PRIMARY_MODEL
        var cachedLiveFreeModels: List<String>? = null

        chunks.forEachIndexed { chunkIdx, chunkText ->
            val batchLabel = if (chunks.size > 1) {
                "OpenRouter AI Director: directing batch ${chunkIdx + 1}/${chunks.size}..."
            } else {
                "OpenRouter AI Director: directing scenes, cast & cinematography..."
            }
            onProgress(batchLabel)

            val chunkDurationSec = if (totalAudioDurationSec > 1f) {
                (totalAudioDurationSec * (chunkText.length.toFloat() / cleanScript.length.coerceAtLeast(1)))
                    .coerceAtLeast(10f)
            } else {
                0f
            }

            val (parsedChunk, usedModel, updatedCache) = requestAndParseWithLiveFreeFallback(
                apiKey = cleanKey,
                scriptChunk = chunkText,
                chunkDurationSec = chunkDurationSec,
                startSceneId = sceneIdOffset + 1,
                batchIndex = chunkIdx,
                totalBatches = chunks.size,
                customRigs = customRigs,
                cachedLiveFreeModels = cachedLiveFreeModels,
                onProgress = onProgress
            )
            cachedLiveFreeModels = updatedCache
            lastModelUsed = usedModel

            if (parsedChunk.isNotEmpty()) {
                val maxScene = parsedChunk.maxOf { it.sceneId }
                sceneIdOffset = maxOf(sceneIdOffset + 1, maxScene)
                combinedBeats.addAll(parsedChunk)
            }
        }

        require(combinedBeats.isNotEmpty()) {
            "OpenRouter AI Director returned an empty scene list. Please check your script and try again."
        }

        val stabilized = enforceBroadcastDiscipline(combinedBeats)
        val distinctScenes = stabilized.map { it.sceneId }.distinct().size
        DirectionResult(
            beats = stabilized,
            sceneCount = distinctScenes,
            batchesUsed = chunks.size,
            modelUsed = lastModelUsed
        )
    }

    private data class ChunkFallbackResult(
        val beats: List<DirectedBeat>,
        val modelUsed: String,
        val liveFreeModelsCache: List<String>?
    )

    /**
     * Tries `openrouter/free` first. If that returns 404 or 429 (or fails to return valid scenes),
     * automatically fetches live free models from `https://openrouter.ai/api/v1/models`, picks the
     * first model whose `id` ends with `:free` and `pricing.prompt == "0"`, and retries automatically
     * (trying up to 3 live `:free` candidates if individual free models are rate-limited).
     */
    private fun requestAndParseWithLiveFreeFallback(
        apiKey: String,
        scriptChunk: String,
        chunkDurationSec: Float,
        startSceneId: Int,
        batchIndex: Int,
        totalBatches: Int,
        customRigs: List<CharacterRig>,
        cachedLiveFreeModels: List<String>?,
        onProgress: (String) -> Unit
    ): ChunkFallbackResult {
        try {
            val rawJson = requestOpenRouterCompletion(
                apiKey = apiKey,
                model = PRIMARY_MODEL,
                scriptChunk = scriptChunk,
                chunkDurationSec = chunkDurationSec,
                startSceneId = startSceneId,
                batchIndex = batchIndex,
                totalBatches = totalBatches
            )
            val parsed = parseAndEnforceJson(
                rawJson = rawJson,
                fallbackStartSceneId = startSceneId,
                customRigs = customRigs
            )
            if (parsed.isNotEmpty()) {
                return ChunkFallbackResult(parsed, PRIMARY_MODEL, cachedLiveFreeModels)
            }
            Log.w(TAG, "Primary model ($PRIMARY_MODEL) returned zero scenes; discovering live :free models.")
        } catch (authErr: OpenRouterAuthException) {
            throw authErr
        } catch (primaryErr: Exception) {
            Log.w(TAG, "Primary model ($PRIMARY_MODEL) failed, discovering live :free models: ${primaryErr.message}")
        }

        // Fetch live free model list from https://openrouter.ai/api/v1/models
        onProgress("Fetching live free models from OpenRouter...")
        val liveFreeModels = cachedLiveFreeModels ?: fetchLiveFreeModels(apiKey)
        if (liveFreeModels.isEmpty()) {
            throw OpenRouterUnavailableException(
                httpCode = 404,
                message = "No live :free OpenRouter models are currently available."
            )
        }

        var lastError: Exception? = null
        val candidates = liveFreeModels.take(3)
        for ((idx, candidateModel) in candidates.withIndex()) {
            try {
                onProgress("Retrying with live free model (${idx + 1}/${candidates.size}): $candidateModel...")
                val retryJson = requestOpenRouterCompletion(
                    apiKey = apiKey,
                    model = candidateModel,
                    scriptChunk = scriptChunk,
                    chunkDurationSec = chunkDurationSec,
                    startSceneId = startSceneId,
                    batchIndex = batchIndex,
                    totalBatches = totalBatches
                )
                val parsedRetry = parseAndEnforceJson(
                    rawJson = retryJson,
                    fallbackStartSceneId = startSceneId,
                    customRigs = customRigs
                )
                if (parsedRetry.isNotEmpty()) {
                    return ChunkFallbackResult(parsedRetry, candidateModel, liveFreeModels)
                }
            } catch (authErr: OpenRouterAuthException) {
                throw authErr
            } catch (retryErr: Exception) {
                Log.w(TAG, "Live free model $candidateModel failed: ${retryErr.message}")
                lastError = retryErr
            }
        }

        throw OpenRouterUnavailableException(
            httpCode = 429,
            message = lastError?.message ?: "All OpenRouter free models are currently rate-limited or unavailable."
        )
    }

    /**
     * Requests a clean, transparent Indian 2D cartoon inline SVG (`<svg viewBox="...">...</svg>`)
     * for any missing Director JSON asset (`bg`, `stage_objects`, `prop`, `cutaway_bubble`).
     * Uses `openrouter/free` first and automatically falls back to live `:free` models on 404/429.
     */
    suspend fun generateSvgForMissingAsset(
        apiKey: String,
        assetId: String,
        displayName: String,
        categoryTag: String
    ): Pair<String, String>? = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim()
        if (cleanKey.isBlank()) return@withContext null

        val isBackground = categoryTag == "bg"
        val viewBox = if (isBackground) "0 0 640 360" else "0 0 256 256"
        val systemPrompt = if (isBackground) {
            """
            You are a 2D Indian village comedy background illustrator (Panchayat TV show style).
            Return ONLY raw valid SVG markup starting with <svg viewBox="$viewBox" xmlns="http://www.w3.org/2000/svg"> and ending with </svg>.
            Strict rules for compatibility:
            - Draw a complete 16:9 Indian village backdrop scene representing "$displayName" (id: "$assetId").
            - Include sky rect, warm earth ground rect, horizon details, and distinctive colorful village structures/props.
            - Use ONLY these SVG tags: <svg>, <g>, <rect>, <circle>, <ellipse>, <polygon>, <polyline>, <line>, <path>.
            - Use ONLY solid hex colors (e.g. fill="#F59E0B") and dark cartoon ink strokes (stroke="#1E1B2E" stroke-width="4").
            - NEVER use <defs>, <linearGradient>, <radialGradient>, <filter>, <text>, <image>, or markdown code fences.
            """.trimIndent()
        } else {
            """
            You are a 2D Indian village comedy vector prop artist.
            Return ONLY raw valid SVG markup starting with <svg viewBox="$viewBox" xmlns="http://www.w3.org/2000/svg"> and ending with </svg>.
            Strict rules for compatibility:
            - Draw ONE centered, expressive, iconic cartoon object representing "$displayName" (id: "$assetId", role: "$categoryTag").
            - Leave the canvas background 100% transparent (do NOT draw a full-square background rectangle).
            - Use vibrant warm Indian cartoon colors (marigold #F59E0B, teal #0D9488, terracotta #C2410C, cream #FFFBEB) with bold ink outlines (stroke="#1E1B2E" stroke-width="4").
            - Use ONLY these SVG tags: <svg>, <g>, <rect>, <circle>, <ellipse>, <polygon>, <polyline>, <line>, <path>.
            - NEVER use <defs>, <linearGradient>, <radialGradient>, <filter>, <text>, <image>, or markdown code fences.
            """.trimIndent()
        }

        val userPrompt = "Generate a crisp, rich 2D cartoon SVG illustration for: $displayName ($assetId)."

        fun tryModel(model: String): String? {
            val payload = JSONObject().apply {
                put("model", model)
                put("temperature", 0.35)
                put("max_tokens", 2800)
                put(
                    "messages",
                    JSONArray().apply {
                        put(JSONObject().apply { put("role", "system"); put("content", systemPrompt) })
                        put(JSONObject().apply { put("role", "user"); put("content", userPrompt) })
                    }
                )
            }
            val request = Request.Builder()
                .url(OPENROUTER_ENDPOINT)
                .addHeader("Authorization", "Bearer $cleanKey")
                .addHeader("Content-Type", "application/json")
                .addHeader("HTTP-Referer", APP_REFERER)
                .addHeader("X-Title", APP_TITLE)
                .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
                .build()

            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return null
                val bodyStr = response.body?.string().orEmpty()
                val content = JSONObject(bodyStr)
                    .optJSONArray("choices")
                    ?.optJSONObject(0)
                    ?.optJSONObject("message")
                    ?.optString("content")
                    .orEmpty()
                return sanitizeSvgMarkup(content, viewBox)
            }
        }

        runCatching { tryModel(PRIMARY_MODEL) }.getOrNull()?.let { return@withContext it to PRIMARY_MODEL }
        val liveFree = runCatching { fetchLiveFreeModels(cleanKey) }.getOrDefault(emptyList()).take(2)
        for (model in liveFree) {
            runCatching { tryModel(model) }.getOrNull()?.let { return@withContext it to model }
        }
        null
    }

    /**
     * Requests a safe, layered 2.5D/3D declarative JSON [com.example.engine.VectorBlueprintEngine.VectorBlueprint]
     * in a normalized 200x200 coordinate box for any missing story asset (`bg`, `stage_object`, `prop`, `cutaway_bubble`).
     * Uses `openrouter/free` first and automatically falls back to live `:free` models on 404/429.
     */
    suspend fun generateBlueprintForMissingAsset(
        apiKey: String,
        assetId: String,
        displayName: String,
        categoryTag: String
    ): Pair<com.example.engine.VectorBlueprintEngine.VectorBlueprint, String>? = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim()
        if (cleanKey.isBlank()) return@withContext null

        val isBackground = categoryTag == "bg"
        val roleGuidance = if (isBackground) {
            "Design a complete 200x200 stylized 2.5D Indian village backdrop representing \"$displayName\" ($assetId) with sky linearGradient, ground plane, and crisp architectural focal silhouettes."
        } else {
            "Design ONE centered, expressive 2.5D/3D Indian comedy cartoon object representing \"$displayName\" ($assetId, slot: $categoryTag) inside [0,0,200,200] with transparent background (do NOT draw a full-square background rectangle)."
        }

        val systemPrompt = """
You are a senior 2.5D/3D Indian village comedy vector artist (Panchayat style).
Return ONLY valid JSON matching this declarative schema (zero markdown fences, zero prose, zero JavaScript):
{
  "version": 1,
  "viewBox": [0, 0, 200, 200],
  "shapes": [
    {
      "type": "roundRect" | "circle" | "ellipse" | "polygon" | "line" | "arc",
      "x": 40, "y": 40, "w": 120, "h": 80, "r": 12,
      "fill": { "type": "linearGradient", "colors": ["#FBBF24", "#B45309"], "x1": 40, "y1": 40, "x2": 160, "y2": 120 },
      "stroke": "#1E1B2E",
      "lineWidth": 4,
      "shadowBlur": 8,
      "opacity": 1.0
    }
  ]
}
STRICT RULES:
- $roleGuidance
- Use 5 to 18 clean layered shapes (`roundRect`, `circle`, `ellipse`, `polygon` with `"points":[[x,y],...]`, `line`, `arc`) with vibrant warm Indian colors, 2-stop `linearGradient`/`radialGradient` fills, bold `#1E1B2E` ink outlines, and `shadowBlur` on key bodies for 2.5D depth.
- All coordinates MUST stay within [8, 192] so nothing clips at edges.
        """.trimIndent()

        val userPrompt = "Generate a crisp 2.5D/3D VectorBlueprint JSON for \"$displayName\" (id: \"$assetId\", type: \"$categoryTag\"). Return ONLY valid JSON."

        fun tryBlueprintModel(model: String): com.example.engine.VectorBlueprintEngine.VectorBlueprint? {
            val payload = JSONObject().apply {
                put("model", model)
                put("temperature", 0.3)
                put("max_tokens", 2400)
                put(
                    "messages",
                    JSONArray().apply {
                        put(JSONObject().apply { put("role", "system"); put("content", systemPrompt) })
                        put(JSONObject().apply { put("role", "user"); put("content", userPrompt) })
                    }
                )
            }
            val request = Request.Builder()
                .url(OPENROUTER_ENDPOINT)
                .addHeader("Authorization", "Bearer $cleanKey")
                .addHeader("Content-Type", "application/json")
                .addHeader("HTTP-Referer", APP_REFERER)
                .addHeader("X-Title", APP_TITLE)
                .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
                .build()

            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return null
                val bodyStr = response.body?.string().orEmpty()
                val content = JSONObject(bodyStr)
                    .optJSONArray("choices")
                    ?.optJSONObject(0)
                    ?.optJSONObject("message")
                    ?.optString("content")
                    .orEmpty()
                return com.example.engine.VectorBlueprintEngine.parseAndValidateBlueprint(content)
            }
        }

        runCatching { tryBlueprintModel(PRIMARY_MODEL) }.getOrNull()?.let { return@withContext it to PRIMARY_MODEL }
        val liveFree = runCatching { fetchLiveFreeModels(cleanKey) }.getOrDefault(emptyList()).take(2)
        for (model in liveFree) {
            runCatching { tryBlueprintModel(model) }.getOrNull()?.let { return@withContext it to model }
        }
        null
    }

    private fun sanitizeSvgMarkup(rawContent: String, fallbackViewBox: String): String? {
        val stripped = rawContent
            .replace(Regex("```[a-zA-Z]*\\s*"), "")
            .replace("```", "")
            .trim()
        val startIdx = stripped.indexOf("<svg", ignoreCase = true)
        val endIdx = stripped.lastIndexOf("</svg>", ignoreCase = true)
        if (startIdx < 0 || endIdx <= startIdx) return null
        var svg = stripped.substring(startIdx, endIdx + 6)
        svg = svg
            .replace(Regex("<defs[\\s\\S]*?</defs>", RegexOption.IGNORE_CASE), "")
            .replace(Regex("<text[\\s\\S]*?</text>", RegexOption.IGNORE_CASE), "")
            .replace(Regex("url\\([^)]*\\)"), "#F59E0B")
        if (!svg.contains("viewBox", ignoreCase = true)) {
            svg = svg.replaceFirst(Regex("<svg", RegexOption.IGNORE_CASE), "<svg viewBox=\"$fallbackViewBox\"")
        }
        return svg.takeIf { it.length in 60..60_000 }
    }

    /**
     * Fetches the live model catalog from `https://openrouter.ai/api/v1/models` and returns models
     * whose `id` ends with `:free` and `pricing.prompt` is `"0"` (zero cost).
     */
    private fun fetchLiveFreeModels(apiKey: String): List<String> {
        val request = Request.Builder()
            .url(OPENROUTER_MODELS_ENDPOINT)
            .addHeader("Authorization", "Bearer $apiKey")
            .addHeader("HTTP-Referer", APP_REFERER)
            .addHeader("X-Title", APP_TITLE)
            .get()
            .build()

        return runCatching {
            httpClient.newCall(request).execute().use { response ->
                if (response.code == 401 || response.code == 403) {
                    throw OpenRouterAuthException("Invalid OpenRouter API key (${response.code}).")
                }
                if (!response.isSuccessful) {
                    Log.w(TAG, "Failed to fetch live OpenRouter models: HTTP ${response.code}")
                    return emptyList()
                }
                val body = response.body?.string().orEmpty()
                val dataArr = JSONObject(body).optJSONArray("data") ?: return emptyList()
                val freeIds = mutableListOf<String>()
                for (i in 0 until dataArr.length()) {
                    val modelObj = dataArr.optJSONObject(i) ?: continue
                    val id = modelObj.optString("id", "").trim()
                    if (!id.endsWith(":free", ignoreCase = true) || id.equals(PRIMARY_MODEL, ignoreCase = true)) {
                        continue
                    }
                    val pricingObj = modelObj.optJSONObject("pricing") ?: continue
                    val promptPriceRaw = pricingObj.opt("prompt")?.toString()?.trim().orEmpty()
                    val isZeroPromptPrice = promptPriceRaw == "0" ||
                        (promptPriceRaw.toDoubleOrNull()?.let { it == 0.0 } == true)
                    if (isZeroPromptPrice) {
                        freeIds.add(id)
                    }
                }
                Log.i(TAG, "Fetched ${freeIds.size} live :free OpenRouter models (first=${freeIds.firstOrNull()})")
                freeIds
            }
        }.getOrElse { err ->
            if (err is OpenRouterAuthException) throw err
            Log.w(TAG, "Error fetching live OpenRouter models: ${err.message}")
            emptyList()
        }
    }

    private fun requestOpenRouterCompletion(
        apiKey: String,
        model: String,
        scriptChunk: String,
        chunkDurationSec: Float,
        startSceneId: Int,
        batchIndex: Int,
        totalBatches: Int
    ): String {
        val durationNote = if (chunkDurationSec > 1f) {
            "Total audio voiceover duration for this segment: ${String.format("%.1f", chunkDurationSec)} seconds."
        } else {
            "No audio uploaded yet — pace each line naturally for a crisp Indian village comedy episode."
        }

        val batchNote = if (totalBatches > 1) {
            "This is part ${batchIndex + 1} of $totalBatches of a long script. Start `scene_id` numbering at $startSceneId and preserve EVERY dialogue line in order without skipping or summarizing."
        } else {
            "Start `scene_id` numbering at $startSceneId and preserve EVERY dialogue line in order (or expand a short story idea into 12-18 hilarious Panchayat-style dialogue lines across 2 locked scenes)."
        }

        val userPrompt = buildString {
            appendLine(durationNote)
            appendLine(batchNote)
            appendLine("Return ONLY a valid JSON object matching the schema — no markdown fences, no commentary.")
            appendLine()
            appendLine("SCRIPT / STORY INPUT:")
            appendLine(scriptChunk)
        }

        val payload = JSONObject().apply {
            put("model", model)
            put("temperature", 0.3)
            put("max_tokens", 7500)
            put(
                "messages",
                JSONArray().apply {
                    put(
                        JSONObject().apply {
                            put("role", "system")
                            put("content", SYSTEM_PROMPT)
                        }
                    )
                    put(
                        JSONObject().apply {
                            put("role", "user")
                            put("content", userPrompt)
                        }
                    )
                }
            )
        }

        val request = Request.Builder()
            .url(OPENROUTER_ENDPOINT)
            .addHeader("Authorization", "Bearer $apiKey")
            .addHeader("Content-Type", "application/json")
            .addHeader("HTTP-Referer", APP_REFERER)
            .addHeader("X-Title", APP_TITLE)
            .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
            .build()

        httpClient.newCall(request).execute().use { response ->
            val bodyStr = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                val apiMsg = extractErrorMessage(bodyStr)
                Log.w(TAG, "OpenRouter HTTP ${response.code} ($model): $apiMsg")
                when (response.code) {
                    401 -> throw OpenRouterAuthException("Invalid OpenRouter API key (401). Please check your sk-or-v1-... key in AI Director Settings.")
                    403 -> throw OpenRouterAuthException("OpenRouter access denied (403): $apiMsg")
                    404 -> throw OpenRouterUnavailableException(404, "Model unavailable for free (404): $apiMsg")
                    429 -> throw OpenRouterUnavailableException(429, "OpenRouter free tier rate limit reached (429): $apiMsg")
                    else -> throw OpenRouterUnavailableException(response.code, "OpenRouter API error (${response.code}): $apiMsg")
                }
            }

            val root = JSONObject(bodyStr)
            if (root.has("error") && !root.isNull("error")) {
                val errObj = root.optJSONObject("error")
                val errCode = errObj?.optInt("code", 500) ?: 500
                val errMsg = errObj?.optString("message").orEmpty().ifBlank { "Upstream model error" }
                if (errCode == 401 || errCode == 403) {
                    throw OpenRouterAuthException("OpenRouter authentication error ($errCode): $errMsg")
                }
                throw OpenRouterUnavailableException(errCode, "OpenRouter error ($model): $errMsg")
            }

            val choices = root.optJSONArray("choices")
            val content = choices
                ?.optJSONObject(0)
                ?.optJSONObject("message")
                ?.optString("content")
                .orEmpty()
                .trim()

            if (content.isBlank()) {
                throw IOException("OpenRouter returned an empty response ($model).")
            }
            return extractJsonObjectString(content)
        }
    }

    private fun extractErrorMessage(body: String): String {
        return runCatching {
            JSONObject(body).optJSONObject("error")?.optString("message").orEmpty()
        }.getOrDefault("").ifBlank { "Request failed" }
    }

    /**
     * Strips markdown code fences and isolates the outermost JSON `{ ... }` object so even free
     * models that prepend/append brief text parse reliably.
     */
    private fun extractJsonObjectString(raw: String): String {
        val stripped = raw.trim()
            .removePrefix("```json")
            .removePrefix("```JSON")
            .removePrefix("```")
            .removeSuffix("```")
            .trim()
        val firstBrace = stripped.indexOf('{')
        val lastBrace = stripped.lastIndexOf('}')
        if (firstBrace >= 0 && lastBrace > firstBrace) {
            return stripped.substring(firstBrace, lastBrace + 1)
        }
        return stripped
    }

    private fun parseAndEnforceJson(
        rawJson: String,
        fallbackStartSceneId: Int,
        customRigs: List<CharacterRig>
    ): List<DirectedBeat> {
        val root = JSONObject(rawJson)
        val scenesArr = root.optJSONArray("scenes") ?: return emptyList()
        val beats = mutableListOf<DirectedBeat>()

        for (i in 0 until scenesArr.length()) {
            val obj = scenesArr.optJSONObject(i) ?: continue

            val nestedLines = obj.optJSONArray("dialogues") ?: obj.optJSONArray("lines")
            if (nestedLines != null && nestedLines.length() > 0 && !obj.has("text")) {
                val sceneId = parseSceneIdInt(obj.opt("scene_id"), fallbackStartSceneId + i)
                val bg = EdgeTtsTimelineBridge.resolveBackgroundId(obj.optString("bg", "panchayat_bhawan"))
                val light = EdgeTtsTimelineBridge.resolveLightingMode(obj.optString("light", "day"))
                val leftRaw = obj.optString("left_character", "pradhan_ji")
                val rightRaw = obj.optString("right_character", "sachiv_ji")
                for (j in 0 until nestedLines.length()) {
                    val lineObj = nestedLines.optJSONObject(j) ?: continue
                    buildBeatFromObject(
                        obj = lineObj,
                        fallbackSceneId = sceneId,
                        fallbackBg = bg,
                        fallbackLight = light,
                        fallbackLeft = leftRaw,
                        fallbackRight = rightRaw,
                        customRigs = customRigs
                    )?.let { beats.add(it) }
                }
            } else {
                buildBeatFromObject(
                    obj = obj,
                    fallbackSceneId = fallbackStartSceneId,
                    fallbackBg = "panchayat_bhawan",
                    fallbackLight = LightingMode.DAY,
                    fallbackLeft = "pradhan_ji",
                    fallbackRight = "sachiv_ji",
                    customRigs = customRigs
                )?.let { beats.add(it) }
            }
        }
        return beats
    }

    private fun buildBeatFromObject(
        obj: JSONObject,
        fallbackSceneId: Int,
        fallbackBg: String,
        fallbackLight: LightingMode,
        fallbackLeft: String,
        fallbackRight: String,
        customRigs: List<CharacterRig>
    ): DirectedBeat? {
        val rawText = obj.optString("text", "").ifBlank { obj.optString("dialogue", "") }.trim()
        val cleanText = INLINE_TAG_CLEANUP.replace(rawText, " ").replace(Regex("\\s{2,}"), " ").trim()
        if (cleanText.isBlank()) return null

        val sceneId = parseSceneIdInt(obj.opt("scene_id"), fallbackSceneId)
        val bgRaw = obj.optString("bg", "").ifBlank { obj.optString("background", fallbackBg) }
        val backgroundId = EdgeTtsTimelineBridge.resolveBackgroundId(bgRaw)
        val lightRaw = obj.optString("light", "").ifBlank { obj.optString("lighting", fallbackLight.name) }
        val lighting = EdgeTtsTimelineBridge.resolveLightingMode(lightRaw)

        val leftRaw = obj.optString("left_character", fallbackLeft).ifBlank { fallbackLeft }
        val rightRaw = obj.optString("right_character", fallbackRight).ifBlank { fallbackRight }
        val speakerRaw = obj.optString("active_speaker", "").ifBlank { obj.optString("speaker", leftRaw) }

        var leftId = EdgeTtsTimelineBridge.resolveCharacterIdFromSpeakerName(leftRaw, customRigs)
        var rightId = EdgeTtsTimelineBridge.resolveCharacterIdFromSpeakerName(rightRaw, customRigs)
        val speakerId = EdgeTtsTimelineBridge.resolveCharacterIdFromSpeakerName(speakerRaw, customRigs)

        // Strictly enforce left_character != right_character
        if (leftId.equals(rightId, ignoreCase = true)) {
            rightId = pickDistinctPartner(leftId)
        }
        // Strictly ensure active_speaker matches either left_character or right_character
        if (!speakerId.equals(leftId, ignoreCase = true) && !speakerId.equals(rightId, ignoreCase = true)) {
            rightId = if (!speakerId.equals(leftId, ignoreCase = true)) speakerId else pickDistinctPartner(leftId)
        }

        val isSpeakerLeft = speakerId.equals(leftId, ignoreCase = true)
        val emotion = Emotion.fromString(obj.optString("emotion", "deadpan"))
        val action = CharacterAction.fromString(obj.optString("action", "idle"))

        val propRaw = obj.optString("prop", "none").trim()
        val propId = ScriptEntityDetector.resolveExplicitPropOrAssetId(propRaw)

        val camRaw = obj.optString("cam", "medium_closeup_speaker").trim().lowercase()
        val (cameraCue, explicitWide) = mapCameraCue(camRaw, isSpeakerLeft)

        val sfxRaw = obj.optString("sfx", "none").trim()
        val sfxId = parseOptionalSfx(sfxRaw)

        return DirectedBeat(
            sceneId = sceneId,
            backgroundId = backgroundId,
            lighting = lighting,
            leftCharacterId = leftId,
            rightCharacterId = rightId,
            activeSpeakerId = speakerId,
            text = cleanText,
            emotion = emotion,
            action = action,
            propId = propId,
            cameraCue = cameraCue,
            explicitWideShot = explicitWide,
            sfxId = sfxId,
            explicitSfx = sfxId != null
        )
    }

    /**
     * Post-LLM Broadcast Discipline Enforcer:
     * 1. Locks `bg` and `light` strictly per `scene_id` (zero mid-scene flickering).
     * 2. Enforces Empty Hands by Default (caps props to <= 15% of lines and strips casual chai-cup spam).
     * 3. Enforces sparing punchline SFX (max 1 SFX every 4 lines).
     * 4. Opens every new `scene_id` on `WIDE_TWO_SHOT` for clean establishing framing.
     */
    private fun enforceBroadcastDiscipline(rawBeats: List<DirectedBeat>): List<DirectedBeat> {
        if (rawBeats.isEmpty()) return emptyList()

        val sceneBgLock = mutableMapOf<Int, Pair<String, LightingMode>>()
        rawBeats.forEach { beat ->
            sceneBgLock.putIfAbsent(beat.sceneId, beat.backgroundId to beat.lighting)
        }

        val maxPropLines = (rawBeats.size * 0.15f).toInt().coerceAtLeast(1)
        var propsUsed = 0
        var linesSinceLastSfx = 99

        return rawBeats.mapIndexed { idx, beat ->
            val (lockedBg, lockedLight) = sceneBgLock[beat.sceneId] ?: (beat.backgroundId to beat.lighting)

            val allowedProp = if (beat.propId != null && propsUsed < maxPropLines) {
                propsUsed++
                beat.propId
            } else {
                null
            }

            val allowedSfx = if (beat.sfxId != null && linesSinceLastSfx >= 4) {
                linesSinceLastSfx = 0
                beat.sfxId
            } else {
                linesSinceLastSfx++
                null
            }

            val isFirstLineOfScene = idx == 0 || rawBeats[idx - 1].sceneId != beat.sceneId
            val finalCam = if (isFirstLineOfScene) CameraCue.WIDE_TWO_SHOT else beat.cameraCue

            beat.copy(
                backgroundId = lockedBg,
                lighting = lockedLight,
                propId = allowedProp,
                cameraCue = finalCam,
                explicitWideShot = isFirstLineOfScene || beat.explicitWideShot,
                sfxId = allowedSfx,
                explicitSfx = allowedSfx != null
            )
        }
    }

    private fun mapCameraCue(camRaw: String, isSpeakerLeft: Boolean): Pair<CameraCue, Boolean> {
        val key = camRaw.lowercase().replace('-', '_').replace(' ', '_')
        return when {
            key == "wide_2shot" || key == "wide_two_shot" || key == "wide" || key == "establishing" ->
                CameraCue.WIDE_TWO_SHOT to true
            key == "medium_closeup_speaker" || key == "speaker_closeup" || key == "closeup_speaker" || key == "zoom_speaker" ->
                (if (isSpeakerLeft) CameraCue.ZOOM_LEFT_SPEAKER else CameraCue.ZOOM_RIGHT_SPEAKER) to false
            key == "reaction_closeup_listener" || key == "reaction_cut" || key == "reaction_cut_to" || key == "listener_reaction" ->
                CameraCue.REACTION_CUT_TO to false
            key == "deadpan_zoom_in" || key == "deadpan" ->
                CameraCue.DEADPAN_ZOOM_IN to false
            key == "whip_pan_reaction" || key == "whip_pan" ->
                CameraCue.WHIP_PAN_REACTION to false
            key == "comic_shake" || key == "shake" ->
                CameraCue.COMIC_SHAKE to false
            else ->
                (if (isSpeakerLeft) CameraCue.ZOOM_LEFT_SPEAKER else CameraCue.ZOOM_RIGHT_SPEAKER) to false
        }
    }

    private fun parseOptionalSfx(raw: String): String? {
        val clean = raw.trim().lowercase()
        if (clean.isBlank() || clean == "none" || clean == "null" || clean == "nil" || clean == "n/a") {
            return null
        }
        val normalized = clean.replace(' ', '_').replace('-', '_')
        val validSfxIds = AssetRegistry.sfx.map { it.id }.toSet()
        if (normalized in validSfxIds) return normalized
        return when {
            normalized.contains("dholak") || normalized.contains("tabla") -> "dholak_sting"
            normalized.contains("cricket") || normalized.contains("awkward") -> "awkward_cricket"
            normalized.contains("thud") || normalized.contains("boom") || normalized.contains("dramatic") -> "dramatic_thud"
            normalized.contains("scratch") || normalized.contains("record") -> "record_scratch"
            normalized.contains("gasp") -> "crowd_gasp"
            normalized.contains("whoosh") || normalized.contains("whip") -> "whoosh_whip_pan"
            normalized.contains("slurp") || normalized.contains("tea") -> "tea_slurp"
            normalized.contains("boing") || normalized.contains("comic") -> "comic_boing"
            normalized.contains("rimshot") || normalized.contains("drum") -> "rimshot_badumtss"
            else -> null
        }
    }

    private fun parseSceneIdInt(value: Any?, fallback: Int): Int {
        return when (value) {
            is Number -> value.toInt().coerceAtLeast(1)
            is String -> Regex("\\d+").find(value)?.value?.toIntOrNull()?.coerceAtLeast(1) ?: fallback
            else -> fallback
        }
    }

    private fun pickDistinctPartner(primaryId: String): String {
        val order = listOf("pradhan_ji", "sachiv_ji", "vikas", "banrakas", "manju_devi", "prahlad_cha")
        return order.firstOrNull { !it.equals(primaryId, ignoreCase = true) } ?: "sachiv_ji"
    }

    private fun splitScriptIntoSafeChunks(rawScript: String, maxLinesPerChunk: Int): List<String> {
        val lines = rawScript.lines().filter { it.isNotBlank() }
        if (lines.size <= maxLinesPerChunk) return listOf(rawScript)

        val chunks = mutableListOf<String>()
        val current = mutableListOf<String>()
        var lastSceneHeader: String? = null

        for (line in lines) {
            val trimmed = line.trim()
            val isHeader = trimmed.startsWith("[SCENE", ignoreCase = true)
            if (isHeader) {
                if (current.size >= maxLinesPerChunk - 6) {
                    chunks.add(current.joinToString("\n"))
                    current.clear()
                }
                lastSceneHeader = trimmed
                current.add(trimmed)
            } else {
                if (current.size >= maxLinesPerChunk) {
                    chunks.add(current.joinToString("\n"))
                    current.clear()
                    if (lastSceneHeader != null) {
                        current.add(lastSceneHeader)
                    }
                }
                current.add(trimmed)
            }
        }
        if (current.isNotEmpty()) {
            chunks.add(current.joinToString("\n"))
        }
        return chunks
    }

    companion object {
        const val OPENROUTER_ENDPOINT = "https://openrouter.ai/api/v1/chat/completions"
        const val OPENROUTER_MODELS_ENDPOINT = "https://openrouter.ai/api/v1/models"
        const val PRIMARY_MODEL = "openrouter/free"
        private const val APP_REFERER = "https://gramtoon.studio"
        private const val APP_TITLE = "GramToon Studio"
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private val INLINE_TAG_CLEANUP = Regex("\\[\\s*(sfx|cam|camera|prop|asset|animal)\\s*:[^\\]]*\\]", RegexOption.IGNORE_CASE)

        private val SYSTEM_PROMPT = """
You are the Head Director & Cinematographer for an acclaimed Indian village comedy 2D animated YouTube series (like Amazon Prime's "Panchayat").
Convert the user's Hinglish/Hindi script (or story) into a clean, broadcast-ready JSON scene direction sheet.

RETURN ONLY VALID JSON matching this exact schema (no markdown fences, no extra prose):
{
  "scenes": [
    {
      "scene_id": 1,
      "bg": "panchayat_bhawan",
      "light": "day",
      "left_character": "pradhan_ji",
      "right_character": "sachiv_ji",
      "active_speaker": "pradhan_ji",
      "text": "Clean dialogue subtitle with NO brackets or tags",
      "emotion": "deadpan",
      "action": "idle",
      "prop": "none",
      "cam": "wide_2shot",
      "sfx": "none"
    }
  ]
}

STRICT BROADCAST DIRECTING RULES:
1. EMPTY HANDS BY DEFAULT: Set "prop": "none" by default on 85%+ of lines! NEVER put a chai cup or random prop in a character's hand when speaking unless explicitly requested in the script. Only attach a hand prop ("govt_file", "lalten", "tea_cup", "mic_loudspeaker", "smartphone") or modular animal/structure ("cow", "monkey", "village_dog", "buffalo", "flying_birds", "generator", "solar_panel") when the script explicitly requires it on that exact line.
2. LOCKED BACKGROUNDS: Keep the EXACT same "bg" and "light" locked per "scene_id" (6 to 10 consecutive dialogues per scene, or honor user [SCENE ...] blocks). NEVER flicker backgrounds randomly! Match explicit locations accurately (e.g. ATM/bank -> "atm_cabin", Panchayat office -> "panchayat_bhawan", tea stall -> "chai_tapri", farm -> "khet_farm", chaupal -> "village_chaupal", village street -> "village_gali").
3. DISTINCT CAST & SPEAKER ACCURACY: Strictly enforce left_character !== right_character on every line, and match active_speaker accurately to either left_character or right_character (supporting both Hindi/Devanagari and English character names). Keep left/right positions stable within a scene.
4. CINEMATIC SHOTS & SPARING SFX: Open every scene_id on "wide_2shot", then alternate cleanly between "medium_closeup_speaker" and "reaction_closeup_listener". Set "sfx": "none" for almost all lines; use comedy SFX only on true punchlines (max 1 every 5-6 lines).
5. PRESERVE DIALOGUE: Keep every line's dialogue faithful to the input script and strip any [sfx:], [cam:], [prop:], [asset:], [animal:] tags from "text".

ALLOWED VALUES:
- bg: panchayat_bhawan, atm_cabin, chai_tapri, village_gali, khet_farm, village_chaupal, bus_stand, old_courtyard, police_thana
- light: day, evening, night, rain
- characters (left_character, right_character, active_speaker): pradhan_ji, sachiv_ji, vikas, banrakas, manju_devi, prahlad_cha, rinki_ji, chaiwala, gaon_ki_chachi, police_constable, school_master, bdo_madam, doctor_sahab, village_dadi, mla_vidhayak, binod
- emotion: deadpan, happy, laugh, angry, shocked, sarcastic, confused, crying
- action: idle, talk, wave, point, sit, walk, run
- prop: none (default 85%+), govt_file, lalten, tea_cup, mic_loudspeaker, jhola, smartphone, cow, monkey, village_dog, buffalo, flying_birds, peepal_tree, neem_tree, banana_plant, generator, solar_panel
- cam: wide_2shot, medium_closeup_speaker, reaction_closeup_listener
- sfx: none (most lines), dholak_sting, awkward_cricket, dramatic_thud, record_scratch, crowd_gasp, whoosh_whip_pan, tea_slurp, comic_boing, rimshot_badumtss
        """.trimIndent()
    }
}

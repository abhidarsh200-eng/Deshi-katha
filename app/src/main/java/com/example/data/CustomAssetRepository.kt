package com.example.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Log
import com.example.engine.CustomSvgRasterizer
import com.example.model.CustomAssetMotionPreset
import com.example.model.CustomStageAsset
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.ConcurrentHashMap

private const val TAG = "CustomAssetRepository"
private const val LEARNED_ASSETS_PREFS = "GramToon_LearnedAssets"
private const val LEARNED_ASSETS_KEY = "learned_assets_json"

/**
 * Stores user-uploaded PNG / SVG custom stage assets AND Auto-Designed SVG learned assets
 * in fast 30/60fps memory cache (`bitmapCache`), app-private disk (`filesDir/custom_stage_assets`),
 * and `SharedPreferences("GramToon_LearnedAssets")` so every generated asset survives restarts
 * and is reused automatically across all future episodes.
 */
class CustomAssetRepository(private val context: Context) {

    private val assetsDir = File(context.filesDir, "custom_stage_assets").apply { mkdirs() }
    private val manifestFile = File(assetsDir, "custom_assets_manifest.json")
    private val learnedPrefs by lazy {
        context.getSharedPreferences(LEARNED_ASSETS_PREFS, Context.MODE_PRIVATE)
    }

    companion object {
        private val bitmapCache = ConcurrentHashMap<String, Bitmap>()
        private val assetIndex = ConcurrentHashMap<String, CustomStageAsset>()

        fun getCachedBitmap(assetId: String): Bitmap? {
            val key = normalizeAssetId(assetId)
            return bitmapCache[key] ?: assetIndex[key]?.let { loadBitmapFromDisk(it) }?.also {
                bitmapCache[key] = it
            }
        }

        fun getRegisteredAsset(assetId: String): CustomStageAsset? {
            return assetIndex[normalizeAssetId(assetId)]
        }

        fun normalizeAssetId(raw: String): String {
            return raw.trim()
                .lowercase()
                .replace(Regex("[^a-z0-9_]+"), "_")
                .trim('_')
        }

        private fun loadBitmapFromDisk(asset: CustomStageAsset): Bitmap? {
            val file = File(asset.localFilePath)
            if (!file.exists()) return null
            return if (asset.isSvg) {
                val svgText = runCatching { file.readText(Charsets.UTF_8) }.getOrNull() ?: return null
                val targetPx = if (asset.assetCategoryTag == "bg") 768 else 512
                CustomSvgRasterizer.rasterizeSvgToBitmap(svgText, targetSizePx = targetPx)
            } else {
                decodeDownsampledBitmap(file.readBytes(), maxDim = 640)
            }
        }

        private fun decodeDownsampledBitmap(bytes: ByteArray, maxDim: Int): Bitmap? {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            var sampleSize = 1
            while (bounds.outWidth / sampleSize > maxDim * 2 || bounds.outHeight / sampleSize > maxDim * 2) {
                sampleSize *= 2
            }
            val opts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) ?: return null
            if (decoded.width <= maxDim && decoded.height <= maxDim) return decoded
            val scale = minOf(maxDim.toFloat() / decoded.width, maxDim.toFloat() / decoded.height)
            val w = (decoded.width * scale).toInt().coerceAtLeast(32)
            val h = (decoded.height * scale).toInt().coerceAtLeast(32)
            return Bitmap.createScaledBitmap(decoded, w, h, true).also {
                if (it != decoded) decoded.recycle()
            }
        }
    }

    fun loadAllPersistedAssets(): List<CustomStageAsset> {
        val loadedById = linkedMapOf<String, CustomStageAsset>()

        // 1. Restore from manifest file
        if (manifestFile.exists()) {
            runCatching {
                val arr = JSONArray(manifestFile.readText(Charsets.UTF_8))
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val assetId = normalizeAssetId(obj.optString("assetId"))
                    val localPath = obj.optString("localFilePath")
                    if (assetId.isBlank() || localPath.isBlank() || !File(localPath).exists()) continue
                    val asset = CustomStageAsset(
                        assetId = assetId,
                        displayName = obj.optString("displayName").ifBlank { assetId },
                        fileName = obj.optString("fileName").ifBlank { "$assetId.png" },
                        localFilePath = localPath,
                        isSvg = obj.optBoolean("isSvg", false),
                        motionPreset = CustomAssetMotionPreset.fromString(obj.optString("motionPreset")),
                        widthPx = obj.optInt("widthPx", 256),
                        heightPx = obj.optInt("heightPx", 256),
                        isLearnedAsset = obj.optBoolean("isLearnedAsset", false),
                        assetCategoryTag = obj.optString("assetCategoryTag").ifBlank { "stage_object" },
                        sourceLabel = obj.optString("sourceLabel").ifBlank { "Uploaded" }
                    )
                    loadedById[assetId] = asset
                    assetIndex[assetId] = asset
                    loadBitmapFromDisk(asset)?.let { bitmapCache[assetId] = it }
                }
            }.onFailure {
                Log.w(TAG, "Failed to read persisted custom assets manifest", it)
            }
        }

        // 2. Restore any learned SVG entries mirrored in SharedPreferences("GramToon_LearnedAssets")
        val learnedRaw = learnedPrefs.getString(LEARNED_ASSETS_KEY, null)
        if (!learnedRaw.isNullOrBlank()) {
            runCatching {
                val arr = JSONArray(learnedRaw)
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val assetId = normalizeAssetId(obj.optString("assetId"))
                    if (assetId.isBlank() || loadedById.containsKey(assetId)) continue
                    val svgXml = obj.optString("svgXml")
                    if (svgXml.isBlank()) continue
                    val catTag = obj.optString("assetCategoryTag").ifBlank { "stage_object" }
                    val targetPx = if (catTag == "bg") 768 else 512
                    val bmp = CustomSvgRasterizer.rasterizeSvgToBitmap(svgXml, targetSizePx = targetPx) ?: continue
                    val outFile = File(assetsDir, "asset_${assetId}.svg")
                    outFile.writeText(svgXml, Charsets.UTF_8)
                    val asset = CustomStageAsset(
                        assetId = assetId,
                        displayName = obj.optString("displayName").ifBlank { assetId },
                        fileName = obj.optString("fileName").ifBlank { "$assetId.svg" },
                        localFilePath = outFile.absolutePath,
                        isSvg = true,
                        motionPreset = CustomAssetMotionPreset.fromString(obj.optString("motionPreset")),
                        widthPx = bmp.width,
                        heightPx = bmp.height,
                        isLearnedAsset = true,
                        assetCategoryTag = catTag,
                        sourceLabel = obj.optString("sourceLabel").ifBlank { "Offline SVG" }
                    )
                    loadedById[assetId] = asset
                    assetIndex[assetId] = asset
                    bitmapCache[assetId] = bmp
                }
            }.onFailure {
                Log.w(TAG, "Failed to restore GramToon_LearnedAssets", it)
            }
        }

        return loadedById.values.toList()
    }

    fun importCustomAsset(
        uri: Uri,
        fileName: String,
        requestedAssetId: String,
        motionPreset: CustomAssetMotionPreset
    ): CustomStageAsset {
        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            ?: throw IllegalArgumentException("Could not read selected file: $fileName")
        require(bytes.isNotEmpty()) { "Selected asset file is empty." }
        require(bytes.size <= 10 * 1024 * 1024) { "Asset file exceeds 10 MB limit." }

        val cleanId = normalizeAssetId(requestedAssetId.ifBlank { fileName.substringBeforeLast('.') })
            .ifBlank { "custom_asset_${System.currentTimeMillis()}" }

        val mime = context.contentResolver.getType(uri).orEmpty().lowercase()
        val isSvg = fileName.endsWith(".svg", ignoreCase = true) ||
            mime.contains("svg") ||
            bytes.take(400).toByteArray().toString(Charsets.UTF_8).contains("<svg", ignoreCase = true)

        val decodedBitmap = if (isSvg) {
            CustomSvgRasterizer.rasterizeSvgToBitmap(bytes.toString(Charsets.UTF_8), targetSizePx = 512)
                ?: throw IllegalArgumentException("Could not parse SVG vector shapes in $fileName.")
        } else {
            decodeDownsampledBitmap(bytes, maxDim = 640)
                ?: throw IllegalArgumentException("Unsupported or corrupted image file: $fileName.")
        }

        val ext = if (isSvg) "svg" else "png"
        val outFile = File(assetsDir, "asset_${cleanId}.$ext")
        if (isSvg) {
            outFile.writeBytes(bytes)
        } else {
            outFile.outputStream().use { out ->
                decodedBitmap.compress(Bitmap.CompressFormat.PNG, 95, out)
            }
        }

        val asset = CustomStageAsset(
            assetId = cleanId,
            displayName = requestedAssetId.trim().ifBlank { fileName.substringBeforeLast('.') },
            fileName = fileName,
            localFilePath = outFile.absolutePath,
            isSvg = isSvg,
            motionPreset = motionPreset,
            widthPx = decodedBitmap.width,
            heightPx = decodedBitmap.height,
            isLearnedAsset = false,
            assetCategoryTag = "stage_object",
            sourceLabel = if (isSvg) "Uploaded SVG" else "Uploaded PNG"
        )

        bitmapCache[cleanId] = decodedBitmap
        assetIndex[cleanId] = asset
        persistManifest()
        return asset
    }

    /**
     * Persists an Auto-Designed inline SVG vector asset (from OpenRouter or offline procedural SVG builder)
     * into disk storage, memory Bitmap cache, and `GramToon_LearnedAssets`.
     */
    fun saveGeneratedSvgAsset(
        assetId: String,
        displayName: String,
        svgXml: String,
        categoryTag: String,
        sourceLabel: String,
        motionPreset: CustomAssetMotionPreset
    ): CustomStageAsset? {
        val cleanId = normalizeAssetId(assetId)
        if (cleanId.isBlank()) return null

        val targetPx = if (categoryTag == "bg") 768 else 512
        val bmp = CustomSvgRasterizer.rasterizeSvgToBitmap(svgXml, targetSizePx = targetPx) ?: return null
        val outFile = File(assetsDir, "asset_${cleanId}.svg")
        outFile.writeText(svgXml, Charsets.UTF_8)

        val asset = CustomStageAsset(
            assetId = cleanId,
            displayName = displayName.ifBlank { cleanId.replace('_', ' ') },
            fileName = "${cleanId}.svg",
            localFilePath = outFile.absolutePath,
            isSvg = true,
            motionPreset = motionPreset,
            widthPx = bmp.width,
            heightPx = bmp.height,
            isLearnedAsset = true,
            assetCategoryTag = categoryTag,
            sourceLabel = sourceLabel
        )

        bitmapCache[cleanId] = bmp
        assetIndex[cleanId] = asset
        persistManifest()
        return asset
    }

    fun updateMotionPreset(assetId: String, preset: CustomAssetMotionPreset): CustomStageAsset? {
        val key = normalizeAssetId(assetId)
        val existing = assetIndex[key] ?: return null
        val updated = existing.copy(motionPreset = preset)
        assetIndex[key] = updated
        persistManifest()
        return updated
    }

    fun removeCustomAsset(assetId: String) {
        val key = normalizeAssetId(assetId)
        val removed = assetIndex.remove(key)
        bitmapCache.remove(key)
        if (removed != null) {
            runCatching { File(removed.localFilePath).delete() }
        }
        persistManifest()
    }

    fun exportLearnedAssetsJsonFile(): File {
        val outFile = File(context.cacheDir, "GramToon_LearnedAssets_Library.json")
        outFile.writeText(buildLearnedAssetsJsonArray().toString(2), Charsets.UTF_8)
        return outFile
    }

    private fun buildLearnedAssetsJsonArray(): JSONArray {
        val arr = JSONArray()
        assetIndex.values.sortedBy { it.assetId }.forEach { asset ->
            val svgText = if (asset.isSvg) {
                runCatching { File(asset.localFilePath).takeIf { it.exists() }?.readText(Charsets.UTF_8) }.getOrNull().orEmpty()
            } else ""
            arr.put(
                JSONObject().apply {
                    put("assetId", asset.assetId)
                    put("displayName", asset.displayName)
                    put("fileName", asset.fileName)
                    put("localFilePath", asset.localFilePath)
                    put("isSvg", asset.isSvg)
                    put("motionPreset", asset.motionPreset.id)
                    put("widthPx", asset.widthPx)
                    put("heightPx", asset.heightPx)
                    put("isLearnedAsset", asset.isLearnedAsset)
                    put("assetCategoryTag", asset.assetCategoryTag)
                    put("sourceLabel", asset.sourceLabel)
                    if (svgText.isNotBlank()) put("svgXml", svgText)
                }
            )
        }
        return arr
    }

    private fun persistManifest() {
        runCatching {
            val arr = JSONArray()
            val learnedArr = JSONArray()
            assetIndex.values.sortedBy { it.assetId }.forEach { asset ->
                val baseObj = JSONObject().apply {
                    put("assetId", asset.assetId)
                    put("displayName", asset.displayName)
                    put("fileName", asset.fileName)
                    put("localFilePath", asset.localFilePath)
                    put("isSvg", asset.isSvg)
                    put("motionPreset", asset.motionPreset.id)
                    put("widthPx", asset.widthPx)
                    put("heightPx", asset.heightPx)
                    put("isLearnedAsset", asset.isLearnedAsset)
                    put("assetCategoryTag", asset.assetCategoryTag)
                    put("sourceLabel", asset.sourceLabel)
                }
                arr.put(baseObj)
                if (asset.isLearnedAsset && asset.isSvg) {
                    val svgText = runCatching {
                        File(asset.localFilePath).takeIf { it.exists() }?.readText(Charsets.UTF_8)
                    }.getOrNull().orEmpty()
                    if (svgText.isNotBlank()) {
                        learnedArr.put(
                            JSONObject(baseObj.toString()).apply {
                                put("svgXml", svgText)
                            }
                        )
                    }
                }
            }
            manifestFile.writeText(arr.toString(2), Charsets.UTF_8)
            learnedPrefs.edit().putString(LEARNED_ASSETS_KEY, learnedArr.toString()).apply()
        }.onFailure {
            Log.w(TAG, "Failed to persist custom assets manifest", it)
        }
    }
}

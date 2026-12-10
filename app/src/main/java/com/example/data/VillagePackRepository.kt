package com.example.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.util.Log
import com.example.engine.VectorBlueprintEngine
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.ConcurrentHashMap

private const val VILLAGE_PACK_TAG = "VillagePackRepository"
private const val VILLAGE_PACK_PREFS = "deshi_katha_village_pack"
private const val VILLAGE_PACK_JSON_KEY = "pack_json"

data class VillagePackAsset(
    val id: String,
    val name: String,
    val category: String,
    val slot: String,
    val scale: Float,
    val blueprint: VectorBlueprintEngine.VectorBlueprint
)

data class VillagePackBackground(
    val id: String,
    val name: String,
    val skyTopColor: Int?,
    val skyBottomColor: Int?,
    val groundTopColor: Int?,
    val groundBottomColor: Int?,
    val blueprint: VectorBlueprintEngine.VectorBlueprint?
)

/**
 * Persistent offline 3D Village Pack Store (`deshi_katha_village_pack`).
 *
 * Imports `phulera_3d_village_pack.json` (`coordinate_box: [0,0,200,200]`, `backgrounds`,
 * and `assets` with `slot`, `scale`, and `shapes[]`), persists it permanently to device
 * storage, and caches fast Bitmaps + validated `VectorBlueprint`s for 60fps Live Preview & MP4 Export.
 */
class VillagePackRepository(private val context: Context) {

    private val packDir = File(context.filesDir, "village_pack_assets").apply { mkdirs() }
    private val packFile = File(packDir, "village_pack.json")
    private val prefs by lazy { context.getSharedPreferences(VILLAGE_PACK_PREFS, Context.MODE_PRIVATE) }

    companion object {
        private val assetIndex = ConcurrentHashMap<String, VillagePackAsset>()
        private val backgroundIndex = ConcurrentHashMap<String, VillagePackBackground>()
        private val bitmapCache = ConcurrentHashMap<String, Bitmap>()

        fun getAsset(id: String): VillagePackAsset? =
            assetIndex[CustomAssetRepository.normalizeAssetId(id)]

        fun getBackground(id: String): VillagePackBackground? =
            backgroundIndex[CustomAssetRepository.normalizeAssetId(id)]

        fun getBitmap(id: String): Bitmap? =
            bitmapCache[CustomAssetRepository.normalizeAssetId(id)]

        fun getAllAssets(): List<VillagePackAsset> =
            assetIndex.values.sortedBy { it.name.lowercase() }

        fun getAllBackgrounds(): List<VillagePackBackground> =
            backgroundIndex.values.sortedBy { it.name.lowercase() }
    }

    data class VillagePackImportResult(
        val assets: List<VillagePackAsset>,
        val backgrounds: List<VillagePackBackground>
    )

    fun loadPersistedPack(): VillagePackImportResult {
        val raw = runCatching {
            when {
                packFile.exists() && packFile.length() > 0L -> packFile.readText(Charsets.UTF_8)
                else -> prefs.getString(VILLAGE_PACK_JSON_KEY, null)
            }
        }.getOrNull()
        if (raw.isNullOrBlank()) return VillagePackImportResult(emptyList(), emptyList())
        return parseAndCachePack(raw)
    }

    fun importAndPersistPackJson(rawJson: String): VillagePackImportResult {
        val cleaned = rawJson.trim()
        require(cleaned.isNotBlank()) { "Selected 3D Village Pack JSON is empty." }
        val result = parseAndCachePack(cleaned)
        require(result.assets.isNotEmpty() || result.backgrounds.isNotEmpty()) {
            "No valid 3D assets or backgrounds found inside Village Pack JSON."
        }
        runCatching {
            packFile.writeText(cleaned, Charsets.UTF_8)
            if (cleaned.length <= 1_800_000) {
                prefs.edit().putString(VILLAGE_PACK_JSON_KEY, cleaned).apply()
            }
        }.onFailure { err ->
            Log.w(VILLAGE_PACK_TAG, "Failed to persist village pack JSON", err)
        }
        return result
    }

    fun clearPack() {
        assetIndex.clear()
        backgroundIndex.clear()
        bitmapCache.clear()
        runCatching { if (packFile.exists()) packFile.delete() }
        runCatching { prefs.edit().remove(VILLAGE_PACK_JSON_KEY).apply() }
    }

    private fun parseAndCachePack(rawJson: String): VillagePackImportResult {
        val parsedAssets = mutableListOf<VillagePackAsset>()
        val parsedBgs = mutableListOf<VillagePackBackground>()
        runCatching {
            val root = JSONObject(rawJson)
            val coordBox = root.optJSONArray("coordinate_box") ?: root.optJSONArray("viewBox")

            // Parse assets (JSONObject map OR JSONArray)
            when (val rawAssets = root.opt("assets")) {
                is JSONObject -> {
                    val keys = rawAssets.keys()
                    while (keys.hasNext()) {
                        val keyId = keys.next()
                        val obj = rawAssets.optJSONObject(keyId) ?: continue
                        parseSinglePackAsset(keyId, obj, coordBox)?.let { parsedAssets.add(it) }
                    }
                }
                is JSONArray -> {
                    for (i in 0 until rawAssets.length()) {
                        val obj = rawAssets.optJSONObject(i) ?: continue
                        val keyId = obj.optString("id", obj.optString("assetId", "pack_asset_$i"))
                        parseSinglePackAsset(keyId, obj, coordBox)?.let { parsedAssets.add(it) }
                    }
                }
            }

            // Parse backgrounds (JSONObject map OR JSONArray)
            when (val rawBgs = root.opt("backgrounds")) {
                is JSONObject -> {
                    val keys = rawBgs.keys()
                    while (keys.hasNext()) {
                        val keyId = keys.next()
                        val obj = rawBgs.optJSONObject(keyId) ?: continue
                        parseSinglePackBackground(keyId, obj, coordBox)?.let { parsedBgs.add(it) }
                    }
                }
                is JSONArray -> {
                    for (i in 0 until rawBgs.length()) {
                        val obj = rawBgs.optJSONObject(i) ?: continue
                        val keyId = obj.optString("id", "pack_bg_$i")
                        parseSinglePackBackground(keyId, obj, coordBox)?.let { parsedBgs.add(it) }
                    }
                }
            }

            assetIndex.clear()
            backgroundIndex.clear()
            bitmapCache.clear()

            parsedAssets.forEach { a ->
                assetIndex[a.id] = a
                VectorBlueprintEngine.rasterizeBlueprintToBitmap(a.blueprint, targetSizePx = 256)?.let { bmp ->
                    bitmapCache[a.id] = bmp
                }
            }
            parsedBgs.forEach { bg ->
                backgroundIndex[bg.id] = bg
                bg.blueprint?.let { bp ->
                    VectorBlueprintEngine.rasterizeBlueprintToBitmap(bp, targetSizePx = 512)?.let { bmp ->
                        bitmapCache["bg_${bg.id}"] = bmp
                    }
                }
            }
        }.onFailure { err ->
            Log.w(VILLAGE_PACK_TAG, "Error parsing village pack JSON", err)
        }
        return VillagePackImportResult(parsedAssets.sortedBy { it.name.lowercase() }, parsedBgs.sortedBy { it.name.lowercase() })
    }

    private fun parseSinglePackAsset(
        rawId: String,
        obj: JSONObject,
        defaultBox: JSONArray?
    ): VillagePackAsset? {
        val cleanId = CustomAssetRepository.normalizeAssetId(rawId)
        if (cleanId.isBlank()) return null
        val shapesArr = obj.optJSONArray("shapes") ?: return null
        val wrappedJson = JSONObject().apply {
            put("version", 1)
            val box = obj.optJSONArray("viewBox") ?: obj.optJSONArray("coordinate_box") ?: defaultBox
            if (box != null) put("viewBox", box)
            put("shapes", shapesArr)
        }.toString()
        val blueprint = VectorBlueprintEngine.parseAndValidateBlueprint(wrappedJson) ?: return null
        val name = obj.optString("name", cleanId.replace('_', ' ')).trim()
        val category = obj.optString("category", "prop").trim().lowercase()
        val slot = obj.optString("slot", if (category == "prop" || category == "hand") "hand" else "far_left_ground")
            .trim()
            .lowercase()
        val scale = obj.optDouble("scale", 1.0).toFloat().let { if (it.isFinite()) it.coerceIn(0.25f, 3.0f) else 1.0f }
        return VillagePackAsset(
            id = cleanId,
            name = name,
            category = category,
            slot = slot,
            scale = scale,
            blueprint = blueprint
        )
    }

    private fun parseSinglePackBackground(
        rawId: String,
        obj: JSONObject,
        defaultBox: JSONArray?
    ): VillagePackBackground? {
        val cleanId = CustomAssetRepository.normalizeAssetId(rawId)
        if (cleanId.isBlank()) return null
        val name = obj.optString("name", cleanId.replace('_', ' ')).trim()
        val shapesArr = obj.optJSONArray("shapes")
        val blueprint = if (shapesArr != null && shapesArr.length() > 0) {
            val wrappedJson = JSONObject().apply {
                put("version", 1)
                val box = obj.optJSONArray("viewBox") ?: obj.optJSONArray("coordinate_box") ?: defaultBox
                if (box != null) put("viewBox", box)
                put("shapes", shapesArr)
            }.toString()
            VectorBlueprintEngine.parseAndValidateBlueprint(wrappedJson)
        } else null

        val skyArr = obj.optJSONArray("sky") ?: obj.optJSONArray("skyColors")
        val groundArr = obj.optJSONArray("ground") ?: obj.optJSONArray("groundColors")
        return VillagePackBackground(
            id = cleanId,
            name = name,
            skyTopColor = parseHexOrNull(skyArr?.optString(0) ?: obj.optString("skyTop")),
            skyBottomColor = parseHexOrNull(skyArr?.optString(1) ?: obj.optString("skyBottom")),
            groundTopColor = parseHexOrNull(groundArr?.optString(0) ?: obj.optString("groundTop")),
            groundBottomColor = parseHexOrNull(groundArr?.optString(1) ?: obj.optString("groundBottom")),
            blueprint = blueprint
        )
    }

    private fun parseHexOrNull(raw: String?): Int? {
        val s = raw?.trim().orEmpty()
        if (s.isBlank() || s == "null") return null
        return runCatching { Color.parseColor(s) }.getOrNull()
    }
}

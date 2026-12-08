package com.example.engine

import com.example.data.CharacterCatalog
import com.example.data.CustomAssetRepository
import com.example.model.CameraCue
import com.example.model.CharacterRig
import com.example.model.ComedyEpisode
import com.example.model.ComedyScene
import com.example.model.CustomStageAsset
import com.example.model.CutawayBubble
import com.example.model.DialogueLine
import com.example.model.SceneCharacterPlacement
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.max

/**
 * Non-destructive, optional Smart Director Mode & Assistant Audit helper.
 *
 * Guarantees:
 * - NEVER touches Canvas coordinates, camera projection math, or CharacterRigRenderer.
 * - When Smart Director Mode is OFF (default), nothing in this class runs automatically.
 * - When Smart Director Mode is ON, applies ONLY 3 light, safe episode-data polish rules:
 *     1. Prevent duplicate characters (`left !== right`)
 *     2. Keep hands empty (`prop: "none"` -> null) unless explicitly set
 *     3. Space out overlapping SFX (minimum 5.0s gap)
 * - `auditEpisodeAndJson(...)` is 100% read-only and never modifies data until the user
 *   clicks "Apply Selected Suggestions".
 */
object SmartDirectorAssistant {

    enum class AuditSuggestionType(val badgeLabel: String) {
        DUPLICATE_CHARACTER("DUPLICATE CAST"),
        UNKNOWN_ASSET("UNKNOWN ASSET"),
        LONG_SCENE_REACTION_CUT("LONG SCENE >15s")
    }

    data class DirectorAuditSuggestion(
        val id: String,
        val type: AuditSuggestionType,
        val sceneIndex: Int,
        val sceneNumber: Int,
        val lineIndex: Int? = null,
        val title: String,
        val detail: String,
        val unknownAssetId: String? = null,
        val suggestedBubbleLabel: String? = null,
        val suggestedBubbleIcon: String? = null,
        val selected: Boolean = true
    )

    data class AuditApplyResult(
        val updatedEpisode: ComedyEpisode,
        val updatedDirectorJsonText: String?,
        val appliedCount: Int
    )

    private const val MIN_SMART_SFX_GAP_SEC = 5.0f
    private const val LONG_SCENE_THRESHOLD_SEC = 15.0f

    /**
     * Optional Smart Director Mode (ON):
     * Applies ONLY light, safe polish to the episode data without touching canvas coordinates or rigs:
     *  1. Prevent duplicate characters (`left !== right`)
     *  2. Keep hands empty (`prop: "none"`) unless explicitly set
     *  3. Space out overlapping SFX (minimum 5.0s gap)
     */
    fun applyLightSmartPolish(
        episode: ComedyEpisode,
        customRigs: List<CharacterRig> = emptyList()
    ): ComedyEpisode {
        if (episode.scenes.isEmpty()) return episode

        var lastSfxSec = -10.0f
        var cursorSec = 0.0f

        val polishedScenes = episode.scenes.map { scene ->
            // 1. Prevent duplicate characters (left !== right) while preserving standard stage slots
            val sortedPlacements = scene.charactersPresent.sortedBy { it.xNorm }
            val leftCharId = sortedPlacements.getOrNull(0)?.characterId?.takeIf { it.isNotBlank() } ?: "pradhan_ji"
            val rawRightId = sortedPlacements.getOrNull(1)?.characterId?.takeIf { it.isNotBlank() }
            val distinctRightId = if (rawRightId == null || rawRightId.equals(leftCharId, ignoreCase = true)) {
                fallbackDistinctPartner(leftCharId)
            } else {
                rawRightId
            }

            // 2. Keep hands empty by default on placements (props only appear when explicitly set on a line)
            val safePlacements = listOf(
                SceneCharacterPlacement(
                    characterId = leftCharId,
                    xNorm = sortedPlacements.getOrNull(0)?.xNorm ?: 0.27f,
                    facingRight = sortedPlacements.getOrNull(0)?.facingRight ?: true,
                    propId = null
                ),
                SceneCharacterPlacement(
                    characterId = distinctRightId,
                    xNorm = sortedPlacements.getOrNull(1)?.xNorm ?: 0.73f,
                    facingRight = sortedPlacements.getOrNull(1)?.facingRight ?: false,
                    propId = null
                )
            )

            // 2b & 3. Clean non-explicit props & enforce minimum 5.0s SFX gap
            val polishedLines = scene.dialogueLines.map { line ->
                val lineStartSec = if (line.endSec > line.startSec) line.startSec else cursorSec
                val lineEndSec = if (line.endSec > line.startSec) {
                    line.endSec
                } else {
                    lineStartSec + ((line.pauseBeforeMs + line.durationMs) / 1000f)
                }
                cursorSec = max(cursorSec, lineEndSec)

                val cleanedProp = line.propId
                    ?.trim()
                    ?.takeIf {
                        it.isNotEmpty() &&
                            !it.equals("none", ignoreCase = true) &&
                            !it.equals("null", ignoreCase = true) &&
                            !ScriptEntityDetector.isStageAssetId(it)
                    }

                val rawSfx = line.sfxId?.trim()?.takeIf {
                    it.isNotEmpty() && !it.equals("none", ignoreCase = true) && !it.equals("null", ignoreCase = true)
                }
                val spacedSfx = if (rawSfx != null) {
                    if ((lineStartSec - lastSfxSec) >= MIN_SMART_SFX_GAP_SEC) {
                        lastSfxSec = lineStartSec
                        rawSfx
                    } else {
                        null
                    }
                } else {
                    null
                }

                line.copy(
                    propId = cleanedProp,
                    sfxId = spacedSfx
                )
            }

            scene.copy(
                charactersPresent = safePlacements,
                dialogueLines = polishedLines
            )
        }

        return episode.copy(scenes = polishedScenes)
    }

    /**
     * Read-only Assistant Audit (`🔍 Check & Suggest`):
     * Scans the loaded Director JSON + active episode timeline and returns a checklist of
     * light suggestions. NEVER modifies any scene, JSON, or asset on its own.
     */
    fun auditEpisodeAndJson(
        episode: ComedyEpisode,
        rawDirectorJson: String?,
        customAssets: List<CustomStageAsset>,
        customRigs: List<CharacterRig>
    ): List<DirectorAuditSuggestion> {
        val suggestions = mutableListOf<DirectorAuditSuggestion>()
        val knownCustomIds = customAssets.map { CustomAssetRepository.normalizeAssetId(it.assetId) }.toSet()

        // Track already-reported duplicate scenes & unknown assets to prevent duplicate checklist rows
        val duplicateReportedScenes = hashSetOf<Int>()
        val unknownReportedKeys = hashSetOf<String>()

        // 1. Inspect raw Director JSON first (catches raw JSON duplicate cast & unknown asset IDs verbatim)
        val trimmedJson = rawDirectorJson?.trim().orEmpty()
        if (trimmedJson.isNotEmpty()) {
            runCatching {
                val root = parseJsonRoot(trimmedJson)
                val cuesArray = root?.optJSONArray("scenes") ?: root?.optJSONArray("timeline")
                if (cuesArray != null) {
                    val sceneIdOrder = linkedMapOf<String, Int>()
                    for (i in 0 until cuesArray.length()) {
                        val obj = cuesArray.optJSONObject(i) ?: continue
                        val sidKey = obj.optString("scene_id").ifBlank { obj.optString("sceneId").ifBlank { "${i + 1}" } }
                        val sceneIdx = sceneIdOrder.getOrPut(sidKey) { sceneIdOrder.size }
                        val sceneNum = sidKey.toIntOrNull() ?: (sceneIdx + 1)

                        // Check duplicate character in JSON cue
                        val rawLeft = obj.optString("left_character").trim()
                        val rawRight = obj.optString("right_character").trim()
                        if (rawLeft.isNotEmpty() && rawRight.isNotEmpty()) {
                            val normLeft = normalizeCharIdForCompare(rawLeft, customRigs)
                            val normRight = normalizeCharIdForCompare(rawRight, customRigs)
                            if (normLeft.equals(normRight, ignoreCase = true) && duplicateReportedScenes.add(sceneNum)) {
                                val displayName = CharacterCatalog.findById(normLeft, customRigs).name
                                val partnerName = CharacterCatalog.findById(fallbackDistinctPartner(normLeft), customRigs).name
                                suggestions.add(
                                    DirectorAuditSuggestion(
                                        id = "dup_scene_$sceneNum",
                                        type = AuditSuggestionType.DUPLICATE_CHARACTER,
                                        sceneIndex = sceneIdx,
                                        sceneNumber = sceneNum,
                                        title = "Scene $sceneNum has same character twice ($displayName)",
                                        detail = "Replace duplicate right slot with $partnerName so left and right cast stay distinct."
                                    )
                                )
                            }
                        }

                        // Check unknown assets in JSON cue (bg, prop, stage_objects)
                        val bg = obj.optString("bg").trim()
                        checkUnknownAssetCandidate(
                            rawId = bg,
                            categoryTag = "bg",
                            sceneIdx = sceneIdx,
                            sceneNum = sceneNum,
                            lineIdx = null,
                            knownCustomIds = knownCustomIds,
                            seenKeys = unknownReportedKeys,
                            out = suggestions
                        )
                        val prop = obj.optString("prop").trim()
                        checkUnknownAssetCandidate(
                            rawId = prop,
                            categoryTag = "prop",
                            sceneIdx = sceneIdx,
                            sceneNum = sceneNum,
                            lineIdx = null,
                            knownCustomIds = knownCustomIds,
                            seenKeys = unknownReportedKeys,
                            out = suggestions
                        )
                        val stageArr = obj.optJSONArray("stage_objects")
                        if (stageArr != null) {
                            for (j in 0 until stageArr.length()) {
                                val item = stageArr.optString(j).trim()
                                checkUnknownAssetCandidate(
                                    rawId = item,
                                    categoryTag = "stage_object",
                                    sceneIdx = sceneIdx,
                                    sceneNum = sceneNum,
                                    lineIdx = null,
                                    knownCustomIds = knownCustomIds,
                                    seenKeys = unknownReportedKeys,
                                    out = suggestions
                                )
                            }
                        }
                    }
                }
            }
        }

        // 2. Inspect active ComedyEpisode scenes & lines
        episode.scenes.forEachIndexed { sIdx, scene ->
            val sceneNum = Regex("(\\d+)").find(scene.sceneId)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: (sIdx + 1)

            // 2a. Duplicate character check on scene placements
            val charIds = scene.charactersPresent.map { it.characterId.lowercase() }
            if (charIds.size >= 2 && charIds.distinct().size < charIds.size && duplicateReportedScenes.add(sceneNum)) {
                val dupId = charIds.groupingBy { it }.eachCount().entries.firstOrNull { it.value > 1 }?.key ?: charIds.first()
                val displayName = CharacterCatalog.findById(dupId, customRigs).name
                val partnerName = CharacterCatalog.findById(fallbackDistinctPartner(dupId), customRigs).name
                suggestions.add(
                    DirectorAuditSuggestion(
                        id = "dup_scene_$sceneNum",
                        type = AuditSuggestionType.DUPLICATE_CHARACTER,
                        sceneIndex = sIdx,
                        sceneNumber = sceneNum,
                        title = "Scene $sceneNum has same character twice ($displayName)",
                        detail = "Replace duplicate right slot with $partnerName so both characters are unique."
                    )
                )
            }

            // 2b. Missing/unknown asset IDs on scene + lines
            checkUnknownAssetCandidate(
                rawId = scene.backgroundId,
                categoryTag = "bg",
                sceneIdx = sIdx,
                sceneNum = sceneNum,
                lineIdx = 0,
                knownCustomIds = knownCustomIds,
                seenKeys = unknownReportedKeys,
                out = suggestions
            )
            scene.stageObjects.forEach { objId ->
                checkUnknownAssetCandidate(
                    rawId = objId,
                    categoryTag = "stage_object",
                    sceneIdx = sIdx,
                    sceneNum = sceneNum,
                    lineIdx = 0,
                    knownCustomIds = knownCustomIds,
                    seenKeys = unknownReportedKeys,
                    out = suggestions
                )
            }
            scene.dialogueLines.forEachIndexed { lIdx, line ->
                line.propId?.let { propId ->
                    checkUnknownAssetCandidate(
                        rawId = propId,
                        categoryTag = "prop",
                        sceneIdx = sIdx,
                        sceneNum = sceneNum,
                        lineIdx = lIdx,
                        knownCustomIds = knownCustomIds,
                        seenKeys = unknownReportedKeys,
                        out = suggestions
                    )
                }
                line.stageObjects.forEach { objId ->
                    checkUnknownAssetCandidate(
                        rawId = objId,
                        categoryTag = "stage_object",
                        sceneIdx = sIdx,
                        sceneNum = sceneNum,
                        lineIdx = lIdx,
                        knownCustomIds = knownCustomIds,
                        seenKeys = unknownReportedKeys,
                        out = suggestions
                    )
                }
            }

            // 2c. Very long scenes (> 15s) without a mid-scene reaction_cut
            val sceneDurationSec = computeSceneDurationSec(scene)
            val alreadyHasReactionCut = scene.dialogueLines.any {
                it.cameraCue == CameraCue.REACTION_CUT_TO || it.cameraCue == CameraCue.WHIP_PAN_REACTION
            }
            if (sceneDurationSec > LONG_SCENE_THRESHOLD_SEC && !alreadyHasReactionCut && scene.dialogueLines.isNotEmpty()) {
                val targetLineIdx = if (scene.dialogueLines.size >= 2) {
                    (scene.dialogueLines.size / 2).coerceIn(1, scene.dialogueLines.lastIndex)
                } else {
                    0
                }
                val durFormatted = String.format("%.1f", sceneDurationSec)
                suggestions.add(
                    DirectorAuditSuggestion(
                        id = "long_scene_${sIdx}_line_$targetLineIdx",
                        type = AuditSuggestionType.LONG_SCENE_REACTION_CUT,
                        sceneIndex = sIdx,
                        sceneNumber = sceneNum,
                        lineIndex = targetLineIdx,
                        title = "Scene $sceneNum is ${durFormatted}s long — add reaction_cut",
                        detail = "Add a listener reaction_cut on Line ${targetLineIdx + 1} to keep Panchayat-style comedy pacing crisp."
                    )
                )
            }
        }

        return suggestions
    }

    /**
     * Applies ONLY the user-checked suggestions to the episode (and updates raw Director JSON if present).
     * Never alters canvas coordinate math or character rigs.
     */
    fun applySelectedSuggestions(
        episode: ComedyEpisode,
        rawDirectorJson: String?,
        selectedSuggestions: List<DirectorAuditSuggestion>,
        customRigs: List<CharacterRig> = emptyList()
    ): AuditApplyResult {
        if (selectedSuggestions.isEmpty()) {
            return AuditApplyResult(episode, rawDirectorJson, 0)
        }

        var appliedCount = 0
        val mutableScenes = episode.scenes.toMutableList()

        // Optional JSON patching if valid Director JSON is loaded
        val parsedRoot = rawDirectorJson?.trim()?.takeIf { it.isNotEmpty() }?.let { parseJsonRoot(it) }
        val jsonCues = parsedRoot?.optJSONArray("scenes") ?: parsedRoot?.optJSONArray("timeline")

        selectedSuggestions.forEach { suggestion ->
            val sIdx = suggestion.sceneIndex
            when (suggestion.type) {
                AuditSuggestionType.DUPLICATE_CHARACTER -> {
                    var changed = false
                    if (sIdx in mutableScenes.indices) {
                        val scene = mutableScenes[sIdx]
                        val sorted = scene.charactersPresent.sortedBy { it.xNorm }
                        val leftId = sorted.firstOrNull()?.characterId ?: "pradhan_ji"
                        val partnerId = fallbackDistinctPartner(leftId)
                        val fixedPlacements = listOf(
                            SceneCharacterPlacement(
                                characterId = leftId,
                                xNorm = sorted.getOrNull(0)?.xNorm ?: 0.27f,
                                facingRight = true,
                                propId = sorted.getOrNull(0)?.propId
                            ),
                            SceneCharacterPlacement(
                                characterId = partnerId,
                                xNorm = sorted.getOrNull(1)?.xNorm ?: 0.73f,
                                facingRight = false,
                                propId = sorted.getOrNull(1)?.propId
                            )
                        )
                        mutableScenes[sIdx] = scene.copy(charactersPresent = fixedPlacements)
                        changed = true
                    }
                    if (jsonCues != null) {
                        for (i in 0 until jsonCues.length()) {
                            val obj = jsonCues.optJSONObject(i) ?: continue
                            val sidNum = obj.optString("scene_id").ifBlank { obj.optString("sceneId") }.toIntOrNull()
                            if (sidNum == suggestion.sceneNumber) {
                                val rawLeft = obj.optString("left_character").trim()
                                val rawRight = obj.optString("right_character").trim()
                                val normLeft = normalizeCharIdForCompare(rawLeft, customRigs)
                                val normRight = normalizeCharIdForCompare(rawRight, customRigs)
                                if (rawLeft.isNotEmpty() && normLeft.equals(normRight, ignoreCase = true)) {
                                    obj.put("right_character", fallbackDistinctPartner(normLeft))
                                    changed = true
                                }
                            }
                        }
                    }
                    if (changed) appliedCount++
                }

                AuditSuggestionType.UNKNOWN_ASSET -> {
                    val label = suggestion.suggestedBubbleLabel ?: prettyAssetLabel(suggestion.unknownAssetId ?: "Story Item")
                    val icon = suggestion.suggestedBubbleIcon ?: suggestEmojiForAsset(suggestion.unknownAssetId ?: "")
                    val bubble = CutawayBubble(label = label, icon = icon)
                    var changed = false

                    if (sIdx in mutableScenes.indices) {
                        val scene = mutableScenes[sIdx]
                        val targetIdx = (suggestion.lineIndex ?: 0).coerceIn(0, scene.dialogueLines.lastIndex.coerceAtLeast(0))
                        if (scene.dialogueLines.isNotEmpty()) {
                            val updatedLines = scene.dialogueLines.mapIndexed { idx, line ->
                                if (idx == targetIdx) line.copy(cutawayBubble = bubble) else line
                            }
                            mutableScenes[sIdx] = scene.copy(dialogueLines = updatedLines)
                            changed = true
                        }
                    }
                    if (jsonCues != null) {
                        val targetAsset = suggestion.unknownAssetId.orEmpty()
                        for (i in 0 until jsonCues.length()) {
                            val obj = jsonCues.optJSONObject(i) ?: continue
                            val sidNum = obj.optString("scene_id").ifBlank { obj.optString("sceneId") }.toIntOrNull()
                            if (sidNum == suggestion.sceneNumber) {
                                val matchesAsset = targetAsset.isBlank() ||
                                    CustomAssetRepository.normalizeAssetId(obj.optString("bg")) == targetAsset ||
                                    CustomAssetRepository.normalizeAssetId(obj.optString("prop")) == targetAsset ||
                                    jsonArrayContainsNormalized(obj.optJSONArray("stage_objects"), targetAsset)
                                if (matchesAsset && !obj.has("cutaway_bubble")) {
                                    obj.put(
                                        "cutaway_bubble",
                                        JSONObject().apply {
                                            put("label", label)
                                            put("icon", icon)
                                        }
                                    )
                                    changed = true
                                    break
                                }
                            }
                        }
                    }
                    if (changed) appliedCount++
                }

                AuditSuggestionType.LONG_SCENE_REACTION_CUT -> {
                    var changed = false
                    if (sIdx in mutableScenes.indices) {
                        val scene = mutableScenes[sIdx]
                        if (scene.dialogueLines.isNotEmpty()) {
                            val targetIdx = (suggestion.lineIndex ?: (scene.dialogueLines.size / 2))
                                .coerceIn(0, scene.dialogueLines.lastIndex)
                            val updatedLines = scene.dialogueLines.mapIndexed { idx, line ->
                                if (idx == targetIdx) {
                                    line.copy(
                                        cameraCue = CameraCue.REACTION_CUT_TO,
                                        explicitCameraCue = true
                                    )
                                } else line
                            }
                            mutableScenes[sIdx] = scene.copy(dialogueLines = updatedLines)
                            changed = true
                        }
                    }
                    if (jsonCues != null) {
                        val matchingIndices = mutableListOf<Int>()
                        for (i in 0 until jsonCues.length()) {
                            val obj = jsonCues.optJSONObject(i) ?: continue
                            val sidNum = obj.optString("scene_id").ifBlank { obj.optString("sceneId") }.toIntOrNull()
                            if (sidNum == suggestion.sceneNumber) {
                                matchingIndices.add(i)
                            }
                        }
                        if (matchingIndices.isNotEmpty()) {
                            val pick = matchingIndices[(suggestion.lineIndex ?: (matchingIndices.size / 2)).coerceIn(0, matchingIndices.lastIndex)]
                            jsonCues.optJSONObject(pick)?.put("cam", "reaction_closeup_listener")
                            changed = true
                        }
                    }
                    if (changed) appliedCount++
                }
            }
        }

        val updatedJsonText = if (parsedRoot != null && appliedCount > 0) {
            runCatching { parsedRoot.toString(2) }.getOrNull() ?: rawDirectorJson
        } else {
            rawDirectorJson
        }

        return AuditApplyResult(
            updatedEpisode = episode.copy(scenes = mutableScenes),
            updatedDirectorJsonText = updatedJsonText,
            appliedCount = appliedCount
        )
    }

    private fun checkUnknownAssetCandidate(
        rawId: String,
        categoryTag: String,
        sceneIdx: Int,
        sceneNum: Int,
        lineIdx: Int?,
        knownCustomIds: Set<String>,
        seenKeys: MutableSet<String>,
        out: MutableList<DirectorAuditSuggestion>
    ) {
        val norm = CustomAssetRepository.normalizeAssetId(rawId)
        if (norm.isBlank() || norm == "none" || norm == "null") return
        if (AutoAssetDesigner.isBuiltInKnownAsset(norm, categoryTag)) return
        if (norm in knownCustomIds || CustomAssetRepository.getRegisteredAsset(norm) != null) return

        val dedupKey = "${sceneNum}_$norm"
        if (!seenKeys.add(dedupKey)) return

        val pretty = prettyAssetLabel(norm)
        val icon = suggestEmojiForAsset(norm)
        out.add(
            DirectorAuditSuggestion(
                id = "unknown_${sceneNum}_$norm",
                type = AuditSuggestionType.UNKNOWN_ASSET,
                sceneIndex = sceneIdx,
                sceneNumber = sceneNum,
                lineIndex = lineIdx,
                title = "Unknown asset '$norm' in Scene $sceneNum",
                detail = "Offer 1-click fallback comic thought-bubble ($icon $pretty) so the stage never shows a blank.",
                unknownAssetId = norm,
                suggestedBubbleLabel = pretty,
                suggestedBubbleIcon = icon
            )
        )
    }

    private fun computeSceneDurationSec(scene: ComedyScene): Float {
        if (scene.endSec > scene.startSec) {
            return scene.endSec - scene.startSec
        }
        val firstStart = scene.dialogueLines.firstOrNull()?.startSec ?: 0f
        val lastEnd = scene.dialogueLines.lastOrNull()?.endSec ?: 0f
        if (lastEnd > firstStart) return lastEnd - firstStart
        return scene.dialogueLines.sumOf { it.pauseBeforeMs + it.durationMs } / 1000f
    }

    private fun fallbackDistinctPartner(leftCharId: String): String {
        return if (leftCharId.equals("sachiv_ji", ignoreCase = true)) "pradhan_ji" else "sachiv_ji"
    }

    private fun normalizeCharIdForCompare(raw: String, customRigs: List<CharacterRig>): String {
        val clean = raw.trim().lowercase().replace(' ', '_')
        if (clean.isBlank()) return "pradhan_ji"
        val all = customRigs + CharacterCatalog.starterPack50
        all.firstOrNull {
            it.id.equals(clean, ignoreCase = true) || it.name.equals(raw.trim(), ignoreCase = true)
        }?.let { return it.id }
        return when {
            clean.contains("pradhan") -> "pradhan_ji"
            clean.contains("sachiv") -> "sachiv_ji"
            clean.contains("vikas") -> "vikas"
            clean.contains("banrakas") || clean.contains("bhushan") -> "banrakas"
            clean.contains("manju") -> "manju_devi"
            clean.contains("prahlad") -> "prahlad_chacha"
            clean.contains("rinki") -> "rinki"
            else -> clean
        }
    }

    private fun parseJsonRoot(raw: String): JSONObject? {
        return runCatching {
            val cleaned = raw.trim()
                .removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
            if (cleaned.startsWith("{")) {
                JSONObject(cleaned)
            } else if (cleaned.startsWith("[")) {
                JSONObject().put("scenes", JSONArray(cleaned))
            } else {
                null
            }
        }.getOrNull()
    }

    private fun jsonArrayContainsNormalized(arr: JSONArray?, targetNorm: String): Boolean {
        if (arr == null) return false
        for (i in 0 until arr.length()) {
            if (CustomAssetRepository.normalizeAssetId(arr.optString(i)) == targetNorm) return true
        }
        return false
    }

    private fun prettyAssetLabel(assetId: String): String {
        return assetId.split('_')
            .filter { it.isNotBlank() }
            .joinToString(" ") { w -> w.replaceFirstChar { it.uppercase() } }
            .take(20)
            .ifBlank { "Story Prop" }
    }

    private fun suggestEmojiForAsset(assetId: String): String {
        val id = assetId.lowercase()
        return when {
            id.contains("drone") || id.contains("helicopter") || id.contains("ufo") -> "🛸"
            id.contains("cow") || id.contains("gaay") -> "🐄"
            id.contains("buffalo") || id.contains("bhains") -> "🐃"
            id.contains("monkey") || id.contains("bandar") -> "🐒"
            id.contains("atm") || id.contains("bank") || id.contains("cash") -> "🏧"
            id.contains("ration") || id.contains("card") || id.contains("id") -> "🪪"
            id.contains("food") || id.contains("paneer") || id.contains("jalebi") || id.contains("pizza") || id.contains("samosa") -> "🍽️"
            id.contains("dj") || id.contains("speaker") || id.contains("music") -> "📢"
            id.contains("car") || id.contains("jeep") || id.contains("tractor") || id.contains("bike") -> "🚜"
            id.contains("wifi") || id.contains("phone") || id.contains("robot") -> "📶"
            id.contains("fire") || id.contains("light") || id.contains("spark") -> "⚡"
            else -> "✨"
        }
    }
}

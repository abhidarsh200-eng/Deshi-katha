package com.example.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Log
import com.example.model.AudioLipSyncAnalysis
import com.example.model.CameraAngleCut
import com.example.model.CharacterAttire
import com.example.model.CustomCastMember
import com.example.model.EditableStageProp
import com.example.model.FacingMode
import com.example.model.IntroConfig
import com.example.model.ManualHandGesture
import com.example.model.RenderQualityPreset
import com.example.model.SceneCameraOverride
import com.example.model.StageAspectPreset
import com.example.model.StageRenderMode
import com.example.model.TitleCardAccentTheme
import com.example.model.VoiceoverTrack
import com.example.viewmodel.InputMode
import com.example.viewmodel.StudioUiState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

private const val PROJECT_DB_TAG = "DeshiKathaProjectDB"

data class RestoredProjectSnapshot(
    val inputMode: InputMode,
    val voiceoverTrack: VoiceoverTrack?,
    val productionDirectorJsonText: String,
    val productionDirectorJsonFileName: String?,
    val fullBuildScript: String,
    val episodeTitle: String,
    val episodeSubtitle: String,
    val youtubeEpisodeMainTitle: String,
    val youtubeTitleSuffix: String?,
    val youtubeDescriptionTemplate: String?,
    val youtubeBaseTagsCsv: String?,
    val thumbnailTitle: String,
    val thumbnailHookText: String,
    val thumbnailSubtext: String,
    val selectedRenderQuality: RenderQualityPreset,
    val stageRenderMode: StageRenderMode,
    val stageAspectPreset: StageAspectPreset = StageAspectPreset.LANDSCAPE_16_9,
    val syncOffsetMs: Long,
    val showSubtitles: Boolean,
    val sfxEnabled: Boolean,
    val smartDirectorModeEnabled: Boolean,
    val introConfig: IntroConfig,
    val hasCustomIntroMusic: Boolean,
    val driveThumbnailBitmap: Bitmap? = null,
    val driveThumbnailFileName: String? = null,
    val driveSyncStatusChipText: String? = null,
    val persistedSceneEdits: Map<Int, PersistedSceneOverride> = emptyMap(),
    val persistedCueEdits: Map<String, PersistedCueOverride> = emptyMap(),
    val savedAtEpochMs: Long
)

data class PersistedSceneOverride(
    val backgroundId: String,
    val cameraOverride: SceneCameraOverride? = null
)

data class PersistedCueOverride(
    val customCast: List<CustomCastMember>? = null,
    val customProps: List<EditableStageProp>? = null,
    val cameraOverride: SceneCameraOverride? = null
)

/**
 * Permanent local project persistence (`DeshiKathaProjectDB`, store: `active_project`)
 * stored under `filesDir/deshi_katha_project_db/active_project/` (never `cacheDir`).
 * Automatically persists uploaded media files (MP4/MP3 voiceover & custom intro music),
 * Director JSON, Director Script, Episode Title/Subtitle, YouTube metadata, and Render Preset
 * across app restarts, and supports clean reset via "Clear Project / New Episode".
 */
class DeshiKathaProjectDB(private val context: Context) {

    private val dbRootDir: File
        get() = File(context.filesDir, "deshi_katha_project_db").apply { mkdirs() }

    private val activeProjectDir: File
        get() = File(dbRootDir, "active_project").apply { mkdirs() }

    private val stateJsonFile: File
        get() = File(activeProjectDir, "project_state.json")

    private val lipSyncBinFile: File
        get() = File(activeProjectDir, "lipsync_analysis.bin")

    private val channelLogoFile: File
        get() = File(activeProjectDir, "channel_logo.png")

    private val driveThumbnailFile: File
        get() = File(activeProjectDir, "drive_thumbnail.png")

    private val ioMutex = Mutex()

    suspend fun saveActiveProject(
        state: StudioUiState,
        isCustomIntroMusic: Boolean
    ) = withContext(Dispatchers.IO) {
        ioMutex.withLock {
            runCatching {
                val dir = activeProjectDir
                val track = state.voiceoverTrack

                // 1. Persist uploaded/extracted voiceover media file into active_project/ (streamed 64KB copy)
                var savedVoiceoverFileName: String? = null
                if (track != null && !track.localAudioFilePath.isNullOrBlank()) {
                    val srcFile = File(track.localAudioFilePath)
                    if (srcFile.exists() && srcFile.length() > 0L) {
                        val ext = srcFile.extension.lowercase().ifBlank { "m4a" }
                        val destName = "voiceover_media.$ext"
                        val destFile = File(dir, destName)
                        if (srcFile.canonicalPath != destFile.canonicalPath) {
                            cleanupMatchingFiles(dir, prefix = "voiceover_media.", keepName = destName)
                            copyFileStreaming(srcFile, destFile)
                        }
                        savedVoiceoverFileName = destName
                        track.lipSyncAnalysis?.let { saveLipSyncAnalysisBinary(it) }
                    }
                } else {
                    cleanupMatchingFiles(dir, prefix = "voiceover_media.", keepName = null)
                    runCatching { lipSyncBinFile.delete() }
                }

                // 2. Persist custom uploaded intro music file into active_project/ (if user uploaded one)
                var savedIntroMusicFileName: String? = null
                val introPath = state.introConfig.introMusicLocalPath
                if (isCustomIntroMusic && !introPath.isNullOrBlank()) {
                    val srcIntro = File(introPath)
                    if (srcIntro.exists() && srcIntro.length() > 0L) {
                        val ext = srcIntro.extension.lowercase().ifBlank { "mp3" }
                        val destName = "intro_music.$ext"
                        val destFile = File(dir, destName)
                        if (srcIntro.canonicalPath != destFile.canonicalPath) {
                            cleanupMatchingFiles(dir, prefix = "intro_music.", keepName = destName)
                            copyFileStreaming(srcIntro, destFile)
                        }
                        savedIntroMusicFileName = destName
                    }
                } else {
                    cleanupMatchingFiles(dir, prefix = "intro_music.", keepName = null)
                }

                // 3. Persist custom replacement channel logo PNG (if uploaded)
                val customLogo = state.introConfig.channelLogoBitmap
                var hasCustomLogo = false
                if (customLogo != null && !customLogo.isRecycled && customLogo.width > 0 && customLogo.height > 0) {
                    if (!channelLogoFile.exists() || channelLogoFile.length() == 0L) {
                        val tmpLogo = File(dir, "channel_logo.png.tmp")
                        FileOutputStream(tmpLogo).use { fos ->
                            customLogo.compress(Bitmap.CompressFormat.PNG, 100, fos)
                        }
                        if (channelLogoFile.exists()) channelLogoFile.delete()
                        tmpLogo.renameTo(channelLogoFile)
                    }
                    hasCustomLogo = channelLogoFile.exists() && channelLogoFile.length() > 0L
                } else {
                    if (channelLogoFile.exists()) channelLogoFile.delete()
                }

                // 4. Persist synced Drive thumbnail PNG (if loaded from Drive)
                val driveThumb = state.driveThumbnailBitmap
                var hasDriveThumb = false
                if (driveThumb != null && !driveThumb.isRecycled && driveThumb.width > 0 && driveThumb.height > 0) {
                    val tmpDriveThumb = File(dir, "drive_thumbnail.png.tmp")
                    FileOutputStream(tmpDriveThumb).use { fos ->
                        driveThumb.compress(Bitmap.CompressFormat.PNG, 95, fos)
                    }
                    if (driveThumbnailFile.exists()) driveThumbnailFile.delete()
                    tmpDriveThumb.renameTo(driveThumbnailFile)
                    hasDriveThumb = driveThumbnailFile.exists() && driveThumbnailFile.length() > 0L
                } else {
                    if (driveThumbnailFile.exists()) driveThumbnailFile.delete()
                }

                val hasMeaningfulData = savedVoiceoverFileName != null ||
                    state.productionDirectorJsonText.isNotBlank() ||
                    state.fullBuildScript.isNotBlank() ||
                    isCustomIntroMusic ||
                    state.youtubeEpisodeMainTitle.isNotBlank() ||
                    state.thumbnailTitle.isNotBlank() ||
                    state.introConfig.titleCardMainTitle.isNotBlank() ||
                    state.episode.scenes.isNotEmpty() ||
                    hasCustomLogo ||
                    hasDriveThumb

                if (!hasMeaningfulData) {
                    if (stateJsonFile.exists()) stateJsonFile.delete()
                    return@runCatching
                }

                val json = JSONObject().apply {
                    put("version", 1)
                    put("savedAtEpochMs", System.currentTimeMillis())
                    put("inputMode", state.inputMode.name)

                    if (track != null && savedVoiceoverFileName != null) {
                        put("voiceover", JSONObject().apply {
                            put("savedFileName", savedVoiceoverFileName)
                            put("displayFileName", track.fileName)
                            put("mimeType", track.mimeType)
                            put("durationMs", track.durationMs)
                            put("byteSize", track.byteSize)
                            put("extractedFromVideo", track.extractedFromVideo)
                            put("amplitudeEnvelope", JSONArray(track.amplitudeEnvelope.map { it.toDouble() }))
                        })
                    }

                    put("productionDirectorJsonText", state.productionDirectorJsonText)
                    put("productionDirectorJsonFileName", state.productionDirectorJsonFileName ?: JSONObject.NULL)
                    put("fullBuildScript", state.fullBuildScript)

                    put("episodeTitle", state.episode.title)
                    put("episodeSubtitle", state.episode.subtitle)
                    put("youtubeEpisodeMainTitle", state.youtubeEpisodeMainTitle)
                    put("youtubeTitleSuffix", state.youtubeTemplate.titleSuffix)
                    put("youtubeDescriptionTemplate", state.youtubeTemplate.descriptionTemplate)
                    put("youtubeBaseTagsCsv", state.youtubeTemplate.baseTagsText)
                    put("thumbnailTitle", state.thumbnailTitle)
                    put("thumbnailHookText", state.episode.youtubeMetadata.thumbnailHookText)
                    put("thumbnailSubtext", state.episode.youtubeMetadata.thumbnailSubtext)
                    put("hasDriveThumb", hasDriveThumb)
                    put("driveThumbnailFileName", state.driveThumbnailFileName ?: JSONObject.NULL)
                    put("driveSyncStatusChipText", state.driveSyncStatusChipText ?: JSONObject.NULL)

                    put("selectedRenderQualityId", state.selectedRenderQuality.id)
                    put("stageRenderModeId", state.stageRenderMode.id)
                    put("stageAspectPresetId", state.stageAspectPreset.id)
                    put("syncOffsetMs", state.syncOffsetMs)
                    put("showSubtitles", state.showSubtitles)
                    put("sfxEnabled", state.sfxEnabled)
                    put("smartDirectorModeEnabled", state.smartDirectorModeEnabled)

                    put("introConfig", JSONObject().apply {
                        put("includeOpeningDisclaimer", state.introConfig.includeOpeningDisclaimer)
                        put("includeTitleCard", state.introConfig.includeTitleCard)
                        put("titleCardPresentsLine", state.introConfig.titleCardPresentsLine)
                        put("titleCardMainTitle", state.introConfig.titleCardMainTitle)
                        put("titleCardSubtitle", state.introConfig.titleCardSubtitle)
                        put("titleCardDurationSec", state.introConfig.titleCardDurationSec.toDouble())
                        put("titleCardAccentTheme", state.introConfig.titleCardAccentTheme.name)
                        put("disclaimerText", state.introConfig.disclaimerText)
                        put("showChannelWatermark", state.introConfig.showChannelWatermark)
                        put("channelWatermarkText", state.introConfig.channelWatermarkText)
                        put("hasCustomLogo", hasCustomLogo)
                        put("hasCustomIntroMusic", isCustomIntroMusic && savedIntroMusicFileName != null)
                        put("introMusicSavedFileName", savedIntroMusicFileName ?: JSONObject.NULL)
                        put("introMusicDisplayFileName", state.introConfig.introMusicFileName ?: JSONObject.NULL)
                        put("introMusicDurationMs", state.introConfig.introMusicDurationMs)
                        put("includeBrandedOutro", state.introConfig.includeBrandedOutro)
                    })

                    // 5. Persist interactive scene/cue edits (Phulera map zone, camera override, customCast, customProps)
                    val sceneOverridesObj = JSONObject()
                    val cueOverridesObj = JSONObject()
                    state.episode.scenes.forEachIndexed { sIdx, sc ->
                        if (sc.backgroundId.isNotBlank() || sc.cameraOverride != null) {
                            sceneOverridesObj.put(sIdx.toString(), JSONObject().apply {
                                put("backgroundId", sc.backgroundId)
                                sc.cameraOverride?.let { camOv ->
                                    put("cameraOverride", serializeCameraOverride(camOv))
                                }
                            })
                        }
                        sc.dialogueLines.forEach { ln ->
                            if (!ln.customCast.isNullOrEmpty() || !ln.customProps.isNullOrEmpty() || ln.cameraOverride != null) {
                                val cueKey = "$sIdx::${ln.id}"
                                cueOverridesObj.put(cueKey, JSONObject().apply {
                                    ln.customCast?.let { castList ->
                                        put("customCast", JSONArray().apply {
                                            castList.forEach { m ->
                                                put(JSONObject().apply {
                                                    put("name", m.name)
                                                    put("x", m.x.toDouble())
                                                    put("z", m.z.toDouble())
                                                    put("yOffset", m.yOffset.toDouble())
                                                    put("facing", m.facing.id)
                                                    put("scale", m.scale.toDouble())
                                                    put("isSitting", m.isSitting)
                                                    put("attire", m.attire.id)
                                                    put("handGesture", m.handGesture.id)
                                                })
                                            }
                                        })
                                    }
                                    ln.customProps?.let { propList ->
                                        put("customProps", JSONArray().apply {
                                            propList.forEach { p ->
                                                put(JSONObject().apply {
                                                    put("id", p.id)
                                                    put("propType", p.propType)
                                                    put("x", p.x.toDouble())
                                                    put("z", p.z.toDouble())
                                                    put("scale", p.scale.toDouble())
                                                })
                                            }
                                        })
                                    }
                                    ln.cameraOverride?.let { camOv ->
                                        put("cameraOverride", serializeCameraOverride(camOv))
                                    }
                                })
                            }
                        }
                    }
                    put("sceneOverrides", sceneOverridesObj)
                    put("cueOverrides", cueOverridesObj)
                }

                val tmpJson = File(dir, "project_state.json.tmp")
                tmpJson.writeText(json.toString(), Charsets.UTF_8)
                if (stateJsonFile.exists()) stateJsonFile.delete()
                if (!tmpJson.renameTo(stateJsonFile)) {
                    stateJsonFile.writeText(json.toString(), Charsets.UTF_8)
                    tmpJson.delete()
                }
            }.onFailure { err ->
                Log.w(PROJECT_DB_TAG, "Failed to auto-save active_project", err)
            }
        }
    }

    suspend fun loadActiveProject(
        reanalyzeAudio: (filePath: String, durationMs: Long) -> AudioLipSyncAnalysis
    ): RestoredProjectSnapshot? = withContext(Dispatchers.IO) {
        ioMutex.withLock {
            runCatching {
                val file = stateJsonFile
                if (!file.exists() || file.length() == 0L) return@withContext null
                val json = JSONObject(file.readText(Charsets.UTF_8))

                val inputMode = runCatching {
                    InputMode.valueOf(json.optString("inputMode", InputMode.MP4_JSON_SCRIPT.name))
                }.getOrDefault(InputMode.MP4_JSON_SCRIPT)

                val voiceObj = json.optJSONObject("voiceover")
                val restoredTrack = if (voiceObj != null) {
                    val savedFileName = voiceObj.optString("savedFileName")
                    val localFile = File(activeProjectDir, savedFileName)
                    if (savedFileName.isNotBlank() && localFile.exists() && localFile.length() > 0L) {
                        val durationMs = voiceObj.optLong("durationMs", 15_000L).coerceAtLeast(1500L)
                        val envArr = voiceObj.optJSONArray("amplitudeEnvelope")
                        val envelope = if (envArr != null) {
                            List(envArr.length()) { idx -> envArr.optDouble(idx, 0.2).toFloat() }
                        } else emptyList()

                        val lipSync = loadLipSyncAnalysisBinary()
                            ?: reanalyzeAudio(localFile.absolutePath, durationMs).also {
                                saveLipSyncAnalysisBinary(it)
                            }

                        VoiceoverTrack(
                            uriString = Uri.fromFile(localFile).toString(),
                            fileName = voiceObj.optString("displayFileName", localFile.name),
                            mimeType = voiceObj.optString("mimeType", "audio/mp4"),
                            durationMs = durationMs,
                            amplitudeEnvelope = envelope,
                            byteSize = localFile.length(),
                            extractedFromVideo = voiceObj.optBoolean("extractedFromVideo", false),
                            localAudioFilePath = localFile.absolutePath,
                            lipSyncAnalysis = lipSync
                        )
                    } else null
                } else null

                val directorJson = json.optString("productionDirectorJsonText", "")
                val directorJsonName = json.optString("productionDirectorJsonFileName", "")
                    .takeIf { it.isNotBlank() && !json.isNull("productionDirectorJsonFileName") }
                val scriptText = json.optString("fullBuildScript", "")

                val introObj = json.optJSONObject("introConfig")
                val hasCustomIntroMusic = introObj?.optBoolean("hasCustomIntroMusic", false) == true
                val savedMusicName = introObj?.optString("introMusicSavedFileName", "")
                    ?.takeIf { it.isNotBlank() && !introObj.isNull("introMusicSavedFileName") }
                val savedMusicFile = savedMusicName?.let { File(activeProjectDir, it) }
                    ?.takeIf { it.exists() && it.length() > 0L }
                val customIntroValid = hasCustomIntroMusic && savedMusicFile != null

                val customLogoBmp = if (introObj?.optBoolean("hasCustomLogo", false) == true && channelLogoFile.exists()) {
                    runCatching { BitmapFactory.decodeFile(channelLogoFile.absolutePath) }.getOrNull()
                } else null

                val defaultIntro = IntroConfig()
                val accentTheme = runCatching {
                    TitleCardAccentTheme.valueOf(
                        introObj?.optString("titleCardAccentTheme", defaultIntro.titleCardAccentTheme.name)
                            ?: defaultIntro.titleCardAccentTheme.name
                    )
                }.getOrDefault(defaultIntro.titleCardAccentTheme)

                val restoredIntro = IntroConfig(
                    includeOpeningDisclaimer = introObj?.optBoolean("includeOpeningDisclaimer", true) ?: true,
                    includeTitleCard = introObj?.optBoolean("includeTitleCard", true) ?: true,
                    titleCardPresentsLine = introObj?.optString("titleCardPresentsLine", defaultIntro.titleCardPresentsLine)
                        ?: defaultIntro.titleCardPresentsLine,
                    titleCardMainTitle = introObj?.optString("titleCardMainTitle", "") ?: "",
                    titleCardSubtitle = introObj?.optString("titleCardSubtitle", defaultIntro.titleCardSubtitle)
                        ?: defaultIntro.titleCardSubtitle,
                    titleCardDurationSec = (introObj?.optDouble("titleCardDurationSec", 3.0) ?: 3.0).toFloat().coerceIn(2f, 6f),
                    titleCardAccentTheme = accentTheme,
                    disclaimerText = introObj?.optString("disclaimerText", defaultIntro.disclaimerText)
                        ?: defaultIntro.disclaimerText,
                    showChannelWatermark = introObj?.optBoolean("showChannelWatermark", true) ?: true,
                    channelWatermarkText = introObj?.optString("channelWatermarkText", defaultIntro.channelWatermarkText)
                        ?: defaultIntro.channelWatermarkText,
                    channelLogoBitmap = customLogoBmp,
                    introMusicFileName = if (customIntroValid) {
                        introObj?.optString("introMusicDisplayFileName", savedMusicFile!!.name)
                    } else null,
                    introMusicLocalPath = if (customIntroValid) savedMusicFile!!.absolutePath else null,
                    introMusicDurationMs = if (customIntroValid) {
                        introObj?.optLong("introMusicDurationMs", 10_000L) ?: 10_000L
                    } else 0L,
                    includeBrandedOutro = introObj?.optBoolean("includeBrandedOutro", true) ?: true
                )

                val renderId = json.optString("selectedRenderQualityId", RenderQualityPreset.YOUTUBE_AUTO_1080.id)
                val renderPreset = RenderQualityPreset.entries.firstOrNull { it.id == renderId }
                    ?: RenderQualityPreset.YOUTUBE_AUTO_1080
                val stageMode = StageRenderMode.fromId(json.optString("stageRenderModeId", StageRenderMode.HYBRID_3D.id))
                val stageAspect = StageAspectPreset.fromId(json.optString("stageAspectPresetId", StageAspectPreset.LANDSCAPE_16_9.id))

                val hasDriveThumb = json.optBoolean("hasDriveThumb", false) && driveThumbnailFile.exists()
                val restoredDriveThumbBmp = if (hasDriveThumb) {
                    runCatching { BitmapFactory.decodeFile(driveThumbnailFile.absolutePath) }.getOrNull()
                } else null
                val restoredDriveThumbName = json.optString("driveThumbnailFileName", "")
                    .takeIf { !json.isNull("driveThumbnailFileName") && it.isNotBlank() }
                val restoredDriveChip = json.optString("driveSyncStatusChipText", "")
                    .takeIf { !json.isNull("driveSyncStatusChipText") && it.isNotBlank() }

                val hasRestorableContent = restoredTrack != null ||
                    directorJson.isNotBlank() ||
                    scriptText.isNotBlank() ||
                    customIntroValid ||
                    json.optString("youtubeEpisodeMainTitle", "").isNotBlank() ||
                    json.optString("thumbnailTitle", "").isNotBlank() ||
                    restoredIntro.titleCardMainTitle.isNotBlank() ||
                    restoredDriveThumbBmp != null

                if (!hasRestorableContent) return@withContext null

                val restoredSceneEdits = mutableMapOf<Int, PersistedSceneOverride>()
                json.optJSONObject("sceneOverrides")?.let { scMapObj ->
                    val keys = scMapObj.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        val idx = k.toIntOrNull() ?: continue
                        val obj = scMapObj.optJSONObject(k) ?: continue
                        val bgId = obj.optString("backgroundId", "").trim()
                        val camOv = obj.optJSONObject("cameraOverride")?.let { c ->
                            deserializeCameraOverride(c, bgId.ifBlank { "panchayat_bhawan" })
                        }
                        if (bgId.isNotBlank() || camOv != null) {
                            restoredSceneEdits[idx] = PersistedSceneOverride(bgId, camOv)
                        }
                    }
                }
                val restoredCueEdits = mutableMapOf<String, PersistedCueOverride>()
                json.optJSONObject("cueOverrides")?.let { cueMapObj ->
                    val keys = cueMapObj.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        val obj = cueMapObj.optJSONObject(k) ?: continue
                        val castArr = obj.optJSONArray("customCast")
                        val castList = if (castArr != null) {
                            buildList {
                                for (i in 0 until castArr.length()) {
                                    val m = castArr.optJSONObject(i) ?: continue
                                    val name = m.optString("name", "").trim()
                                    if (name.isBlank()) continue
                                    add(
                                        CustomCastMember(
                                            name = name,
                                            x = m.optDouble("x", 0.0).toFloat(),
                                            z = m.optDouble("z", 2.2).toFloat(),
                                            facing = FacingMode.fromStringOrNull(m.optString("facing", "camera")) ?: FacingMode.CAMERA,
                                            scale = m.optDouble("scale", 1.0).toFloat().coerceIn(0.6f, 1.4f),
                                            isSitting = m.optBoolean("isSitting", false),
                                            attire = CharacterAttire.fromId(m.optString("attire", "default")),
                                            handGesture = ManualHandGesture.fromId(m.optString("handGesture", "idle_still")),
                                            yOffset = m.optDouble("yOffset", 0.0).toFloat().coerceIn(-0.4f, 4.5f)
                                        )
                                    )
                                }
                            }.takeIf { it.isNotEmpty() }
                        } else null
                        val propArr = obj.optJSONArray("customProps")
                        val propList = if (propArr != null) {
                            buildList<EditableStageProp> {
                                for (i in 0 until propArr.length()) {
                                    val p = propArr.optJSONObject(i) ?: continue
                                    val pid = p.optString("id", "").trim()
                                    val pType = p.optString("propType", "").trim()
                                    if (pid.isBlank() || pType.isBlank()) continue
                                    add(
                                        EditableStageProp(
                                            id = pid,
                                            propType = pType,
                                            x = p.optDouble("x", 0.0).toFloat(),
                                            z = p.optDouble("z", 3.2).toFloat(),
                                            scale = p.optDouble("scale", 1.0).toFloat().coerceIn(0.5f, 1.8f)
                                        )
                                    )
                                }
                            }
                        } else null
                        val camOv = obj.optJSONObject("cameraOverride")?.let { c ->
                            deserializeCameraOverride(c, "panchayat_bhawan")
                        }
                        if (castList != null || propList != null || camOv != null) {
                            restoredCueEdits[k] = PersistedCueOverride(castList, propList, camOv)
                        }
                    }
                }

                RestoredProjectSnapshot(
                    inputMode = inputMode,
                    voiceoverTrack = restoredTrack,
                    productionDirectorJsonText = directorJson,
                    productionDirectorJsonFileName = directorJsonName,
                    fullBuildScript = scriptText,
                    episodeTitle = json.optString("episodeTitle", ""),
                    episodeSubtitle = json.optString("episodeSubtitle", ""),
                    youtubeEpisodeMainTitle = json.optString("youtubeEpisodeMainTitle", ""),
                    youtubeTitleSuffix = json.optString("youtubeTitleSuffix", "")
                        .takeIf { !json.isNull("youtubeTitleSuffix") && it.isNotBlank() },
                    youtubeDescriptionTemplate = json.optString("youtubeDescriptionTemplate", "")
                        .takeIf { !json.isNull("youtubeDescriptionTemplate") && it.isNotBlank() },
                    youtubeBaseTagsCsv = json.optString("youtubeBaseTagsCsv", "")
                        .takeIf { !json.isNull("youtubeBaseTagsCsv") && it.isNotBlank() },
                    thumbnailTitle = json.optString("thumbnailTitle", ""),
                    thumbnailHookText = json.optString("thumbnailHookText", ""),
                    thumbnailSubtext = json.optString("thumbnailSubtext", ""),
                    selectedRenderQuality = renderPreset,
                    stageRenderMode = stageMode,
                    stageAspectPreset = stageAspect,
                    syncOffsetMs = json.optLong("syncOffsetMs", 0L),
                    showSubtitles = json.optBoolean("showSubtitles", true),
                    sfxEnabled = json.optBoolean("sfxEnabled", true),
                    smartDirectorModeEnabled = json.optBoolean("smartDirectorModeEnabled", false),
                    introConfig = restoredIntro,
                    hasCustomIntroMusic = customIntroValid,
                    driveThumbnailBitmap = restoredDriveThumbBmp,
                    driveThumbnailFileName = restoredDriveThumbName,
                    driveSyncStatusChipText = restoredDriveChip,
                    persistedSceneEdits = restoredSceneEdits,
                    persistedCueEdits = restoredCueEdits,
                    savedAtEpochMs = json.optLong("savedAtEpochMs", 0L)
                )
            }.onFailure { err ->
                Log.w(PROJECT_DB_TAG, "Failed to restore active_project", err)
            }.getOrNull()
        }
    }

    suspend fun clearActiveProject() = withContext(Dispatchers.IO) {
        ioMutex.withLock {
            runCatching {
                activeProjectDir.listFiles()?.forEach { child ->
                    runCatching { child.deleteRecursively() }
                }
            }
        }
    }

    private fun saveLipSyncAnalysisBinary(analysis: AudioLipSyncAnalysis) {
        val tmp = File(activeProjectDir, "lipsync_analysis.bin.tmp")
        DataOutputStream(BufferedOutputStream(FileOutputStream(tmp), 32 * 1024)).use { out ->
            out.writeInt(1)
            out.writeInt(analysis.frameStepMs)
            out.writeFloat(analysis.silenceThreshold)
            out.writeInt(analysis.rmsLevels.size)
            for (v in analysis.rmsLevels) out.writeFloat(v)
            out.writeInt(analysis.pitchBrightLevels.size)
            for (v in analysis.pitchBrightLevels) out.writeFloat(v)
            out.writeInt(analysis.pitchHzLevels.size)
            for (v in analysis.pitchHzLevels) out.writeFloat(v)
        }
        if (lipSyncBinFile.exists()) lipSyncBinFile.delete()
        tmp.renameTo(lipSyncBinFile)
    }

    private fun loadLipSyncAnalysisBinary(): AudioLipSyncAnalysis? {
        if (!lipSyncBinFile.exists() || lipSyncBinFile.length() == 0L) return null
        return runCatching {
            DataInputStream(BufferedInputStream(FileInputStream(lipSyncBinFile), 32 * 1024)).use { inp ->
                val ver = inp.readInt()
                if (ver != 1) return null
                val frameStep = inp.readInt().coerceIn(5, 200)
                val threshold = inp.readFloat()
                val rmsCount = inp.readInt().coerceIn(0, 200_000)
                val rms = FloatArray(rmsCount) { inp.readFloat() }
                val brightCount = inp.readInt().coerceIn(0, 200_000)
                val bright = FloatArray(brightCount) { inp.readFloat() }
                val pitchCount = inp.readInt().coerceIn(0, 200_000)
                val pitch = FloatArray(pitchCount) { inp.readFloat() }
                AudioLipSyncAnalysis(
                    frameStepMs = frameStep,
                    rmsLevels = rms,
                    pitchBrightLevels = bright,
                    pitchHzLevels = pitch,
                    silenceThreshold = threshold
                )
            }
        }.getOrNull()
    }

    private fun copyFileStreaming(src: File, dst: File) {
        val tmp = File(dst.parentFile, "${dst.name}.tmp")
        BufferedInputStream(FileInputStream(src), 64 * 1024).use { input ->
            BufferedOutputStream(FileOutputStream(tmp), 64 * 1024).use { output ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val read = input.read(buf)
                    if (read <= 0) break
                    output.write(buf, 0, read)
                }
            }
        }
        if (dst.exists()) dst.delete()
        if (!tmp.renameTo(dst)) {
            src.copyTo(dst, overwrite = true)
            tmp.delete()
        }
    }

    private fun serializeCameraOverride(camOv: SceneCameraOverride): JSONObject = JSONObject().apply {
        put("zoneId", camOv.zoneId)
        put("orbitYawDeg", camOv.orbitYawDeg.toDouble())
        put("orbitPitchDeg", camOv.orbitPitchDeg.toDouble())
        put("distanceZ", camOv.distanceZ.toDouble())
        put("fovDeg", camOv.fovDeg.toDouble())
        camOv.posX?.let { put("posX", it.toDouble()) }
        camOv.posY?.let { put("posY", it.toDouble()) }
        camOv.posZ?.let { put("posZ", it.toDouble()) }
        camOv.targetX?.let { put("targetX", it.toDouble()) }
        camOv.targetY?.let { put("targetY", it.toDouble()) }
        camOv.targetZ?.let { put("targetZ", it.toDouble()) }
        if (camOv.angleCuts.isNotEmpty()) {
            put("angleCuts", JSONArray().apply {
                camOv.angleCuts.forEach { cut ->
                    put(JSONObject().apply {
                        put("id", cut.id)
                        put("timestampSec", cut.timestampSec.toDouble())
                        put("label", cut.label)
                        put("zoneId", cut.zoneId)
                        put("posX", cut.posX.toDouble())
                        put("posY", cut.posY.toDouble())
                        put("posZ", cut.posZ.toDouble())
                        put("targetX", cut.targetX.toDouble())
                        put("targetY", cut.targetY.toDouble())
                        put("targetZ", cut.targetZ.toDouble())
                        put("fovDeg", cut.fovDeg.toDouble())
                        put("orbitYawDeg", cut.orbitYawDeg.toDouble())
                        put("orbitPitchDeg", cut.orbitPitchDeg.toDouble())
                        put("distanceZ", cut.distanceZ.toDouble())
                    })
                }
            })
        }
    }

    private fun deserializeCameraOverride(c: JSONObject, fallbackZoneId: String): SceneCameraOverride {
        val cutsArr = c.optJSONArray("angleCuts")
        val cuts = buildList {
            if (cutsArr != null) {
                for (i in 0 until cutsArr.length()) {
                    val item = cutsArr.optJSONObject(i) ?: continue
                    add(
                        CameraAngleCut(
                            id = item.optString("id", "cut_${i + 1}"),
                            timestampSec = item.optDouble("timestampSec", 0.0).toFloat().coerceAtLeast(0f),
                            label = item.optString("label", "Angle ${i + 1}"),
                            zoneId = item.optString("zoneId", fallbackZoneId),
                            posX = item.optDouble("posX", 0.0).toFloat(),
                            posY = item.optDouble("posY", 2.4).toFloat(),
                            posZ = item.optDouble("posZ", -6.2).toFloat(),
                            targetX = item.optDouble("targetX", 0.0).toFloat(),
                            targetY = item.optDouble("targetY", 2.0).toFloat(),
                            targetZ = item.optDouble("targetZ", 2.2).toFloat(),
                            fovDeg = item.optDouble("fovDeg", 48.0).toFloat().coerceIn(28f, 70f),
                            orbitYawDeg = item.optDouble("orbitYawDeg", 0.0).toFloat(),
                            orbitPitchDeg = item.optDouble("orbitPitchDeg", 8.0).toFloat(),
                            distanceZ = item.optDouble("distanceZ", 8.4).toFloat().coerceIn(3.0f, 30.0f)
                        )
                    )
                }
            }
        }
        return SceneCameraOverride(
            zoneId = c.optString("zoneId", fallbackZoneId),
            orbitYawDeg = c.optDouble("orbitYawDeg", 0.0).toFloat(),
            orbitPitchDeg = c.optDouble("orbitPitchDeg", 8.0).toFloat(),
            distanceZ = c.optDouble("distanceZ", 8.4).toFloat().coerceIn(3.0f, 30.0f),
            posX = if (c.has("posX") && !c.isNull("posX")) c.optDouble("posX").toFloat() else null,
            posY = if (c.has("posY") && !c.isNull("posY")) c.optDouble("posY").toFloat() else null,
            posZ = if (c.has("posZ") && !c.isNull("posZ")) c.optDouble("posZ").toFloat() else null,
            targetX = if (c.has("targetX") && !c.isNull("targetX")) c.optDouble("targetX").toFloat() else null,
            targetY = if (c.has("targetY") && !c.isNull("targetY")) c.optDouble("targetY").toFloat() else null,
            targetZ = if (c.has("targetZ") && !c.isNull("targetZ")) c.optDouble("targetZ").toFloat() else null,
            fovDeg = c.optDouble("fovDeg", 48.0).toFloat().coerceIn(28f, 70f),
            angleCuts = cuts
        )
    }

    private fun cleanupMatchingFiles(dir: File, prefix: String, keepName: String?) {
        dir.listFiles()?.forEach { file ->
            if (file.name.startsWith(prefix) && file.name != keepName) {
                runCatching { file.delete() }
            }
        }
    }
}

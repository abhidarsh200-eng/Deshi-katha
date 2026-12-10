package com.example.engine

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.media.MediaPlayer
import android.net.Uri
import android.speech.tts.TextToSpeech
import android.util.Log
import com.example.model.AudioLipSyncAnalysis
import com.example.model.CameraCue
import com.example.model.CharacterAction
import com.example.model.CharacterRig
import com.example.model.ComedyEpisode
import com.example.model.ComedyScene
import com.example.model.DialogueLine
import com.example.model.Emotion
import com.example.model.LightingMode
import com.example.model.MouthShape
import com.example.model.SceneCharacterPlacement
import com.example.model.VoiceoverTrack
import com.example.model.YouTubeMetadata
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.ZipInputStream
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt

private const val TAG = "AudioLipSyncEngine"
private const val SFX_SAMPLE_RATE = 22050

class AudioAndLipSyncEngine(private val context: Context) {

    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var voiceoverPlayer: MediaPlayer? = null
    private var introMusicPlayer: MediaPlayer? = null
    private var outroMusicPlayer: MediaPlayer? = null
    @Volatile
    private var voiceoverCompleted: Boolean = false
    private val sfxScope = CoroutineScope(Dispatchers.IO)
    private val sfxPcmCache = ConcurrentHashMap<String, ShortArray>()

    init {
        try {
            tts = TextToSpeech(context.applicationContext) { status ->
                if (status == TextToSpeech.SUCCESS) {
                    val indianHindi = Locale("hi", "IN")
                    val indianEng = Locale("en", "IN")
                    val res = tts?.setLanguage(indianHindi)
                    if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) {
                        val resEn = tts?.setLanguage(indianEng)
                        if (resEn == TextToSpeech.LANG_MISSING_DATA || resEn == TextToSpeech.LANG_NOT_SUPPORTED) {
                            tts?.setLanguage(Locale.US)
                        }
                    }
                    ttsReady = true
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "TTS initialization skipped or unavailable", e)
        }
    }

    fun speakCharacterLine(text: String, rig: CharacterRig) {
        if (!ttsReady || text.isBlank()) return
        try {
            tts?.setPitch(rig.voicePitch.coerceIn(0.65f, 1.55f))
            tts?.setSpeechRate(rig.voiceRate.coerceIn(0.75f, 1.35f))
            tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "line_${System.currentTimeMillis()}")
        } catch (e: Exception) {
            Log.w(TAG, "TTS speak failed", e)
        }
    }

    fun stopSpeech() {
        runCatching { tts?.stop() }
    }

    /**
     * Master-clock Voiceover playback:
     * Exposes exact MediaPlayer.currentPosition as the SINGLE master clock for the animation loop!
     * Prefers direct localFilePath (100% reliable across Android versions) with Uri fallback.
     */
    fun playVoiceover(
        uri: Uri,
        localFilePath: String? = null,
        seekMs: Int = 0,
        onCompleted: () -> Unit = {}
    ) {
        stopVoiceover()
        voiceoverCompleted = false
        try {
            voiceoverPlayer = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                val localFile = localFilePath?.takeIf { it.isNotBlank() }?.let { File(it) }
                if (localFile != null && localFile.exists() && localFile.length() > 0L) {
                    setDataSource(localFile.absolutePath)
                } else {
                    setDataSource(context, uri)
                }
                setOnErrorListener { _, what, extra ->
                    Log.e(TAG, "MediaPlayer error what=$what extra=$extra")
                    false
                }
                setOnCompletionListener {
                    voiceoverCompleted = true
                    onCompleted()
                }
                prepare()
                if (seekMs in 0 until duration) {
                    seekTo(seekMs)
                }
                start()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Voiceover playback failed", e)
        }
    }

    fun seekVoiceover(ms: Int) {
        runCatching {
            val player = voiceoverPlayer ?: return
            if (ms in 0..player.duration) {
                player.seekTo(ms)
            }
        }
    }

    /**
     * Returns exact hardware audio clock position in ms when voiceover is active.
     */
    fun getVoiceoverPositionMs(): Long? {
        val player = voiceoverPlayer ?: return null
        return runCatching {
            if (player.isPlaying) player.currentPosition.toLong() else null
        }.getOrNull()
    }

    fun isVoiceoverCompleted(): Boolean = voiceoverCompleted

    fun stopVoiceover() {
        voiceoverCompleted = false
        runCatching {
            voiceoverPlayer?.stop()
            voiceoverPlayer?.release()
            voiceoverPlayer = null
        }
    }

    /**
     * Copies a user-selected Intro Theme Music file (.mp3 / .wav / .m4a / .ogg / .mp4) into app cache
     * and returns Pair(localFilePath, durationMs). Works natively for MP4 music videos as well!
     */
    fun importIntroMusicFile(uri: Uri, fileName: String): Pair<String, Long> {
        val ext = fileName.substringAfterLast('.', "mp3").lowercase().ifBlank { "mp3" }
        val dir = File(context.cacheDir, "intro_music").apply { mkdirs() }
        val outFile = File(dir, "intro_theme_${System.currentTimeMillis()}.$ext")
        context.contentResolver.openInputStream(uri)?.use { input ->
            FileOutputStream(outFile).use { output -> input.copyTo(output) }
        } ?: throw IllegalStateException("Could not open selected intro music file.")

        var durationMs = 10_000L
        runCatching {
            val retriever = MediaMetadataRetriever()
            retriever.setDataSource(outFile.absolutePath)
            durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull()
                ?.coerceAtLeast(1_000L) ?: 10_000L
            retriever.release()
        }
        return outFile.absolutePath to durationMs
    }

    /**
     * Loads a bundled intro theme from assets/intro_theme.(mp4|m4a|mp3|wav) if present,
     * otherwise generates a cheerful Panchayat-style village flute, guitar & dholak 10s intro theme WAV
     * inspired by "Sunlight on the Village Square" so episodes always have warm intro music ready!
     */
    fun ensureDefaultIntroThemeFile(): Triple<String, String, Long> {
        val dir = File(context.cacheDir, "intro_music").apply { mkdirs() }

        // Check if a bundled intro_theme file is present in app/src/main/assets/
        val assetCandidates = listOf("intro_theme.mp3", "intro_theme.mp4", "intro_theme.m4a", "intro_theme.wav")
        for (assetName in assetCandidates) {
            val copied = runCatching {
                val outFile = File(dir, "bundled_v2_$assetName")
                if (!outFile.exists() || outFile.length() == 0L) {
                    context.assets.open(assetName).use { input ->
                        FileOutputStream(outFile).use { output -> input.copyTo(output) }
                    }
                }
                var dur = 10_000L
                runCatching {
                    val r = MediaMetadataRetriever()
                    r.setDataSource(outFile.absolutePath)
                    dur = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()?.coerceAtLeast(2_000L) ?: 10_000L
                    r.release()
                }
                val displayLabel = if (assetName == "intro_theme.mp3") {
                    "Desi Katha Theme (Instrumental MP3)"
                } else {
                    "Desi Katha Theme ($assetName)"
                }
                Triple(displayLabel, outFile.absolutePath, dur)
            }.getOrNull()
            if (copied != null) return copied
        }

        // Fallback: synthesize a crisp 10s warm village bansuri flute + acoustic guitar + dholak theme WAV
        val synthFile = File(dir, "village_square_default_intro.wav")
        if (!synthFile.exists() || synthFile.length() < 10_000L) {
            val sr = SFX_SAMPLE_RATE
            val durationSec = 10.0f
            val totalSamples = (sr * durationSec).toInt()
            val pcm = ShortArray(totalSamples)

            // D Major pentatonic / Bilawal joyful village melody (D5, E5, F#5, A5, B5, D6)
            val fluteMelodyHz = floatArrayOf(
                587.33f, 659.25f, 739.99f, 880.00f,
                739.99f, 659.25f, 587.33f, 739.99f,
                880.00f, 987.77f, 880.00f, 739.99f,
                659.25f, 739.99f, 587.33f, 587.33f,
                587.33f, 739.99f, 880.00f, 1174.66f
            )
            // Warm guitar chord roots alternating D3 -> A2 -> G2 -> A2
            val bassRootsHz = floatArrayOf(146.83f, 146.83f, 110.00f, 110.00f, 98.00f, 98.00f, 110.00f, 146.83f)
            val beatDur = 0.50f // 120 BPM cheerful village pulse

            for (i in 0 until totalSamples) {
                val t = i.toFloat() / sr
                val beatPos = t / beatDur
                val beatIdx = beatPos.toInt()
                val beatFrac = beatPos - beatIdx

                // 1. Acoustic guitar fingerpick strum (warm harmonic pluck every half-beat)
                val strumPos = (t / (beatDur * 0.5f))
                val strumFrac = strumPos - strumPos.toInt()
                val rootHz = bassRootsHz[(beatIdx / 2) % bassRootsHz.size]
                val fifthHz = rootHz * 1.498f
                val thirdHz = rootHz * 1.26f
                val guitarEnv = exp(-strumFrac * 5.2f)
                val guitar = (
                    0.50f * sin(2.0 * PI * rootHz * t) +
                        0.32f * sin(2.0 * PI * fifthHz * t) +
                        0.22f * sin(2.0 * PI * thirdHz * t) +
                        0.12f * sin(2.0 * PI * rootHz * 2.0 * t)
                    ).toFloat() * guitarEnv * 0.24f

                // 2. Dholak / Tabla rhythmic thump & crisp slap (enters gently at 0.5s)
                val dholak = if (t >= 0.5f) {
                    val isDownbeat = (beatIdx % 2 == 0)
                    val drumEnv = exp(-beatFrac * (if (isDownbeat) 11f else 18f))
                    val drumFreq = if (isDownbeat) (108f + 52f * exp(-beatFrac * 18f)) else 285f
                    sin(2.0 * PI * drumFreq * t).toFloat() * drumEnv * (if (isDownbeat) 0.22f else 0.11f)
                } else 0f

                // 3. Cheerful Bansuri Flute melody (enters at 2.0s like Sunlight on the Village Square!)
                val flute = if (t >= 2.0f) {
                    val fluteTime = t - 2.0f
                    val noteIdx = ((fluteTime / 0.40f).toInt()) % fluteMelodyHz.size
                    val noteFrac = (fluteTime % 0.40f) / 0.40f
                    val fHz = fluteMelodyHz[noteIdx]
                    val vibrato = 1f + 0.008f * sin(2.0 * PI * 5.8 * t).toFloat()
                    val noteAttack = (noteFrac / 0.14f).coerceIn(0f, 1f)
                    val noteRelease = ((1f - noteFrac) / 0.18f).coerceIn(0f, 1f)
                    val env = noteAttack * noteRelease
                    val breathy = (
                        0.78f * sin(2.0 * PI * fHz * vibrato * t) +
                            0.18f * sin(2.0 * PI * fHz * 2.0 * vibrato * t) +
                            0.05f * sin(2.0 * PI * fHz * 3.0 * t)
                        ).toFloat()
                    breathy * env * 0.34f
                } else 0f

                // Gentle master fade-in at 0..0.35s and soft tail fade-out at 9.2..10.0s
                val masterIn = (t / 0.35f).coerceIn(0f, 1f)
                val masterOut = ((durationSec - t) / 0.8f).coerceIn(0f, 1f)
                val sample = ((guitar + dholak + flute) * masterIn * masterOut).coerceIn(-0.95f, 0.95f)
                pcm[i] = (sample * Short.MAX_VALUE).toInt().toShort()
            }
            writePcm16MonoWav(synthFile, pcm, sr)
        }
        return Triple("Village Square Theme (Default)", synthFile.absolutePath, 10_000L)
    }

    private fun writePcm16MonoWav(outFile: File, pcm: ShortArray, sampleRate: Int) {
        val dataSize = pcm.size * 2
        val byteRate = sampleRate * 2
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray(Charsets.US_ASCII))
            putInt(36 + dataSize)
            put("WAVE".toByteArray(Charsets.US_ASCII))
            put("fmt ".toByteArray(Charsets.US_ASCII))
            putInt(16)
            putShort(1) // PCM
            putShort(1) // Mono
            putInt(sampleRate)
            putInt(byteRate)
            putShort(2) // Block align
            putShort(16) // Bits per sample
            put("data".toByteArray(Charsets.US_ASCII))
            putInt(dataSize)
        }
        val body = ByteBuffer.allocate(dataSize).order(ByteOrder.LITTLE_ENDIAN)
        pcm.forEach { body.putShort(it) }
        FileOutputStream(outFile).use { fos ->
            fos.write(header.array())
            fos.write(body.array())
        }
    }

    /**
     * Plays the Intro Theme Music from seekMs with initialVolume (0f..1f).
     * Volume is smoothly faded out linearly over 1.5s via setIntroMusicVolume() as Scene 1 starts.
     */
    fun playIntroMusic(localFilePath: String, seekMs: Int = 0, initialVolume: Float = 1f) {
        stopIntroMusic()
        val file = File(localFilePath)
        if (!file.exists() || file.length() == 0L) return
        try {
            val vol = initialVolume.coerceIn(0f, 1f)
            introMusicPlayer = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                setDataSource(file.absolutePath)
                setVolume(vol, vol)
                setOnCompletionListener {
                    stopIntroMusic()
                }
                prepare()
                if (seekMs in 0 until duration) {
                    seekTo(seekMs)
                }
                start()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Intro theme music playback failed", e)
        }
    }

    fun setIntroMusicVolume(volume: Float) {
        val v = volume.coerceIn(0f, 1f)
        runCatching {
            introMusicPlayer?.setVolume(v, v)
        }
    }

    fun isIntroMusicPlaying(): Boolean {
        return runCatching { introMusicPlayer?.isPlaying == true }.getOrDefault(false)
    }

    fun stopIntroMusic() {
        runCatching {
            introMusicPlayer?.stop()
            introMusicPlayer?.release()
            introMusicPlayer = null
        }
    }

    /**
     * Prepares a 5.0-second 48kHz Stereo WAV clip (`outro_music_clip.wav`) with smooth 0.4s fade-in and
     * 0.8s fade-out for automatic Outro playback & MP4 export.
     * Uses the loaded episode track's 0.0s..5.0s opening if it contains musical audio (not speech dialogue),
     * otherwise cleanly falls back to the loaded/default Intro Theme Music.
     */
    suspend fun prepareOutroMusicClipWav(
        voiceoverPath: String?,
        lipSyncAnalysis: AudioLipSyncAnalysis?,
        introMusicPath: String?
    ): String = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "intro_music").apply { mkdirs() }
        val outWav = File(dir, "outro_music_clip.wav")

        val fallbackMusicPath = introMusicPath
            ?.takeIf { it.isNotBlank() && File(it).exists() && File(it).length() > 44L }
            ?: ensureDefaultIntroThemeFile().second

        val voiceFile = voiceoverPath?.takeIf { it.isNotBlank() }?.let { File(it) }
        val shouldTryVoiceOpening = if (voiceFile != null && voiceFile.exists() && voiceFile.length() > 1024L) {
            if (lipSyncAnalysis != null && lipSyncAnalysis.rmsLevels.isNotEmpty()) {
                val stepMs = lipSyncAnalysis.frameStepMs.coerceAtLeast(10)
                val maxIdx = (2500 / stepMs).coerceIn(0, lipSyncAnalysis.rmsLevels.lastIndex)
                val windowSize = (maxIdx + 1).coerceAtLeast(1)
                var voicedCount = 0
                var activeEnergyCount = 0
                for (i in 0..maxIdx) {
                    val rms = lipSyncAnalysis.rmsLevels[i]
                    val f0 = lipSyncAnalysis.pitchHzLevels.getOrElse(i) { 0f }
                    if (rms >= lipSyncAnalysis.silenceThreshold * 1.15f) {
                        activeEnergyCount++
                        if (f0 in 75f..360f) voicedCount++
                    }
                }
                val speechRatio = voicedCount.toFloat() / windowSize.toFloat()
                // Only use episode opening if it has audible signal AND isn't immediate spoken dialogue
                activeEnergyCount >= 6 && speechRatio < 0.25f
            } else {
                false
            }
        } else {
            false
        }

        val targetRate = 48_000
        val clipMaxFrames = 5L * targetRate // 5.0 seconds = 240,000 stereo frames
        val bytesPerStereoFrame = 4

        fun decodeSliceToBytes(srcPath: String): Pair<ByteArray, Int>? {
            val tempPcm = File.createTempFile("outro_slice_", ".pcm", dir)
            return try {
                var decodedFrames = 0L
                RandomAccessFile(tempPcm, "rw").use { raf ->
                    raf.setLength(clipMaxFrames * bytesPerStereoFrame)
                    decodedFrames = VideoExporter.decodeAudioToPcm48kStereoFile(
                        srcPath = srcPath,
                        destRaf = raf,
                        destStartFrame = 0L,
                        maxDestFrames = clipMaxFrames
                    )
                }
                val usableFrames = decodedFrames.toInt().coerceIn(0, clipMaxFrames.toInt())
                if (usableFrames < targetRate / 2) return null
                val rawBytes = ByteArray(usableFrames * bytesPerStereoFrame)
                RandomAccessFile(tempPcm, "r").use { raf ->
                    raf.readFully(rawBytes)
                }
                val bb = ByteBuffer.wrap(rawBytes).order(ByteOrder.LITTLE_ENDIAN)
                // Verify opening 2.5s actually has audible non-silent signal
                val checkFrames = minOf(usableFrames, (2.5f * targetRate).toInt())
                var peak = 0
                var i = 0
                while (i < checkFrames) {
                    val l = abs(bb.getShort(i * 4).toInt())
                    val r = abs(bb.getShort(i * 4 + 2).toInt())
                    if (l > peak) peak = l
                    if (r > peak) peak = r
                    i += 8
                }
                if (peak < 260) null else rawBytes to usableFrames
            } catch (e: Exception) {
                Log.w(TAG, "Outro slice decode failed for $srcPath", e)
                null
            } finally {
                runCatching { tempPcm.delete() }
            }
        }

        val chosenSlice = (if (shouldTryVoiceOpening) decodeSliceToBytes(voiceFile!!.absolutePath) else null)
            ?: decodeSliceToBytes(fallbackMusicPath)

        if (chosenSlice != null) {
            val (rawBytes, frameCount) = chosenSlice
            val bb = ByteBuffer.wrap(rawBytes).order(ByteOrder.LITTLE_ENDIAN)
            val fadeInFrames = (0.4f * targetRate).toInt().coerceAtLeast(1)
            val fadeOutFrames = (0.8f * targetRate).toInt().coerceAtLeast(1)

            for (f in 0 until frameCount) {
                val gainIn = if (f < fadeInFrames) f.toFloat() / fadeInFrames.toFloat() else 1f
                val framesFromEnd = frameCount - 1 - f
                val gainOut = if (framesFromEnd < fadeOutFrames) framesFromEnd.toFloat() / fadeOutFrames.toFloat() else 1f
                val env = minOf(gainIn, gainOut).coerceIn(0f, 1f) * 0.92f
                val off = f * 4
                val l = (bb.getShort(off).toInt() * env).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
                val r = (bb.getShort(off + 2).toInt() * env).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
                bb.putShort(off, l)
                bb.putShort(off + 2, r)
            }
            writePcm16StereoWav(outWav, rawBytes, targetRate)
        } else {
            // Ultimate safety fallback: copy fallbackMusicPath if PCM decode somehow failed
            File(fallbackMusicPath).copyTo(outWav, overwrite = true)
        }
        outWav.absolutePath
    }

    private fun writePcm16StereoWav(outFile: File, pcmStereoBytes: ByteArray, sampleRate: Int) {
        val dataSize = pcmStereoBytes.size
        val byteRate = sampleRate * 4
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray(Charsets.US_ASCII))
            putInt(36 + dataSize)
            put("WAVE".toByteArray(Charsets.US_ASCII))
            put("fmt ".toByteArray(Charsets.US_ASCII))
            putInt(16)
            putShort(1) // PCM
            putShort(2) // Stereo
            putInt(sampleRate)
            putInt(byteRate)
            putShort(4) // Block align (2 channels * 2 bytes)
            putShort(16) // Bits per sample
            put("data".toByteArray(Charsets.US_ASCII))
            putInt(dataSize)
        }
        FileOutputStream(outFile).use { fos ->
            fos.write(header.array())
            fos.write(pcmStereoBytes)
        }
    }

    fun playOutroMusic(localFilePath: String, seekMs: Int = 0, initialVolume: Float = 0.9f) {
        stopOutroMusic()
        val file = File(localFilePath)
        if (!file.exists() || file.length() == 0L) return
        try {
            val vol = initialVolume.coerceIn(0f, 1f)
            outroMusicPlayer = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                setDataSource(file.absolutePath)
                setVolume(vol, vol)
                setOnCompletionListener {
                    stopOutroMusic()
                }
                prepare()
                if (seekMs in 0 until duration) {
                    seekTo(seekMs)
                }
                start()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Outro music playback failed", e)
        }
    }

    fun isOutroMusicPlaying(): Boolean {
        return runCatching { outroMusicPlayer?.isPlaying == true }.getOrDefault(false)
    }

    fun stopOutroMusic() {
        runCatching {
            outroMusicPlayer?.stop()
            outroMusicPlayer?.release()
            outroMusicPlayer = null
        }
    }

    /**
     * Imports a user-provided `gramtoon_comedy_sfx_camera_fx_bundle.zip` directly into app storage,
     * unpacking all WAV SFX files, `camera_fx/camera_fx_presets.json`, and `bundle_manifest.json`.
     */
    fun importSfxCameraBundleZip(uri: Uri): Int {
        val bundleRoot = File(context.filesDir, "sfx_bundle").apply { mkdirs() }
        val canonicalRoot = bundleRoot.canonicalPath
        var extractedCount = 0
        context.contentResolver.openInputStream(uri)?.use { rawIn ->
            ZipInputStream(rawIn).use { zis ->
                while (true) {
                    val entry = zis.nextEntry ?: break
                    if (!entry.isDirectory) {
                        val cleanName = entry.name.trimStart('/')
                        val isRelevant = cleanName.endsWith(".wav", ignoreCase = true) ||
                            cleanName.endsWith(".json", ignoreCase = true)
                        if (isRelevant) {
                            val outFile = File(bundleRoot, cleanName)
                            // Zip Slip guard
                            if (outFile.canonicalPath.startsWith(canonicalRoot + File.separator)) {
                                outFile.parentFile?.mkdirs()
                                FileOutputStream(outFile).use { fos ->
                                    zis.copyTo(fos)
                                }
                                extractedCount++
                            }
                        }
                    }
                    zis.closeEntry()
                }
            }
        } ?: throw IllegalStateException("Could not open bundle zip.")

        sfxPcmCache.clear()
        return extractedCount
    }

    /**
     * Supports BOTH direct audio files (.mp3, .wav, .m4a) AND video files (.mp4, .mov, .mkv).
     * Extracts audio cleanly AND runs real 256-sample PCM RMS + spectral brightness analysis
     * so mouth visemes react in real time to actual voice amplitude & pitch (closing immediately to REST on silence!).
     */
    fun extractAudioFromVideoOrAnalyze(
        uri: Uri,
        fileName: String,
        mimeType: String
    ): Pair<VoiceoverTrack, ByteArray> {
        val isVideo = mimeType.startsWith("video/", ignoreCase = true) ||
            fileName.endsWith(".mp4", ignoreCase = true) ||
            fileName.endsWith(".mov", ignoreCase = true) ||
            fileName.endsWith(".m4v", ignoreCase = true) ||
            fileName.endsWith(".mkv", ignoreCase = true) ||
            fileName.endsWith(".webm", ignoreCase = true)

        if (isVideo) {
            return extractAudioFromMp4Video(uri, fileName)
        }

        // Standard audio file (.mp3 / .wav / .m4a)
        var durationMs = 15_000L
        try {
            val retriever = MediaMetadataRetriever()
            retriever.setDataSource(context, uri)
            val durStr = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
            durationMs = durStr?.toLongOrNull()?.coerceAtLeast(1500L) ?: 15_000L
            retriever.release()
        } catch (e: Exception) {
            Log.w(TAG, "Could not extract duration metadata; using estimate", e)
        }

        val ext = fileName.substringAfterLast('.', "mp3").lowercase()
        val localFile = File(File(context.cacheDir, "extracted_audio").apply { mkdirs() }, "voice_${System.currentTimeMillis()}.$ext")
        context.contentResolver.openInputStream(uri)?.use { input ->
            FileOutputStream(localFile).use { out -> input.copyTo(out) }
        } ?: throw IllegalStateException("Could not read selected audio file.")

        if (durationMs <= 1500L && localFile.exists()) {
            runCatching {
                val r = MediaMetadataRetriever()
                r.setDataSource(localFile.absolutePath)
                durationMs = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()?.coerceAtLeast(1500L) ?: durationMs
                r.release()
            }
        }

        val analysis = analyzeAudioFileToLipSync(localFile.absolutePath, durationMs)
        val envelopeBars = downsampleRmsToWaveform(analysis.rmsLevels, barCount = 96)
            .ifEmpty { computeAmplitudeEnvelope(ByteArray(0), barCount = 96) }

        val track = VoiceoverTrack(
            uriString = Uri.fromFile(localFile).toString(),
            fileName = fileName,
            mimeType = mimeType.ifBlank { "audio/mpeg" },
            durationMs = durationMs,
            amplitudeEnvelope = envelopeBars,
            byteSize = localFile.length(),
            extractedFromVideo = false,
            localAudioFilePath = localFile.absolutePath,
            lipSyncAnalysis = analysis
        )
        return track to ByteArray(0)
    }

    private fun extractAudioFromMp4Video(uri: Uri, originalFileName: String): Pair<VoiceoverTrack, ByteArray> {
        val outDir = File(context.cacheDir, "extracted_audio").apply { mkdirs() }
        val baseName = originalFileName.substringBeforeLast('.').replace(Regex("[^a-zA-Z0-9_-]"), "_").take(24).ifBlank { "mp4_voice" }
        val extractedFile = File(outDir, "${baseName}_${System.currentTimeMillis()}.m4a")

        val extractor = MediaExtractor()
        var muxer: MediaMuxer? = null
        var muxerStarted = false
        var durationMs = 0L
        var usableFile = extractedFile
        var finalMime = "audio/mp4"

        try {
            context.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
                extractor.setDataSource(pfd.fileDescriptor)
            } ?: throw IllegalStateException("Could not open selected MP4 video file.")

            var audioTrackIndex = -1
            var audioFormat: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val trackMime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                if (trackMime.startsWith("audio/")) {
                    audioTrackIndex = i
                    audioFormat = fmt
                    break
                }
            }

            if (audioTrackIndex < 0 || audioFormat == null) {
                throw IllegalArgumentException("No voice/audio track found inside \"$originalFileName\". Please pick an MP4 that has audio.")
            }

            if (audioFormat.containsKey(MediaFormat.KEY_DURATION)) {
                durationMs = (audioFormat.getLong(MediaFormat.KEY_DURATION) / 1000L).coerceAtLeast(1000L)
            }

            extractor.selectTrack(audioTrackIndex)
            try {
                muxer = MediaMuxer(extractedFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
                val muxerAudioTrack = muxer.addTrack(audioFormat)
                muxer.start()
                muxerStarted = true

                val maxBufSize = if (audioFormat.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                    audioFormat.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE).coerceAtLeast(64 * 1024)
                } else {
                    256 * 1024
                }
                val buffer = ByteBuffer.allocate(maxBufSize)
                val bufferInfo = MediaCodec.BufferInfo()
                var lastPtsUs = 0L

                while (true) {
                    bufferInfo.offset = 0
                    val sampleSize = extractor.readSampleData(buffer, 0)
                    if (sampleSize < 0) break

                    val ptsUs = extractor.sampleTime.coerceAtLeast(0L)
                    bufferInfo.size = sampleSize
                    bufferInfo.presentationTimeUs = ptsUs
                    @Suppress("DEPRECATION")
                    bufferInfo.flags = extractor.sampleFlags
                    muxer.writeSampleData(muxerAudioTrack, buffer, bufferInfo)
                    lastPtsUs = maxOf(lastPtsUs, ptsUs)
                    extractor.advance()
                }

                if (durationMs <= 0L && lastPtsUs > 0L) {
                    durationMs = (lastPtsUs / 1000L).coerceAtLeast(1500L)
                }
            } catch (muxErr: Exception) {
                // Non-AAC audio inside MP4/MKV/WEBM: fall back to direct local copy so MediaPlayer & PCM decoder still read its voice cleanly
                Log.w(TAG, "Direct M4A remux unsupported for codec; copying source media locally", muxErr)
                runCatching { extractedFile.delete() }
                val fallbackExt = originalFileName.substringAfterLast('.', "mp4").lowercase()
                val rawCopy = File(outDir, "${baseName}_${System.currentTimeMillis()}.$fallbackExt")
                context.contentResolver.openInputStream(uri)?.use { input ->
                    FileOutputStream(rawCopy).use { out -> input.copyTo(out) }
                }
                usableFile = rawCopy
                finalMime = "video/mp4"
                if (durationMs <= 0L) {
                    runCatching {
                        val r = MediaMetadataRetriever()
                        r.setDataSource(rawCopy.absolutePath)
                        durationMs = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                        r.release()
                    }
                }
            }
        } finally {
            runCatching { extractor.release() }
            if (muxerStarted) {
                runCatching { muxer?.stop() }
            }
            runCatching { muxer?.release() }
        }

        if (!usableFile.exists() || usableFile.length() == 0L) {
            throw IllegalStateException("Could not extract audio stream from \"$originalFileName\".")
        }

        val finalDurationMs = durationMs.coerceAtLeast(2000L)

        // Run real decoded PCM 256-sample RMS + spectral pitch analyzer directly from disk (0MB heap spike!)
        val analysis = analyzeAudioFileToLipSync(usableFile.absolutePath, finalDurationMs)
        val envelope = downsampleRmsToWaveform(analysis.rmsLevels, barCount = 96)
            .ifEmpty { computeAmplitudeEnvelope(ByteArray(0), barCount = 96) }

        val track = VoiceoverTrack(
            uriString = Uri.fromFile(usableFile).toString(),
            fileName = "${originalFileName.substringBeforeLast('.')} (Voice Extracted)",
            mimeType = finalMime,
            durationMs = finalDurationMs,
            amplitudeEnvelope = envelope,
            byteSize = usableFile.length(),
            extractedFromVideo = true,
            localAudioFilePath = usableFile.absolutePath,
            lipSyncAnalysis = analysis
        )
        return track to ByteArray(0)
    }

    /**
     * Decodes any Android-supported audio file (.m4a, .mp3, .wav, .aac, .ogg) into 16-bit PCM frames
     * and computes 256-sample RMS amplitude + zero-crossing spectral brightness at 30ms intervals (~33fps).
     * Drives real-time lip-sync (closing immediately to REST during silence) for up to 10+ minute episodes!
     */
    fun analyzeAudioFileToLipSync(filePath: String, durationMs: Long): AudioLipSyncAnalysis {
        val frameStepMs = 20
        val totalBuckets = ((durationMs / frameStepMs) + 1).toInt().coerceIn(32, 45_000)
        val rmsSum = DoubleArray(totalBuckets)
        val zcrSum = DoubleArray(totalBuckets)
        val sampleCount = IntArray(totalBuckets)
        val f0Sum = DoubleArray(totalBuckets)
        val f0Count = IntArray(totalBuckets)

        val extractor = MediaExtractor()
        var decoder: MediaCodec? = null
        try {
            extractor.setDataSource(filePath)
            var audioTrackIdx = -1
            var format: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("audio/")) {
                    audioTrackIdx = i
                    format = fmt
                    break
                }
            }
            if (audioTrackIdx < 0 || format == null) {
                return AudioLipSyncAnalysis(frameStepMs = frameStepMs)
            }

            val mime = format.getString(MediaFormat.KEY_MIME)!!
            val sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE).coerceAtLeast(8000)
            val channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceIn(1, 2)
            extractor.selectTrack(audioTrackIdx)

            decoder = MediaCodec.createDecoderByType(mime)
            decoder.configure(format, null, null, 0)
            decoder.start()

            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            var prevSample: Short = 0
            // Downsampled ring buffer (~8kHz, 256 samples = ~32ms) for fast autocorrelation F0 pitch (75-360Hz)
            val pitchStride = (sampleRate / 8000).coerceAtLeast(1)
            val effPitchRate = sampleRate.toFloat() / pitchStride.toFloat()
            val acWindowSize = 256
            val acBuf = FloatArray(acWindowSize)
            var acFill = 0
            var strideTick = 0
            var lastPitchBucket = -1

            while (!outputDone) {
                if (!inputDone) {
                    val inIdx = decoder.dequeueInputBuffer(8_000L)
                    if (inIdx >= 0) {
                        val inBuf = decoder.getInputBuffer(inIdx)
                        if (inBuf != null) {
                            val size = extractor.readSampleData(inBuf, 0)
                            if (size < 0) {
                                decoder.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inputDone = true
                            } else {
                                val ptsUs = extractor.sampleTime.coerceAtLeast(0L)
                                decoder.queueInputBuffer(inIdx, 0, size, ptsUs, 0)
                                extractor.advance()
                            }
                        }
                    }
                }

                val outIdx = decoder.dequeueOutputBuffer(info, 8_000L)
                if (outIdx >= 0) {
                    val outBuf = decoder.getOutputBuffer(outIdx)
                    if (outBuf != null && info.size > 0) {
                        outBuf.position(info.offset)
                        outBuf.limit(info.offset + info.size)
                        val shortBuf = outBuf.slice().order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                        val totalShorts = shortBuf.remaining()
                        val basePtsMs = info.presentationTimeUs / 1000L
                        val framesInChunk = totalShorts / channels

                        // Analyze in 256-sample windows (matching AnalyserNode fftSize=256 granularity)
                        var f = 0
                        while (f < framesInChunk) {
                            val windowEnd = minOf(framesInChunk, f + 256)
                            var sqSum = 0.0
                            var crossings = 0
                            var count = 0
                            for (k in f until windowEnd) {
                                val s = shortBuf.get(k * channels)
                                val norm = s.toDouble() / 32768.0
                                sqSum += norm * norm
                                if ((s >= 0 && prevSample < 0) || (s < 0 && prevSample >= 0)) {
                                    crossings++
                                }
                                prevSample = s
                                count++

                                // Fill downsampled autocorrelation pitch window
                                if (strideTick % pitchStride == 0) {
                                    if (acFill < acWindowSize) {
                                        acBuf[acFill++] = norm.toFloat()
                                    } else {
                                        System.arraycopy(acBuf, 1, acBuf, 0, acWindowSize - 1)
                                        acBuf[acWindowSize - 1] = norm.toFloat()
                                    }
                                }
                                strideTick++
                            }
                            if (count > 0) {
                                val rms = sqrt(sqSum / count)
                                val zcr = crossings.toDouble() / count
                                val frameTimeMs = basePtsMs + ((f.toLong() * 1000L) / sampleRate)
                                val bucket = (frameTimeMs / frameStepMs).toInt().coerceIn(0, totalBuckets - 1)
                                rmsSum[bucket] += rms
                                zcrSum[bucket] += zcr
                                sampleCount[bucket] += 1

                                // Run autocorrelation F0 estimator once per voiced 30ms bucket
                                if (rms > 0.014 && acFill >= acWindowSize && bucket != lastPitchBucket) {
                                    lastPitchBucket = bucket
                                    val estF0 = estimatePitchHzAutocorrelation(acBuf, effPitchRate)
                                    if (estF0 in 72f..365f) {
                                        f0Sum[bucket] += estF0.toDouble()
                                        f0Count[bucket] += 1
                                    }
                                }
                            }
                            f = windowEnd
                        }
                    }
                    decoder.releaseOutputBuffer(outIdx, false)
                    if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                        outputDone = true
                    }
                } else if (outIdx == MediaCodec.INFO_TRY_AGAIN_LATER && inputDone) {
                    // Drain finished
                    break
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "PCM lip-sync decode fallback for $filePath", e)
            return AudioLipSyncAnalysis(frameStepMs = frameStepMs)
        } finally {
            runCatching { decoder?.stop() }
            runCatching { decoder?.release() }
            runCatching { extractor.release() }
        }

        val rawRms = FloatArray(totalBuckets) { i ->
            if (sampleCount[i] > 0) (rmsSum[i] / sampleCount[i]).toFloat() else 0f
        }
        val rawZcr = FloatArray(totalBuckets) { i ->
            if (sampleCount[i] > 0) (zcrSum[i] / sampleCount[i]).toFloat() else 0f
        }

        // Normalize RMS against 95th percentile so loud peaks don't crush normal speech
        val nonZero = rawRms.filter { it > 0.002f }.sorted()
        val refPeak = if (nonZero.isNotEmpty()) {
            nonZero[(nonZero.size * 0.95).toInt().coerceIn(0, nonZero.lastIndex)].coerceAtLeast(0.02f)
        } else {
            0.1f
        }
        val normRms = FloatArray(totalBuckets) { i ->
            (rawRms[i] / refPeak).coerceIn(0f, 1f)
        }
        val maxZcr = (rawZcr.maxOrNull() ?: 0.25f).coerceAtLeast(0.15f)
        val normBright = FloatArray(totalBuckets) { i ->
            (rawZcr[i] / maxZcr).coerceIn(0f, 1f)
        }

        val pitchHzArr = FloatArray(totalBuckets) { i ->
            if (f0Count[i] > 0) (f0Sum[i] / f0Count[i]).toFloat() else 0f
        }

        return AudioLipSyncAnalysis(
            frameStepMs = frameStepMs,
            rmsLevels = normRms,
            pitchBrightLevels = normBright,
            pitchHzLevels = pitchHzArr,
            silenceThreshold = 0.085f
        )
    }

    /**
     * Normalized Autocorrelation Fundamental Frequency (F0 in Hz) estimator across human voice range (75Hz..360Hz).
     */
    private fun estimatePitchHzAutocorrelation(window: FloatArray, sampleRate: Float): Float {
        val n = window.size
        var mean = 0f
        for (i in 0 until n) mean += window[i]
        mean /= n

        var r0 = 0f
        for (i in 0 until n) {
            val v = window[i] - mean
            r0 += v * v
        }
        if (r0 < 1e-5f) return 0f

        val minLag = (sampleRate / 360f).toInt().coerceAtLeast(16)
        val maxLag = (sampleRate / 75f).toInt().coerceAtMost(n - 24)
        if (minLag >= maxLag) return 0f

        var bestLag = -1
        var bestCorr = 0f
        for (lag in minLag..maxLag) {
            var sum = 0f
            val limit = n - lag
            var i = 0
            while (i < limit) {
                sum += (window[i] - mean) * (window[i + lag] - mean)
                i++
            }
            val normCorr = sum / r0
            if (normCorr > bestCorr) {
                bestCorr = normCorr
                bestLag = lag
            }
        }
        return if (bestLag > 0 && bestCorr >= 0.32f) {
            sampleRate / bestLag.toFloat()
        } else {
            0f
        }
    }

    private fun downsampleRmsToWaveform(rms: FloatArray, barCount: Int): List<Float> {
        if (rms.isEmpty()) return emptyList()
        val step = (rms.size.toFloat() / barCount).coerceAtLeast(1f)
        return List(barCount) { b ->
            val start = (b * step).toInt().coerceIn(0, rms.lastIndex)
            val end = ((b + 1) * step).toInt().coerceIn(start + 1, rms.size)
            var peak = 0f
            for (i in start until end) {
                if (rms[i] > peak) peak = rms[i]
            }
            peak.coerceIn(0.06f, 1f)
        }
    }

    private fun computeAmplitudeEnvelope(bytes: ByteArray, barCount: Int): List<Float> {
        if (bytes.size < 256) {
            return List(barCount) { idx ->
                (0.25f + 0.55f * abs(sin(idx * 0.42f))).coerceIn(0.1f, 0.95f)
            }
        }
        val startOffset = minOf(128, bytes.size / 10)
        val payloadLen = (bytes.size - startOffset).coerceAtLeast(1)
        val chunkSize = (payloadLen / barCount).coerceAtLeast(1)

        val rawLevels = FloatArray(barCount)
        var maxVal = 0.001f
        for (b in 0 until barCount) {
            val start = startOffset + b * chunkSize
            val end = minOf(bytes.size, start + minOf(chunkSize, 512))
            var sum = 0f
            var count = 0
            for (i in start until end) {
                sum += abs(bytes[i].toInt()) / 128f
                count++
            }
            val avg = if (count > 0) sum / count else 0f
            rawLevels[b] = avg
            if (avg > maxVal) maxVal = avg
        }
        return rawLevels.map { (it / maxVal).coerceIn(0.08f, 1.0f) }
    }

    /**
     * Loads a Comedy SFX as 22050Hz 16-bit mono PCM Shorts (used by BOTH live AudioTrack playback
     * AND VideoExporter AAC audio mixing!):
     *   1. Imported bundle ZIP override: filesDir/sfx_bundle/sfx/<id>.wav
     *   2. APK bundled asset: assets/sfx/<id>.wav
     *   3. Rich built-in procedural 12-SFX studio synthesizer (cached).
     */
    fun loadSfxPcm22k(sfxId: String): ShortArray {
        val key = sfxId.trim().lowercase()
        sfxPcmCache[key]?.let { return it }

        // 1. Check imported bundle zip override
        val importedWav = File(File(context.filesDir, "sfx_bundle/sfx"), "$key.wav")
        if (importedWav.exists() && importedWav.length() > 44L) {
            parseWavToPcm22k(importedWav.readBytes())?.let { pcm ->
                sfxPcmCache[key] = pcm
                return pcm
            }
        }

        // 2. Check bundled assets/sfx/<id>.wav
        runCatching {
            context.assets.open("sfx/$key.wav").use { it.readBytes() }
        }.getOrNull()?.let { wavBytes ->
            parseWavToPcm22k(wavBytes)?.let { pcm ->
                sfxPcmCache[key] = pcm
                return pcm
            }
        }

        // 3. Built-in 12-SFX studio synthesizer
        val synthesized = synthesizeComedySfxPcm22k(key)
        sfxPcmCache[key] = synthesized
        return synthesized
    }

    private fun parseWavToPcm22k(bytes: ByteArray): ShortArray? {
        if (bytes.size < 44) return null
        return runCatching {
            val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            if (bytes[0].toInt().toChar() != 'R' || bytes[1].toInt().toChar() != 'I') return null
            val channels = bb.getShort(22).toInt().coerceIn(1, 2)
            val srcRate = bb.getInt(24).coerceAtLeast(8000)
            val bitsPerSample = bb.getShort(34).toInt()
            if (bitsPerSample != 16) return null

            // Locate "data" chunk
            var pos = 12
            var dataOffset = 44
            var dataSize = bytes.size - 44
            while (pos + 8 <= bytes.size) {
                val id = String(bytes, pos, 4)
                val chunkSize = bb.getInt(pos + 4)
                if (id == "data") {
                    dataOffset = pos + 8
                    dataSize = chunkSize.coerceAtMost(bytes.size - dataOffset)
                    break
                }
                pos += 8 + chunkSize.coerceAtLeast(0)
            }

            val totalFrames = dataSize / (2 * channels)
            val monoSrc = ShortArray(totalFrames)
            for (i in 0 until totalFrames) {
                val byteIdx = dataOffset + i * 2 * channels
                val s0 = bb.getShort(byteIdx).toInt()
                val sample = if (channels == 2) (s0 + bb.getShort(byteIdx + 2).toInt()) / 2 else s0
                monoSrc[i] = sample.toShort()
            }

            if (srcRate == SFX_SAMPLE_RATE) return monoSrc

            // Linear resample to 22050Hz
            val ratio = srcRate.toDouble() / SFX_SAMPLE_RATE.toDouble()
            val outLen = (totalFrames / ratio).toInt().coerceAtLeast(1)
            ShortArray(outLen) { i ->
                val srcPos = i * ratio
                val idx0 = srcPos.toInt().coerceIn(0, monoSrc.lastIndex)
                val idx1 = (idx0 + 1).coerceIn(0, monoSrc.lastIndex)
                val frac = srcPos - idx0
                (monoSrc[idx0] * (1.0 - frac) + monoSrc[idx1] * frac).toInt().toShort()
            }
        }.getOrNull()
    }

    /**
     * Plays any of the 12 Comedy SFX WAV tracks via Android AudioTrack.
     */
    fun playComedySfx(sfxId: String) {
        sfxScope.launch {
            try {
                val pcm = loadSfxPcm22k(sfxId)
                if (pcm.isEmpty()) return@launch
                val durationMs = ((pcm.size.toLong() * 1000L) / SFX_SAMPLE_RATE).coerceAtLeast(120L)

                val track = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(SFX_SAMPLE_RATE)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build()
                    )
                    .setBufferSizeInBytes(pcm.size * 2)
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .build()

                track.write(pcm, 0, pcm.size)
                track.play()
                Thread.sleep(durationMs + 80L)
                track.stop()
                track.release()
            } catch (e: Exception) {
                Log.w(TAG, "SFX playback failed for $sfxId", e)
            }
        }
    }

    fun release() {
        stopSpeech()
        stopVoiceover()
        stopIntroMusic()
        stopOutroMusic()
        runCatching { tts?.shutdown() }
    }

    companion object {
        fun synthesizeComedySfxPcm22k(sfxId: String): ShortArray {
            val sr = SFX_SAMPLE_RATE
            val key = sfxId.trim().lowercase()
            val durationSec = when (key) {
                "dramatic_thud" -> 0.55f
                "dholak_sting" -> 0.62f
                "cycle_bell" -> 0.52f
                "awkward_cricket", "crickets", "crickets_night" -> 0.85f
                "record_scratch" -> 0.42f
                "boing_spring", "comic_boing" -> 0.65f
                "wah_wah_sad" -> 1.45f
                "rimshot_badumtss" -> 0.78f
                "pop_bubble" -> 0.16f
                "slap_comic" -> 0.22f
                "whoosh_pan", "whoosh_whip_pan" -> 0.34f
                "crowd_gasp" -> 0.65f
                "tea_slurp" -> 0.52f
                "thunder_rumble", "thunder_boom" -> 1.10f
                else -> 0.60f
            }
            val numSamples = (sr * durationSec).toInt()
            val pcm = ShortArray(numSamples)
            var noiseSeed = 1337L

            fun nextWhiteNoise(): Double {
                noiseSeed = (noiseSeed * 1103515245L + 12345L) and 0x7fffffffL
                return (noiseSeed.toDouble() / 0x3fffffffL) - 1.0
            }

            var lpState = 0.0
            for (i in 0 until numSamples) {
                val t = i.toFloat() / sr
                val sample = when (key) {
                    "dramatic_thud" -> {
                        val freq = 148.0 * exp(-t * 7.5) + 38.0
                        val sub = sin(2.0 * PI * freq * t) * exp(-t * 5.2)
                        val punch = nextWhiteNoise() * exp(-t * 36.0) * 0.45
                        (sub * 0.88 + punch) * 0.92
                    }
                    "dholak_sting" -> {
                        val b1 = exp(-t * 14.0) * sin(2.0 * PI * (185.0 + 40.0 * exp(-t * 12.0)) * t)
                        val t2 = (t - 0.14f).coerceAtLeast(0f)
                        val b2 = if (t > 0.14f) exp(-t2 * 13.0) * sin(2.0 * PI * 255.0 * t2) else 0.0
                        val t3 = (t - 0.28f).coerceAtLeast(0f)
                        val b3 = if (t > 0.28f) exp(-t3 * 9.0) * (sin(2.0 * PI * 320.0 * t3) + 0.4 * sin(2.0 * PI * 640.0 * t3)) else 0.0
                        (b1 + b2 + b3) * 0.72
                    }
                    "cycle_bell" -> {
                        val hit1 = exp(-t * 9.5) * (sin(2.0 * PI * 2450.0 * t) + 0.45 * sin(2.0 * PI * 4900.0 * t))
                        val t2 = (t - 0.16f).coerceAtLeast(0f)
                        val hit2 = if (t > 0.16f) exp(-t2 * 8.5) * (sin(2.0 * PI * 2480.0 * t2) + 0.4 * sin(2.0 * PI * 4960.0 * t2)) else 0.0
                        (hit1 + hit2) * 0.45
                    }
                    "awkward_cricket", "crickets", "crickets_night" -> {
                        val burst = if (((t * 3.8f) % 1f) < 0.65f) 1.0 else 0.0
                        val chirp = if (((t * 28f).toInt() % 2) == 0) 1.0 else 0.08
                        (sin(2.0 * PI * 4250.0 * t) + 0.35 * sin(2.0 * PI * 8500.0 * t)) * burst * chirp * exp(-t * 1.4) * 0.38
                    }
                    "record_scratch" -> {
                        val sweepFreq = 980.0 * exp(-t * 7.2) + 110.0 + 320.0 * sin(2.0 * PI * 24.0 * t)
                        val tone = sin(2.0 * PI * sweepFreq * t)
                        val grit = nextWhiteNoise() * 0.25
                        (tone * 0.78 + grit) * exp(-t * 3.8) * 0.82
                    }
                    "boing_spring", "comic_boing" -> {
                        val wobble = 240.0 + 210.0 * sin(2.0 * PI * 14.0 * t) * exp(-t * 2.2) + 180.0 * t
                        sin(2.0 * PI * wobble * t) * exp(-t * 3.2) * 0.80
                    }
                    "wah_wah_sad" -> {
                        // 4 descending comedic brass notes (D#4 -> D4 -> C#4 -> C4 vibrato drop)
                        val note = when {
                            t < 0.28f -> 311.0 to (t / 0.28f)
                            t < 0.56f -> 293.0 to ((t - 0.28f) / 0.28f)
                            t < 0.84f -> 277.0 to ((t - 0.56f) / 0.28f)
                            else -> {
                                val p = ((t - 0.84f) / 0.61f).coerceIn(0f, 1f)
                                (240.0 - 42.0 * p + 6.0 * sin(2.0 * PI * 6.5 * t)) to p
                            }
                        }
                        val f = note.first
                        val env = sin(PI * note.second.coerceIn(0.02f, 0.98f)) * (if (t > 0.84f) exp(-(t - 0.84) * 2.1) else 1.0)
                        val brass = sin(2.0 * PI * f * t) + 0.45 * sin(2.0 * PI * 2 * f * t) + 0.22 * sin(2.0 * PI * 3 * f * t)
                        brass * env * 0.42
                    }
                    "rimshot_badumtss" -> {
                        // Ba (tom1) - Dum (tom2) - Tss (cymbal noise burst)
                        val ba = if (t < 0.14f) sin(2.0 * PI * (190.0 * exp(-t * 6.0)) * t) * exp(-t * 16.0) else 0.0
                        val t2 = (t - 0.14f).coerceAtLeast(0f)
                        val dum = if (t in 0.14f..0.30f) sin(2.0 * PI * (245.0 * exp(-t2 * 6.0)) * t2) * exp(-t2 * 15.0) else 0.0
                        val t3 = (t - 0.30f).coerceAtLeast(0f)
                        val tss = if (t >= 0.30f) nextWhiteNoise() * exp(-t3 * 5.8) * 0.62 else 0.0
                        (ba * 0.85 + dum * 0.85 + tss) * 0.85
                    }
                    "pop_bubble" -> {
                        val freq = 340.0 + 950.0 * (t / durationSec)
                        sin(2.0 * PI * freq * t) * exp(-t * 22.0) * 0.82
                    }
                    "slap_comic" -> {
                        val crack = nextWhiteNoise() * exp(-t * 24.0)
                        val body = sin(2.0 * PI * 320.0 * t) * exp(-t * 30.0)
                        (crack * 0.82 + body * 0.45) * 0.90
                    }
                    "whoosh_pan", "whoosh_whip_pan" -> {
                        val env = sin(PI * (t / durationSec).coerceIn(0f, 1f))
                        val n = nextWhiteNoise()
                        lpState = lpState * 0.76 + n * 0.24
                        val swooshTone = sin(2.0 * PI * (620.0 - 460.0 * (t / durationSec)) * t) * 0.28
                        (lpState * 2.2 + swooshTone) * env * 0.85
                    }
                    "crowd_gasp" -> {
                        val env = (t / 0.14).coerceAtMost(1.0) * exp(-((t - 0.16).coerceAtLeast(0.0)) * 5.2)
                        val n = nextWhiteNoise()
                        lpState = lpState * 0.68 + n * 0.32
                        val voiceFormant = sin(2.0 * PI * 410.0 * t) * 0.25 + sin(2.0 * PI * 620.0 * t) * 0.18
                        (lpState * 1.6 + voiceFormant) * env * 0.82
                    }
                    "tea_slurp" -> {
                        val env = sin(PI * (t / durationSec).coerceIn(0f, 1f))
                        val slurpFreq = 450.0 + 950.0 * (t / durationSec)
                        val n = nextWhiteNoise()
                        lpState = lpState * 0.55 + n * 0.45
                        (lpState * 0.9 + sin(2.0 * PI * slurpFreq * t) * 0.35) * env * 0.65
                    }
                    "thunder_rumble", "thunder_boom" -> {
                        val crack = nextWhiteNoise() * exp(-t * 14.0) * 0.75
                        val n = nextWhiteNoise()
                        lpState = lpState * 0.92 + n * 0.08
                        val rumble = (lpState * 3.5 + sin(2.0 * PI * 54.0 * t) * 0.45) * exp(-t * 2.0)
                        (crack + rumble) * 0.88
                    }
                    else -> {
                        val freq = 2250.0 + 750.0 * sin(2.0 * PI * 10.5 * t)
                        sin(2.0 * PI * freq * t) * exp(-t * 4.5) * 0.34
                    }
                }
                pcm[i] = (sample.coerceIn(-1.0, 1.0) * Short.MAX_VALUE).toInt().toShort()
            }
            return pcm
        }

        /**
         * Maps either real-time 256-sample PCM AudioLipSyncAnalysis (voiceover mode)
         * OR Hinglish dialogue text (TTS script mode) to the 6 MouthShapes: REST, A, E, I, O, U.
         * Closes immediately to REST during silent pauses!
         */
        fun computeMouthShape(
            text: String,
            progressInLine: Float,
            isSpeaking: Boolean,
            playheadMs: Long = 0L,
            lipSyncAnalysis: AudioLipSyncAnalysis? = null,
            voiceoverAmplitude: Float? = null
        ): MouthShape {
            // In Audio Upload mode, ALWAYS react directly to real-time audio amplitude & pitch
            // even during pauses — closing immediately to REST whenever RMS < silenceThreshold!
            if (lipSyncAnalysis != null && lipSyncAnalysis.rmsLevels.isNotEmpty()) {
                return lipSyncAnalysis.sampleMouthShape(playheadMs)
            }

            if (!isSpeaking) return MouthShape.REST

            if (voiceoverAmplitude != null) {
                return when {
                    voiceoverAmplitude < 0.14f -> MouthShape.REST
                    voiceoverAmplitude < 0.28f -> MouthShape.I
                    voiceoverAmplitude < 0.45f -> MouthShape.E
                    voiceoverAmplitude < 0.65f -> MouthShape.U
                    voiceoverAmplitude < 0.82f -> MouthShape.O
                    else -> MouthShape.A
                }
            }

            if (text.isBlank()) return MouthShape.REST
            val idx = ((progressInLine.coerceIn(0f, 0.999f)) * text.length).toInt().coerceIn(0, text.lastIndex)
            return when (text[idx].lowercaseChar()) {
                'a', 'अ', 'आ', 'ा' -> MouthShape.A
                'e', 'ए', 'ऐ', 'े', 'ै' -> MouthShape.E
                'i', 'y', 'इ', 'ई', 'ि', 'ी' -> MouthShape.I
                'o', 'ओ', 'औ', 'ो', 'ौ' -> MouthShape.O
                'u', 'w', 'उ', 'ऊ', 'ु', 'ू' -> MouthShape.U
                ' ', '.', ',', '!', '?', '-', '।', '\n' -> MouthShape.REST
                else -> when (idx % 4) {
                    0 -> MouthShape.A
                    1 -> MouthShape.E
                    2 -> MouthShape.I
                    else -> MouthShape.O
                }
            }
        }

        data class AudioChunkPayload(
            val bytes: ByteArray,
            val mimeType: String,
            val startSec: Float,
            val endSec: Float
        )

        data class DetectedDialogueTurn(
            val startSec: Float,
            val endSec: Float,
            val speakerRole: String,
            val emotion: Emotion = Emotion.DEADPAN,
            val dialogueSummary: String = "",
            val sfxId: String? = null,
            val suggestedBackgroundId: String? = null
        )

        private data class ClusteredSpeechTurn(
            val startMs: Long,
            val endMs: Long,
            val pauseBeforeMs: Long,
            val avgRms: Float,
            val peakRms: Float,
            val avgPitch: Float
        )

        private val STORY_BACKGROUNDS = listOf(
            "panchayat_bhawan" to "Panchayat Bhawan",
            "chai_tapri" to "Chai Tapri",
            "village_chaupal" to "Village Chaupal",
            "khet_farm" to "Khet / Farm",
            "village_gali" to "Gaon Ki Gali",
            "bus_stand" to "Bus Stand",
            "old_courtyard" to "Old Courtyard",
            "police_thana" to "Police Thana"
        )

        private val STORY_CAST_PAIRS = listOf(
            "pradhan_ji" to "sachiv_ji",
            "sachiv_ji" to "vikas",
            "pradhan_ji" to "banrakas",
            "gaon_chachi" to "chaiwala",
            "sarpanch" to "postman",
            "school_master" to "constable"
        )

        /**
         * Prepares uploaded audio for Gemini Audio Understanding:
         *  - If <= 15MB and standard audio, sends as a single inline payload.
         *  - If > 15MB (or very long MP4/WAV), slices into 2-minute (120s) chunks (< 3MB each)
         *    so even a 10-minute file gets full timestamped speaker & dialogue understanding!
         */
        fun extractAudioChunksForGemini(
            context: Context,
            filePath: String?,
            mimeType: String,
            durationMs: Long
        ): List<AudioChunkPayload> {
            if (filePath.isNullOrBlank()) return emptyList()
            val file = File(filePath)
            if (!file.exists() || file.length() == 0L) return emptyList()

            val totalSec = (durationMs / 1000f).coerceAtLeast(2f)
            val maxSingleBytes = 15L * 1024L * 1024L

            // Fast path: <= 15MB audio file -> single inline chunk
            if (file.length() <= maxSingleBytes && !mimeType.startsWith("video/", ignoreCase = true)) {
                val safeMime = when {
                    mimeType.startsWith("audio/") -> mimeType
                    file.name.endsWith(".wav", true) -> "audio/wav"
                    file.name.endsWith(".m4a", true) -> "audio/mp4"
                    file.name.endsWith(".ogg", true) -> "audio/ogg"
                    else -> "audio/mpeg"
                }
                return listOf(
                    AudioChunkPayload(
                        bytes = file.readBytes(),
                        mimeType = safeMime,
                        startSec = 0f,
                        endSec = totalSec
                    )
                )
            }

            // Chunked path (> 15MB or long video): slice into 2-minute (120s) 8kHz mono WAV chunks (~1.92MB per 2-min chunk!)
            return sliceFileToWavChunks(file, durationMs, chunkDurMs = 120_000L, targetRate = 8000)
        }

        private fun sliceFileToWavChunks(
            sourceFile: File,
            durationMs: Long,
            chunkDurMs: Long,
            targetRate: Int
        ): List<AudioChunkPayload> {
            val totalChunks = ((durationMs + chunkDurMs - 1L) / chunkDurMs).toInt().coerceIn(1, 12)
            val result = mutableListOf<AudioChunkPayload>()

            val extractor = MediaExtractor()
            var decoder: MediaCodec? = null
            try {
                extractor.setDataSource(sourceFile.absolutePath)
                var audioIdx = -1
                var format: MediaFormat? = null
                for (i in 0 until extractor.trackCount) {
                    val fmt = extractor.getTrackFormat(i)
                    if (fmt.getString(MediaFormat.KEY_MIME).orEmpty().startsWith("audio/")) {
                        audioIdx = i
                        format = fmt
                        break
                    }
                }
                if (audioIdx < 0 || format == null) return emptyList()

                val mime = format.getString(MediaFormat.KEY_MIME)!!
                val srcRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE).coerceAtLeast(8000)
                val channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceIn(1, 2)
                val decimation = (srcRate / targetRate).coerceAtLeast(1)
                val actualOutRate = (srcRate / decimation).coerceAtLeast(8000)
                extractor.selectTrack(audioIdx)

                decoder = MediaCodec.createDecoderByType(mime)
                decoder.configure(format, null, null, 0)
                decoder.start()

                val chunkStreams = Array(totalChunks) { java.io.ByteArrayOutputStream() }
                val info = MediaCodec.BufferInfo()
                var inputDone = false
                var outputDone = false
                var frameCounter = 0L

                while (!outputDone) {
                    if (!inputDone) {
                        val inIdx = decoder.dequeueInputBuffer(8_000L)
                        if (inIdx >= 0) {
                            val inBuf = decoder.getInputBuffer(inIdx)
                            if (inBuf != null) {
                                val size = extractor.readSampleData(inBuf, 0)
                                if (size < 0) {
                                    decoder.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                    inputDone = true
                                } else {
                                    decoder.queueInputBuffer(inIdx, 0, size, extractor.sampleTime.coerceAtLeast(0L), 0)
                                    extractor.advance()
                                }
                            }
                        }
                    }

                    val outIdx = decoder.dequeueOutputBuffer(info, 8_000L)
                    if (outIdx >= 0) {
                        val outBuf = decoder.getOutputBuffer(outIdx)
                        if (outBuf != null && info.size > 0) {
                            outBuf.position(info.offset)
                            outBuf.limit(info.offset + info.size)
                            val shortBuf = outBuf.slice().order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                            val frames = shortBuf.remaining() / channels
                            val basePtsMs = info.presentationTimeUs / 1000L

                            for (f in 0 until frames) {
                                if (frameCounter % decimation == 0L) {
                                    val tMs = basePtsMs + (f.toLong() * 1000L) / srcRate
                                    val chunkIdx = (tMs / chunkDurMs).toInt().coerceIn(0, totalChunks - 1)
                                    val sample = if (channels == 2) {
                                        ((shortBuf.get(f * 2).toInt() + shortBuf.get(f * 2 + 1).toInt()) / 2).toShort()
                                    } else {
                                        shortBuf.get(f)
                                    }
                                    val lo = sample.toInt() and 0xFF
                                    val hi = (sample.toInt() shr 8) and 0xFF
                                    chunkStreams[chunkIdx].write(lo)
                                    chunkStreams[chunkIdx].write(hi)
                                }
                                frameCounter++
                            }
                        }
                        decoder.releaseOutputBuffer(outIdx, false)
                        if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            outputDone = true
                        }
                    } else if (outIdx == MediaCodec.INFO_TRY_AGAIN_LATER && inputDone) {
                        break
                    }
                }

                for (c in 0 until totalChunks) {
                    val pcmBytes = chunkStreams[c].toByteArray()
                    if (pcmBytes.size > 1024) {
                        val startSec = (c * chunkDurMs) / 1000f
                        val endSec = minOf(durationMs, (c + 1) * chunkDurMs) / 1000f
                        result.add(
                            AudioChunkPayload(
                                bytes = wrapPcmAsWav(pcmBytes, actualOutRate),
                                mimeType = "audio/wav",
                                startSec = startSec,
                                endSec = endSec
                            )
                        )
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "2-minute audio chunking fallback triggered", e)
            } finally {
                runCatching { decoder?.stop() }
                runCatching { decoder?.release() }
                runCatching { extractor.release() }
            }
            return result
        }

        private fun wrapPcmAsWav(pcmBytes: ByteArray, sampleRate: Int): ByteArray {
            val totalDataLen = pcmBytes.size + 36
            val byteRate = sampleRate * 2
            val out = ByteArray(44 + pcmBytes.size)
            val bb = ByteBuffer.wrap(out).order(ByteOrder.LITTLE_ENDIAN)
            out[0] = 'R'.code.toByte(); out[1] = 'I'.code.toByte(); out[2] = 'F'.code.toByte(); out[3] = 'F'.code.toByte()
            bb.putInt(4, totalDataLen)
            out[8] = 'W'.code.toByte(); out[9] = 'A'.code.toByte(); out[10] = 'V'.code.toByte(); out[11] = 'E'.code.toByte()
            out[12] = 'f'.code.toByte(); out[13] = 'm'.code.toByte(); out[14] = 't'.code.toByte(); out[15] = ' '.code.toByte()
            bb.putInt(16, 16) // PCM chunk size
            bb.putShort(20, 1) // PCM format
            bb.putShort(22, 1) // Mono
            bb.putInt(24, sampleRate)
            bb.putInt(28, byteRate)
            bb.putShort(32, 2) // Block align
            bb.putShort(34, 16) // Bits per sample
            out[36] = 'd'.code.toByte(); out[37] = 'a'.code.toByte(); out[38] = 't'.code.toByte(); out[39] = 'a'.code.toByte()
            bb.putInt(40, pcmBytes.size)
            System.arraycopy(pcmBytes, 0, out, 44, pcmBytes.size)
            return out
        }

        /**
         * Maps any Gemini speaker_role (e.g., "Pradhan Ji", "Sachiv Ji", "Vikas", "Banrakas", "Speaker A")
         * to a valid CharacterCatalog preset ID.
         */
        fun resolveCharacterIdFromRole(role: String?): String {
            val raw = role.orEmpty().trim()
            if (raw.isBlank()) return "pradhan_ji"
            val r = raw.lowercase()
            return when {
                "speaker a" in r || "man 1" in r || "narrator" in r -> "pradhan_ji"
                "speaker b" in r || "man 2" in r -> "sachiv_ji"
                "speaker c" in r || "man 3" in r -> "vikas"
                "rival" in r -> "banrakas"
                "woman" in r || "lady" in r || "wife" in r || "female" in r -> "manju_devi"
                else -> EdgeTtsTimelineBridge.resolveCharacterIdFromSpeakerName(raw, emptyList())
            }
        }

        /**
         * Pitch + Energy Clustering Analyzer (offline / no-Gemini fallback):
         *  - Merges short pauses (< 1.5s) so sentences NEVER split mid-phrase!
         *  - Clusters turns by fundamental frequency/spectral brightness so deeper pitch = Speaker A (Pradhan Ji)
         *    and higher pitch = Speaker B (Sachiv Ji), then feeds into the 30-60s Stable Story Scene Assembler!
         */
        fun buildEpisodeFromUploadedAudio(track: VoiceoverTrack): ComedyEpisode {
            val totalMs = track.durationMs.coerceAtLeast(2000L)
            val analysis = track.lipSyncAnalysis
            val rawTurns = mutableListOf<ClusteredSpeechTurn>()

            if (analysis != null && analysis.rmsLevels.isNotEmpty()) {
                val rms = analysis.rmsLevels
                val pitch = analysis.pitchBrightLevels
                val stepMs = analysis.frameStepMs.coerceAtLeast(10)
                val silenceThresh = analysis.silenceThreshold.coerceIn(0.05f, 0.14f)
                // Merge short pauses < 1.5s (1500ms) so it never splits mid-sentence!
                val pauseFramesNeeded = (1500 / stepMs).coerceAtLeast(35)

                var i = 0
                var lastEndMs = 0L
                while (i < rms.size) {
                    while (i < rms.size && rms[i] < silenceThresh) i++
                    if (i >= rms.size) break

                    val turnStartFrame = i
                    var silentRun = 0
                    var lastActiveFrame = i
                    while (i < rms.size) {
                        if (rms[i] < silenceThresh) {
                            silentRun++
                            if (silentRun >= pauseFramesNeeded) break
                        } else {
                            silentRun = 0
                            lastActiveFrame = i
                        }
                        i++
                    }

                    val startMs = (turnStartFrame.toLong() * stepMs).coerceIn(0L, totalMs)
                    val endMs = (((lastActiveFrame + 1).toLong() * stepMs).coerceAtLeast(startMs + 800L)).coerceAtMost(totalMs)
                    val pauseBefore = (startMs - lastEndMs).coerceAtLeast(0L)

                    val metrics = measurePitchEnergy(rms, pitch, turnStartFrame, lastActiveFrame)
                    rawTurns.add(
                        ClusteredSpeechTurn(
                            startMs = startMs,
                            endMs = endMs,
                            pauseBeforeMs = pauseBefore,
                            avgRms = metrics.first,
                            peakRms = metrics.second,
                            avgPitch = metrics.third
                        )
                    )
                    lastEndMs = endMs
                }
            }

            // Refine turns: merge tiny < 1.5s blips and gently split > 12s uninterrupted speech at lowest RMS dip
            val refined = mutableListOf<ClusteredSpeechTurn>()
            if (rawTurns.isEmpty()) {
                val segDurMs = when {
                    totalMs <= 30_000L -> 6_000L
                    else -> 7_500L
                }
                val count = ((totalMs + segDurMs - 1L) / segDurMs).toInt().coerceIn(2, 120)
                val step = totalMs.toDouble() / count
                for (k in 0 until count) {
                    val sMs = (k * step).toLong()
                    val eMs = if (k == count - 1) totalMs else ((k + 1) * step).toLong()
                    val envIdx = if (track.amplitudeEnvelope.isNotEmpty()) {
                        ((k.toFloat() / count) * track.amplitudeEnvelope.size).toInt().coerceIn(0, track.amplitudeEnvelope.lastIndex)
                    } else 0
                    val amp = track.amplitudeEnvelope.getOrElse(envIdx) { 0.48f }
                    refined.add(
                        ClusteredSpeechTurn(
                            startMs = sMs,
                            endMs = eMs,
                            pauseBeforeMs = if (k == 0) 0L else 400L,
                            avgRms = amp,
                            peakRms = (amp * 1.25f).coerceAtMost(1f),
                            avgPitch = if (k % 2 == 0) 0.32f else 0.68f
                        )
                    )
                }
            } else {
                for (t in rawTurns) {
                    // Merge tiny < 1.5s blips into neighbor
                    if (refined.isNotEmpty() && (t.endMs - t.startMs) < 1500L) {
                        val prev = refined.removeAt(refined.lastIndex)
                        refined.add(
                            prev.copy(
                                endMs = t.endMs,
                                avgRms = (prev.avgRms + t.avgRms) * 0.5f,
                                peakRms = maxOf(prev.peakRms, t.peakRms),
                                avgPitch = (prev.avgPitch + t.avgPitch) * 0.5f
                            )
                        )
                    } else if ((t.endMs - t.startMs) > 12_000L) {
                        // Split continuous > 12s speech into natural ~7s dialogue turns at local quiet dips
                        val dur = t.endMs - t.startMs
                        val subCount = (dur / 7_500L).toInt().coerceAtLeast(2)
                        val subSpan = dur / subCount
                        var curStart = t.startMs
                        for (sub in 0 until subCount) {
                            val idealEnd = if (sub == subCount - 1) t.endMs else (t.startMs + (sub + 1) * subSpan)
                            val cutMs = if (sub == subCount - 1 || analysis == null || analysis.rmsLevels.isEmpty()) {
                                idealEnd
                            } else {
                                findLocalQuietDipMs(analysis, idealEnd - 1800L, idealEnd + 1800L, idealEnd)
                            }.coerceIn(curStart + 2200L, t.endMs)

                            val m = if (analysis != null && analysis.rmsLevels.isNotEmpty()) {
                                val f0 = (curStart / analysis.frameStepMs).toInt().coerceIn(0, analysis.rmsLevels.lastIndex)
                                val f1 = (cutMs / analysis.frameStepMs).toInt().coerceIn(f0, analysis.rmsLevels.lastIndex)
                                measurePitchEnergy(analysis.rmsLevels, analysis.pitchBrightLevels, f0, f1)
                            } else Triple(t.avgRms, t.peakRms, t.avgPitch)

                            refined.add(
                                ClusteredSpeechTurn(
                                    startMs = curStart,
                                    endMs = cutMs,
                                    pauseBeforeMs = if (sub == 0) t.pauseBeforeMs else 200L,
                                    avgRms = m.first,
                                    peakRms = m.second,
                                    avgPitch = m.third
                                )
                            )
                            curStart = cutMs
                        }
                    } else {
                        refined.add(t)
                    }
                }
            }

            // 1D K-Means / Median Pitch Clustering: deeper pitch = Speaker A, higher pitch = Speaker B
            val sortedPitches = refined.map { it.avgPitch }.sorted()
            val medianPitch = if (sortedPitches.isNotEmpty()) sortedPitches[sortedPitches.size / 2] else 0.45f
            var lowCentroid = sortedPitches.take((sortedPitches.size / 2).coerceAtLeast(1)).average().toFloat()
            var highCentroid = sortedPitches.drop(sortedPitches.size / 2).ifEmpty { listOf(medianPitch + 0.1f) }.average().toFloat()
            // 3 iterations of 1D k-means for clean 2-speaker separation
            repeat(3) {
                val lowGrp = refined.filter { abs(it.avgPitch - lowCentroid) <= abs(it.avgPitch - highCentroid) }
                val highGrp = refined.filter { abs(it.avgPitch - lowCentroid) > abs(it.avgPitch - highCentroid) }
                if (lowGrp.isNotEmpty()) lowCentroid = lowGrp.map { it.avgPitch }.average().toFloat()
                if (highGrp.isNotEmpty()) highCentroid = highGrp.map { it.avgPitch }.average().toFloat()
            }
            val pitchSplit = (lowCentroid + highCentroid) * 0.5f

            val detectedTurns = refined.mapIndexed { idx, turn ->
                val isDeeperSpeakerA = if (abs(highCentroid - lowCentroid) < 0.03f) {
                    idx % 2 == 0
                } else {
                    turn.avgPitch <= pitchSplit
                }
                val speakerRole = if (isDeeperSpeakerA) "Pradhan Ji" else "Sachiv Ji"
                val emotion = when {
                    turn.pauseBeforeMs >= 1900L -> Emotion.DEADPAN
                    turn.peakRms >= 0.80f -> Emotion.ANGRY
                    turn.avgRms >= 0.56f && turn.avgPitch >= pitchSplit -> Emotion.LAUGH
                    turn.avgRms >= 0.44f -> Emotion.SARCASTIC
                    turn.avgRms < 0.24f -> Emotion.CONFUSED
                    else -> Emotion.DEADPAN
                }
                val sfxId = when {
                    turn.pauseBeforeMs >= 2100L -> "crickets_night"
                    turn.peakRms >= 0.84f -> if (idx % 2 == 0) "dramatic_thud" else "dholak_sting"
                    emotion == Emotion.LAUGH && idx % 3 == 0 -> "rimshot_badumtss"
                    else -> null
                }
                val startTag = formatClockSec(turn.startMs)
                val endTag = formatClockSec(turn.endMs)
                val voiceHint = if (isDeeperSpeakerA) "Deep Voice" else "Higher Voice"

                DetectedDialogueTurn(
                    startSec = turn.startMs / 1000f,
                    endSec = turn.endMs / 1000f,
                    speakerRole = speakerRole,
                    emotion = emotion,
                    dialogueSummary = "$speakerRole ($voiceHint • $startTag–$endTag)",
                    sfxId = sfxId
                )
            }

            return assembleStableStoryScenes(
                turns = detectedTurns,
                track = track,
                sourceLabel = "Pitch+Energy Clustered"
            )
        }

        private fun measurePitchEnergy(
            rms: FloatArray,
            pitch: FloatArray,
            startFrame: Int,
            endFrame: Int
        ): Triple<Float, Float, Float> {
            val s = startFrame.coerceIn(0, rms.lastIndex)
            val e = endFrame.coerceIn(s, rms.lastIndex)
            var sumR = 0f
            var peakR = 0f
            var sumP = 0f
            var activeCnt = 0
            for (k in s..e) {
                val r = rms[k]
                if (r > 0.05f) {
                    sumR += r
                    if (r > peakR) peakR = r
                    sumP += pitch.getOrElse(k) { 0.45f }
                    activeCnt++
                }
            }
            val c = activeCnt.coerceAtLeast(1)
            return Triple(sumR / c, peakR, sumP / c)
        }

        private fun findLocalQuietDipMs(
            analysis: AudioLipSyncAnalysis,
            searchStartMs: Long,
            searchEndMs: Long,
            fallbackMs: Long
        ): Long {
            val f0 = (searchStartMs / analysis.frameStepMs).toInt().coerceIn(0, analysis.rmsLevels.lastIndex)
            val f1 = (searchEndMs / analysis.frameStepMs).toInt().coerceIn(f0, analysis.rmsLevels.lastIndex)
            var minRms = Float.MAX_VALUE
            var bestFrame = -1
            for (k in f0..f1) {
                if (analysis.rmsLevels[k] < minRms) {
                    minRms = analysis.rmsLevels[k]
                    bestFrame = k
                }
            }
            return if (bestFrame >= 0) bestFrame.toLong() * analysis.frameStepMs else fallbackMs
        }

        /**
         * Professional Panchayat-style Story Scene Assembler (used by BOTH Gemini Audio Understanding & Pitch+Energy Fallback):
         *  1. Groups consecutive dialogue turns into STABLE Story Scenes of 30 to 60 seconds each (minimum 4–6 dialogues per background).
         *  2. NEVER changes background or lighting mid-scene — only switches camera framing
         *     (wide_two_shot, zoom_left_speaker, zoom_right_speaker, reaction_cut_to) and Comedy SFX between turns!
         *  3. Strictly enforces leftCharacter.id != rightCharacter.id in every Story Scene, keeping a consistent 2-character stage cast!
         */
        fun assembleStableStoryScenes(
            turns: List<DetectedDialogueTurn>,
            track: VoiceoverTrack,
            sourceLabel: String,
            titleOverride: String? = null,
            synopsisOverride: String? = null
        ): ComedyEpisode {
            val totalMs = track.durationMs.coerceAtLeast(2000L)
            val totalSec = totalMs / 1000f

            // Ensure turns are sorted & contiguous across exact [0.0f .. totalSec] with zero gaps
            val rawSorted = turns.sortedBy { it.startSec }.ifEmpty {
                listOf(
                    DetectedDialogueTurn(0f, totalSec * 0.5f, "Pradhan Ji", Emotion.DEADPAN, "Dialogue Turn 1"),
                    DetectedDialogueTurn(totalSec * 0.5f, totalSec, "Sachiv Ji", Emotion.SARCASTIC, "Dialogue Turn 2")
                )
            }
            val contiguousTurns = rawSorted.mapIndexed { idx, t ->
                val s = if (idx == 0) 0f else rawSorted[idx - 1].endSec.coerceIn(0f, totalSec - 0.3f)
                val e = if (idx == rawSorted.lastIndex) totalSec else t.endSec.coerceIn(s + 0.5f, totalSec)
                t.copy(startSec = s, endSec = e)
            }

            // Group consecutive turns into stable Story Scenes of 30–60s (min 4–6 dialogues per background when audio allows)
            val sceneGroups = mutableListOf<MutableList<DetectedDialogueTurn>>()
            var currentGroup = mutableListOf<DetectedDialogueTurn>()
            for (turn in contiguousTurns) {
                currentGroup.add(turn)
                val groupDurSec = currentGroup.last().endSec - currentGroup.first().startSec
                val remainingSec = totalSec - turn.endSec
                val minLinesMet = currentGroup.size >= 4
                val hitSweetSpot = (groupDurSec >= 35f && minLinesMet) || (groupDurSec >= 52f && currentGroup.size >= 3) || groupDurSec >= 60f
                // Only close this Story Scene if enough audio (>= 22s) remains for the next Story Scene
                if (hitSweetSpot && remainingSec >= 22f) {
                    sceneGroups.add(currentGroup)
                    currentGroup = mutableListOf()
                }
            }
            if (currentGroup.isNotEmpty()) {
                // If tail scene is very short (< 18s) and we already have a prior scene under 75s, merge into previous scene for stability!
                val tailDur = currentGroup.last().endSec - currentGroup.first().startSec
                if (sceneGroups.isNotEmpty() && tailDur < 18f && (sceneGroups.last().last().endSec - sceneGroups.last().first().startSec) < 70f) {
                    sceneGroups.last().addAll(currentGroup)
                } else {
                    sceneGroups.add(currentGroup)
                }
            }

            val lightingCycle = listOf(LightingMode.DAY, LightingMode.EVENING, LightingMode.DAY, LightingMode.NIGHT)
            val propCycle = listOf("tea_cup", "govt_file", "lalten", "jhola", "mic_loudspeaker")

            val scenes = sceneGroups.mapIndexed { sceneIdx, group ->
                // Pick ONE locked background & lighting for the entire 30–60s Story Scene!
                val suggestedBg = group.firstNotNullOfOrNull { it.suggestedBackgroundId?.takeIf(String::isNotBlank) }
                val matchedBgPair = STORY_BACKGROUNDS.firstOrNull { it.first.equals(suggestedBg, true) }
                    ?: STORY_BACKGROUNDS[sceneIdx % STORY_BACKGROUNDS.size]
                val lighting = lightingCycle[sceneIdx % lightingCycle.size]
                val weather = if (lighting == LightingMode.NIGHT) "fireflies" else "none"

                // Determine consistent 2-character stage cast for this entire Story Scene, strictly enforcing left.id != right.id!
                val resolvedRoles = group.map { resolveCharacterIdFromRole(it.speakerRole) }
                val distinctRoles = resolvedRoles.distinct()
                val fallbackPair = STORY_CAST_PAIRS[sceneIdx % STORY_CAST_PAIRS.size]
                val leftCharId = distinctRoles.getOrNull(0) ?: fallbackPair.first
                val rightCandidate = distinctRoles.getOrNull(1) ?: fallbackPair.second
                val rightCharId = if (!rightCandidate.equals(leftCharId, ignoreCase = true)) {
                    rightCandidate
                } else {
                    STORY_CAST_PAIRS.flatMap { listOf(it.first, it.second) }
                        .firstOrNull { !it.equals(leftCharId, ignoreCase = true) } ?: "sachiv_ji"
                }

                // Stable Left & Right marks — zero random prop spam!
                val placements = listOf(
                    SceneCharacterPlacement(
                        characterId = leftCharId,
                        xNorm = 0.27f,
                        facingRight = true,
                        propId = null
                    ),
                    SceneCharacterPlacement(
                        characterId = rightCharId,
                        xNorm = 0.73f,
                        facingRight = false,
                        propId = null
                    )
                )

                var lastAutoSfxSec = -18f
                val lines = group.mapIndexed { lIdx, turn ->
                    val rawChar = resolveCharacterIdFromRole(turn.speakerRole)
                    val isLeftSpeaking = when {
                        rawChar.equals(leftCharId, ignoreCase = true) -> true
                        rawChar.equals(rightCharId, ignoreCase = true) -> false
                        else -> (lIdx % 2 == 0)
                    }
                    val speakerId = if (isLeftSpeaking) leftCharId else rightCharId
                    val listenerId = if (isLeftSpeaking) rightCharId else leftCharId

                    // Clean Panchayat framing rhythm: Beat 0 wide -> smooth 1.22x speaker framing & reaction cuts
                    val cameraCue = when {
                        lIdx == 0 -> CameraCue.WIDE_TWO_SHOT
                        isLeftSpeaking -> CameraCue.ZOOM_LEFT_SPEAKER
                        else -> CameraCue.ZOOM_RIGHT_SPEAKER
                    }

                    val action = when (turn.emotion) {
                        Emotion.ANGRY -> CharacterAction.POINT
                        Emotion.SHOCKED -> CharacterAction.WAVE
                        Emotion.LAUGH -> CharacterAction.WAVE
                        Emotion.SARCASTIC -> if (lIdx % 2 == 0) CharacterAction.POINT else CharacterAction.IDLE
                        Emotion.CONFUSED -> CharacterAction.IDLE
                        Emotion.DEADPAN -> CharacterAction.IDLE
                    }

                    // Sparing SFX: max 1 auto-SFX every 18s
                    val throttledSfx = if (!turn.sfxId.isNullOrBlank() && (turn.startSec - lastAutoSfxSec) >= 18f) {
                        lastAutoSfxSec = turn.startSec
                        turn.sfxId
                    } else null

                    val durMs = ((turn.endSec - turn.startSec) * 1000f).toLong().coerceAtLeast(400L)
                    DialogueLine(
                        id = "story_s${sceneIdx + 1}_l${lIdx + 1}",
                        speakerId = speakerId,
                        text = turn.dialogueSummary.ifBlank {
                            "${if (isLeftSpeaking) leftCharId else rightCharId} (${formatClockSec((turn.startSec * 1000).toLong())})"
                        },
                        emotion = turn.emotion,
                        action = action,
                        propId = null,
                        pauseBeforeMs = 0L,
                        durationMs = durMs,
                        startSec = turn.startSec,
                        endSec = turn.endSec,
                        cameraCue = cameraCue,
                        reactionTargetId = listenerId,
                        sfxId = throttledSfx,
                        explicitSfx = false
                    )
                }

                ComedyScene(
                    sceneId = "story_scene_${(sceneIdx + 1).toString().padStart(2, '0')}",
                    title = "${matchedBgPair.second} (${formatClockSec((group.first().startSec * 1000).toLong())}–${formatClockSec((group.last().endSec * 1000).toLong())})",
                    backgroundId = matchedBgPair.first,
                    lighting = lighting,
                    weatherEffect = weather,
                    ambientSfxId = if (lighting == LightingMode.NIGHT) "crickets_night" else "village_birds",
                    startSec = group.first().startSec,
                    endSec = group.last().endSec,
                    backgroundLocked = true,
                    charactersPresent = placements,
                    dialogueLines = lines
                )
            }

            val cleanName = titleOverride?.takeIf(String::isNotBlank) ?: track.fileName
                .replace(" (Voice Extracted)", "")
                .substringBeforeLast('.')
                .ifBlank { "Uploaded Comedy Episode" }
            val durationLabel = formatClockSec(totalMs)

            return ComedyEpisode(
                episodeId = "uploaded_story_${System.currentTimeMillis()}",
                title = cleanName,
                subtitle = "$sourceLabel • ${scenes.size} Story Scenes ($durationLabel)",
                synopsis = synopsisOverride?.takeIf(String::isNotBlank)
                    ?: "Panchayat-style 2D animation synced to \"$cleanName\" ($durationLabel) with locked 30–60s story sets & distinct Left/Right cast.",
                targetDurationMinutes = ((totalSec / 60f).toInt()).coerceAtLeast(1),
                scenes = scenes,
                youtubeMetadata = YouTubeMetadata(
                    title = "$cleanName | Panchayat-Style 2D Comedy | GramToon Studio",
                    description = "Full $durationLabel 2D village comedy animation synced to uploaded voiceover with smooth camera framing, real-time lip-sync & Comedy SFX.",
                    tags = listOf("GramToon Studio", "Panchayat Comedy", "2D Animation", "Indian Village Comedy", "Hinglish Cartoon"),
                    thumbnailHookText = cleanName.uppercase().take(24),
                    thumbnailSubtext = "FULL $durationLabel 2D EPISODE",
                    leadCharacterId = scenes.firstOrNull()?.charactersPresent?.firstOrNull()?.characterId ?: "pradhan_ji",
                    coStarCharacterId = scenes.firstOrNull()?.charactersPresent?.getOrNull(1)?.characterId ?: "sachiv_ji"
                )
            )
        }

        private fun formatClockSec(ms: Long): String {
            val totalSec = (ms / 1000L).coerceAtLeast(0L)
            val m = totalSec / 60L
            val s = totalSec % 60L
            return String.format("%02d:%02d", m, s)
        }
    }
}

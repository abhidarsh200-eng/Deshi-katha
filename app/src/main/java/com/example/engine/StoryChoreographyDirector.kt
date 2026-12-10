package com.example.engine

import com.example.model.BlockingMode
import com.example.model.CameraCue
import com.example.model.CharacterAction
import com.example.model.ComedyScene
import com.example.model.DialogueLine
import com.example.model.Emotion
import com.example.model.FacingMode
import com.example.model.ListenerReaction
import com.example.model.StoryInteraction
import kotlin.math.abs
import kotlin.math.sin

/**
 * Story-Driven Choreography & Blocking Director for Deshi Katha Studio.
 *
 * Transforms static left/right standing placement into live story acting:
 * 1. Honors explicit JSON cue fields (`blocking`, `interaction`, `facing`, `listener_reaction`).
 * 2. Auto-Choreographer fallback analyzes `text`, `prop`, `stage_objects`, `bg`, `sfx`, `emotion`,
 *    and `cam` so existing episodes immediately gain physical acting, prop interactions, and reactions.
 * 3. Smoothly animates character blocking changes & scene entrances over 0.4s ease-out with subtle
 *    walking leg-bob and contact shadow motion.
 * 4. Coordinates dynamic 3D prop choreography (chair collapse under speaker, centered biometric scanner,
 *    jalebi stall hangout, loudspeaker/DJ concentric soundwaves + listener ear-covering).
 */
object StoryChoreographyDirector {

    data class ActivePropChoreography(
        val chairUnderSpeaker: Boolean = false,
        val chairCollapsing: Boolean = false,
        val chairCollapseProgress: Float = 0f,
        val biometricBetweenChars: Boolean = false,
        val biometricScanFailActive: Boolean = false,
        val stallCenterHangout: Boolean = false,
        val soundwaveActive: Boolean = false,
        val speakerXNorm: Float = 0.27f,
        val focusPropXNorm: Float? = null
    )

    data class CharacterActingState(
        val characterId: String,
        val animatedXNorm: Float,
        val animatedFootYOffsetPx: Float,
        val facingRight: Boolean,
        val facingMode: FacingMode,
        val lookAtTargetX: Float?,
        val effectiveAction: CharacterAction,
        val effectiveEmotion: Emotion,
        val interaction: StoryInteraction,
        val interactionProgress: Float,
        val listenerReaction: ListenerReaction?,
        val tiltOverrideDeg: Float,
        val entranceAlpha: Float,
        val isTransitionWalking: Boolean
    )

    data class ChoreographyFramePlan(
        val blockingMode: BlockingMode,
        val interaction: StoryInteraction,
        val characterStates: Map<String, CharacterActingState>,
        val bgCharacterXNorms: Map<String, Float>,
        val bgCharacterWalking: Map<String, Boolean>,
        val propChoreography: ActivePropChoreography
    )

    private data class TransitionTrack(
        var sceneKey: String = "",
        var lastTimeSec: Float = -100f,
        var fromXNorm: Float = 0.5f,
        var targetXNorm: Float = 0.5f,
        var transitionStartSec: Float = -10f,
        var currentXNorm: Float = 0.5f,
        var enteredAtSec: Float = -10f
    )

    private val trackLock = Any()
    private val characterTracks = HashMap<String, TransitionTrack>(16)

    private const val TRANSITION_DUR_SEC = 0.40f
    private const val STAGE_COORD_W = 1920f

    fun resetTransitions() {
        synchronized(trackLock) {
            characterTracks.clear()
        }
    }

    private fun easeOutCubic(t: Float): Float {
        val x = t.coerceIn(0f, 1f)
        val inv = 1f - x
        return 1f - inv * inv * inv
    }

    fun evaluateFrame(
        scene: ComedyScene,
        activeLine: DialogueLine?,
        speakerCharId: String?,
        listenerCharId: String?,
        timeSec: Float,
        bgCharacterIds: List<String>
    ): ChoreographyFramePlan {
        val textLower = activeLine?.text.orEmpty().lowercase()
        val propLower = activeLine?.propId.orEmpty().trim().lowercase()
        val sfxLower = activeLine?.sfxId.orEmpty().trim().lowercase()
        val bgLower = scene.backgroundId.trim().lowercase()
        val allStageTokens = (scene.stageObjects + activeLine?.stageObjects.orEmpty())
            .map { it.trim().lowercase().replace('-', '_').replace(' ', '_') }
            .toSet()

        val lineStartSec = activeLine?.startSec ?: scene.startSec
        val lineDurationSec = if (activeLine != null && activeLine.endSec > activeLine.startSec) {
            (activeLine.endSec - activeLine.startSec).coerceAtLeast(0.4f)
        } else {
            ((activeLine?.durationMs ?: 2800L) / 1000f).coerceAtLeast(0.4f)
        }
        val lineElapsedSec = (timeSec - lineStartSec).coerceAtLeast(0f)
        val lineProgress = (lineElapsedSec / lineDurationSec).coerceIn(0f, 1f)

        // 1. Resolve Interaction (explicit JSON field first, then Auto-Choreographer keyword fallback)
        val interaction = activeLine?.interaction ?: inferInteraction(
            textLower = textLower,
            propLower = propLower,
            sfxLower = sfxLower,
            stageTokens = allStageTokens,
            activeAction = activeLine?.action
        )

        // 2. Resolve Blocking Mode (explicit JSON field first, then Auto-Choreographer fallback)
        val blockingMode = activeLine?.blocking ?: inferBlockingMode(
            interaction = interaction,
            textLower = textLower,
            bgLower = bgLower,
            stageTokens = allStageTokens,
            bgCharacterCount = bgCharacterIds.size,
            speakerEmotion = activeLine?.emotion ?: Emotion.DEADPAN,
            cameraCue = activeLine?.cameraCue ?: CameraCue.WIDE_TWO_SHOT,
            castCount = scene.charactersPresent.size
        )

        // 3. Resolve Listener Reaction (explicit JSON field first, then contextual acting reaction)
        val resolvedListenerReaction = activeLine?.listenerReaction ?: inferListenerReaction(
            interaction = interaction,
            textLower = textLower,
            sfxLower = sfxLower,
            stageTokens = allStageTokens,
            speakerEmotion = activeLine?.emotion ?: Emotion.DEADPAN,
            cameraCue = activeLine?.cameraCue ?: CameraCue.WIDE_TWO_SHOT
        )

        // 4. Compute Target Stage X Positions per Character based on Blocking Mode
        val placements = scene.charactersPresent
        val leftId = placements.firstOrNull()?.characterId
        val rightId = placements.getOrNull(1)?.characterId

        val (leftTargetX, rightTargetX) = when (blockingMode) {
            BlockingMode.CONVERSATION -> 0.30f to 0.70f
            BlockingMode.CONFRONTATION -> 0.38f to 0.62f
            BlockingMode.GOSSIP_CLOSE -> 0.41f to 0.59f
            BlockingMode.SEATED_OFFICE -> 0.32f to 0.68f
            BlockingMode.STALL_HANGOUT -> 0.36f to 0.64f
            BlockingMode.CROWD_CHAOS -> 0.28f to 0.72f
            BlockingMode.SOLO_OUTRO -> 0.50f to 0.80f
        }

        val rawTargetXs = LinkedHashMap<String, Float>(placements.size)
        placements.forEachIndexed { idx, p ->
            var tx = when {
                blockingMode == BlockingMode.SOLO_OUTRO &&
                    speakerCharId != null &&
                    p.characterId.equals(speakerCharId, ignoreCase = true) -> 0.50f
                idx == 0 -> leftTargetX
                idx == 1 -> rightTargetX
                else -> p.xNorm.coerceIn(0.18f, 0.82f)
            }

            val isSpeaker = speakerCharId != null && p.characterId.equals(speakerCharId, ignoreCase = true)
            val isListener = !isSpeaker && (listenerCharId == null || p.characterId.equals(listenerCharId, ignoreCase = true))

            // Fine positional story acting offsets
            if (isSpeaker && interaction == StoryInteraction.BIOMETRIC_SCAN_FAIL) {
                tx = if (tx < 0.5f) 0.39f else 0.61f
            } else if (isSpeaker && interaction == StoryInteraction.HANDOVER_FILE) {
                tx = if (tx < 0.5f) (tx + 0.055f) else (tx - 0.055f)
            } else if (isListener && resolvedListenerReaction == ListenerReaction.SHOCKED_STEP_BACK) {
                val recoil = easeOutCubic((lineElapsedSec / 0.32f).coerceIn(0f, 1f))
                tx = if (tx < 0.5f) (tx - 0.065f * recoil) else (tx + 0.065f * recoil)
            } else if (isListener && resolvedListenerReaction == ListenerReaction.EAR_COVER) {
                tx = if (tx < 0.5f) (tx - 0.03f) else (tx + 0.03f)
            }

            rawTargetXs[p.characterId] = tx.coerceIn(0.16f, 0.84f)
        }

        // 5. Smooth 0.4s Ease-Out Character Transitions + Entrance Slides
        val animatedXs = LinkedHashMap<String, Float>(placements.size)
        val transitionWalkFlags = LinkedHashMap<String, Boolean>(placements.size)
        val entranceAlphas = LinkedHashMap<String, Float>(placements.size)

        synchronized(trackLock) {
            placements.forEachIndexed { idx, p ->
                val targetX = rawTargetXs[p.characterId] ?: p.xNorm
                val key = "${scene.sceneId}|${p.characterId.lowercase()}"
                val track = characterTracks.getOrPut(key) {
                    val offscreenStart = if (idx == 0) (targetX - 0.14f).coerceAtLeast(0.06f) else (targetX + 0.14f).coerceAtMost(0.94f)
                    TransitionTrack(
                        sceneKey = scene.sceneId,
                        lastTimeSec = timeSec,
                        fromXNorm = offscreenStart,
                        targetXNorm = targetX,
                        transitionStartSec = timeSec,
                        currentXNorm = offscreenStart,
                        enteredAtSec = timeSec
                    )
                }

                // Scrubbing / seek / export restart detection
                val jumped = abs(timeSec - track.lastTimeSec) > 0.65f || timeSec < track.lastTimeSec - 0.05f
                if (jumped) {
                    if (abs(timeSec - scene.startSec) < 0.42f) {
                        val offscreenStart = if (idx == 0) (targetX - 0.14f).coerceAtLeast(0.06f) else (targetX + 0.14f).coerceAtMost(0.94f)
                        track.fromXNorm = offscreenStart
                        track.targetXNorm = targetX
                        track.transitionStartSec = scene.startSec
                        track.enteredAtSec = scene.startSec
                    } else {
                        track.fromXNorm = targetX
                        track.targetXNorm = targetX
                        track.currentXNorm = targetX
                        track.transitionStartSec = timeSec - TRANSITION_DUR_SEC
                    }
                } else if (abs(targetX - track.targetXNorm) > 0.015f) {
                    track.fromXNorm = track.currentXNorm
                    track.targetXNorm = targetX
                    track.transitionStartSec = timeSec
                }

                val elapsed = (timeSec - track.transitionStartSec).coerceAtLeast(0f)
                val tNorm = (elapsed / TRANSITION_DUR_SEC).coerceIn(0f, 1f)
                val eased = easeOutCubic(tNorm)
                val currX = track.fromXNorm + (track.targetXNorm - track.fromXNorm) * eased
                track.currentXNorm = currX
                track.lastTimeSec = timeSec

                val movingDist = abs(track.targetXNorm - track.fromXNorm)
                val isMoving = movingDist > 0.02f && tNorm < 0.96f
                animatedXs[p.characterId] = currX
                transitionWalkFlags[p.characterId] = isMoving

                // Characters always render 100% solid and opaque (1.0f) — never ghosted during entrance/seek frames
                entranceAlphas[p.characterId] = 1.0f
            }
        }

        // 6. Determine Speaker/Listener Animated Stage Coords for Real Eye-Lines
        val speakerAnimX = speakerCharId?.let { id ->
            animatedXs.entries.firstOrNull { it.key.equals(id, ignoreCase = true) }?.value
        } ?: animatedXs.values.firstOrNull() ?: 0.30f

        val listenerAnimX = listenerCharId?.let { id ->
            animatedXs.entries.firstOrNull { it.key.equals(id, ignoreCase = true) }?.value
        } ?: animatedXs.entries.firstOrNull { !it.key.equals(speakerCharId, ignoreCase = true) }?.value ?: 0.70f

        // 7. Dynamic 3D Prop Choreography State
        val mentionsChair = interaction == StoryInteraction.SIT_AND_COLLAPSE ||
            allStageTokens.any { it == "vip_chair" || it == "broken_chair" } ||
            containsAny(textLower, "kursi", "chair", "vip", "baith", "toot", "tuti", "gira")
        val isChairCollapsing = interaction == StoryInteraction.SIT_AND_COLLAPSE ||
            allStageTokens.contains("broken_chair") ||
            (mentionsChair && containsAny(textLower, "toot", "tuti", "tut", "gira", "gir", "collapse", "snap", "dhadam", "bhoot"))
        val chairCollapseProgress = if (isChairCollapsing) {
            easeOutCubic(((lineElapsedSec - 0.25f) / 0.45f).coerceIn(0f, 1f))
        } else 0f

        val biometricActive = interaction == StoryInteraction.BIOMETRIC_SCAN_FAIL ||
            allStageTokens.contains("biometric_machine") ||
            propLower == "biometric_error"
        val biometricFail = interaction == StoryInteraction.BIOMETRIC_SCAN_FAIL ||
            propLower == "biometric_error" ||
            allStageTokens.contains("biometric_error") ||
            containsAny(textLower, "unregistered", "error", "fail", "match nahi", "angootha", "biometric", "lal batti")

        val stallHangout = blockingMode == BlockingMode.STALL_HANGOUT ||
            interaction == StoryInteraction.EAT_JALEBI ||
            allStageTokens.contains("jalebi_stall")

        val soundwaveActive = interaction == StoryInteraction.MEGAPHONE_BLAST ||
            propLower == "mic" ||
            allStageTokens.any { it == "loudspeaker_pole" || it == "dj_loudspeaker" } ||
            containsAny(textLower, "loudspeaker", "mike", "mic", "dj", "shor", "kaan", "megaphone", "announcement") ||
            containsAny(sfxLower, "megaphone", "horn", "dj", "dhol", "siren")

        val focusPropXNorm = when {
            biometricActive -> 0.50f
            isChairCollapsing -> speakerAnimX
            stallHangout -> 0.50f
            else -> null
        }

        val propChoreography = ActivePropChoreography(
            chairUnderSpeaker = mentionsChair || blockingMode == BlockingMode.SEATED_OFFICE,
            chairCollapsing = isChairCollapsing,
            chairCollapseProgress = chairCollapseProgress,
            biometricBetweenChars = biometricActive,
            biometricScanFailActive = biometricFail,
            stallCenterHangout = stallHangout,
            soundwaveActive = soundwaveActive,
            speakerXNorm = speakerAnimX,
            focusPropXNorm = focusPropXNorm
        )

        // 8. Build Individual Character Acting States
        val isDeadpanCameraShot = activeLine?.cameraCue == CameraCue.DEADPAN_ZOOM_IN ||
            activeLine?.cameraCue == CameraCue.DEADPAN_STARE ||
            activeLine?.pose?.trim()?.lowercase()?.replace('-', '_') == "deadpan_stare"
        val characterStates = LinkedHashMap<String, CharacterActingState>(placements.size)

        placements.forEach { p ->
            val isSpeaker = speakerCharId != null && p.characterId.equals(speakerCharId, ignoreCase = true)
            val animX = animatedXs[p.characterId] ?: p.xNorm
            val partnerX = if (isSpeaker) listenerAnimX else speakerAnimX
            val isTransitionWalking = transitionWalkFlags[p.characterId] == true

            // Facing Mode: Stare straight at camera ONLY on deadpan_zoom_in, solo_outro, selfie_pose, or explicit facing=camera
            val charFacingMode = when {
                isSpeaker && activeLine?.facing != null -> activeLine.facing
                isSpeaker && (isDeadpanCameraShot || blockingMode == BlockingMode.SOLO_OUTRO || interaction == StoryInteraction.SELFIE_POSE) ->
                    FacingMode.CAMERA
                isSpeaker && (interaction == StoryInteraction.BIOMETRIC_SCAN_FAIL || interaction == StoryInteraction.EAT_JALEBI) ->
                    FacingMode.PROP
                else -> FacingMode.PARTNER
            }

            // Face toward partner or prop unless explicitly locked
            val facingRight = when {
                charFacingMode == FacingMode.LEFT -> false
                charFacingMode == FacingMode.RIGHT -> true
                charFacingMode == FacingMode.PROP && focusPropXNorm != null -> focusPropXNorm >= animX
                abs(partnerX - animX) > 0.03f -> partnerX > animX
                else -> p.facingRight
            }

            val lookAtTargetX = when (charFacingMode) {
                FacingMode.CAMERA -> null
                FacingMode.PROP -> (focusPropXNorm ?: 0.50f) * STAGE_COORD_W
                FacingMode.PARTNER -> partnerX * STAGE_COORD_W
                FacingMode.LEFT -> (animX - 0.35f).coerceAtLeast(0.05f) * STAGE_COORD_W
                FacingMode.RIGHT -> (animX + 0.35f).coerceAtMost(0.95f) * STAGE_COORD_W
            }

            // Physical Foot Y & Tilt Physics for Interactions (chair collapse, slip & fall, seated, walk bob)
            var footYOffset = 0f
            var tiltOverride = 0f
            if (isTransitionWalking) {
                footYOffset -= abs(sin(timeSec * 12f)) * 9f
            }

            if (isSpeaker && interaction == StoryInteraction.SIT_AND_COLLAPSE) {
                if (chairCollapseProgress < 0.2f) {
                    // Sitting down smoothly
                    footYOffset += 24f * (chairCollapseProgress / 0.2f)
                } else {
                    // Sudden collapse + comic bounce
                    val dropT = ((chairCollapseProgress - 0.2f) / 0.8f).coerceIn(0f, 1f)
                    val bounce = sin(dropT * Math.PI.toFloat() * 2.5f) * (1f - dropT) * 18f
                    footYOffset += 24f + dropT * 62f - abs(bounce)
                    tiltOverride = (if (facingRight) -24f else 24f) * easeOutCubic(dropT)
                }
            } else if (isSpeaker && interaction == StoryInteraction.SLIP_AND_FALL) {
                val slipT = easeOutCubic(((lineElapsedSec - 0.20f) / 0.45f).coerceIn(0f, 1f))
                footYOffset += slipT * 68f
                tiltOverride = (if (facingRight) -32f else 32f) * slipT
            } else if (blockingMode == BlockingMode.SEATED_OFFICE && isSpeaker) {
                footYOffset += 22f
            }

            // Effective Action & Emotion: ONLY `active_speaker` (`isSpeaker == true`) gestures with hands!
            val baseAction = if (isSpeaker) (activeLine?.action ?: CharacterAction.EXPLAIN) else CharacterAction.IDLE
            val effectiveAction = if (!isSpeaker) {
                if (isTransitionWalking) CharacterAction.WALK else CharacterAction.IDLE
            } else {
                when {
                    isTransitionWalking && baseAction == CharacterAction.IDLE -> CharacterAction.WALK
                    blockingMode == BlockingMode.SEATED_OFFICE || interaction == StoryInteraction.SIT_AND_COLLAPSE ->
                        CharacterAction.SIT
                    interaction == StoryInteraction.BIOMETRIC_SCAN_FAIL -> CharacterAction.POINT
                    baseAction == CharacterAction.IDLE && activeLine != null && activeLine.text.isNotBlank() &&
                        activeLine.emotion != Emotion.DEADPAN -> CharacterAction.EXPLAIN
                    else -> baseAction
                }
            }

            val charReaction = if (!isSpeaker) resolvedListenerReaction else null
            val effectiveEmotion = if (isSpeaker) {
                when {
                    interaction == StoryInteraction.SIT_AND_COLLAPSE && chairCollapseProgress > 0.35f -> Emotion.SHOCKED
                    interaction == StoryInteraction.SLIP_AND_FALL && lineProgress > 0.35f -> Emotion.SHOCKED
                    interaction == StoryInteraction.BIOMETRIC_SCAN_FAIL && lineProgress > 0.45f -> Emotion.SHOCKED
                    else -> activeLine?.emotion ?: Emotion.DEADPAN
                }
            } else {
                when (charReaction) {
                    ListenerReaction.SHOCKED_STEP_BACK -> Emotion.SHOCKED
                    ListenerReaction.LAUGH_LEAN -> Emotion.LAUGH
                    ListenerReaction.FACEPALM -> Emotion.SARCASTIC
                    ListenerReaction.EAR_COVER -> Emotion.SHOCKED
                    ListenerReaction.NOD_AGREE -> Emotion.DEADPAN
                    ListenerReaction.DEADPAN_BLINK, null -> Emotion.DEADPAN
                }
            }

            characterStates[p.characterId] = CharacterActingState(
                characterId = p.characterId,
                animatedXNorm = animX,
                animatedFootYOffsetPx = footYOffset,
                facingRight = facingRight,
                facingMode = charFacingMode,
                lookAtTargetX = lookAtTargetX,
                effectiveAction = effectiveAction,
                effectiveEmotion = effectiveEmotion,
                interaction = if (isSpeaker) interaction else StoryInteraction.NONE,
                interactionProgress = lineProgress,
                listenerReaction = charReaction,
                tiltOverrideDeg = tiltOverride,
                entranceAlpha = entranceAlphas[p.characterId] ?: 1f,
                isTransitionWalking = isTransitionWalking
            )
        }

        // 9. Background Crowd Blocking (subtle lively pacing during crowd_chaos / stall hangout)
        val bgSlots = floatArrayOf(0.14f, 0.86f, 0.48f, 0.62f)
        val bgXNorms = LinkedHashMap<String, Float>(bgCharacterIds.size)
        val bgWalkMap = LinkedHashMap<String, Boolean>(bgCharacterIds.size)
        bgCharacterIds.forEachIndexed { idx, bgId ->
            val baseX = bgSlots[idx % bgSlots.size]
            if (blockingMode == BlockingMode.CROWD_CHAOS) {
                val sway = sin(timeSec * (1.1f + idx * 0.25f) + idx * 1.4f) * 0.045f
                bgXNorms[bgId] = (baseX + sway).coerceIn(0.08f, 0.92f)
                bgWalkMap[bgId] = true
            } else {
                bgXNorms[bgId] = baseX
                bgWalkMap[bgId] = false
            }
        }

        return ChoreographyFramePlan(
            blockingMode = blockingMode,
            interaction = interaction,
            characterStates = characterStates,
            bgCharacterXNorms = bgXNorms,
            bgCharacterWalking = bgWalkMap,
            propChoreography = propChoreography
        )
    }

    private fun inferInteraction(
        textLower: String,
        propLower: String,
        sfxLower: String,
        stageTokens: Set<String>,
        activeAction: CharacterAction?
    ): StoryInteraction {
        if (stageTokens.contains("broken_chair") ||
            (containsAny(textLower, "kursi", "chair", "vip") &&
                containsAny(textLower, "toot", "tuti", "tut", "gira", "gir", "collapse", "snap", "dhadam"))
        ) {
            return StoryInteraction.SIT_AND_COLLAPSE
        }
        if (propLower == "biometric_error" ||
            stageTokens.contains("biometric_machine") ||
            containsAny(textLower, "biometric", "angootha", "thumb", "fingerprint", "unregistered", "machine nahi")
        ) {
            return StoryInteraction.BIOMETRIC_SCAN_FAIL
        }
        if (containsAny(textLower, "jalebi", "samosa", "chai pi", "kha lo", "khaiye", "garam garam") &&
            (stageTokens.contains("jalebi_stall") || stageTokens.contains("samosa_plate") || propLower == "chai_cup" || propLower == "sweets_box")
        ) {
            return StoryInteraction.EAT_JALEBI
        }
        if (propLower == "mic" ||
            stageTokens.any { it == "loudspeaker_pole" || it == "dj_loudspeaker" } ||
            containsAny(textLower, "loudspeaker", "megaphone", "dj baj", "shor", "mike", "kaan phat") ||
            containsAny(sfxLower, "megaphone", "dj", "horn")
        ) {
            return StoryInteraction.MEGAPHONE_BLAST
        }
        if (propLower in setOf("govt_file", "english_notice", "clipboard", "newspaper", "cash_bundle") &&
            containsAny(textLower, "file", "kaagaz", "notice", "sign", "rasid", "dekh", "padh", "pakad", "ye lo", "le lo")
        ) {
            return StoryInteraction.HANDOVER_FILE
        }
        if (propLower == "mobile_phone" && containsAny(textLower, "selfie", "photo", "reel", "video", "smile")) {
            return StoryInteraction.SELFIE_POSE
        }
        if (containsAny(textLower, "phisal", "slip", "gir gaya", "dhadam") && activeAction != CharacterAction.SIT) {
            return StoryInteraction.SLIP_AND_FALL
        }
        return StoryInteraction.NONE
    }

    private fun inferBlockingMode(
        interaction: StoryInteraction,
        textLower: String,
        bgLower: String,
        stageTokens: Set<String>,
        bgCharacterCount: Int,
        speakerEmotion: Emotion,
        cameraCue: CameraCue,
        castCount: Int
    ): BlockingMode {
        if (castCount <= 1) return BlockingMode.SOLO_OUTRO
        if (interaction == StoryInteraction.SIT_AND_COLLAPSE ||
            stageTokens.any { it == "office_desk" || it == "vip_chair" }
        ) {
            return BlockingMode.SEATED_OFFICE
        }
        if (interaction == StoryInteraction.EAT_JALEBI ||
            bgLower == "chai_tapri" ||
            stageTokens.contains("jalebi_stall")
        ) {
            return BlockingMode.STALL_HANGOUT
        }
        if (bgCharacterCount >= 2 || containsAny(textLower, "bheed", "sab log", "hungama", "morcha", "hulla")) {
            return BlockingMode.CROWD_CHAOS
        }
        if (containsAny(textLower, "dheere", "chupke", "kaan mein", "kisi ko batana mat", "secret", "gossip")) {
            return BlockingMode.GOSSIP_CLOSE
        }
        if (speakerEmotion == Emotion.ANGRY || cameraCue == CameraCue.COMIC_SHAKE ||
            containsAny(textLower, "himmat kaise", "chup", "behas", "bahas", "ladai")
        ) {
            return BlockingMode.CONFRONTATION
        }
        return BlockingMode.CONVERSATION
    }

    private fun inferListenerReaction(
        interaction: StoryInteraction,
        textLower: String,
        sfxLower: String,
        stageTokens: Set<String>,
        speakerEmotion: Emotion,
        cameraCue: CameraCue
    ): ListenerReaction {
        if (interaction == StoryInteraction.MEGAPHONE_BLAST ||
            stageTokens.any { it == "loudspeaker_pole" || it == "dj_loudspeaker" } ||
            containsAny(textLower, "loudspeaker", "dj", "shor", "chilla") ||
            containsAny(sfxLower, "megaphone", "horn", "siren")
        ) {
            return ListenerReaction.EAR_COVER
        }
        if (interaction == StoryInteraction.SIT_AND_COLLAPSE ||
            interaction == StoryInteraction.SLIP_AND_FALL ||
            speakerEmotion == Emotion.SHOCKED ||
            cameraCue == CameraCue.COMIC_SHAKE
        ) {
            return ListenerReaction.SHOCKED_STEP_BACK
        }
        if (interaction == StoryInteraction.BIOMETRIC_SCAN_FAIL ||
            speakerEmotion == Emotion.SARCASTIC ||
            containsAny(textLower, "beizzat", "gadha", "bewakoof", "kya kar diya", "bhool gaye", "diesel")
        ) {
            return ListenerReaction.FACEPALM
        }
        if (speakerEmotion == Emotion.LAUGH) {
            return ListenerReaction.LAUGH_LEAN
        }
        if (speakerEmotion == Emotion.ANGRY) {
            return ListenerReaction.SHOCKED_STEP_BACK
        }
        if (containsAny(textLower, "sahi", "bilkul", "theek", "haan")) {
            return ListenerReaction.NOD_AGREE
        }
        return ListenerReaction.DEADPAN_BLINK
    }

    private fun containsAny(haystack: String, vararg needles: String): Boolean {
        if (haystack.isBlank()) return false
        for (n in needles) {
            if (haystack.contains(n)) return true
        }
        return false
    }
}

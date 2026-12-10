package com.example

import org.junit.Assert.*
import org.junit.Test

/**
 * Example local unit test, which will execute on the development machine (host).
 *
 * See [testing documentation](http://d.android.com/tools/testing).
 */
class ExampleUnitTest {
  @Test
  fun addition_isCorrect() {
    assertEquals(4, 2 + 2)
  }

  @Test
  fun cinemaDroneDirector_resolvesAllSixAnglesAndSmoothDroneDescent() {
    val outdoorScene = com.example.model.ComedyScene(
      sceneId = "s_phulera_drone",
      title = "Phulera Courtyard Debate",
      backgroundId = "panchayat_bhawan",
      charactersPresent = listOf(
        com.example.model.SceneCharacterPlacement("pradhan_ji", 0.28f, facingRight = true),
        com.example.model.SceneCharacterPlacement("sachiv_ji", 0.72f, facingRight = false)
      ),
      dialogueLines = emptyList()
    )
    val explainLine = com.example.model.DialogueLine(
      id = "d_1",
      speakerId = "pradhan_ji",
      text = "Dekho Sachiv ji, gaon mein vikas dikh raha hai.",
      emotion = com.example.model.Emotion.LAUGH,
      action = com.example.model.CharacterAction.EXPLAIN,
      cameraCue = com.example.model.CameraCue.WIDE_TWO_SHOT,
      startSec = 0f,
      endSec = 5f
    )
    assertEquals(
      com.example.model.CinemaCameraAngle.DRONE_ESTABLISHING,
      com.example.engine.CinemaDroneDirector.resolveActiveAngle(outdoorScene, explainLine, 0.8f, 0.28f)
    )
    assertEquals(
      com.example.model.CinemaCameraAngle.STEADICAM_ORBIT,
      com.example.engine.CinemaDroneDirector.resolveActiveAngle(outdoorScene, explainLine, 3.2f, 0.28f)
    )
    assertEquals(
      com.example.model.CinemaCameraAngle.OVER_THE_SHOULDER_RIGHT,
      com.example.engine.CinemaDroneDirector.resolveActiveAngle(
        outdoorScene,
        explainLine.copy(cameraCue = com.example.model.CameraCue.ZOOM_LEFT_SPEAKER),
        6.0f,
        0.28f
      )
    )
    assertEquals(
      com.example.model.CinemaCameraAngle.OVER_THE_SHOULDER_LEFT,
      com.example.engine.CinemaDroneDirector.resolveActiveAngle(
        outdoorScene,
        explainLine.copy(cameraCue = com.example.model.CameraCue.REACTION_CUT_TO),
        10.0f,
        0.72f
      )
    )
    assertEquals(
      com.example.model.CinemaCameraAngle.LOW_ANGLE_DRAMA,
      com.example.engine.CinemaDroneDirector.resolveActiveAngle(
        outdoorScene,
        explainLine.copy(emotion = com.example.model.Emotion.ANGRY, cameraCue = com.example.model.CameraCue.DEADPAN_ZOOM_IN),
        14.0f,
        0.72f
      )
    )
    assertEquals(
      com.example.model.CinemaCameraAngle.HIGH_ANGLE_CHAOS,
      com.example.engine.CinemaDroneDirector.resolveActiveAngle(
        outdoorScene,
        explainLine.copy(cameraCue = com.example.model.CameraCue.COMIC_SHAKE),
        18.0f,
        0.28f
      )
    )

    // Verify aerial drone descends smoothly from high altitude down into courtyard level
    val rig = com.example.engine.CinemaDroneDirector.CameraRigState()
    val shotPlan = com.example.engine.AutoCameraDirector.ShotPlan(
      targetXNorm = 0.28f,
      targetYNorm = 0.56f,
      targetZoom = 1.0f,
      targetTiltDeg = 0f,
      easeDurationSec = 0.45f
    )
    val camTransform = com.example.engine.CameraFxEngine.ComputedCameraTransform(
      focusX = 640f,
      focusY = 360f,
      zoom = 1.0f,
      tiltDeg = 0f,
      tx = 0f,
      ty = 0f,
      isBwActive = false
    )
    val startPose = com.example.engine.CinemaDroneDirector.evaluateCameraPose(
      rigState = rig,
      scene = outdoorScene,
      activeLine = explainLine,
      timeSec = 0.05f,
      shotPlan = shotPlan,
      camTransform = camTransform,
      width = 1280f,
      height = 720f
    )
    var endPose = startPose
    for (step in 1..75) {
      endPose = com.example.engine.CinemaDroneDirector.evaluateCameraPose(
        rigState = rig,
        scene = outdoorScene,
        activeLine = explainLine,
        timeSec = step * 0.04f,
        shotPlan = shotPlan,
        camTransform = camTransform,
        width = 1280f,
        height = 720f
      )
      assertTrue(endPose.pos.x.isFinite() && endPose.pos.y.isFinite() && endPose.pos.z.isFinite())
    }
    assertEquals(com.example.model.CinemaCameraAngle.DRONE_ESTABLISHING, startPose.angle)
    assertEquals(com.example.model.CinemaCameraAngle.STEADICAM_ORBIT, endPose.angle)
    assertTrue("Drone should start high above the village", startPose.pos.y > 7.0f)
    assertTrue("Drone should settle down into courtyard eye-level", endPose.pos.y < 4.0f)
  }

  @Test
  fun proPolishPack_blinkSquashLipSyncPipAndWhipPanTransitionsWorkDeterministically() {
    // 1. Automatic eye-blink: per-character offset so two characters do not blink in sync, 120ms close/open
    var pradhanBlinks = 0
    var sachivBlinks = 0
    var simultaneousBlinks = 0
    for (step in 0..200) {
      val t = step * 0.04f // 0s..8s
      val pClose = com.example.engine.CharacterRigRenderer.computeBlinkCloseAmount("pradhan_ji", t)
      val sClose = com.example.engine.CharacterRigRenderer.computeBlinkCloseAmount("sachiv_ji", t)
      assertTrue(pClose in 0f..1f)
      assertTrue(sClose in 0f..1f)
      if (pClose > 0.5f) pradhanBlinks++
      if (sClose > 0.5f) sachivBlinks++
      if (pClose > 0.5f && sClose > 0.5f) simultaneousBlinks++
    }
    assertTrue("Pradhan should blink over 8s", pradhanBlinks > 0)
    assertTrue("Sachiv should blink over 8s", sachivBlinks > 0)
    assertTrue("Characters should not blink identically in sync", simultaneousBlinks < pradhanBlinks)

    // 2. Squash & stretch spring (0.25s: scaleY dips ~0.94, overshoots ~1.04, settles to 1.0)
    val (_, syDip) = com.example.engine.CharacterRigRenderer.computeSquashStretchFactors(0.08f)
    val (_, syOvershoot) = com.example.engine.CharacterRigRenderer.computeSquashStretchFactors(0.18f)
    val (sxRest, syRest) = com.example.engine.CharacterRigRenderer.computeSquashStretchFactors(0.30f)
    assertTrue("Expected initial squash dip around 0.94, got $syDip", syDip < 0.97f && syDip >= 0.93f)
    assertTrue("Expected rebound overshoot around 1.04, got $syOvershoot", syOvershoot > 1.015f && syOvershoot <= 1.05f)
    assertEquals(1.0f, sxRest, 0.001f)
    assertEquals(1.0f, syRest, 0.001f)

    // 3. Dynamic 4-shape lip-sync on active speaker vs REST on silent listener
    assertEquals(
      com.example.model.MouthShape.REST,
      com.example.engine.CharacterRigRenderer.resolveDynamicMouthShape(
        baseShape = com.example.model.MouthShape.A,
        isSpeaking = false,
        timeSec = 1.2f,
        lineSeed = 42
      )
    )
    val observedShapes = mutableSetOf<com.example.model.MouthShape>()
    for (step in 0..80) {
      observedShapes.add(
        com.example.engine.CharacterRigRenderer.resolveDynamicMouthShape(
          baseShape = com.example.model.MouthShape.E,
          isSpeaking = true,
          timeSec = step * 0.06f,
          lineSeed = 1337
        )
      )
    }
    assertTrue("Should cycle across all 4 mouth shapes, got $observedShapes", observedShapes.size >= 4)

    // 4. Corner PiP Cutaway Mode detection (CCTV vs Smartphone/Notice vs Standard)
    val cctvCutaway = com.example.model.CutawayBubble(
      label = "Lauki Dance Video Leak",
      icon = "cctv"
    )
    assertEquals(
      com.example.engine.StoryPropEngine.CutawayPipMode.CCTV_MONITOR,
      com.example.engine.StoryPropEngine.resolvePipCardMode(cctvCutaway, "CCTV footage dekh lo!")
    )
    val noticeCutaway = com.example.model.CutawayBubble(
      label = "41 Mobiles Connected",
      icon = "wifi"
    )
    assertEquals(
      com.example.engine.StoryPropEngine.CutawayPipMode.SMARTPHONE_NOTICE,
      com.example.engine.StoryPropEngine.resolvePipCardMode(noticeCutaway, "Panchayat Wi-Fi password notice aur jurmana!")
    )

    // 5. 0.8s B&W punchline on deadpan_zoom_in + 0.8s shocked speed-lines
    val scene = com.example.model.ComedyScene(
      sceneId = "s_test",
      title = "Test",
      backgroundId = "panchayat_bhawan",
      charactersPresent = listOf(
        com.example.model.SceneCharacterPlacement("pradhan_ji", 0.28f, true),
        com.example.model.SceneCharacterPlacement("sachiv_ji", 0.72f, false)
      ),
      dialogueLines = emptyList()
    )
    val deadpanLine = com.example.model.DialogueLine(
      id = "dl_1",
      speakerId = "sachiv_ji",
      text = "Ye kaisa niyam hai?",
      emotion = com.example.model.Emotion.SHOCKED,
      action = com.example.model.CharacterAction.IDLE,
      cameraCue = com.example.model.CameraCue.DEADPAN_ZOOM_IN,
      sfxId = "record_scratch",
      startSec = 10f,
      endSec = 13f
    )
    val planInside = com.example.engine.AutoCameraDirector.evaluateShotPlan(scene, deadpanLine, 10.4f)
    val planAfter = com.example.engine.AutoCameraDirector.evaluateShotPlan(scene, deadpanLine, 11.2f)
    assertTrue("0.8s B&W punchline should be active at +0.4s", planInside.isExplicitBwWindowActive)
    assertTrue("0.8s shocked speed-lines should be active at +0.4s", planInside.isShockedSpeedLinesActive)
    assertFalse("B&W punchline should clear after 0.8s", planAfter.isExplicitBwWindowActive)
    assertFalse("Shocked speed-lines should clear after 0.8s", planAfter.isShockedSpeedLinesActive)

    // 6. 0.35s (±175ms) deterministic whip-pan transition on scene_id changes
    val scene1 = scene.copy(sceneId = "scene_1")
    val scene2 = scene.copy(sceneId = "scene_2")
    val line1 = deadpanLine.copy(id = "l1", startSec = 0f, endSec = 4f)
    val line2 = deadpanLine.copy(id = "l2", startSec = 4f, endSec = 8f)
    val segs = listOf(
      com.example.model.TimelineSegment(0, 0, 0L, 0L, 4000L, scene1, line1),
      com.example.model.TimelineSegment(1, 0, 4000L, 4000L, 8000L, scene2, line2)
    )
    val noIntro = com.example.model.IntroConfig(includeOpeningDisclaimer = false, includeTitleCard = false)
    val atCut = com.example.engine.StageCompositor.computeSceneTransitionWhipState(4000L, noIntro, segs)
    val nearEdge = com.example.engine.StageCompositor.computeSceneTransitionWhipState(4100L, noIntro, segs)
    val outside = com.example.engine.StageCompositor.computeSceneTransitionWhipState(4220L, noIntro, segs)
    assertTrue("Whip-pan peak should be near 1.0 at exact cut seam", atCut.intensity01 > 0.95f)
    assertTrue("Whip-pan should still be active at +100ms inside 0.35s window", nearEdge.intensity01 > 0.25f)
    assertEquals("Whip-pan should be 0 outside ±175ms (0.35s) window", 0f, outside.intensity01, 0.001f)
  }

  @Test
  fun viralFxPack_defaultOffTogglesTickerShoutoutsEasterEggsAndShortsAutoClipper() {
    // 1. Default ViralFxConfig MUST be 100% OFF (zero extra overlays/props)
    val defaultCfg = com.example.model.ViralFxConfig()
    assertFalse(defaultCfg.masterEnabled)
    assertFalse(defaultCfg.isBreakingNewsActive)
    assertFalse(defaultCfg.isNoticeBoardShoutoutsActive)
    assertFalse(defaultCfg.isEasterEggsActive)
    assertTrue(defaultCfg.resolvedEasterEggs(listOf("taped_vip_chair")).isEmpty())

    val breakingLine = com.example.model.DialogueLine(
      id = "b1",
      speakerId = "pradhan_ji",
      text = "गांव में CCTV कांड हो गया!",
      emotion = com.example.model.Emotion.SHOCKED,
      action = com.example.model.CharacterAction.IDLE,
      cameraCue = com.example.model.CameraCue.COMIC_SHAKE,
      sfxId = "dramatic_thud",
      breakingNews = "फुलेरा पंचायत में CCTV कांड!",
      startSec = 10f,
      endSec = 16f
    )
    // When OFF, ticker must return null
    assertNull(
      com.example.engine.ViralSignatureFxEngine.resolveBreakingNewsTrigger(breakingLine, 11.0f, defaultCfg)
    )

    // 2. When ON, ticker triggers for 4.0s on explicit breaking_news / dramatic_thud / CCTV / कांड / जुर्माना
    val tickerOnCfg = defaultCfg.copy(masterEnabled = true, breakingNewsTickerEnabled = true)
    val activeTicker = com.example.engine.ViralSignatureFxEngine.resolveBreakingNewsTrigger(breakingLine, 11.5f, tickerOnCfg)
    assertNotNull("Breaking news ticker should trigger inside 4.0s window when ON", activeTicker)
    assertEquals("फुलेरा पंचायत में CCTV कांड!", activeTicker!!.headline)
    assertNull(
      "Breaking news ticker must auto-clear after 4.0s",
      com.example.engine.ViralSignatureFxEngine.resolveBreakingNewsTrigger(breakingLine, 14.2f, tickerOnCfg)
    )

    val autoKeywordLine = breakingLine.copy(
      id = "b2",
      breakingNews = null,
      sfxId = null,
      cutawayBubble = com.example.model.CutawayBubble(label = "500 रुपये जुर्माना नोटिस", icon = "notice"),
      startSec = 20f,
      endSec = 25f
    )
    val keywordTicker = com.example.engine.ViralSignatureFxEngine.resolveBreakingNewsTrigger(autoKeywordLine, 21.0f, tickerOnCfg)
    assertNotNull("Should auto-trigger on जुर्माना cutaway bubble", keywordTicker)
    assertTrue(keywordTicker!!.headline.contains("500 रुपये जुर्माना नोटिस"))

    // 3. Notice Board Shoutouts merge UI comma-separated input + JSON viewer_shoutouts cleanly
    val shoutoutCfg = defaultCfg.copy(
      masterEnabled = true,
      noticeBoardShoutoutsEnabled = true,
      viewerShoutoutsRaw = "Rahul, Priya, Amit"
    )
    val mergedNames = shoutoutCfg.resolvedShoutoutNames(listOf("Priya", "Vikram"))
    assertEquals(listOf("Rahul", "Priya", "Amit", "Vikram"), mergedNames)

    // 4. Easter eggs default to taped_vip_chair + drone_poster when ON with empty JSON array
    val eggsOnCfg = defaultCfg.copy(masterEnabled = true, easterEggsEnabled = true)
    assertEquals(listOf("taped_vip_chair", "drone_poster"), eggsOnCfg.resolvedEasterEggs(emptyList()))
    assertEquals(listOf("drone_poster"), eggsOnCfg.resolvedEasterEggs(listOf("drone_poster")))

    // 5. 30s Short Auto-Clipper centers 25–35s window around first rimshot_badumtss / comic_shake / record_scratch
    val scene = com.example.model.ComedyScene(
      sceneId = "s_viral",
      title = "Phulera Viral Episode",
      backgroundId = "panchayat_bhawan",
      charactersPresent = listOf(
        com.example.model.SceneCharacterPlacement("pradhan_ji", 0.28f, true),
        com.example.model.SceneCharacterPlacement("sachiv_ji", 0.72f, false)
      ),
      dialogueLines = (0 until 15).map { idx ->
        com.example.model.DialogueLine(
          id = "line_$idx",
          speakerId = if (idx % 2 == 0) "pradhan_ji" else "sachiv_ji",
          text = if (idx == 9) "प्रधान जी, CCTV में आपका लौकी डांस रिकॉर्ड हो गया!" else "संवाद नंबर $idx",
          emotion = if (idx == 9) com.example.model.Emotion.SHOCKED else com.example.model.Emotion.DEADPAN,
          action = com.example.model.CharacterAction.IDLE,
          cameraCue = if (idx == 9) com.example.model.CameraCue.COMIC_SHAKE else com.example.model.CameraCue.WIDE,
          sfxId = if (idx == 9) "rimshot_badumtss" else null,
          startSec = idx * 5f,
          endSec = (idx + 1) * 5f
        )
      }
    )
    val episode = com.example.model.ComedyEpisode(
      episodeId = "ep_viral",
      title = "फुलेरा में CCTV कांड",
      subtitle = "Comedy",
      synopsis = "Comedy",
      scenes = listOf(scene),
      youtubeMetadata = com.example.model.YouTubeMetadata(
        title = "फुलेरा में CCTV कांड",
        description = "Comedy",
        tags = listOf("DeshiKatha"),
        thumbnailHookText = "CCTV कांड",
        thumbnailSubtext = "FULL EPISODE"
      )
    )
    val segs = com.example.engine.VideoExporter.buildTimelineSegments(episode)
    val clipWindow = com.example.engine.ViralSignatureFxEngine.selectViralShortClipWindow(episode, segs, 75_000L)
    val clipDurationMs = clipWindow.endMs - clipWindow.startMs
    assertTrue("Clip window should be 25-35s, got ${clipDurationMs}ms", clipDurationMs in 25_000L..35_000L)
    assertTrue(
      "Clip window [${clipWindow.startMs}, ${clipWindow.endMs}] should contain peak cue at 45000..50000ms",
      clipWindow.startMs <= 45_000L && clipWindow.endMs >= 50_000L
    )

    // 6. YouTube Shorts metadata strictly < 100 chars with #Shorts #DeshiKatha and hashtags in description
    val shortMeta = com.example.engine.ViralSignatureFxEngine.buildYouTubeShortMetadata(episode, clipWindow)
    assertTrue("Short title must be <= 100 chars, got ${shortMeta.title.length}", shortMeta.title.length <= 100)
    assertTrue("Short title must contain #Shorts #DeshiKatha", shortMeta.title.contains("#Shorts #DeshiKatha"))
    assertTrue("Short description must contain #PanchayatComedy", shortMeta.description.contains("#PanchayatComedy"))
    assertTrue("Short description must contain #HindiComedy", shortMeta.description.contains("#HindiComedy"))
  }

  @Test
  fun centralDirector_pureJvmSkyLightingClampingAndOpenSpotPlacement() {
    // 1. Strict Sky Lighting Binding (Day / Evening / Night)
    val daySky = com.example.engine.CentralDirectorEngine.resolveSkyLightingSpec(com.example.model.LightingMode.DAY)
    val eveningSky = com.example.engine.CentralDirectorEngine.resolveSkyLightingSpec(com.example.model.LightingMode.EVENING)
    val nightSky = com.example.engine.CentralDirectorEngine.resolveSkyLightingSpec(com.example.model.LightingMode.NIGHT)
    assertEquals(0xFF62B6FF.toInt(), daySky.skyTopColor)
    assertFalse("Stars MUST be hidden during DAY", daySky.starsVisible)
    assertFalse("Moon MUST be hidden during DAY", daySky.moonVisible)
    assertTrue("Sun MUST be visible during DAY", daySky.sunVisible)

    assertEquals(0xFFF48C42.toInt(), eveningSky.skyMidColor)
    assertFalse("Stars MUST be hidden during EVENING", eveningSky.starsVisible)
    assertFalse("Moon MUST be hidden during EVENING", eveningSky.moonVisible)

    assertEquals(0xFF0B1026.toInt(), nightSky.skyTopColor)
    assertTrue("Stars MUST be visible during NIGHT", nightSky.starsVisible)
    assertTrue("Moon MUST be visible during NIGHT", nightSky.moonVisible)
    assertTrue("Lantern glow MUST be active during NIGHT", nightSky.lanternGlowVisible)

    // 2. Safe stage bounds clamping
    val (clampedX, clampedZ) = com.example.engine.CentralDirectorEngine.clampWorldXZ(99f, -50f)
    assertEquals(5.4f, clampedX, 0.01f)
    assertEquals(-1.2f, clampedZ, 0.01f)

    // 3. findNearestOpenSpot places added character >= 2.4 units from existing actors
    val existing = listOf(
      com.example.model.CustomCastMember("pradhan_ji", -1.6f, 2.2f, com.example.model.FacingMode.RIGHT),
      com.example.model.CustomCastMember("sachiv_ji", 1.6f, 2.2f, com.example.model.FacingMode.LEFT)
    )
    val (spotX, spotZ) = com.example.engine.CentralDirectorEngine.findNearestOpenSpot(existing)
    for (member in existing) {
      val dist = kotlin.math.hypot(spotX - member.x, spotZ - member.z)
      assertTrue("New spot ($spotX, $spotZ) must be >= 2.4 units from ${member.name}, got $dist", dist >= 2.39f)
    }

    // 4. FacingMode editor cycle: LEFT -> RIGHT -> CAMERA -> LEFT
    assertEquals(com.example.model.FacingMode.RIGHT, com.example.model.FacingMode.LEFT.nextEditorFacing())
    assertEquals(com.example.model.FacingMode.CAMERA, com.example.model.FacingMode.RIGHT.nextEditorFacing())
    assertEquals(com.example.model.FacingMode.LEFT, com.example.model.FacingMode.CAMERA.nextEditorFacing())
  }

  @Test
  fun autoShortsStudio_selectsTwoToThreeNonOverlappingClipsAcrossDistinctScenes() {
    val scene1Lines = (0 until 8).map { i ->
      com.example.model.DialogueLine(
        id = "s1_l$i",
        speakerId = "pradhan_ji",
        text = if (i == 4) "प्रधान जी का CCTV में पकड़ा गया बड़ा कांड!" else "फुलेरा पंचायत की मीटिंग चल रही है $i",
        durationMs = 5_000L,
        sfxId = if (i == 4) "rimshot_badumtss" else null,
        cameraCue = com.example.model.CameraCue.WIDE
      )
    }
    val scene2Lines = (0 until 8).map { i ->
      com.example.model.DialogueLine(
        id = "s2_l$i",
        speakerId = "banrakas",
        text = if (i == 4) "देख रहा है बिनोद, जलेबी के नाम पर घोटाला!" else "चाय की दुकान पर गपशप चल रही है $i",
        durationMs = 5_000L,
        sfxId = if (i == 4) "record_scratch" else null,
        cameraCue = if (i == 4) com.example.model.CameraCue.COMIC_SHAKE else com.example.model.CameraCue.WIDE
      )
    }
    val scene3Lines = (0 until 8).map { i ->
      com.example.model.DialogueLine(
        id = "s3_l$i",
        speakerId = "sachiv_ji",
        text = if (i == 4) "ये बायोमेट्रिक मशीन मुझे भी अंगूठा दिखा रही है!" else "दफ्तर में कागज़ चेक हो रहे हैं $i",
        durationMs = 5_000L,
        sfxId = if (i == 4) "dramatic_thud" else null,
        cameraCue = com.example.model.CameraCue.DEADPAN_ZOOM_IN,
        cutawayBubble = if (i == 4) com.example.model.CutawayBubble("₹500 जुर्माना!", "money") else null
      )
    }
    val episode = com.example.model.ComedyEpisode(
      episodeId = "ep_auto_shorts",
      title = "फुलेरा में डिजिटल पंचायत कांड",
      subtitle = "Deshi Katha Comedy",
      synopsis = "Three comedy scenes in Phulera",
      scenes = listOf(
        com.example.model.ComedyScene(sceneId = "scene_panchayat", title = "Panchayat", backgroundId = "panchayat_bhawan", charactersPresent = emptyList(), dialogueLines = scene1Lines),
        com.example.model.ComedyScene(sceneId = "scene_market", title = "Market", backgroundId = "village_market", charactersPresent = emptyList(), dialogueLines = scene2Lines),
        com.example.model.ComedyScene(sceneId = "scene_office", title = "Office", backgroundId = "panchayat_office", charactersPresent = emptyList(), dialogueLines = scene3Lines)
      ),
      youtubeMetadata = com.example.model.YouTubeMetadata(
        title = "फुलेरा में डिजिटल पंचायत कांड",
        description = "Comedy",
        tags = listOf("DeshiKatha"),
        thumbnailHookText = "डिजिटल पंचायत कांड",
        thumbnailSubtext = "FULL EPISODE"
      )
    )
    val segments = com.example.engine.VideoExporter.buildTimelineSegments(episode)
    val clips = com.example.engine.ViralSignatureFxEngine.selectAutoShortsClips(
      episode = episode,
      segments = segments,
      totalDurationMs = 120_000L,
      maxClips = 3
    )

    assertEquals("Should auto-generate 3 distinct Shorts for 120s 3-scene episode", 3, clips.size)
    assertEquals("Should span 3 distinct scenes", 3, clips.map { it.sceneId }.toSet().size)

    for (i in clips.indices) {
      val c = clips[i]
      val durMs = c.endMs - c.startMs
      assertTrue("Clip #${c.index} duration must be 25-35s, got ${durMs}ms", durMs in 25_000L..35_000L)
      assertTrue("Clip #${c.index} YT title must be <= 100 chars", c.youtubeMetadata.title.length <= 100)
      assertTrue("Clip #${c.index} YT title must include #Shorts #DeshiKatha", c.youtubeMetadata.title.contains("#Shorts #DeshiKatha"))
      if (i > 0) {
        val prev = clips[i - 1]
        assertTrue("Clips must not overlap: prev=${prev.startMs}..${prev.endMs}, cur=${c.startMs}..${c.endMs}", c.startMs >= prev.endMs)
      }
    }
  }

  @Test
  fun acesFilmicToneMapping_preservesHighlightsAndValidRange() {
    // 1. Black stays black, midtone maps cleanly, HDR highlights roll off smoothly without hard clipping
    val (r0, g0, b0) = com.example.engine.VillageProceduralTextureCache.applyAcesFilmicToneMapping(0f, 0f, 0f)
    assertEquals(0, r0)
    assertEquals(0, g0)
    assertEquals(0, b0)

    val (rMid, gMid, bMid) = com.example.engine.VillageProceduralTextureCache.applyAcesFilmicToneMapping(0.5f, 0.35f, 0.2f)
    assertTrue("Midtone R should be > G > B: ($rMid,$gMid,$bMid)", rMid > gMid && gMid > bMid)
    assertTrue("Midtone channels must be within 0..255", rMid in 1..254 && gMid in 1..254 && bMid in 1..254)

    val (rHdr, gHdr, bHdr) = com.example.engine.VillageProceduralTextureCache.applyAcesFilmicToneMapping(3.5f, 1.8f, 0.9f)
    assertTrue("HDR bright R should exceed midtone R smoothly: $rHdr vs $rMid", rHdr > rMid && rHdr <= 255)
    assertTrue("HDR channels stay strictly clamped 0..255", gHdr in 0..255 && bHdr in 0..255)

    // 2. sRGB to linear monotonicity & bounds
    val linLow = com.example.engine.VillageProceduralTextureCache.srgbByteToLinear(64)
    val linMid = com.example.engine.VillageProceduralTextureCache.srgbByteToLinear(128)
    val linHigh = com.example.engine.VillageProceduralTextureCache.srgbByteToLinear(255)
    assertTrue("sRGB->linear must be strictly increasing: $linLow < $linMid < $linHigh", linLow < linMid && linMid < linHigh)
    assertEquals(1.0f, linHigh, 0.001f)
  }

  @Test
  fun village3DEngine_handlesAllHeroStoryPropsAndAliases() {
    val expectedHandled = listOf(
      "wifi_router", "router", "wifi",
      "cctv_camera", "cctv",
      "vip_chair", "broken_chair",
      "office_desk", "office_table",
      "jalebi_stall", "chai_tapri",
      "water_bucket", "balti", "bucket",
      "biometric_machine", "biometric_stand"
    )
    for (id in expectedHandled) {
      assertTrue("Expected Village3DEngine.handlesStageObjectId($id) to be true", com.example.engine.Village3DEngine.handlesStageObjectId(id))
    }
  }

  @Test
  fun dailyPublishScheduler_evaluatesIstWindowsCutoffAndStaggeredShorts() {
    val isoFmt = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssXXX", java.util.Locale.US)

    // 1. Before 6:00 AM IST (e.g. 5:15 AM IST)
    val earlyMorningMs = isoFmt.parse("2026-12-09T05:15:00+05:30")!!.time
    val earlyMorningSnap = com.example.youtube.DailyPublishScheduler.evaluate(earlyMorningMs)
    assertEquals(com.example.youtube.StudioWindowPhase.BEFORE_WINDOW, earlyMorningSnap.phase)
    assertFalse(earlyMorningSnap.isWindowOpen)
    assertFalse(earlyMorningSnap.isPastTodayCutoff)
    assertEquals("⏳ Today's Episode Window opens at 6:00 AM", earlyMorningSnap.windowBannerText)
    assertEquals("2026-12-09T19:00:00+05:30", earlyMorningSnap.targetPublishAtIso)
    assertEquals(com.example.youtube.DailyPublishMode.SCHEDULE_7PM_IST, earlyMorningSnap.recommendedDefaultMode)

    // 2. Inside 6:00 AM - 6:50 PM IST window (both morning 11:30 AM and afternoon 4:15 PM IST)
    val morningMs = isoFmt.parse("2026-12-09T11:30:00+05:30")!!.time
    val morningSnap = com.example.youtube.DailyPublishScheduler.evaluate(morningMs)
    assertEquals(com.example.youtube.StudioWindowPhase.OPEN_BEFORE_CUTOFF, morningSnap.phase)
    assertTrue(morningSnap.isWindowOpen)
    assertFalse(morningSnap.isPastTodayCutoff)
    assertEquals("🟢 Upload Window Open (6 AM – 9 PM) • Target: 7:00 PM Publish", morningSnap.windowBannerText)
    assertEquals("2026-12-09T19:00:00+05:30", morningSnap.targetPublishAtIso)
    assertEquals(com.example.youtube.DailyPublishMode.SCHEDULE_7PM_IST, morningSnap.recommendedDefaultMode)

    val openBeforeCutoffMs = isoFmt.parse("2026-12-09T16:15:00+05:30")!!.time
    val openSnap = com.example.youtube.DailyPublishScheduler.evaluate(openBeforeCutoffMs)
    assertEquals(com.example.youtube.StudioWindowPhase.OPEN_BEFORE_CUTOFF, openSnap.phase)
    assertTrue(openSnap.isWindowOpen)
    assertFalse(openSnap.isPastTodayCutoff)
    assertTrue(openSnap.windowBannerText.contains("🟢 Upload Window Open (6 AM – 9 PM) • Target: 7:00 PM Publish"))
    assertEquals("2026-12-09T19:00:00+05:30", openSnap.targetPublishAtIso)
    assertEquals(com.example.youtube.DailyPublishMode.SCHEDULE_7PM_IST, openSnap.recommendedDefaultMode)

    // 3. Past 6:50 PM IST inside 6:00 AM - 9:00 PM window (e.g. 7:30 PM IST -> defaults Publish Now, schedule rolls to Tomorrow 7:00 PM IST)
    val openPastCutoffMs = isoFmt.parse("2026-12-09T19:30:00+05:30")!!.time
    val pastCutoffSnap = com.example.youtube.DailyPublishScheduler.evaluate(openPastCutoffMs)
    assertEquals(com.example.youtube.StudioWindowPhase.OPEN_PAST_CUTOFF, pastCutoffSnap.phase)
    assertTrue(pastCutoffSnap.isWindowOpen)
    assertTrue(pastCutoffSnap.isPastTodayCutoff)
    assertEquals("🟢 Upload Window Open (6 AM – 9 PM) • Target: 7:00 PM Publish", pastCutoffSnap.windowBannerText)
    assertEquals(com.example.youtube.DailyPublishMode.PUBLISH_IMMEDIATELY, pastCutoffSnap.recommendedDefaultMode)
    assertEquals("2026-12-10T19:00:00+05:30", pastCutoffSnap.targetPublishAtIso)
    assertTrue(pastCutoffSnap.scheduleToggleLabel.contains("Schedule Tomorrow 7:00 PM IST"))
    assertTrue(pastCutoffSnap.publishNowToggleLabel.contains("Publish Now"))

    // 4. Staggered Shorts slots (Short #1 -> 7:30 PM, Short #2 -> 8:00 PM when Schedule mode active; IMMEDIATE -> public & null)
    val slot1 = openSnap.defaultShortSlotForClip(1, com.example.youtube.DailyPublishMode.SCHEDULE_7PM_IST)
    val slot2 = openSnap.defaultShortSlotForClip(2, com.example.youtube.DailyPublishMode.SCHEDULE_7PM_IST)
    val slotImmediate = openSnap.defaultShortSlotForClip(1, com.example.youtube.DailyPublishMode.PUBLISH_IMMEDIATELY)

    assertEquals(com.example.youtube.ShortPublishSlot.STAGGER_7_30_PM, slot1)
    assertEquals(com.example.youtube.ShortPublishSlot.STAGGER_8_00_PM, slot2)
    assertEquals(com.example.youtube.ShortPublishSlot.IMMEDIATE, slotImmediate)

    assertEquals("2026-12-09T19:30:00+05:30", openSnap.resolveShortPublishAtIso(slot1))
    assertEquals("2026-12-09T20:00:00+05:30", openSnap.resolveShortPublishAtIso(slot2))
    assertNull(openSnap.resolveShortPublishAtIso(slotImmediate))

    assertEquals("private", openSnap.resolveShortPrivacy(slot1, "public"))
    assertEquals("public", openSnap.resolveShortPrivacy(slotImmediate, "private"))
  }

  @Test
  fun googleDriveSyncClient_queriesDailyFolderAndSelectsNewestEpisodeAssets() {
    val folderQuery = com.example.youtube.GoogleDriveSyncClient.buildFolderSearchQuery()
    assertEquals(
      "mimeType = 'application/vnd.google-apps.folder' and name = 'Deshi Katha Daily' and trashed = false",
      folderQuery
    )
    assertEquals(
      "'folder_abc_123' in parents and trashed = false",
      com.example.youtube.GoogleDriveSyncClient.buildFolderChildrenQuery("folder_abc_123")
    )

    val entries = listOf(
      com.example.youtube.DriveFileEntry(
        id = "subfolder_1",
        name = "Archive",
        mimeType = "application/vnd.google-apps.folder",
        modifiedTime = "2026-12-09T18:59:00.000Z",
        sizeBytes = 0L
      ),
      com.example.youtube.DriveFileEntry(
        id = "mp4_old",
        name = "episode_ep11.mp4",
        mimeType = "video/mp4",
        modifiedTime = "2026-12-08T14:00:00.000Z",
        sizeBytes = 42_000_000L
      ),
      com.example.youtube.DriveFileEntry(
        id = "mp4_new",
        name = "today_ep12_voice.mp4",
        mimeType = "video/mp4",
        modifiedTime = "2026-12-09T14:20:00.000Z",
        sizeBytes = 48_500_000L
      ),
      com.example.youtube.DriveFileEntry(
        id = "mp3_newer_ignored_when_mp4_present",
        name = "backup_audio.mp3",
        mimeType = "audio/mpeg",
        modifiedTime = "2026-12-09T14:25:00.000Z",
        sizeBytes = 5_200_000L
      ),
      com.example.youtube.DriveFileEntry(
        id = "json_old",
        name = "director_old.json",
        mimeType = "application/json",
        modifiedTime = "2026-12-08T14:01:00.000Z",
        sizeBytes = 12_000L
      ),
      com.example.youtube.DriveFileEntry(
        id = "json_new",
        name = "today_ep12_director.json",
        mimeType = "application/json",
        modifiedTime = "2026-12-09T14:22:00.000Z",
        sizeBytes = 15_400L
      ),
      com.example.youtube.DriveFileEntry(
        id = "thumb_old",
        name = "thumb_v1.png",
        mimeType = "image/png",
        modifiedTime = "2026-12-09T10:00:00.000Z",
        sizeBytes = 450_000L
      ),
      com.example.youtube.DriveFileEntry(
        id = "thumb_new",
        name = "today_ep12_thumb.jpg",
        mimeType = "image/jpeg",
        modifiedTime = "2026-12-09T14:24:00.000Z",
        sizeBytes = 512_000L
      )
    )

    val selected = com.example.youtube.GoogleDriveSyncClient.selectLatestEpisodeFiles(entries)
    assertTrue(selected.hasAnyEpisodeAsset)
    assertEquals("mp4_new", selected.mediaFile?.id)
    assertEquals("today_ep12_voice.mp4", selected.mediaFile?.name)
    assertEquals("json_new", selected.directorJsonFile?.id)
    assertEquals("today_ep12_director.json", selected.directorJsonFile?.name)
    assertEquals("thumb_new", selected.thumbnailFile?.id)
    assertEquals("today_ep12_thumb.jpg", selected.thumbnailFile?.name)

    // Verify fallback to newest audio if no .mp4 exists
    val audioOnlySelection = com.example.youtube.GoogleDriveSyncClient.selectLatestEpisodeFiles(
      entries.filterNot { it.resolvedExtension == "mp4" }
    )
    assertEquals("mp3_newer_ignored_when_mp4_present", audioOnlySelection.mediaFile?.id)
  }

  @Test
  fun allInOneSchedulePlan_resolvesMainAndThreeStaggeredShortsAcrossModes() {
    val isoFmt = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssXXX", java.util.Locale.US)

    // 1. Inside 3:00 PM - 6:50 PM IST window -> Today 7:00 PM + 7:30 / 8:00 / 8:30 PM IST
    val beforeCutoffMs = isoFmt.parse("2026-12-09T15:30:00+05:30")!!.time
    val beforeSnap = com.example.youtube.DailyPublishScheduler.evaluate(beforeCutoffMs)
    val todayPlan = com.example.youtube.DailyPublishScheduler.buildAllInOneSchedulePlan(
      snapshot = beforeSnap,
      activeMode = com.example.youtube.DailyPublishMode.SCHEDULE_7PM_IST,
      shortCount = 3
    )
    assertEquals("private", todayPlan.mainEpisode.privacyStatus)
    assertEquals("2026-12-09T19:00:00+05:30", todayPlan.mainEpisode.publishAtIso)
    assertEquals(3, todayPlan.shortTargets.size)
    assertEquals("2026-12-09T19:30:00+05:30", todayPlan.shortTargetForIndex(1).publishAtIso)
    assertEquals("2026-12-09T20:00:00+05:30", todayPlan.shortTargetForIndex(2).publishAtIso)
    assertEquals("2026-12-09T20:30:00+05:30", todayPlan.shortTargetForIndex(3).publishAtIso)

    // 2. Past 6:50 PM IST cutoff -> Schedule mode rolls all 4 slots cleanly to Tomorrow
    val pastCutoffMs = isoFmt.parse("2026-12-09T19:15:00+05:30")!!.time
    val pastSnap = com.example.youtube.DailyPublishScheduler.evaluate(pastCutoffMs)
    val tomorrowPlan = com.example.youtube.DailyPublishScheduler.buildAllInOneSchedulePlan(
      snapshot = pastSnap,
      activeMode = com.example.youtube.DailyPublishMode.SCHEDULE_7PM_IST,
      shortCount = 3
    )
    assertEquals("2026-12-10T19:00:00+05:30", tomorrowPlan.mainEpisode.publishAtIso)
    assertEquals("2026-12-10T19:30:00+05:30", tomorrowPlan.shortTargetForIndex(1).publishAtIso)
    assertEquals("2026-12-10T20:00:00+05:30", tomorrowPlan.shortTargetForIndex(2).publishAtIso)
    assertEquals("2026-12-10T20:30:00+05:30", tomorrowPlan.shortTargetForIndex(3).publishAtIso)

    // 3. Publish Immediately mode -> Main public now, Shorts staggered +30m / +60m / +90m
    val immediatePlan = com.example.youtube.DailyPublishScheduler.buildAllInOneSchedulePlan(
      snapshot = pastSnap,
      activeMode = com.example.youtube.DailyPublishMode.PUBLISH_IMMEDIATELY,
      shortOverrides = mapOf(2 to com.example.youtube.ShortPublishSlot.IMMEDIATE),
      shortCount = 3
    )
    assertEquals("public", immediatePlan.mainEpisode.privacyStatus)
    assertNull(immediatePlan.mainEpisode.publishAtIso)
    assertEquals("private", immediatePlan.shortTargetForIndex(1).privacyStatus)
    assertEquals("2026-12-09T19:45:00+05:30", immediatePlan.shortTargetForIndex(1).publishAtIso)
    // Short #2 overridden to IMMEDIATE -> public & null
    assertEquals("public", immediatePlan.shortTargetForIndex(2).privacyStatus)
    assertNull(immediatePlan.shortTargetForIndex(2).publishAtIso)
    // Short #3 -> +90m staggered
    assertEquals("private", immediatePlan.shortTargetForIndex(3).privacyStatus)
    assertEquals("2026-12-09T20:45:00+05:30", immediatePlan.shortTargetForIndex(3).publishAtIso)
  }

  @Test
  fun landscapeModalLayoutState_neverDoubleRotatesWhenViewportIsAlreadyLandscape() {
    // Device/browser already in landscape -> ZERO rotation even when Landscape target is true
    val alreadyLandscape = com.example.ui.resolveLandscapeModalLayoutState(
      viewportWidthPx = 1920,
      viewportHeightPx = 1080,
      isLandscapeTarget = true
    )
    assertFalse(alreadyLandscape.isPortraitViewport)
    assertFalse(alreadyLandscape.shouldApplyPortraitRotationFallback)

    // Viewport stayed portrait after tapping Landscape -> apply 90-deg rotated fallback
    val stillPortrait = com.example.ui.resolveLandscapeModalLayoutState(
      viewportWidthPx = 1080,
      viewportHeightPx = 1920,
      isLandscapeTarget = true
    )
    assertTrue(stillPortrait.isPortraitViewport)
    assertTrue(stillPortrait.shouldApplyPortraitRotationFallback)

    // Fullscreen Portrait preview (`isLandscapeTarget = false`) -> never apply 90-deg landscape fallback
    val portraitFull = com.example.ui.resolveLandscapeModalLayoutState(
      viewportWidthPx = 1080,
      viewportHeightPx = 1920,
      isLandscapeTarget = false
    )
    assertTrue(portraitFull.isPortraitViewport)
    assertFalse(portraitFull.shouldApplyPortraitRotationFallback)

    // Unmeasured 0x0 transient dimensions -> never apply premature rotation
    val unmeasured = com.example.ui.resolveLandscapeModalLayoutState(
      viewportWidthPx = 0,
      viewportHeightPx = 0,
      isLandscapeTarget = true
    )
    assertFalse(unmeasured.shouldApplyPortraitRotationFallback)
  }

  @Test
  fun shortVerticalCamera_centersSpeakerWorldXInPureJvmPoseEvaluation() {
    val lineLeft = com.example.model.DialogueLine(
      id = "line_left",
      speakerId = "pradhan_ji",
      text = "Left speaker line",
      emotion = com.example.model.Emotion.LAUGH,
      action = com.example.model.CharacterAction.EXPLAIN,
      cameraCue = com.example.model.CameraCue.WIDE_TWO_SHOT,
      startSec = 3.0f,
      endSec = 6.0f
    )
    val scene = com.example.model.ComedyScene(
      sceneId = "s_shorts_pure",
      title = "Courtyard",
      backgroundId = "panchayat_bhawan",
      startSec = 0f,
      charactersPresent = listOf(
        com.example.model.SceneCharacterPlacement("pradhan_ji", 0.27f, facingRight = true),
        com.example.model.SceneCharacterPlacement("sachiv_ji", 0.73f, facingRight = false)
      ),
      dialogueLines = listOf(lineLeft)
    )
    val rigState = com.example.engine.CinemaDroneDirector.CameraRigState()
    val camTransform = com.example.engine.CameraFxEngine.ComputedCameraTransform(
      focusX = 540f, focusY = 960f, zoom = 1.20f, tiltDeg = 0f, tx = 0f, ty = 0f, isBwActive = false
    )
    val shotPlan = com.example.engine.AutoCameraDirector.ShotPlan(
      targetXNorm = 0.27f,
      targetYNorm = 0.50f,
      targetZoom = 1.20f,
      targetTiltDeg = 0f,
      easeDurationSec = 0.35f,
      isMidLineReactionCut = false,
      reactionTargetId = null,
      isExplicitBwWindowActive = false,
      bwFreezeElapsedSec = 0f,
      bwFreezeTimestampSec = null
    )
    val leftPose = com.example.engine.CinemaDroneDirector.evaluateCameraPose(
      rigState = rigState,
      scene = scene,
      activeLine = lineLeft,
      timeSec = 3.5f,
      shotPlan = shotPlan,
      camTransform = camTransform,
      width = 1080f,
      height = 1920f,
      isSoloMode = false,
      speakerWorldXOverride = -1.9f,
      isShortVerticalMode = true
    )
    assertEquals(-1.9f, leftPose.lookAt.x, 0.05f)
    assertEquals(50.0f, leftPose.fovDeg, 0.01f)
    assertEquals(2.2f - 7.0f, leftPose.pos.z, 0.01f)

    val rightPose = com.example.engine.CinemaDroneDirector.evaluateCameraPose(
      rigState = rigState,
      scene = scene,
      activeLine = lineLeft,
      timeSec = 3.85f,
      shotPlan = shotPlan.copy(targetXNorm = 0.73f),
      camTransform = camTransform,
      width = 1080f,
      height = 1920f,
      isSoloMode = false,
      speakerWorldXOverride = 1.9f,
      isShortVerticalMode = true
    )
    assertEquals(1.9f, rightPose.lookAt.x, 0.05f)
    assertEquals(50.0f, rightPose.fovDeg, 0.01f)
    assertEquals(2.2f - 7.0f, rightPose.pos.z, 0.01f)
    assertEquals(0.25f, com.example.engine.CentralDirectorEngine.SPEAKER_PAN_EASE_SEC, 0.001f)
  }

  @Test
  fun listenerArmsStayFrozenAtSidesWhileActiveSpeakerGesturesFreely() {
    // 1. Non-speaking listener: arms remain completely still across time even if EXPLAIN/POINT/ANGRY/EAR_COVER are passed
    val listenerT0 = com.example.engine.CharacterRigRenderer.resolveArmGestureTargets(
      isSpeaking = false,
      action = com.example.model.CharacterAction.EXPLAIN,
      emotion = com.example.model.Emotion.SHOCKED,
      interaction = com.example.model.StoryInteraction.MEGAPHONE_BLAST,
      interactionProgress = 0.5f,
      listenerReaction = com.example.model.ListenerReaction.EAR_COVER,
      hasActiveHandProp = false,
      isDeadpanCameraStare = false,
      isReacting = true,
      timeSec = 1.0f,
      phaseOffset = 0.5f,
      voiceEnergy = 0f
    )
    val listenerT1 = com.example.engine.CharacterRigRenderer.resolveArmGestureTargets(
      isSpeaking = false,
      action = com.example.model.CharacterAction.POINT,
      emotion = com.example.model.Emotion.ANGRY,
      interaction = com.example.model.StoryInteraction.BIOMETRIC_SCAN_FAIL,
      interactionProgress = 0.6f,
      listenerReaction = com.example.model.ListenerReaction.FACEPALM,
      hasActiveHandProp = false,
      isDeadpanCameraStare = false,
      isReacting = true,
      timeSec = 2.4f,
      phaseOffset = 0.5f,
      voiceEnergy = 0f
    )
    assertFalse("Non-speaking listener should not be flagged as gesturing", listenerT0.isGesturing)
    assertEquals("Listener left arm must stay stationary at side (12 deg)", 12f, listenerT0.leftArmAngle, 0.01f)
    assertEquals("Listener left arm must not wave over time", listenerT0.leftArmAngle, listenerT1.leftArmAngle, 0.01f)
    assertEquals("Listener right arm must stay stationary at side (-12 deg)", -12f, listenerT0.rightArmAngle, 0.01f)
    assertEquals("Listener right arm must not wave over time", listenerT0.rightArmAngle, listenerT1.rightArmAngle, 0.01f)
    assertTrue("Listener head tilt must stay within subtle ±3.0 deg nod range", listenerT0.headTiltDeg in -3.0f..3.0f)
    assertTrue("Listener head tilt must stay within subtle ±3.0 deg nod range", listenerT1.headTiltDeg in -3.0f..3.0f)

    // 2. Calm Natural Default Hands: active speaker keeps BOTH arms still at sides on IDLE; subtle single-arm gesture on EXPLAIN
    val speakerCalmT0 = com.example.engine.CharacterRigRenderer.resolveArmGestureTargets(
      isSpeaking = true,
      action = com.example.model.CharacterAction.IDLE,
      emotion = com.example.model.Emotion.ANGRY,
      interaction = com.example.model.StoryInteraction.NONE,
      interactionProgress = 0.3f,
      listenerReaction = null,
      hasActiveHandProp = false,
      isDeadpanCameraStare = false,
      isReacting = false,
      timeSec = 1.0f,
      phaseOffset = 0.5f,
      voiceEnergy = 0.85f
    )
    val speakerCalmT1 = com.example.engine.CharacterRigRenderer.resolveArmGestureTargets(
      isSpeaking = true,
      action = com.example.model.CharacterAction.IDLE,
      emotion = com.example.model.Emotion.ANGRY,
      interaction = com.example.model.StoryInteraction.NONE,
      interactionProgress = 0.5f,
      listenerReaction = null,
      hasActiveHandProp = false,
      isDeadpanCameraStare = false,
      isReacting = false,
      timeSec = 1.65f,
      phaseOffset = 0.5f,
      voiceEnergy = 0.85f
    )
    assertFalse("Default IDLE speaking hands must stay calm/still (no automatic flapping)", speakerCalmT0.isGesturing)
    assertEquals("Calm speaker left arm stays stationary at side", 12f, speakerCalmT0.leftArmAngle, 0.01f)
    assertEquals("Calm speaker right arm stays stationary at side", -12f, speakerCalmT0.rightArmAngle, 0.01f)
    assertEquals("Calm speaker right arm must not flap over time", speakerCalmT0.rightArmAngle, speakerCalmT1.rightArmAngle, 0.01f)

    // 2b. Subtle single-arm EXPLAIN gesture ONLY on active_speaker (left arm remains stationary at side)
    val speakerExplain = com.example.engine.CharacterRigRenderer.resolveArmGestureTargets(
      isSpeaking = true,
      action = com.example.model.CharacterAction.EXPLAIN,
      emotion = com.example.model.Emotion.SARCASTIC,
      interaction = com.example.model.StoryInteraction.NONE,
      interactionProgress = 0.4f,
      listenerReaction = null,
      hasActiveHandProp = false,
      isDeadpanCameraStare = false,
      isReacting = false,
      timeSec = 1.2f,
      phaseOffset = 0.5f,
      voiceEnergy = 0.8f
    )
    assertTrue("Active speaker EXPLAIN should animate subtle single-arm gesture", speakerExplain.isGesturing)
    assertEquals("Single-arm EXPLAIN keeps left arm still at side", 12f, speakerExplain.leftArmAngle, 0.01f)
    assertTrue("Subtle EXPLAIN right arm stays in controlled conversational range", speakerExplain.rightArmAngle in -55f..-32f)

    // 3. Explicit POINT cue on active speaker OR explicit manual editor gesture activates clean single-arm gesture
    val speakerPoint = com.example.engine.CharacterRigRenderer.resolveArmGestureTargets(
      isSpeaking = true,
      action = com.example.model.CharacterAction.POINT,
      emotion = com.example.model.Emotion.ANGRY,
      interaction = com.example.model.StoryInteraction.NONE,
      interactionProgress = 0.3f,
      listenerReaction = null,
      hasActiveHandProp = false,
      isDeadpanCameraStare = false,
      isReacting = false,
      timeSec = 1.0f,
      phaseOffset = 0.5f,
      voiceEnergy = 0.85f
    )
    assertTrue("Explicit POINT action on active speaker must gesture", speakerPoint.isGesturing)
    assertEquals("Single-arm gesture keeps left arm still at side", 12f, speakerPoint.leftArmAngle, 0.01f)
    assertTrue("Single-arm POINT raises right arm (< -65 deg)", speakerPoint.rightArmAngle < -65f)

    val manualExplain = com.example.engine.CharacterRigRenderer.resolveArmGestureTargets(
      isSpeaking = false,
      action = com.example.model.CharacterAction.IDLE,
      emotion = com.example.model.Emotion.ANGRY,
      interaction = com.example.model.StoryInteraction.NONE,
      interactionProgress = 0f,
      listenerReaction = null,
      hasActiveHandProp = false,
      isDeadpanCameraStare = false,
      isReacting = false,
      timeSec = 1.0f,
      phaseOffset = 0.2f,
      voiceEnergy = 0.5f,
      manualHandGesture = com.example.model.ManualHandGesture.EXPLAIN
    )
    assertTrue("Explicit manual editor EXPLAIN gesture must animate", manualExplain.isGesturing)
    assertTrue("Manual EXPLAIN raises right arm cleanly", manualExplain.rightArmAngle < -45f)
  }

  @Test
  fun strictDaySkyAndWordBoundaryLightingResolution_neverLeaksNightModeOnDayScenes() {
    assertEquals(
      com.example.model.LightingMode.DAY,
      com.example.engine.ScriptEntityDetector.resolveLightingMode("day")
    )
    assertEquals(
      com.example.model.LightingMode.DAY,
      com.example.engine.ScriptEntityDetector.resolveLightingMode("SCENE 1: panchayat_bhawan | day | baraat")
    )
    assertEquals(
      com.example.model.LightingMode.DAY,
      com.example.engine.ScriptEntityDetector.resolveLightingMode("gujarat panchayat morning")
    )
    assertEquals(
      com.example.model.LightingMode.NIGHT,
      com.example.engine.ScriptEntityDetector.resolveLightingMode("night")
    )
    assertEquals(
      com.example.model.LightingMode.NIGHT,
      com.example.engine.ScriptEntityDetector.resolveLightingMode("panchayat_bhawan | raat")
    )
    assertEquals(
      com.example.model.LightingMode.EVENING,
      com.example.engine.ScriptEntityDetector.resolveLightingMode("evening")
    )
    assertEquals(1080, com.example.model.StageAspectPreset.PORTRAIT_9_16.previewWidth)
    assertEquals(1920, com.example.model.StageAspectPreset.PORTRAIT_9_16.previewHeight)
  }

  @Test
  fun instagramReelsAutoPosting_webhookPayloadAndQueueBadgesWorkDeterministically() {
    val episode = com.example.model.ComedyEpisode(
      episodeId = "ep_ig_test",
      title = "फुलेरा की डिजिटल शादी और ड्रोन वाला पंगा",
      subtitle = "Deshi Katha",
      synopsis = "Banrakas and Sachiv Ji comedy",
      scenes = listOf(
        com.example.model.ComedyScene(
          sceneId = "s_ig_1",
          title = "Banrakas Drone Raid",
          backgroundId = "panchayat_bhawan",
          lighting = com.example.model.LightingMode.DAY,
          charactersPresent = listOf(
            com.example.model.SceneCharacterPlacement("banrakas", 0.27f, facingRight = true),
            com.example.model.SceneCharacterPlacement("sachiv_ji", 0.73f, facingRight = false)
          ),
          dialogueLines = listOf(
            com.example.model.DialogueLine(
              id = "l_ig_1",
              speakerId = "banrakas",
              text = "देख रहे हो बिनोद, पंचायत का ड्रोन भी अब लौकी ढूंढ रहा है!",
              emotion = com.example.model.Emotion.LAUGH,
              action = com.example.model.CharacterAction.POINT,
              cameraCue = com.example.model.CameraCue.COMIC_SHAKE,
              startSec = 0f,
              endSec = 6f
            )
          )
        )
      ),
      youtubeMetadata = com.example.model.YouTubeMetadata(
        title = "फुलेरा की डिजिटल शादी",
        description = "Deshi Katha",
        tags = listOf("DeshiKatha"),
        thumbnailHookText = "फुलेरा की डिजिटल शादी",
        thumbnailSubtext = "NEW EPISODE"
      )
    )
    val peakLine = episode.scenes.first().dialogueLines.first()
    val caption = com.example.engine.ViralSignatureFxEngine.buildInstagramReelsCaption(
      episode = episode,
      peakLine = peakLine,
      hookHeadline = "देख रहे हो बिनोद, पंचायत का ड्रोन!"
    )
    assertTrue("Caption must include punchy Hindi hook from dialogue", caption.contains("देख रहे हो बिनोद"))
    assertTrue(
      "Caption must include required Hindi CTA and @deshikatha follow line",
      caption.contains("💬 कमेंट में अपनी राय बताओ!\n🎬 पूरा एपिसोड YouTube पर (Link in Bio) — @deshikatha को फॉलो करें!")
    )
    assertTrue(
      "Caption must include required Instagram Reels hashtags",
      caption.contains("#DeshiKatha #PanchayatComedy #Banrakas #SachivJi #Phulera #HindiComedy #DesiAnimation #ReelsIndia #ViralReels")
    )

    // 1. Main 16:9 Long Video: is_short = false and also_instagram = false ALWAYS
    val mainPayload = com.example.youtube.MakeWebhookClient.buildWebhookPayload(
      rawVideoFileUrl = "https://res.cloudinary.com/demo/video/upload/v1/main_episode_16x9.mp4",
      title = "फुलेरा की डिजिटल शादी | Deshi Katha",
      description = "Full Episode Description",
      tags = listOf("DeshiKatha", "PanchayatComedy"),
      privacy = "private",
      scheduleTime = "2026-12-09T19:00:00+05:30",
      madeForKids = false,
      isShort = false,
      thumbnailUrl = "https://res.cloudinary.com/demo/image/upload/v1/main_thumb_16x9.png",
      alsoInstagram = true, // Even if true is passed, Main 16:9 forces also_instagram = false
      instagramCaption = caption
    )
    assertFalse("Main 16:9 video must pass is_short = false", mainPayload.is_short)
    assertFalse("Main 16:9 video must pass also_instagram = false", mainPayload.also_instagram)
    assertEquals(
      "https://res.cloudinary.com/demo/video/upload/v1/main_episode_16x9.mp4",
      mainPayload.url
    )
    assertEquals(
      "https://res.cloudinary.com/demo/video/upload/v1/main_episode_16x9.mp4",
      mainPayload.video_url
    )
    assertEquals(
      "https://res.cloudinary.com/demo/image/upload/v1/main_thumb_16x9.png",
      mainPayload.thumbnail_url
    )
    val mainJson = mainPayload.toJsonString()
    assertTrue(mainJson.contains("\"url\":\"https://res.cloudinary.com/demo/video/upload/v1/main_episode_16x9.mp4\""))
    assertTrue(mainJson.contains("\"video_url\":\"https://res.cloudinary.com/demo/video/upload/v1/main_episode_16x9.mp4\""))
    assertTrue(mainJson.contains("\"thumbnail_url\":\"https://res.cloudinary.com/demo/image/upload/v1/main_thumb_16x9.png\""))
    assertTrue(mainJson.contains("\"is_short\":false"))
    assertTrue(mainJson.contains("\"also_instagram\":false"))

    // 2. 9:16 Auto-Short with Instagram Toggle ON: is_short = true, also_instagram = true, url, video_url, thumbnail_url, instagram_caption
    val shortPayloadOn = com.example.youtube.MakeWebhookClient.buildWebhookPayload(
      rawVideoFileUrl = "https://res.cloudinary.com/demo/video/upload/v1/short_1_9x16.mp4",
      title = "देख रहे हो बिनोद! #Shorts #DeshiKatha",
      description = "Short Description",
      tags = listOf("Shorts", "DeshiKatha"),
      privacy = "private",
      scheduleTime = "2026-12-09T19:30:00+05:30",
      madeForKids = false,
      isShort = true,
      thumbnailUrl = "https://res.cloudinary.com/demo/image/upload/v1/short_1_thumb_9x16.png",
      alsoInstagram = true,
      instagramCaption = caption
    )
    assertTrue("9:16 Short must pass is_short = true", shortPayloadOn.is_short)
    assertTrue("9:16 Short with toggle ON must pass also_instagram = true", shortPayloadOn.also_instagram)
    assertEquals(
      "https://res.cloudinary.com/demo/video/upload/v1/short_1_9x16.mp4",
      shortPayloadOn.url
    )
    assertEquals(
      "https://res.cloudinary.com/demo/video/upload/v1/short_1_9x16.mp4",
      shortPayloadOn.video_url
    )
    assertEquals(
      "https://res.cloudinary.com/demo/image/upload/v1/short_1_thumb_9x16.png",
      shortPayloadOn.thumbnail_url
    )
    assertEquals(caption, shortPayloadOn.instagram_caption)
    val shortOnJson = shortPayloadOn.toJsonString()
    assertTrue(shortOnJson.contains("\"url\":\"https://res.cloudinary.com/demo/video/upload/v1/short_1_9x16.mp4\""))
    assertTrue(shortOnJson.contains("\"video_url\":\"https://res.cloudinary.com/demo/video/upload/v1/short_1_9x16.mp4\""))
    assertTrue(shortOnJson.contains("\"thumbnail_url\":\"https://res.cloudinary.com/demo/image/upload/v1/short_1_thumb_9x16.png\""))
    assertTrue(shortOnJson.contains("\"is_short\":true"))
    assertTrue(shortOnJson.contains("\"also_instagram\":true"))
    assertTrue(shortOnJson.contains("\"instagram_caption\":"))

    // 3. 9:16 Auto-Short with Instagram Toggle OFF: is_short = true, also_instagram = false
    val shortPayloadOff = com.example.youtube.MakeWebhookClient.buildWebhookPayload(
      rawVideoFileUrl = "https://res.cloudinary.com/demo/video/upload/v1/short_1_9x16.mp4",
      title = "देख रहे हो बिनोद! #Shorts #DeshiKatha",
      description = "Short Description",
      tags = listOf("Shorts", "DeshiKatha"),
      privacy = "private",
      scheduleTime = "2026-12-09T19:30:00+05:30",
      madeForKids = false,
      isShort = true,
      thumbnailUrl = "https://res.cloudinary.com/demo/image/upload/v1/short_1_thumb_9x16.png",
      alsoInstagram = false,
      instagramCaption = caption
    )
    assertTrue("9:16 Short must pass is_short = true", shortPayloadOff.is_short)
    assertFalse("9:16 Short with toggle OFF must pass also_instagram = false", shortPayloadOff.also_instagram)

    // 4. Missing or empty Cloudinary MP4 URL throws IllegalArgumentException before calling Make.com
    val missingUrlError = runCatching {
      com.example.youtube.MakeWebhookClient.buildWebhookPayload(
        rawVideoFileUrl = "   ",
        title = "Title",
        description = "Desc",
        tags = emptyList(),
        privacy = "private"
      )
    }.exceptionOrNull()
    assertNotNull("Missing Cloudinary MP4 URL must throw IllegalArgumentException", missingUrlError)
    assertTrue(missingUrlError is IllegalArgumentException)

    // 5. Queue Summary Badges: YouTube + Instagram Reels when isShort && alsoInstagram
    val mainQueueItem = com.example.youtube.AllInOnePublishItemResult(
      stepNumber = 1,
      itemTitle = "Main Episode",
      formatLabel = "16:9 Full Episode",
      scheduleLabel = "Today 7:00 PM IST",
      status = com.example.youtube.AllInOneStepStatus.COMPLETED,
      isShort = false,
      alsoInstagram = false
    )
    val shortItemWithIg = com.example.youtube.AllInOnePublishItemResult(
      stepNumber = 2,
      itemTitle = "Short #1",
      formatLabel = "9:16 Short",
      scheduleLabel = "Today 7:30 PM IST",
      status = com.example.youtube.AllInOneStepStatus.COMPLETED,
      isShort = true,
      alsoInstagram = true
    )
    val shortItemWithoutIg = shortItemWithIg.copy(alsoInstagram = false)
    assertEquals("YouTube", mainQueueItem.platformBadgeLabel)
    assertEquals("YouTube + Instagram Reels", shortItemWithIg.platformBadgeLabel)
    assertEquals("YouTube", shortItemWithoutIg.platformBadgeLabel)
  }

  @Test
  fun zeroLoginDriveSyncWebhook_parsesFilesSelectsNewestAndResolvesDownloadUrlsDeterministically() {
    val webhookJson = """
      {
        "files": [
          {
            "id": "old_mp4_id",
            "name": "Episode_Yesterday.mp4",
            "mimeType": "video/mp4",
            "modifiedTime": "2026-12-08T10:00:00Z"
          },
          {
            "id": "new_mp4_id",
            "name": "Deshi_Katha_Today.mp4",
            "mimeType": "video/mp4",
            "modifiedTime": "2026-12-09T11:30:00Z",
            "webContentLink": "https://drive.google.com/uc?id=new_mp4_id&export=download"
          },
          {
            "id": "new_json_id",
            "name": "Deshi_Katha_Today.json",
            "mimeType": "application/json",
            "modifiedTime": "2026-12-09T11:31:00Z"
          },
          {
            "id": "new_thumb_id",
            "name": "Thumbnail_Today.jpg",
            "mimeType": "image/jpeg",
            "modifiedTime": "2026-12-09T11:32:00Z"
          }
        ]
      }
    """.trimIndent()

    val parsedFiles = com.example.youtube.GoogleDriveSyncClient.parseFilesJsonArray(webhookJson)
    assertEquals(4, parsedFiles.size)

    val (newestMp4, newestJson, newestThumb) =
      com.example.youtube.GoogleDriveSyncClient.selectLatestEpisodeFiles(parsedFiles)
    assertNotNull("Newest MP4 must be selected", newestMp4)
    assertNotNull("Newest JSON must be selected", newestJson)
    assertNotNull("Newest Thumbnail must be selected", newestThumb)

    assertEquals("new_mp4_id", newestMp4!!.id)
    assertEquals("Deshi_Katha_Today.mp4", newestMp4.name)
    assertEquals(
      "https://drive.google.com/uc?id=new_mp4_id&export=download",
      newestMp4.resolvedDownloadUrl
    )

    assertEquals("new_json_id", newestJson!!.id)
    assertEquals(
      "https://drive.google.com/uc?export=download&id=new_json_id",
      newestJson.resolvedDownloadUrl
    )

    assertEquals("new_thumb_id", newestThumb!!.id)
    assertEquals(
      "https://drive.google.com/uc?export=download&id=new_thumb_id",
      newestThumb.resolvedDownloadUrl
    )

    val fallbackHint = com.example.youtube.GoogleDriveSyncClient.buildFriendlyDownloadFallbackMessage(
      entry = newestMp4,
      reason = "HTTP 403"
    )
    assertTrue(fallbackHint.contains("Anyone with the link"))
    assertTrue(fallbackHint.contains("https://drive.google.com/uc?id=new_mp4_id&export=download"))
  }

  @Test
  fun adaptiveBitrateCapAndChunkedCloudinaryUpload_keepsLongVideosUnder82MbAndSplitsAbove90MbInto20MbChunks() {
    // 1. Short clip (30s) caps at 2,000,000 bps (2.0 Mbps)
    val short30sBps = com.example.engine.VideoExporter.calculateSafeAdaptiveVideoBitrate(30.0)
    assertEquals(2_000_000, short30sBps)

    // 2. 10-minute episode (600s): floor((82 * 1024 * 1024 * 8) / 600) - 96_000 = 1,146,590 - 96,000 = 1,050,590 bps (~1.05 Mbps -> <=82 MB total)
    val tenMinBps = com.example.engine.VideoExporter.calculateSafeAdaptiveVideoBitrate(600.0)
    val expectedTenMinBps = kotlin.math.floor((82.0 * 1024.0 * 1024.0 * 8.0) / 600.0).toInt() - 96_000
    assertEquals(expectedTenMinBps, tenMinBps)
    assertTrue("10-min bitrate should be ~1.05 Mbps", tenMinBps in 950_000..1_150_000)
    val estimatedTotalBytesTenMin = ((tenMinBps.toLong() + 96_000L) * 600L) / 8L
    assertTrue(
      "Estimated 10-min MP4 total bytes ($estimatedTotalBytesTenMin) must be <= 82 MB",
      estimatedTotalBytesTenMin <= 82L * 1024L * 1024L
    )

    // 3. Very long episode (25 min = 1500s) floors safely at 450,000 bps
    val long25MinBps = com.example.engine.VideoExporter.calculateSafeAdaptiveVideoBitrate(1500.0)
    assertEquals(450_000, long25MinBps)

    // 4. Chunked Cloudinary Upload threshold (>90 MB) & 20 MB Content-Range planner
    val eightyTwoMb = 82L * 1024L * 1024L
    val ninetyFiveMb = 95L * 1024L * 1024L
    assertFalse(com.example.youtube.MakeWebhookClient.shouldUseChunkedCloudinaryUpload(eightyTwoMb))
    assertTrue(com.example.youtube.MakeWebhookClient.shouldUseChunkedCloudinaryUpload(ninetyFiveMb))

    val chunks = com.example.youtube.MakeWebhookClient.buildCloudinaryChunkRanges(ninetyFiveMb)
    assertEquals(5, chunks.size) // 4 chunks of 20 MB + 1 chunk of 15 MB = 95 MB
    val twentyMb = 20L * 1024L * 1024L
    assertEquals(0L, chunks[0].startByte)
    assertEquals(twentyMb - 1L, chunks[0].endByteInclusive)
    assertEquals("bytes 0-${twentyMb - 1L}/$ninetyFiveMb", chunks[0].contentRangeHeader)

    val lastChunk = chunks.last()
    assertEquals(4L * twentyMb, lastChunk.startByte)
    assertEquals(ninetyFiveMb - 1L, lastChunk.endByteInclusive)
    assertEquals(15L * 1024L * 1024L, lastChunk.byteLength)
    assertEquals("bytes ${4L * twentyMb}-${ninetyFiveMb - 1L}/$ninetyFiveMb", lastChunk.contentRangeHeader)
  }

  @Test
  fun phulera3DUniverse_realisticHeight_indoorZones_andSceneCameraOverride() {
    // 1. Realistic character height ratio (~0.72 relative to 3.6-unit Panchayat Office veranda)
    val ratio = com.example.engine.CentralDirectorEngine.CHARACTER_BASE_WORLD_HEIGHT /
      com.example.engine.CentralDirectorEngine.PANCHAYAT_VERANDA_HEIGHT_UNITS
    assertTrue("Character height ratio ($ratio) should be ~0.72 (0.70..0.75)", ratio in 0.70f..0.75f)

    // 2. Indoor zone check
    assertTrue(
      "Panchayat Office Interior must be treated as indoor zone",
      com.example.engine.CinemaDroneDirector.isIndoorZone("panchayat_office_interior")
    )

    // 3. Story Mode & SceneCameraOverride evaluation
    val sampleScene = com.example.model.ComedyScene(
      sceneId = "s_phulera",
      title = "Panchayat Courtyard",
      backgroundId = "panchayat_bhawan",
      lighting = com.example.model.LightingMode.DAY,
      charactersPresent = emptyList(),
      dialogueLines = emptyList()
    )
    val shotPlan = com.example.engine.AutoCameraDirector.ShotPlan(
      targetXNorm = 0.5f,
      targetYNorm = 0.48f,
      targetZoom = 1f,
      targetTiltDeg = 0f,
      easeDurationSec = 0.35f,
      isMidLineReactionCut = false,
      reactionTargetId = null,
      isExplicitBwWindowActive = false,
      bwFreezeElapsedSec = 0f,
      bwFreezeTimestampSec = null
    )
    val camTransform = com.example.engine.CameraFxEngine.ComputedCameraTransform(
      focusX = 640f, focusY = 360f, zoom = 1f, tiltDeg = 0f, tx = 0f, ty = 0f, isBwActive = false
    )

    val overrideScene = sampleScene.copy(
      cameraOverride = com.example.model.SceneCameraOverride(
        zoneId = "shiva_mandir_chowk",
        orbitYawDeg = -14f,
        orbitPitchDeg = 12f,
        distanceZ = 7.8f
      )
    )
    val overridePose = com.example.engine.CinemaDroneDirector.evaluateCameraPose(
      rigState = com.example.engine.CinemaDroneDirector.CameraRigState(),
      scene = overrideScene,
      activeLine = null,
      timeSec = 1.0f,
      shotPlan = shotPlan,
      camTransform = camTransform,
      width = 1280f,
      height = 720f,
      isSoloMode = false
    )
    assertTrue("SceneCameraOverride with negative orbitYawDeg should shift camera X left", overridePose.pos.x < -1.0f)
  }

  @Test
  fun cinemaOttPolishPack_colorGradingMicroExpressionsAndPunchlineReactionCutWorkDeterministically() {
    // 1. Panchayat-Style Cinema Color Grading & Soft Outer-Corner Vignette (rgba(10, 8, 6, 0.22) -> alpha 56)
    val dayGrade = com.example.engine.StageCompositor.resolveCinemaGradeSpec(com.example.model.LightingMode.DAY)
    val eveningGrade = com.example.engine.StageCompositor.resolveCinemaGradeSpec(com.example.model.LightingMode.EVENING)
    val nightGrade = com.example.engine.StageCompositor.resolveCinemaGradeSpec(com.example.model.LightingMode.NIGHT)
    assertEquals(1.05f, dayGrade.toneMappingExposure, 0.001f)
    assertEquals(1.05f, eveningGrade.toneMappingExposure, 0.001f)
    assertEquals(1.05f, nightGrade.toneMappingExposure, 0.001f)
    assertEquals(56, dayGrade.vignetteEdgeAlpha)
    assertEquals(56, nightGrade.vignetteEdgeAlpha)
    // Day/Evening key tint has warm red > blue; Night key tint has cool blue > red
    val dayR = (dayGrade.keyTintArgb ushr 16) and 0xFF
    val dayB = dayGrade.keyTintArgb and 0xFF
    val nightR = (nightGrade.keyTintArgb ushr 16) and 0xFF
    val nightB = nightGrade.keyTintArgb and 0xFF
    assertTrue("DAY film grade should be warm golden-amber (R > B)", dayR > dayB)
    assertTrue("NIGHT film grade should be cool moonlight slate (B > R)", nightB > nightR)

    // 2. Expressive Micro-Expressions (deadpan 35% droop, angry furrow, shocked dilated pupils, sarcastic smirk brow, happy cheeks)
    val deadpanSpec = com.example.engine.CharacterRigRenderer.resolveMicroExpressionSpec(com.example.model.Emotion.DEADPAN)
    assertEquals(0.35f, deadpanSpec.upperEyelidDroopRatio, 0.01f)
    assertEquals(com.example.engine.CharacterRigRenderer.MicroBrowStyle.FLAT_LEVEL, deadpanSpec.browStyle)

    val angrySpec = com.example.engine.CharacterRigRenderer.resolveMicroExpressionSpec(com.example.model.Emotion.ANGRY)
    assertEquals(com.example.engine.CharacterRigRenderer.MicroBrowStyle.STEEP_INWARD_FURROW, angrySpec.browStyle)
    assertTrue("Angry eyes should narrow slightly", angrySpec.eyeRadiusScale < 1.0f && angrySpec.upperEyelidDroopRatio > 0.20f)

    val shockedSpec = com.example.engine.CharacterRigRenderer.resolveMicroExpressionSpec(com.example.model.Emotion.SHOCKED)
    assertEquals(com.example.engine.CharacterRigRenderer.MicroBrowStyle.HIGH_ARCHED, shockedSpec.browStyle)
    assertTrue("Shocked pupils should dilate (>1.15x)", shockedSpec.pupilScale >= 1.15f)
    assertTrue("Shocked eyes should open wide", shockedSpec.eyeRadiusScale > 1.15f)

    val sarcasticSpec = com.example.engine.CharacterRigRenderer.resolveMicroExpressionSpec(com.example.model.Emotion.SARCASTIC)
    assertEquals(com.example.engine.CharacterRigRenderer.MicroBrowStyle.ASYMMETRIC_SMIRK, sarcasticSpec.browStyle)
    assertTrue("Sarcastic eyes should apply slight side-glance", sarcasticSpec.sideGlanceOffsetPx > 1.5f)

    val happySpec = com.example.engine.CharacterRigRenderer.resolveMicroExpressionSpec(com.example.model.Emotion.LAUGH)
    assertEquals(com.example.engine.CharacterRigRenderer.MicroBrowStyle.CURVED_UPWARD, happySpec.browStyle)
    assertEquals(1.0f, happySpec.happyCheekLift, 0.01f)

    // 3. Pro Comedy 0.9s Punchline Reaction Cut on rimshot_badumtss / record_scratch / dramatic_thud / wah_wah_sad
    val punchLine = com.example.model.DialogueLine(
      id = "punch_1",
      speakerId = "banrakas",
      text = "देख रहा है बिनोद, बिना बिजली का एटीएम लग रहा है!",
      emotion = com.example.model.Emotion.SARCASTIC,
      action = com.example.model.CharacterAction.POINT,
      cameraCue = com.example.model.CameraCue.WIDE_TWO_SHOT,
      sfxId = "rimshot_badumtss",
      startSec = 5.0f,
      endSec = 9.0f
    )
    val scene = com.example.model.ComedyScene(
      sceneId = "s_comedy_cut",
      title = "Panchayat Punchline",
      backgroundId = "panchayat_bhawan",
      startSec = 0f,
      charactersPresent = listOf(
        com.example.model.SceneCharacterPlacement("banrakas", 0.27f, facingRight = true),
        com.example.model.SceneCharacterPlacement("sachiv_ji", 0.73f, facingRight = false)
      ),
      dialogueLines = listOf(punchLine)
    )
    // Before final 0.9s window (t = 7.5s): NO punchline reaction cut yet
    val beforeCut = com.example.engine.AutoCameraDirector.evaluateShotPlan(scene, punchLine, 7.5f)
    assertFalse("Should not trigger punchline reaction cut before final 0.9s", beforeCut.isPunchlineReactionCut)

    // Inside final 0.9s window (t = 8.4s -> 0.6s remaining): MUST cut tightly to silent listener (sachiv_ji)
    val insideCut = com.example.engine.AutoCameraDirector.evaluateShotPlan(scene, punchLine, 8.4f)
    assertTrue("Should trigger 0.9s punchline reaction cut inside final 0.9s", insideCut.isPunchlineReactionCut)
    assertEquals("sachiv_ji", insideCut.reactionTargetId)

    // Verify CentralDirectorEngine + CinemaDroneDirector snap cleanly onto listener face with zero arm movement
    val resolvedAtCut = com.example.engine.CentralDirectorEngine.resolveSceneState(scene, punchLine, 8.4f)
    assertEquals("sachiv_ji", resolvedAtCut.listenerActor?.characterId)
    assertEquals(com.example.model.Emotion.DEADPAN, resolvedAtCut.listenerActor?.emotion)
    assertEquals(com.example.model.CharacterAction.IDLE, resolvedAtCut.listenerActor?.action)
    val rigState = com.example.engine.CinemaDroneDirector.CameraRigState()
    val camTransform = com.example.engine.CameraFxEngine.ComputedCameraTransform(
      focusX = 960f, focusY = 540f, zoom = 1.35f, tiltDeg = 0f, tx = 0f, ty = 0f, isBwActive = false
    )
    val reactionPose = com.example.engine.CinemaDroneDirector.evaluateCameraPose(
      rigState = rigState,
      scene = scene,
      activeLine = punchLine,
      timeSec = 8.4f,
      shotPlan = resolvedAtCut.shotPlan,
      camTransform = camTransform,
      width = 1280f,
      height = 720f,
      speakerWorldXOverride = resolvedAtCut.speakerActor?.worldX,
      reactionWorldXOverride = resolvedAtCut.listenerActor?.worldX
    )
    assertEquals(
      "Reaction cut must center camera lookAt.x squarely on silent listener",
      resolvedAtCut.listenerActor!!.worldX,
      reactionPose.lookAt.x,
      0.05f
    )
    assertTrue("Reaction cut must be a tight close-up (fov <= 38 deg), got ${reactionPose.fovDeg}", reactionPose.fovDeg <= 38.0f)
  }

  @Test
  fun phuleraLoreEngine_resolvesAll12CastAliasesFactionBlockingAndStoryLocationRouting() {
    // 1. All 12 core Panchayat characters resolve from Hindi & English aliases (zero generic fallback!)
    val aliasChecks = mapOf(
      "Abhishek Tripathi" to "sachiv_ji",
      "सचिव जी" to "sachiv_ji",
      "Brij Bhushan Dubey" to "pradhan_ji",
      "प्रधान जी" to "pradhan_ji",
      "मंजू देवी" to "manju_devi",
      "Vikas Shukla" to "vikas",
      "प्रहलाद चा" to "prahlad_cha",
      "रिंकी दुबे" to "rinki_ji",
      "Bhushan Sharma" to "banrakas",
      "क्रांति देवी" to "kranti_devi",
      "बिनोद" to "binod",
      "Madhav Jasoos" to "madhav",
      "Chandrakishore Singh" to "mla_vidhayak",
      "BDO Sudhir Jaiswal" to "bdo_sudhir",
      "SI Sanjay Yadav" to "police_constable"
    )
    aliasChecks.forEach { (rawAlias, expectedId) ->
      assertEquals(
        "PhuleraLoreEngine must resolve '$rawAlias' to '$expectedId'",
        expectedId,
        com.example.engine.PhuleraLoreEngine.resolveCanonicalCharacterId(rawAlias)
      )
      assertEquals(
        "CharacterCatalog.findById('$rawAlias') must return rig '$expectedId'",
        expectedId,
        com.example.data.CharacterCatalog.findById(rawAlias).id
      )
    }

    // 2. Smart Relationship & Faction Blocking distances & modes
    val gossipSpec = com.example.engine.PhuleraLoreEngine.resolveRelationshipBlocking(listOf("banrakas", "binod"), "banrakas")
    assertEquals(2.40f, gossipSpec.worldSeparationUnits, 0.01f)
    assertEquals(com.example.model.BlockingMode.GOSSIP_CLOSE, gossipSpec.blockingMode)

    val campSpec = com.example.engine.PhuleraLoreEngine.resolveRelationshipBlocking(listOf("pradhan_ji", "vikas"), "pradhan_ji")
    assertEquals(2.80f, campSpec.worldSeparationUnits, 0.01f)
    assertEquals(com.example.model.BlockingMode.CONVERSATION, campSpec.blockingMode)

    val rivalSpec = com.example.engine.PhuleraLoreEngine.resolveRelationshipBlocking(listOf("banrakas", "sachiv_ji"), "banrakas")
    assertEquals(3.60f, rivalSpec.worldSeparationUnits, 0.01f)
    assertEquals(com.example.model.BlockingMode.CONFRONTATION, rivalSpec.blockingMode)

    val rinkiSpec = com.example.engine.PhuleraLoreEngine.resolveRelationshipBlocking(listOf("sachiv_ji", "rinki_ji"), "sachiv_ji")
    assertEquals(2.80f, rinkiSpec.worldSeparationUnits, 0.01f)
    assertEquals(com.example.model.LightingMode.EVENING, rinkiSpec.preferredLightingOverride)

    val authoritySpec = com.example.engine.PhuleraLoreEngine.resolveRelationshipBlocking(listOf("mla_vidhayak", "pradhan_ji"), "mla_vidhayak")
    assertEquals(3.20f, authoritySpec.worldSeparationUnits, 0.01f)

    // 3. Automatic Story-to-Location & Lighting Router
    val officeRoute = com.example.engine.PhuleraLoreEngine.routeStoryLocationAndProps(
      sceneTitle = "Audit Day",
      dialogueTexts = listOf("Sachiv ji, BDO audit file aur register nikaaliye office mein!")
    )
    assertEquals("panchayat_office_interior", officeRoute?.backgroundId)
    assertEquals(true, officeRoute?.seatOfficeDesk)

    val tankiRoute = com.example.engine.PhuleraLoreEngine.routeStoryLocationAndProps(
      sceneTitle = "Shaam Ki Chai",
      dialogueTexts = listOf("Rinki ji, tanki ke paas shaam ko chai peete hain.")
    )
    assertEquals("water_tanki_market", tankiRoute?.backgroundId)
    assertEquals(com.example.model.LightingMode.EVENING, tankiRoute?.lightingOverride)

    val aanganRoute = com.example.engine.PhuleraLoreEngine.routeStoryLocationAndProps(
      sceneTitle = "Pradhan Ghar",
      dialogueTexts = listOf("Aangan mein charpai par baitho aur lauki ka halwa khao!")
    )
    assertEquals("pradhan_house_aangan", aanganRoute?.backgroundId)

    val mandirRoute = com.example.engine.PhuleraLoreEngine.routeStoryLocationAndProps(
      sceneTitle = "Kasam",
      dialogueTexts = listOf("Mandir mein bhagwan ki kasam khao!")
    )
    assertEquals("shiva_mandir_chowk", mandirRoute?.backgroundId)

    val bhootRoute = com.example.engine.PhuleraLoreEngine.routeStoryLocationAndProps(
      sceneTitle = "Bargad Ka Bhoot",
      dialogueTexts = listOf("Raat ko bargad ke ped par bhoot dikhta hai!")
    )
    assertEquals(com.example.model.LightingMode.NIGHT, bhootRoute?.lightingOverride)

    // 4. Verify CentralDirectorEngine applies Sachiv+Rinki golden evening mood & auto-seats Sachiv Ji in office interior
    val officeScene = com.example.model.ComedyScene(
      sceneId = "s_office_auto",
      title = "Office Audit",
      backgroundId = "panchayat_office_interior",
      lighting = com.example.model.LightingMode.DAY,
      charactersPresent = listOf(
        com.example.model.SceneCharacterPlacement("sachiv_ji", 0.27f, facingRight = true),
        com.example.model.SceneCharacterPlacement("bdo_sudhir", 0.73f, facingRight = false)
      ),
      dialogueLines = listOf(
        com.example.model.DialogueLine(
          id = "off_1",
          speakerId = "bdo_sudhir",
          text = "Abhishek, file dikhaiye.",
          emotion = com.example.model.Emotion.DEADPAN,
          action = com.example.model.CharacterAction.IDLE,
          cameraCue = com.example.model.CameraCue.ZOOM_SPEAKER,
          startSec = 0f,
          endSec = 4f
        )
      )
    )
    val resolvedOffice = com.example.engine.CentralDirectorEngine.resolveSceneState(officeScene, officeScene.dialogueLines.first(), 1.5f)
    assertEquals("Sachiv Ji should auto-sit in panchayat_office_interior", com.example.model.CharacterAction.SIT, resolvedOffice.leftActor?.action)
    assertEquals("Authority encounter should use 3.2-unit spacing", 3.20f, resolvedOffice.actorWorldSeparation, 0.05f)
  }

  @Test
  fun masterClockSyncEngine_zeroDriftOfflineCfrAndStrictHalfOpenCueMatching() {
    // 1. Exact deterministic offline CFR timing: t = frameIndex / 24.0 from 00:00 to 10:00 (14,400 frames)
    assertEquals(0.0, com.example.engine.MasterClockSyncEngine.computeOfflineFrameTimeSec(0, 24), 1e-9)
    assertEquals(0.5, com.example.engine.MasterClockSyncEngine.computeOfflineFrameTimeSec(12, 24), 1e-9)
    assertEquals(300.0, com.example.engine.MasterClockSyncEngine.computeOfflineFrameTimeSec(7_200, 24), 1e-9)
    assertEquals(600.0, com.example.engine.MasterClockSyncEngine.computeOfflineFrameTimeSec(14_400, 24), 1e-9)
    assertEquals(600_000L, com.example.engine.MasterClockSyncEngine.computeOfflineFrameMs(14_400, 24))

    // 2. Build a 10-minute (600s) multi-cue timeline including an explicit inter-cue gap (5.0s..6.0s)
    val dummyScene = com.example.model.ComedyScene(
      sceneId = "s_clock",
      title = "Clock Sync Scene",
      backgroundId = "panchayat_bhawan",
      charactersPresent = listOf(
        com.example.model.SceneCharacterPlacement("pradhan_ji", 0.27f, true),
        com.example.model.SceneCharacterPlacement("sachiv_ji", 0.73f, false)
      ),
      dialogueLines = emptyList()
    )
    fun mkSeg(idx: Int, startMs: Long, endMs: Long): com.example.model.TimelineSegment {
      val line = com.example.model.DialogueLine(
        id = "cue_$idx",
        speakerId = if (idx % 2 == 0) "pradhan_ji" else "sachiv_ji",
        text = "Dialogue $idx",
        emotion = com.example.model.Emotion.DEADPAN,
        action = com.example.model.CharacterAction.IDLE,
        durationMs = endMs - startMs,
        startSec = startMs / 1000f,
        endSec = endMs / 1000f
      )
      return com.example.model.TimelineSegment(
        sceneIndex = 0,
        lineIndex = idx,
        startMs = startMs,
        speechStartMs = startMs,
        endMs = endMs,
        scene = dummyScene,
        line = line
      )
    }

    val segments = listOf(
      mkSeg(0, 0L, 5_000L),          // [0.0, 5.0)
      mkSeg(1, 6_000L, 12_000L),     // [6.0, 12.0)  (gap at [5.0, 6.0))
      mkSeg(2, 12_000L, 300_000L),   // [12.0, 300.0)
      mkSeg(3, 300_000L, 600_000L)   // [300.0, 600.0)
    )

    // Boundary checks strictly obeying t >= start_sec && t < end_sec
    val atStart = com.example.engine.MasterClockSyncEngine.resolveCueAtTimeSec(segments, 0.0)
    assertTrue(atStart.exactMatch)
    assertEquals("cue_0", atStart.segment?.line?.id)
    assertEquals(0.0f, atStart.cueProgress01, 0.001f)

    val midCue0 = com.example.engine.MasterClockSyncEngine.resolveCueAtTimeSec(segments, 2.5)
    assertTrue(midCue0.exactMatch)
    assertTrue(midCue0.isInsideSpeechWindow)
    assertEquals("cue_0", midCue0.segment?.line?.id)
    assertEquals(0.5f, midCue0.cueProgress01, 0.001f)

    val beforeEnd0 = com.example.engine.MasterClockSyncEngine.resolveCueAtTimeSec(segments, 4.999)
    assertTrue(beforeEnd0.exactMatch)
    assertEquals("cue_0", beforeEnd0.segment?.line?.id)

    // Inter-cue gap [5.0, 6.0): holds scene 0 cleanly with exactMatch == false & mouth closed
    val inGap = com.example.engine.MasterClockSyncEngine.resolveCueAtTimeSec(segments, 5.0)
    assertFalse("t=5.0 must NOT match [0.0, 5.0)", inGap.exactMatch)
    assertFalse("Speech must pause in inter-cue gap", inGap.isInsideSpeechWindow)
    assertEquals("cue_0", inGap.segment?.line?.id)

    // Exact transition at 12.0s: cue_1 ends, cue_2 starts
    val at12 = com.example.engine.MasterClockSyncEngine.resolveCueAtTimeSec(segments, 12.0)
    assertTrue(at12.exactMatch)
    assertEquals("cue_2", at12.segment?.line?.id)
    assertEquals(0.0f, at12.cueProgress01, 0.001f)

    // Late 10-minute cue at frame 14,388 (599.5s) — zero drift!
    val tLate = com.example.engine.MasterClockSyncEngine.computeOfflineFrameTimeSec(14_388, 24)
    val lateCue = com.example.engine.MasterClockSyncEngine.resolveCueAtTimeSec(segments, tLate)
    assertTrue(lateCue.exactMatch)
    assertEquals("cue_3", lateCue.segment?.line?.id)
    assertEquals((599.5 - 300.0) / 300.0, lateCue.cueProgress01.toDouble(), 0.002)
  }

  @Test
  fun proceduralJsonAssetSpawner_synthesizesPhuleraAndNovelProceduralAvatarsWithoutExternalAssets() {
    // 1. Pure-JVM hex color parsing
    assertEquals(0xFFE65100.toInt(), com.example.engine.ProceduralJsonAssetSpawner.parseHexColorOrNull("#E65100"))
    assertEquals(0xFFAD1457.toInt(), com.example.engine.ProceduralJsonAssetSpawner.parseHexColorOrNull("AD1457"))
    assertNull(com.example.engine.ProceduralJsonAssetSpawner.parseHexColorOrNull("not_a_color"))

    // 2. All core Phulera cast members resolve to their authentic catalog/lore rigs
    val expectedCoreCast = listOf(
      "Binod" to "binod",
      "Prahlad Cha" to "prahlad_cha",
      "Kranti Devi" to "kranti_devi",
      "Rinki" to "rinki_ji",
      "MLA Chandrakishore" to "mla_vidhayak",
      "Madhav" to "madhav",
      "BDO Sudhir" to "bdo_sudhir",
      "SI Sanjay Yadav" to "police_constable"
    )
    for ((alias, expectedId) in expectedCoreCast) {
      val resolved = com.example.engine.ProceduralJsonAssetSpawner.resolveBuiltInOrLoreCharacterIdOrNull(alias)
      assertEquals("Alias '$alias' must resolve to $expectedId", expectedId, resolved)
      val rig = com.example.engine.ProceduralJsonAssetSpawner.spawnProceduralRigForCharacter(alias)
      assertEquals(expectedId, rig.id)
    }

    // 3. Brand-new custom JSON characters synthesize lightweight procedural rigs automatically
    val novelFemale = com.example.engine.ProceduralJsonAssetSpawner.spawnProceduralRigForCharacter("shanti_chachi")
    assertEquals("shanti_chachi", novelFemale.id)
    assertTrue("shanti_chachi should synthesize as female saree rig", novelFemale.isFemale)
    assertEquals(com.example.model.OutfitStyle.SAREE, novelFemale.outfitStyle)
    assertEquals(com.example.model.Headgear.SAREE_PALLU, novelFemale.headgear)

    val novelMaster = com.example.engine.ProceduralJsonAssetSpawner.spawnProceduralRigForCharacter("master_sharma_ji")
    assertEquals("master_sharma_ji", novelMaster.id)
    assertTrue("master_sharma_ji should synthesize with glasses", novelMaster.hasGlasses)
    assertEquals(com.example.model.OutfitStyle.SHIRT_PANTS, novelMaster.outfitStyle)

    val novelPolice = com.example.engine.ProceduralJsonAssetSpawner.spawnProceduralRigForCharacter("havaldar_tiwari")
    assertEquals("havaldar_tiwari", novelPolice.id)
    assertEquals(com.example.model.OutfitStyle.KURTA_PYJAMA, novelPolice.outfitStyle)
  }

  @Test
  fun sceneSwitchAutoDisposal_evictsOffScenePoseStatesAndPreservesActiveCast() {
    com.example.engine.CharacterRigRenderer.resetPoseSmoothing()
    com.example.engine.CharacterRigRenderer.touchPoseStateForTest("sachiv_ji", facingRight = true)
    com.example.engine.CharacterRigRenderer.touchPoseStateForTest("pradhan_ji", facingRight = false)
    com.example.engine.CharacterRigRenderer.touchPoseStateForTest("banrakas", facingRight = true)
    com.example.engine.CharacterRigRenderer.touchPoseStateForTest("binod", facingRight = false)
    assertEquals(4, com.example.engine.CharacterRigRenderer.activePoseStateCount())

    // Switch to a new scene containing only sachiv_ji and rinki_ji -> pradhan_ji, banrakas, binod must be auto-disposed!
    val evicted = com.example.engine.StageCompositor.onSceneSwitched(
      newSceneId = "pack_scene_2",
      activeCharacterIds = setOf("sachiv_ji", "rinki_ji")
    )
    assertEquals("3 off-scene character pose states should be evicted", 3, evicted)
    assertEquals("Only sachiv_ji pose state should remain cached", 1, com.example.engine.CharacterRigRenderer.activePoseStateCount())

    // Clean up test state
    com.example.engine.CharacterRigRenderer.resetPoseSmoothing()
  }

  @Test
  fun storyMode_multiAngleCutsWorkDeterministically() {
    // Multi-Angle Camera Shoot (`angleCuts`): seamlessly cuts from Drone (0s) -> OTS (3s) -> Low-Angle Close-Up (6s)
    val cutDrone = com.example.model.CameraAngleCut(
      id = "cut_drone",
      timestampSec = 0f,
      label = "Drone #1",
      zoneId = "panchayat_bhawan",
      posX = 0f, posY = 14f, posZ = -16f,
      targetX = 0f, targetY = 2f, targetZ = 5f,
      fovDeg = 52f,
      orbitYawDeg = 0f, orbitPitchDeg = 36f, distanceZ = 22f
    )
    val cutOts = com.example.model.CameraAngleCut(
      id = "cut_ots",
      timestampSec = 3.0f,
      label = "OTS #2",
      zoneId = "panchayat_bhawan",
      posX = -2.4f, posY = 2.2f, posZ = -3.8f,
      targetX = 1.2f, targetY = 2.0f, targetZ = 2.2f,
      fovDeg = 45f,
      orbitYawDeg = -32f, orbitPitchDeg = 6f, distanceZ = 6.2f
    )
    val cutClose = com.example.model.CameraAngleCut(
      id = "cut_close",
      timestampSec = 6.0f,
      label = "Close-Up #3",
      zoneId = "panchayat_bhawan",
      posX = 0.2f, posY = 1.3f, posZ = -1.2f,
      targetX = 0f, targetY = 2.1f, targetZ = 2.2f,
      fovDeg = 37f,
      orbitYawDeg = 4f, orbitPitchDeg = -4f, distanceZ = 3.4f
    )
    val multiAngleOverride = com.example.model.SceneCameraOverride(
      zoneId = "panchayat_bhawan",
      orbitYawDeg = 0f,
      orbitPitchDeg = 8f,
      distanceZ = 8.4f,
      posX = 0f, posY = 3f, posZ = -6f,
      targetX = 0f, targetY = 2f, targetZ = 2.2f,
      fovDeg = 48f,
      angleCuts = listOf(cutDrone, cutOts, cutClose)
    )

    val r1 = multiAngleOverride.resolveAtSceneElapsed(1.5f)
    val r2 = multiAngleOverride.resolveAtSceneElapsed(4.2f)
    val r3 = multiAngleOverride.resolveAtSceneElapsed(7.0f)
    assertEquals(14f, r1.posY!!, 0.01f)
    assertEquals(-2.4f, r2.posX!!, 0.01f)
    assertEquals(37f, r3.fovDeg, 0.01f)

    // 4. Verify CinemaDroneDirector.evaluateCameraPose honors saved multi-angle cuts identically for live player & MP4 export
    val scene = com.example.model.ComedyScene(
      sceneId = "s_multi_angle",
      title = "Multi-Angle Shoot",
      backgroundId = "panchayat_bhawan",
      startSec = 10.0f,
      charactersPresent = listOf(
        com.example.model.SceneCharacterPlacement("sachiv_ji", 0.27f, true),
        com.example.model.SceneCharacterPlacement("pradhan_ji", 0.73f, false)
      ),
      dialogueLines = emptyList(),
      cameraOverride = multiAngleOverride
    )
    val rigState = com.example.engine.CinemaDroneDirector.CameraRigState()
    val shotPlan = com.example.engine.AutoCameraDirector.ShotPlan(
      targetXNorm = 0.5f, targetYNorm = 0.5f, targetZoom = 1f, targetTiltDeg = 0f,
      easeDurationSec = 0.3f, isMidLineReactionCut = false, reactionTargetId = null,
      isExplicitBwWindowActive = false, bwFreezeElapsedSec = 0f, bwFreezeTimestampSec = null
    )
    val camTransform = com.example.engine.CameraFxEngine.ComputedCameraTransform(
      focusX = 640f, focusY = 360f, zoom = 1f, tiltDeg = 0f, tx = 0f, ty = 0f, isBwActive = false
    )

    val poseAtDrone = com.example.engine.CinemaDroneDirector.evaluateCameraPose(
      rigState = rigState, scene = scene, activeLine = null, timeSec = 11.0f,
      shotPlan = shotPlan, camTransform = camTransform, width = 1280f, height = 720f
    )
    assertEquals("At sceneElapsed=1.0s must use Drone cut Y=14", 14f, poseAtDrone.pos.y, 0.1f)

    val poseAtOts = com.example.engine.CinemaDroneDirector.evaluateCameraPose(
      rigState = rigState, scene = scene, activeLine = null, timeSec = 13.5f,
      shotPlan = shotPlan, camTransform = camTransform, width = 1280f, height = 720f
    )
    assertEquals("At sceneElapsed=3.5s must snap cleanly to OTS cut X=-2.4", -2.4f, poseAtOts.pos.x, 0.15f)
    assertEquals("At sceneElapsed=3.5s must use OTS FOV=45", 45f, poseAtOts.fovDeg, 0.2f)

    val poseAtClose = com.example.engine.CinemaDroneDirector.evaluateCameraPose(
      rigState = rigState, scene = scene, activeLine = null, timeSec = 16.5f,
      shotPlan = shotPlan, camTransform = camTransform, width = 1280f, height = 720f
    )
    assertEquals("At sceneElapsed=6.5s must snap cleanly to Close-Up FOV=37", 37f, poseAtClose.fovDeg, 0.2f)
    assertEquals("At sceneElapsed=6.5s must use Close-Up Y=1.3", 1.3f, poseAtClose.pos.y, 0.1f)
  }

  @Test
  fun masterProDirectorPipeline_explicitCamsAnchorsAndStoryFramingWorkCleanly() {
    // 1. Construct Master Pro JSON-equivalent ComedyScenes directly for pure-JVM testing
    val cue1Line = com.example.model.DialogueLine(
      id = "cue_1",
      speakerId = "sachiv_ji",
      text = "Vikas, ye flag_chabutra ke paas file kaun rakh gaya?",
      emotion = com.example.model.Emotion.DEADPAN,
      action = com.example.model.CharacterAction.IDLE,
      durationMs = 2400L,
      startSec = 0.0f,
      endSec = 2.4f,
      cameraCue = com.example.model.CameraCue.DEADPAN_STARE,
      explicitCameraCue = true,
      cueLeftCharacterId = "sachiv_ji",
      cueRightCharacterId = "vikas",
      listenerReaction = com.example.model.ListenerReaction.DEADPAN_BLINK,
      locationId = "flag_chabutra",
      anchorId = "flag_chabutra",
      pose = "deadpan_stare",
      cutawayBubble = com.example.model.CutawayBubble(label = "Sarkari File", icon = "📄")
    )
    val cue1Scene = com.example.model.ComedyScene(
      sceneId = "cue_scene_1",
      title = "Flag Chabutra Mystery",
      backgroundId = "panchayat_bhawan",
      lighting = com.example.model.LightingMode.DAY,
      startSec = 0.0f,
      charactersPresent = listOf(
        com.example.model.SceneCharacterPlacement("sachiv_ji", 0.27f, true),
        com.example.model.SceneCharacterPlacement("vikas", 0.73f, false)
      ),
      dialogueLines = listOf(cue1Line)
    )

    val cue2Line = com.example.model.DialogueLine(
      id = "cue_2",
      speakerId = "vikas",
      text = "Sir ji, upar water tanki pe hawa chal rahi hai!",
      emotion = com.example.model.Emotion.CONFUSED,
      action = com.example.model.CharacterAction.EXPLAIN,
      durationMs = 2800L,
      startSec = 2.4f,
      endSec = 5.2f,
      cameraCue = com.example.model.CameraCue.FACE_ZOOM,
      explicitCameraCue = true,
      cueLeftCharacterId = "sachiv_ji",
      cueRightCharacterId = "vikas",
      listenerReaction = com.example.model.ListenerReaction.NOD_AGREE,
      locationId = "water_tanki_top",
      anchorId = "water_tanki_top",
      pose = "explain"
    )
    val cue2Scene = com.example.model.ComedyScene(
      sceneId = "cue_scene_2",
      title = "Water Tanki Top",
      backgroundId = "water_tanki_market",
      lighting = com.example.model.LightingMode.EVENING,
      startSec = 2.4f,
      charactersPresent = listOf(
        com.example.model.SceneCharacterPlacement("sachiv_ji", 0.27f, true),
        com.example.model.SceneCharacterPlacement("vikas", 0.73f, false)
      ),
      dialogueLines = listOf(cue2Line)
    )

    assertEquals(com.example.model.CameraCue.DEADPAN_STARE, com.example.model.CameraCue.fromString("DEADPAN_STARE"))
    assertEquals(com.example.model.CameraCue.FACE_ZOOM, com.example.model.CameraCue.fromString("FACE_ZOOM"))
    assertEquals(com.example.model.CameraCue.LOW_ANGLE_DRAMA, com.example.model.CameraCue.fromString("LOW_ANGLE_DRAMA"))
    assertEquals("Sarkari File", cue1Line.cutawayBubble?.label)

    // 2. Anchored placement & elevated Water Tanki camera framing
    val tankiState = com.example.engine.CentralDirectorEngine.resolveSceneState(
      scene = cue2Scene,
      activeLine = cue2Line,
      timeSec = 3.0f
    )
    assertEquals(2, tankiState.activeActors.size)
    assertTrue("Characters at water_tanki_top must elevate above y=6.5", tankiState.groupFraming.centerY > 6.5f)
    assertTrue("Left & right actors must not clump at origin", kotlin.math.abs(tankiState.rightActor!!.worldX - tankiState.leftActor!!.worldX) >= 2.5f)
    assertEquals("Active speaker must be Vikas", "vikas", tankiState.speakerActor?.characterId)
    assertFalse("Listener must not be marked speaker", tankiState.listenerActor?.isSpeaker ?: true)
    assertNotNull("Listener reaction must trigger on listener", tankiState.listenerActor?.listenerReaction)
    assertEquals(com.example.model.CinemaCameraAngle.FACE_ZOOM, tankiState.cameraAngle)

    val rigState = com.example.engine.CinemaDroneDirector.CameraRigState()
    val tankiPose = com.example.engine.CinemaDroneDirector.evaluateCameraPose(
      rigState = rigState,
      scene = cue2Scene,
      activeLine = cue2Line,
      timeSec = 3.0f,
      shotPlan = tankiState.shotPlan,
      camTransform = com.example.engine.CameraFxEngine.ComputedCameraTransform(640f, 360f, 1.3f, 0f, 0f, 0f, false),
      width = 1280f,
      height = 720f,
      speakerWorldXOverride = tankiState.speakerActor?.worldX,
      groupFraming = tankiState.groupFraming
    )
    assertTrue("Elevated tanki camera lookAt.y must lift with characters (y > 8.0)", tankiPose.lookAt.y > 8.0f)

    // 3. Flag Chabutra anchor & DEADPAN_STARE camera framing in Story Mode
    val flagState = com.example.engine.CentralDirectorEngine.resolveSceneState(
      scene = cue1Scene,
      activeLine = cue1Line,
      timeSec = 1.0f
    )
    assertEquals(com.example.model.CinemaCameraAngle.DEADPAN_STARE, flagState.cameraAngle)
    assertEquals("Speaker staring at camera must have yaw=0", 0f, flagState.speakerActor?.yawRad ?: 9f, 0.01f)

    val flagStoryPose = com.example.engine.CinemaDroneDirector.evaluateCameraPose(
      rigState = rigState,
      scene = cue1Scene,
      activeLine = cue1Line,
      timeSec = 1.0f,
      shotPlan = flagState.shotPlan,
      camTransform = com.example.engine.CameraFxEngine.ComputedCameraTransform(640f, 360f, 1f, 0f, 0f, 0f, false),
      width = 1280f,
      height = 720f,
      speakerWorldXOverride = flagState.speakerActor?.worldX,
      groupFraming = flagState.groupFraming
    )
    assertTrue(
      "Story Mode camera must stay at eye level (got y=${flagStoryPose.pos.y})",
      flagStoryPose.pos.y < 3.5f
    )
    assertTrue(
      "Flag Chabutra story camera must aim near Flag Chabutra X (~ -3.6f, got ${flagStoryPose.lookAt.x})",
      flagStoryPose.lookAt.x < -1.5f
    )
  }

  @Test
  fun panchayatCastVisuals_matchSignatureOutfitsHairHeadgearAndRealisticScaling() {
    val sachiv = com.example.data.CharacterCatalog.findById("sachiv_ji")
    assertEquals(com.example.model.OutfitStyle.SHIRT_PANTS, sachiv.outfitStyle)
    assertEquals(com.example.model.HairStyle.SHORT_PARTED, sachiv.hairStyle)
    assertEquals(com.example.model.MustacheStyle.STUBBLE, sachiv.mustacheStyle)
    assertTrue(sachiv.hasCheckeredPattern)
    assertTrue(sachiv.hasGlasses)

    val pradhan = com.example.data.CharacterCatalog.findById("pradhan_ji")
    assertEquals(com.example.model.OutfitStyle.KURTA_PYJAMA, pradhan.outfitStyle)
    assertEquals(com.example.model.HairStyle.SHORT_PARTED, pradhan.hairStyle)
    assertEquals(com.example.model.MustacheStyle.BUSHY, pradhan.mustacheStyle)
    assertTrue(pradhan.hasGreyStreaks)
    assertTrue(pradhan.hasShoulderGamchha)

    val manju = com.example.data.CharacterCatalog.findById("manju_devi")
    assertTrue(manju.isFemale)
    assertEquals(com.example.model.OutfitStyle.SAREE, manju.outfitStyle)
    assertEquals(com.example.model.Headgear.SAREE_PALLU, manju.headgear)
    assertTrue(manju.hasBangles)
    assertTrue(manju.hasFloralPrint)

    val rinki = com.example.data.CharacterCatalog.findById("rinki_ji")
    assertTrue(rinki.isFemale)
    assertEquals(com.example.model.OutfitStyle.KURTI_SALWAR, rinki.outfitStyle)
    assertEquals(com.example.model.HairStyle.LONG_OPEN, rinki.hairStyle)
    assertTrue(rinki.hasEarrings)
    assertTrue(rinki.hasFloralPrint)

    val vikas = com.example.data.CharacterCatalog.findById("vikas")
    assertEquals(com.example.model.OutfitStyle.SHIRT_PANTS, vikas.outfitStyle)
    assertEquals(com.example.model.HairStyle.SHORT_PARTED, vikas.hairStyle)
    assertEquals(com.example.model.MustacheStyle.PENCIL, vikas.mustacheStyle)

    val prahlad = com.example.data.CharacterCatalog.findById("prahlad_cha")
    assertTrue(prahlad.widthScale >= 1.20f)
    assertEquals(com.example.model.MustacheStyle.FULL_BEARD, prahlad.mustacheStyle)
    assertTrue(prahlad.hasNeckGamchha)
    assertTrue(prahlad.hasGreyStreaks)

    val banrakas = com.example.data.CharacterCatalog.findById("banrakas")
    assertEquals(com.example.model.HairStyle.RECEDING, banrakas.hairStyle)
    assertEquals(com.example.model.MustacheStyle.STUBBLE, banrakas.mustacheStyle)
    assertTrue(banrakas.hasNeckGamchha)

    val kranti = com.example.data.CharacterCatalog.findById("kranti_devi")
    assertTrue(kranti.isFemale)
    assertEquals(com.example.model.OutfitStyle.SAREE, kranti.outfitStyle)
    assertEquals(com.example.model.Headgear.SAREE_PALLU, kranti.headgear)
    assertTrue(kranti.hasSharpBindi)
    assertTrue(kranti.hasBangles)

    val binod = com.example.data.CharacterCatalog.findById("binod")
    assertEquals(com.example.model.Headgear.GAMCHA_HEAD, binod.headgear)
    assertEquals(0xFF0D9488.toInt(), binod.accentColor)
    assertEquals(com.example.model.MustacheStyle.BUSHY, binod.mustacheStyle)

    val mla = com.example.data.CharacterCatalog.findById("mla_vidhayak")
    assertEquals(com.example.model.OutfitStyle.NEHRU_JACKET, mla.outfitStyle)
    assertTrue(mla.hasSunglasses)
    assertEquals(com.example.model.MustacheStyle.BUSHY, mla.mustacheStyle)

    val madhav = com.example.data.CharacterCatalog.findById("madhav")
    assertTrue(madhav.hasCheckeredPattern)
    assertEquals(com.example.model.MustacheStyle.FULL_BEARD, madhav.mustacheStyle)

    val siSanjay = com.example.data.CharacterCatalog.findById("police_constable")
    assertEquals(com.example.model.OutfitStyle.KHAKI_UNIFORM, siSanjay.outfitStyle)
    assertEquals(com.example.model.Headgear.POLICE_CAP, siSanjay.headgear)
    assertEquals("lathi", siSanjay.defaultPropId)
    assertEquals("lathi", com.example.engine.PhuleraLoreEngine.getProfile("police_constable")?.defaultPropId)

    // Preserve realistic character height scaling relative to Panchayat Bhavan (~0.722) & non-overlapping spacing
    val ratio = com.example.engine.CentralDirectorEngine.CHARACTER_BASE_WORLD_HEIGHT /
      com.example.engine.CentralDirectorEngine.PANCHAYAT_VERANDA_HEIGHT_UNITS
    assertEquals(0.722f, ratio, 0.01f)
  }

  @Test
  fun `peak drama thumbnail scanner selects face zoom shock cue and extracts badge plus punchy hook words`() {
    val episode = com.example.model.ComedyEpisode(
      episodeId = "ep_14_bhoot_scam",
      title = "Episode 14: फुलेरा की टंकी पर बनराकस का भूतिया घोटाला | Deshi Katha",
      subtitle = "Ep 14 • Phulera Night Horror Comedy",
      synopsis = "Banrakas and Binod spread a bhoot rumor near Panchayat Bhavan.",
      scenes = listOf(
        com.example.model.ComedyScene(
          sceneId = "sc_intro",
          title = "Morning Tea",
          backgroundId = "chai_tapri",
          charactersPresent = listOf(
            com.example.model.SceneCharacterPlacement("vikas", 0.3f),
            com.example.model.SceneCharacterPlacement("sachiv_ji", 0.7f)
          ),
          dialogueLines = listOf(
            com.example.model.DialogueLine(
              id = "l1",
              speakerId = "vikas",
              text = "Chai pi lijiye Sachiv Ji.",
              emotion = com.example.model.Emotion.LAUGH,
              cameraCue = com.example.model.CameraCue.WIDE,
              startSec = 0f,
              endSec = 4f
            )
          )
        ),
        com.example.model.ComedyScene(
          sceneId = "sc_climax",
          title = "Night Tanki Twist",
          backgroundId = "panchayat_bhawan",
          lighting = com.example.model.LightingMode.NIGHT,
          charactersPresent = listOf(
            com.example.model.SceneCharacterPlacement("banrakas", 0.35f),
            com.example.model.SceneCharacterPlacement("binod", 0.7f)
          ),
          dialogueLines = listOf(
            com.example.model.DialogueLine(
              id = "l2",
              speakerId = "banrakas",
              text = "Dekh raha hai Binod! Yeh bhoot nahi, Pradhan Ji ka ghotala pakda gaya!",
              emotion = com.example.model.Emotion.SHOCKED,
              cameraCue = com.example.model.CameraCue.FACE_ZOOM,
              startSec = 10f,
              endSec = 16f
            )
          )
        )
      ),
      youtubeMetadata = com.example.model.YouTubeMetadata(
        title = "Episode 14: फुलेरा की टंकी पर बनराकस का भूतिया घोटाला",
        description = "",
        tags = emptyList(),
        thumbnailHookText = "",
        thumbnailSubtext = ""
      )
    )

    val peak = com.example.engine.StageCompositor.selectPeakDramaThumbnailCue(episode)
    assertNotNull(peak)
    assertEquals(1, peak!!.sceneIndex)
    assertEquals("l2", peak.lineId)
    assertEquals(com.example.model.CameraCue.FACE_ZOOM, peak.cameraCue)
    assertTrue("Expected peak timestamp inside climax cue (10..16s)", peak.timestampSec in 10f..16f)

    val badge = com.example.engine.StageCompositor.extractEpisodeNumberBadge(episode)
    assertEquals("EPISODE 14", badge)

    val hook = com.example.engine.StageCompositor.extractPunchyHindiHookWords(episode)
    val hookWordCount = hook.split(Regex("\\s+")).filter { it.isNotBlank() }.size
    assertTrue("Expected 2-4 punchy hook words, got '$hook'", hookWordCount in 2..4)
  }

  @Test
  fun `viral seo tag engine and webhook payload enforce panchayat seo 500 char cap and india location`() {
    val episode = com.example.model.ComedyEpisode(
      episodeId = "ep_12",
      title = "फुलेरा में भूत और चाय टपरी कांड",
      subtitle = "Episode 12",
      synopsis = "Banrakas, Binod, Sachiv Ji and Pradhan Ji investigate a haunted water tanki.",
      scenes = listOf(
        com.example.model.ComedyScene(
          sceneId = "s1",
          title = "Chai Tapri Night Horror",
          backgroundId = "chai_tapri",
          stageObjects = listOf("water_tanki", "chai_kettle"),
          charactersPresent = listOf(
            com.example.model.SceneCharacterPlacement("banrakas", 0.25f),
            com.example.model.SceneCharacterPlacement("binod", 0.55f),
            com.example.model.SceneCharacterPlacement("sachiv_ji", 0.78f)
          ),
          dialogueLines = listOf(
            com.example.model.DialogueLine(
              id = "c1",
              speakerId = "banrakas",
              text = "Bhoot aur ghotala dono ek saath hai!",
              emotion = com.example.model.Emotion.SHOCKED,
              cameraCue = com.example.model.CameraCue.DEADPAN_STARE,
              startSec = 0f,
              endSec = 4f
            )
          )
        )
      ),
      youtubeMetadata = com.example.model.YouTubeMetadata(
        title = "फुलेरा में भूत और चाय टपरी कांड",
        description = "",
        tags = emptyList(),
        thumbnailHookText = "टंकी पर भूत!",
        thumbnailSubtext = ""
      )
    )

    val tags = com.example.youtube.ViralSeoTagEngine.buildViralSeoTags(
      episode = episode,
      episodeMainTitle = "फुलेरा में भूत और चाय टपरी कांड"
    )
    assertTrue(tags.any { it == "Panchayat Season 5" })
    assertTrue(tags.any { it == "Dekh Raha Hai Binod" })
    assertTrue(tags.any { it == "Banrakas" })
    assertTrue(tags.any { it == "Binod" })
    assertTrue(tags.any { it == "Hindi Comedy Animation" })

    val ytChars = com.example.youtube.ViralSeoTagEngine.computeYouTubeTagCharacterCount(tags)
    assertTrue("YouTube tag chars ($ytChars) must stay <= 500", ytChars <= 500)
    assertTrue("CSV length (${tags.joinToString(",").length}) must stay <= 449", tags.joinToString(",").length <= 449)

    val payload = com.example.youtube.MakeWebhookClient.buildWebhookPayload(
      rawVideoFileUrl = "https://res.cloudinary.com/demo/video/upload/ep12.mp4",
      title = "फुलेरा में भूत | Deshi Katha",
      description = "Watch on Deshi Katha",
      tags = tags,
      privacy = "public",
      thumbnailUrl = "https://res.cloudinary.com/demo/image/upload/thumb12.jpg"
    )
    val json = payload.toJsonString()
    assertTrue(json.contains("\"country\":\"IN\""))
    assertTrue(json.contains("\"location\":\"India\""))
    assertTrue(json.contains("\"defaultLanguage\":\"hi\""))
    assertTrue(json.contains("\"defaultAudioLanguage\":\"hi\""))
    assertTrue(json.contains("\"categoryId\":\"23\""))
  }
}

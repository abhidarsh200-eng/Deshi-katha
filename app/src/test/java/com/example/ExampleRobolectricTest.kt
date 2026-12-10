package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

  @Test
  fun `read string from context`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val appName = context.getString(R.string.app_name)
    assertEquals("GramToon Studio", appName)
  }

  @Test
  fun `stage compositor renders both hybrid 3d and classic 2d frames cleanly`() {
    val bmp = android.graphics.Bitmap.createBitmap(640, 360, android.graphics.Bitmap.Config.ARGB_8888)
    val canvas = android.graphics.Canvas(bmp)
    val line = com.example.model.DialogueLine(
      id = "line_1",
      speakerId = "pradhan_ji",
      text = "Biometric machine chal hi nahi rahi!",
      emotion = com.example.model.Emotion.SHOCKED,
      action = com.example.model.CharacterAction.POINT,
      propId = "biometric_error",
      cameraCue = com.example.model.CameraCue.WIDE_TWO_SHOT,
      stageObjects = listOf("tractor", "vip_chair", "biometric_machine", "office_desk"),
      backgroundCharacters = listOf("villager_male", "tea_seller")
    )
    val scene = com.example.model.ComedyScene(
      sceneId = "scene_1",
      title = "Panchayat Biometric",
      backgroundId = "panchayat_bhawan",
      charactersPresent = listOf(
        com.example.model.SceneCharacterPlacement("pradhan_ji", 0.30f, facingRight = true),
        com.example.model.SceneCharacterPlacement("sachiv_ji", 0.70f, facingRight = false)
      ),
      stageObjects = listOf("vip_chair", "office_desk"),
      backgroundCharacters = listOf("villager_male"),
      dialogueLines = listOf(line)
    )
    val fx = com.example.engine.CameraFxEngine()

    com.example.engine.StageCompositor.renderFrame(
      canvas = canvas,
      targetWidth = 640f,
      targetHeight = 360f,
      scene = scene,
      activeLine = line,
      timeSec = 1.25f,
      isSpeaking = true,
      mouthShape = com.example.model.MouthShape.A,
      customRigs = emptyList(),
      cameraFx = fx,
      renderMode = com.example.model.StageRenderMode.HYBRID_3D
    )

    com.example.engine.StageCompositor.renderFrame(
      canvas = canvas,
      targetWidth = 640f,
      targetHeight = 360f,
      scene = scene,
      activeLine = line,
      timeSec = 1.25f,
      isSpeaking = true,
      mouthShape = com.example.model.MouthShape.O,
      customRigs = emptyList(),
      cameraFx = fx,
      renderMode = com.example.model.StageRenderMode.CLASSIC_2D
    )

    org.junit.Assert.assertTrue(
      com.example.engine.Village3DEngine.handlesStageObjectId("vip_chair")
    )

    // Verify 9:16 Portrait (720x1280) decoupled fixed buffer rendering in both 3D Hybrid and 2D Classic
    val portraitBmp = android.graphics.Bitmap.createBitmap(720, 1280, android.graphics.Bitmap.Config.ARGB_8888)
    val portraitCanvas = android.graphics.Canvas(portraitBmp)
    com.example.engine.StageCompositor.renderFrame(
      canvas = portraitCanvas,
      targetWidth = 720f,
      targetHeight = 1280f,
      scene = scene,
      activeLine = line,
      timeSec = 1.25f,
      isSpeaking = true,
      mouthShape = com.example.model.MouthShape.A,
      customRigs = emptyList(),
      cameraFx = fx,
      renderMode = com.example.model.StageRenderMode.HYBRID_3D
    )
    com.example.engine.StageCompositor.renderFrame(
      canvas = portraitCanvas,
      targetWidth = 720f,
      targetHeight = 1280f,
      scene = scene,
      activeLine = line,
      timeSec = 1.25f,
      isSpeaking = true,
      mouthShape = com.example.model.MouthShape.E,
      customRigs = emptyList(),
      cameraFx = fx,
      renderMode = com.example.model.StageRenderMode.CLASSIC_2D
    )
    com.example.engine.StageCompositor.renderOpeningDisclaimerFrame(
      canvas = portraitCanvas,
      targetWidth = 720f,
      targetHeight = 1280f,
      introConfig = com.example.model.IntroConfig(),
      elapsedSec = 1.5f
    )
    com.example.engine.StageCompositor.renderEpisodeTitleCardFrame(
      canvas = portraitCanvas,
      targetWidth = 720f,
      targetHeight = 1280f,
      episode = com.example.model.ComedyEpisode(
        episodeId = "ep_1",
        title = "Phulera Biometric Hungama",
        subtitle = "Deshi Katha",
        synopsis = "Comedy episode",
        scenes = listOf(scene),
        youtubeMetadata = com.example.model.YouTubeMetadata(
          title = "Phulera Biometric Hungama",
          description = "Hindi comedy",
          tags = listOf("Deshi Katha"),
          thumbnailHookText = "HUNGAMA",
          thumbnailSubtext = "NEW EPISODE"
        )
      ),
      introConfig = com.example.model.IntroConfig(),
      elapsedSec = 1.5f
    )
    bmp.recycle()
    portraitBmp.recycle()
  }

  @Test
  fun `vector blueprint fallback rasterizes to visible bitmap`() {
    val spec = com.example.engine.AutoAssetDesigner.MissingAssetSpec(
      id = "panchayat_trophy",
      displayName = "Panchayat Trophy",
      categoryTag = "stage_object"
    )
    val bp = com.example.engine.VectorBlueprintEngine.generateProceduralFallbackBlueprint(spec)
    val bmp = com.example.engine.VectorBlueprintEngine.rasterizeBlueprintToBitmap(bp, 128)
    org.junit.Assert.assertNotNull(bmp)
    org.junit.Assert.assertEquals(128, bmp!!.width)
    bmp.recycle()
  }

  @Test
  fun `production pack parser parses optional choreography fields and explain action`() {
    val json = """
      {
        "episode_title": "Kursi Kaand",
        "total_duration": 8.0,
        "scenes": [
          {
            "scene_id": 1,
            "start_sec": 0.0,
            "end_sec": 4.0,
            "bg": "panchayat_bhawan",
            "light": "day",
            "left_character": "pradhan_ji",
            "right_character": "sachiv_ji",
            "active_speaker": "pradhan_ji",
            "text": "Ye nayi VIP kursi hai!",
            "emotion": "laugh",
            "action": "explain",
            "prop": "govt_file",
            "stage_objects": ["vip_chair", "office_desk"],
            "cam": "wide_2shot",
            "blocking": "seated_office",
            "interaction": "sit_and_collapse",
            "facing": "partner",
            "listener_reaction": "facepalm"
          },
          {
            "scene_id": 1,
            "start_sec": 4.0,
            "end_sec": 8.0,
            "bg": "panchayat_bhawan",
            "light": "day",
            "left_character": "pradhan_ji",
            "right_character": "sachiv_ji",
            "active_speaker": "sachiv_ji",
            "text": "Pradhan Ji, kursi toot gayi!",
            "emotion": "deadpan",
            "action": "idle",
            "prop": "none",
            "cam": "deadpan_zoom_in",
            "facing": "camera"
          }
        ]
      }
    """.trimIndent()

    val parsed = com.example.engine.ProductionPackParser.parseDirectorJson(json)
    val lines = parsed.episode.scenes.first().dialogueLines
    assertEquals(2, lines.size)
    assertEquals(com.example.model.CharacterAction.EXPLAIN, lines[0].action)
    assertEquals(com.example.model.BlockingMode.SEATED_OFFICE, lines[0].blocking)
    assertEquals(com.example.model.StoryInteraction.SIT_AND_COLLAPSE, lines[0].interaction)
    assertEquals(com.example.model.FacingMode.PARTNER, lines[0].facing)
    assertEquals(com.example.model.ListenerReaction.FACEPALM, lines[0].listenerReaction)
    assertEquals(com.example.model.FacingMode.CAMERA, lines[1].facing)
  }

  @Test
  fun `story choreography director auto infers acting blocking and listener reactions`() {
    com.example.engine.StoryChoreographyDirector.resetTransitions()
    val placements = listOf(
      com.example.model.SceneCharacterPlacement("pradhan_ji", 0.27f, facingRight = true),
      com.example.model.SceneCharacterPlacement("sachiv_ji", 0.73f, facingRight = false)
    )

    // 1. Megaphone / loudspeaker blast -> soundwaves active + listener covers ears
    val megaphoneLine = com.example.model.DialogueLine(
      id = "mega_1",
      speakerId = "pradhan_ji",
      text = "Loudspeaker par sabko sunao, poora gaon hila do!",
      emotion = com.example.model.Emotion.ANGRY,
      action = com.example.model.CharacterAction.EXPLAIN,
      propId = "mic",
      stageObjects = listOf("loudspeaker_pole"),
      startSec = 0f,
      endSec = 4f,
      cameraCue = com.example.model.CameraCue.WIDE_TWO_SHOT
    )
    val megaScene = com.example.model.ComedyScene(
      sceneId = "s_mega",
      title = "Announcement",
      backgroundId = "panchayat_bhawan",
      charactersPresent = placements,
      dialogueLines = listOf(megaphoneLine)
    )
    val megaPlan = com.example.engine.StoryChoreographyDirector.evaluateFrame(
      scene = megaScene,
      activeLine = megaphoneLine,
      speakerCharId = "pradhan_ji",
      listenerCharId = "sachiv_ji",
      timeSec = 1.5f,
      bgCharacterIds = emptyList()
    )
    assertEquals(com.example.model.StoryInteraction.MEGAPHONE_BLAST, megaPlan.interaction)
    org.junit.Assert.assertTrue(megaPlan.propChoreography.soundwaveActive)
    assertEquals(
      com.example.model.ListenerReaction.EAR_COVER,
      megaPlan.characterStates["sachiv_ji"]?.listenerReaction
    )
    assertEquals(
      com.example.model.FacingMode.PARTNER,
      megaPlan.characterStates["pradhan_ji"]?.facingMode
    )

    // 2. Deadpan zoom in -> speaker stares straight at camera
    val deadpanLine = com.example.model.DialogueLine(
      id = "dp_1",
      speakerId = "sachiv_ji",
      text = "Haan bilkul, gaon mein NASA khulne wala hai.",
      emotion = com.example.model.Emotion.DEADPAN,
      action = com.example.model.CharacterAction.IDLE,
      startSec = 4f,
      endSec = 7f,
      cameraCue = com.example.model.CameraCue.DEADPAN_ZOOM_IN
    )
    val dpPlan = com.example.engine.StoryChoreographyDirector.evaluateFrame(
      scene = megaScene,
      activeLine = deadpanLine,
      speakerCharId = "sachiv_ji",
      listenerCharId = "pradhan_ji",
      timeSec = 5.0f,
      bgCharacterIds = emptyList()
    )
    assertEquals(
      com.example.model.FacingMode.CAMERA,
      dpPlan.characterStates["sachiv_ji"]?.facingMode
    )

    // 3. Biometric scan fail -> machine centered between characters + fail active
    val bioLine = com.example.model.DialogueLine(
      id = "bio_1",
      speakerId = "pradhan_ji",
      text = "Angootha laga raha hoon par biometric unregistered bol raha hai!",
      emotion = com.example.model.Emotion.SHOCKED,
      action = com.example.model.CharacterAction.POINT,
      propId = "biometric_error",
      stageObjects = listOf("biometric_machine"),
      startSec = 7f,
      endSec = 11f
    )
    val bioPlan = com.example.engine.StoryChoreographyDirector.evaluateFrame(
      scene = megaScene,
      activeLine = bioLine,
      speakerCharId = "pradhan_ji",
      listenerCharId = "sachiv_ji",
      timeSec = 9.0f,
      bgCharacterIds = emptyList()
    )
    assertEquals(com.example.model.StoryInteraction.BIOMETRIC_SCAN_FAIL, bioPlan.interaction)
    org.junit.Assert.assertTrue(bioPlan.propChoreography.biometricBetweenChars)
    org.junit.Assert.assertTrue(bioPlan.propChoreography.biometricScanFailActive)
  }

  @Test
  fun `all 30 built in 3d stage objects are registered and render cleanly with unknown fallback`() {
    val all30 = listOf(
      "election_banner", "loudspeaker_pole", "dj_loudspeaker", "charpai", "jalebi_stall",
      "vip_chair", "broken_chair", "office_desk", "biometric_machine", "tea_kettle",
      "samosa_plate", "bicycle", "tractor", "bolero_jeep", "auto_rickshaw",
      "handpump", "water_tank", "solar_panel", "generator", "atm_machine",
      "cow", "buffalo", "village_dog", "goat", "monkey",
      "crow_flock", "flying_drone", "falling_petals", "wedding_lights", "transformer_sparks"
    )
    all30.forEach { id ->
      org.junit.Assert.assertTrue(
        "Expected 3D Village engine to handle built-in stage object: $id",
        com.example.engine.Village3DEngine.handlesStageObjectId(id)
      )
    }

    val bmp = android.graphics.Bitmap.createBitmap(640, 360, android.graphics.Bitmap.Config.ARGB_8888)
    val canvas = android.graphics.Canvas(bmp)
    val fx = com.example.engine.CameraFxEngine()
    val line = com.example.model.DialogueLine(
      id = "all_props_1",
      speakerId = "pradhan_ji",
      text = "Ye lo nayi kursi aur golden trophy bhi!",
      emotion = com.example.model.Emotion.ANGRY,
      action = com.example.model.CharacterAction.EXPLAIN,
      propId = "english_notice",
      stageObjects = listOf("vip_chair", "broken_chair", "jalebi_stall", "mystery_golden_trophy"),
      cameraCue = com.example.model.CameraCue.DEADPAN_ZOOM_IN,
      blocking = com.example.model.BlockingMode.CONFRONTATION,
      interaction = com.example.model.StoryInteraction.SIT_AND_COLLAPSE,
      listenerReaction = com.example.model.ListenerReaction.SHOCKED_STEP_BACK,
      startSec = 0f,
      endSec = 5f
    )
    val scene = com.example.model.ComedyScene(
      sceneId = "s_all30",
      title = "Full Stress Test",
      backgroundId = "panchayat_bhawan",
      charactersPresent = listOf(
        com.example.model.SceneCharacterPlacement("pradhan_ji", 0.28f, facingRight = true),
        com.example.model.SceneCharacterPlacement("banrakas", 0.72f, facingRight = false)
      ),
      dialogueLines = listOf(line)
    )
    com.example.engine.StageCompositor.renderFrame(
      canvas = canvas,
      targetWidth = 640f,
      targetHeight = 360f,
      scene = scene,
      activeLine = line,
      timeSec = 2.0f,
      isSpeaking = true,
      mouthShape = com.example.model.MouthShape.A,
      customRigs = emptyList(),
      cameraFx = fx,
      renderMode = com.example.model.StageRenderMode.HYBRID_3D
    )
    bmp.recycle()
  }

  @Test
  fun `cinema drone director resolves all six camera angles and renders 16x9 and 9x16 cleanly`() {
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
    val otsRightLine = explainLine.copy(
      id = "d_2",
      speakerId = "pradhan_ji",
      cameraCue = com.example.model.CameraCue.ZOOM_LEFT_SPEAKER,
      startSec = 5f,
      endSec = 9f
    )
    val otsLeftLine = explainLine.copy(
      id = "d_3",
      speakerId = "sachiv_ji",
      cameraCue = com.example.model.CameraCue.REACTION_CUT_TO,
      startSec = 9f,
      endSec = 13f
    )
    val lowDramaLine = explainLine.copy(
      id = "d_4",
      speakerId = "banrakas",
      emotion = com.example.model.Emotion.ANGRY,
      cameraCue = com.example.model.CameraCue.DEADPAN_ZOOM_IN,
      sfxId = "dramatic_thud",
      startSec = 13f,
      endSec = 17f
    )
    val highChaosLine = explainLine.copy(
      id = "d_5",
      speakerId = "pradhan_ji",
      cameraCue = com.example.model.CameraCue.COMIC_SHAKE,
      interaction = com.example.model.StoryInteraction.SLIP_AND_FALL,
      startSec = 17f,
      endSec = 21f
    )

    // 1. First 2.5s of outdoor scene -> DRONE_ESTABLISHING
    assertEquals(
      com.example.model.CinemaCameraAngle.DRONE_ESTABLISHING,
      com.example.engine.CinemaDroneDirector.resolveActiveAngle(
        scene = outdoorScene,
        activeLine = explainLine,
        timeSec = 0.9f,
        speakerXNorm = 0.28f
      )
    )
    // 2. After 2.5s on explain/conversation -> STEADICAM_ORBIT
    assertEquals(
      com.example.model.CinemaCameraAngle.STEADICAM_ORBIT,
      com.example.engine.CinemaDroneDirector.resolveActiveAngle(
        scene = outdoorScene,
        activeLine = explainLine,
        timeSec = 3.2f,
        speakerXNorm = 0.28f
      )
    )
    // 3. Speaker on left in closeup -> OVER_THE_SHOULDER_RIGHT (camera behind right listener)
    assertEquals(
      com.example.model.CinemaCameraAngle.OVER_THE_SHOULDER_RIGHT,
      com.example.engine.CinemaDroneDirector.resolveActiveAngle(
        scene = outdoorScene,
        activeLine = otsRightLine,
        timeSec = 6.0f,
        speakerXNorm = 0.28f
      )
    )
    // 4. Reaction closeup when target is on right -> OVER_THE_SHOULDER_LEFT
    assertEquals(
      com.example.model.CinemaCameraAngle.OVER_THE_SHOULDER_LEFT,
      com.example.engine.CinemaDroneDirector.resolveActiveAngle(
        scene = outdoorScene,
        activeLine = otsLeftLine,
        timeSec = 10.0f,
        speakerXNorm = 0.72f
      )
    )
    // 5. Angry / Dramatic Thud -> LOW_ANGLE_DRAMA
    assertEquals(
      com.example.model.CinemaCameraAngle.LOW_ANGLE_DRAMA,
      com.example.engine.CinemaDroneDirector.resolveActiveAngle(
        scene = outdoorScene,
        activeLine = lowDramaLine,
        timeSec = 14.0f,
        speakerXNorm = 0.72f
      )
    )
    // 6. Comic shake / slip_and_fall -> HIGH_ANGLE_CHAOS
    assertEquals(
      com.example.model.CinemaCameraAngle.HIGH_ANGLE_CHAOS,
      com.example.engine.CinemaDroneDirector.resolveActiveAngle(
        scene = outdoorScene,
        activeLine = highChaosLine,
        timeSec = 18.0f,
        speakerXNorm = 0.28f
      )
    )

    // Render all 6 angles in both 16:9 landscape and 9:16 portrait without throwing
    val cases = listOf(
      explainLine to 0.8f,
      explainLine to 3.4f,
      otsRightLine to 6.5f,
      otsLeftLine to 10.5f,
      lowDramaLine to 14.5f,
      highChaosLine to 18.5f
    )
    listOf(640 to 360, 360 to 640).forEach { (w, h) ->
      val bmp = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
      val canvas = android.graphics.Canvas(bmp)
      val fx = com.example.engine.CameraFxEngine()
      cases.forEach { (line, t) ->
        com.example.engine.StageCompositor.renderFrame(
          canvas = canvas,
          targetWidth = w.toFloat(),
          targetHeight = h.toFloat(),
          scene = outdoorScene,
          activeLine = line,
          timeSec = t,
          isSpeaking = true,
          mouthShape = com.example.model.MouthShape.O,
          customRigs = emptyList(),
          cameraFx = fx,
          renderMode = com.example.model.StageRenderMode.HYBRID_3D
        )
      }
      bmp.recycle()
    }
  }

  @Test
  fun `concurrent preview rendering and thumbnail generation is thread safe without shader NPE`() {
    val line = com.example.model.DialogueLine(
      id = "conc_1",
      speakerId = "pradhan_ji",
      text = "Panchayat Bhawan mein sab log aayiye!",
      emotion = com.example.model.Emotion.SHOCKED,
      action = com.example.model.CharacterAction.POINT,
      propId = "chai_cup",
      stageObjects = listOf("jalebi_stall", "bicycle"),
      startSec = 0f,
      endSec = 6f
    )
    val scene = com.example.model.ComedyScene(
      sceneId = "s_conc",
      title = "Concurrent Safety Test",
      backgroundId = "panchayat_bhawan",
      charactersPresent = listOf(
        com.example.model.SceneCharacterPlacement("pradhan_ji", 0.28f, facingRight = true),
        com.example.model.SceneCharacterPlacement("sachiv_ji", 0.72f, facingRight = false)
      ),
      dialogueLines = listOf(line)
    )
    val episode = com.example.model.ComedyEpisode(
      episodeId = "ep_conc_1",
      title = "Phulera Test Episode",
      subtitle = "Concurrent Stress Test",
      synopsis = "Verifies thread-safe rendering.",
      scenes = listOf(scene),
      youtubeMetadata = com.example.model.YouTubeMetadata(
        title = "Phulera Test Episode",
        description = "Test",
        tags = listOf("phulera"),
        thumbnailHookText = "TEST!",
        thumbnailSubtext = "PHULERA"
      )
    )

    val failures = java.util.concurrent.CopyOnWriteArrayList<Throwable>()
    val latch = java.util.concurrent.CountDownLatch(2)

    val previewThread = Thread {
      val bmp = android.graphics.Bitmap.createBitmap(320, 180, android.graphics.Bitmap.Config.ARGB_8888)
      val canvas = android.graphics.Canvas(bmp)
      val fx = com.example.engine.CameraFxEngine()
      try {
        repeat(18) { idx ->
          com.example.engine.StageCompositor.renderFrame(
            canvas = canvas,
            targetWidth = 320f,
            targetHeight = 180f,
            scene = scene,
            activeLine = line,
            timeSec = idx * 0.2f,
            isSpeaking = idx % 2 == 0,
            mouthShape = com.example.model.MouthShape.A,
            customRigs = emptyList(),
            cameraFx = fx,
            renderMode = com.example.model.StageRenderMode.HYBRID_3D
          )
        }
      } catch (t: Throwable) {
        failures.add(t)
      } finally {
        bmp.recycle()
        latch.countDown()
      }
    }

    val thumbnailThread = Thread {
      try {
        repeat(8) {
          val thumb = com.example.engine.StageCompositor.renderYouTubeThumbnailBitmap(
            episode = episode,
            customRigs = emptyList()
          )
          thumb.recycle()
        }
      } catch (t: Throwable) {
        failures.add(t)
      } finally {
        latch.countDown()
      }
    }

    previewThread.start()
    thumbnailThread.start()
    org.junit.Assert.assertTrue(
      "Concurrent render threads timed out",
      latch.await(30, java.util.concurrent.TimeUnit.SECONDS)
    )
    org.junit.Assert.assertTrue(
      "Expected zero concurrent render exceptions, got: ${failures.firstOrNull()?.stackTraceToString()}",
      failures.isEmpty()
    )
  }

  @Test
  fun `central director solo cue duo spacing 3d auto framing and interactive scene editor render and hit test cleanly`() {
    val baseScene = com.example.model.ComedyScene(
      sceneId = "s_central_director",
      title = "Phulera Courtyard",
      backgroundId = "panchayat_bhawan",
      lighting = com.example.model.LightingMode.DAY,
      charactersPresent = listOf(
        com.example.model.SceneCharacterPlacement("pradhan_ji", 0.27f, true),
        com.example.model.SceneCharacterPlacement("sachiv_ji", 0.73f, false)
      ),
      dialogueLines = emptyList()
    )

    // 1. Solo cue (right_character == "") -> right unmounted, left centered at x = 0 facing camera
    val soloLine = com.example.model.DialogueLine(
      id = "solo_outro",
      speakerId = "pradhan_ji",
      text = "Subscribe kijiye Deshi Katha!",
      emotion = com.example.model.Emotion.LAUGH,
      action = com.example.model.CharacterAction.WAVE,
      cueLeftCharacterId = "pradhan_ji",
      cueRightCharacterId = null,
      isSoloCue = true,
      startSec = 0f,
      endSec = 4f
    )
    val soloState = com.example.engine.CentralDirectorEngine.resolveSceneState(baseScene, soloLine, 1.5f)
    org.junit.Assert.assertTrue(soloState.isSoloMode)
    org.junit.Assert.assertNull(soloState.rightActor)
    assertEquals(1, soloState.activeActors.size)
    assertEquals(0f, soloState.leftActor!!.worldX, 0.01f)
    assertEquals(0f, soloState.leftActor.yawRad, 0.01f)
    assertEquals(5.5f, soloState.groupFraming.recommendedDistanceZ, 0.05f)

    // 2. Duo wide_2shot -> >= 3.8 separation + authentic 3/4 turn facing (+0.48 / -0.48) + 4 ambient villagers
    val duoLine = com.example.model.DialogueLine(
      id = "duo_1",
      speakerId = "pradhan_ji",
      text = "Sachiv ji, register kahan hai?",
      emotion = com.example.model.Emotion.DEADPAN,
      action = com.example.model.CharacterAction.EXPLAIN,
      cameraCue = com.example.model.CameraCue.WIDE_TWO_SHOT,
      cueLeftCharacterId = "pradhan_ji",
      cueRightCharacterId = "sachiv_ji",
      startSec = 4f,
      endSec = 9f
    )
    val duoState = com.example.engine.CentralDirectorEngine.resolveSceneState(baseScene, duoLine, 6.0f)
    org.junit.Assert.assertFalse(duoState.isSoloMode)
    assertEquals(2, duoState.activeActors.size)
    org.junit.Assert.assertTrue(duoState.actorWorldSeparation >= 3.79f)
    org.junit.Assert.assertTrue(duoState.leftActor!!.yawRad > 0.35f)
    org.junit.Assert.assertTrue(duoState.rightActor!!.yawRad < -0.35f)
    assertEquals(4, duoState.ambientVillagers.size)

    // Indoor -> 0 ambient villagers
    val indoorState = com.example.engine.CentralDirectorEngine.resolveSceneState(
      baseScene.copy(backgroundId = "panchayat_office"),
      duoLine,
      6.0f
    )
    assertEquals(0, indoorState.ambientVillagers.size)

    // 3. 4-character Custom Cast + Smart Auto-Framing + StageCompositor Edit Mode + HitMap raycasting
    val customCastLine = com.example.model.DialogueLine(
      id = "edit_4cast",
      speakerId = "banrakas",
      text = "Poora Phulera ikattha ho gaya!",
      customCast = listOf(
        com.example.model.CustomCastMember("pradhan_ji", -3.2f, 2.2f, com.example.model.FacingMode.RIGHT),
        com.example.model.CustomCastMember("sachiv_ji", -0.8f, 2.2f, com.example.model.FacingMode.CAMERA),
        com.example.model.CustomCastMember("banrakas", 1.5f, 2.2f, com.example.model.FacingMode.LEFT),
        com.example.model.CustomCastMember("extra_villager", 3.8f, 2.6f, com.example.model.FacingMode.LEFT)
      ),
      startSec = 10f,
      endSec = 15f
    )
    val customResolved = com.example.engine.CentralDirectorEngine.resolveSceneState(
      baseScene, customCastLine, 12.0f, isSceneEditMode = true
    )
    org.junit.Assert.assertTrue(customResolved.hasCustomCast)
    assertEquals(4, customResolved.activeActors.size)
    org.junit.Assert.assertTrue(customResolved.groupFraming.recommendedDistanceZ >= 13.0f)

    // Render in 3D Hybrid & 2D Classic Edit Mode and verify hit-map hit-testing + ground unproject
    val bmp = android.graphics.Bitmap.createBitmap(1280, 720, android.graphics.Bitmap.Config.ARGB_8888)
    val canvas = android.graphics.Canvas(bmp)
    val fx = com.example.engine.CameraFxEngine()
    var capturedHitMap3D: com.example.engine.StageCompositor.StageFrameHitMap? = null
    com.example.engine.StageCompositor.renderFrame(
      canvas = canvas,
      targetWidth = 1280f,
      targetHeight = 720f,
      scene = baseScene,
      activeLine = customCastLine,
      timeSec = 12.0f,
      isSpeaking = false,
      mouthShape = com.example.model.MouthShape.REST,
      customRigs = emptyList(),
      cameraFx = fx,
      renderMode = com.example.model.StageRenderMode.HYBRID_3D,
      isSceneEditMode = true,
      selectedActorIndex = 2,
      onHitMapReady = { capturedHitMap3D = it }
    )
    org.junit.Assert.assertNotNull(capturedHitMap3D)
    assertEquals(4, capturedHitMap3D!!.actors.size)
    val thirdActor = capturedHitMap3D!!.actors[2]
    assertEquals(2, capturedHitMap3D!!.hitTestActorIndex(thirdActor.footXLogical, (thirdActor.footYLogical + thirdActor.headTopYLogical) * 0.5f))
    val (unprojX, unprojZ) = capturedHitMap3D!!.logicalToWorldXZ(thirdActor.footXLogical, thirdActor.footYLogical)
    org.junit.Assert.assertTrue("Unprojected X ($unprojX) must stay clamped inside safe stage bounds", unprojX in -5.4f..5.4f)
    org.junit.Assert.assertTrue("Unprojected Z ($unprojZ) must stay clamped inside safe stage bounds", unprojZ in -1.2f..5.6f)

    // Also render 2D Classic Edit Mode cleanly
    var capturedHitMap2D: com.example.engine.StageCompositor.StageFrameHitMap? = null
    com.example.engine.StageCompositor.renderFrame(
      canvas = canvas,
      targetWidth = 1280f,
      targetHeight = 720f,
      scene = baseScene,
      activeLine = customCastLine,
      timeSec = 12.0f,
      isSpeaking = false,
      mouthShape = com.example.model.MouthShape.REST,
      customRigs = emptyList(),
      cameraFx = fx,
      renderMode = com.example.model.StageRenderMode.CLASSIC_2D,
      isSceneEditMode = true,
      selectedActorIndex = 1,
      onHitMapReady = { capturedHitMap2D = it }
    )
    org.junit.Assert.assertNotNull(capturedHitMap2D)
    assertEquals(4, capturedHitMap2D!!.actors.size)
    bmp.recycle()

    // 4. ProductionPackParser parses optional custom_cast + solo cue right_character == ""
    val json = """
      {
        "episode_title": "Scene Editor Test",
        "total_duration": 8.0,
        "scenes": [
          {
            "scene_id": 1,
            "start_sec": 0.0,
            "end_sec": 4.0,
            "bg": "panchayat_bhawan",
            "light": "day",
            "left_character": "pradhan_ji",
            "right_character": "",
            "active_speaker": "pradhan_ji",
            "text": "Namaste Phulera!"
          },
          {
            "scene_id": 2,
            "start_sec": 4.0,
            "end_sec": 8.0,
            "bg": "panchayat_bhawan",
            "light": "night",
            "left_character": "pradhan_ji",
            "right_character": "sachiv_ji",
            "active_speaker": "banrakas",
            "text": "Sab aa gaye!",
            "custom_cast": [
              { "name": "pradhan_ji", "x": -2.5, "z": 2.2, "facing": "right" },
              { "name": "banrakas", "x": 0.0, "z": 2.2, "facing": "camera" },
              { "name": "extra_villager", "x": 2.6, "z": 2.4, "facing": "left" }
            ]
          }
        ]
      }
    """.trimIndent()
    val parsed = com.example.engine.ProductionPackParser.parseDirectorJson(json)
    val cue1 = parsed.episode.scenes[0].dialogueLines.first()
    val cue2 = parsed.episode.scenes[1].dialogueLines.first()
    org.junit.Assert.assertTrue("Cue 1 with right_character='' must be solo", cue1.isSoloCue)
    org.junit.Assert.assertNull(cue1.cueRightCharacterId)
    org.junit.Assert.assertNotNull(cue2.customCast)
    assertEquals(3, cue2.customCast!!.size)
    assertEquals("extra_villager", cue2.customCast!![2].name)
    assertEquals(com.example.model.FacingMode.LEFT, cue2.customCast!![2].facing)
  }

  @Test
  fun `9x16 auto shorts preview and export centers active speaker smoothly in 2D and 3D with full opacity`() {
    val line1 = com.example.model.DialogueLine(
      id = "s_l1",
      speakerId = "pradhan_ji",
      text = "Dekho ji, pani ki tanki par koi nahi chadhna!",
      emotion = com.example.model.Emotion.LAUGH,
      action = com.example.model.CharacterAction.EXPLAIN,
      cameraCue = com.example.model.CameraCue.WIDE_TWO_SHOT,
      startSec = 3.0f,
      endSec = 6.0f
    )
    val line2 = com.example.model.DialogueLine(
      id = "s_l2",
      speakerId = "sachiv_ji",
      text = "Pradhan ji, sab upar hi dekh rahe hain.",
      emotion = com.example.model.Emotion.SARCASTIC,
      action = com.example.model.CharacterAction.POINT,
      cameraCue = com.example.model.CameraCue.WIDE_TWO_SHOT,
      startSec = 6.0f,
      endSec = 9.0f
    )
    val scene = com.example.model.ComedyScene(
      sceneId = "s_robo_shorts_center",
      title = "Panchayat Courtyard",
      backgroundId = "panchayat_bhawan",
      startSec = 0f,
      charactersPresent = listOf(
        com.example.model.SceneCharacterPlacement("pradhan_ji", 0.27f, facingRight = true),
        com.example.model.SceneCharacterPlacement("sachiv_ji", 0.73f, facingRight = false)
      ),
      dialogueLines = listOf(line1, line2)
    )

    // Verify opaque alpha == 1.0f even right at scene/line start (0.0s and 3.0s) and smooth 0.35s speaker pan
    val stateStart = com.example.engine.CentralDirectorEngine.resolveSceneState(
      scene = scene,
      activeLine = line1,
      timeSec = 3.0f,
      isShortVerticalMode = true,
      isPortrait = true
    )
    org.junit.Assert.assertTrue(stateStart.activeActors.all { it.entranceAlpha == 1.0f })
    val leftWorldX = stateStart.leftActor!!.worldX
    val rightWorldX = stateStart.rightActor!!.worldX
    assertEquals(leftWorldX, stateStart.easedSpeakerWorldX, 0.05f)

    val stateMid = com.example.engine.CentralDirectorEngine.resolveSceneState(
      scene = scene,
      activeLine = line2,
      timeSec = 6.175f,
      isShortVerticalMode = true,
      isPortrait = true
    )
    org.junit.Assert.assertTrue(stateMid.activeActors.all { it.entranceAlpha == 1.0f })
    assertEquals((leftWorldX + rightWorldX) * 0.5f, stateMid.easedSpeakerWorldX, 0.08f)

    val stateEnd = com.example.engine.CentralDirectorEngine.resolveSceneState(
      scene = scene,
      activeLine = line2,
      timeSec = 6.40f,
      isShortVerticalMode = true,
      isPortrait = true
    )
    assertEquals(rightWorldX, stateEnd.easedSpeakerWorldX, 0.05f)

    // Render actual 720x1280 9:16 frames in BOTH 3D Hybrid and 2D Classic and verify speaker screen X is centered (~360px)!
    val bmp = android.graphics.Bitmap.createBitmap(720, 1280, android.graphics.Bitmap.Config.ARGB_8888)
    val canvas = android.graphics.Canvas(bmp)
    val fx = com.example.engine.CameraFxEngine()

    var hit3D: com.example.engine.StageCompositor.StageFrameHitMap? = null
    com.example.engine.StageCompositor.renderFrame(
      canvas = canvas,
      targetWidth = 720f,
      targetHeight = 1280f,
      scene = scene,
      activeLine = line1,
      timeSec = 3.5f,
      isSpeaking = true,
      mouthShape = com.example.model.MouthShape.A,
      customRigs = emptyList(),
      cameraFx = fx,
      renderMode = com.example.model.StageRenderMode.HYBRID_3D,
      isShortVerticalMode = true,
      onHitMapReady = { hit3D = it }
    )
    val speaker3DX = hit3D!!.actors.first { it.characterId == "pradhan_ji" }.footXLogical
    org.junit.Assert.assertTrue(
      "3D 9:16 left speaker must be centered near 540 logical X (not pushed to left edge), was $speaker3DX",
      speaker3DX in 420f..660f
    )

    var hit2D: com.example.engine.StageCompositor.StageFrameHitMap? = null
    com.example.engine.StageCompositor.renderFrame(
      canvas = canvas,
      targetWidth = 720f,
      targetHeight = 1280f,
      scene = scene,
      activeLine = line1,
      timeSec = 3.5f,
      isSpeaking = true,
      mouthShape = com.example.model.MouthShape.A,
      customRigs = emptyList(),
      cameraFx = fx,
      renderMode = com.example.model.StageRenderMode.CLASSIC_2D,
      isShortVerticalMode = true,
      onHitMapReady = { hit2D = it }
    )
    val speaker2DX = hit2D!!.actors.first { it.characterId == "pradhan_ji" }.footXLogical
    org.junit.Assert.assertTrue(
      "2D 9:16 left speaker must be centered near 540 logical X (not pushed to left edge), was $speaker2DX",
      speaker2DX in 480f..600f
    )
    bmp.recycle()
  }

  @Test
  fun `minimal asset Master Pro JSON spawns custom procedural rigs location assets props blocking facing and reactions`() {
    val masterProJson = """
      {
        "episode_title": "Phulera Minimal Asset Special",
        "characters": [
          {
            "id": "chacha_halwai",
            "name": "Chacha Halwai",
            "color": "#E65100",
            "attire": "kurta",
            "tags": ["gamchha", "glasses"]
          },
          {
            "id": "shanti_chachi",
            "name": "Shanti Chachi",
            "color": "#AD1457",
            "attire": "saree",
            "tags": ["pallu", "female"]
          },
          {
            "id": "havaldar_tiwari",
            "name": "Havaldar Tiwari",
            "attire": "khaki",
            "tags": ["police-cap", "mustache"]
          }
        ],
        "scenes": [
          {
            "scene_id": "sc_1",
            "start_sec": 0.0,
            "end_sec": 4.0,
            "location": "chai_tapri",
            "light": "evening",
            "characters": ["chacha_halwai", "binod", "prahlad_cha"],
            "active_speaker": "chacha_halwai",
            "text": "Dekh raha hai Binod, garma garam jalebi!",
            "assets": ["jalebi_stall", "charpai"],
            "props": ["chai_cup"],
            "blocking": "stall_hangout",
            "facing": "partner",
            "listener_reaction": "deadpan_blink",
            "cam": "wide_2shot"
          },
          {
            "scene_id": "sc_2",
            "start_sec": 4.0,
            "end_sec": 8.0,
            "location": "police_thana",
            "light": "night",
            "left_character": "havaldar_tiwari",
            "right_character": "shanti_chachi",
            "active_speaker": "havaldar_tiwari",
            "text": "Thana mein shanti rakhiye!",
            "assets": ["office_desk"],
            "blocking": "confrontation",
            "facing": "partner",
            "listener_reaction": "facepalm",
            "cam": "medium_closeup_speaker"
          }
        ]
      }
    """.trimIndent()

    val parsed = com.example.engine.ProductionPackParser.parseDirectorJson(
      rawJson = masterProJson,
      fileName = "minimal_asset_pack.json"
    )

    assertEquals(2, parsed.sceneCount)
    assertEquals(2, parsed.cueCount)

    val rigsById = parsed.generatedProceduralRigs.associateBy { it.id }
    val halwai = rigsById["chacha_halwai"]
    org.junit.Assert.assertNotNull("chacha_halwai must be procedurally spawned", halwai)
    assertEquals(0xFFE65100.toInt(), halwai!!.primaryClothColor)
    assertEquals(com.example.model.OutfitStyle.KURTA_PYJAMA, halwai.outfitStyle)
    assertEquals(com.example.model.Headgear.GAMCHA_HEAD, halwai.headgear)
    org.junit.Assert.assertTrue("gamchha+glasses tag must enable glasses", halwai.hasGlasses)

    val chachi = rigsById["shanti_chachi"]
    org.junit.Assert.assertNotNull("shanti_chachi must be procedurally spawned", chachi)
    assertEquals(0xFFAD1457.toInt(), chachi!!.primaryClothColor)
    assertEquals(com.example.model.OutfitStyle.SAREE, chachi.outfitStyle)
    assertEquals(com.example.model.Headgear.SAREE_PALLU, chachi.headgear)
    org.junit.Assert.assertTrue(chachi.isFemale)

    val havaldar = rigsById["havaldar_tiwari"]
    org.junit.Assert.assertNotNull("havaldar_tiwari must be procedurally spawned", havaldar)
    assertEquals(com.example.model.OutfitStyle.KHAKI_UNIFORM, havaldar!!.outfitStyle)
    assertEquals(com.example.model.Headgear.POLICE_CAP, havaldar.headgear)

    val scene1 = parsed.episode.scenes[0]
    val line1 = scene1.dialogueLines[0]
    assertEquals("chai_tapri", scene1.backgroundId)
    assertEquals(com.example.model.LightingMode.EVENING, scene1.lighting)
    assertEquals("chacha_halwai", line1.cueLeftCharacterId)
    assertEquals("binod", line1.cueRightCharacterId)
    org.junit.Assert.assertTrue(scene1.backgroundCharacters.contains("prahlad_cha"))
    assertEquals("chai_cup", line1.propId)
    org.junit.Assert.assertTrue(line1.stageObjects.contains("jalebi_stall"))
    org.junit.Assert.assertTrue(line1.stageObjects.contains("charpai"))
    assertEquals(com.example.model.BlockingMode.STALL_HANGOUT, line1.blocking)
    assertEquals(com.example.model.FacingMode.PARTNER, line1.facing)
    assertEquals(com.example.model.ListenerReaction.DEADPAN_BLINK, line1.listenerReaction)

    val scene2 = parsed.episode.scenes[1]
    val line2 = scene2.dialogueLines[0]
    assertEquals("police_thana", scene2.backgroundId)
    assertEquals(com.example.model.LightingMode.NIGHT, scene2.lighting)
    assertEquals("havaldar_tiwari", line2.cueLeftCharacterId)
    assertEquals("shanti_chachi", line2.cueRightCharacterId)
    org.junit.Assert.assertTrue(line2.stageObjects.contains("office_desk"))
    assertEquals(com.example.model.ListenerReaction.FACEPALM, line2.listenerReaction)
  }

  @Test
  fun `masterProDirectorJson all eight locations and cues parse cleanly`() {
    val expectedLocations = mapOf(
      "peepal_chowk" to "village_chaupal",
      "panchayat_courtyard" to "panchayat_bhawan",
      "panchayat_office_inside" to "panchayat_office_interior",
      "flag_chabutra" to "panchayat_bhawan",
      "water_tanki_top" to "water_tanki_market",
      "khet_haveli" to "khet_farm",
      "pradhan_aangan" to "pradhan_house_aangan",
      "mandir" to "shiva_mandir_chowk"
    )
    expectedLocations.forEach { (locToken, expectedBg) ->
      assertEquals(
        "Location '$locToken' must map to '$expectedBg'",
        expectedBg,
        com.example.engine.ScriptEntityDetector.resolveKnownBackgroundIdOrNull(locToken)
      )
    }

    val masterProJson = """
      {
        "title": "Phulera Tanki & Flag Mystery",
        "character_registry": {
          "sachiv_ji": { "name": "Sachiv Ji", "role": "Secretary" },
          "vikas": { "name": "Vikas", "role": "Sahayak" }
        },
        "cues": [
          {
            "scene_id": 1,
            "start_sec": 0.0,
            "end_sec": 2.4,
            "speaker": "sachiv_ji",
            "listener": "vikas",
            "text": "Vikas, ye flag_chabutra ke paas file kaun rakh gaya?",
            "location": "flag_chabutra",
            "anchor": "flag_chabutra",
            "pose": "deadpan_stare",
            "cam": "DEADPAN_STARE",
            "light": "day",
            "listener_reaction": "deadpan_blink",
            "cutaway_bubble": { "label": "Sarkari File", "icon": "📄" }
          },
          {
            "scene_id": 2,
            "start_sec": 2.4,
            "end_sec": 5.2,
            "speaker": "vikas",
            "listener": "sachiv_ji",
            "text": "Sir ji, upar water tanki pe hawa chal rahi hai!",
            "location": "water_tanki_top",
            "anchor": "water_tanki_top",
            "pose": "explain",
            "cam": "FACE_ZOOM",
            "light": "evening",
            "listener_reaction": "nod_agree"
          },
          {
            "scene_id": 3,
            "start_sec": 5.2,
            "end_sec": 8.0,
            "speaker": "pradhan_ji",
            "listener": "banrakas",
            "text": "Mandir mein kasam khao Banrakas!",
            "location": "mandir",
            "cam": "LOW_ANGLE_DRAMA",
            "light": "day"
          }
        ]
      }
    """.trimIndent()

    val parsed = com.example.engine.ProductionPackParser.parseDirectorJson(masterProJson)
    assertEquals(3, parsed.episode.scenes.size)

    val cue1Scene = parsed.episode.scenes[0]
    val cue1Line = cue1Scene.dialogueLines.first()
    assertEquals("panchayat_bhawan", cue1Scene.backgroundId)
    assertEquals("flag_chabutra", cue1Line.locationId)
    assertEquals("flag_chabutra", cue1Line.anchorId)
    assertEquals("deadpan_stare", cue1Line.pose)
    assertEquals(com.example.model.CameraCue.DEADPAN_STARE, cue1Line.cameraCue)
    org.junit.Assert.assertTrue(cue1Line.explicitCameraCue)
    assertEquals("Sarkari File", cue1Line.cutawayBubble?.label)

    val cue2Scene = parsed.episode.scenes[1]
    val cue2Line = cue2Scene.dialogueLines.first()
    assertEquals("water_tanki_market", cue2Scene.backgroundId)
    assertEquals("water_tanki_top", cue2Line.anchorId)
    assertEquals(com.example.model.LightingMode.EVENING, cue2Scene.lighting)
    assertEquals(com.example.model.CameraCue.FACE_ZOOM, cue2Line.cameraCue)
  }
}


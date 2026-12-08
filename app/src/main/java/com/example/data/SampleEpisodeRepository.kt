package com.example.data

import com.example.model.ComedyEpisode
import com.example.model.YouTubeMetadata

object SampleEpisodeRepository {

    fun stampExactTimestamps(episode: ComedyEpisode): ComedyEpisode {
        var cursorMs = 0L
        val stampedScenes = episode.scenes.map { scene ->
            val sceneStart = cursorMs
            val stampedLines = scene.dialogueLines.map { line ->
                val lineStart = cursorMs
                val lineEnd = lineStart + line.pauseBeforeMs + line.durationMs
                cursorMs = lineEnd
                line.copy(
                    startSec = lineStart / 1000f,
                    endSec = lineEnd / 1000f
                )
            }
            val sceneEnd = cursorMs.coerceAtLeast(sceneStart + 1000L)
            scene.copy(
                startSec = sceneStart / 1000f,
                endSec = sceneEnd / 1000f,
                dialogueLines = stampedLines
            )
        }
        return episode.copy(scenes = stampedScenes)
    }

    /**
     * Clean empty project state with Desi Katha branding and zero hardcoded demo scenes.
     */
    fun createEmptyEpisode(): ComedyEpisode {
        return ComedyEpisode(
            episodeId = "empty_project",
            title = "Desi Katha",
            subtitle = "",
            synopsis = "",
            targetDurationMinutes = 1,
            scenes = emptyList(),
            youtubeMetadata = YouTubeMetadata(
                title = "Desi Katha",
                description = "",
                tags = listOf("Desi Katha"),
                thumbnailHookText = "DESI KATHA",
                thumbnailSubtext = "NEW EPISODE"
            )
        )
    }
}

package com.example.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudQueue
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.VpnKey
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.model.UploadQueueStatus
import com.example.ui.theme.MarigoldPrimary
import com.example.ui.theme.PeacockTeal
import com.example.ui.theme.StudioObsidian
import com.example.ui.theme.StudioOutline
import com.example.ui.theme.StudioSurface
import com.example.ui.theme.StudioSurfaceElevated
import com.example.ui.theme.StudioSurfaceVariant
import com.example.ui.theme.SuccessGreen
import com.example.ui.theme.TerracottaSecondary
import com.example.ui.theme.YouTubeRed
import com.example.viewmodel.StudioUiState

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun YouTubeDashboardPanel(
    state: StudioUiState,
    onGenerateSeo: () -> Unit,
    onRegenerateThumbnail: () -> Unit,
    onSaveShareThumbnail: () -> Unit,
    onUpdateEpisodeMainTitle: (String) -> Unit,
    onUpdateTitleSuffix: (String) -> Unit,
    onUpdateDescriptionTemplate: (String) -> Unit,
    onUpdateBaseTags: (String) -> Unit,
    onResetYouTubeTemplate: () -> Unit,
    onCopyToClipboard: (label: String, text: String) -> Unit,
    onUpdateThumbnailHook: (String) -> Unit,
    onUpdateThumbnailSubtext: (String) -> Unit,
    onUpdateMakeWebhookUrl: (String) -> Unit,
    onLockMakeWebhook: () -> Unit,
    onEditMakeWebhook: () -> Unit,
    onUpdateCloudinaryCloudName: (String) -> Unit,
    onUpdateCloudinaryUploadPreset: (String) -> Unit,
    onLockCloudinary: () -> Unit,
    onEditCloudinary: () -> Unit,
    onUpdateMakeVideoFileUrl: (String) -> Unit,
    onUpdateClientId: (String) -> Unit,
    onUpdateAccessToken: (String) -> Unit,
    onSignInWithGoogle: () -> Unit,
    onDisconnectYouTube: () -> Unit,
    onPickVideoForUpload: () -> Unit,
    onOpenYouTubeUrl: (String) -> Unit,
    onSelectPrivacy: (String) -> Unit,
    onUpdateScheduleIso: (String) -> Unit,
    onQueueUpload: () -> Unit,
    onCancelUpload: () -> Unit,
    onRetryYouTubeUpload: () -> Unit,
    onDownloadLastRenderedVideo: () -> Unit,
    onToggleBrandedOutro: () -> Unit,
    onWatchShortPreview: (com.example.engine.ViralSignatureFxEngine.AutoGeneratedShortClip) -> Unit = {},
    onSaveShortThumbnail: (com.example.engine.ViralSignatureFxEngine.AutoGeneratedShortClip) -> Unit = {},
    onUploadShortWithThumbnail: (com.example.engine.ViralSignatureFxEngine.AutoGeneratedShortClip) -> Unit = {},
    onSelectDailyPublishMode: (com.example.youtube.DailyPublishMode) -> Unit = {},
    onRenderAndSchedule7PmUpload: () -> Unit = {},
    onSelectShortPublishSlot: (clipIndex: Int, slot: com.example.youtube.ShortPublishSlot) -> Unit = { _, _ -> },
    onPublishAllInOne: () -> Unit = {},
    onCancelAllInOneQueue: () -> Unit = {},
    onToggleInstagramReels: (Boolean) -> Unit = {},
    onRegenerateViralSeoTags: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val meta = state.episode.youtubeMetadata
    val template = state.youtubeTemplate
    val finalTitle = state.resolvedYouTubeFinalTitle
    val populatedDescription = state.resolvedYouTubeDescription
    val finalTags = state.resolvedYouTubeTags
    val finalTagsCsv = state.resolvedYouTubeTagsCsv
    val tagCharCount = state.resolvedYouTubeTagCharCount
    val titleCharCount = finalTitle.length
    val isTitleOverLimit = titleCharCount > 100

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = StudioSurface),
        border = BorderStroke(1.dp, StudioOutline)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Deshi Katha YouTube Studio", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = "Reusable Upload Template, Thumbnail & Direct YT API v3",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.width(8.dp))
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = YouTubeRed.copy(alpha = 0.18f)
                ) {
                    Text(
                        text = "YT API v3",
                        style = MaterialTheme.typography.labelSmall,
                        color = YouTubeRed,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            // Live Daily 3 PM – 9 PM IST Window Banner + 1-Tap Schedule 7 PM Upload
            DailyStudioWindowBanner(
                state = state,
                onRenderAndSchedule7PmUpload = onRenderAndSchedule7PmUpload
            )

            // =========================================================================
            // 1. UNIVERSAL REUSABLE "DESHI KATHA" UPLOAD TEMPLATE (Auto-Saved Locally)
            // =========================================================================
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = StudioSurfaceVariant,
                border = BorderStroke(1.dp, MarigoldPrimary.copy(alpha = 0.45f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Universal Deshi Katha Template",
                                style = MaterialTheme.typography.titleSmall,
                                color = MarigoldPrimary,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Type Episode Name only — Suffix, Description & Tags auto-fill & stay saved",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        TextButton(
                            onClick = onResetYouTubeTemplate,
                            modifier = Modifier.testTag("reset_youtube_template_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.RestartAlt,
                                contentDescription = "Reset template defaults",
                                tint = MarigoldPrimary,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(3.dp))
                            Text(
                                text = "Reset",
                                style = MaterialTheme.typography.labelSmall,
                                color = MarigoldPrimary,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }

                    // --- Split Title Builder: Main Title + Reusable Suffix ---
                    OutlinedTextField(
                        value = state.youtubeEpisodeMainTitle,
                        onValueChange = onUpdateEpisodeMainTitle,
                        label = { Text("Episode Main Title (Auto-filled from episode_title)") },
                        placeholder = { Text("फुलेरा की डिजिटल शादी और ड्रोन वाला पंगा") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("youtube_episode_main_title_input"),
                        shape = RoundedCornerShape(10.dp),
                        colors = studioTextFieldColors()
                    )

                    OutlinedTextField(
                        value = template.titleSuffix,
                        onValueChange = onUpdateTitleSuffix,
                        label = { Text("Reusable Title Suffix (Saved)") },
                        placeholder = { Text(" | Deshi Katha | Hindi 2D Comedy Cartoon 😂") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("youtube_title_suffix_input"),
                        shape = RoundedCornerShape(10.dp),
                        colors = studioTextFieldColors()
                    )

                    // Live Final YouTube Title Preview + 100-Char Counter + Copy Title
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = StudioObsidian,
                        border = BorderStroke(
                            1.dp,
                            if (isTitleOverLimit) TerracottaSecondary else SuccessGreen.copy(alpha = 0.55f)
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "FINAL YOUTUBE TITLE PREVIEW",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MarigoldPrimary
                                )
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = if (isTitleOverLimit) {
                                        TerracottaSecondary.copy(alpha = 0.22f)
                                    } else {
                                        SuccessGreen.copy(alpha = 0.18f)
                                    }
                                ) {
                                    Text(
                                        text = "$titleCharCount / 100 chars",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = if (isTitleOverLimit) TerracottaSecondary else SuccessGreen,
                                        maxLines = 1,
                                        softWrap = false,
                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                    )
                                }
                            }
                            Text(
                                text = finalTitle.ifBlank { "Enter an Episode Main Title above..." },
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = if (finalTitle.isBlank()) {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                },
                                modifier = Modifier.testTag("youtube_final_title_preview")
                            )
                            if (isTitleOverLimit) {
                                Text(
                                    text = "YouTube trims titles above 100 characters — shorten main title slightly.",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TerracottaSecondary
                                )
                            }
                            OutlinedButton(
                                onClick = { onCopyToClipboard("Final YouTube Title", finalTitle) },
                                enabled = finalTitle.isNotBlank(),
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("copy_youtube_title_button")
                            ) {
                                Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Copy Title", fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
                            }
                        }
                    }

                    HorizontalDivider(color = StudioOutline)

                    // --- Universal Video Description Template (Editable & Saved) ---
                    OutlinedTextField(
                        value = template.descriptionTemplate,
                        onValueChange = onUpdateDescriptionTemplate,
                        label = { Text("Universal Description Template (Saved • uses {{EPISODE_TITLE}})") },
                        minLines = 5,
                        maxLines = 8,
                        textStyle = MaterialTheme.typography.bodySmall,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("youtube_description_template_input"),
                        shape = RoundedCornerShape(10.dp),
                        colors = studioTextFieldColors()
                    )

                    // Live Populated Description Preview + Copy Description
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = StudioObsidian,
                        border = BorderStroke(1.dp, StudioOutline),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "LIVE POPULATED DESCRIPTION ({{EPISODE_TITLE}} INJECTED)",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = PeacockTeal
                            )
                            Text(
                                text = populatedDescription,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 6,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.testTag("youtube_populated_description_preview")
                            )
                            OutlinedButton(
                                onClick = { onCopyToClipboard("YouTube Description", populatedDescription) },
                                enabled = populatedDescription.isNotBlank(),
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("copy_youtube_description_button")
                            ) {
                                Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Copy Description", fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
                            }
                        }
                    }

                    HorizontalDivider(color = StudioOutline)

                    // --- Location, Language & Category Badge + Viral SEO Tags ---
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = StudioObsidian,
                        border = BorderStroke(1.dp, PeacockTeal.copy(alpha = 0.55f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("youtube_location_india_badge")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 7.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Location: ${state.youtubeLocationName} (${state.youtubeCountryCode}) • Lang: Hindi (hi)",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = PeacockTeal,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Spacer(Modifier.width(6.dp))
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = SuccessGreen.copy(alpha = 0.16f)
                            ) {
                                Text(
                                    text = "Comedy (23)",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = SuccessGreen,
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "VIRAL SEO TAGS (AUTO-PANCHAYAT + EPISODE)",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = MarigoldPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${finalTags.size} tags • $tagCharCount / 500 YouTube chars",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (tagCharCount <= 500) SuccessGreen else TerracottaSecondary,
                                modifier = Modifier.testTag("youtube_tag_char_counter")
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        OutlinedButton(
                            onClick = onRegenerateViralSeoTags,
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("auto_generate_viral_seo_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.AutoAwesome,
                                contentDescription = "Auto-Generate Viral SEO Tags",
                                tint = MarigoldPrimary,
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = "Auto SEO",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = MarigoldPrimary,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }

                    OutlinedTextField(
                        value = template.baseTagsText,
                        onValueChange = onUpdateBaseTags,
                        label = { Text("Editable SEO Tags (Panchayat + Episode Keywords auto-merged)") },
                        minLines = 2,
                        maxLines = 4,
                        textStyle = MaterialTheme.typography.bodySmall,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("youtube_base_tags_input"),
                        shape = RoundedCornerShape(10.dp),
                        colors = studioTextFieldColors()
                    )

                    // Live Tags Chips (Episode Main Title highlighted first!)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        val cleanMain = state.youtubeEpisodeMainTitle.trim()
                        finalTags.forEachIndexed { idx, tag ->
                            val isEpisodeLeadTag = idx == 0 && cleanMain.isNotEmpty() && tag.equals(cleanMain, ignoreCase = true)
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = if (isEpisodeLeadTag) MarigoldPrimary.copy(alpha = 0.22f) else StudioSurfaceElevated,
                                border = if (isEpisodeLeadTag) BorderStroke(1.dp, MarigoldPrimary) else null
                            ) {
                                Text(
                                    text = if (isEpisodeLeadTag) "#1 $tag" else "#$tag",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = if (isEpisodeLeadTag) FontWeight.Bold else FontWeight.Normal,
                                    color = if (isEpisodeLeadTag) MarigoldPrimary else PeacockTeal,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }

                    OutlinedButton(
                        onClick = { onCopyToClipboard("YouTube Tags (${finalTags.size})", finalTagsCsv) },
                        enabled = finalTagsCsv.isNotBlank(),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("copy_youtube_tags_button")
                    ) {
                        Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = "Copy Tags (${finalTags.size} • $tagCharCount/500)",
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }

            // =========================================================================
            // 2. PEAK-DRAMA SCENE-CAPTURED 16:9 HIGH-CTR THUMBNAIL (<1.8 MB JPEG)
            // =========================================================================
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
                    .clip(RoundedCornerShape(12.dp))
                    .background(StudioObsidian)
            ) {
                val bmp = state.thumbnailBitmap
                if (bmp != null) {
                    Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = "Peak-Drama Scene-Captured YouTube Thumbnail",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = MarigoldPrimary)
                    }
                }
            }

            Surface(
                shape = RoundedCornerShape(8.dp),
                color = StudioObsidian,
                border = BorderStroke(1.dp, StudioOutline),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("thumbnail_capture_metadata_bar")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = state.thumbnailPeakSummary ?: "Peak Drama Scene Capture",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MarigoldPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(8.dp))
                    val sizeKb = ((state.thumbnailFileSizeBytes ?: 0L) / 1024L).coerceAtLeast(0L)
                    val sizeLabel = if (sizeKb > 0L) "1280×720 JPEG • ${sizeKb} KB" else "1280×720 JPEG (<1.8 MB)"
                    Text(
                        text = sizeLabel,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = SuccessGreen,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onRegenerateThumbnail,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("redraw_thumbnail_button")
                ) {
                    Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Redraw", maxLines = 1, softWrap = false)
                }
                OutlinedButton(
                    onClick = onSaveShareThumbnail,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("save_thumbnail_button")
                ) {
                    Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Save JPEG", maxLines = 1, softWrap = false)
                }
            }

            OutlinedTextField(
                value = state.thumbnailTitle,
                onValueChange = onUpdateThumbnailHook,
                label = { Text("Thumbnail Title (blank = Episode Title)") },
                placeholder = { Text(state.youtubeEpisodeMainTitle.ifBlank { state.episode.title }) },
                singleLine = false,
                minLines = 1,
                maxLines = 3,
                supportingText = {
                    Text(
                        text = if (state.thumbnailTitle.isBlank()) {
                            "Using Episode Title: ${state.resolvedThumbnailTitle}"
                        } else {
                            "Live on thumbnail (${state.thumbnailTitle.length} chars • Auto-wrap & fit)"
                        },
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("thumbnail_title_input"),
                shape = RoundedCornerShape(10.dp),
                colors = studioTextFieldColors()
            )

            OutlinedTextField(
                value = meta.thumbnailSubtext,
                onValueChange = onUpdateThumbnailSubtext,
                label = { Text("Thumbnail Subtitle (Optional)") },
                placeholder = { Text("NEW EPISODE") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("thumbnail_subtitle_input"),
                shape = RoundedCornerShape(10.dp),
                colors = studioTextFieldColors()
            )

            // Auto-Shorts Studio (2–3 Production Shorts + 1080x1920 Thumbnails + 9:16 Preview & Upload)
            if (state.autoGeneratedShorts.isNotEmpty() || state.isGeneratingAutoShorts) {
                AutoShortsStudioCard(
                    state = state,
                    onWatchShortPreview = onWatchShortPreview,
                    onSaveShortThumbnail = onSaveShortThumbnail,
                    onUploadShortWithThumbnail = onUploadShortWithThumbnail,
                    onCancelUpload = onCancelUpload,
                    onOpenYouTubeUrl = onOpenYouTubeUrl,
                    onSelectShortPublishSlot = onSelectShortPublishSlot,
                    onToggleInstagramReels = onToggleInstagramReels
                )
            }

            Button(
                onClick = onGenerateSeo,
                enabled = !state.isGeneratingSeo,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MarigoldPrimary,
                    contentColor = Color(0xFF1A1200)
                ),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("generate_youtube_seo_button")
            ) {
                if (state.isGeneratingSeo) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = Color(0xFF1A1200))
                    Spacer(Modifier.width(8.dp))
                    Text("Generating Hinglish Hook...", maxLines = 1, overflow = TextOverflow.Ellipsis)
                } else {
                    Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "AI Suggest Episode Title & Hook",
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            if (state.seoError != null) {
                Text(state.seoError, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }

            // =========================================================================
            // 3. MAKE.COM AUTOMATION WEBHOOK & 1-CLICK UPLOAD TO YOUTUBE
            // =========================================================================
            var showOAuthFallback by remember { mutableStateOf(false) }

            Surface(
                shape = RoundedCornerShape(12.dp),
                color = StudioSurfaceVariant,
                border = BorderStroke(
                    1.dp,
                    if (state.isMakeWebhookConnected) SuccessGreen.copy(alpha = 0.65f) else StudioOutline
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Bolt,
                                contentDescription = null,
                                tint = if (state.isMakeWebhookConnected) SuccessGreen else MarigoldPrimary,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "Make.com YouTube Automation",
                                style = MaterialTheme.typography.titleSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(Modifier.width(6.dp))
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = if (state.isMakeWebhookConnected) SuccessGreen.copy(alpha = 0.22f) else StudioObsidian,
                            border = if (state.isMakeWebhookConnected) BorderStroke(1.dp, SuccessGreen.copy(alpha = 0.65f)) else null,
                            modifier = Modifier.testTag("make_automation_status_badge")
                        ) {
                            Text(
                                text = when {
                                    state.isMakeWebhookConnected && state.isCloudinaryConfigured -> "Auto-Publish Ready"
                                    state.isMakeWebhookConnected -> "Webhook Connected"
                                    else -> "Setup Required"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = if (state.isMakeWebhookConnected) SuccessGreen else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                    }

                    val bothAutomationLocked = state.isMakeWebhookLocked &&
                        state.isMakeWebhookConnected &&
                        state.isCloudinaryLocked &&
                        state.isCloudinaryConfigured

                    val hostLabel = remember(state.makeWebhookUrl) {
                        runCatching { android.net.Uri.parse(state.makeWebhookUrl).host }.getOrNull()
                            ?.takeIf { it.isNotBlank() }
                            ?: "hook.make.com"
                    }

                    // 3A. 1-Time Permanent Automation Setup Card (Collapsed Green Locked Badge once saved)
                    if (bothAutomationLocked) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = SuccessGreen.copy(alpha = 0.14f),
                            border = BorderStroke(1.2.dp, SuccessGreen),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("make_webhook_locked_card")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 12.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Text(
                                        text = "✅ Deshi Katha Auto-Publish Connected",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = SuccessGreen,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "Make: $hostLabel • Cloud: ${state.cloudinaryCloudName} (${state.cloudinaryUploadPreset})",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                TextButton(
                                    onClick = onEditMakeWebhook,
                                    modifier = Modifier.testTag("edit_make_webhook_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Edit,
                                        contentDescription = "Edit Automation Connections",
                                        tint = MarigoldPrimary,
                                        modifier = Modifier.size(15.dp)
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    Text(
                                        text = "Edit",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = MarigoldPrimary,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            }
                        }
                    } else {
                        if (state.isMakeWebhookLocked && state.isMakeWebhookConnected) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = SuccessGreen.copy(alpha = 0.14f),
                                border = BorderStroke(1.2.dp, SuccessGreen),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("make_webhook_locked_card")
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(start = 12.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "✅ Make.com Connected (Permanent)",
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = SuccessGreen,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "$hostLabel/•••••••• (Saved permanently)",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    TextButton(
                                        onClick = onEditMakeWebhook,
                                        modifier = Modifier.testTag("edit_make_webhook_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Edit,
                                            contentDescription = "Edit Make.com Webhook URL",
                                            tint = MarigoldPrimary,
                                            modifier = Modifier.size(15.dp)
                                        )
                                        Spacer(Modifier.width(4.dp))
                                        Text(
                                            text = "Edit",
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = MarigoldPrimary,
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    }
                                }
                            }
                        } else {
                            OutlinedTextField(
                                value = state.makeWebhookUrl,
                                onValueChange = onUpdateMakeWebhookUrl,
                                label = { Text("Make.com Webhook URL") },
                                placeholder = { Text("https://hook.eu1.make.com/...") },
                                leadingIcon = { Icon(Icons.Default.Link, contentDescription = null, tint = PeacockTeal, modifier = Modifier.size(17.dp)) },
                                singleLine = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("make_webhook_url_input"),
                                shape = RoundedCornerShape(10.dp),
                                colors = studioTextFieldColors()
                            )
                        }

                        // 3B. 1-Time Auto Cloud Host (Cloudinary Unsigned)
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = StudioObsidian,
                            border = BorderStroke(
                                1.dp,
                                if (state.isCloudinaryConfigured) PeacockTeal.copy(alpha = 0.65f) else StudioOutline
                            ),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.CloudQueue,
                                        contentDescription = null,
                                        tint = if (state.isCloudinaryConfigured) PeacockTeal else MarigoldPrimary,
                                        modifier = Modifier.size(17.dp)
                                    )
                                    Column {
                                        Text(
                                            text = "Auto Cloud Host (Cloudinary Unsigned)",
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = if (state.isCloudinaryConfigured) PeacockTeal else MaterialTheme.colorScheme.onSurface
                                        )
                                        Text(
                                            text = "1-time free setup — uploads 1080p Auto (~80MB) & skips Google Drive links",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }

                                if (state.isCloudinaryLocked && state.isCloudinaryConfigured) {
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = SuccessGreen.copy(alpha = 0.14f),
                                        border = BorderStroke(1.dp, SuccessGreen),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("cloudinary_locked_card")
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(start = 10.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = "✅ Cloudinary Connected (Permanent)",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontWeight = FontWeight.Bold,
                                                    color = SuccessGreen
                                                )
                                                Text(
                                                    text = "Cloud: ${state.cloudinaryCloudName} • Preset: ${state.cloudinaryUploadPreset}",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                            TextButton(
                                                onClick = onEditCloudinary,
                                                modifier = Modifier.testTag("edit_cloudinary_button")
                                            ) {
                                                Icon(Icons.Default.Edit, contentDescription = "Edit Cloudinary", tint = MarigoldPrimary, modifier = Modifier.size(14.dp))
                                                Spacer(Modifier.width(3.dp))
                                                Text("Edit", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = MarigoldPrimary)
                                            }
                                        }
                                    }
                                } else {
                                    OutlinedTextField(
                                        value = state.cloudinaryCloudName,
                                        onValueChange = onUpdateCloudinaryCloudName,
                                        label = { Text("Cloudinary Cloud Name") },
                                        placeholder = { Text("e.g. dxy123abc") },
                                        singleLine = true,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("cloudinary_cloud_name_input"),
                                        shape = RoundedCornerShape(10.dp),
                                        colors = studioTextFieldColors()
                                    )
                                    OutlinedTextField(
                                        value = state.cloudinaryUploadPreset,
                                        onValueChange = onUpdateCloudinaryUploadPreset,
                                        label = { Text("Cloudinary Unsigned Upload Preset") },
                                        placeholder = { Text("e.g. deshi_katha_unsigned") },
                                        singleLine = true,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("cloudinary_upload_preset_input"),
                                        shape = RoundedCornerShape(10.dp),
                                        colors = studioTextFieldColors()
                                    )
                                    if (state.isMakeWebhookLocked && state.isMakeWebhookConnected) {
                                        OutlinedButton(
                                            onClick = onLockCloudinary,
                                            enabled = state.isCloudinaryConfigured,
                                            shape = RoundedCornerShape(10.dp),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(48.dp)
                                                .testTag("save_lock_cloudinary_button")
                                        ) {
                                            Icon(Icons.Default.Lock, contentDescription = null, modifier = Modifier.size(15.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text(
                                                text = "Save Cloudinary Auto-Host",
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1,
                                                softWrap = false
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        if (!state.isMakeWebhookLocked || !state.isMakeWebhookConnected) {
                            Button(
                                onClick = onLockMakeWebhook,
                                enabled = state.isMakeWebhookConnected,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = SuccessGreen,
                                    contentColor = Color(0xFF041C0C)
                                ),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("save_lock_make_webhook_button")
                            ) {
                                Icon(Icons.Default.Lock, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = if (state.isCloudinaryConfigured) {
                                        "Save & Lock Auto-Publish Setup"
                                    } else {
                                        "Save & Lock Permanent Connection"
                                    },
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    // 3C. Manual Video File URL Fallback (when Cloudinary isn't configured or for custom link)
                    OutlinedTextField(
                        value = state.makeVideoFileUrl,
                        onValueChange = onUpdateMakeVideoFileUrl,
                        label = {
                            Text(
                                if (state.isCloudinaryConfigured) {
                                    "Video File URL (Optional Fallback)"
                                } else {
                                    "Video File URL (Google Drive / Direct Link)"
                                }
                            )
                        },
                        placeholder = { Text("https://drive.google.com/file/d/.../view?usp=sharing") },
                        leadingIcon = { Icon(Icons.Default.FolderOpen, contentDescription = null, tint = MarigoldPrimary, modifier = Modifier.size(17.dp)) },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("make_video_file_url_input"),
                        shape = RoundedCornerShape(10.dp),
                        colors = studioTextFieldColors()
                    )

                    if (com.example.youtube.MakeWebhookClient.isGoogleDriveShareLink(state.makeVideoFileUrl)) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = PeacockTeal.copy(alpha = 0.14f),
                            border = BorderStroke(1.dp, PeacockTeal.copy(alpha = 0.6f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("converted_drive_url_preview")
                        ) {
                            Text(
                                text = "Direct Download URL: ${state.convertedMakeVideoUrl}",
                                style = MaterialTheme.typography.labelSmall,
                                color = PeacockTeal,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                            )
                        }
                    }

                    // Daily 7:00 PM IST YouTube Publish Scheduler (Today / Tomorrow 7 PM vs Immediate Public)
                    DailyPublishModeSelectorCard(
                        state = state,
                        onSelectPublishMode = onSelectDailyPublishMode
                    )

                    // Privacy selector chips
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf("private", "unlisted", "public").forEach { privacy ->
                            FilterChip(
                                selected = state.selectedPrivacy == privacy,
                                onClick = { onSelectPrivacy(privacy) },
                                label = {
                                    Text(
                                        text = privacy.replaceFirstChar { it.uppercase() },
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = MarigoldPrimary,
                                    selectedLabelColor = Color(0xFF1A1200)
                                )
                            )
                        }
                    }

                    // Optional Schedule Date/Time sent cleanly in Step 3 JSON payload
                    OutlinedTextField(
                        value = state.scheduleDateTimeIso,
                        onValueChange = onUpdateScheduleIso,
                        label = { Text("Schedule Publish Time (ISO-8601, optional)") },
                        placeholder = { Text("2026-12-15T14:30:00Z") },
                        leadingIcon = { Icon(Icons.Default.Schedule, contentDescription = null, modifier = Modifier.size(16.dp)) },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("youtube_schedule_iso_input"),
                        shape = RoundedCornerShape(10.dp),
                        colors = studioTextFieldColors()
                    )

                    // Live JSON Payload summary before POST
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = StudioObsidian,
                        border = BorderStroke(1.dp, StudioOutline),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = "JSON Webhook Payload (application/json):",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = MarigoldPrimary
                            )
                            val payloadSourceLabel = when {
                                !state.lastCloudinarySecureUrl.isNullOrBlank() ->
                                    state.lastCloudinarySecureUrl
                                state.isCloudinaryConfigured ->
                                    "Cloudinary raw secure_url (.mp4 -> Make.com)"
                                state.convertedMakeVideoUrl.isNotBlank() ->
                                    state.convertedMakeVideoUrl
                                else ->
                                    "(configure Cloudinary or paste Google Drive / direct link)"
                            }
                            Text(
                                text = "videoUrl: $payloadSourceLabel",
                                style = MaterialTheme.typography.labelSmall,
                                color = PeacockTeal,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            val scheduleLabel = state.scheduleDateTimeIso.trim().ifBlank { "immediate" }
                            val effectivePayloadPrivacy = if (scheduleLabel != "immediate") "private" else state.selectedPrivacy
                            val publishAtPart = if (scheduleLabel != "immediate") " • publishAt: $scheduleLabel" else ""
                            Text(
                                text = "title: ${finalTitle.take(100)} • tags: ${finalTags.size} ($tagCharCount/500 ch) • privacyStatus: $effectivePayloadPrivacy$publishAtPart",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "country: ${state.youtubeCountryCode} • location: ${state.youtubeLocationName} • lang: hi • categoryId: 23",
                                style = MaterialTheme.typography.labelSmall,
                                color = PeacockTeal,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "Main 16:9: is_short=false, also_instagram=false • Shorts 9:16: is_short=true, also_instagram=${state.alsoPostShortsToInstagramReels}",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (state.alsoPostShortsToInstagramReels) PeacockTeal else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    // Auto Branded Outro toggle right before Publish
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = StudioObsidian,
                        border = BorderStroke(
                            1.dp,
                            if (state.introConfig.includeBrandedOutro) MarigoldPrimary.copy(alpha = 0.65f) else StudioOutline
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Auto Branded Outro (5.5s)",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = if (state.introConfig.includeBrandedOutro) MarigoldPrimary else MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "Subscribe to DESHI KATHA end-screen + starting music",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Switch(
                                checked = state.introConfig.includeBrandedOutro,
                                onCheckedChange = { onToggleBrandedOutro() },
                                enabled = !state.isDirectUploadingToYouTube,
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = Color(0xFF1A1200),
                                    checkedTrackColor = MarigoldPrimary
                                ),
                                modifier = Modifier.testTag("yt_toggle_branded_outro")
                            )
                        }
                    }

                    // Unified 1-Button All-in-One Sequential Publish Queue (Main 16:9 + 3 Shorts)
                    AllInOnePublishSection(
                        state = state,
                        onPublishAllInOne = onPublishAllInOne,
                        onCancelAllInOneQueue = onCancelAllInOneQueue,
                        onOpenYouTubeUrl = onOpenYouTubeUrl,
                        onToggleInstagramReels = onToggleInstagramReels
                    )

                    Button(
                        onClick = onQueueUpload,
                        enabled = !state.isDirectUploadingToYouTube,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = YouTubeRed,
                            contentColor = Color.White
                        ),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("queue_youtube_upload_button")
                    ) {
                        Icon(Icons.Default.CloudUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = when {
                                state.isDirectUploadingToYouTube && state.uploadPipelineStep in 1..3 ->
                                    "Step ${state.uploadPipelineStep}/3 • Auto-Publishing..."
                                state.isDirectUploadingToYouTube ->
                                    "Sending to YouTube Automation..."
                                state.dailyPublishMode == com.example.youtube.DailyPublishMode.SCHEDULE_7PM_IST &&
                                    state.scheduleDateTimeIso.isNotBlank() ->
                                    if (state.dailyScheduleSnapshot.isPastTodayCutoff) {
                                        "⏰ Render & Schedule Tomorrow 7 PM IST"
                                    } else {
                                        "⏰ Render & Schedule 7:00 PM IST Upload"
                                    }
                                state.scheduleDateTimeIso.isNotBlank() ->
                                    "⏰ Render & Schedule Upload"
                                else ->
                                    "🚀 Render & Auto-Upload to YouTube"
                            },
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    if (state.isDirectUploadingToYouTube) {
                        OutlinedButton(
                            onClick = onCancelUpload,
                            border = BorderStroke(1.2.dp, YouTubeRed),
                            colors = ButtonDefaults.outlinedButtonColors(
                                contentColor = YouTubeRed
                            ),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("cancel_youtube_upload_button")
                        ) {
                            Icon(Icons.Default.Close, contentDescription = "Cancel Upload", modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = "Cancel Upload",
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }

                    // 3-Step Live Progress & Returned YouTube URL / Queue Confirmation Banner
                    if (state.isDirectUploadingToYouTube || state.uploadPipelineStep > 0 || !state.directYouTubeUploadStatus.isNullOrBlank()) {
                        val isSuccess = state.uploadPipelineStep == 4 ||
                            state.directYouTubeUploadStatus?.startsWith("🎉") == true ||
                            state.directYouTubeUploadStatus?.startsWith("✅") == true
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = if (isSuccess) SuccessGreen.copy(alpha = 0.16f) else StudioObsidian,
                            border = BorderStroke(
                                1.dp,
                                if (isSuccess) SuccessGreen else if (state.isDirectUploadingToYouTube) PeacockTeal else StudioOutline
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("youtube_upload_status_banner")
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                if (state.uploadPipelineStep > 0) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        listOf(
                                            1 to "1. Render",
                                            2 to "2. Auto Cloud",
                                            3 to "3. YouTube"
                                        ).forEach { (stepNum, stepTitle) ->
                                            val isDone = state.uploadPipelineStep > stepNum
                                            val isActive = state.uploadPipelineStep == stepNum && state.isDirectUploadingToYouTube
                                            val pillColor = when {
                                                isDone -> SuccessGreen.copy(alpha = 0.22f)
                                                isActive -> MarigoldPrimary.copy(alpha = 0.22f)
                                                else -> StudioSurfaceElevated
                                            }
                                            val pillBorder = when {
                                                isDone -> SuccessGreen
                                                isActive -> MarigoldPrimary
                                                else -> StudioOutline
                                            }
                                            val pillTextColor = when {
                                                isDone -> SuccessGreen
                                                isActive -> MarigoldPrimary
                                                else -> MaterialTheme.colorScheme.onSurfaceVariant
                                            }
                                            Surface(
                                                shape = RoundedCornerShape(6.dp),
                                                color = pillColor,
                                                border = BorderStroke(1.dp, pillBorder),
                                                modifier = Modifier.weight(1f)
                                            ) {
                                                Text(
                                                    text = if (isDone) "✓ $stepTitle" else stepTitle,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontWeight = if (isDone || isActive) FontWeight.Bold else FontWeight.Medium,
                                                    color = pillTextColor,
                                                    maxLines = 1,
                                                    softWrap = false,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp)
                                                )
                                            }
                                        }
                                    }
                                }

                                if (state.isDirectUploadingToYouTube) {
                                    LinearProgressIndicator(
                                        progress = { state.directYouTubeUploadProgress },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(6.dp)
                                            .clip(RoundedCornerShape(4.dp)),
                                        color = YouTubeRed,
                                        trackColor = StudioSurfaceElevated
                                    )
                                }
                                Text(
                                    text = state.directYouTubeUploadStatus ?: "Sending to Deshi Katha YouTube Automation...",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = if (isSuccess) SuccessGreen else PeacockTeal
                                )
                            }
                        }
                    }

                    val lastRenderedFile = state.exportState.lastExported?.file?.takeIf { it.exists() && it.length() > 0L }
                        ?: state.pickedUploadVideoFile?.takeIf { it.exists() && it.length() > 0L }
                    val savedCloudUrl = state.lastCloudinarySecureUrl?.takeIf { it.isNotBlank() }
                    if (lastRenderedFile != null || savedCloudUrl != null) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = StudioObsidian,
                            border = BorderStroke(1.dp, PeacockTeal.copy(alpha = 0.6f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("last_rendered_video_card")
                        ) {
                            Column(
                                modifier = Modifier.padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = "Last Rendered Video & Cloud Backup",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = PeacockTeal
                                )
                                if (lastRenderedFile != null) {
                                    val sizeMb = lastRenderedFile.length() / (1024f * 1024f)
                                    Text(
                                        text = "Ready File: ${lastRenderedFile.name} (${String.format("%.1f", sizeMb)} MB)",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = SuccessGreen,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                if (savedCloudUrl != null) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(
                                            text = "Cloudinary: $savedCloudUrl",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier
                                                .weight(1f)
                                                .testTag("saved_cloudinary_url_text")
                                        )
                                        TextButton(
                                            onClick = { onCopyToClipboard("Cloudinary URL", savedCloudUrl) },
                                            modifier = Modifier.testTag("copy_cloudinary_url_button")
                                        ) {
                                            Icon(Icons.Default.ContentCopy, contentDescription = "Copy Cloudinary URL", modifier = Modifier.size(15.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("Copy", maxLines = 1, softWrap = false)
                                        }
                                    }
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    val canRetry = !state.isDirectUploadingToYouTube &&
                                        state.isMakeWebhookConnected &&
                                        (savedCloudUrl != null || (state.isCloudinaryConfigured && lastRenderedFile != null) || state.isMakeVideoUrlValid)
                                    Button(
                                        onClick = onRetryYouTubeUpload,
                                        enabled = canRetry,
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = MarigoldPrimary,
                                            contentColor = Color(0xFF1A1200)
                                        ),
                                        shape = RoundedCornerShape(8.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(48.dp)
                                            .testTag("retry_youtube_upload_button")
                                    ) {
                                        Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(5.dp))
                                        Text(
                                            text = "Retry YouTube Upload",
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            softWrap = false,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    OutlinedButton(
                                        onClick = onDownloadLastRenderedVideo,
                                        enabled = lastRenderedFile != null && !state.isDirectUploadingToYouTube,
                                        shape = RoundedCornerShape(8.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(48.dp)
                                            .testTag("download_last_video_button")
                                    ) {
                                        Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(5.dp))
                                        Text(
                                            text = "Download Video",
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            softWrap = false,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    }

                    val returnedYtUrl = state.lastUploadedYouTubeUrl
                    if (!returnedYtUrl.isNullOrBlank()) {
                        Surface(
                            onClick = { onOpenYouTubeUrl(returnedYtUrl) },
                            shape = RoundedCornerShape(10.dp),
                            color = SuccessGreen.copy(alpha = 0.16f),
                            border = BorderStroke(1.5.dp, SuccessGreen),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("returned_youtube_url_card")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "🎉 Published to Deshi Katha YouTube — Tap to Open",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = SuccessGreen
                                    )
                                    Text(
                                        text = returnedYtUrl,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.testTag("returned_youtube_url_text")
                                    )
                                }
                                Spacer(Modifier.width(8.dp))
                                Icon(
                                    imageVector = Icons.Default.OpenInNew,
                                    contentDescription = "Open YouTube video",
                                    tint = SuccessGreen,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                        OutlinedButton(
                            onClick = { onCopyToClipboard("YouTube URL", returnedYtUrl) },
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("copy_returned_youtube_url_button")
                        ) {
                            Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Copy YouTube URL", fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
                        }
                    }

                    // Collapsible Optional Direct OAuth 2.0 Fallback
                    HorizontalDivider(color = StudioOutline)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(Icons.Default.VpnKey, contentDescription = null, tint = MarigoldPrimary, modifier = Modifier.size(15.dp))
                            Text("Optional: Direct YouTube OAuth 2.0", style = MaterialTheme.typography.labelLarge)
                        }
                        TextButton(onClick = { showOAuthFallback = !showOAuthFallback }) {
                            Text(
                                text = if (showOAuthFallback) "Hide" else "Show",
                                style = MaterialTheme.typography.labelSmall,
                                color = MarigoldPrimary
                            )
                            Icon(
                                imageVector = if (showOAuthFallback) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                contentDescription = null,
                                tint = MarigoldPrimary,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }

                    if (showOAuthFallback) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            val readyLabel = state.pickedUploadVideoName
                                ?: state.exportState.lastExported?.let { "${it.file.name} (${it.width}x${it.height})" }
                                ?: "Auto-render ${state.selectedRenderQuality.shortBadge} MP4 on upload"
                            Text(
                                text = "Local Source: $readyLabel",
                                style = MaterialTheme.typography.labelSmall,
                                color = PeacockTeal,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedButton(
                                onClick = onPickVideoForUpload,
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("pick_youtube_dashboard_video_button")
                            ) {
                                Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Pick Video", maxLines = 1, softWrap = false)
                            }
                        }

                        OutlinedTextField(
                            value = state.oauthClientId,
                            onValueChange = onUpdateClientId,
                            label = { Text("Google OAuth 2.0 Client ID") },
                            placeholder = { Text("1234567890-xxxx.apps.googleusercontent.com") },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("youtube_oauth_client_id_input"),
                            shape = RoundedCornerShape(10.dp),
                            colors = studioTextFieldColors()
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = onSignInWithGoogle,
                                enabled = !state.youtubeAuthInProgress,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = PeacockTeal,
                                    contentColor = Color(0xFF00201D)
                                ),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("youtube_google_signin_button")
                            ) {
                                if (state.youtubeAuthInProgress) {
                                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = Color(0xFF00201D))
                                    Spacer(Modifier.width(8.dp))
                                    Text("Signing In...", maxLines = 1, softWrap = false)
                                } else {
                                    Icon(Icons.Default.AccountCircle, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Sign in with Google", fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                                }
                            }
                            if (state.isYouTubeConnected) {
                                OutlinedButton(
                                    onClick = onDisconnectYouTube,
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier
                                        .height(48.dp)
                                        .testTag("youtube_disconnect_button")
                                ) {
                                    Text("Sign Out", maxLines = 1, softWrap = false)
                                }
                            }
                        }

                        if (!state.youtubeAuthStatus.isNullOrBlank()) {
                            Text(
                                text = state.youtubeAuthStatus,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (state.isYouTubeConnected) SuccessGreen else MarigoldPrimary
                            )
                        }

                        OutlinedTextField(
                            value = state.oauthAccessToken,
                            onValueChange = onUpdateAccessToken,
                            label = { Text("Or Paste Bearer Token (youtube.upload scope)") },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("youtube_oauth_token_input"),
                            shape = RoundedCornerShape(10.dp),
                            colors = studioTextFieldColors()
                        )
                    }
                }
            }

            // Upload / Schedule Status Queue
            if (state.uploadQueue.isNotEmpty()) {
                Text("UPLOAD & SCHEDULE QUEUE", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                state.uploadQueue.forEach { job ->
                    val statusColor = when (job.status) {
                        UploadQueueStatus.QUEUED -> MarigoldPrimary
                        UploadQueueStatus.RENDERING -> PeacockTeal
                        UploadQueueStatus.UPLOADED, UploadQueueStatus.SCHEDULED -> SuccessGreen
                        UploadQueueStatus.FAILED -> TerracottaSecondary
                    }
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = StudioObsidian,
                        border = BorderStroke(1.dp, StudioOutline),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = job.episodeTitle,
                                    style = MaterialTheme.typography.titleSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Spacer(Modifier.width(8.dp))
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = statusColor.copy(alpha = 0.2f)
                                ) {
                                    Text(
                                        text = job.status.label.uppercase(),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = statusColor,
                                        maxLines = 1,
                                        softWrap = false,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                                    )
                                }
                            }
                            if (job.status == UploadQueueStatus.QUEUED || job.status == UploadQueueStatus.RENDERING) {
                                LinearProgressIndicator(
                                    progress = { job.progress },
                                    modifier = Modifier.fillMaxWidth(),
                                    color = statusColor
                                )
                            }
                            Text(
                                text = job.statusDetail,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            val videoId = job.youtubeVideoId
                            if (!videoId.isNullOrBlank()) {
                                val ytUrl = "https://youtu.be/$videoId"
                                Surface(
                                    onClick = { onOpenYouTubeUrl(ytUrl) },
                                    shape = RoundedCornerShape(8.dp),
                                    color = SuccessGreen.copy(alpha = 0.14f),
                                    border = BorderStroke(1.dp, SuccessGreen),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = ytUrl,
                                            style = MaterialTheme.typography.labelMedium,
                                            color = SuccessGreen,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Icon(
                                            imageVector = Icons.Default.OpenInNew,
                                            contentDescription = "Open YouTube URL",
                                            tint = SuccessGreen,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun studioTextFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = MarigoldPrimary,
    unfocusedBorderColor = StudioOutline,
    focusedContainerColor = StudioObsidian,
    unfocusedContainerColor = StudioObsidian
)

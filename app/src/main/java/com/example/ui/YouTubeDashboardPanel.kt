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
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FolderOpen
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
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
    onUpdateClientId: (String) -> Unit,
    onUpdateAccessToken: (String) -> Unit,
    onSignInWithGoogle: () -> Unit,
    onDisconnectYouTube: () -> Unit,
    onPickVideoForUpload: () -> Unit,
    onOpenYouTubeUrl: (String) -> Unit,
    onSelectPrivacy: (String) -> Unit,
    onUpdateScheduleIso: (String) -> Unit,
    onQueueUpload: () -> Unit,
    modifier: Modifier = Modifier
) {
    val meta = state.episode.youtubeMetadata
    val template = state.youtubeTemplate
    val finalTitle = state.resolvedYouTubeFinalTitle
    val populatedDescription = state.resolvedYouTubeDescription
    val finalTags = state.resolvedYouTubeTags
    val finalTagsCsv = state.resolvedYouTubeTagsCsv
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

                    // --- Universal YouTube Tags (Editable & Saved + Episode Title #1 Auto-Prepend) ---
                    OutlinedTextField(
                        value = template.baseTagsText,
                        onValueChange = onUpdateBaseTags,
                        label = { Text("Universal YouTube Tags (Saved • Episode Title auto-prepended #1)") },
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
                            text = "Copy Tags (${finalTags.size})",
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }

            // =========================================================================
            // 2. CANVAS-RENDERED 16:9 COMEDY THUMBNAIL & OPTIONAL AI HOOK GENERATOR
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
                        contentDescription = "Auto-generated YouTube Comedy Thumbnail",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = MarigoldPrimary)
                    }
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
                    Text("Save PNG", maxLines = 1, softWrap = false)
                }
            }

            OutlinedTextField(
                value = meta.thumbnailHookText,
                onValueChange = onUpdateThumbnailHook,
                label = { Text("Thumbnail Hook Banner Text") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(10.dp),
                colors = studioTextFieldColors()
            )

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
            // 3. YOUTUBE DATA API v3 OAUTH 2.0 & DIRECT 1-CLICK UPLOAD
            // =========================================================================
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = StudioSurfaceVariant,
                border = BorderStroke(1.dp, StudioOutline),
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
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(Icons.Default.VpnKey, contentDescription = null, tint = MarigoldPrimary, modifier = Modifier.size(16.dp))
                            Text("YouTube Data API v3 OAuth 2.0", style = MaterialTheme.typography.titleSmall)
                        }
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = if (state.isYouTubeConnected) SuccessGreen.copy(alpha = 0.2f) else StudioObsidian
                        ) {
                            Text(
                                text = if (state.isYouTubeConnected) "Connected" else "Not Signed In",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (state.isYouTubeConnected) SuccessGreen else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                            )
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

                    // Source Video File Selector (Latest 4K/1080p Render or Picked .mp4/.webm)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val readyLabel = state.pickedUploadVideoName
                            ?: state.exportState.lastExported?.let { "${it.file.name} (${it.width}x${it.height})" }
                            ?: "Auto-render ${state.selectedRenderQuality.shortBadge} MP4 on upload"
                        Text(
                            text = "Source: $readyLabel",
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

                    // Privacy & Optional Schedule ISO-8601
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

                    OutlinedTextField(
                        value = state.scheduleDateTimeIso,
                        onValueChange = onUpdateScheduleIso,
                        label = { Text("Schedule Publish Time (ISO-8601, optional)") },
                        placeholder = { Text("2026-12-15T14:30:00Z") },
                        leadingIcon = { Icon(Icons.Default.Schedule, null, modifier = Modifier.size(16.dp)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp),
                        colors = studioTextFieldColors()
                    )

                    // Live auto-attached metadata summary before upload
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = StudioObsidian,
                        border = BorderStroke(1.dp, StudioOutline),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)) {
                            Text(
                                text = "Auto-Attached Upload Metadata:",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = MarigoldPrimary
                            )
                            Text(
                                text = "${finalTitle.take(100)} • ${finalTags.size} tags • Template description",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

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
                                state.isDirectUploadingToYouTube -> "Uploading ${(state.directYouTubeUploadProgress * 100).toInt()}%..."
                                state.scheduleDateTimeIso.isNotBlank() -> "▶ Render & Schedule Upload"
                                else -> "▶ Upload to YouTube"
                            },
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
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

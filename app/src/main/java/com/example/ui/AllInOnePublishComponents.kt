package com.example.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.RocketLaunch
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.ui.theme.MarigoldPrimary
import com.example.ui.theme.PeacockTeal
import com.example.ui.theme.StudioObsidian
import com.example.ui.theme.StudioOutline
import com.example.ui.theme.StudioSurfaceElevated
import com.example.ui.theme.SuccessGreen
import com.example.ui.theme.TerracottaSecondary
import com.example.ui.theme.YouTubeRed
import com.example.viewmodel.StudioUiState
import com.example.youtube.AllInOneStepStatus
import com.example.youtube.DailyPublishMode
import com.example.youtube.DailyPublishScheduler

@Composable
fun InstagramReelsAutoPostSwitchCard(
    checked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String = "toggle_also_post_instagram_reels",
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = StudioObsidian,
        border = BorderStroke(
            width = 1.dp,
            color = if (checked) PeacockTeal.copy(alpha = 0.72f) else StudioOutline
        ),
        modifier = modifier
            .fillMaxWidth()
            .testTag("${testTag}_card")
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
                    text = "📸 Also Auto-Post Shorts to Instagram Reels",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = if (checked) PeacockTeal else MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = if (checked) {
                        "Shorts: YouTube + Instagram Reels (with Hindi hook + @deshikatha CTA) • Main 16:9: YouTube only"
                    } else {
                        "Off — Shorts publish to YouTube only (also_instagram: false)"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.width(8.dp))
            Switch(
                checked = checked,
                onCheckedChange = onCheckedChange,
                enabled = enabled,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = Color(0xFF00201D),
                    checkedTrackColor = PeacockTeal
                ),
                modifier = Modifier.testTag(testTag)
            )
        }
    }
}

@Composable
fun AllInOnePublishSection(
    state: StudioUiState,
    onPublishAllInOne: () -> Unit,
    onCancelAllInOneQueue: () -> Unit,
    onOpenYouTubeUrl: (String) -> Unit,
    onToggleInstagramReels: (Boolean) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val queue = state.allInOnePublishQueue
    val isBusy = state.isDirectUploadingToYouTube || state.exportState.isExporting || state.isExtractingAudio || queue.isRunning
    val snapshot = state.dailyScheduleSnapshot
    val previewPlan = DailyPublishScheduler.buildAllInOneSchedulePlan(
        snapshot = snapshot,
        activeMode = state.dailyPublishMode,
        shortOverrides = state.shortPublishSlots,
        shortCount = state.autoGeneratedShorts.size.coerceIn(1, 3).let {
            if (state.episode.scenes.isEmpty()) 3 else it
        }
    )

    val scheduleSummaryLine = if (state.dailyPublishMode == DailyPublishMode.SCHEDULE_7PM_IST) {
        val dayWord = if (snapshot.isPastTodayCutoff) "Tomorrow" else "Today"
        "Sequential 4-Step Queue: $dayWord 7:00 PM + Shorts 7:30 / 8:00 / 8:30 PM IST"
    } else {
        "Sequential 4-Step Queue: Main Now + Shorts +30m / +60m / +90m Staggered"
    }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = StudioObsidian,
        border = BorderStroke(
            width = 1.2.dp,
            color = if (queue.isRunning) PeacockTeal else MarigoldPrimary.copy(alpha = 0.72f)
        ),
        modifier = modifier
            .fillMaxWidth()
            .testTag("all_in_one_publish_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.horizontalGradient(
                        listOf(Color(0xFF1F1607), Color(0xFF0E1B24))
                    )
                )
                .padding(11.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "ALL-IN-ONE DAILY PUBLISH PIPELINE",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.ExtraBold,
                        color = MarigoldPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = scheduleSummaryLine,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.width(6.dp))
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = PeacockTeal.copy(alpha = 0.16f),
                    border = BorderStroke(1.dp, PeacockTeal.copy(alpha = 0.5f))
                ) {
                    Text(
                        text = if (state.alsoPostShortsToInstagramReels) {
                            "YT + IG Reels"
                        } else {
                            "16:9 + 3 Shorts"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = PeacockTeal,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                    )
                }
            }

            InstagramReelsAutoPostSwitchCard(
                checked = state.alsoPostShortsToInstagramReels,
                enabled = !isBusy,
                onCheckedChange = onToggleInstagramReels
            )

            Button(
                onClick = onPublishAllInOne,
                enabled = !isBusy,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MarigoldPrimary,
                    contentColor = Color(0xFF1A1200)
                ),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("all_in_one_publish_button")
            ) {
                Icon(
                    imageVector = Icons.Default.RocketLaunch,
                    contentDescription = "Publish Full Video and 3 Shorts",
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = if (queue.isRunning) {
                        queue.currentStageHeadline.ifBlank {
                            "Step ${queue.currentStepIndex}/${queue.totalSteps} • Publishing..."
                        }
                    } else {
                        "🚀 Publish Full Video + 3 Shorts"
                    },
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.ExtraBold,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (queue.isRunning) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = StudioObsidian,
                    border = BorderStroke(1.dp, PeacockTeal.copy(alpha = 0.7f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("all_in_one_live_progress_card")
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = queue.currentStageHeadline.ifBlank {
                                "Step ${queue.currentStepIndex}/${queue.totalSteps} • Running (${queue.currentStepPercent}%)"
                            },
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = PeacockTeal,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.testTag("all_in_one_headline_text")
                        )

                        val overallFrac = (
                            ((queue.currentStepIndex - 1).coerceAtLeast(0) + (queue.currentStepPercent / 100f)) /
                                queue.totalSteps.coerceAtLeast(1).toFloat()
                            ).coerceIn(0.02f, 1f)
                        LinearProgressIndicator(
                            progress = { overallFrac },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(7.dp)
                                .clip(RoundedCornerShape(4.dp)),
                            color = MarigoldPrimary,
                            trackColor = StudioSurfaceElevated
                        )

                        if (queue.results.isNotEmpty()) {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    queue.results.forEach { item ->
                                        val pillBg = when (item.status) {
                                            AllInOneStepStatus.COMPLETED -> SuccessGreen.copy(alpha = 0.22f)
                                            AllInOneStepStatus.RUNNING -> MarigoldPrimary.copy(alpha = 0.22f)
                                            AllInOneStepStatus.FAILED -> TerracottaSecondary.copy(alpha = 0.22f)
                                            AllInOneStepStatus.CANCELLED, AllInOneStepStatus.PENDING -> StudioSurfaceElevated
                                        }
                                        val pillBorder = when (item.status) {
                                            AllInOneStepStatus.COMPLETED -> SuccessGreen
                                            AllInOneStepStatus.RUNNING -> MarigoldPrimary
                                            AllInOneStepStatus.FAILED -> TerracottaSecondary
                                            AllInOneStepStatus.CANCELLED, AllInOneStepStatus.PENDING -> StudioOutline
                                        }
                                        val pillText = when (item.status) {
                                            AllInOneStepStatus.COMPLETED -> SuccessGreen
                                            AllInOneStepStatus.RUNNING -> MarigoldPrimary
                                            AllInOneStepStatus.FAILED -> TerracottaSecondary
                                            AllInOneStepStatus.CANCELLED, AllInOneStepStatus.PENDING -> MaterialTheme.colorScheme.onSurfaceVariant
                                        }
                                        val shortChipName = if (item.stepNumber == 1) {
                                            "1. Main (YT)"
                                        } else if (item.alsoInstagram) {
                                            "${item.stepNumber}. S#${item.stepNumber - 1} (YT+IG)"
                                        } else {
                                            "${item.stepNumber}. S#${item.stepNumber - 1} (YT)"
                                        }
                                        Surface(
                                            shape = RoundedCornerShape(6.dp),
                                            color = pillBg,
                                            border = BorderStroke(1.dp, pillBorder),
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            Text(
                                                text = if (item.status == AllInOneStepStatus.COMPLETED) "✓ $shortChipName" else shortChipName,
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.Bold,
                                                color = pillText,
                                                maxLines = 1,
                                                softWrap = false,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 4.dp)
                                            )
                                        }
                                    }
                                }
                                val activeItem = queue.results.firstOrNull { it.stepNumber == queue.currentStepIndex }
                                if (activeItem != null) {
                                    Surface(
                                        shape = RoundedCornerShape(6.dp),
                                        color = if (activeItem.isShort && activeItem.alsoInstagram) {
                                            PeacockTeal.copy(alpha = 0.16f)
                                        } else {
                                            StudioSurfaceElevated
                                        },
                                        border = BorderStroke(
                                            1.dp,
                                            if (activeItem.isShort && activeItem.alsoInstagram) PeacockTeal else StudioOutline
                                        ),
                                        modifier = Modifier.testTag("all_in_one_running_platform_badge")
                                    ) {
                                        Text(
                                            text = "Active Target: ${activeItem.platformBadgeLabel}",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = if (activeItem.isShort && activeItem.alsoInstagram) PeacockTeal else MarigoldPrimary,
                                            maxLines = 1,
                                            softWrap = false,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                        )
                                    }
                                }
                            }
                        }

                        OutlinedButton(
                            onClick = onCancelAllInOneQueue,
                            border = BorderStroke(1.2.dp, YouTubeRed),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = YouTubeRed),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("cancel_all_in_one_queue_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Cancel Queue",
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = "⛔ Cancel Queue",
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }
            } else if (queue.isFinished && queue.results.isNotEmpty()) {
                val allOk = queue.completedCount == queue.results.size && !queue.isCancelled
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = if (allOk) SuccessGreen.copy(alpha = 0.14f) else StudioObsidian,
                    border = BorderStroke(
                        1.2.dp,
                        if (allOk) SuccessGreen else if (queue.isCancelled) TerracottaSecondary else MarigoldPrimary
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("all_in_one_summary_card")
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = queue.currentStageHeadline,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.ExtraBold,
                            color = if (allOk) SuccessGreen else if (queue.isCancelled) TerracottaSecondary else MarigoldPrimary
                        )
                        if (!queue.summaryMessage.isNullOrBlank()) {
                            Text(
                                text = queue.summaryMessage,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        queue.results.forEach { item ->
                            val badgeColor = when (item.status) {
                                AllInOneStepStatus.COMPLETED -> SuccessGreen
                                AllInOneStepStatus.FAILED -> TerracottaSecondary
                                AllInOneStepStatus.CANCELLED -> MarigoldPrimary
                                AllInOneStepStatus.RUNNING -> PeacockTeal
                                AllInOneStepStatus.PENDING -> MaterialTheme.colorScheme.onSurfaceVariant
                            }
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = StudioSurfaceElevated,
                                border = BorderStroke(1.dp, badgeColor.copy(alpha = 0.5f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 7.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "${item.formatLabel} • ${item.scheduleLabel}",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = badgeColor,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Spacer(Modifier.width(6.dp))
                                        Surface(
                                            shape = RoundedCornerShape(6.dp),
                                            color = if (item.isShort && item.alsoInstagram) {
                                                PeacockTeal.copy(alpha = 0.18f)
                                            } else {
                                                YouTubeRed.copy(alpha = 0.16f)
                                            },
                                            border = BorderStroke(
                                                1.dp,
                                                if (item.isShort && item.alsoInstagram) PeacockTeal else YouTubeRed.copy(alpha = 0.6f)
                                            ),
                                            modifier = Modifier.testTag("all_in_one_platform_badge_${item.stepNumber}")
                                        ) {
                                            Text(
                                                text = item.platformBadgeLabel,
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.Bold,
                                                color = if (item.isShort && item.alsoInstagram) PeacockTeal else YouTubeRed,
                                                maxLines = 1,
                                                softWrap = false,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                            )
                                        }
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            text = when (item.status) {
                                                AllInOneStepStatus.COMPLETED -> "✓ Done"
                                                AllInOneStepStatus.FAILED -> "Failed"
                                                AllInOneStepStatus.CANCELLED -> "Cancelled"
                                                AllInOneStepStatus.RUNNING -> "Running"
                                                AllInOneStepStatus.PENDING -> "Pending"
                                            },
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = badgeColor
                                        )
                                    }
                                    Text(
                                        text = item.itemTitle,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    val ytUrl = item.youtubeUrl
                                    if (!ytUrl.isNullOrBlank()) {
                                        Surface(
                                            onClick = { onOpenYouTubeUrl(ytUrl) },
                                            shape = RoundedCornerShape(8.dp),
                                            color = SuccessGreen.copy(alpha = 0.16f),
                                            border = BorderStroke(1.dp, SuccessGreen),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(48.dp)
                                                .testTag("all_in_one_result_link_${item.stepNumber}")
                                        ) {
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(horizontal = 10.dp),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(
                                                    text = ytUrl,
                                                    style = MaterialTheme.typography.labelMedium,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = SuccessGreen,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.weight(1f)
                                                )
                                                Spacer(Modifier.width(6.dp))
                                                Icon(
                                                    imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                                                    contentDescription = "Open ${item.formatLabel} on YouTube",
                                                    tint = SuccessGreen,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                            }
                                        }
                                    } else if (!item.errorMessage.isNullOrBlank()) {
                                        Text(
                                            text = item.errorMessage,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = TerracottaSecondary,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                // Compact staggered schedule preview line when idle
                val shortsPlatformSuffix = if (state.alsoPostShortsToInstagramReels) {
                    " • Shorts: YouTube + Instagram Reels"
                } else {
                    " • Shorts: YouTube only"
                }
                Text(
                    text = "Main (${previewPlan.mainEpisode.displayLabel}) • S1 (${previewPlan.shortTargetForIndex(1).displayLabel}) • S2 (${previewPlan.shortTargetForIndex(2).displayLabel}) • S3 (${previewPlan.shortTargetForIndex(3).displayLabel})$shortsPlatformSuffix",
                    style = MaterialTheme.typography.labelSmall,
                    color = PeacockTeal,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.testTag("all_in_one_schedule_preview")
                )
            }
        }
    }
}

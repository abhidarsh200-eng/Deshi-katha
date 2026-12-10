package com.example.ui

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.RocketLaunch
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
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
import com.example.viewmodel.StudioUiState
import com.example.youtube.DailyPublishMode
import com.example.youtube.ShortPublishSlot

/**
 * Compact live Daily 3:00 PM – 9:00 PM IST Studio Window Status Banner with pulsing green indicator
 * and 1-tap "Render & Schedule 7 PM Upload" CTA. Usable anytime manually before or inside window.
 */
@Composable
fun DailyStudioWindowBanner(
    state: StudioUiState,
    onRenderAndSchedule7PmUpload: () -> Unit,
    modifier: Modifier = Modifier
) {
    val snapshot = state.dailyScheduleSnapshot
    val isWindowOpen = snapshot.isWindowOpen
    val isBusy = state.isDirectUploadingToYouTube || state.exportState.isExporting || state.isExtractingAudio

    val infiniteTransition = rememberInfiniteTransition(label = "window_pulse")
    val pulseScale by infiniteTransition.animateFloat(
        initialValue = 0.85f,
        targetValue = 1.25f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 900),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse_scale"
    )
    val pulseAlpha by infiniteTransition.animateFloat(
        initialValue = 0.55f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 900),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse_alpha"
    )

    val bannerBg = if (isWindowOpen) {
        Brush.horizontalGradient(
            listOf(Color(0xFF07291A), Color(0xFF0A2426))
        )
    } else {
        Brush.horizontalGradient(
            listOf(Color(0xFF211809), Color(0xFF131722))
        )
    }
    val borderColor = if (isWindowOpen) {
        SuccessGreen.copy(alpha = 0.72f)
    } else {
        MarigoldPrimary.copy(alpha = 0.55f)
    }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = StudioObsidian,
        border = BorderStroke(1.dp, borderColor),
        modifier = modifier
            .fillMaxWidth()
            .testTag("daily_studio_window_banner")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(bannerBg)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    if (isWindowOpen) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier.size(16.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(14.dp)
                                    .scale(pulseScale)
                                    .alpha(pulseAlpha * 0.40f)
                                    .clip(CircleShape)
                                    .background(SuccessGreen)
                            )
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(SuccessGreen)
                            )
                        }
                    } else {
                        Icon(
                            imageVector = Icons.Default.Schedule,
                            contentDescription = "Schedule window",
                            tint = MarigoldPrimary,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                    Text(
                        text = snapshot.windowBannerText,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = if (isWindowOpen) Color(0xFF6EE7B7) else MarigoldPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.testTag("daily_window_status_text")
                    )
                }
                Spacer(Modifier.width(6.dp))
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = StudioSurfaceElevated,
                    border = BorderStroke(1.dp, StudioOutline)
                ) {
                    Text(
                        text = snapshot.istClockLabel,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = PeacockTeal,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                    )
                }
            }

            Button(
                onClick = onRenderAndSchedule7PmUpload,
                enabled = !isBusy,
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (isWindowOpen) SuccessGreen else MarigoldPrimary,
                    contentColor = Color(0xFF041C0C)
                ),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("render_and_schedule_7pm_button")
            ) {
                Icon(
                    imageVector = Icons.Default.RocketLaunch,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = if (snapshot.isPastTodayCutoff) {
                        "🚀 Schedule Tomorrow 7 PM Upload"
                    } else {
                        "🚀 Render & Schedule 7 PM Upload"
                    },
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.ExtraBold,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/**
 * Toggleable Daily 7:00 PM IST YouTube Publish Mode Card inside the YouTube & Export tab.
 * When "Schedule for Today/Tomorrow 7:00 PM IST" is active, enforces `privacyStatus: "private"`
 * and `publishAt: "<DATE>T19:00:00+05:30"`. Past 6:50 PM IST, highlights "Publish Now" vs
 * "Schedule Tomorrow 7:00 PM IST".
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DailyPublishModeSelectorCard(
    state: StudioUiState,
    onSelectPublishMode: (DailyPublishMode) -> Unit,
    modifier: Modifier = Modifier
) {
    val snapshot = state.dailyScheduleSnapshot
    val isScheduled = state.dailyPublishMode == DailyPublishMode.SCHEDULE_7PM_IST

    Surface(
        shape = RoundedCornerShape(10.dp),
        color = StudioObsidian,
        border = BorderStroke(
            1.dp,
            if (isScheduled) PeacockTeal.copy(alpha = 0.72f) else MarigoldPrimary.copy(alpha = 0.65f)
        ),
        modifier = modifier
            .fillMaxWidth()
            .testTag("daily_publish_mode_card")
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "DAILY 7:00 PM IST PUBLISH SCHEDULER",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = if (isScheduled) PeacockTeal else MarigoldPrimary
                )
                Text(
                    text = if (snapshot.isPastTodayCutoff) "Past 6:50 PM Cutoff" else "Today Target",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // Mode A: Schedule 7:00 PM IST (Today or Tomorrow if past 6:50 PM)
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = if (isScheduled) PeacockTeal.copy(alpha = 0.20f) else StudioSurfaceElevated,
                    border = BorderStroke(
                        width = if (isScheduled) 1.4.dp else 1.dp,
                        color = if (isScheduled) PeacockTeal else StudioOutline
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { onSelectPublishMode(DailyPublishMode.SCHEDULE_7PM_IST) }
                        .testTag("publish_mode_schedule_7pm_pill")
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = snapshot.scheduleToggleLabel,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = if (isScheduled) PeacockTeal else MaterialTheme.colorScheme.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "Private until 7:00 PM IST",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                // Mode B: Publish Immediately (Public)
                val isImmediate = !isScheduled
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = if (isImmediate) MarigoldPrimary.copy(alpha = 0.20f) else StudioSurfaceElevated,
                    border = BorderStroke(
                        width = if (isImmediate) 1.4.dp else 1.dp,
                        color = if (isImmediate) MarigoldPrimary else StudioOutline
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { onSelectPublishMode(DailyPublishMode.PUBLISH_IMMEDIATELY) }
                        .testTag("publish_mode_immediate_pill")
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = snapshot.publishNowToggleLabel,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = if (isImmediate) MarigoldPrimary else MaterialTheme.colorScheme.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "Public right away",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            if (isScheduled) {
                Text(
                    text = "YouTube API payload: privacyStatus=\"private\" • publishAt=\"${snapshot.targetPublishAtIso}\"",
                    style = MaterialTheme.typography.labelSmall,
                    color = PeacockTeal,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.testTag("schedule_payload_preview_text")
                )
            } else {
                Text(
                    text = "YouTube API payload: privacyStatus=\"${state.selectedPrivacy}\" • Immediate publish",
                    style = MaterialTheme.typography.labelSmall,
                    color = MarigoldPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.testTag("immediate_payload_preview_text")
                )
            }
        }
    }
}

/**
 * Staggered IST slot selector row (`7:00 PM`, `7:30 PM`, `8:00 PM`, `Publish Now`) embedded
 * directly on each Auto-Shorts card so Shorts go out automatically after the main 7:00 PM episode.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AutoShortScheduleSlotSelector(
    clipIndex: Int,
    selectedSlot: ShortPublishSlot,
    targetDateLabel: String,
    onSelectSlot: (ShortPublishSlot) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Auto-Publish Slot (IST):",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = if (selectedSlot.isScheduled) {
                    "$targetDateLabel • ${selectedSlot.label}"
                } else {
                    "Immediate Public"
                },
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = if (selectedSlot.isScheduled) PeacockTeal else MarigoldPrimary
            )
        }
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            ShortPublishSlot.entries.forEach { slot ->
                val isSelected = selectedSlot == slot
                val accent = if (slot.isScheduled) PeacockTeal else MarigoldPrimary
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = if (isSelected) accent.copy(alpha = 0.22f) else StudioObsidian,
                    border = BorderStroke(
                        width = if (isSelected) 1.2.dp else 1.dp,
                        color = if (isSelected) accent else StudioOutline
                    ),
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { onSelectSlot(slot) }
                        .testTag("auto_short_${clipIndex}_slot_${slot.name.lowercase()}")
                ) {
                    Text(
                        text = if (slot.isScheduled) "⏰ ${slot.shortChipLabel}" else "🚀 ${slot.shortChipLabel}",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                        color = if (isSelected) accent else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
                    )
                }
            }
        }
    }
}

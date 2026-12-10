package com.example.youtube

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

enum class DailyPublishMode {
    SCHEDULE_7PM_IST,
    PUBLISH_IMMEDIATELY
}

enum class StudioWindowPhase {
    BEFORE_WINDOW,
    OPEN_BEFORE_CUTOFF,
    OPEN_PAST_CUTOFF,
    AFTER_WINDOW
}

enum class ShortPublishSlot(
    val label: String,
    val shortChipLabel: String,
    val istHour: Int?,
    val istMinute: Int?
) {
    MAIN_7_00_PM("7:00 PM IST", "7:00 PM", 19, 0),
    STAGGER_7_30_PM("7:30 PM IST", "7:30 PM", 19, 30),
    STAGGER_8_00_PM("8:00 PM IST", "8:00 PM", 20, 0),
    STAGGER_8_30_PM("8:30 PM IST", "8:30 PM", 20, 30),
    IMMEDIATE("Publish Now", "Publish Now", null, null);

    val isScheduled: Boolean
        get() = istHour != null && istMinute != null
}

data class ScheduledTargetSpec(
    val privacyStatus: String,
    val publishAtIso: String?,
    val displayLabel: String
)

data class AllInOneSchedulePlan(
    val mainEpisode: ScheduledTargetSpec,
    val shortTargets: List<ScheduledTargetSpec>
) {
    fun shortTargetForIndex(index1Based: Int): ScheduledTargetSpec {
        return shortTargets.getOrElse(index1Based - 1) {
            shortTargets.lastOrNull() ?: ScheduledTargetSpec("public", null, "Publish Now")
        }
    }
}

data class DailyScheduleSnapshot(
    val nowMillis: Long,
    val istDateFormatted: String,
    val targetScheduleDateFormatted: String,
    val targetPublishAtIso: String,
    val istClockLabel: String,
    val istMinutesOfDay: Int,
    val phase: StudioWindowPhase,
    val isWindowOpen: Boolean,
    val isPastTodayCutoff: Boolean,
    val recommendedDefaultMode: DailyPublishMode,
    val windowBannerText: String,
    val scheduleToggleLabel: String,
    val publishNowToggleLabel: String
) {
    fun resolveShortPublishAtIso(slot: ShortPublishSlot): String? {
        val h = slot.istHour ?: return null
        val m = slot.istMinute ?: return null
        return DailyPublishScheduler.formatIstIso8601(targetScheduleDateFormatted, h, m)
    }

    fun resolveShortPrivacy(slot: ShortPublishSlot, fallbackPrivacy: String): String {
        return if (slot.isScheduled) {
            "private"
        } else if (slot == ShortPublishSlot.IMMEDIATE) {
            "public"
        } else {
            fallbackPrivacy
        }
    }

    fun defaultShortSlotForClip(clipIndex: Int, activeMode: DailyPublishMode): ShortPublishSlot {
        if (activeMode == DailyPublishMode.PUBLISH_IMMEDIATELY) {
            return ShortPublishSlot.IMMEDIATE
        }
        return when {
            clipIndex <= 1 -> ShortPublishSlot.STAGGER_7_30_PM
            clipIndex == 2 -> ShortPublishSlot.STAGGER_8_00_PM
            else -> ShortPublishSlot.STAGGER_8_30_PM
        }
    }
}

/**
 * Deterministic Daily 6:00 AM – 9:00 PM IST Studio Window & Auto-Schedule 7:00 PM IST Calculator.
 * Uses `java.util.Calendar` + `Asia/Kolkata` for full Android API 24+ and pure-JVM test compatibility.
 */
object DailyPublishScheduler {

    const val IST_ZONE_ID = "Asia/Kolkata"
    const val IST_OFFSET_SUFFIX = "+05:30"

    private const val WINDOW_OPEN_MINUTES = 6 * 60 // 6:00 AM IST
    private const val CUTOFF_TODAY_MINUTES = 18 * 60 + 50 // 6:50 PM IST
    private const val WINDOW_CLOSE_MINUTES = 21 * 60 // 9:00 PM IST

    fun evaluate(nowMillis: Long = System.currentTimeMillis()): DailyScheduleSnapshot {
        val tz = TimeZone.getTimeZone(IST_ZONE_ID)
        val cal = Calendar.getInstance(tz).apply { timeInMillis = nowMillis }

        val hour = cal.get(Calendar.HOUR_OF_DAY)
        val minute = cal.get(Calendar.MINUTE)
        val minutesOfDay = hour * 60 + minute

        val dateFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = tz }
        val clockFmt = SimpleDateFormat("h:mm a", Locale.US).apply { timeZone = tz }

        val todayDate = dateFmt.format(Date(nowMillis))
        val isPastCutoff = minutesOfDay > CUTOFF_TODAY_MINUTES
        val targetDate = if (isPastCutoff) {
            val nextCal = (cal.clone() as Calendar).apply { add(Calendar.DAY_OF_MONTH, 1) }
            dateFmt.format(nextCal.time)
        } else {
            todayDate
        }

        val isWindowOpen = minutesOfDay in WINDOW_OPEN_MINUTES..WINDOW_CLOSE_MINUTES
        val phase = when {
            minutesOfDay < WINDOW_OPEN_MINUTES -> StudioWindowPhase.BEFORE_WINDOW
            minutesOfDay <= CUTOFF_TODAY_MINUTES -> StudioWindowPhase.OPEN_BEFORE_CUTOFF
            minutesOfDay <= WINDOW_CLOSE_MINUTES -> StudioWindowPhase.OPEN_PAST_CUTOFF
            else -> StudioWindowPhase.AFTER_WINDOW
        }

        // Between 6:00 AM and 6:50 PM IST (and pre-window morning), default to scheduling 7:00 PM IST.
        // Past 6:50 PM IST (including 6:51 PM - 9:00 PM), default to Publish Immediately (Public) while offering Tomorrow 7:00 PM IST.
        val recommendedDefault = if (isPastCutoff) {
            DailyPublishMode.PUBLISH_IMMEDIATELY
        } else {
            DailyPublishMode.SCHEDULE_7PM_IST
        }

        val windowBannerText = when (phase) {
            StudioWindowPhase.BEFORE_WINDOW ->
                "⏳ Today's Episode Window opens at 6:00 AM"
            StudioWindowPhase.OPEN_BEFORE_CUTOFF ->
                "🟢 Upload Window Open (6 AM – 9 PM) • Target: 7:00 PM Publish"
            StudioWindowPhase.OPEN_PAST_CUTOFF ->
                "🟢 Upload Window Open (6 AM – 9 PM) • Target: 7:00 PM Publish"
            StudioWindowPhase.AFTER_WINDOW ->
                "⏳ Window Closed (6 AM – 9 PM) • Next: Tomorrow 7:00 PM IST"
        }

        val scheduleLabel = if (isPastCutoff) {
            "⏰ Schedule Tomorrow 7:00 PM IST"
        } else {
            "⏰ Schedule for Today 7:00 PM IST"
        }
        val publishNowLabel = if (isPastCutoff) {
            "🚀 Publish Now (Public)"
        } else {
            "🚀 Publish Immediately (Public)"
        }

        return DailyScheduleSnapshot(
            nowMillis = nowMillis,
            istDateFormatted = todayDate,
            targetScheduleDateFormatted = targetDate,
            targetPublishAtIso = formatIstIso8601(targetDate, 19, 0),
            istClockLabel = "${clockFmt.format(Date(nowMillis))} IST",
            istMinutesOfDay = minutesOfDay,
            phase = phase,
            isWindowOpen = isWindowOpen,
            isPastTodayCutoff = isPastCutoff,
            recommendedDefaultMode = recommendedDefault,
            windowBannerText = windowBannerText,
            scheduleToggleLabel = scheduleLabel,
            publishNowToggleLabel = publishNowLabel
        )
    }

    /**
     * Resolves the 4-step sequential publish schedule for the All-in-One queue:
     * - When `SCHEDULE_7PM_IST`: Main Episode -> 7:00 PM IST (today or tomorrow if past 6:50 PM),
     *   Short #1 -> 7:30 PM IST, Short #2 -> 8:00 PM IST, Short #3 -> 8:30 PM IST
     *   (respecting any explicit slot overrides chosen on individual Shorts cards).
     * - When `PUBLISH_IMMEDIATELY`: Main Episode -> Public immediately,
     *   Shorts #1..3 -> +30m, +60m, +90m staggered IST timestamps (unless overridden).
     */
    fun buildAllInOneSchedulePlan(
        snapshot: DailyScheduleSnapshot,
        activeMode: DailyPublishMode,
        shortOverrides: Map<Int, ShortPublishSlot> = emptyMap(),
        shortCount: Int = 3
    ): AllInOneSchedulePlan {
        val mainTarget = if (activeMode == DailyPublishMode.SCHEDULE_7PM_IST) {
            val dayLabel = if (snapshot.isPastTodayCutoff) "Tomorrow 7:00 PM IST" else "Today 7:00 PM IST"
            ScheduledTargetSpec(
                privacyStatus = "private",
                publishAtIso = snapshot.targetPublishAtIso,
                displayLabel = dayLabel
            )
        } else {
            ScheduledTargetSpec(
                privacyStatus = "public",
                publishAtIso = null,
                displayLabel = "Publish Now (Public)"
            )
        }

        val count = shortCount.coerceIn(1, 3)
        val shortTargets = (1..count).map { clipIdx ->
            val explicitOverride = shortOverrides[clipIdx]
            if (explicitOverride != null) {
                if (explicitOverride.isScheduled) {
                    ScheduledTargetSpec(
                        privacyStatus = "private",
                        publishAtIso = snapshot.resolveShortPublishAtIso(explicitOverride),
                        displayLabel = explicitOverride.label
                    )
                } else {
                    ScheduledTargetSpec(
                        privacyStatus = "public",
                        publishAtIso = null,
                        displayLabel = explicitOverride.label
                    )
                }
            } else if (activeMode == DailyPublishMode.SCHEDULE_7PM_IST) {
                val defaultSlot = snapshot.defaultShortSlotForClip(clipIdx, activeMode)
                ScheduledTargetSpec(
                    privacyStatus = "private",
                    publishAtIso = snapshot.resolveShortPublishAtIso(defaultSlot),
                    displayLabel = defaultSlot.label
                )
            } else {
                val offsetMin = clipIdx * 30
                val (iso, clockLabel) = formatOffsetIstIso8601(snapshot.nowMillis, offsetMin)
                ScheduledTargetSpec(
                    privacyStatus = "private",
                    publishAtIso = iso,
                    displayLabel = "+${offsetMin}m ($clockLabel)"
                )
            }
        }

        return AllInOneSchedulePlan(
            mainEpisode = mainTarget,
            shortTargets = shortTargets
        )
    }

    fun formatOffsetIstIso8601(baseMillis: Long, offsetMinutes: Int): Pair<String, String> {
        val tz = TimeZone.getTimeZone(IST_ZONE_ID)
        val cal = Calendar.getInstance(tz).apply {
            timeInMillis = baseMillis
            add(Calendar.MINUTE, offsetMinutes)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val dateFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = tz }
        val clockFmt = SimpleDateFormat("h:mm a", Locale.US).apply { timeZone = tz }
        val dateStr = dateFmt.format(cal.time)
        val h = cal.get(Calendar.HOUR_OF_DAY)
        val m = cal.get(Calendar.MINUTE)
        return formatIstIso8601(dateStr, h, m) to "${clockFmt.format(cal.time)} IST"
    }

    fun formatIstIso8601(dateYyyyMmDd: String, hour24: Int, minute: Int): String {
        val hStr = hour24.toString().padStart(2, '0')
        val mStr = minute.toString().padStart(2, '0')
        return "${dateYyyyMmDd}T$hStr:$mStr:00$IST_OFFSET_SUFFIX"
    }
}

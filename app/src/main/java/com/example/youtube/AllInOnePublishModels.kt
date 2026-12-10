package com.example.youtube

enum class AllInOneStepStatus {
    PENDING,
    RUNNING,
    COMPLETED,
    FAILED,
    CANCELLED
}

data class AllInOnePublishItemResult(
    val stepNumber: Int,
    val itemTitle: String,
    val formatLabel: String,
    val scheduleLabel: String,
    val status: AllInOneStepStatus,
    val isShort: Boolean = false,
    val alsoInstagram: Boolean = false,
    val youtubeUrl: String? = null,
    val errorMessage: String? = null
) {
    val platformBadgeLabel: String
        get() = if (isShort && alsoInstagram) "YouTube + Instagram Reels" else "YouTube"
}

data class AllInOnePublishQueueState(
    val isRunning: Boolean = false,
    val isCancelled: Boolean = false,
    val isFinished: Boolean = false,
    val currentStepIndex: Int = 0,
    val totalSteps: Int = 4,
    val currentStepPercent: Int = 0,
    val currentStageHeadline: String = "",
    val results: List<AllInOnePublishItemResult> = emptyList(),
    val summaryMessage: String? = null
) {
    val completedCount: Int
        get() = results.count { it.status == AllInOneStepStatus.COMPLETED }
}

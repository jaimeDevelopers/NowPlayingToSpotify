package com.jaime.addtracksspotifynowplaying.core

import kotlinx.serialization.Serializable

/** Category and flags of a posted notification (used to keep non-song notifications out of review). */
data class NotificationMeta(val category: String? = null, val ongoing: Boolean = false)

/**
 * A notification from an accepted Now Playing package on a channel the rules do not accept yet.
 * Never processed automatically; shown as "New Now Playing notification type detected" until the
 * user confirms (adds the channel rule) or dismisses it. Text is MASKED and stored on the phone only.
 */
@Serializable
data class ReviewCandidate(
    val packageName: String,
    val channelId: String,
    val category: String? = null,
    /** field name ("title", "text", "subText", "bigText") -> masked value, e.g. "B•••••• R••••••". */
    val maskedFields: Map<String, String> = emptyMap(),
    val firstSeenAt: Long = 0,
) {
    val example: String get() = listOfNotNull(maskedFields["title"], maskedFields["text"]).joinToString(" · ")
}

/** Which notifications of an accepted package can never be songs (no review notice for them). */
object NotificationTypes {

    /** Seen on a Pixel 3 / Android 12: Live Caption and model downloads of Android System Intelligence. */
    private val KNOWN = DetectionConfig.KNOWN_NON_MUSIC_CHANNELS

    /** Parts of channel ids used for downloads, updates, promotions, tips (case-insensitive). */
    private val CHANNEL_MARKERS = listOf(
        "caption", "superpack", "download", "update", "upgrade", "promo", "marketing", "tips", "survey", "feedback", "onboarding",
    )

    /** android.app.Notification.CATEGORY_* values that are never a recognized song. */
    private val CATEGORIES = setOf("promo", "progress", "recommendation", "service", "sys", "err")

    /** @return why it is ignored, or null when it deserves a review. */
    fun ignoreReason(channelId: String?, meta: NotificationMeta): String? = when {
        channelId == null -> "no channel"
        KNOWN.any { it.equals(channelId, ignoreCase = true) } -> "known non-song channel"
        CHANNEL_MARKERS.any { channelId.contains(it, ignoreCase = true) } -> "download/update/promo channel"
        meta.category != null && meta.category.lowercase() in CATEGORIES -> "category ${meta.category}"
        meta.ongoing -> "ongoing"
        else -> null
    }

    fun mask(fields: NotificationFields): Map<String, String> = listOf(
        "title" to fields.title, "text" to fields.text, "subText" to fields.subText, "bigText" to fields.bigText,
    ).mapNotNull { (k, v) -> DetectionCandidates.maskTitle(v).takeIf { it.isNotEmpty() }?.let { k to it.take(MAX_MASKED) } }.toMap()

    private const val MAX_MASKED = 120
}

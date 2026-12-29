/*
 * Copyright (C) 2025-2026 HChenX
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

package hk.uwu.slx.applemusic

import com.hchen.superlyricx.plugin.api.TrackSnapshot

internal const val APPLE_MUSIC = "com.apple.android.music"

private val placeholders = setOf("0", "-1", "null", "unknown", "none")
private val namespace = Regex("^[a-zA-Z][a-zA-Z0-9_-]{0,15}:")

internal fun usableId(raw: String?): String? = raw?.trim()?.takeIf {
    it.isNotEmpty() && it.lowercase() !in placeholders
}

// Apple 的队列、JNI 和媒体会话可能使用不同前缀或复合 ID。
private fun String?.normalizedId() = usableId(namespace.replaceFirst(this?.trim().orEmpty(), ""))

internal fun sameTrack(left: String?, right: String?): Boolean {
    val a = left.normalizedId() ?: return false
    val b = right.normalizedId() ?: return false
    return a.contains(b) || b.contains(a)
}

/** 宿主快照只包含标准 MEDIA_ID。先核对两侧会话，再用 Apple 专用 ID 校验回调。 */
internal data class AppleTrack(
    val appleId: String?,
    val mediaId: String?,
    val title: String,
    val artist: String,
) {
    fun matchesSession(track: TrackSnapshot): Boolean {
        if (usableId(mediaId) != null && usableId(track.mediaId) != null) {
            return sameTrack(mediaId, track.mediaId)
        }
        return title.isNotBlank() && title.trim() == track.title.trim() &&
            (artist.isBlank() || track.artist.isBlank() || artist.trim() == track.artist.trim())
    }
}

internal fun TrackSnapshot.verifiedId(itemId: String?, local: AppleTrack?): String? {
    if (packageName != APPLE_MUSIC) return null
    if (local != null && !local.matchesSession(this)) return null
    val id = usableId(local?.appleId) ?: usableId(local?.mediaId) ?: usableId(mediaId)
    return id?.takeIf { sameTrack(itemId, it) }
}

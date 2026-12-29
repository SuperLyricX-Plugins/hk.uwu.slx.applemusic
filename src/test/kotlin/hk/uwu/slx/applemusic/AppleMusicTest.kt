/*
 * Copyright (C) 2025-2026 HChenX
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

package hk.uwu.slx.applemusic

import com.hchen.superlyricx.plugin.api.PluginLyricWord
import com.hchen.superlyricx.plugin.api.TrackSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppleMusicTest {
    private class Vector(vararg val items: Any) {
        fun size() = items.size.toLong()
        fun get(index: Long) = items[index.toInt()]
    }

    private class Ptr(val value: Any) { fun get() = value }
    private class Song(val sections: Vector)
    private class Section(val lines: Vector)
    private class Line(
        val htmlLineText: String,
        val begin: Long,
        val end: Long,
        val htmlTranslationLineText: String? = null,
        val words: Vector? = null,
    )

    @Test fun readsPointersAndDirectItemsInTimeOrder() {
        val words = Vector(Ptr(Line("Hello&nbsp;", 1000, 1500)), Line("<i></i>", 1500, 1500), Line("world", 1500, 2000))
        val first = Line(" Hello<BR />world ", 1000, 2000, " <b>你好</b> &amp; 世界 ", words)
        val song = Song(Vector(
            Ptr(Section(Vector(Line("later", 3000, 4000, " ")))),
            Section(Vector(Ptr(first), Line("<span></span>", 0, 20))),
        ))
        val lines = AppleLyrics.extract(song)
        assertEquals(listOf("Hello world", "later"), lines.map { it.text })
        assertEquals(1000L, lines.first().startMs)
        assertEquals(2000L, lines.first().endMs)
        assertEquals("你好 & 世界", lines.first().translation)
        assertNull(lines.last().translation)
        assertEquals(listOf(PluginLyricWord("Hello ", 1000, 1500), PluginLyricWord("world", 1500, 2000)), lines.first().words)
        assertEquals(lines.first().text, lines.first().words.joinToString("") { it.text })
    }

    @Test fun removesMarkupBeforeDecodingAndPreservesInvalidEntities() {
        assertEquals("it's <mine> now", AppleLyrics.cleanHtml("it&#39;s &lt;mine&gt;<br/>now"))
        assertEquals("ab", AppleLyrics.cleanHtml("a\u200B\u200C\u200Db&#0;\uFEFF\n"))
        assertEquals("中&#xD800;&#1114112;", AppleLyrics.cleanHtml("&#x4E2D;&#xD800;&#1114112;"))
        assertEquals("", AppleLyrics.cleanHtml(null))
    }

    @Test fun missingLyricsRequireAllThreeNegativeFlags() {
        class Item(val synced: Boolean) {
            fun hasLyrics() = false
            fun hasTimeSyncedLyrics() = synced
            fun hasCustomLyrics() = false
        }
        assertTrue(Item(false).reportsNoLyrics())
        assertFalse(Item(true).reportsNoLyrics())
        assertFalse(Any().reportsNoLyrics())
        assertTrue(AppleLyrics.extract(Song(Vector())).isEmpty())
    }

    @Test fun acceptsNamespacedAndCompoundIdsButNotPlaceholders() {
        assertTrue(sameTrack("123456", "apple:123456"))
        assertTrue(sameTrack("12345", "123456"))
        assertFalse(sameTrack("123456", "654321"))
        for (invalid in listOf(null, " ", "0", "-1", "null", "UNKNOWN", "apple:none")) {
            assertFalse(sameTrack(invalid, invalid))
            assertFalse(sameTrack(invalid, "123456"))
        }
    }

    @Test fun rejectsStaleCallbacksAndOtherPlayers() {
        val local = AppleTrack("apple:123456", "library:777", "Song", "Artist")
        val track = TrackSnapshot(APPLE_MUSIC, "library:777", "Song", "Artist")
        assertEquals("apple:123456", track.verifiedId("123456", local))
        assertNull(track.verifiedId("654321", local))
        assertNull(track.copy(mediaId = "library:888").verifiedId("123456", local))
        assertNull(track.copy(packageName = "other").verifiedId("123456", local))
        assertEquals("library:777", track.verifiedId("777", null))
        assertEquals("library:777", track.verifiedId("777", local.copy(appleId = null)))
    }

    @Test fun appleOnlyIdRequiresMatchingMetadata() {
        val local = AppleTrack("123456", null, "Song", "Artist")
        val track = TrackSnapshot(APPLE_MUSIC, title = "Song", artist = "Artist")
        assertEquals("123456", track.verifiedId("123456", local))
        assertNull(track.copy(title = "Next").verifiedId("123456", local))
        assertNull(track.copy(artist = "Other").verifiedId("123456", local))
        assertNull(track.verifiedId("123456", null))
    }
}

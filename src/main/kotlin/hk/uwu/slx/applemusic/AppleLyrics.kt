/*
 * Copyright (C) 2025-2026 HChenX
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

package hk.uwu.slx.applemusic

import com.hchen.hooktool.reflect.Reflect
import com.hchen.superlyricx.plugin.api.PluginLyricLine
import com.hchen.superlyricx.plugin.api.PluginLyricWord

internal fun Any.read(name: String): Any? = runCatching { Reflect.callMethod(this, name) }.getOrNull()

internal fun Any.reportsNoLyrics(): Boolean = read("hasLyrics") == false &&
    read("hasTimeSyncedLyrics") == false && read("hasCustomLyrics") == false

/** JNI 指针只在回调内解引用，交给宿主的是复制出来的行、译文和逐字时间。 */
internal object AppleLyrics {
    private val breaks = Regex("<br\\s*/?>", RegexOption.IGNORE_CASE)
    private val tags = Regex("<[^>]*>")
    private val entity = Regex("&(#x[0-9a-f]+|#[0-9]+|[a-z]+);", RegexOption.IGNORE_CASE)
    private val named = mapOf("amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'", "nbsp" to " ")
    private val invisible = Regex("[\u200B-\u200D\uFEFF\r\n\u0000]")

    internal fun cleanHtml(raw: String?, trim: Boolean = true): String {
        if (raw.isNullOrEmpty()) return ""
        val text = tags.replace(breaks.replace(raw, " "), "")
        val decoded = entity.replace(text) { match ->
            val body = match.groupValues[1].lowercase()
            if (!body.startsWith('#')) return@replace named[body] ?: match.value
            val code = if (body.startsWith("#x")) body.drop(2).toIntOrNull(16) else body.drop(1).toIntOrNull()
            if (code != null && code in 0..0x10FFFF && code !in 0xD800..0xDFFF) {
                String(Character.toChars(code))
            } else match.value
        }
        val clean = invisible.replace(decoded, "")
        return if (trim) clean.trim() else clean
    }

    fun extract(song: Any): List<PluginLyricLine> = buildList {
        song.read("getSections").forEachItem { section ->
            section.read("getLines").forEachItem { line ->
                extractLine(line)?.let { add(it) }
            }
        }
    }.sortedBy { it.startMs }

    private fun extractLine(line: Any): PluginLyricLine? {
        val text = cleanHtml(line.read("getHtmlLineText") as? String)
        if (text.isEmpty()) return null
        val translation = cleanHtml(line.read("getHtmlTranslationLineText") as? String)
        val words = buildList {
            line.read("getWords").forEachItem { word ->
                // 词间空格属于切片，去掉后逐字高亮会偏移。
                val slice = cleanHtml(word.read("getHtmlLineText") as? String, trim = false)
                val begin = word.read("getBegin") as? Number
                val end = word.read("getEnd") as? Number
                if (slice.isNotEmpty() && begin != null && end != null) {
                    add(PluginLyricWord(slice, begin.toLong(), end.toLong()))
                }
            }
        }
        return PluginLyricLine(
            startMs = (line.read("getBegin") as? Number)?.toLong() ?: 0L,
            endMs = (line.read("getEnd") as? Number)?.toLong() ?: 0L,
            text = text,
            translation = translation.ifEmpty { null },
            words = words,
        )
    }

    private inline fun Any?.forEachItem(consume: (Any) -> Unit) {
        val size = (this?.read("size") as? Number)?.toLong() ?: return
        for (index in 0L until size) {
            val item = Reflect.callMethod(this, "get", index) ?: continue
            consume(item.read("get") ?: item)
        }
    }
}

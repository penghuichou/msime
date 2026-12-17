package io.github.penghuichou.msime.lite.ui

import android.graphics.Paint
import io.github.penghuichou.msime.lite.engine.CandidateItem

/**
 * Filters out rare Unicode CJK Extension characters that the device's system fonts
 * cannot render (preventing tofu ☒ boxes at the bottom of expanded candidate lists),
 * while preserving all renderable Hanzi, ASCII, symbols, and multi-codepoint Emoji.
 */
object GlyphFilter {
    private val paint = Paint()
    private val cache = object : LinkedHashMap<String, Boolean>(512, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Boolean>?): Boolean = size > 1024
    }

    @Synchronized
    fun isRenderable(text: String): Boolean {
        if (text.isEmpty()) return false
        cache[text]?.let { return it }

        val ok = computeRenderable(text)
        cache[text] = ok
        return ok
    }

    private fun computeRenderable(text: String): Boolean {
        // Fast path for ASCII words/numbers
        var allAscii = true
        for (i in 0 until text.length) {
            if (text[i].code >= 0x80) {
                allAscii = false
                break
            }
        }
        if (allAscii) return true

        // Single-grapheme / Emoji ZWJ / Flag sequence check: if system font has a direct ligature glyph, accept!
        if (paint.hasGlyph(text)) return true

        // Multi-character string: verify each non-combining codepoint has a renderable glyph.
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            val charCount = Character.charCount(cp)
            val piece = text.substring(i, i + charCount)
            i += charCount

            // Skip invisible joiners, variation selectors, and ASCII spaces
            if (cp <= 0x7F || cp == 0x200D || cp == 0xFE0E || cp == 0xFE0F || (cp in 0xE0100..0xE01EF)) {
                continue
            }
            // Regional indicator pairs (flags like 🇰🇷) are handled as pairs
            if (cp in 0x1F1E6..0x1F1FF && i < text.length) {
                val nextCp = text.codePointAt(i)
                if (nextCp in 0x1F1E6..0x1F1FF) {
                    val nextCount = Character.charCount(nextCp)
                    val pair = piece + text.substring(i, i + nextCount)
                    i += nextCount
                    if (!paint.hasGlyph(pair)) return false
                    continue
                }
            }
            if (!paint.hasGlyph(piece)) return false
        }
        return true
    }

    fun filterRenderable(candidates: List<CandidateItem>): List<CandidateItem> {
        if (candidates.isEmpty()) return candidates
        return candidates.filter { isRenderable(it.word) }
    }
}

package com.textjet.editor.model

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.ParagraphStyle
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.sp

/**
 * Pure-Kotlin rich text transformation, span normalization, and search engine.
 */
object RichTextEngine {

    /**
     * Normalizes style runs so they are sorted, clamped to [0, textLength],
     * non-overlapping, free of default-only runs, and merged when adjacent with identical styles.
     */
    fun normalizeRuns(runs: List<StyleRun>, textLength: Int): List<StyleRun> {
        if (textLength <= 0 || runs.isEmpty()) return emptyList()

        val sorted = runs
            .mapNotNull { run ->
                val start = run.start.coerceIn(0, textLength)
                val end = run.end.coerceIn(0, textLength)
                if (start < end && !run.style.isDefault) StyleRun(start, end, run.style) else null
            }
            .sortedBy { it.start }

        if (sorted.isEmpty()) return emptyList()

        val merged = ArrayList<StyleRun>(sorted.size)
        for (run in sorted) {
            val prev = merged.lastOrNull()
            if (prev != null && prev.end == run.start && prev.style == run.style) {
                merged[merged.lastIndex] = prev.copy(end = run.end)
            } else if (prev != null && run.start < prev.end) {
                // Trim overlap defensively (later run wins on overlap)
                if (prev.start < run.start) {
                    merged[merged.lastIndex] = prev.copy(end = run.start)
                } else {
                    merged.removeAt(merged.lastIndex)
                }
                merged.add(run)
            } else {
                merged.add(run)
            }
        }
        return merged
    }

    /**
     * Applies a text edit from [document.text] to [newText], preserving and shifting existing
     * rich text runs, styling newly inserted text with [typingStyle], and updating paragraph alignments.
     */
    fun applyTextEdit(
        document: RichTextDocument,
        newText: String,
        typingStyle: InlineStyle,
    ): RichTextDocument {
        val oldText = document.text
        if (oldText == newText) return document

        if (document.mode == DocumentMode.PLAIN_TEXT) {
            return document.copy(
                text = newText,
                runs = emptyList(),
                paragraphAlignments = emptyMap(),
            )
        }

        val oldLen = oldText.length
        val newLen = newText.length

        // Compute minimal common prefix and suffix
        var prefix = 0
        val minLen = minOf(oldLen, newLen)
        while (prefix < minLen && oldText[prefix] == newText[prefix]) {
            prefix++
        }

        var suffix = 0
        val maxSuffix = minLen - prefix
        while (suffix < maxSuffix && oldText[oldLen - 1 - suffix] == newText[newLen - 1 - suffix]) {
            suffix++
        }

        var oldEditEnd = oldLen - suffix
        var newEditEnd = newLen - suffix
        // When inserting a newline adjacent to an existing newline (e.g. pressing Enter at the end
        // of a paragraph before another paragraph), anchor the insertion to the preceding paragraph.
        while (prefix > 0 && newEditEnd > prefix && oldEditEnd == prefix &&
            oldText[prefix - 1] == '\n' && newText[newEditEnd - 1] == '\n'
        ) {
            prefix--
            oldEditEnd--
            newEditEnd--
        }
        val delta = newLen - oldLen

        val updatedRuns = ArrayList<StyleRun>(document.runs.size + 2)
        for (run in document.runs) {
            when {
                // Entirely before edit
                run.end <= prefix -> updatedRuns.add(run)
                // Entirely after edit
                run.start >= oldEditEnd -> updatedRuns.add(run.copy(start = run.start + delta, end = run.end + delta))
                // Straddles or overlaps the edited region
                else -> {
                    if (run.start < prefix) {
                        updatedRuns.add(run.copy(end = prefix))
                    }
                    if (run.end > oldEditEnd) {
                        updatedRuns.add(run.copy(start = newEditEnd, end = run.end + delta))
                    }
                }
            }
        }

        // Apply typingStyle to newly inserted characters
        if (newEditEnd > prefix && !typingStyle.isDefault) {
            updatedRuns.add(StyleRun(prefix, newEditEnd, typingStyle))
        }

        val updatedAlignments = updateParagraphAlignments(
            oldText = oldText,
            newText = newText,
            prefix = prefix,
            oldEditEnd = oldEditEnd,
            newEditEnd = newEditEnd,
            oldAlignments = document.paragraphAlignments,
        )

        return document.copy(
            text = newText,
            runs = normalizeRuns(updatedRuns, newLen),
            paragraphAlignments = updatedAlignments,
        )
    }

    private fun updateParagraphAlignments(
        oldText: String,
        newText: String,
        prefix: Int,
        oldEditEnd: Int,
        newEditEnd: Int,
        oldAlignments: Map<Int, TextAlignment>,
    ): Map<Int, TextAlignment> {
        if (oldAlignments.isEmpty()) return emptyMap()

        val deletedNewlines = countNewlines(oldText, prefix, oldEditEnd)
        val insertedNewlines = countNewlines(newText, prefix, newEditEnd)
        if (deletedNewlines == 0 && insertedNewlines == 0) {
            return oldAlignments
        }

        val editParagraphIndex = countNewlines(oldText, 0, prefix)
        val paragraphDelta = insertedNewlines - deletedNewlines
        val inheritedAlignment = oldAlignments[editParagraphIndex] ?: TextAlignment.START
        val newParagraphCount = countNewlines(newText, 0, newText.length) + 1

        val result = mutableMapOf<Int, TextAlignment>()

        // Copy paragraphs before the edited paragraph
        for ((idx, alignment) in oldAlignments) {
            if (idx < editParagraphIndex) {
                result[idx] = alignment
            } else if (idx > editParagraphIndex + deletedNewlines) {
                val shifted = idx + paragraphDelta
                if (shifted in 0 until newParagraphCount) {
                    result[shifted] = alignment
                }
            }
        }

        // Preserve/inherit alignment for the edited paragraph and any newly split paragraphs
        if (inheritedAlignment != TextAlignment.START) {
            for (i in editParagraphIndex..(editParagraphIndex + insertedNewlines)) {
                if (i in 0 until newParagraphCount) {
                    result[i] = inheritedAlignment
                }
            }
        }

        return result.filterValues { it != TextAlignment.START }
    }

    private fun countNewlines(text: String, start: Int, end: Int): Int {
        var count = 0
        for (i in start until end.coerceAtMost(text.length)) {
            if (text[i] == '\n') count++
        }
        return count
    }

    /**
     * Returns the inline style at a collapsed cursor position, looking at the character
     * immediately preceding the cursor (or the character at index 0 if at start).
     */
    fun styleAtCursor(document: RichTextDocument, cursor: Int): InlineStyle {
        if (document.mode == DocumentMode.PLAIN_TEXT || document.text.isEmpty()) {
            return InlineStyle.Default
        }
        val probeIndex = if (cursor > 0) (cursor - 1).coerceAtMost(document.text.length - 1) else 0
        return document.runs.firstOrNull { probeIndex in it.start until it.end }?.style
            ?: InlineStyle.Default
    }

    /**
     * Computes a representative [InlineStyle] across a selection `[start, end)`.
     * Boolean flags are true only when EVERY character in the range has that flag enabled.
     * Scalar attributes (fontSize, fontFamily, color) are non-null only when uniform across the range.
     */
    fun styleInRange(document: RichTextDocument, start: Int, end: Int): InlineStyle {
        val lo = minOf(start, end).coerceIn(0, document.text.length)
        val hi = maxOf(start, end).coerceIn(0, document.text.length)
        if (lo == hi) return styleAtCursor(document, lo)
        if (document.mode == DocumentMode.PLAIN_TEXT) return InlineStyle.Default

        val styles = collectStylesCovering(document, lo, hi)
        if (styles.isEmpty()) return InlineStyle.Default

        val first = styles.first()
        return InlineStyle(
            bold = styles.all { it.bold },
            italic = styles.all { it.italic },
            underline = styles.all { it.underline },
            strikethrough = styles.all { it.strikethrough },
            fontSizeSp = first.fontSizeSp.takeIf { v -> styles.all { it.fontSizeSp == v } },
            fontFamily = first.fontFamily.takeIf { v -> styles.all { it.fontFamily == v } },
            colorHex = first.colorHex.takeIf { v -> styles.all { it.colorHex == v } },
        )
    }

    private fun collectStylesCovering(document: RichTextDocument, lo: Int, hi: Int): List<InlineStyle> {
        val result = mutableListOf<InlineStyle>()
        var cursor = lo
        for (run in document.runs) {
            if (run.end <= lo) continue
            if (run.start >= hi) break
            if (run.start > cursor) {
                result.add(InlineStyle.Default)
            }
            result.add(run.style)
            cursor = minOf(run.end, hi)
        }
        if (cursor < hi) {
            result.add(InlineStyle.Default)
        }
        return result
    }

    /**
     * Transforms every character's [InlineStyle] inside `[start, end)` using [transform].
     */
    fun updateStyleInRange(
        document: RichTextDocument,
        start: Int,
        end: Int,
        transform: (InlineStyle) -> InlineStyle,
    ): RichTextDocument {
        if (document.mode == DocumentMode.PLAIN_TEXT) return document
        val lo = minOf(start, end).coerceIn(0, document.text.length)
        val hi = maxOf(start, end).coerceIn(0, document.text.length)
        if (lo == hi) return document

        val newRuns = ArrayList<StyleRun>(document.runs.size + 4)
        var cursor = lo

        for (run in document.runs) {
            when {
                run.end <= lo -> newRuns.add(run)
                run.start >= hi -> {
                    if (cursor < hi) {
                        val transformedGap = transform(InlineStyle.Default)
                        if (!transformedGap.isDefault) {
                            newRuns.add(StyleRun(cursor, hi, transformedGap))
                        }
                        cursor = hi
                    }
                    newRuns.add(run)
                }
                else -> {
                    // Preserve portion before lo
                    if (run.start < lo) {
                        newRuns.add(run.copy(end = lo))
                    }
                    // Fill unstyled gap before this run inside [lo, hi)
                    val overlapStart = maxOf(run.start, lo)
                    if (overlapStart > cursor) {
                        val transformedGap = transform(InlineStyle.Default)
                        if (!transformedGap.isDefault) {
                            newRuns.add(StyleRun(cursor, overlapStart, transformedGap))
                        }
                    }
                    // Transform overlap
                    val overlapEnd = minOf(run.end, hi)
                    val transformed = transform(run.style)
                    if (!transformed.isDefault) {
                        newRuns.add(StyleRun(overlapStart, overlapEnd, transformed))
                    }
                    cursor = overlapEnd
                    // Preserve portion after hi
                    if (run.end > hi) {
                        newRuns.add(run.copy(start = hi))
                    }
                }
            }
        }

        if (cursor < hi) {
            val transformedGap = transform(InlineStyle.Default)
            if (!transformedGap.isDefault) {
                newRuns.add(StyleRun(cursor, hi, transformedGap))
            }
        }

        return document.copy(runs = normalizeRuns(newRuns, document.text.length))
    }

    /**
     * Returns the paragraph index (0-based) containing [offset].
     */
    fun paragraphIndexAt(text: String, offset: Int): Int {
        return countNewlines(text, 0, offset.coerceIn(0, text.length))
    }

    fun alignmentAt(document: RichTextDocument, offset: Int): TextAlignment {
        if (document.mode == DocumentMode.PLAIN_TEXT) return TextAlignment.START
        val idx = paragraphIndexAt(document.text, offset)
        return document.paragraphAlignments[idx] ?: TextAlignment.START
    }

    /**
     * Sets paragraph alignment for all paragraphs intersecting `[start, end]`.
     */
    fun setAlignmentForSelection(
        document: RichTextDocument,
        start: Int,
        end: Int,
        alignment: TextAlignment,
    ): RichTextDocument {
        if (document.mode == DocumentMode.PLAIN_TEXT) return document
        val lo = minOf(start, end).coerceIn(0, document.text.length)
        val hi = maxOf(start, end).coerceIn(0, document.text.length)
        val startParagraph = paragraphIndexAt(document.text, lo)
        val endParagraph = paragraphIndexAt(document.text, hi)

        val updated = document.paragraphAlignments.toMutableMap()
        for (p in startParagraph..endParagraph) {
            if (alignment == TextAlignment.START) {
                updated.remove(p)
            } else {
                updated[p] = alignment
            }
        }
        return document.copy(paragraphAlignments = updated)
    }

    /**
     * Converts a [RichTextDocument] into a Compose [AnnotatedString] with SpanStyles and ParagraphStyles.
     */
    fun toAnnotatedString(document: RichTextDocument): AnnotatedString {
        if (document.mode == DocumentMode.PLAIN_TEXT) {
            return AnnotatedString(document.text)
        }

        return buildAnnotatedString {
            append(document.text)

            for (run in document.runs) {
                val s = run.start.coerceIn(0, document.text.length)
                val e = run.end.coerceIn(0, document.text.length)
                if (s < e) {
                    addStyle(run.style.toComposeSpanStyle(), s, e)
                }
            }

            if (document.paragraphAlignments.isNotEmpty() && document.text.isNotEmpty()) {
                var paragraphIdx = 0
                var paragraphStart = 0
                val text = document.text
                for (i in text.indices) {
                    if (text[i] == '\n') {
                        val align = document.paragraphAlignments[paragraphIdx]
                        if (align != null && align != TextAlignment.START) {
                            addStyle(
                                ParagraphStyle(textAlign = align.toComposeTextAlign()),
                                paragraphStart,
                                i + 1,
                            )
                        }
                        paragraphIdx++
                        paragraphStart = i + 1
                    }
                }
                if (paragraphStart < text.length) {
                    val align = document.paragraphAlignments[paragraphIdx]
                    if (align != null && align != TextAlignment.START) {
                        addStyle(
                            ParagraphStyle(textAlign = align.toComposeTextAlign()),
                            paragraphStart,
                            text.length,
                        )
                    }
                }
            }
        }
    }

    fun InlineStyle.toComposeSpanStyle(): SpanStyle {
        val decorations = buildList {
            if (underline) add(TextDecoration.Underline)
            if (strikethrough) add(TextDecoration.LineThrough)
        }
        val decoration = when (decorations.size) {
            0 -> null
            1 -> decorations.first()
            else -> TextDecoration.combine(decorations)
        }
        val parsedColor = colorHex?.let { parseHexColor(it) } ?: Color.Unspecified
        return SpanStyle(
            fontWeight = if (bold) FontWeight.Bold else null,
            fontStyle = if (italic) FontStyle.Italic else null,
            textDecoration = decoration,
            fontSize = fontSizeSp?.sp ?: androidx.compose.ui.unit.TextUnit.Unspecified,
            fontFamily = fontFamily?.toComposeFontFamily(),
            color = parsedColor,
        )
    }

    fun parseHexColor(hex: String): Color? {
        val cleaned = hex.trim().removePrefix("#")
        val value = cleaned.toLongOrNull(16) ?: return null
        return when (cleaned.length) {
            6 -> Color((0xFF000000L or value).toInt())
            8 -> Color(value.toInt())
            else -> null
        }
    }

    fun findMatches(text: String, query: String, caseSensitive: Boolean): List<SearchMatch> {
        if (query.isEmpty() || text.isEmpty()) return emptyList()
        val matches = mutableListOf<SearchMatch>()
        var index = 0
        while (index <= text.length - query.length) {
            val found = text.indexOf(query, startIndex = index, ignoreCase = !caseSensitive)
            if (found < 0) break
            matches.add(SearchMatch(found, found + query.length))
            index = found + query.length
        }
        return matches
    }

    fun replaceMatch(
        document: RichTextDocument,
        match: SearchMatch,
        replacement: String,
    ): RichTextDocument {
        if (match.start < 0 || match.end > document.text.length || match.start > match.end) {
            return document
        }
        val styleAtMatch = styleAtCursor(document, (match.start + 1).coerceAtMost(document.text.length))
        val newText = document.text.substring(0, match.start) + replacement + document.text.substring(match.end)
        return applyTextEdit(document, newText, styleAtMatch)
    }

    fun replaceAll(
        document: RichTextDocument,
        query: String,
        replacement: String,
        caseSensitive: Boolean,
    ): Pair<RichTextDocument, Int> {
        val matches = findMatches(document.text, query, caseSensitive)
        if (matches.isEmpty()) return document to 0

        // Replace from end to start so earlier offsets stay valid
        var current = document
        for (match in matches.asReversed()) {
            current = replaceMatch(current, match, replacement)
        }
        return current to matches.size
    }

    fun computeStats(text: String): DocumentStats {
        if (text.isEmpty()) return DocumentStats(words = 0, characters = 0, lines = 1)
        var words = 0
        var inWord = false
        var lines = 1
        for (ch in text) {
            if (ch == '\n') lines++
            if (ch.isWhitespace()) {
                inWord = false
            } else if (!inWord) {
                inWord = true
                words++
            }
        }
        return DocumentStats(words = words, characters = text.length, lines = lines)
    }
}

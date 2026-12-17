package com.textjet.editor.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RichTextEngineTest {

    @Test
    fun typingWithBoldActiveCreatesAndExtendsRun() {
        var doc = RichTextDocument(text = "Hello ")
        val bold = InlineStyle(bold = true)

        doc = RichTextEngine.applyTextEdit(doc, "Hello W", bold)
        doc = RichTextEngine.applyTextEdit(doc, "Hello World", bold)

        assertEquals("Hello World", doc.text)
        assertEquals(listOf(StyleRun(6, 11, bold)), doc.runs)
    }

    @Test
    fun insertingPlainTextInsideBoldRunSplitsRunCleanly() {
        val bold = InlineStyle(bold = true)
        val initial = RichTextDocument(
            text = "HelloWorld",
            runs = listOf(StyleRun(0, 10, bold)),
        )

        val edited = RichTextEngine.applyTextEdit(initial, "Hello World", InlineStyle.Default)

        assertEquals("Hello World", edited.text)
        assertEquals(
            listOf(
                StyleRun(0, 5, bold),
                StyleRun(6, 11, bold),
            ),
            edited.runs,
        )
    }

    @Test
    fun deletingAcrossStyledRunTrimsAndShiftsFollowingRuns() {
        val bold = InlineStyle(bold = true)
        val italic = InlineStyle(italic = true)
        val initial = RichTextDocument(
            text = "Hello brave world",
            runs = listOf(
                StyleRun(0, 5, bold),
                StyleRun(12, 17, italic),
            ),
        )

        // Delete "brave "
        val edited = RichTextEngine.applyTextEdit(initial, "Hello world", InlineStyle.Default)

        assertEquals("Hello world", edited.text)
        assertEquals(
            listOf(
                StyleRun(0, 5, bold),
                StyleRun(6, 11, italic),
            ),
            edited.runs,
        )
    }

    @Test
    fun updateStyleInRangeTogglesAndMergesAdjacentRuns() {
        val doc = RichTextDocument(text = "Make this bold")
        val styled = RichTextEngine.updateStyleInRange(doc, 5, 14) { it.copy(bold = true) }

        assertEquals(listOf(StyleRun(5, 14, InlineStyle(bold = true))), styled.runs)
        assertTrue(RichTextEngine.styleInRange(styled, 5, 14).bold)
        assertFalse(RichTextEngine.styleInRange(styled, 0, 14).bold)

        // Unbold the middle word
        val unbolded = RichTextEngine.updateStyleInRange(styled, 5, 10) { it.copy(bold = false) }
        assertEquals(listOf(StyleRun(10, 14, InlineStyle(bold = true))), unbolded.runs)
    }

    @Test
    fun paragraphAlignmentInheritsOnNewlineAndShiftsFollowingParagraphs() {
        val initial = RichTextDocument(
            text = "Title\nBody\nFooter",
            paragraphAlignments = mapOf(
                0 to TextAlignment.CENTER,
                2 to TextAlignment.END,
            ),
        )

        // Press Enter after "Title"
        val edited = RichTextEngine.applyTextEdit(initial, "Title\n\nBody\nFooter", InlineStyle.Default)

        assertEquals(TextAlignment.CENTER, edited.paragraphAlignments[0])
        assertEquals(TextAlignment.CENTER, edited.paragraphAlignments[1])
        assertEquals(null, edited.paragraphAlignments[2])
        assertEquals(TextAlignment.END, edited.paragraphAlignments[3])
    }

    @Test
    fun findAndReplaceAllPreservesSurroundingStyles() {
        val bold = InlineStyle(bold = true)
        val doc = RichTextDocument(
            text = "Cat and cat sat on a CAT mat",
            runs = listOf(StyleRun(0, 3, bold)),
        )

        val matches = RichTextEngine.findMatches(doc.text, "cat", caseSensitive = false)
        assertEquals(3, matches.size)

        val (replaced, count) = RichTextEngine.replaceAll(doc, "cat", "dog", caseSensitive = false)
        assertEquals(3, count)
        assertEquals("dog and dog sat on a dog mat", replaced.text)
        // First replaced "dog" inherits the bold style from "Cat"
        assertEquals(listOf(StyleRun(0, 3, bold)), replaced.runs)
    }

    @Test
    fun htmlRoundTripPreservesInlineStylesAndParagraphAlignment() {
        val original = RichTextDocument(
            text = "Heading\nHello bold & italic world\nRight note",
            runs = listOf(
                StyleRun(0, 7, InlineStyle(bold = true, fontSizeSp = 22)),
                StyleRun(14, 18, InlineStyle(bold = true, colorHex = "#DC2626")),
                StyleRun(21, 27, InlineStyle(italic = true, underline = true)),
            ),
            paragraphAlignments = mapOf(
                0 to TextAlignment.CENTER,
                2 to TextAlignment.END,
            ),
            mode = DocumentMode.RICH_TEXT,
        )

        val html = DocumentSerializer.toHtml(original)
        val parsed = DocumentSerializer.fromHtml(html)

        assertEquals(original.text, parsed.text)
        assertEquals(original.runs, parsed.runs)
        assertEquals(original.paragraphAlignments, parsed.paragraphAlignments)
    }

    @Test
    fun rtfImportExtractsTextAndBasicFormatting() {
        val rtf = """{\rtf1\ansi\deff0{\fonttbl{\f0 Helvetica;}}\qc\b Hello\b0  \i World\i0\par Second line}"""
        val doc = DocumentSerializer.fromRtf(rtf)

        assertEquals("Hello World\nSecond line", doc.text)
        assertEquals(TextAlignment.CENTER, doc.paragraphAlignments[0])
        assertTrue(RichTextEngine.styleInRange(doc, 0, 5).bold)
        assertTrue(RichTextEngine.styleInRange(doc, 6, 11).italic)
    }

    @Test
    fun computeStatsCountsWordsCharactersAndLines() {
        val stats = RichTextEngine.computeStats("Hello world\nSecond   line!")
        assertEquals(4, stats.words)
        assertEquals(26, stats.characters)
        assertEquals(2, stats.lines)
    }

    @Test
    fun rtfImportNeverAllowsInPlaceHtmlOverwrite() {
        val rtf = """{\rtf1\ansi\b Hello\b0}"""
        val result = DocumentSerializer.deserializeWithFormat(rtf, "Notes.rtf")

        assertEquals(SourceFormat.RTF, result.sourceFormat)
        assertEquals(DocumentMode.RICH_TEXT, result.document.mode)
        assertFalse(
            DocumentSerializer.canSaveInPlace(
                fileName = "Notes.rtf",
                uriString = "content://provider/document/Notes.rtf",
                mode = DocumentMode.RICH_TEXT,
            ),
        )
        assertEquals(
            "Notes.html",
            DocumentSerializer.suggestedSaveFileName("Notes.rtf", DocumentMode.RICH_TEXT),
        )
    }

    @Test
    fun canSaveInPlaceMatchesSerializedFormat() {
        val uri = "content://provider/document/1"

        assertTrue(DocumentSerializer.canSaveInPlace("Notes.html", uri, DocumentMode.RICH_TEXT))
        assertTrue(DocumentSerializer.canSaveInPlace("Notes.htm", uri, DocumentMode.RICH_TEXT))
        assertFalse(DocumentSerializer.canSaveInPlace("Notes.rtf", uri, DocumentMode.RICH_TEXT))
        assertFalse(DocumentSerializer.canSaveInPlace("Notes.txt", uri, DocumentMode.RICH_TEXT))
        assertFalse(DocumentSerializer.canSaveInPlace("Notes.html", null, DocumentMode.RICH_TEXT))

        assertTrue(DocumentSerializer.canSaveInPlace("Notes.txt", uri, DocumentMode.PLAIN_TEXT))
        assertTrue(DocumentSerializer.canSaveInPlace("README.md", uri, DocumentMode.PLAIN_TEXT))
        assertFalse(DocumentSerializer.canSaveInPlace("Notes.rtf", uri, DocumentMode.PLAIN_TEXT))
        assertFalse(DocumentSerializer.canSaveInPlace("Notes.html", uri, DocumentMode.PLAIN_TEXT))

        assertEquals("Notes.txt", DocumentSerializer.suggestedSaveFileName("Notes.rtf", DocumentMode.PLAIN_TEXT))
        assertEquals("README.md", DocumentSerializer.suggestedSaveFileName("README.md", DocumentMode.PLAIN_TEXT))
        assertEquals("Notes.html", DocumentSerializer.suggestedSaveFileName("Notes.html", DocumentMode.RICH_TEXT))
    }
}

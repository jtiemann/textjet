package com.textjet.editor.model

import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import com.textjet.editor.ui.theme.ThemePreference

enum class DocumentMode(val label: String, val defaultExtension: String, val mimeType: String) {
    RICH_TEXT("Rich Text", "html", "text/html"),
    PLAIN_TEXT("Plain Text", "txt", "text/plain"),
}

enum class EditorFontFamily(val label: String, val cssValue: String) {
    SANS("Sans", "sans-serif"),
    SERIF("Serif", "serif"),
    MONO("Mono", "monospace");

    fun toComposeFontFamily(): FontFamily = when (this) {
        SANS -> FontFamily.SansSerif
        SERIF -> FontFamily.Serif
        MONO -> FontFamily.Monospace
    }

    companion object {
        fun fromCss(value: String?): EditorFontFamily? = when (value?.trim()?.lowercase()) {
            "serif", "georgia", "times", "times new roman" -> SERIF
            "monospace", "mono", "menlo", "courier", "courier new" -> MONO
            "sans-serif", "sans", "helvetica", "arial", "system-ui" -> SANS
            else -> null
        }
    }
}

enum class TextAlignment(val label: String, val cssValue: String) {
    START("Left", "left"),
    CENTER("Center", "center"),
    END("Right", "right");

    fun toComposeTextAlign(): TextAlign = when (this) {
        START -> TextAlign.Start
        CENTER -> TextAlign.Center
        END -> TextAlign.End
    }

    companion object {
        fun fromCss(value: String?): TextAlignment = when (value?.trim()?.lowercase()) {
            "center" -> CENTER
            "right", "end" -> END
            else -> START
        }
    }
}

data class InlineStyle(
    val bold: Boolean = false,
    val italic: Boolean = false,
    val underline: Boolean = false,
    val strikethrough: Boolean = false,
    val fontSizeSp: Int? = null,
    val fontFamily: EditorFontFamily? = null,
    val colorHex: String? = null,
) {
    val isDefault: Boolean
        get() = !bold && !italic && !underline && !strikethrough &&
            fontSizeSp == null && fontFamily == null && colorHex == null

    companion object {
        val Default = InlineStyle()
    }
}

/**
 * A normalized, non-overlapping styled character range `[start, end)` within a document's text.
 */
data class StyleRun(
    val start: Int,
    val end: Int,
    val style: InlineStyle,
)

data class RichTextDocument(
    val text: String = "",
    val runs: List<StyleRun> = emptyList(),
    val paragraphAlignments: Map<Int, TextAlignment> = emptyMap(),
    val mode: DocumentMode = DocumentMode.RICH_TEXT,
    val defaultFontSizeSp: Int = DEFAULT_FONT_SIZE_SP,
    val defaultFontFamily: EditorFontFamily = EditorFontFamily.SANS,
) {
    companion object {
        const val DEFAULT_FONT_SIZE_SP = 16
        const val MIN_FONT_SIZE_SP = 10
        const val MAX_FONT_SIZE_SP = 48
        val PRESET_FONT_SIZES = listOf(12, 14, 16, 18, 22, 28, 36)
    }
}

data class DocumentStats(
    val words: Int,
    val characters: Int,
    val lines: Int,
)

data class SearchMatch(
    val start: Int,
    val end: Int,
)

data class FindReplaceState(
    val isVisible: Boolean = false,
    val showReplace: Boolean = false,
    val query: String = "",
    val replacement: String = "",
    val caseSensitive: Boolean = false,
    val matches: List<SearchMatch> = emptyList(),
    val currentMatchIndex: Int = -1,
)

enum class PendingAction {
    NEW_DOCUMENT,
    OPEN_DOCUMENT,
}

data class EditorUiState(
    val document: RichTextDocument = RichTextDocument(),
    val documentName: String = "Untitled.html",
    val documentUri: String? = null,
    val isDirty: Boolean = false,
    val selectionStart: Int = 0,
    val selectionEnd: Int = 0,
    val activeStyle: InlineStyle = InlineStyle.Default,
    val activeAlignment: TextAlignment = TextAlignment.START,
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val wordWrap: Boolean = true,
    val themePreference: ThemePreference = ThemePreference.SYSTEM,
    val findReplace: FindReplaceState = FindReplaceState(),
    val stats: DocumentStats = DocumentStats(words = 0, characters = 0, lines = 1),
    val showUnsavedDialogFor: PendingAction? = null,
    val showConvertToPlainDialog: Boolean = false,
    val showDocumentInfoDialog: Boolean = false,
    val statusMessage: String? = null,
)

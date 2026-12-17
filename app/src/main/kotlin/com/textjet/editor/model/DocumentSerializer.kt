package com.textjet.editor.model

enum class SourceFormat {
    PLAIN_TEXT,
    HTML,
    RTF,
}

data class DeserializedDocument(
    val document: RichTextDocument,
    val sourceFormat: SourceFormat,
)

/**
 * Pure-Kotlin serializer for TextJet documents:
 * - Plain Text (.txt, .md, etc.)
 * - Semantic HTML (.html) for Rich Text (interoperable with macOS TextEdit & browsers)
 * - Basic RTF (.rtf) import so documents created in macOS TextEdit can be opened
 * - Compact JSON draft format for local crash/process-death persistence
 */
object DocumentSerializer {

    fun toHtml(document: RichTextDocument): String {
        val sb = StringBuilder()
        sb.append("<!DOCTYPE html>\n<html>\n<head>\n<meta charset=\"utf-8\">\n")
        sb.append(
            "<style>body{font-family:${document.defaultFontFamily.cssValue};" +
                "font-size:${document.defaultFontSizeSp}pt;margin:16px;line-height:1.5;}" +
                "p{margin:0 0 0.4em 0;}</style>\n",
        )
        sb.append("</head>\n<body>\n")

        val text = document.text
        val paragraphs = splitParagraphRanges(text)

        for ((pIdx, range) in paragraphs.withIndex()) {
            val align = document.paragraphAlignments[pIdx] ?: TextAlignment.START
            val alignAttr = if (align != TextAlignment.START) {
                " style=\"text-align:${align.cssValue}\""
            } else {
                ""
            }
            sb.append("<p").append(alignAttr).append(">")
            if (range.first == range.last + 1) {
                sb.append("<br>")
            } else {
                appendParagraphRuns(sb, text, range.first, range.last + 1, document.runs)
            }
            sb.append("</p>\n")
        }

        sb.append("</body>\n</html>")
        return sb.toString()
    }

    private fun splitParagraphRanges(text: String): List<IntRange> {
        if (text.isEmpty()) return listOf(0..-1)
        val ranges = mutableListOf<IntRange>()
        var start = 0
        for (i in text.indices) {
            if (text[i] == '\n') {
                ranges.add(start until i)
                start = i + 1
            }
        }
        ranges.add(start until text.length)
        return ranges
    }

    private fun appendParagraphRuns(
        sb: StringBuilder,
        text: String,
        pStart: Int,
        pEnd: Int,
        runs: List<StyleRun>,
    ) {
        var cursor = pStart
        for (run in runs) {
            if (run.end <= pStart) continue
            if (run.start >= pEnd) break
            val segStart = maxOf(run.start, pStart)
            val segEnd = minOf(run.end, pEnd)
            if (segStart > cursor) {
                sb.append(escapeHtml(text.substring(cursor, segStart)))
            }
            appendStyledSegment(sb, text.substring(segStart, segEnd), run.style)
            cursor = segEnd
        }
        if (cursor < pEnd) {
            sb.append(escapeHtml(text.substring(cursor, pEnd)))
        }
    }

    private fun appendStyledSegment(sb: StringBuilder, segment: String, style: InlineStyle) {
        val cssParts = mutableListOf<String>()
        style.colorHex?.let { cssParts.add("color:$it") }
        style.fontSizeSp?.let { cssParts.add("font-size:${it}pt") }
        style.fontFamily?.let { cssParts.add("font-family:${it.cssValue}") }

        if (cssParts.isNotEmpty()) sb.append("<span style=\"").append(cssParts.joinToString(";")).append("\">")
        if (style.bold) sb.append("<b>")
        if (style.italic) sb.append("<i>")
        if (style.underline) sb.append("<u>")
        if (style.strikethrough) sb.append("<s>")

        sb.append(escapeHtml(segment))

        if (style.strikethrough) sb.append("</s>")
        if (style.underline) sb.append("</u>")
        if (style.italic) sb.append("</i>")
        if (style.bold) sb.append("</b>")
        if (cssParts.isNotEmpty()) sb.append("</span>")
    }

    private fun escapeHtml(raw: String): String {
        val out = StringBuilder(raw.length)
        for (ch in raw) {
            when (ch) {
                '&' -> out.append("&amp;")
                '<' -> out.append("&lt;")
                '>' -> out.append("&gt;")
                '"' -> out.append("&quot;")
                else -> out.append(ch)
            }
        }
        return out.toString()
    }

    private fun unescapeHtmlEntities(raw: String): String {
        if (!raw.contains('&')) return raw
        val out = StringBuilder(raw.length)
        var i = 0
        while (i < raw.length) {
            if (raw[i] == '&') {
                val semi = raw.indexOf(';', i + 1)
                if (semi in (i + 2)..(i + 10)) {
                    val entity = raw.substring(i + 1, semi)
                    val decoded = when {
                        entity == "amp" -> "&"
                        entity == "lt" -> "<"
                        entity == "gt" -> ">"
                        entity == "quot" -> "\""
                        entity == "apos" || entity == "#39" -> "'"
                        entity == "nbsp" -> " "
                        entity.startsWith("#x", ignoreCase = true) ->
                            entity.substring(2).toIntOrNull(16)?.toChar()?.toString()
                        entity.startsWith("#") ->
                            entity.substring(1).toIntOrNull()?.toChar()?.toString()
                        else -> null
                    }
                    if (decoded != null) {
                        out.append(decoded)
                        i = semi + 1
                        continue
                    }
                }
            }
            out.append(raw[i])
            i++
        }
        return out.toString()
    }

    /**
     * Parses HTML into a [RichTextDocument]. Handles TextJet's own HTML output as well as
     * general HTML documents (like those exported by macOS TextEdit).
     */
    fun fromHtml(html: String): RichTextDocument {
        // Extract body if present
        val bodyMatch = Regex("<body[^>]*>([\\s\\S]*?)</body>", RegexOption.IGNORE_CASE).find(html)
        val content = bodyMatch?.groupValues?.get(1) ?: html

        val textBuilder = StringBuilder()
        val runs = mutableListOf<StyleRun>()
        val alignments = mutableMapOf<Int, TextAlignment>()
        val styleStack = ArrayDeque<InlineStyle>()
        styleStack.addLast(InlineStyle.Default)

        var currentParagraphIndex = 0
        var insideParagraph = false
        var hasWrittenParagraph = false
        var paragraphHasContent = false

        var i = 0
        while (i < content.length) {
            if (content[i] == '<') {
                val close = content.indexOf('>', i + 1)
                if (close < 0) break
                val rawTag = content.substring(i + 1, close).trim()
                i = close + 1
                if (rawTag.isEmpty() || rawTag.startsWith("!") || rawTag.startsWith("?")) continue

                val isClosing = rawTag.startsWith("/")
                val selfClosing = rawTag.endsWith("/")
                val tagBody = rawTag.removePrefix("/").removeSuffix("/").trim()
                val tagName = tagBody.substringBefore(' ').substringBefore('\t').substringBefore('\n').lowercase()
                val attrs = if (tagBody.contains(' ')) tagBody.substringAfter(' ') else ""

                when (tagName) {
                    "style", "script", "head", "title" -> {
                        if (!isClosing && !selfClosing) {
                            val endTag = Regex("</$tagName\\s*>", RegexOption.IGNORE_CASE).find(content, i)
                            if (endTag != null) i = endTag.range.last + 1
                        }
                    }
                    "p", "div", "h1", "h2", "h3", "li" -> {
                        if (!isClosing) {
                            if (hasWrittenParagraph) {
                                textBuilder.append('\n')
                                currentParagraphIndex++
                            }
                            hasWrittenParagraph = true
                            insideParagraph = true
                            paragraphHasContent = false

                            val align = extractCssProp(attrs, "text-align")?.let { TextAlignment.fromCss(it) }
                            if (align != null && align != TextAlignment.START) {
                                alignments[currentParagraphIndex] = align
                            }
                            if (tagName.startsWith("h")) {
                                val size = when (tagName) {
                                    "h1" -> 28
                                    "h2" -> 22
                                    else -> 18
                                }
                                styleStack.addLast(styleStack.last().copy(bold = true, fontSizeSp = size))
                            }
                        } else {
                            if (tagName.startsWith("h") && styleStack.size > 1) {
                                styleStack.removeLast()
                            }
                            insideParagraph = false
                        }
                    }
                    "br" -> {
                        if (!insideParagraph || paragraphHasContent) {
                            textBuilder.append('\n')
                            currentParagraphIndex++
                        }
                    }
                    "b", "strong" -> {
                        if (!isClosing) styleStack.addLast(styleStack.last().copy(bold = true))
                        else if (styleStack.size > 1) styleStack.removeLast()
                    }
                    "i", "em" -> {
                        if (!isClosing) styleStack.addLast(styleStack.last().copy(italic = true))
                        else if (styleStack.size > 1) styleStack.removeLast()
                    }
                    "u" -> {
                        if (!isClosing) styleStack.addLast(styleStack.last().copy(underline = true))
                        else if (styleStack.size > 1) styleStack.removeLast()
                    }
                    "s", "strike", "del" -> {
                        if (!isClosing) styleStack.addLast(styleStack.last().copy(strikethrough = true))
                        else if (styleStack.size > 1) styleStack.removeLast()
                    }
                    "span", "font" -> {
                        if (!isClosing && !selfClosing) {
                            var next = styleStack.last()
                            extractCssProp(attrs, "color")?.let { color ->
                                if (color.startsWith("#")) next = next.copy(colorHex = color.uppercase())
                            }
                            extractCssProp(attrs, "font-size")?.let { sizeStr ->
                                val num = Regex("(\\d+)").find(sizeStr)?.groupValues?.get(1)?.toIntOrNull()
                                if (num != null) {
                                    next = next.copy(
                                        fontSizeSp = num.coerceIn(
                                            RichTextDocument.MIN_FONT_SIZE_SP,
                                            RichTextDocument.MAX_FONT_SIZE_SP,
                                        ),
                                    )
                                }
                            }
                            extractCssProp(attrs, "font-family")?.let { fam ->
                                EditorFontFamily.fromCss(fam)?.let { next = next.copy(fontFamily = it) }
                            }
                            extractCssProp(attrs, "font-weight")?.let { weight ->
                                if (weight.contains("bold", true) || (weight.toIntOrNull() ?: 0) >= 600) {
                                    next = next.copy(bold = true)
                                }
                            }
                            extractCssProp(attrs, "font-style")?.let { fs ->
                                if (fs.contains("italic", true)) next = next.copy(italic = true)
                            }
                            extractCssProp(attrs, "text-decoration")?.let { td ->
                                if (td.contains("underline", true)) next = next.copy(underline = true)
                                if (td.contains("line-through", true)) next = next.copy(strikethrough = true)
                            }
                            styleStack.addLast(next)
                        } else if (isClosing && styleStack.size > 1) {
                            styleStack.removeLast()
                        }
                    }
                }
            } else {
                val nextTag = content.indexOf('<', i).let { if (it < 0) content.length else it }
                val rawChunk = content.substring(i, nextTag)
                i = nextTag

                // Ignore indentation newlines between block tags
                val decoded = unescapeHtmlEntities(rawChunk)
                val cleaned = if (!insideParagraph) decoded.replace("\r", "").replace("\n", "") else decoded.replace("\r", "")
                if (cleaned.isNotEmpty()) {
                    val startOffset = textBuilder.length
                    textBuilder.append(cleaned)
                    paragraphHasContent = true
                    val style = styleStack.last()
                    if (!style.isDefault) {
                        runs.add(StyleRun(startOffset, textBuilder.length, style))
                    }
                }
            }
        }

        val finalText = textBuilder.toString()
        return RichTextDocument(
            text = finalText,
            runs = RichTextEngine.normalizeRuns(runs, finalText.length),
            paragraphAlignments = alignments,
            mode = DocumentMode.RICH_TEXT,
        )
    }

    private fun extractCssProp(attrs: String, property: String): String? {
        val styleMatch = Regex("style\\s*=\\s*\"([^\"]*)\"", RegexOption.IGNORE_CASE).find(attrs)
            ?: Regex("style\\s*=\\s*'([^']*)'", RegexOption.IGNORE_CASE).find(attrs)
            ?: return null
        val styleBody = styleMatch.groupValues[1]
        for (decl in styleBody.split(';')) {
            val parts = decl.split(':', limit = 2)
            if (parts.size == 2 && parts[0].trim().equals(property, ignoreCase = true)) {
                return parts[1].trim()
            }
        }
        return null
    }

    /**
     * Lightweight RTF reader so basic macOS TextEdit `.rtf` files open cleanly with
     * bold, italic, underline, strikethrough, and paragraph alignment preserved.
     */
    fun fromRtf(rtf: String): RichTextDocument {
        val textBuilder = StringBuilder()
        val runs = mutableListOf<StyleRun>()
        val alignments = mutableMapOf<Int, TextAlignment>()

        data class RtfState(
            val style: InlineStyle = InlineStyle.Default,
            val skipGroup: Boolean = false,
        )

        val stack = ArrayDeque<RtfState>()
        stack.addLast(RtfState())
        var paragraphIndex = 0
        var i = 0

        val skipDestinations = setOf(
            "fonttbl", "colortbl", "stylesheet", "info", "pict", "header", "footer", "expandedcolortbl",
        )

        while (i < rtf.length) {
            val ch = rtf[i]
            when (ch) {
                '{' -> {
                    stack.addLast(stack.last())
                    i++
                }
                '}' -> {
                    if (stack.size > 1) stack.removeLast()
                    i++
                }
                '\r', '\n' -> i++
                '\\' -> {
                    i++
                    if (i >= rtf.length) break
                    val next = rtf[i]
                    when (next) {
                        '\\', '{', '}' -> {
                            if (!stack.last().skipGroup) {
                                appendRtfChar(textBuilder, runs, next, stack.last().style)
                            }
                            i++
                        }
                        '*' -> {
                            stack[stack.lastIndex] = stack.last().copy(skipGroup = true)
                            i++
                        }
                        '\'' -> {
                            // Hex-encoded char \'hh
                            if (i + 2 < rtf.length) {
                                val code = rtf.substring(i + 1, i + 3).toIntOrNull(16)
                                if (code != null && !stack.last().skipGroup) {
                                    appendRtfChar(textBuilder, runs, code.toChar(), stack.last().style)
                                }
                                i += 3
                            } else {
                                i++
                            }
                        }
                        '\n', '\r' -> {
                            if (!stack.last().skipGroup) {
                                textBuilder.append('\n')
                                paragraphIndex++
                            }
                            i++
                        }
                        else -> {
                            val wordStart = i
                            while (i < rtf.length && rtf[i].isLetter()) i++
                            val word = rtf.substring(wordStart, i)
                            val paramStart = i
                            if (i < rtf.length && (rtf[i] == '-' || rtf[i].isDigit())) {
                                i++
                                while (i < rtf.length && rtf[i].isDigit()) i++
                            }
                            val param = rtf.substring(paramStart, i).toIntOrNull()
                            if (i < rtf.length && rtf[i] == ' ') i++

                            if (word in skipDestinations) {
                                stack[stack.lastIndex] = stack.last().copy(skipGroup = true)
                            } else if (!stack.last().skipGroup) {
                                val cur = stack.last()
                                when (word) {
                                    "par", "line" -> {
                                        textBuilder.append('\n')
                                        paragraphIndex++
                                    }
                                    "tab" -> appendRtfChar(textBuilder, runs, '\t', cur.style)
                                    "b" -> stack[stack.lastIndex] = cur.copy(style = cur.style.copy(bold = param != 0))
                                    "i" -> stack[stack.lastIndex] = cur.copy(style = cur.style.copy(italic = param != 0))
                                    "ul" -> stack[stack.lastIndex] = cur.copy(style = cur.style.copy(underline = param != 0))
                                    "ulnone" -> stack[stack.lastIndex] = cur.copy(style = cur.style.copy(underline = false))
                                    "strike" -> stack[stack.lastIndex] = cur.copy(style = cur.style.copy(strikethrough = param != 0))
                                    "plain" -> stack[stack.lastIndex] = cur.copy(style = InlineStyle.Default)
                                    "fs" -> if (param != null) {
                                        val pt = (param / 2).coerceIn(
                                            RichTextDocument.MIN_FONT_SIZE_SP,
                                            RichTextDocument.MAX_FONT_SIZE_SP,
                                        )
                                        stack[stack.lastIndex] = cur.copy(style = cur.style.copy(fontSizeSp = pt))
                                    }
                                    "qc" -> alignments[paragraphIndex] = TextAlignment.CENTER
                                    "qr" -> alignments[paragraphIndex] = TextAlignment.END
                                    "ql" -> alignments.remove(paragraphIndex)
                                    "u" -> if (param != null) {
                                        val charCode = if (param < 0) param + 65536 else param
                                        appendRtfChar(textBuilder, runs, charCode.toChar(), cur.style)
                                    }
                                }
                            }
                        }
                    }
                }
                else -> {
                    if (!stack.last().skipGroup) {
                        appendRtfChar(textBuilder, runs, ch, stack.last().style)
                    }
                    i++
                }
            }
        }

        val finalText = textBuilder.toString().trimEnd('\n')
        return RichTextDocument(
            text = finalText,
            runs = RichTextEngine.normalizeRuns(runs, finalText.length),
            paragraphAlignments = alignments,
            mode = DocumentMode.RICH_TEXT,
        )
    }

    private fun appendRtfChar(
        sb: StringBuilder,
        runs: MutableList<StyleRun>,
        ch: Char,
        style: InlineStyle,
    ) {
        val start = sb.length
        sb.append(ch)
        if (!style.isDefault) {
            runs.add(StyleRun(start, start + 1, style))
        }
    }

    /**
     * Loads any opened file content into a [DeserializedDocument] with its detected [SourceFormat].
     */
    fun deserializeWithFormat(content: String, fileName: String?): DeserializedDocument {
        val trimmed = content.trimStart()
        return when {
            isRtfFileName(fileName) || trimmed.startsWith("{\\rtf") ->
                DeserializedDocument(fromRtf(content), SourceFormat.RTF)
            isHtmlFileName(fileName) ||
                trimmed.startsWith("<!DOCTYPE html", ignoreCase = true) ||
                trimmed.startsWith("<html", ignoreCase = true) ->
                DeserializedDocument(fromHtml(content), SourceFormat.HTML)
            else -> DeserializedDocument(
                RichTextDocument(
                    text = content.replace("\r\n", "\n"),
                    mode = DocumentMode.PLAIN_TEXT,
                ),
                SourceFormat.PLAIN_TEXT,
            )
        }
    }

    /**
     * Loads any opened file content into a [RichTextDocument] based on file extension or sniffing.
     */
    fun deserialize(content: String, fileName: String?): RichTextDocument =
        deserializeWithFormat(content, fileName).document

    fun isRtfFileName(fileName: String?): Boolean {
        val ext = fileName?.substringAfterLast('.', "")?.lowercase()
        return ext == "rtf"
    }

    fun isHtmlFileName(fileName: String?): Boolean {
        val ext = fileName?.substringAfterLast('.', "")?.lowercase()
        return ext == "html" || ext == "htm"
    }

    /**
     * Returns true only when overwriting [uriString] in place is guaranteed to match the
     * serialized output format of [mode]. In particular, imported `.rtf` files are never
     * overwritten with HTML or plain text.
     */
    fun canSaveInPlace(fileName: String, uriString: String?, mode: DocumentMode): Boolean {
        if (uriString.isNullOrBlank()) return false
        return when (mode) {
            DocumentMode.RICH_TEXT -> isHtmlFileName(fileName)
            DocumentMode.PLAIN_TEXT -> !isRtfFileName(fileName) && !isHtmlFileName(fileName)
        }
    }

    /**
     * Computes a safe filename for Save As that matches the serialized output format of [mode].
     */
    fun suggestedSaveFileName(fileName: String, mode: DocumentMode): String {
        val trimmed = fileName.trim().ifEmpty { "Untitled.${mode.defaultExtension}" }
        val base = trimmed.substringBeforeLast('.', trimmed).ifEmpty { "Untitled" }
        return when (mode) {
            DocumentMode.RICH_TEXT -> if (isHtmlFileName(trimmed)) trimmed else "$base.${mode.defaultExtension}"
            DocumentMode.PLAIN_TEXT -> {
                if (isRtfFileName(trimmed) || isHtmlFileName(trimmed) || !trimmed.contains('.')) {
                    "$base.${mode.defaultExtension}"
                } else {
                    trimmed
                }
            }
        }
    }

    fun serialize(document: RichTextDocument): String = when (document.mode) {
        DocumentMode.PLAIN_TEXT -> document.text
        DocumentMode.RICH_TEXT -> toHtml(document)
    }
}

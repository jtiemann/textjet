package com.textjet.editor.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import com.textjet.editor.model.DocumentMode
import com.textjet.editor.model.DocumentSerializer
import com.textjet.editor.model.EditorFontFamily
import com.textjet.editor.model.InlineStyle
import com.textjet.editor.model.RichTextDocument
import com.textjet.editor.model.SourceFormat
import com.textjet.editor.model.StyleRun
import com.textjet.editor.model.TextAlignment
import com.textjet.editor.ui.theme.ThemePreference
import java.io.File
import org.json.JSONArray
import org.json.JSONObject

data class LoadedFile(
    val document: RichTextDocument,
    val displayName: String,
    val uriString: String,
    val sourceFormat: SourceFormat,
)

data class SavedDraft(
    val document: RichTextDocument,
    val documentName: String,
    val documentUri: String?,
    val isDirty: Boolean,
    val wordWrap: Boolean,
    val themePreference: ThemePreference,
)

class DocumentStorage(private val context: Context) {

    private val draftFile: File
        get() = File(context.filesDir, "textjet_draft.json")

    fun readDocument(uri: Uri): Result<LoadedFile> = runCatching {
        runCatching {
            context.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            )
        }
        val displayName = resolveDisplayName(uri) ?: "Document.txt"
        val rawText = context.contentResolver.openInputStream(uri)?.use { stream ->
            stream.bufferedReader(Charsets.UTF_8).readText()
        } ?: error("Unable to open file for reading.")

        val deserialized = DocumentSerializer.deserializeWithFormat(rawText, displayName)
        LoadedFile(
            document = deserialized.document,
            displayName = displayName,
            uriString = uri.toString(),
            sourceFormat = deserialized.sourceFormat,
        )
    }

    fun writeDocument(uri: Uri, document: RichTextDocument): Result<String> = runCatching {
        runCatching {
            context.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            )
        }
        val serialized = DocumentSerializer.serialize(document)
        context.contentResolver.openOutputStream(uri, "wt")?.use { stream ->
            stream.write(serialized.toByteArray(Charsets.UTF_8))
            stream.flush()
        } ?: error("Unable to open file for writing.")

        resolveDisplayName(uri) ?: "Document.${document.mode.defaultExtension}"
    }

    fun resolveDisplayName(uri: Uri): String? {
        if (uri.scheme == "content") {
            runCatching {
                context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                    ?.use { cursor ->
                        if (cursor.moveToFirst()) {
                            val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                            if (idx >= 0) return cursor.getString(idx)
                        }
                    }
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/')
    }

    fun saveDraft(draft: SavedDraft) {
        runCatching {
            val root = JSONObject().apply {
                put("documentName", draft.documentName)
                put("documentUri", draft.documentUri ?: JSONObject.NULL)
                put("isDirty", draft.isDirty)
                put("wordWrap", draft.wordWrap)
                put("themePreference", draft.themePreference.name)
                put("text", draft.document.text)
                put("mode", draft.document.mode.name)
                put("defaultFontSizeSp", draft.document.defaultFontSizeSp)
                put("defaultFontFamily", draft.document.defaultFontFamily.name)

                val runsArray = JSONArray()
                for (run in draft.document.runs) {
                    runsArray.put(
                        JSONObject().apply {
                            put("s", run.start)
                            put("e", run.end)
                            put("b", run.style.bold)
                            put("i", run.style.italic)
                            put("u", run.style.underline)
                            put("st", run.style.strikethrough)
                            run.style.fontSizeSp?.let { put("fs", it) }
                            run.style.fontFamily?.let { put("ff", it.name) }
                            run.style.colorHex?.let { put("c", it) }
                        },
                    )
                }
                put("runs", runsArray)

                val alignObj = JSONObject()
                for ((idx, align) in draft.document.paragraphAlignments) {
                    alignObj.put(idx.toString(), align.name)
                }
                put("alignments", alignObj)
            }
            draftFile.writeText(root.toString(), Charsets.UTF_8)
        }
    }

    fun loadDraft(): SavedDraft? = runCatching {
        if (!draftFile.exists()) return null
        val root = JSONObject(draftFile.readText(Charsets.UTF_8))

        val mode = runCatching { DocumentMode.valueOf(root.optString("mode")) }
            .getOrDefault(DocumentMode.RICH_TEXT)
        val defaultFontFamily = runCatching { EditorFontFamily.valueOf(root.optString("defaultFontFamily")) }
            .getOrDefault(EditorFontFamily.SANS)
        val themePref = runCatching { ThemePreference.valueOf(root.optString("themePreference")) }
            .getOrDefault(ThemePreference.SYSTEM)

        val runsArray = root.optJSONArray("runs") ?: JSONArray()
        val runs = buildList {
            for (idx in 0 until runsArray.length()) {
                val obj = runsArray.getJSONObject(idx)
                add(
                    StyleRun(
                        start = obj.getInt("s"),
                        end = obj.getInt("e"),
                        style = InlineStyle(
                            bold = obj.optBoolean("b", false),
                            italic = obj.optBoolean("i", false),
                            underline = obj.optBoolean("u", false),
                            strikethrough = obj.optBoolean("st", false),
                            fontSizeSp = if (obj.has("fs")) obj.getInt("fs") else null,
                            fontFamily = if (obj.has("ff")) {
                                runCatching { EditorFontFamily.valueOf(obj.getString("ff")) }.getOrNull()
                            } else {
                                null
                            },
                            colorHex = if (obj.has("c")) obj.getString("c") else null,
                        ),
                    ),
                )
            }
        }

        val alignments = mutableMapOf<Int, TextAlignment>()
        val alignObj = root.optJSONObject("alignments")
        if (alignObj != null) {
            val keys = alignObj.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val pIdx = key.toIntOrNull() ?: continue
                runCatching { TextAlignment.valueOf(alignObj.getString(key)) }.getOrNull()?.let {
                    alignments[pIdx] = it
                }
            }
        }

        val doc = RichTextDocument(
            text = root.optString("text", ""),
            runs = runs,
            paragraphAlignments = alignments,
            mode = mode,
            defaultFontSizeSp = root.optInt("defaultFontSizeSp", RichTextDocument.DEFAULT_FONT_SIZE_SP),
            defaultFontFamily = defaultFontFamily,
        )

        val rawName = root.optString("documentName", "Untitled.${mode.defaultExtension}")
        val uriRaw = if (root.isNull("documentUri")) null else root.optString("documentUri").ifBlank { null }
        val safeUri = if (DocumentSerializer.canSaveInPlace(rawName, uriRaw, mode)) uriRaw else null
        val safeName = if (safeUri == null && DocumentSerializer.isRtfFileName(rawName)) {
            DocumentSerializer.suggestedSaveFileName(rawName, mode)
        } else {
            rawName
        }

        SavedDraft(
            document = doc,
            documentName = safeName,
            documentUri = safeUri,
            isDirty = root.optBoolean("isDirty", false),
            wordWrap = root.optBoolean("wordWrap", true),
            themePreference = themePref,
        )
    }.getOrNull()
}

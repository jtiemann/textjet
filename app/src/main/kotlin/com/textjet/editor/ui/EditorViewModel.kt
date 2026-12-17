package com.textjet.editor.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.textjet.editor.data.DocumentStorage
import com.textjet.editor.data.SavedDraft
import com.textjet.editor.model.DocumentMode
import com.textjet.editor.model.DocumentSerializer
import com.textjet.editor.model.EditorFontFamily
import com.textjet.editor.model.EditorUiState
import com.textjet.editor.model.FindReplaceState
import com.textjet.editor.model.InlineStyle
import com.textjet.editor.model.PendingAction
import com.textjet.editor.model.RichTextDocument
import com.textjet.editor.model.RichTextEngine
import com.textjet.editor.model.SourceFormat
import com.textjet.editor.model.TextAlignment
import com.textjet.editor.ui.theme.ThemePreference
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class HistoryEntry(
    val document: RichTextDocument,
    val selectionStart: Int,
    val selectionEnd: Int,
    val timestampMs: Long,
)

class EditorViewModel(application: Application) : AndroidViewModel(application) {

    private val storage = DocumentStorage(application.applicationContext)

    private val _uiState = MutableStateFlow(EditorUiState())
    val uiState: StateFlow<EditorUiState> = _uiState.asStateFlow()

    private val undoStack = ArrayDeque<HistoryEntry>()
    private val redoStack = ArrayDeque<HistoryEntry>()
    private var lastTypingEditMs = 0L
    private var draftSaveJob: Job? = null

    init {
        viewModelScope.launch(Dispatchers.IO) {
            val saved = storage.loadDraft()
            if (saved != null) {
                val endPos = saved.document.text.length
                val style = RichTextEngine.styleAtCursor(saved.document, endPos)
                val alignment = RichTextEngine.alignmentAt(saved.document, endPos)
                val stats = RichTextEngine.computeStats(saved.document.text)
                _uiState.value = EditorUiState(
                    document = saved.document,
                    documentName = saved.documentName,
                    documentUri = saved.documentUri,
                    isDirty = saved.isDirty,
                    selectionStart = endPos,
                    selectionEnd = endPos,
                    activeStyle = style,
                    activeAlignment = alignment,
                    wordWrap = saved.wordWrap,
                    themePreference = saved.themePreference,
                    stats = stats,
                )
            }
        }
    }

    fun onEditorValueChange(newText: String, newSelectionStart: Int, newSelectionEnd: Int) {
        val current = _uiState.value
        val clampedStart = newSelectionStart.coerceIn(0, newText.length)
        val clampedEnd = newSelectionEnd.coerceIn(0, newText.length)

        if (newText == current.document.text) {
            // Selection/cursor moved without modifying text
            if (clampedStart == current.selectionStart && clampedEnd == current.selectionEnd) return
            val updatedStyle = RichTextEngine.styleInRange(current.document, clampedStart, clampedEnd)
            val updatedAlignment = RichTextEngine.alignmentAt(current.document, clampedStart)
            _uiState.update {
                it.copy(
                    selectionStart = clampedStart,
                    selectionEnd = clampedEnd,
                    activeStyle = updatedStyle,
                    activeAlignment = updatedAlignment,
                )
            }
            return
        }

        // Text actually changed — decide whether to coalesce undo snapshot
        val now = System.currentTimeMillis()
        val lengthDelta = kotlin.math.abs(newText.length - current.document.text.length)
        val isSingleNonBoundaryChar = lengthDelta == 1 &&
            !isWordBoundaryEdit(current.document.text, newText)
        val shouldCoalesce = isSingleNonBoundaryChar &&
            undoStack.isNotEmpty() &&
            (now - lastTypingEditMs) < UNDO_COALESCE_MS

        if (!shouldCoalesce) {
            pushUndoSnapshot(current, now)
        }
        lastTypingEditMs = now

        val updatedDoc = RichTextEngine.applyTextEdit(
            document = current.document,
            newText = newText,
            typingStyle = current.activeStyle,
        )
        val updatedAlignment = RichTextEngine.alignmentAt(updatedDoc, clampedStart)
        val updatedFind = recomputeFindState(current.findReplace, newText)

        _uiState.update {
            it.copy(
                document = updatedDoc,
                isDirty = true,
                selectionStart = clampedStart,
                selectionEnd = clampedEnd,
                activeAlignment = updatedAlignment,
                canUndo = undoStack.isNotEmpty(),
                canRedo = redoStack.isNotEmpty(),
                findReplace = updatedFind,
                stats = RichTextEngine.computeStats(newText),
            )
        }
        scheduleDraftSave()
    }

    private fun isWordBoundaryEdit(oldText: String, newText: String): Boolean {
        val addedOrRemoved = if (newText.length > oldText.length) {
            // Find the single inserted character
            var i = 0
            while (i < oldText.length && oldText[i] == newText[i]) i++
            newText.getOrNull(i)
        } else {
            var i = 0
            while (i < newText.length && oldText[i] == newText[i]) i++
            oldText.getOrNull(i)
        }
        return addedOrRemoved == ' ' || addedOrRemoved == '\n' || addedOrRemoved == '\t'
    }

    private fun pushUndoSnapshot(state: EditorUiState, timestampMs: Long = System.currentTimeMillis()) {
        undoStack.addLast(
            HistoryEntry(
                document = state.document,
                selectionStart = state.selectionStart,
                selectionEnd = state.selectionEnd,
                timestampMs = timestampMs,
            ),
        )
        while (undoStack.size > MAX_UNDO_HISTORY) {
            undoStack.removeFirst()
        }
        redoStack.clear()
    }

    fun undo() {
        val previous = undoStack.removeLastOrNull() ?: return
        val current = _uiState.value
        redoStack.addLast(
            HistoryEntry(
                document = current.document,
                selectionStart = current.selectionStart,
                selectionEnd = current.selectionEnd,
                timestampMs = System.currentTimeMillis(),
            ),
        )
        lastTypingEditMs = 0L
        applyHistoryEntry(previous)
    }

    fun redo() {
        val next = redoStack.removeLastOrNull() ?: return
        val current = _uiState.value
        undoStack.addLast(
            HistoryEntry(
                document = current.document,
                selectionStart = current.selectionStart,
                selectionEnd = current.selectionEnd,
                timestampMs = System.currentTimeMillis(),
            ),
        )
        lastTypingEditMs = 0L
        applyHistoryEntry(next)
    }

    private fun applyHistoryEntry(entry: HistoryEntry) {
        val selStart = entry.selectionStart.coerceIn(0, entry.document.text.length)
        val selEnd = entry.selectionEnd.coerceIn(0, entry.document.text.length)
        _uiState.update { state ->
            state.copy(
                document = entry.document,
                isDirty = true,
                selectionStart = selStart,
                selectionEnd = selEnd,
                activeStyle = RichTextEngine.styleInRange(entry.document, selStart, selEnd),
                activeAlignment = RichTextEngine.alignmentAt(entry.document, selStart),
                canUndo = undoStack.isNotEmpty(),
                canRedo = redoStack.isNotEmpty(),
                findReplace = recomputeFindState(state.findReplace, entry.document.text),
                stats = RichTextEngine.computeStats(entry.document.text),
            )
        }
        scheduleDraftSave()
    }

    // --- Rich Text Formatting Actions ---

    fun toggleBold() = applyStyleMutation { it.copy(bold = !it.bold) }
    fun toggleItalic() = applyStyleMutation { it.copy(italic = !it.italic) }
    fun toggleUnderline() = applyStyleMutation { it.copy(underline = !it.underline) }
    fun toggleStrikethrough() = applyStyleMutation { it.copy(strikethrough = !it.strikethrough) }

    fun setFontFamily(family: EditorFontFamily) {
        val current = _uiState.value
        if (current.document.mode == DocumentMode.PLAIN_TEXT) {
            _uiState.update {
                it.copy(document = it.document.copy(defaultFontFamily = family))
            }
            scheduleDraftSave()
            return
        }
        val target = if (family == current.document.defaultFontFamily) null else family
        applyStyleMutation { it.copy(fontFamily = target) }
    }

    fun setFontSize(sizeSp: Int) {
        val clamped = sizeSp.coerceIn(RichTextDocument.MIN_FONT_SIZE_SP, RichTextDocument.MAX_FONT_SIZE_SP)
        val current = _uiState.value
        if (current.document.mode == DocumentMode.PLAIN_TEXT) {
            _uiState.update {
                it.copy(document = it.document.copy(defaultFontSizeSp = clamped))
            }
            scheduleDraftSave()
            return
        }
        val target = if (clamped == current.document.defaultFontSizeSp) null else clamped
        applyStyleMutation { it.copy(fontSizeSp = target) }
    }

    fun adjustFontSize(deltaSp: Int) {
        val current = _uiState.value
        val base = current.activeStyle.fontSizeSp ?: current.document.defaultFontSizeSp
        setFontSize(base + deltaSp)
    }

    fun setTextColor(colorHex: String?) {
        if (_uiState.value.document.mode == DocumentMode.PLAIN_TEXT) return
        applyStyleMutation { it.copy(colorHex = colorHex) }
    }

    private fun applyStyleMutation(transform: (InlineStyle) -> InlineStyle) {
        val current = _uiState.value
        if (current.document.mode == DocumentMode.PLAIN_TEXT) return

        val lo = minOf(current.selectionStart, current.selectionEnd)
        val hi = maxOf(current.selectionStart, current.selectionEnd)

        if (lo == hi) {
            // Collapsed cursor: update active typing style for upcoming keystrokes
            _uiState.update { it.copy(activeStyle = transform(it.activeStyle)) }
            return
        }

        // Range selected: compute target toggle based on activeStyle across the selection
        val targetStyle = transform(current.activeStyle)
        pushUndoSnapshot(current)
        lastTypingEditMs = 0L

        val updatedDoc = RichTextEngine.updateStyleInRange(
            document = current.document,
            start = lo,
            end = hi,
        ) { existing ->
            existing.copy(
                bold = if (targetStyle.bold != current.activeStyle.bold) targetStyle.bold else existing.bold,
                italic = if (targetStyle.italic != current.activeStyle.italic) targetStyle.italic else existing.italic,
                underline = if (targetStyle.underline != current.activeStyle.underline) targetStyle.underline else existing.underline,
                strikethrough = if (targetStyle.strikethrough != current.activeStyle.strikethrough) {
                    targetStyle.strikethrough
                } else {
                    existing.strikethrough
                },
                fontSizeSp = if (targetStyle.fontSizeSp != current.activeStyle.fontSizeSp) {
                    targetStyle.fontSizeSp
                } else {
                    existing.fontSizeSp
                },
                fontFamily = if (targetStyle.fontFamily != current.activeStyle.fontFamily) {
                    targetStyle.fontFamily
                } else {
                    existing.fontFamily
                },
                colorHex = if (targetStyle.colorHex != current.activeStyle.colorHex) {
                    targetStyle.colorHex
                } else {
                    existing.colorHex
                },
            )
        }

        _uiState.update {
            it.copy(
                document = updatedDoc,
                isDirty = true,
                activeStyle = RichTextEngine.styleInRange(updatedDoc, lo, hi),
                canUndo = undoStack.isNotEmpty(),
                canRedo = redoStack.isNotEmpty(),
            )
        }
        scheduleDraftSave()
    }

    fun setAlignment(alignment: TextAlignment) {
        val current = _uiState.value
        if (current.document.mode == DocumentMode.PLAIN_TEXT) return
        pushUndoSnapshot(current)
        lastTypingEditMs = 0L

        val updatedDoc = RichTextEngine.setAlignmentForSelection(
            document = current.document,
            start = current.selectionStart,
            end = current.selectionEnd,
            alignment = alignment,
        )
        _uiState.update {
            it.copy(
                document = updatedDoc,
                isDirty = true,
                activeAlignment = alignment,
                canUndo = undoStack.isNotEmpty(),
                canRedo = redoStack.isNotEmpty(),
            )
        }
        scheduleDraftSave()
    }

    // --- Plain Text / Rich Text Mode Toggle (TextEdit signature feature) ---

    fun requestToggleDocumentMode() {
        val current = _uiState.value
        if (current.document.mode == DocumentMode.RICH_TEXT) {
            val hasFormatting = current.document.runs.isNotEmpty() || current.document.paragraphAlignments.isNotEmpty()
            if (hasFormatting) {
                _uiState.update { it.copy(showConvertToPlainDialog = true) }
            } else {
                convertToPlainText()
            }
        } else {
            convertToRichText()
        }
    }

    fun dismissConvertToPlainDialog() {
        _uiState.update { it.copy(showConvertToPlainDialog = false) }
    }

    fun convertToPlainText() {
        val current = _uiState.value
        pushUndoSnapshot(current)
        lastTypingEditMs = 0L

        val updatedDoc = current.document.copy(
            mode = DocumentMode.PLAIN_TEXT,
            runs = emptyList(),
            paragraphAlignments = emptyMap(),
            defaultFontFamily = EditorFontFamily.MONO,
        )
        val updatedName = swapExtension(current.documentName, DocumentMode.PLAIN_TEXT.defaultExtension)
        _uiState.update {
            it.copy(
                document = updatedDoc,
                documentName = updatedName,
                documentUri = if (updatedName != current.documentName) null else current.documentUri,
                isDirty = true,
                activeStyle = InlineStyle.Default,
                activeAlignment = TextAlignment.START,
                canUndo = undoStack.isNotEmpty(),
                canRedo = redoStack.isNotEmpty(),
                showConvertToPlainDialog = false,
                statusMessage = "Converted to Plain Text",
            )
        }
        scheduleDraftSave()
    }

    private fun convertToRichText() {
        val current = _uiState.value
        pushUndoSnapshot(current)
        lastTypingEditMs = 0L

        val updatedDoc = current.document.copy(
            mode = DocumentMode.RICH_TEXT,
            defaultFontFamily = EditorFontFamily.SANS,
        )
        val updatedName = swapExtension(current.documentName, DocumentMode.RICH_TEXT.defaultExtension)
        _uiState.update {
            it.copy(
                document = updatedDoc,
                documentName = updatedName,
                documentUri = if (updatedName != current.documentName) null else current.documentUri,
                isDirty = true,
                canUndo = undoStack.isNotEmpty(),
                canRedo = redoStack.isNotEmpty(),
                statusMessage = "Converted to Rich Text",
            )
        }
        scheduleDraftSave()
    }

    private fun swapExtension(name: String, newExt: String): String {
        val base = name.substringBeforeLast('.', name)
        return "$base.$newExt"
    }

    // --- Find & Replace ---

    fun toggleFindBar() {
        _uiState.update { state ->
            val opening = !state.findReplace.isVisible
            val nextFind = if (opening) {
                recomputeFindState(state.findReplace.copy(isVisible = true), state.document.text)
            } else {
                state.findReplace.copy(isVisible = false, showReplace = false)
            }
            state.copy(findReplace = nextFind)
        }
    }

    fun toggleReplaceRow() {
        _uiState.update { state ->
            state.copy(findReplace = state.findReplace.copy(showReplace = !state.findReplace.showReplace))
        }
    }

    fun updateFindQuery(query: String) {
        _uiState.update { state ->
            val updated = recomputeFindState(state.findReplace.copy(query = query), state.document.text)
            val match = updated.matches.getOrNull(updated.currentMatchIndex)
            state.copy(
                findReplace = updated,
                selectionStart = match?.start ?: state.selectionStart,
                selectionEnd = match?.end ?: state.selectionEnd,
            )
        }
    }

    fun updateReplacement(replacement: String) {
        _uiState.update { state ->
            state.copy(findReplace = state.findReplace.copy(replacement = replacement))
        }
    }

    fun toggleCaseSensitive() {
        _uiState.update { state ->
            val toggled = !state.findReplace.caseSensitive
            val updated = recomputeFindState(state.findReplace.copy(caseSensitive = toggled), state.document.text)
            state.copy(findReplace = updated)
        }
    }

    fun findNext() {
        stepMatch(delta = 1)
    }

    fun findPrevious() {
        stepMatch(delta = -1)
    }

    private fun stepMatch(delta: Int) {
        _uiState.update { state ->
            val matches = state.findReplace.matches
            if (matches.isEmpty()) return@update state
            val currentIdx = state.findReplace.currentMatchIndex
            val nextIdx = if (currentIdx < 0) {
                if (delta >= 0) 0 else matches.lastIndex
            } else {
                (currentIdx + delta + matches.size) % matches.size
            }
            val match = matches[nextIdx]
            state.copy(
                findReplace = state.findReplace.copy(currentMatchIndex = nextIdx),
                selectionStart = match.start,
                selectionEnd = match.end,
            )
        }
    }

    fun replaceCurrent() {
        val current = _uiState.value
        val matches = current.findReplace.matches
        val idx = current.findReplace.currentMatchIndex
        if (matches.isEmpty() || idx !in matches.indices) return

        val match = matches[idx]
        pushUndoSnapshot(current)
        lastTypingEditMs = 0L

        val replacement = current.findReplace.replacement
        val updatedDoc = RichTextEngine.replaceMatch(current.document, match, replacement)
        val newCursor = (match.start + replacement.length).coerceIn(0, updatedDoc.text.length)
        val updatedFind = recomputeFindState(current.findReplace, updatedDoc.text, preferredStart = newCursor)
        val nextMatch = updatedFind.matches.getOrNull(updatedFind.currentMatchIndex)

        _uiState.update {
            it.copy(
                document = updatedDoc,
                isDirty = true,
                selectionStart = nextMatch?.start ?: newCursor,
                selectionEnd = nextMatch?.end ?: newCursor,
                canUndo = undoStack.isNotEmpty(),
                canRedo = redoStack.isNotEmpty(),
                findReplace = updatedFind,
                stats = RichTextEngine.computeStats(updatedDoc.text),
            )
        }
        scheduleDraftSave()
    }

    fun replaceAll() {
        val current = _uiState.value
        val query = current.findReplace.query
        if (query.isEmpty()) return

        val (updatedDoc, count) = RichTextEngine.replaceAll(
            document = current.document,
            query = query,
            replacement = current.findReplace.replacement,
            caseSensitive = current.findReplace.caseSensitive,
        )
        if (count == 0) return

        pushUndoSnapshot(current)
        lastTypingEditMs = 0L
        val clampedCursor = current.selectionStart.coerceIn(0, updatedDoc.text.length)
        val updatedFind = recomputeFindState(current.findReplace, updatedDoc.text)

        _uiState.update {
            it.copy(
                document = updatedDoc,
                isDirty = true,
                selectionStart = clampedCursor,
                selectionEnd = clampedCursor,
                canUndo = undoStack.isNotEmpty(),
                canRedo = redoStack.isNotEmpty(),
                findReplace = updatedFind,
                stats = RichTextEngine.computeStats(updatedDoc.text),
                statusMessage = "Replaced $count ${if (count == 1) "occurrence" else "occurrences"}",
            )
        }
        scheduleDraftSave()
    }

    private fun recomputeFindState(
        findState: FindReplaceState,
        text: String,
        preferredStart: Int = -1,
    ): FindReplaceState {
        if (!findState.isVisible || findState.query.isEmpty()) {
            return findState.copy(matches = emptyList(), currentMatchIndex = -1)
        }
        val matches = RichTextEngine.findMatches(text, findState.query, findState.caseSensitive)
        if (matches.isEmpty()) {
            return findState.copy(matches = emptyList(), currentMatchIndex = -1)
        }
        val nextIdx = when {
            preferredStart >= 0 -> matches.indexOfFirst { it.start >= preferredStart }.takeIf { it >= 0 } ?: 0
            findState.currentMatchIndex in matches.indices -> findState.currentMatchIndex
            else -> 0
        }
        return findState.copy(matches = matches, currentMatchIndex = nextIdx)
    }

    // --- File Operations ---

    fun requestNewDocument() {
        if (_uiState.value.isDirty && _uiState.value.document.text.isNotEmpty()) {
            _uiState.update { it.copy(showUnsavedDialogFor = PendingAction.NEW_DOCUMENT) }
        } else {
            createNewDocument()
        }
    }

    fun requestOpenDocument(onProceed: () -> Unit) {
        if (_uiState.value.isDirty && _uiState.value.document.text.isNotEmpty()) {
            _uiState.update { it.copy(showUnsavedDialogFor = PendingAction.OPEN_DOCUMENT) }
        } else {
            onProceed()
        }
    }

    fun dismissUnsavedDialog() {
        _uiState.update { it.copy(showUnsavedDialogFor = null) }
    }

    fun createNewDocument() {
        val currentMode = _uiState.value.document.mode
        val defaultFamily = if (currentMode == DocumentMode.PLAIN_TEXT) {
            EditorFontFamily.MONO
        } else {
            EditorFontFamily.SANS
        }
        undoStack.clear()
        redoStack.clear()
        lastTypingEditMs = 0L

        _uiState.update { state ->
            state.copy(
                document = RichTextDocument(mode = currentMode, defaultFontFamily = defaultFamily),
                documentName = "Untitled.${currentMode.defaultExtension}",
                documentUri = null,
                isDirty = false,
                selectionStart = 0,
                selectionEnd = 0,
                activeStyle = InlineStyle.Default,
                activeAlignment = TextAlignment.START,
                canUndo = false,
                canRedo = false,
                findReplace = FindReplaceState(),
                stats = RichTextEngine.computeStats(""),
                showUnsavedDialogFor = null,
                statusMessage = "New document",
            )
        }
        scheduleDraftSave()
    }

    fun openFromUri(uri: Uri) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { storage.readDocument(uri) }
            result.onSuccess { loaded ->
                undoStack.clear()
                redoStack.clear()
                lastTypingEditMs = 0L

                val doc = loaded.document
                val importedFromRtf = loaded.sourceFormat == SourceFormat.RTF
                val targetName = if (importedFromRtf) {
                    DocumentSerializer.suggestedSaveFileName(loaded.displayName, doc.mode)
                } else {
                    loaded.displayName
                }
                val targetUri = if (
                    !importedFromRtf &&
                    DocumentSerializer.canSaveInPlace(targetName, loaded.uriString, doc.mode)
                ) {
                    loaded.uriString
                } else {
                    null
                }
                val message = if (importedFromRtf) {
                    "Imported ${loaded.displayName} (Save will create a new .html file)"
                } else {
                    "Opened ${loaded.displayName}"
                }

                _uiState.update { state ->
                    state.copy(
                        document = doc,
                        documentName = targetName,
                        documentUri = targetUri,
                        isDirty = false,
                        selectionStart = 0,
                        selectionEnd = 0,
                        activeStyle = RichTextEngine.styleAtCursor(doc, 0),
                        activeAlignment = RichTextEngine.alignmentAt(doc, 0),
                        canUndo = false,
                        canRedo = false,
                        findReplace = FindReplaceState(),
                        stats = RichTextEngine.computeStats(doc.text),
                        showUnsavedDialogFor = null,
                        statusMessage = message,
                    )
                }
                scheduleDraftSave()
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        showUnsavedDialogFor = null,
                        statusMessage = "Couldn't open file: ${err.message ?: "unknown error"}",
                    )
                }
            }
        }
    }

    fun loadSharedText(text: String) {
        undoStack.clear()
        redoStack.clear()
        lastTypingEditMs = 0L
        val doc = RichTextDocument(text = text, mode = DocumentMode.RICH_TEXT)
        _uiState.update { state ->
            state.copy(
                document = doc,
                documentName = "Shared Note.html",
                documentUri = null,
                isDirty = true,
                selectionStart = text.length,
                selectionEnd = text.length,
                activeStyle = InlineStyle.Default,
                activeAlignment = TextAlignment.START,
                canUndo = false,
                canRedo = false,
                stats = RichTextEngine.computeStats(text),
                statusMessage = "Loaded shared text",
            )
        }
        scheduleDraftSave()
    }

    fun canSaveInPlace(): Boolean {
        val state = _uiState.value
        return DocumentSerializer.canSaveInPlace(
            fileName = state.documentName,
            uriString = state.documentUri,
            mode = state.document.mode,
        )
    }

    fun suggestedSaveFileName(): String {
        val state = _uiState.value
        return DocumentSerializer.suggestedSaveFileName(state.documentName, state.document.mode)
    }

    fun saveToExistingUri(onNeedSaveAs: () -> Unit) {
        val uriString = _uiState.value.documentUri
        if (!canSaveInPlace() || uriString.isNullOrBlank()) {
            onNeedSaveAs()
            return
        }
        saveToUri(Uri.parse(uriString))
    }

    fun saveToUri(uri: Uri, afterSave: (() -> Unit)? = null) {
        val docSnapshot = _uiState.value.document
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { storage.writeDocument(uri, docSnapshot) }
            result.onSuccess { savedName ->
                _uiState.update {
                    it.copy(
                        documentName = savedName,
                        documentUri = uri.toString(),
                        isDirty = false,
                        showUnsavedDialogFor = null,
                        statusMessage = "Saved $savedName",
                    )
                }
                scheduleDraftSave()
                afterSave?.invoke()
            }.onFailure { err ->
                _uiState.update {
                    it.copy(statusMessage = "Save failed: ${err.message ?: "unknown error"}")
                }
            }
        }
    }

    // --- Settings & Document Info ---

    fun toggleWordWrap() {
        _uiState.update { it.copy(wordWrap = !it.wordWrap) }
        scheduleDraftSave()
    }

    fun setThemePreference(preference: ThemePreference) {
        _uiState.update { it.copy(themePreference = preference) }
        scheduleDraftSave()
    }

    fun openDocumentInfoDialog() {
        _uiState.update { it.copy(showDocumentInfoDialog = true) }
    }

    fun dismissDocumentInfoDialog() {
        _uiState.update { it.copy(showDocumentInfoDialog = false) }
    }

    fun renameDocument(newName: String) {
        val trimmed = newName.trim()
        if (trimmed.isEmpty()) return
        val mode = _uiState.value.document.mode
        val finalName = DocumentSerializer.suggestedSaveFileName(trimmed, mode)
        _uiState.update { state ->
            val keepUri = DocumentSerializer.canSaveInPlace(finalName, state.documentUri, mode)
            state.copy(
                documentName = finalName,
                documentUri = if (keepUri) state.documentUri else null,
                showDocumentInfoDialog = false,
            )
        }
        scheduleDraftSave()
    }

    fun clearStatusMessage() {
        _uiState.update { it.copy(statusMessage = null) }
    }

    private fun scheduleDraftSave() {
        draftSaveJob?.cancel()
        draftSaveJob = viewModelScope.launch(Dispatchers.IO) {
            delay(DRAFT_DEBOUNCE_MS)
            val s = _uiState.value
            storage.saveDraft(
                SavedDraft(
                    document = s.document,
                    documentName = s.documentName,
                    documentUri = s.documentUri,
                    isDirty = s.isDirty,
                    wordWrap = s.wordWrap,
                    themePreference = s.themePreference,
                ),
            )
        }
    }

    companion object {
        private const val MAX_UNDO_HISTORY = 100
        private const val UNDO_COALESCE_MS = 700L
        private const val DRAFT_DEBOUNCE_MS = 350L
    }
}

package com.textjet.editor.ui

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.textjet.editor.model.DocumentMode
import com.textjet.editor.model.DocumentStats
import com.textjet.editor.model.EditorFontFamily
import com.textjet.editor.model.EditorUiState
import com.textjet.editor.model.FindReplaceState
import com.textjet.editor.model.InlineStyle
import com.textjet.editor.model.PendingAction
import com.textjet.editor.model.RichTextDocument
import com.textjet.editor.model.RichTextEngine
import com.textjet.editor.model.SearchMatch
import com.textjet.editor.model.StyleRun
import com.textjet.editor.model.TextAlignment
import com.textjet.editor.ui.components.ConvertToPlainTextDialog
import com.textjet.editor.ui.components.DocumentInfoDialog
import com.textjet.editor.ui.components.EditorStatusBar
import com.textjet.editor.ui.components.EditorTopBar
import com.textjet.editor.ui.components.FindReplaceBar
import com.textjet.editor.ui.components.FormatToolbar
import com.textjet.editor.ui.components.UnsavedChangesDialog
import com.textjet.editor.ui.theme.SearchCurrentHighlightDark
import com.textjet.editor.ui.theme.SearchCurrentHighlightLight
import com.textjet.editor.ui.theme.SearchMatchHighlightDark
import com.textjet.editor.ui.theme.SearchMatchHighlightLight
import com.textjet.editor.ui.theme.TextJetTheme
import com.textjet.editor.ui.theme.ThemePreference

@Composable
fun TextJetEditorRoute(
    viewModel: EditorViewModel,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current

    var postSaveAction by remember { mutableStateOf<PendingAction?>(null) }

    val openDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri: Uri? ->
        if (uri != null) {
            viewModel.openFromUri(uri)
        }
    }

    val launchOpenPicker = {
        openDocumentLauncher.launch(
            arrayOf("text/*", "application/rtf", "application/octet-stream"),
        )
    }

    val handleCreateDocumentResult: (Uri?) -> Unit = { uri ->
        val nextAction = postSaveAction
        postSaveAction = null
        if (uri != null) {
            viewModel.saveToUri(uri) {
                when (nextAction) {
                    PendingAction.NEW_DOCUMENT -> viewModel.createNewDocument()
                    PendingAction.OPEN_DOCUMENT -> launchOpenPicker()
                    null -> Unit
                }
            }
        }
    }

    val createHtmlDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument(DocumentMode.RICH_TEXT.mimeType),
        onResult = handleCreateDocumentResult,
    )

    val createPlainTextDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument(DocumentMode.PLAIN_TEXT.mimeType),
        onResult = handleCreateDocumentResult,
    )

    val launchSaveAs: (PendingAction?) -> Unit = { followUp ->
        postSaveAction = followUp
        val suggestedName = viewModel.suggestedSaveFileName()
        when (uiState.document.mode) {
            DocumentMode.RICH_TEXT -> createHtmlDocumentLauncher.launch(suggestedName)
            DocumentMode.PLAIN_TEXT -> createPlainTextDocumentLauncher.launch(suggestedName)
        }
    }

    val saveOrSaveAs: (PendingAction?) -> Unit = { followUp ->
        val existingUri = uiState.documentUri
        if (!viewModel.canSaveInPlace() || existingUri.isNullOrBlank()) {
            launchSaveAs(followUp)
        } else {
            viewModel.saveToUri(Uri.parse(existingUri)) {
                when (followUp) {
                    PendingAction.NEW_DOCUMENT -> viewModel.createNewDocument()
                    PendingAction.OPEN_DOCUMENT -> launchOpenPicker()
                    null -> Unit
                }
            }
        }
    }

    TextJetTheme(themePreference = uiState.themePreference) {
        EditorScreen(
            uiState = uiState,
            onEditorValueChange = viewModel::onEditorValueChange,
            onTitleClick = viewModel::openDocumentInfoDialog,
            onUndo = viewModel::undo,
            onRedo = viewModel::redo,
            onToggleFind = viewModel::toggleFindBar,
            onNewDocument = viewModel::requestNewDocument,
            onOpenDocument = { viewModel.requestOpenDocument(onProceed = launchOpenPicker) },
            onSave = { saveOrSaveAs(null) },
            onSaveAs = { launchSaveAs(null) },
            onToggleMode = viewModel::requestToggleDocumentMode,
            onToggleWordWrap = viewModel::toggleWordWrap,
            onCycleTheme = {
                val next = when (uiState.themePreference) {
                    ThemePreference.SYSTEM -> ThemePreference.LIGHT
                    ThemePreference.LIGHT -> ThemePreference.DARK
                    ThemePreference.DARK -> ThemePreference.SYSTEM
                }
                viewModel.setThemePreference(next)
            },
            onShare = {
                val sendIntent = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_SUBJECT, uiState.documentName)
                    putExtra(Intent.EXTRA_TEXT, uiState.document.text)
                }
                context.startActivity(Intent.createChooser(sendIntent, "Share ${uiState.documentName}"))
            },
            onToggleBold = viewModel::toggleBold,
            onToggleItalic = viewModel::toggleItalic,
            onToggleUnderline = viewModel::toggleUnderline,
            onToggleStrikethrough = viewModel::toggleStrikethrough,
            onSelectFontFamily = viewModel::setFontFamily,
            onSelectFontSize = viewModel::setFontSize,
            onAdjustFontSize = viewModel::adjustFontSize,
            onSelectColor = viewModel::setTextColor,
            onSelectAlignment = viewModel::setAlignment,
            onFindQueryChange = viewModel::updateFindQuery,
            onReplacementChange = viewModel::updateReplacement,
            onToggleReplace = viewModel::toggleReplaceRow,
            onToggleCaseSensitive = viewModel::toggleCaseSensitive,
            onFindPrevious = viewModel::findPrevious,
            onFindNext = viewModel::findNext,
            onReplaceCurrent = viewModel::replaceCurrent,
            onReplaceAll = viewModel::replaceAll,
            onCloseFind = viewModel::toggleFindBar,
            onUnsavedSave = {
                val action = uiState.showUnsavedDialogFor
                viewModel.dismissUnsavedDialog()
                saveOrSaveAs(action)
            },
            onUnsavedDiscard = {
                val action = uiState.showUnsavedDialogFor
                viewModel.dismissUnsavedDialog()
                when (action) {
                    PendingAction.NEW_DOCUMENT -> viewModel.createNewDocument()
                    PendingAction.OPEN_DOCUMENT -> launchOpenPicker()
                    null -> Unit
                }
            },
            onUnsavedCancel = viewModel::dismissUnsavedDialog,
            onConfirmConvertPlain = viewModel::convertToPlainText,
            onCancelConvertPlain = viewModel::dismissConvertToPlainDialog,
            onRenameDocument = viewModel::renameDocument,
            onDismissInfo = viewModel::dismissDocumentInfoDialog,
            onStatusMessageShown = viewModel::clearStatusMessage,
            modifier = modifier,
        )
    }
}

@Composable
fun EditorScreen(
    uiState: EditorUiState,
    onEditorValueChange: (String, Int, Int) -> Unit,
    onTitleClick: () -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onToggleFind: () -> Unit,
    onNewDocument: () -> Unit,
    onOpenDocument: () -> Unit,
    onSave: () -> Unit,
    onSaveAs: () -> Unit,
    onToggleMode: () -> Unit,
    onToggleWordWrap: () -> Unit,
    onCycleTheme: () -> Unit,
    onShare: () -> Unit,
    onToggleBold: () -> Unit,
    onToggleItalic: () -> Unit,
    onToggleUnderline: () -> Unit,
    onToggleStrikethrough: () -> Unit,
    onSelectFontFamily: (EditorFontFamily) -> Unit,
    onSelectFontSize: (Int) -> Unit,
    onAdjustFontSize: (Int) -> Unit,
    onSelectColor: (String?) -> Unit,
    onSelectAlignment: (TextAlignment) -> Unit,
    onFindQueryChange: (String) -> Unit,
    onReplacementChange: (String) -> Unit,
    onToggleReplace: () -> Unit,
    onToggleCaseSensitive: () -> Unit,
    onFindPrevious: () -> Unit,
    onFindNext: () -> Unit,
    onReplaceCurrent: () -> Unit,
    onReplaceAll: () -> Unit,
    onCloseFind: () -> Unit,
    onUnsavedSave: () -> Unit,
    onUnsavedDiscard: () -> Unit,
    onUnsavedCancel: () -> Unit,
    onConfirmConvertPlain: () -> Unit,
    onCancelConvertPlain: () -> Unit,
    onRenameDocument: (String) -> Unit,
    onDismissInfo: () -> Unit,
    onStatusMessageShown: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val snackbarHostState = remember { SnackbarHostState() }
    val darkTheme = when (uiState.themePreference) {
        ThemePreference.SYSTEM -> isSystemInDarkTheme()
        ThemePreference.LIGHT -> false
        ThemePreference.DARK -> true
    }

    LaunchedEffect(uiState.statusMessage) {
        val msg = uiState.statusMessage
        if (msg != null) {
            snackbarHostState.showSnackbar(msg)
            onStatusMessageShown()
        }
    }

    val annotatedText = remember(uiState.document) {
        RichTextEngine.toAnnotatedString(uiState.document)
    }

    var composition by remember { mutableStateOf<TextRange?>(null) }
    val safeStart = uiState.selectionStart.coerceIn(0, annotatedText.length)
    val safeEnd = uiState.selectionEnd.coerceIn(0, annotatedText.length)
    val safeComposition = composition?.takeIf { it.start >= 0 && it.end <= annotatedText.length }

    val textFieldValue = TextFieldValue(
        annotatedString = annotatedText,
        selection = TextRange(safeStart, safeEnd),
        composition = safeComposition,
    )

    val matchHighlightColor = if (darkTheme) SearchMatchHighlightDark else SearchMatchHighlightLight
    val currentMatchHighlightColor = if (darkTheme) SearchCurrentHighlightDark else SearchCurrentHighlightLight
    val searchTransformation = remember(
        uiState.findReplace.isVisible,
        uiState.findReplace.matches,
        uiState.findReplace.currentMatchIndex,
        matchHighlightColor,
        currentMatchHighlightColor,
    ) {
        if (uiState.findReplace.isVisible && uiState.findReplace.matches.isNotEmpty()) {
            SearchHighlightTransformation(
                matches = uiState.findReplace.matches,
                currentIndex = uiState.findReplace.currentMatchIndex,
                matchColor = matchHighlightColor,
                currentMatchColor = currentMatchHighlightColor,
            )
        } else {
            VisualTransformation.None
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .imePadding(),
    ) {
        EditorTopBar(
            documentName = uiState.documentName,
            documentMode = uiState.document.mode,
            isDirty = uiState.isDirty,
            canUndo = uiState.canUndo,
            canRedo = uiState.canRedo,
            isFindVisible = uiState.findReplace.isVisible,
            wordWrap = uiState.wordWrap,
            themePreference = uiState.themePreference,
            onTitleClick = onTitleClick,
            onUndo = onUndo,
            onRedo = onRedo,
            onToggleFind = onToggleFind,
            onNewDocument = onNewDocument,
            onOpenDocument = onOpenDocument,
            onSave = onSave,
            onSaveAs = onSaveAs,
            onToggleMode = onToggleMode,
            onToggleWordWrap = onToggleWordWrap,
            onCycleTheme = onCycleTheme,
            onShare = onShare,
        )

        AnimatedVisibility(
            visible = uiState.document.mode == DocumentMode.RICH_TEXT,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut(),
        ) {
            FormatToolbar(
                activeStyle = uiState.activeStyle,
                defaultFontFamily = uiState.document.defaultFontFamily,
                defaultFontSizeSp = uiState.document.defaultFontSizeSp,
                activeAlignment = uiState.activeAlignment,
                onToggleBold = onToggleBold,
                onToggleItalic = onToggleItalic,
                onToggleUnderline = onToggleUnderline,
                onToggleStrikethrough = onToggleStrikethrough,
                onSelectFontFamily = onSelectFontFamily,
                onSelectFontSize = onSelectFontSize,
                onAdjustFontSize = onAdjustFontSize,
                onSelectColor = onSelectColor,
                onSelectAlignment = onSelectAlignment,
            )
        }

        AnimatedVisibility(
            visible = uiState.findReplace.isVisible,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut(),
        ) {
            FindReplaceBar(
                state = uiState.findReplace,
                onQueryChange = onFindQueryChange,
                onReplacementChange = onReplacementChange,
                onToggleReplace = onToggleReplace,
                onToggleCaseSensitive = onToggleCaseSensitive,
                onPrevious = onFindPrevious,
                onNext = onFindNext,
                onReplaceCurrent = onReplaceCurrent,
                onReplaceAll = onReplaceAll,
                onClose = onCloseFind,
            )
        }

        // Main paper document canvas
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.background),
        ) {
            val verticalScroll = rememberScrollState()
            val horizontalScroll = rememberScrollState()
            val baseFontSize = uiState.document.defaultFontSizeSp.sp
            val baseLineHeight = (uiState.document.defaultFontSizeSp * 1.52f).sp
            val baseTextStyle = TextStyle(
                color = MaterialTheme.colorScheme.onBackground,
                fontSize = baseFontSize,
                lineHeight = baseLineHeight,
                fontFamily = uiState.document.defaultFontFamily.toComposeFontFamily(),
            )

            val editorModifier = if (uiState.wordWrap) {
                Modifier
                    .fillMaxSize()
                    .verticalScroll(verticalScroll)
                    .padding(horizontal = 20.dp, vertical = 18.dp)
            } else {
                Modifier
                    .fillMaxSize()
                    .verticalScroll(verticalScroll)
                    .horizontalScroll(horizontalScroll)
                    .widthIn(min = 2400.dp)
                    .padding(horizontal = 20.dp, vertical = 18.dp)
            }

            BasicTextField(
                value = textFieldValue,
                onValueChange = { updated ->
                    composition = updated.composition
                    onEditorValueChange(
                        updated.text,
                        updated.selection.start,
                        updated.selection.end,
                    )
                },
                textStyle = baseTextStyle,
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                visualTransformation = searchTransformation,
                modifier = editorModifier,
                decorationBox = { innerTextField ->
                    Box(modifier = Modifier.fillMaxSize()) {
                        if (uiState.document.text.isEmpty()) {
                            Text(
                                text = if (uiState.document.mode == DocumentMode.RICH_TEXT) {
                                    "Start typing…"
                                } else {
                                    "Plain text document…"
                                },
                                style = baseTextStyle.copy(
                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f),
                                ),
                            )
                        }
                        innerTextField()
                    }
                },
            )

            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 8.dp),
            )
        }

        EditorStatusBar(
            mode = uiState.document.mode,
            stats = uiState.stats,
            isDirty = uiState.isDirty,
            onToggleMode = onToggleMode,
            onSaveClick = onSave,
        )
    }

    if (uiState.showUnsavedDialogFor != null) {
        UnsavedChangesDialog(
            documentName = uiState.documentName,
            onSave = onUnsavedSave,
            onDiscard = onUnsavedDiscard,
            onCancel = onUnsavedCancel,
        )
    }

    if (uiState.showConvertToPlainDialog) {
        ConvertToPlainTextDialog(
            onConfirm = onConfirmConvertPlain,
            onCancel = onCancelConvertPlain,
        )
    }

    if (uiState.showDocumentInfoDialog) {
        DocumentInfoDialog(
            currentName = uiState.documentName,
            mode = uiState.document.mode,
            stats = uiState.stats,
            isLinkedToFile = !uiState.documentUri.isNullOrBlank(),
            onRename = onRenameDocument,
            onDismiss = onDismissInfo,
        )
    }
}

private class SearchHighlightTransformation(
    private val matches: List<SearchMatch>,
    private val currentIndex: Int,
    private val matchColor: Color,
    private val currentMatchColor: Color,
) : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        val highlighted = buildAnnotatedString {
            append(text)
            matches.forEachIndexed { idx, match ->
                val s = match.start.coerceIn(0, text.length)
                val e = match.end.coerceIn(0, text.length)
                if (s < e) {
                    addStyle(
                        SpanStyle(
                            background = if (idx == currentIndex) currentMatchColor else matchColor,
                        ),
                        s,
                        e,
                    )
                }
            }
        }
        return TransformedText(highlighted, OffsetMapping.Identity)
    }
}

@Preview(name = "Rich Text Light", showBackground = true, showSystemUi = true)
@Composable
private fun EditorScreenRichLightPreview() {
    val sampleText = "Project Notes\n\nTextJet brings the calm simplicity of macOS TextEdit to Android.\n\nSwitch between Rich Text and Plain Text anytime."
    val doc = RichTextDocument(
        text = sampleText,
        runs = listOf(
            StyleRun(0, 13, InlineStyle(bold = true, fontSizeSp = 22)),
            StyleRun(15, 22, InlineStyle(bold = true, colorHex = "#2563EB")),
            StyleRun(51, 65, InlineStyle(italic = true)),
        ),
        mode = DocumentMode.RICH_TEXT,
    )
    TextJetTheme(themePreference = ThemePreference.LIGHT) {
        EditorScreen(
            uiState = EditorUiState(
                document = doc,
                documentName = "Notes.html",
                isDirty = true,
                activeStyle = InlineStyle(bold = true),
                canUndo = true,
                stats = RichTextEngine.computeStats(sampleText),
            ),
            onEditorValueChange = { _, _, _ -> },
            onTitleClick = {},
            onUndo = {},
            onRedo = {},
            onToggleFind = {},
            onNewDocument = {},
            onOpenDocument = {},
            onSave = {},
            onSaveAs = {},
            onToggleMode = {},
            onToggleWordWrap = {},
            onCycleTheme = {},
            onShare = {},
            onToggleBold = {},
            onToggleItalic = {},
            onToggleUnderline = {},
            onToggleStrikethrough = {},
            onSelectFontFamily = {},
            onSelectFontSize = {},
            onAdjustFontSize = {},
            onSelectColor = {},
            onSelectAlignment = {},
            onFindQueryChange = {},
            onReplacementChange = {},
            onToggleReplace = {},
            onToggleCaseSensitive = {},
            onFindPrevious = {},
            onFindNext = {},
            onReplaceCurrent = {},
            onReplaceAll = {},
            onCloseFind = {},
            onUnsavedSave = {},
            onUnsavedDiscard = {},
            onUnsavedCancel = {},
            onConfirmConvertPlain = {},
            onCancelConvertPlain = {},
            onRenameDocument = {},
            onDismissInfo = {},
            onStatusMessageShown = {},
        )
    }
}

@Preview(name = "Plain Text Dark + Find", showBackground = true, showSystemUi = true)
@Composable
private fun EditorScreenPlainDarkPreview() {
    val sampleText = "# README\n\nSimple plain text mode with monospace font and live Find & Replace.\n\nPress Find to search across the whole file."
    val matches = RichTextEngine.findMatches(sampleText, "Find", caseSensitive = false)
    TextJetTheme(themePreference = ThemePreference.DARK) {
        EditorScreen(
            uiState = EditorUiState(
                document = RichTextDocument(
                    text = sampleText,
                    mode = DocumentMode.PLAIN_TEXT,
                    defaultFontFamily = EditorFontFamily.MONO,
                ),
                documentName = "README.txt",
                isDirty = false,
                themePreference = ThemePreference.DARK,
                findReplace = FindReplaceState(
                    isVisible = true,
                    showReplace = true,
                    query = "Find",
                    replacement = "Search",
                    matches = matches,
                    currentMatchIndex = 0,
                ),
                stats = DocumentStats(words = 22, characters = sampleText.length, lines = 5),
            ),
            onEditorValueChange = { _, _, _ -> },
            onTitleClick = {},
            onUndo = {},
            onRedo = {},
            onToggleFind = {},
            onNewDocument = {},
            onOpenDocument = {},
            onSave = {},
            onSaveAs = {},
            onToggleMode = {},
            onToggleWordWrap = {},
            onCycleTheme = {},
            onShare = {},
            onToggleBold = {},
            onToggleItalic = {},
            onToggleUnderline = {},
            onToggleStrikethrough = {},
            onSelectFontFamily = {},
            onSelectFontSize = {},
            onAdjustFontSize = {},
            onSelectColor = {},
            onSelectAlignment = {},
            onFindQueryChange = {},
            onReplacementChange = {},
            onToggleReplace = {},
            onToggleCaseSensitive = {},
            onFindPrevious = {},
            onFindNext = {},
            onReplaceCurrent = {},
            onReplaceAll = {},
            onCloseFind = {},
            onUnsavedSave = {},
            onUnsavedDiscard = {},
            onUnsavedCancel = {},
            onConfirmConvertPlain = {},
            onCancelConvertPlain = {},
            onRenameDocument = {},
            onDismissInfo = {},
            onStatusMessageShown = {},
        )
    }
}

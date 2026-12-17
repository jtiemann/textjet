package com.textjet.editor.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.FormatAlignLeft
import androidx.compose.material.icons.automirrored.rounded.FormatAlignRight
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.FormatAlignCenter
import androidx.compose.material.icons.rounded.FormatBold
import androidx.compose.material.icons.rounded.FormatItalic
import androidx.compose.material.icons.rounded.FormatStrikethrough
import androidx.compose.material.icons.rounded.FormatUnderlined
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.textjet.editor.model.EditorFontFamily
import com.textjet.editor.model.InlineStyle
import com.textjet.editor.model.RichTextDocument
import com.textjet.editor.model.RichTextEngine
import com.textjet.editor.model.TextAlignment
import com.textjet.editor.ui.theme.EditorTextColors

@Composable
fun FormatToolbar(
    activeStyle: InlineStyle,
    defaultFontFamily: EditorFontFamily,
    defaultFontSizeSp: Int,
    activeAlignment: TextAlignment,
    onToggleBold: () -> Unit,
    onToggleItalic: () -> Unit,
    onToggleUnderline: () -> Unit,
    onToggleStrikethrough: () -> Unit,
    onSelectFontFamily: (EditorFontFamily) -> Unit,
    onSelectFontSize: (Int) -> Unit,
    onAdjustFontSize: (Int) -> Unit,
    onSelectColor: (String?) -> Unit,
    onSelectAlignment: (TextAlignment) -> Unit,
    modifier: Modifier = Modifier,
) {
    val currentFamily = activeStyle.fontFamily ?: defaultFontFamily
    val currentSize = activeStyle.fontSizeSp ?: defaultFontSizeSp

    var fontMenuOpen by remember { mutableStateOf(false) }
    var sizeMenuOpen by remember { mutableStateOf(false) }
    var colorMenuOpen by remember { mutableStateOf(false) }

    Surface(
        modifier = modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surface,
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                // Font Family selector (Sans / Serif / Mono)
                Box {
                    ToolbarPill(
                        onClick = { fontMenuOpen = true },
                        contentDescription = "Font family ${currentFamily.label}",
                    ) {
                        Text(
                            text = currentFamily.label,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Icon(
                            imageVector = Icons.Rounded.ArrowDropDown,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    DropdownMenu(
                        expanded = fontMenuOpen,
                        onDismissRequest = { fontMenuOpen = false },
                        containerColor = MaterialTheme.colorScheme.surface,
                    ) {
                        EditorFontFamily.entries.forEach { family ->
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = family.label,
                                        fontFamily = family.toComposeFontFamily(),
                                    )
                                },
                                onClick = {
                                    fontMenuOpen = false
                                    onSelectFontFamily(family)
                                },
                            )
                        }
                    }
                }

                // Font Size stepper + preset menu
                Row(
                    modifier = Modifier
                        .height(32.dp)
                        .clip(RoundedCornerShape(7.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .clickable(onClick = { onAdjustFontSize(-2) })
                            .semantics { contentDescription = "Decrease font size" },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Remove,
                            contentDescription = null,
                            modifier = Modifier.size(15.dp),
                            tint = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                    Box {
                        Box(
                            modifier = Modifier
                                .height(32.dp)
                                .clickable(onClick = { sizeMenuOpen = true })
                                .padding(horizontal = 4.dp)
                                .semantics { contentDescription = "Font size $currentSize pt" },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "$currentSize",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                        DropdownMenu(
                            expanded = sizeMenuOpen,
                            onDismissRequest = { sizeMenuOpen = false },
                            containerColor = MaterialTheme.colorScheme.surface,
                        ) {
                            RichTextDocument.PRESET_FONT_SIZES.forEach { size ->
                                DropdownMenuItem(
                                    text = { Text("${size} pt") },
                                    onClick = {
                                        sizeMenuOpen = false
                                        onSelectFontSize(size)
                                    },
                                )
                            }
                        }
                    }
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .clickable(onClick = { onAdjustFontSize(2) })
                            .semantics { contentDescription = "Increase font size" },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = null,
                            modifier = Modifier.size(15.dp),
                            tint = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }

                ToolbarDivider()

                // Inline style buttons: B, I, U, S
                FormatToggleButton(
                    icon = Icons.Rounded.FormatBold,
                    contentDescription = "Bold",
                    active = activeStyle.bold,
                    onClick = onToggleBold,
                )
                FormatToggleButton(
                    icon = Icons.Rounded.FormatItalic,
                    contentDescription = "Italic",
                    active = activeStyle.italic,
                    onClick = onToggleItalic,
                )
                FormatToggleButton(
                    icon = Icons.Rounded.FormatUnderlined,
                    contentDescription = "Underline",
                    active = activeStyle.underline,
                    onClick = onToggleUnderline,
                )
                FormatToggleButton(
                    icon = Icons.Rounded.FormatStrikethrough,
                    contentDescription = "Strikethrough",
                    active = activeStyle.strikethrough,
                    onClick = onToggleStrikethrough,
                )

                // Text Color swatch picker
                Box {
                    val swatchColor = activeStyle.colorHex?.let { RichTextEngine.parseHexColor(it) }
                        ?: MaterialTheme.colorScheme.onBackground
                    ToolbarPill(
                        onClick = { colorMenuOpen = true },
                        contentDescription = "Text color",
                    ) {
                        Box(
                            modifier = Modifier
                                .size(15.dp)
                                .clip(CircleShape)
                                .background(swatchColor)
                                .border(
                                    width = 1.dp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f),
                                    shape = CircleShape,
                                ),
                        )
                        Icon(
                            imageVector = Icons.Rounded.ArrowDropDown,
                            contentDescription = null,
                            modifier = Modifier.size(14.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    DropdownMenu(
                        expanded = colorMenuOpen,
                        onDismissRequest = { colorMenuOpen = false },
                        containerColor = MaterialTheme.colorScheme.surface,
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            EditorTextColors.forEach { option ->
                                val displayColor = if (option.hex == null) {
                                    MaterialTheme.colorScheme.onBackground
                                } else {
                                    option.previewColor
                                }
                                val isSelected = activeStyle.colorHex.equals(option.hex, ignoreCase = true)
                                Box(
                                    modifier = Modifier
                                        .size(26.dp)
                                        .clip(CircleShape)
                                        .background(displayColor)
                                        .border(
                                            width = if (isSelected) 2.5.dp else 1.dp,
                                            color = if (isSelected) {
                                                MaterialTheme.colorScheme.primary
                                            } else {
                                                MaterialTheme.colorScheme.outlineVariant
                                            },
                                            shape = CircleShape,
                                        )
                                        .clickable {
                                            colorMenuOpen = false
                                            onSelectColor(option.hex)
                                        }
                                        .semantics { contentDescription = "${option.name} text color" },
                                )
                            }
                        }
                    }
                }

                ToolbarDivider()

                // Alignment buttons: Left / Center / Right
                FormatToggleButton(
                    icon = Icons.AutoMirrored.Rounded.FormatAlignLeft,
                    contentDescription = "Align Left",
                    active = activeAlignment == TextAlignment.START,
                    onClick = { onSelectAlignment(TextAlignment.START) },
                )
                FormatToggleButton(
                    icon = Icons.Rounded.FormatAlignCenter,
                    contentDescription = "Align Center",
                    active = activeAlignment == TextAlignment.CENTER,
                    onClick = { onSelectAlignment(TextAlignment.CENTER) },
                )
                FormatToggleButton(
                    icon = Icons.AutoMirrored.Rounded.FormatAlignRight,
                    contentDescription = "Align Right",
                    active = activeAlignment == TextAlignment.END,
                    onClick = { onSelectAlignment(TextAlignment.END) },
                )
            }

            HorizontalDivider(thickness = 0.75.dp, color = MaterialTheme.colorScheme.outlineVariant)
        }
    }
}

@Composable
private fun ToolbarPill(
    onClick: () -> Unit,
    contentDescription: String,
    content: @Composable () -> Unit,
) {
    Row(
        modifier = Modifier
            .height(32.dp)
            .clip(RoundedCornerShape(7.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 8.dp)
            .semantics { this.contentDescription = contentDescription },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        content()
    }
}

@Composable
private fun FormatToggleButton(
    icon: ImageVector,
    contentDescription: String,
    active: Boolean,
    onClick: () -> Unit,
) {
    val bg = if (active) MaterialTheme.colorScheme.primaryContainer else Color.Transparent
    val tint = if (active) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface

    Box(
        modifier = Modifier
            .size(32.dp)
            .clip(RoundedCornerShape(7.dp))
            .background(bg)
            .clickable(role = Role.Checkbox, onClick = onClick)
            .semantics {
                this.contentDescription = contentDescription
                this.selected = active
            },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(19.dp),
        )
    }
}

@Composable
private fun ToolbarDivider() {
    Spacer(modifier = Modifier.width(2.dp))
    Box(
        modifier = Modifier
            .width(1.dp)
            .height(20.dp)
            .background(MaterialTheme.colorScheme.outlineVariant),
    )
    Spacer(modifier = Modifier.width(2.dp))
}

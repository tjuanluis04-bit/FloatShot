package com.floatshot.app.editor

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.floatshot.app.R
import com.floatshot.app.ui.Segmented
import com.floatshot.app.ui.SettingSlider
import com.floatshot.app.ui.theme.FS
import kotlin.math.roundToInt

/** Pantalla del editor: barra superior, lienzo y panel de herramientas. */
@Composable
fun EditorScreen(model: EditorViewModel, onClose: () -> Unit, onEvent: (EditorEvent) -> Unit) {
    val c = FS.colors
    var confirmDiscard by remember { mutableStateOf(false) }
    val leave: () -> Unit = {
        if (model.hasUnsavedChanges) confirmDiscard = true else onClose()
    }

    val event = model.event
    LaunchedEffect(event) {
        if (event != null) {
            onEvent(event)
            model.event = null
        }
    }

    BackHandler { if (model.textRequest != null) model.cancelText() else leave() }

    Box(
        Modifier
            .fillMaxSize()
            .background(c.bg)
    ) {
        BoxWithConstraints(
            Modifier
                .fillMaxSize()
                .systemBarsPadding()
                .displayCutoutPadding()
        ) {
            if (maxWidth > maxHeight) {
                // Apaisado: las herramientas van a un lado para no aplastar la imagen.
                Row(Modifier.fillMaxSize()) {
                    EditorCanvas(
                        model,
                        Modifier
                            .weight(1f)
                            .fillMaxHeight()
                    )
                    Column(
                        Modifier
                            .width(320.dp)
                            .fillMaxHeight()
                            .verticalScroll(rememberScrollState())
                    ) {
                        EditorTopBar(model, onClose = leave)
                        EditorTools(model)
                    }
                }
            } else {
                Column(Modifier.fillMaxSize()) {
                    EditorTopBar(model, onClose = leave)
                    EditorCanvas(
                        model,
                        Modifier
                            .weight(1f)
                            .fillMaxWidth()
                    )
                    EditorTools(model)
                }
            }
        }

        if (model.textRequest != null) TextEntryOverlay(model)
    }

    if (confirmDiscard) {
        AlertDialog(
            onDismissRequest = { confirmDiscard = false },
            containerColor = c.surface,
            titleContentColor = c.textPrimary,
            textContentColor = c.textSecondary,
            title = { Text(stringResource(R.string.editor_discard_title)) },
            text = { Text(stringResource(R.string.editor_discard_message)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmDiscard = false
                        onClose()
                    }
                ) { Text(stringResource(R.string.editor_discard), color = c.danger) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDiscard = false }) {
                    Text(stringResource(R.string.editor_keep), color = c.accentB)
                }
            }
        )
    }
}

@Composable
private fun EditorTopBar(model: EditorViewModel, onClose: () -> Unit) {
    val ready = model.image != null && !model.busy
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        BarButton(R.drawable.ic_close, R.string.editor_close, enabled = true, onClick = onClose)
        BarButton(R.drawable.ic_undo, R.string.editor_undo, enabled = model.canUndo && !model.busy) { model.undo() }
        BarButton(R.drawable.ic_redo, R.string.editor_redo, enabled = model.canRedo && !model.busy) { model.redo() }
        Spacer(Modifier.weight(1f))
        BarButton(R.drawable.ic_share, R.string.preview_share, enabled = ready) {
            model.save(thenShare = true)
        }
        Spacer(Modifier.width(6.dp))
        SaveButton(busy = model.busy, enabled = ready && model.hasMarks) {
            model.save(thenShare = false)
        }
    }
}

@Composable
private fun BarButton(iconRes: Int, labelRes: Int, enabled: Boolean, onClick: () -> Unit) {
    val c = FS.colors
    Box(
        Modifier
            .size(44.dp)
            .clip(CircleShape)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            painter = painterResource(iconRes),
            contentDescription = stringResource(labelRes),
            tint = if (enabled) c.textPrimary else c.textTertiary.copy(alpha = 0.5f),
            modifier = Modifier.size(22.dp)
        )
    }
}

@Composable
private fun SaveButton(busy: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val c = FS.colors
    Box(
        Modifier
            .height(40.dp)
            .width(96.dp)
            .alpha(if (enabled || busy) 1f else 0.4f)
            .clip(RoundedCornerShape(20.dp))
            .background(c.accent)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        if (busy) {
            CircularProgressIndicator(
                color = Color.White,
                strokeWidth = 2.dp,
                modifier = Modifier.size(20.dp)
            )
        } else {
            Text(
                text = stringResource(R.string.editor_save),
                color = Color.White,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

@Composable
private fun EditorCanvas(model: EditorViewModel, modifier: Modifier) {
    val c = FS.colors
    Box(modifier, contentAlignment = Alignment.Center) {
        AndroidView(
            factory = { context -> EditorCanvasView(context, model) },
            modifier = Modifier.fillMaxSize(),
            // Leer estos estados aquí hace que el lienzo se redibuje cuando cambian.
            update = { view ->
                view.redraw(model.version, model.image, model.selectedId, model.tool)
            }
        )
        if (model.image == null) CircularProgressIndicator(color = c.accentB)

        // El aviso de cada herramienta desaparece en cuanto se ha usado.
        val used = remember(model.tool, model.version) {
            model.document.marks.any { it.tool == model.tool }
        }
        val hint = when {
            model.tool == EditorTool.TEXT && model.selectedId != null -> R.string.editor_hint_selected
            model.tool == EditorTool.TEXT -> R.string.editor_hint_text
            used -> null
            else -> hintOf(model.tool, model.hideStyle)
        }
        if (hint != null && model.image != null) {
            Text(
                text = stringResource(hint),
                color = Color.White,
                fontSize = 12.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(8.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(0xB3000000))
                    .padding(horizontal = 12.dp, vertical = 6.dp)
            )
        }
    }
}

@Composable
private fun EditorTools(model: EditorViewModel) {
    val c = FS.colors
    val tool = model.tool
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
            .background(c.surface)
            .padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        ToolRow(selected = tool, onSelect = { model.chooseTool(it) })
        Spacer(Modifier.height(8.dp))
        // Las alturas mínimas evitan que la imagen salte al cambiar de herramienta.
        Box(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp),
            contentAlignment = Alignment.Center
        ) {
            if (tool == EditorTool.HIDE) {
                Segmented(
                    options = listOf(
                        stringResource(R.string.hide_pixelate),
                        stringResource(R.string.hide_blur),
                        stringResource(R.string.hide_solid)
                    ),
                    selected = model.hideStyle.ordinal,
                    onSelect = { index -> model.hideStyle = HideStyle.entries[index] }
                )
            } else {
                ColorRow(selected = model.activeColor, onPick = { model.pickColor(it) })
            }
        }
        Spacer(Modifier.height(4.dp))
        Box(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 72.dp),
            contentAlignment = Alignment.Center
        ) {
            if (tool == EditorTool.HIDE && model.hideStyle == HideStyle.SOLID) {
                Text(
                    text = stringResource(R.string.hide_solid_note),
                    color = c.textSecondary,
                    fontSize = 13.sp,
                    lineHeight = 18.sp,
                    textAlign = TextAlign.Center
                )
            } else {
                SizeSlider(model)
            }
        }
    }
}

@Composable
private fun ToolRow(selected: EditorTool, onSelect: (EditorTool) -> Unit) {
    val c = FS.colors
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(c.surfaceHigh)
            .padding(3.dp)
    ) {
        EditorTool.entries.forEach { tool ->
            val name = stringResource(nameOf(tool))
            val isSelected = tool == selected
            Box(
                Modifier
                    .weight(1f)
                    .height(44.dp)
                    .clip(RoundedCornerShape(11.dp))
                    .background(if (isSelected) c.accentA else Color.Transparent)
                    .selectable(selected = isSelected, onClick = { onSelect(tool) })
                    .semantics { contentDescription = name },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    painter = painterResource(iconOf(tool)),
                    contentDescription = null,
                    tint = if (isSelected) Color.White else c.textSecondary,
                    modifier = Modifier.size(22.dp)
                )
            }
        }
    }
}

/** Deslizador de grosor, tamaño o intensidad. Su título nombra la herramienta activa. */
@Composable
private fun SizeSlider(model: EditorViewModel) {
    val tool = model.tool
    val kind = tool.sizeKind
    // Las claves son todo lo que puede cambiar el valor del deslizador.
    val size = remember(tool, model.version, model.selectedId, model.sizeDp(kind)) {
        model.sizeValue()
    }
    val label = when (tool) {
        EditorTool.TEXT -> R.string.editor_size_text
        EditorTool.HIDE -> R.string.editor_size_strength
        else -> R.string.editor_size_thickness
    }
    SettingSlider(
        label = stringResource(label, stringResource(nameOf(tool))),
        valueLabel = "${size.roundToInt()}",
        value = size,
        range = kind.min..kind.max,
        onChange = { model.changeSize(it) },
        onChangeFinished = { model.finishSizeChange() }
    )
}

private fun nameOf(tool: EditorTool): Int = when (tool) {
    EditorTool.PENCIL -> R.string.tool_pencil
    EditorTool.HIGHLIGHTER -> R.string.tool_highlighter
    EditorTool.ARROW -> R.string.tool_arrow
    EditorTool.RECTANGLE -> R.string.tool_rectangle
    EditorTool.ELLIPSE -> R.string.tool_ellipse
    EditorTool.TEXT -> R.string.tool_text
    EditorTool.HIDE -> R.string.tool_hide
}

private fun iconOf(tool: EditorTool): Int = when (tool) {
    EditorTool.PENCIL -> R.drawable.ic_edit
    EditorTool.HIGHLIGHTER -> R.drawable.ic_highlighter
    EditorTool.ARROW -> R.drawable.ic_arrow
    EditorTool.RECTANGLE -> R.drawable.ic_crop_square
    EditorTool.ELLIPSE -> R.drawable.ic_circle_outline
    EditorTool.TEXT -> R.drawable.ic_text
    EditorTool.HIDE -> R.drawable.ic_pixelate
}

private fun hintOf(tool: EditorTool, hideStyle: HideStyle): Int = when (tool) {
    EditorTool.PENCIL -> R.string.editor_hint_draw
    EditorTool.HIGHLIGHTER -> R.string.editor_hint_highlight
    EditorTool.ARROW -> R.string.editor_hint_arrow
    EditorTool.RECTANGLE -> R.string.editor_hint_rectangle
    EditorTool.ELLIPSE -> R.string.editor_hint_ellipse
    EditorTool.TEXT -> R.string.editor_hint_text
    EditorTool.HIDE -> if (hideStyle == HideStyle.SOLID) {
        R.string.editor_hint_hide
    } else {
        R.string.editor_hint_hide_soft
    }
}

@Composable
private fun ColorRow(selected: Int, onPick: (Int) -> Unit) {
    val c = FS.colors
    Row(Modifier.fillMaxWidth()) {
        EditorViewModel.PALETTE.forEach { (argb, nameRes) ->
            val name = stringResource(nameRes)
            val isSelected = argb == selected
            Box(
                Modifier
                    .weight(1f)
                    .height(40.dp)
                    .selectable(selected = isSelected, onClick = { onPick(argb) })
                    .semantics { contentDescription = name },
                contentAlignment = Alignment.Center
            ) {
                // Anillo exterior para la selección, separado del color para que siempre se vea.
                Box(
                    Modifier
                        .size(34.dp)
                        .border(2.dp, if (isSelected) c.accentB else Color.Transparent, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        Modifier
                            .size(24.dp)
                            .clip(CircleShape)
                            .background(Color(argb))
                            .border(1.dp, c.textTertiary, CircleShape)
                    )
                }
            }
        }
    }
}

/** Escritura a pantalla completa sobre la imagen oscurecida. */
@Composable
private fun TextEntryOverlay(model: EditorViewModel) {
    val c = FS.colors
    val request = model.textRequest ?: return
    val focus = remember { FocusRequester() }
    LaunchedEffect(request) { focus.requestFocus() }

    val textColor = Color(model.color)
    // Fondo del campo que contraste con el color elegido.
    val fieldColor = if (isLightColor(model.color)) Color(0x80000000) else Color(0xF2FFFFFF)

    Column(
        Modifier
            .fillMaxSize()
            .background(Color(0xD9060912))
            // Consume los toques para que no lleguen al lienzo de debajo.
            .pointerInput(Unit) { detectTapGestures { } }
            .safeDrawingPadding()
            .padding(horizontal = 16.dp, vertical = 8.dp)
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { model.cancelText() }) {
                Text(stringResource(R.string.sel_cancel), color = c.textSecondary)
            }
            Spacer(Modifier.weight(1f))
            if (request.mark != null) {
                TextButton(onClick = { model.deleteText() }) {
                    Text(stringResource(R.string.preview_delete), color = c.danger)
                }
            }
            TextButton(onClick = { model.confirmText() }) {
                Text(
                    stringResource(R.string.editor_done),
                    color = c.accentB,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        Box(
            Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentAlignment = Alignment.Center
        ) {
            BasicTextField(
                value = model.draft,
                onValueChange = { model.changeDraft(it) },
                textStyle = TextStyle(
                    color = textColor,
                    fontSize = 28.sp,
                    lineHeight = 34.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center
                ),
                cursorBrush = SolidColor(textColor),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                maxLines = 5,
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(focus),
                decorationBox = { field ->
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(fieldColor)
                            .padding(16.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        if (model.draft.text.isEmpty()) {
                            Text(
                                text = stringResource(R.string.editor_placeholder),
                                color = textColor.copy(alpha = 0.55f),
                                fontSize = 22.sp,
                                textAlign = TextAlign.Center
                            )
                        }
                        field()
                    }
                }
            )
        }

        ColorRow(selected = model.color, onPick = { model.color = it })
    }
}

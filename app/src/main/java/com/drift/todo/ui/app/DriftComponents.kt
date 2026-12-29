package com.drift.todo.ui.app

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.drift.todo.ui.theme.DriftColors
import com.drift.todo.ui.theme.DriftFonts

internal val Ink = DriftColors.Text
internal val Fog = DriftColors.Muted
internal val Night = DriftColors.Background
internal val Panel = DriftColors.Surface
internal val Stroke = DriftColors.Line
internal val Lime = DriftColors.Focus
internal val Coral = DriftColors.Alert
internal val Info = DriftColors.Info
internal val CategoryPalette = listOf(0xFF8587FFL, 0xFFFF987CL, 0xFF67DDC3L, 0xFFD7FF3FL, 0xFFC39BFFL, 0xFF6BC6FFL)

@Composable
internal fun DriftText(
    text: String,
    modifier: Modifier = Modifier,
    size: Int = 16,
    color: Color = Ink,
    weight: FontWeight = FontWeight.Normal,
    mono: Boolean = false,
    maxLines: Int = Int.MAX_VALUE,
    overflow: TextOverflow = TextOverflow.Clip,
    softWrap: Boolean = true,
) = BasicText(
    text = text,
    modifier = modifier,
    maxLines = maxLines,
    overflow = overflow,
    softWrap = softWrap,
    style = TextStyle(
        color = color,
        fontSize = size.sp,
        fontWeight = weight,
        fontFamily = if (mono) FontFamily.Monospace else DriftFonts.Sans,
        fontFeatureSettings = DriftFonts.TABULAR_NUMBERS,
    ),
)

@Composable
internal fun OperationNotice(message: String?, isError: Boolean) {
    if (message != null) {
        DriftText(
            message,
            Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite; contentDescription = message },
            size = 13,
            color = if (isError) Coral else Info,
        )
    }
}

@Composable
internal fun OrbitAction(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean? = null,
    enabled: Boolean = true,
    description: String = label,
    containerColor: Color? = null,
) {
    Box(
        modifier.clip(RoundedCornerShape(14.dp))
            .background(if (selected == true) Lime else containerColor ?: Color.Transparent)
            .border(1.dp, if (selected == true) Lime else Stroke, RoundedCornerShape(14.dp))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description; if (selected != null) this.selected = selected }
            .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        DriftText(label, color = if (!enabled) Fog.copy(alpha = .55f) else if (selected == true) Night else Ink, size = 14, weight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
internal fun SignalInput(
    value: String,
    onValueChange: (String) -> Unit,
    hint: String,
    modifier: Modifier = Modifier,
    big: Boolean = false,
    singleLine: Boolean = true,
    enabled: Boolean = true,
    onDone: (() -> Unit)? = null,
) {
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        singleLine = singleLine,
        enabled = enabled,
        textStyle = TextStyle(
            color = Ink,
            fontSize = if (big) 26.sp else 16.sp,
            lineHeight = if (big) 36.sp else 24.sp,
            fontFamily = DriftFonts.Sans,
            fontFeatureSettings = DriftFonts.TABULAR_NUMBERS,
        ),
        cursorBrush = SolidColor(Lime),
        keyboardOptions = KeyboardOptions(imeAction = if (singleLine) ImeAction.Done else ImeAction.Default),
        keyboardActions = KeyboardActions(onDone = { onDone?.invoke() }),
        modifier = modifier.fillMaxWidth().heightIn(min = 52.dp)
            .semantics { contentDescription = hint }
            .background(Night.copy(alpha = .55f), RoundedCornerShape(12.dp))
            .border(1.dp, Stroke, RoundedCornerShape(12.dp))
            .padding(14.dp),
        decorationBox = { inner ->
            Box { if (value.isEmpty()) DriftText(hint, color = Fog, size = if (big) 24 else 16); inner() }
        },
    )
}

@Composable
internal fun Chamber(title: String, onDismiss: () -> Unit, scrollable: Boolean = true, content: @Composable () -> Unit) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .pointerInput(onDismiss) { detectTapGestures { onDismiss() } },
            contentAlignment = Alignment.Center,
        ) {
            Column(
                Modifier
                    .padding(16.dp)
                    .fillMaxWidth()
                    .heightIn(max = 680.dp)
                    .clip(RoundedCornerShape(28.dp))
                    .background(Panel)
                    .border(1.dp, Stroke, RoundedCornerShape(28.dp))
                    .pointerInput(Unit) { detectTapGestures { } }
                    .then(if (scrollable) Modifier.verticalScroll(rememberScrollState()) else Modifier)
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    DriftText(title, size = 12, mono = true, color = Lime, weight = FontWeight.Bold)
                    OrbitAction("×", onDismiss, description = "关闭$title")
                }
                content()
            }
        }
    }
}

@Composable
internal fun ConfirmChamber(title: String, body: String, confirm: String, busy: Boolean, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    Chamber(title, onDismiss) {
        DriftText(body, size = 17)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OrbitAction("取消", onDismiss, Modifier.weight(1f))
            OrbitAction(confirm, onConfirm, Modifier.weight(1f), selected = true, enabled = !busy)
        }
    }
}

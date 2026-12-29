package com.drift.todo.ui.app

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowInsetsControllerCompat
import com.drift.todo.ui.theme.DriftFonts
import com.drift.todo.ui.theme.LocalDriftPalette

internal val Ink: Color @Composable get() = LocalDriftPalette.current.text
internal val Fog: Color @Composable get() = LocalDriftPalette.current.muted
internal val Night: Color @Composable get() = LocalDriftPalette.current.background
internal val Panel: Color @Composable get() = LocalDriftPalette.current.surface
internal val CardBg: Color @Composable get() = LocalDriftPalette.current.surfaceElevated
internal val Stroke: Color @Composable get() = LocalDriftPalette.current.orbBorder
internal val LineStroke: Color @Composable get() = LocalDriftPalette.current.line
internal val Lime: Color @Composable get() = LocalDriftPalette.current.focus
internal val OnFocus: Color @Composable get() = LocalDriftPalette.current.onFocus
internal val Coral: Color @Composable get() = LocalDriftPalette.current.alert
internal val Info: Color @Composable get() = LocalDriftPalette.current.info
internal val CompletedInk: Color @Composable get() = LocalDriftPalette.current.completedText

// Refined low-saturation mist tones for new categories; legacy colors pass through guardCategoryColor.
internal val CategoryPalette = listOf(0xFF8AB0EEL, 0xFFD6A69EL, 0xFF90D2C4L, 0xFFA8DFDCL, 0xFFB4B8E8L, 0xFF8CC4E8L)

/** Synchronizes status and navigation bar icon contrast on separate Compose Dialog windows. */
@Composable
internal fun SyncDialogSystemBars() {
    val palette = LocalDriftPalette.current
    val view = LocalView.current
    SideEffect {
        val window = (view.parent as? DialogWindowProvider)?.window ?: return@SideEffect
        val controller = WindowInsetsControllerCompat(window, view)
        controller.isAppearanceLightStatusBars = !palette.isDark
        controller.isAppearanceLightNavigationBars = !palette.isDark
    }
}

@Composable
internal fun DriftText(
    text: String,
    modifier: Modifier = Modifier,
    size: Int = 16,
    color: Color = Ink,
    weight: FontWeight = FontWeight.Normal,
    mono: Boolean = false,
    letterSpacing: TextUnit = TextUnit.Unspecified,
    textAlign: TextAlign = TextAlign.Unspecified,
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
        letterSpacing = letterSpacing,
        textAlign = textAlign,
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
    val palette = LocalDriftPalette.current
    val shape = RoundedCornerShape(999.dp)
    val isSelected = selected == true
    val bgModifier = when {
        !enabled -> Modifier.background(palette.disabledContainer, shape)
        isSelected -> Modifier.background(
            Brush.linearGradient(listOf(palette.focusButtonTop, palette.focusButtonBottom)),
            shape,
        )
        containerColor != null -> Modifier.background(containerColor, shape)
        else -> Modifier.background(
            if (palette.isDark) palette.orbGlassBottom else palette.bubbleSurface.copy(alpha = 0.80f),
            shape,
        )
    }
    Box(
        modifier
            .clip(shape)
            .then(bgModifier)
            .border(
                1.dp,
                if (enabled && isSelected) Color.Transparent else palette.orbBorder,
                shape,
            )
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description; if (selected != null) this.selected = selected }
            .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        DriftText(
            label,
            color = when {
                !enabled -> palette.disabledText
                isSelected -> palette.onFocus
                else -> palette.text
            },
            size = 14,
            weight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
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
    val palette = LocalDriftPalette.current
    val shape = RoundedCornerShape(14.dp)
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        singleLine = singleLine,
        enabled = enabled,
        textStyle = TextStyle(
            color = palette.text,
            fontSize = if (big) 24.sp else 15.sp,
            lineHeight = if (big) 34.sp else 23.sp,
            fontFamily = DriftFonts.Sans,
            fontFeatureSettings = DriftFonts.TABULAR_NUMBERS,
        ),
        cursorBrush = SolidColor(palette.focus),
        keyboardOptions = KeyboardOptions(imeAction = if (singleLine) ImeAction.Done else ImeAction.Default),
        keyboardActions = KeyboardActions(onDone = { onDone?.invoke() }),
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .semantics { contentDescription = hint }
            .clip(shape)
            .background(palette.surfaceElevated)
            .border(1.dp, palette.orbBorder, shape)
            .padding(14.dp),
        decorationBox = { inner ->
            Box {
                if (value.isEmpty()) {
                    DriftText(
                        hint,
                        modifier = Modifier.clearAndSetSemantics { },
                        color = palette.muted,
                        size = if (big) 22 else 15,
                    )
                }
                inner()
            }
        },
    )
}

@Composable
internal fun Chamber(
    title: String,
    onDismiss: () -> Unit,
    scrollable: Boolean = true,
    content: @Composable () -> Unit,
) {
    val palette = LocalDriftPalette.current
    val shape = RoundedCornerShape(28.dp)
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        SyncDialogSystemBars()
        Box(
            Modifier
                .fillMaxSize()
                .background(if (palette.isDark) Color(0x99040812) else Color(0x55152236))
                .safeDrawingPadding()
                .pointerInput(onDismiss) { detectTapGestures { onDismiss() } },
            contentAlignment = Alignment.Center,
        ) {
            Column(
                Modifier
                    .padding(16.dp)
                    .fillMaxWidth()
                    .heightIn(max = 680.dp)
                    .shadow(if (palette.isDark) 24.dp else 18.dp, shape, clip = false)
                    .clip(shape)
                    .background(palette.surface)
                    .border(1.dp, palette.orbBorder, shape)
                    .pointerInput(Unit) { detectTapGestures { } }
                    .then(if (scrollable) Modifier.verticalScroll(rememberScrollState()) else Modifier)
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    DriftText(
                        title,
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 8.dp)
                            .semantics { heading() },
                        size = 12,
                        mono = true,
                        color = palette.focus,
                        weight = FontWeight.SemiBold,
                        letterSpacing = 0.8.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    OrbitAction("×", onDismiss, description = "关闭$title")
                }
                content()
            }
        }
    }
}

@Composable
internal fun ConfirmChamber(
    title: String,
    body: String,
    confirm: String,
    busy: Boolean,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
    message: String? = null,
    isError: Boolean = false,
) {
    Chamber(title, onDismiss = { if (!busy) onDismiss() }) {
        OperationNotice(message, isError)
        DriftText(body, size = 16)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OrbitAction("取消", onDismiss, Modifier.weight(1f), enabled = !busy)
            OrbitAction(confirm, onConfirm, Modifier.weight(1f), selected = true, enabled = !busy)
        }
    }
}

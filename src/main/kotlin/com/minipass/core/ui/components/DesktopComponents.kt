package com.minipass.core.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicSecureTextField
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.minipass.core.ui.theme.LocalMiniPassPalette
import com.minipass.core.ui.theme.MiniPassFontFamily
import com.minipass.core.ui.theme.MiniPassMonoFontFamily

@Composable
fun DesktopToolbarButton(
    text: String,
    icon: ImageVector,
    iconTint: Color,
    onClick: () -> Unit,
    isPrimary: Boolean = false,
    highlighted: Boolean = false,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
) {
    (val buttonBg, val buttonHoverBg, val border, val focusBorder, val primaryBg, val primaryHoverBg, val onPrimary, val textPrimary) = LocalMiniPassPalette.current
    val interactionSource = remember { MutableInteractionSource() }
    val hovered by interactionSource.collectIsHoveredAsState()
    val shape = RoundedCornerShape(8.dp)
    val bg = when {
        isPrimary && !enabled -> primaryBg.copy(alpha = 0.55f)
        isPrimary && hovered -> primaryHoverBg
        isPrimary -> primaryBg
        !enabled -> buttonBg.copy(alpha = 0.6f)
        hovered -> buttonHoverBg
        else -> buttonBg
    }
    val borderColour = when {
        isPrimary -> Color.Transparent
        highlighted && enabled -> focusBorder
        else -> border
    }
    val borderWidth = if (highlighted && enabled && !isPrimary) 1.5.dp else 1.dp
    val effectiveIconTint = if (isPrimary) onPrimary else iconTint
    val effectiveTextColor = if (isPrimary) onPrimary else textPrimary

    Row(
        modifier = modifier
            .height(34.dp)
            .clip(shape)
            .background(bg, shape)
            .then(if (!isPrimary) Modifier.border(borderWidth, borderColour, shape) else Modifier)
            .hoverable(interactionSource, enabled = enabled)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 13.dp)
            .alpha(if (enabled) 1f else 0.45f),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = effectiveIconTint,
            modifier = Modifier.size(16.dp),
        )
        Text(
            text = text,
            color = effectiveTextColor,
            fontSize = 14.sp,
            fontFamily = MiniPassFontFamily,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
        )
    }
}

@Composable
fun DesktopDialogButton(
    text: String,
    onClick: () -> Unit,
    isPrimary: Boolean = false,
    isDanger: Boolean = false,
    enabled: Boolean = true,
    fontSize: TextUnit = 14.sp,
    fontWeight: FontWeight? = FontWeight.Medium,
    fontFamily: FontFamily = MiniPassFontFamily,
    modifier: Modifier = Modifier,
) {
    (val buttonBg, val buttonHoverBg, val border, val primaryBg, val primaryHoverBg, val onPrimary, val textPrimary, val danger) = LocalMiniPassPalette.current
    val interactionSource = remember { MutableInteractionSource() }
    val hovered by interactionSource.collectIsHoveredAsState()
    val shape = RoundedCornerShape(8.dp)
    val bg = when {
        isPrimary && !enabled -> primaryBg.copy(alpha = 0.55f)
        isPrimary && hovered -> primaryHoverBg
        isPrimary -> primaryBg
        !enabled -> buttonBg.copy(alpha = 0.6f)
        hovered -> buttonHoverBg
        else -> buttonBg
    }
    val borderColour = when {
        isPrimary -> Color.Transparent
        isDanger && enabled -> danger
        else -> border
    }
    val borderWidth = if (isDanger && enabled && !isPrimary) 1.5.dp else 1.dp
    val textColor = when {
        isPrimary -> onPrimary
        isDanger -> danger
        else -> textPrimary
    }

    Box(
        modifier = modifier
            .height(34.dp)
            .widthIn(min = 88.dp)
            .clip(shape)
            .background(bg, shape)
            .then(if (!isPrimary) Modifier.border(borderWidth, borderColour, shape) else Modifier)
            .hoverable(interactionSource, enabled = enabled)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 16.dp)
            .alpha(if (enabled) 1f else 0.45f),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            color = textColor,
            fontSize = fontSize,
            fontFamily = fontFamily,
            fontWeight = fontWeight ?: if (isPrimary) FontWeight.Medium else FontWeight.Normal,
        )
    }
}

@Composable
fun DesktopTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    readOnly: Boolean = false,
    enabled: Boolean = true,
    singleLine: Boolean = true,
    minHeight: Dp = 32.dp,
    cornerRadius: Dp = 6.dp,
    monospace: Boolean = false,
    textAlign: TextAlign = TextAlign.Start,
    placeholder: String? = null,
    leading: (@Composable RowScope.() -> Unit)? = null,
    trailing: (@Composable RowScope.() -> Unit)? = null,
) {
    (val inputBg, val readOnlyBg, val border, val focusBorder, val textPrimary, val textMuted) = LocalMiniPassPalette.current
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(cornerRadius)
    val bg = if (readOnly) readOnlyBg else inputBg
    val borderColour = if (focused && !readOnly && enabled) focusBorder else border
    val borderWidth = if (focused && !readOnly && enabled) 1.5.dp else 1.dp

    val state = rememberTextFieldState(initialText = value)
    val latestValue by rememberUpdatedState(value)
    val latestOnValueChange by rememberUpdatedState(onValueChange)

    LaunchedEffect(value) {
        if (state.text.toString() != value) {
            state.edit { replace(0, length, value) }
        }
    }
    LaunchedEffect(state) {
        snapshotFlow { state.text.toString() }.collect { current ->
            if (current != latestValue) {
                latestOnValueChange(current)
            }
        }
    }

    Row(
        modifier = modifier
            .height(if (singleLine) minHeight else Dp.Unspecified)
            .background(bg, shape)
            .border(borderWidth, borderColour, shape)
            .padding(horizontal = 10.dp, vertical = if (singleLine) 0.dp else 8.dp),
        verticalAlignment = if (singleLine) Alignment.CenterVertically else Alignment.Top,
    ) {
        if (leading != null) {
            leading()
            Spacer(Modifier.width(8.dp))
        }
        Box(
            modifier = Modifier.weight(1f),
            contentAlignment = if (singleLine) Alignment.CenterStart else Alignment.TopStart,
        ) {
            if (value.isEmpty() && !placeholder.isNullOrEmpty()) {
                Text(
                    text = placeholder,
                    color = textMuted,
                    fontSize = 13.sp,
                )
            }
            BasicTextField(
                state = state,
                readOnly = readOnly,
                enabled = enabled,
                lineLimits = if (singleLine) TextFieldLineLimits.SingleLine else TextFieldLineLimits.MultiLine(),
                textStyle = TextStyle(
                    color = textPrimary,
                    fontSize = if (monospace) 13.sp else 14.sp,
                    fontFamily = if (monospace) MiniPassMonoFontFamily else MiniPassFontFamily,
                    fontWeight = FontWeight.Normal,
                    textAlign = textAlign,
                ),
                cursorBrush = SolidColor(textPrimary),
                modifier = Modifier
                    .fillMaxWidth()
                    .onFocusChanged { focused = it.isFocused },
            )
        }
        if (trailing != null) {
            Spacer(Modifier.width(4.dp))
            trailing()
        }
    }
}

@Composable
fun DesktopPasswordField(
    value: String,
    onValueChange: (String) -> Unit,
    visible: Boolean,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    isError: Boolean = false,
    fontSize: TextUnit = 14.sp,
    fontFamily: FontFamily = MiniPassFontFamily,
    cornerRadius: Dp = 6.dp,
    minHeight: Dp = 34.dp,
    onSubmit: (() -> Unit)? = null,
    trailing: (@Composable RowScope.() -> Unit)? = null,
) {
    (val inputBg, val border, val focusBorder, val textPrimary, val danger) = LocalMiniPassPalette.current
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(cornerRadius)
    val borderColour = when {
        isError -> danger
        focused && enabled -> focusBorder
        else -> border
    }
    val borderWidth = if ((focused || isError) && enabled) 1.5.dp else 1.dp

    val state = rememberTextFieldState(initialText = value)
    val latestValue by rememberUpdatedState(value)
    val latestOnValueChange by rememberUpdatedState(onValueChange)

    LaunchedEffect(value) {
        if (state.text.toString() != value) {
            state.edit { replace(0, length, value) }
        }
    }
    LaunchedEffect(state) {
        snapshotFlow { state.text.toString() }.collect { current ->
            if (current != latestValue) {
                latestOnValueChange(current)
            }
        }
    }

    Row(
        modifier = modifier
            .height(minHeight)
            .background(inputBg, shape)
            .border(borderWidth, borderColour, shape)
            .padding(start = 10.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicSecureTextField(
            state = state,
            enabled = enabled,
            textObfuscationMode = if (visible) {
                TextObfuscationMode.Visible
            } else {
                TextObfuscationMode.Hidden
            },
            textStyle = TextStyle(
                color = textPrimary,
                fontSize = fontSize,
                fontFamily = fontFamily,
                fontWeight = FontWeight.Normal,
            ),
            cursorBrush = SolidColor(textPrimary),
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Password,
                imeAction = ImeAction.Done,
            ),
            onKeyboardAction = { onSubmit?.invoke() },
            modifier = Modifier
                .weight(1f)
                .onFocusChanged { focused = it.isFocused },
        )
        if (trailing != null) {
            trailing()
        }
    }
}

@Composable
fun TitledBorderBox(
    title: String,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    (val windowBg, val border, val textPrimary) = LocalMiniPassPalette.current
    Box(modifier = modifier) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = 8.dp)
                .border(1.dp,
                        border, RoundedCornerShape(2.dp))
                .padding(top = 14.dp, start = 14.dp, end = 14.dp, bottom = 14.dp),
        ) {
            content()
        }
        Text(
            text = title,
            color = textPrimary,
            fontSize = 13.sp,
            modifier = Modifier
                .padding(start = 8.dp)
                .background(windowBg)
                .padding(horizontal = 4.dp),
        )
    }
}

@Composable
fun HorizontalSplitPane(
    modifier: Modifier = Modifier,
    initialSplitFraction: Float = 0.72f,
    minLeftFraction: Float = 0.45f,
    maxLeftFraction: Float = 0.82f,
    left: @Composable () -> Unit,
    right: @Composable () -> Unit,
) {
    var splitFraction by remember { mutableFloatStateOf(initialSplitFraction) }
    val density = LocalDensity.current

    BoxWithConstraints(modifier = modifier) {
        val totalWidthPx = with(density) { maxWidth.toPx() }.coerceAtLeast(1f)

        Row(modifier = Modifier.fillMaxSize()) {
            Box(
                modifier = Modifier
                    .weight(splitFraction)
                    .fillMaxHeight(),
            ) {
                left()
            }

            Box(
                modifier = Modifier
                    .width(8.dp)
                    .fillMaxHeight()
                    .pointerHoverIcon(PointerIcon.Hand)
                    .pointerInput(totalWidthPx) {
                        detectHorizontalDragGestures { change, dragAmount ->
                            change.consume()
                            val delta = dragAmount / totalWidthPx
                            splitFraction = (splitFraction + delta).coerceIn(minLeftFraction, maxLeftFraction)
                        }
                    },
            )

            Box(
                modifier = Modifier
                    .weight(1f - splitFraction)
                    .fillMaxHeight(),
            ) {
                right()
            }
        }
    }
}

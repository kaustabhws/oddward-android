package com.oddward.app.ui

import android.animation.ValueAnimator
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import com.oddward.app.R
import com.oddward.core.designsystem.Editorial
import com.oddward.core.designsystem.Interface
import com.oddward.core.designsystem.OddwardColors as C
import com.oddward.core.designsystem.R as DesignR
import com.oddward.core.designsystem.glass.GlassSurface

@Composable fun GlassIcon(label: String, icon: GlyphKind, onClick: () -> Unit, modifier: Modifier = Modifier,
    dark: Boolean = false, enabled: Boolean = true, rotating: Boolean = false) {
    val rotation = if (rotating && ValueAnimator.areAnimatorsEnabled()) {
        val spin = rememberInfiniteTransition(label = "sync rotation")
        spin.animateFloat(0f, 360f, infiniteRepeatable(tween(900, easing = LinearEasing)), label = "sync angle")
    } else null
    Box(modifier.size(48.dp).clip(RoundedCornerShape(50)).clickable(enabled = enabled, role = Role.Button,
        interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick)
        .semantics { contentDescription = label; if (!enabled) disabled(); if (rotating) progressBarRangeInfo = ProgressBarRangeInfo.Indeterminate }, contentAlignment = Alignment.Center) {
        GlassSurface(Modifier.size(42.dp).clearAndSetSemantics {}, dark = dark, onClick = if (enabled) onClick else null) {
            Glyph(icon, Modifier.size(19.dp).graphicsLayer { rotationZ = rotation?.value ?: 0f }, if (dark) Color.White else C.Moss)
        }
    }
}

@Composable fun PrivateLabel(text: String, modifier: Modifier = Modifier, dark: Boolean = false) {
    GlassSurface(modifier, dark = dark) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Glyph(GlyphKind.Lock, Modifier.size(13.dp), if (dark) Color.White else C.Moss)
            Text(text, fontFamily = Interface, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = if (dark) Color.White else C.Ink)
        }
    }
}

@Composable
fun Photo(@DrawableRes image: Int, modifier: Modifier = Modifier, description: String? = null) {
    Image(painterResource(image), description, modifier, contentScale = ContentScale.Crop)
}

@Composable
fun Brand(modifier: Modifier = Modifier, light: Boolean = false) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        Image(painterResource(DesignR.drawable.oddward_mark), null, Modifier.size(26.dp))
        Text(stringResource(R.string.app_name), fontFamily = Editorial, fontWeight = FontWeight.SemiBold,
            fontSize = 18.sp, color = if (light) Color.White else C.Ink)
    }
}

@Composable
fun SolidButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    background: Color = C.Ink,
    color: Color = C.Porcelain,
    outline: Boolean = false,
    leading: @Composable (() -> Unit)? = null,
    trailing: @Composable (() -> Unit)? = null,
    enabled: Boolean = true,
) {
    Row(
        modifier.fillMaxWidth().heightIn(min = 48.dp)
            .clip(RoundedCornerShape(50))
            .background(background)
            .then(if (outline) Modifier.border(1.dp, C.Line, RoundedCornerShape(50)) else Modifier)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        leading?.let { it(); Spacer(Modifier.width(8.dp)) }
        Text(text, color = color, fontFamily = Interface, fontSize = 14.sp, fontWeight = FontWeight.Bold)
        trailing?.let { Spacer(Modifier.width(8.dp)); it() }
    }
}

@Composable
fun TextAction(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, color: Color = C.Moss, enabled: Boolean = true, fontSize: TextUnit = 13.sp) {
    Box(modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp))
        .clickable(enabled = enabled, role = Role.Button, onClick = onClick).padding(horizontal = 6.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center) {
        Text(text, fontFamily = Interface, fontSize = fontSize, fontWeight = FontWeight.Bold, color = color,
            textAlign = TextAlign.Center)
    }
}

@Composable
fun GlassBack(onClick: () -> Unit, modifier: Modifier = Modifier, dark: Boolean = false, enabled: Boolean = true) {
    val label = stringResource(R.string.back)
    GlassSurface(modifier.size(48.dp).semantics { contentDescription = label; if (!enabled) disabled() }, dark, if (enabled) onClick else null) {
        Glyph(GlyphKind.Back, color = if (dark) Color.White else C.Ink)
    }
}

@Composable
fun Eyebrow(text: String, modifier: Modifier = Modifier, color: Color = C.Moss) {
    Text(text.uppercase(), modifier, fontFamily = Interface, fontSize = 11.sp,
        fontWeight = FontWeight.Bold, letterSpacing = 1.1.sp, color = color)
}

@Composable
fun AccountField(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    password: Boolean = false,
    isError: Boolean = false,
    imeAction: ImeAction = ImeAction.Next,
    onDone: () -> Unit = {},
    enabled: Boolean = true,
    keyboardType: KeyboardType = if (password) KeyboardType.Password else KeyboardType.Email,
    trailing: @Composable (() -> Unit)? = null,
) {
    var visible by remember { mutableStateOf(false) }
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val shape = RoundedCornerShape(18.dp)
    Column(modifier, verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Text(label, fontFamily = Interface, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = C.Ink)
        BasicTextField(
            value, onChange,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                .clip(shape).background(C.Paper)
                .border(if (focused) 1.5.dp else 1.dp,
                    if (isError) Color(0xFF9A3324) else if (focused) C.Moss else C.Line, shape)
                .semantics { contentDescription = label },
            textStyle = TextStyle(fontFamily = Interface, fontWeight = FontWeight.Medium, fontSize = 14.sp, color = C.Ink),
            singleLine = true,
            enabled = enabled,
            interactionSource = interaction,
            cursorBrush = SolidColor(C.Moss),
            visualTransformation = if (password && !visible) PasswordVisualTransformation() else VisualTransformation.None,
            keyboardOptions = KeyboardOptions(
                keyboardType = keyboardType,
                autoCorrectEnabled = false,
                imeAction = imeAction,
            ),
            keyboardActions = KeyboardActions(onDone = { onDone() }),
            decorationBox = { field ->
                Row(Modifier.padding(start = 16.dp, end = if (password || trailing != null) 2.dp else 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f).padding(vertical = 12.dp)) {
                        if (value.isEmpty()) Text(placeholder, fontFamily = Interface, fontWeight = FontWeight.Medium, fontSize = 14.sp, color = C.Muted)
                        field()
                    }
                    if (password) {
                        val description = stringResource(if (visible) R.string.hide_password else R.string.show_password)
                        Box(Modifier.size(48.dp).clip(RoundedCornerShape(50))
                            .semantics { contentDescription = description }
                            .clickable(role = Role.Button) { visible = !visible }, contentAlignment = Alignment.Center) {
                            Glyph(if (visible) GlyphKind.EyeOff else GlyphKind.Eye, color = C.Muted, modifier = Modifier.size(19.dp))
                        }
                    }
                    trailing?.invoke()
                }
            },
        )
    }
}

@Composable
fun DividerLabel(text: String, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.weight(1f).height(1.dp).background(C.Line))
        Text(text, fontFamily = Interface, fontWeight = FontWeight.Medium, color = C.Muted, fontSize = 12.sp)
        Box(Modifier.weight(1f).height(1.dp).background(C.Line))
    }
}

package com.oddward.app.discovery

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import android.animation.ValueAnimator
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.oddward.app.R
import com.oddward.app.onboarding.MapIllustration
import com.oddward.app.onboarding.MapPin
import com.oddward.app.ui.*
import com.oddward.core.designsystem.Editorial
import com.oddward.core.designsystem.Interface
import com.oddward.core.designsystem.OddwardColors as C
import com.oddward.core.designsystem.glass.GlassScene
import com.oddward.core.designsystem.glass.GlassSurface

internal val InterestLabels = listOf(R.string.interest_architecture, R.string.interest_histories, R.string.interest_museums,
    R.string.interest_nature, R.string.interest_art, R.string.interest_engineering)
@Composable internal fun Heading(text: String, modifier: Modifier = Modifier, size: Int = 34) {
    Text(text, modifier.semantics { heading() }, fontFamily = Editorial, fontSize = size.sp, lineHeight = (size + 5).sp,
        fontWeight = FontWeight.Medium, color = C.Ink)
}
@Composable internal fun Copy(text: String, modifier: Modifier = Modifier, color: Color = C.Muted) {
    Text(text, modifier, fontFamily = Interface, fontSize = 15.sp, lineHeight = 23.sp, fontWeight = FontWeight.Medium, color = color)
}
@Composable fun InterestsScreen(state: DiscoveryState, busy: Boolean, failed: Boolean, onToggle: (String) -> Unit, onContinue: () -> Unit, onBack: (() -> Unit)?,
    waitingForSession: Boolean = false, onRetrySession: (() -> Unit)? = null) {
    val photos = listOf(R.drawable.interest_architecture, R.drawable.interest_histories, R.drawable.interest_museums,
        R.drawable.interest_nature, R.drawable.interest_art, R.drawable.interest_engineering)
    GlassScene(Modifier.fillMaxSize(), background = {
        Column(Modifier.fillMaxSize().background(C.Porcelain).safeDrawingPadding().verticalScroll(rememberScrollState())
            .padding(horizontal = 22.dp).padding(top = 96.dp, bottom = 36.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Eyebrow(stringResource(R.string.setup_eyebrow))
            Heading(stringResource(R.string.interests_title))
            Copy(stringResource(R.string.interests_body))
            InterestIds.chunked(2).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    row.forEach { id ->
                        val index = InterestIds.indexOf(id); val selected = id in state.interests
                        GlassScene(Modifier.weight(1f).height(140.dp).clip(RoundedCornerShape(22.dp))
                            .border(if (selected) 3.dp else 0.dp, if (selected) C.Ink else Color.Transparent, RoundedCornerShape(22.dp))
                            .testTag("interest-" + id).toggleable(selected, enabled = !busy, role = Role.Checkbox, onValueChange = { onToggle(id) }),
                            background = {
                                Photo(photos[index], Modifier.fillMaxSize())
                                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, C.Ink.copy(alpha = 0.6f)))))
                            }, controls = {
                                GlassSurface(Modifier.align(Alignment.BottomStart).padding(10.dp).heightIn(min = 34.dp), dark = !selected) {
                                    Row(Modifier.background(if (selected) C.Citron.copy(alpha = 0.85f) else Color.Transparent).padding(horizontal = 10.dp, vertical = 8.dp),
                                        horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                                        if (selected) Glyph(GlyphKind.Check, Modifier.size(14.dp))
                                        Text(stringResource(InterestLabels[index]), fontFamily = Interface, fontWeight = FontWeight.Bold,
                                            fontSize = 12.sp, color = if (selected) C.Ink else Color.White)
                                    }
                                }
                            })
                    }
                }
            }
            Copy(stringResource(R.string.interests_note))
            if (failed) Copy(stringResource(R.string.setup_failed), color = C.Clay)
            if (waitingForSession) {
                Copy(stringResource(R.string.setup_session_wait))
                if (onRetrySession != null) TextAction(stringResource(R.string.retry), onRetrySession)
            }
            SolidButton(stringResource(if (waitingForSession) R.string.setup_checking else if (busy) R.string.setup_saving else R.string.interests_continue, state.interests.size),
                onContinue, enabled = !busy && !waitingForSession)
        }
    }, controls = {
        Row(Modifier.fillMaxWidth().statusBarsPadding().padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
            if (onBack != null) GlassBack(onBack, enabled = !busy) else Spacer(Modifier.size(48.dp))
            Spacer(Modifier.weight(1f)); Brand(); Spacer(Modifier.weight(1f)); Spacer(Modifier.size(48.dp))
        }
    })
}
@Composable fun LocationScreen(state: DiscoveryState, busy: Boolean, failed: Boolean, onAllow: () -> Unit,
    onContinue: () -> Unit, onBack: () -> Unit, onManageAccess: () -> Unit, onEnableLocation: () -> Unit,
    waitingForSession: Boolean = false, onRetrySession: (() -> Unit)? = null) {
    val preferences = state.preferences.setup_complete && !state.locationOnboarding
    GlassScene(Modifier.fillMaxSize(), background = {
        Column(Modifier.fillMaxSize().background(C.Porcelain).safeDrawingPadding().padding(top = 84.dp)) {
            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).testTag("location-explanation")
                .padding(horizontal = 24.dp).padding(bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                LocationArtwork(Modifier.fillMaxWidth().height(275.dp).clip(RoundedCornerShape(30.dp)))
                Eyebrow(stringResource(if (preferences) R.string.you_location else R.string.location_eyebrow))
                Heading(stringResource(if (preferences) R.string.location_preferences_title else R.string.location_title))
                Copy(stringResource(when {
                    state.locationGranted && !state.locationEnabled -> R.string.location_device_off
                    state.locationGranted -> R.string.location_access_on
                    else -> R.string.location_body
                }), color = C.Ink)
                listOf(R.string.location_foreground, R.string.location_private, R.string.location_optional).forEach { text ->
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Glyph(GlyphKind.Check, Modifier.size(20.dp), C.Moss); Copy(stringResource(text), Modifier.weight(1f))
                    }
                }
                state.locationStatus?.let { status ->
                    Copy(when (status) {
                        LocationStatus.Matched -> stringResource(R.string.location_matched, state.localities.find { it.slug == state.locality }?.name ?: "Guwahati")
                        LocationStatus.OutsideRegion -> stringResource(R.string.location_outside)
                        LocationStatus.Unavailable -> stringResource(R.string.location_unavailable)
                        LocationStatus.Denied -> stringResource(R.string.location_denied)
                        LocationStatus.CatalogueUnavailable -> stringResource(R.string.location_catalogue_unavailable)
                    }, Modifier.testTag("location-result"), color = C.Moss)
                }
            }
            Column(Modifier.fillMaxWidth().background(C.Porcelain).testTag("location-actions")
                .padding(horizontal = 24.dp).padding(top = 12.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (failed) Copy(stringResource(R.string.setup_failed), color = C.Clay)
                if (waitingForSession) {
                    Copy(stringResource(R.string.setup_session_wait))
                    if (onRetrySession != null) TextAction(stringResource(R.string.retry), onRetrySession)
                }
                SolidButton(stringResource(when {
                    state.locationBusy -> R.string.location_busy
                    state.locationGranted && !state.locationEnabled -> R.string.location_enable
                    state.locationGranted -> R.string.location_refresh
                    state.locationStatus == LocationStatus.Denied -> R.string.location_manage
                    else -> R.string.location_allow
                }), when {
                    state.locationGranted && !state.locationEnabled -> onEnableLocation
                    !state.locationGranted && state.locationStatus == LocationStatus.Denied -> onManageAccess
                    else -> onAllow
                }, Modifier.testTag("location-access-action"), background = C.Moss, enabled = !state.locationBusy && !busy)
                SolidButton(stringResource(if (waitingForSession) R.string.setup_checking else if (busy) R.string.setup_saving else if (preferences) R.string.location_done else R.string.location_continue),
                    onContinue, enabled = !busy && !waitingForSession)
                if (preferences && state.locationGranted) TextAction(stringResource(R.string.location_manage), onManageAccess,
                    Modifier.align(Alignment.CenterHorizontally), enabled = !busy)
            }
        }
    }, controls = { GlassBack(onBack, Modifier.statusBarsPadding().padding(20.dp), enabled = !busy) })
}
internal fun locationRippleProgress(phase: Float, ring: Int) = (phase + ring / 3f) % 1f
@Composable private fun LocationArtwork(modifier: Modifier) {
    val phase: State<Float> = if (!LocalInspectionMode.current && ValueAnimator.areAnimatorsEnabled()) {
        rememberInfiniteTransition(label = "location ripples").animateFloat(0f, 1f,
            infiniteRepeatable(tween(2600, easing = LinearEasing)), label = "outward rings")
    } else remember { mutableFloatStateOf(0.3f) }
    val description = stringResource(R.string.location_art_description)
    GlassScene(modifier.semantics { contentDescription = description }, background = {
        MapIllustration(Modifier.fillMaxSize())
        Canvas(Modifier.fillMaxSize()) {
            repeat(3) { ring ->
                val progress = locationRippleProgress(phase.value, ring)
                val radius = 12.dp.toPx() + (size.minDimension * 0.48f - 12.dp.toPx()) * progress
                drawCircle(C.Moss.copy(alpha = 0.32f * 4f * progress * (1f - progress)), radius,
                    center = center, style = Stroke(1.5.dp.toPx()))
            }
        }
        Box(Modifier.size(17.dp).align(Alignment.Center).testTag("location-dot")
            .background(C.Moss, RoundedCornerShape(50)).border(3.dp, Color.White, RoundedCornerShape(50)))
        MapPin(Modifier.align(Alignment.TopStart).padding(start = 62.dp, top = 70.dp))
        MapPin(Modifier.align(Alignment.TopEnd).padding(end = 52.dp, top = 88.dp))
        MapPin(Modifier.align(Alignment.BottomEnd).padding(end = 78.dp, bottom = 30.dp))
    }, controls = {
        GlassSurface(Modifier.align(Alignment.TopStart).padding(16.dp)) {
            Text(stringResource(R.string.location_while), Modifier.padding(horizontal = 12.dp, vertical = 8.dp), fontFamily = Interface,
                fontWeight = FontWeight.Bold, fontSize = 12.sp, color = C.Moss)
        }
    })
}

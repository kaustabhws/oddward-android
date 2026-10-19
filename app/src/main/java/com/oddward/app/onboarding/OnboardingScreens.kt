package com.oddward.app.onboarding

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.oddward.app.R
import com.oddward.app.ui.*
import com.oddward.core.designsystem.Editorial
import com.oddward.core.designsystem.Interface
import com.oddward.core.designsystem.OddwardColors as C
import com.oddward.core.designsystem.glass.GlassScene
import com.oddward.core.designsystem.glass.GlassSurface

@Composable
fun WelcomeScreen(onStart: () -> Unit, onSignIn: () -> Unit, onGuest: () -> Unit) {
    GlassScene(Modifier.fillMaxSize(), background = {
        Photo(R.drawable.welcome_door, Modifier.fillMaxSize())
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
            0f to Color.Black.copy(alpha = 0.40f),
            0.35f to Color.Transparent,
            1f to Color.Black.copy(alpha = 0.92f),
        )))
    }, controls = {
        BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding()) {
            val minimumHeight = maxHeight
            val availableWidth = maxWidth
            Column(
                Modifier.widthIn(max = 560.dp).fillMaxWidth().align(Alignment.Center)
                    .verticalScroll(rememberScrollState()).heightIn(min = minimumHeight)
                    .padding(horizontal = 24.dp, vertical = 14.dp),
            ) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    GlassSurface(Modifier.heightIn(min = 44.dp), dark = true) {
                        Brand(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), light = true)
                    }
                    if (availableWidth >= 345.dp && LocalDensity.current.fontScale <= 1.2f) {
                        Text(stringResource(R.string.welcome_coordinates), fontSize = 10.sp,
                            fontFamily = Interface, fontWeight = FontWeight.Bold, color = Color.White.copy(alpha = 0.85f))
                    }
                }
                Spacer(Modifier.weight(1f).heightIn(min = 120.dp))
                Eyebrow(stringResource(R.string.brand_tagline), color = C.Citron)
                Spacer(Modifier.height(12.dp))
                EditorialTitle(stringResource(R.string.welcome_title), stringResource(R.string.welcome_emphasis),
                    color = Color.White, accentColor = Color.White, size = 36)
                Spacer(Modifier.height(16.dp))
                Text(stringResource(R.string.welcome_body), color = Color.White.copy(alpha = 0.85f),
                    fontFamily = Interface, fontWeight = FontWeight.Medium, fontSize = 14.sp, lineHeight = 21.sp, modifier = Modifier.widthIn(max = 330.dp))
                Spacer(Modifier.height(22.dp))
                SolidButton(stringResource(R.string.get_started), onStart, background = Color.White, color = C.Ink,
                    trailing = { Glyph(GlyphKind.Arrow, color = C.Ink, modifier = Modifier.size(18.dp)) })
                Spacer(Modifier.height(12.dp))
                GlassSurface(Modifier.fillMaxWidth().heightIn(min = 48.dp), dark = true, onClick = onSignIn) {
                    Text(stringResource(R.string.sign_in), Modifier.padding(12.dp), fontFamily = Interface,
                        color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                }
                Spacer(Modifier.height(6.dp))
                TextAction(stringResource(R.string.browse_guest), onGuest, Modifier.align(Alignment.CenterHorizontally),
                    color = Color(0xFFC1C7C3), fontSize = 13.sp)
            }
        }
    })
}

@Composable
fun OnboardingScreen(page: Int, onNext: () -> Unit, onSkip: () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize().background(C.Porcelain).safeDrawingPadding()) {
        val fontScale = LocalDensity.current.fontScale
        val artHeight = (maxHeight - 320.dp).coerceIn(270.dp, 370.dp) +
            180.dp * (fontScale - 1f).coerceAtLeast(0f)
        Column(Modifier.widthIn(max = 560.dp).fillMaxWidth().align(Alignment.TopCenter)
            .verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 8.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                val progressDescription = stringResource(R.string.onboarding_progress_accessibility, page + 1)
                Row(Modifier.semantics { contentDescription = progressDescription }, verticalAlignment = Alignment.CenterVertically) {
                    repeat(2) { index ->
                        Box(Modifier.padding(end = 6.dp).size(if (index == page) 26.dp else 10.dp, 5.dp)
                            .clip(RoundedCornerShape(50)).background(if (index == page) C.Ink else C.Ink.copy(alpha = 0.15f)))
                    }
                    Text(stringResource(R.string.onboarding_progress, page + 1), color = C.Muted,
                        fontFamily = Interface, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
                TextAction(stringResource(R.string.skip), onSkip, color = C.Muted)
            }
            Spacer(Modifier.height(12.dp))
            if (page == 0) DiscoverArtwork(Modifier.fillMaxWidth().height(artHeight))
            else StoriesArtwork(Modifier.fillMaxWidth().heightIn(min = artHeight))
            Spacer(Modifier.height(24.dp))
            EditorialTitle(
                stringResource(if (page == 0) R.string.discover_title else R.string.stories_title),
                stringResource(if (page == 0) R.string.discover_emphasis else R.string.stories_emphasis),
                accentColor = if (page == 0) C.Moss else C.Clay,
            )
            Spacer(Modifier.height(14.dp))
            Text(stringResource(if (page == 0) R.string.discover_body else R.string.stories_body),
                fontFamily = Interface, fontWeight = FontWeight.Medium, fontSize = 14.sp, lineHeight = 21.sp, color = C.Muted)
            Spacer(Modifier.height(22.dp))
            SolidButton(stringResource(if (page == 0) R.string.next else R.string.continue_account), onNext,
                background = if (page == 0) C.Ink else C.Moss,
                trailing = if (page == 0) ({ Glyph(GlyphKind.Arrow, color = C.Porcelain, modifier = Modifier.size(18.dp)) }) else null)
            Spacer(Modifier.height(14.dp))
        }
    }
}

@Composable
private fun DiscoverArtwork(modifier: Modifier) {
    val motion = rememberArtworkMotion()
    val description = stringResource(R.string.animate_discovery)
    GlassScene(modifier.then(motion.interaction(description)), background = {
        Box(Modifier.align(Alignment.TopEnd).width(262.dp).height(280.dp)
            .then(motion.layer(depth = 0.65f))
            .shadow(12.dp, RoundedCornerShape(30.dp)).clip(RoundedCornerShape(30.dp))) {
            MapIllustration(Modifier.fillMaxSize())
            MapPin(Modifier.align(Alignment.Center).offset((-54).dp, (-16).dp))
            MapPin(Modifier.align(Alignment.Center).offset(72.dp, 47.dp))
            MapPin(Modifier.align(Alignment.Center).offset(20.dp, (-40).dp), selected = true)
            Box(Modifier.align(Alignment.Center).offset((-16).dp, 78.dp).size(12.dp)
                .shadow(2.dp, RoundedCornerShape(50)).background(Color.White, RoundedCornerShape(50)).padding(3.dp)
                .background(C.Moss, RoundedCornerShape(50)))
        }
        Column(Modifier.align(Alignment.BottomStart).width(232.dp).testTag("discovery-card")
            .then(motion.layer(depth = 1.1f, tilt = -3f))
            .shadow(12.dp, RoundedCornerShape(24.dp)).clip(RoundedCornerShape(24.dp))
            .background(C.Paper).padding(10.dp)) {
            Photo(R.drawable.listening_stair, Modifier.fillMaxWidth().height(176.dp).clip(RoundedCornerShape(16.dp)),
                stringResource(R.string.sample_stair))
            Column(Modifier.padding(horizontal = 6.dp, vertical = 10.dp)) {
                Eyebrow(stringResource(R.string.sample_category))
                Text(stringResource(R.string.sample_stair), fontFamily = Editorial, fontWeight = FontWeight.Medium,
                    fontSize = 18.sp, lineHeight = 21.sp, color = C.Ink, modifier = Modifier.padding(top = 4.dp))
                Text(stringResource(R.string.sample_stair_meta), fontFamily = Interface, color = C.Muted,
                    fontSize = 12.sp, modifier = Modifier.padding(top = 5.dp))
            }
        }
    }, controls = {
        GlassSurface(Modifier.align(Alignment.TopEnd).padding(top = 12.dp, end = 110.dp)
            .then(motion.layer(depth = 0.65f))) {
            Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Glyph(GlyphKind.Navigation, Modifier.size(12.dp))
                Text(stringResource(R.string.onboarding_distance), fontFamily = Interface,
                    fontWeight = FontWeight.Bold, fontSize = 12.sp, color = C.Ink)
            }
        }
    })
}

@Composable
private fun StoriesArtwork(modifier: Modifier) {
    val motion = rememberArtworkMotion()
    val description = stringResource(R.string.animate_stories)
    Column(modifier.then(motion.interaction(description))) {
        Column(Modifier.fillMaxWidth().testTag("story-card").then(motion.layer(depth = 0.7f))
            .shadow(8.dp, RoundedCornerShape(28.dp))
            .clip(RoundedCornerShape(28.dp)).background(C.Paper).padding(20.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Eyebrow(stringResource(R.string.sample_story_label), color = C.Clay)
                Text(stringResource(R.string.sample_story_meta), Modifier.weight(1f), color = C.Muted,
                    fontFamily = Interface, fontSize = 11.sp, textAlign = TextAlign.End)
            }
            Text(stringResource(R.string.sample_story), fontFamily = Editorial, fontStyle = FontStyle.Italic,
                fontSize = 18.sp, lineHeight = 28.sp, color = C.Ink, modifier = Modifier.padding(top = 12.dp))
            Box(Modifier.padding(top = 16.dp).fillMaxWidth().height(1.dp).background(C.Line))
            Row(Modifier.padding(top = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Photo(R.drawable.blue_door, Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)))
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.sample_archive), fontFamily = Interface, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = C.Ink)
                    Text(stringResource(R.string.sample_archive_meta), fontFamily = Interface, fontSize = 12.sp, color = C.Muted)
                }
            }
        }
        Column(Modifier.padding(horizontal = 16.dp).offset(y = (-2).dp)
            .then(motion.layer(depth = -0.9f, tilt = 1.5f))
            .shadow(10.dp, RoundedCornerShape(24.dp)).clip(RoundedCornerShape(24.dp)).background(C.Moss).padding(16.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Glyph(GlyphKind.Lock, Modifier.size(12.dp), C.Citron)
                        Eyebrow(stringResource(R.string.private_list), color = C.Citron)
                    }
                    Text(stringResource(R.string.sample_list_title), fontFamily = Editorial, color = Color.White,
                        fontSize = 23.sp, modifier = Modifier.padding(top = 4.dp))
                }
                Box(Modifier.size(36.dp).background(C.Citron, RoundedCornerShape(50)), contentAlignment = Alignment.Center) {
                    Glyph(GlyphKind.Bookmark, Modifier.size(18.dp))
                }
            }
            Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(R.drawable.courtyard, R.drawable.listening_stair, R.drawable.blue_door, R.drawable.observatory).forEachIndexed { index, image ->
                    Photo(image, Modifier.weight(1f).height(54.dp)
                        .then(motion.layer(depth = (index - 1.5f) * 0.12f)).clip(RoundedCornerShape(12.dp)))
                }
            }
            Text(stringResource(R.string.sample_list_meta), fontFamily = Interface, color = Color.White.copy(alpha = 0.8f),
                fontSize = 12.sp, modifier = Modifier.padding(top = 10.dp))
        }
    }
}

@Composable
fun EditorialTitle(text: String, emphasis: String, modifier: Modifier = Modifier,
    color: Color = C.Ink, accentColor: Color = C.Moss, size: Int = 32) {
    val styled = buildAnnotatedString {
        append(text)
        val start = text.indexOf(emphasis)
        if (start >= 0) addStyle(SpanStyle(color = accentColor, fontStyle = FontStyle.Italic), start, start + emphasis.length)
    }
    Text(styled, modifier.semantics { heading() }, fontFamily = Editorial, fontWeight = FontWeight.Medium,
        fontSize = size.sp, lineHeight = (size + 4).sp, letterSpacing = (-0.5).sp, color = color)
}

@Composable
fun GuestEntryScreen(signedIn: Boolean = false, onBack: () -> Unit) {
    Column(Modifier.fillMaxSize().background(C.Porcelain).safeDrawingPadding().padding(28.dp),
        verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Brand()
        Spacer(Modifier.height(32.dp))
        Text(stringResource(R.string.guest_title), fontFamily = Editorial, fontSize = 28.sp, lineHeight = 33.sp,
            color = C.Ink, textAlign = TextAlign.Center)
        Text(stringResource(R.string.guest_body), Modifier.padding(vertical = 18.dp), color = C.Muted,
            textAlign = TextAlign.Center, fontFamily = Interface)
        TextAction(stringResource(if (signedIn) R.string.return_account else R.string.return_welcome), onBack)
    }
}

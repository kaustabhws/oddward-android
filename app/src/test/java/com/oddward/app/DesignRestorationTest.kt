package com.oddward.app

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import com.oddward.app.lists.*
import com.oddward.app.saves.*
import com.oddward.app.discovery.Place
import com.oddward.app.discovery.HomeHeading
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.text.font.FontStyle
import com.oddward.core.designsystem.OddwardColors
import com.oddward.app.ui.*
import com.oddward.core.designsystem.OddwardTheme
import com.oddward.core.designsystem.glass.GlassScene
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DesignRestorationTest {
    @get:Rule val compose = createComposeRule()

    @Test fun storageSelectorKeepsItsAnchorAndRejectsLimitsBelowExistingDownloads() {
        var expanded by mutableStateOf(false)
        var selected by mutableStateOf("200")
        compose.setContent {
            OddwardTheme { CompositionLocalProvider(LocalInspectionMode provides true) {
                GlassScene(Modifier.size(350.dp, 600.dp), background = {}, controls = {
                    GlassSelect("$selected MB", "Device storage limit", listOf(GlassSelectOption("100", "100 MB", false),
                        GlassSelectOption("200", "200 MB"), GlassSelectOption("500", "500 MB")), selected,
                        expanded, { expanded = !expanded }, { selected = it; expanded = false }, Modifier.align(Alignment.TopEnd), refractSelection = false)
                })
            } }
        }
        val before = compose.onNodeWithTag("glass-select").fetchSemanticsNode().boundsInRoot
        compose.onNodeWithContentDescription("Device storage limit: 200 MB").performClick()
        compose.onNodeWithText("100 MB").assertIsNotEnabled().performClick()
        compose.runOnIdle { assertEquals("200", selected); assertTrue(expanded) }
        val expandedBounds = compose.onNodeWithTag("glass-select").fetchSemanticsNode().boundsInRoot
        assertEquals(before.right, expandedBounds.right, 1f)
        assertEquals(before.top, expandedBounds.top, 1f)
        assertTrue(expandedBounds.height > before.height)
        compose.onNodeWithText("500 MB").performClick()
        compose.runOnIdle { assertEquals("500", selected); assertFalse(expanded) }
        compose.onNodeWithContentDescription("Device storage limit: 500 MB").assertExists()
    }

    @Test fun newListHasACloseControlAndNeverDiscardsATypedDraftWithoutConfirmation() {
        val model = ListViewModel().apply { bind("owner", true); newList(); text("Saturday, slowly") }
        compose.setContent {
            OddwardTheme { CompositionLocalProvider(LocalInspectionMode provides true, LocalPrivateLists provides ListSession(model, "owner", true)) {
                ListOverlays {}
            } }
        }
        compose.onNodeWithText("Name your list").assertIsDisplayed()
        compose.onNodeWithText("PREVIEW").assertExists()
        compose.onNodeWithTag("list-editor-close").performClick()
        compose.onNodeWithText("Leave this edit?").assertIsDisplayed()
        compose.runOnIdle { assertEquals("Saturday, slowly", model.state.draft?.text) }
        compose.onNodeWithText("Cancel").performClick()
        compose.onNodeWithTag("private-list-text").assertExists()
        compose.onNodeWithTag("list-editor-close").performClick()
        compose.onNodeWithText("Confirm").performClick()
        compose.runOnIdle { assertNull(model.state.draft) }
    }
    @Test fun savedFoldersOpenTheExistingPrivateRecordsAndVisitTimeline() {
        val place = Place("one", "River courtyard", "Quiet", "histories", "guwahati", "Guwahati")
        val guests = object : GuestSaves {
            override suspend fun read() = listOf(SavedEntry("one", want_to_go = true, visited = true, visited_on = "2026-10-19", place = place))
            override suspend fun write(entries: List<SavedEntry>) {}
        }
        val model = SaveViewModel(guests = guests).apply { bind(null, true) }
        val lists = ListViewModel().apply { bind(null, false) }
        var mapped = false
        compose.setContent {
            OddwardTheme { CompositionLocalProvider(LocalInspectionMode provides true, LocalSaves provides SaveSession(model, "guest", true),
                LocalPrivateLists provides ListSession(lists, null, false)) {
                SavedContent({}, {}, {}, {}, { mapped = true })
            } }
        }
        compose.onNodeWithText("For another day").assertIsDisplayed()
        val savedTitle = compose.onNodeWithText("For another day").fetchSemanticsNode().config[SemanticsProperties.Text].single()
        assertEquals("day", savedTitle.text.substring(savedTitle.spanStyles.single().start, savedTitle.spanStyles.single().end))
        assertEquals(FontStyle.Italic, savedTitle.spanStyles.single().item.fontStyle)
        assertEquals(OddwardColors.Clay, savedTitle.spanStyles.single().item.color)
        compose.onNodeWithText("Want to go").performClick()
        compose.onNodeWithText("River courtyard").assertIsDisplayed()
        compose.onNodeWithText("Map").performClick()
        compose.runOnIdle { assertTrue(mapped) }
        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNodeWithText("Visited").performClick()
        compose.onNodeWithText("October 2026", ignoreCase = true).assertIsDisplayed()
        compose.onNodeWithText("Mon 19").assertIsDisplayed()
        compose.onNodeWithText("River courtyard").assertIsDisplayed()
    }

    @Test fun homeHeadingKeepsOnlyUnusualInTheMossItalicStyle() {
        compose.setContent { OddwardTheme { HomeHeading() } }
        val text = compose.onNodeWithText("Take the unusual way.").fetchSemanticsNode().config[SemanticsProperties.Text].single()
        val accent = text.spanStyles.single()
        assertEquals("unusual", text.text.substring(accent.start, accent.end))
        assertEquals(FontStyle.Italic, accent.item.fontStyle)
        assertEquals(OddwardColors.Moss, accent.item.color)
    }

    @Test fun rotatingRefreshAnnouncesProgressAndPreventsRepeatedTaps() {
        var busy by mutableStateOf(false)
        var requests = 0
        compose.setContent { OddwardTheme { CompositionLocalProvider(LocalInspectionMode provides true) {
            GlassScene(Modifier.size(200.dp), background = {}, controls = {
                GlassIcon(if (busy) "Syncing" else "Sync now", GlyphKind.Refresh, { requests++; busy = true }, enabled = !busy, rotating = busy)
            })
        } } }
        compose.onNodeWithContentDescription("Sync now").performClick()
        compose.onNodeWithContentDescription("Syncing").assertIsNotEnabled()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.ProgressBarRangeInfo, ProgressBarRangeInfo.Indeterminate))
        compose.onNodeWithContentDescription("Syncing").performClick()
        compose.runOnIdle { assertEquals(1, requests); busy = false }
        compose.onNodeWithContentDescription("Sync now").assertIsEnabled()
    }

}

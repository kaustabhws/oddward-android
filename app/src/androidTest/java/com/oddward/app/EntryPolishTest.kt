package com.oddward.app

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.oddward.app.account.AccountMode
import com.oddward.app.account.AccountScreen
import com.oddward.app.onboarding.OnboardingScreen
import com.oddward.core.designsystem.OddwardTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import kotlin.math.abs

class EntryPolishTest {
    @get:Rule val compose = createComposeRule()

    @Test fun tappingArtworkMovesCardsWithoutLeavingOnboarding() {
        compose.mainClock.autoAdvance = false
        compose.setContent { OddwardTheme { OnboardingScreen(0, {}, {}) } }
        compose.mainClock.advanceTimeBy(1200)
        val card = compose.onNodeWithTag("discovery-card", useUnmergedTree = true)
        val before = card.fetchSemanticsNode().boundsInRoot.center.y
        compose.onNodeWithContentDescription("Animate discovery cards").performClick()
        compose.mainClock.advanceTimeBy(150)
        val after = card.fetchSemanticsNode().boundsInRoot.center.y
        assertTrue("A tap should lift the card", abs(after - before) > 2f)
        compose.onNodeWithText("Next").assertExists()
    }

    @Test fun consentAndPolicyActionsStayCentered() {
        compose.setContent {
            OddwardTheme { AccountScreen(AccountMode.SignUp, {}, {}, {}, {}) }
        }
        val label = compose.onNodeWithTag("consent-label", useUnmergedTree = true).performScrollTo()
        val checkbox = compose.onNodeWithTag("consent-checkbox", useUnmergedTree = true)
        assertEquals(label.fetchSemanticsNode().boundsInRoot.center.y,
            checkbox.fetchSemanticsNode().boundsInRoot.center.y, 1f)
        compose.onNodeWithTag("terms-link").performScrollTo()
        val terms = compose.onNodeWithTag("terms-link").fetchSemanticsNode().boundsInRoot
        val guidelines = compose.onNodeWithTag("guidelines-link").fetchSemanticsNode().boundsInRoot
        assertEquals(terms.width, guidelines.width, 1f)
        assertEquals(terms.center.y, guidelines.center.y, 1f)
    }
}

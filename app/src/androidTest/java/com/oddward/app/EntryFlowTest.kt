package com.oddward.app

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import com.oddward.core.designsystem.OddwardTheme
import com.oddward.app.account.AccountViewModel
import org.junit.Rule
import org.junit.Test

class EntryFlowTest {
    @get:Rule val compose = createComposeRule()

    @Test fun onboardingConnectsToSignUpAndAccountSwitching() {
        val model = AccountViewModel()
        compose.setContent { OddwardTheme { OddwardApp(model) } }
        compose.onNodeWithText("Get started").performScrollTo().performClick()
        compose.onNodeWithText("Next").performScrollTo().performClick()
        compose.onNodeWithText("Continue to account setup").performScrollTo().performClick()
        compose.onNodeWithText("Create your account").assertIsDisplayed()
        compose.onNodeWithText("Sign in", useUnmergedTree = true).performScrollTo().performClick()
        compose.onNodeWithText("Welcome back").assertIsDisplayed()
        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNodeWithText("Every place has another story.").assertIsDisplayed()
    }

    @Test fun unavailableAuthenticationNeverPretendsToSucceed() {
        val model = AccountViewModel()
        compose.setContent { OddwardTheme { OddwardApp(model) } }
        compose.onNodeWithText("Sign in").performScrollTo().performClick()
        compose.onNodeWithContentDescription("Email").performTextInput("mira@example.com")
        compose.onNodeWithContentDescription("Password").performTextInput("walkingday1")
        compose.onNodeWithText("Sign in").performScrollTo().performClick()
        compose.onNodeWithText("Account access is unavailable. Check your connection and try again.")
            .performScrollTo().assertIsDisplayed()
    }

    @Test fun guestEntryDoesNotRequireAuthentication() {
        val model = AccountViewModel()
        compose.setContent { OddwardTheme { OddwardApp(model) } }
        compose.onNodeWithText("Browse as a guest").performScrollTo().performClick()
        compose.onNodeWithText("Your next discovery awaits.").assertIsDisplayed()
    }
}

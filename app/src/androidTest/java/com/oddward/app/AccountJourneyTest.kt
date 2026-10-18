package com.oddward.app

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.oddward.app.account.*
import com.oddward.core.designsystem.OddwardTheme
import org.junit.Rule
import org.junit.Test
import org.junit.Before
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivity
import kotlinx.coroutines.CompletableDeferred

class AccountJourneyTest {
    @get:Rule val compose = createComposeRule()
    @Before fun reset() = clearDiscoverySettings()
    private class PendingAuth : AuthGateway by UnavailableAuth {
        var identity: AuthIdentity? = AuthIdentity("fixture-user", "mira@example.com", false)
        override fun current() = identity
        override suspend fun reload() = identity
        override suspend fun sendVerification() {}
        override suspend fun token(force: Boolean) = "fixture-token"
        override suspend fun signOut() { identity = null }
    }
    @Test fun restorationUsesTheBrandInsteadOfAnAccountLoadingPage() {
        val auth = PendingAuth().apply { identity = identity!!.copy(verified = true) }
        val gate = CompletableDeferred<Unit>()
        val api = object : AccountApi by UnavailableApi {
            override suspend fun config(): AccountConfig {
                gate.await(); throw AccountException(AccountFailure.Network)
            }
            override suspend fun get(): Account { gate.await(); throw AccountException(AccountFailure.Network) }
        }
        val model = AccountViewModel(auth, api)
        val discovery = testDiscovery()
        compose.setContent { OddwardTheme { OddwardApp(model, discovery) } }
        compose.onNodeWithTag("account-startup").assertIsDisplayed()
        compose.onNodeWithText("Opening your account…").assertDoesNotExist()
        compose.onNodeWithText("Get started").assertDoesNotExist()
        compose.runOnIdle { gate.complete(Unit) }
        compose.onNodeWithText("Let’s reconnect.").assertIsDisplayed()
    }
    @Test fun verificationCanResendCheckAndSignOut() {
        val auth = PendingAuth(); val model = AccountViewModel(auth, UnavailableApi)
        val discovery = testDiscovery()
        compose.setContent { OddwardTheme { OddwardApp(model, discovery) } }
        compose.onNodeWithText("Check your inbox.").assertIsDisplayed()
        compose.onNodeWithText("Resend verification email").performClick()
        compose.onNodeWithText("Resend in", substring = true).assertIsNotEnabled()
        compose.onNodeWithText("I’ve verified my email").performClick()
        compose.onNodeWithText("Your email is not verified yet.", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Sign out").performScrollTo().performClick()
        compose.onNodeWithText("Get started").performScrollTo().assertIsDisplayed()
    }
    @Test fun verifiedUserReachesConsentAndPublicNameWithoutImportingProviderIdentity() {
        val auth = PendingAuth().apply { identity = identity!!.copy(verified = true) }
        val config = AccountConfig("v1", "v1", "https://example.com/terms", "https://example.com/community", "https://example.com/privacy")
        var account: Account? = null
        var suggestion = 0
        val saveGate = CompletableDeferred<Unit>()
        val api = object : AccountApi {
            override suspend fun suggestName() = NameSuggestion(listOf("Moonlit Cove Seeker", "Mossy Canyon Wanderer", "Golden Grove Scout")[(suggestion++ % 3)])
            override suspend fun nameAvailability(name: String) = NameAvailabilityResult(name, name != "Taken Walker")
            override suspend fun config() = config
            override suspend fun get(): Account = account ?: throw AccountException(AccountFailure.MissingAccount)
            override suspend fun bootstrap(key: String, consent: AccountConsent): Account = Account(
                "11111111-1111-4111-8111-111111111111", null, "2026-10-18T00:00:00Z", 1, AccountPolicies("v1", "v1")
            ).also { account = it }
            override suspend fun update(version: Int, name: String): Account {
                saveGate.await()
                return account!!.copy(display_name = name, version = version + 1).also { account = it }
            }
            override suspend fun updatePreferences(version: Int, preferences: AccountPreferences): Account =
                account!!.copy(preferences = preferences, version = version + 1).also { account = it }
        }
        val model = AccountViewModel(auth, api)
        lateinit var activity: ComponentActivity
        val discovery = testDiscovery()
        compose.setContent {
            activity = LocalActivity.current as ComponentActivity
            OddwardTheme { OddwardApp(model, discovery) }
        }
        compose.onNodeWithText("A little common ground.").assertIsDisplayed()
        compose.onNodeWithText("I agree to the Terms and to follow the Community guidelines.").performClick()
        compose.onNodeWithText("Agree and continue").performScrollTo().performClick()
        compose.onNodeWithContentDescription("Back").assertDoesNotExist()
        compose.onNodeWithText("Sign out").assertDoesNotExist()
        compose.onNodeWithContentDescription("Public name").assertTextEquals("Moonlit Cove Seeker")
        compose.runOnIdle { activity.onBackPressedDispatcher.onBackPressed() }
        compose.onNodeWithText("What should we call you?").assertIsDisplayed()
        compose.onNodeWithText("Get started").assertDoesNotExist()
        compose.onNodeWithContentDescription("Generate another public name").performClick()
        compose.onNodeWithContentDescription("Public name").assertTextEquals("Mossy Canyon Wanderer")
        compose.onNodeWithContentDescription("Public name").performTextReplacement("Taken Walker")
        compose.waitUntil(3000) { model.state.nameAvailability == NameAvailability.Taken }
        compose.onNodeWithTag("save-public-name").assertIsNotEnabled()
        val saveTop = compose.onNodeWithTag("save-public-name").fetchSemanticsNode().boundsInRoot.top
        compose.onNodeWithContentDescription("Public name").performTextReplacement("Moss Walker")
        compose.waitUntil(3000) { model.state.nameAvailability == NameAvailability.Available }
        org.junit.Assert.assertEquals(saveTop, compose.onNodeWithTag("save-public-name").fetchSemanticsNode().boundsInRoot.top, 1f)
        compose.onNodeWithText("Save public name").performScrollTo().performClick()
        compose.onNodeWithText("Saving public name…").assertIsDisplayed().assertIsNotEnabled()
        compose.onNodeWithTag("account-progress").assertDoesNotExist()
        compose.runOnIdle { saveGate.complete(Unit) }
        compose.onNodeWithText("What pulls you off the usual path?").assertIsDisplayed()
        compose.runOnIdle { activity.onBackPressedDispatcher.onBackPressed() }
        compose.onNodeWithText("Get started").assertDoesNotExist()
        compose.onNodeWithText("Continue · 0 chosen").performScrollTo().performClick()
        compose.onNodeWithText("Not now · explore Guwahati").assertDoesNotExist()
        compose.onNodeWithText("Start exploring").performClick()
        compose.onNodeWithTag("nav-you").performClick()
        compose.onNodeWithText("Edit public name").performScrollTo().performClick()
        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNodeWithText("Your kind of wandering.").assertIsDisplayed()
        compose.onNodeWithText("Get started").assertDoesNotExist()
    }
}

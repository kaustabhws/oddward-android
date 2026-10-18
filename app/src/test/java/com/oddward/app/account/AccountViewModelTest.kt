package com.oddward.app.account

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.test.*
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class AccountViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private lateinit var auth: FakeAuth
    private lateinit var api: FakeApi
    private lateinit var model: AccountViewModel
    @Before fun setUp() {
        Dispatchers.setMain(dispatcher); auth = FakeAuth(); api = FakeApi(); model = AccountViewModel(auth, api)
    }
    @After fun tearDown() { model.signOut(); dispatcher.scheduler.runCurrent(); Dispatchers.resetMain() }
    private fun fill() {
        model.emailChanged("mira@example.com"); model.passwordChanged("walkingday1"); model.confirmationChanged("walkingday1")
    }
    @Test fun restorationReadsRunTogetherWithoutForcingATokenAndResumeKeepsTheAccountVisible() = runTest(dispatcher) {
        auth.identity = AuthIdentity("alice", "a@example.com", true); api.account = account("Walker")
        api.configGate = CompletableDeferred(); api.getGate = CompletableDeferred()
        model.start(); runCurrent()
        assertTrue(api.configStarted); assertTrue(api.getStarted)
        assertEquals(AccountStage.Checking, model.state.stage); assertNull(model.state.account)
        assertEquals(0, auth.forcedTokens); assertEquals(0, auth.reloads)
        api.configGate!!.complete(Unit); runCurrent(); assertEquals(AccountStage.Checking, model.state.stage)
        api.getGate!!.complete(Unit); runCurrent(); assertEquals(AccountStage.Ready, model.state.stage)
        api.getGate = CompletableDeferred(); model.refresh(); runCurrent()
        assertTrue(model.state.busy); assertEquals(AccountStage.Ready, model.state.stage)
        assertEquals("Walker", model.state.account?.display_name)
        api.getGate!!.complete(Unit); runCurrent(); assertFalse(model.state.busy)
        auth.identity = auth.identity!!.copy(uid = "another-user"); api.account = account("Another Walker")
        api.getGate = CompletableDeferred(); model.refresh(); runCurrent()
        assertEquals(AccountStage.Checking, model.state.stage); assertNull(model.state.account); assertEquals("", model.state.alias)
        api.getGate!!.complete(Unit); runCurrent(); assertEquals("Another Walker", model.state.account?.display_name)
    }
    @Test fun cachedAccountIsVisibleBeforeAnyNetworkReadWhileBackgroundValidationRuns() = runTest(dispatcher) {
        auth.identity = AuthIdentity("alice", "a@example.com", true)
        val cached = account("Cached Walker").copy(preferences = AccountPreferences(listOf("nature"), "guwahati", true))
        val cache = FakeCache("alice", cached)
        api.account = cached.copy(display_name = "Current Walker", version = 2)
        api.configGate = CompletableDeferred(); api.getGate = CompletableDeferred()
        model = AccountViewModel(auth, api, cache)
        assertEquals(AccountStage.Ready, model.state.stage); assertEquals("Cached Walker", model.state.account?.display_name)
        assertFalse(model.state.sessionConfirmed); assertFalse(api.getStarted)
        model.editProfile(); model.completeSetup(setOf("art"), "guwahati")
        assertEquals(AccountStage.Ready, model.state.stage); assertEquals(2, api.account?.version)
        model.start(); runCurrent()
        assertTrue(api.configStarted); assertTrue(api.getStarted); assertEquals(AccountStage.Ready, model.state.stage)
        assertEquals("Cached Walker", model.state.account?.display_name); assertFalse(model.state.sessionConfirmed)
        api.configGate!!.complete(Unit); api.getGate!!.complete(Unit); runCurrent()
        assertTrue(model.state.sessionConfirmed); assertEquals("Current Walker", model.state.account?.display_name)
        assertEquals(api.account, cache.account)
        val restored = AccountViewModel(auth, api, cache)
        assertEquals("Current Walker", restored.state.account?.display_name); assertFalse(restored.state.sessionConfirmed)
    }
    @Test fun networkFailureKeepsTheSnapshotReadOnlyAndRetryConfirmsIt() = runTest(dispatcher) {
        auth.identity = AuthIdentity("alice", "a@example.com", true)
        val cached = account("Cached Walker").copy(preferences = AccountPreferences(setup_complete = true))
        val cache = FakeCache("alice", cached); api.account = cached; api.getFailure = AccountFailure.Network
        model = AccountViewModel(auth, api, cache); model.start(); runCurrent()
        assertEquals(AccountStage.Ready, model.state.stage); assertEquals(cached, model.state.account)
        assertFalse(model.state.sessionConfirmed); assertEquals(AccountNotice.Network, model.state.notice)
        model.editProfile(); model.completeSetup(setOf("art"), "guwahati"); runCurrent()
        assertEquals(cached, api.account); assertEquals(AccountStage.Ready, model.state.stage)
        api.getFailure = null; model.refresh(); runCurrent()
        assertTrue(model.state.sessionConfirmed); assertNull(model.state.notice)
    }
    @Test fun rejectedCachedSessionsClearTheSnapshotAndLocalIdentity() = runTest(dispatcher) {
        for (failure in listOf(AccountFailure.InvalidSession, AccountFailure.Disabled, AccountFailure.NotVerified)) {
            auth.identity = AuthIdentity("alice", "a@example.com", true)
            val cached = account("Cached Walker").copy(preferences = AccountPreferences(setup_complete = true))
            val cache = FakeCache("alice", cached); api.account = cached; api.getFailure = failure
            model = AccountViewModel(auth, api, cache); model.start(); runCurrent()
            assertNull(cache.account); assertNull(model.state.account); assertFalse(model.state.sessionConfirmed)
            assertEquals(if (failure == AccountFailure.NotVerified) AccountStage.VerifyEmail else AccountStage.Entry, model.state.stage)
        }
    }
    @Test fun signingOutDuringValidationCannotRepopulateTheSnapshotAndOtherUsersCannotLoadIt() = runTest(dispatcher) {
        val cached = account("Cached Walker").copy(preferences = AccountPreferences(setup_complete = true))
        val cache = FakeCache("alice", cached); auth.identity = AuthIdentity("bob", "b@example.com", true)
        model = AccountViewModel(auth, api, cache)
        assertNull(model.state.account); assertEquals(AccountStage.Checking, model.state.stage); assertNull(cache.account)
        cache.save("alice", cached); auth.identity = auth.identity!!.copy(uid = "alice"); api.account = cached
        api.getGate = CompletableDeferred(); model = AccountViewModel(auth, api, cache); model.start(); runCurrent()
        model.signOut(); runCurrent(); api.getGate!!.complete(Unit); runCurrent()
        assertNull(cache.account); assertNull(auth.identity); assertNull(model.state.account); assertEquals(AccountStage.Entry, model.state.stage)
    }
    @Test fun lostFirebaseIdentityCannotKeepACachedSessionAlive() = runTest(dispatcher) {
        auth.identity = AuthIdentity("alice", "a@example.com", true)
        val cached = account("Cached Walker").copy(preferences = AccountPreferences(setup_complete = true))
        val cache = FakeCache("alice", cached); model = AccountViewModel(auth, api, cache)
        auth.identity = null; model.refresh(); runCurrent()
        assertEquals(AccountStage.Entry, model.state.stage); assertNull(model.state.account); assertNull(cache.account)
        assertFalse(api.getStarted); assertFalse(model.state.sessionConfirmed)
    }
    @Test fun newPolicyVersionsInvalidateTheCachedReadyScreenAndRequireConsent() = runTest(dispatcher) {
        auth.identity = AuthIdentity("alice", "a@example.com", true)
        val cached = account("Cached Walker").copy(preferences = AccountPreferences(setup_complete = true))
        val cache = FakeCache("alice", cached); api.account = cached; api.policies = api.policies.copy(terms_version = "v2")
        model = AccountViewModel(auth, api, cache); model.start(); runCurrent()
        assertEquals(AccountStage.Consent, model.state.stage); assertNull(cache.account); assertFalse(model.state.sessionConfirmed)
    }
    @Test fun revokedRestorationCancelsTheOtherReadAndNeverShowsAnAccount() = runTest(dispatcher) {
        auth.identity = AuthIdentity("alice", "a@example.com", true); api.account = account("Walker")
        api.configGate = CompletableDeferred(); api.getFailure = AccountFailure.InvalidSession
        model.start(); runCurrent()
        assertEquals(AccountStage.Entry, model.state.stage); assertNull(model.state.account); assertNull(auth.identity)
        assertEquals(AccountNotice.SessionExpired, model.state.notice); assertFalse(model.state.busy)
    }
    @Test fun savingNameHasItsOwnBusyStateAndResetsOnFailureAndRetry() = runTest(dispatcher) {
        auth.identity = AuthIdentity("alice", "a@example.com", true); api.account = account(null)
        model.start(); runCurrent(); val draft = model.state.alias
        api.updateGate = CompletableDeferred(); api.updateFailure = AccountFailure.Network
        model.saveProfile(); assertTrue(model.state.savingProfile); assertTrue(model.state.busy)
        runCurrent(); model.saveProfile(); runCurrent(); assertEquals(1, api.updates)
        api.updateGate!!.complete(Unit); runCurrent()
        assertFalse(model.state.savingProfile); assertFalse(model.state.busy)
        assertEquals(AccountStage.Profile, model.state.stage); assertEquals(draft, model.state.alias)
        api.updateFailure = null; model.saveProfile(); runCurrent()
        assertEquals(AccountStage.Ready, model.state.stage); assertFalse(model.state.savingProfile)
    }
    @Test fun unverifiedSignupNeverBootstrapsAndVerificationHasCooldown() = runTest(dispatcher) {
        model.loadPolicies(); runCurrent(); fill(); model.agreementChanged(true)
        model.submit(AccountMode.SignUp); runCurrent()
        assertEquals(AccountStage.VerifyEmail, model.state.stage); assertNull(api.account); assertEquals(1, auth.sent)
        assertEquals("", model.state.password); assertEquals("", model.state.confirmation)
        model.resendVerification(); runCurrent(); assertEquals(1, auth.sent)
        advanceTimeBy(60000); runCurrent(); model.resendVerification(); runCurrent(); assertEquals(2, auth.sent)
        auth.identity = auth.identity!!.copy(verified = true); model.checkVerification(); runCurrent()
        assertEquals(AccountStage.Profile, model.state.stage); assertEquals(1, api.keys.size)
        model.aliasChanged("  Curious Walker  "); advanceTimeBy(500); runCurrent(); model.saveProfile(); runCurrent()
        assertEquals(AccountStage.Ready, model.state.stage); assertEquals("Curious Walker", api.account?.display_name)
        assertTrue(auth.forcedTokens > 0)
        assertTrue(auth.reloads > 0)
    }
    @Test fun restoredGoogleIdentityRequiresExplicitConsentAndNeverCopiesGoogleProfile() = runTest(dispatcher) {
        auth.identity = AuthIdentity("google-owner", "private@example.com", true)
        model.start(); runCurrent(); assertEquals(AccountStage.Consent, model.state.stage)
        model.acceptPolicies(); runCurrent(); assertNull(api.account); assertEquals(AccountIssue.TermsRequired, model.state.issue)
        model.agreementChanged(true); model.acceptPolicies(); runCurrent()
        assertEquals(AccountStage.Profile, model.state.stage); assertEquals("Moonlit Cove Seeker", model.state.alias)
        assertEquals(AccountPolicies("v1", "v1"), api.account?.accepted_policies)
    }
    @Test fun defaultAndRandomizedNamesStayDraftsAndTakenNamesKeepTheUserSignedIn() = runTest(dispatcher) {
        auth.identity = AuthIdentity("alice", "private@example.com", true)
        api.account = account(null); model.start(); runCurrent()
        assertEquals(AccountStage.Profile, model.state.stage)
        assertEquals("Moonlit Cove Seeker", model.state.alias); assertNull(api.account?.display_name)
        model.randomizeName(); runCurrent()
        val proposed = model.state.alias
        assertEquals("Mossy Canyon Wanderer", proposed); assertNull(api.account?.display_name)
        api.updateFailure = AccountFailure.AliasTaken; model.saveProfile(); runCurrent()
        assertEquals(AccountStage.Profile, model.state.stage); assertEquals(proposed, model.state.alias)
        assertEquals(AccountNotice.AliasTaken, model.state.notice); assertNotNull(auth.identity)
        api.updateFailure = null; model.randomizeName(); runCurrent(); model.saveProfile(); runCurrent()
        assertEquals(AccountStage.Ready, model.state.stage); assertEquals(model.state.alias, api.account?.display_name)
    }
    @Test fun generatorOutageLeavesTheProfileEditableAndNeverDestroysAnExistingDraft() = runTest(dispatcher) {
        auth.identity = AuthIdentity("alice", "a@example.com", true); api.account = account(null)
        api.suggestionFailure = AccountFailure.Network; model.start(); runCurrent()
        assertEquals(AccountStage.Profile, model.state.stage); assertEquals(AccountNotice.Network, model.state.notice)
        model.aliasChanged("My own public name"); model.randomizeName(); runCurrent()
        assertEquals("My own public name", model.state.alias); assertNotNull(auth.identity)
        model.aliasChanged("My own public name"); advanceTimeBy(500); runCurrent()
        model.saveProfile(); runCurrent(); assertEquals(AccountStage.Ready, model.state.stage)
    }
    @Test fun nameChecksAreDebouncedAndSavingRequiresAnAvailableCurrentName() = runTest(dispatcher) {
        auth.identity = AuthIdentity("alice", "a@example.com", true); api.account = account(null)
        model.start(); runCurrent()
        model.aliasChanged("Moss"); advanceTimeBy(100); model.aliasChanged("Moss Walker"); runCurrent()
        advanceTimeBy(499); runCurrent(); assertTrue(api.checks.isEmpty())
        assertEquals(NameAvailability.Checking, model.state.nameAvailability)
        model.saveProfile(); runCurrent(); assertNull(api.account?.display_name)
        advanceTimeBy(1); runCurrent(); assertEquals(listOf("Moss Walker"), api.checks)
        assertEquals(NameAvailability.Available, model.state.nameAvailability)
        api.takenNames.add("Taken Walker"); model.aliasChanged("Taken Walker"); advanceTimeBy(500); runCurrent()
        assertEquals(NameAvailability.Taken, model.state.nameAvailability)
        model.saveProfile(); runCurrent(); assertNull(api.account?.display_name)
        api.checkFailure = AccountFailure.Network
        model.aliasChanged("Another Name"); advanceTimeBy(500); runCurrent()
        assertEquals(NameAvailability.Unavailable, model.state.nameAvailability)
        model.saveProfile(); runCurrent(); assertNull(api.account?.display_name)
        model.aliasChanged("ab"); advanceTimeBy(500); runCurrent()
        assertEquals(NameAvailability.Unknown, model.state.nameAvailability)
        assertEquals(3, api.checks.size)
    }
    @Test fun lateAvailabilityResponsesCannotChangeANewerDraftOrRestoreASignedOutSession() = runTest(dispatcher) {
        auth.identity = AuthIdentity("alice", "a@example.com", true); api.account = account(null)
        model.start(); runCurrent()
        api.checkGate = CompletableDeferred(); api.delayedName = "Old Draft"; api.takenNames.add("Old Draft")
        model.aliasChanged("Old Draft"); advanceTimeBy(500); runCurrent()
        model.aliasChanged("New Draft"); advanceTimeBy(500); runCurrent()
        assertEquals(NameAvailability.Available, model.state.nameAvailability)
        api.checkGate!!.complete(Unit); runCurrent()
        assertEquals("New Draft", model.state.alias); assertEquals(NameAvailability.Available, model.state.nameAvailability)
        api.checkGate = CompletableDeferred(); model.aliasChanged("Old Draft"); advanceTimeBy(500); runCurrent()
        model.signOut(); runCurrent(); api.checkGate!!.complete(Unit); runCurrent()
        assertEquals(AccountStage.Entry, model.state.stage); assertEquals("", model.state.alias)
        assertEquals(NameAvailability.Unknown, model.state.nameAvailability); assertNull(auth.identity)
    }
    @Test fun googleSignInWithMissingPoliciesKeepsSessionAndCanResumeWithoutBypassingConsent() = runTest(dispatcher) {
        api.configFailure = AccountFailure.PoliciesNotConfigured
        model.googleSignIn { "google-token" }; runCurrent()
        assertEquals(AccountStage.Connection, model.state.stage)
        assertEquals(AccountNotice.PoliciesNotConfigured, model.state.notice)
        assertNotNull(auth.identity); assertNull(api.account); assertTrue(api.keys.isEmpty())
        model.refresh(); runCurrent()
        assertEquals(AccountNotice.PoliciesNotConfigured, model.state.notice)
        assertTrue(api.keys.isEmpty())
        api.configFailure = null; model.refresh(); runCurrent()
        assertEquals(AccountStage.Consent, model.state.stage)
        assertNull(model.state.notice); assertFalse(model.state.agreed); assertNull(api.account)
        model.agreementChanged(true); model.acceptPolicies(); runCurrent()
        assertEquals(AccountStage.Profile, model.state.stage); assertEquals(1, api.keys.size)
    }
    @Test fun explicitTestingModeSkipsConsentWithoutRecordingAcceptanceAndLaterPromptsForRealPolicies() = runTest(dispatcher) {
        val realPolicies = api.policies
        api.policies = AccountConfig(null, null, null, null, null, policies_required = false)
        api.bootstrapFailure = true
        model.googleSignIn { "google-token" }; runCurrent()
        assertEquals(AccountStage.Connection, model.state.stage); assertNull(api.account)
        api.bootstrapFailure = false; model.refresh(); runCurrent()
        assertEquals(AccountStage.Profile, model.state.stage); assertFalse(model.state.agreed)
        assertEquals(api.keys[0], api.keys[1]); assertEquals(AccountPolicies(null, null), api.account?.accepted_policies)
        model.aliasChanged("Test Walker"); advanceTimeBy(500); runCurrent(); model.saveProfile(); runCurrent()
        assertEquals(AccountStage.Ready, model.state.stage)
        api.policies = realPolicies; model.refresh(); runCurrent()
        assertEquals(AccountStage.Consent, model.state.stage); assertFalse(model.state.agreed)
        model.agreementChanged(true); model.acceptPolicies(); runCurrent()
        assertEquals(AccountStage.Ready, model.state.stage)
        assertEquals(AccountPolicies("v1", "v1"), api.account?.accepted_policies)
    }
    @Test fun testingEmailSignupDoesNotRequireUnpublishedPoliciesButStillRequiresVerification() = runTest(dispatcher) {
        api.policies = AccountConfig(null, null, null, null, null, policies_required = false)
        model.loadPolicies(); runCurrent(); fill()
        model.submit(AccountMode.SignUp); runCurrent()
        assertEquals(AccountStage.VerifyEmail, model.state.stage); assertNull(api.account)
        auth.identity = auth.identity!!.copy(verified = true); model.checkVerification(); runCurrent()
        assertEquals(AccountStage.Profile, model.state.stage)
        assertEquals(AccountPolicies(null, null), api.account?.accepted_policies)
    }
    @Test fun bootstrapRetryKeepsOperationKeyAndDoesNotPretendSuccess() = runTest(dispatcher) {
        auth.identity = AuthIdentity("alice", "a@example.com", true); model.start(); runCurrent()
        api.bootstrapFailure = true; model.agreementChanged(true); model.acceptPolicies(); runCurrent()
        assertEquals(AccountStage.Connection, model.state.stage); assertNull(model.state.account)
        assertEquals(AccountNotice.Network, model.state.notice)
        api.bootstrapFailure = false; model.refresh(); runCurrent()
        assertEquals(2, api.keys.size); assertEquals(api.keys[0], api.keys[1]); assertEquals(AccountStage.Profile, model.state.stage)
    }
    @Test fun logoutWaitsForLateSignInAndClearsAllPrivateState() = runTest(dispatcher) {
        fill(); auth.gate = CompletableDeferred(); model.submit(AccountMode.SignIn); runCurrent()
        model.signOut(); runCurrent(); auth.gate!!.complete(Unit); runCurrent()
        assertNull(auth.identity); assertNull(model.state.identity); assertNull(model.state.account)
        assertEquals(AccountStage.Entry, model.state.stage); assertEquals("", model.state.email); assertEquals("", model.state.password)
    }
    @Test fun revokedSessionClearsAccountAndRequiresFreshSignIn() = runTest(dispatcher) {
        auth.identity = AuthIdentity("alice", "a@example.com", true); api.account = account("Walker")
        model.start(); runCurrent(); assertEquals(AccountStage.Ready, model.state.stage)
        api.getFailure = AccountFailure.InvalidSession; model.refresh(); runCurrent()
        assertEquals(AccountStage.Entry, model.state.stage); assertNull(model.state.account); assertNull(auth.identity)
        assertEquals(AccountNotice.SessionExpired, model.state.notice)
    }
    @Test fun wrongCredentialsAndRecoveryDoNotExposeWhetherAnEmailExists() = runTest(dispatcher) {
        fill(); auth.signInFailure = AccountFailure.InvalidSession; model.submit(AccountMode.SignIn); runCurrent()
        assertEquals(AccountNotice.Credentials, model.state.notice); assertEquals(AccountStage.Entry, model.state.stage)
        model.submit(AccountMode.Reset); runCurrent(); assertEquals(AccountNotice.ResetSent, model.state.notice)
    }
    @Test fun missingConfigurationAndCancelledGoogleNeverCreateSuccess() = runTest(dispatcher) {
        val unavailable = AccountViewModel(); unavailable.emailChanged("a@example.com"); unavailable.passwordChanged("testpass1")
        unavailable.submit(AccountMode.SignIn); runCurrent(); assertEquals(AccountNotice.Unavailable, unavailable.state.notice)
        model.googleSignIn { throw AccountException(AccountFailure.Cancelled) }; runCurrent()
        assertEquals(AccountStage.Entry, model.state.stage); assertFalse(model.state.busy); assertNull(model.state.notice)
    }
    @Test fun conflictRefreshesVersionButPreservesTheProposedAliasForReview() = runTest(dispatcher) {
        auth.identity = AuthIdentity("alice", "a@example.com", true); api.account = account("Walker")
        model.start(); runCurrent(); model.editProfile(); model.aliasChanged("New Alias"); advanceTimeBy(500); runCurrent()
        api.updateConflict = true; model.saveProfile(); runCurrent()
        assertEquals(AccountStage.Profile, model.state.stage); assertEquals("New Alias", model.state.alias)
        assertEquals(AccountNotice.Conflict, model.state.notice); assertEquals(2, model.state.account?.version)
        api.updateConflict = false; model.saveProfile(); runCurrent(); assertEquals(AccountStage.Ready, model.state.stage)
    }
    @Test fun preferenceSaveRefreshesConflictingVersionAndOnlyFinishesAfterASuccessfulWrite() = runTest(dispatcher) {
        auth.identity = AuthIdentity("alice", "a@example.com", true); api.account = account("Walker")
        model.start(); runCurrent(); var saved: AccountPreferences? = null
        api.updateConflict = true
        model.completeSetup(setOf("nature"), "guwahati") { saved = it }; runCurrent()
        assertNull(saved); assertEquals(AccountNotice.Conflict, model.state.notice); assertEquals(2, model.state.account?.version)
        api.updateConflict = false
        model.completeSetup(setOf("nature"), "guwahati") { saved = it }; runCurrent()
        assertEquals(AccountPreferences(listOf("nature"), "guwahati", true), saved)
        assertEquals(3, model.state.account?.version); assertEquals(AccountStage.Ready, model.state.stage)
    }
    @Test fun policyChangesRequireConsentAgainAndRejectInvalidAliases() = runTest(dispatcher) {
        auth.identity = AuthIdentity("alice", "a@example.com", true); api.account = account("Walker")
        api.policies = api.policies.copy(terms_version = "v2"); model.start(); runCurrent()
        assertEquals(AccountStage.Consent, model.state.stage); assertFalse(model.state.agreed)
        model.agreementChanged(true); model.acceptPolicies(); runCurrent(); model.editProfile()
        for (alias in listOf("ab", "x".repeat(33), "ab\u200Fc", "<name>")) {
            model.aliasChanged(alias); model.saveProfile(); assertEquals(AccountNotice.AliasInvalid, model.state.notice)
        }
    }
    @Test fun revocationWhileResolvingAProfileConflictClearsTheSession() = runTest(dispatcher) {
        auth.identity = AuthIdentity("alice", "a@example.com", true); api.account = account("Walker")
        model.start(); runCurrent(); model.editProfile(); model.aliasChanged("Proposed Name"); advanceTimeBy(500); runCurrent()
        api.updateConflict = true; api.getFailure = AccountFailure.InvalidSession
        model.saveProfile(); runCurrent()
        assertNull(auth.identity); assertNull(model.state.account); assertEquals(AccountStage.Entry, model.state.stage)
    }
    private fun account(name: String?) = Account("11111111-1111-4111-8111-111111111111", name, "2026-01-01T00:00:00Z", 1, AccountPolicies("v1", "v1"))
    private class FakeCache(var owner: String, var account: Account?) : AccountCache {
        override fun load(uid: String): Account? { if (uid != owner) clear(); return account }
        override fun save(uid: String, account: Account) { owner = uid; this.account = account.takeIf(::cacheableAccount) }
        override fun clear() { account = null }
    }
    private class FakeAuth : AuthGateway {
        var identity: AuthIdentity? = null; var sent = 0; var forcedTokens = 0; var reloads = 0
        var signInFailure: AccountFailure? = null; var gate: CompletableDeferred<Unit>? = null
        override fun current() = identity
        override suspend fun signIn(email: String, password: String) {
            signInFailure?.let { throw AccountException(it) }
            gate?.let { withContext(NonCancellable) { it.await() } }
            identity = AuthIdentity("alice", email, true)
        }
        override suspend fun signUp(email: String, password: String) { identity = AuthIdentity("alice", email, false) }
        override suspend fun google(token: String) { identity = AuthIdentity("google", "g@example.com", true) }
        override suspend fun reload(): AuthIdentity? { reloads++; return identity }
        override suspend fun token(force: Boolean): String { if (force) forcedTokens++; return "firebase-id-token" }
        override suspend fun sendVerification() { sent++ }
        override suspend fun reset(email: String) {}
        override suspend fun signOut() { identity = null }
    }
    private inner class FakeApi : AccountApi {
        var configGate: CompletableDeferred<Unit>? = null; var getGate: CompletableDeferred<Unit>? = null
        var configStarted = false; var getStarted = false
        var updateGate: CompletableDeferred<Unit>? = null; var updates = 0
        var account: Account? = null; var policies = AccountConfig("v1", "v1", "https://example.com/terms", "https://example.com/community", "https://example.com/privacy")
        var bootstrapFailure = false; var getFailure: AccountFailure? = null; var updateConflict = false
        var configFailure: AccountFailure? = null
        var suggestionFailure: AccountFailure? = null; var updateFailure: AccountFailure? = null; var suggestions = 0
        val checks = mutableListOf<String>(); val takenNames = mutableSetOf<String>()
        var checkFailure: AccountFailure? = null
        var checkGate: CompletableDeferred<Unit>? = null; var delayedName: String? = null
        val keys = mutableListOf<String>()
        override suspend fun config(): AccountConfig {
            configStarted = true; configGate?.await()
            configFailure?.let { throw AccountException(it) }; return policies
        }
        override suspend fun get(): Account {
            getStarted = true; getGate?.await()
            getFailure?.let { throw AccountException(it) }; return account ?: throw AccountException(AccountFailure.MissingAccount)
        }
        override suspend fun bootstrap(key: String, consent: AccountConsent): Account {
            keys.add(key); if (bootstrapFailure) throw AccountException(AccountFailure.Network)
            return (account ?: account(null)).copy(accepted_policies = AccountPolicies(consent.terms_version, consent.community_version)).also { account = it }
        }
        override suspend fun nameAvailability(name: String): NameAvailabilityResult {
            checks.add(name)
            if (name == delayedName) withContext(NonCancellable) { checkGate?.await() }
            checkFailure?.let { throw AccountException(it) }
            return NameAvailabilityResult(name, name !in takenNames)
        }
        override suspend fun suggestName(): NameSuggestion {
            suggestions++; suggestionFailure?.let { throw AccountException(it) }
            return NameSuggestion(listOf("Moonlit Cove Seeker", "Mossy Canyon Wanderer", "Golden Grove Scout")[((suggestions - 1) % 3)])
        }
        override suspend fun updatePreferences(version: Int, preferences: AccountPreferences): Account {
            if (updateConflict) { account = account!!.copy(version = 2); throw AccountException(AccountFailure.Conflict) }
            assertEquals(account!!.version, version)
            return account!!.copy(preferences = preferences, version = version + 1).also { account = it }
        }
        override suspend fun update(version: Int, name: String): Account {
            updates++; updateGate?.await()
            updateFailure?.let { throw AccountException(it) }
            if (updateConflict) { account = account!!.copy(version = 2); throw AccountException(AccountFailure.Conflict) }
            return account!!.copy(display_name = name, version = version + 1).also { account = it }
        }
    }
}

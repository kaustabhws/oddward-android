package com.oddward.app.account

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.oddward.app.BuildConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.text.Normalizer
import java.util.UUID

enum class AccountMode { SignIn, SignUp, Reset }
enum class AccountStage { Entry, Checking, VerifyEmail, Consent, Profile, Ready, Connection }
enum class NameAvailability { Unknown, Checking, Available, Taken, Unavailable }
enum class AccountNotice { Unavailable, PoliciesNotConfigured, ResetSent, VerificationSent, StillUnverified, Credentials, Network, RateLimited, WeakPassword, SessionExpired, Disabled, Conflict, AliasInvalid, AliasTaken }
data class AccountUiState(
    val email: String = "", val password: String = "", val confirmation: String = "", val agreed: Boolean = false,
    val alias: String = "", val issue: AccountIssue? = null, val notice: AccountNotice? = null,
    val stage: AccountStage = AccountStage.Entry, val busy: Boolean = false, val resendSeconds: Int = 0,
    val identity: AuthIdentity? = null, val config: AccountConfig? = null, val account: Account? = null,
    val nameAvailability: NameAvailability = NameAvailability.Unknown,
    val savingProfile: Boolean = false,
    val sessionConfirmed: Boolean = false,
)

class AccountViewModel(private val auth: AuthGateway = UnavailableAuth, private val api: AccountApi = UnavailableApi,
    private val cache: AccountCache = NoAccountCache) : ViewModel() {
    // Passwords and pending consent stay in memory. Only Firebase persists its own session.
    var state by mutableStateOf(run {
        val identity = auth.current()
        if (identity?.verified != true) cache.clear()
        val snapshot = identity?.takeIf { it.verified }?.let { cache.load(it.uid) }?.takeIf(::cacheableAccount)
        identity?.let { AccountUiState(stage = if (snapshot != null) AccountStage.Ready else AccountStage.Checking,
            identity = it, account = snapshot, alias = snapshot?.display_name.orEmpty()) } ?: AccountUiState()
    })
        private set
    private var task: Job? = null
    private var cooldown: Job? = null
    private var nameCheck: Job? = null
    private var accepted: AccountConsent? = null
    private var bootstrapKey: String? = null
    private var restoring = false
    private var signingOut = false

    fun emailChanged(value: String) { if (!state.busy) state = state.copy(email = value, issue = null, notice = null) }
    fun passwordChanged(value: String) { if (!state.busy) state = state.copy(password = value, issue = null, notice = null) }
    fun confirmationChanged(value: String) { if (!state.busy) state = state.copy(confirmation = value, issue = null, notice = null) }
    fun agreementChanged(value: Boolean) { if (!state.busy) state = state.copy(agreed = value, issue = null) }
    private fun validAlias(value: String) = value.codePointCount(0, value.length) in 3..32 &&
        !Regex("[\\p{Cc}\\p{Cf}<>]").containsMatchIn(value)
    fun aliasChanged(value: String) {
        if (state.busy) return
        nameCheck?.cancel()
        val name = Normalizer.normalize(value.trim(), Normalizer.Form.NFC)
        val valid = validAlias(name) && state.stage == AccountStage.Profile && state.account != null
        state = state.copy(alias = value, notice = null,
            nameAvailability = if (valid) NameAvailability.Checking else NameAvailability.Unknown)
        if (!valid) return
        val identity = state.identity?.uid
        nameCheck = viewModelScope.launch {
            try {
                delay(500)
                val result = api.nameAvailability(name)
                currentCoroutineContext().ensureActive()
                if (state.identity?.uid == identity && state.stage == AccountStage.Profile)
                    state = state.copy(nameAvailability = if (result.available) NameAvailability.Available else NameAvailability.Taken)
            } catch (e: CancellationException) { throw e }
            catch (e: AccountException) {
                currentCoroutineContext().ensureActive()
                state = state.copy(nameAvailability = NameAvailability.Unavailable)
                if (e.failure in listOf(AccountFailure.InvalidSession, AccountFailure.Disabled, AccountFailure.RateLimited)) failed(e.failure)
            } catch (_: Exception) { currentCoroutineContext().ensureActive(); state = state.copy(nameAvailability = NameAvailability.Unavailable) }
        }
    }
    fun clearForm() { state = state.copy(password = "", confirmation = "", agreed = false, issue = null, notice = null) }

    private fun operation(block: suspend () -> Unit) {
        if (state.busy || signingOut) return
        state = state.copy(busy = true, notice = null, issue = null)
        task = viewModelScope.launch {
            try { block() }
            catch (e: CancellationException) { throw e }
            catch (e: AccountException) { failed(e.failure) }
            catch (_: Exception) { failed(AccountFailure.Unavailable) }
            finally { state = state.copy(busy = false, savingProfile = false) }
        }
    }
    private suspend fun failed(failure: AccountFailure) {
        if (failure == AccountFailure.Cancelled) return
        if (failure == AccountFailure.InvalidSession || failure == AccountFailure.Disabled) {
            cache.clear()
            auth.signOut(); accepted = null; bootstrapKey = null; cooldown?.cancel()
            nameCheck?.cancel()
            state = AccountUiState(notice = if (failure == AccountFailure.Disabled) AccountNotice.Disabled else AccountNotice.SessionExpired)
            return
        }
        if (failure == AccountFailure.NotVerified) {
            cache.clear(); state = state.copy(stage = AccountStage.VerifyEmail, account = null, alias = "", sessionConfirmed = false)
        }
        if (failure == AccountFailure.AliasTaken) state = state.copy(nameAvailability = NameAvailability.Taken)
        if (failure == AccountFailure.PolicyChanged) {
            cache.clear()
            accepted = null; bootstrapKey = null
            state = state.copy(stage = AccountStage.Consent, agreed = false, config = null, sessionConfirmed = false)
            try { state = state.copy(config = api.config()) } catch (e: Exception) { if (e is CancellationException) throw e }
        }
        if (failure == AccountFailure.Conflict && state.account != null) {
            try { state = state.copy(account = api.get()) }
            catch (e: AccountException) {
                failed(if (e.failure == AccountFailure.Conflict) AccountFailure.Unavailable else e.failure); return
            }
        }
        state = state.copy(stage = if (state.stage == AccountStage.Checking) AccountStage.Connection else state.stage,
            notice = when (failure) {
                AccountFailure.PoliciesNotConfigured -> AccountNotice.PoliciesNotConfigured
                AccountFailure.Credentials -> AccountNotice.Credentials
                AccountFailure.Network -> AccountNotice.Network
                AccountFailure.RateLimited -> AccountNotice.RateLimited
                AccountFailure.WeakPassword -> AccountNotice.WeakPassword
                AccountFailure.Conflict -> AccountNotice.Conflict
                AccountFailure.AliasTaken -> AccountNotice.AliasTaken
                AccountFailure.NotVerified -> AccountNotice.StillUnverified
                else -> AccountNotice.Unavailable
            })
    }
    fun start() {
        if (restoring) return
        restoring = true
        if (auth.current() == null) { cache.clear(); state = AccountUiState(); return }
        if (state.stage != AccountStage.Ready) state = state.copy(stage = AccountStage.Checking)
        operation { synchronize() }
    }
    fun refresh() {
        if (state.busy) return
        if (auth.current() == null) { cache.clear(); nameCheck?.cancel(); state = AccountUiState(notice = AccountNotice.SessionExpired); return }
        state = state.copy(sessionConfirmed = false)
        operation { synchronize() }
    }
    fun loadPolicies() {
        if (state.config != null || state.busy) return
        operation { state = state.copy(config = api.config()) }
    }
    private fun consent(): AccountConsent {
        if (!state.agreed) throw AccountException(AccountFailure.Unavailable)
        val c = state.config ?: throw AccountException(AccountFailure.NotConfigured)
        return AccountConsent(c.terms_version, c.community_version)
    }
    fun submit(mode: AccountMode) {
        if (state.busy) return
        val issue = when (mode) {
            AccountMode.SignIn -> validateSignIn(state.email, state.password)
            AccountMode.SignUp -> validateSignUp(state.email, state.password, state.confirmation,
                state.agreed || state.config?.policies_required == false)
            AccountMode.Reset -> validateEmail(state.email)
        }
        if (issue != null) { state = state.copy(issue = issue); return }
        val email = state.email.trim(); val password = state.password
        operation {
            if (mode == AccountMode.Reset) {
                auth.reset(email); state = state.copy(notice = AccountNotice.ResetSent); return@operation
            }
            if (mode == AccountMode.SignUp) {
                accepted = if (state.config?.policies_required == false) null else consent()
                bootstrapKey = UUID.randomUUID().toString()
                auth.signUp(email, password)
            } else {
                accepted = null; bootstrapKey = null
                try { auth.signIn(email, password) }
                catch (e: AccountException) {
                    if (e.failure == AccountFailure.InvalidSession) throw AccountException(AccountFailure.Credentials)
                    throw e
                }
            }
            currentCoroutineContext().ensureActive()
            state = state.copy(password = "", confirmation = "", agreed = false)
            synchronize()
            if (mode == AccountMode.SignUp && state.stage == AccountStage.VerifyEmail) sendVerificationNow()
        }
    }
    fun googleSignIn(requestToken: suspend () -> String) = operation {
        accepted = null; bootstrapKey = null
        auth.google(requestToken())
        currentCoroutineContext().ensureActive()
        state = state.copy(password = "", confirmation = "", agreed = false)
        synchronize()
    }
    private suspend fun synchronize() {
        val previous = state.identity
        val wasVerifying = state.stage == AccountStage.VerifyEmail || previous?.verified == false
        // The private API verifies cached sessions live; reload is only needed to discover email verification.
        val identity = auth.current()?.takeIf { it.verified } ?: auth.reload()
            ?: throw AccountException(AccountFailure.InvalidSession)
        if (previous?.uid != identity.uid) cache.clear()
        state = state.copy(identity = identity,
            account = if (previous?.uid == identity.uid) state.account else null,
            alias = if (previous?.uid == identity.uid) state.alias else "",
            sessionConfirmed = previous?.uid == identity.uid && state.sessionConfirmed)
        if (!identity.verified) { cache.clear(); state = state.copy(stage = AccountStage.VerifyEmail, account = null, alias = "", sessionConfirmed = false); return }
        state = state.copy(stage = if (state.stage == AccountStage.Ready && previous?.uid == identity.uid)
            AccountStage.Ready else AccountStage.Checking)
        // Verification changes token claims; ordinary requests already refresh expired tokens and retry a 401.
        if (wasVerifying) auth.token(force = true)
        val (policies, account) = coroutineScope {
            val config = async { api.config() }
            val profile = async {
                try { api.get() } catch (e: AccountException) {
                    if (e.failure != AccountFailure.MissingAccount) throw e
                    currentCoroutineContext().ensureActive()
                    cache.clear(); state = state.copy(stage = AccountStage.Checking, account = null, alias = "", sessionConfirmed = false)
                    null
                }
            }
            config.await() to profile.await()
        }
        state = state.copy(config = policies)
        if (!policies.policies_required) {
            val key = bootstrapKey ?: UUID.randomUUID().toString().also { bootstrapKey = it }
            finishAccount(account ?: api.bootstrap(key, AccountConsent(null, null)))
            return
        }
        val needsConsent = account == null || account.accepted_policies.terms_version != policies.terms_version ||
            account.accepted_policies.community_version != policies.community_version
        if (needsConsent) {
            val pending = accepted
            if (pending == null || pending.terms_version != policies.terms_version || pending.community_version != policies.community_version) {
                cache.clear(); state = state.copy(stage = AccountStage.Consent, account = account, agreed = false, sessionConfirmed = false); return
            }
            val key = bootstrapKey ?: UUID.randomUUID().toString().also { bootstrapKey = it }
            finishAccount(api.bootstrap(key, pending))
        } else finishAccount(account)
    }
    private suspend fun finishAccount(account: Account) {
        currentCoroutineContext().ensureActive()
        accepted = null; bootstrapKey = null
        nameCheck?.cancel()
        state = state.copy(account = account, alias = account.display_name.orEmpty(),
            stage = if (account.display_name == null) AccountStage.Profile else AccountStage.Ready, agreed = false,
            nameAvailability = NameAvailability.Unknown, sessionConfirmed = true)
        state.identity?.uid?.let { cache.save(it, account) }
        if (account.display_name == null) state = state.copy(alias = api.suggestName().display_name, nameAvailability = NameAvailability.Available)
    }
    fun randomizeName() {
        if (state.busy || !state.sessionConfirmed || state.stage != AccountStage.Profile || state.account == null) return
        nameCheck?.cancel()
        state = state.copy(nameAvailability = NameAvailability.Unknown)
        operation {
            try { state = state.copy(alias = api.suggestName().display_name, nameAvailability = NameAvailability.Available) }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { state = state.copy(nameAvailability = NameAvailability.Unavailable); throw e }
        }
    }
    fun acceptPolicies() {
        if (!state.agreed) { state = state.copy(issue = AccountIssue.TermsRequired); return }
        operation {
            val next = consent()
            if (next != accepted) { accepted = next; bootstrapKey = UUID.randomUUID().toString() }
            synchronize()
        }
    }
    fun saveProfile() {
        if (state.busy || signingOut || !state.sessionConfirmed) return
        val alias = Normalizer.normalize(state.alias.trim(), Normalizer.Form.NFC)
        if (!validAlias(alias)) {
            state = state.copy(notice = AccountNotice.AliasInvalid); return
        }
        if (state.nameAvailability != NameAvailability.Available) return
        state = state.copy(savingProfile = true)
        operation {
            val account = state.account ?: throw AccountException(AccountFailure.InvalidSession)
            finishAccount(api.update(account.version, alias))
        }
    }
    fun completeSetup(interests: Set<String>, locality: String, onSaved: (AccountPreferences) -> Unit = {}) {
        if (!state.sessionConfirmed) return
        val preferences = AccountPreferences(interests.sorted(), locality, true)
        if (!com.oddward.app.discovery.validPreferences(preferences)) return
        operation {
            val account = state.account ?: throw AccountException(AccountFailure.InvalidSession)
            val updated = api.updatePreferences(account.version, preferences)
            finishAccount(updated)
            onSaved(updated.preferences)
        }
    }
    fun editProfile() { if (!state.busy && state.sessionConfirmed) state = state.copy(stage = AccountStage.Profile, notice = null, nameAvailability = NameAvailability.Available) }
    fun cancelProfile() {
        if (!state.busy && state.account?.display_name != null) {
            nameCheck?.cancel()
            state = state.copy(stage = AccountStage.Ready, alias = state.account!!.display_name!!, notice = null)
        }
    }
    private suspend fun sendVerificationNow() {
        auth.sendVerification()
        state = state.copy(notice = AccountNotice.VerificationSent, resendSeconds = 60)
        cooldown?.cancel()
        cooldown = viewModelScope.launch {
            while (state.resendSeconds > 0) { delay(1000); state = state.copy(resendSeconds = (state.resendSeconds - 1).coerceAtLeast(0)) }
        }
    }
    fun resendVerification() { if (state.resendSeconds == 0) operation { sendVerificationNow() } }
    fun checkVerification() = operation {
        synchronize()
        if (state.stage == AccountStage.VerifyEmail) state = state.copy(notice = AccountNotice.StillUnverified)
    }
    fun signOut() {
        if (signingOut) return
        cache.clear()
        signingOut = true
        val pending = task
        pending?.cancel(); cooldown?.cancel()
        nameCheck?.cancel()
        state = AccountUiState(stage = AccountStage.Checking, busy = true)
        task = viewModelScope.launch {
            pending?.join()
            try { auth.signOut() } finally {
                cache.clear(); accepted = null; bootstrapKey = null; state = AccountUiState(); signingOut = false
            }
        }
    }
    companion object {
        fun factory(context: Context): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                val auth = FirebaseGateway.create(context.applicationContext)
                return AccountViewModel(auth, RemoteAccountApi.create(BuildConfig.API_BASE_URL, auth), LocalAccountCache(context.applicationContext, BuildConfig.API_BASE_URL)) as T
            }
        }
    }
}

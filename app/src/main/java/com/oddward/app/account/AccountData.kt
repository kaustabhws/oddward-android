package com.oddward.app.account

import kotlinx.serialization.Serializable

@Serializable
data class AccountPolicies(val terms_version: String?, val community_version: String?)
@Serializable
data class AccountPreferences(val interests: List<String> = emptyList(), val locality_slug: String? = null, val setup_complete: Boolean = false)
@Serializable
data class Account(val id: String, val display_name: String?, val created_at: String, val version: Int,
    val accepted_policies: AccountPolicies, val preferences: AccountPreferences = AccountPreferences())
@Serializable
data class AccountConfig(val terms_version: String?, val community_version: String?, val terms_url: String?, val community_url: String?, val privacy_url: String?, val policies_required: Boolean = true)
@Serializable
data class AccountConsent(val terms_version: String?, val community_version: String?)
@Serializable
data class ProfileUpdate(val display_name: String)
@Serializable
data class NameSuggestion(val display_name: String)
@Serializable
data class NameAvailabilityResult(val display_name: String, val available: Boolean)

data class AuthIdentity(val uid: String, val email: String?, val verified: Boolean)
enum class AccountFailure { NotConfigured, PoliciesNotConfigured, Credentials, Network, RateLimited, WeakPassword, InvalidSession, NotVerified, Disabled, MissingAccount, Conflict, AliasTaken, PolicyChanged, Unavailable, Cancelled }
class AccountException(val failure: AccountFailure) : Exception(failure.name)

interface AuthGateway {
    fun current(): AuthIdentity?
    suspend fun signIn(email: String, password: String)
    suspend fun signUp(email: String, password: String)
    suspend fun google(token: String)
    suspend fun reload(): AuthIdentity?
    suspend fun token(force: Boolean = false): String
    suspend fun sendVerification()
    suspend fun reset(email: String)
    suspend fun signOut()
}
interface AccountApi {
    suspend fun config(): AccountConfig
    suspend fun get(): Account
    suspend fun bootstrap(key: String, consent: AccountConsent): Account
    suspend fun update(version: Int, name: String): Account
    suspend fun updatePreferences(version: Int, preferences: AccountPreferences): Account = throw AccountException(AccountFailure.NotConfigured)
    suspend fun suggestName(): NameSuggestion
    suspend fun nameAvailability(name: String): NameAvailabilityResult
}
object UnavailableAuth : AuthGateway {
    override fun current(): AuthIdentity? = null
    private fun unavailable(): Nothing = throw AccountException(AccountFailure.NotConfigured)
    override suspend fun signIn(email: String, password: String) = unavailable()
    override suspend fun signUp(email: String, password: String) = unavailable()
    override suspend fun google(token: String) = unavailable()
    override suspend fun reload(): AuthIdentity? = unavailable()
    override suspend fun token(force: Boolean): String = unavailable()
    override suspend fun sendVerification() = unavailable()
    override suspend fun reset(email: String) = unavailable()
    override suspend fun signOut() {}
}
object UnavailableApi : AccountApi {
    private fun unavailable(): Nothing = throw AccountException(AccountFailure.NotConfigured)
    override suspend fun config(): AccountConfig = unavailable()
    override suspend fun get(): Account = unavailable()
    override suspend fun bootstrap(key: String, consent: AccountConsent): Account = unavailable()
    override suspend fun update(version: Int, name: String): Account = unavailable()
    override suspend fun suggestName(): NameSuggestion = unavailable()
    override suspend fun nameAvailability(name: String): NameAvailabilityResult = unavailable()
}

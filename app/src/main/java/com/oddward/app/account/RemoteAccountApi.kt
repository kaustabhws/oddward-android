package com.oddward.app.account

import com.oddward.app.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.ConnectionSpec
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.ResponseBody
import retrofit2.Response
import retrofit2.Retrofit
import retrofit2.http.*
import java.io.IOException
import java.util.concurrent.TimeUnit

interface AccountService {
    @GET("v1/config") suspend fun config(): Response<ResponseBody>
    @GET("v1/me") suspend fun get(@Header("Authorization") authorization: String): Response<ResponseBody>
    @POST("v1/me/bootstrap") suspend fun bootstrap(@Header("Authorization") authorization: String,
        @Header("Idempotency-Key") key: String, @Body body: RequestBody): Response<ResponseBody>
    @PATCH("v1/me") suspend fun update(@Header("Authorization") authorization: String,
        @Header("If-Match") version: String, @Body body: RequestBody): Response<ResponseBody>
    @PATCH("v1/me/preferences") suspend fun preferences(@Header("Authorization") authorization: String,
        @Header("If-Match") version: String, @Body body: RequestBody): Response<ResponseBody>
    @POST("v1/me/name-suggestion") suspend fun suggestName(@Header("Authorization") authorization: String): Response<ResponseBody>
    @POST("v1/me/name-availability") suspend fun nameAvailability(@Header("Authorization") authorization: String,
        @Body body: RequestBody): Response<ResponseBody>
}
@Serializable private data class ApiError(val error: ErrorDetail)
@Serializable private data class ErrorDetail(val code: String)

class RemoteAccountApi internal constructor(private val service: AccountService, private val auth: AuthGateway) : AccountApi {
    private val json = Json { ignoreUnknownKeys = true }
    private suspend inline fun <reified T> read(response: Response<ResponseBody>): T = withContext(Dispatchers.IO) {
        val text = (if (response.isSuccessful) response.body() else response.errorBody())?.use { body ->
            val source = body.source()
            if (source.request(65537)) throw AccountException(AccountFailure.Unavailable)
            source.readUtf8()
        } ?: throw AccountException(AccountFailure.Unavailable)
        if (!response.isSuccessful) {
            val code = runCatching { json.decodeFromString<ApiError>(text).error.code }.getOrNull()
            throw AccountException(when {
                response.code() == 503 && code == "POLICIES_NOT_CONFIGURED" -> AccountFailure.PoliciesNotConfigured
                code == "EMAIL_NOT_VERIFIED" -> AccountFailure.NotVerified
                code == "ACCOUNT_DISABLED" -> AccountFailure.Disabled
                code == "POLICIES_CHANGED" -> AccountFailure.PolicyChanged
                code == "DISPLAY_NAME_TAKEN" -> AccountFailure.AliasTaken
                response.code() == 401 -> AccountFailure.InvalidSession
                response.code() == 412 -> AccountFailure.Conflict
                response.code() == 404 && code == "ACCOUNT_NOT_FOUND" -> AccountFailure.MissingAccount
                response.code() == 429 -> AccountFailure.RateLimited
                else -> AccountFailure.Unavailable
            })
        }
        try { json.decodeFromString<T>(text) } catch (_: IllegalArgumentException) { throw AccountException(AccountFailure.Unavailable) }
    }
    private suspend fun authenticated(call: suspend (String) -> Response<ResponseBody>): Response<ResponseBody> {
        try {
            val first = call("Bearer ${auth.token()}")
            if (first.code() != 401) return first
            first.errorBody()?.close()
            return call("Bearer ${auth.token(force = true)}")
        } catch (_: IOException) { throw AccountException(AccountFailure.Network) }
    }
    override suspend fun config(): AccountConfig {
        val result = try { read<AccountConfig>(service.config()) } catch (_: IOException) { throw AccountException(AccountFailure.Network) }
        if (!result.policies_required) {
            if (!(BuildConfig.DEBUG || BuildConfig.INTERNAL_TESTING) || listOf(result.terms_url, result.community_url, result.privacy_url,
                    result.terms_version, result.community_version).any { it != null })
                throw AccountException(AccountFailure.PoliciesNotConfigured)
            return result
        }
        if (listOf(result.terms_url, result.community_url, result.privacy_url).any { it?.toHttpUrlOrNull()?.isHttps != true } ||
            listOf(result.terms_version, result.community_version).any { it == null || !Regex("[a-zA-Z0-9._-]{1,64}").matches(it) })
            throw AccountException(AccountFailure.Unavailable)
        return result
    }
    override suspend fun get(): Account = read(authenticated { service.get(it) })
    override suspend fun bootstrap(key: String, consent: AccountConsent): Account = read(authenticated {
        service.bootstrap(it, key, json.encodeToString(consent).toRequestBody("application/json".toMediaType()))
    })
    override suspend fun update(version: Int, name: String): Account = read(authenticated {
        service.update(it, "\"$version\"", json.encodeToString(ProfileUpdate(name)).toRequestBody("application/json".toMediaType()))
    })
    override suspend fun updatePreferences(version: Int, preferences: AccountPreferences): Account = read(authenticated {
        service.preferences(it, "\"$version\"", json.encodeToString(preferences).toRequestBody("application/json".toMediaType()))
    })
    override suspend fun suggestName(): NameSuggestion {
        val result = read<NameSuggestion>(authenticated { service.suggestName(it) })
        if (result.display_name.codePointCount(0, result.display_name.length) !in 3..32 ||
            Regex("[\\p{Cc}\\p{Cf}<>]").containsMatchIn(result.display_name)) throw AccountException(AccountFailure.Unavailable)
        return result
    }
    override suspend fun nameAvailability(name: String): NameAvailabilityResult {
        val result = read<NameAvailabilityResult>(authenticated {
            service.nameAvailability(it, json.encodeToString(ProfileUpdate(name)).toRequestBody("application/json".toMediaType()))
        })
        if (result.display_name != name) throw AccountException(AccountFailure.Unavailable)
        return result
    }
    companion object {
        internal val httpClient: OkHttpClient by lazy {
            OkHttpClient.Builder().followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false)
                .connectionSpecs(listOf(ConnectionSpec.MODERN_TLS)).callTimeout(15, TimeUnit.SECONDS).build()
        }
        fun create(baseUrl: String, auth: AuthGateway): AccountApi {
            val url = baseUrl.toHttpUrlOrNull()
            if (url == null || !url.isHttps || url.username.isNotEmpty() || url.password.isNotEmpty() || url.encodedPath != "/" || url.query != null || url.fragment != null)
                return UnavailableApi
            return RemoteAccountApi(Retrofit.Builder().baseUrl(url).client(httpClient).build().create(AccountService::class.java), auth)
        }
    }
}

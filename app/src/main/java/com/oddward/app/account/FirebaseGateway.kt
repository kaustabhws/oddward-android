package com.oddward.app.account

import android.app.Activity
import android.content.Context
import android.util.Base64
import androidx.credentials.CredentialManager
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.NoCredentialException
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseNetworkException
import com.google.firebase.FirebaseTooManyRequestsException
import com.google.firebase.auth.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.security.SecureRandom

class FirebaseGateway(private val auth: FirebaseAuth, context: Context) : AuthGateway {
    private val credentials = CredentialManager.create(context.applicationContext)
    private val authMutex = Mutex()
    override fun current(): AuthIdentity? = auth.currentUser?.let { AuthIdentity(it.uid, it.email, it.isEmailVerified) }
    private suspend fun <T> firebase(action: suspend () -> T): T = try { action() } catch (e: Exception) {
        if (e is CancellationException) throw e
        if (e is AccountException) throw e
        throw AccountException(when (e) {
            is FirebaseNetworkException -> AccountFailure.Network
            is FirebaseTooManyRequestsException -> AccountFailure.RateLimited
            is FirebaseAuthWeakPasswordException -> AccountFailure.WeakPassword
            is FirebaseAuthInvalidUserException -> if (e.errorCode == "ERROR_USER_DISABLED") AccountFailure.Disabled else AccountFailure.InvalidSession
            is FirebaseAuthInvalidCredentialsException, is FirebaseAuthUserCollisionException -> AccountFailure.Credentials
            else -> AccountFailure.Unavailable
        })
    }
    private suspend fun authenticate(action: suspend () -> Unit) = authMutex.withLock {
        // Firebase Tasks cannot be cancelled: wait for completion before allowing logout/account switching.
        try { withContext(NonCancellable) { firebase(action) }; currentCoroutineContext().ensureActive() }
        catch (e: CancellationException) { auth.signOut(); throw e }
    }
    override suspend fun signIn(email: String, password: String) = authenticate { auth.signInWithEmailAndPassword(email, password).await(); Unit }
    override suspend fun signUp(email: String, password: String) = authenticate { auth.createUserWithEmailAndPassword(email, password).await(); Unit }
    override suspend fun google(token: String) = authenticate { auth.signInWithCredential(GoogleAuthProvider.getCredential(token, null)).await(); Unit }
    override suspend fun reload(): AuthIdentity? = firebase { auth.currentUser?.reload()?.await(); current() }
    override suspend fun token(force: Boolean): String = firebase {
        auth.currentUser?.getIdToken(force)?.await()?.token ?: throw AccountException(AccountFailure.InvalidSession)
    }
    override suspend fun sendVerification() = firebase {
        val user = auth.currentUser ?: throw AccountException(AccountFailure.InvalidSession)
        user.sendEmailVerification().await(); Unit
    }
    override suspend fun reset(email: String) {
        try { firebase { auth.sendPasswordResetEmail(email).await() } }
        catch (e: AccountException) { if (e.failure != AccountFailure.InvalidSession) throw e }
    }
    override suspend fun signOut() = authMutex.withLock {
        auth.signOut()
        // Clearing the account picker is best effort; local Firebase sign-out already completed.
        try { credentials.clearCredentialState(ClearCredentialStateRequest()) } catch (_: Exception) { }
    }
    companion object {
        fun create(context: Context): AuthGateway = try {
            val app = FirebaseApp.getApps(context).firstOrNull { it.name == FirebaseApp.DEFAULT_APP_NAME } ?: FirebaseApp.initializeApp(context)
            if (app == null) UnavailableAuth else FirebaseGateway(FirebaseAuth.getInstance(app), context)
        } catch (_: IllegalStateException) { UnavailableAuth }

        suspend fun googleToken(activity: Activity, clientId: String): String {
            if (!clientId.endsWith(".apps.googleusercontent.com")) throw AccountException(AccountFailure.NotConfigured)
            val nonce = Base64.encodeToString(ByteArray(32).also { SecureRandom().nextBytes(it) }, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
            try {
                val request = GetCredentialRequest.Builder().addCredentialOption(GetSignInWithGoogleOption.Builder(clientId).setNonce(nonce).build()).build()
                val result = CredentialManager.create(activity).getCredential(activity, request)
                if (result.credential.type != GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL)
                    throw AccountException(AccountFailure.Credentials)
                val token = GoogleIdTokenCredential.createFrom(result.credential.data).idToken
                val claims = JSONObject(String(Base64.decode(token.split('.')[1], Base64.URL_SAFE), Charsets.UTF_8))
                if (claims.optString("nonce") != nonce) throw AccountException(AccountFailure.Credentials)
                return token
            } catch (_: GetCredentialCancellationException) { throw AccountException(AccountFailure.Cancelled) }
            catch (_: NoCredentialException) { throw AccountException(AccountFailure.Credentials) }
            catch (e: CancellationException) { throw e }
            catch (e: AccountException) { throw e }
            catch (_: Exception) { throw AccountException(AccountFailure.Unavailable) }
        }
    }
}

package com.oddward.app.account

import android.content.Context
import com.google.firebase.FirebaseApp
import com.oddward.app.discovery.validPreferences
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.util.UUID

/** A display snapshot, never a credential or proof that a session is valid. */
interface AccountCache {
    fun load(uid: String): Account?
    fun save(uid: String, account: Account)
    fun clear()
}
object NoAccountCache : AccountCache {
    override fun load(uid: String): Account? = null
    override fun save(uid: String, account: Account) { }
    override fun clear() { }
}
@Serializable internal data class AccountSnapshot(val uid: String, val scope: String, val account: Account, val schema: Int = 1)
internal val snapshotJson = Json { encodeDefaults = true }
internal fun cacheableAccount(account: Account): Boolean {
    val name = account.display_name ?: return false
    return runCatching { UUID.fromString(account.id).toString() == account.id }.getOrDefault(false) &&
        account.version in 1..999999999 && name.codePointCount(0, name.length) in 3..32 &&
        !Regex("[\\p{Cc}\\p{Cf}<>]").containsMatchIn(name) && validPreferences(account.preferences) && account.preferences.setup_complete
}
internal fun decodeSnapshot(raw: String, uid: String, scope: String): Account? {
    if (raw.length > 16384) return null
    return runCatching {
        val record = snapshotJson.decodeFromString<AccountSnapshot>(raw)
        record.account.takeIf { record.schema == 1 && record.uid == uid && record.scope == scope && cacheableAccount(it) }
    }.getOrNull()
}

class LocalAccountCache(context: Context, baseUrl: String) : AccountCache {
    private val prefs = context.applicationContext.getSharedPreferences("account_snapshot", Context.MODE_PRIVATE)
    private val project = FirebaseApp.getApps(context).firstOrNull { it.name == FirebaseApp.DEFAULT_APP_NAME }?.options?.projectId.orEmpty()
    private val scope = "$baseUrl|$project"
    override fun load(uid: String): Account? {
        val raw = runCatching { prefs.getString("snapshot", null) }.getOrNull() ?: return null
        return decodeSnapshot(raw, uid, scope).also { if (it == null) clear() }
    }
    override fun save(uid: String, account: Account) {
        if (!cacheableAccount(account)) { clear(); return }
        val raw = snapshotJson.encodeToString(AccountSnapshot(uid, scope, account))
        if (raw.length <= 16384) prefs.edit().putString("snapshot", raw).apply() else clear()
    }
    override fun clear() { prefs.edit().clear().apply() }
}

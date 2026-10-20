package com.oddward.app.offline

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.room.Room
import androidx.work.*
import com.google.firebase.FirebaseApp
import com.oddward.app.BuildConfig
import com.oddward.app.account.FirebaseGateway
import com.oddward.app.discovery.RemoteDiscoveryApi
import com.oddward.app.lists.RemoteListApi
import com.oddward.app.saves.RemoteSaveApi
import kotlinx.coroutines.*
import java.io.File
import java.util.concurrent.TimeUnit

class OfflineRuntime private constructor(val context: Context) {
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val auth = FirebaseGateway.create(context)
    val repository = OfflineRepository(Room.databaseBuilder(context, OfflineDatabase::class.java, "oddward-private.db").build(),
        RemoteSaveApi.create(BuildConfig.API_BASE_URL, auth), RemoteListApi.create(BuildConfig.API_BASE_URL, auth),
        RemoteSyncApi(BuildConfig.API_BASE_URL.ifBlank { "https://invalid.invalid/" }, auth),
        { auth.current()?.uid }, BuildConfig.API_BASE_URL + ":" + runCatching { FirebaseApp.getInstance().options.projectId }.getOrNull(),
        File(context.filesDir, "offline-media"), { auth.signOut() }, schedule = ::schedule, connected = ::connected)
    val saves = CachedSaves(repository)
    val lists = CachedLists(repository)
    val discovery = CachedDiscovery(RemoteDiscoveryApi.create(BuildConfig.API_BASE_URL), repository, ::connected)
    fun currentUid() = auth.current()?.takeIf { it.verified }?.uid
    suspend fun activate(uid: String?, confirmed: Boolean) {
        try { repository.activate(uid, confirmed, auth.current()?.verified == true) } catch (e: CancellationException) { throw e } catch (e: Exception) { repository.invalidate(); repository.reportFailure(e); return }
        if (uid == null) WorkManager.getInstance(context).cancelAllWorkByTag("oddward-private")
        else if (confirmed) { schedule(false); if (repository.state.value.packs.any { it.wifiOnly && it.status in listOf("queued", "downloading") }) schedule(true) }
    }
    fun schedule(wifi: Boolean = false) {
        if (auth.current()?.uid == null) return
        val manager = WorkManager.getInstance(context)
        if (!wifi) manager.enqueueUniqueWork("oddward-private-sync", ExistingWorkPolicy.APPEND_OR_REPLACE,
            OneTimeWorkRequestBuilder<PrivateSyncWorker>().setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS).addTag("oddward-private").build())
        manager.enqueueUniqueWork(if (wifi) "oddward-download-wifi" else "oddward-download-any", ExistingWorkPolicy.APPEND_OR_REPLACE,
            OneTimeWorkRequestBuilder<PrivateDownloadWorker>().setInputData(workDataOf("unmetered" to wifi)).setConstraints(Constraints.Builder().setRequiredNetworkType(if (wifi) NetworkType.UNMETERED else NetworkType.CONNECTED).build())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 60, TimeUnit.SECONDS).addTag("oddward-private").build())
    }
    fun launch(uid: String, action: suspend OfflineRepository.() -> Unit) {
        appScope.launch {
            if (auth.current()?.uid != uid || repository.state.value.uid != uid) return@launch
            try { repository.action() } catch (e: CancellationException) { throw e } catch (e: Exception) {
                if (auth.current()?.uid != uid || repository.state.value.uid != uid) return@launch
                if ((e as? com.oddward.app.saves.SaveException)?.failure == com.oddward.app.saves.SaveFailure.Session && auth.current()?.uid == uid) { repository.reject(uid) }
                else repository.reportFailure(e)
            }
        }
    }
    suspend fun refresh(uid: String): Boolean = withContext(Dispatchers.IO) {
        if (auth.current()?.uid != uid || repository.state.value.uid != uid) return@withContext false
        try { repository.refresh(uid) }
        catch (e: CancellationException) { throw e }
        catch (e: Exception) {
            if (auth.current()?.uid == uid && repository.state.value.uid == uid) {
                if ((e as? com.oddward.app.saves.SaveException)?.failure == com.oddward.app.saves.SaveFailure.Session) repository.reject(uid)
                else { repository.reportFailure(e); schedule() }
            }
            false
        }
    }
    fun signOut() { val old = repository.state.value.uid ?: auth.current()?.uid; repository.invalidate(); WorkManager.getInstance(context).cancelAllWorkByTag("oddward-private"); appScope.launch { if (old != null) repository.purge(old) else if (auth.current() == null) repository.purge() } }
    fun connected(): Boolean {
        val service = context.getSystemService(ConnectivityManager::class.java)
        return service.getNetworkCapabilities(service.activeNetwork)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
    }
    fun unmetered(): Boolean {
        val service = context.getSystemService(ConnectivityManager::class.java)
        val caps = service.getNetworkCapabilities(service.activeNetwork) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
    }
    companion object {
        @Volatile private var instance: OfflineRuntime? = null
        fun get(context: Context): OfflineRuntime = instance ?: synchronized(this) { instance ?: OfflineRuntime(context.applicationContext).also { instance = it } }
    }
}
class PrivateSyncWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        val r = OfflineRuntime.get(applicationContext).repository
        return try { if (r.run()) Result.retry() else Result.success() } catch (e: CancellationException) { throw e } catch (_: Exception) { Result.retry() }
    }
}
class PrivateDownloadWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        val runtime = OfflineRuntime.get(applicationContext)
        return try { if (runtime.repository.downloadPacks(runtime.unmetered(), inputData.getBoolean("unmetered", false))) Result.retry() else Result.success() }
        catch (e: CancellationException) { throw e } catch (_: Exception) { Result.retry() }
    }
}

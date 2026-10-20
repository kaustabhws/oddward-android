package com.oddward.app.offline

import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Entity(primaryKeys = ["owner", "kind", "id"])
data class PrivateRecord(val owner: String, val kind: String, val id: String, val body: String, val checkedAt: Long = 0)
@Entity(indices = [Index(value = ["owner", "resource"], unique = true)])
data class PendingEdit(@PrimaryKey val key: String, val owner: String, val resource: String, val kind: String,
    val command: String, val before: String?, val intended: String, val createdAt: Long, val firstAttempt: Long = 0,
    val status: String = "pending", val latest: String? = null, val dueAt: Long = 0, val error: String? = null)
@Entity(primaryKeys = ["owner", "id"])
data class DownloadPack(val owner: String, val id: String, val title: String, val version: Int, val wifiOnly: Boolean = true,
    val status: String = "queued", val downloadedAt: Long = 0, val checkedAt: Long = 0, val expiresAt: Long = 0,
    val bytes: Long = 0, val completed: Int = 0, val total: Int = 0, val error: String? = null)
@Entity data class SyncOwner(@PrimaryKey val slot: Int = 1, val owner: String, val cursor: String? = null,
    val confirmedAt: Long = 0, val syncedAt: Long = 0, val quotaMb: Int = 200)

@Dao interface OfflineDao {
    @Query("SELECT * FROM SyncOwner WHERE slot=1") suspend fun owner(): SyncOwner?
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun owner(row: SyncOwner)
    @Query("SELECT * FROM PrivateRecord WHERE owner=:owner AND kind=:kind AND id=:id") suspend fun record(owner: String, kind: String, id: String): PrivateRecord?
    @Query("SELECT * FROM PrivateRecord WHERE owner=:owner AND kind=:kind") suspend fun records(owner: String, kind: String): List<PrivateRecord>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun put(row: PrivateRecord)
    @Query("DELETE FROM PrivateRecord WHERE owner=:owner AND kind=:kind AND id=:id") suspend fun remove(owner: String, kind: String, id: String)
    @Query("SELECT * FROM PendingEdit WHERE owner=:owner ORDER BY createdAt,`key`") suspend fun edits(owner: String): List<PendingEdit>
    @Query("SELECT * FROM PendingEdit WHERE owner=:owner ORDER BY createdAt,`key`") fun watchEdits(owner: String): Flow<List<PendingEdit>>
    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun enqueue(edit: PendingEdit)
    @Update suspend fun edit(edit: PendingEdit)
    @Query("DELETE FROM PendingEdit WHERE owner=:owner AND `key`=:key") suspend fun acknowledge(owner: String, key: String)
    @Query("SELECT * FROM DownloadPack WHERE owner=:owner ORDER BY title,id") suspend fun packs(owner: String): List<DownloadPack>
    @Query("SELECT * FROM DownloadPack WHERE owner=:owner ORDER BY title,id") fun watchPacks(owner: String): Flow<List<DownloadPack>>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun pack(row: DownloadPack)
    @Query("DELETE FROM DownloadPack WHERE owner=:owner AND id=:id") suspend fun removePack(owner: String, id: String)
    @Query("SELECT COUNT(*) FROM PrivateRecord") fun revisions(): Flow<Int>
    @Query("DELETE FROM PrivateRecord WHERE owner<>'public'") suspend fun clearRecords()
    @Query("DELETE FROM PendingEdit") suspend fun clearEdits()
    @Query("DELETE FROM DownloadPack") suspend fun clearPacks()
    @Query("DELETE FROM SyncOwner") suspend fun clearOwner()
    @Transaction suspend fun clearPrivate() { clearRecords(); clearEdits(); clearPacks(); clearOwner() }
}
@Database(entities = [PrivateRecord::class, PendingEdit::class, DownloadPack::class, SyncOwner::class], version = 1, exportSchema = true)
abstract class OfflineDatabase : RoomDatabase() { abstract fun data(): OfflineDao }

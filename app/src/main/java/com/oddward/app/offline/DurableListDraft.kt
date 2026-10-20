package com.oddward.app.offline

import com.oddward.app.lists.ListDraft
interface ListDraftStore {
    suspend fun load(uid: String): ListDraft?
    suspend fun save(uid: String, draft: ListDraft?)
}
class DurableListDraft(private val repository: OfflineRepository) : ListDraftStore {
    override suspend fun load(uid: String) = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { repository.read<ListDraft>(uid, "draft", "editor") }
    override suspend fun save(uid: String, draft: ListDraft?) = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { repository.draft(uid, draft) }
}

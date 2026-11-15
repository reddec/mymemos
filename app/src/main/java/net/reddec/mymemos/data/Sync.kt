package net.reddec.mymemos.data

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

sealed interface SyncOutcome {
    data class Ok(val total: Int, val full: Boolean) : SyncOutcome
    data object NotConfigured : SyncOutcome
    data object NeedsLogin : SyncOutcome
    data class Failed(val message: String) : SyncOutcome
}

/**
 * Push-then-pull reconciliation.
 *
 * Push replays every memo flagged dirty — uploaded files first, then the memo itself — because a
 * memo is one document and the server takes the whole content in one request. Pull resumes from
 * the newest `update_time` the mirror has seen and filters on `updated_ts`, which is the only
 * cursor the Memos API offers; deletions are invisible to it, so a periodic full sweep reads
 * every memo and prunes the rows the server dropped.
 */
class SyncEngine(
    private val prefs: Prefs,
    private val store: Store,
    private val attachments: Attachments,
) {

    /**
     * Memos first, then whatever the mirror is still missing: every attachment when "offline
     * files" is on, otherwise cheap thumbnails only. Each pass is bounded so a sync stays short;
     * the next one picks up where this one stopped.
     */
    suspend fun run(force: Boolean = false): SyncOutcome {
        val outcome = syncMemos(force)
        if (outcome is SyncOutcome.Ok) {
            if (prefs.offlineFiles) {
                cacheFiles()
                cacheThreads()
            } else {
                cacheThumbnails()
            }
        }
        return outcome
    }

    suspend fun syncMemos(force: Boolean = false): SyncOutcome = withContext(Dispatchers.IO) {
        if (prefs.server.isBlank()) return@withContext SyncOutcome.NotConfigured
        if (prefs.token.isNullOrBlank()) return@withContext SyncOutcome.NeedsLogin

        val api = api()
        val full = force || store.countMemos() == 0 || System.currentTimeMillis() - prefs.lastFullSync > FULL_SYNC_INTERVAL
        try {
            push(api)
            pull(api, full)
            prefs.lastSync = System.currentTimeMillis()
            if (full) prefs.lastFullSync = prefs.lastSync
            SyncOutcome.Ok(store.countMemos(), full)
        } catch (_: Api.Unauthorized) {
            prefs.clearSession()
            SyncOutcome.NeedsLogin
        } catch (e: Exception) {
            Log.w("MyMemos", "sync failed", e)
            SyncOutcome.Failed(e.message ?: "Sync failed")
        }
    }

    // --------------------------------------------------------------------- push

    private fun push(api: Api) {
        while (true) {
            val batch = store.dirty()
            if (batch.isEmpty()) break
            for (memo in batch) {
                try {
                    pushMemo(api, memo)
                } catch (e: Api.ServerError) {
                    // A request the server keeps refusing stays queued, but stops being retried
                    // until the memo is edited again — otherwise one bad memo blocks every sync.
                    if (e.status in 400..499) store.markError(memo.rowId, e.message) else throw e
                }
            }
        }

        while (true) {
            val tombstones = store.deleted()
            if (tombstones.isEmpty()) break
            for (memo in tombstones) deleteRemote(api, memo)
        }

        pushReactions(api)
    }

    /**
     * Queued reactions go up after the memos they belong to, so a note written offline can carry
     * one. A refusal drops the queued row instead of blocking the queue: the mirror learns the
     * server's answer on the next pull.
     */
    private fun pushReactions(api: Api) {
        for (reaction in store.pendingReactions()) {
            val memoName = reaction.memoName ?: continue
            try {
                if (reaction.removed) {
                    reaction.name?.let { api.deleteReaction(it) }
                    store.dropReaction(reaction)
                } else {
                    store.nameReaction(reaction, api.addReaction(memoName, reaction.type).name)
                }
            } catch (e: Api.ServerError) {
                if (e.status !in 400..499) throw e
                Log.w("MyMemos", "reaction refused", e)
                store.dropReaction(reaction)
            }
        }
    }

    private fun deleteRemote(api: Api, memo: Memo) {
        val name = memo.name
        if (name == null) {
            store.removeRow(memo.rowId).forEach(attachments::delete)
            return
        }
        try {
            if (memo.deleteMode == "permanent") api.deleteMemo(name) else api.archiveMemo(name)
        } catch (e: Api.ServerError) {
            if (e.status != 404) throw e
        }
        store.removeRow(memo.rowId).forEach(attachments::delete)
    }

    private fun pushMemo(api: Api, memo: Memo) {
        for (attachment in store.pendingUploads(memo.rowId)) {
            val source = attachment.localFile?.let { attachments.file(it) }
            if (source == null || !source.exists()) {
                store.removeAttachment(attachment.uid)
                continue
            }
            val remote = api.createAttachment(attachment.filename, attachment.mime, source.readBytes())
            store.nameAttachment(attachment.uid, remote.name, remote.size)
        }

        val content = rewriteAttachmentMarkers(memo.content) { uid ->
            val attachment = store.attachmentByUid(uid)
            val name = attachment?.name
            if (attachment == null || name == null) null else attachmentPath(name, attachment.filename)
        }

        // Re-read the rows: a file uploaded a moment ago has a server name now.
        val attachments = store.attachments(memo.rowId).mapNotNull { it.name }
        val remote = when {
            memo.name != null ->
                api.updateMemo(memo.name, content, memo.visibility, memo.pinned, attachments, memo.location)

            else -> create(api, memo, content, attachments)
        }
        store.applyRemote(remote, memo.rowId, force = true)
    }

    /**
     * Creates a memo or a comment, adopting the one a previous attempt already created when the
     * retry answers 409: the client-chosen id makes that case unambiguous.
     */
    private fun create(api: Api, memo: Memo, content: String, attachments: List<String>): RemoteMemo = try {
        val parent = memo.parent
        val createTime = isoSeconds(memo.createdAt)
        if (parent != null) {
            // The create response carries the parent only as a relation, so state it here.
            api.createComment(parent, content, memo.visibility, memo.clientId, createTime, attachments, memo.location)
                .copy(parent = parent)
        } else {
            api.createMemo(content, memo.visibility, memo.clientId, createTime, attachments, memo.location)
        }
    } catch (e: Api.ServerError) {
        if (e.status != 409) throw e
        api.getMemo("memos/${memo.clientId}")
    }

    // --------------------------------------------------------------------- pull

    private fun pull(api: Api, full: Boolean) {
        if (full) store.seenClear()
        val cursor = store.cursor()
        var pageToken: String? = null
        while (true) {
            val page = api.listMemos(
                pageSize = if (full) 500 else 100,
                pageToken = pageToken,
                filter = if (full || cursor <= 0L) null else "updated_ts >= timestamp(\"${isoSeconds(cursor)}\")",
                orderBy = "update_time asc",
            )
            for (remote in page.memos) {
                if (full) store.seenAdd(remote.name)
                store.applyRemote(remote)
            }
            pageToken = page.nextPageToken.takeIf { it.isNotBlank() }
            if (pageToken == null) break
        }
        if (full) store.pruneMissing().forEach(attachments::delete)
        // A memo that vanished from the server between pages is caught by the next sweep.
    }

    // ----------------------------------------------------------------- comments

    /** Reads one thread and mirrors it. Comments never appear in `ListMemos`, so this is per memo. */
    suspend fun refreshComments(rowId: Long): List<Memo> = withContext(Dispatchers.IO) {
        val memo = store.get(rowId) ?: return@withContext emptyList()
        val name = memo.name ?: return@withContext emptyList()
        if (prefs.token.isNullOrBlank()) return@withContext store.comments(name)
        try {
            val comments = api().listComments(name)
            for (comment in comments) store.applyRemote(comment)
            store.pruneComments(name, comments.map { it.name }.toSet())
            store.commentsSynced(rowId)
        } catch (e: Api.Unauthorized) {
            prefs.clearSession()
        } catch (e: Exception) {
            Log.w("MyMemos", "comments failed", e)
        }
        store.comments(name)
    }

    // ------------------------------------------------------------------ reactions

    /**
     * Reads one memo's reactions. The memo list carries them, but a pull only sees memos whose
     * `update_time` moved — and reacting does not move it — so opening a memo is where someone
     * else's reaction shows up.
     */
    suspend fun refreshReactions(rowId: Long) = withContext(Dispatchers.IO) {
        val memo = store.get(rowId) ?: return@withContext
        val name = memo.name ?: return@withContext
        if (prefs.token.isNullOrBlank()) return@withContext
        try {
            store.applyRemoteReactions(name, api().listReactions(name))
        } catch (e: Api.Unauthorized) {
            prefs.clearSession()
        } catch (e: Exception) {
            Log.w("MyMemos", "reactions failed", e)
        }
    }

    // -------------------------------------------------------------- attachments

    /**
     * Copies every attachment the server has into the cache, newest memos first, within a byte
     * budget. A file the server refuses is marked attempted so it is not retried forever; a
     * network failure simply stops this run.
     */
    suspend fun cacheFiles(
        limit: Int = 200,
        budgetBytes: Long = 60L * 1024 * 1024,
        maxFileBytes: Long = 64L * 1024 * 1024,
    ): Int = withContext(Dispatchers.IO) {
        if (!prefs.offlineFiles || prefs.token.isNullOrBlank()) return@withContext 0
        val api = api()
        var fetched = 0
        var bytes = 0L
        for (attachment in store.filesWanted(limit, maxFileBytes)) {
            if (bytes >= budgetBytes) break
            val remoteName = attachment.name ?: continue
            val target = attachments.cachedTarget(attachment.uid, attachment.filename)
            try {
                api.download(attachmentPath(remoteName, attachment.filename), thumbnail = false, target = target)
                store.savedFiles(attachment.uid, cachedFile = target.name)
                bytes += target.length()
                fetched++
            } catch (e: Api.Unauthorized) {
                break
            } catch (e: Api.ServerError) {
                if (e.status in 400..499) store.markFetchAttempted(attachment.uid) else break
            } catch (_: Exception) {
                break // offline or flaky: the next sync continues
            }
        }
        fetched
    }

    /**
     * Mirrors the threads of memos the server says have comments. The memo list already carries
     * that count, so this costs one request per thread and nothing for memos without one.
     */
    suspend fun cacheThreads(limit: Int = 12, staleAfter: Long = 6L * 60 * 60 * 1000): Int = withContext(Dispatchers.IO) {
        if (!prefs.offlineFiles || prefs.token.isNullOrBlank()) return@withContext 0
        val api = api()
        var fetched = 0
        for (memo in store.threadsWanted(limit, System.currentTimeMillis() - staleAfter)) {
            val name = memo.name ?: continue
            try {
                val comments = api.listComments(name)
                for (comment in comments) store.applyRemote(comment)
                store.pruneComments(name, comments.map { it.name }.toSet())
                store.commentsSynced(memo.rowId)
                fetched++
            } catch (_: Api.Unauthorized) {
                break
            } catch (_: Exception) {
                break
            }
        }
        fetched
    }

    /**
     * Light mode: a few thumbnails per sync, newest memos first — enough for the feed to show
     * something offline without spending the whole sync budget on pictures.
     */
    suspend fun cacheThumbnails(limit: Int = 24): Int = withContext(Dispatchers.IO) {
        // With the full mirror on, originals are copied instead and the feed downsamples those.
        if (prefs.offlineFiles || prefs.token.isNullOrBlank()) return@withContext 0
        val api = api()
        var fetched = 0
        for (attachment in store.thumbnailsWanted(limit)) {
            val name = attachment.name ?: continue
            val target = attachments.thumbTarget(attachment.uid)
            try {
                api.download(attachmentPath(name, attachment.filename), thumbnail = true, target = target)
                store.savedFiles(attachment.uid, thumbFile = target.name)
                fetched++
            } catch (_: Api.Unauthorized) {
                break
            } catch (_: Exception) {
                break // offline: the next sync continues
            }
        }
        fetched
    }

    /** Full-size file for the reader; kept afterwards so it opens offline next time. */
    suspend fun ensureFile(attachment: Attachment): File? = withContext(Dispatchers.IO) {
        // A memo written offline keeps its file here until the upload happens; open that copy.
        attachment.localFile?.let { name -> attachments.file(name).takeIf { it.exists() } }?.let { return@withContext it }
        attachment.cachedFile?.let { name -> attachments.file(name).takeIf { it.exists() } }?.let { return@withContext it }
        val remoteName = attachment.name ?: return@withContext null
        if (prefs.token.isNullOrBlank()) return@withContext null
        val target = attachments.cachedTarget(attachment.uid, attachment.filename)
        try {
            api().download(attachmentPath(remoteName, attachment.filename), thumbnail = false, target = target)
            store.savedFiles(attachment.uid, cachedFile = target.name)
            target
        } catch (e: Exception) {
            Log.w("MyMemos", "attachment download failed", e)
            target.delete()
            null
        }
    }

    fun clearImageCache() {
        attachments.clear(store.pendingLocalFiles())
        // Otherwise the mirror would think the deleted files are still there and never refetch.
        store.forgetCachedFiles()
    }

    fun cacheSize(): Long = attachments.totalBytes()

    private fun api(): Api = Api(prefs.server, prefs.token)

    private companion object {
        const val FULL_SYNC_INTERVAL = 24L * 60L * 60L * 1000L
    }
}

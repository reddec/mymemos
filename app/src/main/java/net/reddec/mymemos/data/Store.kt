package net.reddec.mymemos.data

import android.content.ContentValues
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import java.util.UUID

private const val SEP = "\u001f"
private val WHITESPACE = Regex("\\s+")

/**
 * The whole local state: the memo mirror, its tags, attachments, and the flags that say what
 * still has to reach the server. The UI never touches the network; [SyncEngine] reconciles.
 *
 * A memo is one editable document, so "pending" is a boolean on the row instead of a queue of
 * operations — simpler, and idempotent on retry.
 */
class Store(private val helper: Db) {

    private val db: SQLiteDatabase get() = helper.writableDatabase

    private val feedColumns =
        """
        m.row_id, m.name, m.preview, m.visibility, m.pinned, m.created_at, m.dirty, m.error, m.comment_count,
        (SELECT group_concat(tag, char(31)) FROM (
             SELECT tag FROM memo_tags x WHERE x.memo_row = m.row_id ORDER BY tag)) AS tag_list,
        (SELECT COALESCE(a.thumb_file, a.cached_file, a.local_file)
             FROM attachments a WHERE a.uid = m.lead_uid) AS lead_file,
        m.content, m.color
        """.trimIndent()

    private val columns =
        """
        m.row_id, m.name, m.client_id, m.parent, m.content, m.preview, m.visibility, m.pinned,
        m.created_at, m.updated_at, m.dirty, m.deleted, m.delete_mode, m.error, m.comment_count,
        (SELECT group_concat(tag, char(31)) FROM (
             SELECT tag FROM memo_tags x WHERE x.memo_row = m.row_id ORDER BY tag)) AS tag_list,
        (SELECT COALESCE(a.thumb_file, a.cached_file, a.local_file)
             FROM attachments a WHERE a.uid = m.lead_uid) AS lead_file,
        m.loc_place, m.loc_lat, m.loc_lon, m.color
        """.trimIndent()

    private val reactionColumns = "name, creator, type, pending, removed"

    // ------------------------------------------------------------------ reads

    fun countMemos(): Int = db.rawQuery("SELECT COUNT(*) FROM memos WHERE parent IS NULL AND deleted = 0", null).use {
        if (it.moveToFirst()) it.getInt(0) else 0
    }

    fun countPending(): Int = db.rawQuery(
        "SELECT COUNT(*) FROM memos WHERE dirty = 1 AND deleted = 0",
        null,
    ).use { if (it.moveToFirst()) it.getInt(0) else 0 }

    /**
     * Offline search: every whitespace-separated term must appear in the content, preview or a
     * tag. [tags] are AND-ed, [from] inclusive and [to] exclusive on the memo date. With
     * [openTasks] only memos that still have an unchecked box remain.
     */
    fun feed(query: String, tags: List<String>, from: Long?, to: Long?, openTasks: Boolean = false): List<FeedMemo> {
        val sql = StringBuilder("SELECT $feedColumns FROM memos m WHERE m.parent IS NULL AND m.deleted = 0")
        val args = ArrayList<String>()

        for (term in query.trim().split(WHITESPACE).filter { it.isNotEmpty() }) {
            val like = "%" + escapeLike(term) + "%"
            sql.append(
                " AND (m.content LIKE ? ESCAPE '\\' OR m.preview LIKE ? ESCAPE '\\'" +
                    " OR EXISTS(SELECT 1 FROM memo_tags tg WHERE tg.memo_row = m.row_id AND tg.tag LIKE ? ESCAPE '\\'))"
            )
            repeat(3) { args.add(like) }
        }
        for (tag in tags) {
            sql.append(" AND EXISTS(SELECT 1 FROM memo_tags tf WHERE tf.memo_row = m.row_id AND tf.tag = ?)")
            args.add(tag)
        }
        from?.let { sql.append(" AND m.created_at >= ?"); args.add(it.toString()) }
        to?.let { sql.append(" AND m.created_at < ?"); args.add(it.toString()) }
        sql.append(" ORDER BY m.pinned DESC, m.created_at DESC, m.row_id DESC")

        return db.rawQuery(sql.toString(), args.toTypedArray()).use { cursor ->
            val rows = buildList { while (cursor.moveToNext()) add(cursor.toFeedMemo()) }
            // The markdown decides what an open task is, so the filter runs on parsed lines rather
            // than a LIKE that would also match a `- [ ]` sample inside a code fence.
            if (openTasks) rows.filter { hasOpenTask(it.content) } else rows
        }
    }

    fun get(rowId: Long): Memo? = db.rawQuery(
        "SELECT $columns FROM memos m WHERE m.row_id = ? LIMIT 1",
        arrayOf(rowId.toString()),
    ).use { if (it.moveToFirst()) it.toMemo() else null }

    fun byName(name: String): Memo? = db.rawQuery(
        "SELECT $columns FROM memos m WHERE m.name = ? LIMIT 1",
        arrayOf(name),
    ).use { if (it.moveToFirst()) it.toMemo() else null }

    fun comments(parent: String): List<Memo> = db.rawQuery(
        "SELECT $columns FROM memos m WHERE m.parent = ? AND m.deleted = 0 ORDER BY m.created_at ASC",
        arrayOf(parent),
    ).use { cursor -> buildList { while (cursor.moveToNext()) add(cursor.toMemo()) } }

    fun tagCounts(limit: Int = 500): List<TagCount> = db.rawQuery(
        """
        SELECT t.tag, COUNT(*) AS c FROM memo_tags t
        JOIN memos m ON m.row_id = t.memo_row
        WHERE m.parent IS NULL AND m.deleted = 0
        GROUP BY t.tag ORDER BY c DESC, t.tag ASC LIMIT ?
        """.trimIndent(),
        arrayOf(limit.toString()),
    ).use { cursor -> buildList { while (cursor.moveToNext()) add(TagCount(cursor.getString(0), cursor.getInt(1))) } }

    /** Tags of the newest memos first: what the composer offers is what was just written. */
    fun recentTags(limit: Int = 20): List<String> = db.rawQuery(
        """
        SELECT t.tag FROM memo_tags t
        JOIN memos m ON m.row_id = t.memo_row
        WHERE m.parent IS NULL AND m.deleted = 0
        GROUP BY t.tag ORDER BY MAX(m.created_at) DESC, t.tag ASC LIMIT ?
        """.trimIndent(),
        arrayOf(limit.toString()),
    ).use { cursor -> buildList { while (cursor.moveToNext()) add(cursor.getString(0)) } }

    fun attachments(rowId: Long): List<Attachment> = db.rawQuery(
        "SELECT uid, name, filename, mime, size, local_file, cached_file, thumb_file, fetch_at" +
            " FROM attachments WHERE memo_row = ? ORDER BY rowid",
        arrayOf(rowId.toString()),
    ).use { cursor -> buildList { while (cursor.moveToNext()) add(cursor.toAttachment()) } }

    fun attachmentByUid(uid: String): Attachment? = db.rawQuery(
        "SELECT uid, name, filename, mime, size, local_file, cached_file, thumb_file, fetch_at FROM attachments WHERE uid = ?",
        arrayOf(uid),
    ).use { if (it.moveToFirst()) it.toAttachment() else null }

    /** The reaction chips of one memo, for the reader. */
    fun reactions(rowId: Long, me: String): List<ReactionCount> = db.rawQuery(
        "SELECT $reactionColumns FROM reactions WHERE memo_row = ? ORDER BY rowid",
        arrayOf(rowId.toString()),
    ).use { cursor -> summarizeReactions(buildList { while (cursor.moveToNext()) add(cursor.toReaction()) }, me) }

    /** The same chips for every memo at once, so the feed costs one query and not one per card. */
    fun reactionCounts(me: String): Map<Long, List<ReactionCount>> = db.rawQuery(
        "SELECT memo_row, $reactionColumns FROM reactions ORDER BY memo_row, rowid",
        null,
    ).use { cursor ->
        val byMemo = LinkedHashMap<Long, MutableList<Reaction>>()
        while (cursor.moveToNext()) byMemo.getOrPut(cursor.getLong(0)) { ArrayList() } += cursor.toReaction(1)
        byMemo.mapValues { (_, rows) -> summarizeReactions(rows, me) }
    }

    /** Queued reaction changes of memos the server already knows. */
    data class PendingReaction(
        val memoRow: Long,
        val memoName: String?,
        val name: String?,
        val creator: String,
        val type: String,
        val removed: Boolean,
    )

    fun pendingReactions(): List<PendingReaction> = db.rawQuery(
        "SELECT r.memo_row, m.name, r.name, r.creator, r.type, r.removed FROM reactions r" +
            " JOIN memos m ON m.row_id = r.memo_row" +
            " WHERE r.pending = 1 AND m.deleted = 0 ORDER BY r.rowid",
        null,
    ).use { cursor ->
        buildList {
            while (cursor.moveToNext()) add(
                PendingReaction(
                    memoRow = cursor.getLong(0),
                    memoName = cursor.getString(1),
                    name = cursor.getString(2),
                    creator = cursor.getString(3).orEmpty(),
                    type = cursor.getString(4).orEmpty(),
                    removed = cursor.getInt(5) == 1,
                )
            )
        }
    }

    /** Binds the server name to a reaction that has just been created. */
    fun nameReaction(reaction: PendingReaction, name: String) {
        db.execSQL(
            "UPDATE reactions SET name = ?, pending = 0 WHERE memo_row = ? AND creator = ? AND type = ?",
            arrayOf<Any?>(name, reaction.memoRow, reaction.creator, reaction.type),
        )
    }

    /** Forgets a reaction row: the server has it no more, or refused it. */
    fun dropReaction(reaction: PendingReaction) {
        db.execSQL(
            "DELETE FROM reactions WHERE memo_row = ? AND creator = ? AND type = ?",
            arrayOf<Any?>(reaction.memoRow, reaction.creator, reaction.type),
        )
    }

    /**
     * Adds my reaction to [type], or takes it back when it is already mine. Queued like any other
     * edit, so a tap works offline and reaches the server on the next push.
     */
    fun toggleReaction(rowId: Long, type: String, me: String) {
        val where = "memo_row = ? AND creator = ? AND type = ?"
        val keys = arrayOf(rowId.toString(), me, type)
        val existing = db.rawQuery(
            "SELECT name, removed FROM reactions WHERE memo_row = ? AND creator = ? AND type = ?",
            arrayOf(rowId.toString(), me, type),
        ).use { if (it.moveToFirst()) it.getString(0) to (it.getInt(1) == 1) else null }
        val values = ContentValues()
        when {
            existing == null -> db.insertOrThrow(
                "reactions",
                null,
                values.apply {
                    put("memo_row", rowId)
                    put("creator", me)
                    put("type", type)
                    put("pending", 1)
                },
            )
            // Tapped off: a row the server knows is queued for removal, while one that never
            // crossed the wire is simply dropped.
            !existing.second -> if (existing.first == null) db.delete("reactions", where, keys) else db.update(
                "reactions",
                values.apply { put("removed", 1); put("pending", 1) },
                where,
                keys,
            )
            // Tapped off and on again before the push: the server still has it, so nothing is sent.
            existing.first == null -> db.delete("reactions", where, keys)
            else -> db.update(
                "reactions",
                values.apply { put("removed", 0); put("pending", 0) },
                where,
                keys,
            )
        }
    }

    /** Stores the reactions the server reported for a memo. Queued local changes always win. */
    fun applyRemoteReactions(memoName: String, remote: List<RemoteReaction>) {
        db.beginTransaction()
        try {
            val rowId = rowIdForNameLocked(memoName) ?: return
            val dirty = db.rawQuery(
                "SELECT dirty, deleted FROM memos WHERE row_id = ?",
                arrayOf(rowId.toString()),
            ).use { if (it.moveToFirst()) it.getInt(0) == 1 || it.getInt(1) == 1 else false }
            if (dirty) return
            reconcileReactionsLocked(rowId, remote)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    /** Newest cursor the pull can resume from. Comments are excluded: they never arrive in it. */
    fun cursor(): Long = db.rawQuery(
        "SELECT COALESCE(MAX(updated_at), 0) FROM memos WHERE parent IS NULL AND name IS NOT NULL",
        null,
    ).use { if (it.moveToFirst()) it.getLong(0) else 0L }

    fun pendingErrors(): List<Memo> = db.rawQuery(
        "SELECT $columns FROM memos m WHERE m.error IS NOT NULL AND m.deleted = 0 ORDER BY m.local_edit_at DESC",
        null,
    ).use { cursor -> buildList { while (cursor.moveToNext()) add(cursor.toMemo()) } }

    fun dirty(limit: Int = 50): List<Memo> = db.rawQuery(
        "SELECT $columns FROM memos m WHERE m.dirty = 1 AND m.deleted = 0 AND m.error IS NULL" +
            " ORDER BY m.local_edit_at ASC LIMIT ?",
        arrayOf(limit.toString()),
    ).use { cursor -> buildList { while (cursor.moveToNext()) add(cursor.toMemo()) } }

    fun deleted(limit: Int = 100): List<Memo> = db.rawQuery(
        "SELECT $columns FROM memos m WHERE m.deleted = 1 ORDER BY m.local_edit_at ASC LIMIT ?",
        arrayOf(limit.toString()),
    ).use { cursor -> buildList { while (cursor.moveToNext()) add(cursor.toMemo()) } }

    /** File names of attachments that have not reached the server yet. */
    fun pendingLocalFiles(): Set<String> = db.rawQuery(
        "SELECT local_file FROM attachments WHERE local_file IS NOT NULL",
        null,
    ).use { cursor -> buildSet { while (cursor.moveToNext()) cursor.getString(0)?.let { add(it) } } }

    fun pendingUploads(rowId: Long): List<Attachment> =
        attachments(rowId).filter { it.name == null && it.localFile != null }

    /** Image thumbnails worth prefetching: anywhere in the mirror, newest memos first. */
    fun thumbnailsWanted(limit: Int): List<Attachment> = db.rawQuery(
        """
        SELECT a.uid, a.name, a.filename, a.mime, a.size, a.local_file, a.cached_file, a.thumb_file, a.fetch_at
        FROM attachments a JOIN memos m ON m.row_id = a.memo_row
        WHERE a.thumb_file IS NULL AND a.name IS NOT NULL AND a.mime LIKE 'image/%'
          AND m.deleted = 0
        ORDER BY m.created_at DESC LIMIT ?
        """.trimIndent(),
        arrayOf(limit.toString()),
    ).use { cursor -> buildList { while (cursor.moveToNext()) add(cursor.toAttachment()) } }

    /**
     * Attachments that still want a copy on the device: uploaded, not cached, not already tried,
     * and small enough to fetch without asking. Newest memos first.
     */
    fun filesWanted(limit: Int, maxSize: Long): List<Attachment> = db.rawQuery(
        """
        SELECT a.uid, a.name, a.filename, a.mime, a.size, a.local_file, a.cached_file, a.thumb_file, a.fetch_at
        FROM attachments a JOIN memos m ON m.row_id = a.memo_row
        WHERE a.name IS NOT NULL AND a.cached_file IS NULL AND a.fetch_at = 0
          AND a.size <= ? AND m.deleted = 0
        ORDER BY m.created_at DESC, a.rowid ASC LIMIT ?
        """.trimIndent(),
        arrayOf(maxSize.toString(), limit.toString()),
    ).use { cursor -> buildList { while (cursor.moveToNext()) add(cursor.toAttachment()) } }

    /** Files and threads already on the device, for the settings screen. */
    data class MirrorProgress(val files: Int, val filesTotal: Int, val threads: Int, val threadsTotal: Int)

    fun mirrorProgress(): MirrorProgress = db.rawQuery(
        """
        SELECT
          (SELECT COUNT(*) FROM attachments WHERE name IS NOT NULL AND cached_file IS NOT NULL),
          (SELECT COUNT(*) FROM attachments WHERE name IS NOT NULL),
          (SELECT COUNT(*) FROM memos WHERE parent IS NULL AND name IS NOT NULL AND comments_at > 0),
          (SELECT COUNT(*) FROM memos WHERE parent IS NULL AND name IS NOT NULL AND comment_count > 0)
        """.trimIndent(),
        null,
    ).use {
        if (it.moveToFirst()) MirrorProgress(it.getInt(0), it.getInt(1), it.getInt(2), it.getInt(3))
        else MirrorProgress(0, 0, 0, 0)
    }

    /** A download that will never work is not retried on every sync. */
    fun markFetchAttempted(uid: String) {
        db.update("attachments", ContentValues().apply { put("fetch_at", System.currentTimeMillis()) }, "uid = ?", arrayOf(uid))
    }

    /** Memos whose thread still has to be mirrored: never fetched first, oldest attempt first. */
    fun threadsWanted(limit: Int, staleBefore: Long): List<Memo> = db.rawQuery(
        "SELECT $columns FROM memos m WHERE m.parent IS NULL AND m.name IS NOT NULL" +
            " AND m.comment_count > 0 AND m.comments_at < ? ORDER BY m.comments_at ASC LIMIT ?",
        arrayOf(staleBefore.toString(), limit.toString()),
    ).use { cursor -> buildList { while (cursor.moveToNext()) add(cursor.toMemo()) } }

    /** After wiping the cache, nothing is "already downloaded" any more. */
    fun forgetCachedFiles() {
        db.execSQL("UPDATE attachments SET cached_file = NULL, thumb_file = NULL, fetch_at = 0")
    }

    // -------------------------------------------------------------- local edits

    fun createLocal(
        content: String,
        visibility: String,
        parent: String? = null,
        files: List<NewAttachment> = emptyList(),
        location: GeoPoint? = null,
    ): Long {
        db.beginTransaction()
        try {
            val now = System.currentTimeMillis()
            val rowId = db.insertOrThrow(
                "memos",
                null,
                ContentValues().apply {
                    put("client_id", newClientId())
                    put("parent", parent)
                    put("content", content)
                    put("preview", previewOf(content))
                    put("visibility", visibility)
                    put("created_at", now)
                    put("updated_at", 0L)
                    put("local_edit_at", now)
                    put("dirty", 1)
                    location?.let { spot ->
                        put("loc_place", spot.place)
                        put("loc_lat", spot.latitude)
                        put("loc_lon", spot.longitude)
                    }
                },
            )
            for (file in files) {
                db.insertOrThrow(
                    "attachments",
                    null,
                    ContentValues().apply {
                        put("uid", file.uid)
                        put("memo_row", rowId)
                        put("filename", file.filename)
                        put("mime", file.mime)
                        put("size", file.size)
                        put("local_file", file.localFile)
                    },
                )
            }
            writeDerivedLocked(rowId, content)
            db.setTransactionSuccessful()
            return rowId
        } finally {
            db.endTransaction()
        }
    }

    fun updateLocal(rowId: Long, content: String, visibility: String, location: GeoPoint? = null) {
        db.beginTransaction()
        try {
            db.update(
                "memos",
                ContentValues().apply {
                    put("content", content)
                    put("visibility", visibility)
                    put("local_edit_at", System.currentTimeMillis())
                    put("dirty", 1)
                    putNull("error")
                    if (location != null) {
                        put("loc_place", location.place)
                        put("loc_lat", location.latitude)
                        put("loc_lon", location.longitude)
                    }
                },
                "row_id = ?",
                arrayOf(rowId.toString()),
            )
            writeDerivedLocked(rowId, content)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun setPinned(rowId: Long, pinned: Boolean) {
        db.update(
            "memos",
            ContentValues().apply {
                put("pinned", if (pinned) 1 else 0)
                put("local_edit_at", System.currentTimeMillis())
                put("dirty", 1)
            },
            "row_id = ?",
            arrayOf(rowId.toString()),
        )
    }

    /** Local only, so it neither marks the memo dirty nor reaches the server. */
    fun setColor(rowId: Long, color: String?) {
        db.update(
            "memos",
            ContentValues().apply { if (color == null) putNull("color") else put("color", color) },
            "row_id = ?",
            arrayOf(rowId.toString()),
        )
    }

    fun addAttachment(rowId: Long, file: NewAttachment) {
        db.insertOrThrow(
            "attachments",
            null,
            ContentValues().apply {
                put("uid", file.uid)
                put("memo_row", rowId)
                put("filename", file.filename)
                put("mime", file.mime)
                put("size", file.size)
                put("local_file", file.localFile)
            },
        )
    }

    fun removeAttachment(uid: String) {
        db.delete("attachments", "uid = ?", arrayOf(uid))
    }

    /**
     * Hides the memo at once and remembers what the delete should become on the server: an
     * archive (recoverable) or a real delete. [restore] undoes it until it is pushed.
     */
    fun delete(rowId: Long, mode: String) {
        db.update(
            "memos",
            ContentValues().apply {
                put("deleted", 1)
                put("delete_mode", mode)
                put("local_edit_at", System.currentTimeMillis())
            },
            "row_id = ?",
            arrayOf(rowId.toString()),
        )
    }

    fun restore(rowId: Long) {
        db.update(
            "memos",
            ContentValues().apply {
                put("deleted", 0)
                putNull("delete_mode")
            },
            "row_id = ?",
            arrayOf(rowId.toString()),
        )
    }

    fun commentsSynced(rowId: Long) {
        db.update(
            "memos",
            ContentValues().apply { put("comments_at", System.currentTimeMillis()) },
            "row_id = ?",
            arrayOf(rowId.toString()),
        )
    }

    /** Drops cached comments the server no longer lists, keeping anything still queued here. */
    fun pruneComments(parent: String, keep: Set<String>) {
        val rows = db.rawQuery(
            "SELECT row_id, name FROM memos WHERE parent = ? AND dirty = 0 AND name IS NOT NULL",
            arrayOf(parent),
        ).use { cursor -> buildList { while (cursor.moveToNext()) add(cursor.getLong(0) to cursor.getString(1)) } }
        for ((rowId, name) in rows) {
            if (name != null && name in keep) continue
            removeRow(rowId)
        }
    }

    fun commentsSyncedAt(rowId: Long): Long = db.rawQuery(
        "SELECT comments_at FROM memos WHERE row_id = ?",
        arrayOf(rowId.toString()),
    ).use { if (it.moveToFirst()) it.getLong(0) else 0L }

    // ----------------------------------------------------------- remote writes

    /** Stores a memo the server reported. Queued local edits always win until they are pushed. */
    fun applyRemote(remote: RemoteMemo, rowId: Long? = null, force: Boolean = false) {
        db.beginTransaction()
        try {
            val existing = rowId ?: rowIdForNameLocked(remote.name)
            if (existing != null && !force) {
                val dirty = db.rawQuery(
                    "SELECT dirty, deleted FROM memos WHERE row_id = ?",
                    arrayOf(existing.toString()),
                ).use { if (it.moveToFirst()) it.getInt(0) == 1 || it.getInt(1) == 1 else false }
                if (dirty) return
            }

            val values = ContentValues().apply {
                put("name", remote.name)
                put("content", remote.content)
                put("preview", previewOf(remote.content))
                put("visibility", remote.visibility)
                put("pinned", if (remote.pinned) 1 else 0)
                put("created_at", remote.createdAt.takeIf { it > 0 } ?: System.currentTimeMillis())
                put("updated_at", remote.updatedAt)
                put("dirty", 0)
                put("deleted", 0)
                putNull("error")
                put("parent", remote.parent)
                put("comment_count", remote.commentCount)
                if (remote.location == null) {
                    putNull("loc_place")
                    putNull("loc_lat")
                    putNull("loc_lon")
                } else {
                    put("loc_place", remote.location.place)
                    put("loc_lat", remote.location.latitude)
                    put("loc_lon", remote.location.longitude)
                }
            }
            val id = if (existing == null) {
                values.put("client_id", newClientId())
                values.put("local_edit_at", System.currentTimeMillis())
                db.insertOrThrow("memos", null, values)
            } else {
                db.update("memos", values, "row_id = ?", arrayOf(existing.toString()))
                existing
            }
            reconcileAttachmentsLocked(id, remote.attachments)
            reconcileReactionsLocked(id, remote.reactions)
            // After the attachment rows exist: the lead-image lookup needs their names.
            writeDerivedLocked(id, remote.content)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    /** Forgets past refusals so "Sync now" is a real retry after the server side is fixed. */
    fun clearErrors() {
        db.update("memos", ContentValues().apply { putNull("error") }, "error IS NOT NULL", null)
    }

    fun markError(rowId: Long, message: String) {
        db.update("memos", ContentValues().apply { put("error", message) }, "row_id = ?", arrayOf(rowId.toString()))
    }

    fun savedFiles(uid: String, cachedFile: String? = null, thumbFile: String? = null) {
        val values = ContentValues()
        cachedFile?.let {
            values.put("cached_file", it)
            values.put("fetch_at", System.currentTimeMillis())
        }
        thumbFile?.let { values.put("thumb_file", it) }
        if (values.size() > 0) db.update("attachments", values, "uid = ?", arrayOf(uid))
    }

    /**
     * Binds the server name to an uploaded attachment. The bytes just went up, so the local copy
     * becomes the cache — nothing to download back.
     */
    fun nameAttachment(uid: String, name: String, size: Long) {
        db.execSQL(
            "UPDATE attachments SET name = ?, size = ?, cached_file = local_file, local_file = NULL WHERE uid = ?",
            arrayOf<Any?>(name, size, uid),
        )
    }

    /** Removes a memo and everything hanging off it, returning the files that are now orphaned. */
    fun removeRow(rowId: Long): List<String> {
        db.beginTransaction()
        try {
            val files = attachmentFilesLocked(rowId).toMutableList()
            val children = db.rawQuery(
                "SELECT row_id FROM memos WHERE parent = (SELECT name FROM memos WHERE row_id = ?)",
                arrayOf(rowId.toString()),
            ).use { cursor -> buildList { while (cursor.moveToNext()) add(cursor.getLong(0)) } }
            for (child in children) {
                files += attachmentFilesLocked(child)
                db.delete("attachments", "memo_row = ?", arrayOf(child.toString()))
                db.delete("memo_tags", "memo_row = ?", arrayOf(child.toString()))
                db.delete("reactions", "memo_row = ?", arrayOf(child.toString()))
                db.delete("memos", "row_id = ?", arrayOf(child.toString()))
            }
            db.delete("attachments", "memo_row = ?", arrayOf(rowId.toString()))
            db.delete("memo_tags", "memo_row = ?", arrayOf(rowId.toString()))
            db.delete("reactions", "memo_row = ?", arrayOf(rowId.toString()))
            db.delete("memos", "row_id = ?", arrayOf(rowId.toString()))
            db.setTransactionSuccessful()
            return files
        } finally {
            db.endTransaction()
        }
    }

    fun seenClear() = db.execSQL("DELETE FROM sync_seen")

    fun seenAdd(name: String) = db.execSQL("INSERT OR IGNORE INTO sync_seen(name) VALUES(?)", arrayOf(name))

    /** Drops mirrored memos the server no longer has, returning the files they leave behind. */
    fun pruneMissing(): List<String> {
        db.beginTransaction()
        try {
            val files = db.rawQuery(
                """
                SELECT a.cached_file, a.thumb_file, a.local_file FROM attachments a
                JOIN memos m ON m.row_id = a.memo_row
                WHERE m.parent IS NULL AND m.name IS NOT NULL AND m.dirty = 0 AND m.deleted = 0
                  AND m.name NOT IN (SELECT name FROM sync_seen)
                """.trimIndent(),
                null,
            ).use { cursor ->
                buildList<String> {
                    while (cursor.moveToNext()) {
                        for (index in 0..2) cursor.getString(index)?.takeIf { it.isNotBlank() }?.let { add(it) }
                    }
                }
            }
            db.execSQL(
                """
                DELETE FROM attachments WHERE memo_row IN (
                    SELECT row_id FROM memos
                    WHERE parent IS NULL AND name IS NOT NULL AND dirty = 0 AND deleted = 0
                      AND name NOT IN (SELECT name FROM sync_seen))
                """.trimIndent()
            )
            db.execSQL(
                """
                DELETE FROM memo_tags WHERE memo_row IN (
                    SELECT row_id FROM memos
                    WHERE parent IS NULL AND name IS NOT NULL AND dirty = 0 AND deleted = 0
                      AND name NOT IN (SELECT name FROM sync_seen))
                """.trimIndent()
            )
            db.execSQL(
                """
                DELETE FROM reactions WHERE memo_row IN (
                    SELECT row_id FROM memos
                    WHERE parent IS NULL AND name IS NOT NULL AND dirty = 0 AND deleted = 0
                      AND name NOT IN (SELECT name FROM sync_seen))
                """.trimIndent()
            )
            db.execSQL(
                """
                DELETE FROM memos
                WHERE parent IS NULL AND name IS NOT NULL AND dirty = 0 AND deleted = 0
                  AND name NOT IN (SELECT name FROM sync_seen)
                """.trimIndent()
            )
            db.execSQL("DELETE FROM sync_seen")
            db.setTransactionSuccessful()
            return files
        } finally {
            db.endTransaction()
        }
    }

    // ------------------------------------------------------------------ helpers

    /** Preview, tags and the feed thumbnail all derive from the content. */
    private fun writeDerivedLocked(rowId: Long, content: String) {
        val tags = tagsOf(content)
        db.delete("memo_tags", "memo_row = ?", arrayOf(rowId.toString()))
        val statement = db.compileStatement("INSERT OR IGNORE INTO memo_tags(memo_row, tag) VALUES(?, ?)")
        statement.use {
            for (tag in tags) {
                it.clearBindings()
                it.bindLong(1, rowId)
                it.bindString(2, tag)
                it.execute()
            }
        }
        db.update(
            "memos",
            ContentValues().apply {
                put("preview", previewOf(content))
                put("lead_uid", resolveAttachmentLocked(leadingImage(content)))
            },
            "row_id = ?",
            arrayOf(rowId.toString()),
        )
    }

    /** Maps an image destination to the attachment that backs it, if it is one of ours. */
    private fun resolveAttachmentLocked(destination: String?): String? {
        if (destination.isNullOrBlank()) return null
        if (destination.startsWith(LOCAL_ATTACHMENT)) return destination.removePrefix(LOCAL_ATTACHMENT)
        // /file/attachments/{uid}/{filename}
        val segments = destination.trimStart('/').split('/')
        if (segments.size < 3 || segments[0] != "file") return null
        val name = segments.subList(1, segments.size - 1).joinToString("/")
        return db.rawQuery("SELECT uid FROM attachments WHERE name = ? LIMIT 1", arrayOf(name))
            .use { if (it.moveToFirst()) it.getString(0) else null }
    }

    private fun reconcileAttachmentsLocked(rowId: Long, remote: List<RemoteAttachment>) {
        val existing = db.rawQuery(
            "SELECT uid, name FROM attachments WHERE memo_row = ?",
            arrayOf(rowId.toString()),
        ).use { cursor -> buildList { while (cursor.moveToNext()) add(cursor.getString(0) to cursor.getString(1)) } }

        for (attachment in remote) {
            val match = existing.firstOrNull { it.second == attachment.name }
            if (match == null) {
                db.insertOrThrow(
                    "attachments",
                    null,
                    ContentValues().apply {
                        put("uid", UUID.randomUUID().toString().replace("-", "").take(20))
                        put("memo_row", rowId)
                        put("name", attachment.name)
                        put("filename", attachment.filename)
                        put("mime", attachment.mime)
                        put("size", attachment.size)
                    },
                )
            } else {
                db.update(
                    "attachments",
                    ContentValues().apply {
                        put("filename", attachment.filename)
                        put("mime", attachment.mime)
                        put("size", attachment.size)
                    },
                    "uid = ?",
                    arrayOf(match.first),
                )
            }
        }

        val keep = remote.map { it.name }.toSet()
        for ((uid, name) in existing) {
            if (name == null || name in keep) continue
            db.delete("attachments", "uid = ?", arrayOf(uid))
        }
    }

    /**
     * Makes the local rows match what the server reports, keeping anything still queued here. A
     * reaction we added ourselves is adopted by its server name instead of being duplicated when
     * the create's reply was lost.
     */
    private fun reconcileReactionsLocked(rowId: Long, remote: List<RemoteReaction>) {
        val existing = db.rawQuery(
            "SELECT rowid, $reactionColumns FROM reactions WHERE memo_row = ?",
            arrayOf(rowId.toString()),
        ).use { cursor -> buildList { while (cursor.moveToNext()) add(cursor.getLong(0) to cursor.toReaction(1)) } }

        for (reaction in remote) {
            val match = existing.firstOrNull { it.second.name == reaction.name }
                ?: existing.firstOrNull {
                    it.second.name == null && it.second.creator == reaction.creator && it.second.type == reaction.type
                }
            if (match == null) {
                db.insertOrThrow(
                    "reactions",
                    null,
                    ContentValues().apply {
                        put("memo_row", rowId)
                        put("name", reaction.name)
                        put("creator", reaction.creator)
                        put("type", reaction.type)
                    },
                )
            } else {
                db.update(
                    "reactions",
                    ContentValues().apply {
                        put("name", reaction.name)
                        put("type", reaction.type)
                        put("pending", 0)
                        put("removed", 0)
                    },
                    "rowid = ?",
                    arrayOf(match.first.toString()),
                )
            }
        }

        val keep = remote.map { it.name }.toSet()
        for ((existingRow, reaction) in existing) {
            val name = reaction.name ?: continue
            if (reaction.pending || name in keep) continue
            db.delete("reactions", "rowid = ?", arrayOf(existingRow.toString()))
        }
    }

    private fun attachmentFilesLocked(rowId: Long): List<String> = db.rawQuery(
        "SELECT cached_file, thumb_file, local_file FROM attachments WHERE memo_row = ?",
        arrayOf(rowId.toString()),
    ).use { cursor ->
        buildList {
            while (cursor.moveToNext()) {
                for (index in 0..2) cursor.getString(index)?.takeIf { it.isNotBlank() }?.let { add(it) }
            }
        }
    }

    private fun rowIdForNameLocked(name: String): Long? = db.rawQuery(
        "SELECT row_id FROM memos WHERE name = ? LIMIT 1",
        arrayOf(name),
    ).use { if (it.moveToFirst()) it.getLong(0) else null }

    private fun Cursor.toMemo(): Memo {
        val rowId = getLong(0)
        return Memo(
            rowId = rowId,
            name = getString(1),
            clientId = getString(2).orEmpty(),
            parent = getString(3),
            content = getString(4).orEmpty(),
            preview = getString(5).orEmpty(),
            visibility = getString(6).orEmpty().ifBlank { "PRIVATE" },
            pinned = getInt(7) == 1,
            createdAt = getLong(8),
            updatedAt = getLong(9),
            dirty = getInt(10) == 1,
            deleted = getInt(11) == 1,
            deleteMode = getString(12),
            error = getString(13),
            commentCount = getInt(14),
            tags = getString(15).orEmpty().split(SEP).filter { it.isNotBlank() },
            attachments = attachments(rowId),
            leadImageFile = getString(16),
            location = locationAt(17, 18, 19),
            color = getString(20),
        )
    }

    /** Reads a location from three contiguous columns; null unless both coordinates exist. */
    private fun Cursor.locationAt(placeIndex: Int, latIndex: Int, lonIndex: Int): GeoPoint? {
        if (isNull(latIndex) || isNull(lonIndex)) return null
        val latitude = getDouble(latIndex)
        val longitude = getDouble(lonIndex)
        return GeoPoint(latitude, longitude, getString(placeIndex).orEmpty().ifBlank { geoLabel(latitude, longitude) })
    }

    private fun Cursor.toFeedMemo(): FeedMemo = FeedMemo(
        rowId = getLong(0),
        name = getString(1),
        preview = getString(2).orEmpty(),
        visibility = getString(3).orEmpty().ifBlank { "PRIVATE" },
        pinned = getInt(4) == 1,
        createdAt = getLong(5),
        dirty = getInt(6) == 1,
        error = getString(7),
        commentCount = getInt(8),
        tags = getString(9).orEmpty().split(SEP).filter { it.isNotBlank() },
        leadImageFile = getString(10),
        content = getString(11).orEmpty(),
        color = getString(12),
    )

    private fun Cursor.toReaction(offset: Int = 0): Reaction = Reaction(
        name = getString(offset),
        creator = getString(offset + 1).orEmpty(),
        type = getString(offset + 2).orEmpty(),
        pending = getInt(offset + 3) == 1,
        removed = getInt(offset + 4) == 1,
    )

    private fun Cursor.toAttachment(): Attachment = Attachment(
        uid = getString(0),
        name = getString(1),
        filename = getString(2).orEmpty(),
        mime = getString(3).orEmpty(),
        size = getLong(4),
        localFile = getString(5),
        cachedFile = getString(6),
        thumbFile = getString(7),
        fetchAt = getLong(8),
    )
}

/** A file picked or shared into the composer, not uploaded yet. */
data class NewAttachment(
    val uid: String,
    val filename: String,
    val mime: String,
    val size: Long,
    val localFile: String,
)

private fun escapeLike(input: String): String =
    input.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")

private fun newClientId(): String = UUID.randomUUID().toString().replace("-", "").take(20)

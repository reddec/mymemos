package net.reddec.mymemos.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/** A memo as the phone knows it. Comments are memos with a [parent]. */
data class Memo(
    val rowId: Long,
    /** `memos/{uid}` once the server has it; null while it exists only here. */
    val name: String?,
    /** The id the server memo will get, so a retried create cannot duplicate the note. */
    val clientId: String,
    /** Resource name of the memo this one comments on, when it is a comment. */
    val parent: String?,
    val content: String,
    val preview: String,
    val visibility: String,
    val pinned: Boolean,
    val createdAt: Long,
    val updatedAt: Long,
    val dirty: Boolean,
    val deleted: Boolean,
    /** While [deleted]: "archive" (recoverable) or "permanent". Null on live memos. */
    val deleteMode: String?,
    val error: String?,
    val tags: List<String>,
    val attachments: List<Attachment>,
    /** Local file backing the image the memo leads with, so the feed can show a thumbnail. */
    val leadImageFile: String? = null,
    /** Comments the server reported for this memo, so the mirror knows which threads to fetch. */
    val commentCount: Int = 0,
    val location: GeoPoint? = null,
    /** Local tint, e.g. "rose"; Memos has no colour field, so this never syncs. */
    val color: String? = null,
) {
    val isComment: Boolean get() = parent != null
    val isPending: Boolean get() = dirty || name == null

    /** Stable list key: the row id is stable, but the name is what Compose can key on across syncs. */
    val key: String get() = name ?: "local-$rowId"
}

/** A file attached to a memo: pending upload, cached download, or both. */
data class Attachment(
    /** Local id, also the token used in `local-attachment:{uid}` markers until upload. */
    val uid: String,
    /** `attachments/{uid}` once uploaded. */
    val name: String?,
    val filename: String,
    val mime: String,
    val size: Long,
    /** Pending upload source inside files/attachments. */
    val localFile: String?,
    /** Downloaded original, used for non-images and full-size viewing. */
    val cachedFile: String?,
    /** Downloaded thumbnail, prefetched so the feed has something to show offline. */
    val thumbFile: String?,
    /** When a download was last tried; 0 means "never", so failures are not retried forever. */
    val fetchAt: Long = 0L,
) {
    val isImage: Boolean get() = mime.startsWith("image/")
    /** What the reader can draw right now, best available first. */
    val localPath: String? get() = cachedFile ?: thumbFile ?: localFile
}

/** A feed row: everything the list draws, including the markdown the card renders. */
data class FeedMemo(
    val rowId: Long,
    val name: String?,
    val preview: String,
    val visibility: String,
    val pinned: Boolean,
    val createdAt: Long,
    val dirty: Boolean,
    val error: String?,
    val commentCount: Int,
    val tags: List<String>,
    /** Local file for the image the memo leads with, when there is one. */
    val leadImageFile: String?,
    /** The markdown, so the card can render it rather than a flattened preview. */
    val content: String = "",
    /** Local tint, e.g. "rose"; never on the server. */
    val color: String? = null,
    /** Reaction chips, one per emoji, already counted for the card. */
    val reactions: List<ReactionCount> = emptyList(),
) {
    val key: String get() = name ?: "local-$rowId"
    val pending: Boolean get() = dirty || name == null
}

/**
 * One emoji one person left on a memo: mirrored from the server, or queued here while offline.
 * Memos keeps one row per person per emoji, so the same type can appear several times — once per
 * person.
 */
data class Reaction(
    /** `memos/{memo}/reactions/{id}` once the server has it; null while it exists only here. */
    val name: String?,
    /** `users/{name}` of who left it. */
    val creator: String,
    val type: String,
    /** The local change still has to reach the server. */
    val pending: Boolean = false,
    /** While [pending]: the reaction is being taken back, not added. */
    val removed: Boolean = false,
)

/** What a chip draws: one emoji, how many people used it, and whether one of them is you. */
data class ReactionCount(val type: String, val count: Int, val mine: Boolean)

/** One chip per emoji, in the order the reactions arrived. */
fun summarizeReactions(reactions: List<Reaction>, me: String): List<ReactionCount> {
    val counts = LinkedHashMap<String, Int>()
    val mine = HashSet<String>()
    for (reaction in reactions) {
        if (reaction.removed) continue
        counts[reaction.type] = (counts[reaction.type] ?: 0) + 1
        if (me.isNotBlank() && reaction.creator == me) mine += reaction.type
    }
    return counts.map { (type, count) -> ReactionCount(type, count, type in mine) }
}

data class TagCount(val name: String, val count: Int)

/** A date restriction on the feed: [from] inclusive, [to] exclusive, both epoch millis. */
data class DateFilter(val label: String, val from: Long?, val to: Long?)

/** A memo exactly as the Memos API reports it. */
data class RemoteMemo(
    val name: String,
    val creator: String,
    val content: String,
    val visibility: String,
    val pinned: Boolean,
    val createdAt: Long,
    val updatedAt: Long,
    val parent: String?,
    val tags: List<String>,
    val attachments: List<RemoteAttachment>,
    val commentCount: Int,
    val location: GeoPoint?,
    /** The memo carries its reactions, so a pull mirrors them without asking per memo. */
    val reactions: List<RemoteReaction> = emptyList(),
)

data class RemoteAttachment(
    val name: String,
    val filename: String,
    val mime: String,
    val size: Long,
)

data class RemoteReaction(
    val name: String,
    val creator: String,
    val type: String,
)

class Db(context: Context) : SQLiteOpenHelper(context, "mymemos.db", null, 6) {

    init {
        setWriteAheadLoggingEnabled(true)
    }

    override fun onConfigure(db: SQLiteDatabase) {
        // The UI and the background worker open the same file; wait instead of failing on
        // contention. PRAGMA returns a row, so this has to go through rawQuery, not execSQL.
        db.rawQuery("PRAGMA busy_timeout = 5000", null).use { it.moveToFirst() }
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE memos(
                row_id        INTEGER PRIMARY KEY AUTOINCREMENT,
                name          TEXT UNIQUE,
                client_id     TEXT NOT NULL,
                parent        TEXT,
                content       TEXT NOT NULL,
                preview       TEXT NOT NULL DEFAULT '',
                visibility    TEXT NOT NULL DEFAULT 'PRIVATE',
                pinned        INTEGER NOT NULL DEFAULT 0,
                created_at    INTEGER NOT NULL,
                updated_at    INTEGER NOT NULL DEFAULT 0,
                local_edit_at INTEGER NOT NULL,
                dirty         INTEGER NOT NULL DEFAULT 0,
                deleted       INTEGER NOT NULL DEFAULT 0,
                delete_mode   TEXT,
                error         TEXT,
                comments_at   INTEGER NOT NULL DEFAULT 0,
                comment_count INTEGER NOT NULL DEFAULT 0,
                lead_uid      TEXT,
                loc_place     TEXT,
                loc_lat       REAL,
                loc_lon       REAL,
                color         TEXT
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX idx_memos_feed ON memos(parent, deleted, created_at DESC)")
        db.execSQL("CREATE INDEX idx_memos_updated ON memos(updated_at)")
        db.execSQL("CREATE TABLE memo_tags(memo_row INTEGER NOT NULL, tag TEXT NOT NULL, PRIMARY KEY(memo_row, tag))")
        db.execSQL("CREATE INDEX idx_memo_tags_tag ON memo_tags(tag)")
        db.execSQL(
            """
            CREATE TABLE attachments(
                uid         TEXT PRIMARY KEY,
                memo_row    INTEGER NOT NULL,
                name        TEXT,
                filename    TEXT NOT NULL,
                mime        TEXT NOT NULL,
                size        INTEGER NOT NULL DEFAULT 0,
                local_file  TEXT,
                cached_file TEXT,
                thumb_file  TEXT,
                fetch_at    INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX idx_attachments_memo ON attachments(memo_row)")
        createReactions(db)
        // Names seen during a full sweep, so pruning never loads thousands of rows into memory.
        db.execSQL("CREATE TABLE sync_seen(name TEXT PRIMARY KEY)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            db.execSQL("ALTER TABLE memos ADD COLUMN comment_count INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE attachments ADD COLUMN fetch_at INTEGER NOT NULL DEFAULT 0")
        }
        if (oldVersion < 3) {
            db.execSQL("ALTER TABLE memos ADD COLUMN delete_mode TEXT")
        }
        if (oldVersion < 4) {
            db.execSQL("ALTER TABLE memos ADD COLUMN loc_place TEXT")
            db.execSQL("ALTER TABLE memos ADD COLUMN loc_lat REAL")
            db.execSQL("ALTER TABLE memos ADD COLUMN loc_lon REAL")
        }
        if (oldVersion < 5) {
            // Local only: Memos has no colour field, so the tint is a note-to-self on this device.
            db.execSQL("ALTER TABLE memos ADD COLUMN color TEXT")
        }
        if (oldVersion < 6) createReactions(db)
    }

    /** A row per emoji per person; `name` is null until the server has it. */
    private fun createReactions(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE reactions(
                memo_row INTEGER NOT NULL,
                name     TEXT,
                creator  TEXT NOT NULL,
                type     TEXT NOT NULL,
                pending  INTEGER NOT NULL DEFAULT 0,
                removed  INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX idx_reactions_memo ON reactions(memo_row)")
    }
}

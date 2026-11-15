package net.reddec.mymemos

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.core.content.IntentCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.reddec.mymemos.data.Api
import net.reddec.mymemos.data.Attachment
import net.reddec.mymemos.data.Attachments
import net.reddec.mymemos.data.GeoPoint
import net.reddec.mymemos.data.currentLocation
import net.reddec.mymemos.data.grantedCoarseLocation
import net.reddec.mymemos.data.DateFilter
import net.reddec.mymemos.data.Db
import net.reddec.mymemos.data.DEFAULT_DATE_FORMAT
import net.reddec.mymemos.data.FeedMemo
import net.reddec.mymemos.data.attachmentMarker
import net.reddec.mymemos.data.isValidDatePattern
import net.reddec.mymemos.data.Memo
import net.reddec.mymemos.data.NewAttachment
import net.reddec.mymemos.data.Prefs
import net.reddec.mymemos.data.ReactionCount
import net.reddec.mymemos.data.Store
import net.reddec.mymemos.data.SyncEngine
import net.reddec.mymemos.data.SyncOutcome
import net.reddec.mymemos.data.TagCount
import net.reddec.mymemos.data.isOnline
import net.reddec.mymemos.data.toggleTask
import net.reddec.mymemos.work.SyncWorker
import java.io.File
import java.util.UUID
import androidx.core.content.FileProvider

sealed interface Screen {
    data object Feed : Screen
    data object Tags : Screen
    data object Settings : Screen
}

/** The composer: a new memo, an edit, or a shared payload waiting for words. */
data class EditorState(
    val rowId: Long? = null,
    /** Set when this draft is a comment on [parent] rather than a top-level memo. */
    val parent: String? = null,
    val content: String = "",
    val visibility: String = "PRIVATE",
    /** Files copied in but not yet attached to a row (a new memo has no row until save). */
    val newFiles: List<NewAttachment> = emptyList(),
    val importing: Boolean = false,
    val saving: Boolean = false,
    /** Attached place, if the user asked for one. */
    val location: GeoPoint? = null,
)

data class DetailState(
    val rowId: Long,
    val memo: Memo,
    val comments: List<Memo> = emptyList(),
    val commentsLoading: Boolean = false,
    val reactions: List<ReactionCount> = emptyList(),
)

data class UiState(
    val booting: Boolean = true,
    val signedIn: Boolean = false,
    val server: String = "",
    val username: String = "",
    val query: String = "",
    val selectedTags: Set<String> = emptySet(),
    val dateFilter: DateFilter? = null,
    /** The feed shows only memos that still have an unchecked task. */
    val openTasks: Boolean = false,
    val memos: List<FeedMemo> = emptyList(),
    val tags: List<TagCount> = emptyList(),
    /** Tag names newest first, for the composer's suggestions. */
    val recentTags: List<String> = emptyList(),
    val total: Int = 0,
    val pending: Int = 0,
    val failed: Int = 0,
    val syncing: Boolean = false,
    val signingIn: Boolean = false,
    val online: Boolean = true,
    val lastSync: Long = 0L,
    val backgroundSync: Boolean = true,
    val cacheImages: Boolean = true,
    val defaultVisibility: String = "PRIVATE",
    /** "archive" or "permanent" — what the delete action becomes on the server. */
    val deleteMode: String = "archive",
    /** New memos get the current position attached while you write. */
    val autoLocation: Boolean = true,
    /** Fold checked task items under a "N completed" row in the reader. */
    val completedTasksBelow: Boolean = false,
    /** java.time pattern for the date the composer inserts. */
    val dateFormat: String = DEFAULT_DATE_FORMAT,
    val offlineFiles: Boolean = true,
    val cacheBytes: Long = 0L,
    /** How much of the server is mirrored, for the settings screen. */
    val filesOffline: Int = 0,
    val filesTotal: Int = 0,
    val threadsOffline: Int = 0,
    val threadsTotal: Int = 0,
    val knownServers: List<String> = emptyList(),
    val authError: String? = null,
    val message: String? = null,
    val screen: Screen = Screen.Feed,
    val editor: EditorState? = null,
    val detail: DetailState? = null,
)

class MemosViewModel(application: Application) : AndroidViewModel(application) {

    private val prefs = Prefs(application)
    private val attachments = Attachments(application)
    private val store = Store(Db(application))
    private val engine = SyncEngine(prefs, store, attachments)

    var state by mutableStateOf(UiState())
        private set

    private var reloadJob: Job? = null
    /** A share that arrived before sign-in, replayed as soon as the session exists. */
    private var pendingShare: Intent? = null
    private var lastAttemptAt = 0L
    /** Launcher shortcuts already published: the tag list barely changes, the call is not free. */
    private var publishedTags: List<String> = emptyList()

    init {
        val signedIn = prefs.server.isNotBlank() && !prefs.token.isNullOrBlank()
        state = state.copy(
            booting = false,
            signedIn = signedIn,
            server = prefs.server,
            username = prefs.username,
            lastSync = prefs.lastSync,
            backgroundSync = prefs.backgroundSync,
            offlineFiles = prefs.offlineFiles,
            defaultVisibility = prefs.defaultVisibility,
            deleteMode = prefs.deleteMode,
            autoLocation = prefs.autoLocation,
            completedTasksBelow = prefs.completedBelow,
            dateFormat = prefs.dateFormat,
            knownServers = prefs.knownServers(),
            online = isOnline(application),
        )
        reload()
        if (signedIn) {
            SyncWorker.schedule(application, prefs.backgroundSync)
            sync(manual = false)
            // One fix now, so the first memo of the session is stamped without waiting for GPS.
            warmLocation()
        }
    }

    // ------------------------------------------------------------------ filters

    fun setQuery(query: String) {
        state = state.copy(query = query)
        reload(debounce = true)
    }

    fun toggleTag(tag: String) {
        val selected = state.selectedTags
        state = state.copy(selectedTags = if (tag in selected) selected - tag else selected + tag)
        reload()
    }

    fun setDateFilter(filter: DateFilter?) {
        state = state.copy(dateFilter = filter)
        reload()
    }

    fun setOpenTasks(enabled: Boolean) {
        state = state.copy(openTasks = enabled)
        reload()
    }

    fun clearFilters() {
        state = state.copy(query = "", selectedTags = emptySet(), dateFilter = null, openTasks = false)
        reload()
    }

    fun open(screen: Screen) {
        state = state.copy(screen = screen)
        if (screen == Screen.Settings) refreshCacheSize()
    }

    // ------------------------------------------------------------------ compose

    /** Opens the composer. A new memo restores the unsaved draft; an edit loads the memo. */
    fun compose(rowId: Long? = null, prefill: String? = null) {
        if (!state.signedIn) return
        if (rowId != null) {
            val memo = withStore { it.get(rowId) } ?: return
            state = state.copy(
                editor = EditorState(
                    rowId = memo.rowId,
                    // A comment is a memo with a parent: keep it, so the sheet says "Edit comment".
                    parent = memo.parent,
                    content = memo.content,
                    visibility = memo.visibility,
                    location = memo.location,
                )
            )
            return
        }
        val draft = prefs.draft
        val content = when {
            !prefill.isNullOrBlank() -> prefill
            draft.isNotBlank() -> draft
            else -> ""
        }
        state = state.copy(
            editor = EditorState(content = content, visibility = prefs.defaultVisibility),
            message = if (prefill.isNullOrBlank() && draft.isNotBlank()) "Draft restored" else state.message,
        )
        // "Where were you" is usually the answer to "what am I writing"; filling it in the
        // background means the draft is already stamped by the time you hit save.
        if (prefs.autoLocation && grantedCoarseLocation(getApplication())) attachLocation(quiet = true)
    }

    fun setAutoLocation(enabled: Boolean) {
        prefs.autoLocation = enabled
        state = state.copy(autoLocation = enabled)
        if (enabled) warmLocation()
    }

    fun setCompletedTasksBelow(enabled: Boolean) {
        prefs.completedBelow = enabled
        state = state.copy(completedTasksBelow = enabled)
    }

    fun setDateFormat(pattern: String) {
        val trimmed = pattern.trim()
        if (!isValidDatePattern(trimmed)) {
            state = state.copy(message = "That is not a valid date pattern")
            return
        }
        prefs.dateFormat = trimmed
        state = state.copy(dateFormat = trimmed)
    }

    fun setVisibility(visibility: String) {
        val editor = state.editor ?: return
        state = state.copy(editor = editor.copy(visibility = visibility))
    }

    /** Closing keeps what was typed (as a draft) but drops files that were never attached. */
    fun closeComposer(content: String) {
        val editor = state.editor ?: return
        // Kept verbatim: a trailing space is what lets the next sentence start cleanly.
        if (editor.rowId == null) prefs.draft = content
        editor.newFiles.forEach { attachments.delete(it.localFile) }
        state = state.copy(editor = null)
    }

    /**
     * Copies picked or shared files in. The composer gets them back so it can drop their markers
     * into the text it owns; the text itself never travels through the model while typing.
     */
    fun attach(uris: List<Uri>, onImported: (List<NewAttachment>) -> Unit) {
        val editor = state.editor ?: return
        if (uris.isEmpty()) return
        state = state.copy(editor = editor.copy(importing = true))
        viewModelScope.launch {
            val imported = importFiles(uris)
            val current = state.editor ?: return@launch
            state = state.copy(editor = current.copy(newFiles = current.newFiles + imported, importing = false))
            onImported(imported)
        }
    }

    private suspend fun importFiles(uris: List<Uri>): List<NewAttachment> {
        var failure: String? = null
        val imported = withContext(Dispatchers.IO) {
            val files = ArrayList<NewAttachment>(uris.size)
            for (uri in uris) {
                try {
                    val file = attachments.import(uri)
                    if (file == null) {
                        Log.w("MyMemos", "shared file came back empty: $uri")
                        failure = "Could not read that file"
                    } else {
                        files += file
                    }
                } catch (error: Exception) {
                    Log.w("MyMemos", "could not read a shared file", error)
                    failure = error.message ?: "Could not add that file"
                }
            }
            files
        }
        failure?.let { state = state.copy(message = it) }
        return imported
    }

    /**
     * A file the camera or the microphone wrote into the cache is already a pending attachment.
     * It is uploaded exactly as written: no re-encoding, no resize.
     */
    fun addCaptured(file: File, mime: String, filename: String) {
        val editor = state.editor ?: run {
            attachments.delete(file.name)
            return
        }
        if (!file.exists() || file.length() <= 0L) {
            attachments.delete(file.name)
            state = state.copy(message = "Nothing was captured")
            return
        }
        val uid = file.name.substringAfter('-').substringBefore('.').ifBlank {
            UUID.randomUUID().toString().replace("-", "").take(20)
        }
        state = state.copy(
            editor = editor.copy(
                newFiles = editor.newFiles + NewAttachment(
                    uid = uid,
                    filename = filename,
                    mime = mime,
                    size = file.length(),
                    localFile = file.name,
                )
            )
        )
    }

    /** Prepares a file and a content URI for the system camera. */
    fun captureTarget(prefix: String, extension: String, mime: String): Pair<File, Uri>? {
        val file = attachments.captureTarget(prefix, extension)
        val uri = runCatching {
            FileProvider.getUriForFile(getApplication(), "${getApplication<Application>().packageName}.files", file)
        }.getOrNull()
        if (uri == null) {
            attachments.delete(file.name)
            return null
        }
        captureMime = mime
        return file to uri
    }

    private var captureMime: String = "image/jpeg"

    /** Names the captured file the way a person would, then queues it. */
    fun finishCapture(file: File?, success: Boolean) {
        if (file == null) return
        val stamp = System.currentTimeMillis() / 1000
        val name = when (captureMime) {
            "image/jpeg" -> "photo-$stamp.jpg"
            "video/mp4" -> "video-$stamp.mp4"
            "audio/mp4" -> "voice-$stamp.m4a"
            else -> "capture-$stamp"
        }
        if (success) addCaptured(file, captureMime, name) else attachments.delete(file.name)
    }

    /** Where the microphone should write, and the mime its file will carry. */
    fun audioTarget(): File? {
        val file = attachments.captureTarget("a", "m4a")
        captureMime = "audio/mp4"
        return file
    }

    fun notify(message: String) {
        state = state.copy(message = message)
    }

    /** Resolves the current place and attaches it to the draft. */
    fun attachLocation(quiet: Boolean = false) {
        if (state.editor == null) return
        // A fix taken at launch is usually still right; using it skips the ten-second wait.
        val warm = warmPoint
        if (warm != null && System.currentTimeMillis() - warmAt < WARM_MS) {
            state = state.copy(editor = state.editor?.copy(location = warm) ?: return)
            return
        }
        viewModelScope.launch {
            val point = currentLocation(getApplication())
            if (point == null) {
                if (!quiet) state = state.copy(message = "No position yet — allow location and try again")
                return@launch
            }
            rememberWarm(point)
            val current = state.editor ?: return@launch
            state = state.copy(editor = current.copy(location = point))
        }
    }

    /**
     * One position fix per session, kept until it goes stale: with "attach my location" on, the
     * composer opens with the place already filled in instead of a chip that pops in later.
     */
    fun warmLocation() {
        if (!prefs.autoLocation || !grantedCoarseLocation(getApplication())) return
        val warm = warmPoint
        if (warm != null && System.currentTimeMillis() - warmAt < WARM_MS) return
        if (warming) return
        warming = true
        viewModelScope.launch {
            val point = currentLocation(getApplication())
            warming = false
            if (point != null) rememberWarm(point)
        }
    }

    private var warmPoint: GeoPoint? = null
    private var warmAt = 0L
    private var warming = false

    private fun rememberWarm(point: GeoPoint) {
        warmPoint = point
        warmAt = System.currentTimeMillis()
    }

    /** A place chosen on the map instead of the current position. */
    fun setLocation(point: GeoPoint) {
        val editor = state.editor ?: return
        state = state.copy(editor = editor.copy(location = point))
    }

    fun removeLocation() {
        val editor = state.editor ?: return
        state = state.copy(editor = editor.copy(location = null))
    }

    /** Drops a queued file from the memo and from the disk; the composer removes its marker. */
    fun removeNewFile(file: NewAttachment) {
        val editor = state.editor ?: return
        attachments.delete(file.localFile)
        state = state.copy(editor = editor.copy(newFiles = editor.newFiles - file))
    }

    fun saveComposer(text: String) {
        val editor = state.editor ?: return
        if (editor.saving) return
        // Files are queued as a strip, not as markdown noise in the text; the markers are
        // appended here and rewritten into server paths by the sync engine.
        val queued = editor.newFiles.filterNot { it.uid in text }
        val content = (text.trim() + queued.joinToString("") {
            attachmentMarker(it.uid, it.filename, it.mime.startsWith("image/"))
        }).trim()
        if (content.isEmpty() && editor.newFiles.isEmpty()) {
            closeComposer("")
            return
        }
        state = state.copy(editor = editor.copy(saving = true))
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                if (editor.rowId == null) {
                    store.createLocal(
                        content,
                        editor.visibility,
                        parent = editor.parent,
                        files = editor.newFiles,
                        location = editor.location,
                    )
                } else {
                    editor.newFiles.forEach { store.addAttachment(editor.rowId, it) }
                    store.updateLocal(editor.rowId, content, editor.visibility, editor.location)
                }
            }
            prefs.draft = ""
            state = state.copy(editor = null, message = "Saved · will sync")
            reload()
            reloadDetail()
            sync(manual = false)
        }
    }

    // --------------------------------------------------------------- the reader

    fun openMemo(rowId: Long) {
        val memo = withStore { it.get(rowId) } ?: return
        val comments = withStore { it.comments(memo.name ?: "") }.orEmpty()
        state = state.copy(
            detail = DetailState(rowId = rowId, memo = memo, comments = comments, reactions = reactionsOf(rowId)),
        )
        val stale = (withStore { it.commentsSyncedAt(rowId) } ?: 0L) < System.currentTimeMillis() - 60_000L
        if (state.online && stale) loadComments(rowId, initial = true)
        // Reacting does not move the memo's update_time, so a pull never brings someone else's
        // reaction; opening the memo is where it is read.
        if (state.online) loadReactions(rowId)
    }

    /** Adds my reaction to that emoji, or takes it back; the queue carries it to the server. */
    fun toggleReaction(rowId: Long, type: String) {
        val me = prefs.userName
        if (me.isBlank()) return
        viewModelScope.launch {
            withContext(Dispatchers.IO) { store.toggleReaction(rowId, type, me) }
            reloadDetail()
            reload()
            sync(manual = false)
        }
    }

    private fun loadReactions(rowId: Long) {
        viewModelScope.launch {
            engine.refreshReactions(rowId)
            if (state.detail?.rowId != rowId) return@launch
            reloadDetail()
            reload()
        }
    }

    private fun reactionsOf(rowId: Long): List<ReactionCount> =
        withStore { it.reactions(rowId, prefs.userName) }.orEmpty()

    fun closeMemo() {
        state = state.copy(detail = null)
    }

    private fun loadComments(rowId: Long, initial: Boolean = false) {
        val detail = state.detail?.takeIf { it.rowId == rowId } ?: return
        state = state.copy(detail = detail.copy(commentsLoading = true))
        viewModelScope.launch {
            val comments = engine.refreshComments(rowId)
            val memo = withStore { it.get(rowId) } ?: return@launch
            val current = state.detail?.takeIf { it.rowId == rowId } ?: return@launch
            state = state.copy(
                detail = current.copy(memo = memo, comments = comments, commentsLoading = false),
            )
            if (initial) reload()
        }
    }

    /** A comment is a memo with a parent, so it gets the full composer — files and tags included. */
    fun composeComment(rowId: Long) {
        val detail = state.detail?.takeIf { it.rowId == rowId } ?: return
        val parent = detail.memo.name ?: return
        state = state.copy(
            editor = EditorState(
                parent = parent,
                visibility = detail.memo.visibility,
            )
        )
    }

    /** The text a share sheet needs; a row only carries the preview. */
    fun memoText(rowId: Long): String = withStore { it.get(rowId)?.content }.orEmpty()

    fun shareText(rowId: Long) = shareSheet(memoText(rowId))

    /**
     * Shares the memo's link instead of its text. Anything that makes a link impossible — a memo
     * the server has never seen, a space, an instance that refuses shares — falls back to the text
     * with a notice, so the action never dead-ends.
     */
    fun shareLink(rowId: Long) {
        val memo = withStore { it.get(rowId) } ?: return
        val name = memo.name
        when {
            name.isNullOrBlank() -> {
                state = state.copy(message = "Not on the server yet — sharing the text")
                shareText(rowId)
            }

            memo.visibility == "SPACE" -> {
                state = state.copy(message = "A memo in a space has no share link — sharing the text")
                shareText(rowId)
            }

            !isOnline(getApplication()) -> {
                state = state.copy(message = "Offline — sharing the text")
                shareText(rowId)
            }

            else -> viewModelScope.launch {
                val token = withContext(Dispatchers.IO) {
                    runCatching { Api(prefs.server, prefs.token).shareToken(name) }
                }
                token.onSuccess { shareSheet("${prefs.server}/memos/shares/$it") }
                    .onFailure { error ->
                        Log.w("MyMemos", "could not make a share link", error)
                        state = state.copy(message = "No link (${error.message}) — sharing the text")
                        shareText(rowId)
                    }
            }
        }
    }

    private fun shareSheet(text: String) {
        if (text.isBlank()) return
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
        val chooser = Intent.createChooser(send, "Share memo").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            getApplication<Application>().startActivity(chooser)
        } catch (_: Exception) {
            state = state.copy(message = "No app on this device can share")
        }
    }

    /** Local tint: no sync, no dirty flag, so it never reaches the server or the push queue. */
    fun setColor(rowId: Long, color: String?) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { store.setColor(rowId, color) }
            reloadDetail()
            reload()
        }
    }

    /** Flips a checkbox in the content, which is exactly what the server does with it. */
    fun toggleTask(rowId: Long, index: Int) {
        val memo = withStore { it.get(rowId) } ?: return
        val updated = toggleTask(memo.content, index)
        if (updated == memo.content) return
        viewModelScope.launch {
            withContext(Dispatchers.IO) { store.updateLocal(rowId, updated, memo.visibility) }
            reloadDetail()
            reload()
            sync(manual = false)
        }
    }

    fun setPinned(rowId: Long, pinned: Boolean) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { store.setPinned(rowId, pinned) }
            reloadDetail()
            reload()
            sync(manual = false)
        }
    }

    /**
     * Hides the memo at once and leaves the push to the caller, so Undo is real rather than a
     * lie: while the snackbar is up, nothing has reached the server.
     */
    fun delete(rowId: Long) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { store.delete(rowId, prefs.deleteMode) }
            if (state.detail?.rowId == rowId) state = state.copy(detail = null)
            reload()
        }
    }

    fun undoDelete(rowId: Long) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { store.restore(rowId) }
            reload()
        }
    }

    // -------------------------------------------------------------------- files

    /** Hands a cached file to whatever app can show it; the server path needs our token, so this
     *  is the only way a shared PDF or video opens at all. */
    fun viewFile(attachment: Attachment) {
        val application = getApplication<Application>()
        viewModelScope.launch {
            val file = engine.ensureFile(attachment)
            if (file == null) {
                state = state.copy(message = "Not cached yet — connect to open it")
                return@launch
            }
            val uri = runCatching {
                androidx.core.content.FileProvider.getUriForFile(application, "${application.packageName}.files", file)
            }.getOrNull()
            if (uri == null) {
                state = state.copy(message = "Could not open that file")
                return@launch
            }
            val open = Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, attachment.mime.ifBlank { "*/*" })
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            try {
                application.startActivity(open)
            } catch (_: Exception) {
                state = state.copy(message = "No app on this device opens that file")
            }
        }
    }

    // --------------------------------------------------------------------- sync

    fun sync(manual: Boolean = false) {
        if (state.syncing || !state.signedIn) return
        // A manual sync is the user saying "try again": a memo refused for being too large, or for
        // anything else the server has since been fixed about, goes back in the queue.
        if (manual) withStore { it.clearErrors() }
        lastAttemptAt = System.currentTimeMillis()
        state = state.copy(syncing = true)
        viewModelScope.launch {
            val outcome = engine.syncMemos(force = manual)
            state = state.copy(syncing = false, online = isOnline(getApplication()), lastSync = prefs.lastSync)
            when (outcome) {
                is SyncOutcome.Ok -> if (manual) state = state.copy(message = "Up to date")
                SyncOutcome.NeedsLogin -> state = state.copy(
                    signedIn = false,
                    authError = "Session expired — sign in again",
                )

                is SyncOutcome.Failed -> if (manual) state = state.copy(message = outcome.message)
                SyncOutcome.NotConfigured -> Unit
            }
            reload()
            reloadDetail()
            // The mirror is usable now; files and threads fill in behind it — the same pass the
            // background worker runs, so a foreground sync keeps the offline copy complete.
            if (outcome is SyncOutcome.Ok) {
                engine.cacheFiles()
                engine.cacheThreads()
                reload()
            }
            refreshCacheSize()
        }
    }

    fun onResume() {
        state = state.copy(online = isOnline(getApplication()))
        warmLocation()
        val stale = System.currentTimeMillis() - lastAttemptAt > 60_000L
        if (state.signedIn && stale) sync(manual = false)
    }

    // --------------------------------------------------------------------- auth

    fun signIn(server: String, username: String, password: String) {
        if (state.signingIn) return
        state = state.copy(signingIn = true, authError = null)
        viewModelScope.launch {
            try {
                val login = withContext(Dispatchers.IO) { Api.signIn(server, username, password) }
                prefs.saveSession(login.base, username, login.userName, login.token, login.tokenName)
                prefs.rememberServer(login.base)
                state = state.copy(
                    signingIn = false,
                    signedIn = true,
                    server = login.base,
                    username = username,
                    authError = null,
                    knownServers = prefs.knownServers(),
                )
                SyncWorker.schedule(getApplication(), prefs.backgroundSync)
                reload()
                pendingShare?.let { intent ->
                    pendingShare = null
                    onShared(intent)
                }
                sync(manual = true)
            } catch (e: Exception) {
                state = state.copy(signingIn = false, authError = e.message ?: "Sign in failed")
            }
        }
    }

    fun signOut() {
        val server = prefs.server
        val token = prefs.token
        val tokenName = prefs.tokenName
        prefs.clearSession()
        state = state.copy(signedIn = false, pending = 0, editor = null, detail = null, screen = Screen.Feed)
        SyncWorker.schedule(getApplication(), false)
        reload()
        // Revoke only the token this app minted; the password was never stored.
        if (!token.isNullOrBlank() && !tokenName.isNullOrBlank()) {
            viewModelScope.launch {
                withContext(Dispatchers.IO) {
                    runCatching { Api(server, token).deletePersonalAccessToken(tokenName) }
                        .onFailure { Log.w("MyMemos", "could not revoke the app token", it) }
                }
            }
        }
    }

    fun setBackgroundSync(enabled: Boolean) {
        prefs.backgroundSync = enabled
        state = state.copy(backgroundSync = enabled)
        SyncWorker.schedule(getApplication(), enabled)
    }

    fun setOfflineFiles(enabled: Boolean) {
        prefs.offlineFiles = enabled
        state = state.copy(offlineFiles = enabled)
        if (enabled) sync(manual = false)
    }

    fun setDefaultVisibility(visibility: String) {
        prefs.defaultVisibility = visibility
        state = state.copy(defaultVisibility = visibility)
    }

    fun setDeleteMode(mode: String) {
        prefs.deleteMode = mode
        state = state.copy(deleteMode = mode)
    }

    fun clearCache() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { engine.clearImageCache() }
            refreshCacheSize()
            reload()
            state = state.copy(message = "Pictures cleared")
        }
    }

    fun consumeMessage() {
        state = state.copy(message = null)
    }

    // ----------------------------------------------------------- share & shortcuts

    /** Android handed us text, links, images or files: open the composer with them attached. */
    fun onShared(intent: Intent) {
        val text = intent.getStringExtra(Intent.EXTRA_TEXT).orEmpty()
        val uris = sharedUris(intent)
        if (text.isBlank() && uris.isEmpty()) return
        if (!state.signedIn) {
            // Nothing is lost: the payload is replayed right after the first sign-in.
            pendingShare = intent
            return
        }
        // A share starts a fresh memo: an old draft would otherwise attach itself to it.
        prefs.draft = ""
        if (uris.isEmpty()) {
            compose(prefill = text.trim())
            return
        }
        // Files are copied in before the sheet opens, so the composer starts with the markers
        // already in its text instead of being rewritten under the user.
        viewModelScope.launch {
            val imported = importFiles(uris)
            state = state.copy(
                editor = EditorState(
                    content = text.trim(),
                    visibility = prefs.defaultVisibility,
                    newFiles = imported,
                )
            )
        }
    }

    /**
     * Senders disagree about EXTRA_STREAM: a Uri, a list of them, or a plain string path.
     * All three are accepted; anything else is ignored rather than crashing the share.
     */
    @Suppress("DEPRECATION") // Bundle.get is the only way to accept any of the shapes below.
    private fun sharedUris(intent: Intent): List<Uri> {
        IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)?.let { return listOf(it) }
        IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)?.let { list ->
            val uris = list.filterNotNull()
            if (uris.isNotEmpty()) return uris
        }
        return when (val raw = intent.extras?.get(Intent.EXTRA_STREAM)) {
            is Uri -> listOf(raw)
            is String -> listOfNotNull(Uri.parse(raw))
            is Collection<*> -> raw.mapNotNull { item ->
                when (item) {
                    is Uri -> item
                    is String -> Uri.parse(item)
                    else -> null
                }
            }

            else -> emptyList()
        }
    }

    // ------------------------------------------------------------------ internals

    private fun refreshCacheSize() {
        viewModelScope.launch {
            val bytes = withContext(Dispatchers.IO) { engine.cacheSize() }
            state = state.copy(cacheBytes = bytes)
            reload()
        }
    }

    private fun reloadDetail() {
        val detail = state.detail ?: return
        val memo = withStore { it.get(detail.rowId) }
        if (memo == null) {
            state = state.copy(detail = null)
            return
        }
        // Comments carry their own dirty flag, so they must be re-read after a push too.
        val comments = if (memo.name.isNullOrBlank()) emptyList() else withStore { it.comments(memo.name) }.orEmpty()
        state = state.copy(
            detail = detail.copy(memo = memo, comments = comments, reactions = reactionsOf(detail.rowId)),
        )
    }

    private fun reload(debounce: Boolean = false) {
        reloadJob?.cancel()
        reloadJob = viewModelScope.launch {
            if (debounce) delay(90)
            val current = state
            val snapshot = withContext(Dispatchers.IO) {
                runCatching {
                    // The cards carry their reaction chips, so one grouped query serves them all.
                    val reactions = store.reactionCounts(prefs.userName)
                    Snapshot(
                        memos = store.feed(
                            current.query,
                            current.selectedTags.toList(),
                            current.dateFilter?.from,
                            current.dateFilter?.to,
                            current.openTasks,
                        ).map { it.copy(reactions = reactions[it.rowId].orEmpty()) },
                        tags = store.tagCounts(),
                        recentTags = store.recentTags(),
                        pending = store.countPending(),
                        total = store.countMemos(),
                        failed = store.pendingErrors().size,
                        mirror = store.mirrorProgress(),
                    )
                }
            }
            snapshot.onSuccess { result ->
                state = state.copy(
                    memos = result.memos,
                    tags = result.tags,
                    recentTags = result.recentTags,
                    pending = result.pending,
                    total = result.total,
                    failed = result.failed,
                    filesOffline = result.mirror.files,
                    filesTotal = result.mirror.filesTotal,
                    threadsOffline = result.mirror.threads,
                    threadsTotal = result.mirror.threadsTotal,
                )
                publishShortcuts(result.tags)
            }.onFailure { error ->
                Log.w("MyMemos", "could not read the mirror", error)
                state = state.copy(message = "Could not read the local mirror")
            }
        }
    }

    /**
     * The launcher's tag shortcuts follow the tags on this device. Only the names matter, and only
     * when they change, so a reload that returns the same tags costs one comparison.
     */
    private fun publishShortcuts(tags: List<TagCount>) {
        val names = tags.take(4).map { it.name }
        if (names == publishedTags) return
        publishedTags = names
        Shortcuts.publish(getApplication(), names)
    }

    private fun <T> withStore(block: (Store) -> T): T? = runCatching { block(store) }.getOrElse {
        Log.w("MyMemos", "store read failed", it)
        null
    }

    private data class Snapshot(
        val memos: List<FeedMemo>,
        val tags: List<TagCount>,
        val recentTags: List<String>,
        val pending: Int,
        val total: Int,
        val failed: Int,
        val mirror: Store.MirrorProgress,
    )

    private companion object {
        /** A cached fix older than this is not worth stamping a note with. */
        const val WARM_MS = 2L * 60L * 1000L
    }
}

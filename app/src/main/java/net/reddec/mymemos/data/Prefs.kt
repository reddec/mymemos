package net.reddec.mymemos.data

import android.content.Context

/** Small typed wrapper over SharedPreferences (server, session, preferences). */
class Prefs(context: Context) {

    private val sp = context.getSharedPreferences("mymemos", Context.MODE_PRIVATE)

    var server: String
        get() = sp.getString("server", "").orEmpty()
        set(value) = sp.edit().putString("server", value).apply()

    var username: String
        get() = sp.getString("username", "").orEmpty()
        set(value) = sp.edit().putString("username", value).apply()

    /** Resource name of the signed-in user, `users/{name}`. */
    var userName: String
        get() = sp.getString("user_name", "").orEmpty()
        set(value) = sp.edit().putString("user_name", value).apply()

    /** Long-lived personal access token this app minted for itself. */
    var token: String?
        get() = sp.getString("token", null)
        set(value) = sp.edit().putString("token", value).apply()

    /** Resource name of that token, so sign-out can revoke it on the server. */
    var tokenName: String?
        get() = sp.getString("token_name", null)
        set(value) = sp.edit().putString("token_name", value).apply()

    var lastSync: Long
        get() = sp.getLong("last_sync", 0L)
        set(value) = sp.edit().putLong("last_sync", value).apply()

    var lastFullSync: Long
        get() = sp.getLong("last_full_sync", 0L)
        set(value) = sp.edit().putLong("last_full_sync", value).apply()

    var backgroundSync: Boolean
        get() = sp.getBoolean("background_sync", true)
        set(value) = sp.edit().putBoolean("background_sync", value).apply()

    /**
     * Mirror every attachment and comment thread, not just thumbnails: the point of the app is
     * that a memo reads the same in a plane as it does on the sofa.
     */
    var offlineFiles: Boolean
        get() = sp.getBoolean("offline_files", true)
        set(value) = sp.edit().putBoolean("offline_files", value).apply()

    /**
     * What the delete action does: "archive" hides the memo on the server but keeps it
     * recoverable in the Memos web UI, "permanent" deletes it for good.
     */
    var deleteMode: String
        get() = sp.getString("delete_mode", "archive").orEmpty()
        set(value) = sp.edit().putString("delete_mode", value).apply()

    /** Visibility new memos get; the composer can still change it per memo. */
    /** Stamp every new memo with where the phone is, unless the user turns it off. */
    var autoLocation: Boolean
        get() = sp.getBoolean("auto_location", true)
        set(value) = sp.edit().putBoolean("auto_location", value).apply()

    var defaultVisibility: String
        get() = sp.getString("default_visibility", "PRIVATE").orEmpty()
        set(value) = sp.edit().putString("default_visibility", value).apply()

    /** Fold checked task items under a "N completed" row in the reader. */
    var completedBelow: Boolean
        get() = sp.getBoolean("completed_below", false)
        set(value) = sp.edit().putBoolean("completed_below", value).apply()

    /** java.time pattern for the date the composer inserts; the default needs no explaining. */
    var dateFormat: String
        get() = sp.getString("date_format", DEFAULT_DATE_FORMAT).orEmpty()
        set(value) = sp.edit().putString("date_format", value).apply()

    /** Unsaved composer text, so a half-written memo survives a process death. */
    var draft: String
        get() = sp.getString("draft", "").orEmpty()
        set(value) = sp.edit().putString("draft", value).apply()

    /** Recently used addresses, newest first — offered as suggestions on the sign-in screen. */
    fun knownServers(): List<String> =
        sp.getString("known_servers", "").orEmpty().split("\n").filter { it.isNotBlank() }

    fun rememberServer(server: String) {
        val updated = (listOf(server) + knownServers().filter { it != server }).take(5)
        sp.edit().putString("known_servers", updated.joinToString("\n")).apply()
    }

    fun saveSession(server: String, username: String, userName: String, token: String, tokenName: String) {
        sp.edit()
            .putString("server", server)
            .putString("username", username)
            .putString("user_name", userName)
            .putString("token", token)
            .putString("token_name", tokenName)
            .apply()
    }

    fun clearSession() {
        sp.edit().remove("token").remove("token_name").remove("user_name").apply()
    }
}

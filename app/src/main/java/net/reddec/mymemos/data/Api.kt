package net.reddec.mymemos.data

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.URLEncoder
import java.util.Base64
import java.util.concurrent.TimeUnit

/**
 * Memos 26 REST client. Paths live under `/api/...`: the `/api/v1/...` routes of older releases
 * answer 410 Gone, so a wrong-version instance fails loudly at sign-in instead of silently.
 *
 * Auth is a personal access token this app mints for itself: Memos access tokens last fifteen
 * minutes and the refresh token is only exposed as a metadata header, so the intended path for a
 * long-lived API client is `POST /api/users/{user}/personalAccessTokens`.
 */
class Api(private val base: String, private val token: String? = null) {

    class Unauthorized : IOException("Not signed in")
    class ServerError(val status: Int, override val message: String) : IOException(message)

    data class Page(val memos: List<RemoteMemo>, val nextPageToken: String)

    private fun url(path: String, query: Map<String, String> = emptyMap()): String {
        val root = base.trimEnd('/') + path
        if (query.isEmpty()) return root
        return root + "?" + query.entries.joinToString("&") { (key, value) ->
            URLEncoder.encode(key, "UTF-8") + "=" + URLEncoder.encode(value, "UTF-8")
        }
    }

    private fun call(method: String, path: String, query: Map<String, String> = emptyMap(), body: String? = null): String {
        val builder = Request.Builder().url(url(path, query)).header("Accept", "application/json")
        if (!token.isNullOrBlank()) builder.header("Authorization", "Bearer $token")
        val requestBody = body?.toRequestBody(JSON)
        builder.method(method, requestBody)
        client.newCall(builder.build()).execute().use { response ->
            val text = response.body?.string().orEmpty()
            if (response.isSuccessful) return text
            val error = runCatching { JSONObject(text) }.getOrNull()
            val detail = error?.optString("message").orEmpty()
            val code = error?.optInt("code", 0) ?: 0
            if (response.code == 401 || code == 16) throw Unauthorized()
            throw ServerError(response.code, detail.ifBlank { "HTTP ${response.code}" })
        }
    }

    // ------------------------------------------------------------------ instance

    data class Profile(val version: String, val needsSetup: Boolean)

    fun profile(): Profile {
        val json = json(call("GET", "/api/instance/profile"))
        return Profile(version = json.optString("version"), needsSetup = json.optBoolean("needsSetup", false))
    }

    /** A non-JSON body means the address points at something that is not a Memos 26 instance. */
    private fun json(text: String): JSONObject = try {
        JSONObject(text)
    } catch (_: Exception) {
        throw IOException("Unexpected response — is this a Memos 26 instance?")
    }

    // --------------------------------------------------------------------- memos

    /** Incremental pulls filter on `updated_ts`; ascending order lets the cursor advance page by page. */
    fun listMemos(
        pageSize: Int = 100,
        pageToken: String? = null,
        filter: String? = null,
        orderBy: String? = "update_time asc",
        state: String? = null,
    ): Page {
        val query = buildMap {
            put("pageSize", pageSize.toString())
            if (!pageToken.isNullOrBlank()) put("pageToken", pageToken)
            if (!filter.isNullOrBlank()) put("filter", filter)
            if (!orderBy.isNullOrBlank()) put("orderBy", orderBy)
            if (!state.isNullOrBlank()) put("state", state)
        }
        val json = json(call("GET", "/api/memos", query))
        val array = json.optJSONArray("memos") ?: JSONArray()
        val memos = buildList { for (index in 0 until array.length()) add(parseMemo(array.getJSONObject(index))) }
        return Page(memos, json.optString("nextPageToken"))
    }

    /**
     * `memoId` becomes the server-side id, which makes an interrupted create safe to retry: the
     * replay answers 409 and the caller adopts the memo the first attempt created.
     */
    fun createMemo(
        content: String,
        visibility: String,
        memoId: String,
        createTime: String?,
        attachments: List<String> = emptyList(),
        location: GeoPoint? = null,
    ): RemoteMemo {
        val body = JSONObject().apply {
            put("content", content)
            put("visibility", visibility)
            // A note written offline yesterday keeps yesterday's date.
            if (!createTime.isNullOrBlank()) put("createTime", createTime)
            if (attachments.isNotEmpty()) put("attachments", attachmentRefs(attachments))
            if (location != null) put("location", locationJson(location))
        }
        val json = call(
            "POST",
            "/api/memos",
            query = mapOf("memoId" to memoId),
            body = body.toString(),
        )
        return parseMemo(json(json))
    }

    /** `update_time` in the mask is what makes the edit visible to everyone else's cursor. */
    fun updateMemo(
        name: String,
        content: String,
        visibility: String,
        pinned: Boolean,
        attachments: List<String> = emptyList(),
        location: GeoPoint? = null,
    ): RemoteMemo {
        val body = JSONObject().apply {
            put("content", content)
            put("visibility", visibility)
            put("pinned", pinned)
            put("attachments", attachmentRefs(attachments))
            if (location != null) put("location", locationJson(location))
        }
        val mask = buildString {
            append("content,visibility,pinned,attachments,update_time")
            // Only asserted when there is one: an omitted field leaves the server's copy alone.
            if (location != null) append(",location")
        }
        val json = call(
            "PATCH",
            "/api/${encodePath(name)}",
            query = mapOf("updateMask" to mask),
            body = body.toString(),
        )
        return parseMemo(json(json))
    }

    /** Hides the memo on the server without destroying it; the web UI can restore it. */
    fun archiveMemo(name: String) {
        val body = JSONObject().apply { put("state", "ARCHIVED") }
        call("PATCH", "/api/${encodePath(name)}", query = mapOf("updateMask" to "state"), body = body.toString())
    }

    fun deleteMemo(name: String) {
        call("DELETE", "/api/${encodePath(name)}")
    }

    /** Revokes one of this app's own tokens; best effort, sign-out must work offline too. */
    fun deletePersonalAccessToken(name: String) {
        call("DELETE", "/api/${encodePath(name)}")
    }

    /** Used when a create replays: the first attempt already put the memo there. */
    fun getMemo(name: String): RemoteMemo = parseMemo(json(call("GET", "/api/${encodePath(name)}")))

    // ------------------------------------------------------------------ comments

    fun listComments(parent: String): List<RemoteMemo> {
        val json = json(call("GET", "/api/${encodePath(parent)}/comments", mapOf("pageSize" to "200")))
        val array = json.optJSONArray("comments") ?: JSONArray()
        return buildList { for (index in 0 until array.length()) add(parseMemo(array.getJSONObject(index))) }
    }

    fun createComment(
        parent: String,
        content: String,
        visibility: String,
        memoId: String,
        createTime: String?,
        attachments: List<String> = emptyList(),
        location: GeoPoint? = null,
    ): RemoteMemo {
        val body = JSONObject().apply {
            put("content", content)
            put("visibility", visibility)
            if (!createTime.isNullOrBlank()) put("createTime", createTime)
            if (attachments.isNotEmpty()) put("attachments", attachmentRefs(attachments))
            if (location != null) put("location", locationJson(location))
        }
        val json = call(
            "POST",
            "/api/${encodePath(parent)}/comments",
            query = mapOf("commentId" to memoId),
            body = body.toString(),
        )
        return parseMemo(json(json))
    }

    // ------------------------------------------------------------------ reactions

    fun listReactions(parent: String): List<RemoteReaction> {
        val json = json(call("GET", "/api/${encodePath(parent)}/reactions", mapOf("pageSize" to "200")))
        return parseReactions(json.optJSONArray("reactions"))
    }

    /**
     * Adds one emoji. Despite the name on the wire this appends rather than replaces: Memos keeps
     * a row per person per emoji, so tapping a second emoji gives two rows, not a changed one.
     */
    fun addReaction(parent: String, type: String): RemoteReaction {
        val body = JSONObject().put("reaction", JSONObject().put("reactionType", type))
        return parseReaction(json(call("POST", "/api/${encodePath(parent)}/reactions", body = body.toString())))
    }

    fun deleteReaction(name: String) {
        call("DELETE", "/api/${encodePath(name)}")
    }

    // ---------------------------------------------------------------- share links

    /**
     * The share token of a memo, reusing an existing link that never expires so repeated taps do
     * not pile up grants. Memos resolves it as `{instance}/memos/shares/{token}`.
     */
    fun shareToken(name: String): String {
        val list = json(call("GET", "/api/${encodePath(name)}/shares"))
        val shares = list.optJSONArray("memoShares") ?: JSONArray()
        for (index in 0 until shares.length()) {
            val share = shares.optJSONObject(index) ?: continue
            if (share.optString("expireTime").isBlank()) return share.optString("name").substringAfterLast('/')
        }
        // No expiry: a link that dies without the user asking would be a silent failure.
        val created = json(call("POST", "/api/${encodePath(name)}/shares", body = "{}"))
        val token = created.optString("name").substringAfterLast('/')
        if (token.isBlank()) throw IOException("Server created no share link")
        return token
    }

    // --------------------------------------------------------------- attachments

    fun createAttachment(filename: String, mime: String, bytes: ByteArray): RemoteAttachment {
        val body = JSONObject().apply {
            put("filename", filename)
            put("type", mime)
            put("content", Base64.getEncoder().encodeToString(bytes))
        }
        val json = json(call("POST", "/api/attachments", body = body.toString()))
        return parseAttachment(json)
    }

    /** Streams `/file/...` to [target]. Attachment URLs require the same Bearer token. */
    fun download(path: String, thumbnail: Boolean, target: File) {
        val full = url(path, if (thumbnail) mapOf("thumbnail" to "true") else emptyMap())
        val request = Request.Builder().url(full).apply {
            if (!token.isNullOrBlank()) header("Authorization", "Bearer $token")
        }.build()
        client.newCall(request).execute().use { response ->
            if (response.code == 401) throw Unauthorized()
            if (!response.isSuccessful) {
            throw ServerError(
                response.code,
                if (response.code == 413) {
                    "too large for the server (HTTP 413) — raise the upload limit in front of Memos, then Sync now"
                } else {
                    "HTTP ${response.code}"
                },
            )
        }
            val body = response.body ?: throw ServerError(response.code, "Empty response")
            target.parentFile?.mkdirs()
            body.byteStream().use { input ->
                target.outputStream().use { output -> input.copyTo(output, DEFAULT_BUFFER_SIZE) }
            }
        }
    }

    // ------------------------------------------------------------------- parsing

    private fun locationJson(point: GeoPoint): JSONObject = JSONObject().apply {
        put("placeholder", point.place)
        put("latitude", point.latitude)
        put("longitude", point.longitude)
    }

    /** The server only needs an attachment's resource name to link it to a memo. */
    private fun attachmentRefs(names: List<String>): JSONArray = JSONArray().apply {
        for (name in names) put(JSONObject().put("name", name))
    }

    private fun parseMemo(json: JSONObject): RemoteMemo {
        val attachments = json.optJSONArray("attachments") ?: JSONArray()
        val tags = json.optJSONArray("tags") ?: JSONArray()
        return RemoteMemo(
            name = json.optString("name"),
            creator = json.optString("creator"),
            content = json.optString("content"),
            visibility = json.optString("visibility", "PRIVATE"),
            pinned = json.optBoolean("pinned", false),
            createdAt = parseServerTime(json.optString("createTime")),
            updatedAt = parseServerTime(json.optString("updateTime")),
            parent = json.optString("parent").takeIf { it.isNotBlank() },
            tags = buildList {
                for (index in 0 until tags.length()) {
                    val tag = tags.optString(index)
                    if (tag.isNotBlank()) add(tag)
                }
            },
            // COMMENT relations arrive with the memo, so the mirror learns which memos have a
            // thread without asking for each one.
            commentCount = countComments(json.optJSONArray("relations"), json.optString("name")),
            location = json.optJSONObject("location")?.let { spot ->
                val latitude = spot.optDouble("latitude", Double.NaN)
                val longitude = spot.optDouble("longitude", Double.NaN)
                if (latitude.isNaN() || longitude.isNaN()) null
                else GeoPoint(latitude, longitude, spot.optString("placeholder").ifBlank { geoLabel(latitude, longitude) })
            },
            attachments = buildList {
                for (index in 0 until attachments.length()) {
                    attachments.optJSONObject(index)?.let { add(parseAttachment(it)) }
                }
            },
            reactions = parseReactions(json.optJSONArray("reactions")),
        )
    }

    private fun parseReactions(array: JSONArray?): List<RemoteReaction> {
        if (array == null) return emptyList()
        return buildList { for (index in 0 until array.length()) array.optJSONObject(index)?.let { add(parseReaction(it)) } }
    }

    private fun parseReaction(json: JSONObject): RemoteReaction = RemoteReaction(
        name = json.optString("name"),
        creator = json.optString("creator"),
        type = json.optString("reactionType"),
    )

    private fun countComments(relations: JSONArray?, memoName: String): Int {
        if (relations == null || memoName.isBlank()) return 0
        var count = 0
        for (index in 0 until relations.length()) {
            val relation = relations.optJSONObject(index) ?: continue
            if (relation.optString("type") != "COMMENT") continue
            val parent = relation.optJSONObject("relatedMemo")?.optString("name").orEmpty()
            if (parent == memoName) count++
        }
        return count
    }

    private fun parseAttachment(json: JSONObject): RemoteAttachment = RemoteAttachment(
        name = json.optString("name"),
        filename = json.optString("filename"),
        mime = json.optString("type"),
        // int64 arrives as a JSON string from the proto JSON mapping.
        size = json.optString("size").toLongOrNull() ?: json.optLong("size", 0L),
    )

    /** What a successful sign-in leaves behind: the address and the app's own token. */
    data class Login(
        val base: String,
        val userName: String,
        val accessToken: String,
        val token: String,
        val tokenName: String,
    )

    companion object {
        private val JSON = "application/json; charset=utf-8".toMediaType()

        private val client: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(30, TimeUnit.SECONDS)
                .writeTimeout(60, TimeUnit.SECONDS)
                .callTimeout(120, TimeUnit.SECONDS)
                .retryOnConnectionFailure(true)
                .build()
        }

        /** Server address exactly as typed; a missing scheme is reported instead of guessed. */
        fun exactServer(raw: String): String? {
            val trimmed = raw.trim().trimEnd('/')
            if (trimmed.isEmpty()) return null
            if (!trimmed.startsWith("http://") && !trimmed.startsWith("https://")) return null
            if (trimmed.substringAfter("://").isBlank()) return null
            return trimmed
        }

        /**
         * Checks the instance, signs in with the password, and swaps the fifteen-minute session
         * token for a personal access token that never expires. The password is not stored.
         */
        fun signIn(rawServer: String, username: String, password: String): Login {
            val base = exactServer(rawServer)
                ?: throw IOException("Start the address with http:// or https://")

            val profile = try {
                Api(base).profile()
            } catch (e: ServerError) {
                throw IOException("No Memos API at that address (${e.message})")
            } catch (e: IOException) {
                throw IOException(e.message ?: "Could not reach the server")
            }
            majorVersion(profile.version)?.let { major ->
                if (major < 26) throw IOException("MyMemos needs Memos 26 or newer; this instance is ${profile.version}")
            }
            if (profile.needsSetup) throw IOException("Finish setting up Memos in a browser first")

            val session = try {
                val body = JSONObject().apply {
                    put(
                        "passwordCredentials",
                        JSONObject().apply {
                            put("username", username)
                            put("password", password)
                        },
                    )
                }
                val json = JSONObject(Api(base).call("POST", "/api/auth/signin", body = body.toString()))
                val user = json.optJSONObject("user")
                val accessToken = json.optString("accessToken")
                if (accessToken.isBlank() || user == null) throw IOException("Server sent no session token")
                Session(user.optString("name"), accessToken)
            } catch (e: ServerError) {
                if (e.status == 429) throw IOException("Too many attempts — wait a moment")
                if (e.status in 400..403) throw IOException("Wrong username or password")
                throw IOException("Sign in failed: ${e.message}")
            } catch (e: org.json.JSONException) {
                throw IOException("Unexpected response — is this a Memos 26 instance?")
            }

            val created = try {
                val body = JSONObject().apply {
                    put("description", "MyMemos Android")
                    put("expiresInDays", 0)
                }
                val json = JSONObject(
                    Api(base, session.accessToken).call(
                        "POST",
                        "/api/${encodePath(session.userName)}/personalAccessTokens",
                        body = body.toString(),
                    )
                )
                json.optString("token") to json.optJSONObject("personalAccessToken")?.optString("name").orEmpty()
            } catch (e: IOException) {
                throw IOException("Signed in, but the app could not create its access token: ${e.message}")
            }
            if (created.first.isBlank()) throw IOException("Server returned an empty access token")

            return Login(
                base = base,
                userName = session.userName,
                accessToken = session.accessToken,
                token = created.first,
                tokenName = created.second,
            )
        }

        private data class Session(val userName: String, val accessToken: String)

        private fun majorVersion(version: String): Int? =
            version.substringBefore('.').toIntOrNull()

        /** `memos/abc` → `memos/abc`, with each segment escaped for a URL path. */
        internal fun encodePath(name: String): String =
            name.split('/').joinToString("/") { URLEncoder.encode(it, "UTF-8").replace("+", "%20") }
    }
}

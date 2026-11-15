package net.reddec.mymemos

import net.reddec.mymemos.data.Api
import net.reddec.mymemos.data.GeoPoint
import net.reddec.mymemos.data.attachmentPath
import net.reddec.mymemos.data.isoSeconds
import net.reddec.mymemos.data.tagsOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.time.Instant
import java.util.UUID

/**
 * Contract tests against a real Memos 26.11.0. `scripts/e2e.sh` boots one and provides the
 * environment; without it every test is skipped so the normal suite never touches the network.
 */
class MemosApiE2ETest {

    private val server = System.getenv("MYMEMOS_E2E_SERVER").orEmpty()
    private val username = System.getenv("MYMEMOS_E2E_USER").orEmpty()
    private val password = System.getenv("MYMEMOS_E2E_PASSWORD").orEmpty()

    private fun newId(prefix: String = "e2e"): String =
        prefix + UUID.randomUUID().toString().replace("-", "").take(16)

    private fun login(): Api.Login {
        assumeTrue("set MYMEMOS_E2E_SERVER to run the contract tests", server.isNotBlank())
        return Api.signIn(server, username, password)
    }

    @Test
    fun signsInAndMintsItsOwnLongLivedToken() {
        val session = login()
        assertTrue(session.token.startsWith("memos_pat_"))
        assertTrue(session.tokenName.startsWith("users/"))
        assertTrue(session.userName.startsWith("users/"))

        // The token, not the fifteen-minute session token, is what the app keeps using.
        val api = Api(session.base, session.token)
        val memos = api.listMemos(pageSize = 1)
        assertTrue(memos.memos.size <= 1)
    }

    @Test
    fun rejectsAWrongPasswordAndAForeignAddress() {
        login()
        assertThrows(java.io.IOException::class.java) { Api.signIn(server, username, "definitely-wrong") }
        assertThrows(java.io.IOException::class.java) { Api.signIn("http://127.0.0.1:1", username, password) }
        assertThrows(java.io.IOException::class.java) { Api.signIn("127.0.0.1:8081", username, password) }
    }

    @Test
    fun createsEditsAndDeletesAMemo() {
        val session = login()
        val api = Api(session.base, session.token)
        val marker = "e2e-" + UUID.randomUUID().toString().take(8)
        val memoId = "e2e" + UUID.randomUUID().toString().replace("-", "").take(16)

        val created = api.createMemo("# $marker\n\n- [ ] task\n\n#e2e #" + marker, "PRIVATE", memoId, null)
        assertEquals("memos/$memoId", created.name)
        assertEquals("PRIVATE", created.visibility)
        assertTrue(created.tags.contains("e2e"))

        // A retry with the same id must not create a second memo.
        val replayed = runCatching { api.createMemo("duplicate", "PRIVATE", memoId, null) }
        assertTrue(replayed.isFailure)

        val updated = api.updateMemo(created.name, "# $marker\n\n- [x] task\n\n#e2e", "PUBLIC", true)
        assertTrue(updated.pinned)
        assertEquals("PUBLIC", updated.visibility)
        assertTrue(updated.updatedAt >= created.updatedAt)

        // The task mutator the reader uses must produce content the server also reads as done.
        val toggled = api.updateMemo(created.name, "# $marker\n\n- [ ] task\n\n#e2e", "PUBLIC", true)
        assertTrue(toggled.content.contains("- [ ] task"))

        api.deleteMemo(created.name)
        assertThrows(Api.ServerError::class.java) { api.getMemo(created.name) }
    }

    @Test
    fun anOfflineMemoKeepsItsOwnDate() {
        val session = login()
        val api = Api(session.base, session.token)
        val written = Instant.parse("2026-01-02T03:04:05Z")
        val memo = api.createMemo(
            "written offline",
            "PRIVATE",
            "e2e" + UUID.randomUUID().toString().replace("-", "").take(16),
            isoSeconds(written.toEpochMilli()),
        )
        try {
            assertEquals(written.toEpochMilli(), memo.createdAt)
        } finally {
            api.deleteMemo(memo.name)
        }
    }

    @Test
    fun pullsIncrementallyByUpdateTime() {
        val session = login()
        val api = Api(session.base, session.token)
        val before = System.currentTimeMillis()
        val created = api.createMemo("cursor probe " + UUID.randomUUID(), "PRIVATE", "e2e" + UUID.randomUUID().toString().replace("-", "").take(16), null)

        // Second-resolution timestamps: subtracting a second keeps the probe inside the window.
        val filter = "updated_ts >= timestamp(\"${isoSeconds(before - 1_000)}\")"
        val page = api.listMemos(pageSize = 100, filter = filter, orderBy = "update_time asc")
        assertTrue(page.memos.any { it.name == created.name })

        val ascending = page.memos.map { it.updatedAt }
        assertEquals(ascending.sorted(), ascending)
        api.deleteMemo(created.name)
    }

    @Test
    fun uploadsAnAttachmentAndFetchesItBack() {
        val session = login()
        val api = Api(session.base, session.token)
        val bytes = ByteArray(2048) { (it % 251).toByte() }
        val attachment = api.createAttachment("e2e.bin", "application/octet-stream", bytes)
        assertTrue(attachment.name.startsWith("attachments/"))
        assertEquals(bytes.size.toLong(), attachment.size)

        val memo = api.createMemo(
            "[e2e](${attachmentPath(attachment.name, attachment.filename)})",
            "PRIVATE",
            "e2e" + UUID.randomUUID().toString().replace("-", "").take(16),
            null,
            listOf(attachment.name),
        )
        assertEquals(1, memo.attachments.size)
        assertEquals(attachment.name, memo.attachments[0].name)

        val target = File.createTempFile("mymemos-e2e", ".bin")
        try {
            api.download(attachmentPath(attachment.name, attachment.filename), thumbnail = false, target = target)
            assertArrayEquals(bytes, Files.readAllBytes(target.toPath()))
        } finally {
            target.delete()
            api.deleteMemo(memo.name)
        }
    }

    @Test
    fun keepsAPlaceOnTheMemo() {
        val session = login()
        val api = Api(session.base, session.token)
        val here = GeoPoint(52.5200, 13.4050, "52.52000, 13.40500")
        val memo = api.createMemo("place probe", "PRIVATE", newId(), null, emptyList(), here)
        try {
            val fetched = api.getMemo(memo.name)
            val spot = fetched.location
            assertTrue("the server dropped the place", spot != null)
            assertEquals(here.latitude, spot!!.latitude, 0.0001)
            assertEquals(here.longitude, spot.longitude, 0.0001)

            // Editing without asserting a location must leave the stored one alone.
            val edited = api.updateMemo(memo.name, "place probe edited", "PRIVATE", false, emptyList(), null)
            assertEquals(here.latitude, edited.location!!.latitude, 0.0001)
        } finally {
            api.deleteMemo(memo.name)
        }
    }

    @Test
    fun commentsAreFlatAndCarryTheirParent() {
        val session = login()
        val api = Api(session.base, session.token)
        val memo = api.createMemo("parent memo " + UUID.randomUUID(), "PRIVATE", "e2e" + UUID.randomUUID().toString().replace("-", "").take(16), null)
        val comment = api.createComment(memo.name, "a reply #e2e", "PRIVATE", "c" + UUID.randomUUID().toString().replace("-", "").take(16), null)

        assertTrue(comment.name.startsWith("memos/"))
        // The create response states the parent only as a COMMENT relation; the listing is
        // authoritative, and Sync sets the parent from the request it just made.
        val listed = api.listComments(memo.name)
        val fromList = listed.first { it.name == comment.name }
        assertEquals(memo.name, fromList.parent)

        // Comments are not memos in the feed.
        val feed = api.listMemos(pageSize = 100)
        assertTrue(feed.memos.none { it.name == comment.name })

        api.deleteMemo(memo.name)
    }

    @Test
    fun localTagParsingAgreesWithTheServer() {
        val session = login()
        val api = Api(session.base, session.token)
        val samples = listOf(
            "#a-b #a/b #a.b #1 #tag,text #tag_1 x#notag ##heading #последний",
            "- [ ] #task in list",
            "trailing #end.",
            "#a#b",
        )
        for (sample in samples) {
            val memo = api.createMemo(sample, "PRIVATE", "e2e" + UUID.randomUUID().toString().replace("-", "").take(16), null)
            try {
                assertEquals("tags differ for: $sample", memo.tags.sorted(), tagsOf(sample).sorted())
            } finally {
                api.deleteMemo(memo.name)
            }
        }
    }

    @Test
    fun sharesAMemoByLinkAndReusesTheSameLink() {
        val session = login()
        val api = Api(session.base, session.token)
        val marker = "shared-" + UUID.randomUUID().toString().take(8)
        val memo = api.createMemo("# $marker", "PRIVATE", newId(), null)
        try {
            val token = api.shareToken(memo.name)
            assertTrue(token.isNotBlank())
            // A second tap must reuse the link that already exists, not mint another grant.
            assertEquals(token, api.shareToken(memo.name))

            // The token resolves to the memo without a session; that is what a link is for.
            val connection = java.net.URI("${session.base}/api/shares/$token/memo").toURL()
                .openConnection() as java.net.HttpURLConnection
            val body = connection.inputStream.bufferedReader().readText()
            assertEquals(200, connection.responseCode)
            assertTrue("shared memo does not carry its content", body.contains(marker))
        } finally {
            api.deleteMemo(memo.name)
        }
    }

    @Test
    fun reactionsRideWithTheMemoAndComeOffAgain() {
        val session = login()
        val api = Api(session.base, session.token)
        val memo = api.createMemo("reaction probe", "PRIVATE", newId(), null)
        try {
            val thumbs = api.addReaction(memo.name, "👍")
            assertEquals("👍", thumbs.type)
            assertEquals(session.userName, thumbs.creator)
            assertTrue(thumbs.name.startsWith(memo.name + "/reactions/"))

            // A second emoji is a second row: Memos keeps one per person per emoji, not one per
            // person, so the app must not "replace" a reaction by re-posting.
            api.addReaction(memo.name, "🎉")
            assertEquals(setOf("👍", "🎉"), api.listReactions(memo.name).map { it.type }.toSet())

            // The memo list carries the reactions, which is what lets a sync mirror them without
            // one request per memo.
            val listed = api.listMemos(pageSize = 100).memos.first { it.name == memo.name }
            assertEquals(setOf("👍", "🎉"), listed.reactions.map { it.type }.toSet())

            api.deleteReaction(thumbs.name)
            assertEquals(listOf("🎉"), api.listReactions(memo.name).map { it.type })
        } finally {
            api.deleteMemo(memo.name)
        }
    }

    @Test
    fun aWrongTokenIsRejectedAsUnauthenticated() {
        val session = login()
        val api = Api(session.base, "memos_pat_not-a-real-token")
        assertThrows(Api.Unauthorized::class.java) { api.listMemos(pageSize = 1) }
    }

    private fun assertArrayEquals(expected: ByteArray, actual: ByteArray) {
        assertEquals("attachment payload changed in transit", expected.size, actual.size)
        assertTrue(expected.contentEquals(actual))
    }
}

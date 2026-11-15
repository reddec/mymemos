package net.reddec.mymemos

import net.reddec.mymemos.data.Reaction
import net.reddec.mymemos.data.ReactionCount
import net.reddec.mymemos.data.summarizeReactions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A chip is one emoji with a count, and the reader and the card both draw what this returns, so the
 * counting and the "mine" mark are the part worth testing.
 */
class ReactionTest {

    @Test
    fun oneChipPerEmojiInArrivalOrder() {
        val chips = summarizeReactions(
            listOf(
                Reaction("memos/m/reactions/1", "users/me", "👍"),
                Reaction("memos/m/reactions/2", "users/other", "🎉"),
                Reaction("memos/m/reactions/3", "users/third", "👍", pending = true),
            ),
            me = "users/me",
        )
        assertEquals(
            listOf(ReactionCount("👍", 2, mine = true), ReactionCount("🎉", 1, mine = false)),
            chips,
        )
    }

    /** A reaction the user just took back leaves the chip immediately, before it reaches the server. */
    @Test
    fun aQueuedRemovalIsNotCounted() {
        val chips = summarizeReactions(
            listOf(Reaction("memos/m/reactions/1", "users/me", "👍", pending = true, removed = true)),
            me = "users/me",
        )
        assertTrue(chips.isEmpty())
    }

    @Test
    fun mineFollowsTheSignedInUser() {
        val reactions = listOf(Reaction("memos/m/reactions/1", "users/other", "❤️"))
        assertFalse(summarizeReactions(reactions, "users/me").single().mine)
        // No signed-in name yet: nothing can be marked as the user's own.
        assertFalse(summarizeReactions(reactions, "").single().mine)
    }
}

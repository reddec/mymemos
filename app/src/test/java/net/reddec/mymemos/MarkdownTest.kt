package net.reddec.mymemos

import net.reddec.mymemos.data.leadingImage
import net.reddec.mymemos.data.continueListOnEnter
import net.reddec.mymemos.data.completedTaskCount
import net.reddec.mymemos.data.hasOpenTask
import net.reddec.mymemos.data.indentLines
import net.reddec.mymemos.data.insertSnippet
import net.reddec.mymemos.data.localAttachmentIds
import net.reddec.mymemos.data.parseMarkdown
import net.reddec.mymemos.data.plainText
import net.reddec.mymemos.data.prefixLines
import net.reddec.mymemos.data.previewOf
import net.reddec.mymemos.data.rewriteAttachmentMarkers
import net.reddec.mymemos.data.safeFileName
import net.reddec.mymemos.data.tagRuns
import net.reddec.mymemos.data.tagsOf
import net.reddec.mymemos.data.toggleTask
import net.reddec.mymemos.data.unindentLines
import net.reddec.mymemos.data.wrapSelection
import org.commonmark.ext.gfm.tables.TableBlock
import org.commonmark.ext.gfm.tables.TableCell
import org.commonmark.ext.gfm.tables.TableRow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The tag cases are the ones a live Memos 26.11.0 server reported, so local parsing cannot drift
 * from what the server will index. See scripts/e2e.sh for the server-side half.
 */
class MarkdownTest {

    @Test
    fun readsTagsTheWayMemosDoes() {
        val content = "#a-b #a/b #a.b #1 #tag,text #tag_1 x#notag ##heading #последний"
        assertEquals(
            listOf("a-b", "a/b", "a", "1", "tag", "tag_1", "notag", "heading", "последний"),
            tagsOf(content),
        )
    }

    @Test
    fun ignoresTagsInsideCodeAndUrls() {
        val content = "real #tag\n\n`#notATag`\n\n```\n#alsoNot\n```\n\n[link](https://example.com/#fragment)"
        assertEquals(listOf("tag"), tagsOf(content))
    }

    @Test
    fun splitsLiteralsAtTheirTags() {
        assertEquals(
            listOf("note " to null, "#home" to "home", " and " to null, "#a/b" to "a/b", "/." to null),
            tagRuns("note #home and #a/b/.").map { it.text to it.tag },
        )
        assertEquals(listOf("#home" to "home"), tagRuns("#home").map { it.text to it.tag })
        assertEquals(emptyList<Pair<String, String?>>(), tagRuns("no tags ### here").filter { it.tag != null }.map { it.text to it.tag })
    }

    @Test
    fun doesNotTreatAHashRunAsATag() {
        assertEquals(emptyList<String>(), tagsOf("###"))
        assertEquals(listOf("a", "b"), tagsOf("#a#b"))
    }

    @Test
    fun flattensMarkdownForTheFeedPreview() {
        val content = "## Idea\n\n**Offline** first, with _local_ notes and a [link](https://example.com).\n\n- one\n- two"
        assertEquals("Idea\nOffline first, with local notes and a link.\none\ntwo", plainText(content))
        // Tags are metadata for the row, not part of the preview.
        assertEquals("Grocery\noat milk\nbread", previewOf("## Grocery\n\n- oat milk #home\n- bread #home"))
        assertEquals("Idea\nOffline first", previewOf(content).take(18))
        assertEquals(
            "Two things",
            previewOf(
                "Two things\n\n![photo.jpg](/file/attachments/x/photo.jpg)\n" +
                    "\n[voice.m4a](/file/attachments/x/voice.m4a)\n"
            ),
        )
    }

    @Test
    fun findsTheImageAMemoLeadsWith() {
        assertEquals("/file/attachments/abc/pic.png", leadingImage("![](/file/attachments/abc/pic.png)\n\ntext"))
        assertEquals("local-attachment:abc", leadingImage("  ![alt](local-attachment:abc)"))
        assertNull(leadingImage("text first\n\n![](/file/attachments/abc/pic.png)"))
        assertNull(leadingImage(""))
    }

    @Test
    fun togglesTheTaskThatWasTapped() {
        val content = "- [ ] one\n- [x] two\n- [ ] three"
        assertEquals("- [ ] one\n- [ ] two\n- [ ] three", toggleTask(content, 1))
        assertEquals("- [x] one\n- [x] two\n- [ ] three", toggleTask(content, 0))
        assertEquals("- [ ] one\n- [x] two\n- [x] three", toggleTask(content, 2))
    }

    @Test
    fun ignoresTaskSamplesInsideFencedCode() {
        val content = "```\n- [ ] sample\n```\n\n- [ ] real"
        // The snippet is not a checkbox the reader draws, so it must not shift the numbering.
        assertEquals("```\n- [ ] sample\n```\n\n- [x] real", toggleTask(content, 0))
    }

    @Test
    fun rewritesQueuedAttachmentMarkers() {
        val content = "![shot](local-attachment:ab12)\n\n[doc](local-attachment:cd34)"
        assertEquals(listOf("ab12", "cd34"), localAttachmentIds(content))
        val rewritten = rewriteAttachmentMarkers(content) { uid ->
            if (uid == "ab12") "/file/attachments/ab12/shot.png" else null
        }
        assertEquals("![shot](/file/attachments/ab12/shot.png)\n\n[doc](local-attachment:cd34)", rewritten)
    }

    @Test
    fun wrapsAndPrefixesSelections() {
        val wrapped = wrapSelection("hello world", 6, 11, "**")
        assertEquals("hello **world**", wrapped.text)
        assertEquals(15, wrapped.selectionEnd)

        val bold = wrapSelection("ab", 1, 1, "**")
        assertEquals("a****b", bold.text)
        assertEquals(3, bold.selectionStart)

        // The selection spans the line break, so both touched lines get the prefix.
        val listed = prefixLines("one\ntwo\nthree", 2, 4, "- ")
        assertEquals("- one\n- two\nthree", listed.text)
        assertEquals(0, listed.selectionStart)
        assertEquals(11, listed.selectionEnd)

        // Tapping "list" in an empty composer starts one, caret after the marker.
        val blank = prefixLines("", 0, 0, "- ")
        assertEquals("- ", blank.text)
        assertEquals(2, blank.selectionStart)
        assertEquals(2, blank.selectionEnd)

        // A blank line in the middle of the text is a list item too.
        assertEquals("one\n- \ntwo", prefixLines("one\n\ntwo", 4, 4, "- ").text)

        // One line keeps the caret where it was, so indent can be tapped twice.
        val indented = prefixLines("- one", 3, 3, "  ")
        assertEquals("  - one", indented.text)
        assertEquals(5, indented.selectionStart)
    }

    @Test
    fun carriesTheListMarkerToTheNextLine() {
        val task = continueListOnEnter("- [ ] buy milk", "- [ ] buy milk\n", 16)
        assertEquals("- [ ] buy milk\n- [ ] ", task?.text)

        val bullet = continueListOnEnter("- one", "- one\n", 6)
        assertEquals("- one\n- ", bullet?.text)

        val numbered = continueListOnEnter("1. one", "1. one\n", 7)
        assertEquals("1. one\n2. ", numbered?.text)

        // Enter on an empty item ends the list rather than adding another marker.
        val exit = continueListOnEnter("- [ ] ", "- [ ] \n", 7)
        assertEquals("\n", exit?.text)

        // Ordinary text keeps behaving like a text field.
        assertEquals(null, continueListOnEnter("hello", "hello\n", 6))
        assertEquals(null, continueListOnEnter("hello", "hello world", 11))
    }

    @Test
    fun insertsTagsWhereTheCaretIs() {
        val appended = insertSnippet("hello", 5, "#tag")
        assertEquals("hello #tag ", appended.text)
        assertEquals(11, appended.selectionEnd)

        val empty = insertSnippet("", 0, "#")
        assertEquals("# ", empty.text)

        // A newline already separates, so no extra space is added.
        val afterLine = insertSnippet("first\n", 6, "#x")
        assertEquals("first\n#x ", afterLine.text)
    }

    @Test
    fun keepsFileNamesSafeForTheCache() {
        assertEquals("shot.png", safeFileName("shot.png"))
        assertEquals("a_b_c.pdf", safeFileName("/tmp/a b?c.pdf"))
        assertEquals("file", safeFileName("///"))
    }

    @Test
    fun indentsOneLevelPerTapAndOutdentsOnHold() {
        val once = indentLines("- one", 3, 3)
        assertEquals("  - one", once.text)

        // The same key keeps nesting: a second level, then a third.
        val twice = indentLines(once.text, once.selectionStart, once.selectionEnd)
        assertEquals("    - one", twice.text)
        val thrice = indentLines(twice.text, twice.selectionStart, twice.selectionEnd)
        assertEquals("      - one", thrice.text)

        // Taking a level off works the same way, down to column zero and no further.
        val back = unindentLines(thrice.text, thrice.selectionStart, thrice.selectionEnd)
        assertEquals("    - one", back.text)
        assertEquals("- one", unindentLines("  - one", 5, 5).text)
        assertEquals("- one", unindentLines("- one", 3, 3).text)
        // A hand-typed single space is one level too.
        assertEquals("- one", unindentLines(" - one", 3, 3).text)

        // A selection nests every touched line.
        assertEquals("  one\n  two\nthree", indentLines("one\ntwo\nthree", 2, 4).text)

        // Indenting an empty composer adds nothing.
        assertEquals("", indentLines("", 0, 0).text)
    }

    @Test
    fun findsOpenTasksOutsideCodeFences() {
        assertTrue(hasOpenTask("- [ ] buy milk"))
        assertTrue(hasOpenTask("notes\n\n* [ ] nested check"))
        assertTrue(hasOpenTask("1. [ ] numbered too"))
        assertFalse(hasOpenTask("- [x] done\n- [X] also done"))
        assertFalse(hasOpenTask("no tasks here"))
        assertFalse(hasOpenTask("```\n- [ ] sample\n```"))
        assertFalse(hasOpenTask("`- [ ] inline code`"))
    }

    @Test
    fun countsCompletedTasksForTheFoldedPreview() {
        assertEquals(2, completedTaskCount("- [x] one\n- [ ] two\n- [X] three"))
        assertEquals(0, completedTaskCount("- [ ] one\n- [ ] two"))
        // A sample inside a fence is code, not a task.
        assertEquals(1, completedTaskCount("- [x] real\n```\n- [x] sample\n```"))
    }

    @Test
    fun flattensATableRowByRowForThePreview() {
        val table = "| Name | Qty |\n|:-----|----:|\n| oat milk | 2 |\n| bread | 1 |"
        // One line per row with the cells kept apart: the card shows a table, not one long token.
        assertEquals("Name Qty\noat milk 2\nbread 1", plainText(table))
        assertEquals("Name Qty\noat milk 2\nbread 1", previewOf(table))
    }

    @Test
    fun readsTableCellsAndTheirAlignment() {
        val rows = tableRows("| Name | Qty | Cost |\n|:-----|:---:|-----:|\n| milk | 2 | 3.50 |")
        assertEquals(2, rows.size)
        assertEquals(3, rows[0].size)
        assertTrue(rows[0].all { it.isHeader })
        assertFalse(rows[1].any { it.isHeader })
        assertEquals(
            listOf(TableCell.Alignment.LEFT, TableCell.Alignment.CENTER, TableCell.Alignment.RIGHT),
            rows[0].map { it.alignment },
        )
    }

    /** The cells of a GFM table, row by row — the shape the reader draws. */
    private fun tableRows(markdown: String): List<List<TableCell>> {
        val table = parseMarkdown(markdown).firstChild as TableBlock
        val rows = ArrayList<List<TableCell>>()
        var section = table.firstChild
        while (section != null) {
            var row = section.firstChild
            while (row != null) {
                if (row is TableRow) {
                    val cells = ArrayList<TableCell>()
                    var cell = row.firstChild
                    while (cell != null) {
                        if (cell is TableCell) cells += cell
                        cell = cell.next
                    }
                    rows += cells
                }
                row = row.next
            }
            section = section.next
        }
        return rows
    }
}

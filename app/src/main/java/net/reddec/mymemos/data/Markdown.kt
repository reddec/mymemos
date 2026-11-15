package net.reddec.mymemos.data

import org.commonmark.ext.autolink.AutolinkExtension
import org.commonmark.ext.gfm.strikethrough.StrikethroughExtension
import org.commonmark.ext.gfm.tables.TableCell
import org.commonmark.ext.gfm.tables.TableRow
import org.commonmark.ext.gfm.tables.TablesExtension
import org.commonmark.ext.task.list.items.TaskListItemsExtension
import org.commonmark.node.AbstractVisitor
import org.commonmark.node.BlockQuote
import org.commonmark.node.Code
import org.commonmark.node.CustomNode
import org.commonmark.node.FencedCodeBlock
import org.commonmark.node.HardLineBreak
import org.commonmark.node.Heading
import org.commonmark.node.Image
import org.commonmark.node.IndentedCodeBlock
import org.commonmark.node.Node
import org.commonmark.node.Paragraph
import org.commonmark.node.SoftLineBreak
import org.commonmark.node.Text
import org.commonmark.node.ThematicBreak
import org.commonmark.parser.Parser

/** Marker the composer writes for a file that has not reached the server yet. */
const val LOCAL_ATTACHMENT = "local-attachment:"

private val parser: Parser = Parser.builder()
    .extensions(
        listOf(
            StrikethroughExtension.create(),
            AutolinkExtension.create(),
            TaskListItemsExtension.create(),
            TablesExtension.create(),
        )
    )
    .build()

fun parseMarkdown(content: String): Node = parser.parse(content)

/**
 * Markdown flattened to text, as the feed shows it. Link destinations are dropped on purpose: a
 * preview full of URLs is noise, and the link text already says what it is.
 */
fun plainText(content: String): String {
    val builder = StringBuilder()
    val visitor = object : AbstractVisitor() {
        /** Blocks start on their own line: a preview that runs list items together is unreadable. */
        private fun block(node: Node) {
            builder.append('\n')
            visitChildren(node)
        }

        override fun visit(paragraph: Paragraph) = block(paragraph)
        override fun visit(heading: Heading) = block(heading)
        override fun visit(blockQuote: BlockQuote) = block(blockQuote)
        override fun visit(thematicBreak: ThematicBreak) = block(thematicBreak)
        // Lists and their items add no separator: the paragraph inside each item carries it.

        override fun visit(text: Text) {
            builder.append(text.literal)
            visitChildren(text)
        }

        override fun visit(code: Code) {
            builder.append(' ').append(code.literal).append(' ')
            visitChildren(code)
        }

        override fun visit(fencedCodeBlock: FencedCodeBlock) {
            builder.append(' ').append(fencedCodeBlock.literal.orEmpty()).append(' ')
            visitChildren(fencedCodeBlock)
        }

        override fun visit(indentedCodeBlock: IndentedCodeBlock) {
            builder.append(' ').append(indentedCodeBlock.literal.orEmpty()).append(' ')
            visitChildren(indentedCodeBlock)
        }

        override fun visit(softLineBreak: SoftLineBreak) {
            builder.append(' ')
            visitChildren(softLineBreak)
        }

        override fun visit(hardLineBreak: HardLineBreak) {
            builder.append(' ')
            visitChildren(hardLineBreak)
        }

        // A table flattens to one line per row with its cells kept apart, so a preview reads as
        // words instead of one long token. Extension nodes arrive as CustomNode.
        override fun visit(customNode: CustomNode) {
            when (customNode) {
                is TableRow -> builder.append('\n')
                is TableCell -> builder.append(' ')
            }
            visitChildren(customNode)
        }

        // An image contributes no text at all — not even its alt: in a preview it reads like a
        // stray filename, and the feed shows the thumbnail instead.
        override fun visit(image: Image) = Unit
    }
    parser.parse(content).accept(visitor)
    return builder.toString()
        .replace(INLINE_SPACE, " ")
        .replace(SPACE_AROUND_NEWLINE, "\n")
        .replace(EXTRA_NEWLINES, "\n\n")
        .trim()
}

/**
 * Summary stored next to the content so the feed never parses markdown. Tags are dropped: the row
 * already lists them, and repeating `#tag` inside the text doubles the noise.
 */
fun previewOf(content: String): String {
    // Attachments are pictures and files, not words: a feed row shows a thumbnail or nothing.
    var text = plainText(ATTACHMENT_LINK.replace(content, ""))
    for (tag in tagsOf(content).sortedByDescending { it.length }) {
        text = text.replace(Regex("#" + Regex.escape(tag) + "(?![\\w/-])"), "")
    }
    return text.replace(INLINE_SPACE, " ").replace(SPACE_AROUND_NEWLINE, "\n").trim().take(400)
}

private val ATTACHMENT_LINK = Regex(
    "!?\\[[^\\]]*]\\((?:/file/attachments/|" + Regex.escape(LOCAL_ATTACHMENT) + ")[^)]*\\)",
)

private val INLINE_SPACE = Regex("[ \\t]+")
private val SPACE_AROUND_NEWLINE = Regex(" *\\n *")
private val EXTRA_NEWLINES = Regex("\\n{3,}")

/**
 * Tags exactly as Memos sees them: a `#` plus an identifier whose segments are letters, digits,
 * `_`, `-`, `+`, `&` joined by `/`, scanned over literal text only (code is skipped).
 */
fun tagsOf(content: String): List<String> {
    val found = ArrayList<String>()
    val visitor = object : AbstractVisitor() {
        override fun visit(text: Text) {
            scanTags(text.literal, found)
            visitChildren(text)
        }
    }
    parser.parse(content).accept(visitor)
    return found.distinct()
}

private fun isTagChar(c: Char): Boolean =
    c.isLetterOrDigit() || c == '_' || c == '-' || c == '+' || c == '&'

/** A run of literal text, with the tag name when the run is a `#tag`. */
data class TagRun(val text: String, val tag: String?)

/**
 * Splits one literal at its tags, so the renderer can make them tappable; [tagsOf] is the same
 * scan, flattened. A trailing `/` is not part of the tag and stays in the surrounding text.
 */
fun tagRuns(text: String): List<TagRun> {
    val runs = ArrayList<TagRun>()
    var plain = 0
    var index = 0
    while (index < text.length) {
        if (text[index] != '#') {
            index++
            continue
        }
        var end = index + 1
        while (end < text.length && (isTagChar(text[end]) || text[end] == '/')) end++
        val value = text.substring(index + 1, end).trimEnd('/')
        if (value.isEmpty()) {
            index++
            continue
        }
        val tagEnd = index + 1 + value.length
        if (index > plain) runs += TagRun(text.substring(plain, index), null)
        runs += TagRun(text.substring(index, tagEnd), value)
        plain = tagEnd
        index = tagEnd
    }
    if (plain < text.length) runs += TagRun(text.substring(plain), null)
    return runs
}

private fun scanTags(text: String, into: MutableList<String>) {
    for (run in tagRuns(text)) run.tag?.let(into::add)
}

/** The image a memo leads with, if it starts with one — the feed shows its thumbnail. */
private val LEADING_IMAGE =
    Regex("""^\s*!\[[^\]]*]\(\s*<?([^)>\s]+)>?(?:\s+"[^"]*")?\s*\)""")

fun leadingImage(content: String): String? {
    val first = content.lineSequence().firstOrNull { it.isNotBlank() } ?: return null
    return LEADING_IMAGE.find(first)?.groupValues?.get(1)
}

/** A `- [x]` line, the shape both the Memos renderer and its task toggle understand. */
private val TASK_LINE = Regex("""^(\s*(?:[-*+]|\d{1,9}[.)])\s+\[)([ xX])(])""")

/**
 * Flips the [index]-th task checkbox, counting from the top of the memo — the same order the
 * reader draws them in. Fenced code is skipped so a `- [ ]` sample inside a snippet cannot shift
 * the numbering.
 */
fun toggleTask(content: String, index: Int): String {
    var seen = -1
    var fenced = false
    return content.split("\n").joinToString("\n") { line ->
        val trimmed = line.trimStart()
        if (trimmed.startsWith("```") || trimmed.startsWith("~~~")) {
            fenced = !fenced
            line
        } else if (fenced) {
            line
        } else {
            val match = TASK_LINE.find(line)
            if (match == null) {
                line
            } else {
                seen++
                if (seen != index) {
                    line
                } else {
                    val mark = if (match.groupValues[2] == " ") "x" else " "
                    match.groupValues[1] + mark + match.groupValues[3] + line.substring(match.range.last + 1)
                }
            }
        }
    }
}

/** The markdown a queued file appears as until it has a server name. */
fun attachmentMarker(uid: String, filename: String, image: Boolean): String =
    if (image) "\n\n![$filename]($LOCAL_ATTACHMENT$uid)\n" else "\n\n[$filename]($LOCAL_ATTACHMENT$uid)\n"

/** Attachment ids the content still refers to locally. */
fun localAttachmentIds(content: String): List<String> =
    Regex(Regex.escape(LOCAL_ATTACHMENT) + "([A-Za-z0-9-]+)").findAll(content)
        .map { it.groupValues[1] }
        .distinct()
        .toList()

/** Rewrites queued attachment markers into the server path once the file has been uploaded. */
fun rewriteAttachmentMarkers(content: String, resolve: (String) -> String?): String =
    Regex(Regex.escape(LOCAL_ATTACHMENT) + "([A-Za-z0-9-]+)").replace(content) { match ->
        resolve(match.groupValues[1]) ?: match.value
    }

/** Editor toolbar primitives, kept here so they can be tested without a UI. */
data class EditResult(val text: String, val selectionStart: Int, val selectionEnd: Int)

fun wrapSelection(text: String, start: Int, end: Int, marker: String): EditResult {
    val from = start.coerceIn(0, text.length)
    val to = end.coerceIn(from, text.length)
    val selected = text.substring(from, to)
    val before = text.substring(0, from)
    val after = text.substring(to)
    val caret = from + marker.length + selected.length + marker.length
    return if (selected.isEmpty()) {
        EditResult(before + marker + marker + after, from + marker.length, from + marker.length)
    } else {
        EditResult(before + marker + selected + marker + after, caret, caret)
    }
}

private val TASK_PREFIX = Regex("""^(\s*)([-*+])\s+\[[ xX]\]\s+""")
private val BULLET_PREFIX = Regex("""^(\s*)([-*+])\s+""")
private val NUMBER_PREFIX = Regex("""^(\s*)(\d{1,9})([.)])\s+""")

/** The marker a list line starts with, as text plus its length. */
private fun listPrefix(line: String): Pair<String, Int>? {
    TASK_PREFIX.find(line)?.let { return "${it.groupValues[1]}- [ ] " to it.value.length }
    BULLET_PREFIX.find(line)?.let { return "${it.groupValues[1]}${it.groupValues[2]} " to it.value.length }
    NUMBER_PREFIX.find(line)?.let { match ->
        val next = match.groupValues[2].toIntOrNull()?.plus(1) ?: return null
        return "${match.groupValues[1]}$next${match.groupValues[3]} " to match.value.length
    }
    return null
}

/**
 * A new line inside a list keeps the marker, so a task list stays a task list. Pressing Enter on
 * an already-empty item ends the list instead of growing it. Returns null for any other edit.
 */
fun continueListOnEnter(oldText: String, newText: String, caret: Int): EditResult? {
    if (newText.length != oldText.length + 1) return null
    val at = caret.coerceIn(1, newText.length)
    if (newText[at - 1] != '\n') return null
    if (newText.removeRange(at - 1, at) != oldText) return null

    val lineStart = newText.lastIndexOf('\n', at - 2) + 1
    val line = newText.substring(lineStart, at - 1)
    val (prefix, prefixLength) = listPrefix(line) ?: return null

    if (line.substring(prefixLength).isBlank()) {
        val text = newText.removeRange(lineStart, at - 1)
        return EditResult(text, lineStart.coerceAtMost(text.length), lineStart.coerceAtMost(text.length))
    }
    val text = newText.substring(0, at) + prefix + newText.substring(at)
    return EditResult(text, at + prefix.length, at + prefix.length)
}

/**
 * Inserts a snippet at the caret, adding the separating space the text needs. Tags are content in
 * Memos, so this is how the composer "assigns" one.
 */
fun insertSnippet(text: String, caret: Int, snippet: String): EditResult {
    val at = caret.coerceIn(0, text.length)
    val before = text.substring(0, at)
    val needsSpace = before.isNotEmpty() && !before.last().isWhitespace()
    val insertion = (if (needsSpace) " " else "") + snippet + " "
    return EditResult(before + insertion + text.substring(at), at + insertion.length, at + insertion.length)
}

/**
 * Prefixes every line touched by the selection, so a list can become a bullet list in one tap.
 * A blank line gets the marker too, which is how tapping "list" in an empty composer starts one.
 */
fun prefixLines(text: String, start: Int, end: Int, prefix: String): EditResult {
    val block = blockAt(text, start, end)
    val prefixed = block.text.split("\n").joinToString("\n") { prefix + it }
    val updated = text.substring(0, block.start) + prefixed + text.substring(block.end)
    // Several lines: select what was just prefixed. One line: keep the caret where it was, moved
    // along with the text, so the next tap (indent twice) does not jump to the end.
    return if (block.text.contains('\n')) EditResult(updated, block.start, block.start + prefixed.length)
    else {
        val from = start.coerceIn(0, text.length)
        val to = end.coerceIn(from, text.length)
        EditResult(updated, from + prefix.length, to + prefix.length)
    }
}

private const val INDENT = "  "

/** Adds one nesting level (two spaces) to every touched line. Tap it again for the next level. */
fun indentLines(text: String, start: Int, end: Int): EditResult {
    val block = blockAt(text, start, end)
    // An empty line has nothing to nest under; leave the text alone instead of adding spaces.
    if (block.text.isBlank()) return EditResult(text, start.coerceIn(0, text.length), end.coerceIn(0, text.length))
    val indented = block.text.split("\n").joinToString("\n") { INDENT + it }
    val updated = text.substring(0, block.start) + indented + text.substring(block.end)
    return if (block.text.contains('\n')) EditResult(updated, block.start, block.start + indented.length)
    else {
        val from = start.coerceIn(0, text.length)
        val to = end.coerceIn(from, text.length)
        EditResult(updated, from + INDENT.length, to + INDENT.length)
    }
}

/** Takes one nesting level back off every touched line; a line with no indent stays as it is. */
fun unindentLines(text: String, start: Int, end: Int): EditResult {
    val block = blockAt(text, start, end)
    val lines = block.text.split("\n")
    if (lines.none { it.startsWith(" ") }) {
        return EditResult(text, start.coerceIn(0, text.length), end.coerceIn(0, text.length))
    }
    val outdented = lines.joinToString("\n") { line ->
        // Up to two spaces: a hand-typed single space is still one level.
        when {
            line.startsWith(INDENT) -> line.removePrefix(INDENT)
            line.startsWith(" ") -> line.removePrefix(" ")
            else -> line
        }
    }
    val updated = text.substring(0, block.start) + outdented + text.substring(block.end)
    if (block.text.contains('\n')) return EditResult(updated, block.start, block.start + outdented.length)

    val removed = block.text.length - outdented.length
    val caret = (start - removed).coerceIn(block.start, updated.length)
    val tail = (end - removed).coerceIn(caret, updated.length)
    return EditResult(updated, caret, tail)
}

/** The whole lines the selection touches, with their offsets in the text. */
private data class LineBlock(val start: Int, val end: Int, val text: String)

private fun blockAt(text: String, start: Int, end: Int): LineBlock {
    val from = start.coerceIn(0, text.length)
    val to = end.coerceIn(from, text.length)
    val lineStart = text.lastIndexOf('\n', (from - 1).coerceAtLeast(0)).let { if (from == 0) 0 else it + 1 }
    val lineEnd = text.indexOf('\n', to).let { if (it == -1) text.length else it }
    return LineBlock(lineStart, lineEnd, text.substring(lineStart, lineEnd))
}

/** True when any task line is still open; fenced code is skipped, as in [toggleTask]. */
fun hasOpenTask(content: String): Boolean {
    var fenced = false
    for (line in content.lineSequence()) {
        val trimmed = line.trimStart()
        if (trimmed.startsWith("```") || trimmed.startsWith("~~~")) {
            fenced = !fenced
            continue
        }
        if (fenced) continue
        val match = TASK_LINE.find(line) ?: continue
        if (match.groupValues[2] == " ") return true
    }
    return false
}

/** How many task lines are already checked; the preview folds these away with the reader. */
fun completedTaskCount(content: String): Int {
    var fenced = false
    var count = 0
    for (line in content.lineSequence()) {
        val trimmed = line.trimStart()
        if (trimmed.startsWith("```") || trimmed.startsWith("~~~")) {
            fenced = !fenced
            continue
        }
        if (fenced) continue
        val match = TASK_LINE.find(line) ?: continue
        if (match.groupValues[2] != " ") count++
    }
    return count
}

fun isImageMime(mime: String): Boolean = mime.startsWith("image/")

/** A filesystem-safe file name; the original name still travels to the server. */
fun safeFileName(name: String): String {
    val cleaned = name.substringAfterLast('/').replace(Regex("[^A-Za-z0-9._-]"), "_").take(80)
    return cleaned.ifBlank { "file" }
}

/** `/file/attachments/{uid}/{filename}` — the path the server serves an attachment from. */
fun attachmentPath(name: String, filename: String): String =
    "/file/$name/" + java.net.URLEncoder.encode(filename, "UTF-8").replace("+", "%20")

package net.reddec.mymemos.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.LinkInteractionListener
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import net.reddec.mymemos.R
import net.reddec.mymemos.data.completedTaskCount
import net.reddec.mymemos.data.tagRuns
import net.reddec.mymemos.data.parseMarkdown
import org.commonmark.ext.gfm.strikethrough.Strikethrough
import org.commonmark.ext.gfm.tables.TableBlock
import org.commonmark.ext.gfm.tables.TableCell
import org.commonmark.ext.gfm.tables.TableRow
import org.commonmark.ext.task.list.items.TaskListItemMarker
import org.commonmark.node.BlockQuote
import org.commonmark.node.BulletList
import org.commonmark.node.Code
import org.commonmark.node.CustomNode
import org.commonmark.node.Emphasis
import org.commonmark.node.FencedCodeBlock
import org.commonmark.node.HardLineBreak
import org.commonmark.node.Heading
import org.commonmark.node.Image
import org.commonmark.node.IndentedCodeBlock
import org.commonmark.node.Link
import org.commonmark.node.ListItem
import org.commonmark.node.Node
import org.commonmark.node.OrderedList
import org.commonmark.node.Paragraph
import org.commonmark.node.SoftLineBreak
import org.commonmark.node.StrongEmphasis
import org.commonmark.node.Text as MarkdownText
import org.commonmark.node.ThematicBreak
import java.util.Collections
import java.util.IdentityHashMap

/** Tags inside rendered markdown are links to the filter; null in places that should not navigate. */
private val LocalTagClick = androidx.compose.runtime.staticCompositionLocalOf<((String) -> Unit)?> { null }

/**
 * Renders the markdown subset Memos writes. Blocks become composables (so images can be
 * full-width and checkboxes can be tapped); inline formatting becomes one [AnnotatedString] per
 * block. Everything is drawn from local data — nothing here fetches.
 *
 * With [collapseCompleted] checked task items leave the body and wait under a "N completed" row at
 * the bottom; the checkbox indices stay those of the full document, so tapping still rewrites the
 * right line.
 */
@Composable
fun MarkdownView(
    markdown: String,
    modifier: Modifier = Modifier,
    onTask: ((index: Int) -> Unit)? = null,
    onTag: ((String) -> Unit)? = null,
    collapseCompleted: Boolean = false,
    image: @Composable (destination: String) -> Unit = {},
    file: @Composable (destination: String, label: String) -> Unit = { _, _ -> },
) {
    val document = remember(markdown) { parseMarkdown(markdown) }
    val tasks = remember(document) { taskIndexes(document) }
    val completed = remember(document, collapseCompleted) {
        if (collapseCompleted) completedItems(document) else emptyList()
    }
    val skip: Set<Node> = remember(completed) {
        Collections.newSetFromMap(IdentityHashMap<Node, Boolean>()).apply { addAll(completed) }
    }
    var showCompleted by rememberSaveable(markdown) { mutableStateOf(false) }

    SelectionContainer {
        androidx.compose.runtime.CompositionLocalProvider(LocalTagClick provides onTag) {
            Column(modifier) {
                BlockChildren(document, tasks, onTask, image, file, skip)
                if (completed.isNotEmpty()) {
                    CompletedBlock(
                        items = completed,
                        expanded = showCompleted,
                        onToggle = { showCompleted = !showCompleted },
                        tasks = tasks,
                        onTask = onTask,
                        image = image,
                        file = file,
                        skip = skip,
                    )
                }
            }
        }
    }
}

private fun completedItems(document: Node): List<ListItem> {
    val items = ArrayList<ListItem>()
    val visitor = object : org.commonmark.node.AbstractVisitor() {
        override fun visit(item: ListItem) {
            val marker = item.firstChild as? TaskListItemMarker
            if (marker != null && marker.isChecked) items += item
            visitChildren(item)
        }
    }
    document.accept(visitor)
    return items
}

private fun taskIndexes(document: Node): Map<Node, Int> {
    val map = IdentityHashMap<Node, Int>()
    var index = 0
    val visitor = object : org.commonmark.node.AbstractVisitor() {
        override fun visit(customNode: CustomNode) {
            if (customNode is TaskListItemMarker) map[customNode] = index++
            visitChildren(customNode)
        }
    }
    document.accept(visitor)
    return map
}

@Composable
private fun BlockChildren(
    node: Node,
    tasks: Map<Node, Int>,
    onTask: ((Int) -> Unit)?,
    image: @Composable (String) -> Unit,
    file: @Composable (String, String) -> Unit,
    skip: Set<Node>,
) {
    var child = node.firstChild
    while (child != null) {
        val current = child
        androidx.compose.runtime.key(current) {
            Block(current, tasks, onTask, image, file, skip)
        }
        child = child.next
    }
}

@Composable
private fun Block(
    node: Node,
    tasks: Map<Node, Int>,
    onTask: ((Int) -> Unit)?,
    image: @Composable (String) -> Unit,
    file: @Composable (String, String) -> Unit,
    skip: Set<Node>,
) {
    when (node) {
        is Heading -> {
            HeadingBlock(node)
            Spacer(Modifier.height(if (node.level <= 2) 10.dp else 6.dp))
        }

        is Paragraph -> {
            ParagraphBlock(node, image, file)
            Spacer(Modifier.height(12.dp))
        }

        is BulletList -> {
            ListBlock(node, tasks, onTask, image, file, skip)
            Spacer(Modifier.height(10.dp))
        }

        is OrderedList -> {
            ListBlock(node, tasks, onTask, image, file, skip)
            Spacer(Modifier.height(10.dp))
        }

        is BlockQuote -> {
            Row(Modifier.padding(bottom = 12.dp).height(IntrinsicSize.Min)) {
                Box(Modifier.width(2.dp).fillMaxHeight().background(MaterialTheme.colorScheme.outlineVariant))
                Spacer(Modifier.width(12.dp))
                Column {
                    BlockChildren(node, tasks, onTask, image, file, skip)
                }
            }
        }

        is FencedCodeBlock -> {
            CodeBlock(node.literal.orEmpty())
            Spacer(Modifier.height(12.dp))
        }

        is IndentedCodeBlock -> {
            CodeBlock(node.literal.orEmpty())
            Spacer(Modifier.height(12.dp))
        }

        is ThematicBreak -> {
            Hairline(Modifier.padding(vertical = 12.dp))
        }

        is TableBlock -> {
            TableBlockView(node)
            Spacer(Modifier.height(12.dp))
        }

        else -> BlockChildren(node, tasks, onTask, image, file, skip)
    }
}

@Composable
private fun HeadingBlock(node: Heading) {
    Text(
        inlineText(node),
        style = when (node.level) {
            1 -> MaterialTheme.typography.headlineMedium
            2 -> MaterialTheme.typography.headlineSmall
            else -> MaterialTheme.typography.titleLarge
        },
        color = MaterialTheme.colorScheme.onBackground,
    )
}

@Composable
private fun ParagraphBlock(
    node: Paragraph,
    image: @Composable (String) -> Unit,
    file: @Composable (String, String) -> Unit,
) {
    val images = imagesIn(node)
    val fileLink = singleFileLink(node)
    when {
        // Images alone make a block; their alt text is a caption, not a paragraph.
        images.isNotEmpty() && onlyImages(node) -> {
            for (destination in images) ImageBlock(destination, image)
        }

        fileLink != null -> file(fileLink.first, fileLink.second)

        else -> Text(inlineText(node), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onBackground)
    }
}

@Composable
private fun ImageBlock(destination: String, image: @Composable (String) -> Unit) {
    Box(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        image(destination)
    }
}

/** One row of a markdown table: whether it is the header, and its cells in column order. */
private class TableLine(val header: Boolean, val cells: List<TableCell>)

private fun TableRow.cellList(): List<TableCell> {
    val cells = ArrayList<TableCell>()
    var child = firstChild
    while (child != null) {
        if (child is TableCell) cells += child
        child = child.next
    }
    return cells
}

private fun tableLines(table: TableBlock): List<TableLine> {
    val lines = ArrayList<TableLine>()
    var section = table.firstChild // TableHead or TableBody
    while (section != null) {
        var row = section.firstChild
        while (row != null) {
            if (row is TableRow) {
                val cells = row.cellList()
                // The extension marks the header on the cells, so a head section is not needed here.
                lines += TableLine(cells.firstOrNull()?.isHeader == true, cells)
            }
            row = row.next
        }
        section = section.next
    }
    return lines
}

/**
 * A table as the server wrote it: a tinted header row, then one row per line, with the alignment
 * markers (`:---`, `---:`) carried through to the cell text.
 *
 * Each column keeps the width its text needs, measured rather than guessed; when the row is wider
 * than the screen the widest column gives up the overflow and wraps. That is the only column with
 * room to wrap in, and it keeps a header like "Pages" from breaking in the middle of the word.
 */
@Composable
private fun TableBlockView(table: TableBlock) {
    val lines = remember(table) { tableLines(table) }
    val columns = lines.maxOfOrNull { it.cells.size } ?: return
    // Alignment is a column property, and the parser only marks it on the header cells.
    val alignments = remember(lines) {
        lines.firstOrNull()?.cells.orEmpty().map { it.alignment.textAlign() }
    }
    val measurer = rememberTextMeasurer()
    val body = MaterialTheme.typography.bodyLarge
    val head = body.copy(fontWeight = FontWeight.SemiBold)
    // A cell's 7dp of padding each side, plus slack, so a column that exactly fits does not wrap.
    val allowance = with(LocalDensity.current) { 16.dp.toPx() }
    val scheme = MaterialTheme.colorScheme

    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val available = with(LocalDensity.current) { maxWidth.toPx() }
        val natural = remember(lines, measurer, body, head, allowance) {
            (0 until columns).map { column ->
                val widest = lines.maxOfOrNull { line ->
                    val text = line.cells.getOrNull(column)?.let { visibleText(it) }.orEmpty()
                    measurer.measure(
                        AnnotatedString(text),
                        style = if (line.header) head else body,
                        maxLines = 1,
                        softWrap = false,
                    ).size.width
                } ?: 0
                widest + allowance
            }
        }
        val overflow = natural.sum() - available
        val widest = natural.indices.maxByOrNull { natural[it] } ?: 0
        val weights = if (overflow <= 0f) natural else natural.mapIndexed { index, width ->
            if (index == widest) (width - overflow).coerceAtLeast(allowance) else width
        }

        Column(Modifier.fillMaxWidth()) {
            for ((index, line) in lines.withIndex()) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .then(if (line.header) Modifier.background(scheme.surfaceVariant) else Modifier)
                        .padding(vertical = 7.dp),
                ) {
                    for (column in 0 until columns) {
                        Box(Modifier.weight(weights[column]).padding(horizontal = 7.dp)) {
                            val cell = line.cells.getOrNull(column) ?: return@Box
                            Text(
                                inlineText(cell),
                                // Full width, or textAlign has nothing to align inside.
                                modifier = Modifier.fillMaxWidth(),
                                style = body.copy(
                                    fontWeight = if (line.header) FontWeight.SemiBold else FontWeight.Normal,
                                ),
                                textAlign = alignments.getOrElse(column) { TextAlign.Start },
                                color = scheme.onBackground,
                            )
                        }
                    }
                }
                if (index != lines.lastIndex) Hairline()
            }
        }
    }
}

private fun TableCell.Alignment?.textAlign(): TextAlign = when (this) {
    TableCell.Alignment.CENTER -> TextAlign.Center
    TableCell.Alignment.RIGHT -> TextAlign.End
    else -> TextAlign.Start
}

@Composable
private fun CodeBlock(literal: String) {
    Box(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 10.dp)
    ) {
        Text(
            literal.trimEnd(),
            style = Editorial.meta.copy(fontSize = 12.sp, lineHeight = 18.sp),
            color = MaterialTheme.colorScheme.onBackground,
        )
    }
}

@Composable
private fun ListBlock(
    node: Node,
    tasks: Map<Node, Int>,
    onTask: ((Int) -> Unit)?,
    image: @Composable (String) -> Unit,
    file: @Composable (String, String) -> Unit,
    skip: Set<Node>,
) {
    val ordered = node is OrderedList
    var index = 1
    val start = (node as? OrderedList)?.markerStartNumber ?: 1
    var child = node.firstChild
    while (child != null) {
        val item = child
        androidx.compose.runtime.key(item) {
            if (item is ListItem) {
                val marker = (item.firstChild as? TaskListItemMarker)
                // A completed item that the reader folded away is not drawn in place.
                if (item !in skip) {
                    if (marker != null) {
                        TaskRow(item, marker, tasks[marker] ?: -1, tasks, onTask, image, file, skip)
                    } else {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                            Text(
                                if (ordered) "${start + index - 1}." else "·",
                                style = Editorial.meta.copy(fontSize = 12.sp, lineHeight = 22.sp),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.width(20.dp),
                            )
                            Column(Modifier.weight(1f)) {
                                ItemContent(item, skipFirst = false, tasks, onTask, image, file, skip)
                            }
                        }
                    }
                }
                index++
            } else {
                Block(item, tasks, onTask, image, file, skip)
            }
        }
        child = child.next
    }
}

@Composable
private fun TaskRow(
    item: ListItem,
    marker: TaskListItemMarker,
    taskIndex: Int,
    tasks: Map<Node, Int>,
    onTask: ((Int) -> Unit)?,
    image: @Composable (String) -> Unit,
    file: @Composable (String, String) -> Unit,
    skip: Set<Node>,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Checkbox(
            checked = marker.isChecked,
            enabled = onTask != null,
            onToggle = { if (taskIndex >= 0) onTask?.invoke(taskIndex) },
        )
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            ItemContent(item, skipFirst = true, tasks, onTask, image, file, skip)
        }
    }
}

/** The folded-away checked items: they only cost a row until someone opens them. */
@Composable
private fun CompletedBlock(
    items: List<ListItem>,
    expanded: Boolean,
    onToggle: () -> Unit,
    tasks: Map<Node, Int>,
    onTask: ((Int) -> Unit)?,
    image: @Composable (String) -> Unit,
    file: @Composable (String, String) -> Unit,
    skip: Set<Node>,
) {
    Spacer(Modifier.height(10.dp))
    Hairline()
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onToggle)
            .semantics { role = Role.Button }
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Meta(if (items.size == 1) "1 completed" else "${items.size} completed")
        Spacer(Modifier.weight(1f))
        Meta(if (expanded) "Hide" else "Show", color = MaterialTheme.colorScheme.primary)
    }
    // Guarded rather than an early return: a composable that returns early makes the Compose
    // compiler emit a class D8 refuses to dex ("NON_LOCAL_RETURN").
    if (expanded) {
        for (item in items) {
            androidx.compose.runtime.key(item) {
                val marker = item.firstChild as? TaskListItemMarker
                if (marker != null) {
                    TaskRow(item, marker, tasks[marker] ?: -1, tasks, onTask, image, file, skip)
                }
            }
        }
        Spacer(Modifier.height(4.dp))
    }
}

@Composable
private fun ItemContent(
    item: ListItem,
    skipFirst: Boolean,
    tasks: Map<Node, Int>,
    onTask: ((Int) -> Unit)?,
    image: @Composable (String) -> Unit,
    file: @Composable (String, String) -> Unit,
    skip: Set<Node>,
) {
    var child = if (skipFirst) item.firstChild?.next else item.firstChild
    while (child != null) {
        val current = child
        androidx.compose.runtime.key(current) {
            Block(current, tasks, onTask, image, file, skip)
        }
        child = child.next
    }
}

@Composable
private fun Checkbox(checked: Boolean, enabled: Boolean, onToggle: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Box(
        Modifier
            .size(18.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(if (checked) scheme.primary else Color.Transparent)
            .border(1.dp, if (checked) scheme.primary else scheme.outlineVariant, RoundedCornerShape(10.dp))
            .clickable(enabled = enabled, onClick = onToggle)
            .semantics { role = Role.Checkbox },
        contentAlignment = Alignment.Center,
    ) {
        if (checked) {
            Icon(
                painterResource(R.drawable.ic_mdi_light_check),
                "Done",
                Modifier.size(13.dp),
                tint = scheme.onPrimary,
            )
        }
    }
}

// -------------------------------------------------------------------- inline text

@Composable
private fun inlineText(node: Node): AnnotatedString {
    val link = MaterialTheme.colorScheme.primary
    val code = MaterialTheme.colorScheme.surfaceVariant
    val onTag = LocalTagClick.current
    return remember(node, link, code, onTag) {
        buildInline(node, link, code) { tag -> onTag?.invoke(tag) }
    }
}

private fun buildInline(
    node: Node,
    linkColor: Color,
    codeBackground: Color,
    onTag: (String) -> Unit,
): AnnotatedString = buildAnnotatedString {
    appendChildren(node, SpanStyle(), linkColor, codeBackground, onTag)
}

private fun AnnotatedString.Builder.appendChildren(
    node: Node,
    style: SpanStyle,
    linkColor: Color,
    codeBackground: Color,
    onTag: (String) -> Unit,
    dropTags: Boolean = false,
) {
    var child = node.firstChild
    while (child != null) {
        appendNode(child, style, linkColor, codeBackground, onTag, dropTags)
        child = child.next
    }
}

private fun AnnotatedString.Builder.appendNode(
    node: Node,
    style: SpanStyle,
    linkColor: Color,
    codeBackground: Color,
    onTag: (String) -> Unit,
    dropTags: Boolean = false,
) {
    when (node) {
        is MarkdownText -> {
            for (run in tagRuns(node.literal)) {
                if (dropTags && run.tag != null) continue
                val start = length
                withStyle(style) { append(run.text) }
                val tag = run.tag ?: continue
                addLink(
                    LinkAnnotation.Clickable(
                        tag = "tag:$tag",
                        styles = TextLinkStyles(SpanStyle(color = linkColor)),
                        linkInteractionListener = LinkInteractionListener { onTag(tag) },
                    ),
                    start,
                    length,
                )
            }
        }

        is Emphasis -> appendChildren(node, style.copy(fontStyle = FontStyle.Italic), linkColor, codeBackground, onTag, dropTags)
        is StrongEmphasis -> appendChildren(node, style.copy(fontWeight = FontWeight.SemiBold), linkColor, codeBackground, onTag, dropTags)
        is Strikethrough -> appendChildren(node, style.copy(textDecoration = TextDecoration.LineThrough), linkColor, codeBackground, onTag, dropTags)
        is Code -> withStyle(
            style.copy(
                fontFamily = FontFamily.Monospace,
                background = codeBackground,
                fontSize = 13.sp,
            )
        ) { append(node.literal) }

        is Link -> {
            val start = length
            appendChildren(node, style, linkColor, codeBackground, onTag, dropTags)
            if (length > start) {
                addLink(
                    LinkAnnotation.Url(
                        node.destination,
                        TextLinkStyles(
                            style = SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline),
                        ),
                    ),
                    start,
                    length,
                )
            }
        }

        is Image -> appendChildren(node, style, linkColor, codeBackground, onTag, dropTags)
        is SoftLineBreak -> append(" ")
        is HardLineBreak -> append("\n")
        else -> appendChildren(node, style, linkColor, codeBackground, onTag, dropTags)
    }
}

// ---------------------------------------------------------------------- scanning

/**
 * The feed's version of the reader: one [AnnotatedString] instead of a column of blocks, so a card
 * can clamp it to a few lines. One newline between blocks; images and file rows are dropped (the
 * card already shows the leading thumbnail), and so are tags, which the card shows as chips.
 *
 * With [hideCompleted] checked tasks leave the preview like they leave the reader, and a
 * "N completed" line says where they went.
 */
@Composable
fun markdownPreview(markdown: String, hideCompleted: Boolean = false): AnnotatedString {
    val link = MaterialTheme.colorScheme.primary
    val code = MaterialTheme.colorScheme.surfaceVariant
    return remember(markdown, link, code, hideCompleted) {
        val full = buildAnnotatedString {
            var child = parseMarkdown(markdown).firstChild
            while (child != null) {
                appendPreviewBlock(child, link, code, dropTags = true, hideCompleted = hideCompleted)
                child = child.next
            }
            val completed = if (hideCompleted) completedTaskCount(markdown) else 0
            if (completed > 0) {
                endPreviewBlock()
                append(if (completed == 1) "1 completed" else "$completed completed")
            }
        }
        full.subSequence(0, full.text.trimEnd('\n').length)
    }
}

private fun AnnotatedString.Builder.endPreviewBlock() {
    if (length > 0) append('\n')
}

private fun AnnotatedString.Builder.appendPreviewBlock(
    node: Node,
    linkColor: Color,
    codeBackground: Color,
    dropTags: Boolean,
    hideCompleted: Boolean,
) {
    val onTag: (String) -> Unit = {}

    fun inline(target: Node, style: SpanStyle = SpanStyle()) {
        appendChildren(target, style, linkColor, codeBackground, onTag, dropTags)
        endPreviewBlock()
    }

    when (node) {
        is Heading -> inline(node, SpanStyle(fontWeight = FontWeight.SemiBold))
        is Paragraph ->
            if (!onlyImages(node) && singleFileLink(node) == null) inline(node) else Unit

        is BulletList -> previewList(node, ordered = false, linkColor, codeBackground, dropTags, hideCompleted)
        is OrderedList -> previewList(node, ordered = true, linkColor, codeBackground, dropTags, hideCompleted)
        is BlockQuote -> inline(node)

        is FencedCodeBlock, is IndentedCodeBlock -> {
            val literal = if (node is FencedCodeBlock) node.literal else (node as IndentedCodeBlock).literal
            withStyle(SpanStyle(fontFamily = FontFamily.Monospace, background = codeBackground, fontSize = 13.sp)) {
                append(literal.orEmpty().trimEnd())
            }
            endPreviewBlock()
        }

        is ThematicBreak -> Unit
        is TableBlock -> previewTable(node, linkColor, codeBackground, dropTags)
        else -> inline(node)
    }
}

/** A card shows a table as one line per row, cells separated by a dot. */
private fun AnnotatedString.Builder.previewTable(
    table: TableBlock,
    linkColor: Color,
    codeBackground: Color,
    dropTags: Boolean,
) {
    for (line in tableLines(table)) {
        for ((index, cell) in line.cells.withIndex()) {
            if (index > 0) append(" · ")
            appendChildren(cell, SpanStyle(), linkColor, codeBackground, {}, dropTags)
        }
        endPreviewBlock()
    }
}

private fun AnnotatedString.Builder.previewList(
    node: Node,
    ordered: Boolean,
    linkColor: Color,
    codeBackground: Color,
    dropTags: Boolean,
    hideCompleted: Boolean,
) {
    val start = (node as? OrderedList)?.markerStartNumber ?: 1
    var index = 0
    var child = node.firstChild
    while (child != null) {
        if (child is ListItem) {
            val marker = child.firstChild as? TaskListItemMarker
            if (hideCompleted && marker != null && marker.isChecked) {
                child = child.next
                continue
            }
            append(
                when {
                    marker != null -> if (marker.isChecked) "☑ " else "☐ "
                    ordered -> "${start + index}. "
                    else -> "· "
                }
            )
            appendChildren(child, SpanStyle(), linkColor, codeBackground, {}, dropTags)
            endPreviewBlock()
            index++
        } else {
            appendPreviewBlock(child, linkColor, codeBackground, dropTags, hideCompleted)
        }
        child = child.next
    }
}

/** True when a paragraph holds nothing but images (and the line breaks between them). */
private fun onlyImages(paragraph: Paragraph): Boolean {
    var child = paragraph.firstChild
    while (child != null) {
        when (child) {
            is Image, is SoftLineBreak, is HardLineBreak -> Unit
            is MarkdownText -> if (child.literal.isNotBlank()) return false
            else -> return false
        }
        child = child.next
    }
    return true
}

private fun imagesIn(paragraph: Paragraph): List<String> {
    val destinations = ArrayList<String>()
    var child = paragraph.firstChild
    while (child != null) {
        if (child is Image) destinations += child.destination
        child = child.next
    }
    return destinations
}

/** A paragraph that is nothing but one link to an attachment renders as a file row. */
private fun singleFileLink(paragraph: Paragraph): Pair<String, String>? {
    val link = paragraph.firstChild as? Link ?: return null
    if (link.next != null || visibleText(link).isBlank()) return null
    val destination = link.destination
    if (!destination.startsWith("/file/") && !destination.startsWith("local-attachment:")) return null
    return destination to visibleText(link)
}

private fun visibleText(node: Node): String {
    val builder = StringBuilder()
    val visitor = object : org.commonmark.node.AbstractVisitor() {
        override fun visit(text: MarkdownText) {
            builder.append(text.literal)
            visitChildren(text)
        }
    }
    node.accept(visitor)
    return builder.toString().trim()
}

package net.reddec.mymemos.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import net.reddec.mymemos.DetailState
import net.reddec.mymemos.R
import net.reddec.mymemos.data.Attachment
import net.reddec.mymemos.data.GeoPoint
import net.reddec.mymemos.data.LOCAL_ATTACHMENT
import net.reddec.mymemos.data.Memo
import net.reddec.mymemos.data.fullDate
import net.reddec.mymemos.data.relativeTime

/**
 * The memo itself: date, content, tags, then the conversation. Reading is the route; editing is a
 * sheet opened from here, so the text never moves while it is being read.
 */
@Composable
fun MemoScreen(
    detail: DetailState,
    onBack: () -> Unit,
    onEdit: () -> Unit,
    onTogglePin: () -> Unit,
    onShareText: () -> Unit,
    onShareLink: () -> Unit,
    onColor: (String?) -> Unit,
    onCopy: () -> Unit,
    onDelete: () -> Unit,
    onOpenTag: (String) -> Unit,
    onTask: (Int) -> Unit,
    onViewFile: (Attachment) -> Unit,
    onComment: () -> Unit,
    onEditComment: (Long) -> Unit,
    onReaction: (String) -> Unit,
    collapseCompleted: Boolean,
    onExternalLink: (String) -> Unit,
    onOpenLocation: (GeoPoint) -> Unit,
) {
    val memo = detail.memo
    var menuOpen by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 6.dp, end = 6.dp, top = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconAction(painterResource(R.drawable.ic_mdi_light_arrow_left), "Back", onClick = onBack)
            Spacer(Modifier.weight(1f))
            IconAction(
                painterResource(if (memo.pinned) R.drawable.ic_mdi_light_pin_off else R.drawable.ic_mdi_light_pin),
                if (memo.pinned) "Unpin" else "Pin",
                onClick = onTogglePin,
            )
            IconAction(painterResource(R.drawable.ic_mdi_light_pencil), "Edit", onClick = onEdit)
            Box {
                IconAction(
                    painterResource(R.drawable.ic_mdi_light_dots_horizontal),
                    "More",
                    onClick = { menuOpen = true },
                )
                DropdownMenu(
                    expanded = menuOpen,
                    onDismissRequest = { menuOpen = false },
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    shape = RoundedCornerShape(12.dp),
                ) {
                    MenuItem("Copy text") { menuOpen = false; onCopy() }
                    MenuItem("Share link") { menuOpen = false; onShareLink() }
                    MenuItem("Share text") { menuOpen = false; onShareText() }
                    ColorPicker(current = memo.color) { color ->
                        menuOpen = false
                        onColor(color)
                    }
                    Hairline()
                    MenuItem("Delete", destructive = true) { menuOpen = false; onDelete() }
                }
            }
        }

        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .imePadding()
                .padding(horizontal = 22.dp)
        ) {
            Spacer(Modifier.height(6.dp))
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                memo.color?.let { name ->
                    // The tint is a feed thing; the reader only says which colour this memo carries.
                    Box(Modifier.size(8.dp).background(memoDot(name) ?: MaterialTheme.colorScheme.surfaceVariant, CircleShape))
                    Spacer(Modifier.width(7.dp))
                }
                Meta(
                    metaLine(
                        fullDate(memo.createdAt),
                        visibilityLabel(memo.visibility),
                        if (memo.pinned) "pinned" else null,
                    )
                )
            }
            if (memo.isPending) {
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    QueuedDot()
                    Spacer(Modifier.width(6.dp))
                    Meta("Not on the server yet")
                }
            }
            memo.location?.let { spot ->
                Spacer(Modifier.height(8.dp))
                Row(
                    Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { onOpenLocation(spot) },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        painterResource(R.drawable.ic_mdi_light_pin),
                        null,
                        Modifier.size(12.dp),
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    Spacer(Modifier.width(6.dp))
                    Meta(spot.place, color = MaterialTheme.colorScheme.primary)
                }
            }
            memo.error?.let { error ->
                Spacer(Modifier.height(10.dp))
                Box(
                    Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.primaryContainer)
                        .padding(10.dp)
                ) {
                    Meta("Server refused this memo: $error", color = MaterialTheme.colorScheme.onPrimaryContainer)
                }
            }

            Spacer(Modifier.height(14.dp))
            // Tags are part of the text here, so they are tappable in place — no second copy below.
            MarkdownView(
                markdown = memo.content,
                onTask = onTask,
                onTag = onOpenTag,
                collapseCompleted = collapseCompleted,
                image = { destination ->
                    ImageSlot(
                        destination = destination,
                        memo = memo,
                        onExternalLink = onExternalLink,
                        onOpen = onViewFile,
                    )
                },
                file = { destination, label ->
                    FileSlot(destination, label, memo, onViewFile)
                },
            )
            Spacer(Modifier.height(6.dp))
            ReactionBar(detail.reactions, onReaction, Modifier.padding(top = 6.dp))

            Spacer(Modifier.height(20.dp))
            Hairline()
            Comments(detail, onComment, onEditComment, onExternalLink, onViewFile, onOpenLocation)
            Spacer(Modifier.height(40.dp))
        }
    }

}

@Composable
private fun MenuItem(label: String, destructive: Boolean = false, onClick: () -> Unit) {
    DropdownMenuItem(
        text = {
            Text(
                label,
                style = MaterialTheme.typography.bodyLarge,
                color = if (destructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onBackground,
            )
        },
        onClick = onClick,
    )
}

@Composable
private fun Comments(
    detail: DetailState,
    onComment: () -> Unit,
    onEditComment: (Long) -> Unit,
    onExternalLink: (String) -> Unit,
    onViewFile: (Attachment) -> Unit,
    onOpenLocation: (GeoPoint) -> Unit,
) {
    val memo = detail.memo

    Spacer(Modifier.height(18.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        Kicker(if (detail.comments.isEmpty()) "Comments" else "Comments · ${detail.comments.size}")
        Spacer(Modifier.weight(1f))
        if (detail.commentsLoading) Meta("loading")
    }

    if (detail.comments.isEmpty() && memo.name != null) {
        Spacer(Modifier.height(12.dp))
        Meta("No comments yet.")
    }

    for (comment in detail.comments) {
        Spacer(Modifier.height(16.dp))
        Column(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Meta(metaLine(relativeTime(comment.createdAt), if (comment.isPending) "queued" else null))
                Spacer(Modifier.weight(1f))
                // A comment is a memo with a parent, so the same composer edits it.
                IconAction(
                    painterResource(R.drawable.ic_mdi_light_pencil),
                    "Edit comment",
                    size = 14.dp,
                    onClick = { onEditComment(comment.rowId) },
                )
            }
            // A comment carries a place like any memo; it is shown the same way, one step quieter.
            comment.location?.let { spot ->
                Spacer(Modifier.height(4.dp))
                Row(
                    Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { onOpenLocation(spot) },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        painterResource(R.drawable.ic_mdi_light_pin),
                        null,
                        Modifier.size(11.dp),
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    Spacer(Modifier.width(5.dp))
                    Meta(spot.place, color = MaterialTheme.colorScheme.primary)
                }
            }
            Spacer(Modifier.height(6.dp))
            MarkdownView(
                markdown = comment.content,
                image = { destination -> CommentImage(destination, comment, onExternalLink) },
                file = { destination, label -> FileSlot(destination, label, comment, onViewFile) },
            )
        }
        Spacer(Modifier.height(10.dp))
        Hairline()
    }

    Spacer(Modifier.height(16.dp))
    if (memo.name == null) {
        Meta("Comments can be added once this memo has synced.")
    } else {
        // The same composer as a memo: text, files, tags.
        Box(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerLow)
                .clickable(onClick = onComment)
                .padding(horizontal = 14.dp, vertical = 14.dp)
        ) {
            Meta("Write a comment…")
        }
    }
}

@Composable
private fun ImageSlot(
    destination: String,
    memo: Memo,
    onExternalLink: (String) -> Unit,
    onOpen: (Attachment) -> Unit,
) {
    val attachment = attachmentFor(destination, memo)
    if (attachment == null) {
        ExternalImage(destination, onExternalLink)
        return
    }
    val file = attachmentFile(attachment.localPath)
    AttachmentImage(
        file = file,
        description = attachment.filename,
        modifier = Modifier.fillMaxWidth(),
        maxPx = 1200,
        contentScale = ContentScale.FillWidth,
        // The system viewer zooms, rotates, saves and shares; a private dialog would not.
        onClick = { onOpen(attachment) },
    )
    if (file == null) {
        Spacer(Modifier.height(4.dp))
        Meta("Picture not cached yet")
    }
}

@Composable
private fun CommentImage(destination: String, comment: Memo, onExternalLink: (String) -> Unit) {
    val attachment = attachmentFor(destination, comment)
    if (attachment == null) {
        ExternalImage(destination, onExternalLink)
        return
    }
    AttachmentImage(
        file = attachmentFile(attachment.localPath),
        description = attachment.filename,
        modifier = Modifier.fillMaxWidth(),
        maxPx = 1000,
        contentScale = ContentScale.FillWidth,
    )
}

@Composable
private fun ExternalImage(destination: String, onOpen: (String) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(12.dp))
            .clickable { onOpen(destination) }
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painterResource(R.drawable.ic_ms_open_in_new),
            null,
            Modifier.size(13.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.width(8.dp))
        Meta("External image · ${destination.substringAfter("//").substringBefore('/')}", maxLines = 1)
    }
}

@Composable
private fun FileSlot(
    destination: String,
    label: String,
    memo: Memo,
    onOpen: (Attachment) -> Unit,
) {
    val attachment = attachmentFor(destination, memo)
    if (attachment == null) {
        Meta("Attachment unavailable")
        return
    }
    val size = attachment.size.takeIf { it > 0 }?.let { "${it / 1024} KB" }.orEmpty()
    Box(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(12.dp))
            .clickable { onOpen(attachment) }
            .padding(10.dp)
    ) {
        FileRow(label.ifBlank { attachment.filename }, metaLine(attachment.mime, size.ifBlank { null }))
    }
}

private fun attachmentFor(destination: String, memo: Memo): Attachment? {
    if (destination.startsWith(LOCAL_ATTACHMENT)) {
        val uid = destination.removePrefix(LOCAL_ATTACHMENT)
        return memo.attachments.firstOrNull { it.uid == uid }
    }
    if (!destination.startsWith("/file/")) return null
    val path = destination.substringBefore('?').trimStart('/')
    val name = path.substringAfter('/').substringBeforeLast('/')
    return memo.attachments.firstOrNull { it.name == name }
}

private fun visibilityLabel(visibility: String): String = when (visibility) {
    "PUBLIC" -> "public"
    "PROTECTED" -> "members"
    "SPACE" -> "space"
    else -> "private"
}


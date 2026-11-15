package net.reddec.mymemos.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import net.reddec.mymemos.R
import net.reddec.mymemos.data.TagCount
import net.reddec.mymemos.data.relativeTime

/**
 * The panel behind the feed: who you are, how sync is doing, settings, and every tag on the device
 * with its count — selection is the filter. Nothing here navigates deeper; it slides in, it slides
 * out, and the feed keeps the whole screen for notes.
 */
@Composable
fun SidePanel(
    tags: List<TagCount>,
    selected: Set<String>,
    matching: Int,
    syncing: Boolean,
    online: Boolean,
    pending: Int,
    lastSync: Long,
    openTasks: Boolean,
    onToggle: (String) -> Unit,
    onClear: () -> Unit,
    onOpenTasks: (Boolean) -> Unit,
    onSync: () -> Unit,
    onSettings: () -> Unit,
    onClose: () -> Unit,
) {
    var query by remember { mutableStateOf("") }
    val filtered = remember(tags, query) {
        val term = query.trim()
        if (term.isEmpty()) tags.sortedBy { it.name.lowercase() }
        else tags.filter { it.name.contains(term, ignoreCase = true) }.sortedBy { it.name.lowercase() }
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 20.dp, end = 6.dp, top = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "MyMemos",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onBackground,
            )
            Spacer(Modifier.weight(1f))
            IconAction(painterResource(R.drawable.ic_mdi_light_cog), "Settings", onClick = onSettings)
            IconAction(painterResource(R.drawable.ic_ms_close), "Close", size = 16.dp, onClick = onClose)
        }

        SyncLine(syncing = syncing, online = online, pending = pending, lastSync = lastSync, onSync = onSync)

        // One reusable filter so far; the tags below stay the main way to narrow the feed.
        Spacer(Modifier.height(12.dp))
        Row(Modifier.padding(horizontal = 18.dp)) {
            TagChip("Open tasks", selected = openTasks) { onOpenTasks(!openTasks) }
        }

        Spacer(Modifier.height(14.dp))
        Box(Modifier.padding(horizontal = 18.dp)) {
            SearchField(query = query, placeholder = "Find a tag", onQuery = { query = it })
        }
        Spacer(Modifier.height(14.dp))

        if (filtered.isEmpty()) {
            EmptyState(
                title = if (tags.isEmpty()) "No tags yet." else "No such tag.",
                body = if (tags.isEmpty()) "Write #tag inside a memo and it shows up here." else "Try another word.",
            )
            Spacer(Modifier.weight(1f))
        } else {
            LazyColumn(Modifier.weight(1f)) {
                items(filtered, key = { it.name }) { tag ->
                    TagRow(tag, selected = tag.name in selected) { onToggle(tag.name) }
                }
            }
        }

        Row(
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(start = 20.dp, end = 12.dp, top = 12.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                when {
                    selected.isEmpty() && !openTasks -> "Tap a tag to filter"
                    selected.isEmpty() -> "$matching memos with open tasks"
                    matching == 1 -> "1 tag · 1 memo"
                    else -> "${selected.size} ${if (selected.size == 1) "tag" else "tags"} · $matching memos"
                },
                style = Editorial.meta,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.weight(1f))
            if (selected.isNotEmpty() || openTasks) {
                TextAction("Clear", color = MaterialTheme.colorScheme.onSurfaceVariant, onClick = onClear)
            }
        }
    }
}

/** One line of truth about sync, tappable: a refresh you can find without knowing it exists. */
@Composable
private fun SyncLine(
    syncing: Boolean,
    online: Boolean,
    pending: Int,
    lastSync: Long,
    onSync: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val text = when {
        syncing -> "syncing"
        !online && pending > 0 -> "offline · $pending queued"
        !online -> "offline"
        pending > 0 -> "$pending queued"
        lastSync > 0L -> when (val age = relativeTime(lastSync)) {
            "now" -> "synced"
            else -> "synced $age"
        }

        else -> "not synced"
    }

    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onSync)
            .semantics { role = Role.Button }
            .padding(horizontal = 20.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (!online) {
            Icon(
                painterResource(R.drawable.ic_ph_cloud_slash_light),
                "Offline",
                Modifier.size(13.dp),
                tint = scheme.onSurfaceVariant,
            )
            Spacer(Modifier.width(6.dp))
        }
        Text(text, style = Editorial.meta, color = scheme.onSurfaceVariant)
        Spacer(Modifier.width(10.dp))
        Icon(
            painterResource(R.drawable.ic_mdi_light_refresh),
            "Sync now",
            Modifier.size(14.dp),
            tint = scheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun TagRow(tag: TagCount, selected: Boolean, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 2.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) scheme.primaryContainer else scheme.background)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            "#${tag.name}",
            style = MaterialTheme.typography.bodyLarge,
            color = if (selected) scheme.onPrimaryContainer else scheme.onBackground,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Text(
            tag.count.toString(),
            style = Editorial.meta,
            color = if (selected) scheme.onPrimaryContainer else scheme.onSurfaceVariant,
        )
        Spacer(Modifier.width(10.dp))
        Box(Modifier.size(16.dp), contentAlignment = Alignment.Center) {
            if (selected) {
                Icon(
                    painterResource(R.drawable.ic_mdi_light_check),
                    "Selected",
                    Modifier.size(14.dp),
                    tint = scheme.onPrimaryContainer,
                )
            }
        }
    }
}

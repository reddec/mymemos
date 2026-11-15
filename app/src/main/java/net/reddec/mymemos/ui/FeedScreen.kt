package net.reddec.mymemos.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import net.reddec.mymemos.R
import net.reddec.mymemos.UiState
import net.reddec.mymemos.data.FeedMemo
import net.reddec.mymemos.data.clockTime
import net.reddec.mymemos.data.dayHeader
import net.reddec.mymemos.data.relativeTime
import net.reddec.mymemos.data.startOfDayMillis

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FeedScreen(
    state: UiState,
    onQuery: (String) -> Unit,
    onToggleTag: (String) -> Unit,
    onOpenMenu: () -> Unit,
    onSync: () -> Unit,
    onCompose: () -> Unit,
    onOpen: (Long) -> Unit,
    onClearFilters: () -> Unit,
    onDateFilter: (net.reddec.mymemos.data.DateFilter?) -> Unit,
    onOpenTasks: (Boolean) -> Unit,
    onShareText: (Long) -> Unit,
    onShareLink: (Long) -> Unit,
    onColorMemo: (Long, String?) -> Unit,
    onPinMemo: (Long, Boolean) -> Unit,
    onDeleteMemo: (Long) -> Unit,
) {
    var showDates by remember { mutableStateOf(false) }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            FeedHeader(state, onQuery, onOpenMenu, onOpenDate = { showDates = true })
            if (state.selectedTags.isNotEmpty() || state.dateFilter != null || state.openTasks) {
                ActiveFilters(state, onToggleTag, onOpenTasks, onClearFilters)
            }

            state.memos.firstOrNull { it.error != null }?.let { failed ->
                FailedNotice(failed.error.orEmpty(), onOpen = { onOpen(failed.rowId) })
            }

            val listState = rememberLazyListState()

            // A sync can insert memos above the viewport; LazyColumn would keep the old anchor and
            // hide them. Re-anchor to the top only when the reader is already near it.
            LaunchedEffect(state.lastSync) {
                if (state.lastSync > 0L && listState.firstVisibleItemIndex <= 2) listState.scrollToItem(0)
            }

            PullToRefreshBox(
                isRefreshing = state.syncing,
                onRefresh = onSync,
                modifier = Modifier.weight(1f),
            ) {
                MemoList(
                    state = state,
                    listState = listState,
                    onOpen = onOpen,
                    onClearFilters = onClearFilters,
                    onToggleTag = onToggleTag,
                    onShareText = onShareText,
                    onShareLink = onShareLink,
                    onColor = onColorMemo,
                    onPin = onPinMemo,
                    onDelete = onDeleteMemo,
                )
            }
        }

        // One tap writes, from anywhere in the feed: the only permanent button on the screen.
        FloatingActionButton(
            onClick = onCompose,
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
            shape = CircleShape,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 20.dp, bottom = 20.dp),
        ) {
            Icon(painterResource(R.drawable.ic_mdi_light_plus), "New memo", Modifier.size(24.dp))
        }
    }

    if (showDates) {
        DateSheet(
            current = state.dateFilter,
            onDismiss = { showDates = false },
            onSelect = {
                showDates = false
                onDateFilter(it)
            },
        )
    }
}

/** One row of chrome: the menu, the search, the date filter. The notes get the rest. */
@Composable
private fun FeedHeader(
    state: UiState,
    onQuery: (String) -> Unit,
    onOpenMenu: () -> Unit,
    onOpenDate: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = 4.dp, end = 6.dp, top = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconAction(painterResource(R.drawable.ic_mdi_light_menu), "Tags and filters", onClick = onOpenMenu)
        SearchField(
            query = state.query,
            placeholder = "Search memos",
            onQuery = onQuery,
            modifier = Modifier.weight(1f),
        )
        IconAction(painterResource(R.drawable.ic_mdi_light_calendar), "Date filter", onClick = onOpenDate)
    }
}

/** Filters that are on: they cost a row only while they exist, and tapping one switches it off. */
@Composable
private fun ActiveFilters(
    state: UiState,
    onToggleTag: (String) -> Unit,
    onOpenTasks: (Boolean) -> Unit,
    onClearFilters: () -> Unit,
) {
    LazyRow(
        modifier = Modifier.padding(top = 10.dp),
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        items(state.selectedTags.sorted(), key = { "tag-$it" }) { tag ->
            TagChip("#$tag", selected = true) { onToggleTag(tag) }
        }
        state.dateFilter?.let { filter ->
            item(key = "date") { TagChip(filter.label, selected = true) { onClearFilters() } }
        }
        if (state.openTasks) {
            item(key = "tasks") { TagChip("Open tasks", selected = true) { onOpenTasks(false) } }
        }
        item(key = "clear") {
            TextAction("Clear", color = MaterialTheme.colorScheme.onSurfaceVariant, onClick = onClearFilters)
        }
    }
}

/** The one row the reader must not miss: a memo the server refused. */
@Composable
private fun FailedNotice(message: String, onOpen: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 18.dp, vertical = 4.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onOpen)
            .background(MaterialTheme.colorScheme.primaryContainer)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Meta("Not synced", color = MaterialTheme.colorScheme.onPrimaryContainer)
        Spacer(Modifier.width(10.dp))
        Text(
            message,
            style = Editorial.meta,
            color = MaterialTheme.colorScheme.onPrimaryContainer,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Icon(
            painterResource(R.drawable.ic_mdi_light_arrow_left),
            null,
            Modifier.size(13.dp),
            tint = MaterialTheme.colorScheme.onPrimaryContainer,
        )
    }
}

@Composable
private fun MemoList(
    state: UiState,
    listState: LazyListState,
    onOpen: (Long) -> Unit,
    onClearFilters: () -> Unit,
    onToggleTag: (String) -> Unit,
    onShareText: (Long) -> Unit,
    onShareLink: (Long) -> Unit,
    onColor: (Long, String?) -> Unit,
    onPin: (Long, Boolean) -> Unit,
    onDelete: (Long) -> Unit,
) {
    val filtered = state.query.isNotEmpty() || state.selectedTags.isNotEmpty() || state.openTasks

    if (state.memos.isEmpty()) {
        LazyColumn(Modifier.fillMaxSize()) {
            item {
                when {
                    state.total == 0 && state.syncing -> CenteredNote(
                        if (state.online) "Reading your memos…" else "Nothing on this device yet",
                        Modifier.fillMaxWidth().padding(vertical = 60.dp),
                    )

                    state.total == 0 -> EmptyState(
                        title = "A blank page.",
                        body = "Tap + to write something. It is saved on this device first and syncs when there is a network.",
                    )

                    else -> EmptyState(
                        title = if (state.openTasks) "Nothing to do." else "Nothing matches.",
                        body = if (state.openTasks) {
                            "No memo here still has an unchecked box."
                        } else {
                            "Try another word, or loosen the tag filter."
                        },
                        actionLabel = if (filtered) "Clear filters" else null,
                        onAction = onClearFilters,
                    )
                }
            }
        }
        return
    }

    // Pinned memos get their own section: mixing them into the days would put yesterday above
    // today, and the day headers would stop making sense.
    val pinned = remember(state.memos) { state.memos.filter { it.pinned } }
    // A day header is a compiled formatter per call, and a day holds many memos: label each day
    // once instead of once per row, or typing in search re-formats the whole library.
    val grouped = remember(state.memos) {
        val labels = HashMap<Long, String>()
        val byDay = LinkedHashMap<String, MutableList<FeedMemo>>()
        for (memo in state.memos) {
            if (memo.pinned) continue
            val label = labels.getOrPut(startOfDayMillis(memo.createdAt)) { dayHeader(memo.createdAt) }
            byDay.getOrPut(label) { ArrayList() } += memo
        }
        byDay
    }

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        // Room for the floating button, so the last memo can still be read.
        contentPadding = PaddingValues(top = 2.dp, bottom = 96.dp),
    ) {
        if (pinned.isNotEmpty()) {
            stickyHeader(key = "header-pinned") {
                DayStrip("Pinned", pinned.size)
            }
            items(pinned, key = { it.key }) { memo ->
                MemoCard(
                    memo = memo,
                    hideCompleted = state.completedTasksBelow,
                    onOpen = onOpen,
                    onTag = onToggleTag,
                    onShareText = { onShareText(memo.rowId) },
                    onShareLink = { onShareLink(memo.rowId) },
                    onColor = { color -> onColor(memo.rowId, color) },
                    onPin = { onPin(memo.rowId, !memo.pinned) },
                    onDelete = { onDelete(memo.rowId) },
                )
            }
        }

        grouped.forEach { (day, memos) ->
            stickyHeader(key = "header-$day") {
                DayStrip(day, memos.size)
            }
            items(memos, key = { it.key }) { memo ->
                MemoCard(
                    memo = memo,
                    hideCompleted = state.completedTasksBelow,
                    onOpen = onOpen,
                    onTag = onToggleTag,
                    onShareText = { onShareText(memo.rowId) },
                    onShareLink = { onShareLink(memo.rowId) },
                    onColor = { color -> onColor(memo.rowId, color) },
                    onPin = { onPin(memo.rowId, !memo.pinned) },
                    onDelete = { onDelete(memo.rowId) },
                )
            }
        }
    }
}

@Composable
private fun DayStrip(label: String, count: Int) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.background)
            .padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        DayHeading(label)
        Spacer(Modifier.weight(1f))
        Text(count.toString(), style = Editorial.meta, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/**
 * One memo as a card: when it happened, what it says, what it is filed under, and the four things
 * worth doing to it — always visible, never behind a swipe.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MemoCard(
    memo: FeedMemo,
    hideCompleted: Boolean,
    onOpen: (Long) -> Unit,
    onTag: (String) -> Unit,
    onShareText: () -> Unit,
    onShareLink: () -> Unit,
    onColor: (String?) -> Unit,
    onPin: () -> Unit,
    onDelete: () -> Unit,
) {
    var menu by remember(memo.key) { mutableStateOf(false) }
    var shareMenu by remember(memo.key) { mutableStateOf(false) }
    val scheme = MaterialTheme.colorScheme
    val tint = memoTint(memo.color)
    val preview = markdownPreview(memo.content, hideCompleted)
    val body = if (preview.text.isNotBlank()) preview
    else AnnotatedString(memo.preview.ifBlank { if (memo.leadImageFile != null) "Image" else "Empty memo" })

    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 4.dp)
            .clip(MaterialTheme.shapes.large)
            .background(tint ?: scheme.surfaceContainerLow)
            .clickable { onOpen(memo.rowId) }
            .padding(start = 16.dp, end = 8.dp, top = 14.dp, bottom = 2.dp)
    ) {
        Meta(
            metaLine(
                clockTime(memo.createdAt),
                visibilityLabel(memo.visibility),
                if (memo.dirty) "queued" else null,
            ),
        )
        Spacer(Modifier.height(8.dp))

        Row(verticalAlignment = Alignment.Top) {
            if (memo.leadImageFile != null) {
                LeadThumbnail(memo.leadImageFile, onClick = { onOpen(memo.rowId) })
                Spacer(Modifier.width(14.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(
                    body,
                    style = MaterialTheme.typography.bodyLarge,
                    color = scheme.onBackground,
                    maxLines = if (memo.leadImageFile != null) 5 else 8,
                    overflow = TextOverflow.Ellipsis,
                )
                if (memo.tags.isNotEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        for (tag in memo.tags) InlineTagChip(tag) { onTag(tag) }
                    }
                }
                // Read-only here: a tap inside the card opens the memo, where reacting lives.
                if (memo.reactions.isNotEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    ReactionChips(memo.reactions)
                }
            }
        }

        Spacer(Modifier.height(4.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (memo.commentCount > 0) {
                CardAction(
                    painter = R.drawable.ic_mdi_light_comment_text,
                    label = if (memo.commentCount == 1) "1 comment" else "${memo.commentCount} comments",
                    onClick = { onOpen(memo.rowId) },
                    count = memo.commentCount,
                )
            }
            Spacer(Modifier.weight(1f))
            CardAction(
                painter = if (memo.pinned) R.drawable.ic_mdi_light_pin_off else R.drawable.ic_mdi_light_pin,
                label = if (memo.pinned) "Unpin" else "Pin",
                onClick = onPin,
                tint = if (memo.pinned) scheme.primary else scheme.onSurfaceVariant,
            )
            Box {
                CardAction(
                    R.drawable.ic_mdi_light_share_variant,
                    "Share",
                    onClick = { shareMenu = true },
                )
                DropdownMenu(
                    expanded = shareMenu,
                    onDismissRequest = { shareMenu = false },
                    containerColor = scheme.surfaceContainerHigh,
                    shape = RoundedCornerShape(12.dp),
                ) {
                    DropdownMenuItem(
                        text = { Text("Share link", style = MaterialTheme.typography.bodyLarge) },
                        onClick = { shareMenu = false; onShareLink() },
                    )
                    DropdownMenuItem(
                        text = { Text("Share text", style = MaterialTheme.typography.bodyLarge) },
                        onClick = { shareMenu = false; onShareText() },
                    )
                }
            }
            Box {
                CardAction(R.drawable.ic_mdi_light_dots_horizontal, "More", onClick = { menu = true })
                DropdownMenu(
                    expanded = menu,
                    onDismissRequest = { menu = false },
                    containerColor = scheme.surfaceContainerHigh,
                    shape = RoundedCornerShape(12.dp),
                ) {
                    ColorPicker(current = memo.color) { color ->
                        menu = false
                        onColor(color)
                    }
                    Hairline()
                    DropdownMenuItem(
                        text = {
                            Text(
                                "Delete",
                                style = MaterialTheme.typography.bodyLarge,
                                color = scheme.error,
                            )
                        },
                        onClick = {
                            menu = false
                            onDelete()
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun CardAction(
    painter: Int,
    label: String,
    onClick: () -> Unit,
    count: Int = 0,
    tint: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.onSurfaceVariant,
) {
    Row(
        Modifier
            .clip(RoundedCornerShape(50))
            .clickable(onClick = onClick)
            .semantics { role = Role.Button }
            .padding(horizontal = 9.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(painter), label, Modifier.size(17.dp), tint = tint)
        if (count > 0) {
            Spacer(Modifier.width(5.dp))
            Text(count.toString(), style = Editorial.meta, color = tint)
        }
    }
}

private fun visibilityLabel(visibility: String): String = when (visibility) {
    "PUBLIC" -> "public"
    "PROTECTED" -> "members"
    "SPACE" -> "space"
    else -> "private"
}

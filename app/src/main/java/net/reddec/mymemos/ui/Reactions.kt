package net.reddec.mymemos.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import net.reddec.mymemos.R
import net.reddec.mymemos.data.ReactionCount

/**
 * What the picker offers: the emoji set Memos uses when an instance has not configured its own.
 * A reaction is any string on the wire, so an emoji the web UI knows still renders here.
 */
private val reactionPalette = listOf("👍", "👎", "❤️", "🎉", "😄", "😕", "😢", "😡")

/** The chips of one memo. [onToggle] is null where they are only a summary (the feed card). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ReactionChips(
    counts: List<ReactionCount>,
    modifier: Modifier = Modifier,
    onToggle: ((String) -> Unit)? = null,
) {
    if (counts.isEmpty()) return
    FlowRow(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        for (reaction in counts) {
            ReactionChip(reaction, onToggle)
        }
    }
}

@Composable
private fun ReactionChip(reaction: ReactionCount, onToggle: ((String) -> Unit)?) {
    val scheme = MaterialTheme.colorScheme
    ReactionPill(
        onClick = onToggle?.let { toggle -> { toggle(reaction.type) } },
        background = if (reaction.mine) scheme.primaryContainer else scheme.surfaceVariant,
        description = reaction.type +
            (if (reaction.count > 1) " ${reaction.count}" else "") +
            if (reaction.mine) ", yours" else "",
    ) {
        Text(reaction.type, fontSize = 13.sp, color = scheme.onSurface)
        if (reaction.count > 1) {
            Spacer(Modifier.width(4.dp))
            Text(
                reaction.count.toString(),
                style = Editorial.meta,
                color = if (reaction.mine) scheme.onPrimaryContainer else scheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * The one shape every reaction chip and the add button use. A fixed height is what keeps them on
 * one line: a text chip's height would otherwise follow the line height of its emoji, and an
 * icon-only pill would sit a few dp higher and shorter beside it.
 */
@Composable
private fun ReactionPill(
    onClick: (() -> Unit)?,
    background: Color,
    description: String,
    content: @Composable RowScope.() -> Unit,
) {
    Row(
        Modifier
            .height(26.dp)
            .clip(RoundedCornerShape(50))
            .background(background)
            .then(if (onClick == null) Modifier else Modifier.clickable(onClick = onClick))
            .semantics {
                contentDescription = description
                if (onClick != null) role = Role.Button
            }
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

/**
 * The reader's reaction row: what the memo has, then the button that adds one. A tap on a chip
 * toggles it, so taking a reaction back needs no second control. The button is a chip too — same
 * pill, same padding — otherwise it floats beside the row instead of belonging to it.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ReactionBar(counts: List<ReactionCount>, onToggle: (String) -> Unit, modifier: Modifier = Modifier) {
    var picker by remember { mutableStateOf(false) }
    FlowRow(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        for (reaction in counts) ReactionChip(reaction, onToggle)
        Box {
            ReactionPill(
                onClick = { picker = true },
                background = MaterialTheme.colorScheme.surfaceVariant,
                description = "Add reaction",
            ) {
                Icon(
                    painterResource(R.drawable.ic_ms_add_reaction),
                    null,
                    Modifier.size(16.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            DropdownMenu(
                expanded = picker,
                onDismissRequest = { picker = false },
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                shape = RoundedCornerShape(12.dp),
            ) {
                FlowRow(
                    Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                    maxItemsInEachRow = 4,
                ) {
                    for (emoji in reactionPalette) {
                        Box(
                            Modifier
                                .size(44.dp)
                                .clip(CircleShape)
                                .clickable {
                                    picker = false
                                    onToggle(emoji)
                                }
                                .semantics {
                                    contentDescription = "React with $emoji"
                                    role = Role.Button
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(emoji, fontSize = 22.sp)
                        }
                    }
                }
            }
        }
    }
}

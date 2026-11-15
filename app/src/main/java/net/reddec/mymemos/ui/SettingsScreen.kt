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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import net.reddec.mymemos.BuildConfig
import net.reddec.mymemos.R
import net.reddec.mymemos.UiState
import net.reddec.mymemos.data.DEFAULT_DATE_FORMAT
import net.reddec.mymemos.data.fullDate
import net.reddec.mymemos.data.relativeTime

@Composable
fun SettingsScreen(
    state: UiState,
    onBack: () -> Unit,
    onSyncNow: () -> Unit,
    onBackgroundSync: (Boolean) -> Unit,
    onOfflineFiles: (Boolean) -> Unit,
    onDefaultVisibility: (String) -> Unit,
    onDeleteMode: (String) -> Unit,
    onAutoLocation: (Boolean) -> Unit,
    onCompletedTasksBelow: (Boolean) -> Unit,
    onDateFormat: (String) -> Unit,
    onClearCache: () -> Unit,
    onSignOut: () -> Unit,
) {
    var confirmSignOut by remember { mutableStateOf(false) }
    var editDate by remember { mutableStateOf(false) }
    val scheme = MaterialTheme.colorScheme

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 6.dp, end = 10.dp, top = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconAction(painterResource(R.drawable.ic_mdi_light_arrow_left), "Back", onClick = onBack)
            Spacer(Modifier.width(4.dp))
            Kicker("Settings")
        }

        Column(Modifier.padding(horizontal = 22.dp)) {
            Spacer(Modifier.height(18.dp))

            SettingRow("Server", state.server.ifBlank { "not configured" })
            SettingRow("Signed in as", state.username.ifBlank { "—" })
            SettingRow(
                "Last sync",
                when {
                    state.lastSync <= 0L -> "never"
                    relativeTime(state.lastSync) == "now" -> fullDate(state.lastSync)
                    else -> "${relativeTime(state.lastSync)} ago · ${fullDate(state.lastSync)}"
                },
            )
            SettingRow("Memos here", state.total.toString())
            SettingRow("Waiting to sync", if (state.pending > 0) "${state.pending}" else "nothing")

            ToggleRow(
                label = "Background sync",
                hint = "Every 6 hours, when a network is available",
                checked = state.backgroundSync,
                onChange = onBackgroundSync,
            )
            ToggleRow(
                label = "Attach my location",
                hint = if (state.autoLocation) {
                    "New memos get the current position while you write; the pin on the map overrides it"
                } else {
                    "Off: add a place by hand, from the current position or the map"
                },
                checked = state.autoLocation,
                onChange = onAutoLocation,
            )
            ToggleRow(
                label = "Everything offline",
                hint = when {
                    state.offlineFiles -> "Every attachment and comment thread, mirrored in the background"
                    else -> "Thumbnails only; a file is kept once you open it"
                },
                checked = state.offlineFiles,
                onChange = onOfflineFiles,
            )
            ToggleRow(
                label = "Completed tasks at the bottom",
                hint = if (state.completedTasksBelow) {
                    "Checked items leave the memo and wait under a \"completed\" row in the reader"
                } else {
                    "Checked items stay in place, in the order they were written"
                },
                checked = state.completedTasksBelow,
                onChange = onCompletedTasksBelow,
            )

            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Kicker("Date format")
                    Spacer(Modifier.height(4.dp))
                    // The pattern on its own line: it is long enough to collide with the action.
                    Meta(state.dateFormat, color = scheme.onBackground)
                }
                Spacer(Modifier.width(12.dp))
                TextAction("Change", color = scheme.onSurfaceVariant, onClick = { editDate = true })
            }
            Hairline()

            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Kicker("Offline mirror")
                    Spacer(Modifier.height(4.dp))
                    Meta(
                        buildString {
                            append("${state.filesOffline} of ${state.filesTotal} files")
                            if (state.threadsTotal > 0) {
                                append(" · ${state.threadsOffline} of ${state.threadsTotal} threads")
                            }
                            append(" · ${sizeLabel(state.cacheBytes)}")
                        }
                    )
                }
                TextAction("Clear", color = scheme.onSurfaceVariant, onClick = onClearCache)
            }
            Hairline()

            Spacer(Modifier.height(18.dp))
            Kicker("Visibility for new memos")
            Spacer(Modifier.height(10.dp))
            Row {
                for ((value, label) in listOf("PRIVATE" to "Private", "PROTECTED" to "Members", "PUBLIC" to "Public")) {
                    VisibilityOption(
                        label = label,
                        selected = state.defaultVisibility == value,
                        onClick = { onDefaultVisibility(value) },
                    )
                    Spacer(Modifier.width(8.dp))
                }
            }
            Spacer(Modifier.height(22.dp))
            Kicker("When you delete a memo")
            Spacer(Modifier.height(10.dp))
            Row {
                VisibilityOption(
                    label = "Archive",
                    selected = state.deleteMode != "permanent",
                    onClick = { onDeleteMode("archive") },
                )
                Spacer(Modifier.width(8.dp))
                VisibilityOption(
                    label = "Delete forever",
                    selected = state.deleteMode == "permanent",
                    onClick = { onDeleteMode("permanent") },
                )
            }
            Spacer(Modifier.height(6.dp))
            Meta(
                if (state.deleteMode == "permanent") {
                    "Gone from the server too. No undo after the sync — the app only offers Undo before it."
                } else {
                    "Kept on the server as archived, so it can be restored from the Memos web UI."
                }
            )

            Spacer(Modifier.height(24.dp))

            PrimaryButton("Sync now", onClick = onSyncNow)

            Spacer(Modifier.height(20.dp))
            TextAction("Sign out", color = scheme.onSurfaceVariant) { confirmSignOut = true }

            Spacer(Modifier.height(30.dp))
            Hairline()
            Spacer(Modifier.height(16.dp))
            Meta("MyMemos ${BuildConfig.VERSION_NAME} · companion for Memos")
            Spacer(Modifier.height(6.dp))
            Meta("No Google services. No analytics. Your memos stay on your server.")
            Spacer(Modifier.height(30.dp))
        }
    }

    if (editDate) {
        var pattern by remember(state.dateFormat) { mutableStateOf(state.dateFormat) }
        AlertDialog(
            onDismissRequest = { editDate = false },
            containerColor = scheme.background,
            titleContentColor = scheme.onBackground,
            textContentColor = scheme.onSurfaceVariant,
            title = { Text("Date format", style = MaterialTheme.typography.headlineSmall) },
            text = {
                Column {
                    EditorialField(
                        value = pattern,
                        onValueChange = { pattern = it },
                        label = "Pattern",
                        placeholder = DEFAULT_DATE_FORMAT,
                    )
                    Meta("Java time pattern: dd day, MMMM month name, yyyy year, HH:mm time.")
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    editDate = false
                    onDateFormat(pattern)
                }) { Text("Save", color = scheme.primary) }
            },
            dismissButton = {
                TextButton(onClick = { editDate = false }) { Text("Cancel", color = scheme.onSurfaceVariant) }
            },
        )
    }

    if (confirmSignOut) {
        AlertDialog(
            onDismissRequest = { confirmSignOut = false },
            containerColor = scheme.background,
            titleContentColor = scheme.onBackground,
            textContentColor = scheme.onSurfaceVariant,
            title = { Text("Sign out?", style = MaterialTheme.typography.headlineSmall) },
            text = {
                Text(
                    "The app's access token is revoked on the server. Your mirrored memos stay on " +
                        "this device, and anything still queued waits until you sign in again."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmSignOut = false
                    onSignOut()
                }) { Text("Sign out", color = scheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { confirmSignOut = false }) {
                    Text("Stay", color = scheme.onSurfaceVariant)
                }
            },
        )
    }
}

private fun sizeLabel(bytes: Long): String = when {
    bytes <= 0L -> "nothing cached"
    bytes < 1024 * 1024 -> "${bytes / 1024} KB"
    else -> "${bytes / 1024 / 1024} MB"
}

@Composable
private fun SettingRow(label: String, value: String) {
    Column(Modifier.fillMaxWidth().padding(vertical = 12.dp)) {
        Kicker(label)
        Spacer(Modifier.height(5.dp))
        Meta(value, color = MaterialTheme.colorScheme.onBackground)
    }
    Hairline()
}

@Composable
private fun ToggleRow(label: String, hint: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Kicker(label)
            Spacer(Modifier.height(4.dp))
            Meta(hint)
        }
        Switch(
            checked = checked,
            onCheckedChange = onChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = scheme.onPrimary,
                checkedTrackColor = scheme.primary,
                uncheckedThumbColor = scheme.onSurfaceVariant,
                uncheckedTrackColor = scheme.surfaceVariant,
            ),
        )
    }
    Hairline()
}

@Composable
private fun VisibilityOption(label: String, selected: Boolean, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Box(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(if (selected) scheme.primary else Color.Transparent)
            .border(1.dp, if (selected) scheme.primary else scheme.outlineVariant, RoundedCornerShape(50))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp)
    ) {
        Text(
            label,
            style = Editorial.meta,
            color = if (selected) scheme.onPrimary else scheme.onSurfaceVariant,
        )
    }
}

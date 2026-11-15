package net.reddec.mymemos.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DateRangePicker
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDateRangePickerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import net.reddec.mymemos.data.DateFilter
import net.reddec.mymemos.data.endOfDayMillis
import net.reddec.mymemos.data.fullDate
import net.reddec.mymemos.data.startOfDay
import net.reddec.mymemos.data.startOfDayMillis
import net.reddec.mymemos.data.startOfYear

/** Presets first, an arbitrary range behind them: the common question is "what did I write lately". */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DateSheet(current: DateFilter?, onDismiss: () -> Unit, onSelect: (DateFilter?) -> Unit) {
    var showPicker by remember { mutableStateOf(false) }

    val presets = listOf(
        DateFilter("Today", startOfDay(0), null),
        DateFilter("Last 7 days", startOfDay(6), null),
        DateFilter("Last 30 days", startOfDay(29), null),
        DateFilter("This year", startOfYear(), null),
    )

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.background,
        contentColor = MaterialTheme.colorScheme.onBackground,
        sheetState = rememberModalBottomSheetState(),
        shape = RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp),
        dragHandle = { BottomSheetDefaults.DragHandle(color = MaterialTheme.colorScheme.outlineVariant) },
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 22.dp)
                .padding(bottom = 22.dp)
        ) {
            Kicker("Search by date")
            Spacer(Modifier.height(12.dp))

            for (preset in presets) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable { onSelect(preset) }
                        .padding(vertical = 13.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        preset.label,
                        style = MaterialTheme.typography.bodyLarge,
                        color = if (preset.label == current?.label) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onBackground
                        },
                        modifier = Modifier.weight(1f),
                    )
                }
                Hairline()
            }

            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable { showPicker = true }
                    .padding(vertical = 13.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    current?.takeIf { it.label.contains("–") }?.label ?: "Pick a range…",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.weight(1f),
                )
            }
            Hairline()

            Spacer(Modifier.height(16.dp))
            TextAction("Any date", color = MaterialTheme.colorScheme.onSurfaceVariant) { onSelect(null) }
        }
    }

    if (showPicker) {
        val picker = rememberDateRangePickerState()
        DatePickerDialog(
            onDismissRequest = { showPicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        val from = picker.selectedStartDateMillis
                        val to = picker.selectedEndDateMillis
                        showPicker = false
                        if (from != null && to != null) {
                            val start = startOfDayMillis(from)
                            val end = endOfDayMillis(to)
                            val label = "${shortDate(start)} – ${shortDate(end - 1)}"
                            onSelect(DateFilter(label, start, end))
                        }
                    }
                ) { Text("Apply") }
            },
            dismissButton = {
                TextButton(onClick = { showPicker = false }) { Text("Cancel") }
            },
        ) {
            DateRangePicker(state = picker, showModeToggle = false)
        }
    }
}

private fun shortDate(millis: Long): String = fullDate(millis).substringBefore(',').trim()

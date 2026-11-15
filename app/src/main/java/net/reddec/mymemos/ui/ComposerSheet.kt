package net.reddec.mymemos.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.delay
import androidx.compose.ui.unit.sp
import net.reddec.mymemos.EditorState
import net.reddec.mymemos.R
import net.reddec.mymemos.data.EditResult
import net.reddec.mymemos.data.continueListOnEnter
import net.reddec.mymemos.data.NewAttachment
import net.reddec.mymemos.data.grantedCoarseLocation
import net.reddec.mymemos.data.formatMoment
import net.reddec.mymemos.data.localMoment
import net.reddec.mymemos.data.VoiceRecorder
import net.reddec.mymemos.data.insertSnippet
import net.reddec.mymemos.data.indentLines
import net.reddec.mymemos.data.prefixLines
import net.reddec.mymemos.data.unindentLines
import net.reddec.mymemos.data.wrapSelection
import java.io.File

private val VISIBILITIES = listOf("PRIVATE" to "Private", "PROTECTED" to "Members", "PUBLIC" to "Public")

/**
 * The composer. Nothing on screen but the note itself: no card, no title field, no chrome. The
 * keyboard is already up, the toolbar sits above it, and Save writes locally before anything is
 * sent.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ComposerSheet(
    editor: EditorState,
    knownTags: List<String>,
    dateFormat: String,
    onVisibility: (String) -> Unit,
    onAttach: (List<android.net.Uri>, (List<NewAttachment>) -> Unit) -> Unit,
    onRemoveFile: (NewAttachment) -> Unit,
    onCaptureTarget: (prefix: String, extension: String, mime: String) -> Pair<File, android.net.Uri>?,
    onFinishCapture: (File?, Boolean) -> Unit,
    onAudioTarget: () -> File?,
    onLocation: () -> Unit,
    onLocationPicked: (net.reddec.mymemos.data.GeoPoint) -> Unit,
    onRemoveLocation: () -> Unit,
    onMessage: (String) -> Unit,
    onDismiss: (String) -> Unit,
    onSave: (String) -> Unit,
    /** The text as it is typed, for the activity: back must close the sheet, not the app. */
    draft: MutableState<String>,
) {
    var mapOpen by remember { mutableStateOf(false) }
    // The date key opens a date, then a time; the picker result goes in at the caret as text.
    var pickingDate by remember { mutableStateOf(false) }
    var pickingTime by remember { mutableStateOf<Long?>(null) }
    var field by remember(editor.rowId, editor.content) {
        mutableStateOf(TextFieldValue(editor.content, TextRange(editor.content.length)))
    }
    val focus = remember { FocusRequester() }

    fun apply(result: EditResult) {
        field = TextFieldValue(result.text, TextRange(result.selectionStart, result.selectionEnd))
    }

    /** Tags live in the text, so "assigning" one means putting `#tag` where the caret is. */
    fun insertAtCaret(snippet: String) {
        apply(insertSnippet(field.text, field.selection.end, snippet))
    }

    val suggestions = knownTags.filterNot { field.text.contains("#$it") }.take(12)

    val pickImages = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(10),
    ) { uris -> if (uris.isNotEmpty()) onAttach(uris) {} }

    val pickFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) onAttach(listOf(uri)) {}
    }

    var capture by remember { mutableStateOf<File?>(null) }
    // The camera contract's result is a thumbnail, not the file: the written file is the truth.
    fun captured() {
        val file = capture
        onFinishCapture(file, file != null && file.exists() && file.length() > 0L)
        capture = null
    }
    val takePicture = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { captured() }
    val takeVideo = rememberLauncherForActivityResult(ActivityResultContracts.TakeVideo()) { captured() }

    val context = LocalContext.current
    val recorder = remember { VoiceRecorder(context) }
    var recording by remember { mutableStateOf<File?>(null) }
    var elapsed by remember { mutableIntStateOf(0) }

    fun startRecording() {
        val target = onAudioTarget()
        if (target == null || !recorder.start(target)) {
            onMessage("Could not start recording")
            return
        }
        elapsed = 0
        recording = target
    }

    fun stopRecording(keep: Boolean) {
        val target = recording ?: return
        val written = recorder.stop()
        recording = null
        if (keep && written) onFinishCapture(target, true) else onFinishCapture(target, false)
    }

    val askMicrophone = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) startRecording() else onMessage("Microphone permission is required")
    }

    val askLocation = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { granted ->
        if (granted.values.any { it }) onLocation() else onMessage("Location permission is required")
    }

    fun place() {
        if (grantedCoarseLocation(context)) {
            onLocation()
        } else {
            askLocation.launch(
                arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION),
            )
        }
    }

    fun record() {
        if (recording != null) {
            stopRecording(keep = true)
            return
        }
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        ) {
            startRecording()
        } else {
            askMicrophone.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    LaunchedEffect(recording) {
        while (recording != null) {
            delay(1_000)
            elapsed += 1
        }
    }

    // Leaving with a recording running must not leave the microphone open.
    DisposableEffect(Unit) { onDispose { recorder.cancel() } }

    if (pickingDate) {
        val picker = rememberDatePickerState(initialSelectedDateMillis = System.currentTimeMillis())
        DatePickerDialog(
            onDismissRequest = { pickingDate = false },
            confirmButton = {
                TextButton(onClick = {
                    val day = picker.selectedDateMillis
                    pickingDate = false
                    if (day != null) pickingTime = day
                }) { Text("Next") }
            },
            dismissButton = {
                TextButton(onClick = { pickingDate = false }) { Text("Cancel") }
            },
        ) {
            DatePicker(state = picker, showModeToggle = false)
        }
    }

    pickingTime?.let { day ->
        val now = remember(day) { java.time.LocalTime.now() }
        val picker = rememberTimePickerState(initialHour = now.hour, initialMinute = now.minute, is24Hour = true)
        AlertDialog(
            onDismissRequest = { pickingTime = null },
            containerColor = MaterialTheme.colorScheme.background,
            title = { Text("Time", style = MaterialTheme.typography.headlineSmall) },
            text = { TimePicker(state = picker) },
            confirmButton = {
                TextButton(onClick = {
                    val millis = localMoment(day, picker.hour, picker.minute)
                    pickingTime = null
                    insertAtCaret(formatMoment(millis, dateFormat))
                }) { Text("Insert") }
            },
            dismissButton = {
                TextButton(onClick = { pickingTime = null }) { Text("Cancel") }
            },
        )
    }

    ModalBottomSheet(
        onDismissRequest = { onDismiss(field.text) },
        containerColor = MaterialTheme.colorScheme.background,
        contentColor = MaterialTheme.colorScheme.onBackground,
        shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp),
        // The composer wants the whole screen: half-expanded hides the toolbar behind the keyboard.
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        dragHandle = { BottomSheetDefaults.DragHandle(color = MaterialTheme.colorScheme.outlineVariant) },
    ) {
        // The picker takes over the sheet instead of stacking a second one on it.
        if (mapOpen) {
            MapPicker(
                start = editor.location,
                onPick = { point ->
                    mapOpen = false
                    onLocationPicked(point)
                },
                onDismiss = { mapOpen = false },
            )
            return@ModalBottomSheet
        }

        Column(
            Modifier
                .fillMaxHeight()
                .imePadding()
                .navigationBarsPadding()
                .padding(horizontal = 22.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Kicker(
                    when {
                        editor.rowId != null && editor.parent != null -> "Edit comment"
                        editor.rowId != null -> "Edit memo"
                        editor.parent != null -> "New comment"
                        else -> "New memo"
                    }
                )
                Spacer(Modifier.weight(1f))
                if (editor.importing) Meta("adding…")
                IconAction(painterResource(R.drawable.ic_ms_close), "Close", size = 15.dp, onClick = { onDismiss(field.text) })
            }
            Spacer(Modifier.height(8.dp))

            BasicTextField(
                value = field,
                onValueChange = { updated ->
                    // Enter inside a list carries its marker to the next line.
                    field = continueListOnEnter(field.text, updated.text, updated.selection.end)
                        ?.let { TextFieldValue(it.text, TextRange(it.selectionStart)) }
                        ?: updated
                },
                textStyle = MaterialTheme.typography.bodyLarge.copy(
                    color = MaterialTheme.colorScheme.onBackground,
                    fontSize = 16.sp,
                    lineHeight = 24.sp,
                ),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.Sentences,
                ),
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .focusRequester(focus),
                decorationBox = { inner ->
                    Box {
                        if (field.text.isEmpty()) {
                            Text(
                                "Write something…",
                                style = MaterialTheme.typography.bodyLarge.copy(fontSize = 16.sp, lineHeight = 24.sp),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        inner()
                    }
                },
            )

            if (editor.newFiles.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(editor.newFiles, key = { it.uid }) { file ->
                        PendingFileTile(file, onRemove = { onRemoveFile(file) })
                    }
                }
            }

            if (suggestions.isNotEmpty()) {
                Spacer(Modifier.height(12.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(suggestions, key = { it }) { tag ->
                        TagChip("#$tag", selected = false) { insertAtCaret("#$tag") }
                    }
                }
            }

            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                val spot = editor.location
                if (spot == null) {
                    Row(
                        Modifier
                            .clip(RoundedCornerShape(50))
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(50))
                            .clickable { place() }
                            .padding(horizontal = 9.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            painterResource(R.drawable.ic_mdi_light_pin),
                            null,
                            Modifier.size(12.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.width(5.dp))
                        Text("Add a place", style = Editorial.meta, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                } else {
                    Row(
                        Modifier
                            .clip(RoundedCornerShape(50))
                            .border(1.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(50))
                            .padding(start = 9.dp, end = 4.dp, top = 3.dp, bottom = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            painterResource(R.drawable.ic_mdi_light_pin),
                            null,
                            Modifier.size(12.dp),
                            tint = MaterialTheme.colorScheme.primary,
                        )
                        Spacer(Modifier.width(5.dp))
                        Text(spot.place, style = Editorial.meta, color = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(2.dp))
                        Icon(
                            painterResource(R.drawable.ic_ms_close),
                            "Remove the place",
                            Modifier
                                .size(14.dp)
                                .clickable(onClick = onRemoveLocation),
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
                Spacer(Modifier.weight(1f))
                // The rare case: the note is about somewhere else entirely.
                IconAction(
                    painterResource(R.drawable.ic_mdi_map),
                    "Pick a place on the map",
                    size = 15.dp,
                    onClick = { mapOpen = true },
                )
            }

            Spacer(Modifier.height(8.dp))
            Hairline()
            FormatToolbar(
                onBold = { apply(wrapSelection(field.text, field.selection.start, field.selection.end, "**")) },
                onItalic = { apply(wrapSelection(field.text, field.selection.start, field.selection.end, "_")) },
                onCode = { apply(wrapSelection(field.text, field.selection.start, field.selection.end, "`")) },
                onList = { apply(prefixLines(field.text, field.selection.start, field.selection.end, "- ")) },
                onTask = { apply(prefixLines(field.text, field.selection.start, field.selection.end, "- [ ] ")) },
                onHeading = { apply(prefixLines(field.text, field.selection.start, field.selection.end, "## ")) },
                // Two spaces are what CommonMark needs for a nested list item; a second tap takes
                // them back off.
                // Each tap nests one level deeper; holding the icon takes a level back off.
                onIndent = { apply(indentLines(field.text, field.selection.start, field.selection.end)) },
                onUnindent = { apply(unindentLines(field.text, field.selection.start, field.selection.end)) },
                onDate = { pickingDate = true },
            )
            Hairline()
            Spacer(Modifier.height(12.dp))

            Row(verticalAlignment = Alignment.CenterVertically) {
                Kicker("Visible to")
                Spacer(Modifier.width(10.dp))
                for ((value, label) in VISIBILITIES) {
                    VisibilityChip(
                        label = label,
                        selected = editor.visibility == value,
                        onClick = { onVisibility(value) },
                    )
                    Spacer(Modifier.width(6.dp))
                }
            }
            Spacer(Modifier.height(14.dp))
            // Save is the last thing at the bottom edge: the thumb finds it without looking.
            // While recording, the row is only the timer and the stop button.
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (recording == null) {
                    IconAction(
                        painterResource(R.drawable.ic_mdi_light_image),
                        "Pick a photo",
                        onClick = { pickImages.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                    )
                    IconAction(
                        painterResource(R.drawable.ic_mdi_light_camera),
                        "Take a photo",
                        onClick = {
                            onCaptureTarget("p", "jpg", "image/jpeg")?.let { (file, uri) ->
                                // The result is only a thumbnail; the file we handed the camera is the truth.
                                capture = file
                                takePicture.launch(uri)
                            }
                        },
                    )
                    IconAction(
                        painterResource(R.drawable.ic_mdi_light_camcorder),
                        "Record a video",
                        onClick = {
                            onCaptureTarget("v", "mp4", "video/mp4")?.let { (file, uri) ->
                                // The result is only a thumbnail; the file we handed the camera is the truth.
                                capture = file
                                takeVideo.launch(uri)
                            }
                        },
                    )
                    IconAction(
                        painterResource(R.drawable.ic_mdi_light_file),
                        "Attach a file",
                        onClick = { pickFile.launch(arrayOf("*/*")) },
                    )
                    IconAction(
                        painterResource(R.drawable.ic_mdi_light_microphone),
                        "Record a voice memo",
                        onClick = { record() },
                    )
                } else {
                    QueuedDot(color = MaterialTheme.colorScheme.error)
                    Spacer(Modifier.width(8.dp))
                    Meta("%d:%02d".format(elapsed / 60, elapsed % 60), color = MaterialTheme.colorScheme.error)
                    Spacer(Modifier.width(4.dp))
                    IconAction(
                        painterResource(R.drawable.ic_mdi_light_stop),
                        "Stop recording",
                        onClick = { stopRecording(keep = true) },
                    )
                }
                Spacer(Modifier.weight(1f))
                PrimaryCompactButton(
                    text = when {
                        editor.saving -> "Saving"
                        editor.rowId != null -> "Update"
                        editor.parent != null -> "Post"
                        else -> "Save"
                    },
                    enabled = !editor.saving,
                    onClick = { onSave(field.text) },
                )
            }
            Spacer(Modifier.height(10.dp))
        }
    }

    // Publish the live text so a back press outside this window can still keep it as a draft.
    LaunchedEffect(field.text) { draft.value = field.text }

    LaunchedEffect(Unit) { focus.requestFocus() }
}

@Composable
private fun VisibilityChip(label: String, selected: Boolean, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Box(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(if (selected) scheme.primary else Color.Transparent)
            .border(1.dp, if (selected) scheme.primary else scheme.outlineVariant, RoundedCornerShape(50))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 4.dp)
    ) {
        Text(
            label,
            style = Editorial.meta,
            color = if (selected) scheme.onPrimary else scheme.onSurfaceVariant,
        )
    }
}

@Composable
fun PrimaryCompactButton(text: String, enabled: Boolean, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Box(
        Modifier
            .clip(RoundedCornerShape(12.dp))
            .background(if (enabled) scheme.primary else scheme.surfaceVariant)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 22.dp, vertical = 11.dp)
    ) {
        Text(
            text,
            style = MaterialTheme.typography.labelLarge,
            color = if (enabled) scheme.onPrimary else scheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun FormatToolbar(
    onBold: () -> Unit,
    onItalic: () -> Unit,
    onCode: () -> Unit,
    onList: () -> Unit,
    onTask: () -> Unit,
    onHeading: () -> Unit,
    onIndent: () -> Unit,
    onUnindent: () -> Unit,
    onDate: () -> Unit,
) {
    // Icons in 44dp targets: a thumb aims at the button, not at a glyph. The row scrolls only on a
    // narrow phone, where eight buttons cannot all be full size.
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconAction(painterResource(R.drawable.ic_lucide_bold), "Bold", size = 18.dp, onClick = onBold)
        IconAction(painterResource(R.drawable.ic_lucide_italic), "Italic", size = 18.dp, onClick = onItalic)
        IconAction(painterResource(R.drawable.ic_lucide_code), "Code", size = 18.dp, onClick = onCode)
        IconAction(painterResource(R.drawable.ic_lucide_heading_2), "Heading", size = 18.dp, onClick = onHeading)
        IconAction(painterResource(R.drawable.ic_lucide_list), "List", size = 18.dp, onClick = onList)
        IconAction(painterResource(R.drawable.ic_lucide_list_checks), "Task", size = 18.dp, onClick = onTask)
        IconAction(
            painterResource(R.drawable.ic_lucide_indent_increase),
            "Indent, hold to un-indent",
            size = 18.dp,
            onLongClick = onUnindent,
            onClick = onIndent,
        )
        Spacer(Modifier.width(12.dp))
        IconAction(painterResource(R.drawable.ic_mdi_light_calendar), "Insert a date", size = 18.dp, onClick = onDate)
    }
}

@Composable
private fun PendingFileTile(file: NewAttachment, onRemove: () -> Unit) {
    val context = LocalContext.current
    val path = remember(file.localFile) { File(context.filesDir, "attachments/${file.localFile}") }
    Row(
        Modifier
            .clip(RoundedCornerShape(50))
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(50))
            .padding(3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (file.mime.startsWith("image/")) {
            AttachmentImage(
                file = path.takeIf { it.exists() },
                description = file.filename,
                modifier = Modifier.size(44.dp),
                maxPx = 200,
                contentScale = ContentScale.Crop,
                ratio = null,
            )
        } else {
            Icon(
                painterResource(R.drawable.ic_mdi_light_file),
                file.filename,
                Modifier.size(20.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.width(6.dp))
        Text(
            file.filename.take(18),
            style = Editorial.meta,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.width(4.dp))
        Icon(
            painterResource(R.drawable.ic_ms_close),
            "Remove ${file.filename}",
            Modifier
                .size(14.dp)
                .clickable(onClick = onRemove),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.width(4.dp))
    }
}

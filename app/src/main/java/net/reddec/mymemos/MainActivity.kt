package net.reddec.mymemos

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.Manifest
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import net.reddec.mymemos.ui.CenteredNote
import net.reddec.mymemos.ui.ComposerSheet
import net.reddec.mymemos.ui.FeedScreen
import net.reddec.mymemos.ui.LoginScreen
import net.reddec.mymemos.ui.MemoScreen
import net.reddec.mymemos.ui.MyMemosTheme
import net.reddec.mymemos.ui.SettingsScreen
import net.reddec.mymemos.ui.SidePanel

class MainActivity : ComponentActivity() {

    private val viewModel: MemosViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // A rotation or dark-mode change recreates the activity with the same intent; a share must
        // only be consumed once or the composer would pop back up after every recreation.
        if (savedInstanceState == null) handleIntent(intent)
        setContent {
            // The type and spacing are tuned tight; a phone needs every element a touch larger, so
            // the whole tree measures 8% bigger instead of re-tuning a hundred numbers by hand.
            val base = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(density = base.density * 1.08f, fontScale = base.fontScale),
            ) {
                MyMemosTheme {
                    MemosApp(viewModel)
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        viewModel.onResume()
    }

    private fun handleIntent(intent: Intent?) {
        if (intent == null) return
        when (intent.action) {
            Intent.ACTION_SEND, Intent.ACTION_SEND_MULTIPLE -> viewModel.onShared(intent)
            ACTION_NEW_MEMO -> viewModel.compose()
            // A launcher shortcut: a fresh memo that already carries the tag it was launched for.
            Shortcuts.ACTION_NEW_TAGGED ->
                intent.getStringExtra(Shortcuts.EXTRA_TAG)?.let { viewModel.compose(prefill = "#$it ") }
        }
    }

    private companion object {
        const val ACTION_NEW_MEMO = "net.reddec.mymemos.NEW_MEMO"
    }
}

@Composable
private fun MemosApp(viewModel: MemosViewModel) {
    val state = viewModel.state
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    // Asked when the setting is switched on, so the launch fix and the composer have a permission.
    val askLocation = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { }

    LaunchedEffect(state.message) {
        val message = state.message
        if (message != null) {
            snackbarHostState.showSnackbar(message)
            viewModel.consumeMessage()
        }
    }

    // Back closes what is open, in the order it was opened. The composer is a dialog window, so a
    // BackHandler inside it never runs: the draft has to be handled here.
    val draft = remember { mutableStateOf("") }
    BackHandler(enabled = state.editor != null || state.detail != null || state.screen != Screen.Feed) {
        when {
            state.editor != null -> viewModel.closeComposer(draft.value)
            state.detail != null -> viewModel.closeMemo()
            else -> viewModel.open(Screen.Feed)
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
        ) {
            val detail = state.detail
            when {
                state.booting -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CenteredNote("Reading your memos…")
                }

                !state.signedIn -> LoginScreen(state, viewModel::signIn)

                detail != null -> MemoScreen(
                    detail = detail,
                    onBack = viewModel::closeMemo,
                    onEdit = { viewModel.compose(detail.rowId) },
                    onTogglePin = { viewModel.setPinned(detail.rowId, !detail.memo.pinned) },
                    onShareText = { viewModel.shareText(detail.rowId) },
                    onShareLink = { viewModel.shareLink(detail.rowId) },
                    onColor = { color -> viewModel.setColor(detail.rowId, color) },
                    onCopy = {
                        copyText(context, detail.memo.content)
                        scope.launch { snackbarHostState.showSnackbar("Copied") }
                    },
                    onDelete = {
                        viewModel.delete(detail.rowId)
                        confirmUndo(scope, snackbarHostState, viewModel, detail.rowId, state.deleteMode)
                    },
                    onOpenTag = { tag ->
                        viewModel.closeMemo()
                        if (tag !in state.selectedTags) viewModel.toggleTag(tag)
                    },
                    onTask = { index -> viewModel.toggleTask(detail.rowId, index) },
                    onViewFile = viewModel::viewFile,
                    onComment = { viewModel.composeComment(detail.rowId) },
                    onEditComment = { rowId -> viewModel.compose(rowId) },
                    onReaction = { type -> viewModel.toggleReaction(detail.rowId, type) },
                    collapseCompleted = state.completedTasksBelow,
                    onExternalLink = { openUrl(context, it) },
                    onOpenLocation = { openUrl(context, net.reddec.mymemos.data.geoUri(it)) },
                )

                state.screen == Screen.Settings -> SettingsScreen(
                    state = state,
                    onBack = { viewModel.open(Screen.Feed) },
                    onSyncNow = { viewModel.sync(manual = true) },
                    onBackgroundSync = viewModel::setBackgroundSync,
                    onOfflineFiles = viewModel::setOfflineFiles,
                    onDefaultVisibility = viewModel::setDefaultVisibility,
                    onDeleteMode = viewModel::setDeleteMode,
                    onAutoLocation = { enabled ->
                        if (enabled) {
                            askLocation.launch(
                                arrayOf(
                                    Manifest.permission.ACCESS_FINE_LOCATION,
                                    Manifest.permission.ACCESS_COARSE_LOCATION,
                                ),
                            )
                        }
                        viewModel.setAutoLocation(enabled)
                    },
                    onCompletedTasksBelow = viewModel::setCompletedTasksBelow,
                    onDateFormat = viewModel::setDateFormat,
                    onClearCache = viewModel::clearCache,
                    onSignOut = viewModel::signOut,
                )

                // The feed, with the tag panel parked off its left edge. Any horizontal drag on
                // the surface pulls it out: the 20dp strip at the edge belongs to the system back
                // gesture, so an edge-only target is a target nobody can hit.
                else -> {
                    // 0 = closed, 1 = fully out. The finger drives it; the screen state follows
                    // when the finger lifts.
                    val drawer = remember { Animatable(if (state.screen == Screen.Tags) 1f else 0f) }
                    val drawerScope = rememberCoroutineScope()
                    // Recompose on the threshold, not on every pixel: the slide itself is a
                    // graphicsLayer translation, which is a draw-phase property.
                    val drawerMounted by remember { derivedStateOf { drawer.value > 0.002f } }

                    LaunchedEffect(state.screen) {
                        drawer.animateTo(
                            if (state.screen == Screen.Tags) 1f else 0f,
                            tween(durationMillis = 240, easing = FastOutSlowInEasing),
                        )
                    }

                    Box(
                        Modifier
                            .fillMaxSize()
                            .pointerInput(Unit) {
                                var startedOpen = false
                                detectHorizontalDragGestures(
                                    // The Animatable, not the screen state: this lambda is created
                                    // once and would otherwise read a stale snapshot.
                                    onDragStart = { startedOpen = drawer.value > 0.5f },
                                    onDragEnd = {
                                        val open = if (startedOpen) drawer.value > 0.6f else drawer.value > 0.35f
                                        drawerScope.launch {
                                            drawer.animateTo(if (open) 1f else 0f, tween(220))
                                            viewModel.open(if (open) Screen.Tags else Screen.Feed)
                                        }
                                    },
                                    onDragCancel = {
                                        drawerScope.launch {
                                            drawer.animateTo(0f, tween(220))
                                            viewModel.open(Screen.Feed)
                                        }
                                    },
                                ) { change, delta ->
                                    change.consume()
                                    drawerScope.launch {
                                        drawer.snapTo((drawer.value + delta / size.width).coerceIn(0f, 1f))
                                    }
                                }
                            },
                    ) {
                        FeedScreen(
                            state = state,
                            onQuery = viewModel::setQuery,
                            onToggleTag = viewModel::toggleTag,
                            onOpenMenu = { viewModel.open(Screen.Tags) },
                            onSync = { viewModel.sync(manual = true) },
                            onCompose = { viewModel.compose() },
                            onOpen = viewModel::openMemo,
                            onClearFilters = viewModel::clearFilters,
                            onDateFilter = viewModel::setDateFilter,
                            onOpenTasks = viewModel::setOpenTasks,
                            onShareText = viewModel::shareText,
                            onShareLink = viewModel::shareLink,
                            onColorMemo = viewModel::setColor,
                            onPinMemo = viewModel::setPinned,
                            onDeleteMemo = { rowId ->
                                viewModel.delete(rowId)
                                confirmUndo(scope, snackbarHostState, viewModel, rowId, state.deleteMode)
                            },
                        )

                        if (drawerMounted) {
                            Box(
                                Modifier
                                    .fillMaxSize()
                                    .graphicsLayer { alpha = drawer.value * 0.45f }
                                    .background(MaterialTheme.colorScheme.scrim)
                                    .clickable { viewModel.open(Screen.Feed) },
                            )
                            Box(
                                Modifier
                                    .fillMaxWidth(0.9f)
                                    .fillMaxHeight()
                                    .graphicsLayer { translationX = (drawer.value - 1f) * size.width }
                                    .clip(RoundedCornerShape(topEnd = 18.dp, bottomEnd = 18.dp))
                                    .background(MaterialTheme.colorScheme.background),
                            ) {
                                SidePanel(
                                    tags = state.tags,
                                    selected = state.selectedTags,
                                    matching = state.memos.size,
                                    syncing = state.syncing,
                                    online = state.online,
                                    pending = state.pending,
                                    lastSync = state.lastSync,
                                    openTasks = state.openTasks,
                                    onToggle = viewModel::toggleTag,
                                    onClear = viewModel::clearFilters,
                                    onOpenTasks = viewModel::setOpenTasks,
                                    onSync = { viewModel.sync(manual = true) },
                                    onSettings = { viewModel.open(Screen.Settings) },
                                    onClose = { viewModel.open(Screen.Feed) },
                                )
                            }
                        }
                    }
                }
            }
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(horizontal = 18.dp, vertical = 10.dp),
        ) { data ->
            Snackbar(
                snackbarData = data,
                shape = RoundedCornerShape(12.dp),
                containerColor = MaterialTheme.colorScheme.onBackground,
                contentColor = MaterialTheme.colorScheme.background,
                actionColor = MaterialTheme.colorScheme.primaryContainer,
            )
        }
    }

    state.editor?.let { editor ->
        ComposerSheet(
            editor = editor,
            knownTags = state.recentTags,
            dateFormat = state.dateFormat,
            onVisibility = viewModel::setVisibility,
            onAttach = viewModel::attach,
            onRemoveFile = viewModel::removeNewFile,
            onCaptureTarget = viewModel::captureTarget,
            onFinishCapture = viewModel::finishCapture,
            onAudioTarget = viewModel::audioTarget,
            onLocation = viewModel::attachLocation,
            onLocationPicked = viewModel::setLocation,
            onRemoveLocation = viewModel::removeLocation,
            onMessage = viewModel::notify,
            onDismiss = viewModel::closeComposer,
            onSave = viewModel::saveComposer,
            draft = draft,
        )
    }
}

/** Undo is only honest while nothing has been pushed: the delete is committed when this returns. */
private fun confirmUndo(
    scope: kotlinx.coroutines.CoroutineScope,
    host: SnackbarHostState,
    viewModel: MemosViewModel,
    rowId: Long,
    deleteMode: String,
) {
    scope.launch {
        val result = host.showSnackbar(
            message = if (deleteMode == "permanent") "Memo deleted" else "Memo archived",
            actionLabel = "Undo",
            duration = SnackbarDuration.Long,
        )
        if (result == SnackbarResult.ActionPerformed) {
            viewModel.undoDelete(rowId)
        } else {
            viewModel.sync(manual = false)
        }
    }
}

private fun openUrl(context: Context, url: String) {
    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    try {
        context.startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        // No browser installed: nothing sensible to do.
    }
}

private fun copyText(context: Context, text: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    clipboard.setPrimaryClip(ClipData.newPlainText("Memo", text))
}

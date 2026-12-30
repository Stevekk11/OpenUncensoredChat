package com.openuncensored.chat.ui

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.util.Base64
import android.util.LruCache
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AttachFile
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.InsertDriveFile
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.StopCircle
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.ThumbDown
import androidx.compose.material.icons.rounded.ThumbUp
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import com.openuncensored.chat.data.AttachedItem
import com.openuncensored.chat.data.ChatMessage
import com.openuncensored.chat.data.CreditsInfo
import com.openuncensored.chat.data.ReasoningEffort
import com.openuncensored.chat.data.GitFileChange
import com.openuncensored.chat.data.ToolEvent
import com.openuncensored.chat.network.McpClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(viewModel: ChatViewModel) {
    val state by viewModel.state.collectAsState()
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    val context = LocalContext.current

    var composerText by remember { mutableStateOf("") }
    var showModelSheet by remember { mutableStateOf(false) }
    var showEffortSheet by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(state.settings.apiKey.isBlank()) }
    var showContextDialog by remember { mutableStateOf(false) }
    var diffTarget by remember { mutableStateOf<GitFileChange?>(null) }
    var feedbackTarget by remember { mutableStateOf<Pair<String, Boolean>?>(null) } // (msgId, isLike)
    var feedbackNote by remember { mutableStateOf("") }
    var editTargetMsg by remember { mutableStateOf<ChatMessage?>(null) }
    var editDraftText by remember { mutableStateOf("") }

    LaunchedEffect(state.pendingComposerText) {
        val pending = state.pendingComposerText
        if (pending != null) {
            composerText = pending
            viewModel.consumePendingComposerText()
        }
    }

    val notifPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { }
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    val selectedModelObj = remember(state.models, state.settings.selectedModel) {
        state.models.firstOrNull { it.id == state.settings.selectedModel }
    }
    val selectedModelLabel = selectedModelObj?.name
        ?: state.settings.selectedModel.substringBefore("-uncensored")
    val modelSupportsImages = selectedModelObj?.supportsImages ?: true
    val contextLimit = selectedModelObj?.contextLength ?: 128_000
    val estimatedTokens = remember(state.activeSession.messages, state.settings.systemPrompt, state.settings.learnedSkills, state.settings.preferencesMemory) {
        val sysChars = state.settings.systemPrompt.length +
            state.settings.learnedSkills.sumOf { it.length } +
            state.settings.preferencesMemory.length
        val msgChars = state.activeSession.messages.sumOf { m ->
            m.content.length + m.reasoning.length + m.toolEvents.sumOf { it.arguments.length + it.result.length }
        }
        (sysChars + msgChars) / 4
    }
    val contextFraction = (estimatedTokens.toFloat() / contextLimit.toFloat()).coerceIn(0f, 1f)
    val contextPercent = (contextFraction * 100f).toInt().coerceIn(0, 100)

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                val item = readImageAttachment(context, uri)
                if (item != null) viewModel.addAttachment(item)
            }
        }
    }

    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                val item = readFileAttachment(context, uri, allowImage = modelSupportsImages)
                if (item != null) viewModel.addAttachment(item)
            }
        }
    }

    LaunchedEffect(state.activeSession.id) {
        if (state.activeSession.messages.isNotEmpty()) {
            listState.scrollToItem(state.activeSession.messages.lastIndex)
        }
    }

    LaunchedEffect(state.activeSession.messages.size, state.activeSession.messages.lastOrNull()?.content?.length) {
        val total = state.activeSession.messages.size
        if (total > 0 && !listState.isScrollInProgress) {
            val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            if (total - lastVisible <= 3) {
                listState.scrollToItem(total - 1)
            }
        }
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ModalDrawerSheet(modifier = Modifier.widthIn(max = 310.dp)) {
                Column(modifier = Modifier.fillMaxSize().padding(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "OpenUncensored",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.SemiBold,
                        )
                        IconButton(onClick = {
                            scope.launch { drawerState.close() }
                            showSettings = true
                        }) {
                            Icon(Icons.Rounded.Settings, contentDescription = "Settings")
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Surface(
                            onClick = {
                                viewModel.startNewChat(temporary = false)
                                scope.launch { drawerState.close() }
                            },
                            shape = RoundedCornerShape(24.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            modifier = Modifier.weight(1f),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("New chat", fontWeight = FontWeight.Medium)
                            }
                        }
                        Surface(
                            onClick = {
                                viewModel.startNewChat(temporary = true)
                                scope.launch { drawerState.close() }
                            },
                            shape = RoundedCornerShape(24.dp),
                            color = if (state.isTemporaryChat) {
                                MaterialTheme.colorScheme.tertiaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant
                            },
                        ) {
                            Box(modifier = Modifier.padding(12.dp)) {
                                Icon(Icons.Rounded.VisibilityOff, contentDescription = "Temporary chat", modifier = Modifier.size(18.dp))
                            }
                        }
                    }

                    Spacer(Modifier.height(12.dp))
                    Text(
                        "Recent",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                    )

                    LazyColumn(modifier = Modifier.weight(1f)) {
                        if (state.history.isEmpty()) {
                            item {
                                Text(
                                    "No saved chats yet.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                )
                            }
                        }
                        items(state.history, key = { it.id }) { session ->
                            val isCurrent = !state.isTemporaryChat && session.id == state.activeSession.id
                            NavigationDrawerItem(
                                label = {
                                    Text(session.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                },
                                selected = isCurrent,
                                onClick = {
                                    viewModel.openSession(session)
                                    scope.launch { drawerState.close() }
                                },
                                badge = {
                                    IconButton(
                                        onClick = { viewModel.deleteSession(session.id) },
                                        modifier = Modifier.size(28.dp),
                                    ) {
                                        Icon(
                                            Icons.Rounded.DeleteOutline,
                                            contentDescription = "Delete chat",
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                },
                            )
                        }
                    }

                    HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

                    state.credits?.let { c ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { viewModel.refreshRemoteMetadata() }
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text("Credits remaining", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(
                                "$${String.format("%.2f", c.remainingUsd)}",
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.SemiBold,
                                color = if (c.remainingUsd < 0.5) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                }
            }
        },
    ) {
        Scaffold(
            topBar = {
                CenterAlignedTopAppBar(
                    colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                    ),
                    navigationIcon = {
                        IconButton(onClick = { scope.launch { drawerState.open() } }) {
                            Icon(Icons.Rounded.Menu, contentDescription = "History")
                        }
                    },
                    title = {
                        Surface(
                            onClick = { showModelSheet = true },
                            shape = RoundedCornerShape(20.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    selectedModelLabel,
                                    style = MaterialTheme.typography.titleSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.widthIn(max = 175.dp),
                                )
                                Spacer(Modifier.width(4.dp))
                                Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = "Choose model", modifier = Modifier.size(18.dp))
                            }
                        }
                    },
                    actions = {
                        IconButton(onClick = { viewModel.toggleTemporaryChat() }) {
                            Icon(
                                Icons.Rounded.VisibilityOff,
                                contentDescription = "Temporary chat",
                                tint = if (state.isTemporaryChat) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        IconButton(onClick = { showSettings = true }) {
                            Icon(Icons.Rounded.Settings, contentDescription = "Settings")
                        }
                    },
                )
            },
            bottomBar = {
                ComposerBar(
                    text = composerText,
                    onTextChange = { composerText = it },
                    effort = state.settings.reasoningEffort,
                    credits = state.credits,
                    webSearchEnabled = state.settings.webSearchEnabled,
                    mcpEnabled = state.settings.mcpEnabled,
                    mcpToolCount = state.mcpTools.size,
                    modelSupportsImages = modelSupportsImages,
                    pendingAttachments = state.pendingAttachments,
                    isStreaming = state.isStreaming,
                    onRefreshCredits = { viewModel.refreshRemoteMetadata() },
                    onOpenEffort = { showEffortSheet = true },
                    onToggleSearch = { viewModel.toggleWebSearch() },
                    onToggleMcp = { viewModel.toggleMcp() },
                    onPickPhoto = {
                        photoPickerLauncher.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                        )
                    },
                    onPickFile = {
                        filePickerLauncher.launch(arrayOf("*/*"))
                    },
                    onRemoveAttachment = { viewModel.removeAttachment(it) },
                    onSend = {
                        val toSend = composerText
                        composerText = ""
                        viewModel.sendMessage(toSend)
                    },
                    onStop = { viewModel.stopStreaming() },
                )
            },
        ) { innerPadding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            ) {
                AnimatedVisibility(visible = state.isTemporaryChat) {
                    Surface(
                        color = MaterialTheme.colorScheme.tertiaryContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Rounded.VisibilityOff, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(
                                "Temporary chat — messages are not saved to history",
                                style = MaterialTheme.typography.labelMedium,
                            )
                        }
                    }
                }

                state.errorBanner?.let { err ->
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                err,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = { viewModel.clearError() }) {
                                Text("Dismiss")
                            }
                        }
                    }
                }

                if (state.activeSession.messages.isEmpty()) {
                    GeminiWelcomePane(
                        isTemporary = state.isTemporaryChat,
                        hasApiKey = state.settings.apiKey.isNotBlank(),
                        onOpenSettings = { showSettings = true },
                        onSuggestionClick = { prompt ->
                            composerText = ""
                            viewModel.sendMessage(prompt)
                        },
                    )
                } else {
                    Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                        LazyColumn(
                            state = listState,
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 46.dp, bottom = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(16.dp),
                        ) {
                            items(
                                items = state.activeSession.messages,
                                key = { it.id },
                                contentType = { it.role },
                            ) { msg ->
                                if (msg.role == "user") {
                                    UserMessageBubble(
                                        msg = msg,
                                        canEdit = !state.isStreaming,
                                        onEdit = {
                                            editDraftText = msg.content
                                            editTargetMsg = msg
                                        },
                                    )
                                } else {
                                    val isActivelyStreamingThis = state.isStreaming && msg.id == state.activeSession.messages.lastOrNull()?.id
                                    AssistantMessageBlock(
                                        msg = msg,
                                        isStreamingThis = isActivelyStreamingThis,
                                        onAbort = { viewModel.abortCurrentToolCall() },
                                        onOpenDiff = { change -> diffTarget = change },
                                        onRetry = { viewModel.retryAssistantMessage(msg.id) },
                                        onFeedback = { isLike ->
                                            feedbackNote = ""
                                            feedbackTarget = msg.id to isLike
                                        },
                                    )
                                }
                            }
                        }

                        // Floating round context badge at top-left below the top bar (doesn't extend header/notch)
                        val ringColor = when {
                            contextPercent >= 80 -> MaterialTheme.colorScheme.error
                            contextPercent >= 50 -> MaterialTheme.colorScheme.tertiary
                            else -> MaterialTheme.colorScheme.primary
                        }
                        Surface(
                            onClick = { showContextDialog = true },
                            shape = RoundedCornerShape(999.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.92f),
                            shadowElevation = 2.dp,
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .padding(start = 14.dp, top = 6.dp),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier.size(22.dp),
                                ) {
                                    CircularProgressIndicator(
                                        progress = { 1f },
                                        modifier = Modifier.size(22.dp),
                                        strokeWidth = 2.5.dp,
                                        color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f),
                                    )
                                    CircularProgressIndicator(
                                        progress = { contextFraction.coerceAtLeast(if (estimatedTokens > 0) 0.03f else 0f) },
                                        modifier = Modifier.size(22.dp),
                                        strokeWidth = 2.5.dp,
                                        color = ringColor,
                                    )
                                }
                                Spacer(Modifier.width(7.dp))
                                Text(
                                    text = "$contextPercent%",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = ringColor,
                                )
                            }
                        }

                        // Floating "Answer now" pill at bottom-middle while streaming
                        androidx.compose.animation.AnimatedVisibility(
                            visible = state.isStreaming,
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(bottom = 12.dp),
                        ) {
                            Surface(
                                onClick = { viewModel.answerNow() },
                                shape = RoundedCornerShape(999.dp),
                                color = MaterialTheme.colorScheme.primaryContainer,
                                shadowElevation = 4.dp,
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 9.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Icon(
                                        Icons.Rounded.AutoAwesome,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                    )
                                    Spacer(Modifier.width(7.dp))
                                    Text(
                                        text = "Answer now",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showModelSheet) {
        ModelPickerSheet(
            models = state.models,
            selectedModelId = state.settings.selectedModel,
            onSelect = { viewModel.selectModel(it) },
            onRefresh = { viewModel.refreshRemoteMetadata() },
            onDismiss = { showModelSheet = false },
        )
    }

    if (showEffortSheet) {
        EffortPickerSheet(
            selected = state.settings.reasoningEffort,
            onSelect = { viewModel.selectEffort(it) },
            onDismiss = { showEffortSheet = false },
        )
    }

    val pendingDiff = diffTarget
    if (pendingDiff != null) {
        GitDiffSheet(
            change = pendingDiff,
            serverUrl = state.settings.mcpServerUrl,
            bearerToken = state.settings.mcpBearerToken,
            onDismiss = { diffTarget = null },
        )
    }

    if (showContextDialog) {
        val fmtUsed = String.format("%,d", estimatedTokens)
        val fmtLimit = String.format("%,d", contextLimit)
        AlertDialog(
            onDismissRequest = { showContextDialog = false },
            title = { Text("Context Window") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Estimated usage: ~$fmtUsed / $fmtLimit tokens ($contextPercent%).")
                    if (state.settings.preferencesMemory.isNotBlank()) {
                        Text(
                            "Memory active:\n${state.settings.preferencesMemory}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            },
            confirmButton = {
                if (state.activeSession.messages.size > 3 && !state.isStreaming) {
                    Button(onClick = {
                        showContextDialog = false
                        viewModel.triggerCompact()
                    }) {
                        Text("Compact chat")
                    }
                } else {
                    TextButton(onClick = { showContextDialog = false }) { Text("Close") }
                }
            },
            dismissButton = {
                if (state.activeSession.messages.size > 3 && !state.isStreaming) {
                    TextButton(onClick = { showContextDialog = false }) { Text("Close") }
                }
            },
        )
    }

    feedbackTarget?.let { (msgId, isLike) ->
        AlertDialog(
            onDismissRequest = { feedbackTarget = null },
            title = { Text(if (isLike) "What did you like?" else "What could be better?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "The assistant will summarize this into your persistent preference memory.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedTextField(
                        value = feedbackNote,
                        onValueChange = { feedbackNote = it },
                        placeholder = { Text(if (isLike) "e.g. Concise code with inline plots" else "e.g. Too verbose, skipped details") },
                        maxLines = 4,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    val note = feedbackNote
                    feedbackTarget = null
                    feedbackNote = ""
                    viewModel.submitFeedback(msgId, isLike, note)
                }) {
                    Text("Submit")
                }
            },
            dismissButton = {
                TextButton(onClick = { feedbackTarget = null }) { Text("Cancel") }
            },
        )
    }

    editTargetMsg?.let { target ->
        AlertDialog(
            onDismissRequest = { editTargetMsg = null },
            title = { Text("Edit & resend") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Resending will replace this message and everything after it.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedTextField(
                        value = editDraftText,
                        onValueChange = { editDraftText = it },
                        maxLines = 6,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                Button(
                    enabled = editDraftText.isNotBlank() || target.attachments.isNotEmpty(),
                    onClick = {
                        val updatedText = editDraftText
                        val id = target.id
                        editTargetMsg = null
                        editDraftText = ""
                        viewModel.editAndResendUserMessage(id, updatedText)
                    },
                ) {
                    Text("Resend")
                }
            },
            dismissButton = {
                TextButton(onClick = { editTargetMsg = null }) { Text("Cancel") }
            },
        )
    }

    if (state.showRewindSheet) {
        val userTurns = remember(state.activeSession.messages) {
            state.activeSession.messages.mapIndexedNotNull { idx, m ->
                if (m.role == "user") idx to m else null
            }.reversed()
        }
        ModalBottomSheet(onDismissRequest = { viewModel.dismissRewindSheet() }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(Icons.Rounded.History, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Text("Rewind conversation", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                }
                Text(
                    "Select a prompt to rewind back to. Its text will be restored into the composer so you can edit and resend.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().heightIn(max = 380.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(userTurns, key = { it.second.id }) { (msgIndex, userMsg) ->
                        val removedCount = state.activeSession.messages.size - msgIndex
                        Surface(
                            onClick = { viewModel.rewindToUserMessage(userMsg.id, restoreToComposer = true) },
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                                Text(
                                    text = userMsg.content.ifBlank { "[Attachment]" },
                                    style = MaterialTheme.typography.bodyMedium,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = "Removes $removedCount message${if (removedCount == 1) "" else "s"}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }

    state.pwdSheet?.let { pwd ->
        val listing = pwd.listing
        ModalBottomSheet(onDismissRequest = { viewModel.dismissPwdSheet() }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(Icons.Rounded.Folder, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Text("Working directory", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                    }
                    IconButton(
                        enabled = !pwd.isLoading,
                        onClick = { viewModel.openPwd(pwd.currentPath) },
                    ) {
                        Icon(Icons.Rounded.Refresh, contentDescription = "Refresh directory")
                    }
                }

                val shownPath = listing?.path ?: pwd.currentPath ?: "(connecting…)"
                val canGoUp = listing != null && listing.path.length > 1 && listing.path.contains('/')
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (canGoUp) {
                        Surface(
                            onClick = {
                                val parent = listing!!.path.trimEnd('/').substringBeforeLast('/').ifBlank { "/" }
                                viewModel.openPwd(parent)
                            },
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer,
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(Icons.Rounded.ArrowUpward, contentDescription = "Parent folder", modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("..", style = MaterialTheme.typography.labelMedium, fontFamily = FontFamily.Monospace)
                            }
                        }
                    }
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(
                            text = shownPath,
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .horizontalScroll(rememberScrollState())
                                .padding(horizontal = 10.dp, vertical = 7.dp),
                        )
                    }
                }

                if (pwd.isLoading && listing == null) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(10.dp))
                        Text("Reading directory from Termux…", style = MaterialTheme.typography.bodyMedium)
                    }
                }

                pwd.error?.let { err ->
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = err,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(12.dp),
                        )
                    }
                }

                if (listing != null) {
                    val dirCount = listing.entries.count { it.isDir }
                    val fileCount = listing.entries.size - dirCount
                    Text(
                        text = "$dirCount folder${if (dirCount == 1) "" else "s"}, $fileCount file${if (fileCount == 1) "" else "s"}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    if (listing.entries.isEmpty()) {
                        Text(
                            "Directory is empty.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 16.dp),
                        )
                    } else {
                        LazyColumn(
                            modifier = Modifier.fillMaxWidth().heightIn(max = 420.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            items(listing.entries, key = { "${it.isDir}:${it.name}" }) { entry ->
                                val nextPath = if (listing.path.endsWith("/")) {
                                    "${listing.path}${entry.name}"
                                } else {
                                    "${listing.path}/${entry.name}"
                                }
                                Surface(
                                    onClick = {
                                        if (entry.isDir) viewModel.openPwd(nextPath)
                                    },
                                    enabled = entry.isDir,
                                    shape = RoundedCornerShape(10.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = if (entry.isDir) 0.7f else 0.35f),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Icon(
                                            if (entry.isDir) Icons.Rounded.Folder else Icons.Rounded.InsertDriveFile,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp),
                                            tint = if (entry.isDir) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                        Spacer(Modifier.width(10.dp))
                                        Text(
                                            text = entry.name,
                                            style = MaterialTheme.typography.bodyMedium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            fontWeight = if (entry.isDir) FontWeight.Medium else FontWeight.Normal,
                                            modifier = Modifier.weight(1f),
                                        )
                                        if (!entry.isDir) {
                                            Spacer(Modifier.width(8.dp))
                                            Text(
                                                text = formatByteSize(entry.sizeBytes),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                fontFamily = FontFamily.Monospace,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }

    if (showSettings) {
        SettingsDialog(
            settings = state.settings,
            mcpStatus = state.mcpStatus,
            mcpToolCount = state.mcpTools.size,
            onSave = { updated -> viewModel.updateSettings { updated } },
            onTestMcp = { viewModel.refreshMcpTools() },
            onDismiss = { showSettings = false },
        )
    }
}

@Composable
private fun GeminiWelcomePane(
    isTemporary: Boolean,
    hasApiKey: Boolean,
    onOpenSettings: () -> Unit,
    onSuggestionClick: (String) -> Unit,
) {
    val gradient = Brush.linearGradient(
        colors = listOf(
            Color(0xFF4285F4),
            Color(0xFF9B72CB),
            Color(0xFFD96570),
        ),
    )
    Column(
        modifier = Modifier.fillMaxSize().padding(horizontal = 24.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = if (isTemporary) "Temporary Chat" else "Hello",
            style = TextStyle(
                brush = gradient,
                fontSize = 38.sp,
                fontWeight = FontWeight.SemiBold,
            ),
        )
        Text(
            text = "How can I help today?",
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(24.dp))

        if (!hasApiKey) {
            AssistChip(
                onClick = onOpenSettings,
                label = { Text("Add OpenUncensored API key to start") },
                leadingIcon = { Icon(Icons.Rounded.Settings, contentDescription = null, modifier = Modifier.size(18.dp)) },
            )
        } else {
            val suggestions = listOf(
                "Search the web for today's top AI news",
                "Use Python MCP to plot y = sin(x) with matplotlib",
                "Explain Material You dynamic theming in Compose",
            )
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                suggestions.forEach { prompt ->
                    Surface(
                        onClick = { onSuggestionClick(prompt) },
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                    ) {
                        Text(
                            prompt,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                        )
                    }
                }
            }
        }
    }
}

private val decodedThumbCache = object : LruCache<String, ImageBitmap>(32) {}

private fun cheapImageKey(base64: String): String {
    val len = base64.length
    val head = base64.take(48)
    val tail = if (len > 48) base64.takeLast(48) else ""
    return "$len:$head:$tail"
}

private fun decodeSampledBitmap(base64: String, maxDimPx: Int): ImageBitmap? {
    return runCatching {
        val bytes = Base64.decode(base64, Base64.DEFAULT)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        var sample = 1
        while (bounds.outWidth / sample > maxDimPx || bounds.outHeight / sample > maxDimPx) {
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = android.graphics.Bitmap.Config.ARGB_8888
        }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)?.asImageBitmap()
    }.getOrNull()
}

@Composable
private fun Base64ImageCard(base64: String, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var showFullscreen by remember { mutableStateOf(false) }
    val key = remember(base64.length) { cheapImageKey(base64) }
    val bitmap by produceState<ImageBitmap?>(initialValue = decodedThumbCache.get(key), key1 = key) {
        if (value == null) {
            value = withContext(Dispatchers.Default) {
                decodeSampledBitmap(base64, maxDimPx = 1080)?.also { decodedThumbCache.put(key, it) }
            }
        }
    }
    val bmp = bitmap
    if (bmp != null) {
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surfaceVariant,
            modifier = modifier.clickable { showFullscreen = true },
        ) {
            Box {
                Image(
                    bitmap = bmp,
                    contentDescription = "Rendered image (tap to enlarge)",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxWidth().heightIn(max = 320.dp),
                )
                Surface(
                    onClick = { saveBase64ImageToGallery(context, base64) },
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.82f),
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(8.dp)
                        .size(34.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            Icons.Rounded.Download,
                            contentDescription = "Save image",
                            modifier = Modifier.size(18.dp),
                            tint = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }
        }

        if (showFullscreen) {
            var scale by remember { mutableStateOf(1f) }
            var offset by remember { mutableStateOf(Offset.Zero) }
            val transformState = rememberTransformableState { zoomChange, panChange, _ ->
                val nextScale = (scale * zoomChange).coerceIn(1f, 5f)
                scale = nextScale
                offset = if (nextScale > 1f) offset + panChange else Offset.Zero
            }
            Dialog(
                onDismissRequest = { showFullscreen = false },
                properties = DialogProperties(usePlatformDefaultWidth = false),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.94f)),
                ) {
                    val fullBmp by produceState<ImageBitmap?>(initialValue = bmp, key1 = showFullscreen) {
                        value = withContext(Dispatchers.Default) {
                            decodeSampledBitmap(base64, maxDimPx = 2560) ?: bmp
                        }
                    }
                    Image(
                        bitmap = fullBmp ?: bmp,
                        contentDescription = "Fullscreen image",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxSize()
                            .transformable(state = transformState)
                            .graphicsLayer(
                                scaleX = scale,
                                scaleY = scale,
                                translationX = offset.x,
                                translationY = offset.y,
                            ),
                    )
                    Row(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(horizontal = 16.dp, vertical = 36.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        FilledTonalButton(
                            onClick = { saveBase64ImageToGallery(context, base64) },
                        ) {
                            Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Save")
                        }
                        IconButton(
                            onClick = { showFullscreen = false },
                            modifier = Modifier.background(Color.White.copy(alpha = 0.16f), CircleShape),
                        ) {
                            Icon(Icons.Rounded.Close, contentDescription = "Close", tint = Color.White)
                        }
                    }
                }
            }
        }
    }
}

private fun saveBase64ImageToGallery(context: Context, base64: String) {
    runCatching {
        val bytes = Base64.decode(base64, Base64.DEFAULT)
        val filename = "OpenUncensored_${System.currentTimeMillis()}.png"
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, filename)
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/OpenUncensoredChat")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
        }
        val resolver = context.contentResolver
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            ?: error("Could not create gallery entry")
        resolver.openOutputStream(uri)?.use { out ->
            out.write(bytes)
        } ?: error("Could not open output stream")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            values.clear()
            values.put(MediaStore.Images.Media.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
        }
        Toast.makeText(context, "Saved to Pictures/OpenUncensoredChat", Toast.LENGTH_SHORT).show()
    }.onFailure { err ->
        Toast.makeText(context, "Save failed: ${err.message}", Toast.LENGTH_LONG).show()
    }
}

@Composable
private fun UserMessageBubble(
    msg: ChatMessage,
    canEdit: Boolean = true,
    onEdit: () -> Unit = {},
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.End,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        msg.attachments.forEach { att ->
            if (att.isImage && !att.imageBase64.isNullOrBlank()) {
                Base64ImageCard(
                    base64 = att.imageBase64,
                    modifier = Modifier.widthIn(max = 260.dp),
                )
            } else {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer,
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Rounded.AttachFile, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(att.name, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
        if (msg.content.isNotBlank() || canEdit) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.End,
            ) {
                if (canEdit) {
                    IconButton(
                        onClick = onEdit,
                        modifier = Modifier.size(28.dp),
                    ) {
                        Icon(
                            Icons.Rounded.Edit,
                            contentDescription = "Edit and resend",
                            modifier = Modifier.size(15.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                        )
                    }
                    Spacer(Modifier.width(2.dp))
                }
                if (msg.content.isNotBlank()) {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = RoundedCornerShape(22.dp, 22.dp, 6.dp, 22.dp),
                        modifier = Modifier.widthIn(max = 300.dp),
                    ) {
                        SelectionContainer {
                            Text(
                                text = msg.content,
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AssistantMessageBlock(
    msg: ChatMessage,
    isStreamingThis: Boolean,
    onAbort: () -> Unit,
    onOpenDiff: (GitFileChange) -> Unit,
    onRetry: () -> Unit,
    onFeedback: (Boolean) -> Unit,
) {
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    var thinkingExpanded by remember(msg.id) { mutableStateOf(false) }

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                Icons.Rounded.AutoAwesome,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(8.dp))
            Text(
                "Assistant",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        if (msg.reasoning.isNotBlank()) {
            Spacer(Modifier.height(6.dp))
            Surface(
                onClick = { thinkingExpanded = !thinkingExpanded },
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Psychology, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(6.dp))
                        Text(
                            "Thinking (${msg.reasoning.length} chars)",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        Icon(
                            if (thinkingExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    AnimatedVisibility(visible = thinkingExpanded) {
                        SelectionContainer {
                            Text(
                                text = msg.reasoning,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 6.dp),
                            )
                        }
                    }
                }
            }
        }

        if (msg.toolEvents.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            ToolEventsSummaryChip(events = msg.toolEvents, onAbort = onAbort)
            val fileChanges = remember(msg.toolEvents) {
                msg.toolEvents.flatMap { it.gitChanges }.distinctBy { it.repo to it.path }
            }
            if (fileChanges.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                GitChangesRow(changes = fileChanges, onOpenDiff = onOpenDiff)
            }
            val allImages = remember(msg.toolEvents) { msg.toolEvents.flatMap { it.imagesBase64 } }
            if (allImages.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    allImages.forEach { b64 ->
                        Base64ImageCard(base64 = b64, modifier = Modifier.fillMaxWidth())
                    }
                }
            }
        }

        Spacer(Modifier.height(6.dp))
        if (msg.content.isBlank() && msg.reasoning.isBlank() && msg.toolEvents.isEmpty()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(8.dp))
                Text("Thinking…", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else if (msg.content.isNotBlank()) {
            SelectionContainer {
                RichMarkdownMessage(text = msg.content)
            }
        }

        // Clickable web search source chips
        val webSources = remember(msg.toolEvents) { extractWebSources(msg.toolEvents) }
        if (webSources.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                webSources.forEach { src ->
                    Surface(
                        onClick = {
                            runCatching {
                                val viewIntent = Intent(Intent.ACTION_VIEW, Uri.parse(src.url))
                                context.startActivity(viewIntent)
                            }.onFailure {
                                Toast.makeText(context, "Could not open link", Toast.LENGTH_SHORT).show()
                            }
                        },
                        shape = RoundedCornerShape(999.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.85f),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                Icons.Rounded.Language,
                                contentDescription = null,
                                modifier = Modifier.size(13.dp),
                                tint = MaterialTheme.colorScheme.primary,
                            )
                            Spacer(Modifier.width(5.dp))
                            Text(
                                text = src.label,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.widthIn(max = 170.dp),
                            )
                            Spacer(Modifier.width(3.dp))
                            Icon(
                                Icons.Rounded.OpenInNew,
                                contentDescription = null,
                                modifier = Modifier.size(11.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                            )
                        }
                    }
                }
            }
        }

        // Action row under completed assistant response: Copy, Retry, Share, Like, Dislike
        if (!isStreamingThis && msg.content.isNotBlank()) {
            Spacer(Modifier.height(4.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                IconButton(
                    onClick = {
                        clipboard.setText(AnnotatedString(msg.content))
                        Toast.makeText(context, "Copied response", Toast.LENGTH_SHORT).show()
                    },
                    modifier = Modifier.size(32.dp),
                ) {
                    Icon(
                        Icons.Rounded.ContentCopy,
                        contentDescription = "Copy",
                        modifier = Modifier.size(17.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(
                    onClick = onRetry,
                    modifier = Modifier.size(32.dp),
                ) {
                    Icon(
                        Icons.Rounded.Refresh,
                        contentDescription = "Retry",
                        modifier = Modifier.size(18.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(
                    onClick = {
                        val shareIntent = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_TEXT, msg.content)
                        }
                        context.startActivity(Intent.createChooser(shareIntent, "Share response"))
                    },
                    modifier = Modifier.size(32.dp),
                ) {
                    Icon(
                        Icons.Rounded.Share,
                        contentDescription = "Share",
                        modifier = Modifier.size(17.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.width(4.dp))
                IconButton(
                    onClick = { onFeedback(true) },
                    modifier = Modifier.size(32.dp),
                ) {
                    Icon(
                        Icons.Rounded.ThumbUp,
                        contentDescription = "Like",
                        modifier = Modifier.size(17.dp),
                        tint = if (msg.feedback == "like") MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(
                    onClick = { onFeedback(false) },
                    modifier = Modifier.size(32.dp),
                ) {
                    Icon(
                        Icons.Rounded.ThumbDown,
                        contentDescription = "Dislike",
                        modifier = Modifier.size(17.dp),
                        tint = if (msg.feedback == "dislike") MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun GitChangesRow(
    changes: List<GitFileChange>,
    onOpenDiff: (GitFileChange) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                Icons.Rounded.Description,
                contentDescription = null,
                modifier = Modifier.size(14.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = if (changes.size == 1) "1 file changed" else "${changes.size} files changed",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            changes.forEach { change ->
                Surface(
                    onClick = { onOpenDiff(change) },
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.75f),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = change.displayName,
                            style = MaterialTheme.typography.labelMedium,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = "+${change.added}",
                            style = MaterialTheme.typography.labelMedium,
                            fontFamily = FontFamily.Monospace,
                            color = Color(0xFF2E7D32),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = "-${change.deleted}",
                            style = MaterialTheme.typography.labelMedium,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.error,
                        )
                        Spacer(Modifier.width(6.dp))
                        Icon(
                            Icons.Rounded.ChevronRight,
                            contentDescription = "View diff",
                            modifier = Modifier.size(14.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GitDiffSheet(
    change: GitFileChange,
    serverUrl: String,
    bearerToken: String,
    onDismiss: () -> Unit,
) {
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    var diffText by remember(change.repo, change.path, change.diff) {
        mutableStateOf<String?>(change.diff.takeIf { it.isNotBlank() })
    }
    var errorText by remember(change.repo, change.path) { mutableStateOf<String?>(null) }

    LaunchedEffect(change.repo, change.path, change.beforeHead, change.afterHead, change.diff) {
        if (change.diff.isNotBlank()) {
            diffText = change.diff
            return@LaunchedEffect
        }
        McpClient.fetchGitDiff(
            serverUrl = serverUrl,
            bearerToken = bearerToken,
            repo = change.repo,
            path = change.path,
            beforeHead = change.beforeHead,
            afterHead = change.afterHead,
        )
            .onSuccess { diffText = it }
            .onFailure { errorText = it.message ?: "Failed to load diff" }
    }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = change.displayName,
                        style = MaterialTheme.typography.titleMedium,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = change.path,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontFamily = FontFamily.Monospace,
                        maxLines = 2,
                    )
                }
                Text(
                    text = "+${change.added}",
                    style = MaterialTheme.typography.labelMedium,
                    fontFamily = FontFamily.Monospace,
                    color = Color(0xFF2E7D32),
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = "-${change.deleted}",
                    style = MaterialTheme.typography.labelMedium,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.error,
                )
                Spacer(Modifier.width(8.dp))
                IconButton(
                    onClick = {
                        val text = diffText
                        if (text != null) {
                            clipboard.setText(AnnotatedString(text))
                            Toast.makeText(context, "Diff copied", Toast.LENGTH_SHORT).show()
                        }
                    },
                    enabled = diffText != null,
                ) {
                    Icon(Icons.Rounded.ContentCopy, contentDescription = "Copy diff", modifier = Modifier.size(18.dp))
                }
            }

            val err = errorText
            val text = diffText
            when {
                err != null -> Text(
                    text = err,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
                text == null -> Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(vertical = 16.dp),
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(10.dp))
                    Text("Loading diff…", style = MaterialTheme.typography.bodySmall)
                }
                text.isBlank() -> Text(
                    text = "No diff available (file may already be committed).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                else -> {
                    val diffLines = remember(text) { text.lines() }
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 480.dp)
                                .horizontalScroll(rememberScrollState()),
                            contentPadding = PaddingValues(10.dp),
                        ) {
                            itemsIndexed(diffLines, key = { idx, _ -> idx }) { _, line ->
                                val color = when {
                                    line.startsWith("+++") || line.startsWith("---") -> MaterialTheme.colorScheme.onSurfaceVariant
                                    line.startsWith("@@") -> MaterialTheme.colorScheme.tertiary
                                    line.startsWith("+") -> Color(0xFF2E7D32)
                                    line.startsWith("-") -> MaterialTheme.colorScheme.error
                                    line.startsWith("diff ") || line.startsWith("index ") -> MaterialTheme.colorScheme.onSurfaceVariant
                                    else -> MaterialTheme.colorScheme.onSurface
                                }
                                Text(
                                    text = line.ifEmpty { " " },
                                    style = MaterialTheme.typography.bodySmall,
                                    fontFamily = FontFamily.Monospace,
                                    color = color,
                                    softWrap = false,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ToolEventsSummaryChip(events: List<ToolEvent>, onAbort: () -> Unit) {
    var showSheet by remember { mutableStateOf(false) }
    val running = events.firstOrNull { it.isRunning }
    val failedCount = events.count { it.isError }
    val label = when {
        running != null -> {
            val doneCount = events.count { !it.isRunning }
            val failSuffix = if (failedCount > 0) ", $failedCount failed" else ""
            "Running ${running.name}… ($doneCount/${events.size}$failSuffix)"
        }
        events.size == 1 -> {
            val name = events.first().name
            if (failedCount > 0) "Called $name, 1 failed" else "Used $name"
        }
        failedCount > 0 -> "Called ${events.size} tools, $failedCount failed"
        else -> "Called ${events.size} tools"
    }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Surface(
            onClick = { showSheet = true },
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (running != null) {
                    CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                } else {
                    Icon(
                        if (events.all { it.name.contains("duckduckgo") || it.name.contains("web") }) Icons.Rounded.Language else Icons.Rounded.Terminal,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                }
                Spacer(Modifier.width(8.dp))
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Medium,
                )
                Spacer(Modifier.width(4.dp))
                Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = "View tool calls", modifier = Modifier.size(16.dp))
            }
        }

        if (running != null) {
            Surface(
                onClick = onAbort,
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.errorContainer,
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        Icons.Rounded.StopCircle,
                        contentDescription = "Abort MCP",
                        modifier = Modifier.size(16.dp),
                        tint = MaterialTheme.colorScheme.onErrorContainer,
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = "Abort",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                    )
                }
            }
        }
    }

    if (showSheet) {
        ModalBottomSheet(onDismissRequest = { showSheet = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        "Tool activity (${events.size})",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                    )
                    if (running != null) {
                        FilledTonalButton(
                            onClick = {
                                onAbort()
                                showSheet = false
                            },
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = MaterialTheme.colorScheme.errorContainer,
                                contentColor = MaterialTheme.colorScheme.onErrorContainer,
                            ),
                        ) {
                            Icon(Icons.Rounded.StopCircle, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Abort")
                        }
                    }
                }
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().heightIn(max = 420.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(events, key = { it.id }) { ev ->
                        ToolEventCard(ev)
                    }
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }
}

@Composable
private fun ToolEventCard(ev: ToolEvent) {
    var expanded by remember(ev.id) { mutableStateOf(false) }
    Surface(
        onClick = { expanded = !expanded },
        shape = RoundedCornerShape(12.dp),
        color = if (ev.isError) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (ev.isRunning) {
                    CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                } else {
                    Icon(
                        if (ev.name.contains("duckduckgo") || ev.name.contains("web")) Icons.Rounded.Language else Icons.Rounded.Terminal,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                }
                Spacer(Modifier.width(8.dp))
                Text(
                    ev.name,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                Icon(
                    if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
            }
            AnimatedVisibility(visible = expanded) {
                Column(modifier = Modifier.padding(top = 6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (ev.arguments.isNotBlank()) {
                        Text(
                            "Args: ${ev.arguments}",
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace,
                        )
                    }
                    if (ev.result.isNotBlank()) {
                        Text(
                            ev.result.take(1500),
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ComposerBar(
    text: String,
    onTextChange: (String) -> Unit,
    effort: ReasoningEffort,
    credits: CreditsInfo?,
    webSearchEnabled: Boolean,
    mcpEnabled: Boolean,
    mcpToolCount: Int,
    modelSupportsImages: Boolean,
    pendingAttachments: List<AttachedItem>,
    isStreaming: Boolean,
    onRefreshCredits: () -> Unit,
    onOpenEffort: () -> Unit,
    onToggleSearch: () -> Unit,
    onToggleMcp: () -> Unit,
    onPickPhoto: () -> Unit,
    onPickFile: () -> Unit,
    onRemoveAttachment: (String) -> Unit,
    onSend: () -> Unit,
    onStop: () -> Unit,
) {
    var showAttachMenu by remember { mutableStateOf(false) }

    Surface(
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth().navigationBarsPadding().imePadding(),
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(
                    selected = effort != ReasoningEffort.OFF,
                    onClick = onOpenEffort,
                    label = { Text("Effort: ${effort.label}") },
                    leadingIcon = { Icon(Icons.Rounded.Psychology, contentDescription = null, modifier = Modifier.size(16.dp)) },
                )
                FilterChip(
                    selected = webSearchEnabled,
                    onClick = onToggleSearch,
                    label = { Text("DuckDuckGo") },
                    leadingIcon = { Icon(Icons.Rounded.Language, contentDescription = null, modifier = Modifier.size(16.dp)) },
                )
                FilterChip(
                    selected = mcpEnabled,
                    onClick = onToggleMcp,
                    label = { Text(if (mcpEnabled && mcpToolCount > 0) "Python MCP ($mcpToolCount)" else "Python MCP") },
                    leadingIcon = { Icon(Icons.Rounded.Terminal, contentDescription = null, modifier = Modifier.size(16.dp)) },
                )
                credits?.let { c ->
                    AssistChip(
                        onClick = onRefreshCredits,
                        label = {
                            Text(
                                "$${String.format("%.2f", c.remainingUsd)}",
                                color = if (c.remainingUsd < 0.5) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                            )
                        },
                        leadingIcon = { Icon(Icons.Rounded.AccountBalanceWallet, contentDescription = "Credits", modifier = Modifier.size(16.dp)) },
                    )
                }
            }

            if (pendingAttachments.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    pendingAttachments.forEach { att ->
                        InputChip(
                            selected = true,
                            onClick = { onRemoveAttachment(att.id) },
                            label = { Text(att.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            leadingIcon = {
                                Icon(
                                    if (att.isImage) Icons.Rounded.Image else Icons.Rounded.AttachFile,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                            },
                            trailingIcon = {
                                Icon(Icons.Rounded.Close, contentDescription = "Remove", modifier = Modifier.size(16.dp))
                            },
                        )
                    }
                }
            }

            if (text.startsWith("/") && !isStreaming) {
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    AssistChip(
                        onClick = { onTextChange("/learn ") },
                        label = { Text("/learn — save a skill") },
                    )
                    AssistChip(
                        onClick = { onTextChange("/compact") },
                        label = { Text("/compact — summarize chat") },
                    )
                    AssistChip(
                        onClick = { onTextChange("/rewind") },
                        label = { Text("/rewind — jump back") },
                    )
                    AssistChip(
                        onClick = { onTextChange("/pwd") },
                        label = { Text("/pwd — browse folder") },
                    )
                }
            }

            Spacer(Modifier.height(6.dp))

            Surface(
                shape = RoundedCornerShape(28.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(start = 6.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.Bottom,
                ) {
                    Box(modifier = Modifier.padding(bottom = 4.dp)) {
                        IconButton(onClick = { showAttachMenu = true }) {
                            Icon(Icons.Rounded.Add, contentDescription = "Attach file or photo")
                        }
                        DropdownMenu(
                            expanded = showAttachMenu,
                            onDismissRequest = { showAttachMenu = false },
                        ) {
                            if (modelSupportsImages) {
                                DropdownMenuItem(
                                    text = { Text("Photo / Image") },
                                    leadingIcon = { Icon(Icons.Rounded.Image, contentDescription = null) },
                                    onClick = {
                                        showAttachMenu = false
                                        onPickPhoto()
                                    },
                                )
                            } else {
                                DropdownMenuItem(
                                    text = { Text("Image (not supported by model)") },
                                    leadingIcon = { Icon(Icons.Rounded.Image, contentDescription = null) },
                                    enabled = false,
                                    onClick = {},
                                )
                            }
                            DropdownMenuItem(
                                text = { Text("Attach file") },
                                leadingIcon = { Icon(Icons.Rounded.AttachFile, contentDescription = null) },
                                onClick = {
                                    showAttachMenu = false
                                    onPickFile()
                                },
                            )
                        }
                    }

                    OutlinedTextField(
                        value = text,
                        onValueChange = onTextChange,
                        placeholder = { Text("Ask OpenUncensored…") },
                        maxLines = 5,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = Color.Transparent,
                            unfocusedBorderColor = Color.Transparent,
                            focusedContainerColor = Color.Transparent,
                            unfocusedContainerColor = Color.Transparent,
                        ),
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(4.dp))
                    val canSend = isStreaming || text.isNotBlank() || pendingAttachments.isNotEmpty()
                    Box(
                        modifier = Modifier
                            .padding(bottom = 6.dp)
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(
                                if (canSend) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.outline.copy(alpha = 0.25f),
                            )
                            .clickable(enabled = canSend) {
                                if (isStreaming) onStop() else onSend()
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            if (isStreaming) Icons.Rounded.Stop else Icons.AutoMirrored.Rounded.Send,
                            contentDescription = if (isStreaming) "Stop" else "Send",
                            tint = if (canSend) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }
        }
    }
}

private fun formatByteSize(bytes: Long): String {
    return when {
        bytes < 1024L -> "$bytes B"
        bytes < 1024L * 1024L -> "${"%.1f".format(bytes / 1024.0)} KB"
        bytes < 1024L * 1024L * 1024L -> "${"%.1f".format(bytes / (1024.0 * 1024.0))} MB"
        else -> "${"%.2f".format(bytes / (1024.0 * 1024.0 * 1024.0))} GB"
    }
}

private data class WebSource(
    val title: String,
    val url: String,
    val label: String,
)

private val ddgResultRegex = Regex("""(?m)^\d+\.\s+(.+)\r?\n\s+URL:\s+(https?://\S+)""")
private val fetchUrlArgRegex = Regex(""""url"\s*:\s*"(https?://[^"]+)"""")

private fun hostLabel(url: String): String {
    return runCatching {
        val h = Uri.parse(url).host.orEmpty().removePrefix("www.")
        h.ifBlank { url.take(28) }
    }.getOrDefault(url.take(28))
}

private fun extractWebSources(events: List<ToolEvent>): List<WebSource> {
    val seen = LinkedHashSet<String>()
    val out = mutableListOf<WebSource>()
    for (ev in events) {
        if (ev.name == "duckduckgo_search" && ev.result.isNotBlank()) {
            ddgResultRegex.findAll(ev.result).forEach { m ->
                val title = m.groupValues[1].trim()
                val url = m.groupValues[2].trim()
                if (seen.add(url)) {
                    out += WebSource(title = title, url = url, label = hostLabel(url))
                }
            }
        } else if (ev.name == "web_fetch" && ev.arguments.isNotBlank()) {
            val url = fetchUrlArgRegex.find(ev.arguments)?.groupValues?.get(1)?.trim()
            if (!url.isNullOrBlank() && seen.add(url)) {
                out += WebSource(title = url, url = url, label = hostLabel(url))
            }
        }
    }
    return out.take(12)
}

private suspend fun readImageAttachment(context: Context, uri: Uri): AttachedItem? = withContext(Dispatchers.IO) {
    runCatching {
        val name = queryDisplayName(context, uri) ?: "image.jpg"
        val mime = context.contentResolver.getType(uri) ?: "image/jpeg"
        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return@runCatching null
        if (bytes.size > 8 * 1024 * 1024) return@runCatching null
        val b64 = Base64.encodeToString(bytes, Base64.NO_WRAP)
        AttachedItem(name = name, mimeType = mime, isImage = true, imageBase64 = b64)
    }.getOrNull()
}

private suspend fun readFileAttachment(context: Context, uri: Uri, allowImage: Boolean): AttachedItem? =
    withContext(Dispatchers.IO) {
        runCatching {
            val name = queryDisplayName(context, uri) ?: "file.txt"
            val mime = context.contentResolver.getType(uri) ?: "text/plain"
            if (mime.startsWith("image/")) {
                return@runCatching if (allowImage) readImageAttachment(context, uri) else null
            }
            val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return@runCatching null
            val text = bytes.take(128 * 1024).toByteArray().toString(Charsets.UTF_8)
            AttachedItem(name = name, mimeType = mime, isImage = false, textContent = text)
        }.getOrNull()
    }

private fun queryDisplayName(context: Context, uri: Uri): String? {
    return context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
        if (cursor.moveToFirst()) cursor.getString(0) else null
    }
}

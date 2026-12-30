package com.openuncensored.chat.ui

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.openuncensored.chat.MainActivity
import com.openuncensored.chat.R
import com.openuncensored.chat.data.AppSettings
import com.openuncensored.chat.data.AttachedItem
import com.openuncensored.chat.data.ChatMessage
import com.openuncensored.chat.data.ChatSession
import com.openuncensored.chat.data.ChatStore
import com.openuncensored.chat.data.CreditsInfo
import com.openuncensored.chat.data.FALLBACK_MODELS
import com.openuncensored.chat.data.GitFileChange
import com.openuncensored.chat.data.McpToolDef
import com.openuncensored.chat.data.ModelInfo
import com.openuncensored.chat.data.ReasoningEffort
import com.openuncensored.chat.data.ToolEvent
import com.openuncensored.chat.network.McpClient
import com.openuncensored.chat.network.OpenUncensoredClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID

data class PwdSheetState(
    val isLoading: Boolean = false,
    val currentPath: String? = null,
    val listing: McpClient.PwdListing? = null,
    val error: String? = null,
)

data class ChatUiState(
    val settings: AppSettings = AppSettings(),
    val history: List<ChatSession> = emptyList(),
    val activeSession: ChatSession = ChatSession(),
    val isTemporaryChat: Boolean = false,
    val models: List<ModelInfo> = FALLBACK_MODELS,
    val credits: CreditsInfo? = null,
    val mcpTools: List<McpToolDef> = emptyList(),
    val mcpStatus: String = "Disconnected",
    val pendingAttachments: List<AttachedItem> = emptyList(),
    val isStreaming: Boolean = false,
    val errorBanner: String? = null,
    val pendingComposerText: String? = null,
    val showRewindSheet: Boolean = false,
    val pwdSheet: PwdSheetState? = null,
)

class ChatViewModel(application: Application) : AndroidViewModel(application) {
    private val store = ChatStore(application)
    private val _state = MutableStateFlow(ChatUiState())
    val state: StateFlow<ChatUiState> = _state.asStateFlow()

    private var activeJob: Job? = null
    @Volatile
    private var answerNowRequested: Boolean = false
    @Volatile
    private var toolAbortRequested: Boolean = false

    init {
        ensureNotificationChannel()
        val settings = store.loadSettings()
        val history = store.loadHistory()
        _state.value = ChatUiState(
            settings = settings,
            history = history,
            activeSession = ChatSession(modelId = settings.selectedModel),
        )
        if (settings.apiKey.isNotBlank()) {
            refreshRemoteMetadata()
        }
        if (settings.mcpEnabled) {
            refreshMcpTools()
        }
    }

    fun refreshRemoteMetadata() {
        val s = _state.value.settings
        if (s.apiKey.isBlank()) return
        viewModelScope.launch {
            val models = OpenUncensoredClient.fetchModels(s.baseUrl, s.apiKey)
            val credits = OpenUncensoredClient.fetchCredits(s.baseUrl, s.apiKey)
            _state.update { it.copy(models = models, credits = credits) }
        }
    }

    fun refreshMcpTools() {
        val s = _state.value.settings
        if (s.mcpServerUrl.isBlank()) {
            _state.update { it.copy(mcpTools = emptyList(), mcpStatus = "No URL set") }
            return
        }
        _state.update { it.copy(mcpStatus = "Connecting…") }
        viewModelScope.launch {
            val res = McpClient.connectAndListTools(s.mcpServerUrl, s.mcpBearerToken)
            if (res.ok) {
                _state.update {
                    it.copy(
                        mcpTools = res.tools,
                        mcpStatus = "Connected (${res.serverName}: ${res.tools.size} tools)",
                    )
                }
            } else {
                _state.update {
                    it.copy(
                        mcpTools = emptyList(),
                        mcpStatus = "Error: ${res.error}",
                    )
                }
            }
        }
    }

    fun updateSettings(transform: (AppSettings) -> AppSettings) {
        val next = transform(_state.value.settings)
        store.saveSettings(next)
        _state.update { it.copy(settings = next, errorBanner = null) }
        if (next.apiKey.isNotBlank()) {
            refreshRemoteMetadata()
        }
        if (next.mcpEnabled) {
            refreshMcpTools()
        }
    }

    fun selectModel(modelId: String) {
        val nextSettings = _state.value.settings.copy(selectedModel = modelId)
        store.saveSettings(nextSettings)
        _state.update {
            it.copy(
                settings = nextSettings,
                activeSession = it.activeSession.copy(modelId = modelId),
            )
        }
    }

    fun selectEffort(effort: ReasoningEffort) {
        val nextSettings = _state.value.settings.copy(reasoningEffort = effort)
        store.saveSettings(nextSettings)
        _state.update { it.copy(settings = nextSettings) }
    }

    fun toggleWebSearch() {
        val nextSettings = _state.value.settings.copy(webSearchEnabled = !_state.value.settings.webSearchEnabled)
        store.saveSettings(nextSettings)
        _state.update { it.copy(settings = nextSettings) }
    }

    fun toggleMcp() {
        val enable = !_state.value.settings.mcpEnabled
        val nextSettings = _state.value.settings.copy(mcpEnabled = enable)
        store.saveSettings(nextSettings)
        _state.update { it.copy(settings = nextSettings) }
        if (enable) refreshMcpTools()
    }

    fun startNewChat(temporary: Boolean = false) {
        stopStreaming()
        _state.update {
            it.copy(
                activeSession = ChatSession(modelId = it.settings.selectedModel),
                isTemporaryChat = temporary,
                errorBanner = null,
            )
        }
    }

    fun toggleTemporaryChat() {
        val nextTemp = !_state.value.isTemporaryChat
        startNewChat(temporary = nextTemp)
    }

    fun openSession(session: ChatSession) {
        stopStreaming()
        _state.update {
            it.copy(
                activeSession = session,
                isTemporaryChat = false,
                errorBanner = null,
            )
        }
    }

    fun deleteSession(sessionId: String) {
        val updated = _state.value.history.filterNot { it.id == sessionId }
        store.saveHistory(updated)
        _state.update { state ->
            val nextActive = if (state.activeSession.id == sessionId) {
                ChatSession(modelId = state.settings.selectedModel)
            } else {
                state.activeSession
            }
            state.copy(history = updated, activeSession = nextActive)
        }
    }

    fun clearError() {
        _state.update { it.copy(errorBanner = null) }
    }

    fun consumePendingComposerText() {
        _state.update { it.copy(pendingComposerText = null) }
    }

    fun dismissRewindSheet() {
        _state.update { it.copy(showRewindSheet = false) }
    }

    fun openPwd(targetPath: String? = null) {
        val s = _state.value.settings
        if (s.mcpServerUrl.isBlank()) {
            _state.update {
                it.copy(
                    pwdSheet = PwdSheetState(
                        isLoading = false,
                        currentPath = targetPath,
                        error = "No MCP server URL configured. Set it in Settings.",
                    ),
                )
            }
            return
        }
        _state.update { prev ->
            prev.copy(
                pwdSheet = PwdSheetState(
                    isLoading = true,
                    currentPath = targetPath ?: prev.pwdSheet?.listing?.path,
                    listing = prev.pwdSheet?.listing,
                ),
            )
        }
        viewModelScope.launch {
            val res = McpClient.listWorkingDirectory(s.mcpServerUrl, s.mcpBearerToken, targetPath)
            _state.update { prev ->
                if (prev.pwdSheet == null) {
                    prev
                } else {
                    res.fold(
                        onSuccess = { listing ->
                            prev.copy(
                                pwdSheet = PwdSheetState(
                                    isLoading = false,
                                    currentPath = listing.path,
                                    listing = listing,
                                ),
                            )
                        },
                        onFailure = { err ->
                            prev.copy(
                                pwdSheet = PwdSheetState(
                                    isLoading = false,
                                    currentPath = targetPath ?: prev.pwdSheet.listing?.path,
                                    listing = prev.pwdSheet.listing,
                                    error = err.message ?: "Failed to read working directory.",
                                ),
                            )
                        },
                    )
                }
            }
        }
    }

    fun dismissPwdSheet() {
        _state.update { it.copy(pwdSheet = null) }
    }

    fun rewindToUserMessage(userMsgId: String, restoreToComposer: Boolean = true) {
        if (_state.value.isStreaming) return
        val cur = _state.value.activeSession
        val idx = cur.messages.indexOfFirst { it.id == userMsgId && it.role == "user" }
        if (idx < 0) return
        val rewoundMsg = cur.messages[idx]
        val removedCount = cur.messages.size - idx
        val trimmedMsgs = cur.messages.subList(0, idx)
        val updated = cur.copy(messages = trimmedMsgs, updatedAt = System.currentTimeMillis())
        _state.update {
            it.copy(
                activeSession = updated,
                errorBanner = null,
                showRewindSheet = false,
                pendingComposerText = if (restoreToComposer) rewoundMsg.content else it.pendingComposerText,
                pendingAttachments = if (restoreToComposer && rewoundMsg.attachments.isNotEmpty()) rewoundMsg.attachments else it.pendingAttachments,
            )
        }
        persistIfNeeded(updated)
        Toast.makeText(
            getApplication<Application>(),
            "Rewound $removedCount message${if (removedCount == 1) "" else "s"}",
            Toast.LENGTH_SHORT,
        ).show()
    }

    fun rewindTurns(turns: Int) {
        if (_state.value.isStreaming) return
        val cur = _state.value.activeSession
        val userIndices = cur.messages.mapIndexedNotNull { idx, msg -> if (msg.role == "user") idx else null }
        if (userIndices.isEmpty()) {
            Toast.makeText(getApplication<Application>(), "Nothing to rewind yet", Toast.LENGTH_SHORT).show()
            return
        }
        val clamped = turns.coerceIn(1, userIndices.size)
        val targetIdx = userIndices[userIndices.size - clamped]
        val targetUserMsg = cur.messages[targetIdx]
        rewindToUserMessage(targetUserMsg.id, restoreToComposer = true)
    }

    fun editAndResendUserMessage(userMsgId: String, newText: String) {
        val trimmedText = newText.trim()
        if (_state.value.isStreaming) return
        val cur = _state.value.activeSession
        val idx = cur.messages.indexOfFirst { it.id == userMsgId && it.role == "user" }
        if (idx < 0) return
        val orig = cur.messages[idx]
        if (trimmedText.isEmpty() && orig.attachments.isEmpty()) return
        val trimmedMsgs = cur.messages.subList(0, idx)
        val updated = cur.copy(messages = trimmedMsgs, updatedAt = System.currentTimeMillis())
        _state.update {
            it.copy(
                activeSession = updated,
                pendingAttachments = orig.attachments,
                errorBanner = null,
            )
        }
        persistIfNeeded(updated)
        sendMessage(trimmedText)
    }

    fun addAttachment(item: AttachedItem) {
        _state.update { it.copy(pendingAttachments = it.pendingAttachments + item) }
    }

    fun removeAttachment(id: String) {
        _state.update { it.copy(pendingAttachments = it.pendingAttachments.filterNot { att -> att.id == id }) }
    }

    fun abortCurrentToolCall() {
        // Cancel only the active MCP tool call so the assistant continues answering.
        toolAbortRequested = true
        val s = _state.value.settings
        if (s.mcpEnabled) {
            McpClient.cancelActiveCalls(s.mcpServerUrl, s.mcpBearerToken)
        }
    }

    fun answerNow() {
        if (!_state.value.isStreaming) return
        answerNowRequested = true
        val s = _state.value.settings
        if (s.mcpEnabled) {
            McpClient.cancelActiveCalls(s.mcpServerUrl, s.mcpBearerToken)
        }
        OpenUncensoredClient.cancelActiveStream()
    }

    fun stopStreaming() {
        answerNowRequested = false
        toolAbortRequested = false
        OpenUncensoredClient.cancelActiveStream()
        activeJob?.cancel()
        activeJob = null
        val s = _state.value.settings
        if (s.mcpEnabled) {
            McpClient.cancelActiveCalls(s.mcpServerUrl, s.mcpBearerToken)
        }
        _state.update { state ->
            val updatedMsgs = state.activeSession.messages.map { msg ->
                if (msg.toolEvents.any { it.isRunning }) {
                    msg.copy(
                        toolEvents = msg.toolEvents.map { ev ->
                            if (ev.isRunning) {
                                ev.copy(isRunning = false, isError = true, result = "Aborted by user")
                            } else ev
                        },
                    )
                } else msg
            }
            state.copy(
                isStreaming = false,
                activeSession = state.activeSession.copy(messages = updatedMsgs),
            )
        }
        persistIfNeeded(_state.value.activeSession)
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val mgr = getApplication<Application>().getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (mgr.getNotificationChannel(NOTIF_CHANNEL_ID) == null) {
                val ch = NotificationChannel(
                    NOTIF_CHANNEL_ID,
                    "Response Ready",
                    NotificationManager.IMPORTANCE_DEFAULT,
                ).apply {
                    description = "Notifies when the assistant finishes generating a response"
                }
                mgr.createNotificationChannel(ch)
            }
        }
    }

    private fun notifyResponseComplete(replyText: String) {
        val ctx = getApplication<Application>()
        val snippet = replyText.replace(Regex("[#*`_]+"), "").trim().take(120).ifBlank { "Response is ready." }
        val openIntent = Intent(ctx, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pi = PendingIntent.getActivity(
            ctx,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notif = NotificationCompat.Builder(ctx, NOTIF_CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("OpenUncensored")
            .setContentText(snippet)
            .setStyle(NotificationCompat.BigTextStyle().bigText(snippet))
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()
        runCatching {
            NotificationManagerCompat.from(ctx).notify(NOTIF_ID, notif)
        }
    }

    fun retryAssistantMessage(assistantMsgId: String) {
        if (_state.value.isStreaming) return
        val cur = _state.value.activeSession
        val idx = cur.messages.indexOfFirst { it.id == assistantMsgId }
        if (idx <= 0) return
        val prevUser = cur.messages.subList(0, idx).lastOrNull { it.role == "user" } ?: return
        val trimmedMsgs = cur.messages.subList(0, cur.messages.indexOf(prevUser))
        val updated = cur.copy(messages = trimmedMsgs, updatedAt = System.currentTimeMillis())
        _state.update { it.copy(activeSession = updated, errorBanner = null) }
        persistIfNeeded(updated)
        sendMessage(prevUser.content)
    }

    fun submitFeedback(assistantMsgId: String, isLike: Boolean, description: String) {
        val cur = _state.value.activeSession
        val target = cur.messages.firstOrNull { it.id == assistantMsgId } ?: return
        val tag = if (isLike) "like" else "dislike"
        val updatedMsgs = cur.messages.map { m ->
            if (m.id == assistantMsgId) m.copy(feedback = tag) else m
        }
        val updatedSession = cur.copy(messages = updatedMsgs, updatedAt = System.currentTimeMillis())
        _state.update { it.copy(activeSession = updatedSession) }
        persistIfNeeded(updatedSession)

        val ctx = getApplication<Application>()
        val s = _state.value.settings
        val desc = description.trim()
        if (desc.isEmpty() || s.apiKey.isBlank()) {
            Toast.makeText(ctx, if (isLike) "Marked helpful" else "Feedback saved", Toast.LENGTH_SHORT).show()
            return
        }
        viewModelScope.launch {
            runCatching {
                OpenUncensoredClient.updatePreferencesMemory(
                    settings = s,
                    isLike = isLike,
                    assistantSnippet = target.content,
                    userFeedback = desc,
                )
            }.onSuccess { newMem ->
                val nextSettings = _state.value.settings.copy(preferencesMemory = newMem)
                store.saveSettings(nextSettings)
                _state.update { it.copy(settings = nextSettings) }
                Toast.makeText(ctx, "Saved preference to memory", Toast.LENGTH_SHORT).show()
            }.onFailure { err ->
                Toast.makeText(ctx, "Memory update failed: ${err.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun triggerCompact() {
        if (_state.value.isStreaming) return
        handleCompactCommand()
    }

    fun sendMessage(rawText: String) {
        val text = rawText.trim()
        val attachments = _state.value.pendingAttachments
        if ((text.isEmpty() && attachments.isEmpty()) || _state.value.isStreaming) return

        // Handle built-in slash commands: /learn, /compact, /rewind, and /pwd
        if (attachments.isEmpty() && (text == "/pwd" || text.startsWith("/pwd "))) {
            val arg = text.removePrefix("/pwd").trim().takeIf { it.isNotEmpty() }
            openPwd(arg)
            return
        }
        if (attachments.isEmpty() && (text == "/learn" || text.startsWith("/learn "))) {
            handleLearnCommand(text.removePrefix("/learn").trim())
            return
        }
        if (attachments.isEmpty() && (text == "/compact" || text.startsWith("/compact "))) {
            handleCompactCommand()
            return
        }
        if (attachments.isEmpty() && (text == "/rewind" || text.startsWith("/rewind "))) {
            handleRewindCommand(text.removePrefix("/rewind").trim())
            return
        }

        val currentSettings = _state.value.settings
        if (currentSettings.apiKey.isBlank()) {
            _state.update { it.copy(errorBanner = "Please add your OpenUncensored API key in Settings first.") }
            return
        }

        val userMsg = ChatMessage(role = "user", content = text, attachments = attachments)
        val assistantId = UUID.randomUUID().toString()
        val placeholderAssistant = ChatMessage(id = assistantId, role = "assistant", content = "")

        val cur = _state.value.activeSession
        val fallbackTitle = attachments.firstOrNull()?.name ?: "Attachment"
        val nextTitle = if (cur.messages.isEmpty()) (text.ifBlank { fallbackTitle }).take(42).replace('\n', ' ') else cur.title
        val updatedSession = cur.copy(
            title = nextTitle,
            modelId = currentSettings.selectedModel,
            messages = cur.messages + userMsg + placeholderAssistant,
            updatedAt = System.currentTimeMillis(),
        )

        _state.update {
            it.copy(
                activeSession = updatedSession,
                pendingAttachments = emptyList(),
                isStreaming = true,
                errorBanner = null,
            )
        }
        persistIfNeeded(updatedSession)

        val historyForApi = updatedSession.messages.dropLast(1)
        val mcpToolsSnapshot = _state.value.mcpTools
        answerNowRequested = false
        toolAbortRequested = false

        activeJob = viewModelScope.launch {
            try {
                OpenUncensoredClient.streamChatWithTools(
                    settings = currentSettings,
                    history = historyForApi,
                    mcpTools = mcpToolsSnapshot,
                    shouldAnswerNow = { answerNowRequested },
                    consumeToolAbort = {
                        val was = toolAbortRequested
                        toolAbortRequested = false
                        was
                    },
                    callbacks = OpenUncensoredClient.StreamCallbacks(
                        onTextDelta = { delta ->
                            mutateAssistant(assistantId) { msg ->
                                msg.copy(content = msg.content + delta)
                            }
                        },
                        onReasoningDelta = { delta ->
                            mutateAssistant(assistantId) { msg ->
                                msg.copy(reasoning = msg.reasoning + delta)
                            }
                        },
                        onToolStart = { id, name, args ->
                            mutateAssistant(assistantId) { msg ->
                                msg.copy(toolEvents = msg.toolEvents + ToolEvent(id = id, name = name, arguments = args, isRunning = true))
                            }
                        },
                        onToolFinish = { id, result, imagesBase64, gitChanges, isError ->
                            mutateAssistant(assistantId) { msg ->
                                msg.copy(
                                    toolEvents = msg.toolEvents.map { ev ->
                                        if (ev.id == id) {
                                            ev.copy(
                                                result = result,
                                                imagesBase64 = imagesBase64,
                                                gitChanges = gitChanges,
                                                isRunning = false,
                                                isError = isError,
                                            )
                                        } else ev
                                    },
                                )
                            }
                        },
                    ),
                )
            } catch (_: CancellationException) {
                // User stopped generation.
            } catch (e: Exception) {
                _state.update { it.copy(errorBanner = e.message ?: "Request failed") }
            } finally {
                val finalMsg = _state.value.activeSession.messages.firstOrNull { it.id == assistantId }
                val completedNormally = activeJob?.isCancelled != true && finalMsg != null && finalMsg.content.isNotBlank()
                _state.update { it.copy(isStreaming = false) }
                persistIfNeeded(_state.value.activeSession)
                refreshRemoteMetadata()
                if (completedNormally) {
                    notifyResponseComplete(finalMsg!!.content)
                }
            }
        }
    }

    private fun handleRewindCommand(arg: String) {
        val userCount = _state.value.activeSession.messages.count { it.role == "user" }
        if (userCount == 0) {
            Toast.makeText(getApplication<Application>(), "No turns to rewind yet", Toast.LENGTH_SHORT).show()
            return
        }
        if (arg.isBlank()) {
            _state.update { it.copy(showRewindSheet = true) }
            return
        }
        val n = arg.toIntOrNull()
        if (n == null || n < 1) {
            Toast.makeText(getApplication<Application>(), "Usage: /rewind or /rewind <turns>", Toast.LENGTH_SHORT).show()
            return
        }
        rewindTurns(n)
    }

    private fun handleLearnCommand(arg: String) {
        val cur = _state.value.activeSession
        val s = _state.value.settings
        if (arg.equals("clear", ignoreCase = true) || arg.isBlank()) {
            val reply = if (arg.equals("clear", ignoreCase = true)) {
                val next = s.copy(learnedSkills = emptyList())
                store.saveSettings(next)
                _state.update { it.copy(settings = next) }
                "Cleared all learned skills."
            } else if (s.learnedSkills.isEmpty()) {
                "No learned skills yet.\n\nUse `/learn <thing>` to have the assistant craft a reusable skill from your note. Use `/learn clear` to remove all."
            } else {
                buildString {
                    appendLine("### Learned Skills (${s.learnedSkills.size})")
                    s.learnedSkills.forEachIndexed { idx, skill ->
                        appendLine("${idx + 1}. $skill")
                    }
                    append("\nUse `/learn <thing>` to add another or `/learn clear` to reset.")
                }
            }
            val userMsg = ChatMessage(role = "user", content = if (arg.isBlank()) "/learn" else "/learn $arg")
            val botMsg = ChatMessage(role = "assistant", content = reply)
            val updated = cur.copy(
                messages = cur.messages + userMsg + botMsg,
                updatedAt = System.currentTimeMillis(),
            )
            _state.update { it.copy(activeSession = updated, errorBanner = null) }
            persistIfNeeded(updated)
            return
        }

        if (s.apiKey.isBlank()) {
            _state.update { it.copy(errorBanner = "Please add your OpenUncensored API key in Settings first.") }
            return
        }
        val userMsg = ChatMessage(role = "user", content = "/learn $arg")
        val assistantId = UUID.randomUUID().toString()
        val placeholder = ChatMessage(id = assistantId, role = "assistant", content = "")
        val initial = cur.copy(messages = cur.messages + userMsg + placeholder, updatedAt = System.currentTimeMillis())
        _state.update { it.copy(activeSession = initial, isStreaming = true, errorBanner = null) }
        persistIfNeeded(initial)

        activeJob = viewModelScope.launch {
            try {
                val craftedSkill = OpenUncensoredClient.createSkillFromNote(s, arg)
                val nextSkills = _state.value.settings.learnedSkills + craftedSkill
                val nextSettings = _state.value.settings.copy(learnedSkills = nextSkills)
                store.saveSettings(nextSettings)
                _state.update { it.copy(settings = nextSettings) }
                mutateAssistant(assistantId) { msg ->
                    msg.copy(content = "### Created Skill #${nextSkills.size}\n\n$craftedSkill")
                }
            } catch (_: CancellationException) {
                // cancelled
            } catch (e: Exception) {
                mutateAssistant(assistantId) { msg ->
                    msg.copy(content = "Failed to craft skill: ${e.message}")
                }
            } finally {
                _state.update { it.copy(isStreaming = false) }
                persistIfNeeded(_state.value.activeSession)
            }
        }
    }

    private fun handleCompactCommand() {
        val cur = _state.value.activeSession
        val s = _state.value.settings
        if (s.apiKey.isBlank()) {
            _state.update { it.copy(errorBanner = "Please add your OpenUncensored API key in Settings first.") }
            return
        }
        if (cur.messages.size <= 3) {
            val userMsg = ChatMessage(role = "user", content = "/compact")
            val botMsg = ChatMessage(role = "assistant", content = "Conversation is already short (${cur.messages.size} messages) — nothing to compact.")
            val updated = cur.copy(messages = cur.messages + userMsg + botMsg, updatedAt = System.currentTimeMillis())
            _state.update { it.copy(activeSession = updated) }
            persistIfNeeded(updated)
            return
        }

        val beforeCount = cur.messages.size
        val beforeChars = cur.messages.sumOf { it.content.length + it.reasoning.length }
        val toSummarize = cur.messages.dropLast(2)
        val keepTail = cur.messages.takeLast(2)
        val placeholderId = UUID.randomUUID().toString()

        _state.update { it.copy(isStreaming = true, errorBanner = null) }
        activeJob = viewModelScope.launch {
            try {
                val summary = OpenUncensoredClient.summarizeForCompact(s, toSummarize)
                val summaryMsg = ChatMessage(
                    id = placeholderId,
                    role = "assistant",
                    content = "### Compacted Context (${toSummarize.size} → 1 message)\n\n$summary",
                )
                val nextMessages = listOf(summaryMsg) + keepTail
                val afterChars = nextMessages.sumOf { it.content.length + it.reasoning.length }
                val savedPct = if (beforeChars > 0) ((beforeChars - afterChars) * 100 / beforeChars).coerceAtLeast(0) else 0
                val statusMsg = ChatMessage(
                    role = "assistant",
                    content = "Compacted **$beforeCount → ${nextMessages.size} messages** (context reduced by ~**$savedPct%**).",
                )
                val updated = cur.copy(
                    messages = nextMessages + statusMsg,
                    updatedAt = System.currentTimeMillis(),
                )
                _state.update { it.copy(activeSession = updated, isStreaming = false) }
                persistIfNeeded(updated)
            } catch (_: CancellationException) {
                _state.update { it.copy(isStreaming = false) }
            } catch (e: Exception) {
                _state.update { it.copy(isStreaming = false, errorBanner = "Compact failed: ${e.message}") }
            }
        }
    }

    private fun mutateAssistant(assistantId: String, transform: (ChatMessage) -> ChatMessage) {
        _state.update { state ->
            val nextMsgs = state.activeSession.messages.map { msg ->
                if (msg.id == assistantId) transform(msg) else msg
            }
            state.copy(
                activeSession = state.activeSession.copy(
                    messages = nextMsgs,
                    updatedAt = System.currentTimeMillis(),
                ),
            )
        }
    }

    private fun persistIfNeeded(session: ChatSession) {
        if (_state.value.isTemporaryChat || session.messages.isEmpty()) return
        val others = _state.value.history.filterNot { it.id == session.id }
        val updated = (listOf(session) + others).sortedByDescending { it.updatedAt }
        store.saveHistory(updated)
        _state.update { it.copy(history = updated) }
    }

    companion object {
        private const val NOTIF_CHANNEL_ID = "response_complete"
        private const val NOTIF_ID = 1001
    }
}

package com.openuncensored.chat.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.openuncensored.chat.data.AppSettings
import com.openuncensored.chat.data.AttachedItem
import com.openuncensored.chat.data.ChatMessage
import com.openuncensored.chat.data.ChatSession
import com.openuncensored.chat.data.ChatStore
import com.openuncensored.chat.data.CreditsInfo
import com.openuncensored.chat.data.FALLBACK_MODELS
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
)

class ChatViewModel(application: Application) : AndroidViewModel(application) {
    private val store = ChatStore(application)
    private val _state = MutableStateFlow(ChatUiState())
    val state: StateFlow<ChatUiState> = _state.asStateFlow()

    private var activeJob: Job? = null

    init {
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

    fun addAttachment(item: AttachedItem) {
        _state.update { it.copy(pendingAttachments = it.pendingAttachments + item) }
    }

    fun removeAttachment(id: String) {
        _state.update { it.copy(pendingAttachments = it.pendingAttachments.filterNot { att -> att.id == id }) }
    }

    fun stopStreaming() {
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

    fun sendMessage(rawText: String) {
        val text = rawText.trim()
        val attachments = _state.value.pendingAttachments
        if ((text.isEmpty() && attachments.isEmpty()) || _state.value.isStreaming) return

        // Handle built-in slash commands: /learn and /compact
        if (attachments.isEmpty() && (text == "/learn" || text.startsWith("/learn "))) {
            handleLearnCommand(text.removePrefix("/learn").trim())
            return
        }
        if (attachments.isEmpty() && (text == "/compact" || text.startsWith("/compact "))) {
            handleCompactCommand()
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

        activeJob = viewModelScope.launch {
            try {
                OpenUncensoredClient.streamChatWithTools(
                    settings = currentSettings,
                    history = historyForApi,
                    mcpTools = mcpToolsSnapshot,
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
                        onToolFinish = { id, result, imagesBase64, isError ->
                            mutateAssistant(assistantId) { msg ->
                                msg.copy(
                                    toolEvents = msg.toolEvents.map { ev ->
                                        if (ev.id == id) {
                                            ev.copy(
                                                result = result,
                                                imagesBase64 = imagesBase64,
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
                _state.update { it.copy(isStreaming = false) }
                persistIfNeeded(_state.value.activeSession)
                refreshRemoteMetadata()
            }
        }
    }

    private fun handleLearnCommand(arg: String) {
        val cur = _state.value.activeSession
        val s = _state.value.settings
        val reply = when {
            arg.equals("clear", ignoreCase = true) -> {
                val next = s.copy(learnedSkills = emptyList())
                store.saveSettings(next)
                _state.update { it.copy(settings = next) }
                "Cleared all learned skills."
            }
            arg.isBlank() -> {
                if (s.learnedSkills.isEmpty()) {
                    "No learned skills yet.\n\nUse `/learn <rule or note>` to teach the assistant something it will remember across all chats. Use `/learn clear` to remove all."
                } else {
                    buildString {
                        appendLine("### Learned Skills (${s.learnedSkills.size})")
                        s.learnedSkills.forEachIndexed { idx, skill ->
                            appendLine("${idx + 1}. $skill")
                        }
                        append("\nUse `/learn <note>` to add another or `/learn clear` to reset.")
                    }
                }
            }
            else -> {
                val nextSkills = s.learnedSkills + arg
                val next = s.copy(learnedSkills = nextSkills)
                store.saveSettings(next)
                _state.update { it.copy(settings = next) }
                "Saved to learned skills (#${nextSkills.size}):\n\n> $arg"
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
}

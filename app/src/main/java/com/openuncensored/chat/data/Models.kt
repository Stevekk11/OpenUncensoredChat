package com.openuncensored.chat.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import java.util.UUID

@Serializable
enum class ReasoningEffort(val apiValue: String, val label: String) {
    OFF("off", "Off"),
    LOW("low", "Low"),
    MEDIUM("medium", "Medium"),
    HIGH("high", "High"),
}

@Serializable
data class AttachedItem(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val mimeType: String,
    val isImage: Boolean,
    val imageBase64: String? = null,
    val textContent: String? = null,
)

@Serializable
data class GitFileChange(
    val repo: String = "",
    val path: String = "",
    val added: Int = 0,
    val deleted: Int = 0,
    val status: String = "M", // M = modified, A = added/untracked, D = deleted, R = renamed
    val beforeHead: String = "",
    val afterHead: String = "",
    val diff: String = "", // Optional inline unified diff snapshot (works offline & after commits)
) {
    val displayName: String get() = path.substringAfterLast('/')
    val summary: String get() = "$displayName +$added -$deleted"
}

@Serializable
data class ToolEvent(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val arguments: String,
    val result: String = "",
    val imagesBase64: List<String> = emptyList(),
    val gitChanges: List<GitFileChange> = emptyList(),
    val isRunning: Boolean = true,
    val isError: Boolean = false,
)

@Serializable
data class ChatMessage(
    val id: String = UUID.randomUUID().toString(),
    val role: String, // "user" or "assistant"
    val content: String = "",
    val reasoning: String = "",
    val attachments: List<AttachedItem> = emptyList(),
    val toolEvents: List<ToolEvent> = emptyList(),
    val feedback: String? = null, // "like" or "dislike"
    val timestamp: Long = System.currentTimeMillis(),
)

@Serializable
data class ChatSession(
    val id: String = UUID.randomUUID().toString(),
    val title: String = "New chat",
    val modelId: String = DEFAULT_MODEL_ID,
    val messages: List<ChatMessage> = emptyList(),
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
)

@Serializable
data class ModelInfo(
    val id: String,
    val name: String = id,
    val contextLength: Int? = null,
    val inputPricePerMillion: Double? = null,
    val outputPricePerMillion: Double? = null,
    val supportsImages: Boolean = true,
)

data class CreditsInfo(
    val remainingUsd: Double,
    val balanceUsd: Double,
    val pendingUsageUsd: Double,
)

data class McpToolDef(
    val name: String,
    val description: String,
    val inputSchema: JsonObject,
)

@Serializable
data class AppSettings(
    val apiKey: String = "",
    val baseUrl: String = DEFAULT_BASE_URL,
    val selectedModel: String = DEFAULT_MODEL_ID,
    val reasoningEffort: ReasoningEffort = ReasoningEffort.OFF,
    val webSearchEnabled: Boolean = true,
    val mcpEnabled: Boolean = false,
    val mcpServerUrl: String = DEFAULT_MCP_URL,
    val mcpBearerToken: String = "",
    val systemPrompt: String = "",
    val learnedSkills: List<String> = emptyList(),
    val preferencesMemory: String = "",
    val maxToolRounds: Int = 16,
)

const val DEFAULT_BASE_URL = "https://api.openuncensored.com/v1"
const val DEFAULT_MODEL_ID = "deepseek-v4.1-flash-1214-uncensored"
const val DEFAULT_MCP_URL = "http://127.0.0.1:8765/mcp"

val FALLBACK_MODELS = listOf(
    ModelInfo(
        id = "deepseek-v4.1-flash-1214-uncensored",
        name = "DeepSeek V4.1 Flash",
        contextLength = 1_000_000,
        inputPricePerMillion = 0.33,
        outputPricePerMillion = 1.32,
        supportsImages = true,
    ),
    ModelInfo(
        id = "deepseek-v4.1-flash-1214-uncensored-thinking",
        name = "DeepSeek V4.1 Flash Thinking",
        contextLength = 1_000_000,
        inputPricePerMillion = 0.33,
        outputPricePerMillion = 1.32,
        supportsImages = true,
    ),
    ModelInfo(
        id = "kimi-k3.1-pro-uncensored",
        name = "Kimi K3.1 Pro",
        contextLength = 1_000_000,
        inputPricePerMillion = 2.25,
        outputPricePerMillion = 4.50,
        supportsImages = true,
    ),
)

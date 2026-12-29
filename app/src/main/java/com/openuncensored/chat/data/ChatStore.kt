package com.openuncensored.chat.data

import android.content.Context
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

class ChatStore(context: Context) {
    private val prefs = context.getSharedPreferences("ou_chat_prefs", Context.MODE_PRIVATE)
    private val historyFile = File(context.filesDir, "chat_history.json")
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = false
    }

    fun loadSettings(): AppSettings {
        val raw = prefs.getString("settings_json", null) ?: return AppSettings()
        return runCatching { json.decodeFromString<AppSettings>(raw) }.getOrDefault(AppSettings())
    }

    fun saveSettings(settings: AppSettings) {
        prefs.edit().putString("settings_json", json.encodeToString(settings)).apply()
    }

    fun loadHistory(): List<ChatSession> {
        if (!historyFile.exists()) return emptyList()
        return runCatching {
            json.decodeFromString<List<ChatSession>>(historyFile.readText(Charsets.UTF_8))
                .sortedByDescending { it.updatedAt }
        }.getOrDefault(emptyList())
    }

    fun saveHistory(sessions: List<ChatSession>) {
        val tmp = File(historyFile.parentFile, "chat_history.json.tmp")
        tmp.writeText(json.encodeToString(sessions), Charsets.UTF_8)
        if (!tmp.renameTo(historyFile)) {
            historyFile.writeText(tmp.readText(Charsets.UTF_8), Charsets.UTF_8)
            tmp.delete()
        }
    }
}

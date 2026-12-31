package com.openuncensored.chat.network

import com.openuncensored.chat.data.AppSettings
import com.openuncensored.chat.data.GitFileChange
import com.openuncensored.chat.data.ChatMessage
import com.openuncensored.chat.data.CreditsInfo
import com.openuncensored.chat.data.FALLBACK_MODELS
import com.openuncensored.chat.data.McpToolDef
import com.openuncensored.chat.data.ModelInfo
import com.openuncensored.chat.data.ReasoningEffort
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.BufferedReader
import java.io.InputStreamReader
import java.util.concurrent.TimeUnit

object OpenUncensoredClient {
    private val json = Json { ignoreUnknownKeys = true }
    private val mediaType = "application/json; charset=utf-8".toMediaType()

    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(300, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    data class StreamCallbacks(
        val onTextDelta: (String) -> Unit,
        val onReasoningDelta: (String) -> Unit,
        val onToolStart: (id: String, name: String, args: String) -> Unit,
        val onToolFinish: (id: String, result: String, imagesBase64: List<String>, gitChanges: List<GitFileChange>, isError: Boolean) -> Unit,
    )

    private data class PendingToolCall(
        var id: String = "",
        var name: String = "",
        val args: StringBuilder = StringBuilder(),
    )

    suspend fun fetchModels(baseUrl: String, apiKey: String): List<ModelInfo> = withContext(Dispatchers.IO) {
        val cleanBase = baseUrl.trimEnd('/')
        val reqBuilder = Request.Builder().url("$cleanBase/models")
        if (apiKey.isNotBlank()) reqBuilder.header("Authorization", "Bearer ${apiKey.trim()}")
        runCatching {
            client.newCall(reqBuilder.build()).execute().use { resp ->
                if (!resp.isSuccessful) return@use FALLBACK_MODELS
                val root = json.parseToJsonElement(resp.body?.string().orEmpty()).jsonObject
                val data = root["data"]?.jsonArray ?: return@use FALLBACK_MODELS
                val parsed = data.mapNotNull { elem ->
                    val obj = runCatching { elem.jsonObject }.getOrNull() ?: return@mapNotNull null
                    val id = obj["id"]?.jsonPrimitive?.content ?: return@mapNotNull null
                    val name = obj["name"]?.jsonPrimitive?.content ?: id
                    val ctx = obj["context_length"]?.jsonPrimitive?.intOrNull
                    val pricing = obj["pricing"]?.jsonObject
                    val inPrice = pricing?.get("prompt")?.jsonPrimitive?.doubleOrNull?.let { it * 1_000_000 }
                    val outPrice = pricing?.get("completion")?.jsonPrimitive?.doubleOrNull?.let { it * 1_000_000 }
                    val modalities = obj["input_modalities"]?.jsonArray
                        ?: obj["architecture"]?.jsonObject?.get("input_modalities")?.jsonArray
                    val supportsImages = if (modalities != null) {
                        modalities.any { runCatching { it.jsonPrimitive.content.equals("image", ignoreCase = true) }.getOrDefault(false) }
                    } else {
                        id.contains("vision", ignoreCase = true)
                            || id.contains("deepseek-v4", ignoreCase = true)
                            || id.contains("kimi-k3", ignoreCase = true)
                            || id.contains("gemini", ignoreCase = true)
                            || id.contains("gpt-4o", ignoreCase = true)
                            || id.contains("claude", ignoreCase = true)
                    }
                    ModelInfo(
                        id = id,
                        name = name,
                        contextLength = ctx,
                        inputPricePerMillion = inPrice,
                        outputPricePerMillion = outPrice,
                        supportsImages = supportsImages,
                    )
                }
                parsed.ifEmpty { FALLBACK_MODELS }
            }
        }.getOrDefault(FALLBACK_MODELS)
    }

    suspend fun fetchCredits(baseUrl: String, apiKey: String): CreditsInfo? = withContext(Dispatchers.IO) {
        if (apiKey.isBlank()) return@withContext null
        val cleanBase = baseUrl.trimEnd('/')
        val req = Request.Builder()
            .url("$cleanBase/credits")
            .header("Authorization", "Bearer ${apiKey.trim()}")
            .build()
        runCatching {
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val root = json.parseToJsonElement(resp.body?.string().orEmpty()).jsonObject
                val data = root["data"]?.jsonObject ?: root
                val remaining = data["remaining_usd"]?.jsonPrimitive?.doubleOrNull ?: return@use null
                val balance = data["balance_usd"]?.jsonPrimitive?.doubleOrNull ?: remaining
                val pending = data["pending_usage_usd"]?.jsonPrimitive?.doubleOrNull ?: 0.0
                CreditsInfo(remainingUsd = remaining, balanceUsd = balance, pendingUsageUsd = pending)
            }
        }.getOrNull()
    }

    @Volatile
    private var activeStreamCall: okhttp3.Call? = null

    fun cancelActiveStream() {
        runCatching { activeStreamCall?.cancel() }
    }

    suspend fun streamChatWithTools(
        settings: AppSettings,
        history: List<ChatMessage>,
        mcpTools: List<McpToolDef>,
        shouldAnswerNow: () -> Boolean = { false },
        consumeToolAbort: () -> Boolean = { false },
        callbacks: StreamCallbacks,
    ) = withContext(Dispatchers.IO) {
        val cleanBase = settings.baseUrl.trimEnd('/')
        val toolsSchema = buildToolsArray(settings.webSearchEnabled, settings.mcpEnabled, mcpTools)
        val wireMessages = mutableListOf<JsonObject>()

        val sysPrompt = buildString {
            if (settings.systemPrompt.isNotBlank()) {
                appendLine(settings.systemPrompt.trim())
            }
            if (settings.preferencesMemory.isNotBlank()) {
                appendLine("<user_preferences>")
                appendLine(settings.preferencesMemory.trim())
                appendLine("</user_preferences>")
            }
            if (settings.learnedSkills.isNotEmpty()) {
                appendLine("<learned_skills>")
                settings.learnedSkills.forEachIndexed { i, skill ->
                    appendLine("${i + 1}. $skill")
                }
                appendLine("</learned_skills>")
            }
            if (settings.webSearchEnabled) {
                appendLine("You have access to `duckduckgo_search` and `web_fetch` tools for live web lookup.")
            }
            if (settings.mcpEnabled && mcpTools.isNotEmpty()) {
                appendLine(
                    """
                    You have access to Python MCP server tools: ${mcpTools.joinToString(", ") { "mcp_${it.name}" }}.

                    <skill name="termux-python">
                    Environment: The Python MCP server usually runs inside Termux on Android (ARM64).
                    1. Package installation (CRITICAL):
                       - NEVER run `pip install` for native/compiled scientific packages such as `numpy`, `scipy`, `matplotlib`, `pandas`, `pillow`, `lxml`, `cryptography`, or `scikit-learn`. PyPI does not ship Termux ARM64 wheels, so `pip` will try to compile CMake/Ninja/C++/Fortran from source and time out.
                       - Always check if a package is already available first (`import ...`).
                       - If a compiled package is missing, install Termux's prebuilt binary via `pkg` in `mcp_run_shell`:
                         `pkg install -y tur-repo` (if needed for `python-scipy` / `python-pandas` / `matplotlib`)
                         `pkg install -y python-numpy python-scipy matplotlib python-pandas python-pillow`
                       - Only use `pip install` for pure-Python packages (no C/C++/Rust/Fortran extensions).
                    2. Graphics & plotting:
                       - `MPLBACKEND=Agg` is pre-configured. Any open `matplotlib.pyplot` figures created in `mcp_run_python` are automatically captured as high-DPI PNGs and displayed inline to the user.
                       - Do NOT call `plt.show()` (it triggers a harmless Agg warning) and do NOT save to disk or reopen with PIL just to display a chart.
                    3. Shell commands & paths:
                       - `/tmp` does NOT exist on Termux/Android. Always use `${'$'}TMPDIR` (or `tempfile.gettempdir()` in Python) for temporary files and logs.
                       - Keep `mcp_run_shell` commands fast and non-interactive (always pass `-y` to `pkg`/`apt`).
                       - Prefer `mcp_run_python` over `mcp_run_shell` for math, data analysis, and plotting.
                    </skill>

                    <skill name="git-and-gh">
                    Use `git` and the GitHub CLI (`gh`) via `mcp_run_shell` when working with repositories or GitHub.
                    1. Availability & installation:
                       - Check first if they are installed: `command -v git gh`.
                       - If either is missing, install it non-interactively in Termux:
                         `pkg install -y git` (for `git`) and/or `pkg install -y gh` (for `gh`).
                    2. Authentication & checks:
                       - Check `gh auth status` if a GitHub command fails with auth errors. If not logged in, tell the user to run `gh auth login` directly in Termux (do NOT attempt interactive login via `mcp_run_shell`). Never print, log, or commit tokens or `.env`/secret files.
                       - Set `GIT_TERMINAL_PROMPT=0` and `GH_PROMPT_DISABLED=1` when running non-interactive commands so they fail fast instead of hanging for input.
                    3. Using `gh` non-interactively:
                       - Always pass explicit flags (no interactive prompts): e.g. `gh repo view owner/repo`, `gh issue list --repo owner/repo --limit 20`, `gh pr list --repo owner/repo`, `gh run list --repo owner/repo --limit 10`, `gh run view <id> --log-failed`.
                       - For structured output use `--json field1,field2` (e.g. `gh repo list --json name,url,isPrivate`).
                       - Use `gh api <endpoint>` for REST queries not covered by subcommands (always pass `--paginate` only when needed).
                    4. Using `git` cleanly on Termux:
                       - Keep repos under `${'$'}HOME` (avoid `/sdcard` for `.git` directories due to Android filesystem permissions).
                       - Use `git clone --depth 1 <url>` when you only need the latest snapshot to save storage and time.
                       - Always inspect `git status` and `git diff` before staging/committing; never force-push or rewrite remote history unless the user explicitly asks.
                       - Use explicit commit messages (`git commit -m "..."`) and avoid interactive commands (`git rebase -i`, `git add -p`, pagers — pass `--no-pager`, e.g. `git --no-pager log -n 10 --oneline`).
                    </skill>

                    <skill name="node-js-npm">
                    Use `mcp_run_js` for JavaScript/TypeScript execution, `npm`, `npx`, and web frameworks (React, Vite, Next.js, Tailwind, Vitest, etc.) in Termux.
                    1. Availability & installation:
                       - If `mcp_run_js` reports `node`/`npm`/`npx` is missing, install Node.js in Termux via `mcp_run_shell`: `pkg install -y nodejs-lts` (or `pkg install -y nodejs`).
                    2. Modes of `mcp_run_js`:
                       - `mode="eval"` with `code`: run inline JS directly via `node` (set `esm=true` for ES module `import` syntax).
                       - `mode="npm"` with `command`: run npm subcommands (e.g. `install`, `run build`, `test`, `init -y`).
                       - `mode="npx"` with `command`: runs `npx --yes <command>` non-interactively (e.g. `create-vite@latest my-app --template react-ts`, `tsx script.ts`, `tsc --noEmit`).
                       - `mode="command"` with `command`: run any project/framework CLI (`vite build`, `vitest run`, `eslint .`, etc.).
                       - Always pass `cwd` pointing to the project directory (keep git projects under `${'$'}HOME`, not `~/.mcp_artifacts`).
                    3. Non-interactive & Termux tips:
                       - `CI=true` and `npm_config_yes=true` are pre-set automatically.
                       - NEVER start long-lived dev servers (`npm run dev`, `vite`, `next dev`) without a bounded timeout — prefer one-shot commands (`npm run build`, `vitest run`, `tsc --noEmit`).
                       - If a native addon fails to compile on Termux ARM64, prefer pure-JS/WASM alternatives or pass `--ignore-scripts` only when safe.
                    </skill>
                    """.trimIndent(),
                )
            }
        }.trim()

        if (sysPrompt.isNotEmpty()) {
            wireMessages += buildJsonObject {
                put("role", "system")
                put("content", sysPrompt)
            }
        }

        for (msg in history) {
            if (msg.content.isBlank() && msg.attachments.isEmpty() && msg.role == "assistant") continue
            if (msg.role == "user" && msg.attachments.isNotEmpty()) {
                val hasImage = msg.attachments.any { it.isImage && !it.imageBase64.isNullOrBlank() }
                val textBody = buildString {
                    if (msg.content.isNotBlank()) appendLine(msg.content)
                    msg.attachments.filter { !it.isImage && !it.textContent.isNullOrBlank() }.forEach { file ->
                        appendLine("\n<file name=\"${file.name}\">")
                        appendLine(file.textContent)
                        appendLine("</file>")
                    }
                }.trim()
                if (hasImage) {
                    wireMessages += buildJsonObject {
                        put("role", "user")
                        put("content", buildJsonArray {
                            if (textBody.isNotBlank()) {
                                add(buildJsonObject {
                                    put("type", "text")
                                    put("text", textBody)
                                })
                            }
                            msg.attachments.filter { it.isImage && !it.imageBase64.isNullOrBlank() }.forEach { img ->
                                add(buildJsonObject {
                                    put("type", "image_url")
                                    put("image_url", buildJsonObject {
                                        put("url", "data:${img.mimeType};base64,${img.imageBase64}")
                                    })
                                })
                            }
                        })
                    }
                } else {
                    wireMessages += buildJsonObject {
                        put("role", "user")
                        put("content", textBody.ifBlank { msg.content })
                    }
                }
            } else {
                wireMessages += buildJsonObject {
                    put("role", msg.role)
                    put("content", msg.content)
                }
            }
        }

        val maxToolRounds = settings.maxToolRounds.coerceIn(5, 100)
        var didAnswerNow = false
        var round = 0
        while (round <= maxToolRounds) {
            currentCoroutineContext().ensureActive()
            val forceAnswerNow = shouldAnswerNow()
            val isFinalWrapUp = (round == maxToolRounds) || forceAnswerNow
            if (forceAnswerNow) didAnswerNow = true
            if (isFinalWrapUp) {
                wireMessages += buildJsonObject {
                    put("role", "system")
                    put(
                        "content",
                        if (forceAnswerNow) {
                            "Skip any further thinking and do not call any more tools. Answer the user directly and clearly right now using everything gathered so far."
                        } else {
                            "You have reached the tool-call step limit ($maxToolRounds) for this turn. Do not request any more tools. Provide a clear, concise final answer summarizing what you accomplished and any remaining steps."
                        },
                    )
                }
            }
            val payload = buildJsonObject {
                put("model", settings.selectedModel)
                put("stream", true)
                put("messages", JsonArray(wireMessages))
                if (!isFinalWrapUp && toolsSchema.isNotEmpty()) {
                    put("tools", toolsSchema)
                    put("tool_choice", "auto")
                }
                if (forceAnswerNow || settings.reasoningEffort == ReasoningEffort.OFF) {
                    put("thinking", buildJsonObject { put("type", "disabled") })
                } else {
                    put("thinking", buildJsonObject { put("type", "enabled") })
                    put("reasoning_effort", settings.reasoningEffort.apiValue)
                }
            }

            val req = Request.Builder()
                .url("$cleanBase/chat/completions")
                .header("Authorization", "Bearer ${settings.apiKey.trim()}")
                .header("Accept", "text/event-stream")
                .post(payload.toString().toRequestBody(mediaType))
                .build()

            val assistantText = StringBuilder()
            val pendingTools = linkedMapOf<Int, PendingToolCall>()

            val call = client.newCall(req)
            activeStreamCall = call
            try {
                call.execute().use { resp ->
                    if (!resp.isSuccessful) {
                        val errBody = resp.body?.string().orEmpty().take(500)
                        throw IllegalStateException("API error (HTTP ${resp.code}): $errBody")
                    }
                    val stream = resp.body?.byteStream()
                        ?: throw IllegalStateException("Empty response stream")
                    BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { reader ->
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            if (!didAnswerNow && shouldAnswerNow()) {
                                break
                            }
                            val line = reader.readLine() ?: break
                            if (!line.startsWith("data:")) continue
                            val data = line.removePrefix("data:").trim()
                            if (data.isEmpty() || data == "[DONE]") break
                            val root = runCatching { json.parseToJsonElement(data).jsonObject }.getOrNull() ?: continue
                            val choice = root["choices"]?.jsonArray?.firstOrNull()?.jsonObject ?: continue
                            val delta = choice["delta"]?.jsonObject ?: continue

                            val reasoning = delta["reasoning_content"]?.jsonPrimitive?.content
                                ?: delta["reasoning"]?.jsonPrimitive?.content
                            if (!reasoning.isNullOrEmpty() && !forceAnswerNow) {
                                callbacks.onReasoningDelta(reasoning)
                            }

                            val content = delta["content"]?.jsonPrimitive?.content
                            if (!content.isNullOrEmpty()) {
                                assistantText.append(content)
                                callbacks.onTextDelta(content)
                            }

                            val toolCalls = delta["tool_calls"]?.jsonArray
                            if (toolCalls != null && !isFinalWrapUp) {
                                for (tcElem in toolCalls) {
                                    val tc = runCatching { tcElem.jsonObject }.getOrNull() ?: continue
                                    val idx = tc["index"]?.jsonPrimitive?.intOrNull ?: 0
                                    val entry = pendingTools.getOrPut(idx) { PendingToolCall() }
                                    tc["id"]?.jsonPrimitive?.content?.takeIf { it.isNotEmpty() }?.let { entry.id = it }
                                    val fn = tc["function"]?.jsonObject
                                    fn?.get("name")?.jsonPrimitive?.content?.takeIf { it.isNotEmpty() }?.let { entry.name = it }
                                    fn?.get("arguments")?.jsonPrimitive?.content?.let { entry.args.append(it) }
                                }
                            }
                        }
                    }
                }
            } catch (e: java.io.IOException) {
                if (!didAnswerNow && shouldAnswerNow()) {
                    // User pressed "Answer now" while streaming/thinking; immediately jump to wrap-up turn.
                    round = maxToolRounds
                    continue
                }
                throw e
            } finally {
                if (activeStreamCall === call) {
                    activeStreamCall = null
                }
            }

            if (!didAnswerNow && shouldAnswerNow()) {
                round = maxToolRounds
                continue
            }

            if (pendingTools.isEmpty() || isFinalWrapUp) {
                return@withContext
            }

            val completedCalls = pendingTools.values.mapIndexed { idx, callItem ->
                val callId = callItem.id.ifBlank { "call_${round}_$idx" }
                Triple(callId, callItem.name, callItem.args.toString())
            }

            wireMessages += buildJsonObject {
                put("role", "assistant")
                if (assistantText.isNotEmpty()) put("content", assistantText.toString())
                put("tool_calls", buildJsonArray {
                    for ((callId, name, args) in completedCalls) {
                        add(buildJsonObject {
                            put("id", callId)
                            put("type", "function")
                            put("function", buildJsonObject {
                                put("name", name)
                                put("arguments", args.ifBlank { "{}" })
                            })
                        })
                    }
                })
            }

            for ((callId, name, args) in completedCalls) {
                currentCoroutineContext().ensureActive()
                if (!didAnswerNow && shouldAnswerNow()) {
                    callbacks.onToolStart(callId, name, args)
                    callbacks.onToolFinish(callId, "Skipped (Answer now)", emptyList(), emptyList(), true)
                    wireMessages += buildJsonObject {
                        put("role", "tool")
                        put("tool_call_id", callId)
                        put("content", "[Skipped because user requested an immediate answer.]")
                    }
                    continue
                }
                callbacks.onToolStart(callId, name, args)
                val rawRes = executeTool(name, args, settings)
                val wasToolAborted = consumeToolAbort()
                val res = if (wasToolAborted) {
                    McpClient.CallResult(
                        text = "[Tool call was aborted by the user. Do NOT retry this same command; continue answering using what you already have or choose a different approach.]",
                        isError = true,
                    )
                } else {
                    rawRes
                }
                callbacks.onToolFinish(
                    callId,
                    if (wasToolAborted) "Aborted by user" else res.text,
                    res.imagesBase64,
                    if (wasToolAborted) emptyList() else res.gitChanges,
                    res.isError,
                )
                wireMessages += buildJsonObject {
                    put("role", "tool")
                    put("tool_call_id", callId)
                    put("content", res.text)
                }
            }
            round++
        }
    }

    suspend fun createSkillFromNote(
        settings: AppSettings,
        userNote: String,
    ): String = withContext(Dispatchers.IO) {
        val cleanBase = settings.baseUrl.trimEnd('/')
        val payload = buildJsonObject {
            put("model", settings.selectedModel)
            put("stream", false)
            put("thinking", buildJsonObject { put("type", "disabled") })
            put("messages", buildJsonArray {
                add(buildJsonObject {
                    put("role", "system")
                    put("content", "You convert a user's rough note into a concise, reusable AI skill instruction. Output ONLY the finished skill (no preamble) in this format:\n**<Short Skill Title>**: <1-3 crisp, actionable rules the assistant must follow in future conversations>.")
                })
                add(buildJsonObject {
                    put("role", "user")
                    put("content", "Create a reusable skill from this note:\n$userNote")
                })
            })
        }
        val req = Request.Builder()
            .url("$cleanBase/chat/completions")
            .header("Authorization", "Bearer ${settings.apiKey.trim()}")
            .post(payload.toString().toRequestBody(mediaType))
            .build()
        client.newCall(req).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw IllegalStateException("Skill creation failed (HTTP ${resp.code}): ${raw.take(200)}")
            }
            val root = json.parseToJsonElement(raw).jsonObject
            root["choices"]?.jsonArray?.firstOrNull()?.jsonObject
                ?.get("message")?.jsonObject
                ?.get("content")?.jsonPrimitive?.content
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?: error("Empty skill returned.")
        }
    }

    suspend fun updatePreferencesMemory(
        settings: AppSettings,
        isLike: Boolean,
        assistantSnippet: String,
        userFeedback: String,
    ): String = withContext(Dispatchers.IO) {
        val cleanBase = settings.baseUrl.trimEnd('/')
        val sentiment = if (isLike) "LIKED" else "DISLIKED"
        val prompt = buildString {
            appendLine("Current user preference memory:")
            appendLine(settings.preferencesMemory.ifBlank { "(empty)" })
            appendLine()
            appendLine("New feedback: User $sentiment a response.")
            appendLine("User's explanation: $userFeedback")
            appendLine("Assistant snippet: ${assistantSnippet.take(700)}")
            appendLine()
            append("Rewrite the complete updated preference memory as concise bullet points under two sections: 'Likes:' and 'Dislikes:'. Keep only durable, helpful preferences. Output ONLY the updated memory text.")
        }
        val payload = buildJsonObject {
            put("model", settings.selectedModel)
            put("stream", false)
            put("thinking", buildJsonObject { put("type", "disabled") })
            put("messages", buildJsonArray {
                add(buildJsonObject {
                    put("role", "system")
                    put("content", "You maintain a compact memory summary of what the user likes and dislikes in AI responses.")
                })
                add(buildJsonObject {
                    put("role", "user")
                    put("content", prompt)
                })
            })
        }
        val req = Request.Builder()
            .url("$cleanBase/chat/completions")
            .header("Authorization", "Bearer ${settings.apiKey.trim()}")
            .post(payload.toString().toRequestBody(mediaType))
            .build()
        client.newCall(req).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw IllegalStateException("Memory update failed (HTTP ${resp.code}): ${raw.take(200)}")
            }
            val root = json.parseToJsonElement(raw).jsonObject
            root["choices"]?.jsonArray?.firstOrNull()?.jsonObject
                ?.get("message")?.jsonObject
                ?.get("content")?.jsonPrimitive?.content
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?: error("Empty memory summary returned.")
        }
    }

    suspend fun summarizeForCompact(
        settings: AppSettings,
        messages: List<ChatMessage>,
    ): String = withContext(Dispatchers.IO) {
        val cleanBase = settings.baseUrl.trimEnd('/')
        val transcript = buildString {
            for (m in messages) {
                val roleLabel = m.role.uppercase()
                appendLine("[$roleLabel]: ${m.content.take(2500)}")
                if (m.toolEvents.isNotEmpty()) {
                    appendLine("  Tools used: ${m.toolEvents.joinToString(", ") { "${it.name}${if (it.isError) " (err)" else ""}" }}")
                }
            }
        }.take(24_000)

        val payload = buildJsonObject {
            put("model", settings.selectedModel)
            put("stream", false)
            put("thinking", buildJsonObject { put("type", "disabled") })
            put("messages", buildJsonArray {
                add(buildJsonObject {
                    put("role", "system")
                    put("content", "Summarize this conversation compactly so future turns retain every key fact, file path, URL, tool outcome, code decision, and open question. Use concise bullet points.")
                })
                add(buildJsonObject {
                    put("role", "user")
                    put("content", transcript)
                })
            })
        }

        val req = Request.Builder()
            .url("$cleanBase/chat/completions")
            .header("Authorization", "Bearer ${settings.apiKey.trim()}")
            .post(payload.toString().toRequestBody(mediaType))
            .build()

        client.newCall(req).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw IllegalStateException("Compact failed (HTTP ${resp.code}): ${raw.take(200)}")
            }
            val root = json.parseToJsonElement(raw).jsonObject
            root["choices"]?.jsonArray?.firstOrNull()?.jsonObject
                ?.get("message")?.jsonObject
                ?.get("content")?.jsonPrimitive?.content
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?: error("Empty summary returned.")
        }
    }

    private suspend fun executeTool(
        name: String,
        argsJson: String,
        settings: AppSettings,
    ): McpClient.CallResult {
        val args = runCatching { json.parseToJsonElement(argsJson.ifBlank { "{}" }).jsonObject }
            .getOrElse { buildJsonObject {} }

        return when {
            name == "duckduckgo_search" -> {
                val query = args["query"]?.jsonPrimitive?.content.orEmpty()
                val max = args["max_results"]?.jsonPrimitive?.intOrNull ?: 6
                McpClient.CallResult(text = DuckDuckGoSearch.search(query, max))
            }
            name == "web_fetch" -> {
                val url = args["url"]?.jsonPrimitive?.content.orEmpty()
                McpClient.CallResult(text = DuckDuckGoSearch.fetchPage(url))
            }
            name.startsWith("mcp_") -> {
                val rawName = name.removePrefix("mcp_")
                McpClient.callTool(settings.mcpServerUrl, settings.mcpBearerToken, rawName, argsJson)
            }
            else -> McpClient.CallResult(text = "Unknown tool: $name", isError = true)
        }
    }

    private fun buildToolsArray(
        webSearchEnabled: Boolean,
        mcpEnabled: Boolean,
        mcpTools: List<McpToolDef>,
    ): JsonArray = buildJsonArray {
        if (webSearchEnabled) {
            add(buildJsonObject {
                put("type", "function")
                put("function", buildJsonObject {
                    put("name", "duckduckgo_search")
                    put("description", "Search the live web using DuckDuckGo and return titles, URLs, and snippets.")
                    put("parameters", buildJsonObject {
                        put("type", "object")
                        put("properties", buildJsonObject {
                            put("query", buildJsonObject {
                                put("type", "string")
                                put("description", "Search query")
                            })
                            put("max_results", buildJsonObject {
                                put("type", "integer")
                                put("description", "Maximum number of results (1-10, default 6)")
                            })
                        })
                        put("required", buildJsonArray { add(JsonPrimitive("query")) })
                    })
                })
            })
            add(buildJsonObject {
                put("type", "function")
                put("function", buildJsonObject {
                    put("name", "web_fetch")
                    put("description", "Fetch and extract readable text from an http(s) URL.")
                    put("parameters", buildJsonObject {
                        put("type", "object")
                        put("properties", buildJsonObject {
                            put("url", buildJsonObject {
                                put("type", "string")
                                put("description", "Target URL")
                            })
                        })
                        put("required", buildJsonArray { add(JsonPrimitive("url")) })
                    })
                })
            })
        }
        if (mcpEnabled) {
            for (tool in mcpTools) {
                add(buildJsonObject {
                    put("type", "function")
                    put("function", buildJsonObject {
                        put("name", "mcp_${tool.name}")
                        put("description", tool.description.ifBlank { "Python MCP tool ${tool.name}" })
                        put("parameters", tool.inputSchema)
                    })
                })
            }
        }
    }
}

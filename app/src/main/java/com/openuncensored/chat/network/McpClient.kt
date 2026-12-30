package com.openuncensored.chat.network

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.openuncensored.chat.data.GitFileChange
import com.openuncensored.chat.data.McpToolDef
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

object McpClient {
    private val json = Json { ignoreUnknownKeys = true }
    private val mediaType = "application/json; charset=utf-8".toMediaType()
    private val rpcId = AtomicInteger(1)

    private val handshakeClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .build()

    private val toolCallClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(900, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .callTimeout(0, TimeUnit.SECONDS)
        .build()

    data class ConnectionResult(
        val ok: Boolean,
        val serverName: String = "",
        val tools: List<McpToolDef> = emptyList(),
        val error: String? = null,
    )

    data class CallResult(
        val text: String,
        val imagesBase64: List<String> = emptyList(),
        val gitChanges: List<GitFileChange> = emptyList(),
        val isError: Boolean = false,
    )

    data class DirEntry(
        val name: String,
        val isDir: Boolean,
        val sizeBytes: Long,
    )

    data class PwdListing(
        val path: String,
        val entries: List<DirEntry>,
    )

    suspend fun listWorkingDirectory(
        serverUrl: String,
        bearerToken: String,
        targetPath: String? = null,
    ): Result<PwdListing> = withContext(Dispatchers.IO) {
        runCatching {
            val url = serverUrl.trim()
            if (url.isEmpty()) error("MCP server URL is empty.")
            val pathExpr = if (targetPath.isNullOrBlank()) {
                "os.getcwd()"
            } else {
                val escaped = targetPath
                    .replace("\\", "\\\\")
                    .replace("\"", "\\\"")
                "os.path.abspath(os.path.expanduser(\"$escaped\"))"
            }
            val pyCode = buildString {
                appendLine("import json, os")
                appendLine("target = $pathExpr")
                appendLine("items = []")
                appendLine("with os.scandir(target) as it:")
                appendLine("    for e in it:")
                appendLine("        try:")
                appendLine("            is_dir = e.is_dir(follow_symlinks=True)")
                appendLine("            sz = 0 if is_dir else e.stat(follow_symlinks=True).st_size")
                appendLine("        except Exception:")
                appendLine("            is_dir = False")
                appendLine("            sz = 0")
                appendLine("        items.append({'name': e.name, 'isDir': is_dir, 'sizeBytes': int(sz)})")
                appendLine("items.sort(key=lambda x: (not x['isDir'], x['name'].lower()))")
                appendLine("print(json.dumps({'path': target, 'entries': items}))")
            }
            val payload = buildJsonObject {
                put("jsonrpc", "2.0")
                put("id", rpcId.getAndIncrement())
                put("method", "tools/call")
                put("params", buildJsonObject {
                    put("name", "run_python")
                    put("arguments", buildJsonObject {
                        put("code", pyCode)
                    })
                })
            }
            val resp = postRpc(url, bearerToken, payload, longRunning = false)
            val errObj = resp["error"]?.jsonObject
            if (errObj != null) {
                error(errObj["message"]?.jsonPrimitive?.content ?: errObj.toString())
            }
            val resultObj = resp["result"]?.jsonObject ?: error("Empty MCP response")
            val isError = resultObj["isError"]?.jsonPrimitive?.content == "true"
            val text = resultObj["content"]?.jsonArray
                ?.mapNotNull { runCatching { it.jsonObject["text"]?.jsonPrimitive?.content }.getOrNull() }
                ?.joinToString("\n")
                ?.trim()
                .orEmpty()
            if (isError) error(text.ifBlank { "Directory listing failed" })
            val jsonLine = text.lines().lastOrNull { it.trimStart().startsWith("{") }
                ?: error(text.ifBlank { "No directory output returned" })
            val obj = json.parseToJsonElement(jsonLine).jsonObject
            val path = obj["path"]?.jsonPrimitive?.content ?: targetPath.orEmpty()
            val entries = obj["entries"]?.jsonArray.orEmpty().mapNotNull { elem ->
                val o = runCatching { elem.jsonObject }.getOrNull() ?: return@mapNotNull null
                val name = o["name"]?.jsonPrimitive?.content ?: return@mapNotNull null
                val isDir = o["isDir"]?.jsonPrimitive?.content == "true"
                val size = o["sizeBytes"]?.jsonPrimitive?.longOrNull ?: 0L
                DirEntry(name = name, isDir = isDir, sizeBytes = size)
            }
            PwdListing(path = path, entries = entries)
        }
    }

    suspend fun connectAndListTools(serverUrl: String, bearerToken: String): ConnectionResult =
        withContext(Dispatchers.IO) {
            val url = serverUrl.trim()
            if (url.isEmpty()) {
                return@withContext ConnectionResult(ok = false, error = "MCP server URL is empty.")
            }
            try {
                val initPayload = buildJsonObject {
                    put("jsonrpc", "2.0")
                    put("id", rpcId.getAndIncrement())
                    put("method", "initialize")
                    put("params", buildJsonObject {
                        put("protocolVersion", "2024-11-05")
                        put("capabilities", buildJsonObject {})
                        put("clientInfo", buildJsonObject {
                            put("name", "OpenUncensoredChat")
                            put("version", "1.0.0")
                        })
                    })
                }
                val initResp = postRpc(url, bearerToken, initPayload)
                val serverName = initResp["result"]?.jsonObject
                    ?.get("serverInfo")?.jsonObject
                    ?.get("name")?.jsonPrimitive?.content ?: "python-mcp"

                val listPayload = buildJsonObject {
                    put("jsonrpc", "2.0")
                    put("id", rpcId.getAndIncrement())
                    put("method", "tools/list")
                    put("params", buildJsonObject {})
                }
                val listResp = postRpc(url, bearerToken, listPayload)
                val toolsArr = listResp["result"]?.jsonObject?.get("tools")?.jsonArray.orEmpty()
                val tools = toolsArr.mapNotNull { elem ->
                    val obj = runCatching { elem.jsonObject }.getOrNull() ?: return@mapNotNull null
                    val name = obj["name"]?.jsonPrimitive?.content ?: return@mapNotNull null
                    val desc = obj["description"]?.jsonPrimitive?.content ?: ""
                    val schema = obj["inputSchema"]?.jsonObject ?: buildJsonObject {
                        put("type", "object")
                        put("properties", buildJsonObject {})
                    }
                    McpToolDef(name = name, description = desc, inputSchema = schema)
                }
                ConnectionResult(ok = true, serverName = serverName, tools = tools)
            } catch (e: Exception) {
                ConnectionResult(ok = false, error = e.message ?: "MCP connection failed")
            }
        }

    fun cancelActiveCalls(serverUrl: String, bearerToken: String) {
        // Immediately abort any blocked OkHttp tool call on the Android side.
        toolCallClient.dispatcher.cancelAll()
        // Best-effort notify the Termux MCP server to kill any running subprocess tree.
        val url = serverUrl.trim()
        if (url.isEmpty()) return
        val payload = buildJsonObject {
            put("jsonrpc", "2.0")
            put("method", "notifications/cancelled")
            put("params", buildJsonObject {})
        }
        val reqBuilder = Request.Builder()
            .url(url)
            .post(payload.toString().toRequestBody(mediaType))
        if (bearerToken.isNotBlank()) {
            reqBuilder.header("Authorization", "Bearer ${bearerToken.trim()}")
        }
        handshakeClient.newCall(reqBuilder.build()).enqueue(object : okhttp3.Callback {
            override fun onFailure(call: okhttp3.Call, e: java.io.IOException) = Unit
            override fun onResponse(call: okhttp3.Call, response: okhttp3.Response) {
                response.close()
            }
        })
    }

    private fun serverBaseUrl(serverUrl: String): String {
        val trimmed = serverUrl.trim().trimEnd('/')
        return if (trimmed.endsWith("/mcp")) trimmed.removeSuffix("/mcp") else trimmed
    }

    suspend fun cleanArtifacts(serverUrl: String, bearerToken: String): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val base = serverBaseUrl(serverUrl)
            if (base.isEmpty()) error("MCP server URL is empty.")
            val reqBuilder = Request.Builder()
                .url("$base/artifacts/clean")
                .post("{}".toRequestBody(mediaType))
            if (bearerToken.isNotBlank()) {
                reqBuilder.header("Authorization", "Bearer ${bearerToken.trim()}")
            }
            handshakeClient.newCall(reqBuilder.build()).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) error("HTTP ${resp.code}: ${raw.take(180)}")
                val obj = json.parseToJsonElement(raw).jsonObject
                val removed = obj["removed_files"]?.jsonPrimitive?.intOrNull ?: 0
                val freed = obj["freed_bytes"]?.jsonPrimitive?.longOrNull ?: 0L
                val mb = freed / (1024.0 * 1024.0)
                "Cleaned $removed file(s), freed ${"%.2f".format(mb)} MB (+ temp caches)"
            }
        }
    }

    suspend fun downloadAllArtifacts(
        context: Context,
        serverUrl: String,
        bearerToken: String,
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val base = serverBaseUrl(serverUrl)
            if (base.isEmpty()) error("MCP server URL is empty.")
            val reqBuilder = Request.Builder()
                .url("$base/artifacts/download")
                .get()
            if (bearerToken.isNotBlank()) {
                reqBuilder.header("Authorization", "Bearer ${bearerToken.trim()}")
            }
            toolCallClient.newCall(reqBuilder.build()).execute().use { resp ->
                if (resp.code == 404) error("No MCP artifacts to download.")
                if (!resp.isSuccessful) {
                    val errText = resp.body?.string().orEmpty().take(180)
                    error("HTTP ${resp.code}: $errText")
                }
                val bytes = resp.body?.bytes() ?: error("Empty archive response.")
                val filename = "mcp_artifacts_${System.currentTimeMillis()}.zip"
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, filename)
                    put(MediaStore.Downloads.MIME_TYPE, "application/zip")
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/OpenUncensoredChat")
                        put(MediaStore.Downloads.IS_PENDING, 1)
                    }
                }
                val resolver = context.contentResolver
                val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    ?: error("Could not create download entry.")
                resolver.openOutputStream(uri)?.use { it.write(bytes) }
                    ?: error("Could not write download file.")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    values.clear()
                    values.put(MediaStore.Downloads.IS_PENDING, 0)
                    resolver.update(uri, values, null, null)
                }
                val kb = bytes.size / 1024.0
                "Saved $filename (${"%.1f".format(kb)} KB) to Downloads/OpenUncensoredChat"
            }
        }
    }

    suspend fun callTool(
        serverUrl: String,
        bearerToken: String,
        toolName: String,
        argumentsJson: String,
    ): CallResult = withContext(Dispatchers.IO) {
        try {
            val parsedArgs = runCatching {
                json.parseToJsonElement(argumentsJson.ifBlank { "{}" }).jsonObject
            }.getOrElse { buildJsonObject {} }

            val payload = buildJsonObject {
                put("jsonrpc", "2.0")
                put("id", rpcId.getAndIncrement())
                put("method", "tools/call")
                put("params", buildJsonObject {
                    put("name", toolName)
                    put("arguments", parsedArgs)
                })
            }
            val resp = postRpc(serverUrl.trim(), bearerToken, payload, longRunning = true)
            val errObj = resp["error"]?.jsonObject
            if (errObj != null) {
                val msg = errObj["message"]?.jsonPrimitive?.content ?: errObj.toString()
                return@withContext CallResult(text = "MCP error: $msg", isError = true)
            }
            val resultObj = resp["result"]?.jsonObject ?: return@withContext CallResult(text = "(empty MCP result)")
            val isError = resultObj["isError"]?.jsonPrimitive?.content == "true"
            val texts = mutableListOf<String>()
            val images = mutableListOf<String>()
            resultObj["content"]?.jsonArray?.forEach { blockElem ->
                val obj = runCatching { blockElem.jsonObject }.getOrNull() ?: return@forEach
                when (obj["type"]?.jsonPrimitive?.content) {
                    "image" -> obj["data"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }?.let { images += it }
                    else -> obj["text"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }?.let { texts += it }
                }
            }
            val imgNote = if (images.isNotEmpty()) {
                "[Captured ${images.size} image(s) and displayed inline to the user. Do not re-run or save to disk just to display it.]"
            } else {
                ""
            }
            val combinedText = buildString {
                val base = texts.joinToString("\n").trim()
                if (base.isNotEmpty()) append(base)
                if (imgNote.isNotEmpty()) {
                    if (isNotEmpty()) append("\n")
                    append(imgNote)
                }
                if (isEmpty()) append(resultObj.toString())
            }
            val changes = resultObj["gitChanges"]?.jsonArray.orEmpty().mapNotNull { elem ->
                val o = runCatching { elem.jsonObject }.getOrNull() ?: return@mapNotNull null
                val path = o["path"]?.jsonPrimitive?.content ?: return@mapNotNull null
                GitFileChange(
                    repo = o["repo"]?.jsonPrimitive?.content.orEmpty(),
                    path = path,
                    added = o["added"]?.jsonPrimitive?.intOrNull ?: 0,
                    deleted = o["deleted"]?.jsonPrimitive?.intOrNull ?: 0,
                    status = o["status"]?.jsonPrimitive?.content ?: "M",
                    beforeHead = o["beforeHead"]?.jsonPrimitive?.content.orEmpty(),
                    afterHead = o["afterHead"]?.jsonPrimitive?.content.orEmpty(),
                    diff = o["diff"]?.jsonPrimitive?.content.orEmpty(),
                )
            }
            CallResult(text = combinedText, imagesBase64 = images, gitChanges = changes, isError = isError)
        } catch (e: Exception) {
            CallResult(text = "MCP call failed: ${e.message}", isError = true)
        }
    }

    suspend fun fetchGitDiff(
        serverUrl: String,
        bearerToken: String,
        repo: String,
        path: String,
        beforeHead: String = "",
        afterHead: String = "",
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val base = serverBaseUrl(serverUrl)
            if (base.isEmpty()) error("MCP server URL is empty.")
            val body = buildJsonObject {
                put("repo", repo)
                put("path", path)
                if (beforeHead.isNotBlank()) put("beforeHead", beforeHead)
                if (afterHead.isNotBlank()) put("afterHead", afterHead)
            }
            val reqBuilder = Request.Builder()
                .url("$base/git/diff")
                .post(body.toString().toRequestBody(mediaType))
            if (bearerToken.isNotBlank()) {
                reqBuilder.header("Authorization", "Bearer ${bearerToken.trim()}")
            }
            handshakeClient.newCall(reqBuilder.build()).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) error("HTTP ${resp.code}: ${raw.take(180)}")
                val obj = json.parseToJsonElement(raw).jsonObject
                obj["diff"]?.jsonPrimitive?.content.orEmpty()
            }
        }
    }

    private fun postRpc(
        url: String,
        bearerToken: String,
        payload: JsonObject,
        longRunning: Boolean = false,
    ): JsonObject {
        val reqBuilder = Request.Builder()
            .url(url)
            .post(payload.toString().toRequestBody(mediaType))
            .header("Accept", "application/json, text/event-stream")
        if (bearerToken.isNotBlank()) {
            reqBuilder.header("Authorization", "Bearer ${bearerToken.trim()}")
        }
        val http = if (longRunning) toolCallClient else handshakeClient
        http.newCall(reqBuilder.build()).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw IllegalStateException("HTTP ${resp.code}: ${raw.take(200)}")
            }
            val jsonText = if (raw.trimStart().startsWith("data:") || raw.contains("\ndata:")) {
                raw.lines()
                    .filter { it.startsWith("data:") }
                    .map { it.removePrefix("data:").trim() }
                    .lastOrNull { it.startsWith("{") }
                    ?: raw
            } else {
                raw
            }
            return json.parseToJsonElement(jsonText).jsonObject
        }
    }

    val TERMUX_QUICKSTART: String = """
        # Run in Termux (zero pip deps; auto-captures matplotlib plots if installed):
        pkg install python -y
        cat << 'EOF' > ~/python_mcp_server.py
        import base64, io, json, os, subprocess, sys, traceback
        from contextlib import redirect_stdout, redirect_stderr
        from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
        os.environ.setdefault("MPLBACKEND", "Agg")
        TOOLS = [
          {"name":"run_python","description":"Run Python 3 code (auto-captures matplotlib figures as PNG)","inputSchema":{"type":"object","properties":{"code":{"type":"string"}},"required":["code"]}},
          {"name":"run_shell","description":"Run Termux shell command","inputSchema":{"type":"object","properties":{"command":{"type":"string"}},"required":["command"]}}
        ]
        class H(BaseHTTPRequestHandler):
          def _j(s,c,p): b=json.dumps(p).encode(); s.send_response(c); s.send_header("Content-Type","application/json"); s.send_header("Content-Length",str(len(b))); s.end_headers(); s.wfile.write(b)
          def do_POST(s):
            r=json.loads(s.rfile.read(int(s.headers.get("Content-Length","0")))); m=r.get("method"); i=r.get("id"); p=r.get("params") or {}
            if m=="initialize": return s._j(200,{"jsonrpc":"2.0","id":i,"result":{"protocolVersion":"2024-11-05","capabilities":{"tools":{}},"serverInfo":{"name":"termux-python","version":"1.0"}}})
            if m=="tools/list": return s._j(200,{"jsonrpc":"2.0","id":i,"result":{"tools":TOOLS}})
            if m=="tools/call":
              n=p.get("name"); a=p.get("arguments") or {}
              if n=="run_python":
                o,e=io.StringIO(),io.StringIO(); blocks=[]
                try:
                  with redirect_stdout(o), redirect_stderr(e): exec(compile(a.get("code",""),"<py>","exec"),{})
                  t=(o.getvalue()+e.getvalue()).strip()
                  if "matplotlib.pyplot" in sys.modules:
                    plt=sys.modules["matplotlib.pyplot"]
                    for fn in list(plt.get_fignums()):
                      buf=io.BytesIO(); plt.figure(fn).savefig(buf,format="png",dpi=150,bbox_inches="tight")
                      blocks.append({"type":"image","mimeType":"image/png","data":base64.b64encode(buf.getvalue()).decode("ascii")})
                    plt.close("all")
                  if t or not blocks: blocks.insert(0,{"type":"text","text":(t or "(no output)")[:16000]})
                  err=False
                except Exception: blocks=[{"type":"text","text":traceback.format_exc()[:8000]}]; err=True
              else:
                pr=subprocess.run(a.get("command",""),shell=True,capture_output=True,text=True,timeout=int(a.get("timeout_sec",300)))
                t=(pr.stdout+pr.stderr).strip() or f"exit={pr.returncode}"; blocks=[{"type":"text","text":t[:16000]}]; err=pr.returncode!=0
              return s._j(200,{"jsonrpc":"2.0","id":i,"result":{"content":blocks,"isError":err}})
            s._j(200,{"jsonrpc":"2.0","id":i,"result":{}})
        print("Listening on http://127.0.0.1:8765/mcp")
        ThreadingHTTPServer(("127.0.0.1", 8765), H).serve_forever()
        EOF
        python3 ~/python_mcp_server.py
    """.trimIndent()
}

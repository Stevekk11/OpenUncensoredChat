package com.openuncensored.chat.network

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

object DuckDuckGoSearch {
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private val json = Json { ignoreUnknownKeys = true }

    private const val USER_AGENT =
        "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

    data class SearchResult(
        val title: String,
        val url: String,
        val snippet: String,
    )

    suspend fun search(query: String, maxResults: Int = 6): String = withContext(Dispatchers.IO) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return@withContext "Empty search query."

        val results = runCatching { searchLite(trimmed, maxResults) }.getOrDefault(emptyList())
            .ifEmpty { runCatching { searchHtml(trimmed, maxResults) }.getOrDefault(emptyList()) }
            .ifEmpty { runCatching { searchInstantAnswer(trimmed, maxResults) }.getOrDefault(emptyList()) }

        if (results.isEmpty()) {
            return@withContext "No DuckDuckGo results returned for \"$trimmed\"."
        }

        buildString {
            appendLine("DuckDuckGo search results for \"$trimmed\":")
            results.take(maxResults).forEachIndexed { idx, item ->
                appendLine("${idx + 1}. ${item.title}")
                appendLine("   URL: ${item.url}")
                if (item.snippet.isNotBlank()) {
                    appendLine("   ${item.snippet}")
                }
            }
        }.trim()
    }

    suspend fun fetchPage(url: String, maxChars: Int = 10_000): String = withContext(Dispatchers.IO) {
        val trimmed = url.trim()
        if (!trimmed.startsWith("http://") && !trimmed.startsWith("https://")) {
            return@withContext "Only http:// and https:// URLs are supported."
        }
        val req = Request.Builder()
            .url(trimmed)
            .header("User-Agent", USER_AGENT)
            .header("Accept", "text/html,text/plain,application/json;q=0.9,*/*;q=0.8")
            .build()
        runCatching {
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return@use "HTTP ${resp.code} fetching $trimmed"
                }
                val raw = resp.body?.string().orEmpty()
                val cleaned = stripHtml(raw)
                if (cleaned.length > maxChars) cleaned.take(maxChars) + "\n...(truncated)" else cleaned
            }
        }.getOrElse { "Failed to fetch $trimmed: ${it.message}" }
    }

    private fun searchLite(query: String, maxResults: Int): List<SearchResult> {
        val body = FormBody.Builder().add("q", query).build()
        val req = Request.Builder()
            .url("https://lite.duckduckgo.com/lite/")
            .post(body)
            .header("User-Agent", USER_AGENT)
            .header("Accept-Language", "en-US,en;q=0.9")
            .build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return emptyList()
            val html = resp.body?.string().orEmpty()
            return parseLiteResults(html, maxResults)
        }
    }

    private fun searchHtml(query: String, maxResults: Int): List<SearchResult> {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val req = Request.Builder()
            .url("https://html.duckduckgo.com/html/?q=$encoded")
            .header("User-Agent", USER_AGENT)
            .header("Accept-Language", "en-US,en;q=0.9")
            .build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return emptyList()
            val html = resp.body?.string().orEmpty()
            return parseHtmlResults(html, maxResults)
        }
    }

    private fun searchInstantAnswer(query: String, maxResults: Int): List<SearchResult> {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val req = Request.Builder()
            .url("https://api.duckduckgo.com/?q=$encoded&format=json&no_html=1&skip_disambig=1")
            .header("User-Agent", USER_AGENT)
            .build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return emptyList()
            val raw = resp.body?.string().orEmpty()
            val root = json.parseToJsonElement(raw).jsonObject
            val out = mutableListOf<SearchResult>()
            val abstractText = root["AbstractText"]?.jsonPrimitive?.content.orEmpty()
            val abstractUrl = root["AbstractURL"]?.jsonPrimitive?.content.orEmpty()
            val heading = root["Heading"]?.jsonPrimitive?.content.orEmpty()
            if (abstractText.isNotBlank()) {
                out += SearchResult(
                    title = heading.ifBlank { query },
                    url = abstractUrl.ifBlank { "https://duckduckgo.com/?q=$encoded" },
                    snippet = abstractText,
                )
            }
            root["RelatedTopics"]?.jsonArray?.forEach { elem ->
                if (out.size >= maxResults) return@forEach
                val obj = runCatching { elem.jsonObject }.getOrNull() ?: return@forEach
                val text = obj["Text"]?.jsonPrimitive?.content.orEmpty()
                val firstUrl = obj["FirstURL"]?.jsonPrimitive?.content.orEmpty()
                if (text.isNotBlank() && firstUrl.isNotBlank()) {
                    out += SearchResult(
                        title = text.substringBefore(" - ").take(80),
                        url = firstUrl,
                        snippet = text,
                    )
                }
            }
            return out
        }
    }

    private fun parseLiteResults(html: String, maxResults: Int): List<SearchResult> {
        val linkRegex = Regex(
            """<a[^>]*class=['"]result-link['"][^>]*href=['"]([^'"]+)['"][^>]*>([\s\S]*?)</a>""",
            RegexOption.IGNORE_CASE,
        )
        val snippetRegex = Regex(
            """<td[^>]*class=['"]result-snippet['"][^>]*>([\s\S]*?)</td>""",
            RegexOption.IGNORE_CASE,
        )
        val links = linkRegex.findAll(html).toList()
        val snippets = snippetRegex.findAll(html).map { cleanText(it.groupValues[1]) }.toList()
        return links.take(maxResults).mapIndexed { i, match ->
            SearchResult(
                title = cleanText(match.groupValues[2]),
                url = unwrapDdgUrl(match.groupValues[1]),
                snippet = snippets.getOrElse(i) { "" },
            )
        }.filter { it.title.isNotBlank() && it.url.startsWith("http") }
    }

    private fun parseHtmlResults(html: String, maxResults: Int): List<SearchResult> {
        val linkRegex = Regex(
            """<a[^>]*class=['"][^'"]*result__a[^'"]*['"][^>]*href=['"]([^'"]+)['"][^>]*>([\s\S]*?)</a>""",
            RegexOption.IGNORE_CASE,
        )
        val snippetRegex = Regex(
            """<a[^>]*class=['"][^'"]*result__snippet[^'"]*['"][^>]*>([\s\S]*?)</a>""",
            RegexOption.IGNORE_CASE,
        )
        val links = linkRegex.findAll(html).toList()
        val snippets = snippetRegex.findAll(html).map { cleanText(it.groupValues[1]) }.toList()
        return links.take(maxResults).mapIndexed { i, match ->
            SearchResult(
                title = cleanText(match.groupValues[2]),
                url = unwrapDdgUrl(match.groupValues[1]),
                snippet = snippets.getOrElse(i) { "" },
            )
        }.filter { it.title.isNotBlank() && it.url.startsWith("http") }
    }

    private fun unwrapDdgUrl(raw: String): String {
        val decoded = raw.replace("&amp;", "&")
        val uddg = Regex("""[?&]uddg=([^&]+)""").find(decoded)?.groupValues?.get(1)
        if (uddg != null) {
            return runCatching { URLDecoder.decode(uddg, "UTF-8") }.getOrDefault(decoded)
        }
        return if (decoded.startsWith("//")) "https:$decoded" else decoded
    }

    private fun cleanText(html: String): String {
        return html
            .replace(Regex("<[^>]+>"), " ")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#x27;", "'")
            .replace("&#39;", "'")
            .replace("&nbsp;", " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    private fun stripHtml(html: String): String {
        return html
            .replace(Regex("<script[\\s\\S]*?</script>", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("<style[\\s\\S]*?</style>", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("<[^>]+>"), "\n")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&nbsp;", " ")
            .replace(Regex("[ \\t]+"), " ")
            .replace(Regex("\\n{3,}"), "\n\n")
            .trim()
    }
}

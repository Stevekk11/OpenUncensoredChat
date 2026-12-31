package com.openuncensored.chat.ui

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlin.math.abs
import java.util.concurrent.ConcurrentHashMap
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView

private sealed class MdBlock {
    data class Heading(val level: Int, val text: String) : MdBlock()
    data class Code(val lang: String, val content: String) : MdBlock()
    data class MathBlock(val latex: String) : MdBlock()
    data class Quote(val text: String) : MdBlock()
    data class Bullet(val marker: String, val text: String) : MdBlock()
    data class Table(val headers: List<String>, val rows: List<List<String>>) : MdBlock()
    data object Divider : MdBlock()
    data class Paragraph(val text: String) : MdBlock()
}

@Composable
fun RichMarkdownMessage(text: String) {
    val blocks = remember(text) { parseMarkdownBlocks(text) }
    val codeBg = MaterialTheme.colorScheme.surfaceVariant
    val primaryColor = MaterialTheme.colorScheme.primary
    val onSurface = MaterialTheme.colorScheme.onSurface
    val onSurfaceVariant = MaterialTheme.colorScheme.onSurfaceVariant
    val isDark = isSystemInDarkTheme()
    val clipboard = LocalClipboardManager.current

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        blocks.forEach { block ->
            when (block) {
                is MdBlock.Heading -> {
                    val style = when (block.level) {
                        1 -> MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold)
                        2 -> MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold)
                        3 -> MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
                        else -> MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
                    }
                    if (containsLatex(block.text)) {
                        val sizeSp = when (block.level) {
                            1 -> 22
                            2 -> 19
                            3 -> 17
                            else -> 15
                        }
                        KatexWebBlock(
                            markdownOrLatex = block.text,
                            isDisplayMathOnly = false,
                            textColor = onSurface,
                            codeBg = codeBg,
                            linkColor = primaryColor,
                            fontSizeSp = sizeSp,
                            isBold = true,
                            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                        )
                    } else {
                        val annotated = remember(block.text, codeBg, primaryColor) {
                            formatInlineRichText(block.text, codeBg, primaryColor)
                        }
                        Text(
                            text = annotated,
                            style = style,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                }

                is MdBlock.Code -> {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = codeBg,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.6f))
                                    .padding(horizontal = 12.dp, vertical = 4.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = block.lang.ifBlank { "code" },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = onSurfaceVariant,
                                )
                                IconButton(
                                    onClick = { clipboard.setText(AnnotatedString(block.content)) },
                                    modifier = Modifier.size(26.dp),
                                ) {
                                    Icon(
                                        Icons.Rounded.ContentCopy,
                                        contentDescription = "Copy code",
                                        modifier = Modifier.size(15.dp),
                                        tint = onSurfaceVariant,
                                    )
                                }
                            }
                            val highlighted = remember(block.content, block.lang, isDark) {
                                highlightCode(block.content, block.lang, isDark)
                            }
                            Text(
                                text = highlighted,
                                style = MaterialTheme.typography.bodySmall.copy(
                                    fontFamily = FontFamily.Monospace,
                                    lineHeight = 19.sp,
                                ),
                                modifier = Modifier
                                    .horizontalScroll(rememberScrollState())
                                    .padding(12.dp),
                            )
                        }
                    }
                }

                is MdBlock.MathBlock -> {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.35f),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        KatexWebBlock(
                            markdownOrLatex = block.latex,
                            isDisplayMathOnly = true,
                            textColor = onSurface,
                            codeBg = codeBg,
                            linkColor = primaryColor,
                            fontSizeSp = 17,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
                        )
                    }
                }

                is MdBlock.Quote -> {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(codeBg.copy(alpha = 0.4f), RoundedCornerShape(8.dp))
                            .padding(10.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .width(3.dp)
                                .height(20.dp)
                                .background(primaryColor, RoundedCornerShape(2.dp)),
                        )
                        Spacer(Modifier.width(10.dp))
                        if (containsLatex(block.text)) {
                            KatexWebBlock(
                                markdownOrLatex = block.text,
                                isDisplayMathOnly = false,
                                textColor = onSurfaceVariant,
                                codeBg = codeBg,
                                linkColor = primaryColor,
                                fontSizeSp = 15,
                                modifier = Modifier.weight(1f),
                            )
                        } else {
                            val annotated = remember(block.text, codeBg, primaryColor) {
                                formatInlineRichText(block.text, codeBg, primaryColor)
                            }
                            Text(
                                text = annotated,
                                style = MaterialTheme.typography.bodyMedium.copy(fontStyle = FontStyle.Italic),
                                color = onSurfaceVariant,
                            )
                        }
                    }
                }

                is MdBlock.Bullet -> {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(start = 6.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Text(
                            text = block.marker,
                            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                            color = primaryColor,
                            modifier = Modifier.padding(end = 8.dp),
                        )
                        if (containsLatex(block.text)) {
                            KatexWebBlock(
                                markdownOrLatex = block.text,
                                isDisplayMathOnly = false,
                                textColor = onSurface,
                                codeBg = codeBg,
                                linkColor = primaryColor,
                                fontSizeSp = 16,
                                modifier = Modifier.weight(1f),
                            )
                        } else {
                            val annotated = remember(block.text, codeBg, primaryColor) {
                                formatInlineRichText(block.text, codeBg, primaryColor)
                            }
                            Text(
                                text = annotated,
                                style = MaterialTheme.typography.bodyLarge,
                                lineHeight = 24.sp,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }

                is MdBlock.Table -> {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = codeBg.copy(alpha = 0.55f),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier
                                .horizontalScroll(rememberScrollState())
                                .padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                                block.headers.forEach { cell ->
                                    Text(
                                        text = formatInlineRichText(cell, codeBg, primaryColor),
                                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                        modifier = Modifier.width(120.dp),
                                    )
                                }
                            }
                            HorizontalDivider()
                            block.rows.forEach { row ->
                                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                                    row.forEach { cell ->
                                        Text(
                                            text = formatInlineRichText(cell, codeBg, primaryColor),
                                            style = MaterialTheme.typography.bodySmall,
                                            modifier = Modifier.width(120.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                is MdBlock.Divider -> HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))

                is MdBlock.Paragraph -> {
                    if (containsLatex(block.text)) {
                        KatexWebBlock(
                            markdownOrLatex = block.text,
                            isDisplayMathOnly = false,
                            textColor = onSurface,
                            codeBg = codeBg,
                            linkColor = primaryColor,
                            fontSizeSp = 16,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    } else {
                        val annotated = remember(block.text, codeBg, primaryColor) {
                            formatInlineRichText(block.text, codeBg, primaryColor)
                        }
                        Text(
                            text = annotated,
                            style = MaterialTheme.typography.bodyLarge,
                            lineHeight = 24.sp,
                        )
                    }
                }
            }
        }
    }
}

private val LATEX_DETECT_REGEX = Regex(
    """\$\$[\s\S]+?\$\$|\\\[[\s\S]+?\\\]|\\\([\s\S]+?\\\)|\$(?!\s)[^$\n]+?(?<!\s)\$""",
)

private fun containsLatex(text: String): Boolean = LATEX_DETECT_REGEX.containsMatchIn(text)

private fun Color.toCssHex(): String {
    val rgb = this.toArgb() and 0xFFFFFF
    return String.format("#%06X", rgb)
}

private fun escapeHtml(s: String): String = s
    .replace("&", "&amp;")
    .replace("<", "&lt;")
    .replace(">", "&gt;")

private fun markdownWithLatexToHtml(text: String): String {
    // Protect LaTeX spans first so markdown emphasis (*, _) inside math is never mangled.
    val placeholders = mutableListOf<String>()
    val protectedText = LATEX_DETECT_REGEX.replace(text) { m ->
        val idx = placeholders.size
        placeholders += escapeHtml(m.value)
        "@@KATEX_${idx}@@"
    }
    var html = escapeHtml(protectedText)
    // Inline code (protected so URLs inside it are never linkified)
    val codePlaceholders = mutableListOf<String>()
    html = html.replace(Regex("""`([^`]+)`""")) {
        val idx = codePlaceholders.size
        codePlaceholders += "<code>${it.groupValues[1]}</code>"
        "\u0002CODE${idx}\u0002"
    }
    // Markdown links (protected so their href is never linkified again)
    val linkPlaceholders = mutableListOf<String>()
    html = html.replace(Regex("""\[([^\]]+)\]\((https?://[^)\s]+)\)""")) {
        val idx = linkPlaceholders.size
        linkPlaceholders += """<a href="${it.groupValues[2]}">${it.groupValues[1]}</a>"""
        "\u0002LNK${idx}\u0002"
    }
    // Bare URLs written by the agent become real, tappable links
    html = html.replace(Regex(BARE_URL_PATTERN)) { m ->
        val raw = m.groupValues[1]
        val trailing = StringBuilder()
        var url = raw
        while (url.isNotEmpty() && url.last() in URL_TRAILING_PUNCT) {
            trailing.insert(0, url.last())
            url = url.dropLast(1)
        }
        while (url.endsWith(")") && url.count { it == '(' } < url.count { it == ')' }) {
            trailing.insert(0, ')')
            url = url.dropLast(1)
        }
        if (url.isEmpty()) raw else """<a href="$url">$url</a>$trailing"""
    }
    linkPlaceholders.forEachIndexed { idx, a -> html = html.replace("\u0002LNK${idx}\u0002", a) }
    codePlaceholders.forEachIndexed { idx, c -> html = html.replace("\u0002CODE${idx}\u0002", c) }
    // Bold + italic, bold, strike, italic
    html = html.replace(Regex("""\*\*\*(.+?)\*\*\*"""), "<strong><em>$1</em></strong>")
    html = html.replace(Regex("""\*\*(.+?)\*\*"""), "<strong>$1</strong>")
    html = html.replace(Regex("""~~(.+?)~~"""), "<del>$1</del>")
    html = html.replace(Regex("""\*(?!\s)([^*\n]+?)(?<!\s)\*"""), "<em>$1</em>")
    html = html.replace("\n", "<br/>")
    // Restore protected LaTeX spans
    placeholders.forEachIndexed { idx, latex ->
        html = html.replace("@@KATEX_${idx}@@", latex)
    }
    return html
}

private val katexHeightCache = ConcurrentHashMap<Int, Int>()

private class ScrollFriendlyKatexWebView(context: Context) : WebView(context) {
    @Volatile
    var hasHorizontalOverflow: Boolean = false

    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f
    private var lockedAxis = 0 // 0 = undecided, 1 = horizontal, 2 = vertical

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
                lockedAxis = 0
                // Reserve touch briefly only when the formula actually overflows horizontally,
                // so a horizontal pan isn't stolen by ModalNavigationDrawer.
                parent?.requestDisallowInterceptTouchEvent(hasHorizontalOverflow)
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = abs(event.x - downX)
                val dy = abs(event.y - downY)
                if (lockedAxis == 0 && (dx > touchSlop || dy > touchSlop)) {
                    if (hasHorizontalOverflow && dx > dy * 1.15f) {
                        lockedAxis = 1
                        parent?.requestDisallowInterceptTouchEvent(true)
                    } else {
                        lockedAxis = 2
                        parent?.requestDisallowInterceptTouchEvent(false)
                    }
                }
                if (lockedAxis == 2) {
                    // Hand vertical scrolling directly back to the parent LazyColumn.
                    return false
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                lockedAxis = 0
                parent?.requestDisallowInterceptTouchEvent(false)
            }
        }
        return super.onTouchEvent(event)
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun KatexWebBlock(
    markdownOrLatex: String,
    isDisplayMathOnly: Boolean,
    textColor: Color,
    codeBg: Color,
    linkColor: Color,
    fontSizeSp: Int,
    isBold: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val textHex = textColor.toCssHex()
    val codeBgHex = codeBg.toCssHex()
    val linkHex = linkColor.toCssHex()
    val htmlDoc = remember(markdownOrLatex, isDisplayMathOnly, textHex, codeBgHex, linkHex, fontSizeSp, isBold) {
        val bodyHtml = if (isDisplayMathOnly) {
            """<div id="content" class="display-only">$$""" + escapeHtml(markdownOrLatex.trim()) + """$$</div>"""
        } else {
            """<div id="content">${markdownWithLatexToHtml(markdownOrLatex)}</div>"""
        }
        """
        <!DOCTYPE html>
        <html>
        <head>
          <meta name="viewport" content="width=device-width, initial-scale=1.0, maximum-scale=1.0, user-scalable=no"/>
          <link rel="stylesheet" href="katex.min.css"/>
          <script src="katex.min.js"></script>
          <script src="auto-render.min.js"></script>
          <style>
            html, body {
              margin: 0;
              padding: 0;
              background: transparent;
              color: $textHex;
              font-family: -apple-system, Roboto, "Noto Sans", sans-serif;
              font-size: ${fontSizeSp}px;
              line-height: 1.55;
              font-weight: ${if (isBold) "600" else "400"};
              overflow-x: hidden;
              overflow-y: visible;
              word-wrap: break-word;
              overflow-wrap: anywhere;
            }
            #content {
              padding: 3px 0 6px 0;
              overflow-x: auto;
              overflow-y: hidden;
              -webkit-overflow-scrolling: touch;
              touch-action: pan-x pan-y;
            }
            .display-only {
              overflow-x: auto;
              overflow-y: hidden;
              -webkit-overflow-scrolling: touch;
              touch-action: pan-x pan-y;
              padding: 6px 4px 10px 4px;
            }
            .display-only .katex-display {
              margin: 0 auto;
              width: max-content;
              min-width: 100%;
              text-align: center;
              overflow: visible;
              padding: 2px 4px;
            }
            .katex-display {
              margin: 0.45em 0;
              overflow-x: auto;
              overflow-y: hidden;
              -webkit-overflow-scrolling: touch;
              touch-action: pan-x pan-y;
              padding-bottom: 6px;
            }
            .display-only::-webkit-scrollbar,
            .katex-display::-webkit-scrollbar,
            #content::-webkit-scrollbar {
              height: 3px;
            }
            .display-only::-webkit-scrollbar-thumb,
            .katex-display::-webkit-scrollbar-thumb,
            #content::-webkit-scrollbar-thumb {
              background: rgba(128, 128, 128, 0.45);
              border-radius: 3px;
            }
            .display-only::-webkit-scrollbar-track,
            .katex-display::-webkit-scrollbar-track,
            #content::-webkit-scrollbar-track {
              background: transparent;
            }
            .katex {
              font-size: 1.06em;
            }
            code {
              background: $codeBgHex;
              padding: 1px 5px;
              border-radius: 5px;
              font-family: monospace;
              font-size: 0.9em;
            }
            a {
              color: $linkHex;
              text-decoration: underline;
            }
          </style>
        </head>
        <body>
          $bodyHtml
          <script>
            var lastH = 0;
            var lastCanScrollX = null;
            function checkHorizontalOverflow() {
              var el = document.getElementById('content');
              if (!el) return false;
              if (el.scrollWidth > el.clientWidth + 2) return true;
              var displays = el.querySelectorAll('.katex-display');
              for (var i = 0; i < displays.length; i++) {
                if (displays[i].scrollWidth > displays[i].clientWidth + 2) return true;
              }
              return false;
            }
            function reportHeight() {
              var el = document.getElementById('content');
              if (!el) return;
              var h = Math.ceil(Math.max(
                el.scrollHeight,
                el.getBoundingClientRect().height,
                document.body.scrollHeight || 0
              ));
              var canScrollX = checkHorizontalOverflow();
              if (window.AndroidSize && h > 0 && (h !== lastH || canScrollX !== lastCanScrollX)) {
                lastH = h;
                lastCanScrollX = canScrollX;
                window.AndroidSize.onMetrics(h + 8, canScrollX);
              }
            }
            document.addEventListener("DOMContentLoaded", function() {
              try {
                renderMathInElement(document.getElementById('content'), {
                  delimiters: [
                    {left: '$$', right: '$$', display: true},
                    {left: '\\[', right: '\\]', display: true},
                    {left: '\\(', right: '\\)', display: false},
                    {left: '$', right: '$', display: false}
                  ],
                  throwOnError: false,
                  strict: false
                });
              } catch (e) {}
              reportHeight();
              if (typeof ResizeObserver !== 'undefined') {
                try {
                  new ResizeObserver(reportHeight).observe(document.getElementById('content'));
                } catch (e) {}
              }
              if (document.fonts && document.fonts.ready) {
                document.fonts.ready.then(reportHeight);
              }
              window.addEventListener('resize', reportHeight);
              window.addEventListener('load', reportHeight);
              setTimeout(reportHeight, 80);
              setTimeout(reportHeight, 250);
              setTimeout(reportHeight, 600);
            });
          </script>
        </body>
        </html>
        """.trimIndent()
    }

    val cacheKey = remember(htmlDoc) { htmlDoc.hashCode() }
    var heightDp by remember(cacheKey) {
        val estLines = (markdownOrLatex.length / 36).coerceAtLeast(1)
        mutableStateOf(katexHeightCache[cacheKey] ?: if (isDisplayMathOnly) 64 else (estLines * (fontSizeSp + 10)).coerceAtLeast(36))
    }

    AndroidView(
        modifier = modifier.height(heightDp.dp),
        factory = { ctx ->
            ScrollFriendlyKatexWebView(ctx).apply {
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                )
                setBackgroundColor(android.graphics.Color.TRANSPARENT)
                setLayerType(View.LAYER_TYPE_HARDWARE, null)
                overScrollMode = View.OVER_SCROLL_NEVER
                isVerticalScrollBarEnabled = false
                isHorizontalScrollBarEnabled = false
                isNestedScrollingEnabled = false
                settings.javaScriptEnabled = true
                settings.allowFileAccess = true
                // Tapping a link inside a KaTeX block must open it in the browser,
                // not navigate this tiny WebView away from the rendered message.
                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                        val url = request?.url?.toString() ?: return false
                        if (!url.startsWith("http://") && !url.startsWith("https://")) return false
                        return try {
                            ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                            true
                        } catch (e: Exception) {
                            false
                        }
                    }
                }
                settings.loadWithOverviewMode = false
                settings.useWideViewPort = false
                settings.textZoom = 100
                val self = this
                addJavascriptInterface(
                    object {
                        @JavascriptInterface
                        fun onMetrics(px: Int, canScrollX: Boolean) {
                            post {
                                self.hasHorizontalOverflow = canScrollX
                                if (px > 0) {
                                    katexHeightCache[cacheKey] = px
                                    if (px != heightDp) {
                                        heightDp = px
                                    }
                                }
                            }
                        }
                    },
                    "AndroidSize",
                )
                loadDataWithBaseURL("file:///android_asset/katex/", htmlDoc, "text/html", "UTF-8", null)
                tag = htmlDoc
            }
        },
        update = { webView ->
            if (webView.tag != htmlDoc) {
                webView.tag = htmlDoc
                webView.loadDataWithBaseURL("file:///android_asset/katex/", htmlDoc, "text/html", "UTF-8", null)
            }
        },
        onRelease = { webView ->
            webView.stopLoading()
            webView.destroy()
        },
    )
}

private fun parseMarkdownBlocks(input: String): List<MdBlock> {
    val lines = input.replace("\r\n", "\n").split('\n')
    val blocks = mutableListOf<MdBlock>()
    val para = StringBuilder()
    var i = 0

    fun flushPara() {
        val t = para.toString().trim()
        if (t.isNotEmpty()) blocks += MdBlock.Paragraph(t)
        para.clear()
    }

    while (i < lines.size) {
        val line = lines[i]
        val trimmed = line.trim()

        // Fenced code block ```
        if (trimmed.startsWith("```")) {
            flushPara()
            val lang = trimmed.removePrefix("```").trim()
            val codeBuf = StringBuilder()
            i++
            while (i < lines.size && !lines[i].trim().startsWith("```")) {
                if (codeBuf.isNotEmpty()) codeBuf.append('\n')
                codeBuf.append(lines[i])
                i++
            }
            if (i < lines.size) i++ // skip closing ```
            blocks += MdBlock.Code(lang, codeBuf.toString())
            continue
        }

        // Display LaTeX $$...$$ or \[...\]
        if (trimmed.startsWith("$$") || trimmed.startsWith("\\[")) {
            flushPara()
            val isBracket = trimmed.startsWith("\\[")
            val openTok = if (isBracket) "\\[" else "$$"
            val closeTok = if (isBracket) "\\]" else "$$"
            val afterOpen = trimmed.removePrefix(openTok)
            if (afterOpen.endsWith(closeTok) && afterOpen.length >= closeTok.length) {
                blocks += MdBlock.MathBlock(afterOpen.removeSuffix(closeTok).trim())
                i++
                continue
            }
            val mathBuf = StringBuilder(afterOpen)
            i++
            while (i < lines.size) {
                val cur = lines[i].trim()
                if (cur.endsWith(closeTok)) {
                    val piece = cur.removeSuffix(closeTok)
                    if (piece.isNotBlank()) {
                        if (mathBuf.isNotEmpty()) mathBuf.append('\n')
                        mathBuf.append(piece)
                    }
                    i++
                    break
                }
                if (mathBuf.isNotEmpty()) mathBuf.append('\n')
                mathBuf.append(lines[i])
                i++
            }
            blocks += MdBlock.MathBlock(mathBuf.toString().trim())
            continue
        }

        // Blank line
        if (trimmed.isEmpty()) {
            flushPara()
            i++
            continue
        }

        // Horizontal rule
        if (Regex("^([-*_])\\1{2,}$").matches(trimmed)) {
            flushPara()
            blocks += MdBlock.Divider
            i++
            continue
        }

        // Heading
        val headingMatch = Regex("^(#{1,6})\\s+(.+)$").find(trimmed)
        if (headingMatch != null) {
            flushPara()
            blocks += MdBlock.Heading(headingMatch.groupValues[1].length, headingMatch.groupValues[2].trim())
            i++
            continue
        }

        // Table (header | sep | rows)
        if (trimmed.startsWith("|") && i + 1 < lines.size && Regex("^\\|?[\\s:-]+\\|[\\s|:-]+$").matches(lines[i + 1].trim())) {
            flushPara()
            val headers = splitTableRow(trimmed)
            i += 2 // skip header + separator
            val rows = mutableListOf<List<String>>()
            while (i < lines.size && lines[i].trim().startsWith("|")) {
                rows += splitTableRow(lines[i].trim())
                i++
            }
            blocks += MdBlock.Table(headers, rows)
            continue
        }

        // Blockquote
        if (trimmed.startsWith(">")) {
            flushPara()
            val qBuf = StringBuilder()
            while (i < lines.size && lines[i].trim().startsWith(">")) {
                if (qBuf.isNotEmpty()) qBuf.append('\n')
                qBuf.append(lines[i].trim().removePrefix(">").trimStart())
                i++
            }
            blocks += MdBlock.Quote(qBuf.toString())
            continue
        }

        // Bullet or numbered list item
        val bulletMatch = Regex("^([-*+])\\s+(.+)$").find(trimmed)
        if (bulletMatch != null) {
            flushPara()
            blocks += MdBlock.Bullet("•", bulletMatch.groupValues[2])
            i++
            continue
        }
        val numMatch = Regex("^(\\d+\\.)\\s+(.+)$").find(trimmed)
        if (numMatch != null) {
            flushPara()
            blocks += MdBlock.Bullet(numMatch.groupValues[1], numMatch.groupValues[2])
            i++
            continue
        }

        // Normal paragraph line
        if (para.isNotEmpty()) para.append('\n')
        para.append(line)
        i++
    }
    flushPara()
    return blocks
}

private fun splitTableRow(line: String): List<String> {
    return line.trim().removePrefix("|").removeSuffix("|").split("|").map { it.trim() }
}

// Bare URLs written by the agent in prose, e.g. https://example.com/a_(b)
private const val BARE_URL_PATTERN = """(https?://[^\s<>\[\]"'\x60]+)"""

// Trailing characters that are almost never part of a URL written in prose.
private const val URL_TRAILING_PUNCT = ".,;:!?*_~"

private fun linkStyles(linkColor: Color) = TextLinkStyles(
    style = SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline),
)

private fun AnnotatedString.Builder.appendUrlLink(url: String, label: String, linkColor: Color) {
    withLink(LinkAnnotation.Url(url = url, styles = linkStyles(linkColor))) { append(label) }
}

private fun formatInlineRichText(text: String, codeBg: Color, linkColor: Color): AnnotatedString = buildAnnotatedString {
    // Capture groups:
    // 1: inline code `...`
    // 2: inline LaTeX \(...\)
    // 3: inline LaTeX $...$
    // 4: markdown link label [label](url)   -> 5: the url
    // 6: bold+italic ***...***
    // 7: bold **...**
    // 8: strikethrough ~~...~~
    // 9: italic *...*
    // 10: bare URL (https://...) written by the agent
    val tokenRegex = Regex(
        listOf(
            """`([^`]+)`""",
            """\\\((.+?)\\\)""",
            """\$(?!\s)([^$\n]+?)(?<!\s)\$""",
            """\[([^\]]+)\]\((https?://[^)\s]+)\)""",
            """\*\*\*(.+?)\*\*\*""",
            """\*\*(.+?)\*\*""",
            """~~(.+?)~~""",
            """\*(?!\s)([^*\n]+?)(?<!\s)\*""",
            BARE_URL_PATTERN,
        ).joinToString("|"),
    )
    var last = 0
    for (m in tokenRegex.findAll(text)) {
        if (m.range.first > last) append(text.substring(last, m.range.first))
        when {
            m.groupValues[1].isNotEmpty() -> withStyle(
                SpanStyle(fontFamily = FontFamily.Monospace, background = codeBg),
            ) { append(" ${m.groupValues[1]} ") }

            m.groupValues[2].isNotEmpty() -> withStyle(
                SpanStyle(fontFamily = FontFamily.Serif, fontStyle = FontStyle.Italic),
            ) { append(renderLatexToUnicode(m.groupValues[2])) }

            m.groupValues[3].isNotEmpty() -> withStyle(
                SpanStyle(fontFamily = FontFamily.Serif, fontStyle = FontStyle.Italic),
            ) { append(renderLatexToUnicode(m.groupValues[3])) }

            m.groupValues[4].isNotEmpty() -> appendUrlLink(
                url = m.groupValues[5],
                label = m.groupValues[4],
                linkColor = linkColor,
            )

            m.groupValues[6].isNotEmpty() -> withStyle(
                SpanStyle(fontWeight = FontWeight.Bold, fontStyle = FontStyle.Italic),
            ) { append(m.groupValues[6]) }

            m.groupValues[7].isNotEmpty() -> withStyle(
                SpanStyle(fontWeight = FontWeight.Bold),
            ) { append(m.groupValues[7]) }

            m.groupValues[8].isNotEmpty() -> withStyle(
                SpanStyle(textDecoration = TextDecoration.LineThrough),
            ) { append(m.groupValues[8]) }

            m.groupValues[9].isNotEmpty() -> withStyle(
                SpanStyle(fontStyle = FontStyle.Italic),
            ) { append(m.groupValues[9]) }

            m.groupValues[10].isNotEmpty() -> {
                val raw = m.groupValues[10]
                val trailing = StringBuilder()
                var url = raw
                // Split off sentence punctuation that accidentally got swallowed by the URL.
                while (url.isNotEmpty() && url.last() in URL_TRAILING_PUNCT) {
                    trailing.insert(0, url.last())
                    url = url.dropLast(1)
                }
                // A closing paren only belongs to the URL when it balances an opening one.
                while (url.endsWith(")") && url.count { it == '(' } < url.count { it == ')' }) {
                    trailing.insert(0, ')')
                    url = url.dropLast(1)
                }
                if (url.isNotEmpty()) appendUrlLink(url = url, label = url, linkColor = linkColor)
                if (trailing.isNotEmpty()) append(trailing.toString())
            }

            else -> append(m.value)
        }
        last = m.range.last + 1
    }
    if (last < text.length) append(text.substring(last))
}

private val LATEX_SYMBOLS = listOf(
    "\\alpha" to "α", "\\beta" to "β", "\\gamma" to "γ", "\\delta" to "δ",
    "\\epsilon" to "ε", "\\varepsilon" to "ε", "\\zeta" to "ζ", "\\eta" to "η",
    "\\theta" to "θ", "\\iota" to "ι", "\\kappa" to "κ", "\\lambda" to "λ",
    "\\mu" to "μ", "\\nu" to "ν", "\\xi" to "ξ", "\\pi" to "π",
    "\\rho" to "ρ", "\\sigma" to "σ", "\\tau" to "τ", "\\upsilon" to "υ",
    "\\phi" to "φ", "\\varphi" to "φ", "\\chi" to "χ", "\\psi" to "ψ", "\\omega" to "ω",
    "\\Gamma" to "Γ", "\\Delta" to "Δ", "\\Theta" to "Θ", "\\Lambda" to "Λ",
    "\\Xi" to "Ξ", "\\Pi" to "Π", "\\Sigma" to "Σ", "\\Phi" to "Φ", "\\Psi" to "Ψ", "\\Omega" to "Ω",
    "\\infty" to "∞", "\\pm" to "±", "\\mp" to "∓", "\\times" to "×", "\\cdot" to "·", "\\div" to "÷",
    "\\neq" to "≠", "\\ne" to "≠", "\\leq" to "≤", "\\le" to "≤", "\\geq" to "≥", "\\ge" to "≥",
    "\\approx" to "≈", "\\equiv" to "≡", "\\sim" to "∼", "\\propto" to "∝",
    "\\sum" to "∑", "\\prod" to "∏", "\\int" to "∫", "\\partial" to "∂", "\\nabla" to "∇",
    "\\forall" to "∀", "\\exists" to "∃", "\\in" to "∈", "\\notin" to "∉",
    "\\subset" to "⊂", "\\subseteq" to "⊆", "\\cup" to "∪", "\\cap" to "∩", "\\emptyset" to "∅",
    "\\to" to "→", "\\rightarrow" to "→", "\\leftarrow" to "←", "\\Rightarrow" to "⇒", "\\Leftarrow" to "⇐",
    "\\leftrightarrow" to "↔", "\\Leftrightarrow" to "⇔", "\\mapsto" to "↦",
    "\\dots" to "…", "\\ldots" to "…", "\\cdots" to "⋯", "\\quad" to "  ", "\\qquad" to "    ",
    "\\," to " ", "\\;" to " ", "\\!" to "", "\\left" to "", "\\right" to "",
)

private val SUPERSCRIPTS = mapOf(
    '0' to '⁰', '1' to '¹', '2' to '²', '3' to '³', '4' to '⁴',
    '5' to '⁵', '6' to '⁶', '7' to '⁷', '8' to '⁸', '9' to '⁹',
    '+' to '⁺', '-' to '⁻', '=' to '⁼', '(' to '⁽', ')' to '⁾', 'n' to 'ⁿ', 'i' to 'ⁱ',
)

private val SUBSCRIPTS = mapOf(
    '0' to '₀', '1' to '₁', '2' to '₂', '3' to '₃', '4' to '₄',
    '5' to '₅', '6' to '₆', '7' to '₇', '8' to '₈', '9' to '₉',
    '+' to '₊', '-' to '₋', '=' to '₌', '(' to '₍', ')' to '₎', 'i' to 'ᵢ', 'n' to 'ₙ', 'x' to 'ₓ',
)

fun renderLatexToUnicode(raw: String): String {
    var s = raw.trim()
    // Unwrap \text{...}, \mathrm{...}, \mathbf{...}, \operatorname{...}
    s = s.replace(Regex("""\\(?:text|mathrm|mathbf|mathit|operatorname|mathbb)\{([^{}]*)\}"""), "$1")
    // Convert \frac{a}{b} -> (a)/(b)
    repeat(3) {
        s = s.replace(Regex("""\\frac\{([^{}]+)\}\{([^{}]+)\}"""), "($1)/($2)")
        s = s.replace(Regex("""\\sqrt\{([^{}]+)\}"""), "√($1)")
    }
    // Replace known LaTeX commands
    for ((cmd, sym) in LATEX_SYMBOLS) {
        s = s.replace(Regex("${Regex.escape(cmd)}(?![A-Za-z])"), sym)
    }
    // Superscripts ^{...} or ^x
    s = s.replace(Regex("""\^\{([^{}]+)\}""")) { m ->
        val inner = m.groupValues[1]
        if (inner.all { it in SUPERSCRIPTS }) inner.map { SUPERSCRIPTS[it]!! }.joinToString("") else "^($inner)"
    }
    s = s.replace(Regex("""\^([0-9n+-])""")) { m ->
        SUPERSCRIPTS[m.groupValues[1][0]]?.toString() ?: m.value
    }
    // Subscripts _{...} or _x
    s = s.replace(Regex("""_\{([^{}]+)\}""")) { m ->
        val inner = m.groupValues[1]
        if (inner.all { it in SUBSCRIPTS }) inner.map { SUBSCRIPTS[it]!! }.joinToString("") else "_($inner)"
    }
    s = s.replace(Regex("""_([0-9inx])""")) { m ->
        SUBSCRIPTS[m.groupValues[1][0]]?.toString() ?: m.value
    }
    // Clean remaining bare braces and double backslashes
    s = s.replace("\\\\", "\n").replace("{", "").replace("}", "")
    return s.trim()
}

private val CODE_KEYWORDS = setOf(
    // Python
    "and", "as", "assert", "async", "await", "break", "class", "continue", "def", "del",
    "elif", "else", "except", "False", "finally", "for", "from", "global", "if", "import",
    "in", "is", "lambda", "None", "nonlocal", "not", "or", "pass", "raise", "return",
    "True", "try", "while", "with", "yield", "match", "case",
    // JS/TS/Kotlin/Java/C/Rust/Go/Shell
    "const", "let", "var", "function", "fun", "val", "object", "interface", "enum", "struct",
    "impl", "fn", "pub", "mut", "use", "mod", "crate", "package", "private", "public",
    "protected", "internal", "override", "sealed", "data", "suspend", "switch", "default",
    "new", "this", "super", "null", "true", "false", "void", "static", "final", "export",
    "typeof", "instanceof", "throw", "catch", "do", "then", "fi", "done", "esac", "echo",
)

private val CODE_BUILTINS = setOf(
    "print", "len", "range", "list", "dict", "set", "tuple", "int", "float", "str", "bool",
    "bytes", "type", "isinstance", "enumerate", "zip", "map", "filter", "sum", "min", "max",
    "abs", "round", "sorted", "open", "super", "self", "cls", "Exception", "ValueError",
    "TypeError", "KeyError", "RuntimeError", "np", "plt", "pd", "ax", "fig", "scipy",
    "console", "window", "document", "Promise", "Array", "Object", "String", "Number",
)

private fun highlightCode(code: String, lang: String, isDark: Boolean): AnnotatedString = buildAnnotatedString {
    val cComment = if (isDark) Color(0xFF7F8C8D) else Color(0xFF6A737D)
    val cString = if (isDark) Color(0xFF98C379) else Color(0xFF22863A)
    val cKeyword = if (isDark) Color(0xFFC678DD) else Color(0xFFD73A49)
    val cBuiltin = if (isDark) Color(0xFF56B6C2) else Color(0xFF005CC5)
    val cNumber = if (isDark) Color(0xFFD19A66) else Color(0xFFE36209)
    val cDecorator = if (isDark) Color(0xFFE5C07B) else Color(0xFF6F42C1)
    val cFunc = if (isDark) Color(0xFF61AFEF) else Color(0xFF6F42C1)

    val isHashComment = lang.lowercase() in setOf("", "py", "python", "sh", "bash", "zsh", "yaml", "yml", "toml", "r", "ruby", "rb")
    val tokenPattern = buildString {
        // 1: triple-quoted strings
        append("""(""" + "\"\"\"[\\s\\S]*?\"\"\"|'''[\\s\\S]*?''')")
        // 2: comments (# or // or /* ... */)
        if (isHashComment) {
            append("""|(#[^\n]*)""")
        } else {
            append("""|(//[^\n]*|/\*[\s\S]*?\*/)""")
        }
        // 3: single/double quoted strings
        append("""|("(?:\\.|[^"\\\n])*"|'(?:\\.|[^'\\\n])*')""")
        // 4: decorators
        append("""|(@[A-Za-z_][A-Za-z0-9_.]*)""")
        // 5: numbers
        append("""|(\b0[xXbBoO][0-9a-fA-F_]+\b|\b\d+(?:\.\d+)?(?:[eE][+-]?\d+)?\b)""")
        // 6: identifiers (possibly followed by '(')
        append("""|(\b[A-Za-z_][A-Za-z0-9_]*\b)""")
    }
    val regex = Regex(tokenPattern)
    var last = 0
    for (m in regex.findAll(code)) {
        if (m.range.first > last) append(code.substring(last, m.range.first))
        when {
            m.groupValues[1].isNotEmpty() -> withStyle(SpanStyle(color = cString)) { append(m.groupValues[1]) }
            m.groupValues[2].isNotEmpty() -> withStyle(SpanStyle(color = cComment, fontStyle = FontStyle.Italic)) { append(m.groupValues[2]) }
            m.groupValues[3].isNotEmpty() -> withStyle(SpanStyle(color = cString)) { append(m.groupValues[3]) }
            m.groupValues[4].isNotEmpty() -> withStyle(SpanStyle(color = cDecorator)) { append(m.groupValues[4]) }
            m.groupValues[5].isNotEmpty() -> withStyle(SpanStyle(color = cNumber)) { append(m.groupValues[5]) }
            m.groupValues[6].isNotEmpty() -> {
                val word = m.groupValues[6]
                val nextIdx = m.range.last + 1
                val isCall = nextIdx < code.length && code[nextIdx] == '('
                when {
                    word in CODE_KEYWORDS -> withStyle(SpanStyle(color = cKeyword, fontWeight = FontWeight.SemiBold)) { append(word) }
                    word in CODE_BUILTINS -> withStyle(SpanStyle(color = cBuiltin)) { append(word) }
                    isCall -> withStyle(SpanStyle(color = cFunc)) { append(word) }
                    else -> append(word)
                }
            }
            else -> append(m.value)
        }
        last = m.range.last + 1
    }
    if (last < code.length) append(code.substring(last))
}

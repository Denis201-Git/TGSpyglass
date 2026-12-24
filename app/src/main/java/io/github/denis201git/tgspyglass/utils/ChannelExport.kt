package io.github.denis201git.tgspyglass.utils

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import io.github.denis201git.tgspyglass.data.ChannelRepository
import io.github.denis201git.tgspyglass.data.MessageRepository
import io.github.denis201git.tgspyglass.model.Channel
import io.github.denis201git.tgspyglass.model.Message
import io.github.denis201git.tgspyglass.model.TextLink
import io.github.denis201git.tgspyglass.model.TextStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

enum class ExportFormat(
    val extension: String,
    val mimeType: String
) {
    HTML("html", "text/html"),
    MARKDOWN("md", "text/markdown")
}

suspend fun exportChannelHistory(
    context: Context,
    channelId: String,
    format: ExportFormat
): Boolean = withContext(Dispatchers.IO) {
    val channel = ChannelRepository.getChannel(channelId)
    val messages = MessageRepository.getMessages(channelId)
    val content = when (format) {
        ExportFormat.HTML -> buildHtml(channel, channelId, messages)
        ExportFormat.MARKDOWN -> buildMarkdown(channel, channelId, messages)
    }
    val timestamp = DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss")
        .format(java.time.LocalDateTime.now())
    val safeChannelId = channelId.replace(Regex("""[^A-Za-z0-9._-]"""), "_")
    val fileName = "${safeChannelId}_${timestamp}.${format.extension}"

    saveTextToDownloads(context, fileName, content, format.mimeType)
}

private data class ExportSpan(
    val start: Int,
    val end: Int,
    val type: String
)

private data class ExportLink(
    val start: Int,
    val end: Int,
    val url: String
)

private fun buildHtml(
    channel: Channel?,
    channelId: String,
    messages: List<Message>
): String {
    val title = channel?.name?.takeIf { it.isNotBlank() } ?: "@$channelId"
    val exportedAt = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
        .format(java.time.LocalDateTime.now())

    val builder = StringBuilder()
    builder.append("<!DOCTYPE html>\n")
    builder.append("<html lang=\"en\">\n<head>\n")
    builder.append("<meta charset=\"utf-8\">\n")
    builder.append("<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">\n")
    builder.append("<title>").append(escapeHtml(title)).append("</title>\n")
    builder.append(
        """
        <style>
        body { font-family: system-ui, -apple-system, sans-serif; max-width: 860px; margin: 0 auto; padding: 24px; line-height: 1.55; color: #222; background: #fff; }
        header { margin-bottom: 24px; }
        h1 { margin: 0 0 8px; }
        .meta { color: #666; font-size: 0.9em; }
        article { border-bottom: 1px solid #ddd; padding: 18px 0; }
        .message-text { white-space: pre-wrap; overflow-wrap: anywhere; margin: 10px 0; }
        .media { margin-top: 8px; }
        .media a { display: block; overflow-wrap: anywhere; }
        .spoiler { background: #ddd; color: transparent; border-radius: 4px; }
        a { color: #1769aa; }
        </style>
        """.trimIndent()
    )
    builder.append("\n</head>\n<body>\n")
    builder.append("<header>\n")
    builder.append("<h1>").append(escapeHtml(title)).append("</h1>\n")
    builder.append("<div class=\"meta\">@").append(escapeHtml(channelId)).append(" · ")
        .append(escapeHtml(exportedAt)).append(" · ")
        .append(messages.size).append(" messages</div>\n")
    builder.append("</header>\n")

    messages.forEach { message ->
        builder.append("<article id=\"message-").append(message.messageId).append("\">\n")
        builder.append("<div class=\"meta\">")
        if (message.author.isNotBlank()) {
            builder.append("<strong>").append(escapeHtml(message.author)).append("</strong> · ")
        }
        builder.append(escapeHtml(message.publishedAt))
        if (message.url.isNotBlank()) {
            builder.append(" · <a href=\"").append(escapeHtmlAttr(message.url))
                .append("\">original</a>")
        }
        builder.append("</div>\n")
        builder.append("<div class=\"message-text\">")
            .append(renderHtmlText(message))
            .append("</div>\n")
        if (message.media.isNotEmpty()) {
            builder.append("<div class=\"media\">\n")
            message.media.forEach { media ->
                val url = media.url.takeIf { it.isNotBlank() }
                val label = media.title?.takeIf { it.isNotBlank() }
                    ?: media.description?.takeIf { it.isNotBlank() }
                    ?: media.type
                if (url != null) {
                    builder.append("<a href=\"").append(escapeHtmlAttr(url)).append("\">")
                        .append(escapeHtml(label)).append("</a>\n")
                }
            }
            builder.append("</div>\n")
        }
        builder.append("</article>\n")
    }

    builder.append("</body>\n</html>\n")
    return builder.toString()
}

private fun buildMarkdown(
    channel: Channel?,
    channelId: String,
    messages: List<Message>
): String {
    val title = channel?.name?.takeIf { it.isNotBlank() } ?: "@$channelId"
    val exportedAt = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
        .format(java.time.LocalDateTime.now())
    val builder = StringBuilder()

    builder.append("# ").append(title).append("\n\n")
    builder.append("- Channel: @").append(channelId).append("\n")
    builder.append("- Exported: ").append(exportedAt).append("\n")
    builder.append("- Messages: ").append(messages.size).append("\n\n")

    messages.forEach { message ->
        builder.append("---\n\n")
        builder.append("## Message #").append(message.messageId).append("\n\n")
        if (message.author.isNotBlank()) {
            builder.append("**Author:** ").append(message.author).append("  \n")
        }
        builder.append("**Date:** ").append(message.publishedAt).append("  \n")
        if (message.url.isNotBlank()) {
            builder.append("**Original:** [open](").append(message.url).append(")\n")
        }
        builder.append("\n")
        builder.append(renderMarkdownText(message)).append("\n")
        if (message.media.isNotEmpty()) {
            builder.append("\n**Media:**\n\n")
            message.media.forEach { media ->
                val url = media.url.takeIf { it.isNotBlank() } ?: return@forEach
                val label = media.title?.takeIf { it.isNotBlank() }
                    ?: media.description?.takeIf { it.isNotBlank() }
                    ?: media.type
                builder.append("- [").append(escapeMarkdown(label)).append("](")
                    .append(url).append(")\n")
            }
        }
        builder.append("\n")
    }

    return builder.toString()
}

private fun renderHtmlText(message: Message): String {
    val text = message.text
    if (text.isEmpty()) return ""
    val boundaries = sortedSetOf(0, text.length)
    val styles = normalizeStyles(text, message.formatting, boundaries)
    val links = normalizeLinks(text, message.links, boundaries)
    if (styles.isEmpty() && links.isEmpty()) return escapeHtml(text)

    val builder = StringBuilder()
    val points = boundaries.toList()
    for (index in 0 until points.lastIndex) {
        val start = points[index]
        val end = points[index + 1]
        if (start >= end) continue

        val activeStyles = styles.filter { it.start <= start && it.end >= end }
        val activeLink = links.lastOrNull { it.start <= start && it.end >= end }
        var content = escapeHtml(text.substring(start, end))

        activeStyles.forEach { style ->
            content = when (style.type) {
                "bold" -> "<strong>$content</strong>"
                "italic" -> "<em>$content</em>"
                "underline" -> "<u>$content</u>"
                "strikethrough" -> "<s>$content</s>"
                "code" -> "<code>$content</code>"
                "pre" -> "<pre>$content</pre>"
                "blockquote" -> "<blockquote>$content</blockquote>"
                "spoiler" -> "<span class=\"spoiler\">$content</span>"
                else -> content
            }
        }

        if (activeLink != null) {
            content = "<a href=\"${escapeHtmlAttr(activeLink.url)}\">$content</a>"
        }
        builder.append(content)
    }
    return builder.toString()
}

private fun renderMarkdownText(message: Message): String {
    val text = message.text
    if (text.isEmpty()) return ""
    val boundaries = sortedSetOf(0, text.length)
    val styles = normalizeStyles(text, message.formatting, boundaries)
    val links = normalizeLinks(text, message.links, boundaries)
    if (styles.isEmpty() && links.isEmpty()) return escapeMarkdown(text)

    val builder = StringBuilder()
    val points = boundaries.toList()
    for (index in 0 until points.lastIndex) {
        val start = points[index]
        val end = points[index + 1]
        if (start >= end) continue

        val activeStyles = styles.filter { it.start <= start && it.end >= end }
        val activeLink = links.lastOrNull { it.start <= start && it.end >= end }
        var content = escapeMarkdown(text.substring(start, end))

        activeStyles.forEach { style ->
            content = when (style.type) {
                "bold" -> "**$content**"
                "italic" -> "*$content*"
                "strikethrough" -> "~~$content~~"
                "underline" -> "<u>$content</u>"
                "code" -> "`$content`"
                "pre" -> "```\n$content\n```"
                "blockquote" -> "> $content"
                "spoiler" -> "<span class=\"spoiler\">$content</span>"
                else -> content
            }
        }

        if (activeLink != null) {
            content = "[$content](${activeLink.url})"
        }
        builder.append(content)
    }
    return builder.toString()
}

private fun normalizeStyles(
    text: String,
    formatting: List<TextStyle>,
    boundaries: MutableSet<Int>
): List<ExportSpan> {
    return formatting.mapNotNull { style ->
        val start = style.start.coerceIn(0, text.length)
        val end = (style.start + style.length).coerceIn(start, text.length)
        if (start >= end) {
            null
        } else {
            boundaries.add(start)
            boundaries.add(end)
            ExportSpan(start, end, style.type)
        }
    }
}

private fun normalizeLinks(
    text: String,
    links: List<TextLink>,
    boundaries: MutableSet<Int>
): List<ExportLink> {
    return links.mapNotNull { link ->
        val start = link.start.coerceIn(0, text.length)
        val end = (link.start + link.length).coerceIn(start, text.length)
        if (start >= end || link.url.isBlank()) {
            null
        } else {
            boundaries.add(start)
            boundaries.add(end)
            ExportLink(start, end, link.url)
        }
    }
}

private fun saveTextToDownloads(
    context: Context,
    fileName: String,
    content: String,
    mimeType: String
): Boolean {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, fileName)
            put(MediaStore.Downloads.MIME_TYPE, mimeType)
            put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
            put(MediaStore.Downloads.IS_PENDING, 1)
        }

        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: return false
        return try {
            resolver.openOutputStream(uri)?.use { output ->
                output.write(content.toByteArray(Charsets.UTF_8))
            } ?: return false
            values.clear()
            values.put(MediaStore.Downloads.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            true
        } catch (_: Exception) {
            runCatching { resolver.delete(uri, null, null) }
            false
        }
    }

    val directory = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: context.filesDir
    return runCatching {
        File(directory, fileName).writeText(content, Charsets.UTF_8)
        true
    }.getOrDefault(false)
}

private fun escapeHtml(value: String): String {
    return value
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
}

private fun escapeHtmlAttr(value: String): String {
    return escapeHtml(value).replace("'", "&#39;")
}

private fun escapeMarkdown(value: String): String {
    return value
        .replace("\\", "\\\\")
        .replace("`", "\\`")
        .replace("*", "\\*")
        .replace("_", "\\_")
        .replace("~", "\\~")
        .replace("[", "\\[")
        .replace("]", "\\]")
}

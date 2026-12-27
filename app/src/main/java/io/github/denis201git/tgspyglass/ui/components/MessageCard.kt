package io.github.denis201git.tgspyglass.ui.components

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import io.github.denis201git.tgspyglass.data.AppScope
import io.github.denis201git.tgspyglass.data.AppSnackbarManager
import io.github.denis201git.tgspyglass.data.preferences.MediaSettings
import io.github.denis201git.tgspyglass.data.preferences.MessageStyle
import io.github.denis201git.tgspyglass.model.Media
import io.github.denis201git.tgspyglass.model.Message
import io.github.denis201git.tgspyglass.model.TextLink
import io.github.denis201git.tgspyglass.model.TextStyle
import io.github.denis201git.tgspyglass.navigation.LocalAppNavigation
import io.github.denis201git.tgspyglass.ui.localization.LocalStrings
import io.github.denis201git.tgspyglass.utils.formatMessageDate
import io.github.denis201git.tgspyglass.utils.handleTelegramLink
import io.github.denis201git.tgspyglass.utils.openExternalLink
import kotlinx.coroutines.launch

private val LINK_REGEX = Regex(
    """(?:https?://|www\.|t\.me/|telegram\.me/)[^\s<>"']+""" +
        """|(?<![\w@./-])(?:[A-Za-z0-9](?:[A-Za-z0-9-]{0,61}[A-Za-z0-9])?\.)+""" +
        """(?:com|org|net|io|ru|me|dev|app|ai|co|uk|de|fr|tv|info|biz|xyz|site|online|store|blog|tech|cloud|link|page|su)""" +
        """(?:/[^\s<>"']*)?"""
)

private val TRAILING_PUNCTUATION = setOf('.', ',', ';', ':', '!', '?', ')', ']', '}', '"', '\'')

private data class LinkRange(
    val start: Int,
    val end: Int,
    val url: String
)

@Composable
private fun linkify(
    text: String,
    links: List<TextLink>,
    formatting: List<TextStyle>,
    revealedSpoilers: Set<String>,
    onSpoilerClick: (String) -> Unit,
    onLinkClick: (String) -> Unit
): AnnotatedString {
    val linkColor = MaterialTheme.colorScheme.primary
    val codeBackground = MaterialTheme.colorScheme.surfaceVariant
    val quoteBackground = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
    val spoilerBackground = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.15f)
    return remember(
        text,
        links,
        formatting,
        revealedSpoilers,
        onLinkClick,
        linkColor,
        codeBackground,
        quoteBackground,
        spoilerBackground
    ) {
        buildAnnotatedString {
            var lastIndex = 0
            buildLinkRanges(text, links).forEach { range ->
                if (range.start < lastIndex) return@forEach
                append(text.substring(lastIndex, range.start))
                withLink(
                    LinkAnnotation.Clickable(
                        tag = "link:${range.start}:${range.end}:${range.url}",
                        styles = TextLinkStyles(
                            style = SpanStyle(
                                color = linkColor,
                                textDecoration = TextDecoration.Underline
                            )
                        ),
                        linkInteractionListener = { onLinkClick(range.url) }
                    )
                ) {
                    append(text.substring(range.start, range.end))
                }
                lastIndex = range.end
            }
            append(text.substring(lastIndex))
            addFormattingSpans(
                text = text,
                formatting = formatting,
                codeBackground = codeBackground,
                quoteBackground = quoteBackground,
                spoilerBackground = spoilerBackground,
                revealedSpoilers = revealedSpoilers,
                onSpoilerClick = onSpoilerClick
            )
        }
    }
}

private data class NormalizedFormattingRange(
    val start: Int,
    val end: Int,
    val type: String
)

private fun spoilerKey(range: NormalizedFormattingRange): String {
    return "${range.start}:${range.end}"
}

private fun AnnotatedString.Builder.addFormattingSpans(
    text: String,
    formatting: List<TextStyle>,
    codeBackground: Color,
    quoteBackground: Color,
    spoilerBackground: Color,
    revealedSpoilers: Set<String>,
    onSpoilerClick: (String) -> Unit
) {
    if (text.isEmpty() || formatting.isEmpty()) return

    val boundaries = sortedSetOf(0, text.length)
    val ranges = formatting.mapNotNull { style ->
        val start = style.start.coerceIn(0, text.length)
        val end = (style.start + style.length).coerceIn(start, text.length)
        if (start >= end) {
            null
        } else {
            boundaries.add(start)
            boundaries.add(end)
            NormalizedFormattingRange(start, end, style.type)
        }
    }

    if (ranges.isEmpty()) return

    val points = boundaries.toList()
    for (index in 0 until points.lastIndex) {
        val start = points[index]
        val end = points[index + 1]
        if (start >= end) continue

        val activeRanges = ranges.filter { it.start <= start && it.end >= end }
        val activeTypes = activeRanges.map { it.type }.toSet()
        val hasHiddenSpoiler = activeRanges.any {
            it.type == "spoiler" && spoilerKey(it) !in revealedSpoilers
        }
        val effectiveTypes = if (hasHiddenSpoiler) {
            activeTypes
        } else {
            activeTypes - "spoiler"
        }

        val style = formattingSpanStyle(
            activeTypes = effectiveTypes,
            codeBackground = codeBackground,
            quoteBackground = quoteBackground,
            spoilerBackground = spoilerBackground
        )

        if (style != null) {
            addStyle(style, start, end)
        }
    }

    ranges
        .filter { it.type == "spoiler" }
        .forEach { range ->
            val key = spoilerKey(range)
            addLink(
                LinkAnnotation.Clickable(
                    tag = "spoiler:$key",
                    styles = TextLinkStyles(style = SpanStyle()),
                    linkInteractionListener = { onSpoilerClick(key) }
                ),
                range.start,
                range.end
            )
        }
}

private fun formattingSpanStyle(
    activeTypes: Set<String>,
    codeBackground: Color,
    quoteBackground: Color,
    spoilerBackground: Color
): SpanStyle? {
    var style = SpanStyle()
    var hasStyle = false

    fun apply(part: SpanStyle) {
        style = style.merge(part)
        hasStyle = true
    }

    if ("bold" in activeTypes) {
        apply(SpanStyle(fontWeight = FontWeight.Bold))
    }
    if ("italic" in activeTypes) {
        apply(SpanStyle(fontStyle = FontStyle.Italic))
    }

    val decorations = buildList {
        if ("underline" in activeTypes) add(TextDecoration.Underline)
        if ("strikethrough" in activeTypes) add(TextDecoration.LineThrough)
    }
    if (decorations.isNotEmpty()) {
        apply(SpanStyle(textDecoration = TextDecoration.combine(decorations)))
    }

    if ("blockquote" in activeTypes) {
        apply(SpanStyle(background = quoteBackground))
    }

    if ("code" in activeTypes || "pre" in activeTypes) {
        apply(
            SpanStyle(
                fontFamily = FontFamily.Monospace,
                background = codeBackground
            )
        )
    }

    if ("spoiler" in activeTypes) {
        apply(
            SpanStyle(
                color = Color.Transparent,
                background = spoilerBackground
            )
        )
    }

    return if (hasStyle) style else null
}

private fun buildLinkRanges(
    text: String,
    links: List<TextLink>
): List<LinkRange> {
    val ranges = mutableListOf<LinkRange>()

    links.forEach { link ->
        val start = link.start.coerceIn(0, text.length)
        val end = (link.start + link.length).coerceIn(start, text.length)
        if (start < end && link.url.isNotBlank()) {
            ranges += LinkRange(start, end, link.url)
        }
    }

    LINK_REGEX.findAll(text).forEach { match ->
        val raw = match.value.trimEnd { it in TRAILING_PUNCTUATION }
        if (raw.isEmpty()) return@forEach
        val start = match.range.first
        val end = start + raw.length
        if (ranges.any { start < it.end && end > it.start }) return@forEach
        val url =
            if (raw.startsWith("http://") || raw.startsWith("https://")) raw
            else "https://$raw"
        ranges += LinkRange(start, end, url)
    }

    return ranges.sortedBy { it.start }
}

@Composable
fun MessageCard(
    message: Message,
    versionsCount: Int,
    mediaSettings: MediaSettings,
    messageStyle: MessageStyle = MessageStyle.CLASSIC,
    isHighlighted: Boolean = false,
    currentChannelId: String = "",
    onJumpToMessage: (Int) -> Boolean = { false },
    onPreviousVersion: (() -> Unit)? = null,
    onNextVersion: (() -> Unit)? = null
) {

    val context = LocalContext.current

    val strings = LocalStrings.current

    val scope = rememberCoroutineScope()

    val appNavigation = LocalAppNavigation.current

    fun handleLink(url: String, forceExternal: Boolean = false) {
        if (url.isBlank()) return
        if (forceExternal) {
            openExternalLink(context, url)
            return
        }

        AppScope.scope.launch {
            val handled = handleTelegramLink(
                context = context,
                url = url,
                openChannel = { channelId, messageId ->
                    if (channelId.equals(currentChannelId, ignoreCase = true)) {
                        if (messageId != null && !onJumpToMessage(messageId)) {
                            AppScope.scope.launch {
                                AppSnackbarManager.show(
                                    message = strings.messageNotFound,
                                    isError = true
                                )
                            }
                        }
                    } else {
                        appNavigation.openChannel(channelId, messageId)
                    }
                },
                onMessageNotFound = {
                    AppScope.scope.launch {
                        AppSnackbarManager.show(
                            message = strings.messageNotFound,
                            isError = true
                        )
                    }
                }
            )
            if (!handled) {
                openExternalLink(context, url)
            }
        }
    }

    var showCopyButton by remember(message.id) {
        mutableStateOf(false)
    }

    var revealedSpoilers by remember(message.id, message.version) {
        mutableStateOf(emptySet<String>())
    }

    var viewerMedia by remember(message.id) {
        mutableStateOf<Media?>(null)
    }

    var viewerVideo by remember(message.id) {
        mutableStateOf<Media?>(null)
    }

    val openMedia: (Media) -> Unit = { media ->

        when (media.type) {

            "photo" -> viewerMedia = media

            "video" -> {

                if (media.url.isBlank()) {

                    scope.launch {
                        AppSnackbarManager.show(strings.videoPlayerNotFound, isError = true)
                    }

                } else {

                    viewerVideo = media

                }

            }

            "file", "document" -> {
                openExternalLink(context, media.url.ifBlank { message.url })
            }

            else -> handleLink(media.url.ifBlank { message.url })

        }

    }

    val highlightAnimationSpec = tween<androidx.compose.ui.graphics.Color>(durationMillis = 180)

    val classicBackground by animateColorAsState(
        targetValue = if (isHighlighted) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerHigh
        },
        animationSpec = highlightAnimationSpec,
        label = "messageHighlightClassic"
    )

    val borderlessHighlight by animateColorAsState(
        targetValue = if (isHighlighted) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            Color.Transparent
        },
        animationSpec = highlightAnimationSpec,
        label = "messageHighlightBorderless"
    )

    val containerModifier = when (messageStyle) {

        MessageStyle.CLASSIC -> Modifier
            .fillMaxWidth()
            .padding(
                horizontal = 8.dp,
                vertical = 4.dp
            )
            .clip(RoundedCornerShape(12.dp))
            .background(classicBackground)
            .padding(
                horizontal = 12.dp,
                vertical = 10.dp
            )

        MessageStyle.BORDERLESS -> Modifier
            .fillMaxWidth()
            .padding(
                horizontal = 16.dp,
                vertical = 10.dp
            )
            .clip(RoundedCornerShape(12.dp))
            .background(borderlessHighlight)

    }

    Column(

        modifier = containerModifier

    ) {


        Text(
            text = message.author,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary
        )


        if (message.notSupported) {
            val postUrl = message.url.ifBlank {
                "https://t.me/${message.channelTelegramId}/${message.messageId}"
            }
            Text(
                text = strings.openPostInTelegram,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f))
                    .clickable { openExternalLink(context, postUrl) }
                    .padding(horizontal = 12.dp, vertical = 10.dp)
            )
        }

        message.forward?.let { forward ->
            Text(
                text = buildString {
                    append(strings.forwardedFrom)
                    if (forward.name.isNotBlank()) {
                        append(" ")
                        append(forward.name)
                    }
                },
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .padding(top = 6.dp)
                    .clickable(enabled = forward.url.isNotBlank()) {
                        handleLink(forward.url)
                    }
            )
        }

        message.reply?.let { reply ->
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f))
                    .clickable { handleLink(reply.url) }
                    .padding(horizontal = 10.dp, vertical = 6.dp)
            ) {
                Text(
                    text = reply.author.ifBlank { "Reply" },
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
                if (reply.text.isNotBlank()) {
                    Text(
                        text = reply.text,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 6.dp)
                .clickable(enabled = message.text.isNotBlank()) {
                    showCopyButton = !showCopyButton
                }
        ) {

            Text(

                text = linkify(
                    text = message.text,
                    links = message.links,
                    formatting = message.formatting,
                    revealedSpoilers = revealedSpoilers,
                    onSpoilerClick = { key ->
                        revealedSpoilers = if (key in revealedSpoilers) {
                            revealedSpoilers - key
                        } else {
                            revealedSpoilers + key
                        }
                    },
                    onLinkClick = { url -> handleLink(url) }
                ),

                style = MaterialTheme.typography.bodyLarge,

                modifier = Modifier
                    .fillMaxWidth()

            )

            if (showCopyButton) {

                TextButton(
                    onClick = {
                        val clipboard = context.getSystemService(
                            Context.CLIPBOARD_SERVICE
                        ) as android.content.ClipboardManager

                        clipboard.setPrimaryClip(
                            ClipData.newPlainText("TGParser", message.text)
                        )

                        showCopyButton = false

                        scope.launch {
                            AppSnackbarManager.show(strings.copied)
                        }
                    }
                ) {

                    Text(text = strings.copy)

                }

            }

        }

        message.media.forEach { media ->

            MediaPreview(
                media = media,
                mediaSettings = mediaSettings,
                onClick = {
                    openMedia(media)
                }
            )

        }

        viewerMedia?.let { media ->

            PhotoViewerDialog(
                media = media,
                onDismiss = {
                    viewerMedia = null
                }
            )

        }

        viewerVideo?.let { media ->

            VideoViewerDialog(
                media = media,
                onDismiss = {
                    viewerVideo = null
                }
            )

        }


        Row(

            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 8.dp),

            verticalAlignment = Alignment.CenterVertically

        ) {

            Text(

                text = "👁 ${message.views}   ${formatMessageDate(message.publishedAt)}",

                style = MaterialTheme.typography.labelSmall,

                color = MaterialTheme.colorScheme.onSurfaceVariant

            )

            Spacer(
                modifier = Modifier.weight(1f)
            )

            if (versionsCount > 1) {

                IconButton(

                    onClick = {
                        onPreviousVersion?.invoke()
                    },

                    enabled = message.version > 1

                ) {

                    Icon(

                        imageVector = AppIcons.KeyboardArrowLeft(),

                        contentDescription = "Previous version",

                        tint =
                            if (message.version > 1)
                                MaterialTheme.colorScheme.onSurfaceVariant
                            else
                                MaterialTheme.colorScheme.outline

                    )

                }

                Text(

                    text = "Version ${message.version} of $versionsCount",

                    style = MaterialTheme.typography.labelSmall,

                    color = MaterialTheme.colorScheme.onSurfaceVariant

                )

                IconButton(

                    onClick = {
                        onNextVersion?.invoke()
                    },

                    enabled = message.isEdited

                ) {

                    Icon(

                        imageVector = AppIcons.KeyboardArrowRight(),

                        contentDescription = "Next version",

                        tint =
                            if (message.isEdited)
                                MaterialTheme.colorScheme.onSurfaceVariant
                            else
                                MaterialTheme.colorScheme.outline

                    )

                }

            }

            if (message.isDeleted) {

                Icon(

                    imageVector = AppIcons.Delete(),

                    contentDescription = "Deleted",

                    modifier = Modifier.size(16.dp),

                    tint = MaterialTheme.colorScheme.outline

                )

            }

        }

    }

}

private fun openLink(context: Context, url: String): Boolean {
    if (url.isBlank()) {
        return false
    }

    return try {
        context.startActivity(
            Intent(Intent.ACTION_VIEW, url.toUri())
        )
        true
    } catch (e: ActivityNotFoundException) {
        false
    }
}

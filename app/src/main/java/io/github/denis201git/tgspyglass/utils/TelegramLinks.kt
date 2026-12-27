package io.github.denis201git.tgspyglass.utils

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import androidx.core.net.toUri
import io.github.denis201git.tgspyglass.data.ChannelRepository
import io.github.denis201git.tgspyglass.data.MessageRepository
import java.net.URI

data class TelegramLinkTarget(
    val channelId: String,
    val messageId: Int? = null
)

fun parseTelegramLink(rawUrl: String): TelegramLinkTarget? {
    val trimmed = rawUrl.trim()
    if (trimmed.isEmpty()) return null

    val normalized = when {
        trimmed.startsWith("//") -> "https:$trimmed"
        trimmed.startsWith("http://") || trimmed.startsWith("https://") -> trimmed
        else -> "https://$trimmed"
    }

    val uri = runCatching { URI(normalized) }.getOrNull() ?: return null
    val host = uri.host?.lowercase() ?: return null
    if (host !in setOf("t.me", "www.t.me", "telegram.me", "www.telegram.me")) {
        return null
    }

    var parts = uri.path
        .orEmpty()
        .trim('/')
        .split('/')
        .filter { it.isNotBlank() }

    if (parts.firstOrNull() == "s") {
        parts = parts.drop(1)
    }
    if (parts.isEmpty()) return null

    val channel = parts[0]
    if (channel.startsWith("+") || channel.equals("joinchat", ignoreCase = true)) {
        return null
    }

    val messageId = when {
        parts.size >= 2 -> parts[1].toIntOrNull() ?: return null
        else -> null
    }

    return TelegramLinkTarget(
        channelId = channel,
        messageId = messageId
    )
}

fun openExternalLink(context: Context, url: String): Boolean {
    if (url.isBlank()) return false

    return try {
        context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri()))
        true
    } catch (_: ActivityNotFoundException) {
        false
    } catch (_: Exception) {
        false
    }
}

suspend fun handleTelegramLink(
    context: Context,
    url: String,
    openChannel: (String, Int?) -> Unit,
    onMessageNotFound: () -> Unit
): Boolean {
    val target = parseTelegramLink(url) ?: return false

    val savedChannel = ChannelRepository.getChannel(target.channelId)
        ?: ChannelRepository.getChannels().firstOrNull {
            it.telegramId.equals(target.channelId, ignoreCase = true)
        }
        ?: return false

    val messageId = target.messageId
    if (messageId != null) {
        if (!MessageRepository.messageExists(savedChannel.telegramId, messageId)) {
            openChannel(savedChannel.telegramId, null)
            onMessageNotFound()
            return true
        }
        openChannel(savedChannel.telegramId, messageId)
    } else {
        openChannel(savedChannel.telegramId, null)
    }

    return true
}

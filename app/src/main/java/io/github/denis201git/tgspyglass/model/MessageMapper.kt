package io.github.denis201git.tgspyglass.model

fun ParserMessage.toMessage(
    savedAt: String
): Message {

    return Message(

        channelTelegramId = channelUsername,

        messageId = messageId,

        text = text,

        links = links.map { it.toTextLink() },

        formatting = formatting.map { it.toTextStyle() },

        reply = reply?.toMessageReply(),

        forward = forward?.toMessageForward(),

        notSupported = notSupported,

        publishedAt = publishedAt,

        savedAt = savedAt,

        views = views,

        media = media.map { it.toMedia() },

        author = author,

        url = url

    )

}

fun ParserMedia.toMedia(): Media {

    return Media(

        type = type,

        url = url,

        thumbUrl = thumbUrl,

        duration = duration,

        title = title,

        description = description,

        notSupported = notSupported

    )

}
fun ParserLink.toTextLink(): TextLink {

    return TextLink(
        start = start,
        length = length,
        url = url
    )

}

fun ParserStyle.toTextStyle(): TextStyle {

    return TextStyle(
        start = start,
        length = length,
        type = type
    )

}

fun ParserReply.toMessageReply(): MessageReply {

    return MessageReply(
        channel = channel,
        messageId = messageId,
        author = author,
        text = text,
        url = url
    )

}

fun ParserForward.toMessageForward(): MessageForward {

    return MessageForward(
        name = name,
        channel = channel,
        messageId = messageId,
        url = url
    )

}

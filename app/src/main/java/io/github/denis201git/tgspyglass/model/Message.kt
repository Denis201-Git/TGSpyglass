package io.github.denis201git.tgspyglass.model

import kotlinx.serialization.Serializable

data class Message(

    val id: Long = 0L,

    val channelTelegramId: String,

    val messageId: Int,

    val version: Int = 1,

    val text: String,

    val links: List<TextLink> = emptyList(),

    val formatting: List<TextStyle> = emptyList(),

    val reply: MessageReply? = null,

    val forward: MessageForward? = null,

    val notSupported: Boolean = false,

    val publishedAt: String,

    val savedAt: String,

    val isEdited: Boolean = false,

    val isDeleted: Boolean = false,

    val views: String,

    val media: List<Media>,

    val author: String,

    val url: String

)

@Serializable
data class TextLink(

    val start: Int,

    val length: Int,

    val url: String

)

@Serializable
data class TextStyle(

    val start: Int,

    val length: Int,

    val type: String

)

@Serializable
data class MessageReply(

    val channel: String = "",

    val messageId: Int = 0,

    val author: String = "",

    val text: String = "",

    val url: String = ""

)

@Serializable
data class MessageForward(

    val name: String = "",

    val channel: String = "",

    val messageId: Int = 0,

    val url: String = ""

)

data class Media(

    val type: String,

    val url: String,

    val thumbUrl: String? = null,

    val duration: String? = null,

    val title: String? = null,

    val description: String? = null,

    val notSupported: Boolean = false

)
package io.github.denis201git.tgspyglass.data

import android.util.Log
import androidx.room.withTransaction
import io.github.denis201git.tgspyglass.data.database.AppDatabaseProvider
import io.github.denis201git.tgspyglass.data.database.entity.MediaEntity
import io.github.denis201git.tgspyglass.data.database.entity.MessageEntity
import io.github.denis201git.tgspyglass.data.database.relation.MessageWithMedia
import io.github.denis201git.tgspyglass.model.Media
import io.github.denis201git.tgspyglass.model.Message
import io.github.denis201git.tgspyglass.model.MessageForward
import io.github.denis201git.tgspyglass.model.MessageReply
import io.github.denis201git.tgspyglass.model.ParserMessage
import io.github.denis201git.tgspyglass.model.TextLink
import io.github.denis201git.tgspyglass.model.TextStyle
import io.github.denis201git.tgspyglass.model.toMedia
import io.github.denis201git.tgspyglass.model.toMessageForward
import io.github.denis201git.tgspyglass.model.toMessageReply
import io.github.denis201git.tgspyglass.model.toTextLink
import io.github.denis201git.tgspyglass.model.toTextStyle
import io.github.denis201git.tgspyglass.utils.currentIsoTimestamp
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.map

object MessageRepository {

    private val database
        get() = AppDatabaseProvider.get()

    private val messageDao
        get() = database.messageDao()

    private val mediaDao
        get() = database.mediaDao()

    private val json = Json {
        ignoreUnknownKeys = true
    }

    suspend fun getMessages(
        channelTelegramId: String
    ): List<Message> {

        return messageDao
            .getLatestMessages(channelTelegramId)
            .map { it.toModel() }
    }

    suspend fun getMessageVersions(
        channelTelegramId: String,
        messageId: Int
    ): List<Message> {

        return messageDao
            .getMessageVersions(
                channelTelegramId = channelTelegramId,
                messageId = messageId
            )
            .map { it.toModel() }
    }

    suspend fun getMaxMessageId(
        channelTelegramId: String
    ): Int? {

        return messageDao.getMaxMessageId(channelTelegramId)
    }

    suspend fun countMessages(
        channelTelegramId: String
    ): Int {

        return messageDao.countMessages(channelTelegramId)
    }

    suspend fun messageExists(
        channelTelegramId: String,
        messageId: Int
    ): Boolean {

        return messageDao.messageExists(channelTelegramId, messageId)
    }

    suspend fun getLatestChannelMessage(
        channelTelegramId: String
    ): Message? {

        return messageDao
            .getLatestChannelMessage(channelTelegramId)
            ?.toModel()
    }

    fun getMessagesPager(
        channelTelegramId: String
    ): Flow<PagingData<Message>> {

        return Pager(
            config = PagingConfig(
                pageSize = 20,
                prefetchDistance = 10,
                initialLoadSize = 20,
                enablePlaceholders = false
            )
        ) {
            messageDao.pagingLatestMessages(channelTelegramId)
        }.flow.map { pagingData ->
            pagingData.map { messageWithMedia ->
                messageWithMedia.toModel()
            }
        }
    }

    suspend fun countVersions(
        channelTelegramId: String,
        messageId: Int
    ): Int {

        val cacheKey = channelTelegramId to messageId
        versionCountsCache[cacheKey]?.let { return it }

        return messageDao.countVersions(
            channelTelegramId = channelTelegramId,
            messageId = messageId
        ).also {
            versionCountsCache[cacheKey] = it
        }
    }

    private val versionCountsCache =
        mutableMapOf<Pair<String, Int>, Int>()

    suspend fun deleteMessages(
        channelTelegramId: String
    ) {
        messageDao.deleteForChannel(channelTelegramId)
    }

    suspend fun getMessageVersion(
        channelTelegramId: String,
        messageId: Int,
        version: Int
    ): Message? {

        return messageDao
            .getMessageVersion(
                channelTelegramId = channelTelegramId,
                messageId = messageId,
                version = version
            )
            ?.toModel()
    }

    suspend fun getLatestMessage(
        channelTelegramId: String,
        messageId: Int
    ): Message? {

        return messageDao
            .getLatestMessage(
                channelTelegramId = channelTelegramId,
                messageId = messageId
            )
            ?.toModel()
    }

    suspend fun syncMessages(
        channelTelegramId: String,
        parserMessages: List<ParserMessage>
    ) {
        database.withTransaction {
            syncMessagesInternal(
                channelTelegramId = channelTelegramId,
                parserMessages = parserMessages
            )
        }
    }

    internal suspend fun syncMessagesInternal(
        channelTelegramId: String,
        parserMessages: List<ParserMessage>
    ) {

        if (parserMessages.isEmpty()) {
            return
        }

        val parserIds = parserMessages
            .map { it.messageId }
            .toSet()

        for (parser in parserMessages) {

            val currentWithMedia = messageDao.getLatestMessage(
                channelTelegramId = channelTelegramId,
                messageId = parser.messageId
            )

            if (currentWithMedia == null) {

                val message = createNewMessage(
                    channelTelegramId = channelTelegramId,
                    parser = parser
                )

                insertMessage(message)

                continue
            }

            val current = currentWithMedia.toModel()

            var currentEntity = currentWithMedia.message

            if (current.isDeleted) {

                currentEntity = currentEntity.copy(
                    isDeleted = false
                )

                messageDao.update(currentEntity)
            }

            if (contentChanged(current, parser)) {

                currentEntity = currentEntity.copy(
                    isEdited = true
                )

                messageDao.update(currentEntity)

                val nextVersion = createNextVersion(
                    current = current,
                    parser = parser
                )

                insertMessage(nextVersion)

                continue
            }

            if (viewsChanged(current, parser)) {

                currentEntity = currentEntity.copy(
                    views = parser.views
                )

                messageDao.update(currentEntity)
            }
        }

        val currentMessages = messageDao.getLatestMessagesInRange(
            channelTelegramId = channelTelegramId,
            minMessageId = parserMessages.minOf { it.messageId },
            maxMessageId = parserMessages.maxOf { it.messageId }
        )

        currentMessages.forEach { message ->

            if (
                !message.isDeleted &&
                message.messageId !in parserIds
            ) {
                markDeleted(message)
            }
        }

        versionCountsCache.keys.removeAll { it.first == channelTelegramId }
    }

    private suspend fun insertMessage(
        message: Message
    ) {

        val messageEntity = message.toEntity()

        val messageDatabaseId = messageDao.insert(
            messageEntity
        )

        val mediaEntities = message.media.map { media ->

            media.toEntity(
                messageId = messageDatabaseId
            )

        }

        if (mediaEntities.isNotEmpty()) {
            mediaDao.insertAll(
                mediaEntities
            )
        }
    }

    private fun createNewMessage(
        channelTelegramId: String,
        parser: ParserMessage
    ): Message {

        return Message(
            channelTelegramId = channelTelegramId,
            messageId = parser.messageId,
            version = 1,
            text = parser.text,
            links = parser.links.map { it.toTextLink() },
            formatting = parser.formatting.map { it.toTextStyle() },
            reply = parser.reply?.toMessageReply(),
            forward = parser.forward?.toMessageForward(),
            notSupported = parser.notSupported,
            publishedAt = parser.publishedAt,
            savedAt = currentIsoTimestamp(),
            views = parser.views,
            media = parser.media.map { it.toMedia() },
            author = parser.author,
            url = parser.url
        )
    }

    private fun contentChanged(
        current: Message,
        parser: ParserMessage
    ): Boolean {

        return current.text != parser.text ||
                current.links != parser.links.map { it.toTextLink() } ||
                current.formatting != parser.formatting.map { it.toTextStyle() } ||
                current.reply != parser.reply?.toMessageReply() ||
                current.forward != parser.forward?.toMessageForward() ||
                current.notSupported != parser.notSupported ||
                current.media != parser.media.map { it.toMedia() } ||
                current.author != parser.author ||
                current.url != parser.url ||
                current.publishedAt != parser.publishedAt
    }

    private fun viewsChanged(
        current: Message,
        parser: ParserMessage
    ): Boolean {

        return current.views != parser.views
    }

    private fun createNextVersion(
        current: Message,
        parser: ParserMessage
    ): Message {

        return Message(
            channelTelegramId = current.channelTelegramId,
            messageId = current.messageId,
            version = current.version + 1,
            text = parser.text,
            links = parser.links.map { it.toTextLink() },
            formatting = parser.formatting.map { it.toTextStyle() },
            reply = parser.reply?.toMessageReply(),
            forward = parser.forward?.toMessageForward(),
            notSupported = parser.notSupported,
            publishedAt = parser.publishedAt,
            savedAt = currentIsoTimestamp(),
            isEdited = false,
            isDeleted = false,
            views = parser.views,
            media = parser.media.map { it.toMedia() },
            author = parser.author,
            url = parser.url
        )
    }

    private suspend fun markDeleted(
        message: MessageEntity
    ) {

        messageDao.update(
            message.copy(
                isDeleted = true
            )
        )

        Log.d(
            "TGParser",
            "Message ${message.messageId} marked as deleted"
        )
    }

    private fun Message.toEntity(): MessageEntity {

        return MessageEntity(
            id = id,
            channelTelegramId = channelTelegramId,
            messageId = messageId,
            version = version,
            text = text,
            publishedAt = publishedAt,
            savedAt = savedAt,
            isEdited = isEdited,
            isDeleted = isDeleted,
            views = views,
            author = author,
            url = url,
            links = encodeLinks(links),
            formatting = encodeFormatting(formatting),
            reply = encodeReply(reply),
            forward = encodeForward(forward),
            notSupported = notSupported
        )
    }

    private fun encodeLinks(links: List<TextLink>): String {

        return if (links.isEmpty()) {
            ""
        } else {
            json.encodeToString(links)
        }
    }

    private fun decodeLinks(links: String): List<TextLink> {

        if (links.isBlank()) {
            return emptyList()
        }

        return runCatching {
            json.decodeFromString<List<TextLink>>(links)
        }.getOrDefault(emptyList())
    }

    private fun encodeFormatting(formatting: List<TextStyle>): String {

        return if (formatting.isEmpty()) {
            ""
        } else {
            json.encodeToString(formatting)
        }
    }

    private fun decodeFormatting(formatting: String): List<TextStyle> {

        if (formatting.isBlank()) {
            return emptyList()
        }

        return runCatching {
            json.decodeFromString<List<TextStyle>>(formatting)
        }.getOrDefault(emptyList())
    }

    private fun encodeReply(reply: MessageReply?): String {

        return if (reply == null) {
            ""
        } else {
            json.encodeToString(reply)
        }
    }

    private fun decodeReply(reply: String): MessageReply? {

        if (reply.isBlank()) {
            return null
        }

        return runCatching {
            json.decodeFromString<MessageReply>(reply)
        }.getOrNull()
    }

    private fun encodeForward(forward: MessageForward?): String {

        return if (forward == null) {
            ""
        } else {
            json.encodeToString(forward)
        }
    }

    private fun decodeForward(forward: String): MessageForward? {

        if (forward.isBlank()) {
            return null
        }

        return runCatching {
            json.decodeFromString<MessageForward>(forward)
        }.getOrNull()
    }

    private fun Media.toEntity(
        messageId: Long
    ): MediaEntity {

        return MediaEntity(
            messageId = messageId,
            type = type,
            url = url,
            thumbUrl = thumbUrl,
            duration = duration,
            title = title,
            description = description,
            notSupported = notSupported
        )
    }

    private fun MessageEntity.toModel(): Message {

        return Message(
            id = id,
            channelTelegramId = channelTelegramId,
            messageId = messageId,
            version = version,
            text = text,
            links = decodeLinks(links),
            formatting = decodeFormatting(formatting),
            reply = decodeReply(reply),
            forward = decodeForward(forward),
            notSupported = notSupported,
            publishedAt = publishedAt,
            savedAt = savedAt,
            isEdited = isEdited,
            isDeleted = isDeleted,
            views = views,
            media = emptyList(),
            author = author,
            url = url
        )
    }

    private fun MessageWithMedia.toModel(): Message {

        return Message(
            id = message.id,
            channelTelegramId = message.channelTelegramId,
            messageId = message.messageId,
            version = message.version,
            text = message.text,
            links = decodeLinks(message.links),
            formatting = decodeFormatting(message.formatting),
            reply = decodeReply(message.reply),
            forward = decodeForward(message.forward),
            notSupported = message.notSupported,
            publishedAt = message.publishedAt,
            savedAt = message.savedAt,
            isEdited = message.isEdited,
            isDeleted = message.isDeleted,
            views = message.views,
            media = media.map { mediaEntity ->
                Media(
                    type = mediaEntity.type,
                    url = mediaEntity.url,
                    thumbUrl = mediaEntity.thumbUrl,
                    duration = mediaEntity.duration,
                    title = mediaEntity.title,
                    description = mediaEntity.description,
                    notSupported = mediaEntity.notSupported
                )
            },
            author = message.author,
            url = message.url
        )
    }
}
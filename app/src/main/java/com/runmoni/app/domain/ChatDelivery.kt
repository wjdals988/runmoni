package com.runmoni.app.domain

import java.util.UUID

/** One identifier per explicit send, including its retries. Two sends of the same sentence differ. */
internal fun newMessageId(): String = UUID.randomUUID().toString().replace("-", "").take(20)

interface ChatDelivery {
    suspend fun deliver(roomId: String, account: String, backend: CommunityBackend, body: String,
                        notice: Boolean, messageId: String): Boolean

    /** An unavailable or incomplete archive is not an empty month. */
    suspend fun challengePosts(roomId: String, account: String, backend: CommunityBackend,
                               from: Long, until: Long): List<ChatMessage>?
}

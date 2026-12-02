package com.hfad.starlit.adapter

import androidx.recyclerview.widget.DiffUtil
import com.hfad.starlit.data.model.chat.ChatMessage

internal data class ChatMessagePayload(
    val contentChanged: Boolean = false,
    val statusChanged: Boolean = false,
    val thinkingChanged: Boolean = false
) {
    companion object {
        /** Unknown payloads require a full bind; RecyclerView can merge several updates. */
        fun merge(payloads: List<Any>): ChatMessagePayload? {
            if (payloads.isEmpty() || payloads.any { it !is ChatMessagePayload }) return null
            return payloads.filterIsInstance<ChatMessagePayload>().fold(ChatMessagePayload()) { merged, next ->
                ChatMessagePayload(
                    merged.contentChanged || next.contentChanged,
                    merged.statusChanged || next.statusChanged,
                    merged.thinkingChanged || next.thinkingChanged
                )
            }
        }
    }
}

class ChatMessageDiffCallback : DiffUtil.ItemCallback<ChatMessage>() {
    override fun areItemsTheSame(oldItem: ChatMessage, newItem: ChatMessage): Boolean =
        oldItem.messageId == newItem.messageId

    override fun areContentsTheSame(oldItem: ChatMessage, newItem: ChatMessage): Boolean =
        oldItem == newItem

    override fun getChangePayload(oldItem: ChatMessage, newItem: ChatMessage): Any? {
        if (oldItem.role != ChatMessage.ROLE_ASSISTANT || oldItem.generateTaskState != null ||
            oldItem.isStreaming != newItem.isStreaming ||
            (oldItem.isStreaming && oldItem.content.isBlank()) !=
            (newItem.isStreaming && newItem.content.isBlank())
        ) return null

        // Any field outside the supported partial updates (including future fields) needs a full bind.
        if (oldItem.copy(
                content = newItem.content,
                statusText = newItem.statusText,
                showStatusLoader = newItem.showStatusLoader,
                thinking = newItem.thinking
            ) != newItem
        ) return null

        return ChatMessagePayload(
            contentChanged = oldItem.content != newItem.content,
            statusChanged = oldItem.statusText != newItem.statusText ||
                oldItem.showStatusLoader != newItem.showStatusLoader,
            thinkingChanged = oldItem.thinking != newItem.thinking
        ).takeIf { it.contentChanged || it.statusChanged || it.thinkingChanged }
    }
}

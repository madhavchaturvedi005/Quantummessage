package com.example.data.cloud

data class CloudUser(
    val uid: String,
    val username: String,
    val displayName: String,
    val avatarId: Int,
    val email: String = "",
    val kyberPublicKey: String = "",
    val kyberFingerprint: String = "",
    val kemAlg: String = "ML-KEM-512"
)

data class CloudConversation(
    val id: String,
    val otherUid: String,
    val otherUsername: String,
    val otherAvatarId: Int,
    val lastMessageText: String,
    val lastMessageAt: Long,
    val unreadCount: Int = 0,
    val otherKyberFingerprint: String = "",
    val keyChangedWarning: Boolean = false,
    val isGroup: Boolean = false,
    val groupName: String = "",
    /** Group members (including me), uid -> member info. Empty for 1:1 chats. */
    val members: Map<String, GroupMember> = emptyMap(),
    val admins: List<String> = emptyList(),
    val lastSenderId: String = ""
) {
    val title: String get() = if (isGroup) groupName.ifBlank { "Group" } else "@$otherUsername"
}

data class GroupMember(
    val uid: String,
    val username: String,
    val avatarId: Int = 0
)

data class CloudMessage(
    val id: String,
    val conversationId: String,
    val senderId: String,
    val text: String,
    val createdAt: Long,
    val isEncrypted: Boolean = false,
    val qrngUsed: Boolean = false,
    val transport: String = "CLOUD",
    val deliveryStatus: String = "DELIVERED",
    val hopCount: Int = 0,
    val decryptFailed: Boolean = false,
    /** Group messages: how many other members have read it. */
    val readCount: Int = 0
)

object ConversationIds {
    const val GROUP_PREFIX = "grp_"
    const val MAX_GROUP_MEMBERS = 32

    fun newGroupId(): String = GROUP_PREFIX + java.util.UUID.randomUUID().toString().replace("-", "")

    fun isGroupId(id: String): Boolean = id.startsWith(GROUP_PREFIX)

    fun forUsers(uidA: String, uidB: String): String {
        return listOf(uidA, uidB).sorted().joinToString("_")
    }
}

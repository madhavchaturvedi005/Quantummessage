package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.GroupAdd
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.cloud.CloudConversation
import com.example.data.cloud.CloudUser
import com.example.ui.components.GroupAvatar
import com.example.ui.components.MonochromeAvatar
import com.example.ui.viewmodel.MessengerViewModel
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

@Composable
fun HomeScreen(
    viewModel: MessengerViewModel
) {
    val conversations by viewModel.conversations.collectAsState()
    val searchQuery by viewModel.searchQuery.collectAsState()
    val searchResults by viewModel.userSearchResults.collectAsState()
    val isSearching by viewModel.isSearchingUsers.collectAsState()
    val cloudProfile by viewModel.cloudProfile.collectAsState()
    val chatError by viewModel.chatError.collectAsState()
    val statusMessage by viewModel.statusMessage.collectAsState()
    val firebaseUser by viewModel.firebaseUser.collectAsState()
    val searchFocus = remember { FocusRequester() }
    val listState = rememberLazyListState()
    val topId = filteredConversationsTopId(conversations)
    LaunchedEffect(topId) {
        // New/updated chat jumped to the top while we were already near the top: reveal it.
        if (listState.firstVisibleItemIndex <= 1) listState.animateScrollToItem(0)
    }

    val showPeople = searchQuery.trim().length >= 2
    val filteredConversations = remember(conversations, searchQuery) {
        if (searchQuery.isNotBlank()) {
            conversations.filter {
                it.title.contains(searchQuery, ignoreCase = true) ||
                    it.lastMessageText.contains(searchQuery, ignoreCase = true) ||
                    it.members.values.any { m -> m.username.contains(searchQuery, ignoreCase = true) }
            }
        } else {
            conversations
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .testTag("home_screen")
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 12.dp, top = 18.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Chats",
                        style = MaterialTheme.typography.headlineLarge,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Default.Lock,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(12.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = cloudProfile?.let { "@${it.username} · post-quantum encrypted" }
                                ?: "Post-quantum encrypted",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                FilledTonalIconButton(
                    onClick = viewModel::openNewGroup,
                    modifier = Modifier.testTag("new_group_btn")
                ) {
                    Icon(Icons.Default.GroupAdd, contentDescription = "New group")
                }
            }

            // Search
            TextField(
                value = searchQuery,
                onValueChange = viewModel::updateSearchQuery,
                placeholder = { Text("Search chats or find people") },
                leadingIcon = {
                    Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(20.dp))
                },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { viewModel.updateSearchQuery("") }) {
                            Icon(Icons.Default.Close, contentDescription = "Clear search")
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(28.dp),
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                    focusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent,
                    unfocusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp)
                    .focusRequester(searchFocus)
                    .testTag("search_peer_input")
            )

            val banner = chatError ?: statusMessage
            if (banner != null) {
                Text(
                    text = banner,
                    color = if (chatError != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 6.dp)
                )
            }

            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) {
                if (showPeople) {
                    item { SectionLabel("People") }
                    when {
                        isSearching -> item {
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(20.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                CircularProgressIndicator(Modifier.size(26.dp), strokeWidth = 2.dp)
                            }
                        }
                        searchResults.isEmpty() -> item {
                            Text(
                                text = "No one found for \"${searchQuery.trim()}\"",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)
                            )
                        }
                        else -> items(searchResults, key = { "user_${it.uid}" }) { user ->
                            UserSearchRow(user = user, onClick = { viewModel.startChatWithUser(user) })
                        }
                    }
                    if (filteredConversations.isNotEmpty()) item { SectionLabel("Your chats") }
                }

                if (filteredConversations.isEmpty() && !showPeople) {
                    item {
                        EmptyChats(
                            searching = searchQuery.isNotBlank(),
                            onFindPeople = { searchFocus.requestFocus() },
                            onNewGroup = viewModel::openNewGroup
                        )
                    }
                } else {
                    items(filteredConversations, key = { "chat_${it.id}" }) { conversation ->
                        ConversationRow(
                            conversation = conversation,
                            myUid = firebaseUser?.uid,
                            onClick = { viewModel.openConversation(conversation) }
                        )
                    }
                }

                item { Spacer(modifier = Modifier.height(96.dp)) }
            }
        }

        ExtendedFloatingActionButton(
            onClick = { searchFocus.requestFocus() },
            icon = { Icon(Icons.Default.Edit, contentDescription = null) },
            text = { Text("New chat") },
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(20.dp)
                .testTag("scan_new_node_fab")
        )
    }
}

private fun filteredConversationsTopId(list: List<CloudConversation>): String? = list.firstOrNull()?.id

@Composable
private fun EmptyChats(searching: Boolean, onFindPeople: () -> Unit, onNewGroup: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 32.dp, vertical = 56.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .size(88.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                Icons.Outlined.Forum,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.size(42.dp)
            )
        }
        Spacer(Modifier.height(20.dp))
        Text(
            text = if (searching) "No matching chats" else "No conversations yet",
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onBackground
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = if (searching) {
                "Type at least 2 letters to search for people by username."
            } else {
                "Find someone by username, or start a group. Every message is encrypted on this phone."
            },
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (!searching) {
            Spacer(Modifier.height(20.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                androidx.compose.material3.Button(onClick = onFindPeople) { Text("Find people") }
                androidx.compose.material3.OutlinedButton(onClick = onNewGroup) { Text("New group") }
            }
        }
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 4.dp)
    )
}

@Composable
private fun UserSearchRow(
    user: CloudUser,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 10.dp)
            .testTag("user_result_${user.uid}"),
        verticalAlignment = Alignment.CenterVertically
    ) {
        MonochromeAvatar(avatarId = user.avatarId, size = 44.dp)
        Spacer(modifier = Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = user.displayName.ifBlank { user.username },
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onBackground
            )
            Text(
                text = "@${user.username}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Text("Message", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
    }
}

internal fun formatListTime(millis: Long): String {
    if (millis <= 0L) return ""
    val now = Calendar.getInstance()
    val then = Calendar.getInstance().apply { timeInMillis = millis }
    val sameYear = now.get(Calendar.YEAR) == then.get(Calendar.YEAR)
    val dayDiff = now.get(Calendar.DAY_OF_YEAR) - then.get(Calendar.DAY_OF_YEAR)
    val pattern = when {
        sameYear && dayDiff == 0 -> "HH:mm"
        sameYear && dayDiff == 1 -> return "Yesterday"
        sameYear && dayDiff in 2..6 -> "EEE"
        sameYear -> "d MMM"
        else -> "d MMM yy"
    }
    return SimpleDateFormat(pattern, Locale.getDefault()).format(Date(millis))
}

@Composable
private fun ConversationRow(
    conversation: CloudConversation,
    myUid: String?,
    onClick: () -> Unit
) {
    val time = remember(conversation.lastMessageAt) { formatListTime(conversation.lastMessageAt) }
    val preview = remember(conversation, myUid) {
        val text = conversation.lastMessageText.ifBlank {
            if (conversation.isGroup) "Group created · say hi" else "No messages yet"
        }
        when {
            conversation.lastMessageText.isBlank() -> text
            conversation.lastSenderId.isNotBlank() && conversation.lastSenderId == myUid -> "You: $text"
            conversation.isGroup && conversation.lastSenderId.isNotBlank() ->
                conversation.members[conversation.lastSenderId]?.let { "${it.username}: $text" } ?: text
            else -> text
        }
    }

    Column {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(horizontal = 20.dp, vertical = 12.dp)
                .testTag("chat_item_${conversation.id}"),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (conversation.isGroup) {
                GroupAvatar(name = conversation.groupName, size = 52.dp)
            } else {
                MonochromeAvatar(avatarId = conversation.otherAvatarId, size = 52.dp)
            }
            Spacer(modifier = Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = conversation.title,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onBackground,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        if (conversation.isGroup) {
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = "${conversation.members.size}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(MaterialTheme.colorScheme.primaryContainer)
                                    .padding(horizontal = 6.dp, vertical = 1.dp)
                            )
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = time,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(modifier = Modifier.height(3.dp))
                Text(
                    text = preview,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        HorizontalDivider(
            modifier = Modifier.padding(start = 86.dp),
            color = MaterialTheme.colorScheme.outlineVariant
        )
    }
}

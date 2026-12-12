package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.PersonRemove
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.crypto.KyberEngine
import com.example.data.cloud.CloudUser
import com.example.data.cloud.ConversationIds
import com.example.ui.components.GroupAvatar
import com.example.ui.components.MonochromeAvatar
import com.example.ui.viewmodel.MessengerViewModel

@Composable
fun NewGroupScreen(viewModel: MessengerViewModel) {
    val busy by viewModel.groupBusy.collectAsState()
    val error by viewModel.groupError.collectAsState()
    var name by remember { mutableStateOf("") }
    val selected = remember { mutableStateListOf<CloudUser>() }
    BackHandler { viewModel.closeOverlay() }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
            .testTag("new_group_screen")
    ) {
        ScreenHeader(title = "New group", onBack = viewModel::closeOverlay)

        Row(
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            GroupAvatar(name = name, size = 56.dp)
            Spacer(Modifier.width(14.dp))
            OutlinedTextField(
                value = name,
                onValueChange = { if (it.length <= 50) name = it },
                label = { Text("Group name") },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .weight(1f)
                    .testTag("group_name_input")
            )
        }

        if (selected.isNotEmpty()) {
            LazyRow(
                modifier = Modifier.padding(vertical = 6.dp),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(selected, key = { it.uid }) { user ->
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(MaterialTheme.colorScheme.primaryContainer)
                            .clickable { selected.remove(user) }
                            .padding(start = 4.dp, end = 10.dp, top = 4.dp, bottom = 4.dp)
                            .testTag("selected_chip_${user.username}"),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        MonochromeAvatar(avatarId = user.avatarId, size = 26.dp)
                        Spacer(Modifier.width(6.dp))
                        Text(
                            "@${user.username}",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                        Spacer(Modifier.width(4.dp))
                        Icon(
                            Icons.Default.Close,
                            contentDescription = "Remove",
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }
            }
        }

        Text(
            text = "Add people · ${selected.size + 1}/${ConversationIds.MAX_GROUP_MEMBERS}",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(start = 20.dp, top = 10.dp, bottom = 2.dp)
        )
        MemberPicker(
            viewModel = viewModel,
            isSelected = { u -> selected.any { it.uid == u.uid } },
            onToggle = { u ->
                val existing = selected.firstOrNull { it.uid == u.uid }
                if (existing != null) selected.remove(existing)
                else if (selected.size + 1 < ConversationIds.MAX_GROUP_MEMBERS) selected.add(u)
            },
            modifier = Modifier.weight(1f)
        )

        if (error != null) {
            Text(
                text = error ?: "",
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier
                    .padding(horizontal = 20.dp, vertical = 6.dp)
                    .testTag("group_error")
            )
        }
        Button(
            onClick = { viewModel.createGroup(name, selected.toList()) },
            enabled = !busy && name.isNotBlank() && selected.isNotEmpty(),
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp)
                .height(52.dp)
                .testTag("create_group_btn")
        ) {
            if (busy) {
                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
            } else {
                Text(
                    when {
                        name.isBlank() -> "Name your group"
                        selected.isEmpty() -> "Add at least one person"
                        else -> "Create group · ${selected.size + 1} members"
                    }
                )
            }
        }
    }
}

@Composable
fun GroupInfoScreen(viewModel: MessengerViewModel) {
    val conversation by viewModel.activeConversation.collectAsState()
    val firebaseUser by viewModel.firebaseUser.collectAsState()
    val busy by viewModel.groupBusy.collectAsState()
    val error by viewModel.groupError.collectAsState()
    val myUid = firebaseUser?.uid
    var adding by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf(false) }
    var confirmLeave by remember { mutableStateOf(false) }
    var confirmRemove by remember { mutableStateOf<String?>(null) }
    val toAdd = remember { mutableStateListOf<CloudUser>() }

    BackHandler {
        if (adding) {
            adding = false
            toAdd.clear()
            viewModel.updateSearchQuery("")
        } else viewModel.closeOverlay()
    }

    val group = conversation
    if (group == null || !group.isGroup) {
        Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing), contentAlignment = Alignment.Center) {
            Text("Group not found")
        }
        return
    }
    val iAmAdmin = myUid != null && myUid in group.admins

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
            .testTag("group_info_screen")
    ) {
        if (adding) {
            ScreenHeader(
                title = "Add members",
                onBack = {
                    adding = false
                    toAdd.clear()
                    viewModel.updateSearchQuery("")
                }
            )
            MemberPicker(
                viewModel = viewModel,
                isSelected = { u -> toAdd.any { it.uid == u.uid } || u.uid in group.members },
                onToggle = { u ->
                    if (u.uid in group.members) return@MemberPicker
                    val existing = toAdd.firstOrNull { it.uid == u.uid }
                    if (existing != null) toAdd.remove(existing)
                    else if (group.members.size + toAdd.size < ConversationIds.MAX_GROUP_MEMBERS) toAdd.add(u)
                },
                modifier = Modifier.weight(1f)
            )
            if (error != null) ErrorText(error)
            Button(
                onClick = {
                    viewModel.addGroupMembers(toAdd.toList())
                    toAdd.clear()
                    adding = false
                },
                enabled = !busy && toAdd.isNotEmpty(),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp)
                    .height(52.dp)
                    .testTag("confirm_add_members_btn")
            ) { Text(if (toAdd.isEmpty()) "Select people" else "Add ${toAdd.size}") }
            return@Column
        }

        ScreenHeader(title = "Group info", onBack = viewModel::closeOverlay)
        LazyColumn(modifier = Modifier.weight(1f)) {
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    GroupAvatar(name = group.groupName, size = 96.dp)
                    Spacer(Modifier.height(14.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            group.groupName,
                            style = MaterialTheme.typography.headlineSmall,
                            color = MaterialTheme.colorScheme.onBackground,
                            modifier = Modifier.testTag("group_info_name")
                        )
                        if (iAmAdmin) {
                            IconButton(onClick = { renaming = true }, modifier = Modifier.testTag("rename_group_btn")) {
                                Icon(Icons.Default.Edit, contentDescription = "Rename group", modifier = Modifier.size(20.dp))
                            }
                        }
                    }
                    Text(
                        "${group.members.size} members · end-to-end encrypted",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            item {
                Text(
                    text = "Each message is sealed once with a fresh AES-256 key, and that key is wrapped " +
                        "with ML-KEM-512 for every member. People added later can't read earlier messages.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier
                        .padding(horizontal = 20.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(MaterialTheme.colorScheme.primaryContainer)
                        .padding(14.dp)
                )
            }
            if (error != null) item { ErrorText(error) }
            item {
                Text(
                    "Members",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(start = 20.dp, top = 20.dp, bottom = 4.dp)
                )
            }
            if (iAmAdmin && group.members.size < ConversationIds.MAX_GROUP_MEMBERS) {
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                viewModel.updateSearchQuery("")
                                adding = true
                            }
                            .padding(horizontal = 20.dp, vertical = 12.dp)
                            .testTag("add_members_btn"),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            Modifier
                                .size(44.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primary),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Default.PersonAdd, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary)
                        }
                        Spacer(Modifier.width(14.dp))
                        Text("Add members", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                    }
                }
            }
            val ordered = group.members.values.sortedWith(
                compareBy({ it.uid != myUid }, { it.uid !in group.admins }, { it.username.lowercase() })
            )
            items(ordered, key = { it.uid }) { member ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 10.dp)
                        .testTag("member_row_${member.username}"),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    MonochromeAvatar(avatarId = member.avatarId, size = 44.dp)
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            if (member.uid == myUid) "You" else "@${member.username}",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        if (member.uid in group.admins) {
                            Text("Group admin", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                        }
                    }
                    if (iAmAdmin && member.uid != myUid && group.members.size > 2) {
                        IconButton(
                            onClick = { confirmRemove = member.uid },
                            enabled = !busy,
                            modifier = Modifier.testTag("remove_member_${member.username}")
                        ) {
                            Icon(Icons.Default.PersonRemove, contentDescription = "Remove @${member.username}", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
            item {
                HorizontalDivider(Modifier.padding(top = 12.dp), color = MaterialTheme.colorScheme.outlineVariant)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(enabled = !busy) { confirmLeave = true }
                        .padding(horizontal = 20.dp, vertical = 18.dp)
                        .testTag("leave_group_btn"),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.AutoMirrored.Filled.ExitToApp, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                    Spacer(Modifier.width(14.dp))
                    Text("Leave group", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }

    if (renaming) {
        var newName by remember { mutableStateOf(group.groupName) }
        AlertDialog(
            onDismissRequest = { renaming = false },
            title = { Text("Rename group") },
            text = {
                OutlinedTextField(
                    value = newName,
                    onValueChange = { if (it.length <= 50) newName = it },
                    singleLine = true,
                    modifier = Modifier.testTag("rename_input")
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.renameGroup(newName)
                        renaming = false
                    },
                    enabled = newName.isNotBlank() && newName.trim() != group.groupName,
                    modifier = Modifier.testTag("rename_confirm_btn")
                ) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { renaming = false }) { Text("Cancel") } }
        )
    }
    if (confirmLeave) {
        AlertDialog(
            onDismissRequest = { confirmLeave = false },
            title = { Text("Leave ${group.groupName}?") },
            text = {
                Text(
                    if (iAmAdmin && group.admins.size == 1 && group.members.size > 1) {
                        "You're the only admin, so another member will become admin. You won't receive new messages."
                    } else "You won't receive new messages from this group."
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmLeave = false
                        viewModel.leaveActiveGroup()
                    },
                    modifier = Modifier.testTag("leave_confirm_btn")
                ) { Text("Leave", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmLeave = false }) { Text("Cancel") } }
        )
    }
    confirmRemove?.let { uid ->
        val name = group.members[uid]?.username ?: "member"
        AlertDialog(
            onDismissRequest = { confirmRemove = null },
            title = { Text("Remove @$name?") },
            text = { Text("They won't be able to read new messages in this group.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmRemove = null
                        viewModel.removeGroupMember(uid)
                    },
                    modifier = Modifier.testTag("remove_confirm_btn")
                ) { Text("Remove", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmRemove = null }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun ErrorText(text: String?) {
    Text(
        text = text ?: "",
        color = MaterialTheme.colorScheme.error,
        style = MaterialTheme.typography.bodySmall,
        modifier = Modifier
            .padding(horizontal = 20.dp, vertical = 8.dp)
            .testTag("group_error")
    )
}

@Composable
private fun ScreenHeader(title: String, onBack: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = onBack, modifier = Modifier.testTag("overlay_back_btn")) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
        }
        Text(title, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onBackground)
    }
}

/** Username search with selectable rows; reuses the view model's user search. */
@Composable
private fun MemberPicker(
    viewModel: MessengerViewModel,
    isSelected: (CloudUser) -> Boolean,
    onToggle: (CloudUser) -> Unit,
    modifier: Modifier = Modifier
) {
    val query by viewModel.searchQuery.collectAsState()
    val results by viewModel.userSearchResults.collectAsState()
    val searching by viewModel.isSearchingUsers.collectAsState()

    Column(modifier) {
        TextField(
            value = query,
            onValueChange = viewModel::updateSearchQuery,
            placeholder = { Text("Search usernames") },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
            singleLine = true,
            shape = RoundedCornerShape(28.dp),
            colors = TextFieldDefaults.colors(
                focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                focusedIndicatorColor = Color.Transparent,
                unfocusedIndicatorColor = Color.Transparent
            ),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp)
                .testTag("member_search_input")
        )
        LazyColumn(Modifier.weight(1f)) {
            when {
                query.trim().length < 2 -> item {
                    Text(
                        "Type at least 2 letters of a username.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp)
                    )
                }
                searching -> item {
                    Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(Modifier.size(26.dp), strokeWidth = 2.dp)
                    }
                }
                results.isEmpty() -> item {
                    Text(
                        "No one found for \"${query.trim()}\"",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(20.dp)
                    )
                }
                else -> items(results, key = { it.uid }) { user ->
                    val checked = isSelected(user)
                    val hasKey = KyberEngine.isRealMlKemPublicKey(user.kyberPublicKey)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = hasKey) { onToggle(user) }
                            .padding(horizontal = 20.dp, vertical = 10.dp)
                            .testTag("pick_user_${user.username}"),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        MonochromeAvatar(avatarId = user.avatarId, size = 44.dp)
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                "@${user.username}",
                                style = MaterialTheme.typography.titleMedium,
                                color = if (hasKey) MaterialTheme.colorScheme.onBackground else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (!hasKey) {
                                Text(
                                    "Hasn't set up encryption yet",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Box(
                            Modifier
                                .size(26.dp)
                                .clip(CircleShape)
                                .background(if (checked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant),
                            contentAlignment = Alignment.Center
                        ) {
                            if (checked) {
                                Icon(Icons.Default.Check, contentDescription = "Selected", tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}

package com.example.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.BrokenImage
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import com.example.crypto.AttachmentCrypto
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.BluetoothSearching
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.Done
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.NetworkConnectivity
import com.example.data.cloud.CloudConversation
import com.example.data.cloud.CloudMessage
import com.example.ui.components.GroupAvatar
import com.example.ui.components.MonochromeAvatar
import com.example.ui.viewmodel.MessengerViewModel
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

@Composable
fun ChatThreadScreen(
    viewModel: MessengerViewModel,
    onBack: () -> Unit
) {
    val conversation by viewModel.activeConversation.collectAsState()
    val messages by viewModel.activeMessages.collectAsState()
    val firebaseUser by viewModel.firebaseUser.collectAsState()
    val chatError by viewModel.chatError.collectAsState()
    val peerKeyWarning by viewModel.peerKeyWarning.collectAsState()
    val transportHint by viewModel.transportHint.collectAsState()
    val myUid = firebaseUser?.uid
    val context = LocalContext.current
    val online = remember(transportHint, messages.size) { NetworkConnectivity.isOnline(context) }
    val meshSending = messages.any {
        it.transport == "BLE" || it.deliveryStatus == "QUEUED_BLE" || it.deliveryStatus == "HOPPING"
    }

    var inputText by rememberSaveable { mutableStateOf("") }
    val imageSending by viewModel.imageSending.collectAsState()
    var viewerRef by remember { mutableStateOf<AttachmentCrypto.ImageRef?>(null) }
    val pickPhoto = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            // Whatever is typed becomes the photo's caption.
            viewModel.sendImage(uri, inputText)
            inputText = ""
        }
    }
    val listState = rememberLazyListState()
    val imeBottom = WindowInsets.ime.getBottom(LocalDensity.current)

    LaunchedEffect(messages.size, imeBottom) {
        if (messages.isNotEmpty()) listState.scrollToItem(0)
    }

    val current = conversation
    if (current == null) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .windowInsetsPadding(WindowInsets.safeDrawing),
            contentAlignment = Alignment.Center
        ) {
            Text("Conversation not found.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        return
    }

    LaunchedEffect(messages, myUid, current.id) {
        if (myUid != null) viewModel.markActiveChatSeen()
    }

    val send = {
        if (inputText.isNotBlank()) {
            viewModel.sendMessage(inputText)
            inputText = ""
        }
    }
    val otherMemberCount = (current.members.size - 1).coerceAtLeast(1)

    Box(Modifier.fillMaxSize()) {
    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .testTag("chat_thread_screen"),
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surface)
                    .windowInsetsPadding(WindowInsets.statusBars)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(enabled = current.isGroup) { viewModel.openGroupInfo() }
                        .padding(horizontal = 4.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("chat_back_btn")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                    if (current.isGroup) {
                        GroupAvatar(name = current.groupName, size = 40.dp)
                    } else {
                        MonochromeAvatar(avatarId = current.otherAvatarId, size = 40.dp)
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = current.title,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.testTag("chat_title")
                        )
                        Text(
                            text = when {
                                current.isGroup -> current.members.values
                                    .sortedBy { if (it.uid == myUid) "" else it.username }
                                    .joinToString { if (it.uid == myUid) "You" else it.username }
                                current.otherKyberFingerprint.isNotBlank() -> current.otherKyberFingerprint
                                else -> "ML-KEM-512 end-to-end encrypted"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (current.isGroup) {
                        IconButton(
                            onClick = viewModel::openGroupInfo,
                            modifier = Modifier.testTag("group_info_btn")
                        ) {
                            Icon(Icons.Default.Info, contentDescription = "Group info")
                        }
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                if (peerKeyWarning != null) {
                    Banner(
                        text = peerKeyWarning ?: "",
                        icon = Icons.Default.WarningAmber,
                        container = MaterialTheme.colorScheme.error.copy(alpha = 0.12f),
                        content = MaterialTheme.colorScheme.error,
                        modifier = Modifier
                            .clickable { viewModel.acknowledgePeerKeyChange() }
                            .testTag("peer_key_warning")
                    )
                } else if (chatError != null) {
                    Banner(
                        text = chatError ?: "",
                        icon = Icons.Default.ErrorOutline,
                        container = MaterialTheme.colorScheme.error.copy(alpha = 0.12f),
                        content = MaterialTheme.colorScheme.error,
                        modifier = Modifier.testTag("chat_error")
                    )
                } else if (imageSending) {
                    Banner(
                        text = "Encrypting and sending photo…",
                        icon = Icons.Default.Lock,
                        container = MaterialTheme.colorScheme.secondaryContainer,
                        content = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.testTag("image_sending_banner")
                    )
                } else if (!online || meshSending) {
                    Banner(
                        text = transportHint ?: if (!online) "You're offline · messages will send later" else "Sending via Bluetooth mesh",
                        icon = if (meshSending) Icons.AutoMirrored.Filled.BluetoothSearching else Icons.Outlined.CloudOff,
                        container = MaterialTheme.colorScheme.secondaryContainer,
                        content = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.testTag("transport_banner")
                    )
                }
            }
        },
        bottomBar = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surface)
                    .windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime))
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.Bottom
            ) {
                IconButton(
                    onClick = {
                        pickPhoto.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    },
                    enabled = !imageSending,
                    modifier = Modifier
                        .padding(bottom = 2.dp)
                        .size(48.dp)
                        .testTag("attach_photo_btn")
                ) {
                    Icon(Icons.Default.AddPhotoAlternate, contentDescription = "Send photo")
                }
                TextField(
                    value = inputText,
                    onValueChange = { inputText = it },
                    placeholder = { Text(if (current.isGroup) "Message ${current.groupName}" else "Message") },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("message_input_field"),
                    shape = RoundedCornerShape(24.dp),
                    maxLines = 5,
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                        focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent
                    ),
                    keyboardOptions = KeyboardOptions(
                        imeAction = ImeAction.Send,
                        capitalization = KeyboardCapitalization.Sentences
                    ),
                    keyboardActions = KeyboardActions(onSend = { send() })
                )
                Spacer(modifier = Modifier.width(8.dp))
                val canSend = inputText.isNotBlank()
                Box(
                    modifier = Modifier
                        .size(52.dp)
                        .clip(CircleShape)
                        .background(
                            if (canSend) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.surfaceVariant
                        )
                        .clickable(enabled = canSend) { send() }
                        .testTag("send_message_btn"),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.Send,
                        contentDescription = "Send",
                        tint = if (canSend) MaterialTheme.colorScheme.onPrimary
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
        }
    ) { innerPadding ->
        val reversed = remember(messages) { messages.asReversed() }
        LazyColumn(
            state = listState,
            reverseLayout = true,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 12.dp),
            contentPadding = PaddingValues(vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.Bottom)
        ) {
            items(count = reversed.size, key = { reversed[it].id }) { index ->
                val msg = reversed[index]
                val older = reversed.getOrNull(index + 1) // reverseLayout: next index is older
                val newer = reversed.getOrNull(index - 1)
                val isFromSelf = msg.senderId == myUid
                val firstInRun = older == null || older.senderId != msg.senderId || !sameDay(older.createdAt, msg.createdAt)
                val lastInRun = newer == null || newer.senderId != msg.senderId || !sameDay(newer.createdAt, msg.createdAt)
                Column {
                    if (older == null || !sameDay(older.createdAt, msg.createdAt)) {
                        DaySeparator(msg.createdAt)
                    }
                    if (firstInRun && older != null) Spacer(Modifier.height(6.dp))
                    MessageBubble(
                        message = msg,
                        isFromSelf = isFromSelf,
                        senderName = if (current.isGroup && !isFromSelf && firstInRun) {
                            current.members[msg.senderId]?.username ?: "former member"
                        } else null,
                        isGroup = current.isGroup,
                        groupOtherCount = otherMemberCount,
                        showMeta = lastInRun,
                        loadImage = { ref -> viewModel.loadImage(current.id, ref)?.asImageBitmap() },
                        onOpenImage = { viewerRef = it }
                    )
                }
            }
            if (messages.isEmpty()) {
                item { EmptyThread(current) }
            }
        }
    }

    viewerRef?.let { ref ->
        PhotoViewer(
            ref = ref,
            load = { viewModel.loadImage(current.id, ref, maxDim = 2048)?.asImageBitmap() },
            onDismiss = { viewerRef = null }
        )
    }
    }
}

@Composable
private fun Banner(
    text: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    container: Color,
    content: Color,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(container)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, tint = content, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(10.dp))
        Text(text, style = MaterialTheme.typography.bodySmall, color = content)
    }
}

@Composable
private fun EmptyThread(conversation: CloudConversation) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            Modifier
                .clip(RoundedCornerShape(16.dp))
                .background(MaterialTheme.colorScheme.primaryContainer)
                .padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Default.Lock,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = if (conversation.isGroup) {
                        "Messages in this group are encrypted separately for each of the ${conversation.members.size} members with ML-KEM-512."
                    } else {
                        "Messages are end-to-end encrypted with ML-KEM-512 + AES-256. Only you and ${conversation.title} can read them."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
            }
        }
    }
}

private fun sameDay(a: Long, b: Long): Boolean {
    val ca = Calendar.getInstance().apply { timeInMillis = a }
    val cb = Calendar.getInstance().apply { timeInMillis = b }
    return ca.get(Calendar.YEAR) == cb.get(Calendar.YEAR) && ca.get(Calendar.DAY_OF_YEAR) == cb.get(Calendar.DAY_OF_YEAR)
}

@Composable
private fun DaySeparator(millis: Long) {
    val label = remember(millis) {
        val now = Calendar.getInstance()
        val then = Calendar.getInstance().apply { timeInMillis = millis }
        when {
            millis <= 0L -> ""
            sameDay(now.timeInMillis, millis) -> "Today"
            now.get(Calendar.YEAR) == then.get(Calendar.YEAR) &&
                now.get(Calendar.DAY_OF_YEAR) - then.get(Calendar.DAY_OF_YEAR) == 1 -> "Yesterday"
            now.get(Calendar.YEAR) == then.get(Calendar.YEAR) ->
                SimpleDateFormat("EEEE, d MMMM", Locale.getDefault()).format(Date(millis))
            else -> SimpleDateFormat("d MMMM yyyy", Locale.getDefault()).format(Date(millis))
        }
    }
    if (label.isBlank()) return
    Box(Modifier.fillMaxWidth().padding(vertical = 10.dp), contentAlignment = Alignment.Center) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .clip(RoundedCornerShape(50))
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .padding(horizontal = 12.dp, vertical = 4.dp)
        )
    }
}

@Composable
private fun MessageBubble(
    message: CloudMessage,
    isFromSelf: Boolean,
    senderName: String?,
    isGroup: Boolean,
    groupOtherCount: Int,
    showMeta: Boolean,
    loadImage: suspend (AttachmentCrypto.ImageRef) -> ImageBitmap?,
    onOpenImage: (AttachmentCrypto.ImageRef) -> Unit
) {
    val imageRef = remember(message.text) { AttachmentCrypto.decodeRef(message.text) }
    val bubbleBg = if (isFromSelf) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface
    val textColor = if (isFromSelf) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
    val timeStr = remember(message.createdAt) {
        if (message.createdAt == 0L) "" else SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(message.createdAt))
    }
    val shape = RoundedCornerShape(
        topStart = 20.dp,
        topEnd = 20.dp,
        bottomStart = if (isFromSelf || !showMeta) 20.dp else 6.dp,
        bottomEnd = if (isFromSelf && showMeta) 6.dp else 20.dp
    )

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("message_bubble_${message.id}"),
        contentAlignment = if (isFromSelf) Alignment.CenterEnd else Alignment.CenterStart
    ) {
        Column(
            horizontalAlignment = if (isFromSelf) Alignment.End else Alignment.Start,
            modifier = Modifier.widthIn(max = 300.dp)
        ) {
            Column(
                modifier = Modifier
                    .clip(shape)
                    .background(bubbleBg)
                    .padding(
                        horizontal = if (imageRef != null) 4.dp else 14.dp,
                        vertical = if (imageRef != null) 4.dp else 9.dp
                    )
            ) {
                if (senderName != null) {
                    Text(
                        text = senderName,
                        style = MaterialTheme.typography.labelLarge,
                        color = if (isFromSelf) textColor else MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(
                            start = if (imageRef != null) 10.dp else 0.dp,
                            top = if (imageRef != null) 4.dp else 0.dp,
                            bottom = 4.dp
                        )
                    )
                }
                if (imageRef != null) {
                    PhotoContent(
                        ref = imageRef,
                        load = loadImage,
                        onOpen = { onOpenImage(imageRef) },
                        tint = textColor,
                        modifier = Modifier.testTag("photo_${message.id}")
                    )
                    if (imageRef.caption.isNotBlank()) {
                        Text(
                            text = imageRef.caption,
                            style = MaterialTheme.typography.bodyLarge,
                            color = textColor,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    }
                } else {
                    Text(
                        text = message.text,
                        style = MaterialTheme.typography.bodyLarge,
                        fontStyle = if (message.decryptFailed) FontStyle.Italic else FontStyle.Normal,
                        color = if (message.decryptFailed) textColor.copy(alpha = 0.7f) else textColor
                    )
                }
            }
            if (showMeta) {
                Spacer(modifier = Modifier.height(3.dp))
                MessageMeta(message, isFromSelf, timeStr, isGroup, groupOtherCount)
                Spacer(modifier = Modifier.height(4.dp))
            }
        }
    }
}

@Composable
private fun MessageMeta(
    message: CloudMessage,
    isFromSelf: Boolean,
    timeStr: String,
    isGroup: Boolean,
    groupOtherCount: Int
) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val isBle = message.transport == "BLE" || message.deliveryStatus.contains("BLE") || message.deliveryStatus == "HOPPING"
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 4.dp)) {
        if (isBle) {
            Icon(Icons.Default.Bluetooth, contentDescription = "Bluetooth mesh", tint = muted, modifier = Modifier.size(12.dp))
            Spacer(modifier = Modifier.width(3.dp))
        }
        if (message.isEncrypted) {
            Icon(Icons.Default.Lock, contentDescription = "Encrypted", tint = muted, modifier = Modifier.size(10.dp))
            Spacer(modifier = Modifier.width(3.dp))
        }
        Text(text = timeStr, style = MaterialTheme.typography.labelSmall, color = muted)
        if (isFromSelf) {
            Spacer(modifier = Modifier.width(4.dp))
            if (isGroup) {
                val tick = when {
                    message.deliveryStatus == "FAILED" -> ReceiptTick.FAILED
                    message.deliveryStatus in listOf("SENDING", "PENDING_CLOUD") -> ReceiptTick.SENDING
                    message.readCount >= groupOtherCount -> ReceiptTick.SEEN
                    else -> ReceiptTick.SENT
                }
                ReceiptTicks(tick)
                if (message.readCount in 1 until groupOtherCount) {
                    Spacer(Modifier.width(3.dp))
                    Text(
                        "Read by ${message.readCount}",
                        style = MaterialTheme.typography.labelSmall,
                        color = muted,
                        fontWeight = FontWeight.Medium
                    )
                }
            } else {
                ReceiptTicks(normalizeReceipt(message.deliveryStatus))
            }
        }
    }
}

private enum class ReceiptTick { SENDING, SENT, DELIVERED, SEEN, FAILED }

private fun normalizeReceipt(status: String): ReceiptTick = when (status) {
    "FAILED" -> ReceiptTick.FAILED
    "SENDING", "PENDING_CLOUD" -> ReceiptTick.SENDING
    "QUEUED_BLE", "HOPPING", "SENT", "SYNCED_CLOUD" -> ReceiptTick.SENT
    "DELIVERED", "DELIVERED_BLE" -> ReceiptTick.DELIVERED
    "SEEN" -> ReceiptTick.SEEN
    else -> ReceiptTick.SENT
}

@Composable
private fun ReceiptTicks(tick: ReceiptTick) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val (icon, desc, tint) = when (tick) {
        ReceiptTick.SENDING -> Triple(Icons.Default.Schedule, "Sending", muted)
        ReceiptTick.SENT -> Triple(Icons.Default.Done, "Sent", muted)
        ReceiptTick.DELIVERED -> Triple(Icons.Default.DoneAll, "Delivered", muted)
        ReceiptTick.SEEN -> Triple(Icons.Default.DoneAll, "Seen", MaterialTheme.colorScheme.primary)
        ReceiptTick.FAILED -> Triple(Icons.Default.ErrorOutline, "Failed", MaterialTheme.colorScheme.error)
    }
    Icon(icon, contentDescription = desc, tint = tint, modifier = Modifier.size(15.dp).testTag("receipt_${desc.lowercase()}"))
}

/** Decrypts lazily; keeps the bubble at the photo's real aspect ratio while loading. */
@Composable
private fun PhotoContent(
    ref: AttachmentCrypto.ImageRef,
    load: suspend (AttachmentCrypto.ImageRef) -> ImageBitmap?,
    onOpen: () -> Unit,
    tint: Color,
    modifier: Modifier = Modifier
) {
    val state by produceState<PhotoState>(PhotoState.Loading, ref.attachmentId) {
        value = load(ref)?.let { PhotoState.Ready(it) } ?: PhotoState.Failed
    }
    val ratio = (ref.width.toFloat() / ref.height.toFloat()).coerceIn(0.5f, 2f)
    Box(
        modifier = modifier
            .width(240.dp)
            .aspectRatio(ratio)
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .clickable(enabled = state is PhotoState.Ready, onClick = onOpen),
        contentAlignment = Alignment.Center
    ) {
        when (val st = state) {
            is PhotoState.Ready -> Image(
                bitmap = st.bitmap,
                contentDescription = ref.caption.ifBlank { "Photo" },
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            PhotoState.Loading -> CircularProgressIndicator(
                strokeWidth = 2.dp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(28.dp)
            )
            PhotoState.Failed -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(
                    Icons.Default.BrokenImage,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    "Photo unavailable",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

private sealed interface PhotoState {
    data object Loading : PhotoState
    data object Failed : PhotoState
    data class Ready(val bitmap: ImageBitmap) : PhotoState
}

@Composable
private fun PhotoViewer(
    ref: AttachmentCrypto.ImageRef,
    load: suspend () -> ImageBitmap?,
    onDismiss: () -> Unit
) {
    val bitmap by produceState<ImageBitmap?>(null, ref.attachmentId) { value = load() }
    androidx.activity.compose.BackHandler(onBack = onDismiss)
    run {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
                .clickable(onClick = onDismiss)
                .testTag("photo_viewer"),
            contentAlignment = Alignment.Center
        ) {
            bitmap?.let {
                Image(
                    bitmap = it,
                    contentDescription = ref.caption.ifBlank { "Photo" },
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxWidth()
                )
            } ?: CircularProgressIndicator(color = Color.White)
            if (ref.caption.isNotBlank()) {
                Text(
                    text = ref.caption,
                    color = Color.White,
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .background(Color.Black.copy(alpha = 0.6f))
                        .windowInsetsPadding(WindowInsets.navigationBars)
                        .padding(16.dp)
                )
            }
            IconButton(
                onClick = onDismiss,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .windowInsetsPadding(WindowInsets.statusBars)
                    .padding(8.dp)
                    .testTag("photo_viewer_close")
            ) {
                Icon(Icons.Default.Close, contentDescription = "Close", tint = Color.White)
            }
        }
    }
}

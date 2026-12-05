package com.example.poker.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Toll
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.poker.model.ChatMessage
import com.example.poker.online.OnlineRoomListing
import com.example.poker.ui.components.TableChatSheet
import com.example.ui.theme.BrassGold
import com.example.ui.theme.CrimsonBet
import com.example.ui.theme.MintTeal
import com.example.ui.theme.MintTealContainer
import com.example.ui.theme.MonoChipFamily
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.ObsidianSurfaceVariant
import com.example.ui.theme.OnBrassGold

private val QUICK_LOBBY_PHRASES = listOf(
    "Chào cả nhà!",
    "Ai mở bàn Poker đi!",
    "Làm ván Sâm nào!",
    "Xin mã phòng với!",
    "Đủ người chưa?",
    "Vào bàn chơi thôi!"
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OnlineLobbyHubScreen(
    currentUserId: String,
    userDisplayName: String,
    userEmail: String?,
    initialPlayerName: String,
    openRooms: List<OnlineRoomListing>,
    onlineUsersCount: Int,
    lobbyChatMessages: List<ChatMessage>,
    unreadLobbyChatCount: Int,
    isLobbyChatOpen: Boolean,
    isLobbyAdmin: Boolean,
    isLoadingRooms: Boolean,
    isBusy: Boolean,
    errorMessage: String?,
    onBack: () -> Unit,
    onSignOut: () -> Unit,
    onCreateRoomClick: () -> Unit,
    onClearError: () -> Unit,
    onJoinRoom: (roomCode: String, playerName: String, password: String) -> Unit,
    onOpenLobbyChat: () -> Unit,
    onCloseLobbyChat: () -> Unit,
    onSendLobbyChat: (String) -> Unit,
    onClearAllLobbyChat: () -> Unit
) {
    BackHandler(onBack = onBack)

    var showJoinByCodeDialog by remember { mutableStateOf(false) }
    var showClearLobbyChatConfirm by remember { mutableStateOf(false) }
    var selectedRoom by remember { mutableStateOf<OnlineRoomListing?>(null) }
    var gameFilter by rememberSaveable { mutableStateOf("ALL") } // ALL | POKER | SAM_LOC
    var playerName by rememberSaveable(initialPlayerName) {
        mutableStateOf(initialPlayerName.ifBlank { userDisplayName.ifBlank { "Người chơi" } })
    }
    val filteredRooms = remember(openRooms, gameFilter) {
        when (gameFilter) {
            "POKER" -> openRooms.filter { it.gameType != "SAM_LOC" }
            "SAM_LOC" -> openRooms.filter { it.gameType == "SAM_LOC" }
            else -> openRooms
        }
    }

    Scaffold(
        containerColor = ObsidianBg,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = stringResource(R.string.title_online_mode),
                            style = MaterialTheme.typography.titleLarge,
                            color = BrassGold
                        )
                        Text(
                            text = userEmail ?: userDisplayName,
                            style = MaterialTheme.typography.bodySmall,
                            color = MintTeal
                        )
                    }
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("online_hub_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.cd_back)
                        )
                    }
                },
                actions = {
                    IconButton(
                        onClick = onSignOut,
                        modifier = Modifier.testTag("online_sign_out_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Logout,
                            contentDescription = stringResource(R.string.btn_sign_out),
                            tint = CrimsonBet
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = ObsidianBg)
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .navigationBarsPadding(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            LazyColumn(
                modifier = Modifier
                    .widthIn(max = 580.dp)
                    .fillMaxWidth()
                    .weight(1f),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                if (errorMessage != null) {
                    item {
                        Surface(
                            color = MaterialTheme.colorScheme.errorContainer,
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Text(
                                text = errorMessage,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp)
                            )
                        }
                    }
                }

                // Live online presence pill + Community lobby chat card
                item {
                    OnlineCommunityHeaderCard(
                        onlineUsersCount = onlineUsersCount,
                        messages = lobbyChatMessages,
                        unreadCount = unreadLobbyChatCount,
                        currentUserId = currentUserId,
                        isLobbyAdmin = isLobbyAdmin,
                        isBusy = isBusy,
                        onOpenChat = onOpenLobbyChat,
                        onRequestClearAll = { showClearLobbyChatConfirm = true }
                    )
                }

                // Quick actions: Create Online Room / Join by Room Code
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Button(
                            onClick = {
                                onClearError()
                                onCreateRoomClick()
                            },
                            enabled = !isBusy,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = BrassGold,
                                contentColor = OnBrassGold
                            ),
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(54.dp)
                                .testTag("online_create_room_button")
                        ) {
                            Icon(Icons.Filled.Add, contentDescription = null)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Tạo phòng",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                            )
                        }

                        OutlinedButton(
                            onClick = {
                                onClearError()
                                showJoinByCodeDialog = true
                            },
                            enabled = !isBusy,
                            border = BorderStroke(1.2.dp, MintTeal.copy(alpha = 0.7f)),
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(54.dp)
                                .testTag("online_join_by_code_button")
                        ) {
                            Icon(Icons.Filled.Key, contentDescription = null, tint = MintTeal)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Nhập mã phòng",
                                color = MintTeal,
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                            )
                        }
                    }
                }

                // Game Filter Chips
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilterChip(
                            selected = gameFilter == "ALL",
                            onClick = { gameFilter = "ALL" },
                            label = { Text("Tất cả (${openRooms.size})") },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = BrassGold.copy(alpha = 0.22f),
                                selectedLabelColor = BrassGold
                            ),
                            modifier = Modifier.testTag("online_filter_all")
                        )
                        FilterChip(
                            selected = gameFilter == "POKER",
                            onClick = { gameFilter = "POKER" },
                            label = { Text("♠ Poker") },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = BrassGold.copy(alpha = 0.22f),
                                selectedLabelColor = BrassGold
                            ),
                            modifier = Modifier.testTag("online_filter_poker")
                        )
                        FilterChip(
                            selected = gameFilter == "SAM_LOC",
                            onClick = { gameFilter = "SAM_LOC" },
                            label = { Text("♦ Sâm Lốc") },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MintTeal.copy(alpha = 0.22f),
                                selectedLabelColor = MintTeal
                            ),
                            modifier = Modifier.testTag("online_filter_sam")
                        )
                    }
                }

                // Section header
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Phòng Online đang mở (${filteredRooms.size})",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (isLoadingRooms || isBusy) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                color = BrassGold,
                                strokeWidth = 2.dp
                            )
                        }
                    }
                }

                if (!isLoadingRooms && filteredRooms.isEmpty()) {
                    item {
                        Surface(
                            color = ObsidianSurface,
                            shape = RoundedCornerShape(20.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(28.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Public,
                                    contentDescription = null,
                                    tint = BrassGold.copy(alpha = 0.7f),
                                    modifier = Modifier.size(40.dp)
                                )
                                Text(
                                    text = "Chưa có phòng Online nào đang mở",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "Hãy nhấn \"Tạo phòng\" để mở bàn Poker hoặc Sâm Lốc mới và gửi mã 6 ký tự cho bạn bè cùng tham gia từ xa.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    }
                } else {
                    items(filteredRooms, key = { it.roomId }) { room ->
                        OnlineRoomCard(
                            room = room,
                            onClick = {
                                onClearError()
                                selectedRoom = room
                            }
                        )
                    }
                }
            }
        }
    }

    if (selectedRoom != null) {
        val room = selectedRoom!!
        OnlineJoinRoomDialog(
            title = "Vào phòng: ${room.roomName}",
            initialRoomCode = room.roomId,
            lockRoomCode = true,
            requirePasswordField = room.passwordRequired,
            initialPlayerName = playerName,
            isBusy = isBusy,
            onDismiss = { selectedRoom = null },
            onConfirm = { code, name, pwd ->
                playerName = name
                selectedRoom = null
                onJoinRoom(code, name, pwd)
            }
        )
    }

    if (showJoinByCodeDialog) {
        OnlineJoinRoomDialog(
            title = "Vào phòng bằng mã",
            initialRoomCode = "",
            lockRoomCode = false,
            requirePasswordField = true,
            initialPlayerName = playerName,
            isBusy = isBusy,
            onDismiss = { showJoinByCodeDialog = false },
            onConfirm = { code, name, pwd ->
                playerName = name
                showJoinByCodeDialog = false
                onJoinRoom(code, name, pwd)
            }
        )
    }

    if (isLobbyChatOpen) {
        TableChatSheet(
            messages = lobbyChatMessages,
            selfPlayerId = currentUserId,
            onSend = onSendLobbyChat,
            onDismiss = onCloseLobbyChat,
            title = "Phòng chat cộng đồng",
            subtitle = "$onlineUsersCount người đang online • Sảnh chờ Android & Web",
            emptyText = "Chưa có tin nhắn nào ngoài sảnh chờ. Hãy rủ mọi người mở bàn nhé!",
            quickPhrases = QUICK_LOBBY_PHRASES,
            onClearAllClick = if (isLobbyAdmin) {
                { showClearLobbyChatConfirm = true }
            } else {
                null
            }
        )
    }

    if (showClearLobbyChatConfirm && isLobbyAdmin) {
        AlertDialog(
            onDismissRequest = { showClearLobbyChatConfirm = false },
            containerColor = ObsidianSurface,
            title = { Text("Xóa hết tin nhắn sảnh chờ?", color = CrimsonBet) },
            text = {
                Text(
                    text = "Toàn bộ tin nhắn trong khu vực chat cộng đồng ngoài sảnh sẽ bị xóa vĩnh viễn cho tất cả người chơi trên Android và Web.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showClearLobbyChatConfirm = false
                        onClearAllLobbyChat()
                    },
                    enabled = !isBusy,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = CrimsonBet,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    ),
                    modifier = Modifier.testTag("online_confirm_clear_lobby_chat_button")
                ) {
                    Text("Xóa hết")
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearLobbyChatConfirm = false }) {
                    Text("Hủy")
                }
            }
        )
    }
}

@Composable
private fun OnlineCommunityHeaderCard(
    onlineUsersCount: Int,
    messages: List<ChatMessage>,
    unreadCount: Int,
    currentUserId: String,
    isLobbyAdmin: Boolean,
    isBusy: Boolean,
    onOpenChat: () -> Unit,
    onRequestClearAll: () -> Unit
) {
    val pulseTransition = rememberInfiniteTransition(label = "online_pulse")
    val dotAlpha by pulseTransition.animateFloat(
        initialValue = 0.45f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 900),
            repeatMode = RepeatMode.Reverse
        ),
        label = "dot_alpha"
    )
    val chatListState = rememberLazyListState()
    val reversedMessages = remember(messages) { messages.asReversed() }

    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty() && chatListState.firstVisibleItemIndex <= 1) {
            chatListState.animateScrollToItem(0)
        }
    }

    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = ObsidianSurface),
        border = BorderStroke(1.dp, MintTeal.copy(alpha = 0.45f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    color = MintTealContainer,
                    shape = RoundedCornerShape(99.dp),
                    border = BorderStroke(0.8.dp, MintTeal.copy(alpha = 0.55f)),
                    modifier = Modifier.testTag("online_users_count_badge")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .background(
                                    color = MintTeal.copy(alpha = dotAlpha),
                                    shape = CircleShape
                                )
                        )
                        Text(
                            text = "$onlineUsersCount người đang online",
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontWeight = FontWeight.Bold,
                                color = MintTeal
                            )
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (isLobbyAdmin && messages.isNotEmpty()) {
                        Surface(
                            onClick = onRequestClearAll,
                            enabled = !isBusy,
                            color = CrimsonBet.copy(alpha = 0.16f),
                            shape = RoundedCornerShape(99.dp),
                            border = BorderStroke(0.8.dp, CrimsonBet.copy(alpha = 0.55f)),
                            modifier = Modifier.testTag("online_clear_lobby_chat_button")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.DeleteSweep,
                                    contentDescription = "Xóa hết tin nhắn sảnh chờ",
                                    tint = CrimsonBet,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = "Xóa hết",
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontWeight = FontWeight.Bold,
                                        color = CrimsonBet
                                    )
                                )
                            }
                        }
                    }

                    Surface(
                        onClick = onOpenChat,
                        color = BrassGold.copy(alpha = 0.14f),
                        shape = RoundedCornerShape(99.dp),
                        border = BorderStroke(0.8.dp, BrassGold.copy(alpha = 0.45f)),
                        modifier = Modifier.testTag("online_open_lobby_chat_button")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            if (unreadCount > 0) {
                                Surface(
                                    color = CrimsonBet,
                                    shape = RoundedCornerShape(99.dp)
                                ) {
                                    Text(
                                        text = if (unreadCount > 99) "99+" else "$unreadCount",
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onPrimary
                                        ),
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                                    )
                                }
                            }
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Chat,
                                contentDescription = null,
                                tint = BrassGold,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = "Nhắn tin",
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontWeight = FontWeight.Bold,
                                    color = BrassGold
                                )
                            )
                        }
                    }
                }
            }

            // Fixed-height scrollable chat box: newest messages pinned at bottom, swipe up for older
            Surface(
                color = ObsidianSurfaceVariant.copy(alpha = 0.72f),
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(0.8.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(148.dp)
                ) {
                    if (reversedMessages.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(14.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "Chưa có tin nhắn sảnh chờ — Chạm \"Nhắn tin\" để rủ mọi người mở bàn!",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )
                        }
                    } else {
                        LazyColumn(
                            state = chatListState,
                            reverseLayout = true,
                            contentPadding = PaddingValues(start = 10.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier
                                .fillMaxSize()
                                .drawWithContent {
                                    drawContent()
                                    val layoutInfo = chatListState.layoutInfo
                                    val totalItems = layoutInfo.totalItemsCount
                                    val visibleItems = layoutInfo.visibleItemsInfo.size
                                    if (totalItems > 0) {
                                        val barWidth = 3.5.dp.toPx()
                                        val padV = 6.dp.toPx()
                                        val trackH = (size.height - padV * 2f).coerceAtLeast(1f)
                                        val x = size.width - barWidth - 4.dp.toPx()
                                        drawRoundRect(
                                            color = MintTeal.copy(alpha = 0.14f),
                                            topLeft = Offset(x, padV),
                                            size = Size(barWidth, trackH),
                                            cornerRadius = CornerRadius(barWidth, barWidth)
                                        )
                                        val fraction = (visibleItems.toFloat() / totalItems.toFloat()).coerceIn(0.18f, 1f)
                                        val thumbH = trackH * fraction
                                        val maxScrollIdx = (totalItems - visibleItems).coerceAtLeast(1)
                                        // reverseLayout: index 0 is bottom (newest), higher index is older (top)
                                        val progressFromBottom = (chatListState.firstVisibleItemIndex.toFloat() / maxScrollIdx.toFloat()).coerceIn(0f, 1f)
                                        val thumbTop = padV + (trackH - thumbH) * (1f - progressFromBottom)
                                        drawRoundRect(
                                            color = MintTeal.copy(alpha = 0.65f),
                                            topLeft = Offset(x, thumbTop),
                                            size = Size(barWidth, thumbH),
                                            cornerRadius = CornerRadius(barWidth, barWidth)
                                        )
                                    }
                                }
                        ) {
                            items(reversedMessages, key = { it.id }) { msg ->
                                val isMine = msg.senderId == currentUserId
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.Top
                                ) {
                                    Text(
                                        text = if (isMine) "Bạn:" else "${msg.senderName}:",
                                        style = MaterialTheme.typography.labelMedium.copy(
                                            fontWeight = FontWeight.Bold,
                                            color = if (isMine) MintTeal else BrassGold
                                        ),
                                        maxLines = 1
                                    )
                                    Text(
                                        text = msg.text,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun OnlineRoomCard(
    room: OnlineRoomListing,
    onClick: () -> Unit
) {
    val isSam = room.gameType == "SAM_LOC"
    val accentColor = if (isSam) MintTeal else BrassGold
    Card(
        onClick = onClick,
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = ObsidianSurface),
        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.42f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("online_room_card_${room.roomId}")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Surface(
                            color = accentColor.copy(alpha = 0.18f),
                            shape = RoundedCornerShape(6.dp)
                        ) {
                            Text(
                                text = if (isSam) "♦ SÂM LỐC" else "♠ POKER",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontWeight = FontWeight.ExtraBold,
                                    color = accentColor
                                ),
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                        Text(
                            text = room.roomName,
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = BrassGold
                        )
                    }
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = if (isSam) {
                            "Chủ phòng: ${room.hostName} • Cược %,d/lá".format(room.samBetPerCard)
                        } else {
                            "Chủ phòng: ${room.hostName}"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Surface(
                    color = MintTealContainer,
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text(
                        text = "#${room.roomId}",
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontFamily = MonoChipFamily,
                            fontWeight = FontWeight.Bold,
                            color = MintTeal
                        ),
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OnlineInfoTag(
                    icon = Icons.Filled.Person,
                    text = "${room.playerCount}/${room.maxPlayers}"
                )
                OnlineInfoTag(
                    icon = Icons.Filled.Toll,
                    text = if (isSam) "%,d (%,d/lá)".format(room.startingChips, room.samBetPerCard) else "%,d".format(room.startingChips)
                )
                OnlineInfoTag(
                    icon = Icons.Filled.Timer,
                    text = "${room.turnTimeoutSeconds}s"
                )
                OnlineInfoTag(
                    icon = if (room.passwordRequired) Icons.Filled.Lock else Icons.Filled.LockOpen,
                    text = if (room.passwordRequired) "Mật khẩu" else "Mở"
                )
            }
        }
    }
}

@Composable
private fun OnlineInfoTag(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    text: String
) {
    Surface(
        color = ObsidianSurfaceVariant,
        shape = RoundedCornerShape(8.dp)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = BrassGold,
                modifier = Modifier.size(13.dp)
            )
            Text(
                text = text,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontFamily = MonoChipFamily,
                    color = MaterialTheme.colorScheme.onSurface
                )
            )
        }
    }
}

@Composable
private fun OnlineJoinRoomDialog(
    title: String,
    initialRoomCode: String,
    lockRoomCode: Boolean,
    requirePasswordField: Boolean,
    initialPlayerName: String,
    isBusy: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (roomCode: String, playerName: String, password: String) -> Unit
) {
    var roomCode by remember { mutableStateOf(initialRoomCode) }
    var name by remember { mutableStateOf(initialPlayerName) }
    var password by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ObsidianSurface,
        title = { Text(title, color = BrassGold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (!lockRoomCode) {
                    OutlinedTextField(
                        value = roomCode,
                        onValueChange = { input ->
                            roomCode = input.uppercase().filter { it.isLetterOrDigit() }.take(8)
                        },
                        label = { Text("Mã phòng (6 ký tự)") },
                        placeholder = { Text("VD: CAFE88") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("online_join_code_input")
                    )
                }

                OutlinedTextField(
                    value = name,
                    onValueChange = { if (it.length <= 20) name = it },
                    label = { Text(stringResource(R.string.label_player_name)) },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("online_join_name_input")
                )

                if (requirePasswordField) {
                    OutlinedTextField(
                        value = password,
                        onValueChange = { if (it.length <= 24) password = it },
                        label = {
                            Text(
                                if (lockRoomCode) "Mật khẩu phòng" else "Mật khẩu (để trống nếu mở)"
                            )
                        },
                        singleLine = true,
                        visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            IconButton(onClick = { showPassword = !showPassword }) {
                                Icon(
                                    imageVector = if (showPassword) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                    contentDescription = stringResource(R.string.cd_toggle_password)
                                )
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("online_join_password_input")
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(roomCode, name, password) },
                enabled = !isBusy && roomCode.trim().length >= 4 && name.isNotBlank(),
                colors = ButtonDefaults.buttonColors(
                    containerColor = BrassGold,
                    contentColor = OnBrassGold
                ),
                modifier = Modifier.testTag("online_confirm_join_button")
            ) {
                Text("Vào bàn")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Hủy")
            }
        }
    )
}

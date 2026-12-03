package com.example.poker.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Lan
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material.icons.filled.Refresh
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
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.poker.model.DiscoveredRoom
import com.example.poker.network.LanConstants
import com.example.ui.theme.BrassGold
import com.example.ui.theme.CrimsonBet
import com.example.ui.theme.CrimsonContainer
import com.example.ui.theme.MintTeal
import com.example.ui.theme.MintTealContainer
import com.example.ui.theme.MonoChipFamily
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.OnBrassGold

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun JoinRoomScreen(
    initialPlayerName: String,
    rooms: List<DiscoveredRoom>,
    isScanning: Boolean,
    isBusy: Boolean,
    errorMessage: String?,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onClearError: () -> Unit,
    onLockedRoomTap: () -> Unit,
    onJoinRoom: (hostIp: String, port: Int, playerName: String, password: String) -> Unit
) {
    BackHandler(onBack = onBack)

    var selectedRoom by remember { mutableStateOf<DiscoveredRoom?>(null) }
    var showManualDialog by rememberSaveable { mutableStateOf(false) }

    Scaffold(
        containerColor = ObsidianBg,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.title_join_rooms),
                        style = MaterialTheme.typography.titleLarge
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("join_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.cd_back)
                        )
                    }
                },
                actions = {
                    TextButton(
                        onClick = {
                            onClearError()
                            showManualDialog = true
                        },
                        modifier = Modifier.testTag("join_manual_ip_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Lan,
                            contentDescription = null,
                            tint = BrassGold,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Nhập IP", color = BrassGold)
                    }
                    IconButton(
                        onClick = onRefresh,
                        modifier = Modifier.testTag("join_refresh_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Refresh,
                            contentDescription = stringResource(R.string.cd_refresh),
                            tint = MintTeal
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = ObsidianBg,
                    titleContentColor = MintTeal
                )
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
            if (isScanning) {
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth(),
                    color = MintTeal,
                    trackColor = ObsidianSurface
                )
            }

            if (errorMessage != null) {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .widthIn(max = 560.dp)
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 10.dp)
                ) {
                    Text(
                        text = errorMessage,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(14.dp)
                    )
                }
            }

            if (rooms.isEmpty()) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.widthIn(max = 420.dp)
                    ) {
                        Surface(
                            color = ObsidianSurface,
                            shape = RoundedCornerShape(24.dp),
                            border = BorderStroke(1.dp, MintTeal.copy(alpha = 0.35f))
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Radar,
                                contentDescription = null,
                                tint = MintTeal,
                                modifier = Modifier
                                    .padding(20.dp)
                                    .size(44.dp)
                            )
                        }
                        Text(
                            text = "Đang tìm phòng Poker & Sâm Lốc trên mạng LAN...",
                            style = MaterialTheme.typography.titleMedium,
                            textAlign = TextAlign.Center
                        )
                        Text(
                            text = "Hãy chắc chắn thiết bị chủ phòng (Server) và máy của bạn đang kết nối cùng một mạng Wi-Fi hoặc Hotspot.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        OutlinedButton(
                            onClick = {
                                onClearError()
                                showManualDialog = true
                            },
                            border = BorderStroke(1.dp, BrassGold),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("empty_manual_connect_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Lan,
                                contentDescription = null,
                                tint = BrassGold
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = stringResource(R.string.btn_manual_connect),
                                color = BrassGold
                            )
                        }
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .widthIn(max = 580.dp)
                        .fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(rooms, key = { it.roomId }) { room ->
                        DiscoveredRoomCard(
                            room = room,
                            onClick = {
                                onClearError()
                                if (room.isLocked) {
                                    onLockedRoomTap()
                                } else {
                                    selectedRoom = room
                                }
                            }
                        )
                    }
                }
            }
        }
    }

    // Join Discovered Room Dialog (asks player display name + optional password)
    selectedRoom?.let { room ->
        JoinRoomCredentialsDialog(
            title = "Vào phòng: ${room.roomName}",
            subtitle = "Chủ phòng: ${room.hostName} • ${room.hostIp}:${room.port}",
            initialPlayerName = initialPlayerName,
            requirePassword = room.hasPassword,
            showIpInputs = false,
            isBusy = isBusy,
            errorMessage = errorMessage,
            onDismiss = { selectedRoom = null },
            onConfirm = { _, _, name, pass ->
                onJoinRoom(room.hostIp, room.port, name, pass)
            }
        )
    }

    // Manual IP:Port Connect Dialog
    if (showManualDialog) {
        JoinRoomCredentialsDialog(
            title = stringResource(R.string.btn_manual_connect),
            subtitle = "Nhập địa chỉ IP hiển thị trên máy chủ phòng",
            initialPlayerName = initialPlayerName,
            requirePassword = true,
            showIpInputs = true,
            isBusy = isBusy,
            errorMessage = errorMessage,
            onDismiss = { showManualDialog = false },
            onConfirm = { ip, port, name, pass ->
                onJoinRoom(ip, port, name, pass)
            }
        )
    }
}

@Composable
private fun DiscoveredRoomCard(
    room: DiscoveredRoom,
    onClick: () -> Unit
) {
    val locked = room.isLocked
    val isSam = room.gameType == com.example.poker.model.GameType.SAM_LOC.name
    val accentColor = if (isSam) MintTeal else BrassGold
    val borderColor = if (locked) CrimsonBet.copy(alpha = 0.4f) else accentColor.copy(alpha = 0.48f)

    Card(
        onClick = onClick,
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = ObsidianSurface),
        border = BorderStroke(1.dp, borderColor),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("discovered_room_card_${room.roomId}")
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
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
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
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        if (room.hasPassword) {
                            Icon(
                                imageVector = Icons.Filled.Lock,
                                contentDescription = "Có mật khẩu",
                                tint = BrassGold,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "Chủ phòng: ${room.hostName} • ${room.hostIp}:${room.port}",
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontFamily = MonoChipFamily,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    )
                }

                Spacer(modifier = Modifier.width(8.dp))

                Surface(
                    color = if (locked) CrimsonContainer else MintTealContainer,
                    shape = RoundedCornerShape(99.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = if (locked) Icons.Filled.Lock else Icons.Filled.LockOpen,
                            contentDescription = null,
                            tint = if (locked) CrimsonBet else MintTeal,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = if (locked) "Đã khóa" else "Đang mở",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = FontWeight.Bold,
                                color = if (locked) CrimsonBet else MintTeal
                            )
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                RoomStatBadge(
                    icon = Icons.Filled.Groups,
                    text = "${room.playerCount}/${room.maxPlayers}"
                )
                RoomStatBadge(
                    icon = Icons.Filled.Toll,
                    text = if (isSam) "%,d (%,d/lá)".format(room.startingChips, room.samBetPerCard) else "%,d".format(room.startingChips)
                )
                RoomStatBadge(
                    icon = Icons.Filled.Timer,
                    text = "${room.turnTimeoutSeconds}s"
                )
            }
        }
    }
}

@Composable
private fun RoomStatBadge(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    text: String
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = BrassGold,
            modifier = Modifier.size(15.dp)
        )
        Spacer(modifier = Modifier.width(4.dp))
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall.copy(
                fontFamily = MonoChipFamily,
                color = MaterialTheme.colorScheme.onSurface
            )
        )
    }
}

@Composable
private fun JoinRoomCredentialsDialog(
    title: String,
    subtitle: String,
    initialPlayerName: String,
    requirePassword: Boolean,
    showIpInputs: Boolean,
    isBusy: Boolean,
    errorMessage: String?,
    onDismiss: () -> Unit,
    onConfirm: (ip: String, port: Int, playerName: String, password: String) -> Unit
) {
    var playerName by rememberSaveable(initialPlayerName) { mutableStateOf(initialPlayerName) }
    var ipText by rememberSaveable { mutableStateOf("") }
    var portText by rememberSaveable { mutableStateOf(LanConstants.DEFAULT_TCP_PORT.toString()) }
    var password by rememberSaveable { mutableStateOf("") }
    var showPass by rememberSaveable { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = { if (!isBusy) onDismiss() },
        containerColor = ObsidianSurface,
        title = {
            Column {
                Text(text = title, style = MaterialTheme.typography.titleLarge, color = BrassGold)
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (errorMessage != null) {
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text(
                            text = errorMessage,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }

                OutlinedTextField(
                    value = playerName,
                    onValueChange = { if (it.length <= 20) playerName = it },
                    label = { Text(stringResource(R.string.label_player_name)) },
                    placeholder = { Text(stringResource(R.string.hint_player_name)) },
                    leadingIcon = { Icon(Icons.Filled.Person, contentDescription = null) },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("join_player_name_input")
                )

                if (showIpInputs) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = ipText,
                            onValueChange = { ipText = it.trim() },
                            label = { Text("IP máy chủ") },
                            placeholder = { Text("192.168.1.x") },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1.6f)
                                .testTag("join_manual_ip_input")
                        )
                        OutlinedTextField(
                            value = portText,
                            onValueChange = { portText = it.filter { ch -> ch.isDigit() }.take(5) },
                            label = { Text("Cổng") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("join_manual_port_input")
                        )
                    }
                }

                if (requirePassword) {
                    OutlinedTextField(
                        value = password,
                        onValueChange = { if (it.length <= 24) password = it },
                        label = {
                            Text(
                                if (showIpInputs) "Mật khẩu (nếu có)" else "Mật khẩu phòng"
                            )
                        },
                        leadingIcon = { Icon(Icons.Filled.Lock, contentDescription = null) },
                        trailingIcon = {
                            IconButton(onClick = { showPass = !showPass }) {
                                Icon(
                                    imageVector = if (showPass) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                    contentDescription = stringResource(R.string.cd_toggle_password)
                                )
                            }
                        },
                        visualTransformation = if (showPass) VisualTransformation.None else PasswordVisualTransformation(),
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("join_password_input")
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val port = portText.toIntOrNull() ?: LanConstants.DEFAULT_TCP_PORT
                    onConfirm(ipText, port, playerName, password)
                },
                enabled = !isBusy && playerName.isNotBlank() && (!showIpInputs || ipText.isNotBlank()),
                colors = ButtonDefaults.buttonColors(
                    containerColor = BrassGold,
                    contentColor = OnBrassGold
                ),
                modifier = Modifier.testTag("confirm_join_room_button")
            ) {
                if (isBusy) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        color = OnBrassGold,
                        strokeWidth = 2.dp
                    )
                } else {
                    Text("Vào bàn", fontWeight = FontWeight.Bold)
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !isBusy) {
                Text("Hủy")
            }
        }
    )
}

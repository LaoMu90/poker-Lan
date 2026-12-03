package com.example.poker.ui.screens

import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.filled.ChatBubble
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Toll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.poker.model.PlayerView
import com.example.poker.model.TableSnapshot
import com.example.ui.theme.BrassGold
import com.example.ui.theme.BrassGoldContainer
import com.example.ui.theme.CrimsonBet
import com.example.ui.theme.MintTeal
import com.example.ui.theme.MintTealContainer
import com.example.ui.theme.MonoChipFamily
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.ObsidianSurfaceVariant
import com.example.ui.theme.OnBrassGold

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LobbyScreen(
    snapshot: TableSnapshot,
    isHost: Boolean,
    unreadChatCount: Int,
    errorMessage: String?,
    onStartGame: () -> Unit,
    onOpenChat: () -> Unit,
    onLeaveOrClose: () -> Unit,
    onCopiedIp: () -> Unit
) {
    var showLeaveConfirm by remember { mutableStateOf(false) }
    val clipboard = LocalClipboardManager.current

    BackHandler { showLeaveConfirm = true }

    Scaffold(
        containerColor = ObsidianBg,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = snapshot.roomName,
                            style = MaterialTheme.typography.titleLarge,
                            color = BrassGold
                        )
                        Text(
                            text = "Phòng chờ • ${snapshot.players.size}/${snapshot.maxPlayers} người chơi",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                actions = {
                    IconButton(
                        onClick = onOpenChat,
                        modifier = Modifier.testTag("lobby_chat_button")
                    ) {
                        BadgedBox(
                            badge = {
                                if (unreadChatCount > 0) {
                                    Badge(containerColor = CrimsonBet) {
                                        Text(unreadChatCount.toString())
                                    }
                                }
                            }
                        ) {
                            Icon(
                                imageVector = Icons.Filled.ChatBubble,
                                contentDescription = stringResource(R.string.cd_chat),
                                tint = BrassGold
                            )
                        }
                    }
                    IconButton(
                        onClick = { showLeaveConfirm = true },
                        modifier = Modifier.testTag("lobby_leave_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ExitToApp,
                            contentDescription = stringResource(R.string.btn_leave_room),
                            tint = CrimsonBet
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = ObsidianBg)
            )
        },
        bottomBar = {
            Surface(
                color = ObsidianSurface,
                tonalElevation = 6.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 20.dp, vertical = 14.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (isHost) {
                        val canStart = snapshot.players.size >= 2
                        val isOnline = snapshot.hostIp == "ONLINE"
                        Text(
                            text = if (canStart) {
                                "Khi bắt đầu, phòng sẽ tự động KHÓA và không nhận thêm người chơi."
                            } else if (isOnline) {
                                "Gửi mã phòng ${snapshot.roomId} cho bạn bè (cần ít nhất 2 người để bắt đầu)."
                            } else {
                                "Cần ít nhất 2 người chơi trong mạng LAN để bắt đầu ván đấu."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (canStart) MintTeal else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Button(
                            onClick = onStartGame,
                            enabled = canStart,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = BrassGold,
                                contentColor = OnBrassGold
                            ),
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier
                                .widthIn(max = 560.dp)
                                .fillMaxWidth()
                                .height(54.dp)
                                .testTag("lobby_start_game_button")
                        ) {
                            Icon(Icons.Filled.PlayArrow, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Bắt đầu chơi & Khóa phòng",
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                            )
                        }
                    } else {
                        Text(
                            text = "Đang chờ chủ phòng bắt đầu ván đấu...",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MintTeal
                        )
                        OutlinedButton(
                            onClick = { showLeaveConfirm = true },
                            border = BorderStroke(1.dp, CrimsonBet.copy(alpha = 0.7f)),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .widthIn(max = 560.dp)
                                .fillMaxWidth()
                                .height(48.dp)
                        ) {
                            Text(stringResource(R.string.btn_leave_room), color = CrimsonBet)
                        }
                    }
                }
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            LazyColumn(
                modifier = Modifier
                    .widthIn(max = 580.dp)
                    .fillMaxWidth()
                    .weight(1f),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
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
                                modifier = Modifier.padding(12.dp)
                            )
                        }
                    }
                }

                // Connection & Rules Card
                item {
                    Surface(
                        color = ObsidianSurface,
                        shape = RoundedCornerShape(20.dp),
                        border = BorderStroke(1.dp, BrassGold.copy(alpha = 0.35f))
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                val isOnline = snapshot.hostIp == "ONLINE"
                                val shareValue = if (isOnline) snapshot.roomId else "${snapshot.hostIp}:${snapshot.hostPort}"
                                Column {
                                    Text(
                                        text = if (isOnline) "MÃ PHÒNG ONLINE (GỬI BẠN BÈ)" else "ĐỊA CHỈ PHÒNG SERVER",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(
                                        text = shareValue,
                                        style = MaterialTheme.typography.titleMedium.copy(
                                            fontFamily = MonoChipFamily,
                                            color = MintTeal,
                                            fontWeight = FontWeight.Bold
                                        )
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        clipboard.setText(AnnotatedString(shareValue))
                                        onCopiedIp()
                                    },
                                    modifier = Modifier.testTag("lobby_copy_ip_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.ContentCopy,
                                        contentDescription = stringResource(R.string.cd_copy_ip),
                                        tint = BrassGold
                                    )
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                LobbyRulePill(
                                    icon = Icons.Filled.Toll,
                                    label = "Chip %,d".format(snapshot.startingChips),
                                    modifier = Modifier.weight(1f)
                                )
                                LobbyRulePill(
                                    icon = Icons.Filled.Timer,
                                    label = "${snapshot.turnTimeoutSeconds}s/lượt",
                                    modifier = Modifier.weight(1f)
                                )
                                LobbyRulePill(
                                    icon = if (snapshot.hasPassword) Icons.Filled.Lock else Icons.Filled.LockOpen,
                                    label = if (snapshot.hasPassword) "Mật khẩu" else "Mở",
                                    modifier = Modifier.weight(1f)
                                )
                            }

                            Text(
                                text = if (snapshot.isSamLoc) {
                                    "Sâm Lốc • Cược %,d chip/lá • Cóng x15 • Chặt 2 x10 • Tối đa %d người"
                                        .format(snapshot.samBetPerCard, snapshot.maxPlayers)
                                } else {
                                    "Poker Hold'em • Mù nhỏ / Mù lớn: ${snapshot.smallBlind} / ${snapshot.bigBlind} chip"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = if (snapshot.isSamLoc) MintTeal else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                item {
                    Text(
                        text = "Người chơi trong bàn (${snapshot.players.size}/${snapshot.maxPlayers})",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }

                items(snapshot.players, key = { it.id }) { player ->
                    LobbyPlayerRow(
                        player = player,
                        isSelf = player.id == snapshot.selfPlayerId
                    )
                }
            }
        }
    }

    if (showLeaveConfirm) {
        AlertDialog(
            onDismissRequest = { showLeaveConfirm = false },
            containerColor = ObsidianSurface,
            title = {
                Text(
                    text = if (isHost) "Đóng phòng chơi?" else "Rời khỏi phòng?",
                    color = BrassGold
                )
            },
            text = {
                Text(
                    text = if (isHost) {
                        "Bạn là máy chủ. Đóng phòng sẽ ngắt kết nối toàn bộ người chơi khác."
                    } else {
                        "Bạn có chắc chắn muốn rời phòng chờ này không?"
                    }
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showLeaveConfirm = false
                        onLeaveOrClose()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = CrimsonBet)
                ) {
                    Text(if (isHost) stringResource(R.string.btn_close_room) else stringResource(R.string.btn_leave_room))
                }
            },
            dismissButton = {
                TextButton(onClick = { showLeaveConfirm = false }) {
                    Text("Ở lại")
                }
            }
        )
    }
}

@Composable
private fun LobbyRulePill(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    modifier: Modifier = Modifier
) {
    Surface(
        color = ObsidianSurfaceVariant,
        shape = RoundedCornerShape(12.dp),
        modifier = modifier
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = BrassGold,
                modifier = Modifier.size(15.dp)
            )
            Spacer(modifier = Modifier.width(5.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontFamily = MonoChipFamily,
                    color = MaterialTheme.colorScheme.onSurface
                ),
                maxLines = 1
            )
        }
    }
}

@Composable
private fun LobbyPlayerRow(
    player: PlayerView,
    isSelf: Boolean
) {
    Surface(
        color = ObsidianSurface,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(
            width = 1.dp,
            color = if (isSelf) MintTeal.copy(alpha = 0.55f) else MaterialTheme.colorScheme.outline
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val initial = player.name.firstOrNull()?.uppercase() ?: "P"
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(CircleShape)
                    .background(if (player.isHost) BrassGoldContainer else MintTealContainer),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = initial,
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontWeight = FontWeight.Bold,
                        color = if (player.isHost) BrassGold else MintTeal
                    )
                )
            }

            Spacer(modifier = Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = player.name,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    if (player.isHost) {
                        Surface(
                            color = BrassGoldContainer,
                            shape = RoundedCornerShape(6.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.status_host_badge),
                                style = MaterialTheme.typography.labelSmall.copy(color = BrassGold),
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                    if (isSelf) {
                        Surface(
                            color = MintTealContainer,
                            shape = RoundedCornerShape(6.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.status_you_badge),
                                style = MaterialTheme.typography.labelSmall.copy(color = MintTeal),
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
                Text(
                    text = "Ghế #${player.seatIndex + 1} • Sẵn sàng",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Text(
                text = "%,d".format(player.chips),
                style = MaterialTheme.typography.titleSmall.copy(
                    fontFamily = MonoChipFamily,
                    color = BrassGold
                )
            )
        }
    }
}

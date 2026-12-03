package com.example.poker.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.filled.AddCircle
import androidx.compose.material.icons.filled.ChatBubble
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Toll
import androidx.compose.material.icons.filled.WifiOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.poker.engine.HandEvaluator
import com.example.poker.model.Card
import com.example.poker.model.ChatMessage
import com.example.poker.model.GameStage
import com.example.poker.model.PlayerActionType
import com.example.poker.model.PlayerView
import com.example.poker.model.TableSnapshot
import com.example.poker.ui.components.EmptyCardSlot
import com.example.poker.ui.components.HandResultSpotlightCard
import com.example.poker.ui.components.HostChipRequestsListDialog
import com.example.poker.ui.components.HostPendingChipBanner
import androidx.compose.runtime.mutableLongStateOf
import com.example.poker.ui.components.PlayingCardView
import com.example.poker.ui.components.PushToTalkMicButton
import com.example.poker.ui.components.RequestChipsDialog
import com.example.poker.ui.components.SpeakingSpeakerBadge
import com.example.poker.ui.components.VoiceRecordingPill
import com.example.ui.theme.AmberTimer
import com.example.ui.theme.BrassGold
import com.example.ui.theme.BrassGoldContainer
import com.example.ui.theme.CrimsonBet
import com.example.ui.theme.CrimsonContainer
import com.example.ui.theme.EmeraldFeltDark
import com.example.ui.theme.EmeraldFeltLight
import com.example.ui.theme.EmeraldFeltMid
import com.example.ui.theme.MintTeal
import com.example.ui.theme.MintTealContainer
import com.example.ui.theme.MonoChipFamily
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.ObsidianSurfaceVariant
import com.example.ui.theme.OnBrassGold
import com.example.ui.theme.OnMintTeal
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import com.example.poker.ui.util.triggerTurnVibration
import com.example.ui.theme.TableRailBrass
import com.example.ui.theme.TableRailWood
import kotlin.math.roundToInt

@Composable
fun PokerTableScreen(
    snapshot: TableSnapshot,
    isHost: Boolean,
    unreadChatCount: Int,
    latestChatToast: ChatMessage?,
    speakingPlayerId: String? = null,
    onAction: (PlayerActionType, Int?) -> Unit,
    onDealNextHand: () -> Unit,
    onResetMatch: () -> Unit,
    onRequestOrAddChips: (Int, String) -> Unit,
    onApproveChipRequest: (String) -> Unit,
    onRejectChipRequest: (String) -> Unit,
    onOpenChat: () -> Unit,
    onSendVoiceNote: (mimeType: String, audioBase64: String, durationMs: Int) -> Unit = { _, _, _ -> },
    onVoiceHint: (String) -> Unit = {},
    onLeaveOrClose: () -> Unit
) {
    var showLeaveDialog by remember { mutableStateOf(false) }
    var showRoomInfoDialog by remember { mutableStateOf(false) }
    var showRequestChipsDialog by remember { mutableStateOf(false) }
    var showHostRequestsDialog by remember { mutableStateOf(false) }
    var isRecordingVoice by remember { mutableStateOf(false) }
    var voiceElapsedMs by remember { mutableLongStateOf(0L) }

    val isHandOverStage = snapshot.gameStage == GameStage.SHOWDOWN ||
        snapshot.gameStage == GameStage.MATCH_OVER
    var dismissedResultForHand by remember(snapshot.handNumber, isHandOverStage) {
        mutableStateOf(false)
    }

    BackHandler { showLeaveDialog = true }

    val context = LocalContext.current
    val turnNotifyKey = remember(snapshot.isMyTurn, snapshot.handNumber, snapshot.stage, snapshot.activePlayerId) {
        if (snapshot.isMyTurn) "${snapshot.handNumber}_${snapshot.stage}_${snapshot.activePlayerId}" else null
    }
    LaunchedEffect(turnNotifyKey) {
        if (turnNotifyKey != null) {
            triggerTurnVibration(context)
        }
    }

    val self = snapshot.selfPlayer
    val myPendingRequest = snapshot.pendingChipRequests.firstOrNull { it.playerId == snapshot.selfPlayerId }
    val opponents = remember(snapshot.players, snapshot.selfPlayerId) {
        val selfSeat = self?.seatIndex ?: 0
        snapshot.players
            .filter { it.id != snapshot.selfPlayerId }
            .sortedBy { (it.seatIndex - selfSeat + snapshot.maxPlayers) % snapshot.maxPlayers }
    }

    val selfBestHandName = remember(self?.visibleCards, snapshot.communityCards) {
        val myCards = self?.visibleCards.orEmpty()
        val board = snapshot.communityCards
        if (myCards.size == 2 && board.size >= 3) {
            runCatching {
                val all = (myCards + board).map { Card.fromWireCode(it) }
                HandEvaluator.evaluateBestHand(all).category.viName
            }.getOrNull()
        } else null
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBg)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        // 1. Top Compact Table HUD
        TableTopHud(
            snapshot = snapshot,
            isHost = isHost,
            unreadChatCount = unreadChatCount,
            pendingRequestCount = snapshot.pendingChipRequests.size,
            onChipButtonClick = {
                if (isHost && snapshot.pendingChipRequests.isNotEmpty()) {
                    showHostRequestsDialog = true
                } else {
                    showRequestChipsDialog = true
                }
            },
            onOpenChat = onOpenChat,
            onSendVoiceNote = onSendVoiceNote,
            onVoiceHint = onVoiceHint,
            onRecordingStateChanged = { rec, ms ->
                isRecordingVoice = rec
                voiceElapsedMs = ms
            },
            onOpenInfo = { showRoomInfoDialog = true },
            onExitClick = { showLeaveDialog = true }
        )

        Box(
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = Alignment.Center
        ) {
            VoiceRecordingPill(
                isRecording = isRecordingVoice,
                elapsedMs = voiceElapsedMs,
                modifier = Modifier.padding(top = 2.dp, bottom = 2.dp)
            )
        }

        // 1b. Live Host Chip Request Approval Banner (immediate one-tap approve/reject)
        if (isHost && snapshot.pendingChipRequests.isNotEmpty()) {
            HostPendingChipBanner(
                requests = snapshot.pendingChipRequests,
                onApprove = onApproveChipRequest,
                onReject = onRejectChipRequest,
                onOpenAll = { showHostRequestsDialog = true }
            )
        }

        // 2. Opponents Row
        LazyRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 6.dp),
            contentPadding = PaddingValues(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)
        ) {
            items(opponents, key = { it.id }) { opponent ->
                OpponentSeatCard(
                    player = opponent,
                    isActiveTurn = snapshot.activePlayerId == opponent.id,
                    isWinner = opponent.id in snapshot.winnerIds,
                    isSpeaking = speakingPlayerId == opponent.id,
                    turnRemaining = snapshot.turnRemainingSeconds,
                    turnTotal = snapshot.turnTimeoutSeconds
                )
            }
        }

        // 3. Center Emerald Felt Poker Table
        BoxWithConstraints(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 4.dp),
            contentAlignment = Alignment.Center
        ) {
            val isWide = maxWidth > 540.dp
            val boardCardWidth = if (isWide) 64.dp else 54.dp
            val boardCardHeight = if (isWide) 90.dp else 76.dp

            Box(
                modifier = Modifier
                    .widthIn(max = 680.dp)
                    .fillMaxSize()
                    .clip(RoundedCornerShape(44.dp))
                    .background(TableRailWood)
                    .border(2.5.dp, TableRailBrass.copy(alpha = 0.7f), RoundedCornerShape(44.dp))
                    .padding(8.dp)
                    .clip(RoundedCornerShape(36.dp))
                    .background(
                        Brush.radialGradient(
                            colors = listOf(EmeraldFeltLight, EmeraldFeltMid, EmeraldFeltDark)
                        )
                    )
                    .border(1.5.dp, BrassGold.copy(alpha = 0.35f), RoundedCornerShape(36.dp))
                    .padding(horizontal = 14.dp, vertical = 12.dp)
            ) {
                Column(
                    modifier = Modifier.fillMaxSize(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    // Top of Felt: Stage & Pot Pill
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "VÁN #${snapshot.handNumber} • ${snapshot.gameStage.viLabel.uppercase()}",
                            style = MaterialTheme.typography.labelSmall.copy(
                                letterSpacing = 1.2.sp,
                                color = BrassGold.copy(alpha = 0.85f)
                            )
                        )
                        Surface(
                            color = ObsidianBg.copy(alpha = 0.72f),
                            shape = RoundedCornerShape(99.dp),
                            border = BorderStroke(1.2.dp, BrassGold.copy(alpha = 0.6f))
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Toll,
                                    contentDescription = null,
                                    tint = BrassGold,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "POT %,d".format(snapshot.pot),
                                    style = MaterialTheme.typography.titleMedium.copy(
                                        fontFamily = MonoChipFamily,
                                        fontWeight = FontWeight.Bold,
                                        color = BrassGold
                                    )
                                )
                            }
                        }
                    }

                    // Center of Felt: 5 Community Cards
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        for (i in 0 until 5) {
                            val code = snapshot.communityCards.getOrNull(i)
                            if (code != null) {
                                PlayingCardView(
                                    cardCode = code,
                                    width = boardCardWidth,
                                    height = boardCardHeight
                                )
                            } else {
                                EmptyCardSlot(
                                    width = boardCardWidth,
                                    height = boardCardHeight
                                )
                            }
                        }
                    }

                    // Bottom of Felt: Event or Showdown Winner Banner
                    val isResultBanner = snapshot.gameStage == GameStage.SHOWDOWN ||
                        snapshot.gameStage == GameStage.MATCH_OVER
                    Surface(
                        color = if (isResultBanner) BrassGoldContainer.copy(alpha = 0.92f)
                        else ObsidianBg.copy(alpha = 0.55f),
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(
                            1.dp,
                            if (isResultBanner) BrassGold else Color.White.copy(alpha = 0.12f)
                        )
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (isResultBanner) {
                                Icon(
                                    imageVector = Icons.Filled.EmojiEvents,
                                    contentDescription = null,
                                    tint = BrassGold,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                            }
                            Text(
                                text = snapshot.winningSummary.ifBlank { snapshot.lastEventBanner },
                                style = MaterialTheme.typography.bodySmall.copy(
                                    fontWeight = if (isResultBanner) FontWeight.Bold else FontWeight.Medium,
                                    color = if (isResultBanner) BrassGold else MaterialTheme.colorScheme.onSurface
                                ),
                                textAlign = TextAlign.Center,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                // Universal End-of-Hand Winner Spotlight Overlay (shown to BOTH winners and losers)
                this@Column.AnimatedVisibility(
                    visible = isHandOverStage && !dismissedResultForHand &&
                        (snapshot.handWinners.isNotEmpty() || snapshot.winningSummary.isNotBlank()),
                    enter = fadeIn(),
                    exit = fadeOut(),
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(horizontal = 6.dp)
                ) {
                    HandResultSpotlightCard(
                        snapshot = snapshot,
                        onDismiss = { dismissedResultForHand = true }
                    )
                }

                // Floating Incoming Chat Toast Overlay inside Table
                this@Column.AnimatedVisibility(
                    visible = latestChatToast != null,
                    enter = fadeIn(),
                    exit = fadeOut(),
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(4.dp)
                ) {
                    latestChatToast?.let { toast ->
                        Surface(
                            color = ObsidianSurface.copy(alpha = 0.92f),
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, MintTeal.copy(alpha = 0.6f)),
                            modifier = Modifier
                                .widthIn(max = 220.dp)
                                .clickable(onClick = onOpenChat)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.ChatBubble,
                                    contentDescription = null,
                                    tint = MintTeal,
                                    modifier = Modifier.size(14.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "${toast.senderName}: ${toast.text}",
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }

        // 4. Bottom Self Dock + Betting Controls
        if (self != null) {
            SelfPlayerAndActionConsole(
                snapshot = snapshot,
                self = self,
                selfBestHandName = selfBestHandName,
                isHost = isHost,
                hasPendingChipRequest = myPendingRequest != null,
                onRequestChipsClick = { showRequestChipsDialog = true },
                onAction = onAction,
                onDealNextHand = onDealNextHand,
                onResetMatch = onResetMatch
            )
        }
    }

    if (showRequestChipsDialog && self != null) {
        RequestChipsDialog(
            isHost = isHost,
            currentChips = self.chips,
            startingChips = snapshot.startingChips,
            existingPendingAmount = myPendingRequest?.amount,
            onDismiss = { showRequestChipsDialog = false },
            onConfirm = onRequestOrAddChips
        )
    }

    if (showHostRequestsDialog && isHost) {
        HostChipRequestsListDialog(
            requests = snapshot.pendingChipRequests,
            onApprove = onApproveChipRequest,
            onReject = onRejectChipRequest,
            onHostSelfTopUpClick = { showRequestChipsDialog = true },
            onDismiss = { showHostRequestsDialog = false }
        )
    }

    if (showRoomInfoDialog) {
        AlertDialog(
            onDismissRequest = { showRoomInfoDialog = false },
            containerColor = ObsidianSurface,
            title = { Text("Thông tin bàn chơi", color = BrassGold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    InfoLine("Tên phòng", snapshot.roomName)
                    InfoLine("Trạng thái", if (snapshot.isLocked) "Đã khóa (Đang chơi)" else "Đang mở")
                    InfoLine("Địa chỉ LAN", "${snapshot.hostIp}:${snapshot.hostPort}")
                    InfoLine("Chip khởi đầu", "%,d".format(snapshot.startingChips))
                    InfoLine("Mù nhỏ / Mù lớn", "${snapshot.smallBlind} / ${snapshot.bigBlind}")
                    InfoLine("Thời gian đặt cược", "${snapshot.turnTimeoutSeconds} giây / lượt")
                    InfoLine("Người chơi", "${snapshot.players.size}/${snapshot.maxPlayers}")
                }
            },
            confirmButton = {
                TextButton(onClick = { showRoomInfoDialog = false }) {
                    Text("Đóng", color = BrassGold)
                }
            }
        )
    }

    if (showLeaveDialog) {
        AlertDialog(
            onDismissRequest = { showLeaveDialog = false },
            containerColor = ObsidianSurface,
            title = {
                Text(
                    text = if (isHost) "Đóng bàn Poker?" else "Rời khỏi bàn?",
                    color = BrassGold
                )
            },
            text = {
                Text(
                    text = if (isHost) {
                        "Bạn là Server chủ phòng. Đóng bàn sẽ kết thúc ván đấu cho tất cả người chơi."
                    } else {
                        "Phòng đã khóa nên bạn không thể vào lại ván này nếu rời đi. Bạn chắc chắn muốn thoát?"
                    }
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showLeaveDialog = false
                        onLeaveOrClose()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = CrimsonBet)
                ) {
                    Text(if (isHost) "Đóng phòng" else "Rời bàn")
                }
            },
            dismissButton = {
                TextButton(onClick = { showLeaveDialog = false }) {
                    Text("Tiếp tục chơi")
                }
            }
        )
    }
}

@Composable
private fun TableTopHud(
    snapshot: TableSnapshot,
    isHost: Boolean,
    unreadChatCount: Int,
    pendingRequestCount: Int,
    onChipButtonClick: () -> Unit,
    onOpenChat: () -> Unit,
    onSendVoiceNote: (String, String, Int) -> Unit,
    onVoiceHint: (String) -> Unit,
    onRecordingStateChanged: (Boolean, Long) -> Unit,
    onOpenInfo: () -> Unit,
    onExitClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.weight(1f)
        ) {
            Surface(
                color = CrimsonContainer,
                shape = RoundedCornerShape(8.dp),
                border = BorderStroke(1.dp, CrimsonBet.copy(alpha = 0.45f))
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Filled.Lock,
                        contentDescription = null,
                        tint = CrimsonBet,
                        modifier = Modifier.size(13.dp)
                    )
                    Spacer(modifier = Modifier.width(3.dp))
                    Text(
                        text = "KHÓA",
                        style = MaterialTheme.typography.labelSmall.copy(
                            color = CrimsonBet,
                            fontWeight = FontWeight.Bold
                        )
                    )
                }
            }
            Spacer(modifier = Modifier.width(8.dp))
            Column {
                Text(
                    text = snapshot.roomName,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "SB/BB ${snapshot.smallBlind}/${snapshot.bigBlind} • ${snapshot.turnTimeoutSeconds}s",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontFamily = MonoChipFamily,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                )
            }
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(
                onClick = onChipButtonClick,
                modifier = Modifier.testTag("table_chip_request_hud_button")
            ) {
                BadgedBox(
                    badge = {
                        if (isHost && pendingRequestCount > 0) {
                            Badge(containerColor = AmberTimer) {
                                Text(pendingRequestCount.toString(), color = OnBrassGold)
                            }
                        }
                    }
                ) {
                    Icon(
                        imageVector = Icons.Filled.AddCircle,
                        contentDescription = if (isHost) "Quản lý & thêm chip" else "Yêu cầu thêm chip",
                        tint = MintTeal
                    )
                }
            }
            IconButton(
                onClick = onOpenChat,
                modifier = Modifier.testTag("table_chat_button")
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
            PushToTalkMicButton(
                onVoiceClipRecorded = { clip ->
                    onSendVoiceNote(clip.mimeType, clip.audioBase64, clip.durationMs)
                },
                onHint = onVoiceHint,
                onRecordingStateChanged = onRecordingStateChanged
            )
            IconButton(
                onClick = onOpenInfo,
                modifier = Modifier.testTag("table_info_button")
            ) {
                Icon(
                    imageVector = Icons.Filled.Info,
                    contentDescription = stringResource(R.string.cd_room_info),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            IconButton(
                onClick = onExitClick,
                modifier = Modifier.testTag("table_exit_button")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ExitToApp,
                    contentDescription = stringResource(R.string.btn_leave_room),
                    tint = CrimsonBet
                )
            }
        }
    }
}

@Composable
private fun OpponentSeatCard(
    player: PlayerView,
    isActiveTurn: Boolean,
    isWinner: Boolean,
    isSpeaking: Boolean,
    turnRemaining: Int,
    turnTotal: Int
) {
    val dimmed = player.isFolded || player.isEliminated || !player.isConnected
    val borderColor = when {
        isSpeaking -> MintTeal
        isWinner -> BrassGold
        isActiveTurn -> MintTeal
        else -> MaterialTheme.colorScheme.outline
    }
    val timerColor = when {
        turnRemaining <= 5 -> CrimsonBet
        turnRemaining <= 10 -> AmberTimer
        else -> MintTeal
    }

    Surface(
        color = ObsidianSurface,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(if (isSpeaking) 2.2.dp else if (isActiveTurn || isWinner) 1.8.dp else 1.dp, borderColor),
        modifier = Modifier
            .width(126.dp)
            .alpha(if (dimmed && !isWinner && !isSpeaking) 0.58f else 1f)
    ) {
        Column(
            modifier = Modifier.padding(8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            // Name + Active Speaker Badge / Dealer/Blind tag
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = player.name,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (isSpeaking) {
                    Spacer(modifier = Modifier.width(4.dp))
                    SpeakingSpeakerBadge(isSpeaking = true)
                } else if (!player.isConnected) {
                    Icon(
                        imageVector = Icons.Filled.WifiOff,
                        contentDescription = "Mất kết nối",
                        tint = CrimsonBet,
                        modifier = Modifier.size(13.dp)
                    )
                } else if (player.isDealer) {
                    PositionChipBadge("D", BrassGold, OnBrassGold)
                } else if (player.isSmallBlind) {
                    PositionChipBadge("SB", MintTealContainer, MintTeal)
                } else if (player.isBigBlind) {
                    PositionChipBadge("BB", BrassGoldContainer, BrassGold)
                }
            }

            // Mini cards (face-down or revealed at showdown)
            Row(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (player.hasHoleCards) {
                    if (player.visibleCards.size == 2) {
                        PlayingCardView(player.visibleCards[0], width = 34.dp, height = 46.dp, isHighlighted = isWinner)
                        PlayingCardView(player.visibleCards[1], width = 34.dp, height = 46.dp, isHighlighted = isWinner)
                    } else {
                        PlayingCardView(null, width = 34.dp, height = 46.dp)
                        PlayingCardView(null, width = 34.dp, height = 46.dp)
                    }
                } else {
                    Spacer(modifier = Modifier.height(46.dp))
                }
            }

            // Chips
            Text(
                text = "%,d".format(player.chips),
                style = MaterialTheme.typography.labelSmall.copy(
                    fontFamily = MonoChipFamily,
                    fontWeight = FontWeight.Bold,
                    color = BrassGold
                )
            )

            // Action / Winning label
            val statusLabel = when {
                isWinner && player.wonAmount > 0 -> "+${player.wonAmount} (${player.winningHandLabel})"
                player.winningHandLabel.isNotBlank() -> player.winningHandLabel
                player.lastActionLabel.isNotBlank() -> player.lastActionLabel
                player.isEliminated -> "Hết chip"
                else -> " "
            }
            Text(
                text = statusLabel,
                style = MaterialTheme.typography.labelSmall.copy(
                    color = when {
                        isWinner -> BrassGold
                        player.isFolded -> CrimsonBet
                        player.isAllIn -> AmberTimer
                        else -> MintTeal
                    }
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            // Turn countdown bar if active
            if (isActiveTurn) {
                val progress = (turnRemaining.toFloat() / turnTotal.coerceAtLeast(1)).coerceIn(0f, 1f)
                LinearProgressIndicator(
                    progress = { progress },
                    color = timerColor,
                    trackColor = ObsidianSurfaceVariant,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(RoundedCornerShape(99.dp))
                )
            }
        }
    }
}

@Composable
private fun SelfPlayerAndActionConsole(
    snapshot: TableSnapshot,
    self: PlayerView,
    selfBestHandName: String?,
    isHost: Boolean,
    hasPendingChipRequest: Boolean,
    onRequestChipsClick: () -> Unit,
    onAction: (PlayerActionType, Int?) -> Unit,
    onDealNextHand: () -> Unit,
    onResetMatch: () -> Unit
) {
    val isMyTurn = snapshot.isMyTurn
    val toCall = (snapshot.currentBet - self.currentBet).coerceAtLeast(0)
    val maxTotalBet = self.currentBet + self.chips
    val minRaiseTarget = if (snapshot.currentBet == 0) {
        snapshot.bigBlind
    } else {
        snapshot.currentBet + snapshot.minRaiseIncrement
    }.coerceAtMost(maxTotalBet)

    val canRaiseOrBet = isMyTurn && self.chips > toCall && maxTotalBet > snapshot.currentBet

    var raiseTarget by remember(snapshot.handNumber, snapshot.stage, snapshot.currentBet, isMyTurn) {
        mutableIntStateOf(minRaiseTarget)
    }

    LaunchedEffect(minRaiseTarget, maxTotalBet) {
        if (raiseTarget < minRaiseTarget || raiseTarget > maxTotalBet) {
            raiseTarget = minRaiseTarget
        }
    }

    val timerColor = when {
        snapshot.turnRemainingSeconds <= 5 -> CrimsonBet
        snapshot.turnRemainingSeconds <= 10 -> AmberTimer
        else -> MintTeal
    }

    Surface(
        color = ObsidianSurface,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        border = BorderStroke(
            width = 1.2.dp,
            color = if (isMyTurn) BrassGold.copy(alpha = 0.75f) else MaterialTheme.colorScheme.outline
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Self Identity, Hole Cards & Live Timer / Xin Chip Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    // Self 2 Hole Cards
                    Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        if (self.visibleCards.size == 2) {
                            val won = self.id in snapshot.winnerIds
                            PlayingCardView(self.visibleCards[0], width = 50.dp, height = 70.dp, isHighlighted = won)
                            PlayingCardView(self.visibleCards[1], width = 50.dp, height = 70.dp, isHighlighted = won)
                        } else if (self.hasHoleCards) {
                            PlayingCardView(null, width = 50.dp, height = 70.dp)
                            PlayingCardView(null, width = 50.dp, height = 70.dp)
                        }
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Text(
                                text = self.name,
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (self.isDealer) PositionChipBadge("D", BrassGold, OnBrassGold)
                            if (self.isSmallBlind) PositionChipBadge("SB", MintTealContainer, MintTeal)
                            if (self.isBigBlind) PositionChipBadge("BB", BrassGoldContainer, BrassGold)
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "Chip: %,d".format(self.chips),
                                style = MaterialTheme.typography.titleSmall.copy(
                                    fontFamily = MonoChipFamily,
                                    color = if (self.chips == 0) CrimsonBet else BrassGold
                                )
                            )
                            if (self.currentBet > 0) {
                                Text(
                                    text = "• Cược ${self.currentBet}",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontFamily = MonoChipFamily,
                                        color = MintTeal
                                    )
                                )
                            }
                        }

                        val handHint = self.winningHandLabel.ifBlank { selfBestHandName.orEmpty() }
                        if (handHint.isNotBlank()) {
                            Surface(
                                color = MintTealContainer,
                                shape = RoundedCornerShape(6.dp)
                            ) {
                                Text(
                                    text = handHint,
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        color = MintTeal,
                                        fontWeight = FontWeight.Bold
                                    ),
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }
                }

                Column(
                    horizontalAlignment = Alignment.End,
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    // Live Turn Countdown Pill
                    if (snapshot.activePlayerId != null) {
                        val activeIsMe = isMyTurn
                        Surface(
                            color = if (activeIsMe) timerColor.copy(alpha = 0.18f) else ObsidianSurfaceVariant,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(
                                1.dp,
                                if (activeIsMe) timerColor else MaterialTheme.colorScheme.outline
                            )
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Timer,
                                    contentDescription = null,
                                    tint = if (activeIsMe) timerColor else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(14.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = "${snapshot.turnRemainingSeconds}s",
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontFamily = MonoChipFamily,
                                        fontWeight = FontWeight.Bold,
                                        color = if (activeIsMe) timerColor else MaterialTheme.colorScheme.onSurface
                                    )
                                )
                            }
                        }
                    }

                    // Always-accessible Xin Chip / Them Chip pill (works whether chips > 0 or chips == 0)
                    Surface(
                        onClick = onRequestChipsClick,
                        color = if (hasPendingChipRequest) BrassGoldContainer else MintTealContainer,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(
                            1.dp,
                            if (hasPendingChipRequest) BrassGold else MintTeal.copy(alpha = 0.7f)
                        ),
                        modifier = Modifier.testTag("self_request_chips_button")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Filled.AddCircle,
                                contentDescription = null,
                                tint = if (hasPendingChipRequest) BrassGold else MintTeal,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = when {
                                    isHost -> "+ Chip"
                                    hasPendingChipRequest -> "Chờ duyệt"
                                    else -> "+ Xin chip"
                                },
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontWeight = FontWeight.Bold,
                                    color = if (hasPendingChipRequest) BrassGold else MintTeal
                                )
                            )
                        }
                    }
                }
            }

            // Action Controls based on Stage
            when (snapshot.gameStage) {
                GameStage.SHOWDOWN -> {
                    if (isHost) {
                        Button(
                            onClick = onDealNextHand,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = BrassGold,
                                contentColor = OnBrassGold
                            ),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(50.dp)
                                .testTag("table_deal_next_button")
                        ) {
                            Icon(Icons.Filled.PlayArrow, contentDescription = null)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.btn_deal_next),
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                            )
                        }
                    } else {
                        WaitingStatusStrip("Đang chờ chủ phòng chia ván tiếp theo...")
                    }
                }

                GameStage.MATCH_OVER -> {
                    if (isHost) {
                        if (snapshot.canDealNextAfterMatchOver) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedButton(
                                    onClick = onResetMatch,
                                    border = BorderStroke(1.dp, BrassGold),
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(50.dp)
                                        .testTag("table_reset_match_button")
                                ) {
                                    Text("Chơi lại", color = BrassGold, fontWeight = FontWeight.Bold)
                                }
                                Button(
                                    onClick = onDealNextHand,
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = BrassGold,
                                        contentColor = OnBrassGold
                                    ),
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier
                                        .weight(1.3f)
                                        .height(50.dp)
                                        .testTag("table_deal_next_button")
                                ) {
                                    Icon(Icons.Filled.PlayArrow, contentDescription = null)
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Chia ván tiếp", fontWeight = FontWeight.Bold)
                                }
                            }
                        } else {
                            Button(
                                onClick = onResetMatch,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = BrassGold,
                                    contentColor = OnBrassGold
                                ),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(50.dp)
                                    .testTag("table_reset_match_button")
                            ) {
                                Icon(Icons.Filled.Refresh, contentDescription = null)
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = stringResource(R.string.btn_new_match),
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                                )
                            }
                        }
                    } else {
                        WaitingStatusStrip(
                            if (self.chips == 0) {
                                "Bạn đã hết chip. Bấm \"+ Xin chip\" để mua thêm hoặc chờ chủ phòng bắt đầu trận mới."
                            } else {
                                "Trận đấu kết thúc. Đang chờ chủ phòng chia tiếp hoặc chơi lại..."
                            }
                        )
                    }
                }

                else -> {
                    if (isMyTurn) {
                        // Raise / Bet quick presets & slider
                        if (canRaiseOrBet) {
                            val halfPot = (snapshot.currentBet + (snapshot.pot / 2)).coerceIn(minRaiseTarget, maxTotalBet)
                            val fullPot = (snapshot.currentBet + snapshot.pot).coerceIn(minRaiseTarget, maxTotalBet)

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                QuickRaisePill("Min", raiseTarget == minRaiseTarget) {
                                    raiseTarget = minRaiseTarget
                                }
                                QuickRaisePill("1/2 Pot", raiseTarget == halfPot) {
                                    raiseTarget = halfPot
                                }
                                QuickRaisePill("Pot", raiseTarget == fullPot) {
                                    raiseTarget = fullPot
                                }
                                QuickRaisePill("All-in", raiseTarget == maxTotalBet) {
                                    raiseTarget = maxTotalBet
                                }
                                Spacer(modifier = Modifier.weight(1f))
                                Text(
                                    text = "%,d".format(raiseTarget),
                                    style = MaterialTheme.typography.titleSmall.copy(
                                        fontFamily = MonoChipFamily,
                                        color = BrassGold,
                                        fontWeight = FontWeight.Bold
                                    )
                                )
                            }

                            if (maxTotalBet > minRaiseTarget) {
                                Slider(
                                    value = raiseTarget.toFloat(),
                                    onValueChange = { value ->
                                        val step = snapshot.smallBlind.coerceAtLeast(1)
                                        val snapped = (value / step).roundToInt() * step
                                        raiseTarget = snapped.coerceIn(minRaiseTarget, maxTotalBet)
                                    },
                                    valueRange = minRaiseTarget.toFloat()..maxTotalBet.toFloat(),
                                    colors = SliderDefaults.colors(
                                        thumbColor = BrassGold,
                                        activeTrackColor = BrassGold
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(30.dp)
                                        .testTag("table_raise_slider")
                                )
                            }
                        }

                        // Primary Action Buttons
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = { onAction(PlayerActionType.FOLD, null) },
                                border = BorderStroke(1.2.dp, CrimsonBet),
                                shape = RoundedCornerShape(14.dp),
                                contentPadding = PaddingValues(horizontal = 8.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(50.dp)
                                    .testTag("action_fold_button")
                            ) {
                                Text(
                                    text = stringResource(R.string.action_fold),
                                    color = CrimsonBet,
                                    fontWeight = FontWeight.Bold
                                )
                            }

                            Button(
                                onClick = {
                                    if (toCall == 0) {
                                        onAction(PlayerActionType.CHECK, null)
                                    } else {
                                        onAction(PlayerActionType.CALL, null)
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MintTeal,
                                    contentColor = OnMintTeal
                                ),
                                shape = RoundedCornerShape(14.dp),
                                contentPadding = PaddingValues(horizontal = 8.dp),
                                modifier = Modifier
                                    .weight(1.15f)
                                    .height(50.dp)
                                    .testTag("action_check_call_button")
                            ) {
                                Text(
                                    text = if (toCall == 0) {
                                        stringResource(R.string.action_check)
                                    } else {
                                        val pay = minOf(toCall, self.chips)
                                        if (pay >= self.chips) "All-in $pay" else "Theo $pay"
                                    },
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1
                                )
                            }

                            if (canRaiseOrBet) {
                                val isAllIn = raiseTarget >= maxTotalBet
                                val actionType = when {
                                    isAllIn -> PlayerActionType.ALL_IN
                                    snapshot.currentBet == 0 -> PlayerActionType.BET
                                    else -> PlayerActionType.RAISE
                                }
                                val label = when {
                                    isAllIn -> "Tất tay"
                                    snapshot.currentBet == 0 -> "Cược $raiseTarget"
                                    else -> "Tố $raiseTarget"
                                }
                                Button(
                                    onClick = { onAction(actionType, raiseTarget) },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = BrassGold,
                                        contentColor = OnBrassGold
                                    ),
                                    shape = RoundedCornerShape(14.dp),
                                    contentPadding = PaddingValues(horizontal = 8.dp),
                                    modifier = Modifier
                                        .weight(1.25f)
                                        .height(50.dp)
                                        .testTag("action_raise_button")
                                ) {
                                    Text(
                                        text = label,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    } else {
                        val activeName = snapshot.players
                            .firstOrNull { it.id == snapshot.activePlayerId }
                            ?.name
                        val waitText = when {
                            self.isFolded -> "Bạn đã bỏ bài — đang xem diễn biến ván đấu..."
                            self.isAllIn -> "Bạn đã Tất tay — chờ kết quả lật bài..."
                            activeName != null -> "Đang chờ lượt của $activeName (${snapshot.turnRemainingSeconds}s)..."
                            else -> "Đang đồng bộ bàn chơi..."
                        }
                        WaitingStatusStrip(waitText)
                    }
                }
            }
        }
    }
}

@Composable
private fun QuickRaisePill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        color = if (selected) BrassGoldContainer else ObsidianSurfaceVariant,
        shape = RoundedCornerShape(8.dp),
        border = BorderStroke(1.dp, if (selected) BrassGold else MaterialTheme.colorScheme.outline)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(
                color = if (selected) BrassGold else MaterialTheme.colorScheme.onSurface,
                fontWeight = FontWeight.SemiBold
            ),
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp)
        )
    }
}

@Composable
private fun WaitingStatusStrip(text: String) {
    Surface(
        color = ObsidianSurfaceVariant,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 13.dp)
        )
    }
}

@Composable
private fun PositionChipBadge(
    label: String,
    bgColor: Color,
    fgColor: Color
) {
    Box(
        modifier = Modifier
            .clip(CircleShape)
            .background(bgColor)
            .padding(horizontal = 6.dp, vertical = 2.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(
                fontWeight = FontWeight.Bold,
                color = fgColor,
                fontSize = 10.sp
            )
        )
    }
}

@Composable
private fun InfoLine(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall.copy(
                fontFamily = MonoChipFamily,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )
        )
    }
}

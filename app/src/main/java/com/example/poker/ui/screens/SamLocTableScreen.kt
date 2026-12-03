package com.example.poker.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.filled.AddCircle
import androidx.compose.material.icons.filled.ChatBubble
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.Style
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Toll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import com.example.poker.engine.SamLocEvaluator
import com.example.poker.model.Card
import com.example.poker.model.ChatMessage
import com.example.poker.model.GameStage
import com.example.poker.model.PlayerActionType
import com.example.poker.model.PlayerView
import com.example.poker.model.Rank
import com.example.poker.model.TableSnapshot
import com.example.poker.ui.components.HandResultSpotlightCard
import com.example.poker.ui.components.HostChipRequestsListDialog
import com.example.poker.ui.components.HostPendingChipBanner
import com.example.poker.ui.components.PlayingCardView
import com.example.poker.ui.components.RequestChipsDialog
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

@Composable
fun SamLocTableScreen(
    snapshot: TableSnapshot,
    isHost: Boolean,
    unreadChatCount: Int,
    latestChatToast: ChatMessage?,
    onAction: (PlayerActionType, Int?, List<String>) -> Unit,
    onDealNextHand: () -> Unit,
    onResetMatch: () -> Unit,
    onRequestOrAddChips: (amount: Int, note: String) -> Unit,
    onApproveChipRequest: (requestId: String) -> Unit,
    onRejectChipRequest: (requestId: String) -> Unit,
    onOpenChat: () -> Unit,
    onLeaveOrClose: () -> Unit
) {
    var showLeaveDialog by remember { mutableStateOf(false) }
    var showRequestChipsDialog by remember { mutableStateOf(false) }
    var showHostChipQueueDialog by remember { mutableStateOf(false) }
    var dismissedResultHand by remember { mutableStateOf(-1) }
    var selectedCodes by remember { mutableStateOf<Set<String>>(emptySet()) }

    BackHandler { showLeaveDialog = true }

    val selfPlayer = snapshot.selfPlayer
    val myCards = selfPlayer?.visibleCards.orEmpty()
    val opponents = remember(snapshot.players, snapshot.selfPlayerId) {
        snapshot.players.filter { it.id != snapshot.selfPlayerId }
    }

    // Keep selection clean whenever hand changes
    LaunchedEffect(myCards, snapshot.handNumber, snapshot.stage) {
        selectedCodes = selectedCodes.filter { it in myCards }.toSet()
    }

    val isHandOver = snapshot.gameStage == GameStage.SHOWDOWN || snapshot.gameStage == GameStage.MATCH_OVER
    val showResultSpotlight = isHandOver &&
        dismissedResultHand != snapshot.handNumber &&
        (snapshot.handWinners.isNotEmpty() || snapshot.winningSummary.isNotBlank())

    // Evaluate currently selected combo in real time
    val selectedCardList = remember(selectedCodes, myCards) {
        myCards.filter { it in selectedCodes }.mapNotNull { runCatching { Card.fromWireCode(it) }.getOrNull() }
    }
    val tableCardList = remember(snapshot.communityCards) {
        snapshot.communityCards.mapNotNull { runCatching { Card.fromWireCode(it) }.getOrNull() }
    }
    val tableCombo = remember(tableCardList) {
        if (tableCardList.isEmpty()) null else SamLocEvaluator.evaluateCombo(tableCardList)
    }
    val selectedCombo = remember(selectedCardList) {
        if (selectedCardList.isEmpty()) null else SamLocEvaluator.evaluateCombo(selectedCardList)
    }
    val isEndingWithOnlyTwos = selectedCardList.isNotEmpty() &&
        selectedCardList.size == myCards.size &&
        selectedCardList.all { it.rank == Rank.TWO }

    val canPlaySelected = snapshot.isMyTurn &&
        selectedCombo != null &&
        !isEndingWithOnlyTwos &&
        (tableCombo == null || SamLocEvaluator.canBeat(selectedCombo, tableCombo))

    val selectionFeedback: Pair<String, Color> = when {
        selectedCardList.isEmpty() -> {
            if (snapshot.isMyTurn) {
                if (tableCombo == null) "Chọn bài để mở vòng mới" to MintTeal
                else "Chọn bộ lớn hơn ${tableCombo.label} hoặc Bỏ lượt" to BrassGold
            } else {
                val activeName = snapshot.players.firstOrNull { it.id == snapshot.activePlayerId }?.name
                if (activeName != null) "Đang chờ lượt của $activeName..." to MaterialTheme.colorScheme.onSurfaceVariant
                else snapshot.lastEventBanner to MaterialTheme.colorScheme.onSurfaceVariant
            }
        }
        isEndingWithOnlyTwos -> "Không được đánh lá 2 cuối cùng (Thối 2)!" to CrimsonBet
        selectedCombo == null -> "Bộ bài không hợp lệ (chọn Lẻ, Đôi, Sám, Sảnh 3+, Tứ quý)" to CrimsonBet
        tableCombo != null && !SamLocEvaluator.canBeat(selectedCombo, tableCombo) ->
            "${selectedCombo.label} chưa chặn được ${tableCombo.label}" to AmberTimer
        else -> "Sẵn sàng đánh: ${selectedCombo.label}" to MintTeal
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.radialGradient(
                    colors = listOf(EmeraldFeltLight, EmeraldFeltMid, EmeraldFeltDark, ObsidianBg),
                    radius = 1200f
                )
            )
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
        ) {
            // 1. Top Control Bar
            SamTopBar(
                snapshot = snapshot,
                isHost = isHost,
                unreadChatCount = unreadChatCount,
                pendingChipCount = snapshot.pendingChipRequests.size,
                onChipAction = {
                    if (isHost && snapshot.pendingChipRequests.isNotEmpty()) {
                        showHostChipQueueDialog = true
                    } else if (isHost) {
                        showHostChipQueueDialog = true
                    } else {
                        showRequestChipsDialog = true
                    }
                },
                onOpenChat = onOpenChat,
                onLeaveClick = { showLeaveDialog = true }
            )

            // 2. Host pending chip approval banner (mid-game instant approval)
            if (isHost && snapshot.pendingChipRequests.isNotEmpty()) {
                HostPendingChipBanner(
                    requests = snapshot.pendingChipRequests,
                    onApprove = onApproveChipRequest,
                    onReject = onRejectChipRequest,
                    onOpenAll = { showHostChipQueueDialog = true }
                )
            }

            // 3. Opponents Strip (up to 4 opponents in 5-player Sâm Lốc)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                opponents.forEach { opp ->
                    SamOpponentSeatCard(
                        player = opp,
                        isActiveTurn = snapshot.activePlayerId == opp.id && snapshot.gameStage == GameStage.SAM_PLAYING,
                        isBaoSam = snapshot.samBaoSamPlayerId == opp.id,
                        turnRemainingSec = snapshot.turnRemainingSeconds,
                        revealCards = isHandOver
                    )
                }
            }

            // 4. Center Felt Play Area (current trick + banner + showdown overlay)
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    // Event Banner Pill
                    if (snapshot.lastEventBanner.isNotBlank()) {
                        Surface(
                            color = ObsidianBg.copy(alpha = 0.72f),
                            shape = RoundedCornerShape(99.dp),
                            border = BorderStroke(1.dp, BrassGold.copy(alpha = 0.35f))
                        ) {
                            Text(
                                text = snapshot.lastEventBanner,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                textAlign = TextAlign.Center,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                            )
                        }
                    }

                    // Table Pile (Last played combo)
                    Surface(
                        color = Color.Black.copy(alpha = 0.24f),
                        shape = RoundedCornerShape(24.dp),
                        border = BorderStroke(
                            1.2.dp,
                            if (snapshot.samBaoSamPlayerId != null) AmberTimer else BrassGold.copy(alpha = 0.35f)
                        ),
                        modifier = Modifier
                            .widthIn(max = 520.dp)
                            .fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            if (snapshot.communityCards.isEmpty()) {
                                Icon(
                                    imageVector = Icons.Filled.Style,
                                    contentDescription = null,
                                    tint = BrassGold.copy(alpha = 0.55f),
                                    modifier = Modifier.size(34.dp)
                                )
                                Text(
                                    text = if (snapshot.samBaoSamPlayerId != null) {
                                        "🔥 ĐANG XIN LÀNG BÁO SÂM!"
                                    } else {
                                        "Vòng mới • Đánh tự do"
                                    },
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                    color = BrassGold
                                )
                            } else {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    if (snapshot.samLastPlayPlayerName.isNotBlank()) {
                                        Text(
                                            text = snapshot.samLastPlayPlayerName,
                                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                            color = MintTeal
                                        )
                                        Text("•", color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    Text(
                                        text = snapshot.samLastPlayLabel.ifBlank { "Bài trên bàn" },
                                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                        color = BrassGold
                                    )
                                }

                                Row(
                                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy((-14).dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    snapshot.communityCards.forEach { code ->
                                        PlayingCardView(
                                            cardCode = code,
                                            width = 52.dp,
                                            height = 74.dp,
                                            isHighlighted = true
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Live Chat Toast overlay
                if (latestChatToast != null) {
                    Surface(
                        color = ObsidianBg.copy(alpha = 0.92f),
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, MintTeal.copy(alpha = 0.6f)),
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(top = 4.dp)
                    ) {
                        Text(
                            text = "${latestChatToast.senderName}: ${latestChatToast.text}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }
                }

                // Universal Showdown / Match Over Spotlight
                androidx.compose.animation.AnimatedVisibility(
                    visible = showResultSpotlight,
                    enter = fadeIn(),
                    exit = fadeOut()
                ) {
                    HandResultSpotlightCard(
                        snapshot = snapshot,
                        onDismiss = { dismissedResultHand = snapshot.handNumber }
                    )
                }
            }

            // 5. Self Info + Interactive 10-card Hand + Action Dock
            Surface(
                color = ObsidianSurface.copy(alpha = 0.96f),
                shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
                border = BorderStroke(
                    width = 1.2.dp,
                    color = if (snapshot.isMyTurn) BrassGold else MaterialTheme.colorScheme.outline
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    // Self status header row
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = selfPlayer?.name ?: "Bạn",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Surface(
                                color = BrassGoldContainer,
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Text(
                                    text = "%,d chip".format(selfPlayer?.chips ?: 0),
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontFamily = MonoChipFamily,
                                        color = BrassGold,
                                        fontWeight = FontWeight.Bold
                                    ),
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                )
                            }
                            if (myCards.size == 1 && snapshot.gameStage == GameStage.SAM_PLAYING) {
                                Surface(
                                    color = CrimsonContainer,
                                    shape = RoundedCornerShape(6.dp)
                                ) {
                                    Text(
                                        text = "CÒN 1 LÁ!",
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            color = CrimsonBet,
                                            fontWeight = FontWeight.Bold
                                        ),
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                            }
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            if (selectedCodes.isNotEmpty()) {
                                TextButton(
                                    onClick = { selectedCodes = emptySet() },
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                    modifier = Modifier.testTag("sam_clear_selection_button")
                                ) {
                                    Icon(
                                        Icons.Filled.Close,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Spacer(modifier = Modifier.width(3.dp))
                                    Text("Bỏ chọn", style = MaterialTheme.typography.labelSmall)
                                }
                            }
                            if (snapshot.isMyTurn) {
                                val urgent = snapshot.turnRemainingSeconds <= 7
                                Surface(
                                    color = if (urgent) CrimsonContainer else MintTealContainer,
                                    shape = RoundedCornerShape(99.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.Timer,
                                            contentDescription = null,
                                            tint = if (urgent) CrimsonBet else MintTeal,
                                            modifier = Modifier.size(14.dp)
                                        )
                                        Spacer(modifier = Modifier.width(3.dp))
                                        Text(
                                            text = "${snapshot.turnRemainingSeconds}s",
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontFamily = MonoChipFamily,
                                                fontWeight = FontWeight.Bold,
                                                color = if (urgent) CrimsonBet else MintTeal
                                            )
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Live combo validation hint
                    Text(
                        text = selectionFeedback.first,
                        style = MaterialTheme.typography.labelMedium,
                        color = selectionFeedback.second,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )

                    // Interactive 10-card hand fan
                    if (myCards.isNotEmpty()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(106.dp),
                            contentAlignment = Alignment.BottomCenter
                        ) {
                            Row(
                                modifier = Modifier
                                    .horizontalScroll(rememberScrollState())
                                    .padding(horizontal = 6.dp, vertical = 4.dp),
                                horizontalArrangement = Arrangement.spacedBy((-14).dp),
                                verticalAlignment = Alignment.Bottom
                            ) {
                                myCards.forEach { code ->
                                    val isSelected = code in selectedCodes
                                    val liftOffset by animateDpAsState(
                                        targetValue = if (isSelected) (-18).dp else 0.dp,
                                        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                                        label = "sam_card_lift_$code"
                                    )
                                    Box(
                                        modifier = Modifier
                                            .offset(y = liftOffset)
                                            .clickable(enabled = snapshot.gameStage == GameStage.SAM_PLAYING) {
                                                selectedCodes = if (isSelected) {
                                                    selectedCodes - code
                                                } else {
                                                    selectedCodes + code
                                                }
                                            }
                                            .testTag("sam_card_$code")
                                    ) {
                                        PlayingCardView(
                                            cardCode = code,
                                            width = 56.dp,
                                            height = 80.dp,
                                            isHighlighted = isSelected
                                        )
                                    }
                                }
                            }
                        }
                    } else if (snapshot.gameStage == GameStage.SAM_PLAYING) {
                        Text(
                            text = if (selfPlayer?.isEliminated == true) {
                                "Bạn đang hết chip — bấm \"+ Xin chip\" ở góc trên để mua thêm chip!"
                            } else {
                                "Đang chia bài..."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = AmberTimer,
                            modifier = Modifier.padding(vertical = 8.dp)
                        )
                    }

                    // Action Buttons Row
                    if (isHandOver) {
                        if (isHost) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                if (snapshot.canDealNextAfterMatchOver) {
                                    Button(
                                        onClick = onDealNextHand,
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = BrassGold,
                                            contentColor = OnBrassGold
                                        ),
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(48.dp)
                                            .testTag("sam_deal_next_button")
                                    ) {
                                        Icon(Icons.Filled.PlayArrow, contentDescription = null)
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Chia ván Sâm tiếp", fontWeight = FontWeight.Bold)
                                    }
                                }
                                if (snapshot.gameStage == GameStage.MATCH_OVER) {
                                    OutlinedButton(
                                        onClick = onResetMatch,
                                        border = BorderStroke(1.2.dp, MintTeal),
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(48.dp)
                                            .testTag("sam_reset_match_button")
                                    ) {
                                        Icon(Icons.Filled.Refresh, contentDescription = null, tint = MintTeal)
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Chơi lại từ đầu", color = MintTeal, fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        } else {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Đang chờ chủ phòng chia ván Sâm mới...",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MintTeal,
                                    modifier = Modifier.weight(1f)
                                )
                                if ((selfPlayer?.chips ?: 0) <= snapshot.samBetPerCard * 5) {
                                    Button(
                                        onClick = { showRequestChipsDialog = true },
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = BrassGold,
                                            contentColor = OnBrassGold
                                        ),
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier.height(44.dp)
                                    ) {
                                        Text("+ Xin chip", fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (snapshot.samCanBaoSam && myCards.size == 10 && selfPlayer?.isEliminated != true) {
                                OutlinedButton(
                                    onClick = {
                                        selectedCodes = emptySet()
                                        onAction(PlayerActionType.SAM_BAO_SAM, null, emptyList())
                                    },
                                    border = BorderStroke(1.3.dp, AmberTimer),
                                    shape = RoundedCornerShape(14.dp),
                                    contentPadding = PaddingValues(horizontal = 10.dp),
                                    modifier = Modifier
                                        .height(48.dp)
                                        .testTag("sam_bao_sam_button")
                                ) {
                                    Icon(
                                        Icons.Filled.LocalFireDepartment,
                                        contentDescription = null,
                                        tint = AmberTimer,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(
                                        text = "Báo Sâm",
                                        color = AmberTimer,
                                        fontWeight = FontWeight.Bold,
                                        style = MaterialTheme.typography.labelLarge
                                    )
                                }
                            }

                            OutlinedButton(
                                onClick = {
                                    selectedCodes = emptySet()
                                    onAction(PlayerActionType.SAM_PASS, null, emptyList())
                                },
                                enabled = snapshot.isMyTurn && tableCombo != null,
                                border = BorderStroke(
                                    1.2.dp,
                                    if (snapshot.isMyTurn && tableCombo != null) CrimsonBet else MaterialTheme.colorScheme.outline
                                ),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("sam_pass_button")
                            ) {
                                Icon(
                                    Icons.Filled.SkipNext,
                                    contentDescription = null,
                                    tint = if (snapshot.isMyTurn && tableCombo != null) CrimsonBet else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = "Bỏ lượt",
                                    color = if (snapshot.isMyTurn && tableCombo != null) CrimsonBet else MaterialTheme.colorScheme.onSurfaceVariant,
                                    fontWeight = FontWeight.Bold
                                )
                            }

                            Button(
                                onClick = {
                                    val ordered = myCards.filter { it in selectedCodes }
                                    selectedCodes = emptySet()
                                    onAction(PlayerActionType.SAM_PLAY, null, ordered)
                                },
                                enabled = canPlaySelected,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = BrassGold,
                                    contentColor = OnBrassGold
                                ),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .weight(1.35f)
                                    .height(48.dp)
                                    .testTag("sam_play_cards_button")
                            ) {
                                Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(20.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = if (selectedCombo != null) "Đánh (${selectedCombo.cards.size})" else "Đánh bài",
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    // Dialogs
    if (showRequestChipsDialog) {
        val existingPending = snapshot.pendingChipRequests
            .firstOrNull { it.playerId == snapshot.selfPlayerId }?.amount
        RequestChipsDialog(
            isHost = isHost,
            currentChips = selfPlayer?.chips ?: 0,
            startingChips = snapshot.startingChips,
            existingPendingAmount = existingPending,
            onDismiss = { showRequestChipsDialog = false },
            onConfirm = onRequestOrAddChips
        )
    }

    if (showHostChipQueueDialog && isHost) {
        HostChipRequestsListDialog(
            requests = snapshot.pendingChipRequests,
            onApprove = onApproveChipRequest,
            onReject = onRejectChipRequest,
            onHostSelfTopUpClick = { showRequestChipsDialog = true },
            onDismiss = { showHostChipQueueDialog = false }
        )
    }

    if (showLeaveDialog) {
        AlertDialog(
            onDismissRequest = { showLeaveDialog = false },
            containerColor = ObsidianSurface,
            title = {
                Text(
                    text = if (isHost) "Đóng bàn Sâm Lốc?" else "Rời bàn Sâm Lốc?",
                    color = BrassGold
                )
            },
            text = {
                Text(
                    if (isHost) {
                        "Bạn là chủ phòng. Đóng phòng sẽ kết thúc bàn chơi của tất cả người chơi."
                    } else {
                        "Bạn có chắc muốn rời khỏi bàn Sâm Lốc này?"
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
                    Text(if (isHost) stringResource(R.string.btn_close_room) else stringResource(R.string.btn_leave_room))
                }
            },
            dismissButton = {
                TextButton(onClick = { showLeaveDialog = false }) {
                    Text("Ở lại")
                }
            }
        )
    }
}

@Composable
private fun SamTopBar(
    snapshot: TableSnapshot,
    isHost: Boolean,
    unreadChatCount: Int,
    pendingChipCount: Int,
    onChipAction: () -> Unit,
    onOpenChat: () -> Unit,
    onLeaveClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Surface(
                    color = BrassGoldContainer,
                    shape = RoundedCornerShape(6.dp)
                ) {
                    Text(
                        text = "SÂM LỐC",
                        style = MaterialTheme.typography.labelSmall.copy(
                            color = BrassGold,
                            fontWeight = FontWeight.Bold
                        ),
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
                Text(
                    text = snapshot.roomName,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                text = "Ván #${snapshot.handNumber} • Cược %,d/lá".format(snapshot.samBetPerCard),
                style = MaterialTheme.typography.labelSmall.copy(
                    fontFamily = MonoChipFamily,
                    color = MintTeal
                )
            )
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            // Chip Top-up / Host Approval Button
            Surface(
                onClick = onChipAction,
                color = if (pendingChipCount > 0 && isHost) AmberTimer.copy(alpha = 0.22f) else ObsidianSurface.copy(alpha = 0.85f),
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, if (pendingChipCount > 0 && isHost) AmberTimer else BrassGold.copy(alpha = 0.55f)),
                modifier = Modifier.testTag("sam_chip_action_button")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = if (isHost) Icons.Filled.Toll else Icons.Filled.AddCircle,
                        contentDescription = null,
                        tint = if (pendingChipCount > 0 && isHost) AmberTimer else BrassGold,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = if (isHost) {
                            if (pendingChipCount > 0) "Duyệt ($pendingChipCount)" else "+ Chip"
                        } else "+ Xin chip",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = FontWeight.Bold,
                            color = if (pendingChipCount > 0 && isHost) AmberTimer else BrassGold
                        )
                    )
                }
            }

            IconButton(
                onClick = onOpenChat,
                modifier = Modifier.testTag("sam_chat_button")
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
                onClick = onLeaveClick,
                modifier = Modifier.testTag("sam_leave_button")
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
private fun SamOpponentSeatCard(
    player: PlayerView,
    isActiveTurn: Boolean,
    isBaoSam: Boolean,
    turnRemainingSec: Int,
    revealCards: Boolean
) {
    val oneCardWarning = player.cardCount == 1 && !revealCards && !player.isEliminated
    val borderColor = when {
        isBaoSam -> AmberTimer
        oneCardWarning -> CrimsonBet
        isActiveTurn -> BrassGold
        else -> MaterialTheme.colorScheme.outline.copy(alpha = 0.7f)
    }

    Surface(
        color = ObsidianSurface.copy(alpha = if (player.hasPassed) 0.65f else 0.92f),
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(if (isActiveTurn || oneCardWarning || isBaoSam) 1.6.dp else 1.dp, borderColor),
        modifier = Modifier
            .widthIn(min = 122.dp, max = 165.dp)
            .alpha(if (player.isConnected) 1f else 0.55f)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = player.name,
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (isActiveTurn) {
                    Text(
                        text = "${turnRemainingSec}s",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontFamily = MonoChipFamily,
                            fontWeight = FontWeight.Bold,
                            color = if (turnRemainingSec <= 7) CrimsonBet else BrassGold
                        )
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "%,d".format(player.chips),
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontFamily = MonoChipFamily,
                        color = BrassGold
                    )
                )
                Surface(
                    color = when {
                        oneCardWarning -> CrimsonContainer
                        isBaoSam -> BrassGoldContainer
                        else -> ObsidianSurfaceVariant
                    },
                    shape = RoundedCornerShape(6.dp)
                ) {
                    Text(
                        text = when {
                            isBaoSam -> "BÁO SÂM"
                            oneCardWarning -> "1 LÁ!"
                            else -> "${player.cardCount} lá"
                        },
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontFamily = MonoChipFamily,
                            fontWeight = FontWeight.Bold,
                            color = when {
                                oneCardWarning -> CrimsonBet
                                isBaoSam -> AmberTimer
                                else -> MintTeal
                            },
                            fontSize = 10.sp
                        ),
                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                    )
                }
            }

            if (player.lastActionLabel.isNotBlank()) {
                Text(
                    text = player.lastActionLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (player.hasPassed) CrimsonBet else MintTeal,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (revealCards && player.visibleCards.isNotEmpty()) {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy((-8).dp)
                ) {
                    player.visibleCards.forEach { code ->
                        PlayingCardView(
                            cardCode = code,
                            width = 30.dp,
                            height = 42.dp
                        )
                    }
                }
            }
        }
    }
}

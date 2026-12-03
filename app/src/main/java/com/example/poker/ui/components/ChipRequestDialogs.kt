package com.example.poker.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddCircle
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.Toll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.poker.model.ChipRequest
import com.example.poker.model.GameStage
import com.example.poker.model.TableSnapshot
import com.example.ui.theme.AmberTimer
import com.example.ui.theme.BrassGold
import com.example.ui.theme.BrassGoldContainer
import com.example.ui.theme.CrimsonBet
import com.example.ui.theme.CrimsonContainer
import com.example.ui.theme.MintTeal
import com.example.ui.theme.MintTealContainer
import com.example.ui.theme.MonoChipFamily
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.ObsidianSurfaceVariant
import com.example.ui.theme.OnBrassGold
import com.example.ui.theme.OnMintTeal

@Composable
fun HandResultSpotlightCard(
    snapshot: TableSnapshot,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val selfId = snapshot.selfPlayerId
    val winners = snapshot.handWinners
    val selfWon = selfId in snapshot.winnerIds
    val primaryWinner = winners.firstOrNull()

    val headerTitle = when {
        selfWon && winners.size == 1 -> "BẠN ĐÃ THẮNG VÁN #${snapshot.handNumber}!"
        selfWon && winners.size > 1 -> "BẠN CHIA POT VÁN #${snapshot.handNumber}!"
        primaryWinner != null && winners.size == 1 -> "${primaryWinner.playerName} THẮNG VÁN #${snapshot.handNumber}"
        winners.size > 1 -> "CHIA POT VÁN #${snapshot.handNumber}"
        else -> "KẾT QUẢ VÁN #${snapshot.handNumber}"
    }

    val accentColor = if (selfWon) BrassGold else MintTeal

    Surface(
        color = ObsidianBg.copy(alpha = 0.94f),
        shape = RoundedCornerShape(22.dp),
        border = BorderStroke(1.8.dp, accentColor),
        shadowElevation = 12.dp,
        modifier = modifier
            .widthIn(max = 360.dp)
            .fillMaxWidth()
            .testTag("hand_result_spotlight")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                Icon(
                    imageVector = Icons.Filled.EmojiEvents,
                    contentDescription = null,
                    tint = BrassGold,
                    modifier = Modifier.size(24.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = headerTitle,
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontWeight = FontWeight.Bold,
                        color = accentColor
                    ),
                    textAlign = TextAlign.Center
                )
            }

            if (winners.isNotEmpty()) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    winners.forEach { winner ->
                        val isMe = winner.playerId == selfId
                        Surface(
                            color = if (isMe) BrassGoldContainer.copy(alpha = 0.7f) else ObsidianSurfaceVariant,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(
                                1.dp,
                                if (isMe) BrassGold.copy(alpha = 0.65f) else MaterialTheme.colorScheme.outline
                            )
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = if (isMe) "${winner.playerName} (Bạn)" else winner.playerName,
                                        style = MaterialTheme.typography.titleSmall.copy(
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                    )
                                    if (winner.handLabel.isNotBlank()) {
                                        Text(
                                            text = winner.handLabel,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MintTeal
                                        )
                                    }
                                }
                                Text(
                                    text = "+%,d".format(winner.amountWon),
                                    style = MaterialTheme.typography.titleMedium.copy(
                                        fontFamily = MonoChipFamily,
                                        fontWeight = FontWeight.Bold,
                                        color = BrassGold
                                    )
                                )
                            }
                        }
                    }
                }
            } else if (snapshot.winningSummary.isNotBlank()) {
                Text(
                    text = snapshot.winningSummary,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center
                )
            }

            if (snapshot.gameStage == GameStage.MATCH_OVER) {
                Text(
                    text = "Một số người chơi đã hết chip. Bạn có thể bấm \"+ Xin chip\" để mua thêm và chơi tiếp!",
                    style = MaterialTheme.typography.bodySmall,
                    color = AmberTimer,
                    textAlign = TextAlign.Center
                )
            }

            TextButton(
                onClick = onDismiss,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                modifier = Modifier.testTag("dismiss_hand_result_button")
            ) {
                Text(
                    text = "Ẩn để xem bài trên bàn",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
fun HostPendingChipBanner(
    requests: List<ChipRequest>,
    onApprove: (String) -> Unit,
    onReject: (String) -> Unit,
    onOpenAll: () -> Unit,
    modifier: Modifier = Modifier
) {
    val first = requests.firstOrNull() ?: return
    Surface(
        color = ObsidianSurface,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.4.dp, AmberTimer.copy(alpha = 0.85f)),
        shadowElevation = 6.dp,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp)
            .testTag("host_chip_request_banner")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Toll,
                        contentDescription = null,
                        tint = AmberTimer,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Column {
                        Text(
                            text = "${first.playerName} xin thêm +%,d chip".format(first.amount),
                            style = MaterialTheme.typography.titleSmall.copy(
                                fontWeight = FontWeight.Bold,
                                color = BrassGold
                            )
                        )
                        val notePart = if (first.note.isNotBlank()) " • \"${first.note}\"" else ""
                        Text(
                            text = "Hiện có: %,d chip$notePart".format(first.currentChips),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                if (requests.size > 1) {
                    TextButton(onClick = onOpenAll) {
                        Text("+${requests.size - 1} khác", color = AmberTimer)
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = { onReject(first.id) },
                    border = BorderStroke(1.dp, CrimsonBet),
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(vertical = 6.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(40.dp)
                        .testTag("reject_chip_request_button")
                ) {
                    Icon(Icons.Filled.Close, contentDescription = null, tint = CrimsonBet, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Không đồng ý", color = CrimsonBet, style = MaterialTheme.typography.labelMedium)
                }
                Button(
                    onClick = { onApprove(first.id) },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MintTeal,
                        contentColor = OnMintTeal
                    ),
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(vertical = 6.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(40.dp)
                        .testTag("approve_chip_request_button")
                ) {
                    Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Đồng ý", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RequestChipsDialog(
    isHost: Boolean,
    currentChips: Int,
    startingChips: Int,
    existingPendingAmount: Int?,
    onDismiss: () -> Unit,
    onConfirm: (amount: Int, note: String) -> Unit
) {
    val presets = listOf(500, 1000, 2000, 5000, startingChips)
        .filter { it >= 100 }
        .distinct()
        .sorted()

    var amountText by rememberSaveable { mutableStateOf(startingChips.toString()) }
    var note by rememberSaveable { mutableStateOf("") }
    val parsedAmount = amountText.toIntOrNull() ?: 0
    val isValid = parsedAmount in 10..1_000_000

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ObsidianSurface,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Filled.AddCircle,
                    contentDescription = null,
                    tint = BrassGold,
                    modifier = Modifier.size(22.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = if (isHost) "Thêm chip cho bản thân" else "Yêu cầu thêm chip",
                    style = MaterialTheme.typography.titleLarge,
                    color = BrassGold
                )
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Surface(
                    color = ObsidianSurfaceVariant,
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Số chip hiện tại", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(
                            text = "%,d chip".format(currentChips),
                            style = MaterialTheme.typography.titleSmall.copy(
                                fontFamily = MonoChipFamily,
                                color = if (currentChips == 0) CrimsonBet else BrassGold
                            )
                        )
                    }
                }

                if (existingPendingAmount != null && !isHost) {
                    Surface(
                        color = BrassGoldContainer,
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text(
                            text = "Bạn đang có yêu cầu +%,d chip chờ chủ phòng duyệt. Gửi lại sẽ cập nhật yêu cầu mới.".format(existingPendingAmount),
                            style = MaterialTheme.typography.bodySmall,
                            color = BrassGold,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    presets.forEach { preset ->
                        FilterChip(
                            selected = parsedAmount == preset,
                            onClick = { amountText = preset.toString() },
                            label = { Text("+%,d".format(preset), fontFamily = MonoChipFamily) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = BrassGold.copy(alpha = 0.22f),
                                selectedLabelColor = BrassGold
                            )
                        )
                    }
                }

                OutlinedTextField(
                    value = amountText,
                    onValueChange = { input -> amountText = input.filter { it.isDigit() }.take(7) },
                    label = { Text("Số chip muốn thêm") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("chip_request_amount_input")
                )

                if (!isHost) {
                    OutlinedTextField(
                        value = note,
                        onValueChange = { if (it.length <= 80) note = it },
                        label = { Text("Lời nhắn cho chủ phòng (tùy chọn)") },
                        placeholder = { Text("VD: Cho mình mua thêm chip nhé") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("chip_request_note_input")
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (isValid) {
                        onConfirm(parsedAmount, note)
                        onDismiss()
                    }
                },
                enabled = isValid,
                colors = ButtonDefaults.buttonColors(
                    containerColor = BrassGold,
                    contentColor = OnBrassGold
                ),
                modifier = Modifier.testTag("confirm_chip_request_button")
            ) {
                Text(
                    text = if (isHost) "Cộng chip" else "Gửi yêu cầu",
                    fontWeight = FontWeight.Bold
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Hủy")
            }
        }
    )
}

@Composable
fun HostChipRequestsListDialog(
    requests: List<ChipRequest>,
    onApprove: (String) -> Unit,
    onReject: (String) -> Unit,
    onHostSelfTopUpClick: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ObsidianSurface,
        title = {
            Text(
                text = "Yêu cầu thêm chip (${requests.size})",
                style = MaterialTheme.typography.titleLarge,
                color = BrassGold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (requests.isEmpty()) {
                    Text(
                        text = "Hiện không có yêu cầu thêm chip nào từ người chơi.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    requests.forEach { req ->
                        Surface(
                            color = ObsidianSurfaceVariant,
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = req.playerName,
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                                    )
                                    Text(
                                        text = "+%,d chip".format(req.amount),
                                        style = MaterialTheme.typography.titleSmall.copy(
                                            fontFamily = MonoChipFamily,
                                            color = BrassGold,
                                            fontWeight = FontWeight.Bold
                                        )
                                    )
                                }
                                Text(
                                    text = "Đang có: %,d chip".format(req.currentChips) +
                                        if (req.note.isNotBlank()) " • \"${req.note}\"" else "",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    OutlinedButton(
                                        onClick = { onReject(req.id) },
                                        border = BorderStroke(1.dp, CrimsonBet),
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Text("Từ chối", color = CrimsonBet)
                                    }
                                    Button(
                                        onClick = { onApprove(req.id) },
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = MintTeal,
                                            contentColor = OnMintTeal
                                        ),
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Text("Đồng ý", fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                OutlinedButton(
                    onClick = {
                        onDismiss()
                        onHostSelfTopUpClick()
                    },
                    border = BorderStroke(1.dp, BrassGold),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Filled.AddCircle, contentDescription = null, tint = BrassGold, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Thêm chip cho bản thân (Chủ phòng)", color = BrassGold)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Đóng", color = BrassGold)
            }
        }
    )
}

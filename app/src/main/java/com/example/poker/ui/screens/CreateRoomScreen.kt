package com.example.poker.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.MeetingRoom
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Router
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Toll
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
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
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.ui.theme.BrassGold
import com.example.ui.theme.MintTeal
import com.example.ui.theme.MonoChipFamily
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.OnBrassGold
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun CreateRoomScreen(
    initialPlayerName: String,
    localIp: String,
    isBusy: Boolean,
    errorMessage: String?,
    onBack: () -> Unit,
    onCreateRoom: (
        playerName: String,
        roomName: String,
        password: String,
        startingChips: Int,
        turnTimeoutSeconds: Int,
        gameType: com.example.poker.model.GameType,
        samBetPerCard: Int
    ) -> Unit,
    isOnlineMode: Boolean = false,
    initialGameType: com.example.poker.model.GameType = com.example.poker.model.GameType.POKER
) {
    BackHandler(onBack = onBack)

    var selectedGameType by rememberSaveable { mutableStateOf(initialGameType) }
    var playerName by rememberSaveable(initialPlayerName) {
        mutableStateOf(initialPlayerName.ifBlank { "Chủ Bàn" })
    }
    var roomName by rememberSaveable {
        mutableStateOf(
            if (initialGameType == com.example.poker.model.GameType.SAM_LOC) "Sâm Lốc #1" else "Cafe Poker #1"
        )
    }
    var password by rememberSaveable { mutableStateOf("") }
    var showPassword by rememberSaveable { mutableStateOf(false) }
    var chipsText by rememberSaveable { mutableStateOf("2000") }
    var samBetText by rememberSaveable { mutableStateOf("50") }
    var turnTimerSec by rememberSaveable { mutableIntStateOf(30) }

    val isSam = selectedGameType == com.example.poker.model.GameType.SAM_LOC
    val parsedChips = chipsText.toIntOrNull()?.coerceIn(100, 1_000_000) ?: 2000
    val parsedSamBet = samBetText.toIntOrNull()?.coerceIn(1, 100_000) ?: 50
    val sb = (parsedChips / 100).coerceAtLeast(5)
    val bb = sb * 2

    val chipPresets = listOf(1000, 2000, 5000, 10000, 50000)
    val samBetPresets = listOf(10, 20, 50, 100, 200, 500)
    val timerPresets = listOf(15, 20, 30, 45, 60)

    Scaffold(
        containerColor = ObsidianBg,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = if (isOnlineMode) {
                            if (isSam) "Tạo phòng Sâm Lốc Online" else "Tạo phòng Poker Online"
                        } else {
                            if (isSam) "Tạo phòng Sâm Lốc LAN" else stringResource(R.string.title_create_room)
                        },
                        style = MaterialTheme.typography.titleLarge
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("create_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.cd_back)
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = ObsidianBg,
                    titleContentColor = BrassGold
                )
            )
        },
        bottomBar = {
            Surface(
                color = ObsidianSurface,
                tonalElevation = 4.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .imePadding()
                        .padding(horizontal = 20.dp, vertical = 14.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Button(
                        onClick = {
                            onCreateRoom(
                                playerName,
                                roomName,
                                password,
                                parsedChips,
                                turnTimerSec,
                                selectedGameType,
                                parsedSamBet
                            )
                        },
                        enabled = !isBusy && playerName.isNotBlank() && roomName.isNotBlank(),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = BrassGold,
                            contentColor = OnBrassGold
                        ),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .widthIn(max = 560.dp)
                            .fillMaxWidth()
                            .height(54.dp)
                            .testTag("confirm_create_room_button")
                    ) {
                        if (isBusy) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(22.dp),
                                color = OnBrassGold,
                                strokeWidth = 2.5.dp
                            )
                        } else {
                            Icon(
                                imageVector = if (isOnlineMode) Icons.Filled.Public else Icons.Filled.Router,
                                contentDescription = null,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = if (isOnlineMode) {
                                    if (isSam) "Mở phòng Sâm Lốc Online" else "Mở phòng Poker Online"
                                } else {
                                    if (isSam) "Mở bàn Sâm Lốc LAN" else "Mở phòng làm Server"
                                },
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                            )
                        }
                    }
                }
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 560.dp)
                    .fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                if (errorMessage != null) {
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Text(
                            text = errorMessage,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(14.dp)
                        )
                    }
                }

                // Server Info Banner
                Surface(
                    color = ObsidianSurface,
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = if (isOnlineMode) Icons.Filled.Public else Icons.Filled.Router,
                            contentDescription = null,
                            tint = MintTeal
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column {
                            Text(
                                text = if (isOnlineMode) "Chế độ Online (Internet / 4G)" else "Địa chỉ máy chủ LAN của bạn",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = if (isOnlineMode) "Tự động tạo mã phòng 6 ký tự" else localIp,
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontFamily = MonoChipFamily,
                                    color = MintTeal
                                )
                            )
                        }
                    }
                }

                // Game Type Selector (Poker vs Sâm Lốc)
                Surface(
                    color = ObsidianSurface,
                    shape = RoundedCornerShape(18.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "Chọn trò chơi",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            FilterChip(
                                selected = !isSam,
                                onClick = {
                                    selectedGameType = com.example.poker.model.GameType.POKER
                                    if (roomName.isBlank() || roomName == "Sâm Lốc #1") {
                                        roomName = "Cafe Poker #1"
                                    }
                                },
                                label = {
                                    Text(
                                        text = "♠ Poker (2–8 người)",
                                        fontWeight = if (!isSam) FontWeight.Bold else FontWeight.Medium
                                    )
                                },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = BrassGold.copy(alpha = 0.22f),
                                    selectedLabelColor = BrassGold
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("create_game_type_poker")
                            )
                            FilterChip(
                                selected = isSam,
                                onClick = {
                                    selectedGameType = com.example.poker.model.GameType.SAM_LOC
                                    if (roomName.isBlank() || roomName == "Cafe Poker #1") {
                                        roomName = "Sâm Lốc #1"
                                    }
                                },
                                label = {
                                    Text(
                                        text = "♦ Sâm Lốc (2–5 người)",
                                        fontWeight = if (isSam) FontWeight.Bold else FontWeight.Medium
                                    )
                                },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = MintTeal.copy(alpha = 0.22f),
                                    selectedLabelColor = MintTeal
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("create_game_type_sam")
                            )
                        }
                    }
                }

                // Identity & Room details
                OutlinedTextField(
                    value = playerName,
                    onValueChange = { if (it.length <= 20) playerName = it },
                    label = { Text(stringResource(R.string.label_player_name)) },
                    placeholder = { Text(stringResource(R.string.hint_player_name)) },
                    leadingIcon = { Icon(Icons.Filled.Person, contentDescription = null) },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("create_player_name_input")
                )

                OutlinedTextField(
                    value = roomName,
                    onValueChange = { if (it.length <= 28) roomName = it },
                    label = { Text(stringResource(R.string.label_room_name)) },
                    placeholder = { Text(stringResource(R.string.hint_room_name)) },
                    leadingIcon = { Icon(Icons.Filled.MeetingRoom, contentDescription = null) },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("create_room_name_input")
                )

                OutlinedTextField(
                    value = password,
                    onValueChange = { if (it.length <= 24) password = it },
                    label = { Text(stringResource(R.string.label_room_password)) },
                    placeholder = { Text(stringResource(R.string.hint_room_password)) },
                    leadingIcon = {
                        Icon(
                            imageVector = if (password.isNotBlank()) Icons.Filled.Lock else Icons.Filled.LockOpen,
                            contentDescription = null,
                            tint = if (password.isNotBlank()) BrassGold else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    },
                    trailingIcon = {
                        IconButton(onClick = { showPassword = !showPassword }) {
                            Icon(
                                imageVector = if (showPassword) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                contentDescription = stringResource(R.string.cd_toggle_password)
                            )
                        }
                    },
                    visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    supportingText = {
                        Text(
                            text = if (password.isNotBlank()) {
                                "Người chơi cần nhập đúng mật khẩu mới vào được bàn."
                            } else if (isOnlineMode) {
                                "Không đặt mật khẩu — ai có mã phòng hoặc thấy trong danh sách đều có thể vào trước khi bắt đầu."
                            } else {
                                "Không đặt mật khẩu — mọi máy trong cùng mạng LAN đều có thể vào trước khi bắt đầu."
                            }
                        )
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("create_room_password_input")
                )

                // Starting Chips Section
                Surface(
                    color = ObsidianSurface,
                    shape = RoundedCornerShape(18.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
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
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Filled.Toll,
                                    contentDescription = null,
                                    tint = BrassGold,
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = stringResource(R.string.label_starting_chips),
                                    style = MaterialTheme.typography.titleMedium
                                )
                            }
                            Text(
                                text = if (isSam) "Duyệt nạp chip bất cứ lúc nào" else "SB $sb / BB $bb",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontFamily = MonoChipFamily,
                                    color = MintTeal
                                )
                            )
                        }

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            chipPresets.forEach { preset ->
                                val selected = parsedChips == preset
                                FilterChip(
                                    selected = selected,
                                    onClick = { chipsText = preset.toString() },
                                    label = {
                                        Text(
                                            text = "%,d".format(preset),
                                            fontFamily = MonoChipFamily
                                        )
                                    },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = BrassGold.copy(alpha = 0.22f),
                                        selectedLabelColor = BrassGold
                                    )
                                )
                            }
                        }

                        OutlinedTextField(
                            value = chipsText,
                            onValueChange = { input ->
                                val digits = input.filter { it.isDigit() }.take(7)
                                chipsText = digits
                            },
                            label = { Text("Hoặc nhập số chip tùy chỉnh") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("create_starting_chips_input")
                        )
                    }
                }

                // Sâm Lốc Bet Per Card Section (only shown for Sâm Lốc)
                if (isSam) {
                    Surface(
                        color = ObsidianSurface,
                        shape = RoundedCornerShape(18.dp),
                        border = BorderStroke(1.dp, MintTeal.copy(alpha = 0.55f))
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
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        imageVector = Icons.Filled.Toll,
                                        contentDescription = null,
                                        tint = MintTeal,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = "Mức cược mỗi lá (Sâm Lốc)",
                                        style = MaterialTheme.typography.titleMedium
                                    )
                                }
                                Text(
                                    text = "%,d / lá".format(parsedSamBet),
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontFamily = MonoChipFamily,
                                        fontWeight = FontWeight.Bold,
                                        color = MintTeal
                                    )
                                )
                            }

                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                samBetPresets.forEach { preset ->
                                    FilterChip(
                                        selected = parsedSamBet == preset,
                                        onClick = { samBetText = preset.toString() },
                                        label = {
                                            Text(
                                                text = "%,d".format(preset),
                                                fontFamily = MonoChipFamily
                                            )
                                        },
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = MintTeal.copy(alpha = 0.22f),
                                            selectedLabelColor = MintTeal
                                        )
                                    )
                                }
                            }

                            OutlinedTextField(
                                value = samBetText,
                                onValueChange = { input ->
                                    samBetText = input.filter { it.isDigit() }.take(6)
                                },
                                label = { Text("Hoặc nhập mức cược mỗi lá tùy chỉnh") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("create_sam_bet_input")
                            )

                            Text(
                                text = "Thối 2/Tứ quý: +%,d • Chặt 2: %,d (x10) • Cóng: %,d (x15) • Báo Sâm: %,d (x20)".format(
                                    parsedSamBet * 10,
                                    parsedSamBet * 10,
                                    parsedSamBet * 15,
                                    parsedSamBet * 20
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                // Betting Turn Timer Section
                Surface(
                    color = ObsidianSurface,
                    shape = RoundedCornerShape(18.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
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
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Filled.Timer,
                                    contentDescription = null,
                                    tint = BrassGold,
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = stringResource(R.string.label_bet_timer),
                                    style = MaterialTheme.typography.titleMedium
                                )
                            }
                            Text(
                                text = "${turnTimerSec} giây / lượt",
                                style = MaterialTheme.typography.titleSmall.copy(
                                    fontFamily = MonoChipFamily,
                                    color = BrassGold
                                )
                            )
                        }

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            timerPresets.forEach { sec ->
                                FilterChip(
                                    selected = turnTimerSec == sec,
                                    onClick = { turnTimerSec = sec },
                                    label = { Text("${sec}s", fontFamily = MonoChipFamily) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = BrassGold.copy(alpha = 0.22f),
                                        selectedLabelColor = BrassGold
                                    )
                                )
                            }
                        }

                        Slider(
                            value = turnTimerSec.toFloat(),
                            onValueChange = { turnTimerSec = (it / 5f).roundToInt() * 5 },
                            valueRange = 10f..90f,
                            steps = 15,
                            colors = SliderDefaults.colors(
                                thumbColor = BrassGold,
                                activeTrackColor = BrassGold
                            ),
                            modifier = Modifier.testTag("create_turn_timer_slider")
                        )

                        Text(
                            text = if (isSam) {
                                "Nếu người chơi hết thời gian suy nghĩ, hệ thống sẽ tự động Bỏ lượt hoặc đánh lá nhỏ nhất khi mở vòng mới."
                            } else {
                                "Nếu người chơi hết thời gian suy nghĩ, hệ thống sẽ tự động Xem bài hoặc Bỏ bài."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }
}

package com.example.poker.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.ChatBubble
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material.icons.filled.Router
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.ui.theme.BrassGold
import com.example.ui.theme.EmeraldFeltMid
import com.example.ui.theme.MintTeal
import com.example.ui.theme.MonoChipFamily
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.ObsidianSurfaceVariant

@Composable
fun HomeScreen(
    localIp: String,
    selectedGameType: com.example.poker.model.GameType,
    onSelectGameType: (com.example.poker.model.GameType) -> Unit,
    onOnlineModeClick: () -> Unit,
    onCreateRoomClick: () -> Unit,
    onJoinRoomClick: () -> Unit
) {
    Scaffold(
        containerColor = ObsidianBg,
        contentWindowInsets = WindowInsets(0, 0, 0, 0)
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Hero Banner with vignette fade into ObsidianBg
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(250.dp)
            ) {
                Image(
                    painter = painterResource(id = R.drawable.img_poker_hero_banner_1796233151415),
                    contentDescription = stringResource(R.string.cd_hero_banner),
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    ObsidianBg.copy(alpha = 0.55f),
                                    Color.Transparent,
                                    ObsidianBg.copy(alpha = 0.85f),
                                    ObsidianBg
                                )
                            )
                        )
                )

                // Top status pill showing LAN IP
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(horizontal = 20.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        color = ObsidianBg.copy(alpha = 0.72f),
                        shape = RoundedCornerShape(99.dp),
                        border = BorderStroke(1.dp, BrassGold.copy(alpha = 0.35f))
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Wifi,
                                contentDescription = null,
                                tint = MintTeal,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "LAN • $localIp",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontFamily = MonoChipFamily,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            )
                        }
                    }
                }

                // Bottom hero brand title
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(horizontal = 24.dp, vertical = 14.dp)
                ) {
                    Text(
                        text = stringResource(R.string.app_name),
                        style = MaterialTheme.typography.displaySmall,
                        color = BrassGold
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Poker Texas Hold'em & Sâm Lốc • Wi-Fi LAN & Online",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.88f)
                    )
                }
            }

            // Constrained action area for phones and tablets
            Column(
                modifier = Modifier
                    .widthIn(max = 560.dp)
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // Game Mode Picker: Poker vs Sâm Lốc
                Text(
                    text = "CHỌN TRÒ CHƠI",
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    GameChoiceCard(
                        symbol = "♠",
                        title = "Poker",
                        subtitle = "Texas Hold'em\n2–8 người",
                        selected = selectedGameType == com.example.poker.model.GameType.POKER,
                        accentColor = BrassGold,
                        testTag = "home_select_poker_card",
                        onClick = { onSelectGameType(com.example.poker.model.GameType.POKER) },
                        modifier = Modifier.weight(1f)
                    )
                    GameChoiceCard(
                        symbol = "♦",
                        title = "Sâm Lốc",
                        subtitle = "10 lá • Chặt 2\n2–5 người",
                        selected = selectedGameType == com.example.poker.model.GameType.SAM_LOC,
                        accentColor = MintTeal,
                        testTag = "home_select_sam_card",
                        onClick = { onSelectGameType(com.example.poker.model.GameType.SAM_LOC) },
                        modifier = Modifier.weight(1f)
                    )
                }

                val isSam = selectedGameType == com.example.poker.model.GameType.SAM_LOC
                ActionRoleCard(
                    title = if (isSam) "Chơi Sâm Lốc Online" else stringResource(R.string.btn_online_mode),
                    subtitle = if (isSam) {
                        "Chơi Sâm Lốc từ xa qua Internet / 4G • Tạo phòng có mật khẩu, chọn mức cược/lá & duyệt chip"
                    } else {
                        "Chơi từ xa qua Internet / 4G / khác Wi-Fi • Tạo mã phòng 6 ký tự hoặc vào bàn Online"
                    },
                    badgeText = if (isSam) "SÂM ONLINE" else "ONLINE",
                    accentColor = BrassGold,
                    containerBrush = Brush.linearGradient(
                        listOf(Color(0xFF2B220B), EmeraldFeltMid.copy(alpha = 0.55f), ObsidianSurface)
                    ),
                    icon = Icons.Filled.Public,
                    testTag = "home_online_mode_button",
                    onClick = onOnlineModeClick
                )

                ActionRoleCard(
                    title = if (isSam) "Tạo phòng Sâm LAN" else stringResource(R.string.btn_create_room),
                    subtitle = if (isSam) {
                        "Làm chủ bàn Sâm Lốc Wi-Fi • Cài mật khẩu, mức cược/lá, chip khởi đầu & duyệt thêm chip"
                    } else {
                        "Làm máy chủ Wi-Fi nội bộ • Cài tên phòng, mật khẩu, chip khởi đầu & thời gian cược"
                    },
                    badgeText = "LAN HOST",
                    accentColor = MintTeal,
                    containerBrush = Brush.linearGradient(
                        listOf(EmeraldFeltMid.copy(alpha = 0.65f), ObsidianSurface)
                    ),
                    icon = Icons.Filled.Router,
                    testTag = "home_create_room_button",
                    onClick = onCreateRoomClick
                )

                ActionRoleCard(
                    title = stringResource(R.string.btn_join_room),
                    subtitle = "Quét tự động bàn Poker & Sâm Lốc trên mạng LAN hoặc nhập địa chỉ IP máy chủ",
                    badgeText = "LAN CLIENT",
                    accentColor = Color(0xFF7FD1B9),
                    containerBrush = Brush.linearGradient(
                        listOf(Color(0xFF132622), ObsidianSurface)
                    ),
                    icon = Icons.Filled.Radar,
                    testTag = "home_join_room_button",
                    onClick = onJoinRoomClick
                )

                Spacer(modifier = Modifier.height(4.dp))

                // Highlights strip
                Surface(
                    color = ObsidianSurfaceVariant.copy(alpha = 0.7f),
                    shape = RoundedCornerShape(18.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f))
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 16.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly
                    ) {
                        FeatureHighlightItem(
                            icon = Icons.Filled.Lock,
                            label = "Khóa phòng\nkhi chơi"
                        )
                        FeatureHighlightItem(
                            icon = Icons.Filled.Timer,
                            label = "Đếm ngược\nđặt cược"
                        )
                        FeatureHighlightItem(
                            icon = Icons.Filled.ChatBubble,
                            label = "Trò chuyện\ntrong bàn"
                        )
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }
}

@Composable
private fun ActionRoleCard(
    title: String,
    subtitle: String,
    badgeText: String,
    accentColor: Color,
    containerBrush: Brush,
    icon: ImageVector,
    testTag: String,
    onClick: () -> Unit
) {
    Card(
        onClick = onClick,
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = Color.Transparent),
        border = BorderStroke(1.2.dp, accentColor.copy(alpha = 0.45f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag(testTag)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(containerBrush)
                .padding(20.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(54.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(accentColor.copy(alpha = 0.16f))
                    .border(1.dp, accentColor.copy(alpha = 0.4f), RoundedCornerShape(16.dp)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = accentColor,
                    modifier = Modifier.size(28.dp)
                )
            }

            Spacer(modifier = Modifier.width(16.dp))

            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Surface(
                        color = accentColor.copy(alpha = 0.18f),
                        shape = RoundedCornerShape(6.dp)
                    ) {
                        Text(
                            text = badgeText,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = FontWeight.Bold,
                                color = accentColor
                            ),
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Spacer(modifier = Modifier.width(8.dp))

            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(accentColor.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                    contentDescription = null,
                    tint = accentColor,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

@Composable
private fun FeatureHighlightItem(
    icon: ImageVector,
    label: String
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = BrassGold,
            modifier = Modifier.size(22.dp)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center
        )
    }
}

@Composable
private fun GameChoiceCard(
    symbol: String,
    title: String,
    subtitle: String,
    selected: Boolean,
    accentColor: Color,
    testTag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val borderColor = if (selected) accentColor else MaterialTheme.colorScheme.outline.copy(alpha = 0.65f)
    val bgBrush = if (selected) {
        Brush.verticalGradient(
            listOf(accentColor.copy(alpha = 0.22f), ObsidianSurface)
        )
    } else {
        Brush.verticalGradient(listOf(ObsidianSurface, ObsidianSurface))
    }

    Card(
        onClick = onClick,
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = Color.Transparent),
        border = BorderStroke(if (selected) 2.dp else 1.dp, borderColor),
        modifier = modifier.testTag(testTag)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(bgBrush)
                .padding(horizontal = 14.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(accentColor.copy(alpha = if (selected) 0.26f else 0.12f))
                        .border(1.dp, accentColor.copy(alpha = 0.45f), RoundedCornerShape(12.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = symbol,
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontWeight = FontWeight.Black,
                            color = accentColor
                        )
                    )
                }
                if (selected) {
                    Surface(
                        color = accentColor,
                        shape = RoundedCornerShape(99.dp)
                    ) {
                        Text(
                            text = "ĐANG CHỌN",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = FontWeight.ExtraBold,
                                color = ObsidianBg
                            ),
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                }
            }
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium.copy(
                    fontWeight = FontWeight.Bold,
                    color = if (selected) accentColor else MaterialTheme.colorScheme.onSurface
                )
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}


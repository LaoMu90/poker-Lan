package com.example

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.poker.ui.AppScreen
import com.example.poker.ui.PokerViewModel
import com.example.poker.ui.components.TableChatSheet
import com.example.poker.ui.screens.CreateRoomScreen
import com.example.poker.ui.screens.HomeScreen
import com.example.poker.ui.screens.JoinRoomScreen
import com.example.poker.ui.screens.LobbyScreen
import com.example.poker.ui.screens.PokerTableScreen
import com.example.ui.theme.LanPokerTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )
        setContent {
            LanPokerTheme {
                LanPokerApp()
            }
        }
    }
}

@Composable
fun LanPokerApp(
    viewModel: PokerViewModel = viewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(uiState.infoMessage) {
        val msg = uiState.infoMessage
        if (msg != null) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearInfo()
        }
    }

    // Show disconnect / table error toast
    LaunchedEffect(uiState.screen, uiState.errorMessage) {
        if ((uiState.screen == AppScreen.HOME || uiState.screen == AppScreen.TABLE) && uiState.errorMessage != null) {
            snackbarHostState.showSnackbar(uiState.errorMessage!!)
            viewModel.clearError()
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        when (uiState.screen) {
            AppScreen.HOME -> {
                HomeScreen(
                    localIp = uiState.localIp,
                    onCreateRoomClick = viewModel::openCreateRoom,
                    onJoinRoomClick = viewModel::openJoinBrowser
                )
            }

            AppScreen.CREATE_ROOM -> {
                CreateRoomScreen(
                    initialPlayerName = uiState.savedPlayerName,
                    localIp = uiState.localIp,
                    isBusy = uiState.isBusy,
                    errorMessage = uiState.errorMessage,
                    onBack = viewModel::navigateHome,
                    onCreateRoom = { playerName, roomName, password, chips, timer ->
                        viewModel.createAndHostRoom(
                            playerName = playerName,
                            roomName = roomName,
                            password = password,
                            startingChips = chips,
                            turnTimeoutSeconds = timer
                        )
                    }
                )
            }

            AppScreen.JOIN_BROWSER -> {
                JoinRoomScreen(
                    initialPlayerName = uiState.savedPlayerName,
                    rooms = uiState.discoveredRooms,
                    isScanning = uiState.isScanningRooms,
                    isBusy = uiState.isBusy,
                    errorMessage = uiState.errorMessage,
                    onBack = viewModel::navigateHome,
                    onRefresh = viewModel::refreshLanScan,
                    onClearError = viewModel::clearError,
                    onLockedRoomTap = {
                        viewModel.showInfo("Phòng này đã khóa vì ván đấu đang diễn ra.")
                    },
                    onJoinRoom = { ip, port, name, password ->
                        viewModel.joinRoom(ip, port, name, password)
                    }
                )
            }

            AppScreen.LOBBY -> {
                val snap = uiState.snapshot
                if (snap != null) {
                    LobbyScreen(
                        snapshot = snap,
                        isHost = uiState.isHost,
                        unreadChatCount = uiState.unreadChatCount,
                        errorMessage = uiState.errorMessage,
                        onStartGame = viewModel::startGame,
                        onOpenChat = { viewModel.setChatOpen(true) },
                        onLeaveOrClose = viewModel::leaveOrCloseRoom,
                        onCopiedIp = { viewModel.showInfo("Đã sao chép địa chỉ phòng LAN!") }
                    )
                }
            }

            AppScreen.TABLE -> {
                val snap = uiState.snapshot
                if (snap != null) {
                    PokerTableScreen(
                        snapshot = snap,
                        isHost = uiState.isHost,
                        unreadChatCount = uiState.unreadChatCount,
                        latestChatToast = uiState.latestChatToast,
                        onAction = viewModel::sendAction,
                        onDealNextHand = viewModel::dealNextHand,
                        onResetMatch = viewModel::resetMatch,
                        onRequestOrAddChips = viewModel::requestOrAddChips,
                        onApproveChipRequest = { id -> viewModel.resolveChipRequest(id, approved = true) },
                        onRejectChipRequest = { id -> viewModel.resolveChipRequest(id, approved = false) },
                        onOpenChat = { viewModel.setChatOpen(true) },
                        onLeaveOrClose = viewModel::leaveOrCloseRoom
                    )
                }
            }
        }

        // In-Table & In-Lobby Chat Sheet
        val currentSnap = uiState.snapshot
        if (uiState.isChatOpen && currentSnap != null) {
            TableChatSheet(
                messages = uiState.chatMessages,
                selfPlayerId = currentSnap.selfPlayerId,
                onSend = viewModel::sendChat,
                onDismiss = { viewModel.setChatOpen(false) }
            )
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 12.dp)
        )
    }
}

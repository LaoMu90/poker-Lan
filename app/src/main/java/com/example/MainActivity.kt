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
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.poker.data.PlayerPrefsStore
import com.example.poker.model.GameType
import com.example.poker.online.OnlinePokerRepository
import com.example.poker.online.OnlinePokerViewModel
import com.example.poker.online.OnlineScreen
import com.example.poker.online.authStateFlow
import com.example.poker.online.signOutGoogle
import com.example.poker.ui.AppScreen
import com.example.poker.ui.PokerViewModel
import com.example.poker.ui.components.TableChatSheet
import com.example.poker.ui.screens.CreateRoomScreen
import com.example.poker.ui.screens.HomeScreen
import com.example.poker.ui.screens.JoinRoomScreen
import com.example.poker.ui.screens.LobbyScreen
import com.example.poker.ui.screens.OnlineAuthScreen
import com.example.poker.ui.screens.OnlineLobbyHubScreen
import com.example.poker.ui.screens.PokerTableScreen
import com.example.poker.ui.screens.SamLocTableScreen
import com.example.ui.theme.LanPokerTheme
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )
        setContent {
            LanPokerTheme {
                CafePokerRoot()
            }
        }
    }
}

@Composable
fun CafePokerRoot() {
    var isOnlineMode by rememberSaveable { mutableStateOf(false) }
    var selectedGameType by rememberSaveable { mutableStateOf(GameType.POKER) }

    if (isOnlineMode) {
        OnlinePokerRoot(
            initialGameType = selectedGameType,
            onExitOnlineMode = { isOnlineMode = false }
        )
    } else {
        LanPokerApp(
            selectedGameType = selectedGameType,
            onSelectGameType = { selectedGameType = it },
            onOpenOnlineMode = { isOnlineMode = true }
        )
    }
}

@Composable
fun OnlinePokerRoot(
    initialGameType: GameType,
    onExitOnlineMode: () -> Unit
) {
    val auth = remember { Firebase.auth }
    val currentUser by auth.authStateFlow()
        .collectAsStateWithLifecycle(initialValue = auth.currentUser)

    if (currentUser == null) {
        OnlineAuthScreen(onBack = onExitOnlineMode)
    } else {
        val user = currentUser!!
        key(user.uid) {
            OnlineAuthenticatedFlow(
                userId = user.uid,
                userDisplayName = user.displayName ?: "Người chơi",
                userEmail = user.email,
                initialGameType = initialGameType,
                onExitOnlineMode = onExitOnlineMode
            )
        }
    }
}

@Composable
private fun OnlineAuthenticatedFlow(
    userId: String,
    userDisplayName: String,
    userEmail: String?,
    initialGameType: GameType,
    onExitOnlineMode: () -> Unit
) {
    val context = LocalContext.current
    val appContext = context.applicationContext
    val scope = rememberCoroutineScope()

    val onlineViewModel: OnlinePokerViewModel = viewModel(
        key = "online_$userId",
        factory = viewModelFactory {
            initializer {
                val databaseId = appContext.getString(R.string.firestore_database_id)
                val db = FirebaseFirestore.getInstance(databaseId)
                val repo = OnlinePokerRepository(db = db, auth = Firebase.auth)
                val prefs = PlayerPrefsStore(appContext)
                OnlinePokerViewModel(
                    appContext = appContext,
                    repository = repo,
                    prefsStore = prefs,
                    currentUserId = userId,
                    currentUserDisplayName = userDisplayName,
                    initialGameType = initialGameType
                )
            }
        }
    )

    LaunchedEffect(initialGameType) {
        onlineViewModel.selectGameType(initialGameType)
    }

    val uiState by onlineViewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(uiState.infoMessage) {
        val msg = uiState.infoMessage
        if (msg != null) {
            snackbarHostState.showSnackbar(msg)
            onlineViewModel.clearInfo()
        }
    }

    LaunchedEffect(uiState.screen, uiState.errorMessage) {
        if ((uiState.screen == OnlineScreen.TABLE) && uiState.errorMessage != null) {
            snackbarHostState.showSnackbar(uiState.errorMessage!!)
            onlineViewModel.clearError()
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        when (uiState.screen) {
            OnlineScreen.HUB -> {
                OnlineLobbyHubScreen(
                    currentUserId = userId,
                    userDisplayName = userDisplayName,
                    userEmail = userEmail,
                    initialPlayerName = uiState.savedPlayerName,
                    openRooms = uiState.openRooms,
                    onlineUsersCount = uiState.onlineUsersCount,
                    lobbyChatMessages = uiState.lobbyChatMessages,
                    unreadLobbyChatCount = uiState.unreadLobbyChatCount,
                    isLobbyChatOpen = uiState.isLobbyChatOpen,
                    isLobbyAdmin = uiState.isLobbyAdmin,
                    isLoadingRooms = uiState.isLoadingRooms,
                    isBusy = uiState.isBusy,
                    errorMessage = uiState.errorMessage,
                    onBack = onExitOnlineMode,
                    onSignOut = {
                        scope.launch {
                            onlineViewModel.cleanupBeforeSignOut()
                            signOutGoogle(context)
                        }
                    },
                    onCreateRoomClick = onlineViewModel::openCreateRoom,
                    onClearError = onlineViewModel::clearError,
                    onJoinRoom = onlineViewModel::joinOnlineRoom,
                    onOpenLobbyChat = { onlineViewModel.setLobbyChatOpen(true) },
                    onCloseLobbyChat = { onlineViewModel.setLobbyChatOpen(false) },
                    onSendLobbyChat = onlineViewModel::sendLobbyChat,
                    onClearAllLobbyChat = onlineViewModel::clearAllLobbyChat
                )
            }

            OnlineScreen.CREATE_ROOM -> {
                CreateRoomScreen(
                    initialPlayerName = uiState.savedPlayerName,
                    localIp = "ONLINE",
                    isBusy = uiState.isBusy,
                    errorMessage = uiState.errorMessage,
                    onBack = onlineViewModel::navigateToHub,
                    onCreateRoom = { playerName, roomName, password, chips, timer, gameType, samBetPerCard ->
                        onlineViewModel.createOnlineRoom(
                            playerName = playerName,
                            roomName = roomName,
                            password = password,
                            startingChips = chips,
                            turnTimeoutSeconds = timer,
                            gameType = gameType,
                            samBetPerCard = samBetPerCard
                        )
                    },
                    isOnlineMode = true,
                    initialGameType = uiState.selectedGameType
                )
            }

            OnlineScreen.LOBBY -> {
                val snap = uiState.snapshot
                if (snap != null) {
                    LobbyScreen(
                        snapshot = snap,
                        isHost = uiState.isHost,
                        unreadChatCount = uiState.unreadChatCount,
                        errorMessage = uiState.errorMessage,
                        onStartGame = onlineViewModel::startGame,
                        onOpenChat = { onlineViewModel.setChatOpen(true) },
                        onLeaveOrClose = onlineViewModel::leaveOrCloseRoom,
                        onCopiedIp = { onlineViewModel.showInfo("Đã sao chép mã phòng Online: ${snap.roomId}") }
                    )
                }
            }

            OnlineScreen.TABLE -> {
                val snap = uiState.snapshot
                if (snap != null) {
                    if (snap.isSamLoc) {
                        SamLocTableScreen(
                            snapshot = snap,
                            isHost = uiState.isHost,
                            unreadChatCount = uiState.unreadChatCount,
                            latestChatToast = uiState.latestChatToast,
                            speakingPlayerId = uiState.speakingPlayerId,
                            onAction = { action, amount, cards ->
                                onlineViewModel.sendAction(action, amount, cards)
                            },
                            onDealNextHand = onlineViewModel::dealNextHand,
                            onResetMatch = onlineViewModel::resetMatch,
                            onRequestOrAddChips = onlineViewModel::requestOrAddChips,
                            onApproveChipRequest = { id -> onlineViewModel.resolveChipRequest(id, approved = true) },
                            onRejectChipRequest = { id -> onlineViewModel.resolveChipRequest(id, approved = false) },
                            onOpenChat = { onlineViewModel.setChatOpen(true) },
                            onSendVoiceNote = onlineViewModel::sendVoiceNote,
                            onVoiceHint = onlineViewModel::showInfo,
                            onLeaveOrClose = onlineViewModel::leaveOrCloseRoom
                        )
                    } else {
                        PokerTableScreen(
                            snapshot = snap,
                            isHost = uiState.isHost,
                            unreadChatCount = uiState.unreadChatCount,
                            latestChatToast = uiState.latestChatToast,
                            speakingPlayerId = uiState.speakingPlayerId,
                            onAction = { action, amount ->
                                onlineViewModel.sendAction(action, amount)
                            },
                            onDealNextHand = onlineViewModel::dealNextHand,
                            onResetMatch = onlineViewModel::resetMatch,
                            onRequestOrAddChips = onlineViewModel::requestOrAddChips,
                            onApproveChipRequest = { id -> onlineViewModel.resolveChipRequest(id, approved = true) },
                            onRejectChipRequest = { id -> onlineViewModel.resolveChipRequest(id, approved = false) },
                            onOpenChat = { onlineViewModel.setChatOpen(true) },
                            onSendVoiceNote = onlineViewModel::sendVoiceNote,
                            onVoiceHint = onlineViewModel::showInfo,
                            onLeaveOrClose = onlineViewModel::leaveOrCloseRoom
                        )
                    }
                }
            }
        }

        val currentSnap = uiState.snapshot
        if (uiState.isChatOpen && currentSnap != null) {
            TableChatSheet(
                messages = uiState.chatMessages,
                selfPlayerId = currentSnap.selfPlayerId,
                onSend = onlineViewModel::sendChat,
                onDismiss = { onlineViewModel.setChatOpen(false) }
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

@Composable
fun LanPokerApp(
    selectedGameType: GameType,
    onSelectGameType: (GameType) -> Unit,
    onOpenOnlineMode: () -> Unit,
    viewModel: PokerViewModel = viewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(selectedGameType) {
        viewModel.selectGameType(selectedGameType)
    }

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
                    selectedGameType = selectedGameType,
                    onSelectGameType = { type ->
                        onSelectGameType(type)
                        viewModel.selectGameType(type)
                    },
                    onOnlineModeClick = onOpenOnlineMode,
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
                    onCreateRoom = { playerName, roomName, password, chips, timer, gameType, samBetPerCard ->
                        onSelectGameType(gameType)
                        viewModel.createAndHostRoom(
                            playerName = playerName,
                            roomName = roomName,
                            password = password,
                            startingChips = chips,
                            turnTimeoutSeconds = timer,
                            gameType = gameType,
                            samBetPerCard = samBetPerCard
                        )
                    },
                    initialGameType = selectedGameType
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
                    if (snap.isSamLoc) {
                        SamLocTableScreen(
                            snapshot = snap,
                            isHost = uiState.isHost,
                            unreadChatCount = uiState.unreadChatCount,
                            latestChatToast = uiState.latestChatToast,
                            speakingPlayerId = uiState.speakingPlayerId,
                            onAction = { action, amount, cards ->
                                viewModel.sendAction(action, amount, cards)
                            },
                            onDealNextHand = viewModel::dealNextHand,
                            onResetMatch = viewModel::resetMatch,
                            onRequestOrAddChips = viewModel::requestOrAddChips,
                            onApproveChipRequest = { id -> viewModel.resolveChipRequest(id, approved = true) },
                            onRejectChipRequest = { id -> viewModel.resolveChipRequest(id, approved = false) },
                            onOpenChat = { viewModel.setChatOpen(true) },
                            onSendVoiceNote = viewModel::sendVoiceNote,
                            onVoiceHint = viewModel::showInfo,
                            onLeaveOrClose = viewModel::leaveOrCloseRoom
                        )
                    } else {
                        PokerTableScreen(
                            snapshot = snap,
                            isHost = uiState.isHost,
                            unreadChatCount = uiState.unreadChatCount,
                            latestChatToast = uiState.latestChatToast,
                            speakingPlayerId = uiState.speakingPlayerId,
                            onAction = { action, amount ->
                                viewModel.sendAction(action, amount)
                            },
                            onDealNextHand = viewModel::dealNextHand,
                            onResetMatch = viewModel::resetMatch,
                            onRequestOrAddChips = viewModel::requestOrAddChips,
                            onApproveChipRequest = { id -> viewModel.resolveChipRequest(id, approved = true) },
                            onRejectChipRequest = { id -> viewModel.resolveChipRequest(id, approved = false) },
                            onOpenChat = { viewModel.setChatOpen(true) },
                            onSendVoiceNote = viewModel::sendVoiceNote,
                            onVoiceHint = viewModel::showInfo,
                            onLeaveOrClose = viewModel::leaveOrCloseRoom
                        )
                    }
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

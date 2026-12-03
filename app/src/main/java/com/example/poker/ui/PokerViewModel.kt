package com.example.poker.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.poker.data.PlayerPrefsStore
import com.example.poker.model.ChatMessage
import com.example.poker.model.DiscoveredRoom
import com.example.poker.model.GameStage
import com.example.poker.model.GameType
import com.example.poker.model.PlayerActionType
import com.example.poker.model.RoomConfig
import com.example.poker.model.TableSnapshot
import com.example.poker.network.JoinRoomResult
import com.example.poker.network.LanRoomDiscovery
import com.example.poker.network.NetworkUtils
import com.example.poker.network.PokerLanClient
import com.example.poker.network.PokerLanServer
import com.example.poker.ui.util.VoiceNoteAudioManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class AppScreen {
    HOME,
    CREATE_ROOM,
    JOIN_BROWSER,
    LOBBY,
    TABLE
}

data class PokerUiState(
    val screen: AppScreen = AppScreen.HOME,
    val selectedGameType: GameType = GameType.POKER,
    val isHost: Boolean = false,
    val savedPlayerName: String = "",
    val localIp: String = "127.0.0.1",
    val discoveredRooms: List<DiscoveredRoom> = emptyList(),
    val isScanningRooms: Boolean = false,
    val isBusy: Boolean = false,
    val snapshot: TableSnapshot? = null,
    val chatMessages: List<ChatMessage> = emptyList(),
    val unreadChatCount: Int = 0,
    val isChatOpen: Boolean = false,
    val latestChatToast: ChatMessage? = null,
    val speakingPlayerId: String? = null,
    val errorMessage: String? = null,
    val infoMessage: String? = null
)

class PokerViewModel(application: Application) : AndroidViewModel(application) {

    private val prefsStore = PlayerPrefsStore(application.applicationContext)
    private val roomDiscovery = LanRoomDiscovery(application.applicationContext)
    private val voiceAudioManager = VoiceNoteAudioManager(application.applicationContext)

    private var lanServer: PokerLanServer? = null
    private var lanClient: PokerLanClient? = null
    private var sessionCollectorJob: Job? = null
    private var toastClearJob: Job? = null

    private val _uiState = MutableStateFlow(
        PokerUiState(localIp = NetworkUtils.getLocalLanIpAddress())
    )
    val uiState: StateFlow<PokerUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            prefsStore.playerNameFlow.collect { saved ->
                _uiState.update { it.copy(savedPlayerName = saved) }
            }
        }
        viewModelScope.launch {
            roomDiscovery.rooms.collect { rooms ->
                _uiState.update { it.copy(discoveredRooms = rooms) }
            }
        }
        viewModelScope.launch {
            roomDiscovery.isScanning.collect { scanning ->
                _uiState.update { it.copy(isScanningRooms = scanning) }
            }
        }
        viewModelScope.launch {
            voiceAudioManager.speakingPlayerId.collect { speakerId ->
                _uiState.update { it.copy(speakingPlayerId = speakerId) }
            }
        }
    }

    fun refreshLocalIp() {
        viewModelScope.launch(Dispatchers.IO) {
            val ip = NetworkUtils.getLocalLanIpAddress()
            _uiState.update { it.copy(localIp = ip) }
        }
    }

    fun selectGameType(gameType: GameType) {
        _uiState.update { it.copy(selectedGameType = gameType) }
    }

    fun openCreateRoom() {
        roomDiscovery.stopScanning()
        refreshLocalIp()
        _uiState.update { it.copy(screen = AppScreen.CREATE_ROOM, errorMessage = null) }
    }

    fun openJoinBrowser() {
        refreshLocalIp()
        roomDiscovery.startScanning()
        _uiState.update { it.copy(screen = AppScreen.JOIN_BROWSER, errorMessage = null) }
    }

    fun refreshLanScan() {
        refreshLocalIp()
        if (_uiState.value.isScanningRooms) {
            roomDiscovery.triggerImmediateProbe()
        } else {
            roomDiscovery.startScanning()
        }
    }

    fun navigateHome() {
        roomDiscovery.stopScanning()
        _uiState.update { it.copy(screen = AppScreen.HOME, errorMessage = null) }
    }

    fun createAndHostRoom(
        playerName: String,
        roomName: String,
        password: String,
        startingChips: Int,
        turnTimeoutSeconds: Int,
        gameType: GameType = _uiState.value.selectedGameType,
        samBetPerCard: Int = 50
    ) {
        val cleanName = playerName.trim()
        val cleanRoom = roomName.trim()
        if (cleanName.isEmpty()) {
            _uiState.update { it.copy(errorMessage = "Vui lòng nhập tên hiển thị của bạn.") }
            return
        }
        if (cleanRoom.isEmpty()) {
            _uiState.update { it.copy(errorMessage = "Vui lòng nhập tên phòng.") }
            return
        }
        if (startingChips < 100) {
            _uiState.update { it.copy(errorMessage = "Số chip bắt đầu tối thiểu là 100.") }
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, errorMessage = null, selectedGameType = gameType) }
            prefsStore.savePlayerName(cleanName)
            tearDownSessionInternal()
            roomDiscovery.stopScanning()

            val config = RoomConfig(
                roomName = cleanRoom,
                password = password.trim(),
                startingChips = startingChips,
                turnTimeoutSeconds = turnTimeoutSeconds.coerceIn(10, 90),
                maxPlayers = gameType.maxPlayersDefault,
                gameType = gameType,
                samBetPerCard = samBetPerCard.coerceIn(1, 100_000)
            )
            val server = PokerLanServer(config = config, hostDisplayName = cleanName)
            val startResult = server.start()
            if (startResult.isFailure) {
                server.stop()
                _uiState.update {
                    it.copy(
                        isBusy = false,
                        errorMessage = "Không thể khởi tạo máy chủ LAN: ${startResult.exceptionOrNull()?.message ?: "lỗi cổng"}"
                    )
                }
                return@launch
            }

            lanServer = server
            attachHostFlows(server)
            _uiState.update {
                it.copy(
                    isBusy = false,
                    isHost = true,
                    screen = AppScreen.LOBBY,
                    unreadChatCount = 0,
                    isChatOpen = false,
                    localIp = server.hostIp
                )
            }
        }
    }

    fun joinRoom(
        hostIp: String,
        port: Int,
        playerName: String,
        password: String
    ) {
        val cleanName = playerName.trim()
        val cleanIp = hostIp.trim()
        if (cleanName.isEmpty()) {
            _uiState.update { it.copy(errorMessage = "Vui lòng nhập tên hiển thị của bạn.") }
            return
        }
        if (cleanIp.isEmpty()) {
            _uiState.update { it.copy(errorMessage = "Vui lòng nhập địa chỉ IP máy chủ.") }
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, errorMessage = null) }
            prefsStore.savePlayerName(cleanName)
            tearDownSessionInternal()

            val client = PokerLanClient()
            when (val res = client.connect(cleanIp, port, cleanName, password.trim())) {
                is JoinRoomResult.Success -> {
                    roomDiscovery.stopScanning()
                    lanClient = client
                    attachClientFlows(client)
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            isHost = false,
                            screen = AppScreen.LOBBY,
                            unreadChatCount = 0,
                            isChatOpen = false
                        )
                    }
                }

                is JoinRoomResult.Failure -> {
                    client.disconnect()
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            errorMessage = res.message
                        )
                    }
                }
            }
        }
    }

    fun startGame() {
        val server = lanServer ?: return
        viewModelScope.launch {
            val err = server.hostStartGame()
            if (err != null) {
                _uiState.update { it.copy(errorMessage = err) }
            }
        }
    }

    fun dealNextHand() {
        val server = lanServer ?: return
        viewModelScope.launch {
            val err = server.hostDealNextHand()
            if (err != null) {
                _uiState.update { it.copy(errorMessage = err) }
            }
        }
    }

    fun resetMatch() {
        val server = lanServer ?: return
        viewModelScope.launch {
            val err = server.hostResetMatch()
            if (err != null) {
                _uiState.update { it.copy(errorMessage = err) }
            }
        }
    }

    fun sendAction(
        action: PlayerActionType,
        raiseToAmount: Int? = null,
        cardCodes: List<String> = emptyList()
    ) {
        val server = lanServer
        val client = lanClient
        if (server != null) {
            viewModelScope.launch {
                val err = server.hostAction(action, raiseToAmount, cardCodes)
                if (err != null) {
                    _uiState.update { it.copy(errorMessage = err) }
                }
            }
        } else if (client != null) {
            client.sendAction(action, raiseToAmount, cardCodes)
        }
    }

    fun sendChat(text: String) {
        val server = lanServer
        val client = lanClient
        if (server != null) {
            viewModelScope.launch { server.sendHostChat(text) }
        } else if (client != null) {
            client.sendChat(text)
        }
    }

    fun sendVoiceNote(mimeType: String, audioBase64: String, durationMs: Int) {
        val server = lanServer
        val client = lanClient
        if (server != null) {
            viewModelScope.launch { server.sendHostVoice(mimeType, audioBase64, durationMs) }
        } else if (client != null) {
            client.sendVoice(mimeType, audioBase64, durationMs)
        }
    }

    fun requestOrAddChips(amount: Int, note: String = "") {
        val server = lanServer
        val client = lanClient
        if (server != null) {
            viewModelScope.launch {
                val err = server.hostAddChipsDirect(amount)
                if (err != null) {
                    _uiState.update { it.copy(errorMessage = err) }
                } else {
                    showInfo("Đã cộng thêm +%,d chip vào tài khoản của bạn.".format(amount))
                }
            }
        } else if (client != null) {
            client.sendChipRequest(amount, note)
            showInfo("Đã gửi yêu cầu thêm %,d chip — đang chờ chủ phòng duyệt.".format(amount))
        }
    }

    fun resolveChipRequest(requestId: String, approved: Boolean) {
        val server = lanServer ?: return
        viewModelScope.launch {
            val err = server.hostResolveChipRequest(requestId, approved)
            if (err != null) {
                _uiState.update { it.copy(errorMessage = err) }
            }
        }
    }

    fun setChatOpen(open: Boolean) {
        _uiState.update {
            it.copy(
                isChatOpen = open,
                unreadChatCount = if (open) 0 else it.unreadChatCount,
                latestChatToast = if (open) null else it.latestChatToast
            )
        }
    }

    fun leaveOrCloseRoom() {
        viewModelScope.launch {
            tearDownSessionInternal()
            _uiState.update {
                it.copy(
                    screen = AppScreen.HOME,
                    isHost = false,
                    snapshot = null,
                    chatMessages = emptyList(),
                    unreadChatCount = 0,
                    isChatOpen = false,
                    latestChatToast = null,
                    errorMessage = null
                )
            }
        }
    }

    fun showInfo(message: String) {
        _uiState.update { it.copy(infoMessage = message) }
    }

    fun clearError() {
        _uiState.update { it.copy(errorMessage = null) }
    }

    fun clearInfo() {
        _uiState.update { it.copy(infoMessage = null) }
    }

    private fun attachHostFlows(server: PokerLanServer) {
        sessionCollectorJob?.cancel()
        sessionCollectorJob = viewModelScope.launch {
            launch {
                server.hostSnapshot.collect { snap ->
                    if (snap != null) applySnapshotUpdate(snap)
                }
            }
            launch {
                server.chatMessages.collect { messages ->
                    applyChatUpdate(messages, server.hostPlayerId)
                }
            }
            launch {
                server.incomingVoiceNote.collect { note ->
                    if (note.senderId != server.hostPlayerId) {
                        voiceAudioManager.enqueuePlayback(note)
                    }
                }
            }
            launch {
                server.autoClosedReason.collect { reason ->
                    if (reason != null) {
                        tearDownSessionInternal()
                        _uiState.update {
                            it.copy(
                                screen = AppScreen.HOME,
                                isHost = false,
                                snapshot = null,
                                chatMessages = emptyList(),
                                isChatOpen = false,
                                unreadChatCount = 0,
                                latestChatToast = null,
                                infoMessage = reason
                            )
                        }
                    }
                }
            }
        }
    }

    private fun attachClientFlows(client: PokerLanClient) {
        sessionCollectorJob?.cancel()
        sessionCollectorJob = viewModelScope.launch {
            launch {
                client.snapshot.collect { snap ->
                    if (snap != null) applySnapshotUpdate(snap)
                }
            }
            launch {
                client.chatMessages.collect { messages ->
                    val myId = _uiState.value.snapshot?.selfPlayerId.orEmpty()
                    applyChatUpdate(messages, myId)
                }
            }
            launch {
                client.incomingVoiceNote.collect { note ->
                    val myId = _uiState.value.snapshot?.selfPlayerId.orEmpty()
                    if (note.senderId != myId) {
                        voiceAudioManager.enqueuePlayback(note)
                    }
                }
            }
            launch {
                client.noticeMessage.collect { notice ->
                    if (notice != null) {
                        showInfo(notice)
                        client.clearNotice()
                    }
                }
            }
            launch {
                client.disconnectReason.collect { reason ->
                    if (reason != null) {
                        tearDownSessionInternal()
                        _uiState.update {
                            it.copy(
                                screen = AppScreen.HOME,
                                isHost = false,
                                snapshot = null,
                                chatMessages = emptyList(),
                                isChatOpen = false,
                                unreadChatCount = 0,
                                errorMessage = reason
                            )
                        }
                    }
                }
            }
        }
    }

    private fun applySnapshotUpdate(snap: TableSnapshot) {
        _uiState.update { state ->
            val targetScreen = when {
                state.screen == AppScreen.LOBBY && snap.gameStage != GameStage.LOBBY -> AppScreen.TABLE
                state.screen == AppScreen.TABLE && snap.gameStage == GameStage.LOBBY -> AppScreen.LOBBY
                else -> state.screen
            }
            state.copy(
                snapshot = snap,
                screen = targetScreen
            )
        }
    }

    private fun applyChatUpdate(messages: List<ChatMessage>, selfId: String) {
        val prevList = _uiState.value.chatMessages
        val isNewMessage = messages.size > prevList.size
        val newest = if (isNewMessage) messages.lastOrNull() else null
        val shouldBadge = newest != null && !_uiState.value.isChatOpen &&
            !newest.isSystem && newest.senderId != selfId

        _uiState.update { state ->
            state.copy(
                chatMessages = messages,
                unreadChatCount = if (shouldBadge) state.unreadChatCount + 1 else state.unreadChatCount,
                latestChatToast = if (shouldBadge) newest else state.latestChatToast
            )
        }

        if (shouldBadge && newest != null) {
            toastClearJob?.cancel()
            toastClearJob = viewModelScope.launch {
                delay(3_800L)
                _uiState.update { state ->
                    if (state.latestChatToast?.id == newest.id) {
                        state.copy(latestChatToast = null)
                    } else state
                }
            }
        }
    }

    private fun tearDownSessionInternal() {
        sessionCollectorJob?.cancel()
        sessionCollectorJob = null
        voiceAudioManager.stopAllPlayback()
        lanServer?.stop()
        lanServer = null
        lanClient?.disconnect()
        lanClient = null
    }

    override fun onCleared() {
        super.onCleared()
        roomDiscovery.stopScanning()
        tearDownSessionInternal()
        voiceAudioManager.release()
    }
}

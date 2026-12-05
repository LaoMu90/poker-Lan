package com.example.poker.online

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.poker.data.PlayerPrefsStore
import com.example.poker.engine.CardGameEngine
import com.example.poker.engine.createCardGameEngine
import com.example.poker.model.ChatMessage
import com.example.poker.model.GameStage
import com.example.poker.model.GameType
import com.example.poker.model.PlayerActionType
import com.example.poker.model.RoomConfig
import com.example.poker.model.TableSnapshot
import com.example.poker.ui.util.VoiceNoteAudioManager
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

enum class OnlineScreen {
    HUB,
    CREATE_ROOM,
    LOBBY,
    TABLE
}

data class OnlinePokerUiState(
    val screen: OnlineScreen = OnlineScreen.HUB,
    val selectedGameType: GameType = GameType.POKER,
    val savedPlayerName: String = "",
    val openRooms: List<OnlineRoomListing> = emptyList(),
    val isLoadingRooms: Boolean = true,
    val onlineUsersCount: Int = 1,
    val lobbyChatMessages: List<ChatMessage> = emptyList(),
    val unreadLobbyChatCount: Int = 0,
    val isLobbyChatOpen: Boolean = false,
    val isLobbyAdmin: Boolean = false,
    val isHost: Boolean = false,
    val isBusy: Boolean = false,
    val snapshot: TableSnapshot? = null,
    val chatMessages: List<ChatMessage> = emptyList(),
    val isChatOpen: Boolean = false,
    val unreadChatCount: Int = 0,
    val latestChatToast: ChatMessage? = null,
    val speakingPlayerId: String? = null,
    val errorMessage: String? = null,
    val infoMessage: String? = null
)

class OnlinePokerViewModel(
    appContext: Context,
    private val repository: OnlinePokerRepository,
    private val prefsStore: PlayerPrefsStore,
    private val currentUserId: String,
    private val currentUserDisplayName: String,
    initialGameType: GameType = GameType.POKER
) : ViewModel() {

    private val voiceAudioManager = VoiceNoteAudioManager(appContext)

    private val _uiState = MutableStateFlow(
        OnlinePokerUiState(
            selectedGameType = initialGameType,
            savedPlayerName = currentUserDisplayName,
            isLobbyAdmin = repository.isCurrentUserLobbyAdmin()
        )
    )
    val uiState: StateFlow<OnlinePokerUiState> = _uiState.asStateFlow()

    private val engineMutex = Mutex()
    private var hostEngine: CardGameEngine? = null
    private var hostPasswordHash: String = ""
    private var activeRoomId: String? = null
    private var activeHostUid: String? = null
    private var currentMemberUids: List<String> = emptyList()
    private var currentSelfDisplayName: String = currentUserDisplayName.ifBlank { "Người chơi" }

    private val processedCommandIds = mutableSetOf<String>()
    private var lastSyncedHandNumber: Int = -1
    private var seenMessageIds = mutableSetOf<String>()
    private var initialMessagesLoaded = false
    private var seenVoiceNoteIds = mutableSetOf<String>()
    private var initialVoiceNotesLoaded = false
    private var seenLobbyMessageIds = mutableSetOf<String>()
    private var initialLobbyChatLoaded = false
    private var latestPresenceMap: Map<String, Long> = emptyMap()

    private var openRoomsJob: Job? = null
    private var openRoomsPruneJob: Job? = null
    private var presenceHeartbeatJob: Job? = null
    private var presenceObserveJob: Job? = null
    private var presencePruneJob: Job? = null
    private var lobbyChatJob: Job? = null
    private var hostCommandsJob: Job? = null
    private var hostTimerJob: Job? = null
    private var clientSyncJob: Job? = null
    private var messagesJob: Job? = null
    private var voiceNotesJob: Job? = null
    private var chatToastJob: Job? = null
    private var lastPlayActivityMs: Long = 0L
    private var isAutoDisbanding: Boolean = false

    private fun markPlayActivity() {
        lastPlayActivityMs = System.currentTimeMillis()
    }

    init {
        viewModelScope.launch {
            prefsStore.playerNameFlow.collect { stored ->
                val resolved = stored.ifBlank { currentUserDisplayName }
                if (resolved.isNotBlank()) {
                    currentSelfDisplayName = resolved
                    _uiState.update { it.copy(savedPlayerName = resolved) }
                }
            }
        }
        viewModelScope.launch {
            voiceAudioManager.speakingPlayerId.collect { speakerId ->
                _uiState.update { it.copy(speakingPlayerId = speakerId) }
            }
        }
        startObservingOpenRooms()
        startPresenceAndLobbyChat()
    }

    private fun startObservingOpenRooms() {
        openRoomsJob?.cancel()
        openRoomsJob = viewModelScope.launch {
            _uiState.update { it.copy(isLoadingRooms = true) }
            repository.observeOpenRooms()
                .catch { e ->
                    handleFlowFailure(e, OperationType.LIST, "online_rooms")
                    _uiState.update { it.copy(isLoadingRooms = false) }
                }
                .collect { rooms ->
                    _uiState.update {
                        it.copy(openRooms = rooms, isLoadingRooms = false)
                    }
                }
        }
        openRoomsPruneJob?.cancel()
        openRoomsPruneJob = viewModelScope.launch {
            while (isActive) {
                delay(30_000L)
                val now = System.currentTimeMillis()
                _uiState.update { state ->
                    val fresh = state.openRooms.filter { listing ->
                        val refTime = if (listing.updatedAtMs > 0L) listing.updatedAtMs else listing.createdAtMs
                        refTime <= 0L || (now - refTime) <= OnlinePokerRepository.ROOM_INACTIVITY_TIMEOUT_MS
                    }
                    if (fresh.size == state.openRooms.size) state else state.copy(openRooms = fresh)
                }
            }
        }
    }

    fun selectGameType(gameType: GameType) {
        _uiState.update { it.copy(selectedGameType = gameType) }
    }

    fun openCreateRoom() {
        _uiState.update { it.copy(screen = OnlineScreen.CREATE_ROOM, errorMessage = null) }
    }

    fun navigateToHub() {
        _uiState.update { it.copy(screen = OnlineScreen.HUB, errorMessage = null) }
    }

    fun clearError() {
        _uiState.update { it.copy(errorMessage = null) }
    }

    fun clearInfo() {
        _uiState.update { it.copy(infoMessage = null) }
    }

    fun showInfo(message: String) {
        _uiState.update { it.copy(infoMessage = message) }
    }

    private fun computeActiveOnlineCount(presenceMap: Map<String, Long>): Int {
        val now = System.currentTimeMillis()
        val active = presenceMap.count { (_, lastSeenMs) ->
            lastSeenMs <= 0L || (now - lastSeenMs) <= OnlinePokerRepository.ONLINE_PRESENCE_TTL_MS
        }
        return active.coerceAtLeast(1)
    }

    private fun startPresenceAndLobbyChat() {
        presenceHeartbeatJob?.cancel()
        presenceHeartbeatJob = viewModelScope.launch {
            while (isActive) {
                repository.upsertPresence(
                    displayName = currentSelfDisplayName,
                    status = "ONLINE"
                )
                delay(30_000L)
            }
        }

        presenceObserveJob?.cancel()
        presenceObserveJob = viewModelScope.launch {
            repository.observeOnlinePresenceTimestamps()
                .catch { e ->
                    if (e is CancellationException) throw e
                    handleFirestoreError(Exception(e), OperationType.LIST, "online_presence")
                }
                .collect { presenceMap ->
                    latestPresenceMap = presenceMap
                    val count = computeActiveOnlineCount(presenceMap)
                    _uiState.update { it.copy(onlineUsersCount = count) }
                }
        }

        presencePruneJob?.cancel()
        presencePruneJob = viewModelScope.launch {
            while (isActive) {
                delay(15_000L)
                val count = computeActiveOnlineCount(latestPresenceMap)
                _uiState.update { state ->
                    if (state.onlineUsersCount == count) state else state.copy(onlineUsersCount = count)
                }
            }
        }

        lobbyChatJob?.cancel()
        seenLobbyMessageIds.clear()
        initialLobbyChatLoaded = false
        lobbyChatJob = viewModelScope.launch {
            repository.observeLobbyChatMessages()
                .catch { e ->
                    if (e is CancellationException) throw e
                    handleFirestoreError(Exception(e), OperationType.LIST, "lobby_chat")
                }
                .collect { messages ->
                    if (!initialLobbyChatLoaded) {
                        seenLobbyMessageIds.addAll(messages.map { it.id })
                        initialLobbyChatLoaded = true
                        _uiState.update { it.copy(lobbyChatMessages = messages) }
                    } else {
                        val incoming = messages.filter { seenLobbyMessageIds.add(it.id) }
                        val externalNewCount = incoming.count { it.senderId != currentUserId }
                        _uiState.update { state ->
                            val unread = if (state.isLobbyChatOpen) {
                                0
                            } else {
                                state.unreadLobbyChatCount + externalNewCount
                            }
                            state.copy(
                                lobbyChatMessages = messages,
                                unreadLobbyChatCount = unread
                            )
                        }
                    }
                }
        }
    }

    fun setLobbyChatOpen(open: Boolean) {
        _uiState.update {
            it.copy(
                isLobbyChatOpen = open,
                unreadLobbyChatCount = if (open) 0 else it.unreadLobbyChatCount
            )
        }
    }

    fun sendLobbyChat(text: String) {
        val clean = text.trim().take(240)
        if (clean.isEmpty()) return
        val senderName = currentSelfDisplayName.ifBlank { currentUserDisplayName.ifBlank { "Người chơi" } }
        viewModelScope.launch {
            val res = repository.sendLobbyChatMessage(senderName = senderName, text = clean)
            res.onFailure { e ->
                _uiState.update {
                    it.copy(errorMessage = "Không gửi được tin nhắn cộng đồng: ${e.localizedMessage ?: "Lỗi mạng"}")
                }
            }
        }
    }

    fun clearAllLobbyChat() {
        if (!repository.isCurrentUserLobbyAdmin()) return
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, errorMessage = null) }
            val res = repository.clearAllLobbyChatMessages()
            res.fold(
                onSuccess = { deleted ->
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            unreadLobbyChatCount = 0,
                            infoMessage = if (deleted > 0) {
                                "Đã xóa toàn bộ $deleted tin nhắn khu vực chat ngoài sảnh."
                            } else {
                                "Khu vực chat ngoài sảnh hiện đang trống."
                            }
                        )
                    }
                },
                onFailure = { e ->
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            errorMessage = "Không xóa được tin nhắn sảnh chờ: ${e.localizedMessage ?: "Lỗi quyền truy cập"}"
                        )
                    }
                }
            )
        }
    }

    fun setChatOpen(open: Boolean) {
        _uiState.update {
            it.copy(
                isChatOpen = open,
                unreadChatCount = if (open) 0 else it.unreadChatCount
            )
        }
    }

    fun createOnlineRoom(
        playerName: String,
        roomName: String,
        password: String,
        startingChips: Int,
        turnTimeoutSeconds: Int,
        gameType: GameType = _uiState.value.selectedGameType,
        samBetPerCard: Int = 50
    ) {
        val cleanName = playerName.trim().take(20).ifEmpty { currentUserDisplayName.ifBlank { "Chủ Bàn" } }
        val defaultTitle = if (gameType == GameType.SAM_LOC) "Sâm Lốc Online" else "Cafe Poker Online"
        val cleanRoom = roomName.trim().take(28).ifEmpty { defaultTitle }
        val safeChips = startingChips.coerceIn(100, 1_000_000)
        val safeTimer = turnTimeoutSeconds.coerceIn(10, 90)
        val safeSamBet = samBetPerCard.coerceIn(1, 100_000)
        val pwdHash = OnlineCryptoUtils.sha256Hex(password)

        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, errorMessage = null, selectedGameType = gameType) }
            prefsStore.savePlayerName(cleanName)
            currentSelfDisplayName = cleanName

            tearDownRoomSession(notifyRemote = false)

            val roomCode = OnlineCryptoUtils.generateRoomCode(6)
            val config = RoomConfig(
                roomName = cleanRoom,
                password = password.trim(),
                startingChips = safeChips,
                turnTimeoutSeconds = safeTimer,
                maxPlayers = gameType.maxPlayersDefault,
                gameType = gameType,
                samBetPerCard = safeSamBet
            )
            val engine = createCardGameEngine(roomId = roomCode, config = config)
            engine.addPlayer(id = currentUserId, rawName = cleanName, isHost = true)

            val publicSnapshot = engine.buildPublicSnapshot(hostIp = "ONLINE", hostPort = 0)
            val members = engine.getMemberIds()

            val createRes = repository.createRoom(
                roomId = roomCode,
                hostName = cleanName,
                passwordRequired = password.isNotBlank(),
                passwordHash = pwdHash,
                memberUids = members,
                snapshot = publicSnapshot
            )

            createRes.fold(
                onSuccess = {
                    hostEngine = engine
                    hostPasswordHash = pwdHash
                    activeRoomId = roomCode
                    activeHostUid = currentUserId
                    currentMemberUids = members
                    lastSyncedHandNumber = 0
                    processedCommandIds.clear()
                    isAutoDisbanding = false
                    markPlayActivity()

                    val hostView = engine.buildSnapshotForPlayer(currentUserId, "ONLINE", 0)
                    _uiState.update {
                        it.copy(
                            screen = OnlineScreen.LOBBY,
                            isHost = true,
                            isBusy = false,
                            snapshot = hostView,
                            chatMessages = emptyList(),
                            unreadChatCount = 0,
                            infoMessage = "Đã tạo phòng Online! Mã phòng: $roomCode"
                        )
                    }
                    startHostCommandListener(roomCode)
                    startMessagesListener(roomCode)
                    startVoiceNotesListener(roomCode)
                    startHostTimerLoop(roomCode)
                    postSystemMessage(roomCode, "$cleanName đã tạo phòng Online ($roomCode).")
                },
                onFailure = { e ->
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            errorMessage = "Không thể tạo phòng Online: ${e.localizedMessage ?: "Vui lòng thử lại."}"
                        )
                    }
                }
            )
        }
    }

    fun joinOnlineRoom(
        rawRoomCode: String,
        playerName: String,
        password: String
    ) {
        val roomCode = rawRoomCode.trim().uppercase()
        val cleanName = playerName.trim().take(20).ifEmpty { currentUserDisplayName.ifBlank { "Người chơi" } }
        if (roomCode.length < 4) {
            _uiState.update { it.copy(errorMessage = "Vui lòng nhập mã phòng hợp lệ.") }
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, errorMessage = null) }
            prefsStore.savePlayerName(cleanName)
            currentSelfDisplayName = cleanName

            val roomResult = repository.getRoom(roomCode)
            val roomDoc = roomResult.getOrElse { e ->
                _uiState.update {
                    it.copy(
                        isBusy = false,
                        errorMessage = "Không thể tìm phòng: ${e.localizedMessage ?: "Kiểm tra kết nối mạng."}"
                    )
                }
                return@launch
            }

            if (roomDoc == null) {
                _uiState.update {
                    it.copy(isBusy = false, errorMessage = "Không tìm thấy phòng với mã \"$roomCode\".")
                }
                return@launch
            }
            if (roomDoc.status == "CLOSED") {
                _uiState.update {
                    it.copy(isBusy = false, errorMessage = "Phòng này đã đóng.")
                }
                return@launch
            }
            if (roomDoc.status == "OPEN" &&
                roomDoc.updatedAtMs > 0L &&
                (System.currentTimeMillis() - roomDoc.updatedAtMs) > OnlinePokerRepository.ROOM_INACTIVITY_TIMEOUT_MS
            ) {
                _uiState.update {
                    it.copy(
                        isBusy = false,
                        errorMessage = "Phòng này đã tự giải tán do quá 5 phút không hoạt động."
                    )
                }
                return@launch
            }
            if (roomDoc.snapshot.isLocked || roomDoc.status != "OPEN") {
                _uiState.update {
                    it.copy(isBusy = false, errorMessage = "Phòng đã khóa vì ván đấu đang diễn ra.")
                }
                return@launch
            }
            if (roomDoc.snapshot.players.size >= roomDoc.snapshot.maxPlayers) {
                _uiState.update {
                    it.copy(isBusy = false, errorMessage = "Phòng đã đủ ${roomDoc.snapshot.maxPlayers} người chơi.")
                }
                return@launch
            }

            val pwdHash = OnlineCryptoUtils.sha256Hex(password)
            if (roomDoc.passwordRequired && pwdHash != roomDoc.passwordHash) {
                _uiState.update {
                    it.copy(isBusy = false, errorMessage = "Mật khẩu phòng không chính xác.")
                }
                return@launch
            }

            tearDownRoomSession(notifyRemote = false)

            val cmdRes = repository.submitCommand(
                roomId = roomCode,
                hostUid = roomDoc.hostUid,
                senderName = cleanName,
                commandType = "JOIN",
                passwordHash = pwdHash
            )
            val commandId = cmdRes.getOrElse { e ->
                _uiState.update {
                    it.copy(
                        isBusy = false,
                        errorMessage = "Không thể gửi yêu cầu vào phòng: ${e.localizedMessage ?: "Phòng có thể đã khóa."}"
                    )
                }
                return@launch
            }

            val resolvedCmd = withTimeoutOrNull(12_000L) {
                repository.observeCommand(roomCode, commandId)
                    .catch { e ->
                        handleFlowFailure(e, OperationType.GET, "online_rooms/$roomCode/commands/$commandId")
                    }
                    .first { it != null && it.status != "PENDING" }
            }

            if (resolvedCmd == null) {
                _uiState.update {
                    it.copy(
                        isBusy = false,
                        errorMessage = "Chủ phòng không phản hồi. Hãy thử lại hoặc chọn phòng khác."
                    )
                }
                return@launch
            }

            if (resolvedCmd.status != "ACCEPTED") {
                _uiState.update {
                    it.copy(
                        isBusy = false,
                        errorMessage = resolvedCmd.responseMessage.ifBlank { "Không thể vào phòng." }
                    )
                }
                return@launch
            }

            activeRoomId = roomCode
            activeHostUid = roomDoc.hostUid
            currentMemberUids = (roomDoc.memberUids + currentUserId).distinct()

            _uiState.update {
                it.copy(
                    isHost = false,
                    isBusy = false,
                    chatMessages = emptyList(),
                    unreadChatCount = 0,
                    infoMessage = "Đã vào phòng ${roomDoc.snapshot.roomName}!"
                )
            }
            startClientSyncListeners(roomCode)
            startMessagesListener(roomCode)
            startVoiceNotesListener(roomCode)
        }
    }

    // --- Host listeners & game engine loop ---

    private fun startHostCommandListener(roomId: String) {
        hostCommandsJob?.cancel()
        hostCommandsJob = viewModelScope.launch {
            repository.observeHostCommands(roomId)
                .catch { e ->
                    handleFlowFailure(e, OperationType.LIST, "online_rooms/$roomId/commands")
                }
                .collect { pendingCommands ->
                    for (cmd in pendingCommands) {
                        if (processedCommandIds.add(cmd.id)) {
                            processIncomingCommand(roomId, cmd)
                        }
                    }
                }
        }
    }

    private suspend fun processIncomingCommand(roomId: String, cmd: OnlineCommand) {
        var announcement: String? = null
        var syncMembersForChat = false
        var forcePrivateSync = false
        var accepted = false
        var responseMsg = ""

        engineMutex.withLock {
            val engine = hostEngine ?: return
            when (cmd.commandType) {
                "JOIN" -> {
                    if (engine.hasPlayer(cmd.senderUid)) {
                        accepted = true
                        responseMsg = "Đã ở trong phòng."
                    } else if (hostPasswordHash.isNotEmpty() && cmd.passwordHash != hostPasswordHash) {
                        accepted = false
                        responseMsg = "Mật khẩu phòng không chính xác."
                    } else {
                        val res = engine.addPlayer(cmd.senderUid, cmd.senderName, isHost = false)
                        accepted = res.accepted
                        responseMsg = if (res.accepted) "Đã tham gia phòng." else (res.errorMessage ?: "Không thể vào phòng.")
                        announcement = res.systemAnnouncement
                        syncMembersForChat = res.accepted
                    }
                }

                "ACTION" -> {
                    val action = PlayerActionType.entries.firstOrNull { it.name == cmd.actionName }
                    if (action == null) {
                        accepted = false
                        responseMsg = "Hành động không hợp lệ."
                    } else {
                        val prevHand = engine.handNumber
                        val cardCodes = if (action == PlayerActionType.SAM_PLAY && cmd.note.isNotBlank()) {
                            cmd.note.split(",").map { it.trim() }.filter { it.isNotEmpty() }
                        } else {
                            emptyList()
                        }
                        val res = engine.applyAction(
                            playerId = cmd.senderUid,
                            action = action,
                            raiseToAmount = if (cmd.amount > 0) cmd.amount else null,
                            cardCodes = cardCodes
                        )
                        accepted = res.accepted
                        responseMsg = if (res.accepted) "OK" else (res.errorMessage ?: "Không thể thực hiện.")
                        announcement = res.systemAnnouncement
                        forcePrivateSync = (engine.handNumber != prevHand) ||
                            (engine.config.gameType == GameType.SAM_LOC && action == PlayerActionType.SAM_PLAY)
                    }
                }

                "CHIP_REQ" -> {
                    val res = engine.submitChipRequest(cmd.senderUid, cmd.amount, cmd.note)
                    accepted = res.accepted
                    responseMsg = if (res.accepted) "Đã gửi yêu cầu thêm chip." else (res.errorMessage ?: "Yêu cầu không hợp lệ.")
                    announcement = res.systemAnnouncement
                }

                "LEAVE" -> {
                    val res = engine.removeOrDisconnectPlayer(cmd.senderUid)
                    accepted = true
                    responseMsg = "Đã rời phòng."
                    announcement = res.systemAnnouncement
                }

                else -> {
                    accepted = false
                    responseMsg = "Lệnh không được hỗ trợ."
                }
            }
            if (accepted) {
                if (cmd.commandType == "JOIN" || cmd.commandType == "ACTION" || cmd.commandType == "CHIP_REQ") {
                    markPlayActivity()
                }
                syncHostStateLocked(roomId, forcePrivateHands = forcePrivateSync)
            }
        }

        repository.resolveCommand(roomId, cmd.id, accepted, responseMsg)
        if (syncMembersForChat) {
            repository.syncExistingMessagesMembers(roomId, currentMemberUids)
        }
        if (!announcement.isNullOrBlank()) {
            postSystemMessage(roomId, announcement!!)
        }
    }

    private fun startHostTimerLoop(roomId: String) {
        hostTimerJob?.cancel()
        hostTimerJob = viewModelScope.launch {
            var ticksSinceRemoteSync = 0
            while (isActive) {
                delay(1000L)
                var timeoutAnnouncement: String? = null
                var shouldAutoDisband = false
                engineMutex.withLock {
                    val engine = hostEngine ?: return@withLock
                    val idleMs = System.currentTimeMillis() - lastPlayActivityMs
                    if (lastPlayActivityMs > 0L &&
                        idleMs >= OnlinePokerRepository.ROOM_INACTIVITY_TIMEOUT_MS &&
                        !isAutoDisbanding
                    ) {
                        isAutoDisbanding = true
                        shouldAutoDisband = true
                        return@withLock
                    }
                    if (engine.isActivePlayStage()) {
                        val res = engine.onTimerTick()
                        val hostView = engine.buildSnapshotForPlayer(currentUserId, "ONLINE", 0)
                        _uiState.update { state ->
                            state.copy(
                                snapshot = hostView,
                                screen = if (hostView.gameStage == GameStage.LOBBY) OnlineScreen.LOBBY else OnlineScreen.TABLE
                            )
                        }
                        ticksSinceRemoteSync++
                        val urgent = hostView.turnRemainingSeconds <= 5
                        if (res != null) {
                            timeoutAnnouncement = res.systemAnnouncement
                            ticksSinceRemoteSync = 0
                            val needsSamHandSync = engine.config.gameType == GameType.SAM_LOC
                            syncHostStateLocked(roomId, forcePrivateHands = needsSamHandSync)
                        } else if (urgent || ticksSinceRemoteSync >= 3) {
                            ticksSinceRemoteSync = 0
                            syncHostStateLocked(roomId, forcePrivateHands = false)
                        }
                    }
                }
                if (shouldAutoDisband) {
                    autoDisbandIdleRoom(roomId)
                    break
                }
                if (!timeoutAnnouncement.isNullOrBlank()) {
                    postSystemMessage(roomId, timeoutAnnouncement!!)
                }
            }
        }
    }

    private suspend fun autoDisbandIdleRoom(roomId: String) {
        val reason = OnlinePokerRepository.INACTIVITY_CLOSE_REASON
        withContext(NonCancellable) {
            postSystemMessage(roomId, reason)
            repository.closeRoom(roomId, reason)
        }
        tearDownRoomSession(notifyRemote = false)
        _uiState.update {
            it.copy(
                screen = OnlineScreen.HUB,
                isHost = false,
                isBusy = false,
                snapshot = null,
                chatMessages = emptyList(),
                isChatOpen = false,
                unreadChatCount = 0,
                latestChatToast = null,
                errorMessage = null,
                infoMessage = reason
            )
        }
    }

    private suspend fun syncHostStateLocked(roomId: String, forcePrivateHands: Boolean) {
        val engine = hostEngine ?: return
        val members = engine.getMemberIds()
        currentMemberUids = members

        val needsPrivateHands = forcePrivateHands || (engine.handNumber > 0 && engine.handNumber != lastSyncedHandNumber)
        if (needsPrivateHands) {
            lastSyncedHandNumber = engine.handNumber
            for (memberUid in members) {
                val cards = engine.getPlayerHoleCardCodes(memberUid)
                repository.writePrivateHand(roomId, memberUid, engine.handNumber, cards)
            }
        }

        val publicSnap = engine.buildPublicSnapshot(hostIp = "ONLINE", hostPort = 0)
        val status = if (engine.isLocked || engine.stage != GameStage.LOBBY) "PLAYING" else "OPEN"
        repository.updateRoomState(roomId, status, members, publicSnap)

        val hostView = engine.buildSnapshotForPlayer(currentUserId, "ONLINE", 0)
        _uiState.update { state ->
            state.copy(
                snapshot = hostView,
                screen = if (hostView.gameStage == GameStage.LOBBY) OnlineScreen.LOBBY else OnlineScreen.TABLE
            )
        }
    }

    // --- Client listeners ---

    private fun startClientSyncListeners(roomId: String) {
        clientSyncJob?.cancel()
        clientSyncJob = viewModelScope.launch {
            combine(
                repository.observeRoom(roomId),
                repository.observePrivateHand(roomId, currentUserId)
            ) { roomDoc, privateHand ->
                roomDoc to privateHand
            }
                .catch { e ->
                    handleFlowFailure(e, OperationType.GET, "online_rooms/$roomId")
                }
                .collect { (roomDoc, privateHand) ->
                    if (roomDoc == null || roomDoc.status == "CLOSED") {
                        val banner = roomDoc?.snapshot?.lastEventBanner.orEmpty()
                        val closeMsg = if (banner.contains("giải tán", ignoreCase = true)) {
                            banner
                        } else {
                            "Chủ phòng đã đóng bàn chơi Online."
                        }
                        tearDownRoomSession(notifyRemote = false)
                        _uiState.update {
                            it.copy(
                                screen = OnlineScreen.HUB,
                                snapshot = null,
                                isChatOpen = false,
                                infoMessage = closeMsg
                            )
                        }
                        return@collect
                    }

                    activeHostUid = roomDoc.hostUid
                    currentMemberUids = roomDoc.memberUids

                    val mergedPlayers = roomDoc.snapshot.players.map { p ->
                        val usePrivateHand = p.id == currentUserId &&
                            privateHand != null &&
                            privateHand.handNumber == roomDoc.snapshot.handNumber &&
                            (
                                (roomDoc.snapshot.isSamLoc && roomDoc.snapshot.gameStage == GameStage.SAM_PLAYING) ||
                                    (p.visibleCards.isEmpty() && privateHand.cards.isNotEmpty())
                                )
                        if (usePrivateHand) {
                            p.copy(visibleCards = privateHand!!.cards)
                        } else {
                            p
                        }
                    }

                    val mergedSnapshot = roomDoc.snapshot.copy(
                        players = mergedPlayers,
                        selfPlayerId = currentUserId
                    )
                    val targetScreen = if (mergedSnapshot.gameStage == GameStage.LOBBY) {
                        OnlineScreen.LOBBY
                    } else {
                        OnlineScreen.TABLE
                    }
                    _uiState.update {
                        it.copy(
                            screen = targetScreen,
                            snapshot = mergedSnapshot
                        )
                    }
                }
        }
    }

    private fun startMessagesListener(roomId: String) {
        messagesJob?.cancel()
        seenMessageIds.clear()
        initialMessagesLoaded = false
        messagesJob = viewModelScope.launch {
            repository.observeMessages(roomId)
                .catch { e ->
                    handleFlowFailure(e, OperationType.LIST, "online_rooms/$roomId/messages")
                }
                .collect { messages ->
                    val newOnes = messages.filter { it.id !in seenMessageIds }
                    messages.forEach { seenMessageIds.add(it.id) }

                    val isChatOpen = _uiState.value.isChatOpen
                    val unreadDelta = if (initialMessagesLoaded && !isChatOpen) {
                        newOnes.count { !it.isSystem && it.senderId != currentUserId }
                    } else 0

                    val latestNonSystem = if (initialMessagesLoaded && !isChatOpen) {
                        newOnes.lastOrNull { !it.isSystem && it.senderId != currentUserId }
                    } else null

                    initialMessagesLoaded = true

                    _uiState.update {
                        it.copy(
                            chatMessages = messages.takeLast(120),
                            unreadChatCount = if (it.isChatOpen) 0 else it.unreadChatCount + unreadDelta
                        )
                    }

                    if (latestNonSystem != null) {
                        showChatToast(latestNonSystem)
                    }
                }
        }
    }

    private fun startVoiceNotesListener(roomId: String) {
        voiceNotesJob?.cancel()
        seenVoiceNoteIds.clear()
        initialVoiceNotesLoaded = false
        voiceNotesJob = viewModelScope.launch {
            repository.observeVoiceNotes(roomId)
                .catch { e ->
                    handleFlowFailure(e, OperationType.LIST, "online_rooms/$roomId/voice_notes")
                }
                .collect { notes ->
                    val newNotes = notes.filter { it.id !in seenVoiceNoteIds }
                    notes.forEach { seenVoiceNoteIds.add(it.id) }
                    if (!initialVoiceNotesLoaded) {
                        initialVoiceNotesLoaded = true
                        return@collect
                    }
                    newNotes
                        .filter { it.senderId != currentUserId }
                        .forEach { note ->
                            voiceAudioManager.enqueuePlayback(note)
                        }
                }
        }
    }

    private fun showChatToast(msg: ChatMessage) {
        chatToastJob?.cancel()
        _uiState.update { it.copy(latestChatToast = msg) }
        chatToastJob = viewModelScope.launch {
            delay(3600L)
            _uiState.update { it.copy(latestChatToast = null) }
        }
    }

    // --- Game actions (Host & Client unified) ---

    fun startGame() {
        val roomId = activeRoomId ?: return
        if (!_uiState.value.isHost) return
        viewModelScope.launch {
            var announcement: String? = null
            var err: String? = null
            engineMutex.withLock {
                val engine = hostEngine ?: return@withLock
                val res = engine.startGame()
                if (res.accepted) {
                    markPlayActivity()
                    announcement = res.systemAnnouncement
                    syncHostStateLocked(roomId, forcePrivateHands = true)
                } else {
                    err = res.errorMessage
                }
            }
            if (err != null) {
                _uiState.update { it.copy(errorMessage = err) }
            } else if (!announcement.isNullOrBlank()) {
                postSystemMessage(roomId, announcement!!)
            }
        }
    }

    fun sendAction(
        action: PlayerActionType,
        raiseToAmount: Int? = null,
        cardCodes: List<String> = emptyList()
    ) {
        val roomId = activeRoomId ?: return
        if (_uiState.value.isHost) {
            viewModelScope.launch {
                var announcement: String? = null
                var err: String? = null
                engineMutex.withLock {
                    val engine = hostEngine ?: return@withLock
                    val prevHand = engine.handNumber
                    val res = engine.applyAction(currentUserId, action, raiseToAmount, cardCodes)
                    if (res.accepted) {
                        markPlayActivity()
                        announcement = res.systemAnnouncement
                        val forcePrivate = (engine.handNumber != prevHand) ||
                            (engine.config.gameType == GameType.SAM_LOC && action == PlayerActionType.SAM_PLAY)
                        syncHostStateLocked(roomId, forcePrivateHands = forcePrivate)
                    } else {
                        err = res.errorMessage
                    }
                }
                if (err != null) {
                    _uiState.update { it.copy(errorMessage = err) }
                } else if (!announcement.isNullOrBlank()) {
                    postSystemMessage(roomId, announcement!!)
                }
            }
        } else {
            val hostUid = activeHostUid ?: return
            viewModelScope.launch {
                val res = repository.submitCommand(
                    roomId = roomId,
                    hostUid = hostUid,
                    senderName = currentSelfDisplayName,
                    commandType = "ACTION",
                    actionName = action.name,
                    amount = raiseToAmount ?: 0,
                    note = if (cardCodes.isNotEmpty()) cardCodes.joinToString(",") else ""
                )
                res.onFailure { e ->
                    _uiState.update { it.copy(errorMessage = "Gửi hành động thất bại: ${e.localizedMessage ?: "Lỗi mạng"}") }
                }
            }
        }
    }

    fun dealNextHand() {
        val roomId = activeRoomId ?: return
        if (!_uiState.value.isHost) return
        viewModelScope.launch {
            var announcement: String? = null
            var err: String? = null
            engineMutex.withLock {
                val engine = hostEngine ?: return@withLock
                val res = engine.dealNextHand()
                if (res.accepted) {
                    markPlayActivity()
                    announcement = res.systemAnnouncement
                    syncHostStateLocked(roomId, forcePrivateHands = true)
                } else {
                    err = res.errorMessage
                }
            }
            if (err != null) {
                _uiState.update { it.copy(errorMessage = err) }
            } else if (!announcement.isNullOrBlank()) {
                postSystemMessage(roomId, announcement!!)
            }
        }
    }

    fun resetMatch() {
        val roomId = activeRoomId ?: return
        if (!_uiState.value.isHost) return
        viewModelScope.launch {
            var announcement: String? = null
            var err: String? = null
            engineMutex.withLock {
                val engine = hostEngine ?: return@withLock
                val res = engine.resetMatch()
                if (res.accepted) {
                    markPlayActivity()
                    announcement = res.systemAnnouncement
                    syncHostStateLocked(roomId, forcePrivateHands = true)
                } else {
                    err = res.errorMessage
                }
            }
            if (err != null) {
                _uiState.update { it.copy(errorMessage = err) }
            } else if (!announcement.isNullOrBlank()) {
                postSystemMessage(roomId, announcement!!)
            }
        }
    }

    fun requestOrAddChips(amount: Int, note: String = "") {
        val roomId = activeRoomId ?: return
        if (_uiState.value.isHost) {
            viewModelScope.launch {
                var announcement: String? = null
                var err: String? = null
                engineMutex.withLock {
                    val engine = hostEngine ?: return@withLock
                    val res = engine.hostAddChipsDirect(currentUserId, amount)
                    if (res.accepted) {
                        markPlayActivity()
                        announcement = res.systemAnnouncement
                        syncHostStateLocked(roomId, forcePrivateHands = false)
                    } else {
                        err = res.errorMessage
                    }
                }
                if (err != null) {
                    _uiState.update { it.copy(errorMessage = err) }
                } else {
                    _uiState.update { it.copy(infoMessage = "Đã cộng +%,d chip vào tài khoản của bạn.".format(amount)) }
                    if (!announcement.isNullOrBlank()) {
                        postSystemMessage(roomId, announcement!!)
                    }
                }
            }
        } else {
            val hostUid = activeHostUid ?: return
            viewModelScope.launch {
                val res = repository.submitCommand(
                    roomId = roomId,
                    hostUid = hostUid,
                    senderName = currentSelfDisplayName,
                    commandType = "CHIP_REQ",
                    amount = amount.coerceIn(10, 1_000_000),
                    note = note.trim().take(80)
                )
                res.fold(
                    onSuccess = {
                        _uiState.update { it.copy(infoMessage = "Đã gửi yêu cầu thêm %,d chip đến chủ phòng.".format(amount)) }
                    },
                    onFailure = { e ->
                        _uiState.update { it.copy(errorMessage = "Không thể gửi yêu cầu chip: ${e.localizedMessage ?: "Lỗi mạng"}") }
                    }
                )
            }
        }
    }

    fun resolveChipRequest(requestId: String, approved: Boolean) {
        val roomId = activeRoomId ?: return
        if (!_uiState.value.isHost) return
        viewModelScope.launch {
            var announcement: String? = null
            var err: String? = null
            engineMutex.withLock {
                val engine = hostEngine ?: return@withLock
                val res = engine.resolveChipRequest(requestId, approved)
                if (res.accepted) {
                    markPlayActivity()
                    announcement = res.systemAnnouncement
                    syncHostStateLocked(roomId, forcePrivateHands = false)
                } else {
                    err = res.errorMessage
                }
            }
            if (err != null) {
                _uiState.update { it.copy(errorMessage = err) }
            } else if (!announcement.isNullOrBlank()) {
                postSystemMessage(roomId, announcement!!)
            }
        }
    }

    fun sendChat(text: String) {
        val roomId = activeRoomId ?: return
        val hostUid = activeHostUid ?: return
        val clean = text.trim()
        if (clean.isEmpty()) return
        val senderName = _uiState.value.snapshot?.selfPlayer?.name ?: currentSelfDisplayName
        val members = currentMemberUids.ifEmpty { listOf(currentUserId) }
        viewModelScope.launch {
            repository.sendMessage(
                roomId = roomId,
                hostUid = hostUid,
                senderName = senderName,
                text = clean,
                memberUids = members,
                systemMessage = false
            )
        }
    }

    fun sendVoiceNote(mimeType: String, audioBase64: String, durationMs: Int) {
        val roomId = activeRoomId ?: return
        val hostUid = activeHostUid ?: return
        val senderName = _uiState.value.snapshot?.selfPlayer?.name ?: currentSelfDisplayName
        val members = currentMemberUids.ifEmpty { listOf(currentUserId) }
        viewModelScope.launch {
            val res = repository.sendVoiceNote(
                roomId = roomId,
                hostUid = hostUid,
                senderName = senderName,
                mimeType = mimeType,
                audioBase64 = audioBase64,
                durationMs = durationMs,
                memberUids = members
            )
            res.onFailure { e ->
                _uiState.update {
                    it.copy(errorMessage = "Không gửi được tin nhắn thoại: ${e.localizedMessage ?: "Lỗi mạng"}")
                }
            }
        }
    }

    private suspend fun postSystemMessage(roomId: String, text: String) {
        val hostUid = activeHostUid ?: return
        val members = currentMemberUids.ifEmpty { listOf(currentUserId) }
        repository.sendMessage(
            roomId = roomId,
            hostUid = hostUid,
            senderName = "Hệ thống",
            text = text,
            memberUids = members,
            systemMessage = true
        )
    }

    fun leaveOrCloseRoom() {
        viewModelScope.launch {
            tearDownRoomSession(notifyRemote = true)
            _uiState.update {
                it.copy(
                    screen = OnlineScreen.HUB,
                    isHost = false,
                    isBusy = false,
                    snapshot = null,
                    chatMessages = emptyList(),
                    isChatOpen = false,
                    unreadChatCount = 0,
                    latestChatToast = null,
                    errorMessage = null
                )
            }
        }
    }

    suspend fun cleanupBeforeSignOut() {
        openRoomsJob?.cancel()
        openRoomsPruneJob?.cancel()
        presenceHeartbeatJob?.cancel()
        presenceObserveJob?.cancel()
        presencePruneJob?.cancel()
        lobbyChatJob?.cancel()
        withContext(NonCancellable) {
            repository.clearPresence()
        }
        tearDownRoomSession(notifyRemote = true)
    }

    private suspend fun tearDownRoomSession(notifyRemote: Boolean) {
        hostCommandsJob?.cancel()
        hostTimerJob?.cancel()
        clientSyncJob?.cancel()
        messagesJob?.cancel()
        voiceNotesJob?.cancel()
        chatToastJob?.cancel()
        voiceAudioManager.stopAllPlayback()
        seenVoiceNoteIds.clear()
        initialVoiceNotesLoaded = false

        val roomId = activeRoomId
        val hostUid = activeHostUid
        val wasHost = _uiState.value.isHost

        activeRoomId = null
        activeHostUid = null
        hostEngine = null
        hostPasswordHash = ""
        lastSyncedHandNumber = -1
        lastPlayActivityMs = 0L
        isAutoDisbanding = false
        processedCommandIds.clear()

        if (notifyRemote && roomId != null) {
            withContext(NonCancellable) {
                if (wasHost) {
                    repository.closeRoom(roomId)
                } else if (hostUid != null) {
                    repository.submitCommand(
                        roomId = roomId,
                        hostUid = hostUid,
                        senderName = currentSelfDisplayName,
                        commandType = "LEAVE"
                    )
                }
            }
        }
    }

    private fun handleFlowFailure(e: Throwable, op: OperationType, path: String) {
        val firestoreEx = generateSequence(e) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
        if (firestoreEx != null) {
            handleFirestoreError(firestoreEx, op, path)
            _uiState.update {
                it.copy(errorMessage = "Lỗi đồng bộ Online: ${firestoreEx.localizedMessage ?: "Vui lòng thử lại."}")
            }
        } else if (e is CancellationException) {
            throw e
        } else {
            handleFirestoreError(Exception(e), op, path)
            _uiState.update {
                it.copy(errorMessage = e.localizedMessage ?: "Lỗi kết nối Online.")
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        openRoomsJob?.cancel()
        openRoomsPruneJob?.cancel()
        presenceHeartbeatJob?.cancel()
        presenceObserveJob?.cancel()
        presencePruneJob?.cancel()
        lobbyChatJob?.cancel()
        hostCommandsJob?.cancel()
        hostTimerJob?.cancel()
        clientSyncJob?.cancel()
        messagesJob?.cancel()
        voiceNotesJob?.cancel()
        chatToastJob?.cancel()
        voiceAudioManager.release()
    }
}

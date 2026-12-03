package com.example.poker.network

import com.example.poker.engine.CardGameEngine
import com.example.poker.engine.createCardGameEngine
import com.example.poker.model.ChatMessage
import com.example.poker.model.GameStage
import com.example.poker.model.PlayerActionType
import com.example.poker.model.RoomConfig
import com.example.poker.model.TableSnapshot
import com.example.poker.model.VoiceNote
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.charset.StandardCharsets
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

class PokerLanServer(
    val config: RoomConfig,
    val hostDisplayName: String,
    private val preferredPort: Int = LanConstants.DEFAULT_TCP_PORT,
    private val enableUdpDiscovery: Boolean = true
) {
    private class ClientPeer(
        val playerId: String,
        val socket: Socket,
        val writer: BufferedWriter
    ) {
        private val writeLock = Any()

        fun sendLine(jsonLine: String): Boolean = synchronized(writeLock) {
            runCatching {
                writer.write(jsonLine)
                writer.newLine()
                writer.flush()
                true
            }.getOrDefault(false)
        }

        fun closeQuietly() {
            runCatching { socket.close() }
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val stateMutex = Mutex()

    val roomId: String = UUID.randomUUID().toString().take(8)
    val hostPlayerId: String = "host_${UUID.randomUUID().toString().take(8)}"

    private val engine: CardGameEngine = createCardGameEngine(roomId = roomId, config = config)
    private val clients = ConcurrentHashMap<String, ClientPeer>()
    private val chatHistory = mutableListOf<ChatMessage>()

    private var serverSocket: ServerSocket? = null
    private var beaconSocket: DatagramSocket? = null

    var boundPort: Int = preferredPort
        private set

    var hostIp: String = "127.0.0.1"
        private set

    private val _hostSnapshot = MutableStateFlow<TableSnapshot?>(null)
    val hostSnapshot: StateFlow<TableSnapshot?> = _hostSnapshot.asStateFlow()

    private val _chatMessages = MutableStateFlow<List<ChatMessage>>(emptyList())
    val chatMessages: StateFlow<List<ChatMessage>> = _chatMessages.asStateFlow()

    private val _incomingVoiceNote = MutableSharedFlow<VoiceNote>(extraBufferCapacity = 16)
    val incomingVoiceNote: SharedFlow<VoiceNote> = _incomingVoiceNote.asSharedFlow()

    companion object {
        const val ROOM_INACTIVITY_TIMEOUT_MS = 5 * 60 * 1000L
        const val INACTIVITY_CLOSE_REASON =
            "Bàn chơi đã tự động giải tán do quá 5 phút không phát sinh hoạt động."
    }

    private val _serverError = MutableStateFlow<String?>(null)
    val serverError: StateFlow<String?> = _serverError.asStateFlow()

    private val _autoClosedReason = MutableStateFlow<String?>(null)
    val autoClosedReason: StateFlow<String?> = _autoClosedReason.asStateFlow()

    @Volatile
    private var running = false

    @Volatile
    private var lastPlayActivityMs: Long = System.currentTimeMillis()

    private fun markPlayActivity() {
        lastPlayActivityMs = System.currentTimeMillis()
    }

    suspend fun start(): Result<Int> {
        return runCatching {
            val socket = try {
                ServerSocket().apply {
                    reuseAddress = true
                    bind(InetSocketAddress(preferredPort))
                }
            } catch (_: Exception) {
                ServerSocket().apply {
                    reuseAddress = true
                    bind(InetSocketAddress(0))
                }
            }
            serverSocket = socket
            boundPort = socket.localPort
            hostIp = NetworkUtils.getLocalLanIpAddress()
            running = true
            markPlayActivity()

            stateMutex.withLock {
                engine.addPlayer(hostPlayerId, hostDisplayName, isHost = true)
                appendSystemMessageLocked("Phòng \"${config.roomName}\" đã tạo tại $hostIp:$boundPort.")
                broadcastSnapshotsLocked()
            }

            scope.launch { acceptClientsLoop(socket) }
            scope.launch { turnTimerLoop() }
            if (enableUdpDiscovery) {
                scope.launch { udpBeaconLoop() }
                scope.launch { udpProbeResponderLoop() }
            }
            boundPort
        }
    }

    suspend fun hostStartGame(): String? = stateMutex.withLock {
        val result = engine.startGame()
        if (!result.accepted) {
            return@withLock result.errorMessage
        }
        markPlayActivity()
        result.systemAnnouncement?.let { appendSystemMessageLocked(it) }
        broadcastSnapshotsLocked()
        null
    }

    suspend fun hostDealNextHand(): String? = stateMutex.withLock {
        val result = engine.dealNextHand()
        if (!result.accepted) return@withLock result.errorMessage
        markPlayActivity()
        result.systemAnnouncement?.let { appendSystemMessageLocked(it) }
        broadcastSnapshotsLocked()
        null
    }

    suspend fun hostResetMatch(): String? = stateMutex.withLock {
        val result = engine.resetMatch()
        if (!result.accepted) return@withLock result.errorMessage
        markPlayActivity()
        result.systemAnnouncement?.let { appendSystemMessageLocked(it) }
        broadcastSnapshotsLocked()
        null
    }

    suspend fun hostAction(
        action: PlayerActionType,
        raiseToAmount: Int? = null,
        cardCodes: List<String> = emptyList()
    ): String? =
        stateMutex.withLock {
            val result = engine.applyAction(hostPlayerId, action, raiseToAmount, cardCodes)
            if (!result.accepted) return@withLock result.errorMessage
            markPlayActivity()
            result.systemAnnouncement?.let { appendSystemMessageLocked(it) }
            broadcastSnapshotsLocked()
            null
        }

    suspend fun sendHostChat(rawText: String) {
        val clean = rawText.trim().take(240)
        if (clean.isEmpty()) return
        stateMutex.withLock {
            val name = engine.getPlayerName(hostPlayerId) ?: hostDisplayName
            appendAndBroadcastChatLocked(
                ChatMessage(
                    id = UUID.randomUUID().toString(),
                    senderId = hostPlayerId,
                    senderName = name,
                    text = clean,
                    timestampMs = System.currentTimeMillis(),
                    isSystem = false
                )
            )
        }
    }

    suspend fun sendHostVoice(mimeType: String, audioBase64: String, durationMs: Int) {
        if (audioBase64.length < 16 || audioBase64.length > 320_000) return
        val note = stateMutex.withLock {
            val name = engine.getPlayerName(hostPlayerId) ?: hostDisplayName
            VoiceNote(
                id = "v_${UUID.randomUUID().toString().replace("-", "").take(12)}",
                senderId = hostPlayerId,
                senderName = name,
                mimeType = mimeType,
                audioBase64 = audioBase64,
                durationMs = durationMs.coerceIn(200, 20_000),
                timestampMs = System.currentTimeMillis()
            )
        }
        val wire = ProtocolJson.encodeWire(
            WireMessage(type = LanConstants.TYPE_VOICE_MSG, voiceNote = note)
        )
        clients.values.forEach { peer -> peer.sendLine(wire) }
    }

    suspend fun hostAddChipsDirect(amount: Int): String? = stateMutex.withLock {
        val res = engine.hostAddChipsDirect(hostPlayerId, amount)
        if (!res.accepted) return@withLock res.errorMessage
        markPlayActivity()
        res.systemAnnouncement?.let { appendSystemMessageLocked(it) }
        broadcastSnapshotsLocked()
        null
    }

    suspend fun hostResolveChipRequest(requestId: String, approved: Boolean): String? =
        stateMutex.withLock {
            val decision = engine.resolveChipRequest(requestId, approved)
            if (!decision.accepted) return@withLock decision.errorMessage
            markPlayActivity()
            decision.systemAnnouncement?.let { appendSystemMessageLocked(it) }
            broadcastSnapshotsLocked()
            val req = decision.request
            if (req != null) {
                val noticeText = if (approved) {
                    "Chủ phòng đã đồng ý! Bạn được cộng +%,d chip.".format(req.amount)
                } else {
                    "Chủ phòng đã từ chối yêu cầu thêm %,d chip của bạn.".format(req.amount)
                }
                clients[req.playerId]?.sendLine(
                    ProtocolJson.encodeWire(
                        WireMessage(
                            type = LanConstants.TYPE_CHIP_NOTICE,
                            approved = approved,
                            amount = req.amount,
                            text = noticeText
                        )
                    )
                )
            }
            null
        }

    fun stop(closeReason: String = "Chủ phòng đã đóng bàn chơi.") {
        if (!running) return
        running = false
        val closeMsg = ProtocolJson.encodeWire(
            WireMessage(
                type = LanConstants.TYPE_ROOM_CLOSED,
                errorMessage = closeReason
            )
        )
        clients.values.forEach { peer ->
            peer.sendLine(closeMsg)
            peer.closeQuietly()
        }
        clients.clear()
        runCatching { serverSocket?.close() }
        runCatching { beaconSocket?.close() }
        scope.cancel()
    }

    private suspend fun acceptClientsLoop(server: ServerSocket) {
        while (running && scope.isActive) {
            val clientSocket = try {
                server.accept()
            } catch (_: Exception) {
                break
            }
            scope.launch { handleClientConnection(clientSocket) }
        }
    }

    private suspend fun handleClientConnection(socket: Socket) {
        var assignedPeer: ClientPeer? = null
        try {
            socket.tcpNoDelay = true
            val reader = BufferedReader(InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8))
            val writer = BufferedWriter(OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8))

            // First line MUST be JOIN_REQ
            socket.soTimeout = 10_000
            val firstLine = reader.readLine()
            val joinReq = firstLine?.let { ProtocolJson.decodeWire(it) }
            if (joinReq == null || joinReq.type != LanConstants.TYPE_JOIN_REQ) {
                sendReject(writer, LanConstants.ERR_INVALID_REQUEST, "Yêu cầu kết nối không hợp lệ.")
                socket.close()
                return
            }

            val clientId = "p_${UUID.randomUUID().toString().take(8)}"
            val joinOutcome = stateMutex.withLock {
                // Enforce room lock strictly before anything else
                if (engine.isLocked || engine.stage != GameStage.LOBBY) {
                    return@withLock Triple<Boolean, String?, String?>(
                        false,
                        LanConstants.ERR_ROOM_LOCKED,
                        "Phòng đã khóa vì ván đấu đang diễn ra."
                    )
                }
                if (config.hasPassword && (joinReq.password ?: "") != config.password) {
                    return@withLock Triple<Boolean, String?, String?>(
                        false,
                        LanConstants.ERR_WRONG_PASSWORD,
                        "Mật khẩu phòng không chính xác."
                    )
                }
                if (!engine.canJoin()) {
                    return@withLock Triple<Boolean, String?, String?>(
                        false,
                        LanConstants.ERR_ROOM_FULL,
                        "Phòng đã đầy (${config.maxPlayers}/${config.maxPlayers})."
                    )
                }

                val addRes = engine.addPlayer(clientId, joinReq.playerName.orEmpty(), isHost = false)
                if (!addRes.accepted) {
                    return@withLock Triple<Boolean, String?, String?>(
                        false,
                        LanConstants.ERR_ROOM_LOCKED,
                        addRes.errorMessage ?: "Không thể tham gia phòng."
                    )
                }

                val peer = ClientPeer(clientId, socket, writer)
                clients[clientId] = peer
                assignedPeer = peer

                val initialSnapshot = engine.buildSnapshotForPlayer(clientId, hostIp, boundPort)
                val joinOk = ProtocolJson.encodeWire(
                    WireMessage(
                        type = LanConstants.TYPE_JOIN_OK,
                        playerId = clientId,
                        snapshot = initialSnapshot,
                        chatHistory = chatHistory.toList()
                    )
                )
                peer.sendLine(joinOk)

                markPlayActivity()
                addRes.systemAnnouncement?.let { appendSystemMessageLocked(it) }
                broadcastSnapshotsLocked()
                Triple(true, null, null)
            }

            if (!joinOutcome.first) {
                sendReject(
                    writer,
                    joinOutcome.second ?: LanConstants.ERR_INVALID_REQUEST,
                    joinOutcome.third ?: "Không thể vào phòng."
                )
                socket.close()
                return
            }

            // Connected! Clear read timeout and process client messages
            socket.soTimeout = 0
            while (running && scope.isActive) {
                val line = reader.readLine() ?: break
                val msg = ProtocolJson.decodeWire(line) ?: continue
                handleClientMessage(clientId, msg)
            }
        } catch (_: Exception) {
            // Disconnected
        } finally {
            val peer = assignedPeer
            if (peer != null) {
                clients.remove(peer.playerId)
                peer.closeQuietly()
                if (running) {
                    stateMutex.withLock {
                        val res = engine.removeOrDisconnectPlayer(peer.playerId)
                        res.systemAnnouncement?.let { appendSystemMessageLocked(it) }
                        broadcastSnapshotsLocked()
                    }
                }
            } else {
                runCatching { socket.close() }
            }
        }
    }

    private suspend fun handleClientMessage(playerId: String, msg: WireMessage) {
        when (msg.type) {
            LanConstants.TYPE_ACTION -> {
                val actionType = msg.action?.let { name ->
                    PlayerActionType.entries.firstOrNull { it.name == name }
                } ?: return
                stateMutex.withLock {
                    val res = engine.applyAction(playerId, actionType, msg.amount, msg.cards.orEmpty())
                    if (res.accepted) {
                        markPlayActivity()
                        res.systemAnnouncement?.let { appendSystemMessageLocked(it) }
                        broadcastSnapshotsLocked()
                    } else if (!res.errorMessage.isNullOrBlank()) {
                        clients[playerId]?.sendLine(
                            ProtocolJson.encodeWire(
                                WireMessage(
                                    type = LanConstants.TYPE_CHIP_NOTICE,
                                    approved = false,
                                    text = res.errorMessage
                                )
                            )
                        )
                    }
                }
            }

            LanConstants.TYPE_CHAT_SEND -> {
                val clean = msg.text?.trim()?.take(240).orEmpty()
                if (clean.isEmpty()) return
                stateMutex.withLock {
                    val senderName = engine.getPlayerName(playerId) ?: "Người chơi"
                    appendAndBroadcastChatLocked(
                        ChatMessage(
                            id = UUID.randomUUID().toString(),
                            senderId = playerId,
                            senderName = senderName,
                            text = clean,
                            timestampMs = System.currentTimeMillis(),
                            isSystem = false
                        )
                    )
                }
            }

            LanConstants.TYPE_VOICE_SEND -> {
                val incoming = msg.voiceNote ?: return
                if (incoming.audioBase64.length < 16 || incoming.audioBase64.length > 320_000) return
                val note = stateMutex.withLock {
                    val senderName = engine.getPlayerName(playerId) ?: "Người chơi"
                    VoiceNote(
                        id = "v_${UUID.randomUUID().toString().replace("-", "").take(12)}",
                        senderId = playerId,
                        senderName = senderName,
                        mimeType = incoming.mimeType.ifBlank { "audio/mp4" },
                        audioBase64 = incoming.audioBase64,
                        durationMs = incoming.durationMs.coerceIn(200, 20_000),
                        timestampMs = System.currentTimeMillis()
                    )
                }
                _incomingVoiceNote.tryEmit(note)
                val wire = ProtocolJson.encodeWire(
                    WireMessage(type = LanConstants.TYPE_VOICE_MSG, voiceNote = note)
                )
                clients.values.forEach { peer ->
                    if (peer.playerId != playerId) {
                        peer.sendLine(wire)
                    }
                }
            }

            LanConstants.TYPE_CHIP_REQ -> {
                val amount = msg.amount ?: return
                val note = msg.text.orEmpty()
                stateMutex.withLock {
                    val res = engine.submitChipRequest(playerId, amount, note)
                    if (res.accepted) {
                        markPlayActivity()
                        res.systemAnnouncement?.let { appendSystemMessageLocked(it) }
                        broadcastSnapshotsLocked()
                    } else {
                        clients[playerId]?.sendLine(
                            ProtocolJson.encodeWire(
                                WireMessage(
                                    type = LanConstants.TYPE_CHIP_NOTICE,
                                    approved = false,
                                    text = res.errorMessage ?: "Yêu cầu thêm chip không hợp lệ."
                                )
                            )
                        )
                    }
                }
            }

            LanConstants.TYPE_PING -> {
                clients[playerId]?.sendLine(
                    ProtocolJson.encodeWire(WireMessage(type = LanConstants.TYPE_PONG))
                )
            }
        }
    }

    private suspend fun turnTimerLoop() {
        while (running && scope.isActive) {
            delay(1_000L)
            if (System.currentTimeMillis() - lastPlayActivityMs >= ROOM_INACTIVITY_TIMEOUT_MS) {
                _autoClosedReason.value = INACTIVITY_CLOSE_REASON
                stop(INACTIVITY_CLOSE_REASON)
                return
            }
            stateMutex.withLock {
                if (engine.isActivePlayStage()) {
                    val tickRes = engine.onTimerTick()
                    tickRes?.systemAnnouncement?.let { appendSystemMessageLocked(it) }
                    broadcastSnapshotsLocked()
                }
            }
        }
    }

    private suspend fun udpBeaconLoop() {
        val socket = runCatching {
            DatagramSocket().apply { broadcast = true }
        }.getOrNull() ?: return
        beaconSocket = socket

        try {
            while (running && scope.isActive) {
                val payloadBytes = buildBeaconPayload()
                val targets = NetworkUtils.getBroadcastAddresses()
                for (addr in targets) {
                    runCatching {
                        val packet = DatagramPacket(
                            payloadBytes,
                            payloadBytes.size,
                            addr,
                            LanConstants.DISCOVERY_UDP_PORT
                        )
                        socket.send(packet)
                    }
                }
                delay(1_200L)
            }
        } finally {
            runCatching { socket.close() }
        }
    }

    private suspend fun udpProbeResponderLoop() {
        val responder = runCatching {
            DatagramSocket(null).apply {
                reuseAddress = true
                broadcast = true
                bind(InetSocketAddress(LanConstants.DISCOVERY_UDP_PORT))
            }
        }.getOrNull() ?: return

        val buffer = ByteArray(2048)
        try {
            while (running && scope.isActive) {
                val incoming = DatagramPacket(buffer, buffer.size)
                try {
                    responder.receive(incoming)
                } catch (_: Exception) {
                    break
                }
                val text = String(incoming.data, 0, incoming.length, StandardCharsets.UTF_8)
                val parsed = ProtocolJson.decodeDiscovery(text) ?: continue
                if (parsed.magic == LanConstants.PROTOCOL_MAGIC && parsed.kind == "PROBE") {
                    val replyBytes = buildBeaconPayload()
                    runCatching {
                        val reply = DatagramPacket(
                            replyBytes,
                            replyBytes.size,
                            incoming.address,
                            incoming.port
                        )
                        responder.send(reply)
                    }
                }
            }
        } finally {
            runCatching { responder.close() }
        }
    }

    private suspend fun buildBeaconPayload(): ByteArray {
        val packet = stateMutex.withLock {
            DiscoveryPacket(
                magic = LanConstants.PROTOCOL_MAGIC,
                kind = "BEACON",
                roomId = roomId,
                roomName = config.roomName,
                hostName = engine.getPlayerName(hostPlayerId) ?: hostDisplayName,
                tcpPort = boundPort,
                playerCount = engine.playerCount(),
                maxPlayers = config.effectiveMaxPlayers,
                startingChips = config.startingChips,
                turnTimeoutSeconds = config.turnTimeoutSeconds,
                hasPassword = config.hasPassword,
                isLocked = engine.isLocked,
                gameType = config.gameType.name,
                samBetPerCard = config.samBetPerCard
            )
        }
        return ProtocolJson.encodeDiscovery(packet).toByteArray(StandardCharsets.UTF_8)
    }

    private fun sendReject(writer: BufferedWriter, code: String, reason: String) {
        runCatching {
            val line = ProtocolJson.encodeWire(
                WireMessage(
                    type = LanConstants.TYPE_JOIN_ERR,
                    errorCode = code,
                    errorMessage = reason
                )
            )
            writer.write(line)
            writer.newLine()
            writer.flush()
        }
    }

    private fun appendSystemMessageLocked(text: String) {
        val msg = ChatMessage(
            id = UUID.randomUUID().toString(),
            senderId = "system",
            senderName = "Bàn chơi",
            text = text,
            timestampMs = System.currentTimeMillis(),
            isSystem = true
        )
        appendAndBroadcastChatLocked(msg)
    }

    private fun appendAndBroadcastChatLocked(msg: ChatMessage) {
        chatHistory.add(msg)
        if (chatHistory.size > 150) {
            chatHistory.removeAt(0)
        }
        _chatMessages.value = chatHistory.toList()
        val encoded = ProtocolJson.encodeWire(
            WireMessage(type = LanConstants.TYPE_CHAT_MSG, chatMessage = msg)
        )
        clients.values.forEach { it.sendLine(encoded) }
    }

    private fun broadcastSnapshotsLocked() {
        val currentHostIp = NetworkUtils.getLocalLanIpAddress().also { hostIp = it }
        _hostSnapshot.value = engine.buildSnapshotForPlayer(hostPlayerId, currentHostIp, boundPort)
        clients.forEach { (playerId, peer) ->
            val snap = engine.buildSnapshotForPlayer(playerId, currentHostIp, boundPort)
            val encoded = ProtocolJson.encodeWire(
                WireMessage(type = LanConstants.TYPE_STATE_SYNC, snapshot = snap)
            )
            peer.sendLine(encoded)
        }
    }
}

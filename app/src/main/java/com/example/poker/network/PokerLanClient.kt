package com.example.poker.network

import com.example.poker.model.ChatMessage
import com.example.poker.model.PlayerActionType
import com.example.poker.model.TableSnapshot
import com.example.poker.model.VoiceNote
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.charset.StandardCharsets

sealed interface JoinRoomResult {
    data class Success(val playerId: String) : JoinRoomResult
    data class Failure(val message: String, val code: String? = null) : JoinRoomResult
}

class PokerLanClient {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val writeLock = Any()

    private var socket: Socket? = null
    private var writer: BufferedWriter? = null

    @Volatile
    private var connected = false

    private val _snapshot = MutableStateFlow<TableSnapshot?>(null)
    val snapshot: StateFlow<TableSnapshot?> = _snapshot.asStateFlow()

    private val _chatMessages = MutableStateFlow<List<ChatMessage>>(emptyList())
    val chatMessages: StateFlow<List<ChatMessage>> = _chatMessages.asStateFlow()

    private val _disconnectReason = MutableStateFlow<String?>(null)
    val disconnectReason: StateFlow<String?> = _disconnectReason.asStateFlow()

    private val _noticeMessage = MutableStateFlow<String?>(null)
    val noticeMessage: StateFlow<String?> = _noticeMessage.asStateFlow()

    private val _incomingVoiceNote = MutableSharedFlow<VoiceNote>(extraBufferCapacity = 16)
    val incomingVoiceNote: SharedFlow<VoiceNote> = _incomingVoiceNote.asSharedFlow()

    fun clearNotice() {
        _noticeMessage.value = null
    }

    suspend fun connect(
        hostIp: String,
        port: Int,
        playerName: String,
        password: String
    ): JoinRoomResult = withContext(Dispatchers.IO) {
        try {
            val s = Socket()
            s.tcpNoDelay = true
            s.connect(InetSocketAddress(hostIp.trim(), port), 5_000)
            s.soTimeout = 6_000

            val reader = BufferedReader(InputStreamReader(s.getInputStream(), StandardCharsets.UTF_8))
            val out = BufferedWriter(OutputStreamWriter(s.getOutputStream(), StandardCharsets.UTF_8))

            val joinReq = ProtocolJson.encodeWire(
                WireMessage(
                    type = LanConstants.TYPE_JOIN_REQ,
                    playerName = playerName.trim(),
                    password = password
                )
            )
            out.write(joinReq)
            out.newLine()
            out.flush()

            val responseLine = reader.readLine()
            val response = responseLine?.let { ProtocolJson.decodeWire(it) }
            if (response == null) {
                runCatching { s.close() }
                return@withContext JoinRoomResult.Failure("Máy chủ không phản hồi.")
            }

            if (response.type == LanConstants.TYPE_JOIN_ERR) {
                runCatching { s.close() }
                return@withContext JoinRoomResult.Failure(
                    message = response.errorMessage ?: "Không thể tham gia phòng.",
                    code = response.errorCode
                )
            }

            if (response.type != LanConstants.TYPE_JOIN_OK || response.playerId == null) {
                runCatching { s.close() }
                return@withContext JoinRoomResult.Failure("Phản hồi máy chủ không hợp lệ.")
            }

            s.soTimeout = 0
            socket = s
            writer = out
            connected = true
            _disconnectReason.value = null
            _snapshot.value = response.snapshot
            _chatMessages.value = response.chatHistory.orEmpty()

            scope.launch { readLoop(reader) }
            JoinRoomResult.Success(response.playerId)
        } catch (e: Exception) {
            JoinRoomResult.Failure("Không thể kết nối tới $hostIp:$port (${e.message ?: "lỗi mạng"}). Hãy kiểm tra cùng mạng Wi-Fi.")
        }
    }

    fun sendAction(
        action: PlayerActionType,
        raiseToAmount: Int? = null,
        cardCodes: List<String> = emptyList()
    ) {
        scope.launch {
            sendWire(
                WireMessage(
                    type = LanConstants.TYPE_ACTION,
                    action = action.name,
                    amount = raiseToAmount,
                    cards = cardCodes.ifEmpty { null }
                )
            )
        }
    }

    fun sendChat(text: String) {
        val clean = text.trim().take(240)
        if (clean.isEmpty()) return
        scope.launch {
            sendWire(
                WireMessage(
                    type = LanConstants.TYPE_CHAT_SEND,
                    text = clean
                )
            )
        }
    }

    fun sendVoice(mimeType: String, audioBase64: String, durationMs: Int) {
        if (audioBase64.length < 16 || audioBase64.length > 320_000) return
        scope.launch {
            sendWire(
                WireMessage(
                    type = LanConstants.TYPE_VOICE_SEND,
                    voiceNote = VoiceNote(
                        id = "",
                        senderId = "",
                        senderName = "",
                        mimeType = mimeType,
                        audioBase64 = audioBase64,
                        durationMs = durationMs.coerceIn(200, 20_000),
                        timestampMs = System.currentTimeMillis()
                    )
                )
            )
        }
    }

    fun sendChipRequest(amount: Int, note: String = "") {
        if (amount < 10) return
        scope.launch {
            sendWire(
                WireMessage(
                    type = LanConstants.TYPE_CHIP_REQ,
                    amount = amount,
                    text = note.trim().take(80)
                )
            )
        }
    }

    fun disconnect() {
        connected = false
        runCatching { socket?.close() }
        socket = null
        writer = null
        scope.cancel()
    }

    private fun sendWire(message: WireMessage) {
        if (!connected) return
        val encoded = ProtocolJson.encodeWire(message)
        synchronized(writeLock) {
            runCatching {
                writer?.write(encoded)
                writer?.newLine()
                writer?.flush()
            }
        }
    }

    private fun readLoop(reader: BufferedReader) {
        var closedReason: String? = null
        try {
            while (connected && scope.isActive) {
                val line = reader.readLine() ?: break
                val msg = ProtocolJson.decodeWire(line) ?: continue
                when (msg.type) {
                    LanConstants.TYPE_STATE_SYNC -> {
                        msg.snapshot?.let { _snapshot.value = it }
                    }

                    LanConstants.TYPE_CHAT_MSG -> {
                        msg.chatMessage?.let { chat ->
                            val updated = (_chatMessages.value + chat).takeLast(150)
                            _chatMessages.value = updated
                        }
                    }

                    LanConstants.TYPE_VOICE_MSG -> {
                        msg.voiceNote?.let { _incomingVoiceNote.tryEmit(it) }
                    }

                    LanConstants.TYPE_CHIP_NOTICE -> {
                        msg.text?.let { _noticeMessage.value = it }
                    }

                    LanConstants.TYPE_ROOM_CLOSED -> {
                        closedReason = msg.errorMessage ?: "Chủ phòng đã đóng bàn chơi."
                        break
                    }
                }
            }
        } catch (_: Exception) {
            // Stream closed
        } finally {
            if (connected) {
                connected = false
                _disconnectReason.value = closedReason ?: "Đã mất kết nối với máy chủ phòng."
            }
            runCatching { socket?.close() }
        }
    }
}

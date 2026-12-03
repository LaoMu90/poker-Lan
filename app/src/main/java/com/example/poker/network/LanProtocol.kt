package com.example.poker.network

import com.example.poker.model.ChatMessage
import com.example.poker.model.TableSnapshot
import com.example.poker.model.VoiceNote
import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory

object LanConstants {
    const val DEFAULT_TCP_PORT = 38472
    const val DISCOVERY_UDP_PORT = 38471
    const val PROTOCOL_MAGIC = "LAN_POKER_V1"

    const val TYPE_JOIN_REQ = "JOIN_REQ"
    const val TYPE_JOIN_OK = "JOIN_OK"
    const val TYPE_JOIN_ERR = "JOIN_ERR"
    const val TYPE_STATE_SYNC = "STATE_SYNC"
    const val TYPE_ACTION = "ACTION"
    const val TYPE_CHAT_SEND = "CHAT_SEND"
    const val TYPE_CHAT_MSG = "CHAT_MSG"
    const val TYPE_VOICE_SEND = "VOICE_SEND"
    const val TYPE_VOICE_MSG = "VOICE_MSG"
    const val TYPE_CHIP_REQ = "CHIP_REQ"
    const val TYPE_CHIP_NOTICE = "CHIP_NOTICE"
    const val TYPE_ROOM_CLOSED = "ROOM_CLOSED"
    const val TYPE_PING = "PING"
    const val TYPE_PONG = "PONG"

    const val ERR_ROOM_LOCKED = "ROOM_LOCKED"
    const val ERR_WRONG_PASSWORD = "WRONG_PASSWORD"
    const val ERR_ROOM_FULL = "ROOM_FULL"
    const val ERR_INVALID_REQUEST = "INVALID_REQUEST"
}

@JsonClass(generateAdapter = true)
data class WireMessage(
    val type: String,
    val playerId: String? = null,
    val playerName: String? = null,
    val password: String? = null,
    val action: String? = null,
    val amount: Int? = null,
    val cards: List<String>? = null,
    val text: String? = null,
    val approved: Boolean? = null,
    val errorCode: String? = null,
    val errorMessage: String? = null,
    val snapshot: TableSnapshot? = null,
    val chatMessage: ChatMessage? = null,
    val chatHistory: List<ChatMessage>? = null,
    val voiceNote: VoiceNote? = null
)

@JsonClass(generateAdapter = true)
data class DiscoveryPacket(
    val magic: String = LanConstants.PROTOCOL_MAGIC,
    val kind: String, // "BEACON" or "PROBE"
    val roomId: String = "",
    val roomName: String = "",
    val hostName: String = "",
    val tcpPort: Int = LanConstants.DEFAULT_TCP_PORT,
    val playerCount: Int = 0,
    val maxPlayers: Int = 8,
    val startingChips: Int = 2000,
    val turnTimeoutSeconds: Int = 30,
    val hasPassword: Boolean = false,
    val isLocked: Boolean = false,
    val gameType: String = "POKER",
    val samBetPerCard: Int = 50
)

object ProtocolJson {
    private val moshi: Moshi = Moshi.Builder()
        .addLast(KotlinJsonAdapterFactory())
        .build()

    private val wireAdapter = moshi.adapter(WireMessage::class.java)
    private val discoveryAdapter = moshi.adapter(DiscoveryPacket::class.java)

    fun encodeWire(message: WireMessage): String = wireAdapter.toJson(message)

    fun decodeWire(json: String): WireMessage? = runCatching {
        wireAdapter.fromJson(json)
    }.getOrNull()

    fun encodeDiscovery(packet: DiscoveryPacket): String = discoveryAdapter.toJson(packet)

    fun decodeDiscovery(json: String): DiscoveryPacket? = runCatching {
        discoveryAdapter.fromJson(json)
    }.getOrNull()
}

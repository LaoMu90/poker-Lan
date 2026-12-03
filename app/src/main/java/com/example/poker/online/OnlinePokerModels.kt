package com.example.poker.online

import com.example.poker.model.GameType
import com.example.poker.model.TableSnapshot
import java.security.MessageDigest
import java.security.SecureRandom

data class OnlineRoomListing(
    val roomId: String,
    val roomName: String,
    val hostName: String,
    val hostUid: String,
    val playerCount: Int,
    val maxPlayers: Int,
    val startingChips: Int,
    val turnTimeoutSeconds: Int,
    val passwordRequired: Boolean,
    val locked: Boolean,
    val status: String,
    val createdAtMs: Long,
    val updatedAtMs: Long = createdAtMs,
    val gameType: String = GameType.POKER.name,
    val samBetPerCard: Int = 50
) {
    val resolvedGameType: GameType get() = GameType.fromName(gameType)
}

data class OnlineRoomDocument(
    val roomId: String,
    val hostUid: String,
    val hostName: String,
    val passwordRequired: Boolean,
    val passwordHash: String,
    val status: String,
    val memberUids: List<String>,
    val snapshot: TableSnapshot,
    val updatedAtMs: Long = 0L
)

data class OnlineCommand(
    val id: String,
    val roomId: String,
    val hostUid: String,
    val senderUid: String,
    val senderName: String,
    val commandType: String,
    val passwordHash: String,
    val actionName: String,
    val amount: Int,
    val note: String,
    val status: String,
    val responseMessage: String,
    val createdAtMs: Long
)

data class OnlinePrivateHand(
    val roomId: String,
    val playerUid: String,
    val handNumber: Int,
    val cards: List<String>
)

object OnlineCryptoUtils {
    private val roomCodeAlphabet = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
    private val secureRandom = SecureRandom()

    fun sha256Hex(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        val digest = MessageDigest.getInstance("SHA-256").digest(trimmed.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun generateRoomCode(length: Int = 6): String {
        return buildString(length) {
            repeat(length) {
                append(roomCodeAlphabet[secureRandom.nextInt(roomCodeAlphabet.length)])
            }
        }
    }
}

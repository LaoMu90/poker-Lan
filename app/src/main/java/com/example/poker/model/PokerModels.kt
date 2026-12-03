package com.example.poker.model

import com.squareup.moshi.JsonClass

enum class Suit(val code: String, val symbol: String, val isRed: Boolean) {
    SPADES("S", "♠", false),
    HEARTS("H", "♥", true),
    DIAMONDS("D", "♦", true),
    CLUBS("C", "♣", false);

    companion object {
        fun fromCode(code: String): Suit = entries.first { it.code == code }
    }
}

enum class Rank(val value: Int, val code: String, val display: String) {
    TWO(2, "2", "2"),
    THREE(3, "3", "3"),
    FOUR(4, "4", "4"),
    FIVE(5, "5", "5"),
    SIX(6, "6", "6"),
    SEVEN(7, "7", "7"),
    EIGHT(8, "8", "8"),
    NINE(9, "9", "9"),
    TEN(10, "T", "10"),
    JACK(11, "J", "J"),
    QUEEN(12, "Q", "Q"),
    KING(13, "K", "K"),
    ACE(14, "A", "A");

    companion object {
        fun fromCode(code: String): Rank = entries.first { it.code == code }
    }
}

data class Card(
    val rank: Rank,
    val suit: Suit
) {
    val wireCode: String get() = "${rank.code}${suit.code}"

    override fun toString(): String = "${rank.display}${suit.symbol}"

    companion object {
        fun fromWireCode(code: String): Card {
            require(code.length == 2) { "Invalid card code: $code" }
            val rank = Rank.fromCode(code.substring(0, 1))
            val suit = Suit.fromCode(code.substring(1, 2))
            return Card(rank, suit)
        }
    }
}

enum class HandCategory(val rankValue: Int, val viName: String) {
    HIGH_CARD(0, "Mậu thầu"),
    ONE_PAIR(1, "Một đôi"),
    TWO_PAIR(2, "Hai đôi"),
    THREE_OF_A_KIND(3, "Sám cô"),
    STRAIGHT(4, "Sảnh"),
    FLUSH(5, "Thùng"),
    FULL_HOUSE(6, "Cù lũ"),
    FOUR_OF_A_KIND(7, "Tứ quý"),
    STRAIGHT_FLUSH(8, "Thùng phá sảnh"),
    ROYAL_FLUSH(9, "Thùng phá sảnh lớn")
}

enum class GameType(val viName: String, val shortBadge: String, val maxPlayersDefault: Int) {
    POKER("Texas Hold'em Poker", "POKER", 8),
    SAM_LOC("Sâm Lốc", "SÂM LỐC", 5);

    companion object {
        fun fromName(name: String?): GameType =
            entries.firstOrNull { it.name == name } ?: POKER
    }
}

enum class GameStage(val viLabel: String) {
    LOBBY("Phòng chờ"),
    PREFLOP("Pre-Flop"),
    FLOP("Flop"),
    TURN("Turn"),
    RIVER("River"),
    SAM_PLAYING("Đang đánh Sâm"),
    SHOWDOWN("Lật bài"),
    MATCH_OVER("Kết thúc trận")
}

enum class PlayerActionType {
    FOLD,
    CHECK,
    CALL,
    BET,
    RAISE,
    ALL_IN,
    SAM_PLAY,
    SAM_PASS,
    SAM_BAO_SAM
}

data class RoomConfig(
    val roomName: String,
    val password: String,
    val startingChips: Int,
    val turnTimeoutSeconds: Int,
    val maxPlayers: Int = 8,
    val gameType: GameType = GameType.POKER,
    val samBetPerCard: Int = 50
) {
    val hasPassword: Boolean get() = password.isNotBlank()
    val effectiveMaxPlayers: Int
        get() = if (gameType == GameType.SAM_LOC) maxPlayers.coerceIn(2, 5) else maxPlayers.coerceIn(2, 8)
    val smallBlind: Int
        get() = if (gameType == GameType.SAM_LOC) {
            samBetPerCard.coerceIn(1, 100_000)
        } else {
            (startingChips / 100).coerceAtLeast(5)
        }
    val bigBlind: Int get() = (smallBlind * 2).coerceIn(2, 200_000)
}

data class DiscoveredRoom(
    val roomId: String,
    val roomName: String,
    val hostName: String,
    val hostIp: String,
    val port: Int,
    val playerCount: Int,
    val maxPlayers: Int,
    val startingChips: Int,
    val turnTimeoutSeconds: Int,
    val hasPassword: Boolean,
    val isLocked: Boolean,
    val lastSeenMs: Long,
    val gameType: String = GameType.POKER.name,
    val samBetPerCard: Int = 50
) {
    val resolvedGameType: GameType get() = GameType.fromName(gameType)
}

@JsonClass(generateAdapter = true)
data class ChatMessage(
    val id: String,
    val senderId: String,
    val senderName: String,
    val text: String,
    val timestampMs: Long,
    val isSystem: Boolean = false
)

@JsonClass(generateAdapter = true)
data class PlayerView(
    val id: String,
    val name: String,
    val seatIndex: Int,
    val chips: Int,
    val currentBet: Int,
    val totalHandContribution: Int,
    val isHost: Boolean,
    val isConnected: Boolean,
    val isFolded: Boolean,
    val isAllIn: Boolean,
    val isEliminated: Boolean,
    val isDealer: Boolean,
    val isSmallBlind: Boolean,
    val isBigBlind: Boolean,
    val hasHoleCards: Boolean,
    val visibleCards: List<String>,
    val lastActionLabel: String,
    val winningHandLabel: String,
    val wonAmount: Int,
    val cardCount: Int = 0,
    val hasPassed: Boolean = false
)

@JsonClass(generateAdapter = true)
data class ChipRequest(
    val id: String,
    val playerId: String,
    val playerName: String,
    val amount: Int,
    val currentChips: Int,
    val note: String = "",
    val createdAtMs: Long = 0L
)

@JsonClass(generateAdapter = true)
data class VoiceNote(
    val id: String,
    val senderId: String,
    val senderName: String,
    val mimeType: String,
    val audioBase64: String,
    val durationMs: Int,
    val timestampMs: Long
)

@JsonClass(generateAdapter = true)
data class WinnerInfo(
    val playerId: String,
    val playerName: String,
    val amountWon: Int,
    val handLabel: String
)

@JsonClass(generateAdapter = true)
data class TableSnapshot(
    val roomId: String,
    val roomName: String,
    val hasPassword: Boolean,
    val isLocked: Boolean,
    val hostIp: String,
    val hostPort: Int,
    val startingChips: Int,
    val smallBlind: Int,
    val bigBlind: Int,
    val turnTimeoutSeconds: Int,
    val maxPlayers: Int,
    val stage: String,
    val handNumber: Int,
    val pot: Int,
    val currentBet: Int,
    val minRaiseIncrement: Int,
    val communityCards: List<String>,
    val activePlayerId: String?,
    val turnRemainingSeconds: Int,
    val players: List<PlayerView>,
    val winnerIds: List<String>,
    val handWinners: List<WinnerInfo> = emptyList(),
    val winningSummary: String,
    val lastEventBanner: String,
    val pendingChipRequests: List<ChipRequest> = emptyList(),
    val selfPlayerId: String,
    val gameType: String = GameType.POKER.name,
    val samBetPerCard: Int = 50,
    val samLastPlayPlayerId: String? = null,
    val samLastPlayPlayerName: String = "",
    val samLastPlayLabel: String = "",
    val samBaoSamPlayerId: String? = null,
    val samCanBaoSam: Boolean = false
) {
    val resolvedGameType: GameType
        get() = GameType.fromName(gameType)

    val isSamLoc: Boolean
        get() = resolvedGameType == GameType.SAM_LOC

    val gameStage: GameStage
        get() = GameStage.entries.firstOrNull { it.name == stage } ?: GameStage.LOBBY

    val selfPlayer: PlayerView?
        get() = players.firstOrNull { it.id == selfPlayerId }

    val isMyTurn: Boolean
        get() = activePlayerId != null && activePlayerId == selfPlayerId &&
            gameStage in listOf(
                GameStage.PREFLOP,
                GameStage.FLOP,
                GameStage.TURN,
                GameStage.RIVER,
                GameStage.SAM_PLAYING
            )

    val canDealNextAfterMatchOver: Boolean
        get() = players.count { it.chips > 0 && it.isConnected } >= 2
}

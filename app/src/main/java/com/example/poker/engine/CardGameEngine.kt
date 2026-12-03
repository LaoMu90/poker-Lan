package com.example.poker.engine

import com.example.poker.model.GameStage
import com.example.poker.model.GameType
import com.example.poker.model.PlayerActionType
import com.example.poker.model.RoomConfig
import com.example.poker.model.TableSnapshot
import java.security.SecureRandom
import kotlin.random.Random
import kotlin.random.asKotlinRandom

interface CardGameEngine {
    val roomId: String
    val config: RoomConfig
    val isLocked: Boolean
    val stage: GameStage
    val handNumber: Int

    fun playerCount(): Int
    fun hasPlayer(playerId: String): Boolean
    fun getPlayerName(playerId: String): String?
    fun isPlayerHost(playerId: String): Boolean
    fun getMemberIds(): List<String>
    fun getPlayerHoleCardCodes(playerId: String): List<String>
    fun canJoin(): Boolean
    fun isActivePlayStage(): Boolean

    fun addPlayer(id: String, rawName: String, isHost: Boolean): EngineActionResult
    fun removeOrDisconnectPlayer(playerId: String): EngineActionResult

    fun startGame(): EngineActionResult
    fun dealNextHand(): EngineActionResult
    fun resetMatch(): EngineActionResult

    fun applyAction(
        playerId: String,
        action: PlayerActionType,
        raiseToAmount: Int? = null,
        cardCodes: List<String> = emptyList(),
        forceDisconnected: Boolean = false
    ): EngineActionResult

    fun onTimerTick(): EngineActionResult?

    fun submitChipRequest(playerId: String, amount: Int, note: String = ""): EngineActionResult
    fun hostAddChipsDirect(hostId: String, amount: Int): EngineActionResult
    fun resolveChipRequest(requestId: String, approved: Boolean): ChipDecisionResult

    fun buildSnapshotForPlayer(viewerId: String, hostIp: String, hostPort: Int): TableSnapshot
    fun buildPublicSnapshot(hostIp: String, hostPort: Int): TableSnapshot
}

fun createCardGameEngine(
    roomId: String,
    config: RoomConfig,
    random: Random = SecureRandom().asKotlinRandom()
): CardGameEngine {
    return when (config.gameType) {
        GameType.SAM_LOC -> SamLocGameEngine(roomId = roomId, config = config, random = random)
        GameType.POKER -> PokerGameEngine(roomId = roomId, config = config, random = random)
    }
}

package com.example.poker.engine

import com.example.poker.model.Card
import com.example.poker.model.ChipRequest
import com.example.poker.model.GameStage
import com.example.poker.model.GameType
import com.example.poker.model.PlayerActionType
import com.example.poker.model.PlayerView
import com.example.poker.model.Rank
import com.example.poker.model.RoomConfig
import com.example.poker.model.Suit
import com.example.poker.model.TableSnapshot
import com.example.poker.model.WinnerInfo
import java.security.SecureRandom
import java.util.UUID
import kotlin.random.Random
import kotlin.random.asKotlinRandom

class SamLocGameEngine(
    override val roomId: String,
    override val config: RoomConfig,
    private val random: Random = SecureRandom().asKotlinRandom()
) : CardGameEngine {

    private data class InternalPlayer(
        val id: String,
        val name: String,
        val seatIndex: Int,
        val isHost: Boolean,
        var isConnected: Boolean = true,
        var chips: Int,
        var isEliminated: Boolean = false,
        var hasPassed: Boolean = false,
        val hand: MutableList<Card> = mutableListOf(),
        var lastActionLabel: String = "",
        var winningHandLabel: String = "",
        var wonAmount: Int = 0
    )

    private val players = mutableListOf<InternalPlayer>()
    private val maxSeats: Int = config.effectiveMaxPlayers
    private val betPerCard: Int = config.samBetPerCard.coerceIn(1, 100_000)

    override var isLocked: Boolean = false
        private set

    override var stage: GameStage = GameStage.LOBBY
        private set

    override var handNumber: Int = 0
        private set

    private var activePlayerId: String? = null
    private var turnRemainingSeconds: Int = config.turnTimeoutSeconds
    private var tableCombo: SamCombo? = null
    private var lastPlayPlayerId: String? = null
    private var lastPlayPlayerName: String = ""
    private var lastWinnerPlayerId: String? = null
    private var baoSamPlayerId: String? = null
    private var anyCardPlayedInHand: Boolean = false

    private var winnerIds: List<String> = emptyList()
    private var handWinners: List<WinnerInfo> = emptyList()
    private var winningSummary: String = ""
    private var lastEventBanner: String = "Đang chờ người chơi tham gia bàn Sâm Lốc..."
    private val pendingChipRequests = mutableListOf<ChipRequest>()

    override fun playerCount(): Int = players.size

    override fun hasPlayer(playerId: String): Boolean = players.any { it.id == playerId }

    override fun getPlayerName(playerId: String): String? = players.firstOrNull { it.id == playerId }?.name

    override fun isPlayerHost(playerId: String): Boolean = players.firstOrNull { it.id == playerId }?.isHost == true

    override fun getMemberIds(): List<String> = players.map { it.id }

    override fun getPlayerHoleCardCodes(playerId: String): List<String> =
        players.firstOrNull { it.id == playerId }?.hand?.map { it.wireCode } ?: emptyList()

    override fun canJoin(): Boolean = !isLocked && stage == GameStage.LOBBY && players.size < maxSeats

    override fun isActivePlayStage(): Boolean = stage == GameStage.SAM_PLAYING

    override fun addPlayer(id: String, rawName: String, isHost: Boolean): EngineActionResult {
        if (isLocked || stage != GameStage.LOBBY) {
            return EngineActionResult(
                accepted = false,
                errorMessage = "Phòng đã khóa vì ván Sâm Lốc đang diễn ra."
            )
        }
        if (players.size >= maxSeats) {
            return EngineActionResult(
                accepted = false,
                errorMessage = "Bàn Sâm Lốc đã đủ $maxSeats người chơi."
            )
        }
        val cleanBase = rawName.trim().take(20).ifEmpty { "Người chơi" }
        var finalName = cleanBase
        var suffix = 2
        while (players.any { it.name.equals(finalName, ignoreCase = true) }) {
            finalName = "${cleanBase.take(16)} #$suffix"
            suffix++
        }
        val usedSeats = players.map { it.seatIndex }.toSet()
        val seatIndex = (0 until maxSeats).first { it !in usedSeats }
        players.add(
            InternalPlayer(
                id = id,
                name = finalName,
                seatIndex = seatIndex,
                isHost = isHost,
                chips = config.startingChips
            )
        )
        players.sortBy { it.seatIndex }
        lastEventBanner = "$finalName đã vào bàn Sâm Lốc."
        return EngineActionResult(
            accepted = true,
            systemAnnouncement = "$finalName đã tham gia bàn Sâm Lốc."
        )
    }

    override fun removeOrDisconnectPlayer(playerId: String): EngineActionResult {
        val player = players.firstOrNull { it.id == playerId }
            ?: return EngineActionResult(accepted = false)

        if (stage == GameStage.LOBBY) {
            players.remove(player)
            lastEventBanner = "${player.name} đã rời phòng."
            return EngineActionResult(
                accepted = true,
                systemAnnouncement = "${player.name} đã rời phòng chờ."
            )
        }

        player.isConnected = false
        val name = player.name
        if (stage == GameStage.SAM_PLAYING) {
            val remainingConnected = players.filter { it.isConnected && !it.isEliminated }
            if (remainingConnected.size <= 1) {
                val winner = remainingConnected.firstOrNull()
                if (winner != null) {
                    settleNormalWin(winner, customReason = "Thắng do đối thủ rời bàn")
                } else {
                    stage = GameStage.MATCH_OVER
                    activePlayerId = null
                }
                return EngineActionResult(
                    accepted = true,
                    systemAnnouncement = "$name đã mất kết nối."
                )
            }
            if (activePlayerId == playerId) {
                autoPlayOrPass(player, reasonLabel = "Mất kết nối")
            } else {
                player.hasPassed = true
            }
        }
        return EngineActionResult(
            accepted = true,
            systemAnnouncement = "$name đã mất kết nối."
        )
    }

    override fun startGame(): EngineActionResult {
        if (stage != GameStage.LOBBY) {
            return EngineActionResult(accepted = false, errorMessage = "Ván đấu đã bắt đầu.")
        }
        val eligible = players.filter { it.isConnected && it.chips > 0 }
        if (eligible.size < 2) {
            return EngineActionResult(
                accepted = false,
                errorMessage = "Cần ít nhất 2 người chơi để bắt đầu Sâm Lốc."
            )
        }
        isLocked = true
        return dealNewHandInternal()
    }

    override fun dealNextHand(): EngineActionResult {
        if (stage != GameStage.SHOWDOWN && stage != GameStage.MATCH_OVER) {
            return EngineActionResult(accepted = false, errorMessage = "Ván hiện tại chưa kết thúc.")
        }
        val eligible = players.filter { it.isConnected && it.chips > 0 }
        if (eligible.size < 2) {
            return EngineActionResult(
                accepted = false,
                errorMessage = "Cần ít nhất 2 người còn chip. Hãy duyệt thêm chip hoặc chơi lại từ đầu."
            )
        }
        return dealNewHandInternal()
    }

    override fun resetMatch(): EngineActionResult {
        val connected = players.filter { it.isConnected }
        if (connected.size < 2) {
            return EngineActionResult(
                accepted = false,
                errorMessage = "Cần ít nhất 2 người chơi đang kết nối để chơi lại."
            )
        }
        players.forEach {
            it.chips = config.startingChips
            it.isEliminated = !it.isConnected
            it.wonAmount = 0
            it.winningHandLabel = ""
            it.lastActionLabel = ""
        }
        pendingChipRequests.clear()
        handNumber = 0
        lastWinnerPlayerId = null
        return dealNewHandInternal()
    }

    private fun dealNewHandInternal(): EngineActionResult {
        val eligible = players.filter { it.isConnected && it.chips > 0 }
        if (eligible.size < 2) {
            stage = GameStage.MATCH_OVER
            activePlayerId = null
            return EngineActionResult(accepted = false, errorMessage = "Không đủ người còn chip.")
        }

        handNumber++
        tableCombo = null
        lastPlayPlayerId = null
        lastPlayPlayerName = ""
        baoSamPlayerId = null
        anyCardPlayedInHand = false
        winnerIds = emptyList()
        handWinners = emptyList()
        winningSummary = ""

        val deck = mutableListOf<Card>()
        for (suit in Suit.entries) {
            for (rank in Rank.entries) {
                deck.add(Card(rank, suit))
            }
        }
        deck.shuffle(random)

        players.forEach { p ->
            p.hand.clear()
            p.hasPassed = false
            p.lastActionLabel = ""
            p.winningHandLabel = ""
            p.wonAmount = 0
            p.isEliminated = !p.isConnected || p.chips <= 0
        }

        for (p in eligible) {
            repeat(10) {
                if (deck.isNotEmpty()) {
                    p.hand.add(deck.removeAt(deck.lastIndex))
                }
            }
            val sorted = SamLocEvaluator.sortHand(p.hand)
            p.hand.clear()
            p.hand.addAll(sorted)
        }

        // Check for instant win (Ăn trắng)
        val instantWinner = eligible.firstNotNullOfOrNull { p ->
            val reason = SamLocEvaluator.detectInstantWin(p.hand)
            if (reason != null) p to reason else null
        }
        if (instantWinner != null) {
            val (winner, reason) = instantWinner
            settleInstantWin(winner, reason)
            return EngineActionResult(
                accepted = true,
                systemAnnouncement = "Ván #$handNumber: ${winner.name} $reason!"
            )
        }

        // Determine first player: previous winner if eligible, else holder of lowest card (3♠...)
        val starter = eligible.firstOrNull { it.id == lastWinnerPlayerId }
            ?: eligible.minWith(compareBy(SamLocEvaluator.lowestCardComparator()) { it.hand.first() })

        stage = GameStage.SAM_PLAYING
        activePlayerId = starter.id
        turnRemainingSeconds = config.turnTimeoutSeconds
        lastEventBanner = "Ván #$handNumber • ${starter.name} đánh trước (Cược %,d/lá)".format(betPerCard)

        return EngineActionResult(
            accepted = true,
            systemAnnouncement = "Ván Sâm Lốc #$handNumber bắt đầu! ${starter.name} đi đầu tiên."
        )
    }

    override fun applyAction(
        playerId: String,
        action: PlayerActionType,
        raiseToAmount: Int?,
        cardCodes: List<String>,
        forceDisconnected: Boolean
    ): EngineActionResult {
        if (stage != GameStage.SAM_PLAYING) {
            return EngineActionResult(accepted = false, errorMessage = "Hiện không trong lượt đánh Sâm.")
        }
        val player = players.firstOrNull { it.id == playerId }
            ?: return EngineActionResult(accepted = false, errorMessage = "Không tìm thấy người chơi.")

        if (action == PlayerActionType.SAM_BAO_SAM) {
            return handleBaoSam(player)
        }

        if (activePlayerId != playerId) {
            return EngineActionResult(accepted = false, errorMessage = "Chưa tới lượt đánh của bạn.")
        }

        return when (action) {
            PlayerActionType.SAM_PLAY -> handlePlayCards(player, cardCodes)
            PlayerActionType.SAM_PASS -> handlePass(player)
            else -> EngineActionResult(accepted = false, errorMessage = "Hành động không hợp lệ cho Sâm Lốc.")
        }
    }

    private fun handleBaoSam(player: InternalPlayer): EngineActionResult {
        if (anyCardPlayedInHand || baoSamPlayerId != null) {
            return EngineActionResult(accepted = false, errorMessage = "Chỉ có thể Báo Sâm trước khi đánh lá đầu tiên.")
        }
        if (player.isEliminated || !player.isConnected || player.hand.size != 10) {
            return EngineActionResult(accepted = false, errorMessage = "Không đủ điều kiện Báo Sâm.")
        }
        baoSamPlayerId = player.id
        activePlayerId = player.id
        tableCombo = null
        lastPlayPlayerId = null
        lastPlayPlayerName = ""
        players.forEach { it.hasPassed = false }
        turnRemainingSeconds = config.turnTimeoutSeconds
        player.lastActionLabel = "BÁO SÂM!"
        lastEventBanner = "🔥 ${player.name} XIN LÀNG BÁO SÂM! (x20 cược/lá)"
        return EngineActionResult(
            accepted = true,
            systemAnnouncement = "🔥 ${player.name} đã Báo Sâm! Ai chặn được sẽ ăn đền Sâm!"
        )
    }

    private fun handlePlayCards(player: InternalPlayer, rawCodes: List<String>): EngineActionResult {
        if (rawCodes.isEmpty()) {
            return EngineActionResult(accepted = false, errorMessage = "Hãy chọn ít nhất 1 lá bài để đánh.")
        }
        val distinctCodes = rawCodes.distinct()
        if (distinctCodes.size != rawCodes.size) {
            return EngineActionResult(accepted = false, errorMessage = "Danh sách bài chọn bị trùng.")
        }

        // Verify player actually holds all selected cards
        val selectedCards = mutableListOf<Card>()
        for (code in distinctCodes) {
            val found = player.hand.firstOrNull { it.wireCode == code }
                ?: return EngineActionResult(accepted = false, errorMessage = "Bạn không có lá bài $code.")
            selectedCards.add(found)
        }

        val combo = SamLocEvaluator.evaluateCombo(selectedCards)
            ?: return EngineActionResult(
                accepted = false,
                errorMessage = "Bộ bài không hợp lệ! Chọn Lẻ, Đôi, Sám cô, Sảnh (3+ lá) hoặc Tứ quý."
            )

        val currentTable = tableCombo
        if (currentTable != null && !SamLocEvaluator.canBeat(combo, currentTable)) {
            return EngineActionResult(
                accepted = false,
                errorMessage = "Bộ ${combo.label} không chặn được ${currentTable.label}."
            )
        }

        // Sâm Lốc rule: Cannot finish your last card(s) with a 2 (Thối 2)
        val remainingCount = player.hand.size - selectedCards.size
        if (remainingCount == 0 && selectedCards.all { it.rank == Rank.TWO }) {
            return EngineActionResult(
                accepted = false,
                errorMessage = "Luật Sâm Lốc: Không được đánh lá 2 cuối cùng (Thối 2)!"
            )
        }

        // Check if this blocks a Báo Sâm!
        val activeBaoSamId = baoSamPlayerId
        if (activeBaoSamId != null && player.id != activeBaoSamId && currentTable != null) {
            // Remove played cards and immediately settle Đền Sâm!
            player.hand.removeAll(selectedCards.toSet())
            tableCombo = combo
            lastPlayPlayerId = player.id
            lastPlayPlayerName = player.name
            anyCardPlayedInHand = true
            val baoSamPlayer = players.firstOrNull { it.id == activeBaoSamId }
            if (baoSamPlayer != null) {
                settleBaoSamBlocked(blocker = player, baoSamPlayer = baoSamPlayer, comboLabel = combo.label)
                return EngineActionResult(
                    accepted = true,
                    systemAnnouncement = "⚡ ${player.name} chặn Sâm của ${baoSamPlayer.name} bằng ${combo.label}!"
                )
            }
        }

        // Check Chặt 2 / Chặt Tứ quý immediate bonus
        var chopAnnouncement: String? = null
        if (SamLocEvaluator.isChopPlay(combo, currentTable) && lastPlayPlayerId != null && lastPlayPlayerId != player.id) {
            val victim = players.firstOrNull { it.id == lastPlayPlayerId }
            if (victim != null) {
                val chopPenalty = (10 * betPerCard).coerceAtMost(victim.chips)
                victim.chips -= chopPenalty
                player.chips += chopPenalty
                chopAnnouncement = "🔥 ${player.name} CHẶT ${currentTable?.label} của ${victim.name}! +%,d chip".format(chopPenalty)
            }
        }

        // Apply play
        player.hand.removeAll(selectedCards.toSet())
        tableCombo = combo
        lastPlayPlayerId = player.id
        lastPlayPlayerName = player.name
        anyCardPlayedInHand = true
        player.lastActionLabel = when {
            player.hand.size == 1 -> "CÒN 1 LÁ! (${combo.label})"
            else -> "Đánh ${combo.label}"
        }

        // Check if player just won!
        if (player.hand.isEmpty()) {
            if (baoSamPlayerId == player.id) {
                settleBaoSamSuccess(player)
            } else {
                settleNormalWin(player)
            }
            return EngineActionResult(
                accepted = true,
                systemAnnouncement = chopAnnouncement ?: winningSummary
            )
        }

        val bannerPrefix = chopAnnouncement?.let { "$it • " } ?: ""
        val oneCardWarning = if (player.hand.size == 1) " ⚠️ ${player.name} BÁO 1 LÁ!" else ""
        lastEventBanner = "$bannerPrefix${player.name} đánh ${combo.label}$oneCardWarning"

        advanceTurnAfterPlay(player.id)
        return EngineActionResult(
            accepted = true,
            systemAnnouncement = chopAnnouncement ?: if (player.hand.size == 1) {
                "⚠️ ${player.name} chỉ còn 1 lá bài!"
            } else null
        )
    }

    private fun handlePass(player: InternalPlayer): EngineActionResult {
        if (tableCombo == null) {
            return EngineActionResult(
                accepted = false,
                errorMessage = "Bạn đang cầm vòng mới, hãy đánh ít nhất 1 bộ bài."
            )
        }
        player.hasPassed = true
        player.lastActionLabel = "Bỏ lượt"
        lastEventBanner = "${player.name} bỏ lượt."

        advanceTurnAfterPass(player.id)
        return EngineActionResult(accepted = true)
    }

    private fun advanceTurnAfterPlay(actorId: String) {
        val next = findNextNotPassedPlayer(fromPlayerId = actorId, includeStart = false)
        if (next == null || next.id == lastPlayPlayerId) {
            startFreshTrick(actorId)
        } else {
            activePlayerId = next.id
            turnRemainingSeconds = config.turnTimeoutSeconds
        }
    }

    private fun advanceTurnAfterPass(actorId: String) {
        val leaderId = lastPlayPlayerId
        val remainingInTrick = players.filter {
            !it.isEliminated && it.isConnected && !it.hasPassed && it.hand.isNotEmpty()
        }
        if (remainingInTrick.size <= 1) {
            val winnerOfTrick = remainingInTrick.firstOrNull { it.id == leaderId }
                ?: remainingInTrick.firstOrNull()
                ?: players.firstOrNull { !it.isEliminated && it.isConnected && it.hand.isNotEmpty() }
            if (winnerOfTrick != null) {
                startFreshTrick(winnerOfTrick.id)
            }
            return
        }

        val next = findNextNotPassedPlayer(fromPlayerId = actorId, includeStart = false)
        if (next == null || next.id == leaderId) {
            val leader = players.firstOrNull { it.id == leaderId && !it.isEliminated && it.isConnected }
                ?: remainingInTrick.first()
            startFreshTrick(leader.id)
        } else {
            activePlayerId = next.id
            turnRemainingSeconds = config.turnTimeoutSeconds
        }
    }

    private fun startFreshTrick(leaderId: String) {
        tableCombo = null
        lastPlayPlayerId = null
        lastPlayPlayerName = ""
        players.forEach {
            it.hasPassed = false
            if (it.lastActionLabel == "Bỏ lượt") {
                it.lastActionLabel = ""
            }
        }
        val leader = players.firstOrNull { it.id == leaderId }
        activePlayerId = leaderId
        turnRemainingSeconds = config.turnTimeoutSeconds
        if (leader != null) {
            lastEventBanner = "Vòng mới • ${leader.name} đánh tự do"
        }
    }

    private fun findNextNotPassedPlayer(fromPlayerId: String, includeStart: Boolean): InternalPlayer? {
        if (players.isEmpty()) return null
        val startIdx = players.indexOfFirst { it.id == fromPlayerId }.takeIf { it >= 0 } ?: 0
        val count = players.size
        val startOffset = if (includeStart) 0 else 1
        for (offset in startOffset until count) {
            val candidate = players[(startIdx + offset) % count]
            if (!candidate.isEliminated && candidate.isConnected && !candidate.hasPassed && candidate.hand.isNotEmpty()) {
                return candidate
            }
        }
        return null
    }

    override fun onTimerTick(): EngineActionResult? {
        if (stage != GameStage.SAM_PLAYING) return null
        val activeId = activePlayerId ?: return null
        val player = players.firstOrNull { it.id == activeId } ?: return null

        if (turnRemainingSeconds > 1) {
            turnRemainingSeconds--
            return null
        }

        turnRemainingSeconds = 0
        return autoPlayOrPass(player, reasonLabel = "Hết giờ")
    }

    private fun autoPlayOrPass(player: InternalPlayer, reasonLabel: String): EngineActionResult {
        if (tableCombo != null) {
            player.hasPassed = true
            player.lastActionLabel = "$reasonLabel • Bỏ lượt"
            lastEventBanner = "${player.name} $reasonLabel (tự bỏ lượt)."
            advanceTurnAfterPass(player.id)
            return EngineActionResult(
                accepted = true,
                systemAnnouncement = "${player.name} $reasonLabel → tự động bỏ lượt."
            )
        }

        // Leading a fresh trick: auto-play lowest valid non-2 card (or lowest card if only 2s)
        val nonTwo = player.hand.firstOrNull { it.rank != Rank.TWO }
        val cardToPlay = nonTwo ?: player.hand.firstOrNull()
        if (cardToPlay == null) {
            settleNormalWin(player)
            return EngineActionResult(accepted = true, systemAnnouncement = winningSummary)
        }

        // If player ONLY holds 2s and playing this last 2 would violate Thối 2, settle Thối 2 loss!
        if (player.hand.size == 1 && cardToPlay.rank == Rank.TWO) {
            val other = players.firstOrNull { it.id != player.id && !it.isEliminated && it.isConnected }
            if (other != null) {
                settleNormalWin(other, customReason = "${player.name} thối 2 cuối")
                return EngineActionResult(accepted = true, systemAnnouncement = winningSummary)
            }
        }

        val res = handlePlayCards(player, listOf(cardToPlay.wireCode))
        return if (res.accepted) {
            EngineActionResult(
                accepted = true,
                systemAnnouncement = "${player.name} $reasonLabel → tự đánh ${cardToPlay}."
            )
        } else {
            res
        }
    }

    // --- End-of-hand settlement ---

    private fun settleNormalWin(winner: InternalPlayer, customReason: String? = null) {
        var totalWon = 0
        val breakdownParts = mutableListOf<String>()
        for (p in players) {
            if (p.id == winner.id || p.isEliminated) continue
            val remaining = p.hand.size
            val isCong = remaining == 10
            val twosCount = p.hand.count { it.rank == Rank.TWO }
            val quadsCount = p.hand.groupBy { it.rank }.values.count { it.size == 4 }

            val basePenaltyCards = if (isCong) 15 else remaining
            val extraPenaltyCards = twosCount * 5 + quadsCount * 10
            val rawOwed = (basePenaltyCards + extraPenaltyCards) * betPerCard
            val actualPaid = rawOwed.coerceAtMost(p.chips)

            p.chips -= actualPaid
            totalWon += actualPaid
            val tag = buildString {
                if (isCong) append("Cóng (-15 lá)") else append("Còn $remaining lá")
                if (twosCount > 0) append(", thối ${twosCount} heo")
                if (quadsCount > 0) append(", thối tứ quý")
            }
            p.lastActionLabel = "$tag • -%,d".format(actualPaid)
            p.winningHandLabel = tag
            breakdownParts.add("${p.name} -%,d".format(actualPaid))
        }

        winner.chips += totalWon
        winner.wonAmount = totalWon
        val label = customReason ?: "Hết bài về nhất"
        winner.winningHandLabel = label
        winner.lastActionLabel = "THẮNG +%,d".format(totalWon)

        finalizeHandResult(
            winner = winner,
            totalWon = totalWon,
            handLabel = label,
            summary = "${winner.name} thắng Sâm Lốc (+%,d chip) • ${breakdownParts.joinToString(", ")}".format(totalWon)
        )
    }

    private fun settleInstantWin(winner: InternalPlayer, reason: String) {
        var totalWon = 0
        for (p in players) {
            if (p.id == winner.id || p.isEliminated) continue
            val owed = (20 * betPerCard).coerceAtMost(p.chips)
            p.chips -= owed
            totalWon += owed
            p.lastActionLabel = "Bị ăn trắng -%,d".format(owed)
            p.winningHandLabel = "Bị ăn trắng"
        }
        winner.chips += totalWon
        winner.wonAmount = totalWon
        winner.winningHandLabel = reason
        winner.lastActionLabel = "ĂN TRẮNG +%,d".format(totalWon)

        finalizeHandResult(
            winner = winner,
            totalWon = totalWon,
            handLabel = reason,
            summary = "${winner.name} $reason (+%,d chip)!".format(totalWon)
        )
    }

    private fun settleBaoSamSuccess(winner: InternalPlayer) {
        var totalWon = 0
        for (p in players) {
            if (p.id == winner.id || p.isEliminated) continue
            val owed = (20 * betPerCard).coerceAtMost(p.chips)
            p.chips -= owed
            totalWon += owed
            p.lastActionLabel = "Thua Báo Sâm -%,d".format(owed)
            p.winningHandLabel = "Thua Báo Sâm"
        }
        winner.chips += totalWon
        winner.wonAmount = totalWon
        winner.winningHandLabel = "BÁO SÂM THÀNH CÔNG (x20)"
        winner.lastActionLabel = "SÂM THÀNH CÔNG +%,d".format(totalWon)

        finalizeHandResult(
            winner = winner,
            totalWon = totalWon,
            handLabel = "BÁO SÂM THÀNH CÔNG (x20)",
            summary = "🔥 ${winner.name} Báo Sâm thành công! Ăn +%,d chip!".format(totalWon)
        )
    }

    private fun settleBaoSamBlocked(blocker: InternalPlayer, baoSamPlayer: InternalPlayer, comboLabel: String) {
        val activeOpponents = players.count { it.id != baoSamPlayer.id && !it.isEliminated }.coerceAtLeast(1)
        val rawPenalty = 20 * betPerCard * activeOpponents
        val paid = rawPenalty.coerceAtMost(baoSamPlayer.chips)

        baoSamPlayer.chips -= paid
        baoSamPlayer.lastActionLabel = "ĐỀN SÂM -%,d".format(paid)
        baoSamPlayer.winningHandLabel = "Bị chặn Sâm"

        blocker.chips += paid
        blocker.wonAmount = paid
        blocker.winningHandLabel = "Chặn Sâm bằng $comboLabel"
        blocker.lastActionLabel = "CHẶN SÂM +%,d".format(paid)

        finalizeHandResult(
            winner = blocker,
            totalWon = paid,
            handLabel = "Chặn Sâm của ${baoSamPlayer.name}",
            summary = "⚡ ${blocker.name} chặn Sâm thành công! ${baoSamPlayer.name} đền +%,d chip!".format(paid)
        )
    }

    private fun finalizeHandResult(
        winner: InternalPlayer,
        totalWon: Int,
        handLabel: String,
        summary: String
    ) {
        lastWinnerPlayerId = winner.id
        winnerIds = listOf(winner.id)
        handWinners = listOf(
            WinnerInfo(
                playerId = winner.id,
                playerName = winner.name,
                amountWon = totalWon,
                handLabel = handLabel
            )
        )
        winningSummary = summary
        lastEventBanner = summary
        activePlayerId = null
        stage = GameStage.SHOWDOWN

        players.forEach {
            if (it.chips <= 0) it.isEliminated = true
        }
        val playersWithChips = players.filter { it.chips > 0 && it.isConnected }
        if (playersWithChips.size <= 1) {
            stage = GameStage.MATCH_OVER
        }
    }

    // --- Chip top-up system (Host approval & direct top-up) ---

    override fun submitChipRequest(playerId: String, amount: Int, note: String): EngineActionResult {
        val player = players.firstOrNull { it.id == playerId }
            ?: return EngineActionResult(accepted = false, errorMessage = "Không tìm thấy người chơi.")
        if (player.isHost) {
            return hostAddChipsDirect(playerId, amount)
        }
        if (amount < 10 || amount > 1_000_000) {
            return EngineActionResult(accepted = false, errorMessage = "Số chip yêu cầu phải từ 10 đến 1,000,000.")
        }
        pendingChipRequests.removeAll { it.playerId == playerId }
        val cleanNote = note.trim().take(80)
        val req = ChipRequest(
            id = "req_${UUID.randomUUID().toString().take(8)}",
            playerId = player.id,
            playerName = player.name,
            amount = amount,
            currentChips = player.chips,
            note = cleanNote,
            createdAtMs = System.currentTimeMillis()
        )
        pendingChipRequests.add(req)
        lastEventBanner = "${player.name} yêu cầu thêm +%,d chip (chờ chủ phòng duyệt)".format(amount)
        return EngineActionResult(
            accepted = true,
            systemAnnouncement = "${player.name} gửi yêu cầu thêm +%,d chip.".format(amount)
        )
    }

    override fun hostAddChipsDirect(hostId: String, amount: Int): EngineActionResult {
        val host = players.firstOrNull { it.id == hostId && it.isHost }
            ?: return EngineActionResult(accepted = false, errorMessage = "Chỉ chủ phòng mới có thể tự cộng chip.")
        if (amount < 10 || amount > 1_000_000) {
            return EngineActionResult(accepted = false, errorMessage = "Số chip thêm phải từ 10 đến 1,000,000.")
        }
        host.chips += amount
        if (host.chips > 0) host.isEliminated = false
        lastEventBanner = "Chủ phòng ${host.name} vừa nạp thêm +%,d chip.".format(amount)
        return EngineActionResult(
            accepted = true,
            systemAnnouncement = "Chủ phòng ${host.name} đã thêm +%,d chip (tổng %,d).".format(amount, host.chips)
        )
    }

    override fun resolveChipRequest(requestId: String, approved: Boolean): ChipDecisionResult {
        val idx = pendingChipRequests.indexOfFirst { it.id == requestId }
        if (idx < 0) {
            return ChipDecisionResult(accepted = false, errorMessage = "Yêu cầu thêm chip không còn tồn tại.")
        }
        val req = pendingChipRequests.removeAt(idx)
        val player = players.firstOrNull { it.id == req.playerId }
            ?: return ChipDecisionResult(accepted = false, errorMessage = "Người chơi không còn trong bàn.")

        return if (approved) {
            player.chips += req.amount
            if (player.chips > 0) player.isEliminated = false
            lastEventBanner = "Chủ phòng đồng ý cộng +%,d chip cho ${player.name}!".format(req.amount)
            ChipDecisionResult(
                accepted = true,
                request = req,
                approved = true,
                systemAnnouncement = "Chủ phòng đã duyệt +%,d chip cho ${player.name} (hiện có %,d chip).".format(req.amount, player.chips)
            )
        } else {
            lastEventBanner = "Chủ phòng từ chối yêu cầu thêm chip của ${player.name}."
            ChipDecisionResult(
                accepted = true,
                request = req,
                approved = false,
                systemAnnouncement = "Chủ phòng không đồng ý yêu cầu thêm %,d chip của ${player.name}.".format(req.amount)
            )
        }
    }

    override fun buildPublicSnapshot(hostIp: String, hostPort: Int): TableSnapshot =
        buildSnapshotForPlayer(viewerId = "", hostIp = hostIp, hostPort = hostPort)

    override fun buildSnapshotForPlayer(viewerId: String, hostIp: String, hostPort: Int): TableSnapshot {
        val revealAll = stage == GameStage.SHOWDOWN || stage == GameStage.MATCH_OVER
        val playerViews = players.map { p ->
            val canSee = (p.id == viewerId) || revealAll
            PlayerView(
                id = p.id,
                name = p.name,
                seatIndex = p.seatIndex,
                chips = p.chips,
                currentBet = 0,
                totalHandContribution = 0,
                isHost = p.isHost,
                isConnected = p.isConnected,
                isFolded = p.hasPassed,
                isAllIn = false,
                isEliminated = p.isEliminated,
                isDealer = p.id == baoSamPlayerId,
                isSmallBlind = false,
                isBigBlind = false,
                hasHoleCards = p.hand.isNotEmpty(),
                visibleCards = if (canSee) p.hand.map { it.wireCode } else emptyList(),
                lastActionLabel = p.lastActionLabel,
                winningHandLabel = if (revealAll) p.winningHandLabel else "",
                wonAmount = if (revealAll) p.wonAmount else 0,
                cardCount = p.hand.size,
                hasPassed = p.hasPassed
            )
        }

        return TableSnapshot(
            roomId = roomId,
            roomName = config.roomName,
            hasPassword = config.hasPassword,
            isLocked = isLocked,
            hostIp = hostIp,
            hostPort = hostPort,
            startingChips = config.startingChips,
            smallBlind = config.smallBlind,
            bigBlind = config.bigBlind,
            turnTimeoutSeconds = config.turnTimeoutSeconds,
            maxPlayers = maxSeats,
            stage = stage.name,
            handNumber = handNumber,
            pot = betPerCard,
            currentBet = betPerCard,
            minRaiseIncrement = betPerCard,
            communityCards = tableCombo?.cards?.map { it.wireCode } ?: emptyList(),
            activePlayerId = activePlayerId,
            turnRemainingSeconds = turnRemainingSeconds,
            players = playerViews,
            winnerIds = winnerIds,
            handWinners = if (revealAll) handWinners else emptyList(),
            winningSummary = winningSummary,
            lastEventBanner = lastEventBanner,
            pendingChipRequests = pendingChipRequests.map { req ->
                val liveChips = players.firstOrNull { it.id == req.playerId }?.chips ?: req.currentChips
                req.copy(currentChips = liveChips)
            },
            selfPlayerId = viewerId,
            gameType = GameType.SAM_LOC.name,
            samBetPerCard = betPerCard,
            samLastPlayPlayerId = lastPlayPlayerId,
            samLastPlayPlayerName = lastPlayPlayerName,
            samLastPlayLabel = tableCombo?.label ?: "",
            samBaoSamPlayerId = baoSamPlayerId,
            samCanBaoSam = stage == GameStage.SAM_PLAYING && !anyCardPlayedInHand && baoSamPlayerId == null
        )
    }
}

package com.example.poker.engine

import com.example.poker.model.Card
import com.example.poker.model.ChipRequest
import com.example.poker.model.GameStage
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

data class EngineActionResult(
    val accepted: Boolean,
    val errorMessage: String? = null,
    val systemAnnouncement: String? = null
)

data class ChipDecisionResult(
    val accepted: Boolean,
    val request: ChipRequest? = null,
    val approved: Boolean = false,
    val errorMessage: String? = null,
    val systemAnnouncement: String? = null
)

class PokerGameEngine(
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
        var currentBet: Int = 0,
        var totalHandContribution: Int = 0,
        var isFolded: Boolean = false,
        var isAllIn: Boolean = false,
        var isEliminated: Boolean = false,
        var actedThisStreet: Boolean = false,
        val holeCards: MutableList<Card> = mutableListOf(),
        var lastActionLabel: String = "",
        var winningHandLabel: String = "",
        var wonAmount: Int = 0
    )

    private val players = mutableListOf<InternalPlayer>()
    private val deck = mutableListOf<Card>()
    private val communityCards = mutableListOf<Card>()

    override var isLocked: Boolean = false
        private set

    override var stage: GameStage = GameStage.LOBBY
        private set

    override var handNumber: Int = 0
        private set

    private var dealerPlayerId: String? = null
    private var smallBlindPlayerId: String? = null
    private var bigBlindPlayerId: String? = null
    private var activePlayerId: String? = null
    private var turnRemainingSeconds: Int = config.turnTimeoutSeconds
    private var currentBet: Int = 0
    private var minRaiseIncrement: Int = config.bigBlind
    private var pot: Int = 0
    private var winnerIds: List<String> = emptyList()
    private var handWinners: List<WinnerInfo> = emptyList()
    private var winningSummary: String = ""
    private var lastEventBanner: String = "Đang chờ người chơi tham gia..."
    private val pendingChipRequests = mutableListOf<ChipRequest>()

    override fun playerCount(): Int = players.size

    override fun hasPlayer(playerId: String): Boolean = players.any { it.id == playerId }

    override fun getPlayerName(playerId: String): String? = players.firstOrNull { it.id == playerId }?.name

    override fun isPlayerHost(playerId: String): Boolean = players.firstOrNull { it.id == playerId }?.isHost == true

    override fun getMemberIds(): List<String> = players.map { it.id }

    override fun getPlayerHoleCardCodes(playerId: String): List<String> =
        players.firstOrNull { it.id == playerId }?.holeCards?.map { it.wireCode } ?: emptyList()

    override fun buildPublicSnapshot(hostIp: String, hostPort: Int): TableSnapshot =
        buildSnapshotForPlayer(viewerId = "", hostIp = hostIp, hostPort = hostPort)

    override fun canJoin(): Boolean = !isLocked && stage == GameStage.LOBBY && players.size < config.maxPlayers

    override fun isActivePlayStage(): Boolean = isBettingStage()

    override fun addPlayer(id: String, rawName: String, isHost: Boolean): EngineActionResult {
        if (isLocked || stage != GameStage.LOBBY) {
            return EngineActionResult(
                accepted = false,
                errorMessage = "Phòng đã khóa vì ván đấu đang diễn ra."
            )
        }
        if (players.size >= config.maxPlayers) {
            return EngineActionResult(
                accepted = false,
                errorMessage = "Phòng đã đủ ${config.maxPlayers} người chơi."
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
        val seatIndex = (0 until config.maxPlayers).first { it !in usedSeats }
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
        lastEventBanner = "$finalName đã tham gia phòng."
        return EngineActionResult(
            accepted = true,
            systemAnnouncement = "$finalName đã vào bàn."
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
        if (activePlayerId == playerId && isBettingStage()) {
            val autoAction = if (player.currentBet >= currentBet) PlayerActionType.CHECK else PlayerActionType.FOLD
            val res = applyAction(playerId, autoAction, null, forceDisconnected = true)
            return EngineActionResult(
                accepted = true,
                systemAnnouncement = "$name mất kết nối (${if (autoAction == PlayerActionType.CHECK) "tự xem bài" else "tự bỏ bài"})."
                    + (res.systemAnnouncement?.let { " $it" } ?: "")
            )
        }
        lastEventBanner = "$name đã ngắt kết nối."
        return EngineActionResult(
            accepted = true,
            systemAnnouncement = "$name đã ngắt kết nối khỏi bàn."
        )
    }

    override fun startGame(): EngineActionResult {
        if (stage != GameStage.LOBBY) {
            return EngineActionResult(accepted = false, errorMessage = "Ván đấu đã bắt đầu.")
        }
        if (players.size < 2) {
            return EngineActionResult(
                accepted = false,
                errorMessage = "Cần ít nhất 2 người chơi để bắt đầu."
            )
        }
        isLocked = true
        val dealRes = startNewHandInternal()
        return EngineActionResult(
            accepted = true,
            systemAnnouncement = "Phòng đã khóa — không nhận thêm người chơi. ${dealRes.systemAnnouncement ?: ""}".trim()
        )
    }

    override fun dealNextHand(): EngineActionResult {
        if (stage != GameStage.SHOWDOWN && stage != GameStage.MATCH_OVER) {
            return EngineActionResult(accepted = false, errorMessage = "Chưa thể chia ván mới lúc này.")
        }
        val alivePlayers = players.filter { it.chips > 0 && it.isConnected }
        if (alivePlayers.size < 2) {
            finishMatch()
            return EngineActionResult(
                accepted = false,
                errorMessage = "Cần ít nhất 2 người còn chip để tiếp tục (người hết chip có thể xin thêm chip).",
                systemAnnouncement = winningSummary
            )
        }
        return startNewHandInternal()
    }

    override fun submitChipRequest(playerId: String, amount: Int, note: String): EngineActionResult {
        val player = players.firstOrNull { it.id == playerId }
            ?: return EngineActionResult(accepted = false, errorMessage = "Không tìm thấy người chơi.")
        if (amount < 10 || amount > 1_000_000) {
            return EngineActionResult(
                accepted = false,
                errorMessage = "Số chip yêu cầu phải từ 10 đến 1,000,000."
            )
        }
        val cleanNote = note.trim().take(80)
        pendingChipRequests.removeAll { it.playerId == playerId }
        val req = ChipRequest(
            id = UUID.randomUUID().toString().take(8),
            playerId = player.id,
            playerName = player.name,
            amount = amount,
            currentChips = player.chips,
            note = cleanNote,
            createdAtMs = System.currentTimeMillis()
        )
        pendingChipRequests.add(req)
        val noteSuffix = if (cleanNote.isNotEmpty()) " (\"$cleanNote\")" else ""
        return EngineActionResult(
            accepted = true,
            systemAnnouncement = "${player.name} yêu cầu thêm %,d chip$noteSuffix.".format(amount)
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
            if (stage == GameStage.SHOWDOWN || stage == GameStage.MATCH_OVER || stage == GameStage.LOBBY) {
                player.isEliminated = false
            }
            val msg = "Chủ phòng đã ĐỒNG Ý cộng +%,d chip cho ${player.name} (hiện có %,d chip)."
                .format(req.amount, player.chips)
            lastEventBanner = msg
            ChipDecisionResult(
                accepted = true,
                request = req,
                approved = true,
                systemAnnouncement = msg
            )
        } else {
            val msg = "Chủ phòng đã TỪ CHỐI yêu cầu thêm %,d chip của ${player.name}."
                .format(req.amount)
            lastEventBanner = msg
            ChipDecisionResult(
                accepted = true,
                request = req,
                approved = false,
                systemAnnouncement = msg
            )
        }
    }

    override fun hostAddChipsDirect(hostPlayerId: String, amount: Int): EngineActionResult {
        val host = players.firstOrNull { it.id == hostPlayerId && it.isHost }
            ?: return EngineActionResult(accepted = false, errorMessage = "Chỉ chủ phòng mới có quyền này.")
        if (amount < 10 || amount > 1_000_000) {
            return EngineActionResult(
                accepted = false,
                errorMessage = "Số chip thêm phải từ 10 đến 1,000,000."
            )
        }
        host.chips += amount
        if (stage == GameStage.SHOWDOWN || stage == GameStage.MATCH_OVER || stage == GameStage.LOBBY) {
            host.isEliminated = false
        }
        val msg = "Chủ phòng ${host.name} đã thêm +%,d chip (hiện có %,d chip).".format(amount, host.chips)
        lastEventBanner = msg
        return EngineActionResult(accepted = true, systemAnnouncement = msg)
    }

    override fun resetMatch(): EngineActionResult {
        if (stage != GameStage.MATCH_OVER) {
            return EngineActionResult(accepted = false, errorMessage = "Trận đấu chưa kết thúc.")
        }
        val connected = players.filter { it.isConnected }
        if (connected.size < 2) {
            return EngineActionResult(accepted = false, errorMessage = "Cần tối thiểu 2 người kết nối để chơi lại.")
        }
        players.removeAll { !it.isConnected }
        players.forEach { p ->
            p.chips = config.startingChips
            p.isEliminated = false
        }
        handNumber = 0
        dealerPlayerId = null
        val dealRes = startNewHandInternal()
        return EngineActionResult(
            accepted = true,
            systemAnnouncement = "Đã chia lại ${config.startingChips} chip cho cả bàn. ${dealRes.systemAnnouncement ?: ""}".trim()
        )
    }

    private fun startNewHandInternal(): EngineActionResult {
        players.forEach { p ->
            p.currentBet = 0
            p.totalHandContribution = 0
            p.isFolded = false
            p.isAllIn = false
            p.actedThisStreet = false
            p.holeCards.clear()
            p.lastActionLabel = ""
            p.winningHandLabel = ""
            p.wonAmount = 0
            p.isEliminated = p.chips <= 0 || !p.isConnected
            if (p.isEliminated) {
                p.isFolded = true
            }
        }

        val activeContestants = players.filter { !it.isEliminated }
        if (activeContestants.size < 2) {
            finishMatch()
            return EngineActionResult(accepted = true, systemAnnouncement = winningSummary)
        }

        handNumber++
        communityCards.clear()
        pot = 0
        currentBet = 0
        minRaiseIncrement = config.bigBlind
        winnerIds = emptyList()
        handWinners = emptyList()
        winningSummary = ""

        // Build and shuffle 52-card deck
        deck.clear()
        for (suit in Suit.entries) {
            for (rank in Rank.entries) {
                deck.add(Card(rank, suit))
            }
        }
        deck.shuffle(random)

        // Advance dealer clockwise among active contestants
        val dealer = if (dealerPlayerId == null) {
            activeContestants.first()
        } else {
            nextActiveAfter(dealerPlayerId!!, activeContestants)
        }
        dealerPlayerId = dealer.id

        // Determine blinds (Heads-up rule: Dealer is SB, other is BB)
        val sbPlayer: InternalPlayer
        val bbPlayer: InternalPlayer
        if (activeContestants.size == 2) {
            sbPlayer = dealer
            bbPlayer = nextActiveAfter(dealer.id, activeContestants)
        } else {
            sbPlayer = nextActiveAfter(dealer.id, activeContestants)
            bbPlayer = nextActiveAfter(sbPlayer.id, activeContestants)
        }
        smallBlindPlayerId = sbPlayer.id
        bigBlindPlayerId = bbPlayer.id

        // Deal 2 hole cards to each active contestant
        repeat(2) {
            for (p in activeContestants) {
                p.holeCards.add(deck.removeAt(0))
            }
        }

        // Post blinds
        postBlind(sbPlayer, config.smallBlind, "SB")
        postBlind(bbPlayer, config.bigBlind, "BB")

        currentBet = maxOf(sbPlayer.currentBet, bbPlayer.currentBet)
        minRaiseIncrement = config.bigBlind
        stage = GameStage.PREFLOP

        // First to act preflop: UTG (after BB), or in heads-up SB/Dealer acts first
        val firstToAct = if (activeContestants.size == 2) {
            sbPlayer
        } else {
            nextActiveAfter(bbPlayer.id, activeContestants)
        }

        val nextTurn = findNextActionableFrom(firstToAct.id, includeStart = true)
        if (nextTurn == null || countCanActPlayers() <= 1 && allNonFoldedMatchedOrAllIn()) {
            // Everyone all-in from blinds alone
            runOutRemainingStreetsToShowdown()
        } else {
            activePlayerId = nextTurn.id
            turnRemainingSeconds = config.turnTimeoutSeconds
            lastEventBanner = "Ván #$handNumber — Mù ${config.smallBlind}/${config.bigBlind}"
        }

        return EngineActionResult(
            accepted = true,
            systemAnnouncement = "Bắt đầu ván #$handNumber (SB: ${sbPlayer.name}, BB: ${bbPlayer.name})."
        )
    }

    private fun postBlind(player: InternalPlayer, amount: Int, label: String) {
        val actual = minOf(amount, player.chips)
        player.chips -= actual
        player.currentBet += actual
        player.totalHandContribution += actual
        pot += actual
        if (player.chips == 0) {
            player.isAllIn = true
            player.lastActionLabel = "$label (All-in)"
        } else {
            player.lastActionLabel = "$label $actual"
        }
    }

    override fun applyAction(
        playerId: String,
        action: PlayerActionType,
        raiseToAmount: Int?,
        cardCodes: List<String>,
        forceDisconnected: Boolean
    ): EngineActionResult {
        if (!isBettingStage()) {
            return EngineActionResult(accepted = false, errorMessage = "Hiện không trong lượt đặt cược.")
        }
        if (activePlayerId != playerId) {
            return EngineActionResult(accepted = false, errorMessage = "Chưa đến lượt của bạn.")
        }
        val player = players.firstOrNull { it.id == playerId }
            ?: return EngineActionResult(accepted = false, errorMessage = "Không tìm thấy người chơi.")

        if (!forceDisconnected && (!player.isConnected || player.isFolded || player.isAllIn)) {
            return EngineActionResult(accepted = false, errorMessage = "Không thể hành động.")
        }

        val toCall = (currentBet - player.currentBet).coerceAtLeast(0)
        val maxTotalBet = player.currentBet + player.chips

        when (action) {
            PlayerActionType.FOLD -> {
                player.isFolded = true
                player.actedThisStreet = true
                player.lastActionLabel = "Bỏ bài"
                lastEventBanner = "${player.name} bỏ bài."
            }

            PlayerActionType.CHECK -> {
                if (toCall > 0) {
                    return EngineActionResult(
                        accepted = false,
                        errorMessage = "Cần theo $toCall chip hoặc bỏ bài."
                    )
                }
                player.actedThisStreet = true
                player.lastActionLabel = "Xem bài"
                lastEventBanner = "${player.name} xem bài."
            }

            PlayerActionType.CALL -> {
                val paid = minOf(toCall, player.chips)
                player.chips -= paid
                player.currentBet += paid
                player.totalHandContribution += paid
                pot += paid
                player.actedThisStreet = true
                if (player.chips == 0) {
                    player.isAllIn = true
                    player.lastActionLabel = "All-in ${player.currentBet}"
                    lastEventBanner = "${player.name} theo tất tay (${player.currentBet})."
                } else {
                    player.lastActionLabel = if (paid == 0) "Xem bài" else "Theo $paid"
                    lastEventBanner = "${player.name} theo $paid chip."
                }
            }

            PlayerActionType.BET, PlayerActionType.RAISE -> {
                val minTarget = if (currentBet == 0) {
                    config.bigBlind
                } else {
                    currentBet + minRaiseIncrement
                }
                val desiredTarget = raiseToAmount ?: minTarget
                val target = desiredTarget.coerceIn(minOf(minTarget, maxTotalBet), maxTotalBet)
                val needed = (target - player.currentBet).coerceAtLeast(0)
                if (needed <= 0) {
                    return EngineActionResult(accepted = false, errorMessage = "Mức cược không hợp lệ.")
                }
                val previousBet = currentBet
                player.chips -= needed
                player.currentBet += needed
                player.totalHandContribution += needed
                pot += needed
                player.actedThisStreet = true

                val raiseDelta = player.currentBet - previousBet
                if (player.currentBet > previousBet) {
                    currentBet = player.currentBet
                    if (raiseDelta >= minRaiseIncrement) {
                        minRaiseIncrement = raiseDelta
                        resetOtherPlayersActed(player.id)
                    } else if (previousBet == 0) {
                        resetOtherPlayersActed(player.id)
                    }
                }

                if (player.chips == 0) {
                    player.isAllIn = true
                    player.lastActionLabel = "All-in ${player.currentBet}"
                    lastEventBanner = "${player.name} tất tay ${player.currentBet} chip!"
                } else {
                    val verb = if (previousBet == 0) "Cược" else "Tố"
                    player.lastActionLabel = "$verb ${player.currentBet}"
                    lastEventBanner = "${player.name} $verb lên ${player.currentBet} chip."
                }
            }

            PlayerActionType.ALL_IN -> {
                val paid = player.chips
                if (paid <= 0) {
                    return EngineActionResult(accepted = false, errorMessage = "Bạn đã hết chip.")
                }
                val previousBet = currentBet
                player.chips = 0
                player.currentBet += paid
                player.totalHandContribution += paid
                pot += paid
                player.isAllIn = true
                player.actedThisStreet = true

                val raiseDelta = player.currentBet - previousBet
                if (player.currentBet > previousBet) {
                    currentBet = player.currentBet
                    if (raiseDelta >= minRaiseIncrement || previousBet == 0) {
                        minRaiseIncrement = maxOf(minRaiseIncrement, raiseDelta)
                        resetOtherPlayersActed(player.id)
                    }
                }
                player.lastActionLabel = "All-in ${player.currentBet}"
                lastEventBanner = "${player.name} tất tay ${player.currentBet} chip!"
            }

            else -> {
                return EngineActionResult(accepted = false, errorMessage = "Hành động không hợp lệ cho Poker.")
            }
        }

        val announcement = advanceStateAfterAction()
        return EngineActionResult(accepted = true, systemAnnouncement = announcement)
    }

    override fun onTimerTick(): EngineActionResult? {
        if (!isBettingStage() || activePlayerId == null) return null
        if (turnRemainingSeconds > 1) {
            turnRemainingSeconds--
            return null
        }
        // Timeout reached: auto CHECK if free, otherwise FOLD
        val player = players.firstOrNull { it.id == activePlayerId } ?: return null
        val autoAction = if (player.currentBet >= currentBet) PlayerActionType.CHECK else PlayerActionType.FOLD
        val res = applyAction(player.id, autoAction, null)
        val timeoutText = if (autoAction == PlayerActionType.CHECK) {
            "${player.name} hết giờ — tự động Xem bài."
        } else {
            "${player.name} hết giờ — tự động Bỏ bài."
        }
        val combined = listOfNotNull(timeoutText, res.systemAnnouncement).joinToString(" ")
        return EngineActionResult(accepted = true, systemAnnouncement = combined)
    }

    private fun resetOtherPlayersActed(exceptPlayerId: String) {
        players.forEach { p ->
            if (p.id != exceptPlayerId && !p.isFolded && !p.isAllIn && !p.isEliminated) {
                p.actedThisStreet = false
            }
        }
    }

    private fun advanceStateAfterAction(): String? {
        val remaining = players.filter { !it.isFolded && !it.isEliminated }
        if (remaining.size == 1) {
            val soleWinner = remaining.first()
            soleWinner.chips += pot
            soleWinner.wonAmount = pot
            soleWinner.winningHandLabel = "Đối thủ bỏ bài"
            winnerIds = listOf(soleWinner.id)
            handWinners = listOf(
                WinnerInfo(
                    playerId = soleWinner.id,
                    playerName = soleWinner.name,
                    amountWon = pot,
                    handLabel = "Đối thủ bỏ bài"
                )
            )
            winningSummary = "${soleWinner.name} thắng %,d chip (các người chơi khác bỏ bài).".format(pot)
            lastEventBanner = winningSummary
            activePlayerId = null
            stage = GameStage.SHOWDOWN
            checkMatchOver()
            return winningSummary
        }

        if (isStreetComplete()) {
            return advanceToNextStreet()
        }

        val next = findNextActionableFrom(activePlayerId!!, includeStart = false)
        if (next == null) {
            return advanceToNextStreet()
        }
        activePlayerId = next.id
        turnRemainingSeconds = config.turnTimeoutSeconds
        return null
    }

    private fun isStreetComplete(): Boolean {
        val activeNotAllIn = players.filter { !it.isFolded && !it.isAllIn && !it.isEliminated }
        if (activeNotAllIn.isEmpty()) return true
        return activeNotAllIn.all { it.actedThisStreet && it.currentBet == currentBet }
    }

    private fun allNonFoldedMatchedOrAllIn(): Boolean {
        val nonFolded = players.filter { !it.isFolded && !it.isEliminated }
        return nonFolded.all { it.isAllIn || it.currentBet == currentBet }
    }

    private fun countCanActPlayers(): Int =
        players.count { !it.isFolded && !it.isAllIn && !it.isEliminated && it.isConnected }

    private fun advanceToNextStreet(): String? {
        // Reset per-street bets
        players.forEach { p ->
            p.currentBet = 0
            p.actedThisStreet = false
            if (!p.isFolded && !p.isAllIn && !p.isEliminated) {
                p.lastActionLabel = ""
            }
        }
        currentBet = 0
        minRaiseIncrement = config.bigBlind

        when (stage) {
            GameStage.PREFLOP -> {
                dealCommunityCards(3)
                stage = GameStage.FLOP
            }
            GameStage.FLOP -> {
                dealCommunityCards(1)
                stage = GameStage.TURN
            }
            GameStage.TURN -> {
                dealCommunityCards(1)
                stage = GameStage.RIVER
            }
            GameStage.RIVER -> {
                return resolveShowdown()
            }
            else -> return null
        }

        // If 0 or 1 player can still bet, auto-deal remaining board to showdown
        if (countCanActPlayers() <= 1) {
            return runOutRemainingStreetsToShowdown()
        }

        // Post-flop first to act is first actionable player clockwise from Dealer
        val startId = dealerPlayerId ?: players.first().id
        val firstToAct = findNextActionableFrom(startId, includeStart = false)
        if (firstToAct == null) {
            return runOutRemainingStreetsToShowdown()
        }
        activePlayerId = firstToAct.id
        turnRemainingSeconds = config.turnTimeoutSeconds
        lastEventBanner = "Vòng ${stage.viLabel} — Pot $pot chip"
        return null
    }

    private fun runOutRemainingStreetsToShowdown(): String {
        while (communityCards.size < 5 && deck.isNotEmpty()) {
            communityCards.add(deck.removeAt(0))
        }
        return resolveShowdown()
    }

    private fun dealCommunityCards(count: Int) {
        if (deck.isNotEmpty()) {
            deck.removeAt(0) // burn card
        }
        repeat(count) {
            if (deck.isNotEmpty()) {
                communityCards.add(deck.removeAt(0))
            }
        }
    }

    private fun resolveShowdown(): String {
        stage = GameStage.SHOWDOWN
        activePlayerId = null

        val contenders = players.filter { !it.isFolded && !it.isEliminated }
        val evaluations = contenders.associate { p ->
            p.id to HandEvaluator.evaluateBestHand(p.holeCards + communityCards)
        }

        // Compute side pots based on distinct contribution tiers
        val contributionLevels = players
            .map { it.totalHandContribution }
            .filter { it > 0 }
            .distinct()
            .sorted()

        var previousLevel = 0
        val winTotals = mutableMapOf<String, Int>()
        val allWinners = linkedSetOf<String>()

        for (level in contributionLevels) {
            val slice = level - previousLevel
            val contributorsInTier = players.filter { it.totalHandContribution >= level }
            val tierPot = slice * contributorsInTier.size
            previousLevel = level
            if (tierPot <= 0) continue

            val eligibleContenders = contributorsInTier.filter { !it.isFolded && !it.isEliminated }
            if (eligibleContenders.isEmpty()) continue

            val bestEval = eligibleContenders.maxOf { evaluations.getValue(it.id) }
            val tierWinners = eligibleContenders.filter { evaluations.getValue(it.id).compareTo(bestEval) == 0 }

            val share = tierPot / tierWinners.size
            var remainder = tierPot % tierWinners.size

            // Distribute odd chips clockwise from dealer
            val orderedWinners = orderClockwiseFromDealer(tierWinners)
            for (winner in orderedWinners) {
                val extra = if (remainder > 0) {
                    remainder--
                    1
                } else 0
                val award = share + extra
                winner.chips += award
                winTotals[winner.id] = (winTotals[winner.id] ?: 0) + award
                allWinners.add(winner.id)
            }
        }

        players.forEach { p ->
            val eval = evaluations[p.id]
            if (eval != null) {
                p.winningHandLabel = eval.category.viName
            }
            p.wonAmount = winTotals[p.id] ?: 0
        }

        winnerIds = allWinners.toList()
        handWinners = allWinners.mapNotNull { id ->
            val p = players.firstOrNull { it.id == id } ?: return@mapNotNull null
            val amount = winTotals[id] ?: 0
            val handName = evaluations[id]?.category?.viName ?: ""
            WinnerInfo(
                playerId = p.id,
                playerName = p.name,
                amountWon = amount,
                handLabel = handName
            )
        }
        val summaryParts = handWinners.map { w ->
            "${w.playerName} (+%,d chip, ${w.handLabel})".format(w.amountWon)
        }
        winningSummary = if (summaryParts.size == 1) {
            "Người thắng ván #$handNumber: ${summaryParts.first()}"
        } else {
            "Chia pot ván #$handNumber: ${summaryParts.joinToString(" • ")}"
        }
        lastEventBanner = winningSummary
        checkMatchOver()
        return winningSummary
    }

    private fun checkMatchOver() {
        val playersWithChips = players.filter { it.chips > 0 && it.isConnected }
        if (playersWithChips.size <= 1) {
            stage = GameStage.MATCH_OVER
            val champion = playersWithChips.firstOrNull() ?: players.maxByOrNull { it.chips }
            if (champion != null) {
                val baseHandInfo = if (winningSummary.isNotBlank()) "$winningSummary • " else ""
                winningSummary = "${baseHandInfo}Vô địch tạm thời: ${champion.name} (%,d chip)".format(champion.chips)
                lastEventBanner = winningSummary
            }
        }
    }

    private fun finishMatch() {
        stage = GameStage.MATCH_OVER
        activePlayerId = null
        val champion = players.maxByOrNull { it.chips }
        winningSummary = if (champion != null) {
            "Nhà vô địch: ${champion.name} (${champion.chips} chip)"
        } else {
            "Trận đấu đã kết thúc."
        }
        lastEventBanner = winningSummary
    }

    private fun isBettingStage(): Boolean =
        stage == GameStage.PREFLOP || stage == GameStage.FLOP ||
            stage == GameStage.TURN || stage == GameStage.RIVER

    private fun nextActiveAfter(fromPlayerId: String, activeList: List<InternalPlayer>): InternalPlayer {
        val currentSeat = players.firstOrNull { it.id == fromPlayerId }?.seatIndex ?: -1
        return activeList.firstOrNull { it.seatIndex > currentSeat } ?: activeList.first()
    }

    private fun findNextActionableFrom(startPlayerId: String, includeStart: Boolean): InternalPlayer? {
        if (players.isEmpty()) return null
        val startIdx = players.indexOfFirst { it.id == startPlayerId }.takeIf { it >= 0 } ?: 0
        val count = players.size
        val startOffset = if (includeStart) 0 else 1
        for (offset in startOffset until count) {
            val candidate = players[(startIdx + offset) % count]
            if (!candidate.isFolded && !candidate.isAllIn && !candidate.isEliminated && candidate.isConnected) {
                return candidate
            }
        }
        return null
    }

    private fun orderClockwiseFromDealer(subset: List<InternalPlayer>): List<InternalPlayer> {
        val dealerSeat = players.firstOrNull { it.id == dealerPlayerId }?.seatIndex ?: -1
        val after = subset.filter { it.seatIndex > dealerSeat }.sortedBy { it.seatIndex }
        val beforeOrAt = subset.filter { it.seatIndex <= dealerSeat }.sortedBy { it.seatIndex }
        return after + beforeOrAt
    }

    override fun buildSnapshotForPlayer(viewerId: String, hostIp: String, hostPort: Int): TableSnapshot {
        val revealNonFolded = stage == GameStage.SHOWDOWN || stage == GameStage.MATCH_OVER
        val nonFoldedCount = players.count { !it.isFolded && !it.isEliminated }
        val shouldRevealShowdownCards = revealNonFolded && nonFoldedCount > 1

        val playerViews = players.map { p ->
            val canSeeCards = (p.id == viewerId) || (shouldRevealShowdownCards && !p.isFolded && !p.isEliminated)
            PlayerView(
                id = p.id,
                name = p.name,
                seatIndex = p.seatIndex,
                chips = p.chips,
                currentBet = p.currentBet,
                totalHandContribution = p.totalHandContribution,
                isHost = p.isHost,
                isConnected = p.isConnected,
                isFolded = p.isFolded,
                isAllIn = p.isAllIn,
                isEliminated = p.isEliminated,
                isDealer = p.id == dealerPlayerId,
                isSmallBlind = p.id == smallBlindPlayerId,
                isBigBlind = p.id == bigBlindPlayerId,
                hasHoleCards = p.holeCards.isNotEmpty(),
                visibleCards = if (canSeeCards) p.holeCards.map { it.wireCode } else emptyList(),
                lastActionLabel = p.lastActionLabel,
                winningHandLabel = if (revealNonFolded) p.winningHandLabel else "",
                wonAmount = if (revealNonFolded) p.wonAmount else 0,
                cardCount = p.holeCards.size,
                hasPassed = p.isFolded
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
            maxPlayers = config.maxPlayers,
            stage = stage.name,
            handNumber = handNumber,
            pot = pot,
            currentBet = currentBet,
            minRaiseIncrement = minRaiseIncrement,
            communityCards = communityCards.map { it.wireCode },
            activePlayerId = activePlayerId,
            turnRemainingSeconds = turnRemainingSeconds,
            players = playerViews,
            winnerIds = winnerIds,
            handWinners = if (revealNonFolded) handWinners else emptyList(),
            winningSummary = winningSummary,
            lastEventBanner = lastEventBanner,
            pendingChipRequests = pendingChipRequests.map { req ->
                val liveChips = players.firstOrNull { it.id == req.playerId }?.chips ?: req.currentChips
                req.copy(currentChips = liveChips)
            },
            selfPlayerId = viewerId
        )
    }
}

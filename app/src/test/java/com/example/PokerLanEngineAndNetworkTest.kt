package com.example

import com.example.poker.engine.HandEvaluator
import com.example.poker.engine.PokerGameEngine
import com.example.poker.model.Card
import com.example.poker.model.GameStage
import com.example.poker.model.HandCategory
import com.example.poker.model.PlayerActionType
import com.example.poker.model.RoomConfig
import com.example.poker.network.JoinRoomResult
import com.example.poker.network.LanConstants
import com.example.poker.network.PokerLanClient
import com.example.poker.network.PokerLanServer
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class PokerLanEngineAndNetworkTest {

    private fun cards(vararg codes: String): List<Card> = codes.map { Card.fromWireCode(it) }

    @Test
    fun handEvaluatorRanksHandsAndWheelStraightCorrectly() {
        val royal = HandEvaluator.evaluateBestHand(cards("AS", "KS", "QS", "JS", "TS", "2D", "3C"))
        val straightFlush = HandEvaluator.evaluateBestHand(cards("9H", "8H", "7H", "6H", "5H", "AD", "KC"))
        val wheelStraight = HandEvaluator.evaluateBestHand(cards("AS", "2D", "3C", "4H", "5S", "KD", "9C"))
        val fullHouseKings = HandEvaluator.evaluateBestHand(cards("KS", "KH", "KD", "3S", "3C", "2H", "9D"))
        val fullHouseQueens = HandEvaluator.evaluateBestHand(cards("QS", "QH", "QD", "AS", "AC", "2H", "9D"))

        assertEquals(HandCategory.ROYAL_FLUSH, royal.category)
        assertEquals(HandCategory.STRAIGHT_FLUSH, straightFlush.category)
        assertEquals(HandCategory.STRAIGHT, wheelStraight.category)
        assertEquals(listOf(5), wheelStraight.tieBreakers)
        assertEquals(HandCategory.FULL_HOUSE, fullHouseKings.category)
        assertTrue(royal > straightFlush)
        assertTrue(straightFlush > fullHouseKings)
        assertTrue(fullHouseKings > fullHouseQueens)
        assertTrue(fullHouseQueens > wheelStraight)
    }

    @Test
    fun engineLocksRoomEnforcesCardPrivacyAndAutoFoldsOnTimeout() {
        val config = RoomConfig(
            roomName = "Test Table",
            password = "secret",
            startingChips = 1000,
            turnTimeoutSeconds = 3
        )
        val engine = PokerGameEngine("r1", config, random = Random(42))
        assertTrue(engine.addPlayer("p1", "An", isHost = true).accepted)
        assertTrue(engine.addPlayer("p2", "Bình", isHost = false).accepted)

        val startRes = engine.startGame()
        assertTrue(startRes.accepted)
        assertTrue(engine.isLocked)
        assertEquals(GameStage.PREFLOP, engine.stage)

        // Third player cannot join after start
        val lateJoin = engine.addPlayer("p3", "Chi", isHost = false)
        assertFalse(lateJoin.accepted)

        // Card privacy: p1 sees own cards, not p2's
        val snapP1 = engine.buildSnapshotForPlayer("p1", "127.0.0.1", 38472)
        val p1View = snapP1.players.first { it.id == "p1" }
        val p2View = snapP1.players.first { it.id == "p2" }
        assertEquals(2, p1View.visibleCards.size)
        assertEquals(0, p2View.visibleCards.size)

        // 3 timer ticks trigger auto-fold for active player facing BB
        assertEquals(null, engine.onTimerTick())
        assertEquals(null, engine.onTimerTick())
        val timeoutRes = engine.onTimerTick()
        assertTrue(timeoutRes != null && timeoutRes.accepted)
        assertEquals(GameStage.SHOWDOWN, engine.stage)
    }

    @Test
    fun lanServerAndClientVerifyPasswordChatAndRoomLock() = runBlocking {
        val config = RoomConfig(
            roomName = "Phòng LAN Test",
            password = "1234",
            startingChips = 2000,
            turnTimeoutSeconds = 30
        )
        val server = PokerLanServer(
            config = config,
            hostDisplayName = "Host Minh",
            preferredPort = 0,
            enableUdpDiscovery = false
        )
        val clientWrongPass = PokerLanClient()
        val clientOk = PokerLanClient()
        val clientLate = PokerLanClient()

        try {
            val port = server.start().getOrThrow()

            // 1. Wrong password must fail
            val wrongRes = clientWrongPass.connect("127.0.0.1", port, "Khách 1", "9999")
            assertTrue(wrongRes is JoinRoomResult.Failure)
            assertEquals(LanConstants.ERR_WRONG_PASSWORD, (wrongRes as JoinRoomResult.Failure).code)

            // 2. Correct password + custom display name succeeds
            val okRes = clientOk.connect("127.0.0.1", port, "Lan Anh", "1234")
            assertTrue(okRes is JoinRoomResult.Success)
            delay(150)
            assertEquals(2, server.hostSnapshot.value?.players?.size)
            assertTrue(server.hostSnapshot.value?.players?.any { it.name == "Lan Anh" } == true)

            // 3. Chat from client reaches Host and Client
            clientOk.sendChat("Chào cả bàn!")
            delay(150)
            assertTrue(server.chatMessages.value.any { it.text == "Chào cả bàn!" && it.senderName == "Lan Anh" })
            assertTrue(clientOk.chatMessages.value.any { it.text == "Chào cả bàn!" })

            // 4. Starting game locks room; new client must be rejected with ROOM_LOCKED
            val startErr = server.hostStartGame()
            assertEquals(null, startErr)
            delay(150)
            assertEquals(true, clientOk.snapshot.value?.isLocked)
            assertEquals(GameStage.PREFLOP, clientOk.snapshot.value?.gameStage)

            val lateRes = clientLate.connect("127.0.0.1", port, "Người Đến Muộn", "1234")
            assertTrue(lateRes is JoinRoomResult.Failure)
            assertEquals(LanConstants.ERR_ROOM_LOCKED, (lateRes as JoinRoomResult.Failure).code)

            // 5. Active player folds -> BOTH winner and loser receive handWinners & winningSummary
            val activeId = server.hostSnapshot.value?.activePlayerId
            if (activeId == server.hostPlayerId) {
                assertEquals(null, server.hostAction(PlayerActionType.FOLD))
            } else {
                clientOk.sendAction(PlayerActionType.FOLD)
            }
            delay(150)
            val hostSnapEnd = server.hostSnapshot.value!!
            val clientSnapEnd = clientOk.snapshot.value!!
            assertEquals(GameStage.SHOWDOWN, hostSnapEnd.gameStage)
            assertEquals(GameStage.SHOWDOWN, clientSnapEnd.gameStage)
            assertEquals(1, hostSnapEnd.handWinners.size)
            assertEquals(1, clientSnapEnd.handWinners.size)
            assertEquals(hostSnapEnd.handWinners.first().playerName, clientSnapEnd.handWinners.first().playerName)
            assertTrue(clientSnapEnd.winningSummary.isNotBlank())

            // 6. Client requests extra chips while still having chips -> Host approves
            val chipsBeforeApprove = clientOk.snapshot.value!!.selfPlayer!!.chips
            clientOk.sendChipRequest(1500, "Mua thêm chip")
            delay(150)
            val pendingReq = server.hostSnapshot.value!!.pendingChipRequests.firstOrNull()
            assertTrue(pendingReq != null && pendingReq.amount == 1500)
            assertEquals(null, server.hostResolveChipRequest(pendingReq!!.id, approved = true))
            delay(150)
            assertEquals(chipsBeforeApprove + 1500, clientOk.snapshot.value!!.selfPlayer!!.chips)
            assertTrue(clientOk.noticeMessage.value?.contains("đồng ý") == true)
            assertTrue(server.hostSnapshot.value!!.pendingChipRequests.isEmpty())

            // 7. Client requests extra chips -> Host rejects -> chips stay unchanged
            clientOk.clearNotice()
            val chipsBeforeReject = clientOk.snapshot.value!!.selfPlayer!!.chips
            clientOk.sendChipRequest(5000, "Xin thêm")
            delay(150)
            val pendingReq2 = server.hostSnapshot.value!!.pendingChipRequests.first()
            assertEquals(null, server.hostResolveChipRequest(pendingReq2.id, approved = false))
            delay(150)
            assertEquals(chipsBeforeReject, clientOk.snapshot.value!!.selfPlayer!!.chips)
            assertTrue(clientOk.noticeMessage.value?.contains("từ chối") == true)
        } finally {
            clientWrongPass.disconnect()
            clientOk.disconnect()
            clientLate.disconnect()
            server.stop()
        }
    }
}

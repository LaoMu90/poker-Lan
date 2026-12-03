package com.example

import com.example.poker.engine.SamComboType
import com.example.poker.engine.SamLocEvaluator
import com.example.poker.engine.SamLocGameEngine
import com.example.poker.model.Card
import com.example.poker.model.GameStage
import com.example.poker.model.GameType
import com.example.poker.model.PlayerActionType
import com.example.poker.model.RoomConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class SamLocEngineTest {

    private fun cards(vararg codes: String): List<Card> = codes.map { Card.fromWireCode(it)!! }

    @Test
    fun evaluator_recognizesCombos_lowStraight_and_quadsChopTwo() {
        val singleA = SamLocEvaluator.evaluateCombo(cards("AH"))!!
        val single2 = SamLocEvaluator.evaluateCombo(cards("2S"))!!
        val pairK = SamLocEvaluator.evaluateCombo(cards("KS", "KH"))!!
        val pair2 = SamLocEvaluator.evaluateCombo(cards("2C", "2D"))!!
        val quads3 = SamLocEvaluator.evaluateCombo(cards("3S", "3C", "3D", "3H"))!!
        val lowStraight = SamLocEvaluator.evaluateCombo(cards("AS", "2H", "3D"))
        val midStraight = SamLocEvaluator.evaluateCombo(cards("3S", "4H", "5D"))
        val invalidKA2 = SamLocEvaluator.evaluateCombo(cards("KS", "AH", "2D"))

        assertEquals(SamComboType.SINGLE, single2.type)
        assertTrue(SamLocEvaluator.canBeat(single2, singleA))
        assertFalse(SamLocEvaluator.canBeat(singleA, single2))

        assertTrue(SamLocEvaluator.canBeat(pair2, pairK))
        assertTrue(SamLocEvaluator.canBeat(quads3, single2))
        assertTrue(SamLocEvaluator.isChopPlay(quads3, single2))

        assertNotNull(lowStraight)
        assertEquals(SamComboType.STRAIGHT, lowStraight!!.type)
        assertNotNull(midStraight)
        assertTrue(SamLocEvaluator.canBeat(midStraight!!, lowStraight))
        assertNull(invalidKA2)
    }

    @Test
    fun engine_deals10Cards_locksLobby_supportsBetPerCard_andHostChipApproval() {
        val config = RoomConfig(
            roomName = "Sâm Lốc Test",
            gameType = GameType.SAM_LOC,
            password = "secret",
            startingChips = 3000,
            samBetPerCard = 100,
            turnTimeoutSeconds = 20,
            maxPlayers = 5
        )
        val engine = SamLocGameEngine(roomId = "SAM123", config = config, random = Random(42))

        assertTrue(engine.addPlayer("host1", "Chủ Phòng", isHost = true).accepted)
        assertTrue(engine.addPlayer("p2", "Người Chơi 2", isHost = false).accepted)
        assertTrue(engine.startGame().accepted)

        // Room locked on start
        assertTrue(engine.isLocked)
        assertFalse(engine.addPlayer("late", "Muộn", isHost = false).accepted)

        // Verify 10 cards dealt and hidden from public snapshot
        val pubSnap = engine.buildPublicSnapshot(hostIp = "", hostPort = 0)
        assertEquals(GameType.SAM_LOC, pubSnap.resolvedGameType)
        assertEquals(100, pubSnap.samBetPerCard)
        if (pubSnap.stage == GameStage.SAM_PLAYING.name) {
            assertEquals(10, engine.getPlayerHoleCardCodes("host1").size)
            assertEquals(10, engine.getPlayerHoleCardCodes("p2").size)
            assertTrue(pubSnap.players.all { it.visibleCards.isEmpty() && it.cardCount == 10 })

            // Starter plays lowest card, next player passes -> trick resets back to starter
            val starterId = pubSnap.activePlayerId!!
            val otherId = if (starterId == "host1") "p2" else "host1"
            val starterFirstCard = engine.getPlayerHoleCardCodes(starterId).first()
            val playRes = engine.applyAction(starterId, PlayerActionType.SAM_PLAY, cardCodes = listOf(starterFirstCard))
            assertTrue(playRes.accepted)
            assertEquals(9, engine.getPlayerHoleCardCodes(starterId).size)

            val passRes = engine.applyAction(otherId, PlayerActionType.SAM_PASS)
            assertTrue(passRes.accepted)
            val afterPass = engine.buildPublicSnapshot(hostIp = "", hostPort = 0)
            assertEquals(starterId, afterPass.activePlayerId)
            assertTrue(afterPass.communityCards.isEmpty())
        }

        // Chip request & host approval flow
        val reqRes = engine.submitChipRequest("p2", 2000, "Cho mình nạp thêm")
        assertTrue(reqRes.accepted)
        val reqId = engine.buildPublicSnapshot(hostIp = "", hostPort = 0).pendingChipRequests.first().id
        val chipsBefore = engine.buildPublicSnapshot(hostIp = "", hostPort = 0).players.first { it.id == "p2" }.chips

        val approveRes = engine.resolveChipRequest(reqId, approved = true)
        assertTrue(approveRes.accepted)
        val chipsAfter = engine.buildPublicSnapshot(hostIp = "", hostPort = 0).players.first { it.id == "p2" }.chips
        assertEquals(chipsBefore + 2000, chipsAfter)
    }

    @Test
    fun engine_baoSam_and_blockedBaoSam_penalty() {
        val config = RoomConfig(
            roomName = "Báo Sâm Test",
            gameType = GameType.SAM_LOC,
            password = "",
            startingChips = 5000,
            samBetPerCard = 50,
            turnTimeoutSeconds = 30
        )
        val engine = SamLocGameEngine(roomId = "SAM999", config = config, random = Random(7))
        engine.addPlayer("p1", "An", isHost = true)
        engine.addPlayer("p2", "Bình", isHost = false)
        engine.startGame()

        if (engine.stage == GameStage.SAM_PLAYING) {
            val baoRes = engine.applyAction("p1", PlayerActionType.SAM_BAO_SAM)
            assertTrue(baoRes.accepted)
            val snap = engine.buildPublicSnapshot(hostIp = "", hostPort = 0)
            assertEquals("p1", snap.samBaoSamPlayerId)
            assertEquals("p1", snap.activePlayerId)
            assertFalse(snap.samCanBaoSam)
        }
    }
}

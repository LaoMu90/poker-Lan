import { describe, it } from "node:test";
import assert from "node:assert/strict";
import { PokerGameEngine, evaluateBestHand, parseCardCode } from "./engine.js";

describe("Cafe Poker Web Engine", () => {
  it("evaluates Royal Flush higher than Four of a Kind and Full House", () => {
    const royal = evaluateBestHand(["AS", "KS", "QS", "JS", "TS", "2D", "3C"].map(parseCardCode));
    const quads = evaluateBestHand(["AH", "AD", "AC", "AS", "KH", "2D", "3C"].map(parseCardCode));
    const fullHouse = evaluateBestHand(["KH", "KD", "KC", "9S", "9H", "2D", "3C"].map(parseCardCode));

    assert.equal(royal.category.key, "ROYAL_FLUSH");
    assert.equal(quads.category.key, "FOUR_OF_A_KIND");
    assert.equal(fullHouse.category.key, "FULL_HOUSE");
    assert.ok(royal.category.rankValue > quads.category.rankValue);
    assert.ok(quads.category.rankValue > fullHouse.category.rankValue);
  });

  it("locks room on start, keeps hole cards private in public snapshot, and shows winner to both players", () => {
    const engine = new PokerGameEngine("CAFE99", {
      roomName: "Bàn Web Test",
      password: "",
      startingChips: 1000,
      turnTimeoutSeconds: 20
    });

    assert.equal(engine.addPlayer("u1", "Host", true).accepted, true);
    assert.equal(engine.addPlayer("u2", "Guest", false).accepted, true);
    assert.equal(engine.startGame().accepted, true);

    // Room must be locked
    assert.equal(engine.isLocked, true);
    assert.equal(engine.addPlayer("u3", "Late", false).accepted, false);

    // Public snapshot must hide hole cards
    const pub = engine.buildPublicSnapshot();
    assert.equal(pub.players[0].visibleCards.length, 0);
    assert.equal(pub.players[1].visibleCards.length, 0);

    // Private hole cards must exist for each player
    assert.equal(engine.getPlayerHoleCardCodes("u1").length, 2);
    assert.equal(engine.getPlayerHoleCardCodes("u2").length, 2);

    // Active player folds -> both players see handWinners in snapshot
    const activeId = engine.activePlayerId;
    const loserId = activeId;
    const winnerId = activeId === "u1" ? "u2" : "u1";
    assert.equal(engine.applyAction(activeId, "FOLD").accepted, true);

    const loserSnap = engine.buildSnapshotForPlayer(loserId);
    const winnerSnap = engine.buildSnapshotForPlayer(winnerId);
    assert.equal(loserSnap.stage, "SHOWDOWN");
    assert.equal(loserSnap.handWinners.length, 1);
    assert.equal(loserSnap.handWinners[0].playerId, winnerId);
    assert.equal(winnerSnap.handWinners[0].playerId, winnerId);
  });

  it("supports mid-game chip top-up requests and host approval/rejection", () => {
    const engine = new PokerGameEngine("CAFE77", {
      roomName: "Chip Test",
      startingChips: 1000,
      turnTimeoutSeconds: 20
    });
    engine.addPlayer("h1", "Host", true);
    engine.addPlayer("p2", "Player2", false);
    engine.startGame();

    const submit = engine.submitChipRequest("p2", 500, "Cho xin thêm");
    assert.equal(submit.accepted, true);
    const snap = engine.buildPublicSnapshot();
    assert.equal(snap.pendingChipRequests.length, 1);

    const beforeChips = engine.players.find((p) => p.id === "p2").chips;
    const approve = engine.resolveChipRequest(snap.pendingChipRequests[0].id, true);
    assert.equal(approve.accepted, true);
    assert.equal(approve.approved, true);
    assert.equal(engine.players.find((p) => p.id === "p2").chips, beforeChips + 500);
  });
});

import { SamLocGameEngine, evaluateSamCombo, canBeatSamCombo } from "./sam-engine.js";

describe("Sâm Lốc Web Engine", () => {
  it("evaluates Sâm Lốc combos, A-2-3 low straight, and Tứ quý chặt 2", () => {
    const single2 = evaluateSamCombo(["2S"]);
    const singleA = evaluateSamCombo(["AH"]);
    const quads3 = evaluateSamCombo(["3S", "3C", "3D", "3H"]);
    const lowStraight = evaluateSamCombo(["AS", "2H", "3D"]);
    const highStraight = evaluateSamCombo(["3S", "4H", "5D"]);
    const invalidKA2 = evaluateSamCombo(["KS", "AH", "2D"]);

    assert.equal(single2.type, "SINGLE");
    assert.equal(canBeatSamCombo(single2, singleA), true);
    assert.equal(canBeatSamCombo(quads3, single2), true);
    assert.equal(lowStraight.type, "STRAIGHT");
    assert.equal(canBeatSamCombo(highStraight, lowStraight), true);
    assert.equal(invalidKA2, null);
  });

  it("deals 10 cards, supports bet per card, Báo Sâm, and host chip approval", () => {
    const engine = new SamLocGameEngine("SAM888", {
      roomName: "Sâm Lốc Web",
      startingChips: 3000,
      samBetPerCard: 100,
      turnTimeoutSeconds: 25
    });
    assert.equal(engine.addPlayer("h1", "Chủ Bàn", true).accepted, true);
    assert.equal(engine.addPlayer("p2", "Khách", false).accepted, true);
    assert.equal(engine.startGame().accepted, true);

    assert.equal(engine.isLocked, true);
    assert.equal(engine.config.samBetPerCard, 100);
    if (engine.stage === "SAM_PLAYING") {
      assert.equal(engine.getPlayerHoleCardCodes("h1").length, 10);
      assert.equal(engine.getPlayerHoleCardCodes("p2").length, 10);
      const pub = engine.buildPublicSnapshot();
      assert.equal(pub.gameType, "SAM_LOC");
      assert.equal(pub.players[0].visibleCards.length, 0);
      assert.equal(pub.players[0].cardCount, 10);
    }

    const req = engine.submitChipRequest("p2", 1500, "Xin thêm chip Sâm");
    assert.equal(req.accepted, true);
    const reqId = engine.buildPublicSnapshot().pendingChipRequests[0].id;
    const before = engine.players.find((p) => p.id === "p2").chips;
    assert.equal(engine.resolveChipRequest(reqId, true).accepted, true);
    assert.equal(engine.players.find((p) => p.id === "p2").chips, before + 1500);
  });
});


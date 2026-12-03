// Full Vietnamese Sâm Lốc Card Game Engine & Combo Evaluator
// 1:1 protocol and rule parity with Android SamLocEvaluator.kt + SamLocGameEngine.kt

import { SUITS, RANKS, parseCardCode, formatChips } from "./engine.js";

const SUIT_TIE_ORDER = { S: 0, C: 1, D: 2, H: 3 };

export function samRankValue(rankCode) {
  switch (rankCode) {
    case "3": return 3;
    case "4": return 4;
    case "5": return 5;
    case "6": return 6;
    case "7": return 7;
    case "8": return 8;
    case "9": return 9;
    case "T": return 10;
    case "J": return 11;
    case "Q": return 12;
    case "K": return 13;
    case "A": return 14;
    case "2": return 15;
    default: return 0;
  }
}

export function samRankDisplay(rankCode) {
  return rankCode === "T" ? "10" : rankCode;
}

export function compareSamCardCode(a, b) {
  const ra = samRankValue(a[0]);
  const rb = samRankValue(b[0]);
  if (ra !== rb) return ra - rb;
  return (SUIT_TIE_ORDER[a[1]] ?? 0) - (SUIT_TIE_ORDER[b[1]] ?? 0);
}

export function sortSamCardCodes(codes) {
  return [...(codes || [])].sort(compareSamCardCode);
}

function tryEvaluateStraight(codes) {
  const n = codes.length;
  if (n < 3) return null;
  const ranks = codes.map((c) => c[0]);
  const unique = new Set(ranks);
  if (unique.size !== n) return null;

  // Case 1: Standard straight without '2' (3..A)
  if (!unique.has("2")) {
    const vals = codes.map((c) => samRankValue(c[0])).sort((a, b) => a - b);
    let contiguous = true;
    for (let i = 1; i < vals.length; i++) {
      if (vals[i] !== vals[i - 1] + 1) {
        contiguous = false;
        break;
      }
    }
    if (contiguous) {
      const sortedCodes = [...codes].sort((a, b) => samRankValue(a[0]) - samRankValue(b[0]));
      return {
        type: "STRAIGHT",
        cards: sortedCodes,
        length: n,
        highRank: vals[vals.length - 1],
        label: `Sảnh ${n} lá (${samRankDisplay(sortedCodes[0][0])}–${samRankDisplay(sortedCodes[sortedCodes.length - 1][0])})`
      };
    }
    return null;
  }

  // Case 2: Straight containing '2' -> A=1, 2=2, 3=3 ... (e.g. A-2-3 or 2-3-4; K-A-2 invalid)
  const lowMap = { A: 1, "2": 2, "3": 3, "4": 4, "5": 5, "6": 6, "7": 7, "8": 8, "9": 9, T: 10, J: 11, Q: 12, K: 13 };
  const mapped = codes.map((c) => ({ code: c, v: lowMap[c[0]] ?? 99 })).sort((a, b) => a.v - b.v);
  let contiguous = true;
  for (let i = 1; i < mapped.length; i++) {
    if (mapped[i].v !== mapped[i - 1].v + 1) {
      contiguous = false;
      break;
    }
  }
  if (!contiguous) return null;
  if (mapped[0].v !== 1 && mapped[0].v !== 2) return null;

  const sortedCodes = mapped.map((m) => m.code);
  const highV = mapped[mapped.length - 1].v;
  return {
    type: "STRAIGHT",
    cards: sortedCodes,
    length: n,
    highRank: highV,
    label: `Sảnh ${n} lá (${samRankDisplay(sortedCodes[0][0])}–${samRankDisplay(sortedCodes[sortedCodes.length - 1][0])})`
  };
}

export function evaluateSamCombo(cardCodes) {
  if (!Array.isArray(cardCodes) || cardCodes.length === 0) return null;
  const parsed = cardCodes.map((c) => parseCardCode(c));
  if (parsed.some((p) => !p)) return null;
  const sorted = sortSamCardCodes(cardCodes);
  const n = sorted.length;

  if (n === 1) {
    const r = sorted[0][0];
    return {
      type: "SINGLE",
      cards: sorted,
      length: 1,
      highRank: samRankValue(r),
      label: r === "2" ? "Heo (2)" : `Lẻ ${samRankDisplay(r)}`
    };
  }

  const allSameRank = sorted.every((c) => c[0] === sorted[0][0]);
  if (n === 2 && allSameRank) {
    const r = sorted[0][0];
    return {
      type: "PAIR",
      cards: sorted,
      length: 2,
      highRank: samRankValue(r),
      label: `Đôi ${samRankDisplay(r)}`
    };
  }

  if (n === 3 && allSameRank) {
    const r = sorted[0][0];
    return {
      type: "TRIPLE",
      cards: sorted,
      length: 3,
      highRank: samRankValue(r),
      label: `Sám cô ${samRankDisplay(r)}`
    };
  }

  if (n === 4 && allSameRank) {
    const r = sorted[0][0];
    return {
      type: "FOUR_OF_A_KIND",
      cards: sorted,
      length: 4,
      highRank: samRankValue(r),
      label: `Tứ quý ${samRankDisplay(r)}`
    };
  }

  if (n >= 3) {
    return tryEvaluateStraight(sorted);
  }
  return null;
}

export function canBeatSamCombo(play, prev) {
  if (!play) return false;
  if (!prev) return true;

  // Tứ quý chặt 1 lá 2
  if (prev.type === "SINGLE" && prev.highRank === 15) {
    return play.type === "FOUR_OF_A_KIND";
  }

  if (play.type !== prev.type) return false;
  if (play.type === "STRAIGHT" && play.length !== prev.length) return false;
  return play.highRank > prev.highRank;
}

export function isSamChopPlay(play, prev) {
  return Boolean(prev && prev.type === "SINGLE" && prev.highRank === 15 && play && play.type === "FOUR_OF_A_KIND");
}

function detectInstantWin(handCodes) {
  if (!handCodes || handCodes.length !== 10) return null;
  if (tryEvaluateStraight(handCodes)) return "Ăn trắng — Sảnh Rồng 10 lá!";

  const freq = new Map();
  for (const c of handCodes) {
    freq.set(c[0], (freq.get(c[0]) || 0) + 1);
  }
  if ((freq.get("2") || 0) === 4) return "Ăn trắng — Tứ quý 2!";

  const isAllRed = handCodes.every((c) => c[1] === "H" || c[1] === "D");
  const isAllBlack = handCodes.every((c) => c[1] === "S" || c[1] === "C");
  if (isAllRed || isAllBlack) return "Ăn trắng — Đồng màu 10 lá!";

  const pairCount = [...freq.values()].reduce((acc, cnt) => acc + Math.floor(cnt / 2), 0);
  if (pairCount === 5) return "Ăn trắng — 5 Đôi!";

  const tripleCount = [...freq.values()].filter((cnt) => cnt >= 3).length;
  if (tripleCount >= 3) return "Ăn trắng — 3 Sám cô!";

  return null;
}

function createShuffledDeck() {
  const deck = [];
  for (const s of SUITS) {
    for (const r of RANKS) {
      deck.push(`${r.code}${s.code}`);
    }
  }
  const rand = new Uint32Array(deck.length);
  crypto.getRandomValues(rand);
  for (let i = deck.length - 1; i > 0; i--) {
    const j = rand[i] % (i + 1);
    [deck[i], deck[j]] = [deck[j], deck[i]];
  }
  return deck;
}

export class SamLocGameEngine {
  constructor(roomId, config) {
    this.roomId = roomId;
    const betPerCard = Math.max(1, Math.min(100000, Math.floor(Number(config.samBetPerCard) || 50)));
    this.config = {
      roomName: config.roomName || "Sâm Lốc Online",
      gameType: "SAM_LOC",
      password: config.password || "",
      startingChips: Math.max(100, Math.min(1000000, Math.floor(Number(config.startingChips) || 2000))),
      samBetPerCard: betPerCard,
      smallBlind: betPerCard,
      bigBlind: Math.max(2, betPerCard * 2),
      turnTimeoutSeconds: Math.max(10, Math.min(90, Math.floor(Number(config.turnTimeoutSeconds) || 30))),
      maxPlayers: Math.max(2, Math.min(5, Math.floor(Number(config.maxPlayers) || 5)))
    };

    this.players = [];
    this.stage = "LOBBY";
    this.isLocked = false;
    this.handNumber = 0;

    this.currentCombo = null;
    this.lastPlayPlayerId = null;
    this.lastPlayPlayerName = "";
    this.activePlayerId = null;
    this.turnRemainingSeconds = this.config.turnTimeoutSeconds;

    this.baoSamPlayerId = null;
    this.firstPlayMade = false;
    this.lastWinnerId = null;

    this.winnerIds = [];
    this.handWinners = [];
    this.winningSummary = "";
    this.lastEventBanner = `Phòng Sâm Lốc đã mở • Cược ${formatChips(betPerCard)}/lá • Đang chờ người chơi...`;
    this.pendingChipRequests = [];
    this.chipSeq = 0;
  }

  getMemberIds() {
    return this.players.map((p) => p.id);
  }

  hasPlayer(playerId) {
    return this.players.some((p) => p.id === playerId);
  }

  isActivePlayStage() {
    return this.stage === "SAM_PLAYING";
  }

  getPlayerHoleCardCodes(playerId) {
    const p = this.players.find((pl) => pl.id === playerId);
    return p ? [...p.hand] : [];
  }

  addPlayer(playerId, name, isHost = false) {
    if (this.isLocked || this.stage !== "LOBBY") {
      return { accepted: false, errorMessage: "Phòng đã khóa vì ván đấu đang diễn ra." };
    }
    if (this.players.some((p) => p.id === playerId)) {
      return { accepted: false, errorMessage: "Bạn đã ở trong phòng này." };
    }
    if (this.players.length >= this.config.maxPlayers) {
      return { accepted: false, errorMessage: `Bàn Sâm Lốc đã đủ ${this.config.maxPlayers} người chơi.` };
    }
    const cleanName = String(name || "").trim().slice(0, 20) || `Người chơi ${this.players.length + 1}`;
    this.players.push({
      id: playerId,
      name: cleanName,
      seatIndex: this.players.length,
      chips: this.config.startingChips,
      host: Boolean(isHost),
      connected: true,
      hand: [],
      hasPassed: false,
      playedAnyCard: false,
      eliminated: false,
      lastActionLabel: "Sẵn sàng",
      winningHandLabel: "",
      wonAmount: 0
    });
    this.lastEventBanner = `${cleanName} đã vào bàn Sâm Lốc (${this.players.length}/${this.config.maxPlayers}).`;
    return { accepted: true, systemAnnouncement: `${cleanName} đã tham gia phòng Sâm Lốc.` };
  }

  removeOrDisconnectPlayer(playerId) {
    const idx = this.players.findIndex((p) => p.id === playerId);
    if (idx < 0) return { accepted: false };
    const p = this.players[idx];
    if (this.stage === "LOBBY") {
      this.players.splice(idx, 1);
      this.players.forEach((pl, i) => (pl.seatIndex = i));
      this.lastEventBanner = `${p.name} đã rời phòng chờ.`;
      return { accepted: true, systemAnnouncement: `${p.name} đã rời phòng.` };
    }
    p.connected = false;
    p.hasPassed = true;
    p.lastActionLabel = "Mất kết nối";
    this.lastEventBanner = `${p.name} đã mất kết nối.`;
    if (this.stage === "SAM_PLAYING" && this.activePlayerId === playerId) {
      this._handlePassInternal(p, true);
    }
    return { accepted: true, systemAnnouncement: `${p.name} đã rời bàn.` };
  }

  startGame() {
    if (this.stage !== "LOBBY") {
      return { accepted: false, errorMessage: "Ván đấu đã bắt đầu." };
    }
    if (this.players.length < 2) {
      return { accepted: false, errorMessage: "Cần ít nhất 2 người chơi để bắt đầu Sâm Lốc." };
    }
    this.isLocked = true;
    return this._startNewHand();
  }

  dealNextHand() {
    if (this.stage !== "SHOWDOWN" && this.stage !== "MATCH_OVER") {
      return { accepted: false, errorMessage: "Ván hiện tại chưa kết thúc." };
    }
    const eligible = this.players.filter((p) => p.connected && p.chips > 0);
    if (eligible.length < 2) {
      return { accepted: false, errorMessage: "Cần ít nhất 2 người còn chip để chia ván mới (hoặc nạp thêm chip)." };
    }
    return this._startNewHand();
  }

  resetMatch() {
    this.players.forEach((p) => {
      p.chips = this.config.startingChips;
      p.eliminated = false;
      p.hand = [];
      p.hasPassed = false;
      p.playedAnyCard = false;
      p.lastActionLabel = "";
      p.winningHandLabel = "";
      p.wonAmount = 0;
    });
    this.handNumber = 0;
    this.lastWinnerId = null;
    this.pendingChipRequests = [];
    return this._startNewHand();
  }

  _startNewHand() {
    const active = this.players.filter((p) => p.connected && p.chips > 0);
    if (active.length < 2) {
      this.stage = "MATCH_OVER";
      this.activePlayerId = null;
      this.winningSummary = "Cần tối thiểu 2 người chơi còn chip để tiếp tục.";
      return { accepted: false, errorMessage: this.winningSummary };
    }

    this.handNumber += 1;
    this.stage = "SAM_PLAYING";
    this.currentCombo = null;
    this.lastPlayPlayerId = null;
    this.lastPlayPlayerName = "";
    this.baoSamPlayerId = null;
    this.firstPlayMade = false;
    this.winnerIds = [];
    this.handWinners = [];
    this.winningSummary = "";

    const deck = createShuffledDeck();
    let deckIdx = 0;

    for (const p of this.players) {
      p.hand = [];
      p.hasPassed = false;
      p.playedAnyCard = false;
      p.lastActionLabel = "";
      p.winningHandLabel = "";
      p.wonAmount = 0;
      if (p.connected && p.chips > 0) {
        p.eliminated = false;
        p.hand = sortSamCardCodes(deck.slice(deckIdx, deckIdx + 10));
        deckIdx += 10;
      } else {
        p.eliminated = true;
        p.hasPassed = true;
      }
    }

    // Check Ăn Trắng (Instant Win)
    for (const p of active) {
      const reason = detectInstantWin(p.hand);
      if (reason) {
        this._settleInstantWin(p, reason);
        return { accepted: true, systemAnnouncement: `Ván #${this.handNumber}: ${p.name} ${reason}` };
      }
    }

    // First turn: previous winner or holder of lowest card
    let starter = this.lastWinnerId ? active.find((p) => p.id === this.lastWinnerId) : null;
    if (!starter) {
      starter = [...active].sort((a, b) => compareSamCardCode(a.hand[0], b.hand[0]))[0];
    }
    this.activePlayerId = starter.id;
    this.turnRemainingSeconds = this.config.turnTimeoutSeconds;
    this.lastEventBanner = `Ván #${this.handNumber} Sâm Lốc (${formatChips(this.config.samBetPerCard)}/lá) • ${starter.name} đánh trước!`;
    return { accepted: true, systemAnnouncement: this.lastEventBanner };
  }

  applyAction(playerId, action, amount = null, cardCodes = []) {
    if (this.stage !== "SAM_PLAYING") {
      return { accepted: false, errorMessage: "Ván đấu chưa sẵn sàng." };
    }
    const player = this.players.find((p) => p.id === playerId);
    if (!player || player.eliminated || !player.connected) {
      return { accepted: false, errorMessage: "Người chơi không hợp lệ." };
    }

    if (action === "SAM_BAO_SAM") {
      if (this.firstPlayMade || this.baoSamPlayerId !== null) {
        return { accepted: false, errorMessage: "Chỉ được Báo Sâm trước khi lá bài đầu tiên được đánh." };
      }
      this.baoSamPlayerId = player.id;
      this.activePlayerId = player.id;
      this.currentCombo = null;
      this.lastPlayPlayerId = null;
      this.lastPlayPlayerName = "";
      this.players.forEach((p) => {
        if (!p.eliminated) p.hasPassed = false;
      });
      player.lastActionLabel = "BÁO SÂM! (x20)";
      this.turnRemainingSeconds = this.config.turnTimeoutSeconds;
      this.lastEventBanner = `🔥 ${player.name} đã BÁO SÂM! Đánh trước — ai chặn được sẽ ăn Đền Sâm!`;
      return { accepted: true, systemAnnouncement: this.lastEventBanner };
    }

    if (this.activePlayerId !== playerId) {
      return { accepted: false, errorMessage: "Chưa đến lượt của bạn." };
    }

    if (action === "SAM_PASS") {
      if (!this.currentCombo || this.lastPlayPlayerId === playerId) {
        return { accepted: false, errorMessage: "Bạn đang mở vòng mới, phải đánh ít nhất 1 bộ bài." };
      }
      return this._handlePassInternal(player, false);
    }

    if (action === "SAM_PLAY") {
      return this._handlePlayInternal(player, cardCodes || []);
    }

    return { accepted: false, errorMessage: "Hành động không hợp lệ cho Sâm Lốc." };
  }

  _handlePlayInternal(player, cardCodes) {
    if (!Array.isArray(cardCodes) || cardCodes.length === 0) {
      return { accepted: false, errorMessage: "Hãy chọn bài trước khi đánh." };
    }
    const unique = [...new Set(cardCodes)];
    if (unique.length !== cardCodes.length) {
      return { accepted: false, errorMessage: "Bộ bài chọn không hợp lệ." };
    }
    const handSet = new Set(player.hand);
    if (!unique.every((c) => handSet.has(c))) {
      return { accepted: false, errorMessage: "Bạn không sở hữu các lá bài đã chọn." };
    }

    const combo = evaluateSamCombo(unique);
    if (!combo) {
      return { accepted: false, errorMessage: "Bộ bài không hợp lệ (chỉ đánh Lẻ, Đôi, Sám cô, Sảnh ≥3 lá hoặc Tứ quý)." };
    }

    const activePrev = this.lastPlayPlayerId === player.id ? null : this.currentCombo;
    if (!canBeatSamCombo(combo, activePrev)) {
      return {
        accepted: false,
        errorMessage: activePrev
          ? `Bộ ${combo.label} không chặn được ${activePrev.label}.`
          : "Bộ bài không hợp lệ."
      };
    }

    // Rule: Thối 2 — cannot finish the hand with a 2
    const remaining = player.hand.filter((c) => !unique.includes(c));
    if (remaining.length === 0 && unique.some((c) => c[0] === "2")) {
      return { accepted: false, errorMessage: "Không được đánh lá 2 cuối cùng (Thối 2)!" };
    }

    // Check Tứ quý chặt 2 instant penalty (+10x betPerCard)
    let chopBanner = null;
    if (isSamChopPlay(combo, activePrev) && this.lastPlayPlayerId) {
      const victim = this.players.find((p) => p.id === this.lastPlayPlayerId);
      if (victim) {
        const penalty = Math.min(victim.chips, this.config.samBetPerCard * 10);
        victim.chips -= penalty;
        player.chips += penalty;
        chopBanner = `⚡ ${player.name} dùng ${combo.label} CHẶT 2 của ${victim.name} (+${formatChips(penalty)} chip)!`;
      }
    }

    // Apply play
    player.hand = remaining;
    player.playedAnyCard = true;
    this.firstPlayMade = true;

    // Check if someone blocked Báo Sâm
    if (this.baoSamPlayerId && this.baoSamPlayerId !== player.id) {
      const samCaller = this.players.find((p) => p.id === this.baoSamPlayerId);
      if (samCaller) {
        this._settleBlockedBaoSam(samCaller, player, combo);
        return { accepted: true, systemAnnouncement: this.winningSummary };
      }
    }

    this.currentCombo = combo;
    this.lastPlayPlayerId = player.id;
    this.lastPlayPlayerName = player.name;
    player.lastActionLabel = remaining.length === 1 ? `${combo.label} • BÁO 1 LÁ!` : combo.label;

    if (remaining.length === 0) {
      this._settleNormalWin(player, this.baoSamPlayerId === player.id);
      return { accepted: true, systemAnnouncement: this.winningSummary };
    }

    const next = this._findNextPlayer(player.id);
    if (!next || next.id === this.lastPlayPlayerId) {
      this._resetTrickFor(player);
      this.lastEventBanner = chopBanner || `${player.name} đánh ${combo.label} và tiếp tục giữ lượt!`;
    } else {
      this.activePlayerId = next.id;
      this.turnRemainingSeconds = this.config.turnTimeoutSeconds;
      const oneCardAlert = remaining.length === 1 ? ` ⚠️ ${player.name} CÒN 1 LÁ!` : "";
      this.lastEventBanner = chopBanner
        ? `${chopBanner} Đến lượt ${next.name}.`
        : `${player.name} đánh ${combo.label}.${oneCardAlert} Đến lượt ${next.name}.`;
    }
    return { accepted: true, systemAnnouncement: chopBanner };
  }

  _handlePassInternal(player, isTimeout) {
    player.hasPassed = true;
    player.lastActionLabel = isTimeout ? "Hết giờ • Bỏ lượt" : "Bỏ lượt";

    const next = this._findNextPlayer(player.id);
    if (!next || next.id === this.lastPlayPlayerId) {
      const controller =
        this.players.find((p) => p.id === this.lastPlayPlayerId && !p.eliminated && p.connected) ||
        this.players.find((p) => !p.eliminated && p.connected);
      if (controller) {
        this._resetTrickFor(controller);
        this.lastEventBanner = `${player.name} bỏ lượt • Cả bàn bỏ qua, ${controller.name} mở vòng mới!`;
      }
    } else {
      this.activePlayerId = next.id;
      this.turnRemainingSeconds = this.config.turnTimeoutSeconds;
      this.lastEventBanner = `${player.name} bỏ lượt • Đến lượt ${next.name}.`;
    }
    return { accepted: true };
  }

  _resetTrickFor(controller) {
    this.currentCombo = null;
    this.lastPlayPlayerId = null;
    this.lastPlayPlayerName = "";
    this.players.forEach((p) => {
      if (!p.eliminated && p.connected) {
        p.hasPassed = false;
        if (p.lastActionLabel.includes("Bỏ lượt")) p.lastActionLabel = "";
      }
    });
    this.activePlayerId = controller.id;
    this.turnRemainingSeconds = this.config.turnTimeoutSeconds;
  }

  _findNextPlayer(fromPlayerId) {
    const idx = this.players.findIndex((p) => p.id === fromPlayerId);
    if (idx < 0) return null;
    for (let step = 1; step <= this.players.length; step++) {
      const cand = this.players[(idx + step) % this.players.length];
      if (!cand.eliminated && cand.connected && !cand.hasPassed) return cand;
    }
    return null;
  }

  onTimerTick() {
    if (this.stage !== "SAM_PLAYING" || !this.activePlayerId) return null;
    this.turnRemainingSeconds = Math.max(0, this.turnRemainingSeconds - 1);
    if (this.turnRemainingSeconds > 0) return null;

    const p = this.players.find((pl) => pl.id === this.activePlayerId);
    if (!p) return null;

    if (this.currentCombo && this.lastPlayPlayerId !== p.id) {
      return this._handlePassInternal(p, true);
    }
    // Opening new trick: auto-play smallest valid card (avoid last 2 if possible)
    const sorted = sortSamCardCodes(p.hand);
    const chosen = sorted.find((c) => !(sorted.length === 1 && c[0] === "2")) || sorted[0];
    if (!chosen) return null;
    if (sorted.length === 1 && chosen[0] === "2") {
      p.hand = [];
      this._settleNormalWin(p, false);
      return { accepted: true, systemAnnouncement: this.winningSummary };
    }
    return this._handlePlayInternal(p, [chosen]);
  }

  _settleInstantWin(winner, reason) {
    const perLoser = this.config.samBetPerCard * 20;
    let totalWon = 0;
    for (const p of this.players) {
      if (p.id === winner.id || p.eliminated) continue;
      const paid = Math.min(p.chips, perLoser);
      p.chips -= paid;
      totalWon += paid;
      p.lastActionLabel = `Thua Ăn trắng (-${formatChips(paid)})`;
      if (p.chips <= 0) p.eliminated = true;
    }
    winner.chips += totalWon;
    winner.wonAmount = totalWon;
    winner.winningHandLabel = reason;
    this._finalizeHand(winner, totalWon, reason, `🏆 ${winner.name} ${reason} (+${formatChips(totalWon)} chip)`);
  }

  _settleBlockedBaoSam(samCaller, blocker, blockingCombo) {
    const activeCount = Math.max(2, this.players.filter((p) => !p.eliminated && p.connected).length);
    const penalty = Math.min(samCaller.chips, this.config.samBetPerCard * 20 * (activeCount - 1));
    samCaller.chips -= penalty;
    blocker.chips += penalty;
    samCaller.lastActionLabel = `Đền Sâm (-${formatChips(penalty)})`;
    blocker.wonAmount = penalty;
    blocker.winningHandLabel = `Chặn Báo Sâm bằng ${blockingCombo.label}!`;
    if (samCaller.chips <= 0) samCaller.eliminated = true;

    const summary = `🛡️ ${blocker.name} chặn đứng Báo Sâm của ${samCaller.name} bằng ${blockingCombo.label} • Ăn Đền Sâm +${formatChips(penalty)} chip!`;
    this._finalizeHand(blocker, penalty, blocker.winningHandLabel, summary);
  }

  _settleNormalWin(winner, isBaoSamWin) {
    const bet = this.config.samBetPerCard;
    let totalWon = 0;
    const notes = [];

    for (const p of this.players) {
      if (p.id === winner.id || p.eliminated) continue;
      let due;
      let label;
      if (isBaoSamWin) {
        due = bet * 20;
        label = "Thua Báo Sâm (x20)";
      } else {
        const cardsLeft = p.hand.length;
        const isCong = !p.playedAnyCard && cardsLeft === 10;
        const twosCount = p.hand.filter((c) => c[0] === "2").length;
        const freq = new Map();
        p.hand.forEach((c) => freq.set(c[0], (freq.get(c[0]) || 0) + 1));
        const quadsCount = [...freq.values()].filter((v) => v === 4).length;
        const baseMult = isCong ? 15 : cardsLeft;
        const extraMult = twosCount * 10 + quadsCount * 10;
        due = bet * (baseMult + extraMult);

        const parts = [];
        if (isCong) parts.push("Cóng x15");
        else parts.push(`Còn ${cardsLeft} lá`);
        if (twosCount > 0) parts.push(`Thối ${twosCount} Heo`);
        if (quadsCount > 0) parts.push(`Thối ${quadsCount} Tứ quý`);
        label = parts.join(" • ");
      }
      const paid = Math.min(p.chips, due);
      p.chips -= paid;
      totalWon += paid;
      p.lastActionLabel = `${label} (-${formatChips(paid)})`;
      notes.push(`${p.name}: -${formatChips(paid)} (${label})`);
      if (p.chips <= 0) p.eliminated = true;
    }

    winner.chips += totalWon;
    winner.wonAmount = totalWon;
    const winLabel = isBaoSamWin ? "Báo Sâm thành công! (x20)" : "Về nhất Sâm Lốc";
    winner.winningHandLabel = winLabel;
    const detail = notes.length > 0 ? ` • ${notes.join(" | ")}` : "";
    const summary = `🏆 ${winner.name} thắng ván #${this.handNumber} (+${formatChips(totalWon)} chip)${detail}`;
    this._finalizeHand(winner, totalWon, winLabel, summary);
  }

  _finalizeHand(winner, totalWon, handLabel, summary) {
    this.lastWinnerId = winner.id;
    this.activePlayerId = null;
    this.winnerIds = [winner.id];
    this.handWinners = [
      {
        playerId: winner.id,
        playerName: winner.name,
        amountWon: totalWon,
        handLabel
      }
    ];
    this.winningSummary = summary;
    this.lastEventBanner = summary;
    const stillPlaying = this.players.filter((p) => p.connected && p.chips > 0);
    this.stage = stillPlaying.length >= 2 ? "SHOWDOWN" : "MATCH_OVER";
  }

  // --- Chip Requests & Host Approval ---
  submitChipRequest(playerId, amount, note = "") {
    const p = this.players.find((pl) => pl.id === playerId);
    if (!p) return { accepted: false, errorMessage: "Không tìm thấy người chơi." };
    const amt = Math.floor(Number(amount) || 0);
    if (amt < 10 || amt > 1000000) {
      return { accepted: false, errorMessage: "Số chip yêu cầu phải từ 10 đến 1,000,000." };
    }
    this.chipSeq += 1;
    const req = {
      id: `chip_${this.chipSeq}_${Date.now()}`,
      playerId: p.id,
      playerName: p.name,
      amount: amt,
      currentChips: p.chips,
      note: String(note || "").trim().slice(0, 80),
      createdAtMs: Date.now()
    };
    this.pendingChipRequests.push(req);
    this.lastEventBanner = `${p.name} xin thêm ${formatChips(amt)} chip — đang chờ chủ phòng duyệt.`;
    return { accepted: true, systemAnnouncement: this.lastEventBanner };
  }

  hostAddChipsDirect(hostId, amount) {
    const p = this.players.find((pl) => pl.id === hostId && pl.host);
    if (!p) return { accepted: false, errorMessage: "Chỉ chủ phòng mới có thể tự cộng chip." };
    const amt = Math.floor(Number(amount) || 0);
    if (amt < 10 || amt > 1000000) {
      return { accepted: false, errorMessage: "Số chip thêm phải từ 10 đến 1,000,000." };
    }
    p.chips += amt;
    if (p.chips > 0 && p.eliminated) p.eliminated = false;
    this.lastEventBanner = `Chủ phòng ${p.name} đã tự nạp +${formatChips(amt)} chip.`;
    return { accepted: true, systemAnnouncement: this.lastEventBanner };
  }

  resolveChipRequest(requestId, approved) {
    const idx = this.pendingChipRequests.findIndex((r) => r.id === requestId);
    if (idx < 0) return { accepted: false, errorMessage: "Yêu cầu không còn tồn tại." };
    const req = this.pendingChipRequests.splice(idx, 1)[0];
    const p = this.players.find((pl) => pl.id === req.playerId);
    if (!p) return { accepted: false, errorMessage: "Người chơi đã rời bàn." };

    if (approved) {
      p.chips += req.amount;
      if (p.chips > 0 && p.eliminated) p.eliminated = false;
      this.lastEventBanner = `Chủ phòng đã DUYỆT +${formatChips(req.amount)} chip cho ${p.name}!`;
    } else {
      this.lastEventBanner = `Chủ phòng đã từ chối yêu cầu thêm ${formatChips(req.amount)} chip của ${p.name}.`;
    }
    return { accepted: true, systemAnnouncement: this.lastEventBanner };
  }

  buildPublicSnapshot() {
    return this.buildSnapshotForPlayer("");
  }

  buildSnapshotForPlayer(viewerId) {
    const revealAll = this.stage === "SHOWDOWN" || this.stage === "MATCH_OVER";
    return {
      roomId: this.roomId,
      roomName: this.config.roomName,
      gameType: "SAM_LOC",
      samBetPerCard: this.config.samBetPerCard,
      hasPassword: Boolean(this.config.password),
      isLocked: this.isLocked,
      startingChips: this.config.startingChips,
      smallBlind: this.config.smallBlind,
      bigBlind: this.config.bigBlind,
      turnTimeoutSeconds: this.config.turnTimeoutSeconds,
      maxPlayers: this.config.maxPlayers,
      stage: this.stage,
      handNumber: this.handNumber,
      pot: this.config.samBetPerCard,
      currentBet: 0,
      minRaiseIncrement: 0,
      communityCards: this.currentCombo ? [...this.currentCombo.cards] : [],
      activePlayerId: this.activePlayerId || "",
      turnRemainingSeconds: this.turnRemainingSeconds,
      samLastPlayPlayerId: this.lastPlayPlayerId || "",
      samLastPlayPlayerName: this.lastPlayPlayerName || "",
      samLastPlayLabel: this.currentCombo ? this.currentCombo.label : "",
      samBaoSamPlayerId: this.baoSamPlayerId || "",
      samCanBaoSam: this.stage === "SAM_PLAYING" && !this.firstPlayMade && this.baoSamPlayerId === null,
      players: this.players.map((p) => {
        const showCards = (viewerId && p.id === viewerId) || revealAll;
        return {
          id: p.id,
          name: p.name,
          seatIndex: p.seatIndex,
          chips: p.chips,
          currentBet: 0,
          totalHandContribution: 0,
          host: p.host,
          connected: p.connected,
          folded: p.hasPassed,
          allIn: false,
          eliminated: p.eliminated,
          dealer: p.id === this.lastWinnerId,
          smallBlind: false,
          bigBlind: false,
          hasHoleCards: p.hand.length > 0,
          visibleCards: showCards ? [...p.hand] : [],
          cardCount: p.hand.length,
          hasPassed: p.hasPassed,
          lastActionLabel: p.lastActionLabel,
          winningHandLabel: p.winningHandLabel,
          wonAmount: p.wonAmount
        };
      }),
      winnerIds: [...this.winnerIds],
      handWinners: this.handWinners.map((w) => ({ ...w })),
      winningSummary: this.winningSummary,
      lastEventBanner: this.lastEventBanner,
      pendingChipRequests: this.pendingChipRequests.map((r) => ({ ...r })),
      selfPlayerId: viewerId || ""
    };
  }
}

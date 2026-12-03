// Full Texas Hold'em Poker Engine & 7-card Hand Evaluator (1:1 protocol parity with Android PokerGameEngine.kt)

export const SUITS = [
  { code: "S", symbol: "♠", isRed: false },
  { code: "H", symbol: "♥", isRed: true },
  { code: "D", symbol: "♦", isRed: true },
  { code: "C", symbol: "♣", isRed: false }
];

export const RANKS = [
  { value: 2, code: "2", display: "2" },
  { value: 3, code: "3", display: "3" },
  { value: 4, code: "4", display: "4" },
  { value: 5, code: "5", display: "5" },
  { value: 6, code: "6", display: "6" },
  { value: 7, code: "7", display: "7" },
  { value: 8, code: "8", display: "8" },
  { value: 9, code: "9", display: "9" },
  { value: 10, code: "T", display: "10" },
  { value: 11, code: "J", display: "J" },
  { value: 12, code: "Q", display: "Q" },
  { value: 13, code: "K", display: "K" },
  { value: 14, code: "A", display: "A" }
];

export const HAND_CATEGORIES = [
  { rankValue: 0, key: "HIGH_CARD", viName: "Mậu thầu" },
  { rankValue: 1, key: "ONE_PAIR", viName: "Một đôi" },
  { rankValue: 2, key: "TWO_PAIR", viName: "Hai đôi" },
  { rankValue: 3, key: "THREE_OF_A_KIND", viName: "Sám cô" },
  { rankValue: 4, key: "STRAIGHT", viName: "Sảnh" },
  { rankValue: 5, key: "FLUSH", viName: "Thùng" },
  { rankValue: 6, key: "FULL_HOUSE", viName: "Cù lũ" },
  { rankValue: 7, key: "FOUR_OF_A_KIND", viName: "Tứ quý" },
  { rankValue: 8, key: "STRAIGHT_FLUSH", viName: "Thùng phá sảnh" },
  { rankValue: 9, key: "ROYAL_FLUSH", viName: "Thùng phá sảnh lớn" }
];

export const STAGE_LABELS = {
  LOBBY: "Phòng chờ",
  PREFLOP: "Pre-Flop",
  FLOP: "Flop",
  TURN: "Turn",
  RIVER: "River",
  SAM_PLAYING: "Sâm Lốc",
  SHOWDOWN: "Lật bài",
  MATCH_OVER: "Kết thúc trận"
};

export function parseCardCode(code) {
  if (!code || code.length !== 2) return null;
  const rank = RANKS.find((r) => r.code === code[0]);
  const suit = SUITS.find((s) => s.code === code[1]);
  if (!rank || !suit) return null;
  return { rank, suit, wireCode: code };
}

export function formatChips(n) {
  return Number(n || 0).toLocaleString("en-US");
}

function compareEval(a, b) {
  if (a.category.rankValue !== b.category.rankValue) {
    return a.category.rankValue - b.category.rankValue;
  }
  const len = Math.max(a.tiebreakers.length, b.tiebreakers.length);
  for (let i = 0; i < len; i++) {
    const av = a.tiebreakers[i] ?? 0;
    const bv = b.tiebreakers[i] ?? 0;
    if (av !== bv) return av - bv;
  }
  return 0;
}

function evaluateFiveCards(cards) {
  const rankValues = cards.map((c) => c.rank.value).sort((a, b) => b - a);
  const isFlush = cards.every((c) => c.suit.code === cards[0].suit.code);

  const uniqueDesc = [...new Set(rankValues)];
  let isStraight = false;
  let straightHigh = 0;
  if (uniqueDesc.length === 5) {
    if (uniqueDesc[0] - uniqueDesc[4] === 4) {
      isStraight = true;
      straightHigh = uniqueDesc[0];
    } else if (
      uniqueDesc[0] === 14 &&
      uniqueDesc[1] === 5 &&
      uniqueDesc[2] === 4 &&
      uniqueDesc[3] === 3 &&
      uniqueDesc[4] === 2
    ) {
      isStraight = true;
      straightHigh = 5;
    }
  }

  const freqMap = new Map();
  for (const v of rankValues) {
    freqMap.set(v, (freqMap.get(v) || 0) + 1);
  }
  const groups = [...freqMap.entries()].sort((a, b) => {
    if (b[1] !== a[1]) return b[1] - a[1];
    return b[0] - a[0];
  });

  if (isFlush && isStraight) {
    return {
      category: straightHigh === 14 ? HAND_CATEGORIES[9] : HAND_CATEGORIES[8],
      tiebreakers: [straightHigh]
    };
  }
  if (groups[0][1] === 4) {
    return {
      category: HAND_CATEGORIES[7],
      tiebreakers: [groups[0][0], groups[1][0]]
    };
  }
  if (groups[0][1] === 3 && groups[1][1] === 2) {
    return {
      category: HAND_CATEGORIES[6],
      tiebreakers: [groups[0][0], groups[1][0]]
    };
  }
  if (isFlush) {
    return {
      category: HAND_CATEGORIES[5],
      tiebreakers: rankValues
    };
  }
  if (isStraight) {
    return {
      category: HAND_CATEGORIES[4],
      tiebreakers: [straightHigh]
    };
  }
  if (groups[0][1] === 3) {
    const kickers = groups.slice(1).map((g) => g[0]);
    return {
      category: HAND_CATEGORIES[3],
      tiebreakers: [groups[0][0], ...kickers]
    };
  }
  if (groups[0][1] === 2 && groups[1][1] === 2) {
    const highPair = Math.max(groups[0][0], groups[1][0]);
    const lowPair = Math.min(groups[0][0], groups[1][0]);
    return {
      category: HAND_CATEGORIES[2],
      tiebreakers: [highPair, lowPair, groups[2][0]]
    };
  }
  if (groups[0][1] === 2) {
    const kickers = groups.slice(1).map((g) => g[0]);
    return {
      category: HAND_CATEGORIES[1],
      tiebreakers: [groups[0][0], ...kickers]
    };
  }
  return {
    category: HAND_CATEGORIES[0],
    tiebreakers: rankValues
  };
}

export function evaluateBestHand(cards) {
  if (cards.length < 5) {
    return { category: HAND_CATEGORIES[0], tiebreakers: cards.map((c) => c.rank.value).sort((a, b) => b - a) };
  }
  let best = null;
  const n = cards.length;
  for (let a = 0; a < n - 4; a++) {
    for (let b = a + 1; b < n - 3; b++) {
      for (let c = b + 1; c < n - 2; c++) {
        for (let d = c + 1; d < n - 1; d++) {
          for (let e = d + 1; e < n; e++) {
            const ev = evaluateFiveCards([cards[a], cards[b], cards[c], cards[d], cards[e]]);
            if (!best || compareEval(ev, best) > 0) {
              best = ev;
            }
          }
        }
      }
    }
  }
  return best;
}

function cryptoShuffle(arr) {
  const randomUint = () => {
    if (typeof globalThis.crypto !== "undefined" && globalThis.crypto.getRandomValues) {
      const buf = new Uint32Array(1);
      globalThis.crypto.getRandomValues(buf);
      return buf[0] / 0x100000000;
    }
    return Math.random();
  };
  for (let i = arr.length - 1; i > 0; i--) {
    const j = Math.floor(randomUint() * (i + 1));
    [arr[i], arr[j]] = [arr[j], arr[i]];
  }
}

function randomShortId(len = 8) {
  const chars = "abcdefghijklmnopqrstuvwxyz0123456789";
  let out = "";
  for (let i = 0; i < len; i++) {
    out += chars[Math.floor(Math.random() * chars.length)];
  }
  return out;
}

export class PokerGameEngine {
  constructor(roomId, config) {
    this.roomId = roomId;
    const startingChips = Math.max(100, Math.min(1000000, Number(config.startingChips) || 2000));
    const smallBlind = Math.max(5, Math.floor(startingChips / 100));
    this.config = {
      roomName: String(config.roomName || "Cafe Poker").trim().slice(0, 40) || "Cafe Poker",
      password: String(config.password || "").trim(),
      hasPassword: Boolean(String(config.password || "").trim()),
      startingChips,
      smallBlind,
      bigBlind: smallBlind * 2,
      turnTimeoutSeconds: Math.max(10, Math.min(90, Number(config.turnTimeoutSeconds) || 30)),
      maxPlayers: Math.max(2, Math.min(8, Number(config.maxPlayers) || 8))
    };

    this.players = [];
    this.deck = [];
    this.communityCards = [];
    this.isLocked = false;
    this.stage = "LOBBY";
    this.handNumber = 0;

    this.dealerPlayerId = null;
    this.smallBlindPlayerId = null;
    this.bigBlindPlayerId = null;
    this.activePlayerId = null;
    this.turnRemainingSeconds = this.config.turnTimeoutSeconds;
    this.currentBet = 0;
    this.minRaiseIncrement = this.config.bigBlind;
    this.pot = 0;
    this.winnerIds = [];
    this.handWinners = [];
    this.winningSummary = "";
    this.lastEventBanner = "Đang chờ người chơi tham gia...";
    this.pendingChipRequests = [];
  }

  hasPlayer(playerId) {
    return this.players.some((p) => p.id === playerId);
  }

  getMemberIds() {
    return this.players.map((p) => p.id);
  }

  getPlayerHoleCardCodes(playerId) {
    const p = this.players.find((pl) => pl.id === playerId);
    return p ? p.holeCards.map((c) => c.wireCode) : [];
  }

  canJoin() {
    return !this.isLocked && this.stage === "LOBBY" && this.players.length < this.config.maxPlayers;
  }

  addPlayer(id, rawName, isHost) {
    if (this.isLocked || this.stage !== "LOBBY") {
      return { accepted: false, errorMessage: "Phòng đã khóa vì ván đấu đang diễn ra." };
    }
    if (this.players.length >= this.config.maxPlayers) {
      return { accepted: false, errorMessage: `Phòng đã đủ ${this.config.maxPlayers} người chơi.` };
    }
    const cleanBase = String(rawName || "").trim().slice(0, 20) || "Người chơi";
    let finalName = cleanBase;
    let suffix = 2;
    while (this.players.some((p) => p.name.toLowerCase() === finalName.toLowerCase())) {
      finalName = `${cleanBase.slice(0, 16)} #${suffix}`;
      suffix++;
    }
    const usedSeats = new Set(this.players.map((p) => p.seatIndex));
    let seatIndex = 0;
    while (usedSeats.has(seatIndex) && seatIndex < this.config.maxPlayers) seatIndex++;

    this.players.push({
      id,
      name: finalName,
      seatIndex,
      isHost: Boolean(isHost),
      isConnected: true,
      chips: this.config.startingChips,
      currentBet: 0,
      totalHandContribution: 0,
      isFolded: false,
      isAllIn: false,
      isEliminated: false,
      actedThisStreet: false,
      holeCards: [],
      lastActionLabel: "",
      winningHandLabel: "",
      wonAmount: 0
    });
    this.players.sort((a, b) => a.seatIndex - b.seatIndex);
    this.lastEventBanner = `${finalName} đã tham gia phòng.`;
    return { accepted: true, systemAnnouncement: `${finalName} đã vào bàn.` };
  }

  removeOrDisconnectPlayer(playerId) {
    const idx = this.players.findIndex((p) => p.id === playerId);
    if (idx < 0) return { accepted: false };
    const player = this.players[idx];

    if (this.stage === "LOBBY") {
      this.players.splice(idx, 1);
      this.lastEventBanner = `${player.name} đã rời phòng.`;
      return { accepted: true, systemAnnouncement: `${player.name} đã rời phòng chờ.` };
    }

    player.isConnected = false;
    const name = player.name;
    if (this.activePlayerId === playerId && this._isBettingStage()) {
      const autoAction = player.currentBet >= this.currentBet ? "CHECK" : "FOLD";
      const res = this.applyAction(playerId, autoAction, null, true);
      const actionVi = autoAction === "CHECK" ? "tự xem bài" : "tự bỏ bài";
      return {
        accepted: true,
        systemAnnouncement: `${name} mất kết nối (${actionVi}).${res.systemAnnouncement ? " " + res.systemAnnouncement : ""}`
      };
    }
    this.lastEventBanner = `${name} đã ngắt kết nối.`;
    return { accepted: true, systemAnnouncement: `${name} đã ngắt kết nối khỏi bàn.` };
  }

  startGame() {
    if (this.stage !== "LOBBY") {
      return { accepted: false, errorMessage: "Ván đấu đã bắt đầu." };
    }
    if (this.players.length < 2) {
      return { accepted: false, errorMessage: "Cần ít nhất 2 người chơi để bắt đầu." };
    }
    this.isLocked = true;
    const dealRes = this._startNewHandInternal();
    return {
      accepted: true,
      systemAnnouncement: `Phòng đã khóa — không nhận thêm người chơi. ${dealRes.systemAnnouncement || ""}`.trim()
    };
  }

  dealNextHand() {
    if (this.stage !== "SHOWDOWN" && this.stage !== "MATCH_OVER") {
      return { accepted: false, errorMessage: "Chưa thể chia ván mới lúc này." };
    }
    const alive = this.players.filter((p) => p.chips > 0 && p.isConnected);
    if (alive.length < 2) {
      this._finishMatch();
      return {
        accepted: false,
        errorMessage: "Cần ít nhất 2 người còn chip để tiếp tục (người hết chip có thể xin thêm chip).",
        systemAnnouncement: this.winningSummary
      };
    }
    return this._startNewHandInternal();
  }

  submitChipRequest(playerId, amount, note = "") {
    const player = this.players.find((p) => p.id === playerId);
    if (!player) return { accepted: false, errorMessage: "Không tìm thấy người chơi." };
    const amt = Math.floor(Number(amount) || 0);
    if (amt < 10 || amt > 1000000) {
      return { accepted: false, errorMessage: "Số chip yêu cầu phải từ 10 đến 1,000,000." };
    }
    const cleanNote = String(note || "").trim().slice(0, 80);
    this.pendingChipRequests = this.pendingChipRequests.filter((r) => r.playerId !== playerId);
    this.pendingChipRequests.push({
      id: randomShortId(8),
      playerId: player.id,
      playerName: player.name,
      amount: amt,
      currentChips: player.chips,
      note: cleanNote,
      createdAtMs: Date.now()
    });
    const noteSuffix = cleanNote ? ` ("${cleanNote}")` : "";
    return {
      accepted: true,
      systemAnnouncement: `${player.name} yêu cầu thêm ${formatChips(amt)} chip${noteSuffix}.`
    };
  }

  resolveChipRequest(requestId, approved) {
    const idx = this.pendingChipRequests.findIndex((r) => r.id === requestId);
    if (idx < 0) return { accepted: false, errorMessage: "Yêu cầu thêm chip không còn tồn tại." };
    const [req] = this.pendingChipRequests.splice(idx, 1);
    const player = this.players.find((p) => p.id === req.playerId);
    if (!player) return { accepted: false, errorMessage: "Người chơi không còn trong bàn." };

    if (approved) {
      player.chips += req.amount;
      if (this.stage === "SHOWDOWN" || this.stage === "MATCH_OVER" || this.stage === "LOBBY") {
        player.isEliminated = false;
      }
      const msg = `Chủ phòng đã ĐỒNG Ý cộng +${formatChips(req.amount)} chip cho ${player.name} (hiện có ${formatChips(player.chips)} chip).`;
      this.lastEventBanner = msg;
      return { accepted: true, request: req, approved: true, systemAnnouncement: msg };
    } else {
      const msg = `Chủ phòng đã TỪ CHỐI yêu cầu thêm ${formatChips(req.amount)} chip của ${player.name}.`;
      this.lastEventBanner = msg;
      return { accepted: true, request: req, approved: false, systemAnnouncement: msg };
    }
  }

  hostAddChipsDirect(hostPlayerId, amount) {
    const host = this.players.find((p) => p.id === hostPlayerId && p.isHost);
    if (!host) return { accepted: false, errorMessage: "Chỉ chủ phòng mới có quyền này." };
    const amt = Math.floor(Number(amount) || 0);
    if (amt < 10 || amt > 1000000) {
      return { accepted: false, errorMessage: "Số chip thêm phải từ 10 đến 1,000,000." };
    }
    host.chips += amt;
    if (this.stage === "SHOWDOWN" || this.stage === "MATCH_OVER" || this.stage === "LOBBY") {
      host.isEliminated = false;
    }
    const msg = `Chủ phòng ${host.name} đã thêm +${formatChips(amt)} chip (hiện có ${formatChips(host.chips)} chip).`;
    this.lastEventBanner = msg;
    return { accepted: true, systemAnnouncement: msg };
  }

  resetMatch() {
    if (this.stage !== "MATCH_OVER") {
      return { accepted: false, errorMessage: "Trận đấu chưa kết thúc." };
    }
    const connected = this.players.filter((p) => p.isConnected);
    if (connected.length < 2) {
      return { accepted: false, errorMessage: "Cần tối thiểu 2 người kết nối để chơi lại." };
    }
    this.players = this.players.filter((p) => p.isConnected);
    for (const p of this.players) {
      p.chips = this.config.startingChips;
      p.isEliminated = false;
    }
    this.handNumber = 0;
    this.dealerPlayerId = null;
    const dealRes = this._startNewHandInternal();
    return {
      accepted: true,
      systemAnnouncement: `Đã chia lại ${formatChips(this.config.startingChips)} chip cho cả bàn. ${dealRes.systemAnnouncement || ""}`.trim()
    };
  }

  applyAction(playerId, action, raiseToAmount = null, forceDisconnected = false) {
    if (!this._isBettingStage()) {
      return { accepted: false, errorMessage: "Hiện không trong lượt đặt cược." };
    }
    if (this.activePlayerId !== playerId) {
      return { accepted: false, errorMessage: "Chưa đến lượt của bạn." };
    }
    const player = this.players.find((p) => p.id === playerId);
    if (!player) return { accepted: false, errorMessage: "Không tìm thấy người chơi." };
    if (!forceDisconnected && (!player.isConnected || player.isFolded || player.isAllIn)) {
      return { accepted: false, errorMessage: "Không thể hành động." };
    }

    const toCall = Math.max(0, this.currentBet - player.currentBet);
    const maxTotalBet = player.currentBet + player.chips;

    switch (action) {
      case "FOLD":
        player.isFolded = true;
        player.actedThisStreet = true;
        player.lastActionLabel = "Bỏ bài";
        this.lastEventBanner = `${player.name} bỏ bài.`;
        break;

      case "CHECK":
        if (toCall > 0) {
          return { accepted: false, errorMessage: `Cần theo ${toCall} chip hoặc bỏ bài.` };
        }
        player.actedThisStreet = true;
        player.lastActionLabel = "Xem bài";
        this.lastEventBanner = `${player.name} xem bài.`;
        break;

      case "CALL": {
        const paid = Math.min(toCall, player.chips);
        player.chips -= paid;
        player.currentBet += paid;
        player.totalHandContribution += paid;
        this.pot += paid;
        player.actedThisStreet = true;
        if (player.chips === 0) {
          player.isAllIn = true;
          player.lastActionLabel = `All-in ${player.currentBet}`;
          this.lastEventBanner = `${player.name} theo tất tay (${player.currentBet}).`;
        } else {
          player.lastActionLabel = paid === 0 ? "Xem bài" : `Theo ${paid}`;
          this.lastEventBanner = `${player.name} theo ${paid} chip.`;
        }
        break;
      }

      case "BET":
      case "RAISE": {
        const minTarget = this.currentBet === 0 ? this.config.bigBlind : this.currentBet + this.minRaiseIncrement;
        const desired = raiseToAmount != null ? Number(raiseToAmount) : minTarget;
        const clampedMin = Math.min(minTarget, maxTotalBet);
        const target = Math.max(clampedMin, Math.min(desired, maxTotalBet));
        const needed = Math.max(0, target - player.currentBet);
        if (needed <= 0) return { accepted: false, errorMessage: "Mức cược không hợp lệ." };

        const previousBet = this.currentBet;
        player.chips -= needed;
        player.currentBet += needed;
        player.totalHandContribution += needed;
        this.pot += needed;
        player.actedThisStreet = true;

        const raiseDelta = player.currentBet - previousBet;
        if (player.currentBet > previousBet) {
          this.currentBet = player.currentBet;
          if (raiseDelta >= this.minRaiseIncrement) {
            this.minRaiseIncrement = raiseDelta;
            this._resetOtherPlayersActed(player.id);
          } else if (previousBet === 0) {
            this._resetOtherPlayersActed(player.id);
          }
        }

        if (player.chips === 0) {
          player.isAllIn = true;
          player.lastActionLabel = `All-in ${player.currentBet}`;
          this.lastEventBanner = `${player.name} tất tay ${player.currentBet} chip!`;
        } else {
          const verb = previousBet === 0 ? "Cược" : "Tố";
          player.lastActionLabel = `${verb} ${player.currentBet}`;
          this.lastEventBanner = `${player.name} ${verb} lên ${player.currentBet} chip.`;
        }
        break;
      }

      case "ALL_IN": {
        const paid = player.chips;
        if (paid <= 0) return { accepted: false, errorMessage: "Bạn đã hết chip." };
        const previousBet = this.currentBet;
        player.chips = 0;
        player.currentBet += paid;
        player.totalHandContribution += paid;
        this.pot += paid;
        player.isAllIn = true;
        player.actedThisStreet = true;

        const raiseDelta = player.currentBet - previousBet;
        if (player.currentBet > previousBet) {
          this.currentBet = player.currentBet;
          if (raiseDelta >= this.minRaiseIncrement || previousBet === 0) {
            this.minRaiseIncrement = Math.max(this.minRaiseIncrement, raiseDelta);
            this._resetOtherPlayersActed(player.id);
          }
        }
        player.lastActionLabel = `All-in ${player.currentBet}`;
        this.lastEventBanner = `${player.name} tất tay ${player.currentBet} chip!`;
        break;
      }

      default:
        return { accepted: false, errorMessage: "Hành động không hợp lệ." };
    }

    const announcement = this._advanceStateAfterAction();
    return { accepted: true, systemAnnouncement: announcement };
  }

  onTimerTick() {
    if (!this._isBettingStage() || !this.activePlayerId) return null;
    if (this.turnRemainingSeconds > 1) {
      this.turnRemainingSeconds--;
      return null;
    }
    const player = this.players.find((p) => p.id === this.activePlayerId);
    if (!player) return null;
    const autoAction = player.currentBet >= this.currentBet ? "CHECK" : "FOLD";
    const res = this.applyAction(player.id, autoAction, null);
    const timeoutText =
      autoAction === "CHECK"
        ? `${player.name} hết giờ — tự động Xem bài.`
        : `${player.name} hết giờ — tự động Bỏ bài.`;
    return {
      accepted: true,
      systemAnnouncement: [timeoutText, res.systemAnnouncement].filter(Boolean).join(" ")
    };
  }

  _startNewHandInternal() {
    for (const p of this.players) {
      p.currentBet = 0;
      p.totalHandContribution = 0;
      p.isFolded = false;
      p.isAllIn = false;
      p.actedThisStreet = false;
      p.holeCards = [];
      p.lastActionLabel = "";
      p.winningHandLabel = "";
      p.wonAmount = 0;
      p.isEliminated = p.chips <= 0 || !p.isConnected;
      if (p.isEliminated) p.isFolded = true;
    }

    const activeContestants = this.players.filter((p) => !p.isEliminated);
    if (activeContestants.length < 2) {
      this._finishMatch();
      return { accepted: true, systemAnnouncement: this.winningSummary };
    }

    this.handNumber++;
    this.communityCards = [];
    this.pot = 0;
    this.currentBet = 0;
    this.minRaiseIncrement = this.config.bigBlind;
    this.winnerIds = [];
    this.handWinners = [];
    this.winningSummary = "";

    this.deck = [];
    for (const suit of SUITS) {
      for (const rank of RANKS) {
        this.deck.push({ rank, suit, wireCode: `${rank.code}${suit.code}` });
      }
    }
    cryptoShuffle(this.deck);

    const dealer =
      this.dealerPlayerId == null
        ? activeContestants[0]
        : this._nextActiveAfter(this.dealerPlayerId, activeContestants);
    this.dealerPlayerId = dealer.id;

    let sbPlayer;
    let bbPlayer;
    if (activeContestants.length === 2) {
      sbPlayer = dealer;
      bbPlayer = this._nextActiveAfter(dealer.id, activeContestants);
    } else {
      sbPlayer = this._nextActiveAfter(dealer.id, activeContestants);
      bbPlayer = this._nextActiveAfter(sbPlayer.id, activeContestants);
    }
    this.smallBlindPlayerId = sbPlayer.id;
    this.bigBlindPlayerId = bbPlayer.id;

    for (let r = 0; r < 2; r++) {
      for (const p of activeContestants) {
        p.holeCards.push(this.deck.shift());
      }
    }

    this._postBlind(sbPlayer, this.config.smallBlind, "SB");
    this._postBlind(bbPlayer, this.config.bigBlind, "BB");

    this.currentBet = Math.max(sbPlayer.currentBet, bbPlayer.currentBet);
    this.minRaiseIncrement = this.config.bigBlind;
    this.stage = "PREFLOP";

    const firstToAct =
      activeContestants.length === 2
        ? sbPlayer
        : this._nextActiveAfter(bbPlayer.id, activeContestants);
    const nextTurn = this._findNextActionableFrom(firstToAct.id, true);
    if (!nextTurn || (this._countCanActPlayers() <= 1 && this._allNonFoldedMatchedOrAllIn())) {
      this._runOutRemainingStreetsToShowdown();
    } else {
      this.activePlayerId = nextTurn.id;
      this.turnRemainingSeconds = this.config.turnTimeoutSeconds;
      this.lastEventBanner = `Ván #${this.handNumber} — Mù ${this.config.smallBlind}/${this.config.bigBlind}`;
    }

    return {
      accepted: true,
      systemAnnouncement: `Bắt đầu ván #${this.handNumber} (SB: ${sbPlayer.name}, BB: ${bbPlayer.name}).`
    };
  }

  _postBlind(player, amount, label) {
    const actual = Math.min(amount, player.chips);
    player.chips -= actual;
    player.currentBet += actual;
    player.totalHandContribution += actual;
    this.pot += actual;
    if (player.chips === 0) {
      player.isAllIn = true;
      player.lastActionLabel = `${label} (All-in)`;
    } else {
      player.lastActionLabel = `${label} ${actual}`;
    }
  }

  _resetOtherPlayersActed(exceptId) {
    for (const p of this.players) {
      if (p.id !== exceptId && !p.isFolded && !p.isAllIn && !p.isEliminated) {
        p.actedThisStreet = false;
      }
    }
  }

  _advanceStateAfterAction() {
    const remaining = this.players.filter((p) => !p.isFolded && !p.isEliminated);
    if (remaining.length === 1) {
      const sole = remaining[0];
      sole.chips += this.pot;
      sole.wonAmount = this.pot;
      sole.winningHandLabel = "Đối thủ bỏ bài";
      this.winnerIds = [sole.id];
      this.handWinners = [
        {
          playerId: sole.id,
          playerName: sole.name,
          amountWon: this.pot,
          handLabel: "Đối thủ bỏ bài"
        }
      ];
      this.winningSummary = `${sole.name} thắng ${formatChips(this.pot)} chip (các người chơi khác bỏ bài).`;
      this.lastEventBanner = this.winningSummary;
      this.activePlayerId = null;
      this.stage = "SHOWDOWN";
      this._checkMatchOver();
      return this.winningSummary;
    }

    if (this._isStreetComplete()) {
      return this._advanceToNextStreet();
    }

    const next = this._findNextActionableFrom(this.activePlayerId, false);
    if (!next) return this._advanceToNextStreet();
    this.activePlayerId = next.id;
    this.turnRemainingSeconds = this.config.turnTimeoutSeconds;
    return null;
  }

  _isStreetComplete() {
    const activeNotAllIn = this.players.filter((p) => !p.isFolded && !p.isAllIn && !p.isEliminated);
    if (activeNotAllIn.length === 0) return true;
    return activeNotAllIn.every((p) => p.actedThisStreet && p.currentBet === this.currentBet);
  }

  _allNonFoldedMatchedOrAllIn() {
    const nonFolded = this.players.filter((p) => !p.isFolded && !p.isEliminated);
    return nonFolded.every((p) => p.isAllIn || p.currentBet === this.currentBet);
  }

  _countCanActPlayers() {
    return this.players.filter((p) => !p.isFolded && !p.isAllIn && !p.isEliminated && p.isConnected).length;
  }

  _advanceToNextStreet() {
    for (const p of this.players) {
      p.currentBet = 0;
      p.actedThisStreet = false;
      if (!p.isFolded && !p.isAllIn && !p.isEliminated) p.lastActionLabel = "";
    }
    this.currentBet = 0;
    this.minRaiseIncrement = this.config.bigBlind;

    if (this.stage === "PREFLOP") {
      this._dealCommunityCards(3);
      this.stage = "FLOP";
    } else if (this.stage === "FLOP") {
      this._dealCommunityCards(1);
      this.stage = "TURN";
    } else if (this.stage === "TURN") {
      this._dealCommunityCards(1);
      this.stage = "RIVER";
    } else if (this.stage === "RIVER") {
      return this._resolveShowdown();
    } else {
      return null;
    }

    if (this._countCanActPlayers() <= 1) {
      return this._runOutRemainingStreetsToShowdown();
    }

    const startId = this.dealerPlayerId || this.players[0].id;
    const firstToAct = this._findNextActionableFrom(startId, false);
    if (!firstToAct) return this._runOutRemainingStreetsToShowdown();

    this.activePlayerId = firstToAct.id;
    this.turnRemainingSeconds = this.config.turnTimeoutSeconds;
    this.lastEventBanner = `Vòng ${STAGE_LABELS[this.stage] || this.stage} — Pot ${this.pot} chip`;
    return null;
  }

  _runOutRemainingStreetsToShowdown() {
    while (this.communityCards.length < 5 && this.deck.length > 0) {
      this.communityCards.push(this.deck.shift());
    }
    return this._resolveShowdown();
  }

  _dealCommunityCards(count) {
    if (this.deck.length > 0) this.deck.shift(); // burn
    for (let i = 0; i < count; i++) {
      if (this.deck.length > 0) this.communityCards.push(this.deck.shift());
    }
  }

  _resolveShowdown() {
    this.stage = "SHOWDOWN";
    this.activePlayerId = null;

    const contenders = this.players.filter((p) => !p.isFolded && !p.isEliminated);
    const evals = new Map();
    for (const p of contenders) {
      evals.set(p.id, evaluateBestHand([...p.holeCards, ...this.communityCards]));
    }

    const levels = [...new Set(this.players.map((p) => p.totalHandContribution).filter((v) => v > 0))].sort(
      (a, b) => a - b
    );
    let prev = 0;
    const winTotals = new Map();
    const allWinners = new Set();

    for (const level of levels) {
      const slice = level - prev;
      const contributors = this.players.filter((p) => p.totalHandContribution >= level);
      const tierPot = slice * contributors.length;
      prev = level;
      if (tierPot <= 0) continue;

      const eligible = contributors.filter((p) => !p.isFolded && !p.isEliminated);
      if (eligible.length === 0) continue;

      let bestEval = evals.get(eligible[0].id);
      for (const p of eligible.slice(1)) {
        const ev = evals.get(p.id);
        if (compareEval(ev, bestEval) > 0) bestEval = ev;
      }
      const tierWinners = eligible.filter((p) => compareEval(evals.get(p.id), bestEval) === 0);
      const share = Math.floor(tierPot / tierWinners.length);
      let rem = tierPot % tierWinners.length;

      const ordered = this._orderClockwiseFromDealer(tierWinners);
      for (const w of ordered) {
        const extra = rem > 0 ? (rem--, 1) : 0;
        const award = share + extra;
        w.chips += award;
        winTotals.set(w.id, (winTotals.get(w.id) || 0) + award);
        allWinners.add(w.id);
      }
    }

    for (const p of this.players) {
      const ev = evals.get(p.id);
      if (ev) p.winningHandLabel = ev.category.viName;
      p.wonAmount = winTotals.get(p.id) || 0;
    }

    this.winnerIds = [...allWinners];
    this.handWinners = this.winnerIds
      .map((id) => {
        const p = this.players.find((pl) => pl.id === id);
        if (!p) return null;
        return {
          playerId: p.id,
          playerName: p.name,
          amountWon: winTotals.get(id) || 0,
          handLabel: evals.get(id)?.category.viName || ""
        };
      })
      .filter(Boolean);

    const parts = this.handWinners.map((w) => `${w.playerName} (+${formatChips(w.amountWon)} chip, ${w.handLabel})`);
    this.winningSummary =
      parts.length === 1
        ? `Người thắng ván #${this.handNumber}: ${parts[0]}`
        : `Chia pot ván #${this.handNumber}: ${parts.join(" • ")}`;
    this.lastEventBanner = this.winningSummary;
    this._checkMatchOver();
    return this.winningSummary;
  }

  _checkMatchOver() {
    const withChips = this.players.filter((p) => p.chips > 0 && p.isConnected);
    if (withChips.length <= 1) {
      this.stage = "MATCH_OVER";
      const champ = withChips[0] || [...this.players].sort((a, b) => b.chips - a.chips)[0];
      if (champ) {
        const base = this.winningSummary ? `${this.winningSummary} • ` : "";
        this.winningSummary = `${base}Vô địch tạm thời: ${champ.name} (${formatChips(champ.chips)} chip)`;
        this.lastEventBanner = this.winningSummary;
      }
    }
  }

  _finishMatch() {
    this.stage = "MATCH_OVER";
    this.activePlayerId = null;
    const champ = [...this.players].sort((a, b) => b.chips - a.chips)[0];
    this.winningSummary = champ
      ? `Nhà vô địch: ${champ.name} (${formatChips(champ.chips)} chip)`
      : "Trận đấu đã kết thúc.";
    this.lastEventBanner = this.winningSummary;
  }

  _isBettingStage() {
    return this.stage === "PREFLOP" || this.stage === "FLOP" || this.stage === "TURN" || this.stage === "RIVER";
  }

  _nextActiveAfter(fromId, activeList) {
    const cur = this.players.find((p) => p.id === fromId)?.seatIndex ?? -1;
    return activeList.find((p) => p.seatIndex > cur) || activeList[0];
  }

  _findNextActionableFrom(startId, includeStart) {
    if (this.players.length === 0) return null;
    let startIdx = this.players.findIndex((p) => p.id === startId);
    if (startIdx < 0) startIdx = 0;
    const count = this.players.length;
    const startOffset = includeStart ? 0 : 1;
    for (let offset = startOffset; offset < count; offset++) {
      const c = this.players[(startIdx + offset) % count];
      if (!c.isFolded && !c.isAllIn && !c.isEliminated && c.isConnected) return c;
    }
    return null;
  }

  _orderClockwiseFromDealer(subset) {
    const dealerSeat = this.players.find((p) => p.id === this.dealerPlayerId)?.seatIndex ?? -1;
    const after = subset.filter((p) => p.seatIndex > dealerSeat).sort((a, b) => a.seatIndex - b.seatIndex);
    const before = subset.filter((p) => p.seatIndex <= dealerSeat).sort((a, b) => a.seatIndex - b.seatIndex);
    return [...after, ...before];
  }

  isActivePlayStage() {
    return this.stage === "PREFLOP" || this.stage === "FLOP" || this.stage === "TURN" || this.stage === "RIVER";
  }

  buildPublicSnapshot() {
    return this.buildSnapshotForPlayer("");
  }

  buildSnapshotForPlayer(viewerId) {
    const revealNonFolded = this.stage === "SHOWDOWN" || this.stage === "MATCH_OVER";
    const nonFoldedCount = this.players.filter((p) => !p.isFolded && !p.isEliminated).length;
    const shouldRevealShowdownCards = revealNonFolded && nonFoldedCount > 1;

    const playerViews = this.players.map((p) => {
      const canSeeCards = p.id === viewerId || (shouldRevealShowdownCards && !p.isFolded && !p.isEliminated);
      return {
        id: p.id,
        name: p.name,
        seatIndex: p.seatIndex,
        chips: p.chips,
        currentBet: p.currentBet,
        totalHandContribution: p.totalHandContribution,
        host: p.isHost,
        connected: p.isConnected,
        folded: p.isFolded,
        allIn: p.isAllIn,
        eliminated: p.isEliminated,
        dealer: p.id === this.dealerPlayerId,
        smallBlind: p.id === this.smallBlindPlayerId,
        bigBlind: p.id === this.bigBlindPlayerId,
        hasHoleCards: p.holeCards.length > 0,
        visibleCards: canSeeCards ? p.holeCards.map((c) => c.wireCode) : [],
        cardCount: p.holeCards.length,
        hasPassed: p.isFolded,
        lastActionLabel: p.lastActionLabel,
        winningHandLabel: revealNonFolded ? p.winningHandLabel : "",
        wonAmount: revealNonFolded ? p.wonAmount : 0
      };
    });

    return {
      roomId: this.roomId,
      roomName: this.config.roomName,
      gameType: "POKER",
      samBetPerCard: 50,
      hasPassword: this.config.hasPassword,
      isLocked: this.isLocked,
      startingChips: this.config.startingChips,
      smallBlind: this.config.smallBlind,
      bigBlind: this.config.bigBlind,
      turnTimeoutSeconds: this.config.turnTimeoutSeconds,
      maxPlayers: this.config.maxPlayers,
      stage: this.stage,
      handNumber: this.handNumber,
      pot: this.pot,
      currentBet: this.currentBet,
      minRaiseIncrement: this.minRaiseIncrement,
      communityCards: this.communityCards.map((c) => c.wireCode),
      activePlayerId: this.activePlayerId || "",
      turnRemainingSeconds: this.turnRemainingSeconds,
      samLastPlayPlayerId: "",
      samLastPlayPlayerName: "",
      samLastPlayLabel: "",
      samBaoSamPlayerId: "",
      samCanBaoSam: false,
      players: playerViews,
      winnerIds: this.winnerIds,
      handWinners: revealNonFolded ? this.handWinners : [],
      winningSummary: this.winningSummary,
      lastEventBanner: this.lastEventBanner,
      pendingChipRequests: this.pendingChipRequests.map((req) => {
        const liveChips = this.players.find((p) => p.id === req.playerId)?.chips ?? req.currentChips;
        return { ...req, currentChips: liveChips };
      }),
      selfPlayerId: viewerId
    };
  }
}

import { PokerGameEngine, STAGE_LABELS, formatChips, parseCardCode } from "./engine.js";
import { SamLocGameEngine, evaluateSamCombo, canBeatSamCombo, sortSamCardCodes } from "./sam-engine.js";
import {
  OnlineFirebaseService,
  generateRoomCode,
  sha256Hex,
  ROOM_INACTIVITY_TIMEOUT_MS,
  ONLINE_PRESENCE_TTL_MS,
  INACTIVITY_CLOSE_REASON
} from "./firestore-sync.js";

const PLAYER_NAME_KEY = "cafe_poker_web_player_name_v1";
const ACCESS_GATE_KEY = "cafe_poker_web_access_unlocked_v1";
const ACCESS_GATE_HASH = "96bfb8d805185c5df00f07885ca66a7d14d784b5cf2ff1b423f775d80b8098e1";
const WEB_DISCLAIMER_TEXT =
  "Ứng dụng chỉ phục vụ mục đích giải trí nội bộ, điểm số hoàn toàn là ảo và không có giá trị quy đổi. Nghiêm cấm sử dụng vào mục đích đánh bạc.";
const QUICK_CHATS = ["Chơi đẹp!", "All-in thôi!", "Chặt Heo luôn!", "Đợi mình nghĩ xíu", "Báo Sâm nè!", "Ván tiếp nào!"];
const LOBBY_QUICK_CHATS = ["Chào cả nhà!", "Ai mở bàn Poker đi!", "Làm ván Sâm nào!", "Xin mã phòng với!", "Đủ người chưa?"];

function esc(str) {
  return String(str ?? "")
    .replaceAll("&", "&amp;")
    .replaceAll("<", "&lt;")
    .replaceAll(">", "&gt;")
    .replaceAll('"', "&quot;")
    .replaceAll("'", "&#39;");
}

class CafePokerWebApp {
  constructor(rootEl) {
    this.root = rootEl;
    this.service = new OnlineFirebaseService();

    const params = new URLSearchParams(window.location.search);
    const inviteRoomCode = (params.get("room") || "").trim().toUpperCase().replace(/[^A-Z0-9]/g, "").slice(0, 8);

    this.state = {
      accessUnlocked: sessionStorage.getItem(ACCESS_GATE_KEY) === "1",
      gatePasswordInput: "",
      gateShowPassword: false,
      gateError: null,
      authReady: false,
      user: null,
      screen: "AUTH", // AUTH | HUB | CREATE | LOBBY | TABLE
      savedPlayerName: localStorage.getItem(PLAYER_NAME_KEY) || "",
      inviteRoomCode,
      hubGameFilter: "ALL", // ALL | POKER | SAM_LOC
      openRooms: [],
      isLoadingRooms: true,
      onlineUsersCount: 1,
      lobbyChatMessages: [],
      lobbyChatDraft: "",
      isBusy: false,
      isHost: false,
      snapshot: null,
      chatMessages: [],
      isChatOpen: false,
      unreadChatCount: 0,
      chatToast: null,
      errorMessage: null,
      toastMessage: null,
      modal: null, // { type: 'join_code' | 'join_room' | 'chip_req', data?: ... }
      raiseSliderValue: 0,
      samSelectedCards: new Set(),
      createForm: {
        gameType: "POKER", // POKER | SAM_LOC
        playerName: localStorage.getItem(PLAYER_NAME_KEY) || "",
        roomName: "Cafe Poker Online",
        password: "",
        startingChips: 2000,
        samBetPerCard: 50,
        turnTimeoutSeconds: 30
      }
    };

    // Host/Client runtime state
    this.hostEngine = null;
    this.hostPasswordHash = "";
    this.activeRoomId = null;
    this.activeHostUid = null;
    this.currentMemberUids = [];
    this.processedCmdIds = new Set();
    this.lastSyncedHandNumber = -1;
    this.seenMessageIds = new Set();
    this.initialMsgsLoaded = false;

    this.unsubOpenRooms = null;
    this.unsubPresence = null;
    this.presenceHeartbeatInterval = null;
    this.presencePruneInterval = null;
    this.latestPresenceMap = new Map();
    this.unsubLobbyChat = null;
    this.lobbyChatInitialized = false;
    this.unsubHostCmds = null;
    this.unsubRoom = null;
    this.unsubPrivateHand = null;
    this.unsubMessages = null;
    this.unsubVoiceNotes = null;
    this.seenVoiceNoteIds = new Set();
    this.initialVoiceNotesLoaded = false;
    this.voicePlaybackQueue = [];
    this.activeVoiceAudio = null;
    this.voiceWatchdogTimer = null;
    this.speakingPlayerId = null;
    this.isRecordingVoice = false;
    this.pendingRenderAfterVoice = false;
    this.voiceRecorder = null;
    this.voiceStream = null;
    this.voiceChunks = [];
    this.voiceRecStartMs = 0;
    this.voiceRecMime = "audio/webm";
    this.voiceRecTimer = null;
    this.voiceRecCancelFlag = false;
    this.hostTimerInterval = null;
    this.openRoomsPruneInterval = null;
    this.lastPlayActivityMs = 0;
    this.isAutoDisbanding = false;
    this.toastTimer = null;
    this.chatToastTimer = null;
    this.latestClientRoomDoc = null;
    this.latestClientPrivateHand = null;
    this.hostSyncQueue = Promise.resolve();
    this.lastTurnNotifiedKey = null;
    this.lastSamPlaySig = "";
    this.audioCtx = null;
    this.lastRenderedTableKey = null;
    this.lastSamFanWidth = 0;
    this.lastSamCenterWidth = 0;

    this.init();
  }

  markPlayActivity() {
    this.lastPlayActivityMs = Date.now();
  }

  async init() {
    this.render();
    const redirectErr = await this.service.handleRedirectOnLoad();
    if (redirectErr) {
      this.state.errorMessage = redirectErr;
    }

    this.service.subscribeAuth((user) => {
      this.state.authReady = true;
      this.state.user = user;
      if (!user) {
        this.tearDownSession(false);
        this.stopPresenceAndLobbyChat(false);
        this.unsubOpenRooms?.();
        this.unsubOpenRooms = null;
        clearInterval(this.openRoomsPruneInterval);
        this.openRoomsPruneInterval = null;
        this.state.screen = "AUTH";
        this.state.openRooms = [];
        this.state.onlineUsersCount = 1;
        this.state.lobbyChatMessages = [];
        this.render();
      } else {
        if (!this.state.savedPlayerName) {
          this.state.savedPlayerName = (user.displayName || "Người chơi").slice(0, 20);
        }
        if (!this.state.createForm.playerName) {
          this.state.createForm.playerName = this.state.savedPlayerName;
        }
        if (this.state.screen === "AUTH") {
          this.state.screen = "HUB";
          if (this.state.inviteRoomCode) {
            this.state.modal = { type: "join_code", roomCode: this.state.inviteRoomCode };
            this.state.inviteRoomCode = "";
          }
        }
        this.startObservingOpenRooms();
        this.startPresenceAndLobbyChat();
        this.render();
      }
    });

    window.addEventListener("beforeunload", () => {
      if (this.activeRoomId && this.state.isHost) {
        this.service.closeRoom(this.activeRoomId).catch(() => {});
      }
      if (this.state.user) {
        this.service.clearPresence().catch(() => {});
      }
    });

    window.addEventListener("resize", () => this.fitSamCardFans());

    // Unlock subtle Web Audio cue on first user gesture (for iOS Safari where navigator.vibrate is unavailable)
    const unlockAudio = () => {
      try {
        const AudioCtx = window.AudioContext || window.webkitAudioContext;
        if (AudioCtx && !this.audioCtx) {
          this.audioCtx = new AudioCtx();
        }
        if (this.audioCtx && this.audioCtx.state === "suspended") {
          this.audioCtx.resume().catch(() => {});
        }
      } catch {
        // ignore
      }
    };
    window.addEventListener("pointerdown", unlockAudio, { passive: true });
  }

  triggerTurnFeedback() {
    // 1. Hardware vibration (Android Chrome / supported mobile browsers)
    try {
      if (typeof navigator !== "undefined" && typeof navigator.vibrate === "function") {
        navigator.vibrate([60, 65, 95]);
      }
    } catch {
      // ignore
    }

    // 2. Subtle crisp double-tone tactile chime (helps iPhone/Safari users immediately notice their turn)
    try {
      const AudioCtx = window.AudioContext || window.webkitAudioContext;
      if (!AudioCtx) return;
      if (!this.audioCtx) this.audioCtx = new AudioCtx();
      if (this.audioCtx.state === "suspended") {
        this.audioCtx.resume().catch(() => {});
      }
      if (this.audioCtx.state !== "running") return;
      const now = this.audioCtx.currentTime;
      [520, 680].forEach((freq, idx) => {
        const osc = this.audioCtx.createOscillator();
        const gain = this.audioCtx.createGain();
        osc.type = "sine";
        osc.frequency.setValueAtTime(freq, now + idx * 0.085);
        gain.gain.setValueAtTime(0.001, now + idx * 0.085);
        gain.gain.exponentialRampToValueAtTime(0.055, now + idx * 0.085 + 0.015);
        gain.gain.exponentialRampToValueAtTime(0.0008, now + idx * 0.085 + 0.09);
        osc.connect(gain);
        gain.connect(this.audioCtx.destination);
        osc.start(now + idx * 0.085);
        osc.stop(now + idx * 0.085 + 0.095);
      });
    } catch {
      // ignore
    }
  }

  computeSamOverlap(count, availWidth, cardWidth, minStep, idealInset) {
    if (count <= 1) return 0;
    const avail = Math.max(210, availWidth - 8);
    const maxStep = (avail - cardWidth) / (count - 1);
    const step = Math.max(minStep, Math.min(cardWidth - idealInset, maxStep));
    return Math.floor(step - cardWidth);
  }

  fitSamCardFans() {
    const fitRow = (containerSelector, itemSelector, minStep, idealInset, cacheField) => {
      const container = document.querySelector(containerSelector);
      if (!container) return;
      if (container.clientWidth > 0) {
        this[cacheField] = container.clientWidth;
      }
      const items = [...container.querySelectorAll(itemSelector)];
      if (items.length === 0) return;
      if (items.length === 1) {
        items[0].style.marginLeft = "0px";
        return;
      }
      const cardW = items[0].getBoundingClientRect().width || 46;
      const overlap = this.computeSamOverlap(items.length, container.clientWidth, cardW, minStep, idealInset);
      items.forEach((el, idx) => {
        el.style.marginLeft = idx === 0 ? "0px" : `${overlap}px`;
      });
    };

    fitRow(".sam-hand-fan", ".sam-card-btn", 20, 8, "lastSamFanWidth");
    fitRow("#sam-center-cards", ".sam-played-card", 22, 10, "lastSamCenterWidth");
  }

  buildTableStructureKey() {
    const s = this.state;
    const snap = s.snapshot;
    if (s.screen !== "TABLE" || !snap) return null;
    return JSON.stringify({
      g: snap.gameType,
      st: snap.stage,
      h: snap.handNumber,
      p: snap.pot,
      cb: snap.currentBet,
      ap: snap.activePlayerId,
      cc: snap.communityCards,
      slp: snap.samLastPlayPlayerId,
      sll: snap.samLastPlayLabel,
      sbs: snap.samBaoSamPlayerId,
      scb: snap.samCanBaoSam,
      eb: snap.lastEventBanner,
      ws: snap.winningSummary,
      wi: snap.winnerIds,
      pr: snap.pendingChipRequests,
      pl: snap.players.map((p) => [
        p.id,
        p.chips,
        p.currentBet,
        p.folded,
        p.hasPassed,
        p.eliminated,
        p.cardCount,
        p.visibleCards,
        p.lastActionLabel,
        p.winningHandLabel,
        p.wonAmount,
        p.dealer,
        p.smallBlind,
        p.bigBlind
      ]),
      sel: [...s.samSelectedCards].sort(),
      mod: s.modal,
      chat: s.isChatOpen,
      chatLen: s.isChatOpen ? s.chatMessages.length : 0,
      unread: s.unreadChatCount,
      ct: s.chatToast?.id || null,
      tm: s.toastMessage,
      rs: s.raiseSliderValue
    });
  }

  patchTableTimersOnly(snap) {
    const sec = snap.turnRemainingSeconds;
    const pct = Math.max(0, Math.min(100, (sec / Math.max(1, snap.turnTimeoutSeconds)) * 100));
    const urgent = sec <= 5;
    document.querySelectorAll("[data-timer-text]").forEach((el) => {
      el.textContent = `${sec}s`;
    });
    document.querySelectorAll("[data-timer-header]").forEach((el) => {
      el.style.color = urgent ? "var(--crimson)" : "var(--gold)";
    });
    document.querySelectorAll("[data-timer-fill]").forEach((el) => {
      el.style.width = `${pct}%`;
      el.classList.toggle("urgent", urgent);
    });
  }

  runPostRenderEffects() {
    this.fitSamCardFans();

    if (this.state.screen !== "TABLE" || !this.state.snapshot) {
      this.lastTurnNotifiedKey = null;
      this.lastSamPlaySig = "";
      return;
    }

    const snap = this.state.snapshot;
    const isSam = snap.gameType === "SAM_LOC";
    const isActiveStage = isSam
      ? snap.stage === "SAM_PLAYING"
      : ["PREFLOP", "FLOP", "TURN", "RIVER"].includes(snap.stage);
    const isMyTurn = isActiveStage && snap.activePlayerId === snap.selfPlayerId;

    if (isMyTurn) {
      const turnKey = isSam
        ? `${snap.handNumber}_SAM_${snap.activePlayerId}_${snap.samLastPlayPlayerId || ""}_${snap.communityCards.length}`
        : `${snap.handNumber}_${snap.stage}_${snap.activePlayerId}`;
      if (turnKey !== this.lastTurnNotifiedKey) {
        this.lastTurnNotifiedKey = turnKey;
        this.triggerTurnFeedback();
        const selfPanel = document.querySelector(".self-panel.my-turn");
        if (selfPanel) {
          selfPanel.classList.remove("turn-arrived");
          void selfPanel.offsetWidth;
          selfPanel.classList.add("turn-arrived");
        }
      }
    } else {
      this.lastTurnNotifiedKey = null;
    }

    // Sâm Lốc: animate newly played cards flying from the exact player who played them
    if (isSam) {
      const sig =
        snap.communityCards.length > 0
          ? `${snap.handNumber}|${snap.samLastPlayPlayerId || ""}|${snap.communityCards.join(",")}`
          : "";
      if (sig && sig !== this.lastSamPlaySig) {
        this.lastSamPlaySig = sig;
        const centerRow = document.getElementById("sam-center-cards");
        const cards = centerRow ? [...centerRow.querySelectorAll(".sam-played-card")] : [];
        if (centerRow && cards.length > 0 && typeof cards[0].animate === "function") {
          const centerRect = centerRow.getBoundingClientRect();
          const sourceEl = snap.samLastPlayPlayerId
            ? document.querySelector(`[data-seat-id="${CSS.escape(snap.samLastPlayPlayerId)}"]`)
            : null;
          let dx = 0;
          let dy = snap.samLastPlayPlayerId === snap.selfPlayerId ? 240 : 120;
          if (sourceEl) {
            const srcRect = sourceEl.getBoundingClientRect();
            dx = srcRect.left + srcRect.width / 2 - (centerRect.left + centerRect.width / 2);
            dy = srcRect.top + srcRect.height / 2 - (centerRect.top + centerRect.height / 2);
            dx = Math.max(-360, Math.min(360, dx));
            dy = Math.max(-440, Math.min(440, dy));
          }
          const mid = (cards.length - 1) / 2;
          cards.forEach((cardEl, idx) => {
            const rot = (idx - mid) * 7;
            cardEl.animate(
              [
                {
                  transform: `translate(${dx}px, ${dy}px) scale(0.55) rotate(${rot}deg)`,
                  opacity: 0.28
                },
                {
                  transform: "translate(0px, 0px) scale(1) rotate(0deg)",
                  opacity: 1
                }
              ],
              {
                duration: 420,
                delay: Math.min(idx * 35, 180),
                easing: "cubic-bezier(0.22, 1, 0.36, 1)",
                fill: "backwards"
              }
            );
          });
        }
      } else if (!sig) {
        this.lastSamPlaySig = "";
      }
    }
  }

  showToast(msg) {
    this.state.toastMessage = msg;
    clearTimeout(this.toastTimer);
    this.toastTimer = setTimeout(() => {
      this.state.toastMessage = null;
      this.render();
    }, 3400);
    this.render();
  }

  showChatToast(msg) {
    this.state.chatToast = msg;
    clearTimeout(this.chatToastTimer);
    this.chatToastTimer = setTimeout(() => {
      this.state.chatToast = null;
      this.render();
    }, 3600);
    this.render();
  }

  startObservingOpenRooms() {
    this.unsubOpenRooms?.();
    clearInterval(this.openRoomsPruneInterval);
    this.state.isLoadingRooms = true;
    this.unsubOpenRooms = this.service.observeOpenRooms(
      (rooms) => {
        this.state.openRooms = rooms;
        this.state.isLoadingRooms = false;
        this.render();
      },
      (err) => {
        this.state.isLoadingRooms = false;
        this.state.errorMessage = `Lỗi tải danh sách phòng: ${err?.message || "Kiểm tra kết nối mạng."}`;
        this.render();
      }
    );
    this.openRoomsPruneInterval = setInterval(() => {
      if (this.state.openRooms.length === 0) return;
      const now = Date.now();
      const fresh = this.state.openRooms.filter((r) => {
        const refTime = r.updatedAtMs || r.createdAtMs;
        return !refTime || now - refTime <= ROOM_INACTIVITY_TIMEOUT_MS;
      });
      if (fresh.length !== this.state.openRooms.length) {
        this.state.openRooms = fresh;
        if (this.state.screen === "HUB") this.render();
      }
    }, 30000);
  }

  computeActiveOnlineCount(presenceMap) {
    const now = Date.now();
    let active = 0;
    for (const ts of presenceMap.values()) {
      if (!ts || now - ts <= ONLINE_PRESENCE_TTL_MS) active++;
    }
    return Math.max(1, active);
  }

  startPresenceAndLobbyChat() {
    this.stopPresenceAndLobbyChat(false);
    const sendBeat = () => {
      const name = this.state.savedPlayerName || this.state.user?.displayName || "Người chơi";
      this.service.upsertPresence(name, "ONLINE").catch(() => {});
    };
    sendBeat();
    this.presenceHeartbeatInterval = setInterval(sendBeat, 30000);

    this.unsubPresence = this.service.observeOnlinePresence(
      (presenceMap) => {
        this.latestPresenceMap = presenceMap;
        const count = this.computeActiveOnlineCount(presenceMap);
        if (count !== this.state.onlineUsersCount) {
          this.state.onlineUsersCount = count;
          this.patchOnlineCountInDom();
        }
      },
      () => {}
    );

    this.presencePruneInterval = setInterval(() => {
      const count = this.computeActiveOnlineCount(this.latestPresenceMap);
      if (count !== this.state.onlineUsersCount) {
        this.state.onlineUsersCount = count;
        this.patchOnlineCountInDom();
      }
    }, 15000);

    this.lobbyChatInitialized = false;
    this.unsubLobbyChat = this.service.observeLobbyChatMessages(
      (messages) => {
        const isFirstLoad = !this.lobbyChatInitialized;
        this.lobbyChatInitialized = true;
        this.state.lobbyChatMessages = messages;
        this.patchLobbyChatFeedInDom(isFirstLoad);
      },
      () => {}
    );
  }

  async stopPresenceAndLobbyChat(clearRemote = false) {
    this.unsubPresence?.();
    this.unsubPresence = null;
    clearInterval(this.presenceHeartbeatInterval);
    this.presenceHeartbeatInterval = null;
    clearInterval(this.presencePruneInterval);
    this.presencePruneInterval = null;
    this.unsubLobbyChat?.();
    this.unsubLobbyChat = null;
    this.lobbyChatInitialized = false;
    this.latestPresenceMap = new Map();
    if (clearRemote) {
      await this.service.clearPresence();
    }
  }

  patchOnlineCountInDom() {
    const badge = document.getElementById("online-count-text");
    if (badge) {
      badge.textContent = `${this.state.onlineUsersCount} người đang online`;
    }
  }

  renderLobbyChatItemsHtml() {
    const selfUid = this.state.user?.uid || "";
    const msgs = this.state.lobbyChatMessages || [];
    if (msgs.length === 0) {
      return `<div style="margin:auto;text-align:center;color:var(--muted);font-size:0.82rem;padding:12px 8px;">Chưa có tin nhắn sảnh chờ. Hãy rủ mọi người mở bàn Poker hoặc Sâm Lốc!</div>`;
    }
    return msgs
      .map((m) => {
        const isSelf = selfUid && m.senderId === selfUid;
        const t = new Date(m.timestampMs || Date.now());
        const hh = String(t.getHours()).padStart(2, "0");
        const mm = String(t.getMinutes()).padStart(2, "0");
        return `
          <div class="lobby-chat-msg ${isSelf ? "self" : ""}">
            <div class="lobby-chat-meta">
              <span class="lobby-chat-sender">${isSelf ? "Bạn" : esc(m.senderName)}</span>
              <span class="lobby-chat-time">${hh}:${mm}</span>
            </div>
            <div>${esc(m.text)}</div>
          </div>
        `;
      })
      .join("");
  }

  updateLobbyChatJumpBtn() {
    const feed = document.getElementById("lobby-chat-feed");
    const btn = document.getElementById("btn-lobby-chat-jump");
    if (!feed || !btn) return;
    const distFromBottom = feed.scrollHeight - feed.scrollTop - feed.clientHeight;
    btn.hidden = distFromBottom < 48;
  }

  patchLobbyChatFeedInDom(forceToBottom = false) {
    const feed = document.getElementById("lobby-chat-feed");
    if (!feed) return;
    const prevScrollTop = feed.scrollTop;
    const wasNearBottom = feed.scrollHeight - feed.scrollTop - feed.clientHeight < 90;
    const selfUid = this.state.user?.uid || "";
    const lastMsg = this.state.lobbyChatMessages[this.state.lobbyChatMessages.length - 1];
    const isOwnLatest = Boolean(selfUid && lastMsg && lastMsg.senderId === selfUid);
    feed.innerHTML = this.renderLobbyChatItemsHtml();
    if (forceToBottom || wasNearBottom || isOwnLatest) {
      requestAnimationFrame(() => {
        feed.scrollTop = feed.scrollHeight;
        this.updateLobbyChatJumpBtn();
      });
    } else {
      feed.scrollTop = prevScrollTop;
      this.updateLobbyChatJumpBtn();
    }
    const clearBtn = document.getElementById("btn-clear-lobby-chat");
    if (clearBtn) {
      clearBtn.hidden = (this.state.lobbyChatMessages || []).length === 0;
    }
  }

  async handleClearAllLobbyChat() {
    if (!this.service.isLobbyAdmin()) return;
    this.state.isBusy = true;
    this.state.modal = null;
    this.render();
    try {
      const deleted = await this.service.clearAllLobbyChatMessages();
      this.state.isBusy = false;
      this.showToast(
        deleted > 0
          ? `Đã xóa toàn bộ ${deleted} tin nhắn khu vực chat ngoài sảnh.`
          : "Khu vực chat ngoài sảnh hiện đang trống."
      );
    } catch (err) {
      this.state.isBusy = false;
      this.showToast(`Không xóa được tin nhắn sảnh chờ: ${err?.message || "Lỗi quyền truy cập"}`);
    }
  }

  async sendLobbyChatText(rawText) {
    const clean = String(rawText || "").trim().slice(0, 240);
    if (!clean) return;
    const senderName = this.state.savedPlayerName || this.state.user?.displayName || "Người chơi";
    try {
      await this.service.sendLobbyChatMessage({ senderName, text: clean });
      const feed = document.getElementById("lobby-chat-feed");
      if (feed) {
        requestAnimationFrame(() => {
          feed.scrollTop = feed.scrollHeight;
          this.updateLobbyChatJumpBtn();
        });
      }
    } catch (err) {
      this.showToast(`Không gửi được tin nhắn cộng đồng: ${err?.message || "Lỗi mạng"}`);
    }
  }

  async handleGateSubmit(rawPwd) {
    const cleaned = String(rawPwd ?? this.state.gatePasswordInput ?? "").trim();
    if (!cleaned) {
      this.state.gateError = "Vui lòng nhập mật khẩu truy cập.";
      this.render();
      return;
    }
    try {
      const digest = await sha256Hex(cleaned);
      if (digest === ACCESS_GATE_HASH) {
        sessionStorage.setItem(ACCESS_GATE_KEY, "1");
        this.state.accessUnlocked = true;
        this.state.gatePasswordInput = "";
        this.state.gateError = null;
        this.render();
      } else {
        this.state.gateError = "Mật khẩu truy cập không chính xác. Vui lòng thử lại.";
        this.render();
      }
    } catch {
      this.state.gateError = "Không thể xác thực mật khẩu trên trình duyệt này. Hãy mở trang qua HTTPS.";
      this.render();
    }
  }

  async handleGoogleSignIn() {
    this.state.isBusy = true;
    this.state.errorMessage = null;
    this.render();
    const res = await this.service.signInGoogle();
    this.state.isBusy = false;
    if (!res.ok && !res.cancelled) {
      this.state.errorMessage = res.error;
    }
    this.render();
  }

  async handleSignOut() {
    await this.tearDownSession(true);
    await this.stopPresenceAndLobbyChat(true);
    this.unsubOpenRooms?.();
    this.unsubOpenRooms = null;
    clearInterval(this.openRoomsPruneInterval);
    this.openRoomsPruneInterval = null;
    await this.service.signOutUser();
  }

  // --- Host Room Creation ---
  async createOnlineRoom() {
    const f = this.state.createForm;
    const isSam = f.gameType === "SAM_LOC";
    const cleanName = String(f.playerName || "").trim().slice(0, 20) || this.state.savedPlayerName || "Chủ Bàn";
    const cleanRoom =
      String(f.roomName || "").trim().slice(0, 28) || (isSam ? "Sâm Lốc Online" : "Cafe Poker Online");
    const safeChips = Math.max(100, Math.min(1000000, Math.floor(Number(f.startingChips) || 2000)));
    const safeSamBet = Math.max(1, Math.min(100000, Math.floor(Number(f.samBetPerCard) || 50)));
    const safeTimer = Math.max(10, Math.min(90, Math.floor(Number(f.turnTimeoutSeconds) || 30)));
    const password = String(f.password || "").trim();

    this.state.isBusy = true;
    this.state.errorMessage = null;
    this.render();

    localStorage.setItem(PLAYER_NAME_KEY, cleanName);
    this.state.savedPlayerName = cleanName;

    try {
      await this.tearDownSession(false);
      const uid = this.service.requireUid();
      const roomCode = generateRoomCode(6);
      const pwdHash = await sha256Hex(password);

      const engine = isSam
        ? new SamLocGameEngine(roomCode, {
            roomName: cleanRoom,
            password,
            startingChips: safeChips,
            samBetPerCard: safeSamBet,
            turnTimeoutSeconds: safeTimer,
            maxPlayers: 5
          })
        : new PokerGameEngine(roomCode, {
            roomName: cleanRoom,
            password,
            startingChips: safeChips,
            turnTimeoutSeconds: safeTimer,
            maxPlayers: 8
          });
      engine.addPlayer(uid, cleanName, true);

      const publicSnap = engine.buildPublicSnapshot();
      const members = engine.getMemberIds();

      await this.service.createRoom({
        roomId: roomCode,
        hostName: cleanName,
        passwordRequired: Boolean(password),
        passwordHash: pwdHash,
        memberUids: members,
        snapshot: publicSnap
      });

      this.hostEngine = engine;
      this.hostPasswordHash = pwdHash;
      this.activeRoomId = roomCode;
      this.activeHostUid = uid;
      this.currentMemberUids = members;
      this.lastSyncedHandNumber = 0;
      this.processedCmdIds.clear();
      this.isAutoDisbanding = false;
      this.markPlayActivity();
      this.state.samSelectedCards = new Set();

      this.state.isHost = true;
      this.state.isBusy = false;
      this.state.snapshot = engine.buildSnapshotForPlayer(uid);
      this.state.screen = "LOBBY";
      this.state.chatMessages = [];
      this.state.unreadChatCount = 0;

      this.startHostCommandListener(roomCode);
      this.startMessagesListener(roomCode);
      this.startVoiceNotesListener(roomCode);
      this.startHostTimerLoop(roomCode);
      this.postSystemMessage(
        roomCode,
        `${cleanName} đã tạo phòng ${isSam ? `Sâm Lốc (${formatChips(safeSamBet)}/lá)` : "Poker"} Online (${roomCode}).`
      );
      this.showToast(`Đã tạo phòng Online! Mã phòng: ${roomCode}`);
    } catch (err) {
      this.state.isBusy = false;
      this.state.errorMessage = `Không thể tạo phòng: ${err?.message || "Vui lòng thử lại."}`;
      this.render();
    }
  }

  // --- Client Room Join ---
  async joinOnlineRoom(rawCode, playerName, password) {
    const roomCode = String(rawCode || "").trim().toUpperCase();
    const cleanName = String(playerName || "").trim().slice(0, 20) || this.state.savedPlayerName || "Người chơi";
    if (roomCode.length < 4) {
      this.state.errorMessage = "Vui lòng nhập mã phòng hợp lệ.";
      this.render();
      return;
    }

    this.state.isBusy = true;
    this.state.errorMessage = null;
    this.state.modal = null;
    this.render();

    localStorage.setItem(PLAYER_NAME_KEY, cleanName);
    this.state.savedPlayerName = cleanName;

    try {
      const roomDoc = await this.service.getRoom(roomCode);
      if (!roomDoc) {
        throw new Error(`Không tìm thấy phòng với mã "${roomCode}".`);
      }
      if (roomDoc.status === "CLOSED") {
        throw new Error("Phòng này đã đóng.");
      }
      if (
        roomDoc.status === "OPEN" &&
        roomDoc.updatedAtMs > 0 &&
        Date.now() - roomDoc.updatedAtMs > ROOM_INACTIVITY_TIMEOUT_MS
      ) {
        throw new Error("Phòng này đã tự giải tán do quá 5 phút không hoạt động.");
      }
      if (roomDoc.snapshot.isLocked || roomDoc.status !== "OPEN") {
        throw new Error("Phòng đã khóa vì ván đấu đang diễn ra.");
      }
      if (roomDoc.snapshot.players.length >= roomDoc.snapshot.maxPlayers) {
        throw new Error(`Phòng đã đủ ${roomDoc.snapshot.maxPlayers} người chơi.`);
      }

      const pwdHash = await sha256Hex(password);
      if (roomDoc.passwordRequired && pwdHash !== roomDoc.passwordHash) {
        throw new Error("Mật khẩu phòng không chính xác.");
      }

      await this.tearDownSession(false);

      const cmdId = await this.service.submitCommand({
        roomId: roomCode,
        hostUid: roomDoc.hostUid,
        senderName: cleanName,
        commandType: "JOIN",
        passwordHash: pwdHash
      });

      const resolved = await this.service.waitForCommandResolution(roomCode, cmdId, 12000);
      if (!resolved) {
        throw new Error("Chủ phòng không phản hồi. Hãy thử lại hoặc chọn phòng khác.");
      }
      if (resolved.status !== "ACCEPTED") {
        throw new Error(resolved.responseMessage || "Không thể vào phòng.");
      }

      const uid = this.service.requireUid();
      this.activeRoomId = roomCode;
      this.activeHostUid = roomDoc.hostUid;
      this.currentMemberUids = [...new Set([...roomDoc.memberUids, uid])];
      this.state.isHost = false;
      this.state.isBusy = false;
      this.state.chatMessages = [];
      this.state.unreadChatCount = 0;

      this.startClientSyncListeners(roomCode);
      this.startMessagesListener(roomCode);
      this.startVoiceNotesListener(roomCode);
      this.showToast(`Đã vào phòng ${roomDoc.snapshot.roomName}!`);
    } catch (err) {
      this.state.isBusy = false;
      this.state.errorMessage = err?.message || "Không thể tham gia phòng.";
      this.render();
    }
  }

  // --- Host Listeners & Engine Sync ---
  enqueueHostOp(fn) {
    this.hostSyncQueue = this.hostSyncQueue.then(fn).catch((err) => {
      this.state.errorMessage = err?.message || "Lỗi đồng bộ phòng.";
      this.render();
    });
    return this.hostSyncQueue;
  }

  startHostCommandListener(roomId) {
    this.unsubHostCmds?.();
    this.unsubHostCmds = this.service.observeHostCommands(
      roomId,
      (pending) => {
        for (const cmd of pending) {
          if (!this.processedCmdIds.has(cmd.id)) {
            this.processedCmdIds.add(cmd.id);
            this.enqueueHostOp(() => this.processIncomingCommand(roomId, cmd));
          }
        }
      },
      (err) => {
        this.state.errorMessage = `Lỗi nhận lệnh Online: ${err?.message || ""}`;
        this.render();
      }
    );
  }

  async processIncomingCommand(roomId, cmd) {
    const engine = this.hostEngine;
    if (!engine) return;

    let accepted = false;
    let responseMsg = "";
    let announcement = null;
    let syncMembers = false;
    let forcePrivateSync = false;

    if (cmd.commandType === "JOIN") {
      if (engine.hasPlayer(cmd.senderUid)) {
        accepted = true;
        responseMsg = "Đã ở trong phòng.";
      } else if (this.hostPasswordHash && cmd.passwordHash !== this.hostPasswordHash) {
        accepted = false;
        responseMsg = "Mật khẩu phòng không chính xác.";
      } else {
        const res = engine.addPlayer(cmd.senderUid, cmd.senderName, false);
        accepted = res.accepted;
        responseMsg = res.accepted ? "Đã tham gia phòng." : res.errorMessage || "Không thể vào phòng.";
        announcement = res.systemAnnouncement;
        syncMembers = res.accepted;
      }
    } else if (cmd.commandType === "ACTION") {
      const prevHand = engine.handNumber;
      const cardCodes = cmd.note
        ? String(cmd.note)
            .split(",")
            .map((s) => s.trim())
            .filter(Boolean)
        : [];
      const res = engine.applyAction(cmd.senderUid, cmd.actionName, cmd.amount > 0 ? cmd.amount : null, cardCodes);
      accepted = res.accepted;
      responseMsg = res.accepted ? "OK" : res.errorMessage || "Không thể thực hiện.";
      announcement = res.systemAnnouncement;
      forcePrivateSync = engine.handNumber !== prevHand || cmd.actionName === "SAM_PLAY";
    } else if (cmd.commandType === "CHIP_REQ") {
      const res = engine.submitChipRequest(cmd.senderUid, cmd.amount, cmd.note);
      accepted = res.accepted;
      responseMsg = res.accepted ? "Đã gửi yêu cầu thêm chip." : res.errorMessage || "Yêu cầu không hợp lệ.";
      announcement = res.systemAnnouncement;
    } else if (cmd.commandType === "LEAVE") {
      const res = engine.removeOrDisconnectPlayer(cmd.senderUid);
      accepted = true;
      responseMsg = "Đã rời phòng.";
      announcement = res.systemAnnouncement;
    } else {
      accepted = false;
      responseMsg = "Lệnh không hỗ trợ.";
    }

    if (accepted) {
      if (cmd.commandType === "JOIN" || cmd.commandType === "ACTION" || cmd.commandType === "CHIP_REQ") {
        this.markPlayActivity();
      }
      await this.syncHostState(roomId, forcePrivateSync);
    }
    await this.service.resolveCommand(roomId, cmd.id, accepted, responseMsg);
    if (syncMembers) {
      await this.service.syncExistingMessagesMembers(roomId, this.currentMemberUids);
    }
    if (announcement) {
      await this.postSystemMessage(roomId, announcement);
    }
  }

  startHostTimerLoop(roomId) {
    clearInterval(this.hostTimerInterval);
    let ticks = 0;
    this.hostTimerInterval = setInterval(() => {
      if (!this.hostEngine || !this.activeRoomId) return;
      if (
        this.lastPlayActivityMs > 0 &&
        Date.now() - this.lastPlayActivityMs >= ROOM_INACTIVITY_TIMEOUT_MS &&
        !this.isAutoDisbanding
      ) {
        this.isAutoDisbanding = true;
        this.enqueueHostOp(() => this.autoDisbandIdleRoom(roomId));
        return;
      }
      if (!this.hostEngine.isActivePlayStage()) return;

      this.enqueueHostOp(async () => {
        if (!this.hostEngine) return;
        const isSam = this.hostEngine.config?.gameType === "SAM_LOC";
        const res = this.hostEngine.onTimerTick();
        const uid = this.service.currentUser?.uid || "";
        const view = this.hostEngine.buildSnapshotForPlayer(uid);
        this.state.snapshot = view;
        this.state.screen = view.stage === "LOBBY" ? "LOBBY" : "TABLE";
        this.render();

        ticks++;
        const urgent = view.turnRemainingSeconds <= 5;
        if (res) {
          ticks = 0;
          await this.syncHostState(roomId, isSam);
          if (res.systemAnnouncement) await this.postSystemMessage(roomId, res.systemAnnouncement);
        } else if (urgent || ticks >= 3) {
          ticks = 0;
          await this.syncHostState(roomId, false);
        }
      });
    }, 1000);
  }

  async autoDisbandIdleRoom(roomId) {
    try {
      await this.postSystemMessage(roomId, INACTIVITY_CLOSE_REASON);
      await this.service.closeRoom(roomId, INACTIVITY_CLOSE_REASON);
    } catch {
      // ignore network error on auto-disband
    }
    await this.tearDownSession(false);
    this.state.screen = "HUB";
    this.state.snapshot = null;
    this.state.isHost = false;
    this.state.isChatOpen = false;
    this.state.chatMessages = [];
    this.state.unreadChatCount = 0;
    this.state.errorMessage = null;
    this.showToast(INACTIVITY_CLOSE_REASON);
  }

  async syncHostState(roomId, forcePrivateHands) {
    const engine = this.hostEngine;
    if (!engine) return;
    const uid = this.service.requireUid();
    const members = engine.getMemberIds();
    this.currentMemberUids = members;

    const needsPrivate = forcePrivateHands || (engine.handNumber > 0 && engine.handNumber !== this.lastSyncedHandNumber);
    if (needsPrivate) {
      this.lastSyncedHandNumber = engine.handNumber;
      await Promise.all(
        members.map((mUid) =>
          this.service.writePrivateHand(roomId, mUid, engine.handNumber, engine.getPlayerHoleCardCodes(mUid))
        )
      );
    }

    const publicSnap = engine.buildPublicSnapshot();
    const status = engine.isLocked || engine.stage !== "LOBBY" ? "PLAYING" : "OPEN";
    await this.service.updateRoomState({ roomId, status, memberUids: members, snapshot: publicSnap });

    const hostView = engine.buildSnapshotForPlayer(uid);
    this.state.snapshot = hostView;
    this.state.screen = hostView.stage === "LOBBY" ? "LOBBY" : "TABLE";
    this._syncDefaultRaiseSlider(hostView);
    this.render();
  }

  // --- Client Listeners ---
  startClientSyncListeners(roomId) {
    this.unsubRoom?.();
    this.unsubPrivateHand?.();
    this.latestClientRoomDoc = null;
    this.latestClientPrivateHand = null;
    const uid = this.service.requireUid();

    const applyMerge = () => {
      const roomDoc = this.latestClientRoomDoc;
      if (!roomDoc) return;
      if (roomDoc.status === "CLOSED") {
        const banner = String(roomDoc.snapshot?.lastEventBanner || "");
        const closeMsg = banner.toLowerCase().includes("giải tán")
          ? banner
          : "Chủ phòng đã đóng bàn chơi Online.";
        this.tearDownSession(false);
        this.state.screen = "HUB";
        this.state.snapshot = null;
        this.state.isChatOpen = false;
        this.showToast(closeMsg);
        return;
      }

      this.activeHostUid = roomDoc.hostUid;
      this.currentMemberUids = roomDoc.memberUids;
      const priv = this.latestClientPrivateHand;

      const isSamPlaying = roomDoc.snapshot.gameType === "SAM_LOC" && roomDoc.snapshot.stage === "SAM_PLAYING";
      const mergedPlayers = roomDoc.snapshot.players.map((p) => {
        if (
          p.id === uid &&
          priv &&
          priv.handNumber === roomDoc.snapshot.handNumber &&
          (isSamPlaying || (p.visibleCards.length === 0 && priv.cards.length > 0))
        ) {
          return { ...p, visibleCards: priv.cards };
        }
        return p;
      });

      const merged = { ...roomDoc.snapshot, players: mergedPlayers, selfPlayerId: uid };
      this._pruneSamSelection(merged);
      this.state.snapshot = merged;
      this.state.screen = merged.stage === "LOBBY" ? "LOBBY" : "TABLE";
      this._syncDefaultRaiseSlider(merged);
      this.render();
    };

    this.unsubRoom = this.service.observeRoom(
      roomId,
      (doc) => {
        if (!doc) {
          this.tearDownSession(false);
          this.state.screen = "HUB";
          this.state.snapshot = null;
          this.showToast("Phòng chơi không còn tồn tại.");
          return;
        }
        this.latestClientRoomDoc = doc;
        applyMerge();
      },
      (err) => {
        this.state.errorMessage = `Mất đồng bộ bàn chơi: ${err?.message || ""}`;
        this.render();
      }
    );

    this.unsubPrivateHand = this.service.observePrivateHand(
      roomId,
      uid,
      (hand) => {
        this.latestClientPrivateHand = hand;
        applyMerge();
      },
      () => {}
    );
  }

  startMessagesListener(roomId) {
    this.unsubMessages?.();
    this.seenMessageIds.clear();
    this.initialMsgsLoaded = false;
    const uid = this.service.requireUid();

    this.unsubMessages = this.service.observeMessages(
      roomId,
      (msgs) => {
        const newOnes = msgs.filter((m) => !this.seenMessageIds.has(m.id));
        msgs.forEach((m) => this.seenMessageIds.add(m.id));

        if (this.initialMsgsLoaded && !this.state.isChatOpen) {
          const unreadAdd = newOnes.filter((m) => !m.isSystem && m.senderId !== uid).length;
          this.state.unreadChatCount += unreadAdd;
          const latest = [...newOnes].reverse().find((m) => !m.isSystem && m.senderId !== uid);
          if (latest) this.showChatToast(latest);
        }
        this.initialMsgsLoaded = true;
        this.state.chatMessages = msgs.slice(-120);
        this.render();
      },
      () => {}
    );
  }

  startVoiceNotesListener(roomId) {
    this.unsubVoiceNotes?.();
    this.seenVoiceNoteIds.clear();
    this.initialVoiceNotesLoaded = false;
    const uid = this.service.requireUid();

    this.unsubVoiceNotes = this.service.observeVoiceNotes(
      roomId,
      (notes) => {
        const newNotes = notes.filter((n) => !this.seenVoiceNoteIds.has(n.id));
        notes.forEach((n) => this.seenVoiceNoteIds.add(n.id));
        if (!this.initialVoiceNotesLoaded) {
          this.initialVoiceNotesLoaded = true;
          return;
        }
        for (const note of newNotes) {
          if (note.senderId && note.senderId !== uid) {
            this.enqueueVoicePlayback(note);
          }
        }
      },
      () => {}
    );
  }

  enqueueVoicePlayback(note) {
    if (!note || !note.audioBase64) return;
    while (this.voicePlaybackQueue.length >= 8) {
      this.voicePlaybackQueue.shift();
    }
    this.voicePlaybackQueue.push(note);
    if (!this.activeVoiceAudio) {
      this.playNextVoiceNote();
    }
  }

  setSpeakingPlayerId(playerId) {
    this.speakingPlayerId = playerId || null;
    this.syncSpeakingIndicatorsInDom();
  }

  syncSpeakingIndicatorsInDom() {
    const activeId = this.speakingPlayerId;
    document.querySelectorAll(".seat-card[data-seat-id]").forEach((card) => {
      const id = card.getAttribute("data-seat-id");
      card.classList.toggle("speaking", Boolean(activeId && id === activeId));
    });
    document.querySelectorAll("[data-speaker-badge]").forEach((badge) => {
      const id = badge.getAttribute("data-speaker-badge");
      badge.hidden = !(activeId && id === activeId);
    });
  }

  playNextVoiceNote() {
    this.stopCurrentVoiceAudio(false);
    const next = this.voicePlaybackQueue.shift();
    if (!next) {
      this.setSpeakingPlayerId(null);
      return;
    }

    const mime = next.mimeType || "audio/mp4";
    const audio = new Audio(`data:${mime};base64,${next.audioBase64}`);
    audio.preload = "auto";
    this.activeVoiceAudio = audio;
    this.setSpeakingPlayerId(next.senderId);

    const finish = () => {
      if (this.activeVoiceAudio === audio) {
        this.playNextVoiceNote();
      }
    };

    audio.addEventListener("ended", finish, { once: true });
    audio.addEventListener("error", finish, { once: true });

    const timeoutMs = Math.max(5000, Math.min(24000, (next.durationMs || 2000) + 4500));
    this.voiceWatchdogTimer = setTimeout(finish, timeoutMs);

    const playPromise = audio.play();
    if (playPromise && typeof playPromise.catch === "function") {
      playPromise.catch(() => {
        this.showToast(`🔊 ${next.senderName} vừa gửi tin nhắn thoại (chạm màn hình để bật âm thanh).`);
        finish();
      });
    }
  }

  stopCurrentVoiceAudio(clearQueue = true) {
    if (clearQueue) {
      this.voicePlaybackQueue = [];
    }
    if (this.voiceWatchdogTimer) {
      clearTimeout(this.voiceWatchdogTimer);
      this.voiceWatchdogTimer = null;
    }
    if (this.activeVoiceAudio) {
      try {
        this.activeVoiceAudio.pause();
        this.activeVoiceAudio.src = "";
      } catch {
        // ignore
      }
      this.activeVoiceAudio = null;
    }
    if (clearQueue) {
      this.setSpeakingPlayerId(null);
    }
  }

  pickSupportedVoiceMime() {
    if (typeof MediaRecorder === "undefined" || typeof MediaRecorder.isTypeSupported !== "function") {
      return "";
    }
    const candidates = ["audio/mp4", "audio/webm;codecs=opus", "audio/webm", "audio/ogg"];
    return candidates.find((m) => MediaRecorder.isTypeSupported(m)) || "";
  }

  updateVoiceRecordingUi(recording, elapsedMs = 0) {
    const btn = document.getElementById("btn-voice-mic");
    if (btn) btn.classList.toggle("recording", recording);
    const pill = document.getElementById("voice-rec-pill");
    if (pill) {
      if (recording) {
        pill.hidden = false;
        const sec = (Math.max(0, elapsedMs) / 1000).toFixed(1);
        pill.innerHTML = `<span class="voice-rec-dot"></span><span>Đang thu âm ${sec}s • Thả để gửi</span>`;
      } else {
        pill.hidden = true;
      }
    }
  }

  async startVoiceRecording() {
    if (this.isRecordingVoice || !this.activeRoomId || !this.activeHostUid) return;
    if (!navigator.mediaDevices?.getUserMedia || typeof MediaRecorder === "undefined") {
      this.showToast("Trình duyệt không hỗ trợ ghi âm micro.");
      return;
    }

    this.isRecordingVoice = true;
    this.voiceRecCancelFlag = false;
    this.voiceChunks = [];
    this.voiceRecStartMs = Date.now();
    this.updateVoiceRecordingUi(true, 0);

    try {
      const stream = await navigator.mediaDevices.getUserMedia({
        audio: { echoCancellation: true, noiseSuppression: true, channelCount: 1 }
      });

      if (!this.isRecordingVoice || this.voiceRecCancelFlag) {
        stream.getTracks().forEach((t) => t.stop());
        this.finishVoiceRecordingCleanup();
        return;
      }

      const preferredMime = this.pickSupportedVoiceMime();
      const opts = { audioBitsPerSecond: 24000 };
      if (preferredMime) opts.mimeType = preferredMime;

      const recorder = new MediaRecorder(stream, opts);
      this.voiceStream = stream;
      this.voiceRecorder = recorder;
      this.voiceRecMime = preferredMime || recorder.mimeType || "audio/webm";
      this.voiceRecStartMs = Date.now();

      recorder.ondataavailable = (ev) => {
        if (ev.data && ev.data.size > 0) this.voiceChunks.push(ev.data);
      };

      recorder.onstop = async () => {
        const elapsedMs = Date.now() - this.voiceRecStartMs;
        const cancelled = this.voiceRecCancelFlag;
        const chunks = this.voiceChunks.slice();
        const rawMime = (this.voiceRecMime || "audio/webm").split(";")[0] === "audio/webm" && this.voiceRecMime.includes("opus")
          ? "audio/webm;codecs=opus"
          : (this.voiceRecMime || "audio/webm").split(";")[0];

        stream.getTracks().forEach((t) => t.stop());
        this.finishVoiceRecordingCleanup();

        if (cancelled) return;
        if (elapsedMs < 350 || chunks.length === 0) {
          this.showToast("Giữ nút mic lâu hơn một chút để gửi tin nhắn thoại.");
          return;
        }

        const blob = new Blob(chunks, { type: rawMime });
        if (blob.size < 64) return;
        try {
          const base64 = await this.blobToBase64(blob);
          if (base64.length > 315000) {
            this.showToast("Đoạn ghi âm hơi dài, vui lòng nói ngắn hơn 15 giây.");
            return;
          }
          const snap = this.state.snapshot;
          const selfName = snap?.players.find((p) => p.id === snap.selfPlayerId)?.name || this.state.savedPlayerName;
          await this.service.sendVoiceNote({
            roomId: this.activeRoomId,
            hostUid: this.activeHostUid,
            senderName: selfName,
            mimeType: rawMime,
            audioBase64: base64,
            durationMs: Math.min(16000, Math.max(300, Math.round(elapsedMs))),
            memberUids: this.currentMemberUids
          });
        } catch (err) {
          this.showToast(`Không gửi được tin nhắn thoại: ${err?.message || "Lỗi mạng"}`);
        }
      };

      if (navigator.vibrate) {
        try { navigator.vibrate(25); } catch {}
      }

      recorder.start();
      this.voiceRecTimer = setInterval(() => {
        const elapsed = Date.now() - this.voiceRecStartMs;
        this.updateVoiceRecordingUi(true, elapsed);
        if (elapsed >= 15000) {
          this.stopVoiceRecording(false);
        }
      }, 100);
    } catch {
      this.finishVoiceRecordingCleanup();
      this.showToast("Không thể truy cập micro. Hãy cấp quyền Micro trong trình duyệt.");
    }
  }

  stopVoiceRecording(cancel = false) {
    if (!this.isRecordingVoice) return;
    this.voiceRecCancelFlag = Boolean(cancel);
    if (this.voiceRecTimer) {
      clearInterval(this.voiceRecTimer);
      this.voiceRecTimer = null;
    }
    if (this.voiceRecorder && this.voiceRecorder.state !== "inactive") {
      try {
        this.voiceRecorder.stop();
      } catch {
        this.finishVoiceRecordingCleanup();
      }
    } else {
      this.finishVoiceRecordingCleanup();
    }
  }

  finishVoiceRecordingCleanup() {
    if (this.voiceRecTimer) {
      clearInterval(this.voiceRecTimer);
      this.voiceRecTimer = null;
    }
    if (this.voiceStream) {
      try {
        this.voiceStream.getTracks().forEach((t) => t.stop());
      } catch {}
      this.voiceStream = null;
    }
    this.voiceRecorder = null;
    this.voiceChunks = [];
    this.isRecordingVoice = false;
    this.updateVoiceRecordingUi(false, 0);
    if (this.pendingRenderAfterVoice) {
      this.pendingRenderAfterVoice = false;
      this.render();
    }
  }

  blobToBase64(blob) {
    return new Promise((resolve, reject) => {
      const reader = new FileReader();
      reader.onloadend = () => {
        const res = String(reader.result || "");
        const idx = res.indexOf(",");
        resolve(idx >= 0 ? res.slice(idx + 1) : res);
      };
      reader.onerror = () => reject(new Error("Lỗi đọc âm thanh"));
      reader.readAsDataURL(blob);
    });
  }

  _syncDefaultRaiseSlider(snap) {
    const self = snap.players.find((p) => p.id === snap.selfPlayerId);
    if (!self) return;
    const maxTotal = self.currentBet + self.chips;
    const minTarget = Math.min(
      snap.currentBet === 0 ? snap.bigBlind : snap.currentBet + snap.minRaiseIncrement,
      maxTotal
    );
    if (this.state.raiseSliderValue < minTarget || this.state.raiseSliderValue > maxTotal) {
      this.state.raiseSliderValue = minTarget;
    }
  }

  // --- User Game Actions ---
  hostStartGame() {
    if (!this.state.isHost || !this.activeRoomId) return;
    const roomId = this.activeRoomId;
    this.enqueueHostOp(async () => {
      const res = this.hostEngine.startGame();
      if (!res.accepted) {
        this.state.errorMessage = res.errorMessage;
        this.render();
        return;
      }
      this.markPlayActivity();
      await this.syncHostState(roomId, true);
      if (res.systemAnnouncement) await this.postSystemMessage(roomId, res.systemAnnouncement);
    });
  }

  _pruneSamSelection(snap) {
    if (!snap || snap.gameType !== "SAM_LOC") return;
    const self = snap.players.find((p) => p.id === snap.selfPlayerId);
    const owned = new Set(self?.visibleCards || []);
    const next = new Set();
    for (const code of this.state.samSelectedCards) {
      if (owned.has(code)) next.add(code);
    }
    this.state.samSelectedCards = next;
  }

  sendAction(action, raiseTo = null, cardCodes = []) {
    const roomId = this.activeRoomId;
    if (!roomId) return;
    if (action === "SAM_PLAY" || action === "SAM_PASS") {
      this.state.samSelectedCards = new Set();
    }
    if (this.state.isHost) {
      const uid = this.service.requireUid();
      this.enqueueHostOp(async () => {
        const prevHand = this.hostEngine.handNumber;
        const res = this.hostEngine.applyAction(uid, action, raiseTo, cardCodes);
        if (!res.accepted) {
          this.showToast(res.errorMessage || "Không thể thực hiện.");
          return;
        }
        this.markPlayActivity();
        await this.syncHostState(roomId, this.hostEngine.handNumber !== prevHand || action === "SAM_PLAY");
        if (res.systemAnnouncement) await this.postSystemMessage(roomId, res.systemAnnouncement);
      });
    } else {
      this.service
        .submitCommand({
          roomId,
          hostUid: this.activeHostUid,
          senderName: this.state.savedPlayerName,
          commandType: "ACTION",
          actionName: action,
          amount: raiseTo || 0,
          note: Array.isArray(cardCodes) && cardCodes.length > 0 ? cardCodes.join(",") : ""
        })
        .catch((err) => this.showToast(`Gửi lệnh thất bại: ${err?.message || "Lỗi mạng"}`));
    }
  }

  hostDealNextHand() {
    if (!this.state.isHost || !this.activeRoomId) return;
    const roomId = this.activeRoomId;
    this.enqueueHostOp(async () => {
      const res = this.hostEngine.dealNextHand();
      if (!res.accepted) {
        this.showToast(res.errorMessage || "Chưa thể chia ván mới.");
        return;
      }
      this.markPlayActivity();
      await this.syncHostState(roomId, true);
      if (res.systemAnnouncement) await this.postSystemMessage(roomId, res.systemAnnouncement);
    });
  }

  hostResetMatch() {
    if (!this.state.isHost || !this.activeRoomId) return;
    const roomId = this.activeRoomId;
    this.enqueueHostOp(async () => {
      const res = this.hostEngine.resetMatch();
      if (!res.accepted) {
        this.showToast(res.errorMessage || "Không thể chơi lại.");
        return;
      }
      this.markPlayActivity();
      await this.syncHostState(roomId, true);
      if (res.systemAnnouncement) await this.postSystemMessage(roomId, res.systemAnnouncement);
    });
  }

  submitChipTopUp(amount, note) {
    const roomId = this.activeRoomId;
    if (!roomId) return;
    const amt = Math.max(10, Math.min(1000000, Math.floor(Number(amount) || 0)));
    this.state.modal = null;

    if (this.state.isHost) {
      const uid = this.service.requireUid();
      this.enqueueHostOp(async () => {
        const res = this.hostEngine.hostAddChipsDirect(uid, amt);
        if (!res.accepted) {
          this.showToast(res.errorMessage || "Số chip không hợp lệ.");
          return;
        }
        this.markPlayActivity();
        await this.syncHostState(roomId, false);
        if (res.systemAnnouncement) await this.postSystemMessage(roomId, res.systemAnnouncement);
        this.showToast(`Đã cộng +${formatChips(amt)} chip vào tài khoản của bạn.`);
      });
    } else {
      this.service
        .submitCommand({
          roomId,
          hostUid: this.activeHostUid,
          senderName: this.state.savedPlayerName,
          commandType: "CHIP_REQ",
          amount: amt,
          note: String(note || "").trim().slice(0, 80)
        })
        .then(() => this.showToast(`Đã gửi yêu cầu thêm ${formatChips(amt)} chip đến chủ phòng.`))
        .catch((err) => this.showToast(`Gửi yêu cầu thất bại: ${err?.message || "Lỗi mạng"}`));
    }
    this.render();
  }

  hostResolveChipRequest(reqId, approved) {
    if (!this.state.isHost || !this.activeRoomId) return;
    const roomId = this.activeRoomId;
    this.enqueueHostOp(async () => {
      const res = this.hostEngine.resolveChipRequest(reqId, approved);
      if (!res.accepted) {
        this.showToast(res.errorMessage || "Yêu cầu không còn tồn tại.");
        return;
      }
      this.markPlayActivity();
      await this.syncHostState(roomId, false);
      if (res.systemAnnouncement) await this.postSystemMessage(roomId, res.systemAnnouncement);
    });
  }

  sendChat(text) {
    const clean = String(text || "").trim();
    if (!clean || !this.activeRoomId || !this.activeHostUid) return;
    const snap = this.state.snapshot;
    const selfName = snap?.players.find((p) => p.id === snap.selfPlayerId)?.name || this.state.savedPlayerName;
    this.service
      .sendMessage({
        roomId: this.activeRoomId,
        hostUid: this.activeHostUid,
        senderName: selfName,
        text: clean,
        memberUids: this.currentMemberUids,
        systemMessage: false
      })
      .catch(() => {});
  }

  async postSystemMessage(roomId, text) {
    if (!this.activeHostUid) return;
    try {
      await this.service.sendMessage({
        roomId,
        hostUid: this.activeHostUid,
        senderName: "Hệ thống",
        text,
        memberUids: this.currentMemberUids,
        systemMessage: true
      });
    } catch {
      // ignore
    }
  }

  async leaveOrCloseRoom() {
    await this.tearDownSession(true);
    this.state.screen = "HUB";
    this.state.snapshot = null;
    this.state.isHost = false;
    this.state.isChatOpen = false;
    this.state.chatMessages = [];
    this.state.unreadChatCount = 0;
    this.state.errorMessage = null;
    this.render();
  }

  async tearDownSession(notifyRemote) {
    this.unsubHostCmds?.();
    this.unsubHostCmds = null;
    this.unsubRoom?.();
    this.unsubRoom = null;
    this.unsubPrivateHand?.();
    this.unsubPrivateHand = null;
    this.unsubMessages?.();
    this.unsubMessages = null;
    this.unsubVoiceNotes?.();
    this.unsubVoiceNotes = null;
    this.stopVoiceRecording(true);
    this.stopCurrentVoiceAudio(true);
    this.seenVoiceNoteIds.clear();
    this.initialVoiceNotesLoaded = false;
    clearInterval(this.hostTimerInterval);
    this.hostTimerInterval = null;

    const roomId = this.activeRoomId;
    const hostUid = this.activeHostUid;
    const wasHost = this.state.isHost;

    this.activeRoomId = null;
    this.activeHostUid = null;
    this.hostEngine = null;
    this.hostPasswordHash = "";
    this.lastSyncedHandNumber = -1;
    this.lastPlayActivityMs = 0;
    this.isAutoDisbanding = false;
    this.processedCmdIds.clear();

    if (notifyRemote && roomId) {
      try {
        if (wasHost) {
          await this.service.closeRoom(roomId);
        } else if (hostUid) {
          await this.service.submitCommand({
            roomId,
            hostUid,
            senderName: this.state.savedPlayerName,
            commandType: "LEAVE"
          });
        }
      } catch {
        // ignore network error on teardown
      }
    }
  }

  // --- Rendering ---
  renderCardHtml(code, sizeClass = "", showCornerSuit = false) {
    const parsed = parseCardCode(code);
    if (!parsed) return `<div class="card-placeholder"></div>`;
    const redClass = parsed.suit.isRed ? "red" : "";
    return `
      <div class="playing-card ${sizeClass} ${redClass}">
        <div class="card-top">
          <span>${esc(parsed.rank.display)}</span>
          ${showCornerSuit ? `<span class="card-suit-corner">${esc(parsed.suit.symbol)}</span>` : ""}
        </div>
        <div class="card-mid">${esc(parsed.suit.symbol)}</div>
      </div>
    `;
  }

  renderAccessGateScreen() {
    const errHtml = this.state.gateError ? `<div class="alert-error">${esc(this.state.gateError)}</div>` : "";
    return `
      <div class="container">
        <div class="hero-box">
          <img src="./hero.jpg" alt="Cafe Poker & Sâm Lốc" onerror="this.style.display='none'" />
          <div class="hero-overlay">
            <h1 class="brand-title">Cafe Poker &amp; Sâm</h1>
            <p class="brand-sub">Khu vực giải trí nội bộ • iPhone, Android &amp; PC</p>
          </div>
        </div>

        <div class="card felt col">
          <div class="gate-notice-box" role="alert">
            <div class="gate-notice-title">⚠️ Thông báo quan trọng</div>
            <p class="gate-notice-text">${esc(WEB_DISCLAIMER_TEXT)}</p>
          </div>

          <form id="gate-form" class="col" style="gap:12px;">
            <div class="field">
              <label for="gate-password-input">🔒 Nhập mật khẩu truy cập trang web</label>
              <div class="gate-pwd-row">
                <input
                  class="input"
                  id="gate-password-input"
                  type="${this.state.gateShowPassword ? "text" : "password"}"
                  value="${esc(this.state.gatePasswordInput)}"
                  placeholder="Nhập mật khẩu để vào..."
                  autocomplete="off"
                  autocapitalize="none"
                  autocorrect="off"
                  spellcheck="false"
                />
                <button type="button" class="icon-btn" id="btn-gate-toggle-pwd" title="Hiện / Ẩn mật khẩu">
                  ${this.state.gateShowPassword ? "🙈" : "👁"}
                </button>
              </div>
            </div>

            ${errHtml}

            <button type="submit" class="btn btn-gold btn-full" id="btn-gate-submit">
              Tôi đã hiểu &amp; Vào ứng dụng
            </button>
          </form>
        </div>
      </div>
    `;
  }

  renderAuthScreen() {
    const errHtml = this.state.errorMessage
      ? `<div class="alert-error">${esc(this.state.errorMessage)}</div>`
      : "";
    return `
      <div class="container">
        <div class="hero-box">
          <img src="./hero.jpg" alt="Cafe Poker & Sâm Lốc" onerror="this.style.display='none'" />
          <div class="hero-overlay">
            <h1 class="brand-title">Cafe Poker &amp; Sâm</h1>
            <p class="brand-sub">Texas Hold'em Poker &amp; Sâm Lốc • Chơi chung iPhone, Android &amp; PC</p>
          </div>
        </div>

        <div class="card felt col">
          <div>
            <h2 style="margin:0 0 6px;color:var(--gold);font-size:1.2rem;">Chơi Online từ xa (0đ)</h2>
            <p style="margin:0;color:var(--muted);font-size:0.9rem;line-height:1.5;">
              Kết nối trực tiếp cùng bàn với ứng dụng trên Android &amp; iPhone qua 4G, 5G hoặc khác Wi-Fi.
            </p>
          </div>

          <div class="col" style="gap:8px;font-size:0.86rem;color:var(--text);">
            <div>♠ <strong>Poker Texas Hold'em</strong> (2–8 người) &amp; ♦ <strong>Sâm Lốc 10 lá</strong> (2–5 người)</div>
            <div>🔒 Chủ phòng cài mật khẩu, chọn mức cược/lá &amp; chip khởi đầu</div>
            <div>🪙 Xin thêm chip giữa ván có chủ phòng đồng ý duyệt ngay</div>
            <div>🏆 Hiển thị kết quả cả bàn &amp; trò chuyện trực tiếp</div>
          </div>

          ${errHtml}

          <button class="btn btn-gold btn-full" id="btn-google-signin" ${!this.state.authReady || this.state.isBusy ? "disabled" : ""}>
            ${!this.state.authReady ? "Đang khởi tạo..." : this.state.isBusy ? "Đang đăng nhập..." : "Đăng nhập bằng Google"}
          </button>

          <div class="ios-tip">
            📱 <strong>Mẹo cho iPhone:</strong> Mở bằng Safari → nhấn nút <strong>Chia sẻ (↑)</strong> → chọn <strong>Thêm vào Màn hình chính</strong> để dùng toàn màn hình như ứng dụng thật!
          </div>
        </div>
      </div>
    `;
  }

  renderHubScreen() {
    const user = this.state.user;
    const errHtml = this.state.errorMessage ? `<div class="alert-error">${esc(this.state.errorMessage)}</div>` : "";
    const filter = this.state.hubGameFilter;
    const filteredRooms =
      filter === "POKER"
        ? this.state.openRooms.filter((r) => r.gameType !== "SAM_LOC")
        : filter === "SAM_LOC"
        ? this.state.openRooms.filter((r) => r.gameType === "SAM_LOC")
        : this.state.openRooms;

    const roomsHtml = this.state.isLoadingRooms
      ? `<div class="card" style="text-align:center;color:var(--muted);">Đang tải danh sách phòng Online...</div>`
      : filteredRooms.length === 0
      ? `<div class="card" style="text-align:center;padding:28px 18px;">
           <div style="font-size:2rem;margin-bottom:8px;">☕🃏</div>
           <div style="font-weight:700;margin-bottom:6px;">Chưa có phòng Online nào đang mở</div>
           <div style="font-size:0.86rem;color:var(--muted);">Chọn Poker hoặc Sâm Lốc rồi nhấn "Tạo phòng" để gửi mã 6 ký tự cho bạn bè trên iPhone &amp; Android.</div>
         </div>`
      : filteredRooms
          .map((r) => {
            const isSam = r.gameType === "SAM_LOC";
            return `
          <button class="room-card" style="border-color:${isSam ? "rgba(60,209,158,0.45)" : "rgba(226,180,84,0.35)"};" data-join-room="${esc(r.roomId)}">
            <div class="row-between">
              <div>
                <div class="row" style="gap:7px;">
                  <span class="pill ${isSam ? "mint" : "gold"}">${isSam ? "♦ SÂM LỐC" : "♠ POKER"}</span>
                  <div style="font-weight:700;color:var(--gold);font-size:1rem;">${esc(r.roomName)}</div>
                </div>
                <div style="font-size:0.8rem;color:var(--muted);margin-top:3px;">
                  Chủ phòng: ${esc(r.hostName)}${isSam ? ` • Cược ${formatChips(r.samBetPerCard)}/lá` : ""}
                </div>
              </div>
              <span class="pill mint mono">#${esc(r.roomId)}</span>
            </div>
            <div class="row" style="flex-wrap:wrap;gap:6px;">
              <span class="pill mono">👤 ${r.playerCount}/${r.maxPlayers}</span>
              <span class="pill mono">🪙 ${formatChips(r.startingChips)}</span>
              <span class="pill mono">⏱ ${r.turnTimeoutSeconds}s</span>
              <span class="pill ${r.passwordRequired ? "gold" : ""}">${r.passwordRequired ? "🔒 Mật khẩu" : "🔓 Mở"}</span>
            </div>
          </button>
        `;
          })
          .join("");

    const selectedCreateGame = this.state.createForm.gameType;
    return `
      <header class="topbar">
        <div class="topbar-title">
          <h1>Cafe Poker &amp; Sâm</h1>
          <span>${esc(user?.email || user?.displayName || "")}</span>
        </div>
        <div class="topbar-actions" style="gap:8px;">
          <span class="online-count-pill" id="online-count-badge" title="Số người chơi đang online trên Android & Web">
            <span class="online-dot"></span>
            <span id="online-count-text">${this.state.onlineUsersCount} người đang online</span>
          </span>
          <button class="icon-btn danger" id="btn-signout" title="Đăng xuất">Thoát</button>
        </div>
      </header>
      <div class="container col">
        ${errHtml}

        <div class="card lobby-chat-card">
          <div class="row-between" style="gap:8px;">
            <strong style="color:var(--gold);font-size:0.95rem;">💬 Phòng chat cộng đồng (Sảnh chờ)</strong>
            <div class="row" style="gap:6px;">
              ${
                this.service.isLobbyAdmin()
                  ? `<button type="button" class="icon-btn danger" id="btn-clear-lobby-chat" style="padding:4px 9px;font-size:0.74rem;min-height:28px;" ${
                      this.state.lobbyChatMessages.length === 0 ? "hidden" : ""
                    } ${this.state.isBusy ? "disabled" : ""} title="Xóa hết tin nhắn khu vực chat ngoài sảnh">🗑 Xóa hết</button>`
                  : ""
              }
              <span class="pill mint" style="font-size:0.72rem;">Trượt lên xem tin cũ</span>
            </div>
          </div>
          <div class="lobby-chat-feed-wrap">
            <div class="lobby-chat-feed" id="lobby-chat-feed">
              ${this.renderLobbyChatItemsHtml()}
            </div>
            <button type="button" class="lobby-chat-jump-btn" id="btn-lobby-chat-jump" hidden>↓ Tin mới nhất</button>
          </div>
          <div class="lobby-chat-quick">
            ${LOBBY_QUICK_CHATS.map((q) => `<button type="button" class="chip-btn" style="white-space:nowrap;" data-lobby-quick-chat="${esc(q)}">${esc(q)}</button>`).join("")}
          </div>
          <form id="lobby-chat-form" class="lobby-chat-form">
            <input
              class="input"
              id="lobby-chat-input"
              maxlength="240"
              value="${esc(this.state.lobbyChatDraft)}"
              placeholder="Nhắn tìm bàn hoặc rủ mọi người chơi..."
              autocomplete="off"
            />
            <button type="submit" class="btn btn-gold" style="min-width:68px;padding:10px 14px;">Gửi</button>
          </form>
        </div>

        <div style="font-size:0.78rem;color:var(--muted);font-weight:700;letter-spacing:0.6px;">CHỌN TRÒ CHƠI</div>
        <div class="grid-2">
          <button type="button" class="game-choice-card ${selectedCreateGame === "POKER" ? "selected-gold" : ""}" data-hub-pick-game="POKER">
            <div class="row-between">
              <strong style="font-size:1.3rem;color:var(--gold);">♠</strong>
              ${selectedCreateGame === "POKER" ? `<span class="pill gold">ĐANG CHỌN</span>` : ""}
            </div>
            <strong style="color:${selectedCreateGame === "POKER" ? "var(--gold)" : "var(--text)"};">Poker</strong>
            <span style="font-size:0.78rem;color:var(--muted);">Texas Hold'em • 2–8 người</span>
          </button>
          <button type="button" class="game-choice-card ${selectedCreateGame === "SAM_LOC" ? "selected-mint" : ""}" data-hub-pick-game="SAM_LOC">
            <div class="row-between">
              <strong style="font-size:1.3rem;color:var(--mint);">♦</strong>
              ${selectedCreateGame === "SAM_LOC" ? `<span class="pill mint">ĐANG CHỌN</span>` : ""}
            </div>
            <strong style="color:${selectedCreateGame === "SAM_LOC" ? "var(--mint)" : "var(--text)"};">Sâm Lốc</strong>
            <span style="font-size:0.78rem;color:var(--muted);">10 lá • Chặt 2 • 2–5 người</span>
          </button>
        </div>

        <div class="grid-2">
          <button class="btn btn-gold" id="btn-open-create" ${this.state.isBusy ? "disabled" : ""}>
            + Tạo ${selectedCreateGame === "SAM_LOC" ? "Sâm Lốc" : "Poker"}
          </button>
          <button class="btn btn-outline-mint" id="btn-open-join-code" ${this.state.isBusy ? "disabled" : ""}>🔑 Nhập mã phòng</button>
        </div>

        <div class="chip-presets" style="margin-top:2px;">
          <button type="button" class="chip-btn ${filter === "ALL" ? "active" : ""}" data-hub-filter="ALL">Tất cả (${this.state.openRooms.length})</button>
          <button type="button" class="chip-btn ${filter === "POKER" ? "active" : ""}" data-hub-filter="POKER">♠ Poker</button>
          <button type="button" class="chip-btn ${filter === "SAM_LOC" ? "active" : ""}" data-hub-filter="SAM_LOC">♦ Sâm Lốc</button>
        </div>

        <div class="row-between" style="margin-top:2px;">
          <span style="font-size:0.88rem;color:var(--muted);font-weight:600;">
            Phòng Online đang mở (${filteredRooms.length})
          </span>
          ${this.state.isBusy ? `<span class="pill gold">Đang kết nối...</span>` : ""}
        </div>

        <div class="col">${roomsHtml}</div>
      </div>
    `;
  }

  renderCreateScreen() {
    const f = this.state.createForm;
    const isSam = f.gameType === "SAM_LOC";
    const parsedChips = Math.max(100, Math.min(1000000, Math.floor(Number(f.startingChips) || 2000)));
    const parsedSamBet = Math.max(1, Math.min(100000, Math.floor(Number(f.samBetPerCard) || 50)));
    const sb = Math.max(5, Math.floor(parsedChips / 100));
    const bb = sb * 2;
    const errHtml = this.state.errorMessage ? `<div class="alert-error">${esc(this.state.errorMessage)}</div>` : "";
    const chipPresets = [1000, 2000, 5000, 10000];
    const samBetPresets = [10, 20, 50, 100, 200, 500];
    const timerPresets = [15, 20, 30, 45, 60];

    return `
      <header class="topbar">
        <div class="row">
          <button class="icon-btn" id="btn-back-hub">←</button>
          <div class="topbar-title">
            <h1>${isSam ? "Tạo phòng Sâm Lốc Online" : "Tạo phòng Poker Online"}</h1>
            <span>Tự động tạo mã phòng 6 ký tự</span>
          </div>
        </div>
      </header>
      <div class="container col">
        ${errHtml}

        <div class="card col">
          <strong style="font-size:0.95rem;">Chọn trò chơi</strong>
          <div class="grid-2">
            <button type="button" class="chip-btn ${!isSam ? "active" : ""}" data-create-game="POKER">♠ Poker (2–8 người)</button>
            <button type="button" class="chip-btn ${isSam ? "active" : ""}" data-create-game="SAM_LOC">♦ Sâm Lốc (2–5 người)</button>
          </div>
        </div>

        <div class="card col">
          <div class="field">
            <label for="inp-player-name">Tên hiển thị của bạn</label>
            <input class="input" id="inp-player-name" maxlength="20" value="${esc(f.playerName)}" placeholder="Nhập tên của bạn..." />
          </div>
          <div class="field">
            <label for="inp-room-name">Tên phòng</label>
            <input class="input" id="inp-room-name" maxlength="28" value="${esc(f.roomName)}" placeholder="${isSam ? "VD: Sâm Lốc Tối Nay" : "VD: Bàn Cafe Tối Nay"}" />
          </div>
          <div class="field">
            <label for="inp-room-pwd">Mật khẩu phòng (để trống nếu mở)</label>
            <input class="input" id="inp-room-pwd" type="password" maxlength="24" value="${esc(f.password)}" placeholder="Không bắt buộc" />
          </div>
        </div>

        <div class="card col">
          <div class="row-between">
            <strong style="font-size:0.95rem;">🪙 Số chip bắt đầu</strong>
            <span class="pill mint mono">${isSam ? "Chủ phòng duyệt thêm chip" : `SB ${sb} / BB ${bb}`}</span>
          </div>
          <div class="chip-presets">
            ${chipPresets
              .map(
                (v) =>
                  `<button type="button" class="chip-btn ${parsedChips === v ? "active" : ""}" data-chip-preset="${v}">${formatChips(v)}</button>`
              )
              .join("")}
          </div>
          <input class="input mono" id="inp-starting-chips" type="number" min="100" max="1000000" value="${parsedChips}" />
        </div>

        ${
          isSam
            ? `
        <div class="card col" style="border-color:rgba(60,209,158,0.5);">
          <div class="row-between">
            <strong style="font-size:0.95rem;color:var(--mint);">♦ Mức cược mỗi lá (Sâm Lốc)</strong>
            <span class="pill mint mono">${formatChips(parsedSamBet)} / lá</span>
          </div>
          <div class="chip-presets">
            ${samBetPresets
              .map(
                (v) =>
                  `<button type="button" class="chip-btn ${parsedSamBet === v ? "active" : ""}" data-sam-bet-preset="${v}">${formatChips(v)}</button>`
              )
              .join("")}
          </div>
          <input class="input mono" id="inp-sam-bet" type="number" min="1" max="100000" value="${parsedSamBet}" />
          <div style="font-size:0.78rem;color:var(--muted);">
            Chặt 2 / Thối Tứ quý: ${formatChips(parsedSamBet * 10)} (x10) • Cóng: ${formatChips(parsedSamBet * 15)} (x15) • Báo Sâm: ${formatChips(parsedSamBet * 20)} (x20)
          </div>
        </div>
        `
            : ""
        }

        <div class="card col">
          <div class="row-between">
            <strong style="font-size:0.95rem;">⏱ Thời gian mỗi lượt</strong>
            <span class="pill gold mono">${f.turnTimeoutSeconds} giây / lượt</span>
          </div>
          <div class="chip-presets">
            ${timerPresets
              .map(
                (s) =>
                  `<button type="button" class="chip-btn ${f.turnTimeoutSeconds === s ? "active" : ""}" data-timer-preset="${s}">${s}s</button>`
              )
              .join("")}
          </div>
          <input type="range" id="inp-turn-timer" min="10" max="90" step="5" value="${f.turnTimeoutSeconds}" style="width:100%;accent-color:var(--gold);" />
          <div style="font-size:0.8rem;color:var(--muted);">
            ${
              isSam
                ? "Hết giờ hệ thống sẽ tự động Bỏ lượt hoặc đánh lá nhỏ nhất khi mở vòng mới."
                : "Hết thời gian suy nghĩ hệ thống sẽ tự động Xem bài hoặc Bỏ bài."
            }
          </div>
        </div>

        <button class="btn btn-gold btn-full" id="btn-confirm-create" ${this.state.isBusy ? "disabled" : ""}>
          ${this.state.isBusy ? "Đang tạo phòng..." : isSam ? "♦ Mở phòng Sâm Lốc Online" : "♠ Mở phòng Poker Online"}
        </button>
      </div>
    `;
  }

  renderLobbyScreen() {
    const snap = this.state.snapshot;
    if (!snap) return "";
    const isSam = snap.gameType === "SAM_LOC";
    const canStart = snap.players.length >= 2;
    const shareUrl = `${window.location.origin}${window.location.pathname}?room=${snap.roomId}`;

    return `
      <header class="topbar">
        <div class="topbar-title">
          <h1>${esc(snap.roomName)}</h1>
          <span>${isSam ? "♦ Sâm Lốc Online" : "♠ Poker Online"} • ${snap.players.length}/${snap.maxPlayers} người chơi</span>
        </div>
        <div class="topbar-actions">
          <button class="icon-btn gold" id="btn-open-chat">
            💬
            ${this.state.unreadChatCount > 0 ? `<span class="badge-count">${this.state.unreadChatCount}</span>` : ""}
          </button>
          <button class="icon-btn danger" id="btn-leave-room">${this.state.isHost ? "Đóng" : "Rời"}</button>
        </div>
      </header>

      <div class="container col">
        <div class="card gold-border col">
          <div class="row-between">
            <div>
              <div style="font-size:0.74rem;color:var(--muted);letter-spacing:0.6px;">MÃ PHÒNG ONLINE (GỬI BẠN BÈ)</div>
              <div class="mono" style="font-size:1.55rem;font-weight:800;color:var(--mint);letter-spacing:2px;">${esc(snap.roomId)}</div>
            </div>
            <div class="row">
              <button class="icon-btn gold" id="btn-copy-code">📋 Mã</button>
              <button class="icon-btn gold" id="btn-copy-link" data-share-url="${esc(shareUrl)}">🔗 Link</button>
            </div>
          </div>

          <div class="row" style="flex-wrap:wrap;gap:8px;">
            <span class="pill ${isSam ? "mint" : "gold"}">${isSam ? "♦ SÂM LỐC (10 LÁ)" : "♠ TEXAS HOLD'EM"}</span>
            <span class="pill mono">🪙 ${formatChips(snap.startingChips)}</span>
            ${
              isSam
                ? `<span class="pill mint mono">Cược ${formatChips(snap.samBetPerCard)}/lá</span>`
                : `<span class="pill mono">SB/BB ${snap.smallBlind}/${snap.bigBlind}</span>`
            }
            <span class="pill mono">⏱ ${snap.turnTimeoutSeconds}s</span>
            <span class="pill ${snap.hasPassword ? "gold" : ""}">${snap.hasPassword ? "🔒 Có mật khẩu" : "🔓 Mở"}</span>
          </div>
        </div>

        <div style="font-size:0.86rem;color:var(--muted);font-weight:600;">
          Người chơi trong bàn (${snap.players.length}/${snap.maxPlayers})
        </div>

        <div class="col">
          ${snap.players
            .map((p) => {
              const isSelf = p.id === snap.selfPlayerId;
              return `
                <div class="card" style="padding:12px 14px;margin:0;border-color:${isSelf ? "rgba(60,209,158,0.55)" : "var(--border-subtle)"};">
                  <div class="row-between">
                    <div class="row">
                      <div style="width:38px;height:38px;border-radius:50%;background:${p.host ? "rgba(226,180,84,0.2)" : "var(--mint-bg)"};color:${p.host ? "var(--gold)" : "var(--mint)"};display:flex;align-items:center;justify-content:center;font-weight:800;">
                        ${esc((p.name[0] || "P").toUpperCase())}
                      </div>
                      <div>
                        <div class="row" style="gap:6px;">
                          <strong>${esc(p.name)}</strong>
                          ${p.host ? `<span class="pill gold">CHỦ PHÒNG</span>` : ""}
                          ${isSelf ? `<span class="pill mint">BẠN</span>` : ""}
                        </div>
                        <div style="font-size:0.78rem;color:var(--muted);">Ghế #${p.seatIndex + 1} • Sẵn sàng</div>
                      </div>
                    </div>
                    <div class="mono" style="color:var(--gold);font-weight:700;">${formatChips(p.chips)}</div>
                  </div>
                </div>
              `;
            })
            .join("")}
        </div>

        <div class="card" style="margin-top:8px;">
          ${
            this.state.isHost
              ? `<div style="font-size:0.82rem;color:${canStart ? "var(--mint)" : "var(--muted)"};margin-bottom:10px;text-align:center;">
                   ${
                     canStart
                       ? "Khi bắt đầu, phòng sẽ tự động KHÓA và không nhận thêm người chơi."
                       : `Gửi mã phòng ${esc(snap.roomId)} hoặc link mời cho bạn bè (cần ít nhất 2 người để bắt đầu).`
                   }
                 </div>
                 <button class="btn btn-gold btn-full" id="btn-start-game" ${canStart ? "" : "disabled"}>
                   ▶ Bắt đầu chơi &amp; Khóa phòng
                 </button>`
              : `<div style="text-align:center;color:var(--mint);font-weight:600;padding:6px 0;">
                   Đang chờ chủ phòng bắt đầu ván đấu...
                 </div>`
          }
        </div>
      </div>
    `;
  }

  renderTableScreen() {
    const snap = this.state.snapshot;
    if (!snap) return "";
    const self = snap.players.find((p) => p.id === snap.selfPlayerId);
    const opponents = snap.players.filter((p) => p.id !== snap.selfPlayerId);
    const isBetting = ["PREFLOP", "FLOP", "TURN", "RIVER"].includes(snap.stage);
    const isShowdown = snap.stage === "SHOWDOWN" || snap.stage === "MATCH_OVER";
    const isMyTurn = isBetting && snap.activePlayerId === snap.selfPlayerId;

    // Pending chip requests banner for Host
    const pendingReqs = this.state.isHost ? snap.pendingChipRequests || [] : [];
    const chipReqBannerHtml =
      pendingReqs.length > 0
        ? `
        <div class="chip-req-banner">
          <div class="row-between">
            <strong style="color:var(--gold);font-size:0.9rem;">🪙 Yêu cầu thêm chip (${pendingReqs.length})</strong>
            <span class="pill gold mono">+${formatChips(pendingReqs[0].amount)}</span>
          </div>
          <div style="font-size:0.86rem;">
            <strong>${esc(pendingReqs[0].playerName)}</strong> (đang có ${formatChips(pendingReqs[0].currentChips)} chip) xin thêm <strong>${formatChips(pendingReqs[0].amount)} chip</strong>
            ${pendingReqs[0].note ? `<div style="color:var(--muted);margin-top:3px;">“${esc(pendingReqs[0].note)}”</div>` : ""}
          </div>
          <div class="grid-2">
            <button class="btn btn-mint" style="min-height:42px;" data-approve-chip="${esc(pendingReqs[0].id)}">✓ Đồng ý</button>
            <button class="btn btn-danger" style="min-height:42px;" data-reject-chip="${esc(pendingReqs[0].id)}">✕ Từ chối</button>
          </div>
        </div>
      `
        : "";

    // Community cards (5 slots)
    const boardHtml = [0, 1, 2, 3, 4]
      .map((i) => (snap.communityCards[i] ? this.renderCardHtml(snap.communityCards[i]) : `<div class="card-placeholder"></div>`))
      .join("");

    // Universal End-of-Hand Winner Spotlight (shown to BOTH winners and losers)
    const winnerSpotlightHtml = isShowdown
      ? (() => {
          const winners = snap.handWinners || [];
          const iWon = snap.winnerIds.includes(snap.selfPlayerId);
          const canDealNext = snap.players.filter((p) => p.chips > 0 && p.connected).length >= 2;
          return `
            <div class="winner-spotlight">
              <div class="row-between">
                <strong style="color:var(--gold);font-size:1.02rem;">
                  🏆 ${snap.stage === "MATCH_OVER" ? "KẾT THÚC VÁN & BẢNG XẾP HẠNG" : `KẾT QUẢ VÁN #${snap.handNumber}`}
                </strong>
                <span class="pill ${iWon ? "mint" : "gold"}">${iWon ? "BẠN THẮNG!" : "XEM KẾT QUẢ"}</span>
              </div>
              ${
                winners.length > 0
                  ? winners
                      .map(
                        (w) => `
                      <div class="row-between" style="background:rgba(7,11,9,0.55);padding:9px 12px;border-radius:12px;">
                        <div>
                          <strong style="color:${w.playerId === snap.selfPlayerId ? "var(--mint)" : "var(--text)"};">
                            👑 ${esc(w.playerName)}${w.playerId === snap.selfPlayerId ? " (Bạn)" : ""}
                          </strong>
                          ${w.handLabel ? `<div style="font-size:0.78rem;color:var(--muted);">${esc(w.handLabel)}</div>` : ""}
                        </div>
                        <span class="mono" style="color:var(--gold);font-weight:800;">+${formatChips(w.amountWon)}</span>
                      </div>
                    `
                      )
                      .join("")
                  : `<div style="font-size:0.9rem;">${esc(snap.winningSummary)}</div>`
              }
              <div style="font-size:0.82rem;color:var(--muted);">${esc(snap.winningSummary)}</div>
              ${
                this.state.isHost
                  ? `<div class="grid-2">
                       ${
                         canDealNext
                           ? `<button class="btn btn-gold" id="btn-deal-next">🃏 Chia ván tiếp</button>`
                           : `<button class="btn btn-surface" disabled>Cần ≥2 người còn chip</button>`
                       }
                       ${
                         snap.stage === "MATCH_OVER"
                           ? `<button class="btn btn-outline-mint" id="btn-reset-match">↻ Chơi lại từ đầu</button>`
                           : `<button class="btn btn-outline-gold" id="btn-open-chip-modal-2">+ Thêm chip</button>`
                       }
                     </div>`
                  : `<div style="font-size:0.82rem;color:var(--mint);text-align:center;">
                       Đang chờ chủ phòng chia ván tiếp theo... (Bạn có thể nhấn "+ Xin chip" bất kỳ lúc nào)
                     </div>`
              }
            </div>
          `;
        })()
      : "";

    // Opponent seats
    const opponentsHtml = opponents
      .map((p) => {
        const isActive = isBetting && snap.activePlayerId === p.id;
        const isWinner = isShowdown && snap.winnerIds.includes(p.id);
        const timerPct = Math.max(0, Math.min(100, (snap.turnRemainingSeconds / Math.max(1, snap.turnTimeoutSeconds)) * 100));
        const cardsHtml =
          p.visibleCards && p.visibleCards.length > 0
            ? p.visibleCards.map((c) => this.renderCardHtml(c, "sm")).join("")
            : p.hasHoleCards && !p.folded && !p.eliminated
            ? `<div class="playing-card-back"></div><div class="playing-card-back"></div>`
            : "";

        const isSpeaking = this.speakingPlayerId === p.id;
        return `
          <div class="seat-card ${isActive ? "active" : ""} ${isWinner ? "winner" : ""} ${isSpeaking ? "speaking" : ""} ${p.folded || p.eliminated ? "folded" : ""}" data-seat-id="${esc(p.id)}">
            <div class="row-between">
              <strong style="font-size:0.88rem;white-space:nowrap;overflow:hidden;text-overflow:ellipsis;">${esc(p.name)}</strong>
              <div class="row" style="gap:3px;">
                <span class="speaker-badge" data-speaker-badge="${esc(p.id)}" ${isSpeaking ? "" : "hidden"} title="Đang phát tin nhắn thoại">🔊</span>
                ${p.dealer ? `<span class="pill gold" style="padding:2px 6px;">D</span>` : ""}
                ${p.smallBlind ? `<span class="pill" style="padding:2px 5px;">SB</span>` : ""}
                ${p.bigBlind ? `<span class="pill" style="padding:2px 5px;">BB</span>` : ""}
              </div>
            </div>
            <div class="row-between">
              <span class="mono" style="color:var(--gold);font-size:0.86rem;font-weight:700;">🪙 ${formatChips(p.chips)}</span>
              ${p.currentBet > 0 ? `<span class="pill mint mono" style="padding:2px 6px;">+${formatChips(p.currentBet)}</span>` : ""}
            </div>
            ${cardsHtml ? `<div class="row" style="gap:5px;margin-top:2px;">${cardsHtml}</div>` : ""}
            ${
              p.winningHandLabel
                ? `<div style="font-size:0.74rem;color:var(--mint);font-weight:600;">${esc(p.winningHandLabel)}${p.wonAmount > 0 ? ` (+${formatChips(p.wonAmount)})` : ""}</div>`
                : p.lastActionLabel
                ? `<div style="font-size:0.74rem;color:var(--muted);">${esc(p.lastActionLabel)}</div>`
                : ""
            }
            ${
              isActive
                ? `<div class="timer-bar"><div class="timer-bar-fill ${snap.turnRemainingSeconds <= 5 ? "urgent" : ""}" data-timer-fill style="width:${timerPct}%"></div></div>`
                : ""
            }
          </div>
        `;
      })
      .join("");

    // Self player & Betting controls
    let selfHtml = "";
    if (self) {
      const toCall = Math.max(0, snap.currentBet - self.currentBet);
      const maxTotal = self.currentBet + self.chips;
      const minRaiseTarget = Math.min(
        snap.currentBet === 0 ? snap.bigBlind : snap.currentBet + snap.minRaiseIncrement,
        maxTotal
      );
      const sliderVal = Math.max(minRaiseTarget, Math.min(this.state.raiseSliderValue || minRaiseTarget, maxTotal));
      const canRaise = self.chips > toCall && maxTotal > snap.currentBet;
      const selfCardsHtml =
        self.visibleCards && self.visibleCards.length > 0
          ? self.visibleCards.map((c) => this.renderCardHtml(c, "lg")).join("")
          : `<div style="color:var(--muted);font-size:0.84rem;">${self.eliminated ? "Hết chip — nhấn + Xin chip để chơi ván tiếp" : "Chưa có bài"}</div>`;
      const timerPct = Math.max(0, Math.min(100, (snap.turnRemainingSeconds / Math.max(1, snap.turnTimeoutSeconds)) * 100));

      selfHtml = `
        <div class="self-panel ${isMyTurn ? "my-turn" : ""}">
          <div class="row-between">
            <div>
              <div class="row" style="gap:6px;">
                <strong style="font-size:1rem;">${esc(self.name)}</strong>
                <span class="pill mint">BẠN</span>
                ${self.dealer ? `<span class="pill gold">D</span>` : ""}
                ${self.smallBlind ? `<span class="pill">SB</span>` : ""}
                ${self.bigBlind ? `<span class="pill">BB</span>` : ""}
              </div>
              <div class="mono" style="color:var(--gold);font-weight:800;font-size:1.05rem;margin-top:3px;">
                🪙 ${formatChips(self.chips)} chip
                ${self.currentBet > 0 ? `<span style="color:var(--mint);font-size:0.84rem;"> • Đã cược ${formatChips(self.currentBet)}</span>` : ""}
              </div>
            </div>
            <div class="row" style="gap:7px;">${selfCardsHtml}</div>
          </div>

          ${
            isMyTurn
              ? `
              <div class="row-between" data-timer-header style="font-size:0.8rem;color:${snap.turnRemainingSeconds <= 5 ? "var(--crimson)" : "var(--gold)"};font-weight:700;">
                <span>⚡ ĐẾN LƯỢT BẠN HÀNH ĐỘNG</span>
                <span class="mono" data-timer-text>${snap.turnRemainingSeconds}s</span>
              </div>
              <div class="timer-bar"><div class="timer-bar-fill ${snap.turnRemainingSeconds <= 5 ? "urgent" : ""}" data-timer-fill style="width:${timerPct}%"></div></div>

              ${
                canRaise
                  ? `
                  <div class="raise-box">
                    <div class="row-between" style="font-size:0.82rem;">
                      <span style="color:var(--muted);">${snap.currentBet === 0 ? "Mức cược" : "Tố lên tổng"}</span>
                      <strong class="mono" style="color:var(--gold);" id="raise-val-label">${formatChips(sliderVal)} chip</strong>
                    </div>
                    <input type="range" id="raise-slider" min="${minRaiseTarget}" max="${maxTotal}" step="${Math.max(1, snap.smallBlind)}" value="${sliderVal}" style="width:100%;accent-color:var(--gold);" />
                    <div class="row" style="gap:6px;">
                      <button type="button" class="chip-btn" style="flex:1;" data-raise-preset="${minRaiseTarget}">Min</button>
                      <button type="button" class="chip-btn" style="flex:1;" data-raise-preset="${Math.min(maxTotal, Math.max(minRaiseTarget, snap.currentBet + Math.floor(snap.pot / 2)))}">½ Pot</button>
                      <button type="button" class="chip-btn" style="flex:1;" data-raise-preset="${Math.min(maxTotal, Math.max(minRaiseTarget, snap.currentBet + snap.pot))}">Pot</button>
                      <button type="button" class="chip-btn" style="flex:1;color:var(--crimson);" data-raise-preset="${maxTotal}">All-in</button>
                    </div>
                  </div>
                `
                  : ""
              }

              <div class="action-bar">
                <button class="btn btn-danger" id="btn-act-fold">Bỏ bài</button>
                ${
                  toCall === 0
                    ? `<button class="btn btn-outline-mint" id="btn-act-check">Xem bài</button>`
                    : `<button class="btn btn-mint" id="btn-act-call">Theo ${formatChips(Math.min(toCall, self.chips))}</button>`
                }
                ${
                  canRaise
                    ? `<button class="btn btn-gold" id="btn-act-raise">${snap.currentBet === 0 ? "Cược" : "Tố"} ${formatChips(sliderVal)}</button>`
                    : `<button class="btn btn-gold" id="btn-act-allin" ${self.chips <= 0 ? "disabled" : ""}>Tất tay</button>`
                }
              </div>
            `
              : `<div style="font-size:0.82rem;color:var(--muted);text-align:center;">
                   ${
                     isBetting
                       ? `Đang chờ <strong>${esc(snap.players.find((p) => p.id === snap.activePlayerId)?.name || "...")}</strong> hành động (<span data-timer-text>${snap.turnRemainingSeconds}s</span>)`
                       : self.winningHandLabel
                       ? `Bài của bạn: <strong>${esc(self.winningHandLabel)}</strong>`
                       : "Đang chờ ván tiếp theo"
                   }
                 </div>`
          }
        </div>
      `;
    }

    return `
      <div class="table-shell">
        <header class="topbar" style="max-width:680px;">
          <div class="topbar-title">
            <h2>${esc(snap.roomName)}</h2>
            <span>Ván #${snap.handNumber} • ${esc(STAGE_LABELS[snap.stage] || snap.stage)}</span>
          </div>
          <div class="topbar-actions">
            <button class="icon-btn gold" id="btn-open-chip-modal" title="Xin / thêm chip">+ Chip</button>
            <button class="icon-btn gold" id="btn-open-chat" title="Trò chuyện">
              💬
              ${this.state.unreadChatCount > 0 ? `<span class="badge-count">${this.state.unreadChatCount}</span>` : ""}
            </button>
            <button class="icon-btn gold mic-btn" id="btn-voice-mic" title="Nhấn giữ để gửi tin nhắn thoại">🎙️</button>
            <button class="icon-btn danger" id="btn-leave-room" title="Rời phòng">✕</button>
          </div>
        </header>
        <div class="voice-rec-pill" id="voice-rec-pill" hidden></div>

        <div class="table-content">
          ${chipReqBannerHtml}

          <div class="felt-board">
            <div class="pot-display">🪙 POT: ${formatChips(snap.pot)}</div>
            <div class="community-row">${boardHtml}</div>
            <div class="event-banner">${esc(snap.lastEventBanner || "Cafe Poker Online")}</div>
          </div>

          ${winnerSpotlightHtml}

          <div class="seats-grid">${opponentsHtml}</div>

          ${selfHtml}
        </div>
      </div>
    `;
  }

  renderSamLocTableScreen() {
    const snap = this.state.snapshot;
    if (!snap) return "";
    const self = snap.players.find((p) => p.id === snap.selfPlayerId);
    const opponents = snap.players.filter((p) => p.id !== snap.selfPlayerId);
    const isPlaying = snap.stage === "SAM_PLAYING";
    const isShowdown = snap.stage === "SHOWDOWN" || snap.stage === "MATCH_OVER";
    const isMyTurn = isPlaying && snap.activePlayerId === snap.selfPlayerId;
    const isNewTrick = !snap.communityCards.length || snap.samLastPlayPlayerId === snap.selfPlayerId;

    const myCards = sortSamCardCodes(self?.visibleCards || []);
    const selectedArr = sortSamCardCodes([...this.state.samSelectedCards].filter((c) => myCards.includes(c)));
    const selectedCombo = selectedArr.length > 0 ? evaluateSamCombo(selectedArr) : null;
    const tableCombo =
      !isNewTrick && snap.communityCards.length > 0 ? evaluateSamCombo(snap.communityCards) : null;
    const isLastCardTwo =
      selectedArr.length > 0 &&
      selectedArr.length === myCards.length &&
      selectedArr.every((c) => c[0] === "2");
    const canPlaySelected =
      isMyTurn && Boolean(selectedCombo) && !isLastCardTwo && canBeatSamCombo(selectedCombo, tableCombo);
    const canPass = isMyTurn && !isNewTrick;
    const canBaoSam = isPlaying && Boolean(snap.samCanBaoSam) && self && !self.eliminated;

    const pendingReqs = this.state.isHost ? snap.pendingChipRequests || [] : [];
    const chipReqBannerHtml =
      pendingReqs.length > 0
        ? `
        <div class="chip-req-banner">
          <div class="row-between">
            <strong style="color:var(--gold);font-size:0.9rem;">🪙 Yêu cầu thêm chip (${pendingReqs.length})</strong>
            <span class="pill gold mono">+${formatChips(pendingReqs[0].amount)}</span>
          </div>
          <div style="font-size:0.86rem;">
            <strong>${esc(pendingReqs[0].playerName)}</strong> (đang có ${formatChips(pendingReqs[0].currentChips)} chip) xin thêm <strong>${formatChips(pendingReqs[0].amount)} chip</strong>
            ${pendingReqs[0].note ? `<div style="color:var(--muted);margin-top:3px;">“${esc(pendingReqs[0].note)}”</div>` : ""}
          </div>
          <div class="grid-2">
            <button class="btn btn-mint" style="min-height:42px;" data-approve-chip="${esc(pendingReqs[0].id)}">✓ Đồng ý</button>
            <button class="btn btn-danger" style="min-height:42px;" data-reject-chip="${esc(pendingReqs[0].id)}">✕ Từ chối</button>
          </div>
        </div>
      `
        : "";

    const estCardW = Math.max(42, Math.min(54, window.innerWidth * 0.118));
    const centerAvail = this.lastSamCenterWidth || Math.min(window.innerWidth - 52, 600);
    const centerOverlap = this.computeSamOverlap(snap.communityCards.length, centerAvail, estCardW, 22, 10);
    const centerCardsHtml =
      snap.communityCards.length > 0
        ? snap.communityCards
            .map(
              (c, idx) =>
                `<div class="sam-played-card" style="margin-left:${idx === 0 ? 0 : centerOverlap}px">${this.renderCardHtml(c, "", true)}</div>`
            )
            .join("")
        : `<div style="color:var(--muted);font-size:0.86rem;">Vòng đánh mới — chọn bộ bài để ra quân</div>`;

    const winnerSpotlightHtml = isShowdown
      ? (() => {
          const winners = snap.handWinners || [];
          const iWon = snap.winnerIds.includes(snap.selfPlayerId);
          const canDealNext = snap.players.filter((p) => p.chips > 0 && p.connected).length >= 2;
          return `
            <div class="winner-spotlight">
              <div class="row-between">
                <strong style="color:var(--gold);font-size:1.02rem;">
                  🏆 ${snap.stage === "MATCH_OVER" ? "KẾT THÚC TRẬN SÂM LỐC" : `KẾT QUẢ VÁN #${snap.handNumber}`}
                </strong>
                <span class="pill ${iWon ? "mint" : "gold"}">${iWon ? "BẠN THẮNG!" : "XEM KẾT QUẢ"}</span>
              </div>
              ${winners
                .map(
                  (w) => `
                <div class="row-between" style="background:rgba(7,11,9,0.55);padding:9px 12px;border-radius:12px;">
                  <div>
                    <strong style="color:${w.playerId === snap.selfPlayerId ? "var(--mint)" : "var(--text)"};">
                      👑 ${esc(w.playerName)}${w.playerId === snap.selfPlayerId ? " (Bạn)" : ""}
                    </strong>
                    ${w.handLabel ? `<div style="font-size:0.78rem;color:var(--muted);">${esc(w.handLabel)}</div>` : ""}
                  </div>
                  <span class="mono" style="color:var(--gold);font-weight:800;">+${formatChips(w.amountWon)}</span>
                </div>
              `
                )
                .join("")}
              <div style="font-size:0.82rem;color:var(--muted);">${esc(snap.winningSummary)}</div>
              ${
                this.state.isHost
                  ? `<div class="grid-2">
                       ${
                         canDealNext
                           ? `<button class="btn btn-gold" id="btn-deal-next">🃏 Chia ván tiếp</button>`
                           : `<button class="btn btn-surface" disabled>Cần ≥2 người còn chip</button>`
                       }
                       ${
                         snap.stage === "MATCH_OVER"
                           ? `<button class="btn btn-outline-mint" id="btn-reset-match">↻ Chơi lại từ đầu</button>`
                           : `<button class="btn btn-outline-gold" id="btn-open-chip-modal-2">+ Thêm chip</button>`
                       }
                     </div>`
                  : `<div style="font-size:0.82rem;color:var(--mint);text-align:center;">
                       Đang chờ chủ phòng chia ván mới... (Bạn có thể nhấn "+ Chip" để xin thêm chip)
                     </div>`
              }
            </div>
          `;
        })()
      : "";

    const opponentsHtml = opponents
      .map((p) => {
        const isActive = isPlaying && snap.activePlayerId === p.id;
        const isWinner = isShowdown && snap.winnerIds.includes(p.id);
        const isBaoSam = snap.samBaoSamPlayerId === p.id;
        const cardCount = p.cardCount ?? (p.visibleCards?.length || 0);
        const timerPct = Math.max(0, Math.min(100, (snap.turnRemainingSeconds / Math.max(1, snap.turnTimeoutSeconds)) * 100));
        const revealCardsHtml =
          isShowdown && p.visibleCards && p.visibleCards.length > 0
            ? `<div class="row" style="flex-wrap:wrap;gap:3px;margin-top:3px;">${p.visibleCards.map((c) => this.renderCardHtml(c, "sm")).join("")}</div>`
            : "";

        const isJustPlayed = snap.samLastPlayPlayerId === p.id && snap.communityCards.length > 0;
        const isSpeaking = this.speakingPlayerId === p.id;
        return `
          <div class="seat-card ${isActive ? "active" : ""} ${isWinner ? "winner" : ""} ${isJustPlayed ? "just-played" : ""} ${isSpeaking ? "speaking" : ""} ${p.hasPassed || p.eliminated ? "folded" : ""}" data-seat-id="${esc(p.id)}">
            <div class="row-between">
              <strong style="font-size:0.88rem;white-space:nowrap;overflow:hidden;text-overflow:ellipsis;">${esc(p.name)}</strong>
              <div class="row" style="gap:4px;">
                <span class="speaker-badge" data-speaker-badge="${esc(p.id)}" ${isSpeaking ? "" : "hidden"} title="Đang phát tin nhắn thoại">🔊</span>
                <span class="pill ${cardCount === 1 && isPlaying ? "crimson" : "mint"} mono">
                  🃏 ${cardCount}${cardCount === 1 && isPlaying ? " • BÁO 1!" : " lá"}
                </span>
              </div>
            </div>
            <div class="row-between">
              <span class="mono" style="color:var(--gold);font-size:0.86rem;font-weight:700;">🪙 ${formatChips(p.chips)}</span>
              ${isBaoSam ? `<span class="pill crimson">🔥 BÁO SÂM</span>` : p.hasPassed && isPlaying ? `<span class="pill">Bỏ lượt</span>` : ""}
            </div>
            ${revealCardsHtml}
            ${p.lastActionLabel ? `<div style="font-size:0.74rem;color:var(--muted);">${esc(p.lastActionLabel)}</div>` : ""}
            ${
              isActive
                ? `<div class="timer-bar"><div class="timer-bar-fill ${snap.turnRemainingSeconds <= 5 ? "urgent" : ""}" data-timer-fill style="width:${timerPct}%"></div></div>`
                : ""
            }
          </div>
        `;
      })
      .join("");

    const comboHintHtml = isLastCardTwo
      ? esc("⚠ Không được đánh lá 2 cuối cùng!")
      : selectedCombo
      ? canPlaySelected
        ? esc(`✓ Hợp lệ: ${selectedCombo.label}`)
        : esc(`✕ ${selectedCombo.label} không chặn được ${tableCombo?.label || "bài trên bàn"}`)
      : selectedArr.length > 0
      ? esc("✕ Bộ bài đã chọn không hợp lệ")
      : isMyTurn
      ? isNewTrick
        ? esc("Chạm vào lá bài để chọn bộ ra quân mở vòng mới")
        : esc(`Chọn bộ chặn ${snap.samLastPlayLabel || "bài trên bàn"} hoặc Bỏ lượt`)
      : `Đang chờ ${esc(snap.players.find((p) => p.id === snap.activePlayerId)?.name || "...")} (<span data-timer-text>${snap.turnRemainingSeconds}s</span>)`;

    const timerPctSelf = Math.max(0, Math.min(100, (snap.turnRemainingSeconds / Math.max(1, snap.turnTimeoutSeconds)) * 100));
    const fanAvail = this.lastSamFanWidth || Math.min(window.innerWidth - 44, 620);
    const handOverlap = this.computeSamOverlap(myCards.length, fanAvail, estCardW, 20, 8);
    const handFanHtml =
      myCards.length > 0
        ? myCards
            .map((code, idx) => {
              const lifted = this.state.samSelectedCards.has(code);
              return `<button type="button" class="sam-card-btn ${lifted ? "lifted" : ""}" style="margin-left:${idx === 0 ? 0 : handOverlap}px" data-sam-card="${esc(code)}">${this.renderCardHtml(code, "", true)}</button>`;
            })
            .join("")
        : `<div style="color:var(--muted);font-size:0.85rem;padding:14px 0;">${
            self?.eliminated ? "Hết chip — nhấn + Chip để xin thêm chip" : "Bạn đã hết bài!"
          }</div>`;

    return `
      <div class="table-shell">
        <header class="topbar" style="max-width:680px;">
          <div class="topbar-title">
            <h2>♦ ${esc(snap.roomName)}</h2>
            <span>Ván #${snap.handNumber} • Cược ${formatChips(snap.samBetPerCard)}/lá</span>
          </div>
          <div class="topbar-actions">
            <button class="icon-btn gold" id="btn-open-chip-modal" title="Xin / thêm chip">+ Chip</button>
            <button class="icon-btn gold" id="btn-open-chat" title="Trò chuyện">
              💬
              ${this.state.unreadChatCount > 0 ? `<span class="badge-count">${this.state.unreadChatCount}</span>` : ""}
            </button>
            <button class="icon-btn gold mic-btn" id="btn-voice-mic" title="Nhấn giữ để gửi tin nhắn thoại">🎙️</button>
            <button class="icon-btn danger" id="btn-leave-room" title="Rời phòng">✕</button>
          </div>
        </header>
        <div class="voice-rec-pill" id="voice-rec-pill" hidden></div>

        <div class="table-content">
          ${chipReqBannerHtml}

          <div class="felt-board">
            <div class="row" style="flex-wrap:wrap;justify-content:center;gap:8px;">
              <div class="pot-display">♦ CƯỢC: ${formatChips(snap.samBetPerCard)} / LÁ</div>
              ${
                snap.samBaoSamPlayerId
                  ? `<span class="pill crimson">🔥 ${esc(snap.players.find((p) => p.id === snap.samBaoSamPlayerId)?.name || "")} ĐANG BÁO SÂM</span>`
                  : ""
              }
            </div>
            ${
              snap.samLastPlayLabel
                ? `<div style="font-size:0.82rem;color:var(--mint);font-weight:700;">${esc(snap.samLastPlayPlayerName)}: ${esc(snap.samLastPlayLabel)}</div>`
                : ""
            }
            <div class="sam-combo-row" id="sam-center-cards">${centerCardsHtml}</div>
            <div class="event-banner">${esc(snap.lastEventBanner || "Sâm Lốc Online")}</div>
          </div>

          ${winnerSpotlightHtml}

          <div class="seats-grid">${opponentsHtml}</div>

          ${
            self
              ? `
            <div class="self-panel ${isMyTurn ? "my-turn" : ""}" data-seat-id="${esc(self.id)}">
              <div class="row-between">
                <div class="row" style="gap:6px;">
                  <strong style="font-size:0.98rem;">${esc(self.name)}</strong>
                  <span class="pill mint">BẠN</span>
                  <span class="pill mono">${myCards.length} lá</span>
                </div>
                <span class="mono" style="color:var(--gold);font-weight:800;">🪙 ${formatChips(self.chips)}</span>
              </div>

              ${
                isMyTurn
                  ? `
                <div class="row-between" data-timer-header style="font-size:0.8rem;color:${snap.turnRemainingSeconds <= 5 ? "var(--crimson)" : "var(--gold)"};font-weight:700;">
                  <span>⚡ ĐẾN LƯỢT BẠN ĐÁNH</span>
                  <span class="mono" data-timer-text>${snap.turnRemainingSeconds}s</span>
                </div>
                <div class="timer-bar"><div class="timer-bar-fill ${snap.turnRemainingSeconds <= 5 ? "urgent" : ""}" data-timer-fill style="width:${timerPctSelf}%"></div></div>
              `
                  : ""
              }

              <div class="sam-hand-fan">${handFanHtml}</div>

              <div style="font-size:0.8rem;text-align:center;color:${
                canPlaySelected ? "var(--mint)" : isLastCardTwo || (selectedArr.length > 0 && !selectedCombo) ? "var(--crimson)" : "var(--muted)"
              };font-weight:600;">
                ${comboHintHtml}
              </div>

              ${
                canBaoSam
                  ? `<button class="btn btn-danger btn-full" id="btn-sam-bao-sam">🔥 BÁO SÂM (x20 CƯỢC)</button>`
                  : ""
              }

              ${
                isPlaying
                  ? `
                <div class="action-bar">
                  <button class="btn btn-surface" id="btn-sam-clear" ${selectedArr.length === 0 ? "disabled" : ""}>Bỏ chọn</button>
                  <button class="btn btn-danger" id="btn-sam-pass" ${canPass ? "" : "disabled"}>Bỏ lượt</button>
                  <button class="btn btn-gold" id="btn-sam-play" ${canPlaySelected ? "" : "disabled"}>Đánh bài</button>
                </div>
              `
                  : ""
              }
            </div>
          `
              : ""
          }
        </div>
      </div>
    `;
  }

  renderModalHtml() {
    const m = this.state.modal;
    if (!m) return "";

    if (m.type === "join_code" || m.type === "join_room") {
      const isCodeLocked = m.type === "join_room";
      const room = m.room;
      const showPwd = m.type === "join_code" || Boolean(room?.passwordRequired);
      const initialCode = isCodeLocked ? room.roomId : m.roomCode || "";
      return `
        <div class="modal-backdrop" id="modal-backdrop">
          <div class="modal-card">
            <h3 style="margin:0;color:var(--gold);">${isCodeLocked ? `Vào phòng: ${esc(room.roomName)}` : "Vào phòng bằng mã"}</h3>
            ${
              !isCodeLocked
                ? `<div class="field">
                     <label>Mã phòng (6 ký tự)</label>
                     <input class="input mono" id="modal-room-code" maxlength="8" value="${esc(initialCode)}" placeholder="VD: CAFE88" style="text-transform:uppercase;" />
                   </div>`
                : ""
            }
            <div class="field">
              <label>Tên hiển thị của bạn</label>
              <input class="input" id="modal-player-name" maxlength="20" value="${esc(this.state.savedPlayerName)}" placeholder="Nhập tên của bạn..." />
            </div>
            ${
              showPwd
                ? `<div class="field">
                     <label>${isCodeLocked ? "Mật khẩu phòng" : "Mật khẩu (để trống nếu phòng mở)"}</label>
                     <input class="input" id="modal-room-pwd" type="password" maxlength="24" placeholder="Nhập mật khẩu..." />
                   </div>`
                : ""
            }
            <div class="grid-2">
              <button class="btn btn-surface" id="modal-cancel">Hủy</button>
              <button class="btn btn-gold" id="modal-confirm-join" data-locked-code="${esc(initialCode)}">Vào bàn</button>
            </div>
          </div>
        </div>
      `;
    }

    if (m.type === "chip_req") {
      const presets = [500, 1000, 2000, 5000];
      return `
        <div class="modal-backdrop" id="modal-backdrop">
          <div class="modal-card">
            <h3 style="margin:0;color:var(--gold);">${this.state.isHost ? "Thêm chip trực tiếp (Chủ phòng)" : "Yêu cầu thêm chip"}</h3>
            <p style="margin:0;font-size:0.85rem;color:var(--muted);">
              ${
                this.state.isHost
                  ? "Bạn là chủ phòng nên chip sẽ được cộng ngay vào tài khoản của bạn."
                  : "Bạn có thể xin thêm chip bất cứ lúc nào (kể cả khi còn chip hay đã hết). Chủ phòng sẽ duyệt ngay."
              }
            </p>
            <div class="chip-presets">
              ${presets.map((p) => `<button type="button" class="chip-btn" data-chip-req-preset="${p}">+${formatChips(p)}</button>`).join("")}
            </div>
            <div class="field">
              <label>Số chip muốn thêm</label>
              <input class="input mono" id="modal-chip-amount" type="number" min="10" max="1000000" value="1000" />
            </div>
            ${
              !this.state.isHost
                ? `<div class="field">
                     <label>Lời nhắn gửi chủ phòng (không bắt buộc)</label>
                     <input class="input" id="modal-chip-note" maxlength="80" placeholder="VD: Cho mình bơm thêm 1k nhé" />
                   </div>`
                : ""
            }
            <div class="grid-2">
              <button class="btn btn-surface" id="modal-cancel">Hủy</button>
              <button class="btn btn-gold" id="modal-confirm-chip">${this.state.isHost ? "Cộng chip" : "Gửi yêu cầu"}</button>
            </div>
          </div>
        </div>
      `;
    }

    if (m.type === "confirm_clear_lobby_chat") {
      return `
        <div class="modal-backdrop" id="modal-backdrop">
          <div class="modal-card">
            <h3 style="margin:0;color:var(--crimson);">🗑 Xóa hết tin nhắn sảnh chờ?</h3>
            <p style="margin:0;font-size:0.88rem;color:var(--muted);line-height:1.5;">
              Toàn bộ tin nhắn trong khu vực chat cộng đồng ngoài sảnh sẽ bị xóa vĩnh viễn cho tất cả người chơi trên Android và Web.
            </p>
            <div class="grid-2">
              <button class="btn btn-surface" id="modal-cancel">Hủy</button>
              <button class="btn btn-danger" id="modal-confirm-clear-lobby">Xóa hết</button>
            </div>
          </div>
        </div>
      `;
    }

    return "";
  }

  renderChatDrawerHtml() {
    if (!this.state.isChatOpen || !this.state.snapshot) return "";
    const selfId = this.state.snapshot.selfPlayerId;
    return `
      <div class="modal-backdrop modal-sheet-backdrop" id="chat-backdrop">
        <div class="chat-sheet">
          <div class="row-between" style="padding:14px 16px;border-bottom:1px solid var(--border-subtle);">
            <strong style="color:var(--gold);">💬 Trò chuyện bàn chơi</strong>
            <button class="icon-btn" id="btn-close-chat">✕</button>
          </div>
          <div class="chat-messages" id="chat-scroll-box">
            ${
              this.state.chatMessages.length === 0
                ? `<div style="text-align:center;color:var(--muted);padding:24px;">Chưa có tin nhắn nào. Gửi lời chào cả bàn!</div>`
                : this.state.chatMessages
                    .map((msg) => {
                      const cls = msg.isSystem ? "system" : msg.senderId === selfId ? "self" : "";
                      return `
                        <div class="chat-bubble ${cls}">
                          ${!msg.isSystem ? `<div style="font-size:0.72rem;color:var(--gold);font-weight:700;margin-bottom:2px;">${esc(msg.senderName)}</div>` : ""}
                          <div>${esc(msg.text)}</div>
                        </div>
                      `;
                    })
                    .join("")
            }
          </div>
          <div style="padding:8px 14px;display:flex;gap:6px;overflow-x:auto;border-top:1px solid var(--border-subtle);">
            ${QUICK_CHATS.map((q) => `<button type="button" class="chip-btn" style="white-space:nowrap;" data-quick-chat="${esc(q)}">${esc(q)}</button>`).join("")}
          </div>
          <form id="chat-form" class="row" style="padding:10px 14px 14px;">
            <input class="input" id="chat-input" maxlength="200" placeholder="Nhắn tin cho cả bàn..." autocomplete="off" />
            <button type="submit" class="btn btn-gold" style="min-width:74px;">Gửi</button>
          </form>
        </div>
      </div>
    `;
  }

  render() {
    if (!this.state.accessUnlocked) {
      this.lastRenderedTableKey = null;
      this.root.innerHTML = this.renderAccessGateScreen();
      this.bindEvents();
      return;
    }

    if (this.isRecordingVoice && this.state.screen === "TABLE" && this.state.snapshot) {
      this.pendingRenderAfterVoice = true;
      this.patchTableTimersOnly(this.state.snapshot);
      return;
    }

    const tableKey = this.buildTableStructureKey();
    if (tableKey && tableKey === this.lastRenderedTableKey) {
      this.patchTableTimersOnly(this.state.snapshot);
      return;
    }
    this.lastRenderedTableKey = tableKey;

    let mainHtml = "";
    if (this.state.screen === "AUTH") mainHtml = this.renderAuthScreen();
    else if (this.state.screen === "HUB") mainHtml = this.renderHubScreen();
    else if (this.state.screen === "CREATE") mainHtml = this.renderCreateScreen();
    else if (this.state.screen === "LOBBY") mainHtml = this.renderLobbyScreen();
    else if (this.state.screen === "TABLE") {
      mainHtml =
        this.state.snapshot?.gameType === "SAM_LOC"
          ? this.renderSamLocTableScreen()
          : this.renderTableScreen();
    }

    const chatToastHtml = this.state.chatToast
      ? `<div class="chat-floating-toast" id="floating-chat-toast"><strong style="color:var(--gold);">${esc(this.state.chatToast.senderName)}:</strong> ${esc(this.state.chatToast.text)}</div>`
      : "";
    const toastHtml = this.state.toastMessage ? `<div class="toast">${esc(this.state.toastMessage)}</div>` : "";

    const activeLobbyInput = document.activeElement?.id === "lobby-chat-input" ? document.activeElement : null;
    const savedLobbySelStart = activeLobbyInput ? activeLobbyInput.selectionStart : null;
    const savedLobbySelEnd = activeLobbyInput ? activeLobbyInput.selectionEnd : null;

    this.root.innerHTML = mainHtml + this.renderModalHtml() + this.renderChatDrawerHtml() + chatToastHtml + toastHtml;
    this.bindEvents();
    this.runPostRenderEffects();

    const chatBox = document.getElementById("chat-scroll-box");
    if (chatBox) chatBox.scrollTop = chatBox.scrollHeight;
    const lobbyFeed = document.getElementById("lobby-chat-feed");
    if (lobbyFeed) lobbyFeed.scrollTop = lobbyFeed.scrollHeight;
    if (activeLobbyInput) {
      const nextLobbyInput = document.getElementById("lobby-chat-input");
      if (nextLobbyInput) {
        nextLobbyInput.focus();
        if (savedLobbySelStart !== null && savedLobbySelEnd !== null) {
          try {
            nextLobbyInput.setSelectionRange(savedLobbySelStart, savedLobbySelEnd);
          } catch {
            // ignore
          }
        }
      }
    }
  }

  bindEvents() {
    const on = (id, evt, fn) => {
      const el = document.getElementById(id);
      if (el) el.addEventListener(evt, fn);
    };

    on("gate-password-input", "input", (e) => {
      this.state.gatePasswordInput = e.target.value;
    });
    on("btn-gate-toggle-pwd", "click", () => {
      this.state.gateShowPassword = !this.state.gateShowPassword;
      this.render();
    });
    on("gate-form", "submit", (e) => {
      e.preventDefault();
      const inp = document.getElementById("gate-password-input");
      this.handleGateSubmit(inp ? inp.value : this.state.gatePasswordInput);
    });

    on("btn-google-signin", "click", () => this.handleGoogleSignIn());
    on("btn-signout", "click", () => this.handleSignOut());

    on("btn-clear-lobby-chat", "click", () => {
      if (!this.service.isLobbyAdmin()) return;
      this.state.modal = { type: "confirm_clear_lobby_chat" };
      this.render();
    });
    on("modal-confirm-clear-lobby", "click", () => this.handleClearAllLobbyChat());
    on("lobby-chat-feed", "scroll", () => this.updateLobbyChatJumpBtn());
    on("btn-lobby-chat-jump", "click", () => {
      const feed = document.getElementById("lobby-chat-feed");
      if (feed) {
        feed.scrollTo({ top: feed.scrollHeight, behavior: "smooth" });
        setTimeout(() => this.updateLobbyChatJumpBtn(), 220);
      }
    });
    on("lobby-chat-input", "input", (e) => {
      this.state.lobbyChatDraft = e.target.value;
    });
    on("lobby-chat-form", "submit", (e) => {
      e.preventDefault();
      const inp = document.getElementById("lobby-chat-input");
      const val = inp ? inp.value : this.state.lobbyChatDraft;
      if (!String(val || "").trim()) return;
      this.state.lobbyChatDraft = "";
      if (inp) inp.value = "";
      this.sendLobbyChatText(val);
    });
    document.querySelectorAll("[data-lobby-quick-chat]").forEach((btn) => {
      btn.addEventListener("click", () => {
        const text = btn.getAttribute("data-lobby-quick-chat");
        if (text) this.sendLobbyChatText(text);
      });
    });

    on("btn-open-create", "click", () => {
      this.state.errorMessage = null;
      this.state.screen = "CREATE";
      this.render();
    });
    on("btn-open-join-code", "click", () => {
      this.state.errorMessage = null;
      this.state.modal = { type: "join_code" };
      this.render();
    });

    document.querySelectorAll("[data-join-room]").forEach((btn) => {
      btn.addEventListener("click", () => {
        const roomId = btn.getAttribute("data-join-room");
        const room = this.state.openRooms.find((r) => r.roomId === roomId);
        if (room) {
          this.state.errorMessage = null;
          this.state.modal = { type: "join_room", room };
          this.render();
        }
      });
    });

    // Hub Game Picker & Filter
    document.querySelectorAll("[data-hub-pick-game]").forEach((b) => {
      b.addEventListener("click", () => {
        const g = b.getAttribute("data-hub-pick-game");
        this.state.createForm.gameType = g;
        if (!this.state.createForm.roomName || this.state.createForm.roomName === "Cafe Poker Online" || this.state.createForm.roomName === "Sâm Lốc Online") {
          this.state.createForm.roomName = g === "SAM_LOC" ? "Sâm Lốc Online" : "Cafe Poker Online";
        }
        this.render();
      });
    });
    document.querySelectorAll("[data-hub-filter]").forEach((b) => {
      b.addEventListener("click", () => {
        this.state.hubGameFilter = b.getAttribute("data-hub-filter");
        this.render();
      });
    });

    // Create Room Form
    on("btn-back-hub", "click", () => {
      this.state.errorMessage = null;
      this.state.screen = "HUB";
      this.render();
    });
    document.querySelectorAll("[data-create-game]").forEach((b) => {
      b.addEventListener("click", () => {
        const g = b.getAttribute("data-create-game");
        this.state.createForm.gameType = g;
        if (!this.state.createForm.roomName || this.state.createForm.roomName === "Cafe Poker Online" || this.state.createForm.roomName === "Sâm Lốc Online") {
          this.state.createForm.roomName = g === "SAM_LOC" ? "Sâm Lốc Online" : "Cafe Poker Online";
        }
        this.render();
      });
    });
    on("inp-player-name", "input", (e) => (this.state.createForm.playerName = e.target.value));
    on("inp-room-name", "input", (e) => (this.state.createForm.roomName = e.target.value));
    on("inp-room-pwd", "input", (e) => (this.state.createForm.password = e.target.value));
    on("inp-starting-chips", "input", (e) => {
      this.state.createForm.startingChips = Number(e.target.value) || 2000;
    });
    on("inp-sam-bet", "input", (e) => {
      this.state.createForm.samBetPerCard = Number(e.target.value) || 50;
    });
    on("inp-turn-timer", "input", (e) => {
      this.state.createForm.turnTimeoutSeconds = Number(e.target.value) || 30;
      this.render();
    });
    document.querySelectorAll("[data-chip-preset]").forEach((b) => {
      b.addEventListener("click", () => {
        this.state.createForm.startingChips = Number(b.getAttribute("data-chip-preset"));
        this.render();
      });
    });
    document.querySelectorAll("[data-sam-bet-preset]").forEach((b) => {
      b.addEventListener("click", () => {
        this.state.createForm.samBetPerCard = Number(b.getAttribute("data-sam-bet-preset"));
        this.render();
      });
    });
    document.querySelectorAll("[data-timer-preset]").forEach((b) => {
      b.addEventListener("click", () => {
        this.state.createForm.turnTimeoutSeconds = Number(b.getAttribute("data-timer-preset"));
        this.render();
      });
    });
    on("btn-confirm-create", "click", () => this.createOnlineRoom());

    // Lobby & Table common
    on("btn-copy-code", "click", () => {
      if (this.state.snapshot) {
        navigator.clipboard?.writeText(this.state.snapshot.roomId).catch(() => {});
        this.showToast(`Đã sao chép mã phòng: ${this.state.snapshot.roomId}`);
      }
    });
    on("btn-copy-link", "click", (e) => {
      const url = e.currentTarget.getAttribute("data-share-url");
      if (url) {
        navigator.clipboard?.writeText(url).catch(() => {});
        this.showToast("Đã sao chép link mời! Gửi link cho bạn bè mở trên iPhone/Android.");
      }
    });
    on("btn-start-game", "click", () => this.hostStartGame());
    on("btn-leave-room", "click", () => {
      const msg = this.state.isHost
        ? "Bạn là chủ phòng. Đóng phòng sẽ kết thúc bàn chơi của mọi người. Tiếp tục?"
        : "Bạn có chắc chắn muốn rời phòng này không?";
      if (window.confirm(msg)) {
        this.leaveOrCloseRoom();
      }
    });

    // Table actions
    on("btn-deal-next", "click", () => this.hostDealNextHand());
    on("btn-reset-match", "click", () => this.hostResetMatch());
    on("btn-open-chip-modal", "click", () => {
      this.state.modal = { type: "chip_req" };
      this.render();
    });
    on("btn-open-chip-modal-2", "click", () => {
      this.state.modal = { type: "chip_req" };
      this.render();
    });

    document.querySelectorAll("[data-approve-chip]").forEach((b) => {
      b.addEventListener("click", () => this.hostResolveChipRequest(b.getAttribute("data-approve-chip"), true));
    });
    document.querySelectorAll("[data-reject-chip]").forEach((b) => {
      b.addEventListener("click", () => this.hostResolveChipRequest(b.getAttribute("data-reject-chip"), false));
    });

    on("raise-slider", "input", (e) => {
      const val = Number(e.target.value);
      this.state.raiseSliderValue = val;
      const lbl = document.getElementById("raise-val-label");
      if (lbl) lbl.textContent = `${formatChips(val)} chip`;
      const btn = document.getElementById("btn-act-raise");
      if (btn) {
        const verb = this.state.snapshot?.currentBet === 0 ? "Cược" : "Tố";
        btn.textContent = `${verb} ${formatChips(val)}`;
      }
    });
    document.querySelectorAll("[data-raise-preset]").forEach((b) => {
      b.addEventListener("click", () => {
        this.state.raiseSliderValue = Number(b.getAttribute("data-raise-preset"));
        this.render();
      });
    });

    on("btn-act-fold", "click", () => this.sendAction("FOLD"));
    on("btn-act-check", "click", () => this.sendAction("CHECK"));
    on("btn-act-call", "click", () => this.sendAction("CALL"));
    on("btn-act-raise", "click", () => {
      const verb = this.state.snapshot?.currentBet === 0 ? "BET" : "RAISE";
      this.sendAction(verb, this.state.raiseSliderValue);
    });
    on("btn-act-allin", "click", () => this.sendAction("ALL_IN"));

    // Sâm Lốc Table Events
    document.querySelectorAll("[data-sam-card]").forEach((b) => {
      b.addEventListener("click", () => {
        const code = b.getAttribute("data-sam-card");
        if (!code) return;
        if (this.state.samSelectedCards.has(code)) this.state.samSelectedCards.delete(code);
        else this.state.samSelectedCards.add(code);
        this.render();
      });
    });
    on("btn-sam-clear", "click", () => {
      this.state.samSelectedCards = new Set();
      this.render();
    });
    on("btn-sam-pass", "click", () => this.sendAction("SAM_PASS"));
    on("btn-sam-bao-sam", "click", () => this.sendAction("SAM_BAO_SAM"));
    on("btn-sam-play", "click", () => {
      const cards = sortSamCardCodes([...this.state.samSelectedCards]);
      if (cards.length > 0) this.sendAction("SAM_PLAY", null, cards);
    });

    // Push-to-talk voice mic button
    const micBtn = document.getElementById("btn-voice-mic");
    if (micBtn) {
      micBtn.addEventListener("contextmenu", (e) => e.preventDefault());
      micBtn.addEventListener("pointerdown", (e) => {
        e.preventDefault();
        try {
          micBtn.setPointerCapture(e.pointerId);
        } catch {}
        this.startVoiceRecording();
      });
      const releaseMic = (e) => {
        if (this.isRecordingVoice) {
          e.preventDefault();
          this.stopVoiceRecording(false);
        }
      };
      micBtn.addEventListener("pointerup", releaseMic);
      micBtn.addEventListener("pointercancel", releaseMic);
      micBtn.addEventListener("lostpointercapture", () => {
        if (this.isRecordingVoice) this.stopVoiceRecording(false);
      });
    }

    // Chat
    on("btn-open-chat", "click", () => {
      this.state.isChatOpen = true;
      this.state.unreadChatCount = 0;
      this.state.chatToast = null;
      this.render();
    });
    on("floating-chat-toast", "click", () => {
      this.state.isChatOpen = true;
      this.state.unreadChatCount = 0;
      this.state.chatToast = null;
      this.render();
    });
    on("btn-close-chat", "click", () => {
      this.state.isChatOpen = false;
      this.render();
    });
    on("chat-backdrop", "click", (e) => {
      if (e.target.id === "chat-backdrop") {
        this.state.isChatOpen = false;
        this.render();
      }
    });
    on("chat-form", "submit", (e) => {
      e.preventDefault();
      const inp = document.getElementById("chat-input");
      if (inp && inp.value.trim()) {
        this.sendChat(inp.value.trim());
        inp.value = "";
      }
    });
    document.querySelectorAll("[data-quick-chat]").forEach((b) => {
      b.addEventListener("click", () => this.sendChat(b.getAttribute("data-quick-chat")));
    });

    // Modals
    on("modal-cancel", "click", () => {
      this.state.modal = null;
      this.render();
    });
    on("modal-backdrop", "click", (e) => {
      if (e.target.id === "modal-backdrop") {
        this.state.modal = null;
        this.render();
      }
    });
    on("modal-confirm-join", "click", (e) => {
      const lockedCode = e.currentTarget.getAttribute("data-locked-code");
      const codeEl = document.getElementById("modal-room-code");
      const nameEl = document.getElementById("modal-player-name");
      const pwdEl = document.getElementById("modal-room-pwd");
      this.joinOnlineRoom(codeEl ? codeEl.value : lockedCode, nameEl?.value || "", pwdEl?.value || "");
    });
    document.querySelectorAll("[data-chip-req-preset]").forEach((b) => {
      b.addEventListener("click", () => {
        const inp = document.getElementById("modal-chip-amount");
        if (inp) inp.value = b.getAttribute("data-chip-req-preset");
      });
    });
    on("modal-confirm-chip", "click", () => {
      const amt = document.getElementById("modal-chip-amount")?.value;
      const note = document.getElementById("modal-chip-note")?.value || "";
      this.submitChipTopUp(amt, note);
    });
  }
}

new CafePokerWebApp(document.getElementById("app"));

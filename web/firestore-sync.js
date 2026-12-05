import { initializeApp } from "https://www.gstatic.com/firebasejs/11.10.0/firebase-app.js";
import {
  getAuth,
  GoogleAuthProvider,
  onAuthStateChanged,
  signInWithPopup,
  signInWithRedirect,
  getRedirectResult,
  signOut
} from "https://www.gstatic.com/firebasejs/11.10.0/firebase-auth.js";
import {
  getFirestore,
  collection,
  doc,
  getDoc,
  getDocs,
  setDoc,
  updateDoc,
  deleteDoc,
  writeBatch,
  query,
  where,
  onSnapshot,
  serverTimestamp
} from "https://www.gstatic.com/firebasejs/11.10.0/firebase-firestore.js";
import { loadFirebaseConfig } from "./firebase-config.js";

const ROOM_CODE_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";

export async function sha256Hex(raw) {
  const trimmed = String(raw || "").trim();
  if (!trimmed) return "";
  const bytes = new TextEncoder().encode(trimmed);
  const digest = await crypto.subtle.digest("SHA-256", bytes);
  return [...new Uint8Array(digest)].map((b) => b.toString(16).padStart(2, "0")).join("");
}

export function generateRoomCode(length = 6) {
  const buf = new Uint32Array(length);
  crypto.getRandomValues(buf);
  let out = "";
  for (let i = 0; i < length; i++) {
    out += ROOM_CODE_ALPHABET[buf[i] % ROOM_CODE_ALPHABET.length];
  }
  return out;
}

function randomId(prefix) {
  const buf = new Uint8Array(8);
  crypto.getRandomValues(buf);
  const hex = [...buf].map((b) => b.toString(16).padStart(2, "0")).join("");
  return `${prefix}_${hex}`;
}

function readTimestampMs(docSnap, field) {
  const data = docSnap.data({ serverTimestamps: "estimate" });
  const ts = data?.[field];
  if (ts && typeof ts.toMillis === "function") return ts.toMillis();
  return Date.now();
}

export class OnlineFirebaseService {
  constructor() {
    const { config, databaseId } = loadFirebaseConfig();
    this.app = initializeApp(config);
    this.auth = getAuth(this.app);
    this.db = getFirestore(this.app, databaseId);
    this.provider = new GoogleAuthProvider();
    this.provider.setCustomParameters({ prompt: "select_account" });
  }

  get currentUser() {
    return this.auth.currentUser;
  }

  requireUid() {
    const uid = this.auth.currentUser?.uid;
    if (!uid) throw new Error("Chưa đăng nhập tài khoản Google.");
    return uid;
  }

  isLobbyAdmin() {
    const email = String(this.auth.currentUser?.email || "").trim().toLowerCase();
    return email === LOBBY_ADMIN_EMAIL;
  }

  async handleRedirectOnLoad() {
    try {
      await getRedirectResult(this.auth);
    } catch (e) {
      return this.formatAuthError(e);
    }
    return null;
  }

  subscribeAuth(callback) {
    return onAuthStateChanged(this.auth, callback);
  }

  async signInGoogle() {
    try {
      await signInWithPopup(this.auth, this.provider);
      return { ok: true };
    } catch (e) {
      const code = e?.code || "";
      if (code === "auth/popup-blocked" || code === "auth/operation-not-supported-in-this-environment") {
        await signInWithRedirect(this.auth, this.provider);
        return { ok: true, redirecting: true };
      }
      if (code === "auth/popup-closed-by-user" || code === "auth/cancelled-popup-request") {
        return { ok: false, cancelled: true };
      }
      return { ok: false, error: this.formatAuthError(e) };
    }
  }

  formatAuthError(e) {
    const code = e?.code || "";
    if (code === "auth/unauthorized-domain") {
      const host = window.location.hostname || "ten-mien-cua-ban.github.io";
      return `Tên miền "${host}" chưa được cấp phép đăng nhập Google. Vào Firebase Console → Authentication → Settings → Authorized domains và thêm "${host}".`;
    }
    if (code === "auth/network-request-failed") {
      return "Lỗi kết nối mạng. Vui lòng kiểm tra Wi-Fi hoặc 4G/5G và thử lại.";
    }
    return `Đăng nhập Google thất bại: ${e?.message || code || "Vui lòng thử lại."}`;
  }

  async signOutUser() {
    await signOut(this.auth);
  }

  // --- Firestore references ---
  roomsCol() {
    return collection(this.db, "online_rooms");
  }

  roomRef(roomId) {
    return doc(this.db, "online_rooms", roomId);
  }

  privateHandRef(roomId, playerUid) {
    return doc(this.db, "online_rooms", roomId, "private_hands", playerUid);
  }

  commandsCol(roomId) {
    return collection(this.db, "online_rooms", roomId, "commands");
  }

  commandRef(roomId, cmdId) {
    return doc(this.db, "online_rooms", roomId, "commands", cmdId);
  }

  messagesCol(roomId) {
    return collection(this.db, "online_rooms", roomId, "messages");
  }

  voiceNotesCol(roomId) {
    return collection(this.db, "online_rooms", roomId, "voice_notes");
  }

  messageRef(roomId, msgId) {
    return doc(this.db, "online_rooms", roomId, "messages", msgId);
  }

  presenceCol() {
    return collection(this.db, "online_presence");
  }

  presenceRef(uid) {
    return doc(this.db, "online_presence", uid);
  }

  lobbyChatCol() {
    return collection(this.db, "lobby_chat");
  }

  // --- Room operations ---
  observeOpenRooms(onData, onError) {
    this.requireUid();
    const q = query(this.roomsCol(), where("status", "==", "OPEN"));
    return onSnapshot(
      q,
      (snap) => {
        const now = Date.now();
        const list = snap.docs
          .map((d) => {
            const data = d.data({ serverTimestamps: "estimate" });
            if (!data.roomName || !data.hostUid) return null;
            const createdAtMs = readTimestampMs(d, "createdAt");
            const updatedAtMs = readTimestampMs(d, "updatedAt") || createdAtMs;
            return {
              roomId: d.id,
              roomName: String(data.roomName),
              gameType: String(data.gameType || "POKER"),
              samBetPerCard: Number(data.samBetPerCard ?? 50),
              hostName: String(data.hostName || "Chủ Bàn"),
              hostUid: String(data.hostUid),
              playerCount: Number(data.playerCount ?? 1),
              maxPlayers: Number(data.maxPlayers ?? 8),
              startingChips: Number(data.startingChips ?? 2000),
              turnTimeoutSeconds: Number(data.turnTimeoutSeconds ?? 30),
              passwordRequired: Boolean(data.passwordRequired),
              locked: Boolean(data.locked),
              status: String(data.status || "OPEN"),
              createdAtMs,
              updatedAtMs
            };
          })
          .filter((item) => {
            if (!item) return false;
            const refTime = item.updatedAtMs || item.createdAtMs;
            return !refTime || now - refTime <= ROOM_INACTIVITY_TIMEOUT_MS;
          })
          .sort((a, b) => b.createdAtMs - a.createdAtMs);
        onData(list);
      },
      (err) => onError?.(err)
    );
  }

  async getRoom(rawCode) {
    this.requireUid();
    const roomId = String(rawCode || "").trim().toUpperCase();
    const d = await getDoc(this.roomRef(roomId));
    if (!d.exists()) return null;
    return this._parseRoomDoc(d);
  }

  observeRoom(roomId, onData, onError) {
    this.requireUid();
    return onSnapshot(
      this.roomRef(roomId),
      (d) => {
        onData(d.exists() ? this._parseRoomDoc(d) : null);
      },
      (err) => onError?.(err)
    );
  }

  async createRoom({ roomId, hostName, passwordRequired, passwordHash, memberUids, snapshot }) {
    const uid = this.requireUid();
    const gameType = snapshot.gameType === "SAM_LOC" ? "SAM_LOC" : "POKER";
    const samBetPerCard = Math.max(1, Math.min(100000, Math.floor(Number(snapshot.samBetPerCard) || 50)));
    const payload = {
      hostUid: uid,
      hostName: String(hostName || "Chủ Bàn").trim().slice(0, 30) || "Chủ Bàn",
      roomName: String(snapshot.roomName || "Cafe Poker").trim().slice(0, 40) || "Cafe Poker",
      gameType,
      samBetPerCard,
      passwordRequired: Boolean(passwordRequired),
      passwordHash: String(passwordHash || "").slice(0, 64),
      locked: false,
      status: "OPEN",
      startingChips: Math.max(100, Math.min(1000000, Math.floor(snapshot.startingChips))),
      smallBlind: Math.max(1, Math.min(100000, Math.floor(snapshot.smallBlind))),
      bigBlind: Math.max(2, Math.min(200000, Math.floor(snapshot.bigBlind))),
      turnTimeoutSeconds: Math.max(10, Math.min(90, Math.floor(snapshot.turnTimeoutSeconds))),
      maxPlayers: Math.max(2, Math.min(8, Math.floor(snapshot.maxPlayers))),
      playerCount: Math.max(0, Math.min(8, snapshot.players.length)),
      memberUids: [...new Set(memberUids)].slice(0, 8),
      stage: "LOBBY",
      handNumber: Math.max(0, Math.floor(snapshot.handNumber)),
      pot: Math.max(0, Math.floor(snapshot.pot)),
      currentBet: Math.max(0, Math.floor(snapshot.currentBet)),
      minRaiseIncrement: Math.max(0, Math.floor(snapshot.minRaiseIncrement)),
      communityCards: (snapshot.communityCards || []).slice(0, 10),
      activePlayerId: String(snapshot.activePlayerId || "").slice(0, 128),
      turnRemainingSeconds: Math.max(0, Math.min(90, Math.floor(snapshot.turnRemainingSeconds))),
      samLastPlayPlayerId: String(snapshot.samLastPlayPlayerId || "").slice(0, 128),
      samLastPlayPlayerName: String(snapshot.samLastPlayPlayerName || "").slice(0, 30),
      samLastPlayLabel: String(snapshot.samLastPlayLabel || "").slice(0, 60),
      samBaoSamPlayerId: String(snapshot.samBaoSamPlayerId || "").slice(0, 128),
      samCanBaoSam: Boolean(snapshot.samCanBaoSam),
      winnerIds: (snapshot.winnerIds || []).slice(0, 8),
      handWinners: this._serializeWinners(snapshot.handWinners),
      winningSummary: String(snapshot.winningSummary || "").slice(0, 400),
      lastEventBanner: String(snapshot.lastEventBanner || "").slice(0, 400),
      pendingChipRequests: this._serializeChipRequests(snapshot.pendingChipRequests),
      players: this._serializePlayers(snapshot.players),
      createdAt: serverTimestamp(),
      updatedAt: serverTimestamp()
    };
    await setDoc(this.roomRef(roomId), payload);
  }

  async updateRoomState({ roomId, status, memberUids, snapshot }) {
    this.requireUid();
    const updates = {
      locked: Boolean(snapshot.isLocked),
      status,
      playerCount: Math.max(0, Math.min(8, snapshot.players.length)),
      memberUids: [...new Set(memberUids)].slice(0, 8),
      stage: snapshot.stage,
      handNumber: Math.max(0, Math.floor(snapshot.handNumber)),
      pot: Math.max(0, Math.floor(snapshot.pot)),
      currentBet: Math.max(0, Math.floor(snapshot.currentBet)),
      minRaiseIncrement: Math.max(0, Math.floor(snapshot.minRaiseIncrement)),
      communityCards: (snapshot.communityCards || []).slice(0, 10),
      activePlayerId: String(snapshot.activePlayerId || "").slice(0, 128),
      turnRemainingSeconds: Math.max(0, Math.min(90, Math.floor(snapshot.turnRemainingSeconds))),
      samLastPlayPlayerId: String(snapshot.samLastPlayPlayerId || "").slice(0, 128),
      samLastPlayPlayerName: String(snapshot.samLastPlayPlayerName || "").slice(0, 30),
      samLastPlayLabel: String(snapshot.samLastPlayLabel || "").slice(0, 60),
      samBaoSamPlayerId: String(snapshot.samBaoSamPlayerId || "").slice(0, 128),
      samCanBaoSam: Boolean(snapshot.samCanBaoSam),
      winnerIds: (snapshot.winnerIds || []).slice(0, 8),
      handWinners: this._serializeWinners(snapshot.handWinners),
      winningSummary: String(snapshot.winningSummary || "").slice(0, 400),
      lastEventBanner: String(snapshot.lastEventBanner || "").slice(0, 400),
      pendingChipRequests: this._serializeChipRequests(snapshot.pendingChipRequests),
      players: this._serializePlayers(snapshot.players),
      updatedAt: serverTimestamp()
    };
    await updateDoc(this.roomRef(roomId), updates);
  }

  async closeRoom(roomId, reason = "") {
    this.requireUid();
    const payload = {
      status: "CLOSED",
      locked: true,
      updatedAt: serverTimestamp()
    };
    if (reason && String(reason).trim()) {
      payload.lastEventBanner = String(reason).trim().slice(0, 400);
    }
    await updateDoc(this.roomRef(roomId), payload);
  }

  // --- Private hands ---
  async writePrivateHand(roomId, playerUid, handNumber, cards) {
    const hostUid = this.requireUid();
    await setDoc(this.privateHandRef(roomId, playerUid), {
      roomId,
      hostUid,
      playerUid,
      handNumber: Math.max(0, Math.floor(handNumber)),
      cards: (cards || []).slice(0, 10),
      updatedAt: serverTimestamp()
    });
  }

  observePrivateHand(roomId, playerUid, onData, onError) {
    this.requireUid();
    return onSnapshot(
      this.privateHandRef(roomId, playerUid),
      (d) => {
        if (!d.exists()) {
          onData(null);
          return;
        }
        const data = d.data();
        onData({
          roomId: String(data.roomId || roomId),
          playerUid: String(data.playerUid || playerUid),
          handNumber: Number(data.handNumber ?? 0),
          cards: Array.isArray(data.cards) ? data.cards.map(String) : []
        });
      },
      (err) => onError?.(err)
    );
  }

  // --- Commands ---
  async submitCommand({
    roomId,
    hostUid,
    senderName,
    commandType,
    passwordHash = "",
    actionName = "",
    amount = 0,
    note = ""
  }) {
    const uid = this.requireUid();
    const cmdId = randomId("cmd");
    await setDoc(this.commandRef(roomId, cmdId), {
      roomId,
      hostUid,
      senderUid: uid,
      senderName: String(senderName || "Người chơi").trim().slice(0, 30) || "Người chơi",
      commandType,
      passwordHash: String(passwordHash || "").slice(0, 64),
      actionName: String(actionName || "").slice(0, 20),
      amount: Math.max(0, Math.min(1000000, Math.floor(Number(amount) || 0))),
      note: String(note || "").trim().slice(0, 100),
      status: "PENDING",
      responseMessage: "",
      createdAt: serverTimestamp(),
      updatedAt: serverTimestamp()
    });
    return cmdId;
  }

  observeHostCommands(roomId, onData, onError) {
    const uid = this.requireUid();
    const q = query(this.commandsCol(roomId), where("hostUid", "==", uid));
    return onSnapshot(
      q,
      (snap) => {
        const list = snap.docs
          .map((d) => {
            const data = d.data({ serverTimestamps: "estimate" });
            return {
              id: d.id,
              roomId: String(data.roomId || roomId),
              hostUid: String(data.hostUid || uid),
              senderUid: String(data.senderUid || ""),
              senderName: String(data.senderName || "Người chơi"),
              commandType: String(data.commandType || ""),
              passwordHash: String(data.passwordHash || ""),
              actionName: String(data.actionName || ""),
              amount: Number(data.amount ?? 0),
              note: String(data.note || ""),
              status: String(data.status || "PENDING"),
              responseMessage: String(data.responseMessage || ""),
              createdAtMs: readTimestampMs(d, "createdAt")
            };
          })
          .filter((c) => c.status === "PENDING")
          .sort((a, b) => a.createdAtMs - b.createdAtMs);
        onData(list);
      },
      (err) => onError?.(err)
    );
  }

  waitForCommandResolution(roomId, cmdId, timeoutMs = 12000) {
    this.requireUid();
    return new Promise((resolve) => {
      let done = false;
      const finish = (val) => {
        if (done) return;
        done = true;
        clearTimeout(timer);
        unsub();
        resolve(val);
      };
      const timer = setTimeout(() => finish(null), timeoutMs);
      const unsub = onSnapshot(
        this.commandRef(roomId, cmdId),
        (d) => {
          if (!d.exists()) return;
          const data = d.data();
          if (data.status && data.status !== "PENDING") {
            finish({
              status: String(data.status),
              responseMessage: String(data.responseMessage || "")
            });
          }
        },
        () => finish(null)
      );
    });
  }

  async resolveCommand(roomId, cmdId, accepted, responseMessage) {
    this.requireUid();
    await updateDoc(this.commandRef(roomId, cmdId), {
      status: accepted ? "ACCEPTED" : "REJECTED",
      responseMessage: String(responseMessage || "").slice(0, 200),
      updatedAt: serverTimestamp()
    });
  }

  // --- Chat messages ---
  async sendMessage({ roomId, hostUid, senderName, text, memberUids, systemMessage = false }) {
    const cleanText = String(text || "").trim().slice(0, 240);
    if (!cleanText) return;
    const uid = this.requireUid();
    const msgId = randomId("msg");
    const members = [...new Set([...(memberUids || []), uid])].slice(0, 8);
    await setDoc(this.messageRef(roomId, msgId), {
      roomId,
      hostUid,
      senderUid: systemMessage ? "system" : uid,
      senderName: systemMessage ? "Hệ thống" : String(senderName || "Người chơi").trim().slice(0, 30) || "Người chơi",
      text: cleanText,
      systemMessage: Boolean(systemMessage),
      memberUids: members,
      createdAt: serverTimestamp()
    });
  }

  observeMessages(roomId, onData, onError) {
    const uid = this.requireUid();
    const q = query(this.messagesCol(roomId), where("memberUids", "array-contains", uid));
    return onSnapshot(
      q,
      (snap) => {
        const list = snap.docs
          .map((d) => {
            const data = d.data({ serverTimestamps: "estimate" });
            if (!data.text) return null;
            return {
              id: d.id,
              senderId: String(data.senderUid || ""),
              senderName: String(data.senderName || "Người chơi"),
              text: String(data.text),
              timestampMs: readTimestampMs(d, "createdAt"),
              isSystem: Boolean(data.systemMessage)
            };
          })
          .filter(Boolean)
          .sort((a, b) => a.timestampMs - b.timestampMs);
        onData(list);
      },
      (err) => onError?.(err)
    );
  }

  async syncExistingMessagesMembers(roomId, memberUids) {
    const uid = this.auth.currentUser?.uid;
    if (!uid) return;
    try {
      const q = query(this.messagesCol(roomId), where("memberUids", "array-contains", uid));
      const snap = await getDocs(q);
      const normalized = [...new Set(memberUids)].slice(0, 8);
      for (const d of snap.docs) {
        const cur = Array.isArray(d.data().memberUids) ? d.data().memberUids : [];
        if (!normalized.every((m) => cur.includes(m))) {
          await updateDoc(d.ref, { memberUids: normalized });
        }
      }
    } catch {
      // non-fatal
    }
  }

  async sendVoiceNote({ roomId, hostUid, senderName, mimeType, audioBase64, durationMs, memberUids }) {
    const cleanB64 = String(audioBase64 || "");
    if (cleanB64.length < 16 || cleanB64.length > 320000) {
      throw new Error("Đoạn ghi âm không hợp lệ hoặc quá dài.");
    }
    const uid = this.requireUid();
    const noteId = randomId("vn");
    const members = [...new Set([...(memberUids || []), uid])].slice(0, 8);
    const allowedMimes = [
      "audio/mp4",
      "audio/webm",
      "audio/webm;codecs=opus",
      "audio/ogg",
      "audio/aac",
      "audio/3gpp"
    ];
    const safeMime = allowedMimes.includes(mimeType) ? mimeType : "audio/webm";
    await setDoc(doc(this.voiceNotesCol(roomId), noteId), {
      roomId,
      hostUid,
      senderUid: uid,
      senderName: String(senderName || "Người chơi").trim().slice(0, 30) || "Người chơi",
      mimeType: safeMime,
      audioBase64: cleanB64,
      durationMs: Math.max(200, Math.min(20000, Math.floor(Number(durationMs) || 1500))),
      memberUids: members,
      createdAt: serverTimestamp()
    });
  }

  observeVoiceNotes(roomId, onData, onError) {
    const uid = this.requireUid();
    const q = query(this.voiceNotesCol(roomId), where("memberUids", "array-contains", uid));
    return onSnapshot(
      q,
      (snap) => {
        const list = snap.docs
          .map((d) => {
            const data = d.data({ serverTimestamps: "estimate" });
            if (!data.audioBase64) return null;
            return {
              id: d.id,
              senderId: String(data.senderUid || ""),
              senderName: String(data.senderName || "Người chơi"),
              mimeType: String(data.mimeType || "audio/mp4"),
              audioBase64: String(data.audioBase64),
              durationMs: Math.floor(Number(data.durationMs) || 1500),
              timestampMs: readTimestampMs(d, "createdAt")
            };
          })
          .filter(Boolean)
          .sort((a, b) => a.timestampMs - b.timestampMs);
        onData(list);
      },
      (err) => onError?.(err)
    );
  }

  // --- Online presence & community lobby chat ---
  async upsertPresence(displayName, status = "ONLINE") {
    const uid = this.auth.currentUser?.uid;
    if (!uid) return;
    await setDoc(this.presenceRef(uid), {
      uid,
      displayName: String(displayName || "Người chơi").trim().slice(0, 30) || "Người chơi",
      status: status === "OFFLINE" ? "OFFLINE" : "ONLINE",
      platform: "WEB",
      lastSeenAt: serverTimestamp()
    });
  }

  async clearPresence() {
    const uid = this.auth.currentUser?.uid;
    if (!uid) return;
    try {
      await deleteDoc(this.presenceRef(uid));
    } catch {
      // ignore on unload/signout
    }
  }

  observeOnlinePresence(onData, onError) {
    this.requireUid();
    const q = query(this.presenceCol(), where("status", "==", "ONLINE"));
    return onSnapshot(
      q,
      (snap) => {
        const map = new Map();
        for (const d of snap.docs) {
          map.set(d.id, readTimestampMs(d, "lastSeenAt"));
        }
        onData(map);
      },
      (err) => onError?.(err)
    );
  }

  async sendLobbyChatMessage({ senderName, text }) {
    const cleanText = String(text || "").trim().slice(0, 240);
    if (!cleanText) return;
    const uid = this.requireUid();
    const msgId = randomId("lmsg");
    await setDoc(doc(this.lobbyChatCol(), msgId), {
      senderUid: uid,
      senderName: String(senderName || "Người chơi").trim().slice(0, 30) || "Người chơi",
      text: cleanText,
      channel: "LOBBY",
      createdAt: serverTimestamp()
    });
  }

  observeLobbyChatMessages(onData, onError) {
    this.requireUid();
    const q = query(this.lobbyChatCol(), where("channel", "==", "LOBBY"));
    return onSnapshot(
      q,
      (snap) => {
        const list = snap.docs
          .map((d) => {
            const data = d.data({ serverTimestamps: "estimate" });
            if (!data.text) return null;
            return {
              id: d.id,
              senderId: String(data.senderUid || ""),
              senderName: String(data.senderName || "Người chơi"),
              text: String(data.text),
              timestampMs: readTimestampMs(d, "createdAt")
            };
          })
          .filter(Boolean)
          .sort((a, b) => a.timestampMs - b.timestampMs)
          .slice(-100);
        onData(list);
      },
      (err) => onError?.(err)
    );
  }

  async clearAllLobbyChatMessages() {
    this.requireUid();
    if (!this.isLobbyAdmin()) {
      throw new Error("Tài khoản không có quyền xóa tin nhắn sảnh chờ.");
    }
    const q = query(this.lobbyChatCol(), where("channel", "==", "LOBBY"));
    const snap = await getDocs(q);
    if (snap.empty) return 0;
    const docs = snap.docs;
    for (let i = 0; i < docs.length; i += 400) {
      const batch = writeBatch(this.db);
      for (const d of docs.slice(i, i + 400)) {
        batch.delete(d.ref);
      }
      await batch.commit();
    }
    return docs.length;
  }

  // --- Serialization & Parsing ---
  _serializePlayers(players) {
    return (players || []).slice(0, 8).map((p) => ({
      id: String(p.id),
      name: String(p.name || "Người chơi").slice(0, 30),
      seatIndex: Math.floor(Number(p.seatIndex) || 0),
      chips: Math.floor(Number(p.chips) || 0),
      currentBet: Math.floor(Number(p.currentBet) || 0),
      totalHandContribution: Math.floor(Number(p.totalHandContribution) || 0),
      host: Boolean(p.host),
      connected: Boolean(p.connected),
      folded: Boolean(p.folded),
      allIn: Boolean(p.allIn),
      eliminated: Boolean(p.eliminated),
      dealer: Boolean(p.dealer),
      smallBlind: Boolean(p.smallBlind),
      bigBlind: Boolean(p.bigBlind),
      hasHoleCards: Boolean(p.hasHoleCards),
      visibleCards: (p.visibleCards || []).slice(0, 10).map(String),
      cardCount: Math.max(0, Math.min(10, Math.floor(Number(p.cardCount) || 0))),
      hasPassed: Boolean(p.hasPassed),
      lastActionLabel: String(p.lastActionLabel || "").slice(0, 60),
      winningHandLabel: String(p.winningHandLabel || "").slice(0, 60),
      wonAmount: Math.floor(Number(p.wonAmount) || 0)
    }));
  }

  _serializeWinners(winners) {
    return (winners || []).slice(0, 8).map((w) => ({
      playerId: String(w.playerId),
      playerName: String(w.playerName || "Người chơi").slice(0, 30),
      amountWon: Math.floor(Number(w.amountWon) || 0),
      handLabel: String(w.handLabel || "").slice(0, 60)
    }));
  }

  _serializeChipRequests(requests) {
    return (requests || []).slice(0, 16).map((r) => ({
      id: String(r.id),
      playerId: String(r.playerId),
      playerName: String(r.playerName || "Người chơi").slice(0, 30),
      amount: Math.floor(Number(r.amount) || 0),
      currentChips: Math.floor(Number(r.currentChips) || 0),
      note: String(r.note || "").slice(0, 100),
      createdAtMs: Math.floor(Number(r.createdAtMs) || 0)
    }));
  }

  _parseRoomDoc(d) {
    const data = d.data({ serverTimestamps: "estimate" });
    if (!data || !data.hostUid) return null;
    const players = Array.isArray(data.players)
      ? data.players
          .filter((m) => m && m.id)
          .map((m) => ({
            id: String(m.id),
            name: String(m.name || "Người chơi"),
            seatIndex: Number(m.seatIndex ?? 0),
            chips: Number(m.chips ?? 0),
            currentBet: Number(m.currentBet ?? 0),
            totalHandContribution: Number(m.totalHandContribution ?? 0),
            host: Boolean(m.host),
            connected: m.connected !== false,
            folded: Boolean(m.folded),
            allIn: Boolean(m.allIn),
            eliminated: Boolean(m.eliminated),
            dealer: Boolean(m.dealer),
            smallBlind: Boolean(m.smallBlind),
            bigBlind: Boolean(m.bigBlind),
            hasHoleCards: Boolean(m.hasHoleCards),
            visibleCards: Array.isArray(m.visibleCards) ? m.visibleCards.map(String) : [],
            cardCount: Number(m.cardCount ?? (Array.isArray(m.visibleCards) ? m.visibleCards.length : 0)),
            hasPassed: Boolean(m.hasPassed),
            lastActionLabel: String(m.lastActionLabel || ""),
            winningHandLabel: String(m.winningHandLabel || ""),
            wonAmount: Number(m.wonAmount ?? 0)
          }))
      : [];

    const handWinners = Array.isArray(data.handWinners)
      ? data.handWinners
          .filter((w) => w && w.playerId)
          .map((w) => ({
            playerId: String(w.playerId),
            playerName: String(w.playerName || "Người chơi"),
            amountWon: Number(w.amountWon ?? 0),
            handLabel: String(w.handLabel || "")
          }))
      : [];

    const pendingChipRequests = Array.isArray(data.pendingChipRequests)
      ? data.pendingChipRequests
          .filter((r) => r && r.id && r.playerId)
          .map((r) => ({
            id: String(r.id),
            playerId: String(r.playerId),
            playerName: String(r.playerName || "Người chơi"),
            amount: Number(r.amount ?? 0),
            currentChips: Number(r.currentChips ?? 0),
            note: String(r.note || ""),
            createdAtMs: Number(r.createdAtMs ?? 0)
          }))
      : [];

    const createdAtMs = readTimestampMs(d, "createdAt");
    const updatedAtMs = readTimestampMs(d, "updatedAt") || createdAtMs;

    return {
      roomId: d.id,
      hostUid: String(data.hostUid),
      hostName: String(data.hostName || "Chủ Bàn"),
      passwordRequired: Boolean(data.passwordRequired),
      passwordHash: String(data.passwordHash || ""),
      status: String(data.status || "OPEN"),
      memberUids: Array.isArray(data.memberUids) ? data.memberUids.map(String) : [],
      updatedAtMs,
      snapshot: {
        roomId: d.id,
        roomName: String(data.roomName || "Cafe Poker"),
        gameType: String(data.gameType || "POKER"),
        samBetPerCard: Number(data.samBetPerCard ?? 50),
        hasPassword: Boolean(data.passwordRequired),
        isLocked: Boolean(data.locked),
        startingChips: Number(data.startingChips ?? 2000),
        smallBlind: Number(data.smallBlind ?? 20),
        bigBlind: Number(data.bigBlind ?? 40),
        turnTimeoutSeconds: Number(data.turnTimeoutSeconds ?? 30),
        maxPlayers: Number(data.maxPlayers ?? 8),
        stage: String(data.stage || "LOBBY"),
        handNumber: Number(data.handNumber ?? 0),
        pot: Number(data.pot ?? 0),
        currentBet: Number(data.currentBet ?? 0),
        minRaiseIncrement: Number(data.minRaiseIncrement ?? 40),
        communityCards: Array.isArray(data.communityCards) ? data.communityCards.map(String) : [],
        activePlayerId: String(data.activePlayerId || ""),
        turnRemainingSeconds: Number(data.turnRemainingSeconds ?? 30),
        samLastPlayPlayerId: String(data.samLastPlayPlayerId || ""),
        samLastPlayPlayerName: String(data.samLastPlayPlayerName || ""),
        samLastPlayLabel: String(data.samLastPlayLabel || ""),
        samBaoSamPlayerId: String(data.samBaoSamPlayerId || ""),
        samCanBaoSam: Boolean(data.samCanBaoSam),
        players,
        winnerIds: Array.isArray(data.winnerIds) ? data.winnerIds.map(String) : [],
        handWinners,
        winningSummary: String(data.winningSummary || ""),
        lastEventBanner: String(data.lastEventBanner || ""),
        pendingChipRequests,
        selfPlayerId: this.auth.currentUser?.uid || ""
      }
    };
  }
}

export const ROOM_INACTIVITY_TIMEOUT_MS = 5 * 60 * 1000;
export const ONLINE_PRESENCE_TTL_MS = 90 * 1000;
export const LOBBY_ADMIN_EMAIL = "hoangskytn@gmail.com";
export const INACTIVITY_CLOSE_REASON =
  "Bàn chơi đã tự động giải tán do quá 5 phút không phát sinh hoạt động.";

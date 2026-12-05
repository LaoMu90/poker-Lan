const { describe, it, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");
const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");

const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ROOM_ID = "CAFE88";
const HOST_UID = "host_uid_001";
const BOB_UID = "player_uid_002";
const CHARLIE_UID = "player_uid_003";

let testEnv;

function pastDate(msOffset = 2000) {
  return new Date(Date.now() - msOffset);
}

function futureDate() {
  return new Date(Date.now() + 60000);
}

function validRoomPayload(overrides = {}) {
  const now = pastDate();
  return {
    hostUid: HOST_UID,
    hostName: "Minh Host",
    roomName: "Bàn Cafe Sáng",
    gameType: "POKER",
    samBetPerCard: 50,
    passwordRequired: false,
    passwordHash: "",
    locked: false,
    status: "OPEN",
    startingChips: 1000,
    smallBlind: 10,
    bigBlind: 20,
    turnTimeoutSeconds: 25,
    maxPlayers: 8,
    playerCount: 1,
    memberUids: [HOST_UID],
    stage: "LOBBY",
    handNumber: 0,
    pot: 0,
    currentBet: 0,
    minRaiseIncrement: 20,
    communityCards: [],
    activePlayerId: "",
    turnRemainingSeconds: 25,
    samLastPlayPlayerId: "",
    samLastPlayPlayerName: "",
    samLastPlayLabel: "",
    samBaoSamPlayerId: "",
    samCanBaoSam: false,
    winnerIds: [],
    handWinners: [],
    winningSummary: "",
    lastEventBanner: "Đang chờ người chơi tham gia...",
    pendingChipRequests: [],
    players: [
      {
        id: HOST_UID,
        name: "Minh Host",
        seatIndex: 0,
        chips: 1000,
        currentBet: 0,
        totalHandContribution: 0,
        host: true,
        connected: true,
        folded: false,
        allIn: false,
        eliminated: false,
        dealer: false,
        smallBlind: false,
        bigBlind: false,
        hasHoleCards: false,
        visibleCards: [],
        lastActionLabel: "",
        winningHandLabel: "",
        wonAmount: 0,
        cardCount: 0,
        hasPassed: false,
      },
    ],
    createdAt: now,
    updatedAt: now,
    ...overrides,
  };
}

function validCommandPayload(overrides = {}) {
  const now = pastDate();
  return {
    roomId: ROOM_ID,
    hostUid: HOST_UID,
    senderUid: BOB_UID,
    senderName: "Lan Player",
    commandType: "JOIN",
    passwordHash: "",
    actionName: "",
    amount: 0,
    note: "",
    status: "PENDING",
    responseMessage: "",
    createdAt: now,
    updatedAt: now,
    ...overrides,
  };
}

function validMessagePayload(overrides = {}) {
  return {
    roomId: ROOM_ID,
    hostUid: HOST_UID,
    senderUid: BOB_UID,
    senderName: "Lan Player",
    text: "Chào cả bàn Cafe Poker!",
    systemMessage: false,
    memberUids: [HOST_UID, BOB_UID],
    createdAt: pastDate(),
    ...overrides,
  };
}

before(async () => {
  testEnv = await initializeTestEnvironment({
    projectId: PROJECT_ID,
    firestore: {
      rules: fs.readFileSync("firestore.rules", "utf8"),
      host: "127.0.0.1",
      port: 8085,
    },
  });
});

beforeEach(async () => {
  await testEnv.clearFirestore();
});

after(async () => {
  if (testEnv) {
    await testEnv.cleanup();
  }
});

describe("Cafe Poker Firestore Security Rules", () => {
  it("denies all unauthenticated reads and writes", async () => {
    const unauthDb = testEnv.unauthenticatedContext().firestore();
    await assertFails(unauthDb.collection("online_rooms").doc(ROOM_ID).set(validRoomPayload()));
    await assertFails(unauthDb.collection("online_rooms").where("status", "==", "OPEN").get());
  });

  it("allows host to create valid room, rejects extra keys, future timestamps, and non-host updates", async () => {
    const hostDb = testEnv.authenticatedContext(HOST_UID).firestore();
    const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();

    // Reject extra ghost field
    await assertFails(
      hostDb.collection("online_rooms").doc(ROOM_ID).set(validRoomPayload({ ghostField: "nope" }))
    );

    // Reject future timestamp
    await assertFails(
      hostDb.collection("online_rooms").doc(ROOM_ID).set(validRoomPayload({ createdAt: futureDate() }))
    );

    // Reject creating room with another user as hostUid
    await assertFails(
      bobDb.collection("online_rooms").doc(ROOM_ID).set(validRoomPayload())
    );

    // Valid room create succeeds
    await assertSucceeds(
      hostDb.collection("online_rooms").doc(ROOM_ID).set(validRoomPayload())
    );

    // Non-host cannot update room
    await assertFails(
      bobDb.collection("online_rooms").doc(ROOM_ID).update({ pot: 500, updatedAt: pastDate(1000) })
    );

    // Host cannot mutate immutable startingChips
    await assertFails(
      hostDb.collection("online_rooms").doc(ROOM_ID).update({ startingChips: 9999, updatedAt: pastDate(1000) })
    );

    // Host can update mutable fields and lock room when starting
    await assertSucceeds(
      hostDb.collection("online_rooms").doc(ROOM_ID).update({
        locked: true,
        status: "PLAYING",
        stage: "PREFLOP",
        memberUids: [HOST_UID, BOB_UID],
        playerCount: 2,
        pot: 30,
        updatedAt: pastDate(1000),
      })
    );

    // Terminal state lock: once CLOSED, no further updates allowed
    await assertSucceeds(
      hostDb.collection("online_rooms").doc(ROOM_ID).update({
        status: "CLOSED",
        updatedAt: pastDate(500),
      })
    );
    await assertFails(
      hostDb.collection("online_rooms").doc(ROOM_ID).update({
        pot: 100,
        updatedAt: pastDate(100),
      })
    );
  });

  it("enforces filtered list queries on online_rooms", async () => {
    const hostDb = testEnv.authenticatedContext(HOST_UID).firestore();
    const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();

    await assertSucceeds(hostDb.collection("online_rooms").doc(ROOM_ID).set(validRoomPayload()));

    // Unfiltered scan fails
    await assertFails(bobDb.collection("online_rooms").get());

    // Filtered OPEN rooms list succeeds
    await assertSucceeds(bobDb.collection("online_rooms").where("status", "==", "OPEN").get());

    // Filtered memberUids list succeeds for host
    await assertSucceeds(
      hostDb.collection("online_rooms").where("memberUids", "array-contains", HOST_UID).get()
    );
  });

  it("isolates private_hands strictly per playerUid and hostUid", async () => {
    const hostDb = testEnv.authenticatedContext(HOST_UID).firestore();
    const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
    const charlieDb = testEnv.authenticatedContext(CHARLIE_UID).firestore();

    await assertSucceeds(hostDb.collection("online_rooms").doc(ROOM_ID).set(validRoomPayload()));

    const bobHandRef = (db) =>
      db.collection("online_rooms").doc(ROOM_ID).collection("private_hands").doc(BOB_UID);

    const handPayload = {
      roomId: ROOM_ID,
      hostUid: HOST_UID,
      playerUid: BOB_UID,
      handNumber: 1,
      cards: ["AS", "KH"],
      updatedAt: pastDate(),
    };

    // Non-host cannot write private hand
    await assertFails(bobHandRef(bobDb).set(handPayload));

    // Host writes Bob's private hand
    await assertSucceeds(bobHandRef(hostDb).set(handPayload));

    // Bob and Host can read Bob's private hand
    await assertSucceeds(bobHandRef(bobDb).get());
    await assertSucceeds(bobHandRef(hostDb).get());

    // Charlie CANNOT read Bob's private hand
    await assertFails(bobHandRef(charlieDb).get());

    // Nobody can list private_hands collection
    await assertFails(
      hostDb.collection("online_rooms").doc(ROOM_ID).collection("private_hands").get()
    );
    await assertFails(
      bobDb.collection("online_rooms").doc(ROOM_ID).collection("private_hands").get()
    );
  });

  it("enforces room lock on JOIN commands and membership on ACTION/CHIP_REQ commands", async () => {
    const hostDb = testEnv.authenticatedContext(HOST_UID).firestore();
    const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
    const charlieDb = testEnv.authenticatedContext(CHARLIE_UID).firestore();

    await assertSucceeds(hostDb.collection("online_rooms").doc(ROOM_ID).set(validRoomPayload()));

    const cmdRef = (db, id) =>
      db.collection("online_rooms").doc(ROOM_ID).collection("commands").doc(id);

    // Non-member cannot send ACTION before joining
    await assertFails(
      cmdRef(bobDb, "cmd_action_unjoined").set(
        validCommandPayload({ commandType: "ACTION", actionName: "CALL" })
      )
    );

    // Bob can submit JOIN while OPEN & unlocked
    await assertSucceeds(cmdRef(bobDb, "cmd_join_bob").set(validCommandPayload()));

    // Host can list commands filtered by hostUid
    await assertSucceeds(
      hostDb
        .collection("online_rooms")
        .doc(ROOM_ID)
        .collection("commands")
        .where("hostUid", "==", HOST_UID)
        .get()
    );

    // Bob cannot accept his own command
    await assertFails(
      cmdRef(bobDb, "cmd_join_bob").update({
        status: "ACCEPTED",
        responseMessage: "ok",
        updatedAt: pastDate(500),
      })
    );

    // Host accepts Bob's JOIN command and adds Bob + locks room to PLAYING
    await assertSucceeds(
      cmdRef(hostDb, "cmd_join_bob").update({
        status: "ACCEPTED",
        responseMessage: "Đã vào phòng",
        updatedAt: pastDate(500),
      })
    );

    // Terminal state lock on commands: cannot update ACCEPTED command again
    await assertFails(
      cmdRef(hostDb, "cmd_join_bob").update({
        status: "REJECTED",
        responseMessage: "Late reject",
        updatedAt: pastDate(100),
      })
    );

    await assertSucceeds(
      hostDb.collection("online_rooms").doc(ROOM_ID).update({
        memberUids: [HOST_UID, BOB_UID],
        playerCount: 2,
        locked: true,
        status: "PLAYING",
        stage: "PREFLOP",
        updatedAt: pastDate(400),
      })
    );

    // Charlie CANNOT join once room is locked / PLAYING
    await assertFails(
      cmdRef(charlieDb, "cmd_join_charlie").set(
        validCommandPayload({ senderUid: CHARLIE_UID, senderName: "Hùng" })
      )
    );

    // Bob (now a member) can submit ACTION and CHIP_REQ
    await assertSucceeds(
      cmdRef(bobDb, "cmd_action_bob").set(
        validCommandPayload({ commandType: "ACTION", actionName: "CALL" })
      )
    );
    await assertSucceeds(
      cmdRef(bobDb, "cmd_chip_bob").set(
        validCommandPayload({ commandType: "CHIP_REQ", amount: 500, note: "Xin thêm chip" })
      )
    );
  });

  it("enforces member-scoped chat messages and prevents forged system messages", async () => {
    const hostDb = testEnv.authenticatedContext(HOST_UID).firestore();
    const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
    const charlieDb = testEnv.authenticatedContext(CHARLIE_UID).firestore();

    await assertSucceeds(hostDb.collection("online_rooms").doc(ROOM_ID).set(validRoomPayload()));
    await assertSucceeds(
      hostDb.collection("online_rooms").doc(ROOM_ID).update({
        memberUids: [HOST_UID, BOB_UID],
        playerCount: 2,
        updatedAt: pastDate(1000),
      })
    );

    const msgRef = (db, id) =>
      db.collection("online_rooms").doc(ROOM_ID).collection("messages").doc(id);

    // Bob (member) cannot forge systemMessage
    await assertFails(
      msgRef(bobDb, "msg_forge").set(
        validMessagePayload({ senderUid: "system", systemMessage: true })
      )
    );

    // Charlie (non-member) cannot send message
    await assertFails(
      msgRef(charlieDb, "msg_intruder").set(
        validMessagePayload({ senderUid: CHARLIE_UID, memberUids: [HOST_UID, BOB_UID, CHARLIE_UID] })
      )
    );

    // Bob sends valid chat message
    await assertSucceeds(msgRef(bobDb, "msg_bob_1").set(validMessagePayload()));

    // Host sends valid system announcement
    await assertSucceeds(
      msgRef(hostDb, "msg_sys_1").set(
        validMessagePayload({
          senderUid: "system",
          senderName: "Hệ thống",
          text: "Ván #1 bắt đầu",
          systemMessage: true,
        })
      )
    );

    // Bob lists messages via memberUids filter
    await assertSucceeds(
      bobDb
        .collection("online_rooms")
        .doc(ROOM_ID)
        .collection("messages")
        .where("memberUids", "array-contains", BOB_UID)
        .get()
    );

    // Charlie cannot read Bob's message
    await assertFails(msgRef(charlieDb, "msg_bob_1").get());
  });

  it("supports SAM_LOC rooms, SAM_PLAYING stage, 10-card private hands, and rejects >10 cards", async () => {
    const hostDb = testEnv.authenticatedContext(HOST_UID).firestore();
    const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
    const samRoomId = "SAM999";

    await assertSucceeds(
      hostDb.collection("online_rooms").doc(samRoomId).set(
        validRoomPayload({
          gameType: "SAM_LOC",
          samBetPerCard: 100,
          smallBlind: 100,
          bigBlind: 200,
          maxPlayers: 5,
        })
      )
    );

    // Host locks and moves to SAM_PLAYING with Bob as member
    await assertSucceeds(
      hostDb.collection("online_rooms").doc(samRoomId).update({
        memberUids: [HOST_UID, BOB_UID],
        playerCount: 2,
        locked: true,
        status: "PLAYING",
        stage: "SAM_PLAYING",
        handNumber: 1,
        communityCards: ["3S", "4H", "5D"],
        samLastPlayPlayerId: HOST_UID,
        samLastPlayPlayerName: "Minh Host",
        samLastPlayLabel: "Sảnh 3 lá (3–5)",
        samCanBaoSam: false,
        updatedAt: pastDate(500),
      })
    );

    // Host writes 10-card private hand for Bob
    const bobHandRef = (db) =>
      db.collection("online_rooms").doc(samRoomId).collection("private_hands").doc(BOB_UID);

    await assertSucceeds(
      bobHandRef(hostDb).set({
        roomId: samRoomId,
        hostUid: HOST_UID,
        playerUid: BOB_UID,
        handNumber: 1,
        cards: ["3C", "4D", "5H", "6S", "7C", "8D", "9H", "TS", "JC", "2H"],
        updatedAt: pastDate(400),
      })
    );

    // Reject 11 cards in private hand
    await assertFails(
      bobHandRef(hostDb).set({
        roomId: samRoomId,
        hostUid: HOST_UID,
        playerUid: BOB_UID,
        handNumber: 1,
        cards: ["3C", "4D", "5H", "6S", "7C", "8D", "9H", "TS", "JC", "QD", "2H"],
        updatedAt: pastDate(300),
      })
    );

    // Bob submits SAM_PLAY command with comma-separated card codes in note
    await assertSucceeds(
      bobDb.collection("online_rooms").doc(samRoomId).collection("commands").doc("cmd_sam_play").set(
        validCommandPayload({
          roomId: samRoomId,
          commandType: "ACTION",
          actionName: "SAM_PLAY",
          note: "4D,5H,6S",
        })
      )
    );
  });

  it("enforces member-scoped immutable push-to-talk voice_notes with bounded payloads", async () => {
    const hostDb = testEnv.authenticatedContext(HOST_UID).firestore();
    const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
    const charlieDb = testEnv.authenticatedContext(CHARLIE_UID).firestore();

    await assertSucceeds(hostDb.collection("online_rooms").doc(ROOM_ID).set(validRoomPayload()));
    await assertSucceeds(
      hostDb.collection("online_rooms").doc(ROOM_ID).update({
        memberUids: [HOST_UID, BOB_UID],
        playerCount: 2,
        updatedAt: pastDate(1000),
      })
    );

    const voiceRef = (db, id) =>
      db.collection("online_rooms").doc(ROOM_ID).collection("voice_notes").doc(id);

    const validVoice = (overrides = {}) => ({
      roomId: ROOM_ID,
      hostUid: HOST_UID,
      senderUid: BOB_UID,
      senderName: "Lan Player",
      mimeType: "audio/mp4",
      audioBase64: "AAAAIGZ0eXBpc29tAAACAGlzb21pc28y",
      durationMs: 2400,
      memberUids: [HOST_UID, BOB_UID],
      createdAt: pastDate(500),
      ...overrides,
    });

    // Non-member cannot create voice note
    await assertFails(
      voiceRef(charlieDb, "voice_intruder").set(
        validVoice({ senderUid: CHARLIE_UID, memberUids: [HOST_UID, BOB_UID, CHARLIE_UID] })
      )
    );

    // Invalid mimeType rejected
    await assertFails(
      voiceRef(bobDb, "voice_bad_mime").set(validVoice({ mimeType: "text/html" }))
    );

    // Out-of-range duration rejected
    await assertFails(
      voiceRef(bobDb, "voice_too_long").set(validVoice({ durationMs: 30000 }))
    );

    // Member sends valid voice note
    await assertSucceeds(voiceRef(bobDb, "voice_bob_1").set(validVoice()));

    // Host can list and read member-scoped voice notes
    await assertSucceeds(
      hostDb
        .collection("online_rooms")
        .doc(ROOM_ID)
        .collection("voice_notes")
        .where("memberUids", "array-contains", HOST_UID)
        .get()
    );

    // Non-member cannot read voice note
    await assertFails(voiceRef(charlieDb, "voice_bob_1").get());

    // Voice notes are immutable (no updates)
    await assertFails(voiceRef(bobDb, "voice_bob_1").update({ durationMs: 3000 }));
  });

  it("enforces owner-only online_presence writes and filtered community lobby_chat", async () => {
    const hostDb = testEnv.authenticatedContext(HOST_UID).firestore();
    const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();

    // Presence: owner can write own presence, cannot spoof another user
    await assertSucceeds(
      hostDb.collection("online_presence").doc(HOST_UID).set({
        uid: HOST_UID,
        displayName: "Minh Host",
        status: "ONLINE",
        platform: "ANDROID",
        lastSeenAt: pastDate(500),
      })
    );
    await assertFails(
      bobDb.collection("online_presence").doc(HOST_UID).set({
        uid: HOST_UID,
        displayName: "Fake",
        status: "ONLINE",
        platform: "WEB",
        lastSeenAt: pastDate(500),
      })
    );
    // Filtered ONLINE list succeeds, unfiltered scan fails
    await assertSucceeds(
      bobDb.collection("online_presence").where("status", "==", "ONLINE").get()
    );
    await assertFails(bobDb.collection("online_presence").get());

    // Community lobby chat: valid post succeeds, forged senderUid fails, immutable
    await assertSucceeds(
      bobDb.collection("lobby_chat").doc("lobby_msg_1").set({
        senderUid: BOB_UID,
        senderName: "Lan Player",
        text: "Ai mở bàn Sâm Lốc không?",
        channel: "LOBBY",
        createdAt: pastDate(300),
      })
    );
    await assertFails(
      bobDb.collection("lobby_chat").doc("lobby_msg_spoof").set({
        senderUid: HOST_UID,
        senderName: "Minh Host",
        text: "Spoof",
        channel: "LOBBY",
        createdAt: pastDate(300),
      })
    );
    await assertSucceeds(
      hostDb.collection("lobby_chat").where("channel", "==", "LOBBY").get()
    );
    await assertFails(
      bobDb.collection("lobby_chat").doc("lobby_msg_1").update({ text: "Edited" })
    );

    // Non-admin user cannot delete Bob's lobby chat message
    await assertFails(
      hostDb.collection("lobby_chat").doc("lobby_msg_1").delete()
    );

    // Unverified admin email cannot delete Bob's lobby chat message
    const unverifiedAdminDb = testEnv
      .authenticatedContext("admin_unverified", {
        email: "hoangskytn@gmail.com",
        email_verified: false,
      })
      .firestore();
    await assertFails(
      unverifiedAdminDb.collection("lobby_chat").doc("lobby_msg_1").delete()
    );

    // Verified admin email (hoangskytn@gmail.com) CAN delete Bob's lobby chat message
    const verifiedAdminDb = testEnv
      .authenticatedContext("admin_verified", {
        email: "hoangskytn@gmail.com",
        email_verified: true,
      })
      .firestore();
    await assertSucceeds(
      verifiedAdminDb.collection("lobby_chat").doc("lobby_msg_1").delete()
    );
  });
});

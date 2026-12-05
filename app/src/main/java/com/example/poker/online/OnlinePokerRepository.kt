package com.example.poker.online

import com.example.poker.model.ChatMessage
import com.example.poker.model.ChipRequest
import com.example.poker.model.PlayerView
import com.example.poker.model.TableSnapshot
import com.example.poker.model.VoiceNote
import com.example.poker.model.WinnerInfo
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import java.util.UUID

class OnlinePokerRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth
) {
    companion object {
        const val ROOM_INACTIVITY_TIMEOUT_MS = 5 * 60 * 1000L
        const val ONLINE_PRESENCE_TTL_MS = 90 * 1000L
        const val LOBBY_ADMIN_EMAIL = "hoangskytn@gmail.com"
        const val INACTIVITY_CLOSE_REASON =
            "Bàn chơi đã tự động giải tán do quá 5 phút không phát sinh hoạt động."
    }

    fun isCurrentUserLobbyAdmin(): Boolean =
        auth.currentUser?.email?.equals(LOBBY_ADMIN_EMAIL, ignoreCase = true) == true

    private fun requireUserId(): String =
        auth.currentUser?.uid ?: throw IllegalStateException("Chưa đăng nhập tài khoản Google.")

    private fun roomsCollection() = db.collection("online_rooms")

    private fun roomDoc(roomId: String) = roomsCollection().document(roomId)

    private fun privateHandsCollection(roomId: String) =
        roomDoc(roomId).collection("private_hands")

    private fun commandsCollection(roomId: String) =
        roomDoc(roomId).collection("commands")

    private fun messagesCollection(roomId: String) =
        roomDoc(roomId).collection("messages")

    private fun voiceNotesCollection(roomId: String) =
        roomDoc(roomId).collection("voice_notes")

    private fun presenceCollection() = db.collection("online_presence")

    private fun lobbyChatCollection() = db.collection("lobby_chat")

    fun observeOpenRooms(): Flow<List<OnlineRoomListing>> {
        requireUserId()
        return roomsCollection()
            .whereEqualTo("status", "OPEN")
            .snapshots()
            .map { querySnapshot ->
                val now = System.currentTimeMillis()
                querySnapshot.documents
                    .mapNotNull { doc -> parseRoomListing(doc) }
                    .filter { listing ->
                        val refTime = if (listing.updatedAtMs > 0L) listing.updatedAtMs else listing.createdAtMs
                        refTime <= 0L || (now - refTime) <= ROOM_INACTIVITY_TIMEOUT_MS
                    }
                    .sortedByDescending { it.createdAtMs }
            }
    }

    suspend fun getRoom(roomId: String): Result<OnlineRoomDocument?> {
        val cleanId = roomId.trim().uppercase()
        val path = "online_rooms/$cleanId"
        return try {
            requireUserId()
            val doc = roomDoc(cleanId).get().await()
            if (!doc.exists()) {
                Result.success(null)
            } else {
                Result.success(parseRoomDocument(doc))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.GET, path)
            Result.failure(e)
        }
    }

    fun observeRoom(roomId: String): Flow<OnlineRoomDocument?> {
        requireUserId()
        return roomDoc(roomId)
            .snapshots()
            .map { doc ->
                if (doc.exists()) parseRoomDocument(doc) else null
            }
    }

    suspend fun createRoom(
        roomId: String,
        hostName: String,
        passwordRequired: Boolean,
        passwordHash: String,
        memberUids: List<String>,
        snapshot: TableSnapshot
    ): Result<Unit> {
        val path = "online_rooms/$roomId"
        return try {
            val uid = requireUserId()
            val payload = hashMapOf<String, Any>(
                "hostUid" to uid,
                "hostName" to hostName.trim().take(30).ifEmpty { "Chủ Bàn" },
                "roomName" to snapshot.roomName.trim().take(40).ifEmpty { "Cafe Poker" },
                "gameType" to snapshot.gameType,
                "samBetPerCard" to snapshot.samBetPerCard.coerceIn(1, 100_000),
                "passwordRequired" to passwordRequired,
                "passwordHash" to passwordHash.take(64),
                "locked" to false,
                "status" to "OPEN",
                "startingChips" to snapshot.startingChips.coerceIn(100, 1_000_000),
                "smallBlind" to snapshot.smallBlind.coerceIn(1, 100_000),
                "bigBlind" to snapshot.bigBlind.coerceIn(2, 200_000),
                "turnTimeoutSeconds" to snapshot.turnTimeoutSeconds.coerceIn(10, 90),
                "maxPlayers" to snapshot.maxPlayers.coerceIn(2, 8),
                "playerCount" to snapshot.players.size.coerceIn(0, 8),
                "memberUids" to memberUids.distinct().take(8),
                "stage" to "LOBBY",
                "handNumber" to snapshot.handNumber.coerceAtLeast(0),
                "pot" to snapshot.pot.coerceAtLeast(0),
                "currentBet" to snapshot.currentBet.coerceAtLeast(0),
                "minRaiseIncrement" to snapshot.minRaiseIncrement.coerceAtLeast(0),
                "communityCards" to snapshot.communityCards.take(10),
                "activePlayerId" to (snapshot.activePlayerId ?: "").take(128),
                "turnRemainingSeconds" to snapshot.turnRemainingSeconds.coerceIn(0, 90),
                "samLastPlayPlayerId" to (snapshot.samLastPlayPlayerId ?: "").take(128),
                "samLastPlayPlayerName" to snapshot.samLastPlayPlayerName.take(30),
                "samLastPlayLabel" to snapshot.samLastPlayLabel.take(60),
                "samBaoSamPlayerId" to (snapshot.samBaoSamPlayerId ?: "").take(128),
                "samCanBaoSam" to snapshot.samCanBaoSam,
                "winnerIds" to snapshot.winnerIds.take(8),
                "handWinners" to serializeWinners(snapshot.handWinners),
                "winningSummary" to snapshot.winningSummary.take(400),
                "lastEventBanner" to snapshot.lastEventBanner.take(400),
                "pendingChipRequests" to serializeChipRequests(snapshot.pendingChipRequests),
                "players" to serializePlayers(snapshot.players),
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            roomDoc(roomId).set(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun updateRoomState(
        roomId: String,
        status: String,
        memberUids: List<String>,
        snapshot: TableSnapshot
    ): Result<Unit> {
        val path = "online_rooms/$roomId"
        return try {
            requireUserId()
            val updates = hashMapOf<String, Any>(
                "locked" to snapshot.isLocked,
                "status" to status,
                "playerCount" to snapshot.players.size.coerceIn(0, 8),
                "memberUids" to memberUids.distinct().take(8),
                "stage" to snapshot.stage,
                "handNumber" to snapshot.handNumber.coerceAtLeast(0),
                "pot" to snapshot.pot.coerceAtLeast(0),
                "currentBet" to snapshot.currentBet.coerceAtLeast(0),
                "minRaiseIncrement" to snapshot.minRaiseIncrement.coerceAtLeast(0),
                "communityCards" to snapshot.communityCards.take(10),
                "activePlayerId" to (snapshot.activePlayerId ?: "").take(128),
                "turnRemainingSeconds" to snapshot.turnRemainingSeconds.coerceIn(0, 90),
                "samLastPlayPlayerId" to (snapshot.samLastPlayPlayerId ?: "").take(128),
                "samLastPlayPlayerName" to snapshot.samLastPlayPlayerName.take(30),
                "samLastPlayLabel" to snapshot.samLastPlayLabel.take(60),
                "samBaoSamPlayerId" to (snapshot.samBaoSamPlayerId ?: "").take(128),
                "samCanBaoSam" to snapshot.samCanBaoSam,
                "winnerIds" to snapshot.winnerIds.take(8),
                "handWinners" to serializeWinners(snapshot.handWinners),
                "winningSummary" to snapshot.winningSummary.take(400),
                "lastEventBanner" to snapshot.lastEventBanner.take(400),
                "pendingChipRequests" to serializeChipRequests(snapshot.pendingChipRequests),
                "players" to serializePlayers(snapshot.players),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            roomDoc(roomId).update(updates).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun closeRoom(roomId: String, reason: String? = null): Result<Unit> {
        val path = "online_rooms/$roomId"
        return try {
            requireUserId()
            val payload = hashMapOf<String, Any>(
                "status" to "CLOSED",
                "locked" to true,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (!reason.isNullOrBlank()) {
                payload["lastEventBanner"] = reason.take(400)
            }
            roomDoc(roomId).update(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun writePrivateHand(
        roomId: String,
        playerUid: String,
        handNumber: Int,
        cards: List<String>
    ): Result<Unit> {
        val path = "online_rooms/$roomId/private_hands/$playerUid"
        return try {
            val hostUid = requireUserId()
            val payload = hashMapOf<String, Any>(
                "roomId" to roomId,
                "hostUid" to hostUid,
                "playerUid" to playerUid,
                "handNumber" to handNumber.coerceAtLeast(0),
                "cards" to cards.take(10),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            privateHandsCollection(roomId).document(playerUid).set(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    fun observePrivateHand(roomId: String, playerUid: String): Flow<OnlinePrivateHand?> {
        requireUserId()
        return privateHandsCollection(roomId)
            .document(playerUid)
            .snapshots()
            .map { doc ->
                if (!doc.exists()) {
                    null
                } else {
                    val cards = (doc.get("cards") as? List<*>)?.mapNotNull { it as? String } ?: emptyList()
                    val handNum = (doc.get("handNumber") as? Number)?.toInt() ?: 0
                    OnlinePrivateHand(
                        roomId = doc.getString("roomId") ?: roomId,
                        playerUid = doc.getString("playerUid") ?: playerUid,
                        handNumber = handNum,
                        cards = cards
                    )
                }
            }
    }

    suspend fun submitCommand(
        roomId: String,
        hostUid: String,
        senderName: String,
        commandType: String,
        passwordHash: String = "",
        actionName: String = "",
        amount: Int = 0,
        note: String = ""
    ): Result<String> {
        val commandId = "cmd_${UUID.randomUUID().toString().replace("-", "").take(16)}"
        val path = "online_rooms/$roomId/commands/$commandId"
        return try {
            val uid = requireUserId()
            val payload = hashMapOf<String, Any>(
                "roomId" to roomId,
                "hostUid" to hostUid,
                "senderUid" to uid,
                "senderName" to senderName.trim().take(30).ifEmpty { "Người chơi" },
                "commandType" to commandType,
                "passwordHash" to passwordHash.take(64),
                "actionName" to actionName.take(20),
                "amount" to amount.coerceIn(0, 1_000_000),
                "note" to note.trim().take(100),
                "status" to "PENDING",
                "responseMessage" to "",
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            commandsCollection(roomId).document(commandId).set(payload).await()
            Result.success(commandId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    fun observeHostCommands(roomId: String): Flow<List<OnlineCommand>> {
        val uid = requireUserId()
        return commandsCollection(roomId)
            .whereEqualTo("hostUid", uid)
            .snapshots()
            .map { query ->
                query.documents
                    .mapNotNull { parseCommand(it) }
                    .filter { it.status == "PENDING" }
                    .sortedBy { it.createdAtMs }
            }
    }

    fun observeCommand(roomId: String, commandId: String): Flow<OnlineCommand?> {
        requireUserId()
        return commandsCollection(roomId)
            .document(commandId)
            .snapshots()
            .map { doc -> if (doc.exists()) parseCommand(doc) else null }
    }

    suspend fun resolveCommand(
        roomId: String,
        commandId: String,
        accepted: Boolean,
        responseMessage: String
    ): Result<Unit> {
        val path = "online_rooms/$roomId/commands/$commandId"
        return try {
            requireUserId()
            commandsCollection(roomId).document(commandId).update(
                mapOf(
                    "status" to if (accepted) "ACCEPTED" else "REJECTED",
                    "responseMessage" to responseMessage.take(200),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun sendMessage(
        roomId: String,
        hostUid: String,
        senderName: String,
        text: String,
        memberUids: List<String>,
        systemMessage: Boolean = false
    ): Result<Unit> {
        val cleanText = text.trim().take(240)
        if (cleanText.isEmpty()) return Result.success(Unit)
        val messageId = "msg_${UUID.randomUUID().toString().replace("-", "").take(16)}"
        val path = "online_rooms/$roomId/messages/$messageId"
        return try {
            val uid = requireUserId()
            val members = (memberUids + uid).distinct().take(8)
            val payload = hashMapOf<String, Any>(
                "roomId" to roomId,
                "hostUid" to hostUid,
                "senderUid" to if (systemMessage) "system" else uid,
                "senderName" to if (systemMessage) "Hệ thống" else senderName.trim().take(30).ifEmpty { "Người chơi" },
                "text" to cleanText,
                "systemMessage" to systemMessage,
                "memberUids" to members,
                "createdAt" to FieldValue.serverTimestamp()
            )
            messagesCollection(roomId).document(messageId).set(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    fun observeMessages(roomId: String): Flow<List<ChatMessage>> {
        val uid = requireUserId()
        return messagesCollection(roomId)
            .whereArrayContains("memberUids", uid)
            .snapshots()
            .map { query ->
                query.documents
                    .mapNotNull { doc -> parseMessage(doc) }
                    .sortedBy { it.timestampMs }
            }
    }

    suspend fun syncExistingMessagesMembers(roomId: String, memberUids: List<String>) {
        val uid = auth.currentUser?.uid ?: return
        val path = "online_rooms/$roomId/messages"
        try {
            val existing = messagesCollection(roomId)
                .whereArrayContains("memberUids", uid)
                .get()
                .await()
            val normalized = memberUids.distinct().take(8)
            existing.documents.forEach { doc ->
                val currentMembers = (doc.get("memberUids") as? List<*>)?.mapNotNull { it as? String } ?: emptyList()
                if (!currentMembers.containsAll(normalized)) {
                    doc.reference.update("memberUids", normalized).await()
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
        }
    }

    suspend fun sendVoiceNote(
        roomId: String,
        hostUid: String,
        senderName: String,
        mimeType: String,
        audioBase64: String,
        durationMs: Int,
        memberUids: List<String>
    ): Result<Unit> {
        if (audioBase64.length < 16 || audioBase64.length > 320_000) {
            return Result.failure(IllegalArgumentException("Đoạn ghi âm không hợp lệ hoặc quá dài."))
        }
        val noteId = "vn_${UUID.randomUUID().toString().replace("-", "").take(16)}"
        val path = "online_rooms/$roomId/voice_notes/$noteId"
        return try {
            val uid = requireUserId()
            val members = (memberUids + uid).distinct().take(8)
            val payload = hashMapOf<String, Any>(
                "roomId" to roomId,
                "hostUid" to hostUid,
                "senderUid" to uid,
                "senderName" to senderName.trim().take(30).ifEmpty { "Người chơi" },
                "mimeType" to mimeType,
                "audioBase64" to audioBase64,
                "durationMs" to durationMs.coerceIn(200, 20_000),
                "memberUids" to members,
                "createdAt" to FieldValue.serverTimestamp()
            )
            voiceNotesCollection(roomId).document(noteId).set(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    fun observeVoiceNotes(roomId: String): Flow<List<VoiceNote>> {
        val uid = requireUserId()
        return voiceNotesCollection(roomId)
            .whereArrayContains("memberUids", uid)
            .snapshots()
            .map { query ->
                query.documents
                    .mapNotNull { doc -> parseVoiceNote(doc) }
                    .sortedBy { it.timestampMs }
            }
    }

    // --- Online presence & community lobby chat ---

    suspend fun upsertPresence(
        displayName: String,
        status: String = "ONLINE"
    ): Result<Unit> {
        val uid = auth.currentUser?.uid ?: return Result.success(Unit)
        val path = "online_presence/$uid"
        return try {
            val payload = hashMapOf<String, Any>(
                "uid" to uid,
                "displayName" to displayName.trim().take(30).ifEmpty { "Người chơi" },
                "status" to if (status == "OFFLINE") "OFFLINE" else "ONLINE",
                "platform" to "ANDROID",
                "lastSeenAt" to FieldValue.serverTimestamp()
            )
            presenceCollection().document(uid).set(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun clearPresence(): Result<Unit> {
        val uid = auth.currentUser?.uid ?: return Result.success(Unit)
        val path = "online_presence/$uid"
        return try {
            presenceCollection().document(uid).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    fun observeOnlinePresenceTimestamps(): Flow<Map<String, Long>> {
        requireUserId()
        return presenceCollection()
            .whereEqualTo("status", "ONLINE")
            .snapshots()
            .map { querySnapshot ->
                val result = LinkedHashMap<String, Long>()
                querySnapshot.documents.forEach { doc ->
                    val ts = doc.getTimestamp(
                        "lastSeenAt",
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )?.toDate()?.time ?: System.currentTimeMillis()
                    result[doc.id] = ts
                }
                result
            }
    }

    suspend fun sendLobbyChatMessage(
        senderName: String,
        text: String
    ): Result<Unit> {
        val cleanText = text.trim().take(240)
        if (cleanText.isEmpty()) return Result.success(Unit)
        val messageId = "lmsg_${UUID.randomUUID().toString().replace("-", "").take(16)}"
        val path = "lobby_chat/$messageId"
        return try {
            val uid = requireUserId()
            val payload = hashMapOf<String, Any>(
                "senderUid" to uid,
                "senderName" to senderName.trim().take(30).ifEmpty { "Người chơi" },
                "text" to cleanText,
                "channel" to "LOBBY",
                "createdAt" to FieldValue.serverTimestamp()
            )
            lobbyChatCollection().document(messageId).set(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    fun observeLobbyChatMessages(): Flow<List<ChatMessage>> {
        requireUserId()
        return lobbyChatCollection()
            .whereEqualTo("channel", "LOBBY")
            .snapshots()
            .map { querySnapshot ->
                querySnapshot.documents
                    .mapNotNull { doc -> parseLobbyChatMessage(doc) }
                    .sortedBy { it.timestampMs }
                    .takeLast(100)
            }
    }

    suspend fun clearAllLobbyChatMessages(): Result<Int> {
        val path = "lobby_chat"
        return try {
            requireUserId()
            if (!isCurrentUserLobbyAdmin()) {
                return Result.failure(IllegalAccessException("Tài khoản không có quyền xóa tin nhắn sảnh chờ."))
            }
            val snapshot = lobbyChatCollection()
                .whereEqualTo("channel", "LOBBY")
                .get()
                .await()
            val docs = snapshot.documents
            if (docs.isEmpty()) return Result.success(0)
            docs.chunked(400).forEach { chunk ->
                val batch = db.batch()
                chunk.forEach { doc -> batch.delete(doc.reference) }
                batch.commit().await()
            }
            Result.success(docs.size)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    // --- Serialization helpers ---

    private fun serializePlayers(players: List<PlayerView>): List<Map<String, Any>> {
        return players.take(8).map { p ->
            hashMapOf(
                "id" to p.id,
                "name" to p.name.take(30),
                "seatIndex" to p.seatIndex,
                "chips" to p.chips,
                "currentBet" to p.currentBet,
                "totalHandContribution" to p.totalHandContribution,
                "host" to p.isHost,
                "connected" to p.isConnected,
                "folded" to p.isFolded,
                "allIn" to p.isAllIn,
                "eliminated" to p.isEliminated,
                "dealer" to p.isDealer,
                "smallBlind" to p.isSmallBlind,
                "bigBlind" to p.isBigBlind,
                "hasHoleCards" to p.hasHoleCards,
                "visibleCards" to p.visibleCards.take(10),
                "lastActionLabel" to p.lastActionLabel.take(60),
                "winningHandLabel" to p.winningHandLabel.take(60),
                "wonAmount" to p.wonAmount,
                "cardCount" to p.cardCount,
                "hasPassed" to p.hasPassed
            )
        }
    }

    private fun serializeWinners(winners: List<WinnerInfo>): List<Map<String, Any>> {
        return winners.take(8).map { w ->
            hashMapOf(
                "playerId" to w.playerId,
                "playerName" to w.playerName.take(30),
                "amountWon" to w.amountWon,
                "handLabel" to w.handLabel.take(60)
            )
        }
    }

    private fun serializeChipRequests(requests: List<ChipRequest>): List<Map<String, Any>> {
        return requests.take(16).map { r ->
            hashMapOf(
                "id" to r.id,
                "playerId" to r.playerId,
                "playerName" to r.playerName.take(30),
                "amount" to r.amount,
                "currentChips" to r.currentChips,
                "note" to r.note.take(100),
                "createdAtMs" to r.createdAtMs
            )
        }
    }

    // --- Parsing helpers (null-safe & number-coerced) ---

    private fun parseRoomListing(doc: DocumentSnapshot): OnlineRoomListing? {
        val roomName = doc.getString("roomName") ?: return null
        val hostUid = doc.getString("hostUid") ?: return null
        val hostName = doc.getString("hostName") ?: "Chủ Bàn"
        val createdAtMs = doc.getTimestamp("createdAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            ?.toDate()?.time ?: 0L
        val updatedAtMs = doc.getTimestamp("updatedAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            ?.toDate()?.time ?: createdAtMs
        return OnlineRoomListing(
            roomId = doc.id,
            roomName = roomName,
            hostName = hostName,
            hostUid = hostUid,
            playerCount = (doc.get("playerCount") as? Number)?.toInt() ?: 1,
            maxPlayers = (doc.get("maxPlayers") as? Number)?.toInt() ?: 8,
            startingChips = (doc.get("startingChips") as? Number)?.toInt() ?: 2000,
            turnTimeoutSeconds = (doc.get("turnTimeoutSeconds") as? Number)?.toInt() ?: 30,
            passwordRequired = doc.getBoolean("passwordRequired") ?: false,
            locked = doc.getBoolean("locked") ?: false,
            status = doc.getString("status") ?: "OPEN",
            createdAtMs = createdAtMs,
            updatedAtMs = updatedAtMs,
            gameType = doc.getString("gameType") ?: "POKER",
            samBetPerCard = (doc.get("samBetPerCard") as? Number)?.toInt() ?: 50
        )
    }

    private fun parseRoomDocument(doc: DocumentSnapshot): OnlineRoomDocument? {
        val hostUid = doc.getString("hostUid") ?: return null
        val roomName = doc.getString("roomName") ?: "Cafe Poker"
        val hostName = doc.getString("hostName") ?: "Chủ Bàn"
        val passwordRequired = doc.getBoolean("passwordRequired") ?: false
        val passwordHash = doc.getString("passwordHash") ?: ""
        val locked = doc.getBoolean("locked") ?: false
        val status = doc.getString("status") ?: "OPEN"
        val memberUids = (doc.get("memberUids") as? List<*>)?.mapNotNull { it as? String } ?: emptyList()

        val rawPlayers = doc.get("players") as? List<*> ?: emptyList<Any>()
        val players = rawPlayers.mapNotNull { item ->
            val m = item as? Map<*, *> ?: return@mapNotNull null
            val id = m["id"] as? String ?: return@mapNotNull null
            PlayerView(
                id = id,
                name = m["name"] as? String ?: "Người chơi",
                seatIndex = (m["seatIndex"] as? Number)?.toInt() ?: 0,
                chips = (m["chips"] as? Number)?.toInt() ?: 0,
                currentBet = (m["currentBet"] as? Number)?.toInt() ?: 0,
                totalHandContribution = (m["totalHandContribution"] as? Number)?.toInt() ?: 0,
                isHost = m["host"] as? Boolean ?: false,
                isConnected = m["connected"] as? Boolean ?: true,
                isFolded = m["folded"] as? Boolean ?: false,
                isAllIn = m["allIn"] as? Boolean ?: false,
                isEliminated = m["eliminated"] as? Boolean ?: false,
                isDealer = m["dealer"] as? Boolean ?: false,
                isSmallBlind = m["smallBlind"] as? Boolean ?: false,
                isBigBlind = m["bigBlind"] as? Boolean ?: false,
                hasHoleCards = m["hasHoleCards"] as? Boolean ?: false,
                visibleCards = (m["visibleCards"] as? List<*>)?.mapNotNull { it as? String } ?: emptyList(),
                lastActionLabel = m["lastActionLabel"] as? String ?: "",
                winningHandLabel = m["winningHandLabel"] as? String ?: "",
                wonAmount = (m["wonAmount"] as? Number)?.toInt() ?: 0,
                cardCount = (m["cardCount"] as? Number)?.toInt() ?: 0,
                hasPassed = m["hasPassed"] as? Boolean ?: false
            )
        }

        val rawWinners = doc.get("handWinners") as? List<*> ?: emptyList<Any>()
        val handWinners = rawWinners.mapNotNull { item ->
            val m = item as? Map<*, *> ?: return@mapNotNull null
            val pid = m["playerId"] as? String ?: return@mapNotNull null
            WinnerInfo(
                playerId = pid,
                playerName = m["playerName"] as? String ?: "Người chơi",
                amountWon = (m["amountWon"] as? Number)?.toInt() ?: 0,
                handLabel = m["handLabel"] as? String ?: ""
            )
        }

        val rawChipRequests = doc.get("pendingChipRequests") as? List<*> ?: emptyList<Any>()
        val chipRequests = rawChipRequests.mapNotNull { item ->
            val m = item as? Map<*, *> ?: return@mapNotNull null
            val reqId = m["id"] as? String ?: return@mapNotNull null
            val pid = m["playerId"] as? String ?: return@mapNotNull null
            ChipRequest(
                id = reqId,
                playerId = pid,
                playerName = m["playerName"] as? String ?: "Người chơi",
                amount = (m["amount"] as? Number)?.toInt() ?: 0,
                currentChips = (m["currentChips"] as? Number)?.toInt() ?: 0,
                note = m["note"] as? String ?: "",
                createdAtMs = (m["createdAtMs"] as? Number)?.toLong() ?: 0L
            )
        }

        val activeId = doc.getString("activePlayerId").orEmpty().ifBlank { null }
        val communityCards = (doc.get("communityCards") as? List<*>)?.mapNotNull { it as? String } ?: emptyList()
        val winnerIds = (doc.get("winnerIds") as? List<*>)?.mapNotNull { it as? String } ?: emptyList()

        val snapshot = TableSnapshot(
            roomId = doc.id,
            roomName = roomName,
            hasPassword = passwordRequired,
            isLocked = locked,
            hostIp = "ONLINE",
            hostPort = 0,
            startingChips = (doc.get("startingChips") as? Number)?.toInt() ?: 2000,
            smallBlind = (doc.get("smallBlind") as? Number)?.toInt() ?: 20,
            bigBlind = (doc.get("bigBlind") as? Number)?.toInt() ?: 40,
            turnTimeoutSeconds = (doc.get("turnTimeoutSeconds") as? Number)?.toInt() ?: 30,
            maxPlayers = (doc.get("maxPlayers") as? Number)?.toInt() ?: 8,
            stage = doc.getString("stage") ?: "LOBBY",
            handNumber = (doc.get("handNumber") as? Number)?.toInt() ?: 0,
            pot = (doc.get("pot") as? Number)?.toInt() ?: 0,
            currentBet = (doc.get("currentBet") as? Number)?.toInt() ?: 0,
            minRaiseIncrement = (doc.get("minRaiseIncrement") as? Number)?.toInt() ?: 40,
            communityCards = communityCards,
            activePlayerId = activeId,
            turnRemainingSeconds = (doc.get("turnRemainingSeconds") as? Number)?.toInt() ?: 30,
            players = players,
            winnerIds = winnerIds,
            handWinners = handWinners,
            winningSummary = doc.getString("winningSummary") ?: "",
            lastEventBanner = doc.getString("lastEventBanner") ?: "",
            pendingChipRequests = chipRequests,
            selfPlayerId = auth.currentUser?.uid ?: "",
            gameType = doc.getString("gameType") ?: "POKER",
            samBetPerCard = (doc.get("samBetPerCard") as? Number)?.toInt() ?: 50,
            samLastPlayPlayerId = doc.getString("samLastPlayPlayerId").orEmpty().ifBlank { null },
            samLastPlayPlayerName = doc.getString("samLastPlayPlayerName") ?: "",
            samLastPlayLabel = doc.getString("samLastPlayLabel") ?: "",
            samBaoSamPlayerId = doc.getString("samBaoSamPlayerId").orEmpty().ifBlank { null },
            samCanBaoSam = doc.getBoolean("samCanBaoSam") ?: false
        )

        val createdAtMs = doc.getTimestamp("createdAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            ?.toDate()?.time ?: 0L
        val updatedAtMs = doc.getTimestamp("updatedAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            ?.toDate()?.time ?: createdAtMs
        return OnlineRoomDocument(
            roomId = doc.id,
            hostUid = hostUid,
            hostName = hostName,
            passwordRequired = passwordRequired,
            passwordHash = passwordHash,
            status = status,
            memberUids = memberUids,
            snapshot = snapshot,
            updatedAtMs = updatedAtMs
        )
    }

    private fun parseCommand(doc: DocumentSnapshot): OnlineCommand? {
        val roomId = doc.getString("roomId") ?: return null
        val hostUid = doc.getString("hostUid") ?: return null
        val senderUid = doc.getString("senderUid") ?: return null
        val commandType = doc.getString("commandType") ?: return null
        val createdAtMs = doc.getTimestamp("createdAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            ?.toDate()?.time ?: 0L
        return OnlineCommand(
            id = doc.id,
            roomId = roomId,
            hostUid = hostUid,
            senderUid = senderUid,
            senderName = doc.getString("senderName") ?: "Người chơi",
            commandType = commandType,
            passwordHash = doc.getString("passwordHash") ?: "",
            actionName = doc.getString("actionName") ?: "",
            amount = (doc.get("amount") as? Number)?.toInt() ?: 0,
            note = doc.getString("note") ?: "",
            status = doc.getString("status") ?: "PENDING",
            responseMessage = doc.getString("responseMessage") ?: "",
            createdAtMs = createdAtMs
        )
    }

    private fun parseMessage(doc: DocumentSnapshot): ChatMessage? {
        val text = doc.getString("text") ?: return null
        val timestampMs = doc.getTimestamp("createdAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            ?.toDate()?.time ?: System.currentTimeMillis()
        return ChatMessage(
            id = doc.id,
            senderId = doc.getString("senderUid") ?: "",
            senderName = doc.getString("senderName") ?: "Người chơi",
            text = text,
            timestampMs = timestampMs,
            isSystem = doc.getBoolean("systemMessage") ?: false
        )
    }

    private fun parseVoiceNote(doc: DocumentSnapshot): VoiceNote? {
        val base64 = doc.getString("audioBase64") ?: return null
        if (base64.isBlank()) return null
        val timestampMs = doc.getTimestamp("createdAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            ?.toDate()?.time ?: System.currentTimeMillis()
        return VoiceNote(
            id = doc.id,
            senderId = doc.getString("senderUid") ?: "",
            senderName = doc.getString("senderName") ?: "Người chơi",
            mimeType = doc.getString("mimeType") ?: "audio/mp4",
            audioBase64 = base64,
            durationMs = (doc.get("durationMs") as? Number)?.toInt() ?: 1500,
            timestampMs = timestampMs
        )
    }

    private fun parseLobbyChatMessage(doc: DocumentSnapshot): ChatMessage? {
        val text = doc.getString("text") ?: return null
        val timestampMs = doc.getTimestamp("createdAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            ?.toDate()?.time ?: System.currentTimeMillis()
        return ChatMessage(
            id = doc.id,
            senderId = doc.getString("senderUid") ?: "",
            senderName = doc.getString("senderName") ?: "Người chơi",
            text = text,
            timestampMs = timestampMs,
            isSystem = false
        )
    }
}

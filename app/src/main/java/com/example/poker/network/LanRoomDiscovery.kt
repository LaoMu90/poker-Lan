package com.example.poker.network

import android.content.Context
import android.net.wifi.WifiManager
import com.example.poker.model.DiscoveredRoom
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetSocketAddress
import java.nio.charset.StandardCharsets
import java.util.concurrent.ConcurrentHashMap

class LanRoomDiscovery(
    private val context: Context? = null
) {
    private var scope: CoroutineScope? = null
    private var socket: DatagramSocket? = null
    private var multicastLock: WifiManager.MulticastLock? = null

    private val roomsById = ConcurrentHashMap<String, DiscoveredRoom>()
    private val _rooms = MutableStateFlow<List<DiscoveredRoom>>(emptyList())
    val rooms: StateFlow<List<DiscoveredRoom>> = _rooms.asStateFlow()

    private val _isScanning = MutableStateFlow(false)
    val isScanning: StateFlow<Boolean> = _isScanning.asStateFlow()

    fun startScanning() {
        stopScanning()
        roomsById.clear()
        _rooms.value = emptyList()

        val activeScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        scope = activeScope
        _isScanning.value = true

        acquireMulticastLock()

        activeScope.launch {
            val udpSocket = try {
                DatagramSocket(null).apply {
                    reuseAddress = true
                    broadcast = true
                    bind(InetSocketAddress(LanConstants.DISCOVERY_UDP_PORT))
                }
            } catch (_: Exception) {
                // Fallback to ephemeral port if 38471 is already bound locally
                runCatching {
                    DatagramSocket().apply { broadcast = true }
                }.getOrNull()
            } ?: return@launch

            socket = udpSocket

            // Periodic probe broadcaster
            activeScope.launch {
                val probeBytes = ProtocolJson.encodeDiscovery(
                    DiscoveryPacket(kind = "PROBE")
                ).toByteArray(StandardCharsets.UTF_8)
                while (isActive) {
                    val targets = NetworkUtils.getBroadcastAddresses()
                    for (addr in targets) {
                        runCatching {
                            udpSocket.send(
                                DatagramPacket(
                                    probeBytes,
                                    probeBytes.size,
                                    addr,
                                    LanConstants.DISCOVERY_UDP_PORT
                                )
                            )
                        }
                    }
                    delay(2_200L)
                }
            }

            // Periodic stale room pruner
            activeScope.launch {
                while (isActive) {
                    delay(2_000L)
                    val now = System.currentTimeMillis()
                    var removed = false
                    for ((id, room) in roomsById) {
                        if (now - room.lastSeenMs > 6_500L) {
                            roomsById.remove(id)
                            removed = true
                        }
                    }
                    if (removed) publishRooms()
                }
            }

            val buffer = ByteArray(2048)
            while (isActive) {
                val packet = DatagramPacket(buffer, buffer.size)
                try {
                    udpSocket.receive(packet)
                } catch (_: Exception) {
                    break
                }
                val text = String(packet.data, 0, packet.length, StandardCharsets.UTF_8)
                val parsed = ProtocolJson.decodeDiscovery(text) ?: continue
                if (parsed.magic != LanConstants.PROTOCOL_MAGIC || parsed.kind != "BEACON") continue
                if (parsed.roomId.isBlank()) continue

                val senderIp = packet.address.hostAddress ?: continue
                val discovered = DiscoveredRoom(
                    roomId = parsed.roomId,
                    roomName = parsed.roomName,
                    hostName = parsed.hostName,
                    hostIp = senderIp,
                    port = parsed.tcpPort,
                    playerCount = parsed.playerCount,
                    maxPlayers = parsed.maxPlayers,
                    startingChips = parsed.startingChips,
                    turnTimeoutSeconds = parsed.turnTimeoutSeconds,
                    hasPassword = parsed.hasPassword,
                    isLocked = parsed.isLocked,
                    lastSeenMs = System.currentTimeMillis(),
                    gameType = parsed.gameType,
                    samBetPerCard = parsed.samBetPerCard
                )
                roomsById[discovered.roomId] = discovered
                publishRooms()
            }
        }
    }

    fun triggerImmediateProbe() {
        val currentSocket = socket ?: return
        scope?.launch {
            val probeBytes = ProtocolJson.encodeDiscovery(
                DiscoveryPacket(kind = "PROBE")
            ).toByteArray(StandardCharsets.UTF_8)
            for (addr in NetworkUtils.getBroadcastAddresses()) {
                runCatching {
                    currentSocket.send(
                        DatagramPacket(
                            probeBytes,
                            probeBytes.size,
                            addr,
                            LanConstants.DISCOVERY_UDP_PORT
                        )
                    )
                }
            }
        }
    }

    fun stopScanning() {
        _isScanning.value = false
        runCatching { socket?.close() }
        socket = null
        scope?.cancel()
        scope = null
        releaseMulticastLock()
    }

    private fun publishRooms() {
        _rooms.value = roomsById.values.sortedWith(
            compareBy<DiscoveredRoom> { it.isLocked }
                .thenByDescending { it.lastSeenMs }
        )
    }

    private fun acquireMulticastLock() {
        val ctx = context ?: return
        runCatching {
            val wifiManager = ctx.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            multicastLock = wifiManager?.createMulticastLock("LanPokerDiscoveryLock")?.apply {
                setReferenceCounted(false)
                acquire()
            }
        }
    }

    private fun releaseMulticastLock() {
        runCatching {
            if (multicastLock?.isHeld == true) {
                multicastLock?.release()
            }
        }
        multicastLock = null
    }
}

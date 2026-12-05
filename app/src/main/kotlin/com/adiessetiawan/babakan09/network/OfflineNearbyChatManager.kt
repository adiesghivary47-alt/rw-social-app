package com.adiessetiawan.babakan09.network

import android.content.Context
import com.google.android.gms.nearby.Nearby
import com.google.android.gms.nearby.connection.AdvertisingOptions
import com.google.android.gms.nearby.connection.ConnectionInfo
import com.google.android.gms.nearby.connection.ConnectionLifecycleCallback
import com.google.android.gms.nearby.connection.ConnectionResolution
import com.google.android.gms.nearby.connection.DiscoveredEndpointInfo
import com.google.android.gms.nearby.connection.DiscoveryOptions
import com.google.android.gms.nearby.connection.EndpointDiscoveryCallback
import com.google.android.gms.nearby.connection.Payload
import com.google.android.gms.nearby.connection.PayloadCallback
import com.google.android.gms.nearby.connection.PayloadTransferUpdate
import com.google.android.gms.nearby.connection.Strategy
import org.json.JSONObject
import java.nio.charset.StandardCharsets
import java.util.UUID

data class OfflinePeerMessage(
    val id: String,
    val threadId: String,
    val senderName: String,
    val body: String,
    val createdAtEpochMs: Long
) {
    fun toJsonBytes(): ByteArray {
        val obj = JSONObject()
            .put("id", id)
            .put("threadId", threadId)
            .put("senderName", senderName)
            .put("body", body)
            .put("createdAtEpochMs", createdAtEpochMs)
        return obj.toString().toByteArray(StandardCharsets.UTF_8)
    }

    companion object {
        fun fromBytes(bytes: ByteArray): OfflinePeerMessage? {
            return runCatching {
                val obj = JSONObject(String(bytes, StandardCharsets.UTF_8))
                OfflinePeerMessage(
                    id = obj.optString("id").ifBlank { UUID.randomUUID().toString() },
                    threadId = obj.optString("threadId", "rw09_offline_room"),
                    senderName = obj.optString("senderName", "Warga Babakan 09"),
                    body = obj.optString("body", ""),
                    createdAtEpochMs = obj.optLong("createdAtEpochMs", System.currentTimeMillis())
                )
            }.getOrNull()?.takeIf { it.body.isNotBlank() }
        }
    }
}

class OfflineNearbyChatManager(
    context: Context,
    private val localUserName: String,
    private val onMessageReceived: (OfflinePeerMessage) -> Unit,
    private val onStatusChanged: (String) -> Unit,
    private val onMeshFailed: ((String) -> Unit)? = null
) {
    private val appContext = context.applicationContext
    private val connectionsClient = Nearby.getConnectionsClient(appContext)
    private val serviceId = "com.adiessetiawan.babakan09.OFFLINE_CHAT"
    private val connectedEndpoints = java.util.Collections.synchronizedSet(linkedSetOf<String>())
    private val seenMessageIds = java.util.Collections.synchronizedSet(linkedSetOf<String>())

    private val payloadCallback = object : PayloadCallback() {
        override fun onPayloadReceived(endpointId: String, payload: Payload) {
            if (payload.type != Payload.Type.BYTES) return
            val bytes = payload.asBytes() ?: return
            val msg = OfflinePeerMessage.fromBytes(bytes) ?: return
            if (seenMessageIds.add(msg.id)) {
                onMessageReceived(msg)
            }
        }

        override fun onPayloadTransferUpdate(endpointId: String, update: PayloadTransferUpdate) = Unit
    }

    private val connectionLifecycleCallback = object : ConnectionLifecycleCallback() {
        override fun onConnectionInitiated(endpointId: String, connectionInfo: ConnectionInfo) {
            connectionsClient.acceptConnection(endpointId, payloadCallback)
            onStatusChanged("Menghubungkan ke ${connectionInfo.endpointName}...")
        }

        override fun onConnectionResult(endpointId: String, result: ConnectionResolution) {
            if (result.status.isSuccess) {
                connectedEndpoints.add(endpointId)
                onStatusChanged("Terhubung offline (${connectedEndpoints.size} perangkat warga)")
            } else {
                connectedEndpoints.remove(endpointId)
                onStatusChanged("Koneksi offline gagal")
            }
        }

        override fun onDisconnected(endpointId: String) {
            connectedEndpoints.remove(endpointId)
            onStatusChanged("Terputus dari perangkat sekitar (${connectedEndpoints.size} aktif)")
        }
    }

    private val endpointDiscoveryCallback = object : EndpointDiscoveryCallback() {
        override fun onEndpointFound(endpointId: String, info: DiscoveredEndpointInfo) {
            onStatusChanged("Menemukan warga sekitar: ${info.endpointName}")
            connectionsClient.requestConnection(localUserName, endpointId, connectionLifecycleCallback)
        }

        override fun onEndpointLost(endpointId: String) {
            onStatusChanged("Perangkat $endpointId keluar jangkauan")
        }
    }

    private fun formatNearbyError(prefix: String, e: Throwable): String {
        val raw = e.message.orEmpty()
        return if (raw.contains("8034") || raw.contains("MISSING_PERMISSION", ignoreCase = true)) {
            "$prefix: Izin Bluetooth/Lokasi/Perangkat Sekitar belum lengkap. Aktifkan di izin aplikasi."
        } else {
            val clean = raw.ifBlank { "terjadi kendala perangkat" }
            "$prefix: $clean"
        }
    }

    fun startNearbyMesh() {
        val advOptions = AdvertisingOptions.Builder().setStrategy(Strategy.P2P_CLUSTER).build()
        val discOptions = DiscoveryOptions.Builder().setStrategy(Strategy.P2P_CLUSTER).build()
        onStatusChanged("Memulai mode offline Nearby RW 09...")

        connectionsClient.startAdvertising(localUserName, serviceId, connectionLifecycleCallback, advOptions)
            .addOnFailureListener { e ->
                val friendly = formatNearbyError("Iklan offline gagal", e)
                onStatusChanged(friendly)
                onMeshFailed?.invoke(friendly)
            }

        connectionsClient.startDiscovery(serviceId, endpointDiscoveryCallback, discOptions)
            .addOnFailureListener { e ->
                val friendly = formatNearbyError("Pindai offline gagal", e)
                onStatusChanged(friendly)
                onMeshFailed?.invoke(friendly)
            }
    }

    fun stopNearbyMesh() {
        connectionsClient.stopAdvertising()
        connectionsClient.stopDiscovery()
        connectionsClient.stopAllEndpoints()
        connectedEndpoints.clear()
        onStatusChanged("Mode offline Nearby dihentikan")
    }

    fun sendOfflineMessage(threadId: String, body: String): OfflinePeerMessage? {
        val cleanBody = body.trim()
        if (cleanBody.isEmpty() || connectedEndpoints.isEmpty()) return null
        val msg = OfflinePeerMessage(
            id = UUID.randomUUID().toString(),
            threadId = threadId,
            senderName = localUserName,
            body = cleanBody,
            createdAtEpochMs = System.currentTimeMillis()
        )
        seenMessageIds.add(msg.id)
        val payload = Payload.fromBytes(msg.toJsonBytes())
        connectionsClient.sendPayload(connectedEndpoints.toList(), payload)
        return msg
    }

    fun connectedPeerCount(): Int = connectedEndpoints.size
}

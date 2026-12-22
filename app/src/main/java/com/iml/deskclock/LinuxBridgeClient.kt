package com.iml.deskclock

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.URL

data class PcStatus(
    val online: Boolean = false,
    val host: String = "Scanning LAN...",
    val cpu: Int = 0,
    val ram: Int = 0,
    val track: TrackInfo = TrackInfo(
        title = "PC Bridge Offline",
        artist = "Tap PC pill to set IP or scan Wi-Fi",
        isPlaying = false
    )
)

object LinuxBridgeClient {
    private const val PREFS_NAME = "iml_bridge_prefs"
    private const val KEY_HOST = "pc_host"
    private const val HTTP_PORT = 8765
    private const val UDP_PORT = 8766

    fun getSavedHost(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getString(KEY_HOST, "") ?: ""
    }

    fun saveHost(context: Context, host: String) {
        val clean = host.trim()
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_HOST, clean)
            .apply()
    }

    suspend fun discoverHost(context: Context): String? = withContext(Dispatchers.IO) {
        var socket: DatagramSocket? = null
        try {
            socket = DatagramSocket().apply {
                broadcast = true
                soTimeout = 400
            }
            val payload = "IML_BRIDGE_DISCOVER".toByteArray(Charsets.UTF_8)
            val targets = mutableListOf(InetAddress.getByName("255.255.255.255"))

            runCatching {
                val ifaces = NetworkInterface.getNetworkInterfaces()
                while (ifaces.hasMoreElements()) {
                    val iface = ifaces.nextElement()
                    if (!iface.isUp || iface.isLoopback) continue
                    for (addr in iface.interfaceAddresses) {
                        addr.broadcast?.let { targets.add(it) }
                    }
                }
            }

            for (target in targets.distinct()) {
                runCatching {
                    socket.send(DatagramPacket(payload, payload.size, target, UDP_PORT))
                }
            }

            val buf = ByteArray(256)
            val reply = DatagramPacket(buf, buf.size)
            socket.receive(reply)
            val msg = String(reply.data, 0, reply.length, Charsets.UTF_8).trim()
            if (msg.startsWith("IML_BRIDGE_HERE")) {
                val ip = reply.address.hostAddress ?: return@withContext null
                saveHost(context, ip)
                return@withContext ip
            }
            null
        } catch (_: Exception) {
            null
        } finally {
            socket?.close()
        }
    }

    suspend fun fetchStatus(context: Context): PcStatus = withContext(Dispatchers.IO) {
        var host = getSavedHost(context)
        if (host.isNotBlank()) {
            queryHost(host)?.let { return@withContext it }
        }

        val discovered = discoverHost(context)
        if (!discovered.isNullOrBlank()) {
            host = discovered
            queryHost(host)?.let { return@withContext it }
        }

        // Fallback cho truong hop van cam cap ADB reverse
        queryHost("127.0.0.1")?.let { return@withContext it }

        PcStatus(host = if (host.isBlank()) "Auto-Scan" else host)
    }

    private fun queryHost(host: String): PcStatus? {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL("http://$host:$HTTP_PORT/status").openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 450
                readTimeout = 450
            }
            if (conn.responseCode != 200) return null
            val text = conn.inputStream.bufferedReader().use { it.readText() }
            val json = JSONObject(text)
            val cpu = json.optInt("cpu", 0)
            val ram = json.optInt("ram", 0)
            val media = json.optJSONObject("media")
            val track = TrackInfo(
                title = media?.optString("title", "No Player Active") ?: "No Player Active",
                artist = media?.optString("artist", "Linux MPRIS") ?: "Linux MPRIS",
                isPlaying = media?.optBoolean("playing", false) ?: false
            )
            PcStatus(online = true, host = host, cpu = cpu, ram = ram, track = track)
        } catch (_: Exception) {
            null
        } finally {
            conn?.disconnect()
        }
    }

    suspend fun sendMediaAction(context: Context, action: String) = withContext(Dispatchers.IO) {
        val host = getSavedHost(context).ifBlank { "127.0.0.1" }
        var conn: HttpURLConnection? = null
        try {
            conn = (URL("http://$host:$HTTP_PORT/media/$action").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 500
                readTimeout = 500
                doOutput = true
            }
            conn.responseCode
        } catch (_: Exception) {
        } finally {
            conn?.disconnect()
        }
    }
}

package uz.chaqmoq.vpn.net

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import uz.chaqmoq.vpn.data.VpnServerNode
import java.net.InetSocketAddress
import java.net.Socket
import kotlin.math.abs
import kotlin.math.roundToInt

object PingEngine {
    /**
     * Measures real TCP connect RTT and jitter (in ms) from the phone to a host:port.
     */
    suspend fun measureHost(host: String, port: Int, samples: Int = 2, timeoutMs: Int = 1200): Pair<Int?, Int?> =
        withContext(Dispatchers.IO) {
            val rtts = mutableListOf<Int>()
            repeat(samples) {
                val startNs = System.nanoTime()
                var socket: Socket? = null
                try {
                    socket = Socket()
                    socket.connect(InetSocketAddress(host, port), timeoutMs)
                    val ms = ((System.nanoTime() - startNs) / 1_000_000.0).roundToInt().coerceAtLeast(1)
                    rtts.add(ms)
                } catch (_: Exception) {
                    // Timeout or unreachable sample
                } finally {
                    try {
                        socket?.close()
                    } catch (_: Exception) {
                    }
                }
            }

            if (rtts.isEmpty()) {
                return@withContext null to null
            }

            val avg = rtts.average().roundToInt()
            val jitter = if (rtts.size > 1) {
                var sumDiff = 0
                for (i in 1 until rtts.size) {
                    sumDiff += abs(rtts[i] - rtts[i - 1])
                }
                (sumDiff.toDouble() / (rtts.size - 1)).roundToInt()
            } else {
                0
            }
            avg to jitter
        }

    /**
     * Probes all servers in parallel and returns them sorted from LOWEST ms to highest.
     */
    suspend fun probeAndRankServers(
        servers: List<VpnServerNode>,
        customEndpoint: String = "",
        customPort: Int = 51820
    ): List<VpnServerNode> = coroutineScope {
        val deferred = servers.map { node ->
            async(Dispatchers.IO) {
                val targetHost = if (node.endpointHost.isNotBlank()) node.endpointHost
                else if (node.id == "ist" && customEndpoint.isNotBlank()) customEndpoint
                else node.probeHost
                val targetPort = if (node.endpointHost.isNotBlank()) node.port
                else if (node.id == "ist" && customEndpoint.isNotBlank()) customPort
                else node.probePort

                val (ms, jitter) = measureHost(targetHost, targetPort, samples = 2, timeoutMs = 1100)
                node.copy(measuredMs = ms, jitterMs = jitter)
            }
        }
        deferred.awaitAll().sortedBy { it.measuredMs ?: Int.MAX_VALUE }
    }

    /**
     * Returns the single server node with the lowest measured RTT.
     */
    fun pickLowestPing(servers: List<VpnServerNode>): VpnServerNode? {
        return servers.filter { it.measuredMs != null }.minByOrNull { it.measuredMs ?: Int.MAX_VALUE }
            ?: servers.firstOrNull()
    }
}

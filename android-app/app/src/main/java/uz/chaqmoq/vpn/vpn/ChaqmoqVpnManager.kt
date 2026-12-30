package uz.chaqmoq.vpn.vpn

import android.content.Context
import android.content.Intent
import com.wireguard.android.backend.GoBackend
import com.wireguard.android.backend.Tunnel
import com.wireguard.config.Config
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import uz.chaqmoq.vpn.data.TunnelStatus
import uz.chaqmoq.vpn.data.VpnSettings
import java.io.BufferedReader
import java.io.StringReader

class ChaqmoqVpnManager(context: Context) {
    private val appContext = context.applicationContext
    private val backend by lazy { GoBackend(appContext) }

    private val _status = MutableStateFlow(TunnelStatus.DISCONNECTED)
    val status: StateFlow<TunnelStatus> = _status.asStateFlow()

    private val _lastError = MutableStateFlow<String?>(null)
    val lastError: StateFlow<String?> = _lastError.asStateFlow()

    private val tunnel = object : Tunnel {
        override fun getName(): String = "chaqmoq_gaming"

        override fun onStateChange(newState: Tunnel.State) {
            _status.value = when (newState) {
                Tunnel.State.UP -> TunnelStatus.CONNECTED
                Tunnel.State.DOWN -> TunnelStatus.DISCONNECTED
                Tunnel.State.TOGGLE -> TunnelStatus.CONNECTING
            }
        }
    }

    fun prepareVpnPermission(): Intent? {
        return GoBackend.VpnService.prepare(appContext)
    }

    suspend fun connect(settings: VpnSettings, targetPackage: String?): Boolean =
        withContext(Dispatchers.IO) {
            if (!settings.hasValidWireGuardConfig()) {
                _lastError.value = "Avval Sozlamalarda WireGuard server ma’lumotlarini kiriting yoki .conf import qiling."
                _status.value = TunnelStatus.ERROR
                return@withContext false
            }

            _status.value = TunnelStatus.CONNECTING
            _lastError.value = null
            try {
                val confText = settings.buildWireGuardConfig(targetPackage)
                val parsed = Config.parse(BufferedReader(StringReader(confText)))
                backend.setState(tunnel, Tunnel.State.UP, parsed)
                _status.value = TunnelStatus.CONNECTED
                true
            } catch (e: Exception) {
                _lastError.value = e.localizedMessage ?: "WireGuard tunnelini yoqib bo‘lmadi"
                _status.value = TunnelStatus.ERROR
                false
            }
        }

    suspend fun disconnect() = withContext(Dispatchers.IO) {
        try {
            backend.setState(tunnel, Tunnel.State.DOWN, null)
        } catch (_: Exception) {
            // Safe disconnect
        } finally {
            _status.value = TunnelStatus.DISCONNECTED
        }
    }
}

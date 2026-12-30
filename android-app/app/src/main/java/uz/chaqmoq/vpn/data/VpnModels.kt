package uz.chaqmoq.vpn.data

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager

data class VpnServerNode(
    val id: String,
    val city: String,
    val country: String,
    val code: String,
    val endpointHost: String,
    val port: Int = 51820,
    val probeHost: String,
    val probePort: Int = 443,
    val serverPublicKey: String = "",
    val measuredMs: Int? = null,
    val jitterMs: Int? = null
)

data class GameAppInfo(
    val name: String,
    val packageName: String,
    val isPopular: Boolean
)

enum class TunnelStatus {
    DISCONNECTED,
    CONNECTING,
    CONNECTED,
    ERROR
}

data class VpnSettings(
    val clientPrivateKey: String = "",
    val clientAddress: String = "10.66.66.2/32",
    val serverEndpoint: String = "",
    val serverPort: Int = 51820,
    val serverPublicKey: String = "",
    val presharedKey: String = "",
    val dns: String = "1.1.1.1",
    val mtu: Int = 1280,
    val autoLowestPing: Boolean = true,
    val splitTunnelSelectedGame: Boolean = true
) {
    fun hasValidWireGuardConfig(): Boolean {
        val base64KeyRegex = Regex("^[A-Za-z0-9+/]{43}=$")
        return base64KeyRegex.matches(clientPrivateKey.trim()) &&
            base64KeyRegex.matches(serverPublicKey.trim()) &&
            serverEndpoint.trim().isNotEmpty()
    }

    fun buildWireGuardConfig(targetPackage: String? = null): String {
        val endpointHost = serverEndpoint.trim()
        val lines = mutableListOf(
            "[Interface]",
            "PrivateKey = ${clientPrivateKey.trim()}",
            "Address = ${clientAddress.trim()}",
            "DNS = ${dns.trim()}, 1.0.0.1",
            "MTU = ${mtu.coerceIn(1280, 1500)}"
        )

        if (splitTunnelSelectedGame && !targetPackage.isNullOrBlank()) {
            lines.add("IncludedApplications = $targetPackage")
        }

        lines.add("")
        lines.add("[Peer]")
        lines.add("PublicKey = ${serverPublicKey.trim()}")
        if (presharedKey.trim().isNotEmpty()) {
            lines.add("PresharedKey = ${presharedKey.trim()}")
        }
        lines.add("AllowedIPs = 0.0.0.0/0, ::/0")
        lines.add("Endpoint = $endpointHost:$serverPort")
        lines.add("PersistentKeepalive = 15")
        return lines.joinToString("\n")
    }
}

object ChaqmoqDefaults {
    val popularPackages = mapOf(
        "com.tencent.ig" to "PUBG Mobile",
        "com.axlebolt.standoff2" to "Standoff 2",
        "com.dts.freefireth" to "Free Fire",
        "com.mobile.legends" to "Mobile Legends",
        "com.activision.callofduty.shooter" to "Call of Duty Mobile",
        "jp.konami.pesam" to "eFootball",
        "com.supercell.brawlstars" to "Brawl Stars",
        "com.roblox.client" to "Roblox",
        "com.supercell.clashroyale" to "Clash Royale",
        "com.miHoYo.GenshinImpact" to "Genshin Impact"
    )

    val defaultServers = listOf(
        VpnServerNode(
            id = "ist",
            city = "Istanbul",
            country = "Turkiya",
            code = "TR",
            endpointHost = "",
            probeHost = "1.1.1.1",
            probePort = 443
        ),
        VpnServerNode(
            id = "dxb",
            city = "Dubai",
            country = "BAA",
            code = "AE",
            endpointHost = "",
            probeHost = "1.0.0.1",
            probePort = 443
        ),
        VpnServerNode(
            id = "fra",
            city = "Frankfurt",
            country = "Germaniya",
            code = "DE",
            endpointHost = "",
            probeHost = "8.8.8.8",
            probePort = 443
        ),
        VpnServerNode(
            id = "waw",
            city = "Warsaw",
            country = "Polsha",
            code = "PL",
            endpointHost = "",
            probeHost = "9.9.9.9",
            probePort = 443
        ),
        VpnServerNode(
            id = "ams",
            city = "Amsterdam",
            country = "Niderlandiya",
            code = "NL",
            endpointHost = "",
            probeHost = "8.8.4.4",
            probePort = 443
        ),
        VpnServerNode(
            id = "sin",
            city = "Singapore",
            country = "Singapur",
            code = "SG",
            endpointHost = "",
            probeHost = "1.1.1.2",
            probePort = 443
        )
    )

    fun loadInstalledGames(context: Context): List<GameAppInfo> {
        val pm = context.packageManager
        val installed = mutableListOf<GameAppInfo>()
        val seen = mutableSetOf<String>()

        // 1. Check popular known gaming packages first
        for ((pkg, displayName) in popularPackages) {
            try {
                pm.getPackageInfo(pkg, 0)
                installed.add(GameAppInfo(name = displayName, packageName = pkg, isPopular = true))
                seen.add(pkg)
            } catch (_: PackageManager.NameNotFoundException) {
                // Not installed on this device
            }
        }

        // 2. Discover other installed apps categorized as games on Android O+
        try {
            val apps = pm.getInstalledApplications(PackageManager.GET_META_DATA)
            for (app in apps) {
                if (seen.contains(app.packageName)) continue
                if (app.packageName == context.packageName) continue
                val isGame = (app.flags and ApplicationInfo.FLAG_IS_GAME) != 0 ||
                    (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O &&
                        app.category == ApplicationInfo.CATEGORY_GAME)
                if (isGame && pm.getLaunchIntentForPackage(app.packageName) != null) {
                    val label = pm.getApplicationLabel(app).toString()
                    installed.add(GameAppInfo(name = label, packageName = app.packageName, isPopular = false))
                    seen.add(app.packageName)
                }
            }
        } catch (_: Exception) {
            // Gracefully fall back to popular detected list
        }

        return installed.sortedWith(compareByDescending<GameAppInfo> { it.isPopular }.thenBy { it.name })
    }
}

class VpnPreferences(context: Context) {
    private val prefs = context.getSharedPreferences("chaqmoq_vpn_prefs", Context.MODE_PRIVATE)

    fun loadSettings(): VpnSettings {
        return VpnSettings(
            clientPrivateKey = prefs.getString("client_priv", "") ?: "",
            clientAddress = prefs.getString("client_addr", "10.66.66.2/32") ?: "10.66.66.2/32",
            serverEndpoint = prefs.getString("server_endpoint", "") ?: "",
            serverPort = prefs.getInt("server_port", 51820),
            serverPublicKey = prefs.getString("server_pub", "") ?: "",
            presharedKey = prefs.getString("psk", "") ?: "",
            dns = prefs.getString("dns", "1.1.1.1") ?: "1.1.1.1",
            mtu = prefs.getInt("mtu", 1280),
            autoLowestPing = prefs.getBoolean("auto_lowest", true),
            splitTunnelSelectedGame = prefs.getBoolean("split_game", true)
        )
    }

    fun saveSettings(s: VpnSettings) {
        prefs.edit()
            .putString("client_priv", s.clientPrivateKey.trim())
            .putString("client_addr", s.clientAddress.trim())
            .putString("server_endpoint", s.serverEndpoint.trim())
            .putInt("server_port", s.serverPort)
            .putString("server_pub", s.serverPublicKey.trim())
            .putString("psk", s.presharedKey.trim())
            .putString("dns", s.dns.trim())
            .putInt("mtu", s.mtu.coerceIn(1280, 1500))
            .putBoolean("auto_lowest", s.autoLowestPing)
            .putBoolean("split_game", s.splitTunnelSelectedGame)
            .apply()
    }

    fun parseAndSaveWireGuardConf(raw: String): VpnSettings {
        var priv = ""
        var addr = "10.66.66.2/32"
        var dns = "1.1.1.1"
        var mtu = 1280
        var pub = ""
        var psk = ""
        var endpoint = ""
        var port = 51820

        raw.lineSequence().forEach { line ->
            val clean = line.trim()
            if (clean.startsWith("#") || !clean.contains("=")) return@forEach
            val idx = clean.indexOf("=")
            val key = clean.substring(0, idx).trim().lowercase()
            val value = clean.substring(idx + 1).trim()
            when (key) {
                "privatekey" -> priv = value
                "address" -> addr = value.split(",").first().trim()
                "dns" -> dns = value.split(",").first().trim()
                "mtu" -> mtu = value.toIntOrNull()?.coerceIn(1280, 1500) ?: 1280
                "publickey" -> pub = value
                "presharedkey" -> psk = value
                "endpoint" -> {
                    val lastColon = value.lastIndexOf(":")
                    if (lastColon > 0) {
                        endpoint = value.substring(0, lastColon).trim()
                        port = value.substring(lastColon + 1).trim().toIntOrNull() ?: 51820
                    } else {
                        endpoint = value
                    }
                }
            }
        }

        val current = loadSettings()
        val updated = current.copy(
            clientPrivateKey = priv.ifBlank { current.clientPrivateKey },
            clientAddress = addr.ifBlank { current.clientAddress },
            dns = dns.ifBlank { current.dns },
            mtu = mtu,
            serverPublicKey = pub.ifBlank { current.serverPublicKey },
            presharedKey = psk,
            serverEndpoint = endpoint.ifBlank { current.serverEndpoint },
            serverPort = port
        )
        saveSettings(updated)
        return updated
    }
}

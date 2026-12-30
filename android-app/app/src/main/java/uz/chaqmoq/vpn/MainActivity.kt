package uz.chaqmoq.vpn

import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import uz.chaqmoq.vpn.data.ChaqmoqDefaults
import uz.chaqmoq.vpn.data.GameAppInfo
import uz.chaqmoq.vpn.data.TunnelStatus
import uz.chaqmoq.vpn.data.VpnPreferences
import uz.chaqmoq.vpn.data.VpnServerNode
import uz.chaqmoq.vpn.data.VpnSettings
import uz.chaqmoq.vpn.net.PingEngine
import uz.chaqmoq.vpn.ui.ChaqmoqTheme
import uz.chaqmoq.vpn.ui.LowPingGreen
import uz.chaqmoq.vpn.ui.ObsidianBg
import uz.chaqmoq.vpn.ui.SurfaceCard
import uz.chaqmoq.vpn.ui.SurfaceElevated
import uz.chaqmoq.vpn.ui.TextMuted
import uz.chaqmoq.vpn.ui.TextPrimary
import uz.chaqmoq.vpn.ui.VoltAmber
import uz.chaqmoq.vpn.vpn.ChaqmoqVpnManager

class MainActivity : ComponentActivity() {
    private lateinit var vpnManager: ChaqmoqVpnManager
    private lateinit var vpnPrefs: VpnPreferences

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        vpnManager = ChaqmoqVpnManager(this)
        vpnPrefs = VpnPreferences(this)

        setContent {
            ChaqmoqTheme {
                ChaqmoqHomeScreen(vpnManager = vpnManager, vpnPrefs = vpnPrefs)
            }
        }
    }
}

private fun vibratePhone(context: Context) {
    try {
        val vibrator = context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            vibrator.vibrate(VibrationEffect.createOneShot(70, VibrationEffect.DEFAULT_AMPLITUDE))
        } else {
            @Suppress("DEPRECATION")
            vibrator.vibrate(70)
        }
    } catch (_: Exception) {
    }
}

private fun launchGame(context: Context, packageName: String) {
    val intent = context.packageManager.getLaunchIntentForPackage(packageName)
    if (intent != null) {
        context.startActivity(intent)
    } else {
        Toast.makeText(context, "O‘yin telefonda topilmadi: $packageName", Toast.LENGTH_SHORT).show()
    }
}

@Composable
private fun ChaqmoqHomeScreen(vpnManager: ChaqmoqVpnManager, vpnPrefs: VpnPreferences) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val tunnelStatus by vpnManager.status.collectAsState()
    val lastError by vpnManager.lastError.collectAsState()

    var settings by remember { mutableStateOf(vpnPrefs.loadSettings()) }
    var servers by remember { mutableStateOf(ChaqmoqDefaults.defaultServers) }
    var selectedServer by remember { mutableStateOf(servers.first()) }
    var games by remember { mutableStateOf(emptyList<GameAppInfo>()) }
    var selectedGame by remember { mutableStateOf<GameAppInfo?>(null) }

    var isProbing by remember { mutableStateOf(false) }
    var isBoosting by remember { mutableStateOf(false) }
    var boostProgress by remember { mutableFloatStateOf(0f) }
    var boostRemainingSec by remember { mutableFloatStateOf(6f) }
    var boostStatusText by remember { mutableStateOf("Chaqmoqni bosing — 6 sekund tezlashtirish") }
    var showSettingsDialog by remember { mutableStateOf(false) }

    var pendingStartBoost by remember { mutableStateOf(false) }

    fun probeAndAutoSelect() {
        scope.launch {
            isProbing = true
            val ranked = PingEngine.probeAndRankServers(
                servers = ChaqmoqDefaults.defaultServers,
                customEndpoint = settings.serverEndpoint,
                customPort = settings.serverPort
            )
            servers = ranked
            if (settings.autoLowestPing) {
                PingEngine.pickLowestPing(ranked)?.let { fastest ->
                    selectedServer = fastest
                }
            }
            isProbing = false
        }
    }

    fun executeSixSecondBoost() {
        val game = selectedGame
        scope.launch {
            isBoosting = true
            boostProgress = 0f
            boostRemainingSec = 6f
            vibratePhone(context)

            val totalMs = 6000L
            val tickMs = 60L
            var elapsed = 0L
            var connectedAttempted = false

            // Start real TCP ping scan for lowest-ms server immediately
            launch {
                val ranked = PingEngine.probeAndRankServers(
                    servers = ChaqmoqDefaults.defaultServers,
                    customEndpoint = settings.serverEndpoint,
                    customPort = settings.serverPort
                )
                servers = ranked
                if (settings.autoLowestPing) {
                    PingEngine.pickLowestPing(ranked)?.let { selectedServer = it }
                }
            }

            while (elapsed < totalMs) {
                delay(tickMs)
                elapsed += tickMs
                val progress = (elapsed.toFloat() / totalMs).coerceIn(0f, 1f)
                boostProgress = progress
                boostRemainingSec = ((totalMs - elapsed) / 1000f).coerceAtLeast(0f)

                boostStatusText = when {
                    progress < 0.35f -> "Eng kam ms server qidirilmoqda…"
                    progress < 0.65f -> "${selectedServer.city} (${selectedServer.measuredMs ?: "—"} ms) tanlandi"
                    progress < 0.90f -> "WireGuard tunnel va DNS ${settings.dns} ulanmoqda…"
                    else -> "${game?.name ?: "O‘yin"} ishga tushirilmoqda…"
                }

                if (progress >= 0.65f && !connectedAttempted) {
                    connectedAttempted = true
                    if (settings.hasValidWireGuardConfig()) {
                        vpnManager.connect(settings, game?.packageName)
                    }
                }
            }

            isBoosting = false
            boostProgress = 0f
            boostRemainingSec = 6f
            vibratePhone(context)

            if (game != null) {
                boostStatusText = "${game.name} tezlashtirildi (${selectedServer.city})"
                launchGame(context, game.packageName)
            } else {
                boostStatusText = "Server optimizatsiya qilindi (${selectedServer.city})"
            }
        }
    }

    val vpnPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        if (pendingStartBoost) {
            pendingStartBoost = false
            executeSixSecondBoost()
        }
    }

    val confFilePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null) {
            try {
                val text = context.contentResolver.openInputStream(uri)?.bufferedReader()?.readText().orEmpty()
                if (text.isNotBlank()) {
                    settings = vpnPrefs.parseAndSaveWireGuardConf(text)
                    Toast.makeText(context, "WireGuard .conf yuklandi!", Toast.LENGTH_SHORT).show()
                }
            } catch (_: Exception) {
                Toast.makeText(context, "Faylni o‘qib bo‘lmadi", Toast.LENGTH_SHORT).show()
            }
        }
    }

    LaunchedEffect(Unit) {
        games = ChaqmoqDefaults.loadInstalledGames(context)
        selectedGame = games.firstOrNull()
        probeAndAutoSelect()
    }

    LaunchedEffect(lastError) {
        lastError?.let { msg ->
            Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
        }
    }

    fun onBoltClicked() {
        if (isBoosting) return
        if (settings.hasValidWireGuardConfig()) {
            val prepIntent = vpnManager.prepareVpnPermission()
            if (prepIntent != null) {
                pendingStartBoost = true
                vpnPermissionLauncher.launch(prepIntent)
                return
            }
        }
        executeSixSecondBoost()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBg)
            .padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        // Top Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "ChaqmoqVPN",
                color = TextPrimary,
                fontSize = 22.sp,
                fontWeight = FontWeight.ExtraBold
            )

            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { probeAndAutoSelect() }, enabled = !isProbing) {
                    Icon(
                        imageVector = Icons.Default.Refresh,
                        contentDescription = "Pingni yangilash",
                        tint = if (isProbing) VoltAmber else TextMuted
                    )
                }
                IconButton(onClick = { showSettingsDialog = true }) {
                    Icon(
                        imageVector = Icons.Default.Settings,
                        contentDescription = "VPN Sozlamalari",
                        tint = TextPrimary
                    )
                }
            }
        }

        // Connection Status Row
        val statusLabel = when (tunnelStatus) {
            TunnelStatus.CONNECTED -> "VPN ulangan · ${selectedServer.city}"
            TunnelStatus.CONNECTING -> "Ulanmoqda…"
            TunnelStatus.ERROR -> "Profil sozlanmagan (Sozlamalarga kiring)"
            TunnelStatus.DISCONNECTED ->
                if (settings.hasValidWireGuardConfig()) "Tayyor · ${selectedServer.city}"
                else "WireGuard .conf import qiling"
        }
        Text(
            text = statusLabel,
            color = if (tunnelStatus == TunnelStatus.CONNECTED) LowPingGreen else TextMuted,
            fontSize = 12.sp
        )

        Spacer(modifier = Modifier.height(16.dp))

        // Main Chaqmoq 6-second Boost Card
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(24.dp))
                .background(SurfaceCard)
                .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(24.dp))
                .padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .size(164.dp)
                    .clickable { onBoltClicked() },
                contentAlignment = Alignment.Center
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    drawCircle(
                        color = Color.White.copy(alpha = 0.08f),
                        style = Stroke(width = 14f)
                    )
                    val sweep = if (isBoosting) boostProgress * 360f
                    else if (tunnelStatus == TunnelStatus.CONNECTED) 360f
                    else 95f
                    drawArc(
                        color = if (tunnelStatus == TunnelStatus.CONNECTED && !isBoosting) LowPingGreen else VoltAmber,
                        startAngle = -90f,
                        sweepAngle = sweep,
                        useCenter = false,
                        style = Stroke(width = 14f, cap = StrokeCap.Round)
                    )
                }

                Box(
                    modifier = Modifier
                        .size(124.dp)
                        .clip(CircleShape)
                        .background(if (isBoosting) VoltAmber else SurfaceElevated)
                        .border(1.dp, VoltAmber.copy(alpha = 0.4f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            imageVector = Icons.Default.Bolt,
                            contentDescription = "Chaqmoq",
                            tint = if (isBoosting) ObsidianBg else VoltAmber,
                            modifier = Modifier.size(48.dp)
                        )
                        Text(
                            text = if (isBoosting) String.format("%.1f s", boostRemainingSec) else "6 SEK",
                            color = if (isBoosting) ObsidianBg else TextPrimary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = boostStatusText,
                color = TextPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "${selectedGame?.name ?: "O‘yin tanlang"} · ${selectedServer.city} · ${selectedServer.measuredMs?.let { "$it ms" } ?: "—"}",
                color = TextMuted,
                fontSize = 12.sp
            )

            if (tunnelStatus == TunnelStatus.CONNECTED) {
                Spacer(modifier = Modifier.height(10.dp))
                TextButton(onClick = { scope.launch { vpnManager.disconnect() } }) {
                    Text("VPN ni uzish", color = Color(0xFFFB7185))
                }
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        // Auto Lowest-Ping Toggle + Servers
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Auto: eng kam ms server",
                color = TextPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold
            )
            Switch(
                checked = settings.autoLowestPing,
                onCheckedChange = { enabled ->
                    settings = settings.copy(autoLowestPing = enabled)
                    vpnPrefs.saveSettings(settings)
                    if (enabled) {
                        PingEngine.pickLowestPing(servers)?.let { selectedServer = it }
                    }
                }
            )
        }

        Spacer(modifier = Modifier.height(6.dp))

        // Combined scrollable list: Top Servers + Installed Phone Games
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(servers.take(4), key = { "srv_${it.id}" }) { node ->
                val active = selectedServer.id == node.id
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(if (active) SurfaceElevated else SurfaceCard)
                        .border(
                            1.dp,
                            if (active) VoltAmber.copy(alpha = 0.6f) else Color.White.copy(alpha = 0.06f),
                            RoundedCornerShape(14.dp)
                        )
                        .clickable {
                            selectedServer = node
                            if (settings.autoLowestPing) {
                                settings = settings.copy(autoLowestPing = false)
                                vpnPrefs.saveSettings(settings)
                            }
                        }
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(node.code, color = VoltAmber, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        Spacer(modifier = Modifier.width(10.dp))
                        Column {
                            Text(node.city, color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                            Text(node.country, color = TextMuted, fontSize = 11.sp)
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val ms = node.measuredMs
                        Text(
                            text = ms?.let { "$it ms" } ?: "—",
                            color = when {
                                ms == null -> TextMuted
                                ms <= 60 -> LowPingGreen
                                ms <= 120 -> VoltAmber
                                else -> Color(0xFFFB7185)
                            },
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp
                        )
                        if (active) {
                            Spacer(modifier = Modifier.width(6.dp))
                            Icon(Icons.Default.Check, contentDescription = null, tint = VoltAmber, modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }

            item {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Telefondagi o‘yinlar (${games.size})",
                    color = TextPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold
                )
            }

            if (games.isEmpty()) {
                item {
                    Text(
                        text = "O‘yinlar topilmadi. O‘rnatilgan o‘yinlar avtomatik shu yerda chiqadi.",
                        color = TextMuted,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(vertical = 8.dp)
                    )
                }
            } else {
                items(games, key = { "game_${it.packageName}" }) { game ->
                    val active = selectedGame?.packageName == game.packageName
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (active) SurfaceElevated else SurfaceCard)
                            .border(
                                1.dp,
                                if (active) VoltAmber.copy(alpha = 0.6f) else Color.White.copy(alpha = 0.06f),
                                RoundedCornerShape(14.dp)
                            )
                            .clickable { selectedGame = game }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = game.name,
                                color = TextPrimary,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = game.packageName,
                                color = TextMuted,
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (active) {
                            Icon(Icons.Default.Check, contentDescription = null, tint = VoltAmber, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }
    }

    if (showSettingsDialog) {
        SettingsDialog(
            initial = settings,
            onImportConf = { confFilePicker.launch("*/*") },
            onSave = { next ->
                settings = next
                vpnPrefs.saveSettings(next)
                showSettingsDialog = false
                probeAndAutoSelect()
            },
            onDismiss = { showSettingsDialog = false }
        )
    }
}

@Composable
private fun SettingsDialog(
    initial: VpnSettings,
    onImportConf: () -> Unit,
    onSave: (VpnSettings) -> Unit,
    onDismiss: () -> Unit
) {
    var endpoint by remember { mutableStateOf(initial.serverEndpoint) }
    var serverPub by remember { mutableStateOf(initial.serverPublicKey) }
    var clientPriv by remember { mutableStateOf(initial.clientPrivateKey) }
    var dns by remember { mutableStateOf(initial.dns) }
    var mtu by remember { mutableStateOf(initial.mtu.toString()) }
    var splitTunnel by remember { mutableStateOf(initial.splitTunnelSelectedGame) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SurfaceCard,
        title = { Text("WireGuard VPN Sozlamalari", color = TextPrimary, fontSize = 18.sp) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = onImportConf,
                    colors = ButtonDefaults.buttonColors(containerColor = VoltAmber, contentColor = ObsidianBg),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(".conf fayl import qilish", fontWeight = FontWeight.Bold)
                }
                OutlinedTextField(
                    value = endpoint,
                    onValueChange = { endpoint = it },
                    label = { Text("Server Endpoint IP") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = serverPub,
                    onValueChange = { serverPub = it },
                    label = { Text("Server PublicKey") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = clientPriv,
                    onValueChange = { clientPriv = it },
                    label = { Text("Client PrivateKey") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = dns,
                        onValueChange = { dns = it },
                        label = { Text("DNS") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = mtu,
                        onValueChange = { mtu = it },
                        label = { Text("MTU") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Faqat o‘yin uchun split-tunnel", color = TextPrimary, fontSize = 12.sp)
                    Switch(checked = splitTunnel, onCheckedChange = { splitTunnel = it })
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSave(
                        initial.copy(
                            serverEndpoint = endpoint.trim(),
                            serverPublicKey = serverPub.trim(),
                            clientPrivateKey = clientPriv.trim(),
                            dns = dns.trim().ifBlank { "1.1.1.1" },
                            mtu = mtu.toIntOrNull()?.coerceIn(1280, 1500) ?: 1280,
                            splitTunnelSelectedGame = splitTunnel
                        )
                    )
                },
                colors = ButtonDefaults.buttonColors(containerColor = VoltAmber, contentColor = ObsidianBg)
            ) {
                Text("Saqlash")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Yopish", color = TextMuted)
            }
        }
    )
}

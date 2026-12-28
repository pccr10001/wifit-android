package li.power.app.wifitandroid.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Article
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.platform.LocalContext
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import li.power.app.wifitandroid.core.*
import li.power.app.wifitandroid.model.CHANNELS_DFS
import li.power.app.wifitandroid.model.EncryptionType
import li.power.app.wifitandroid.model.channelFrequency
import li.power.app.wifitandroid.wlan.ApDetailView
import li.power.app.wifitandroid.wlan.ApRowView
import li.power.app.wifitandroid.wlan.ClientView
import java.util.Locale

@Composable
fun WifiApp(vm: WifiViewModel) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    LaunchedEffect(ui.usb) { if (ui.usb is UsbStatus.Scanning) vm.scannerEntered = true }
    LaunchedEffect(ui.focusedBssid, ui.rows) { vm.restoreFocusIfNeeded() }
    Surface(Modifier.fillMaxSize(), color = BgDark) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            val sel = vm.selectedBssid
            if (vm.vaultOpen) {
                VaultScreen(vm, ui)
            } else if (sel != null && ui.rows.any { it.bssid == sel }) {
                FocusScreen(vm, ui, sel)
            } else if (sel != null) {
                LaunchedEffect(sel) { vm.closeFocus() }
                ScannerScreen(vm, ui)
            } else if (ui.usb is UsbStatus.Scanning || vm.scannerEntered) {
                ScannerScreen(vm, ui)
            } else {
                DeviceScreen(vm, ui)
            }
        }
    }
}

@Composable
private fun LogPanel(lines: List<LogEntry>, modifier: Modifier = Modifier, autoScroll: Boolean = true) {
    val listState = rememberLazyListState()
    val trimmed = remember(lines) { lines.takeLast(250) }
    LaunchedEffect(trimmed.size) {
        if (autoScroll && trimmed.isNotEmpty()) {
            try { listState.scrollToItem(trimmed.size - 1) } catch (_: Exception) { }
        }
    }
    LazyColumn(modifier = modifier, state = listState, contentPadding = PaddingValues(6.dp)) {
        items(trimmed, key = { it.id }) { entry ->
            Text(
                text = entry.text, color = logColor(entry.text), fontFamily = FontFamily.Monospace,
                fontSize = 10.5.sp, lineHeight = 14.sp, modifier = Modifier.fillMaxWidth().padding(vertical = 1.dp)
            )
        }
    }
}

private fun logColor(text: String): Color = when {
    text.startsWith("✓") || text.contains("harvested") || text.contains("captured") -> NeonGreen
    text.startsWith("✗") || text.contains("failed") || text.contains("error") || text.contains("refused") -> NeonRed
    text.startsWith("⚠") -> NeonAmber
    text.startsWith("[LOAD]") -> NeonCyan
    text.startsWith("[PMKID]") || text.startsWith("[SAE]") || text.startsWith("[Deauth]") -> NeonAmber
    text.startsWith("<-") -> NeonCyan
    text.startsWith("->") -> TextDim
    else -> Color(0xFFB9CFC7)
}

@Composable
private fun PanelBox(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier = modifier.background(PanelDark, RoundedCornerShape(8.dp))
            .border(1.dp, Color(0xFF22302C), RoundedCornerShape(8.dp)).padding(8.dp),
        content = content
    )
}

@Composable
private fun UsbBanner(ui: AppUiState, vm: WifiViewModel) {
    when (val st = ui.usb) {
        is UsbStatus.Scanning -> {}
        is UsbStatus.Disconnected -> {
            val statusLine = when {
                st.permissionDenied -> "USB permission denied — tap reconnect to grant permission"
                st.autoRetryExhausted -> "Auto-reconnect stopped (${st.attempt}/${st.maxAttempts}) — tap reconnect"
                else -> "Reconnecting (${st.attempt}/${st.maxAttempts})"
            }
            Row(
                Modifier.fillMaxWidth().padding(bottom = 6.dp).background(Color(0xFF231A12), RoundedCornerShape(6.dp))
                    .border(1.dp, NeonAmber.copy(alpha = 0.5f), RoundedCornerShape(6.dp)).padding(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text("⚠ USB disconnected — $statusLine", color = NeonAmber, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    Text(st.reason, color = TextDim, fontSize = 10.sp)
                    st.device?.let { Text("Device: ${it.label} (${it.vidPid})", color = TextDim, fontSize = 10.sp) }
                }
                if (!st.autoRetryExhausted && !st.permissionDenied) {
                    OutlinedButton(onClick = { vm.stopRecovery() }, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)) {
                        Text("Stop retry", fontSize = 10.sp, color = NeonAmber)
                    }
                }
                Spacer(Modifier.width(4.dp))
                OutlinedButton(onClick = { vm.manualReconnect() }, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)) {
                    Text("Reconnect now", fontSize = 10.sp, color = NeonGreen)
                }
            }
        }
        is UsbStatus.Loading -> PanelBox(Modifier.fillMaxWidth().padding(bottom = 6.dp)) {
            Text("Loading adapter/firmware… ${(st.progress * 100).toInt()}%  ${st.message}", color = NeonCyan, fontSize = 12.sp)
            Spacer(Modifier.height(4.dp))
            LinearProgressIndicator(progress = { st.progress.coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth(), color = NeonGreen)
        }
        is UsbStatus.Failed -> BannerCard("✗ Load failed", NeonRed, st.message, "Retry", { vm.retry() })
        is UsbStatus.PermissionRequired -> BannerCard("USB permission required", NeonAmber, st.device.label, "Grant permission", { vm.requestPermission() })
        is UsbStatus.NoDevice -> {}
    }
}

@Composable
private fun BannerCard(title: String, color: Color, detail: String, action: String, onAction: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(bottom = 6.dp).background(Color(0xFF231A12), RoundedCornerShape(6.dp))
            .border(1.dp, color.copy(alpha = 0.5f), RoundedCornerShape(6.dp)).padding(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = color, fontWeight = FontWeight.Bold, fontSize = 12.sp)
            if (detail.isNotBlank()) Text(detail, color = TextDim, fontSize = 10.sp)
        }
        Spacer(Modifier.width(8.dp))
        OutlinedButton(onClick = onAction, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)) {
            Text(action, fontSize = 11.sp, color = NeonGreen)
        }
    }
}

@Composable
fun DeviceScreen(vm: WifiViewModel, ui: AppUiState) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(14.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Channel", color = NeonGreen, fontSize = 22.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
                Text("USB Wi-Fi auditor — RTL8811AU/8821AU · RTL8821CU · RTL8188CUS/8192CU · AR9271 · MT7601U", color = TextDim, fontSize = 11.sp)
            }
            TextButton(onClick = { vm.openVault() }, contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp), modifier = Modifier.height(32.dp)) {
                Text("VAULT", color = NeonAmber, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
        }
        Spacer(Modifier.height(12.dp))
        when (val st = ui.usb) {
            is UsbStatus.NoDevice -> PanelBox(Modifier.fillMaxWidth()) {
                Text("Waiting for USB adapter…", color = NeonCyan, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                Spacer(Modifier.height(4.dp))
                Text("Plug a supported USB Wi-Fi adapter into the Android device (OTG required). It will request USB permission and load firmware automatically.", color = TextDim, fontSize = 12.sp)
                Spacer(Modifier.height(8.dp))
                OutlinedButton(onClick = { vm.retry() }) { Text("Refresh / Retry", color = NeonGreen) }
            }
            is UsbStatus.PermissionRequired -> PanelBox(Modifier.fillMaxWidth()) {
                Text("USB permission required", color = NeonAmber, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                Text("${st.device.label}  (${st.device.vidPid})", color = TextDim, fontSize = 12.sp)
                Spacer(Modifier.height(8.dp))
                Button(onClick = { vm.requestPermission() }) { Text("Grant USB permission") }
            }
            is UsbStatus.Loading -> PanelBox(Modifier.fillMaxWidth()) {
                Text("Loading adapter / firmware", color = NeonCyan, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                Spacer(Modifier.height(6.dp))
                Text("${st.device.label} (${st.device.vidPid})", color = TextDim, fontSize = 12.sp)
                Spacer(Modifier.height(8.dp))
                LinearProgressIndicator(progress = { st.progress.coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth(), color = NeonGreen)
                Spacer(Modifier.height(4.dp))
                Text("${(st.progress * 100).toInt()}%  ${st.message}", color = NeonCyan, fontSize = 12.sp)
            }
            is UsbStatus.Failed -> PanelBox(Modifier.fillMaxWidth()) {
                Text("✗ Adapter load failed", color = NeonRed, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                st.device?.let { Text("${it.label} (${it.vidPid})", color = TextDim, fontSize = 12.sp) }
                Text(st.message, color = NeonRed, fontSize = 12.sp)
                Spacer(Modifier.height(8.dp))
                Button(onClick = { vm.retry() }) { Text("Retry") }
            }
            is UsbStatus.Disconnected -> PanelBox(Modifier.fillMaxWidth()) {
                Text("⚠ USB adapter disconnected", color = NeonAmber, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                Text(st.reason, color = TextDim, fontSize = 12.sp)
                st.device?.let { Text("Previous device: ${it.label} (${it.vidPid})", color = TextDim, fontSize = 12.sp) }
                Spacer(Modifier.height(4.dp))
                Text("Reconnecting (${st.attempt}/${st.maxAttempts})${if (st.permissionDenied) " · permission denied" else ""}${if (st.autoRetryExhausted) " · auto-reconnect stopped" else ""}", color = NeonAmber, fontSize = 11.sp)
                Text("Re-insert the adapter to reload firmware and resume scanning.", color = TextDim, fontSize = 11.sp)
                Spacer(Modifier.height(8.dp))
                Row {
                    OutlinedButton(onClick = { vm.manualReconnect() }) { Text("Reconnect now", color = NeonGreen) }
                    if (!st.autoRetryExhausted && !st.permissionDenied) {
                        Spacer(Modifier.width(6.dp))
                        OutlinedButton(onClick = { vm.stopRecovery() }) { Text("Stop retry", color = NeonAmber) }
                    }
                }
            }
            is UsbStatus.Scanning -> {}
        }
        Spacer(Modifier.height(12.dp))
        Text("Connected supported adapters (${ui.attached.size})", color = NeonCyan, fontWeight = FontWeight.Bold, fontSize = 12.sp)
        Spacer(Modifier.height(4.dp))
        if (ui.attached.isEmpty()) {
            Text("No supported USB adapter detected", color = TextDim, fontSize = 11.sp)
        } else {
            ui.attached.forEach { d ->
                val active = ui.activeDeviceKey == d.deviceKey
                Row(Modifier.fillMaxWidth().padding(vertical = 3.dp).background(PanelDark, RoundedCornerShape(8.dp))
                    .border(1.dp, if (active) NeonGreen else Color(0xFF22302C), RoundedCornerShape(8.dp)).padding(8.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    val card = ui.cards.firstOrNull { it.key == d.deviceKey }
                    Column(Modifier.weight(1f)) {
                        Text(d.label + if (active) " · ACTIVE" else "", color = if (active) NeonGreen else Color(0xFFD9E8E2), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        Text("MAC ${card?.mac ?: "?"} · USB ${d.vidPid} · ${d.usbName}", color = TextDim, fontSize = 10.sp)
                    }
                    if (card != null) {
                        OutlinedButton(onClick = { vm.selectTxCard(d.deviceKey) },
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)) {
                            Text(if (card.isTx) "TX✓" else "Set TX", fontSize = 10.sp, color = if (card.isTx) NeonGreen else NeonCyan)
                        }
                    } else {
                        OutlinedButton(onClick = { vm.addScanCard(d.deviceKey) },
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)) {
                            Text("Add to scan", fontSize = 10.sp, color = NeonCyan)
                        }
                    }
                    if (!active) {
                        Spacer(Modifier.width(4.dp))
                        OutlinedButton(onClick = { vm.selectDevice(d.deviceKey) }, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)) {
                            Text("Use", fontSize = 11.sp, color = NeonGreen)
                        }
                    }
                }
            }
        }
        if (ui.cards.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Text("Scan cards (${ui.cards.size}) · TX card: ${ui.cards.firstOrNull { it.isTx }?.label ?: "-"}", color = NeonCyan, fontWeight = FontWeight.Bold, fontSize = 12.sp)
            ui.cards.forEach { c ->
                Text("${if (c.isTx) "TX " else ""}${c.label} · ${c.mac ?: "?"} · ch ${c.currentChannel ?: "-"} · plan ${c.scanChannels.joinToString(",")}",
                    color = if (c.isTx) NeonGreen else TextDim, fontSize = 10.sp)
            }
        }
        Spacer(Modifier.height(12.dp))
        Text("LOG", color = NeonCyan, fontWeight = FontWeight.Bold, fontSize = 12.sp)
        Spacer(Modifier.height(4.dp))
        PanelBox(Modifier.fillMaxWidth().height(220.dp)) {
            if (ui.logs.isEmpty()) Text("No logs yet", color = TextDim, fontSize = 11.sp)
            else LogPanel(ui.logs, Modifier.fillMaxSize())
        }
    }
}

@Composable
fun ScannerScreen(vm: WifiViewModel, ui: AppUiState) {
    val st = ui.usb as? UsbStatus.Scanning
    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().background(PanelDark).padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Channel", color = NeonGreen, fontSize = 15.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
                    Spacer(Modifier.width(8.dp))
                    val ch = ui.currentChannel
                    Text(if (ch != null) "%2d".format(ch) else "--", color = NeonCyan, fontSize = 16.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
                }
                Text(
                    st?.device?.chip?.label ?: "USB Wi-Fi auditor",
                    color = TextDim, fontSize = 9.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis
                )
            }
            var showDevices by remember { mutableStateOf(false) }
            TextButton(onClick = { vm.openVault() }, contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp), modifier = Modifier.height(30.dp)) {
                Text("VAULT", color = NeonAmber, fontSize = 10.sp, fontWeight = FontWeight.Bold)
            }
            TextButton(onClick = { showDevices = true }, contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp), modifier = Modifier.height(30.dp)) {
                Text("DEV (${ui.attached.size})", color = NeonCyan, fontSize = 10.sp, fontWeight = FontWeight.Bold)
            }
            if (showDevices) DevicePickerDialog(ui, vm) { showDevices = false }
        }
        Column(Modifier.padding(horizontal = 8.dp)) { UsbBanner(ui, vm) }
        FilterBar(vm, ui)
        val rows = remember(ui.rows, vm.filter, ui.settings) { vm.filteredRows(ui.rows, ui.settings) }
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp)) {
            Text("${rows.size} / ${ui.rows.size} APs", color = TextDim, fontSize = 10.sp, modifier = Modifier.weight(1f))
            Text("tap an AP to focus", color = TextDim, fontSize = 10.sp)
        }
        if (rows.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(if (ui.rows.isEmpty()) "Scanning… waiting for beacons" else "No APs match the current filter", color = TextDim, fontSize = 12.sp)
            }
        } else {
            LazyColumn(Modifier.fillMaxSize().padding(horizontal = 6.dp)) {
                items(rows, key = { it.bssid }) { row -> ApRow(row) { vm.openAp(row.bssid) } }
            }
        }
    }
}

@Composable
private fun ApRow(row: ApRowView, onClick: () -> Unit) {
    val alpha = if (row.stale) 0.45f else 1f
    Column(
        Modifier.fillMaxWidth().padding(vertical = 2.dp).background(PanelDark, RoundedCornerShape(6.dp))
            .border(1.dp, Color(0xFF1F2C28), RoundedCornerShape(6.dp)).clickable(onClick = onClick).padding(8.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val name = when {
                        row.ssid != null -> row.ssid
                        row.guessId != null -> "${row.guessId}?"
                        else -> "<Hidden>"
                    }
                    Text(name, color = Color(0xFFE6FFF5).copy(alpha = alpha), fontWeight = FontWeight.Bold, fontSize = 14.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    if (row.wps) BadgeText("WPS${row.wpsVersion ?: ""}${if (row.wpsLocked) "🔒" else ""}", NeonAmber)
                    if (row.hasHandshake) BadgeText("HS", NeonGreen)
                    if (row.hasPmkid) BadgeText("PMK", NeonGreen)
                    if (row.hasSae) BadgeText("SAE", NeonGreen)
                }
                Text("${row.bssid} · ch ${row.channel} · ${row.frequency} MHz · ${row.band}",
                    color = TextDim.copy(alpha = alpha), fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(encLabel(row), color = encColor(row.encryptionType).copy(alpha = alpha), fontSize = 10.5.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    if (row.chipset != null) BadgeText(row.chipset, NeonCyan)
                    if (row.identity.isNotBlank()) Text(" ${row.identity}", color = TextDim.copy(alpha = alpha), fontSize = 10.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Spacer(Modifier.width(6.dp))
            Column(horizontalAlignment = Alignment.End) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("${row.signal} dBm", color = signalColor(row.signal).copy(alpha = alpha), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.width(4.dp))
                    SignalBars(row.signal, big = false)
                }
                Text("BCN ${row.beacons} (${fmtRate(row.beaconRate)}/s)", color = TextDim.copy(alpha = alpha), fontSize = 9.5.sp)
                Text("CLI ${row.clients}", color = if (row.clients > 0) NeonCyan.copy(alpha = alpha) else TextDim.copy(alpha = alpha), fontSize = 9.5.sp)
            }
        }
    }
}

@Composable
private fun BadgeText(text: String, color: Color) {
    Text(text, color = color, fontSize = 9.sp, fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(start = 4.dp).background(color.copy(alpha = 0.12f), RoundedCornerShape(3.dp)).padding(horizontal = 3.dp, vertical = 1.dp))
}

private fun encLabel(row: ApRowView): String {
    val base = if (row.encryption.isBlank() || row.encryption == "Unknown") row.encryptionType.label else row.encryption
    return if (row.akms.isNotEmpty()) "$base (${row.akms.joinToString("/")})" else base
}

private fun encColor(t: EncryptionType): Color = when (t) {
    EncryptionType.OPEN -> TextDim
    EncryptionType.WEP -> NeonAmber
    EncryptionType.WPA3, EncryptionType.WPA3_TRANSITION -> NeonCyan
    else -> NeonGreen
}

private fun signalColor(signal: Int): Color = when {
    signal >= -55 -> NeonGreen
    signal >= -70 -> NeonCyan
    signal >= -82 -> NeonAmber
    else -> NeonRed
}

private fun fmtRate(v: Double): String = if (v >= 10) "%.0f".format(Locale.US, v) else "%.1f".format(Locale.US, v)

@Composable
private fun FilterBar(vm: WifiViewModel, ui: AppUiState) {
    val f = vm.filter
    val settings = ui.settings
    val channels = remember(ui.rows) { ui.rows.map { it.channel }.distinct().sortedBy { channelFrequency(it) } }
    var showChFilter by remember { mutableStateOf(false) }
    var showPlan by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp)) {
        // Row 1: search + sort
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = f.text, onValueChange = { vm.updateFilter(f.copy(text = it)) },
                placeholder = { Text("filter ssid / bssid / nickname…", fontSize = 11.sp, color = TextDim) },
                singleLine = true, modifier = Modifier.weight(1f),
                textStyle = LocalTextStyle.current.copy(fontSize = 12.sp, fontFamily = FontFamily.Monospace)
            )
            Spacer(Modifier.width(4.dp))
            SortDropdown(f) { vm.updateFilter(it) }
        }
        // Row 2: observation filters
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
            FilterDropdown("Enc: ${f.encryption.label}", EncryptionFilter.values().map { it to it.label }) { vm.updateFilter(f.copy(encryption = it)) }
            FilterDropdown("Band: ${f.band.label}", BandFilter.values().map { it to it.label }) { vm.updateFilter(f.copy(band = it)) }
            OutlinedButton(onClick = { showChFilter = true }, contentPadding = PaddingValues(horizontal = 9.dp, vertical = 2.dp),
                modifier = Modifier.padding(end = 4.dp).height(34.dp)) {
                val label = if (f.channels.isEmpty()) "Ch: All" else "Ch: " + f.channels.sorted().joinToString(",")
                Text(label, fontSize = 10.5.sp, color = NeonGreen, maxLines = 1)
            }
            if (showChFilter) {
                MultiCheckDialog(
                    title = "Filter channels (observe)",
                    options = channels,
                    selected = f.channels,
                    optionLabel = { ch -> "ch $ch · ${channelFrequency(ch)} MHz · ${ui.rows.count { it.channel == ch }} AP" },
                    onToggle = { vm.toggleChannelFilter(it) },
                    onClear = { vm.updateFilter(f.copy(channels = emptySet())) },
                    onDismiss = { showChFilter = false }
                )
            }
            FilterDropdown(
                label = f.minSignal?.let { "PWR > $it" } ?: "PWR: All",
                options = listOf<Pair<Int?, String>>(null to "All") + listOf(-90 to "> -90 dBm", -80 to "> -80 dBm", -70 to "> -70 dBm")
            ) { vm.updateFilter(f.copy(minSignal = it)) }
            if (f.isActive) TextButton(onClick = { vm.updateFilter(ScanFilterState()) }, modifier = Modifier.height(34.dp)) {
                Text("Clear", color = NeonAmber, fontSize = 11.sp)
            }
        }
        // Row 3: scan operations
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(onClick = { vm.togglePause() }, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                modifier = Modifier.padding(end = 4.dp).height(34.dp)) {
                Text(if (settings.paused) "▶ Resume" else "⏸ Pause", fontSize = 10.5.sp, color = if (settings.paused) NeonAmber else NeonGreen)
            }
            OutlinedButton(onClick = { vm.toggleDfs() }, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                modifier = Modifier.padding(end = 4.dp).height(34.dp)) {
                Text(if (settings.dfsEnabled) "DFS ON" else "DFS OFF", fontSize = 10.5.sp, color = if (settings.dfsEnabled) NeonGreen else TextDim)
            }
            FilterDropdown("Dwell ${settings.dwellMs}ms", listOf(150L to "150 ms", 280L to "280 ms", 500L to "500 ms", 1000L to "1000 ms")) { vm.setDwell(it) }
            OutlinedButton(onClick = { showPlan = true }, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                modifier = Modifier.padding(end = 4.dp).height(34.dp)) {
                Text("Plan ${ui.channels.size}/${ui.supportedChannels.size}", fontSize = 10.5.sp, color = NeonCyan)
            }
            if (showPlan) {
                val disabled = settings.disabledChannels
                MultiCheckDialog(
                    title = "Scan channel plan (checked = scan)",
                    options = ui.supportedChannels.sortedBy { it },
                    selected = ui.supportedChannels.filter { it !in disabled && (settings.dfsEnabled || it !in CHANNELS_DFS) }.toSet(),
                    optionLabel = { ch -> "ch $ch · ${channelFrequency(ch)} MHz" + if (ch in CHANNELS_DFS) " · DFS" else "" },
                    onToggle = { vm.toggleScanChannel(it) },
                    onClear = { vm.setAllScanChannels(false, ui.supportedChannels) },
                    onDismiss = { showPlan = false },
                    extraLabel = "Enable all",
                    onExtra = { vm.setAllScanChannels(true, ui.supportedChannels) }
                )
            }
            OutlinedButton(onClick = { vm.toggleHideSilenced() }, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                modifier = Modifier.padding(end = 4.dp).height(34.dp)) {
                Text(if (settings.hideSilenced) "HideSil ON" else "HideSil OFF", fontSize = 10.5.sp, color = if (settings.hideSilenced) NeonGreen else TextDim)
            }
            OutlinedButton(onClick = { vm.clearLogs() }, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                modifier = Modifier.height(34.dp)) { Text("Clear LOG", fontSize = 10.5.sp, color = NeonAmber) }
        }
    }
}

@Composable
private fun SortDropdown(f: ScanFilterState, onUpdate: (ScanFilterState) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { expanded = true }, contentPadding = PaddingValues(horizontal = 9.dp, vertical = 2.dp),
            modifier = Modifier.height(36.dp)) {
            Text("Sort: ${f.sortBy.label} ${if (f.ascending) "↑" else "↓"}", fontSize = 10.5.sp, color = NeonGreen, maxLines = 1)
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            SortColumn.values().forEach { col ->
                DropdownMenuItem(
                    text = { Text(col.label + if (col == f.sortBy) " ${if (f.ascending) "↑" else "↓"}" else "", fontSize = 12.sp, fontFamily = FontFamily.Monospace) },
                    onClick = { expanded = false; onUpdate(f.copy(sortBy = col)) }
                )
            }
            HorizontalDivider()
            DropdownMenuItem(
                text = { Text(if (f.ascending) "↓ Change to descending" else "↑ Change to ascending", fontSize = 12.sp) },
                onClick = { expanded = false; onUpdate(f.copy(ascending = !f.ascending)) }
            )
        }
    }
}

@Composable
private fun <T> MultiCheckDialog(
    title: String, options: List<T>, selected: Set<T>, optionLabel: (T) -> String,
    onToggle: (T) -> Unit, onClear: () -> Unit, onDismiss: () -> Unit,
    extraLabel: String? = null, onExtra: (() -> Unit)? = null
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            Row {
                TextButton(onClick = onClear) { Text("Clear", color = NeonAmber) }
                if (extraLabel != null && onExtra != null) TextButton(onClick = onExtra) { Text(extraLabel, color = NeonCyan) }
                TextButton(onClick = onDismiss) { Text("OK", color = NeonGreen) }
            }
        },
        title = { Text(title, color = NeonGreen, fontFamily = FontFamily.Monospace, fontSize = 14.sp) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (options.isEmpty()) Text("（No data yet）", color = TextDim, fontSize = 11.sp)
                options.forEach { ch ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = ch in selected, onCheckedChange = { onToggle(ch) })
                        Text(optionLabel(ch), color = Color(0xFFD9E8E2), fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                    }
                }
            }
        }
    )
}

@Composable
private fun <T> FilterDropdown(label: String, options: List<Pair<T, String>>, onSelect: (T) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { expanded = true }, contentPadding = PaddingValues(horizontal = 9.dp, vertical = 2.dp),
            modifier = Modifier.padding(end = 4.dp).height(34.dp)) { Text(label, fontSize = 10.5.sp, color = NeonGreen, maxLines = 1) }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            options.forEach { (value, text) ->
                DropdownMenuItem(text = { Text(text, fontSize = 12.sp, fontFamily = FontFamily.Monospace) },
                    onClick = { expanded = false; onSelect(value) })
            }
        }
    }
}

@Composable
fun FocusScreen(vm: WifiViewModel, ui: AppUiState, bssid: String) {
    BackHandler { vm.closeFocus() }
    val detail: ApDetailView? = ui.detail
    val row: ApRowView = detail?.row ?: ui.rows.firstOrNull { it.bssid == bssid } ?: return
    var showNicknameDialog by remember { mutableStateOf(false) }
    var detailClient by remember { mutableStateOf<ClientView?>(null) }
    var logOpen by remember { mutableStateOf(false) }
    val ctx = LocalContext.current
    val gPmkid = vm.pmkidGate(bssid)
    val gSae = vm.saeGate(bssid)
    val gDeauth = vm.deauthGate(bssid)
    val gDeauthAll = vm.deauthAllGate(bssid)
    val gWps = vm.wpsGate(bssid)
    val gWep = vm.wepGate(bssid)
    val gDecloak = vm.decloakGate(bssid)
    val gEvilTwin = vm.evilTwinGate(bssid)
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= 600.dp
        val drawerWidth = if (maxWidth > 400.dp) 380.dp else maxWidth * 0.9f
        val drawerOffset by animateDpAsState(
            targetValue = if (logOpen) 0.dp else drawerWidth + 20.dp,
            animationSpec = tween(200), label = "logDrawer"
        )
        Row(Modifier.fillMaxSize()) {
            Column(Modifier.weight(1f).fillMaxHeight().padding(horizontal = 8.dp, vertical = 4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { vm.closeFocus() }, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = NeonCyan, modifier = Modifier.size(20.dp))
                    }
                    Column(Modifier.weight(1f)) {
                        val title = row.nickname?.let { "$it (${row.ssid ?: row.guessId?.let { g -> "$g?" } ?: "<Hidden>"})" }
                            ?: (row.ssid ?: row.guessId?.let { "$it?" } ?: "<Hidden>")
                        Text(title, color = Color(0xFFE6FFF5),
                            fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(row.bssid + " · " + (row.vendor ?: "vendor ?"), color = TextDim, fontSize = 10.sp)
                    }
                    IconButton(onClick = { showNicknameDialog = true }, modifier = Modifier.size(32.dp)) {
                        Text("✎", color = NeonCyan, fontSize = 15.sp)
                    }
                    TextButton(
                        onClick = {
                            val wasSilenced = row.silenced
                            vm.toggleSilence(bssid)
                            Toast.makeText(ctx, if (wasSilenced) "Silence removed" else "Silenced (hidden when HideSil is ON)", Toast.LENGTH_SHORT).show()
                        },
                        contentPadding = PaddingValues(horizontal = 4.dp), modifier = Modifier.height(30.dp)
                    ) {
                        Text(if (row.silenced) "Silenced" else "Silence", color = if (row.silenced) NeonAmber else TextDim, fontSize = 10.sp)
                    }
                    val scanning = ui.usb is UsbStatus.Scanning
                    Text(if (scanning) "LIVE" else "OFFLINE", color = if (scanning) NeonGreen else NeonAmber, fontSize = 10.sp,
                        fontWeight = FontWeight.Bold, modifier = Modifier.border(1.dp, if (scanning) NeonGreen else NeonAmber, RoundedCornerShape(4.dp)).padding(horizontal = 5.dp, vertical = 2.dp))
                    if (!wide) {
                        IconButton(onClick = { logOpen = true }, modifier = Modifier.size(34.dp)) {
                            Icon(Icons.AutoMirrored.Filled.Article, contentDescription = "Log", tint = NeonCyan, modifier = Modifier.size(21.dp))
                        }
                    }
                }
                UsbBanner(ui, vm)
                if (showNicknameDialog) {
                    var nick by remember { mutableStateOf(row.nickname ?: "") }
                    AlertDialog(
                        onDismissRequest = { showNicknameDialog = false },
                        confirmButton = { TextButton(onClick = { vm.setNickname(bssid, nick); showNicknameDialog = false }) { Text("Save", color = NeonGreen) } },
                        dismissButton = { TextButton(onClick = { showNicknameDialog = false }) { Text("Cancel", color = TextDim) } },
                        title = { Text("Nickname for ${row.bssid}", color = NeonGreen, fontSize = 13.sp, fontFamily = FontFamily.Monospace) },
                        text = { OutlinedTextField(value = nick, onValueChange = { nick = it }, singleLine = true,
                            placeholder = { Text("Custom name", color = TextDim, fontSize = 12.sp) }) }
                    )
                }
                detailClient?.let { c ->
                    AlertDialog(
                        onDismissRequest = { detailClient = null },
                        confirmButton = { TextButton(onClick = { detailClient = null }) { Text("Close", color = NeonCyan) } },
                        title = { Text("Station ${c.mac}", color = NeonGreen, fontSize = 13.sp, fontFamily = FontFamily.Monospace) },
                        text = {
                            Column {
                                val fp = li.power.app.wifitandroid.id.FingerprintDb.fingerprint(c.mac)
                                Text("Vendor: ${c.vendor ?: "Unknown"}", color = Color(0xFFD9E8E2), fontSize = 11.sp)
                                Text("Fingerprint: ${fp?.let { it.emoji + " " + it.label } ?: "Unknown"}", color = Color(0xFFD9E8E2), fontSize = 11.sp)
                                Text("BSSID: ${c.bssid ?: "-"}", color = Color(0xFFD9E8E2), fontSize = 11.sp)
                                Text("Signal: ${c.signal} dBm", color = signalColor(c.signal), fontSize = 11.sp)
                                Text("Packets: ${c.packets}", color = Color(0xFFD9E8E2), fontSize = 11.sp)
                                Text("AKM selected: ${c.akmSelected ?: "unknown"}", color = Color(0xFFD9E8E2), fontSize = 11.sp)
                                val age = maxOf(0L, (System.currentTimeMillis() / 1000.0 - c.lastSeen).toLong())
                                Text("Last seen: ${age}s ago", color = Color(0xFFD9E8E2), fontSize = 11.sp)
                            }
                        }
                    )
                }
                PanelBox(Modifier.fillMaxWidth().weight(0.42f)) {
                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column {
                                Text("${row.signal} dBm", color = signalColor(row.signal), fontSize = 26.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
                                SignalBars(row.signal, big = true)
                            }
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                SignalSparkline(ui.signalHistory, Modifier.fillMaxWidth().height(46.dp))
                                Text("signal history (last ${ui.signalHistory.size})", color = TextDim, fontSize = 9.sp)
                            }
                        }
                        Spacer(Modifier.height(4.dp))
                        Text("CH ${row.channel} · ${row.frequency} MHz · ${row.band} · ${row.chipset ?: "chipset ?"} · ${if (row.pmfPosture == "required") "PMF req" else if (row.pmfPosture == "optional") "PMF cap" else "PMF off"}${detail?.channelSwitch?.let { " · CSA→ch ${it.newChannel} ×${it.count}" } ?: ""}",
                            color = NeonCyan, fontSize = 10.5.sp)
                        detail?.signalByCard?.takeIf { it.size > 1 }?.let { byCard ->
                            Text("RSSI/card: " + byCard.entries.joinToString("  ") { "${it.key.take(8)}:${it.value}dBm" }, color = TextDim, fontSize = 9.5.sp)
                        }
                        Text(encLabel(row), color = encColor(row.encryptionType), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        if (detail != null) {
                            val id = listOfNotNull(detail.wpsManufacturer, detail.wpsModelName, detail.wpsDeviceName).joinToString(" ")
                            if (id.isNotBlank() || row.wps) Text("WPS ${row.wpsVersion ?: ""}${if (row.wpsLocked) " locked" else ""} · $id", color = NeonAmber, fontSize = 10.sp)
                            if (detail.handshakes.isNotEmpty() || row.hasPmkid) {
                                Text("Capture: ${if (row.hasHandshake) "HS✓ " else ""}${if (row.hasPmkid) "PMKID✓ " else ""}${detail.handshakes.joinToString(" ") { "${it.messages}${if (it.pmkid != null) "(PMKID)" else ""}" }}",
                                    color = NeonGreen, fontSize = 10.sp)
                            }
                            if (detail.saeCommits.isNotEmpty()) Text("SAE commits: ${detail.saeCommits.size} (${detail.saeCommits.first().scalarHex.take(12)}…)", color = NeonGreen, fontSize = 10.sp)
                        }
                        Spacer(Modifier.height(4.dp))
                        Row(Modifier.fillMaxWidth()) {
                            StatCell("Beacons", "${ui.counters.beacon} (${fmtRate(ui.rates.beacon)}/s)", Modifier.weight(1f))
                            StatCell("Data", "${ui.counters.data} (${fmtRate(ui.rates.data)}/s)", Modifier.weight(1f))
                            StatCell("EAPOL", "${ui.counters.eapol} (${fmtRate(ui.rates.eapol)}/s)", Modifier.weight(1f))
                        }
                        Row(Modifier.fillMaxWidth()) {
                            StatCell("Deauth", "${ui.counters.deauth} (${fmtRate(ui.rates.deauth)}/s)", Modifier.weight(1f))
                            StatCell("Inject", "${ui.counters.inject} (${fmtRate(ui.rates.inject)}/s)", Modifier.weight(1f))
                            StatCell("Clients", "${ui.clients.size}", Modifier.weight(1f))
                        }
                        Row(Modifier.fillMaxWidth()) {
                            StatCell("WEP IV", "${ui.counters.wepIv} (${fmtRate(ui.rates.wepIv)}/s)", Modifier.weight(1f))
                            StatCell("Probed SSIDs", "${ui.probedSsids.size}", Modifier.weight(1f))
                            StatCell("Hidden len", "${detail?.hiddenSsidLen ?: "-"}", Modifier.weight(1f))
                        }
                        Spacer(Modifier.height(3.dp))
                        PacketRateBars(ui.rates)
                        val age = maxOf(0L, (System.currentTimeMillis() / 1000.0 - row.lastSeen).toLong())
                        Text("last seen ${age}s ago · beacon rate ${fmtRate(row.beaconRate)}/s · beacons ${row.beacons}", color = TextDim, fontSize = 9.5.sp)
                    }
                }
                Spacer(Modifier.height(6.dp))
                PanelBox(Modifier.fillMaxWidth().weight(0.58f)) {
                    Column(Modifier.fillMaxSize()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            val camp = ui.campaign
                            Text(
                                if (camp.running) "${camp.label}" else if (ui.usb is UsbStatus.Scanning) "● Ready · ch ${ui.currentChannel ?: "-"}" else "● USB not ready",
                                color = if (camp.running) NeonAmber else NeonCyan, fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f)
                            )
                            if (camp.running) TextButton(onClick = { vm.stopCampaign() }, contentPadding = PaddingValues(horizontal = 6.dp)) {
                                Text("Stop", color = NeonRed, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
                            val scanning = ui.usb is UsbStatus.Scanning
                            val camp = ui.campaign
                            val canAct = scanning && !camp.running
                            if (gPmkid.ok) {
                                Button(onClick = { vm.startPmkid() }, enabled = canAct,
                                    contentPadding = PaddingValues(horizontal = 10.dp), modifier = Modifier.padding(end = 4.dp).height(36.dp)) {
                                    Text(if (camp.running && camp.name == "pmkid") "PMKID…" else "PMKID", fontSize = 11.sp)
                                }
                            }
                            if (gSae.ok) {
                                Button(onClick = { vm.startSae() }, enabled = canAct,
                                    contentPadding = PaddingValues(horizontal = 10.dp), modifier = Modifier.padding(end = 4.dp).height(36.dp)) {
                                    Text(if (camp.running && camp.name == "sae") "SAE…" else "SAEnguine", fontSize = 11.sp)
                                }
                            }
                            val deauthRunning = camp.running && camp.name == "deauth"
                            if (gDeauth.ok) {
                                OutlinedButton(onClick = { vm.toggleAutoDeauth() }, enabled = deauthRunning || canAct,
                                    contentPadding = PaddingValues(horizontal = 10.dp), modifier = Modifier.padding(end = 4.dp).height(36.dp),
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = NeonAmber)) {
                                    Text(if (deauthRunning) "Stop Deauth" else "Deauth", fontSize = 11.sp)
                                }
                            }
                            if (gDeauthAll.ok) {
                                OutlinedButton(onClick = { vm.deauthBroadcast() }, enabled = canAct,
                                    contentPadding = PaddingValues(horizontal = 10.dp), modifier = Modifier.padding(end = 4.dp).height(36.dp),
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = NeonRed)) {
                                    Text("Deauth All", fontSize = 11.sp)
                                }
                            }
                            if (gWps.ok) {
                                OutlinedButton(onClick = { vm.startWpsM1() }, enabled = canAct,
                                    contentPadding = PaddingValues(horizontal = 10.dp), modifier = Modifier.padding(end = 4.dp).height(36.dp),
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = NeonCyan)) { Text("WPS M1", fontSize = 11.sp) }
                                OutlinedButton(onClick = { vm.startWpsPbc() }, enabled = canAct,
                                    contentPadding = PaddingValues(horizontal = 10.dp), modifier = Modifier.padding(end = 4.dp).height(36.dp),
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = NeonCyan)) { Text("WPS PBC", fontSize = 11.sp) }
                                OutlinedButton(onClick = { vm.startWpsPin() }, enabled = canAct,
                                    contentPadding = PaddingValues(horizontal = 10.dp), modifier = Modifier.padding(end = 4.dp).height(36.dp),
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = NeonCyan)) { Text("WPS PIN", fontSize = 11.sp) }
                                OutlinedButton(onClick = { vm.startWpsPixie() }, enabled = canAct,
                                    contentPadding = PaddingValues(horizontal = 10.dp), modifier = Modifier.padding(end = 4.dp).height(36.dp),
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = NeonCyan)) { Text("PixieDust", fontSize = 11.sp) }
                            }
                            if (gWep.ok) {
                                OutlinedButton(onClick = { vm.startWepFakeAuth() }, enabled = canAct,
                                    contentPadding = PaddingValues(horizontal = 10.dp), modifier = Modifier.padding(end = 4.dp).height(36.dp),
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = NeonAmber)) { Text("WEP FakeAuth", fontSize = 11.sp) }
                                OutlinedButton(onClick = { vm.startWepArpReplay() }, enabled = canAct,
                                    contentPadding = PaddingValues(horizontal = 10.dp), modifier = Modifier.padding(end = 4.dp).height(36.dp),
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = NeonAmber)) { Text("WEP ARP Replay", fontSize = 11.sp) }
                                OutlinedButton(onClick = { vm.startWepChopChop() }, enabled = canAct,
                                    contentPadding = PaddingValues(horizontal = 10.dp), modifier = Modifier.padding(end = 4.dp).height(36.dp),
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = NeonAmber)) { Text("ChopChop", fontSize = 11.sp) }
                                OutlinedButton(onClick = { vm.startWepCrack() }, enabled = canAct,
                                    contentPadding = PaddingValues(horizontal = 10.dp), modifier = Modifier.padding(end = 4.dp).height(36.dp),
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = NeonAmber)) { Text("Crack WEP", fontSize = 11.sp) }
                            }
                            if (gDecloak.ok) {
                                OutlinedButton(onClick = { vm.startDecloak() }, enabled = canAct,
                                    contentPadding = PaddingValues(horizontal = 10.dp), modifier = Modifier.padding(end = 4.dp).height(36.dp),
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = NeonCyan)) { Text("Decloak", fontSize = 11.sp) }
                            }
                            if (gEvilTwin.ok) {
                                OutlinedButton(onClick = { vm.startEvilTwin() }, enabled = canAct,
                                    contentPadding = PaddingValues(horizontal = 10.dp), modifier = Modifier.height(36.dp),
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = NeonRed)) { Text("EvilTwin", fontSize = 11.sp) }
                            }
                        }
                        val anyAction = gPmkid.ok || gSae.ok || gDeauth.ok || gDeauthAll.ok || gWps.ok || gWep.ok || gDecloak.ok || gEvilTwin.ok
                        if (!anyAction) Text("No attack tools available for this AP", color = TextDim, fontSize = 10.sp)
                        ui.lastEvent?.let { ev ->
                            val color = when {
                                ev.startsWith("✓") -> NeonGreen
                                ev.startsWith("✗") || ev.startsWith("⚠") -> NeonRed
                                else -> NeonCyan
                            }
                            Text(ev, color = color, fontSize = 10.5.sp, fontWeight = FontWeight.Bold,
                                maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 3.dp))
                        }
                        Spacer(Modifier.height(4.dp))
                        Text("CONNECTED STATIONS (${ui.clients.size})", color = NeonCyan, fontSize = 10.5.sp, fontWeight = FontWeight.Bold)
                        if (ui.clients.isEmpty()) {
                            Text("No connected stations observed yet (waiting for data/association frames)", color = TextDim, fontSize = 10.sp, modifier = Modifier.padding(top = 2.dp))
                            Spacer(Modifier.weight(1f))
                        } else {
                            LazyColumn(Modifier.fillMaxWidth().weight(1f).padding(top = 2.dp)) {
                                items(ui.clients, key = { it.mac }) { c ->
                                    ClientRow(c, ui.usb is UsbStatus.Scanning && !ui.campaign.running, onClick = { detailClient = c }) { vm.deauthClient(c.mac) }
                                }
                            }
                        }
                    }
                }
            }
            if (wide) {
                LogSidePanel(vm, ui, Modifier.width(300.dp).fillMaxHeight().padding(top = 4.dp, end = 8.dp, bottom = 4.dp))
            }
        }
        if (!wide && logOpen) {
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f)).clickable { logOpen = false })
        }
        if (!wide) {
            LogSidePanel(
                vm, ui,
                Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(drawerWidth).padding(vertical = 4.dp).offset(x = drawerOffset),
                onClose = { logOpen = false }
            )
        }
    }
}

@Composable
private fun LogSidePanel(vm: WifiViewModel, ui: AppUiState, modifier: Modifier = Modifier, onClose: (() -> Unit)? = null) {
    val ctx = LocalContext.current
    val interaction = remember { MutableInteractionSource() }
    Column(
        modifier.background(PanelDark, RoundedCornerShape(8.dp))
            .border(1.dp, Color(0xFF22302C), RoundedCornerShape(8.dp))
            .clickable(interactionSource = interaction, indication = null) { }
            .padding(6.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("LOG (${ui.logs.size})", color = NeonCyan, fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            TextButton(onClick = {
                try {
                    val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText("Channel log", vm.engine.logTextSnapshot()))
                    Toast.makeText(ctx, "LOG copied", Toast.LENGTH_SHORT).show()
                } catch (_: Exception) { }
            }, contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp), modifier = Modifier.height(28.dp)) {
                Text("Copy", color = NeonCyan, fontSize = 9.5.sp)
            }
            if (onClose != null) {
                IconButton(onClick = onClose, modifier = Modifier.size(30.dp)) {
                    Icon(Icons.Default.Close, contentDescription = "Close LOG", tint = NeonAmber, modifier = Modifier.size(18.dp))
                }
            }
        }
        Box(Modifier.fillMaxSize().padding(top = 2.dp)) {
            if (ui.logs.isEmpty()) Text("No logs yet", color = TextDim, fontSize = 11.sp)
            else LogPanel(ui.logs, Modifier.fillMaxSize())
        }
    }
}

@Composable
private fun StatCell(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier.padding(end = 4.dp)) {
        Text(label.uppercase(Locale.US), color = TextDim, fontSize = 8.5.sp)
        Text(value, color = Color(0xFFD9E8E2), fontSize = 10.5.sp, fontFamily = FontFamily.Monospace, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun PacketRateBars(rates: RateSample) {
    val items = listOf(
        Triple("BCN", rates.beacon, NeonGreen), Triple("DATA", rates.data, NeonCyan),
        Triple("EAPOL", rates.eapol, NeonAmber), Triple("DEAUTH", rates.deauth, NeonRed),
        Triple("INJ", rates.inject, Color(0xFFB388FF)), Triple("WEPIV", rates.wepIv, Color(0xFFFF8A65))
    )
    val peak = maxOf(1.0, items.maxOf { it.second })
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        items.forEach { (name, v, color) ->
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.height(18.dp).fillMaxWidth().padding(horizontal = 6.dp), contentAlignment = Alignment.BottomCenter) {
                    Box(Modifier.fillMaxWidth().height((2 + (v / peak * 16).toInt()).coerceAtMost(18).dp).background(color.copy(alpha = 0.65f), RoundedCornerShape(2.dp)))
                }
                Text(name, color = TextDim, fontSize = 7.5.sp)
            }
        }
    }
}

@Composable
private fun ClientRow(c: ClientView, enabled: Boolean, onClick: () -> Unit, onDeauth: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 1.dp).background(PanelDark2, RoundedCornerShape(4.dp))
        .clickable(onClick = onClick).padding(horizontal = 6.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(c.mac, color = Color(0xFFD9E8E2), fontSize = 10.5.sp, fontFamily = FontFamily.Monospace)
                if (c.vendor != null) Text(" · ${c.vendor}", color = NeonCyan, fontSize = 9.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            val age = maxOf(0L, (System.currentTimeMillis() / 1000.0 - c.lastSeen).toLong())
            Text("last seen ${age}s ago" + (c.bssid?.let { " · bssid $it" } ?: ""), color = TextDim, fontSize = 8.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text("${c.signal}dBm", color = signalColor(c.signal), fontSize = 9.5.sp)
        Spacer(Modifier.width(4.dp))
        Text("${c.packets}p", color = TextDim, fontSize = 9.5.sp)
        if (c.akmSelected != null) Text(" A${c.akmSelected}", color = TextDim, fontSize = 9.sp)
        Spacer(Modifier.width(4.dp))
        TextButton(onClick = onDeauth, enabled = enabled, contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)) {
            Text("✕", color = NeonRed, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun SignalBars(signal: Int, big: Boolean) {
    val level = when {
        signal >= -55 -> 4; signal >= -68 -> 3; signal >= -80 -> 2; signal >= -90 -> 1; else -> 0
    }
    val color = signalColor(signal)
    Row(verticalAlignment = Alignment.Bottom, modifier = Modifier.height(if (big) 22.dp else 14.dp)) {
        for (i in 1..4) {
            val h = (if (big) 5f else 3f) + i * (if (big) 4f else 2.5f)
            Box(Modifier.width(if (big) 5.dp else 3.dp).height(h.dp).padding(horizontal = 0.5.dp)
                .background(if (i <= level) color else Color(0xFF2A3A35), RoundedCornerShape(1.dp)))
            Spacer(Modifier.width(if (big) 2.dp else 1.dp))
        }
    }
}

@Composable
private fun SignalSparkline(history: List<Int>, modifier: Modifier = Modifier) {
    Canvas(modifier.background(Color(0xFF0D1513), RoundedCornerShape(4.dp))) {
        val w = size.width; val h = size.height
        drawLine(Color(0xFF22302C), Offset(0f, h / 2), Offset(w, h / 2), strokeWidth = 1f)
        if (history.size >= 2) {
            val path = Path()
            history.forEachIndexed { i, s ->
                val x = w * i / (history.size - 1).toFloat()
                val y = h - ((s.coerceIn(-100, -30) + 100f) / 70f) * h
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            drawPath(path, NeonGreen, style = Stroke(width = 2.2f))
        }
    }
}


@Composable
private fun DevicePickerDialog(ui: AppUiState, vm: WifiViewModel, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close", color = NeonCyan) } },
        title = { Text("Select USB adapter / TX card", color = NeonGreen, fontFamily = FontFamily.Monospace, fontSize = 15.sp) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (ui.cards.isNotEmpty()) {
                    Text("Active scan cards (${ui.cards.size})", color = NeonCyan, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    ui.cards.forEach { c ->
                        val attached = ui.attached.firstOrNull { it.deviceKey == c.key }
                        Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("${c.label} · ${c.mac ?: "?"}", color = if (c.isTx) NeonGreen else Color(0xFFD9E8E2), fontSize = 11.sp)
                                Text("MAC ${c.mac ?: "?"} · USB ${attached?.vidPid ?: "-"} · ${attached?.usbName ?: ""}", color = TextDim, fontSize = 9.sp)
                                Text("ch ${c.currentChannel ?: "-"} · plan ${c.scanChannels.joinToString(",")}", color = TextDim, fontSize = 9.sp)
                            }
                            OutlinedButton(onClick = { vm.selectTxCard(c.key) },
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)) {
                                Text(if (c.isTx) "TX✓" else "Set TX", fontSize = 10.sp, color = if (c.isTx) NeonGreen else NeonCyan)
                            }
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                }
                if (ui.attached.isEmpty()) Text("No supported adapters detected", color = TextDim, fontSize = 12.sp)
                ui.attached.forEach { d ->
                    val active = ui.activeDeviceKey == d.deviceKey
                    val card = ui.cards.firstOrNull { it.key == d.deviceKey }
                    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(d.label + (if (active) " · ACTIVE" else "") + (if (card?.isTx == true) " · TX" else ""),
                                color = if (active) NeonGreen else Color(0xFFD9E8E2), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            Text("MAC ${card?.mac ?: "?"} · USB ${d.vidPid} · ${d.usbName}", color = TextDim, fontSize = 10.sp)
                        }
                        if (card != null) {
                            OutlinedButton(onClick = { vm.selectTxCard(d.deviceKey) },
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)) {
                                Text(if (card.isTx) "TX✓" else "Set TX", fontSize = 10.sp, color = if (card.isTx) NeonGreen else NeonCyan)
                            }
                        } else {
                            OutlinedButton(onClick = { vm.addScanCard(d.deviceKey) },
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)) {
                                Text("Add to scan", fontSize = 10.sp, color = NeonCyan)
                            }
                        }
                        if (!active) {
                            OutlinedButton(onClick = { vm.selectDevice(d.deviceKey); onDismiss() },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)) {
                                Text("Use", fontSize = 11.sp, color = NeonGreen)
                            }
                        }
                    }
                }
            }
        }
    )
}

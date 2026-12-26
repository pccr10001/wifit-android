package li.power.app.wifitandroid.ui

import android.content.ClipData
import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import li.power.app.wifitandroid.core.AppUiState
import li.power.app.wifitandroid.persist.VaultCaptureItem

@Composable
fun VaultScreen(vm: WifiViewModel, ui: AppUiState) {
    BackHandler { vm.closeVault() }
    val vault by vm.engine.vaultUi.collectAsStateWithLifecycle()
    var kind by remember { mutableStateOf("WPA_PSK") }
    var ssid by remember { mutableStateOf("") }
    var bssid by remember { mutableStateOf("") }
    var value by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    val ctx = LocalContext.current
    var pendingSave by remember { mutableStateOf<VaultCaptureItem?>(null) }
    val saveLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("*/*")) { uri ->
        val item = pendingSave
        pendingSave = null
        if (uri != null && item != null) {
            val file = vm.engine.vaultFileFor(item)
            if (file == null) {
                Toast.makeText(ctx, "File not found: ${item.fileName}", Toast.LENGTH_SHORT).show()
            } else {
                try {
                    ctx.contentResolver.openOutputStream(uri)?.use { out ->
                        file.inputStream().use { it.copyTo(out) }
                    } ?: error("Cannot open output file")
                    Toast.makeText(ctx, "Saved ${item.fileName}", Toast.LENGTH_SHORT).show()
                } catch (e: Exception) {
                    Toast.makeText(ctx, "Save failed: ${e.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }
    fun shareCapture(item: VaultCaptureItem) {
        val file = vm.engine.vaultFileFor(item)
        if (file == null) {
            Toast.makeText(ctx, "File not found: ${item.fileName}", Toast.LENGTH_SHORT).show()
            return
        }
        try {
            val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", file)
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "*/*"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, item.fileName)
                clipData = ClipData.newRawUri(item.fileName, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            ctx.startActivity(Intent.createChooser(send, "Share ${item.fileName}"))
        } catch (e: Exception) {
            Toast.makeText(ctx, "Share failed: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 8.dp, vertical = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { vm.closeVault() }, modifier = Modifier.size(34.dp)) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = NeonCyan, modifier = Modifier.size(20.dp))
            }
            Text("VAULT", color = NeonAmber, fontSize = 16.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace, modifier = Modifier.weight(1f))
            TextButton(onClick = { vm.refreshVault() }, contentPadding = PaddingValues(horizontal = 4.dp)) {
                Text("Refresh", color = NeonCyan, fontSize = 11.sp)
            }
        }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            // Captures
            Text("CAPTURES (${vault.captures.size})", color = NeonCyan, fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 6.dp))
            Text("Share or save exported .hc22000 / .hc49800 / .pcap files to the phone.", color = TextDim, fontSize = 10.sp)
            if (vault.captures.isEmpty()) Text("No captures yet", color = TextDim, fontSize = 10.sp, modifier = Modifier.padding(top = 4.dp))
            vault.captures.forEach { c ->
                val file = vm.engine.vaultFileFor(c)
                VaultRow(
                    "${c.kind} · ${c.fileName}",
                    "${c.ssid ?: "-"} · ${c.bssid ?: "-"}${if (c.value.isNotEmpty()) " · ${c.value.take(64)}" else ""}",
                    Color(0xFFD9E8E2),
                    onDelete = { vm.deleteVaultCapture(c) },
                    onShare = if (file != null) ({ shareCapture(c) }) else null,
                    onSave = if (file != null) ({ pendingSave = c; saveLauncher.launch(c.fileName) }) else null,
                )
            }
            // Manual credentials
            Text("PASSWORDS / MANUAL ADD", color = NeonCyan, fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth()) {
                listOf("WPA_PSK", "WEP", "WPS_PIN", "WPS_PBC").forEach { k ->
                    CrackerToggle(k, kind == k) { kind = k }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedTextField(value = ssid, onValueChange = { ssid = it }, singleLine = true,
                    modifier = Modifier.weight(1f), label = { Text("SSID", color = TextDim, fontSize = 9.sp) })
                OutlinedTextField(value = bssid, onValueChange = { bssid = it }, singleLine = true,
                    modifier = Modifier.weight(1f), label = { Text("BSSID", color = TextDim, fontSize = 9.sp) })
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedTextField(value = value, onValueChange = { value = it }, singleLine = true,
                    modifier = Modifier.weight(1f), label = { Text("Password / Key", color = TextDim, fontSize = 9.sp) })
                OutlinedTextField(value = note, onValueChange = { note = it }, singleLine = true,
                    modifier = Modifier.weight(1f), label = { Text("Note", color = TextDim, fontSize = 9.sp) })
            }
            Button(onClick = {
                vm.addVaultCredential(kind, ssid, bssid, value, note)
                value = ""; note = ""
            }, contentPadding = PaddingValues(horizontal = 10.dp), modifier = Modifier.padding(top = 2.dp).height(34.dp)) {
                Text("Add Credential", fontSize = 11.sp)
            }
            vault.manualCredentials.forEach { c ->
                VaultRow("${c.kind} · ${c.ssid ?: "-"} · ${c.bssid ?: "-"}", "${c.value}${if (!c.note.isNullOrEmpty()) " (${c.note})" else ""}", NeonGreen) {
                    vm.deleteVaultCredential(c.id)
                }
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
private fun CrackerToggle(label: String, active: Boolean, onClick: () -> Unit) {
    OutlinedButton(onClick = onClick, contentPadding = PaddingValues(horizontal = 7.dp, vertical = 2.dp),
        modifier = Modifier.height(30.dp),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = if (active) NeonGreen else TextDim)) {
        Text((if (active) "✓" else "○") + " " + label, fontSize = 9.5.sp)
    }
}

@Composable
private fun VaultRow(
    title: String, detail: String, color: Color,
    onShare: (() -> Unit)? = null, onSave: (() -> Unit)? = null, onDelete: () -> Unit
) {
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp).background(PanelDark, RoundedCornerShape(6.dp)).padding(6.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, color = color, fontSize = 10.5.sp, fontWeight = FontWeight.Bold)
            if (detail.isNotBlank()) Text(detail, color = TextDim, fontSize = 9.5.sp)
        }
        if (onShare != null) {
            TextButton(onClick = onShare, contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp), modifier = Modifier.height(30.dp)) {
                Text("Share", color = NeonCyan, fontSize = 10.sp)
            }
        }
        if (onSave != null) {
            TextButton(onClick = onSave, contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp), modifier = Modifier.height(30.dp)) {
                Text("Save", color = NeonGreen, fontSize = 10.sp)
            }
        }
        TextButton(onClick = onDelete, contentPadding = PaddingValues(horizontal = 5.dp, vertical = 0.dp), modifier = Modifier.height(30.dp)) {
            Text("✕", color = NeonRed, fontSize = 11.sp)
        }
    }
}

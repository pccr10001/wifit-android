package li.power.app.wifitandroid.ui

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import li.power.app.wifitandroid.WifiApplication
import li.power.app.wifitandroid.core.CampaignGating
import li.power.app.wifitandroid.core.EngineSettings
import li.power.app.wifitandroid.core.Gate
import li.power.app.wifitandroid.core.WifiEngine
import li.power.app.wifitandroid.model.AccessPoint
import li.power.app.wifitandroid.model.EncryptionType
import li.power.app.wifitandroid.wlan.ApRowView
import java.util.Locale

enum class EncryptionFilter(val label: String, private val types: Set<EncryptionType>?) {
    ALL("All", null), OPEN("Open", setOf(EncryptionType.OPEN)), WEP("WEP", setOf(EncryptionType.WEP)),
    WPA("WPA/2", setOf(EncryptionType.WPA1, EncryptionType.WPA2)),
    WPA3_TRANSITION("WPA3→2", setOf(EncryptionType.WPA3_TRANSITION)),
    WPA3("WPA3", setOf(EncryptionType.WPA3)), OWE("OWE", setOf(EncryptionType.OWE));
    fun matches(t: EncryptionType) = types == null || t in types
}

enum class BandFilter(val label: String) { ALL("All"), BAND_2_4("2.4 GHz"), BAND_5("5 GHz") }
enum class SortColumn(val label: String) {
    SIGNAL("Signal"), CHANNEL("Channel"), FREQUENCY("Freq"), SSID("SSID"),
    BEACONS("Beacons"), CLIENTS("Clients"), ENCRYPTION("Encryption")
}

data class ScanFilterState(
    val text: String = "",
    val encryption: EncryptionFilter = EncryptionFilter.ALL,
    val band: BandFilter = BandFilter.ALL,
    val channels: Set<Int> = emptySet(),
    val minSignal: Int? = null,
    val sortBy: SortColumn = SortColumn.CHANNEL,
    val ascending: Boolean = true
) {
    val isActive: Boolean get() = text.isNotBlank() || encryption != EncryptionFilter.ALL ||
        band != BandFilter.ALL || channels.isNotEmpty() || minSignal != null
}

fun filterFromSettings(s: EngineSettings): ScanFilterState = ScanFilterState(
    text = s.filterText,
    encryption = runCatching { EncryptionFilter.valueOf(s.filterEncryption) }.getOrDefault(EncryptionFilter.ALL),
    band = runCatching { BandFilter.valueOf(s.filterBand) }.getOrDefault(BandFilter.ALL),
    channels = s.filterChannels,
    minSignal = s.filterMinSignal,
    sortBy = runCatching { SortColumn.valueOf(s.sortBy) }.getOrDefault(SortColumn.CHANNEL),
    ascending = s.ascending
)

class WifiViewModel(app: Application) : AndroidViewModel(app) {
    private val application = app as WifiApplication
    val engine: WifiEngine = application.engine
    val ui = engine.ui

    var filter by mutableStateOf(filterFromSettings(engine.currentSettings()))
    var selectedBssid by mutableStateOf<String?>(null)
    var scannerEntered by mutableStateOf(false)
    var vaultOpen by mutableStateOf(false)

    fun onHostResume() = engine.onHostResume()
    fun openAp(bssid: String) { selectedBssid = bssid; engine.setFocus(bssid) }
    fun closeFocus() { selectedBssid = null; engine.setFocus(null) }
    fun restoreFocusIfNeeded() {
        val fb = ui.value.focusedBssid ?: return
        if (selectedBssid == null && ui.value.rows.any { it.bssid == fb }) selectedBssid = fb
    }

    fun updateFilter(f: ScanFilterState) {
        filter = f
        engine.updateSettings(engine.currentSettings().copy(
            filterText = f.text, filterEncryption = f.encryption.name, filterBand = f.band.name,
            filterChannels = f.channels, filterMinSignal = f.minSignal, sortBy = f.sortBy.name, ascending = f.ascending
        ))
    }

    fun togglePause() = engine.updateSettings(engine.currentSettings().let { it.copy(paused = !it.paused) })
    fun toggleDfs() = engine.updateSettings(engine.currentSettings().let { it.copy(dfsEnabled = !it.dfsEnabled) })
    fun setDwell(ms: Long) = engine.updateSettings(engine.currentSettings().copy(dwellMs = ms))
    fun toggleHideSilenced() = engine.updateSettings(engine.currentSettings().let { it.copy(hideSilenced = !it.hideSilenced) })
    fun toggleChannelFilter(ch: Int) {
        val s = filter.channels.toMutableSet()
        if (!s.add(ch)) s.remove(ch)
        updateFilter(filter.copy(channels = s))
    }
    fun toggleScanChannel(ch: Int) = engine.updateSettings(engine.currentSettings().let {
        val s = it.disabledChannels.toMutableSet()
        if (!s.add(ch)) s.remove(ch)
        it.copy(disabledChannels = s)
    })
    fun setAllScanChannels(enabled: Boolean, supported: List<Int>) = engine.updateSettings(engine.currentSettings().let {
        it.copy(disabledChannels = if (enabled) emptySet() else supported.toSet())
    })
    fun toggleSilence(bssid: String) = engine.updateSettings(engine.currentSettings().let {
        val s = it.silenced.toMutableSet()
        if (!s.add(bssid)) s.remove(bssid)
        it.copy(silenced = s)
    })
    fun setNickname(bssid: String, name: String) = engine.updateSettings(engine.currentSettings().let {
        val m = it.nicknames.toMutableMap()
        if (name.isBlank()) m.remove(bssid) else m[bssid] = name.trim()
        it.copy(nicknames = m)
    })
    fun pmkidGate(bssid: String): Gate = engine.sink.getAp(bssid)?.let { CampaignGating.pmkid(it) } ?: Gate(false, "AP not found")
    fun decloakGate(bssid: String): Gate = engine.sink.getAp(bssid)?.let { CampaignGating.decloak(it) } ?: Gate(false, "AP not found")
    fun evilTwinGate(bssid: String): Gate = engine.sink.getAp(bssid)?.let { CampaignGating.evilTwin(it) } ?: Gate(false, "AP not found")
    fun startDecloak() { selectedBssid?.let { ap(it) }?.let { engine.startDecloak(it) } }
    fun startEvilTwin() { selectedBssid?.let { ap(it) }?.let { engine.startEvilTwin(it) } }
    fun saeGate(bssid: String): Gate = engine.sink.getAp(bssid)?.let { CampaignGating.sae(it) } ?: Gate(false, "AP not found")
    fun deauthGate(bssid: String): Gate = engine.sink.getAp(bssid)?.let { CampaignGating.autoDeauth(it) } ?: Gate(false, "AP not found")
    fun deauthAllGate(bssid: String): Gate = engine.sink.getAp(bssid)?.let { CampaignGating.deauthAll(it) } ?: Gate(false, "AP not found")
    fun wpsGate(bssid: String): Gate = engine.sink.getAp(bssid)?.let { CampaignGating.wps(it) } ?: Gate(false, "AP not found")
    fun startWpsM1() { selectedBssid?.let { ap(it) }?.let { engine.startWpsM1(it) } }
    fun startWpsPbc() { selectedBssid?.let { ap(it) }?.let { engine.startWpsPbc(it) } }
    fun startWpsPin() { selectedBssid?.let { ap(it) }?.let { engine.startWpsPin(it) } }
    fun startWpsPixie() { selectedBssid?.let { ap(it) }?.let { engine.startWpsPixie(it) } }
    fun wepGate(bssid: String): Gate = engine.sink.getAp(bssid)?.let { CampaignGating.wep(it) } ?: Gate(false, "AP not found")
    fun startWepFakeAuth() { selectedBssid?.let { ap(it) }?.let { engine.startWepFakeAuth(it) } }
    fun startWepArpReplay() { selectedBssid?.let { ap(it) }?.let { engine.startWepArpReplay(it) } }
    fun startWepChopChop() { selectedBssid?.let { ap(it) }?.let { engine.startWepChopChop(it) } }
    fun startWepCrack() { selectedBssid?.let { ap(it) }?.let { engine.startWepCrack(it) } }
    fun clearLogs() = engine.clearLogs()
    fun selectDevice(key: String) = engine.selectDevice(key)
    fun selectTxCard(key: String) = engine.selectTxCard(key)
    fun addScanCard(key: String) = engine.addScanCard(key)
    fun openVault() { engine.refreshVault(); vaultOpen = true }
    fun closeVault() { vaultOpen = false }
    fun refreshVault() = engine.refreshVault()
    fun addVaultCredential(kind: String, ssid: String?, bssid: String?, value: String, note: String?) {
        engine.addManualCredential(kind, ssid, bssid, value, note)
    }
    fun deleteVaultCredential(id: String) { engine.deleteManualCredential(id) }
    fun deleteVaultCapture(item: li.power.app.wifitandroid.persist.VaultCaptureItem) { engine.deleteVaultCapture(item) }
    fun stopRecovery() = engine.stopRecovery()
    fun manualReconnect() = engine.manualReconnect()

    fun filteredRows(rows: List<ApRowView>, settings: EngineSettings): List<ApRowView> =
        ScanFiltering.apply(rows, filter, settings)

    private fun ap(bssid: String): AccessPoint? = engine.sink.getAp(bssid)

    fun startPmkid() { selectedBssid?.let { ap(it) }?.let { engine.startPmkid(it) } }
    fun startSae() { selectedBssid?.let { ap(it) }?.let { engine.startSae(it) } }
    fun toggleAutoDeauth() { selectedBssid?.let { ap(it) }?.let { engine.toggleAutoDeauth(it) } }
    fun deauthBroadcast() { selectedBssid?.let { ap(it) }?.let { engine.deauthBroadcast(it) } }
    fun deauthClient(mac: String) { selectedBssid?.let { ap(it) }?.let { engine.deauthClient(it, mac) } }
    fun stopCampaign() = engine.stopCampaign()
    fun requestPermission() = engine.requestCurrentPermission()
    fun retry() = engine.retryConnection()
}

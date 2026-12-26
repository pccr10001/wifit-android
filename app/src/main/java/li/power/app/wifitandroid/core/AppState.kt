package li.power.app.wifitandroid.core

import li.power.app.wifitandroid.model.*
import li.power.app.wifitandroid.wlan.ApDetailView
import li.power.app.wifitandroid.wlan.ApRowView
import li.power.app.wifitandroid.wlan.ClientView

data class LogEntry(val id: Long, val timeMs: Long, val text: String)

data class DeviceInfo(
    val deviceKey: String,
    val vid: Int,
    val pid: Int,
    val chip: ChipKind,
    val product: String,
    val usbName: String
) {
    val vidPid: String get() = "%04x:%04x".format(vid, pid)
    val label: String get() = if (product.isNotEmpty()) "${chip.label} · $product" else chip.label
}

sealed class UsbStatus {
    object NoDevice : UsbStatus()
    data class PermissionRequired(val device: DeviceInfo) : UsbStatus()
    data class Loading(val device: DeviceInfo, val progress: Float, val message: String) : UsbStatus()
    data class Scanning(val device: DeviceInfo, val mac: String?, val supports5G: Boolean, val channels: List<Int>) : UsbStatus()
    data class Disconnected(
        val device: DeviceInfo?, val reason: String,
        val attempt: Int = 0, val maxAttempts: Int = RecoveryBackoff.MAX_ATTEMPTS,
        val autoRetryExhausted: Boolean = false, val permissionDenied: Boolean = false
    ) : UsbStatus()
    data class Failed(val device: DeviceInfo?, val message: String) : UsbStatus()
}

data class RateSample(
    val beacon: Double = 0.0, val data: Double = 0.0, val eapol: Double = 0.0,
    val deauth: Double = 0.0, val inject: Double = 0.0, val wepIv: Double = 0.0
)

data class CampaignState(val name: String? = null, val label: String = "", val running: Boolean = false)

data class AppUiState(
    val usb: UsbStatus = UsbStatus.NoDevice,
    val logs: List<LogEntry> = emptyList(),
    val rows: List<ApRowView> = emptyList(),
    val focusedBssid: String? = null,
    val detail: ApDetailView? = null,
    val clients: List<ClientView> = emptyList(),
    val counters: PacketCounters = PacketCounters(),
    val rates: RateSample = RateSample(),
    val signalHistory: List<Int> = emptyList(),
    val campaign: CampaignState = CampaignState(),
    val attached: List<DeviceInfo> = emptyList(),
    val currentChannel: Int? = null,
    val channels: List<Int> = emptyList(),
    val settings: EngineSettings = EngineSettings(),
    val activeDeviceKey: String? = null,
    val supportedChannels: List<Int> = emptyList(),
    val probedSsids: List<String> = emptyList(),
    val cards: List<CardInfo> = emptyList(),
    val lastEvent: String? = null
)

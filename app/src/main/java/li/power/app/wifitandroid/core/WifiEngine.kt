package li.power.app.wifitandroid.core

import android.app.Application
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import li.power.app.wifitandroid.WifiSessionService
import li.power.app.wifitandroid.campaign.CampaignHost
import li.power.app.wifitandroid.campaign.DecloakCampaign
import li.power.app.wifitandroid.campaign.EvilTwinCampaign
import li.power.app.wifitandroid.campaign.Campaigns
import li.power.app.wifitandroid.campaign.WpsCampaigns
import li.power.app.wifitandroid.campaign.WepCampaigns
import li.power.app.wifitandroid.chips.ar9271.Ar9271Driver
import li.power.app.wifitandroid.chips.common.*
import li.power.app.wifitandroid.chips.mt7601u.Mt7601uDriver
import li.power.app.wifitandroid.chips.rtl8821au.Rtl8821auDriver
import li.power.app.wifitandroid.chips.rtl8821cu.Rtl8821cuDriver
import li.power.app.wifitandroid.chips.rtl8192cu.Rtl8192cuDriver
import li.power.app.wifitandroid.dot11.Packet
import li.power.app.wifitandroid.dot11.hex
import li.power.app.wifitandroid.dot11.SaeCommit
import li.power.app.wifitandroid.model.*
import li.power.app.wifitandroid.persist.*
import li.power.app.wifitandroid.persist.VaultCaptureItem
import li.power.app.wifitandroid.crack.*
import li.power.app.wifitandroid.wlan.WlanSink
import java.io.File
import java.math.BigInteger
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicInteger

private class CardSlot(
    val key: String,
    val device: UsbDevice,
    val info: DeviceInfo,
    val handle: UsbHandle,
    val driver: WifiDriver,
    val macAddress: String?,
    val chip: ChipKind,
    val supportedChannels: List<Int>
) {
    @Volatile var currentChannel: Int? = null
    @Volatile var scanChannels: List<Int> = emptyList()
    @Volatile var leaseActive: Boolean = false
    var hopperJob: Job? = null
}

class WifiEngine(private val app: Application) : CampaignHost {
    companion object {
        const val ACTION_USB_PERMISSION = "li.power.app.wifitandroid.USB_PERMISSION"
        private const val EXTRA_PERMISSION_GRANTED = "permission"
    }

    private val usbManager = app.getSystemService(Context.USB_SERVICE) as UsbManager
    private val mainHandler = Handler(Looper.getMainLooper())
    private val store = SessionStore(app)
    private val captureFiles = CaptureFiles(File(app.filesDir, "captures"))
    val vault = li.power.app.wifitandroid.persist.VaultStore(File(app.filesDir, "captures"))
    private val _vaultUi = MutableStateFlow(VaultUiState())
    val vaultUi: StateFlow<VaultUiState> = _vaultUi
    private var crackJob: Job? = null
    private val crackStop = AtomicBoolean(false)
    private var hashcatJob: Job? = null
    @Volatile private var hashcatProcess: Process? = null
    private val autoCrackedAps = ConcurrentHashMap.newKeySet<String>()
    @Volatile private var autoCrackPending = false
    override val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    override val sink = WlanSink()
    override val stopFlag = AtomicBoolean(false)

    private val _ui = MutableStateFlow(AppUiState())
    val ui: StateFlow<AppUiState> = _ui

    @Volatile private var usbStatus: UsbStatus = UsbStatus.NoDevice
    @Volatile private var deviceInfo: DeviceInfo? = null
    @Volatile private var activeDevice: UsbDevice? = null
    @Volatile private var handle: UsbHandle? = null
    @Volatile private var driver: WifiDriver? = null
    @Volatile private var chip: ChipKind? = null
    @Volatile private var macAddress: String? = null
    @Volatile private var supports5G = false
    @Volatile private var scanChannels: List<Int> = emptyList()
    @Volatile private var supportedDeviceChannels: List<Int> = emptyList()
    @Volatile private var currentChannel: Int? = null
    @Volatile private var focusedBssid: String? = null
    @Volatile private var loading = false
    @Volatile private var connecting = false
    @Volatile private var channelLeaseActive = false
    @Volatile private var settings: EngineSettings = EngineSettings()
    @Volatile private var dirty = false
    @Volatile private var sessionClosed = false
    private val cards = ConcurrentHashMap<String, CardSlot>()
    @Volatile private var primaryCardKey: String? = null
    @Volatile private var leasedCardKey: String? = null
    @Volatile private var cardsClosing = false
    private val deniedSecondaryLogged = ConcurrentHashMap.newKeySet<String>()
    private val zeroCdEjector = ZeroCdEjector()

    private var hopperJob: Job? = null
    @Volatile private var recoveryJob: Job? = null
    private var campaignJob: Job? = null
    private val hopperLock = Mutex()
    private val loadLock = Any()
    private val frameObservers = CopyOnWriteArrayList<(Packet) -> Unit>()
    private val permissionWaiters = ConcurrentHashMap<String, CompletableDeferred<Boolean>>()
    private val permissionDeniedKeys = ConcurrentHashMap.newKeySet<String>()
    private val logLock = Any()
    private val logs = ArrayDeque<LogEntry>()
    private val logId = AtomicLong(1)

    private var campaignState = CampaignState()
    private var lastCounters = PacketCounters()
    private var lastRateTime = 0L
    private var lastRateBssid: String? = null
    private var recoveryAttempt = 0
    private val ackCounts = ConcurrentHashMap<String, AtomicInteger>()
    private var lastEvictCheck = 0L
    @Volatile private var focusChannelLease = false
    @Volatile private var focusParkedBssid: String? = null
    @Volatile private var focusParkedChannel: Int? = null
    private var focusParkJob: Job? = null
    @Volatile private var lastEvent: String? = null
    @Volatile private var serviceNeeded = false

    private val usbReceiver = object : BroadcastReceiver() {
        @Suppress("DEPRECATION")
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                ACTION_USB_PERMISSION -> {
                    val device = intent.getParcelableExtra<UsbDevice>(UsbManager.EXTRA_DEVICE)
                    val granted = intent.getBooleanExtra(EXTRA_PERMISSION_GRANTED, false)
                    completePermission(device, granted)
                }
                UsbManager.ACTION_USB_DEVICE_ATTACHED -> {
                    val device = intent.getParcelableExtra<UsbDevice>(UsbManager.EXTRA_DEVICE) ?: return
                    UsbPresence.markAttached(device)
                    if (ZeroCd.isZeroCd(device.vendorId, device.productId)) {
                        scope.launch { tryEjectZeroCd() }
                        return
                    }
                    scope.launch { onDeviceAttached(device) }
                }
                UsbManager.ACTION_USB_DEVICE_DETACHED -> {
                    val device = intent.getParcelableExtra<UsbDevice>(UsbManager.EXTRA_DEVICE) ?: return
                    UsbPresence.markDetached(device)
                    scope.launch { onDeviceDetached(device) }
                }
            }
        }
    }

    init {
        sink.logSink = { line -> log(line) }
        val loaded = store.load()
        if (loaded != null) restoreState(loaded)
        val filter = IntentFilter().apply {
            addAction(ACTION_USB_PERMISSION)
            addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
        }
        sink.onPmkidCaptured = { ap, hs -> scope.launch { handlePmkidCaptured(ap, hs) } }
        sink.onHandshakeComplete = { ap, hs -> scope.launch { handleHandshakeCaptured(ap, hs) } }
        sink.onSaeCommit = { ap, commit -> scope.launch { handleSaeCaptured(ap, commit) } }
        refreshVault()
        zeroCdEjector.onLog = { line -> log(line) }
        ContextCompat.registerReceiver(app, usbReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        UsbPresence.refresh(usbManager)
        dirty = false
        scope.launch { publishLoop() }
        // USB permission/connect is started from MainActivity.onResume, so the permission
        // dialog is never requested before the Activity is attached/resumed.
    }

    override fun log(line: String) {
        val entry = LogEntry(logId.getAndIncrement(), System.currentTimeMillis(), line)
        synchronized(logLock) {
            logs.addLast(entry)
            while (logs.size > 500) logs.removeFirst()
        }
        if (line.startsWith("✓") || line.startsWith("✗") || line.startsWith("⚠") ||
            line.startsWith("[PMKID]") || line.startsWith("[SAE]") || line.startsWith("[WPS") ||
            line.startsWith("[WEP") || line.startsWith("[Deauth]") || line.startsWith("[EvilTwin]") ||
            line.startsWith("[Decloak]") || line.startsWith("[CRACK") || line.startsWith("[HASHCAT")) {
            lastEvent = line
        }
        dirty = true
        android.util.Log.d("WifitAndroid", line)
    }

    private fun setStatus(s: UsbStatus) {
        usbStatus = s
        val wantService = s is UsbStatus.Loading || s is UsbStatus.Scanning || s is UsbStatus.Disconnected
        if (wantService && !serviceNeeded) {
            serviceNeeded = true
            WifiSessionService.ensureStarted(app)
        } else if (!wantService && serviceNeeded) {
            serviceNeeded = false
            WifiSessionService.stop(app)
        }
    }

    private fun markDirty() { dirty = true }

    private fun deviceInfoFor(device: UsbDevice): DeviceInfo? {
        val sup = SupportedDevices.lookup(device) ?: return null
        return DeviceInfo(
            deviceKey = UsbPresence.key(device), vid = device.vendorId, pid = device.productId,
            chip = sup.chip, product = sup.product, usbName = device.deviceName
        )
    }

    // ---- settings ----
    fun currentSettings(): EngineSettings = settings
    fun initialFocus(): String? = focusedBssid

    fun updateSettings(new: EngineSettings) {
        val old = settings
        settings = new
        val planChanged = old.dfsEnabled != new.dfsEnabled || old.disabledChannels != new.disabledChannels
        if (planChanged) recomputeScanChannels()
        if (old.paused != new.paused) {
            if (new.paused) {
                log("[SCAN] paused at ch ${currentChannel ?: "-"}")
                cancelHoppersForPause()
            } else {
                log("[SCAN] resumed")
                resumeHoppers()
            }
        }
        // A changed channel plan starts from its first channel on the next hop instead of
        // finishing the old cycle.
        if (planChanged && !new.paused) restartHoppersForPlan()
        markDirty()
        scope.launch { publishNow() }
    }

    private fun recomputeScanChannels() {
        val base = supportedDeviceChannels
        val s = settings
        val out = base.filter { (s.dfsEnabled || it !in CHANNELS_DFS) && it !in s.disabledChannels }
        scanChannels = if (out.isEmpty()) base else out
    }

    fun clearLogs() {
        synchronized(logLock) { logs.clear() }
        log("LOG cleared")
        markDirty()
        scope.launch { publishNow() }
    }

    fun logTextSnapshot(): String = synchronized(logLock) { logs.joinToString("\n") { it.text } }

    // ---- persistence ----
    private fun restoreState(st: SessionState) {
        settings = st.settings
        focusedBssid = st.focusBssid
        scanChannels = st.scanChannels
        synchronized(logLock) {
            logs.clear()
            val now = System.currentTimeMillis()
            st.logs.forEach { logs.addLast(LogEntry(logId.getAndIncrement(), now, it)) }
        }
        for (p in st.aps) {
            val ap = AccessPoint(p.bssid)
            ap.ssid = p.ssid; ap.ssidBytes = p.ssidBytes; ap.channel = p.channel; ap.encryption = p.encryption
            ap.akms = p.akms; ap.akmSuites = p.akmSuites; ap.rsnValid = p.rsnValid; ap.vendorAkmOffered = p.vendorAkmOffered
            ap.pairwiseCipher = p.pairwiseCipher; ap.beacons = p.beacons; ap.lastSeen = p.lastSeen; ap.wpa3 = p.wpa3
            ap.transitionMode = p.transitionMode; ap.pmfCapable = p.pmfCapable; ap.pmfRequired = p.pmfRequired
            ap.beaconProtection = p.beaconProtection; ap.chipset = p.chipset; ap.wps = p.wps; ap.wpsLocked = p.wpsLocked
            ap.wpsVersion = p.wpsVersion; ap.wpsConfigMethods = p.wpsConfigMethods
            ap.wpsDevicePasswordId = p.wpsDevicePasswordId; ap.wpsSelectedRegistrar = p.wpsSelectedRegistrar
            ap.lastBeaconFrame = p.lastBeaconFrame; ap.rsnIe = p.rsnIe; ap.hiddenSsidLen = p.hiddenSsidLen
            ap.decloakMethod = p.decloakMethod; ap.signal = p.signal; ap.wepUniqueIvs = p.wepUniqueIvs
            li.power.app.wifitandroid.id.OuiDb.vendorForMac(p.bssid)?.let { ap.identity.update(li.power.app.wifitandroid.model.IdSource.OUI, manufacturer = it) }
            ap.identity.update(li.power.app.wifitandroid.model.IdSource.WSC_BEACON, manufacturer = p.manufacturer, modelName = p.modelName, deviceName = p.deviceName)
            ap.firstSeen = p.firstSeen; ap.dataFrames = p.dataFrames; ap.eapolFrames = p.eapolFrames
            sink.accessPoints[p.bssid] = ap
        }
        for (h in st.handshakes) {
            val ap = sink.accessPoints[h.bssid] ?: continue
            val hs = Handshake(h.bssid, h.clientMac)
            hs.beaconFrame = h.beaconFrame; hs.pmkid = h.pmkid; hs.pmkidAkm = h.pmkidAkm
            hs.pmkidKeyDescriptorVersion = h.pmkidKdv; hs.akmOffered = h.akmOffered
            hs.vendorAkmOffered = h.vendorAkm; hs.rsnIeSeen = h.rsnIeSeen
            for (m in h.messages) {
                hs.addMessage(HandshakeMessage(m.raw, m.msgNum, m.replayHex, m.nonce, m.mic, m.payload, m.timestamp, m.akm, m.rejected, m.mdid, m.r0khid, m.r1khid))
            }
            ap.handshakes[h.clientMac] = hs
        }
        for (sc in st.saeCommits) {
            val ap = sink.accessPoints[sc.bssid] ?: continue
            try {
                val scalar = BigInteger(sc.scalar)
                val commit = SaeCommit(sc.sender, sc.receiver, sc.method, sc.group, scalar, BigInteger(sc.x), BigInteger(sc.y))
                val key = scalar.toString(16).padStart(64, '0')
                ap.saeCommits[key] = commit
            } catch (_: Exception) { }
        }
        for (c in st.clients) {
            val client = Client(c.mac)
            client.bssid = c.bssid; client.signal = c.signal; client.packets = c.packets
            client.akmSelected = c.akmSelected; client.lastSeen = c.lastSeen
            sink.clients[c.mac] = client
        }
    }

    private fun buildSnapshot(): SessionState {
        val logCopy = synchronized(logLock) { logs.map { it.text } }
        val aps = ArrayList<PersistedAp>()
        val hss = ArrayList<PersistedHandshake>()
        val saes = ArrayList<PersistedSae>()
        for (ap in sink.accessPoints.values) {
            aps.add(PersistedAp(
                ap.bssid, ap.ssid, ap.ssidBytes, ap.channel, ap.encryption, ap.akms, ap.akmSuites, ap.rsnValid,
                ap.vendorAkmOffered, ap.pairwiseCipher, ap.beacons, ap.lastSeen, ap.wpa3, ap.transitionMode,
                ap.pmfCapable, ap.pmfRequired, ap.beaconProtection, ap.chipset, ap.wps, ap.wpsLocked, ap.wpsVersion,
                ap.wpsConfigMethods, ap.wpsDevicePasswordId, ap.wpsSelectedRegistrar, ap.lastBeaconFrame, ap.rsnIe,
                ap.hiddenSsidLen, ap.decloakMethod, ap.signal, ap.identity.manufacturer, ap.identity.modelName,
                ap.identity.deviceName, ap.wepUniqueIvs, ap.firstSeen, ap.dataFrames, ap.eapolFrames
            ))
            for (hs in ap.handshakes.values) {
                val msgs = hs.messages.map {
                    PersistedHandshakeMsg(it.msgNum, it.replayHex, it.nonce, it.mic, it.eapolPayload, it.timestamp,
                        it.akm, it.akmSelectionRejected, it.raw, it.mdid, it.r0khid, it.r1khid)
                }
                hss.add(PersistedHandshake(ap.bssid, hs.clientMac, hs.beaconFrame, hs.pmkid, hs.pmkidAkm,
                    hs.pmkidKeyDescriptorVersion, hs.akmOffered, hs.vendorAkmOffered, hs.rsnIeSeen, msgs))
            }
            for ((_, c) in ap.saeCommits) {
                saes.add(PersistedSae(ap.bssid, c.scalar.toString(), c.elementX.toString(), c.elementY.toString(),
                    c.method, c.group, c.sender, c.receiver))
            }
        }
        val cls = sink.clients.values.map {
            PersistedClient(it.mac, it.bssid, it.signal, it.packets, it.akmSelected, it.lastSeen)
        }
        return SessionState(logCopy, focusedBssid, settings, aps, hss, saes, cls, scanChannels)
    }

    private fun saveState() {
        try { store.save(buildSnapshot()) } catch (_: Exception) { }
    }

    // ---- Permission handling ----
    private fun completePermission(device: UsbDevice?, granted: Boolean) {
        if (device != null) {
            permissionWaiters.remove(UsbPresence.key(device))?.complete(granted)
        } else {
            permissionWaiters.values.forEach { it.complete(granted) }
            permissionWaiters.clear()
        }
    }

    private fun requestPermissionBlocking(device: UsbDevice, timeoutMs: Long): Boolean {
        val key = UsbPresence.key(device)
        val deferred = CompletableDeferred<Boolean>()
        permissionWaiters[key] = deferred
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
        val intent = Intent(ACTION_USB_PERMISSION).setPackage(app.packageName)
        val pi = PendingIntent.getBroadcast(app, key.hashCode(), intent, flags)
        mainHandler.post {
            try { usbManager.requestPermission(device, pi) } catch (_: Exception) { deferred.complete(false) }
        }
        return runBlocking { withTimeoutOrNull(timeoutMs) { deferred.await() } ?: false }
    }

    private fun pickPreferredTarget(supported: List<UsbDevice>, remembered: DeviceInfo?): UsbDevice? {
        val pref = settings.preferredVidPid ?: remembered?.vidPid
        if (pref != null) supported.firstOrNull { "%04x:%04x".format(it.vendorId, it.productId) == pref }?.let { return it }
        return supported.firstOrNull()
    }

    private fun tryEjectZeroCd() {
        for (dev in usbManager.deviceList.values) {
            if (!ZeroCd.isZeroCd(dev.vendorId, dev.productId)) continue
            val key = "zero:${dev.deviceId}:${dev.vendorId}:${dev.productId}"
            if (!usbManager.hasPermission(dev)) {
                if (!zeroCdEjector.allow("perm:$key")) continue
                log("[ZeroCD] stub ${dev.vendorId.toString(16)}:${dev.productId.toString(16)} detected — requesting USB permission to eject into Wi-Fi mode")
                if (!requestPermissionBlocking(dev, 15000)) {
                    log("[ZeroCD] USB permission denied for stub ${dev.vendorId.toString(16)}:${dev.productId.toString(16)}")
                    continue
                }
            }
            if (!zeroCdEjector.allow(key)) continue
            if (ZeroCd.eject(usbManager, dev)) log("[ZeroCD] ejected stub ${dev.vendorId.toString(16)}:${dev.productId.toString(16)} — waiting for Wi-Fi re-enumeration")
            else log("[ZeroCD] eject failed for ${dev.vendorId.toString(16)}:${dev.productId.toString(16)}")
        }
    }

    fun onHostResume() {
        scope.launch {
            UsbPresence.refresh(usbManager)
            tryEjectZeroCd()
            val supported = usbManager.deviceList.values.filter { SupportedDevices.lookup(it) != null }
            when (usbStatus) {
                is UsbStatus.NoDevice -> pickPreferredTarget(supported, null)?.let { startConnectFlow(it) }
                is UsbStatus.PermissionRequired -> {
                    val info = (usbStatus as UsbStatus.PermissionRequired).device
                    val dev = supported.firstOrNull { UsbPresence.key(it) == info.deviceKey }
                        ?: pickPreferredTarget(supported, info)
                    if (dev != null && usbManager.hasPermission(dev)) startConnectFlow(dev)
                }
                is UsbStatus.Disconnected -> if (supported.isNotEmpty() && recoveryJob?.isActive != true) triggerRecoveryNow()
                is UsbStatus.Failed -> {
                    val info = (usbStatus as UsbStatus.Failed).device
                    val dev = if (info != null) supported.firstOrNull { UsbPresence.key(it) == info.deviceKey }
                        else pickPreferredTarget(supported, null)
                    if (dev != null && !loading && activeDevice == null) startConnectFlow(dev)
                }
                else -> {}
            }
        }
    }

    private suspend fun onDeviceAttached(device: UsbDevice) {
        val info = deviceInfoFor(device) ?: return
        log("USB device attached: ${info.label} (${info.vidPid})")
        when (usbStatus) {
            is UsbStatus.NoDevice -> startConnectFlow(device)
            is UsbStatus.Disconnected -> {
                permissionDeniedKeys.remove(UsbPresence.key(device))
                val st = usbStatus as UsbStatus.Disconnected
                recoveryAttempt = 0
                setStatus(st.copy(attempt = 0, autoRetryExhausted = false, permissionDenied = false))
                triggerRecoveryNow()
            }
            is UsbStatus.PermissionRequired -> {
                val cur = (usbStatus as UsbStatus.PermissionRequired).device
                if (cur.deviceKey == info.deviceKey && usbManager.hasPermission(device)) startConnectFlow(device)
            }
            is UsbStatus.Loading -> {}
            else -> {
                if (!cards.containsKey(info.deviceKey) && activeDevice?.let { UsbPresence.key(it) } != info.deviceKey) {
                    if (usbManager.hasPermission(device)) {
                        scope.launch { openSecondaryCard(device) }
                    } else if (deniedSecondaryLogged.add(info.deviceKey)) {
                        log("[CARD] ${info.label} attached — grant USB permission to add it as a scan card")
                    }
                }
            }
        }
    }

    private suspend fun onDeviceDetached(device: UsbDevice) {
        val key = UsbPresence.key(device)
        if (usbStatus is UsbStatus.Loading) return
        val active = activeDevice
        val primaryKey = primaryCardKey
        if ((active != null && UsbPresence.key(active) == key) || (primaryKey != null && primaryKey == key)) {
            handleLoss("USB adapter disconnected")
        } else if (cards.containsKey(key)) {
            handleCardLoss(key, "USB adapter disconnected")
        } else if (active == null && usbStatus !is UsbStatus.Disconnected && usbStatus !is UsbStatus.NoDevice) {
            val info = deviceInfo
            if (info != null && info.deviceKey == key) handleLoss("USB adapter disconnected")
        }
    }

    private fun txSlot(): CardSlot? {
        val key = TxCard.resolve(settings.txDeviceKey, primaryCardKey, cards.keys) ?: return null
        return cards[key]
    }

    fun selectTxCard(deviceKey: String) {
        val slot = cards[deviceKey] ?: return
        settings = settings.copy(txDeviceKey = deviceKey)
        log("[CARD] TX card → ${slot.info.label} (${slot.macAddress ?: "?"})")
        markDirty()
        scope.launch { publishNow() }
    }

    fun addScanCard(deviceKey: String) {
        scope.launch {
            if (cards.containsKey(deviceKey)) { refreshVault(); return@launch }
            val dev = usbManager.deviceList.values.firstOrNull { UsbPresence.key(it) == deviceKey } ?: return@launch
            val info = deviceInfoFor(dev) ?: return@launch
            if (connecting || loading) { log("[CARD] cannot add ${info.label} while loading"); return@launch }
            if (!usbManager.hasPermission(dev)) {
                log("[CARD] Requesting USB permission for scan card ${info.label}…")
                val granted = requestPermissionBlocking(dev, 20000)
                if (!granted) { log("[CARD] USB permission denied for ${info.label}"); return@launch }
            }
            if (!cards.containsKey(deviceKey)) openSecondaryCard(dev)
            publishNow()
        }
    }

    private fun closeAllCards() {
        cardsClosing = true
        try {
            val list = cards.values.toList()
            cards.clear()
            primaryCardKey = null
            leasedCardKey = null
            for (slot in list) {
                slot.hopperJob?.cancel(); slot.hopperJob = null
                slot.leaseActive = false
                try { slot.driver.close() } catch (_: Exception) { }
                try { slot.handle.close() } catch (_: Exception) { }
            }
        } finally { cardsClosing = false }
    }

    private suspend fun attachRemainingAdapters() {
        val supported = usbManager.deviceList.values.filter { SupportedDevices.lookup(it) != null }
        for (dev in supported) {
            val key = UsbPresence.key(dev)
            if (cards.containsKey(key)) continue
            if (!usbManager.hasPermission(dev)) {
                val info = deviceInfoFor(dev) ?: continue
                if (deniedSecondaryLogged.add(key)) log("[CARD] ${info.label} attached — grant USB permission to add it as a scan card")
                continue
            }
            openSecondaryCard(dev)
        }
        publishNow()
    }

    private fun openSecondaryCard(device: UsbDevice): CardSlot? {
        val info = deviceInfoFor(device) ?: return null
        val key = UsbPresence.key(device)
        if (cards.containsKey(key)) return cards[key]
        var h: UsbHandle? = null
        var d: WifiDriver? = null
        var driverKey = key
        return try {
            h = openHandle(device) ?: throw BringUpException("open", "openDevice failed (permission?)")
            val intf = pickInterface(device, info.chip)
            d = when (info.chip) {
                ChipKind.RTL8821AU -> Rtl8821auDriver(h, intf) { loadAsset("firmware/rtl8821au_fw.bin") }
                ChipKind.RTL8821CU -> Rtl8821cuDriver(h, intf) { loadAsset("firmware/rtl8821cu_fw_nic.bin") }
                ChipKind.MT7601U -> Mt7601uDriver(h, intf) { loadAsset("firmware/mt7601u.bin") }
                ChipKind.AR9271 -> Ar9271Driver(h, intf, { loadAsset("firmware/htc_9271-1.4.0.fw") }, reconnector)
                ChipKind.RTL8192CU -> Rtl8192cuDriver(h, intf) { name -> loadAsset("firmware/$name") }
            }
            val drv = d
            drv.setFrameSink { pkt -> onDriverPacket(pkt, driverKey) }
            drv.setRawFrameListener { raw -> onRawFrame(raw) }
            drv.setDisconnectListener { e -> scope.launch { handleCardLoss(driverKey, "Adapter error: ${e.message ?: e.javaClass.simpleName}") } }
            log("[CARD] Loading additional ${info.label} (${info.vidPid})…")
            drv.connect { _, _ -> }
            val connectedDev = drv.currentUsbDevice ?: device
            val connectedInfo = deviceInfoFor(connectedDev) ?: info
            val connectedKey = UsbPresence.key(connectedDev)
            driverKey = connectedKey
            if (cards.containsKey(connectedKey)) {
                try { drv.close() } catch (_: Exception) { }
                try { h.close() } catch (_: Exception) { }
                return cards[connectedKey]
            }
            val slot = CardSlot(connectedKey, connectedDev, connectedInfo, h, drv, drv.macAddress, info.chip, drv.supportedChannels)
            slot.currentChannel = drv.supportedChannels.firstOrNull() ?: 1
            cards[connectedKey] = slot
            if (settings.txDeviceKey == null) {
                val pk = primaryCardKey
                if (pk != null) settings = settings.copy(txDeviceKey = pk)
            }
            slot.scanChannels = effectiveSlotChannels(slot)
            log("[CARD] Added scan card: ${connectedInfo.label} MAC=${drv.macAddress ?: "?"} (${drv.supportedChannels.size} ch) — ${cards.size} cards")
            dirty = true
            if (!settings.paused) startSlotHopper(slot)
            scope.launch { publishNow() }
            slot
        } catch (e: Exception) {
            try { d?.close() } catch (_: Exception) { }
            try { h?.close() } catch (_: Exception) { }
            log("[CARD] Failed to add ${info.label}: ${e.message ?: e.javaClass.simpleName}")
            null
        }
    }

    private fun handleCardLoss(key: String, reason: String) {
        if (cardsClosing || sessionClosed) return
        val pk = primaryCardKey
        if (pk == key || (pk == null && activeDevice != null && UsbPresence.key(activeDevice!!) == key)) {
            scope.launch { handleLoss(reason) }
            return
        }
        val slot = cards.remove(key) ?: return
        slot.hopperJob?.cancel(); slot.hopperJob = null
        slot.leaseActive = false
        if (leasedCardKey == key) { stopCampaignInternal() }
        try { slot.driver.close() } catch (_: Exception) { }
        try { slot.handle.close() } catch (_: Exception) { }
        if (settings.txDeviceKey == key) {
            settings = settings.copy(txDeviceKey = pk)
        }
        log("⚠ Scan card removed: ${slot.info.label} — ${cards.size} card(s) remaining ($reason)")
        dirty = true
        scope.launch { publishNow() }
    }

    fun selectDevice(deviceKey: String) {
        scope.launch {
            val dev = usbManager.deviceList.values.firstOrNull { UsbPresence.key(it) == deviceKey } ?: return@launch
            val info = deviceInfoFor(dev) ?: return@launch
            if (loading || connecting) { log("Cannot switch adapter while loading"); return@launch }
            val currentKey = activeDevice?.let { UsbPresence.key(it) }
            settings = settings.copy(preferredVidPid = info.vidPid)
            markDirty()
            if (currentKey == deviceKey) { publishNow(); return@launch }
            if (activeDevice != null || driver != null || cards.isNotEmpty()) {
                stopCampaignInternal()
                stopHopper()
                recoveryJob?.cancel(); recoveryJob = null
                val d = driver; val h = handle
                closeAllCards()
                driver = null; handle = null; activeDevice = null; chip = null; macAddress = null; currentChannel = null
                syncThread {
                    try { d?.close() } catch (_: Exception) { }
                    try { h?.close() } catch (_: Exception) { }
                }
                log("Stopped current adapter; switching to ${info.label}")
                publishNow()
            }
            permissionDeniedKeys.clear()
            recoveryAttempt = 0
            startConnectFlow(dev)
        }
    }

    private fun syncThread(block: () -> Unit) {
        // caller is already on IO dispatcher; execute inline
        block()
    }

    private fun triggerRecoveryNow() {
        if (recoveryJob?.isActive == true) return
        recoveryJob = scope.launch { recoveryLoop(immediate = true) }
    }

    private fun startRecovery() {
        if (recoveryJob?.isActive == true) return
        recoveryAttempt = 0
        recoveryJob = scope.launch { recoveryLoop(immediate = false) }
    }

    fun stopRecovery() {
        recoveryJob?.cancel()
        recoveryJob = null
        val st = usbStatus as? UsbStatus.Disconnected ?: return
        setStatus(st.copy(autoRetryExhausted = true))
        log("Auto-reconnect stopped by user")
        scope.launch { publishNow() }
    }

    fun manualReconnect() {
        val st = usbStatus
        if (st is UsbStatus.Disconnected) {
            recoveryJob?.cancel(); recoveryJob = null
            permissionDeniedKeys.clear()
            recoveryAttempt = 0
            setStatus(st.copy(attempt = 0, autoRetryExhausted = false, permissionDenied = false))
            log("Manual reconnect requested")
            triggerRecoveryNow()
        } else {
            retryConnection()
        }
    }

    private suspend fun recoveryLoop(immediate: Boolean) {
        if (!immediate) delay(RecoveryBackoff.delayForAttempt(0))
        var firstWaitLogged = false
        while (currentCoroutineContext().isActive) {
            val st = usbStatus as? UsbStatus.Disconnected ?: break
            if (st.autoRetryExhausted || st.permissionDenied) break
            if (loading || connecting) { delay(300); continue }
            if (activeDevice != null) break
            UsbPresence.refresh(usbManager)
            tryEjectZeroCd()
            val supported = usbManager.deviceList.values.filter { SupportedDevices.lookup(it) != null }
            val target = pickPreferredTarget(supported, st.device)
            if (target == null) {
                recoveryAttempt++
                if (RecoveryBackoff.isExhausted(recoveryAttempt)) {
                    setStatus(st.copy(attempt = RecoveryBackoff.MAX_ATTEMPTS, autoRetryExhausted = true))
                    log("Auto-reconnect paused after ${RecoveryBackoff.MAX_ATTEMPTS} attempts — tap Reconnect to continue")
                    break
                }
                setStatus(st.copy(attempt = recoveryAttempt))
                if (!firstWaitLogged) { firstWaitLogged = true; log("Waiting for adapter reconnection (auto-retry ${recoveryAttempt}/${RecoveryBackoff.MAX_ATTEMPTS})…") }
                delay(RecoveryBackoff.delayForAttempt(recoveryAttempt))
                continue
            }
            val key = UsbPresence.key(target)
            if (!usbManager.hasPermission(target)) {
                if (key in permissionDeniedKeys) {
                    setStatus(st.copy(permissionDenied = true, attempt = recoveryAttempt))
                    log("USB permission denied — tap Reconnect to grant permission")
                    break
                }
                log("Requesting USB permission for reconnected adapter…")
                val ok = requestPermissionBlocking(target, 20000)
                if (!ok) {
                    permissionDeniedKeys.add(key)
                    setStatus(st.copy(permissionDenied = true, attempt = recoveryAttempt))
                    log("USB permission denied — tap Reconnect to grant permission")
                    break
                }
            }
            if (loading || activeDevice != null) { delay(200); continue }
            if (recoveryAttempt == 0) log("Adapter reattached — reloading driver & firmware…")
            performLoad(target, isRecovery = true)
            if (usbStatus !is UsbStatus.Disconnected) break
            recoveryAttempt++
            if (RecoveryBackoff.isExhausted(recoveryAttempt)) {
                val cur = usbStatus as? UsbStatus.Disconnected
                if (cur != null) setStatus(cur.copy(attempt = RecoveryBackoff.MAX_ATTEMPTS, autoRetryExhausted = true))
                log("Auto-reconnect paused after ${RecoveryBackoff.MAX_ATTEMPTS} attempts — tap Reconnect to continue")
                break
            }
            val cur = usbStatus as? UsbStatus.Disconnected
            if (cur != null) setStatus(cur.copy(attempt = recoveryAttempt))
            delay(RecoveryBackoff.delayForAttempt(recoveryAttempt))
        }
    }

    private suspend fun startConnectFlow(device: UsbDevice) {
        synchronized(loadLock) {
            if (loading || connecting || activeDevice != null) return
            connecting = true
        }
        try {
            val info = deviceInfoFor(device) ?: return
            if (settings.preferredVidPid != info.vidPid) { settings = settings.copy(preferredVidPid = info.vidPid); markDirty() }
            if (!usbManager.hasPermission(device)) {
                if (usbStatus !is UsbStatus.Loading) setStatus(UsbStatus.PermissionRequired(info))
                log("Requesting USB permission for ${info.label} (${info.vidPid})…")
                val granted = requestPermissionBlocking(device, 20000)
                if (!granted) {
                    log("USB permission denied")
                    if (activeDevice == null) setStatus(UsbStatus.PermissionRequired(info))
                    return
                }
            }
            performLoad(device, isRecovery = false)
        } finally {
            connecting = false
        }
    }

    fun requestCurrentPermission() {
        scope.launch {
            val st = usbStatus
            if (st is UsbStatus.Disconnected) { manualReconnect(); return@launch }
            val info = when (st) {
                is UsbStatus.PermissionRequired -> st.device
                is UsbStatus.Failed -> st.device
                else -> deviceInfo
            } ?: return@launch
            val dev = usbManager.deviceList.values.firstOrNull { UsbPresence.key(it) == info.deviceKey }
                ?: pickPreferredTarget(usbManager.deviceList.values.filter { SupportedDevices.lookup(it) != null }, info)
            if (dev != null) startConnectFlow(dev)
        }
    }

    fun retryConnection() {
        scope.launch {
            if (usbStatus is UsbStatus.Disconnected) { manualReconnect(); return@launch }
            UsbPresence.refresh(usbManager)
            val supported = usbManager.deviceList.values.filter { SupportedDevices.lookup(it) != null }
            val st = usbStatus
            if (st is UsbStatus.Failed) {
                val target = supported.firstOrNull { dev ->
                    val info = st.device
                    info == null || UsbPresence.key(dev) == info.deviceKey
                } ?: pickPreferredTarget(supported, st.device)
                if (target != null) startConnectFlow(target)
            } else if (st is UsbStatus.NoDevice) {
                pickPreferredTarget(supported, null)?.let { startConnectFlow(it) }
            } else if (st is UsbStatus.PermissionRequired) {
                val target = supported.firstOrNull { UsbPresence.key(it) == st.device.deviceKey } ?: pickPreferredTarget(supported, st.device)
                if (target != null) startConnectFlow(target)
            }
        }
    }

    fun shutdownSession() {
        scope.launch {
            sessionClosed = true
            stopCampaignInternal()
            stopHopper()
            recoveryJob?.cancel(); recoveryJob = null
            val d = driver; val h = handle
            closeAllCards()
            driver = null; handle = null; activeDevice = null; chip = null; macAddress = null; currentChannel = null
            loading = false; connecting = false
            try { d?.close() } catch (_: Exception) { }
            try { h?.close() } catch (_: Exception) { }
            saveState()
            setStatus(UsbStatus.NoDevice)
            log("Session stopped")
            saveState()
            WifiSessionService.stop(app)
            publishNow()
            sessionClosed = false
        }
    }

    private fun openHandle(device: UsbDevice): UsbHandle? {
        val conn = usbManager.openDevice(device) ?: return null
        return UsbHandle(usbManager, device, conn)
    }

    private fun pickInterface(device: UsbDevice, chip: ChipKind): UsbInterface {
        val list = (0 until device.interfaceCount).map { device.getInterface(it) }
        if (chip == ChipKind.RTL8821AU || chip == ChipKind.RTL8821CU || chip == ChipKind.RTL8192CU) return list.firstOrNull { it.interfaceClass == 0xFF } ?: list.first()
        return list.first()
    }

    private fun loadAsset(name: String): ByteArray = app.assets.open(name).use { it.readBytes() }

    private suspend fun performLoad(device: UsbDevice, isRecovery: Boolean, attempt: Int = 0) {
        synchronized(loadLock) {
            if (loading) return
            loading = true
        }
        val info = deviceInfoFor(device) ?: run { loading = false; return }
        deviceInfo = info
        setStatus(UsbStatus.Loading(info, 0f, "Opening USB device..."))
        log("[LOAD] ${info.label} (${info.vidPid}) — opening USB")
        var newHandle: UsbHandle? = null
        var newDriver: WifiDriver? = null
        try {
            UsbPresence.markAttached(device)
            newHandle = openHandle(device) ?: throw BringUpException("open", "openDevice failed (permission?)")
            val intf = pickInterface(device, info.chip)
            newDriver = when (info.chip) {
                ChipKind.RTL8821AU -> Rtl8821auDriver(newHandle, intf) { loadAsset("firmware/rtl8821au_fw.bin") }
                ChipKind.RTL8821CU -> Rtl8821cuDriver(newHandle, intf) { loadAsset("firmware/rtl8821cu_fw_nic.bin") }
                ChipKind.MT7601U -> Mt7601uDriver(newHandle, intf) { loadAsset("firmware/mt7601u.bin") }
                ChipKind.AR9271 -> Ar9271Driver(newHandle, intf, { loadAsset("firmware/htc_9271-1.4.0.fw") }, reconnector)
                ChipKind.RTL8192CU -> Rtl8192cuDriver(newHandle, intf) { name -> loadAsset("firmware/$name") }
            }
            var driverKey = UsbPresence.key(device)
            newDriver.setFrameSink { pkt -> onDriverPacket(pkt, driverKey) }
            newDriver.setRawFrameListener { raw -> onRawFrame(raw) }
            newDriver.setDisconnectListener { e -> scope.launch { handleCardLoss(driverKey, "Adapter error: ${e.message ?: e.javaClass.simpleName}") } }
            var lastLogged = ""
            newDriver.connect { p, msg ->
                setStatus(UsbStatus.Loading(info, p, msg))
                if (msg != lastLogged) { lastLogged = msg; log("[LOAD] ${(p * 100).toInt()}% $msg") }
            }
            if (sessionClosed) {
                try { newDriver.close() } catch (_: Exception) { }
                loading = false
                return
            }
            val connectedDev = newDriver.currentUsbDevice ?: device
            val connectedInfo = deviceInfoFor(connectedDev) ?: info
            val connectedKey = UsbPresence.key(connectedDev)
            driverKey = connectedKey
            ackCounts.clear()
            closeAllCards()
            activeDevice = connectedDev
            deviceInfo = connectedInfo
            handle = newHandle
            driver = newDriver
            chip = info.chip
            macAddress = newDriver.macAddress
            supports5G = newDriver.supports5G
            supportedDeviceChannels = newDriver.supportedChannels
            recomputeScanChannels()
            val slot = CardSlot(connectedKey, connectedDev, connectedInfo, newHandle, newDriver, macAddress, info.chip, newDriver.supportedChannels)
            slot.currentChannel = scanChannels.firstOrNull() ?: 1
            slot.scanChannels = scanChannels
            cards[connectedKey] = slot
            primaryCardKey = connectedKey
            currentChannel = slot.currentChannel
            if (settings.preferredVidPid != connectedInfo.vidPid) { settings = settings.copy(preferredVidPid = connectedInfo.vidPid); markDirty() }
            if (usbStatus is UsbStatus.Disconnected) { recoveryAttempt = 0 }
            setStatus(UsbStatus.Scanning(connectedInfo, macAddress, supports5G, scanChannels))
            val bands = if (supports5G) "2.4G+5G" else "2.4G"
            log("Loaded ${info.chip.label} MAC=${macAddress ?: "?"} ($bands, ${scanChannels.size} channels)")
            log("Scanning with 1 device: ${info.chip.label} ($bands)")
            dirty = true
            startHopper()
            publishNow()
            scope.launch { attachRemainingAdapters() }
        } catch (e: Exception) {
            try { newDriver?.close() } catch (_: Exception) { }
            if (newDriver == null) try { newHandle?.close() } catch (_: Exception) { }
            activeDevice = null; handle = null; driver = null; chip = null
            val msg = e.message ?: e.javaClass.simpleName
            log("✗ Load failed: $msg")
            if (attempt < 2 && (e is BringUpException && (e.stage == "claim" || e.stage == "open")) && UsbPresence.isAttached(device)) {
                log("[LOAD] USB interface claim/open failed — retrying with a fresh handle (${attempt + 1}/2)…")
                try { delay(350L * (attempt + 1)) } catch (_: CancellationException) { throw CancellationException() }
                UsbPresence.refresh(usbManager)
                loading = false
                if (usbManager.hasPermission(device)) {
                    performLoad(device, isRecovery, attempt + 1)
                    return
                } else {
                    log("[LOAD] USB permission missing after dialog — requesting again")
                    val info2 = deviceInfoFor(device) ?: info
                    setStatus(UsbStatus.PermissionRequired(info2))
                    loading = false
                    return
                }
            }
            if (isRecovery || !UsbPresence.isAttached(device)) {
                val prevAttempt = (usbStatus as? UsbStatus.Disconnected)?.attempt ?: recoveryAttempt
                setStatus(UsbStatus.Disconnected(info, msg, attempt = prevAttempt))
                if (!isRecovery) startRecovery()
            } else {
                setStatus(UsbStatus.Failed(info, msg))
            }
        } finally {
            loading = false
            publishNow()
        }
    }

    private fun handleHandshakeCaptured(ap: AccessPoint, hs: Handshake) {
        try {
            val result = captureFiles.saveHandshake(ap, hs)
            if (result != null) {
                if (result.wasNew) log("✓ Handshake saved: ${result.path.name} (${hs.messagesLabel})")
                refreshVault()
                markDirty()
            }
        } catch (e: Exception) { log("✗ Handshake save failed: ${e.message}") }
    }

    private fun handlePmkidCaptured(ap: AccessPoint, hs: Handshake) {
        try {
            val result = captureFiles.savePmkid(ap, hs)
            if (result != null) {
                if (result.wasNew) log("✓ PMKID saved: ${result.path.name} (${hs.pmkid?.hex()})")
                refreshVault()
            } else {
                log("[PMKID] ${ap.bssid} captured but not crackable (AKM=${hs.pmkidAkm}) or hidden SSID")
            }
            markDirty()
        } catch (e: Exception) { log("✗ PMKID save failed: ${e.message}") }
    }

    private fun handleSaeCaptured(ap: AccessPoint, commit: SaeCommit) {
        try {
            val clientMac = commit.receiver.joinToString(":") { "%02x".format(it.toInt() and 0xFF) }
            val recovery = try { SaeRecovery.recover(commit) } catch (e: Exception) {
                log("[SAE] PWE recovery error: ${e.message}"); null
            }
            val pwe = recovery?.let {
                SaePweData(
                    lfsrState = java.math.BigInteger.valueOf(it.state),
                    mask = it.mask, pweX = it.pweX, pweY = it.pweY
                )
            }
            if (pwe?.pweX == null) {
                log("[SAE] PWE recovery failed for scalar ${commit.scalar.toString(16).padStart(64, '0').take(16)}… — capture not saved (no .hc49800)")
                return
            }
            log("✓ SAE PWE recovered: state=0x${pwe.lfsrState?.toString(16)?.padStart(8, '0')} pwe_x=${itHex(pwe.pweX)}…")
            val result = captureFiles.saveSae(ap, commit, clientMac, pwe)
            if (result == null) {
                log("[SAE] capture not saved (missing SSID or PWE)")
                return
            }
            log("✓ SAE capture saved: ${result.path.name} + .hc49800 (${result.lines.firstOrNull()?.take(48)}…)")
            refreshVault()
            markDirty()
        } catch (e: Exception) { log("✗ SAE save failed: ${e.message}") }
    }

    private fun itHex(v: java.math.BigInteger?): String = v?.toString(16)?.padStart(64, '0') ?: "?"

    // ---- RX dispatch ----
    private fun onRawFrame(raw: ByteArray) {
        if (raw.size == 10 && (raw[0].toInt() and 0xFF) == 0xD4) {
            val ra = li.power.app.wifitandroid.dot11.macBytesToStr(raw, 4)
            ackCounts.computeIfAbsent(ra) { AtomicInteger() }.incrementAndGet()
        }
    }

    override fun recordCredential(type: String, ap: AccessPoint, value: String, extra: String?) {
        try {
            val res = captureFiles.saveCredential(type, ap, value, extra)
            log("✓ $type credential saved: ${res.path.name} (${if (type == "WPS_PIN") "WPS PIN" else type})")
            refreshVault()
            markDirty()
        } catch (e: Exception) { log("✗ credential save failed: ${e.message}") }
    }

    override fun ackCountFor(mac: ByteArray): Int =
        ackCounts[li.power.app.wifitandroid.dot11.macBytesToStr(mac)]?.get() ?: 0

    private fun onDriverPacket(pkt: Packet, cardKey: String? = null) {
        val key = cardKey ?: primaryCardKey ?: "primary"
        val slot = cards[key]
        val ch = slot?.currentChannel ?: currentChannel ?: 1
        try { sink.update(pkt, ch, cardId = key) } catch (e: Exception) {
            android.util.Log.e("WifitAndroid", "sink update failed", e)
        }
        dirty = true
        for (cb in frameObservers) { try { cb(pkt) } catch (_: Exception) { } }
    }

    // ---- Hopper (multi-card) ----
    private fun filteredChannels(slot: CardSlot): List<Int> {
        val s = settings
        val out = slot.supportedChannels.filter { (s.dfsEnabled || it !in CHANNELS_DFS) && it !in s.disabledChannels }
        return if (out.isEmpty()) slot.supportedChannels else out
    }

    private fun slotOrder(): List<CardSlot> {
        val pk = primaryCardKey
        return cards.values.sortedWith(compareBy<CardSlot>({ if (it.key == pk) 0 else 1 }, { it.key }))
    }

    private fun effectiveSlotChannels(slot: CardSlot): List<Int> {
        val ordered = slotOrder()
        val idx = ordered.indexOfFirst { it.key == slot.key }.let { if (it < 0) 0 else it }
        return ChannelPlan.assign(filteredChannels(slot), idx, maxOf(ordered.size, 1))
    }

    private fun startSlotHopper(slot: CardSlot) {
        slot.hopperJob?.cancel()
        slot.hopperJob = scope.launch {
            while (currentCoroutineContext().isActive && cards[slot.key] === slot) {
                val s = settings
                if (slot.leaseActive || focusChannelLease || s.paused) { delay(20); continue }
                val channels = effectiveSlotChannels(slot)
                slot.scanChannels = channels
                if (channels.isEmpty()) { delay(100); continue }
                var broke = false
                for (ch in channels) {
                    if (slot.leaseActive || focusChannelLease || settings.paused) break
                    if (!currentCoroutineContext().isActive || cards[slot.key] !== slot) break
                    val d = slot.driver
                    var tuned = false
                    try {
                        hopperLock.withLock {
                            if (!slot.leaseActive && !focusChannelLease && !settings.paused && cards[slot.key] === slot) {
                                sink.onChannelScanStart(ch)
                                d.setChannel(ch, true)
                                slot.currentChannel = ch
                                if (slot.key == primaryCardKey) currentChannel = ch
                                tuned = true
                            }
                        }
                    } catch (e: CancellationException) { throw e }
                    catch (e: UsbGoneException) {
                        handleCardLoss(slot.key, "USB adapter disconnected")
                        broke = true; break
                    } catch (e: Exception) {
                        log("[SCAN] ${slot.info.chip.label} ch $ch: ${e.message}")
                    }
                    delay(settings.dwellMs.coerceIn(50L, 5000L))
                    if (tuned && !slot.leaseActive && !focusChannelLease && !settings.paused &&
                        cards[slot.key] === slot && slot.currentChannel == ch) {
                        sink.onChannelScanEnd(ch)
                    }
                }
                if (broke) break
            }
        }
    }

    private fun startHopper() {
        stopHopper()
        if (settings.paused) return
        for (slot in cards.values.toList()) startSlotHopper(slot)
    }

    private fun cancelHoppersForPause() {
        for (slot in cards.values) {
            slot.hopperJob?.cancel(); slot.hopperJob = null
        }
        hopperJob?.cancel(); hopperJob = null
    }

    private fun resumeHoppers() {
        if (settings.paused) return
        for (slot in cards.values) {
            if (slot.hopperJob == null) startSlotHopper(slot)
        }
    }

    private fun restartHoppersForPlan() {
        for (slot in cards.values) {
            slot.hopperJob?.cancel()
            slot.hopperJob = null
            startSlotHopper(slot)
        }
    }

    private fun stopHopper() {
        for (slot in cards.values) {
            slot.hopperJob?.cancel(); slot.hopperJob = null
            slot.leaseActive = false
        }
        hopperJob?.cancel()
        hopperJob = null
        channelLeaseActive = false
        leasedCardKey = null
    }

    private suspend fun handleLoss(reason: String) {
        val cur = usbStatus
        if (cur is UsbStatus.Disconnected || cur is UsbStatus.NoDevice) return
        val info = deviceInfo ?: (cur as? UsbStatus.Scanning)?.device
        log("⚠ $reason — waiting for reconnection…")
        stopCampaignInternal()
        stopHopper()
        recoveryJob?.cancel(); recoveryJob = null
        val d = driver; val h = handle
        closeAllCards()
        driver = null; handle = null; activeDevice = null; chip = null; macAddress = null; currentChannel = null
        if (cards.isEmpty()) {
            try { d?.close() } catch (_: Exception) { }
            try { h?.close() } catch (_: Exception) { }
        }
        recoveryAttempt = 0
        setStatus(UsbStatus.Disconnected(info, reason, attempt = 0))
        markDirty(); saveState()
        publishNow()
        startRecovery()
    }

    private fun updateFocusPark() {
        val b = focusedBssid
        if (b == null) {
            if (focusChannelLease || focusParkedBssid != null) {
                focusChannelLease = false
                focusParkedBssid = null
                focusParkedChannel = null
                focusParkJob?.cancel(); focusParkJob = null
            }
            return
        }
        val ap = sink.getAp(b) ?: return
        if (focusChannelLease && focusParkedBssid == b && focusParkedChannel == ap.channel) return
        focusChannelLease = true
        focusParkedBssid = b
        focusParkedChannel = ap.channel
        focusParkJob?.cancel()
        focusParkJob = scope.launch {
            hopperLock.withLock {
                for (slot in cards.values.toList()) {
                    if (slot.leaseActive) continue
                    try {
                        if (slot.currentChannel != ap.channel) slot.driver.setChannel(ap.channel, false)
                        slot.currentChannel = ap.channel
                        if (slot.key == primaryCardKey) currentChannel = ap.channel
                    } catch (e: CancellationException) { throw e }
                    catch (e: Exception) { log("[FOCUS] tune ch ${ap.channel} failed: ${e.message}") }
                }
            }
            dirty = true
            publishNow()
        }
    }

    fun setFocus(bssid: String?) {
        if (focusedBssid != bssid) {
            focusedBssid = bssid
            lastEvent = null
            lastRateBssid = null; lastCounters = PacketCounters(); lastRateTime = 0
            if (bssid != null) {
                val ap = sink.getAp(bssid)
                if (ap != null) log("[FOCUS] ${ap.ssid ?: "<Hidden>"} (${ap.bssid}) ch ${ap.channel} ${ap.encryption}")
            }
            updateFocusPark()
            markDirty()
            scope.launch { publishNow() }
        }
    }

    // ---- CampaignHost ----
    override val driverOrNull: WifiDriver? get() = txSlot()?.driver ?: driver

    override fun addFrameObserver(cb: (Packet) -> Unit): AutoCloseable {
        frameObservers.add(cb)
        return AutoCloseable { frameObservers.remove(cb) }
    }

    override suspend fun acquireChannel(channel: Int) {
        val slot = txSlot() ?: throw IllegalStateException("driver not ready")
        channelLeaseActive = true
        slot.leaseActive = true
        leasedCardKey = slot.key
        hopperLock.withLock {
            if (slot.currentChannel != channel) {
                slot.driver.setChannel(channel, false)
                slot.currentChannel = channel
            }
            if (slot.key == primaryCardKey) currentChannel = channel
        }
    }

    override fun releaseChannel() {
        val key = leasedCardKey
        if (key != null) cards[key]?.leaseActive = false
        else txSlot()?.leaseActive = false
        leasedCardKey = null
        channelLeaseActive = false
        if (focusedBssid != null) {
            focusParkedBssid = null; focusParkedChannel = null
            updateFocusPark()
        }
        if (!settings.paused) {
            for (slot in cards.values) if (slot.hopperJob == null) startSlotHopper(slot)
        }
    }

    override fun sendFrame(frame: ByteArray) {
        val d = txSlot()?.driver ?: driver
        d?.injectFrame(frame)
        sink.recordTx(frame)
        dirty = true
    }

    override fun recordInjectedFrame(frame: ByteArray) {
        try {
            val p = li.power.app.wifitandroid.dot11.WlanFrameParser.parse80211Frame(frame, 0) ?: return
            sink.update(p, currentChannel ?: 1)
        } catch (_: Exception) { }
    }

    override fun registerOwnMac(mac: String) { sink.registerOwnMac(mac) }
    override fun unregisterOwnMac(mac: String) { sink.unregisterOwnMac(mac) }

    override fun setCampaignStatus(name: String?, label: String, running: Boolean) {
        campaignState = CampaignState(name, label, running)
        dirty = true
    }

    private fun startCampaign(name: String, label: String, ap: AccessPoint, block: (CampaignHost, AccessPoint) -> Job) {
        val st = usbStatus
        if (st !is UsbStatus.Scanning) { log("✗ No adapter ready"); return }
        if (campaignJob?.isActive == true) { log("✗ Another campaign is already running"); return }
        stopFlag.set(false)
        campaignState = CampaignState(name, label, true)
        val job = block(this, ap)
        campaignJob = job
        job.invokeOnCompletion {
            scope.launch {
                if (campaignJob === job) {
                    campaignJob = null
                    campaignState = CampaignState()
                    channelLeaseActive = false
                    markDirty()
                    publishNow()
                }
            }
        }
        dirty = true
        scope.launch { publishNow() }
    }

    private fun stopCampaignInternal() {
        stopFlag.set(true)
        campaignJob?.cancel()
        campaignJob = null
        campaignState = CampaignState()
        channelLeaseActive = false
    }

    fun stopCampaign() {
        stopCampaignInternal()
        scope.launch { publishNow() }
    }

    fun startPmkid(ap: AccessPoint) {
        val g = CampaignGating.pmkid(ap)
        if (!g.ok) { log("[PMKID] ${g.reason}"); return }
        startCampaign("pmkid", "● PMKID", ap) { host, a -> Campaigns.startPmkid(host, a) }
    }
    fun startSae(ap: AccessPoint) {
        val g = CampaignGating.sae(ap)
        if (!g.ok) { log("[SAE] ${g.reason}"); return }
        startCampaign("sae", "● SAEnguine", ap) { host, a -> Campaigns.startSae(host, a) }
    }

    fun startDecloak(ap: AccessPoint) {
        val g = CampaignGating.decloak(ap)
        if (!g.ok) { log("[Decloak] ${g.reason}"); return }
        startCampaign("decloak", "● Decloak", ap) { host, a -> DecloakCampaign.start(host, a) }
    }
    fun startEvilTwin(ap: AccessPoint) {
        val g = CampaignGating.evilTwin(ap)
        if (!g.ok) { log("[EvilTwin] ${g.reason}"); return }
        startCampaign("eviltwin", "● EvilTwin", ap) { host, a -> EvilTwinCampaign.start(host, a) }
    }

    private fun startWpsCampaign(name: String, label: String, ap: AccessPoint, block: (CampaignHost, AccessPoint) -> Job) {
        val g = CampaignGating.wps(ap)
        if (!g.ok) { log("$label: ${g.reason}"); return }
        startCampaign(name, label, ap, block)
    }
    fun startWpsM1(ap: AccessPoint) = startWpsCampaign("wps", "● WPS M1", ap) { h, a -> WpsCampaigns.startM1(h, a) }
    fun startWpsPbc(ap: AccessPoint) = startWpsCampaign("wps", "● WPS PBC", ap) { h, a -> WpsCampaigns.startPbc(h, a) }
    fun startWpsPin(ap: AccessPoint) = startWpsCampaign("wps", "● WPS PIN", ap) { h, a -> WpsCampaigns.startPin(h, a) }
    fun startWpsPixie(ap: AccessPoint) = startWpsCampaign("wps", "● WPS Pixie", ap) { h, a -> WpsCampaigns.startPixie(h, a) }

    private fun startWepCampaign(name: String, label: String, ap: AccessPoint, block: (CampaignHost, AccessPoint) -> Job) {
        val g = CampaignGating.wep(ap)
        if (!g.ok) { log("$label: ${g.reason}"); return }
        startCampaign(name, label, ap, block)
    }
    fun startWepFakeAuth(ap: AccessPoint) = startWepCampaign("wep", "● WEP FakeAuth", ap) { h, a -> WepCampaigns.startFakeAuth(h, a) }
    fun startWepArpReplay(ap: AccessPoint) = startWepCampaign("wep", "● WEP ARP Replay", ap) { h, a -> WepCampaigns.startArpReplay(h, a) }
    fun startWepChopChop(ap: AccessPoint) = startWepCampaign("wep", "● WEP ChopChop", ap) { h, a -> WepCampaigns.startChopChop(h, a) }
    fun startWepCrack(ap: AccessPoint) = startWepCampaign("wep", "● WEP Crack", ap) { h, a -> WepCampaigns.startCrack(h, a) }

    fun toggleAutoDeauth(ap: AccessPoint) {
        if (campaignState.running && campaignState.name == "deauth") { stopCampaign(); return }
        val g = CampaignGating.autoDeauth(ap)
        if (!g.ok) { log("[Deauth] ${g.reason}"); return }
        startCampaign("deauth", "● AutoDeauth", ap) { host, a -> Campaigns.startAutoDeauth(host, a) }
    }

    fun deauthBroadcast(ap: AccessPoint) = startCampaign("deauth", "● Deauth All", ap) { host, a -> Campaigns.startDeauthBroadcast(host, a) }
    fun deauthClient(ap: AccessPoint, clientMac: String) = startCampaign("deauth", "● Deauth $clientMac", ap) { host, a -> Campaigns.startDeauthClient(host, a, clientMac) }

    // ---- Vault & cracking ----
    fun refreshVault() {
        try {
            val captures = vault.refresh()
            val manual = vault.credentials()
            _vaultUi.update { it.copy(captures = captures, credentials = manual, manualCredentials = manual) }
        } catch (_: Exception) { }
    }

    private fun saveCrackedCredential(kind: String, bssid: String, ssid: String?, value: String, extra: String) {
        val ap = AccessPoint(bssid).apply {
            this.ssid = ssid
            this.ssidBytes = ssid?.toByteArray(Charsets.UTF_8)
        }
        try {
            val res = captureFiles.saveCredential(kind, ap, value, extra)
            log("✓ $kind cracked: \"${ssid ?: "?"}\" → $value ($extra, ${res.path.name})")
        } catch (e: Exception) { log("✗ credential save failed: ${e.message}") }
        try { vault.addCredential(kind, ssid, bssid, value, extra) } catch (_: Exception) { }
        refreshVault()
        markDirty()
    }

    fun addManualCredential(kind: String, ssid: String?, bssid: String?, value: String, note: String? = null): Boolean {
        val k = kind.trim().uppercase()
        val v = value.trim()
        if (v.isEmpty()) { log("[VAULT] credential value is empty"); return false }
        if (k == "WPA_PSK" && !WpaCrypto.isValidPsk(v) && !(v.length == 64 && WpaCrypto.isHex(v))) {
            log("[VAULT] invalid WPA PSK (need 8..63 chars or 64 hex PMK)")
            return false
        }
        val added = vault.addCredential(k, ssid?.takeIf { it.isNotEmpty() }, bssid?.takeIf { it.isNotEmpty() }, v, note?.takeIf { it.isNotEmpty() })
        if (added == null) { log("[VAULT] failed to save credential"); return false }
        log("✓ [VAULT] credential added: $k ${ssid ?: ""} ${bssid ?: ""} = $v")
        refreshVault()
        return true
    }

    fun deleteManualCredential(id: String): Boolean {
        val ok = vault.deleteCredential(id)
        if (ok) { log("[VAULT] credential deleted"); refreshVault() }
        return ok
    }

    fun vaultFileFor(item: VaultCaptureItem): java.io.File? = vault.fileFor(item)

    fun deleteVaultCapture(item: VaultCaptureItem): Boolean {
        val ok = vault.deleteCapture(item)
        if (ok) { log("[VAULT] capture deleted: ${item.fileName}"); refreshVault() }
        return ok
    }

    private fun maybeAutoCrack(ap: AccessPoint) {
        if (!settings.autoCrackEnabled) return
        val b = ap.bssid.lowercase()
        if (!autoCrackedAps.add(b)) return
        val lines = vault.allHcLines().filter { it.bssid.equals(b, true) }
        if (lines.isEmpty()) return
        if (crackJob?.isActive == true) { autoCrackPending = true; return }
        log("[AUTO-CRACK] ${ap.ssid ?: b}: launching CPU crack (${lines.size} line(s))")
        startCpuCrack(settings.autoCrackWordlists, settings.autoCrackDefaults, settings.autoCrackSsidVariants, true, "AUTO")
    }

    fun startCpuCrack(
        wordlists: List<String> = settings.autoCrackWordlists,
        defaults: Boolean = settings.autoCrackDefaults,
        ssidVariants: Boolean = settings.autoCrackSsidVariants,
        probed: Boolean = true,
        trigger: String = "CPU"
    ) {
        if (crackJob?.isActive == true) { log("[CRACK] another CPU crack job is already running"); return }
        val lines = vault.allHcLines()
        if (lines.isEmpty()) { log("[CRACK] no .hc22000 captures in vault"); return }
        val defaultList = if (defaults) {
            try { String(loadAsset("default_passwords.txt"), Charsets.UTF_8).lines().map { it.trim() }.filter { it.isNotEmpty() && WpaCrypto.isValidPsk(it) } }
            catch (_: Exception) { emptyList() }
        } else emptyList()
        val config = CrackerConfig(
            wordlists = wordlists, defaultPasswords = defaults, ssidVariants = ssidVariants,
            probedSsidPasswords = probed, probedSsids = if (probed) sink.probedSsids.toList() else emptyList(),
            defaultPasswordList = defaultList
        )
        crackStop.set(false)
        _vaultUi.update { it.copy(jobRunning = true, jobName = "CPU Crack", jobStatus = "Starting...", progressTried = 0, progressTotal = 0, keys = emptyList()) }
        val job = scope.launch {
            var status = ""
            try {
                val result = CpuCracker.crack(lines, config, { crackStop.get() }) { prog ->
                    _vaultUi.update { it.copy(progressTried = prog.tried, progressTotal = prog.total, jobStatus = "Trying: ${prog.source} (${prog.tried})") }
                }
                val byRaw = lines.associateBy { it.raw }
                val seen = HashSet<String>()
                val keys = ArrayList<String>()
                for ((raw, psk) in result.cracked) {
                    val line = byRaw[raw] ?: continue
                    if (!seen.add(line.bssid + "|" + psk)) continue
                    if (psk !in keys) keys.add(psk)
                    val ssidText = runCatching { String(line.ssidBytes, Charsets.UTF_8) }.getOrDefault("").ifEmpty { null }
                    saveCrackedCredential("WPA_PSK", line.bssid, ssidText, psk, "$trigger ${line.pairLabel}")
                }
                status = when {
                    result.error != null -> "Error: ${result.error}"
                    keys.isNotEmpty() -> "Cracked! ${keys.joinToString(", ")}"
                    result.stopped -> "Stopped (tried ${result.tried})"
                    else -> "Exhausted (tried ${result.tried})"
                }
                log("[CRACK] $status")
            } catch (e: CancellationException) {
                status = "Stopped"
                throw e
            } catch (e: Exception) {
                status = "Error: ${e.message}"
                log("[CRACK] error: ${e.message}")
            } finally {
                _vaultUi.update { it.copy(jobRunning = false, jobStatus = status, keys = it.keys) }
            }
        }
        crackJob = job
        job.invokeOnCompletion {
            if (crackJob === job) crackJob = null
            _vaultUi.update { it.copy(jobRunning = false) }
            if (autoCrackPending) {
                autoCrackPending = false
                if (settings.autoCrackEnabled) scope.launch { maybeAutoCrackRetry() }
            }
        }
    }

    private fun maybeAutoCrackRetry() {
        val lines = vault.allHcLines()
        val pending = lines.map { it.bssid.lowercase() }.distinct().filter { it !in autoCrackedAps }
        if (pending.isEmpty() || !settings.autoCrackEnabled) return
        val b = pending.first()
        autoCrackedAps.add(b)
        startCpuCrack(settings.autoCrackWordlists, settings.autoCrackDefaults, settings.autoCrackSsidVariants, true, "AUTO")
    }

    fun stopCpuCrack() {
        crackStop.set(true)
        crackJob?.cancel()
        log("[CRACK] stop requested")
        _vaultUi.update { it.copy(jobRunning = false, jobStatus = "Stopped") }
    }

    fun startHashcat(executable: String, rawArgs: String, wordlistPaths: List<String>) {
        if (hashcatJob?.isActive == true) { log("[HASHCAT] already running"); return }
        val lines = vault.allHcLines()
        if (lines.isEmpty()) { log("[HASHCAT] no .hc22000 captures in vault"); return }
        val exe = executable.trim()
        if (exe.isEmpty()) { log("[HASHCAT] executable path is empty — set hashcat path in Vault"); return }
        val wordlists = PasswordSources.expandWordlists(wordlistPaths)
        if (wordlists.isEmpty()) { log("[HASHCAT] no wordlist files found (${wordlistPaths})"); return }
        val hashFile = File(app.filesDir, "hashcat_${System.currentTimeMillis()}.hc22000")
        val potfile = File(app.filesDir, "hashcat_${System.currentTimeMillis()}.potfile")
        try { hashFile.writeText(HashcatTool.hashFileText(lines)) } catch (e: Exception) { log("[HASHCAT] hash write failed: ${e.message}"); return }
        if (potfile.exists()) potfile.delete()
        val cmd = HashcatTool.buildCommand(HashcatConfig(exe, HashcatTool.shellSplit(rawArgs), potfile.absolutePath, hashFile.absolutePath, wordlists.first()))
        log("[HASHCAT] launch: ${cmd.joinToString(" ")}")
        _vaultUi.update { it.copy(jobRunning = true, jobName = "Hashcat", jobStatus = "Launching...", progressTried = 0, progressTotal = 0, keys = emptyList()) }
        val job = scope.launch {
            var status = ""
            try {
                val pb = ProcessBuilder(cmd)
                File(exe).absoluteFile.parentFile?.let { if (it.isDirectory) pb.directory(it) }
                val proc = pb.redirectErrorStream(true).start()
                hashcatProcess = proc
                val reader = proc.inputStream.bufferedReader()
                var line: String?
                var lastStatus = ""
                while (true) {
                    line = reader.readLine() ?: break
                    val prog = HashcatTool.parseProgressLine(line)
                    if (prog != null) {
                        if (prog.status != lastStatus) { lastStatus = prog.status; log("[HASHCAT] ${prog.status}") }
                        _vaultUi.update { it.copy(jobStatus = prog.status, progressTried = prog.progress ?: it.progressTried, progressTotal = prog.total ?: it.progressTotal) }
                    }
                }
                val code = proc.waitFor()
                val potText = if (potfile.isFile) potfile.readText() else ""
                val matches = HashcatTool.potfileMatches(lines, potText)
                val seen = HashSet<String>()
                val keys = ArrayList<String>()
                for ((lineObj, _, plain) in matches) {
                    if (!seen.add(lineObj.bssid + "|" + plain)) continue
                    if (plain !in keys) keys.add(plain)
                    val ssidText = runCatching { String(lineObj.ssidBytes, Charsets.UTF_8) }.getOrDefault("").ifEmpty { null }
                    saveCrackedCredential("WPA_PSK", lineObj.bssid, ssidText, plain, "Hashcat ${lineObj.pairLabel}")
                }
                status = when {
                    keys.isNotEmpty() -> "Cracked! ${keys.joinToString(", ")}"
                    code == 0 -> "Finished (no key)"
                    else -> "Exited $code (no key)"
                }
                log("[HASHCAT] $status")
                _vaultUi.update { it.copy(keys = keys) }
            } catch (e: CancellationException) {
                hashcatProcess?.destroyForcibly()
                status = "Stopped"
                throw e
            } catch (e: Exception) {
                status = "Error: ${e.message}"
                log("[HASHCAT] error: ${e.message}")
            } finally {
                hashcatProcess = null
                _vaultUi.update { it.copy(jobRunning = false, jobStatus = status) }
                try { hashFile.delete() } catch (_: Exception) { }
            }
        }
        hashcatJob = job
        job.invokeOnCompletion {
            if (hashcatJob === job) hashcatJob = null
            _vaultUi.update { it.copy(jobRunning = false) }
        }
    }

    fun stopHashcat() {
        hashcatProcess?.destroyForcibly()
        hashcatJob?.cancel()
        log("[HASHCAT] stop requested")
        _vaultUi.update { it.copy(jobRunning = false, jobStatus = "Stopped") }
    }

    // ---- AR9271 re-enumeration ----
    private val reconnector = object : DeviceReconnector {
        override fun awaitReenumeration(oldDevice: UsbDevice, timeoutMs: Long, progress: (String) -> Unit): UsbHandle? {
            val deadline = System.currentTimeMillis() + timeoutMs
            val oldKey = UsbPresence.key(oldDevice)
            var requested = false
            while (System.currentTimeMillis() < deadline) {
                UsbPresence.refresh(usbManager)
                val candidates = usbManager.deviceList.values.filter { it.vendorId == oldDevice.vendorId && it.productId == oldDevice.productId }
                val candidate = candidates.firstOrNull { UsbPresence.key(it) != oldKey } ?: candidates.firstOrNull()
                if (candidate != null) {
                    if (usbManager.hasPermission(candidate)) return openHandle(candidate)
                    if (!requested) {
                        requested = true
                        progress("Requesting USB permission for re-enumerated AR9271…")
                        if (requestPermissionBlocking(candidate, 15000) && usbManager.hasPermission(candidate)) return openHandle(candidate)
                    }
                }
                try { Thread.sleep(120) } catch (_: InterruptedException) { break }
            }
            return null
        }
    }

    // ---- UI snapshot ----
    private suspend fun publishLoop() {
        while (currentCoroutineContext().isActive) {
            try { publishUi() } catch (_: Exception) { }
            if (dirty) {
                dirty = false
                try { saveState() } catch (_: Exception) { }
            }
            delay(250)
        }
    }

    private suspend fun publishNow() {
        try { publishUi() } catch (_: Exception) { }
    }

    private fun publishUi() {
        updateFocusPark()
        val nowWall = System.currentTimeMillis()
        if (nowWall - lastEvictCheck > 2000) {
            lastEvictCheck = nowWall
            val removed = sink.evictStale(nowWall / 1000.0, 30.0, 60.0)
            if (removed > 0) {
                markDirty()
                val fb = focusedBssid
                if (fb != null && sink.getAp(fb) == null) focusedBssid = null
            }
        }
        val rows = sink.snapshotRows().map {
            it.copy(nickname = settings.nicknames[it.bssid], silenced = it.bssid in settings.silenced)
        }
        val focused = focusedBssid
        val detail = focused?.let { sink.detail(it) }
        val clients = focused?.let { sink.clientsForAp(it) } ?: emptyList()
        val counters = focused?.let { sink.packetSnapshot(it) } ?: PacketCounters()
        val now = System.currentTimeMillis()
        var rates = RateSample()
        if (focused != null) {
            if (lastRateBssid != focused || lastRateTime == 0L) {
                lastRateBssid = focused; lastCounters = counters; lastRateTime = now
            } else {
                val dt = (now - lastRateTime) / 1000.0
                if (dt > 0.05) {
                    fun rate(a: Long, b: Long) = maxOf(0L, a - b) / dt
                    rates = RateSample(
                        rate(counters.beacon, lastCounters.beacon), rate(counters.data, lastCounters.data),
                        rate(counters.eapol, lastCounters.eapol), rate(counters.deauth, lastCounters.deauth),
                        rate(counters.inject, lastCounters.inject), rate(counters.wepIv, lastCounters.wepIv)
                    )
                    lastCounters = counters; lastRateTime = now
                }
            }
        } else {
            lastCounters = PacketCounters(); lastRateTime = 0; lastRateBssid = null
        }
        val sigHist = focused?.let { sink.signalHistory(it) } ?: emptyList()
        val logSnapshot = synchronized(logLock) { logs.toList() }
        val attached = usbManager.deviceList.values.mapNotNull { deviceInfoFor(it) }
        val txKey = txSlot()?.key
        val pk = primaryCardKey
        val cardInfos = slotOrder().map { slot ->
            CardInfo(
                key = slot.key, label = slot.info.label, mac = slot.macAddress, chip = slot.chip,
                currentChannel = slot.currentChannel, scanChannels = effectiveSlotChannels(slot),
                isPrimary = slot.key == pk, isTx = slot.key == txKey
            )
        }
        val st = usbStatus
        val state = AppUiState(
            usb = st,
            logs = logSnapshot,
            rows = rows,
            focusedBssid = focused,
            detail = detail,
            clients = clients,
            counters = counters,
            rates = rates,
            signalHistory = sigHist,
            campaign = campaignState,
            attached = attached,
            currentChannel = currentChannel,
            channels = scanChannels,
            settings = settings,
            activeDeviceKey = activeDevice?.let { UsbPresence.key(it) },
            supportedChannels = supportedDeviceChannels,
            probedSsids = synchronized(sink) { sink.probedSsids.toList() },
            cards = cardInfos,
            lastEvent = lastEvent
        )
        _ui.value = state
    }
}

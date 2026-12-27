package li.power.app.wifitandroid.wlan

import li.power.app.wifitandroid.dot11.*
import li.power.app.wifitandroid.model.*
import li.power.app.wifitandroid.id.OuiDb
import li.power.app.wifitandroid.core.CardSignalMerger
import li.power.app.wifitandroid.core.FrameDeduper
import li.power.app.wifitandroid.crack.HandshakeValidation
import li.power.app.wifitandroid.dot11.wsc.WscMessages
import li.power.app.wifitandroid.dot11.wsc.WscIdentity
import li.power.app.wifitandroid.model.IdSource
import kotlin.math.roundToInt
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArraySet

class PacketStats {
    private val counts = HashMap<String, HashMap<String, Long>>()

    private fun bucket(bssid: String): HashMap<String, Long> =
        counts.getOrPut(bssid) { hashMapOf("beacon" to 0L, "data" to 0L, "wep_iv" to 0L, "inject" to 0L, "deauth" to 0L, "eapol" to 0L) }

    @Synchronized
    fun recordRx(bssid: String, frameType: String) {
        val cls = when (frameType) {
            "beacon" -> "beacon"
            "data", "qos_data" -> "data"
            "wep_data" -> "wep_iv"
            "eapol", "eap" -> "eapol"
            "deauth" -> "deauth"
            else -> return
        }
        val b = bucket(bssid)
        b[cls] = (b[cls] ?: 0) + 1
    }

    @Synchronized
    fun recordTx(bssid: String, isDeauth: Boolean) {
        val b = bucket(bssid)
        val cls = if (isDeauth) "deauth" else "inject"
        b[cls] = (b[cls] ?: 0) + 1
    }

    @Synchronized
    fun remove(bssid: String) { counts.remove(bssid) }

    @Synchronized
    fun snapshot(bssid: String): PacketCounters {
        val b = counts[bssid] ?: return PacketCounters()
        return PacketCounters(
            b["beacon"] ?: 0L, b["data"] ?: 0L, b["wep_iv"] ?: 0L,
            b["inject"] ?: 0L, b["deauth"] ?: 0L, b["eapol"] ?: 0L
        )
    }
}

data class ApRowView(
    val bssid: String,
    val ssid: String?,
    val hidden: Boolean,
    val guessId: String?,
    val channel: Int,
    val frequency: Int,
    val band: String,
    val signal: Int,
    val beacons: Int,
    val beaconRate: Double,
    val clients: Int,
    val encryption: String,
    val encryptionType: EncryptionType,
    val akms: List<String>,
    val wps: Boolean,
    val wpsVersion: String?,
    val wpsLocked: Boolean,
    val chipset: String?,
    val identity: String,
    val hasHandshake: Boolean,
    val hasPmkid: Boolean,
    val hasSae: Boolean,
    val stale: Boolean,
    val lastSeen: Double,
    val pmfPosture: String,
    val wpsConfigMethods: Int,
    val nickname: String? = null,
    val silenced: Boolean = false,
    val vendor: String? = null
)

data class ClientView(val mac: String, val signal: Int, val packets: Int, val akmSelected: Int?, val lastSeen: Double, val bssid: String? = null, val vendor: String? = null)

data class HandshakeView(val clientMac: String, val messages: String, val complete: Boolean, val pmkid: String?, val pmkidAkm: Int?)

data class SaeCommitView(val scalarHex: String, val method: Int, val group: Int)

data class ApDetailView(
    val row: ApRowView,
    val vendorAkmOffered: Boolean,
    val pairwiseCipher: String?,
    val beaconProtection: Boolean,
    val hiddenSsidLen: Int?,
    val wpsManufacturer: String?,
    val wpsModelName: String?,
    val wpsDeviceName: String?,
    val decloakMethod: String?,
    val channelSwitch: ChannelSwitchAnnouncement?,
    val saeH2eOnly: Boolean,
    val handshakes: List<HandshakeView>,
    val saeCommits: List<SaeCommitView>,
    val wepUniqueIvs: Int,
    val signalByCard: Map<String, Int> = emptyMap()
)

class WlanSink {
    private val lock = Any()
    val accessPoints = LinkedHashMap<String, AccessPoint>()
    val clients = LinkedHashMap<String, Client>()
    val ownMacs = CopyOnWriteArraySet<String>()
    val packetStats = PacketStats()
    val wepStore = WepStore()
    private val wepIvs = HashMap<String, HashSet<String>>()
    private val apBeaconTimes = HashMap<String, ArrayDeque<Long>>()
    private val apClients = HashMap<String, LinkedHashSet<String>>()
    private val deduper = FrameDeduper(75L)
    private val apSignalMergers = HashMap<String, CardSignalMerger>()
    private val clientSignalMergers = HashMap<String, CardSignalMerger>()
    val probedSsids = LinkedHashSet<String>()

    var logSink: ((String) -> Unit)? = null
    var onApDiscovered: ((AccessPoint) -> Unit)? = null
    var onPmkidCaptured: ((AccessPoint, Handshake) -> Unit)? = null
    var onHandshakeComplete: ((AccessPoint, Handshake) -> Unit)? = null
    var onSaeCommit: ((AccessPoint, SaeCommit) -> Unit)? = null
    private val completeNotified = HashSet<String>()
    private val pmkidNotified = HashSet<String>()
    private val pmkidM1AwaitingM2 = HashMap<String, EapolPacket>()
    private val assocRequests = HashMap<String, Pair<AssocRequestPacket, Double>>()

    private fun log(line: String) { logSink?.invoke(line) }

    private fun smooth(history: ArrayDeque<Int>, rssi: Int): Int {
        synchronized(history) {
            if (rssi > -100 || history.isEmpty()) {
                if (history.size >= 8) history.removeFirst()
                history.addLast(rssi)
            }
            return history.average().roundToInt()
        }
    }

    private fun recordApSignal(ap: AccessPoint, rssi: Int, cardId: String = "primary") {
        val merger = apSignalMergers.getOrPut(ap.bssid) { CardSignalMerger() }
        val merged = merger.observe(cardId, rssi) ?: ap.signal
        if (rssi > -100 || merged > -100) {
            ap.signal = merged
            if (rssi > -100) synchronized(ap.signalHistory) {
                if (ap.signalHistory.size >= 8) ap.signalHistory.removeFirst()
                ap.signalHistory.addLast(merged)
            }
        }
        ap.lastRssiUpdate = System.currentTimeMillis()
    }

    private fun recordClientSignal(client: Client, rssi: Int, cardId: String) {
        val merger = clientSignalMergers.getOrPut(client.mac) { CardSignalMerger() }
        val merged = merger.observe(cardId, rssi) ?: client.signal
        if (rssi > -100 || merged > -100) client.signal = merged
    }

    fun signalByCard(bssid: String): Map<String, Int> = synchronized(lock) {
        val ap = accessPoints[bssid] ?: accessPoints[bssid.lowercase()] ?: return emptyMap()
        apSignalMergers[ap.bssid]?.byCard() ?: emptyMap()
    }

    private fun dedupeKey(pkt: Packet): String =
        "${pkt.type}|${pkt.bssid}|${pkt.source}|${pkt.dest}|${pkt.raw.size}|${java.util.Arrays.hashCode(pkt.raw)}|${pkt.ssid ?: ""}"

    fun update(pkt: Packet, channelHint: Int, timestampSec: Double = System.currentTimeMillis() / 1000.0, cardId: String = "primary") {
        val bssid = pkt.bssid
        if (pkt is ProbeReqPacket && pkt.ssid != null) synchronized(lock) { probedSsids.add(pkt.ssid) }
        if (bssid.isEmpty() || bssid == "Unknown" || bssid == "ff:ff:ff:ff:ff:ff") return
        synchronized(lock) {
            val dup = deduper.isDuplicate(dedupeKey(pkt), cardId, (timestampSec * 1000.0).toLong())
            if (dup) {
                val ap = accessPoints[bssid] ?: accessPoints[bssid.lowercase()]
                if (ap != null) {
                    recordApSignal(ap, pkt.rssi, cardId)
                    ap.lastSeen = maxOf(ap.lastSeen, timestampSec)
                    pkt.clientMac?.let { mac ->
                        clients[mac]?.let { recordClientSignal(it, pkt.rssi, cardId) }
                    }
                }
                return
            }
            if (pkt is ProbeReqPacket && pkt.ssid != null) probedSsids.add(pkt.ssid)
            packetStats.recordRx(bssid, pkt.type)
            if (pkt is BeaconPacket) onBeaconFrame(pkt, channelHint, timestampSec, cardId)
            if (pkt is WepDataPacket) onWepData(pkt)
            trackClient(pkt, timestampSec, cardId)
            if (pkt is EapolPacket) onEapol(pkt, timestampSec)
            if (pkt is AuthPacket) onSaeAuth(pkt)
        }
    }

    private fun encRank(label: String): Int = when (label.uppercase()) {
        "OPEN" -> 0
        "WEP" -> 1
        else -> 2
    }

    private fun onBeaconFrame(pkt: BeaconPacket, channelHint: Int, timestamp: Double, cardId: String = "primary") {
        val el = pkt.elements
        val bssid = pkt.bssid
        val channel = el.channel ?: channelHint
        val isNew = !accessPoints.containsKey(bssid)
        val ap: AccessPoint
        if (isNew) {
            ap = AccessPoint(bssid)
            ap.ssid = pkt.ssid
            ap.ssidBytes = if (pkt.ssid != null) pkt.ssidBytes else null
            ap.channel = channel
            ap.encryption = el.encryption
            ap.akms = el.akms
            ap.akmSuites = el.akmSuites
            ap.rsnValid = el.rsn != null
            ap.vendorAkmOffered = el.vendorAkmOffered
            ap.pairwiseCipher = el.pairwiseCipher
            ap.beacons = if (pkt.type == "beacon") 1 else 0
            ap.wpa3 = el.wpa3
            ap.transitionMode = el.transitionMode
            ap.pmfCapable = el.pmfCapable
            ap.pmfRequired = el.pmfRequired
            ap.beaconProtection = el.beaconProtection
            ap.channelSwitch = el.channelSwitch
            ap.chipset = el.chipset
            ap.lastSeen = timestamp
            ap.firstSeen = timestamp
            ap.lastChannelHint = channelHint
            if (pkt.type == "beacon") ap.lastBeaconFrame = pkt.raw
            el.wps?.let { applyWps(ap, it) }
            OuiDb.vendorForMac(bssid)?.let { ap.identity.update(IdSource.OUI, manufacturer = it) }
            accessPoints[bssid] = ap
            recordApSignal(ap, pkt.rssi, cardId)
            recomputeSiblings(bssid)
            if (pkt.type == "beacon") recordBeaconTime(bssid)
            log("New AP ch ${channel}: ${pkt.ssid ?: "<Hidden>"} ($bssid)")
            onApDiscovered?.invoke(ap)
        } else {
            ap = accessPoints[bssid]!!
            val oldChannel = ap.channel
            if (pkt.type == "beacon") ap.beacons += 1
            if (pkt.ssid != null) decloak(ap, pkt.ssid, pkt.type, pkt.ssidBytes, if (pkt.type == "probe_resp") pkt.raw else null)
            recordApSignal(ap, pkt.rssi, cardId)
            ap.channel = channel
            ap.channelSwitch = el.channelSwitch
            if (oldChannel != channel) recomputeSiblings(bssid)
            val newRank = encRank(el.encryption); val oldRank = encRank(ap.encryption)
            if (newRank > oldRank || (newRank == oldRank && (el.rsn != null || !ap.rsnValid))) {
                ap.encryption = el.encryption
                ap.akms = el.akms
                ap.akmSuites = el.akmSuites
                ap.rsnValid = el.rsn != null
                ap.vendorAkmOffered = el.vendorAkmOffered
                ap.pairwiseCipher = el.pairwiseCipher
                ap.wpa3 = el.wpa3
                ap.transitionMode = el.transitionMode
                ap.pmfCapable = el.pmfCapable
                ap.pmfRequired = el.pmfRequired
                ap.beaconProtection = el.beaconProtection
            }
            if (el.chipset != null) ap.chipset = el.chipset
            el.wps?.let { applyWps(ap, it) }
            if (pkt.type == "beacon") recordBeaconTime(bssid)
        }
        ap.lastSeen = maxOf(ap.lastSeen, timestamp)
        ap.scanSeen = true
        ap.scanMisses = 0
        ap.lastChannelHint = channelHint
        if (el.rsnElementRaw != null && (el.rsn != null || !ap.rsnValid)) ap.rsnIe = el.rsnElementRaw
        if (pkt.type == "beacon" && pkt.ssidBytes != null && pkt.ssidBytes.all { it.toInt() == 0 }) {
            ap.hiddenSsidLen = pkt.ssidBytes.size
        }
        if (pkt.type == "beacon" && pkt.raw.isNotEmpty()) {
            ap.lastBeaconFrame = pkt.raw
            ap.lastBeaconTime = System.currentTimeMillis()
            for (hs in ap.handshakes.values) {
                if (hs.beaconFrame == null) hs.beaconFrame = pkt.raw
                if (ap.akmSuites.isNotEmpty() && hs.akmOffered.isEmpty()) hs.akmOffered = ap.akmSuites
                if (ap.vendorAkmOffered) hs.vendorAkmOffered = true
                if (ap.rsnIe != null) hs.rsnIeSeen = true
            }
        }
    }

    private fun applyWps(ap: AccessPoint, wps: WpsElement) {
        ap.wps = true
        ap.wpsLocked = wps.locked
        ap.wpsVersion = wps.version
        ap.wpsConfigMethods = wps.configMethods
        ap.wpsDevicePasswordId = wps.devicePasswordId
        ap.wpsSelectedRegistrar = wps.selectedRegistrar
        ap.identity.updateWps(wps)
    }

    private fun recordBeaconTime(bssid: String) {
        val q = apBeaconTimes.getOrPut(bssid) { ArrayDeque() }
        val now = System.currentTimeMillis()
        q.addLast(now)
        while (q.size > 64) q.removeFirst()
    }

    fun decloakPublic(ap: AccessPoint, ssid: String?, method: String, ssidBytes: ByteArray?, revealFrame: ByteArray?) {
        synchronized(lock) { decloak(ap, ssid, method, ssidBytes, revealFrame) }
    }

    private fun decloak(ap: AccessPoint, ssid: String?, method: String, ssidBytes: ByteArray?, revealFrame: ByteArray?) {
        if (ssid.isNullOrEmpty()) return
        if (ap.isHidden) ap.decloakMethod = method
        val bytes = ssidBytes ?: ssid.toByteArray(Charsets.UTF_8)
        ap.ssid = ssid
        if (ap.ssidBytes == null || !ap.ssidBytes!!.contentEquals(bytes)) {
            ap.ssidBytes = bytes
        }
    }

    private fun onWepData(pkt: WepDataPacket) {
        val ap = accessPoints[pkt.bssid] ?: return
        if (!ap.encryption.equals("WEP", ignoreCase = true)) return
        ap.wepUniqueIvs = wepStore.observe(pkt.bssid, pkt)
    }

    private fun trackClient(pkt: Packet, timestamp: Double, cardId: String = "primary") {
        val frameType = pkt.type
        if (frameType !in listOf("probe_req", "assoc_req", "reassoc_req", "data", "wep_data", "eapol", "eap",
                "deauth", "disassoc", "assoc_resp", "reassoc_resp")) return
        val bssid = pkt.bssid
        if (frameType in listOf("deauth", "disassoc") && pkt.source == bssid && isGroupMac(pkt.dest)) {
            for (c in clients.values) if (c.bssid == bssid) c.akmSelected = null
            return
        }
        val clientMac = pkt.clientMac ?: return
        if (clientMac in ownMacs) return
        if (frameType in listOf("assoc_req", "reassoc_req", "deauth", "disassoc") ||
            (pkt is AssocRespPacket && pkt.status != null && pkt.status != 0)) {
            pmkidM1AwaitingM2.remove("$bssid|$clientMac")
        }
        val client = clients.getOrPut(clientMac) { Client(clientMac) }
        recordClientSignal(client, pkt.rssi, cardId)
        client.lastSeen = timestamp
        client.packets += 1
        if (frameType in listOf("assoc_req", "reassoc_req", "data", "wep_data", "eapol", "eap") && bssid.isNotEmpty()) {
            if (client.bssid != null && client.bssid != bssid) {
                client.akmSelected = null
                pmkidM1AwaitingM2.remove("${client.bssid}|$clientMac")
            }
            client.bssid = bssid
            apClients.getOrPut(bssid) { LinkedHashSet() }.add(clientMac)
            if (pkt is AssocRequestPacket) client.akmSelected = pkt.assocAkm
        }
        if (pkt is AssocRespPacket && pkt.status != null && pkt.status != 0 && client.bssid == bssid) client.akmSelected = null
        if (frameType in listOf("deauth", "disassoc") && client.bssid == bssid) client.akmSelected = null
        if (pkt is AssocRequestPacket) {
            assocRequests["$bssid|$clientMac"] = Pair(pkt, timestamp)
        } else if (pkt is AssocRespPacket) {
            val req = assocRequests.remove("$bssid|$clientMac")
            if (req != null && pkt.status == 0 && timestamp - req.second <= 0.1) {
                val rp = req.first
                accessPoints[bssid]?.let { ap -> if (ap.isHidden) decloak(ap, rp.ssid, rp.type, rp.ssidBytes, rp.raw) }
            }
        }
    }

    private fun onWpsM1Frame(pkt: EapolPacket, ap: AccessPoint) {
        val parsed = try { WscMessages.parseRxFrame(pkt.raw) } catch (_: Exception) { null } ?: return
        if (parsed.wscMsgType != WscMessages.WPS_M1) return
        if (!WscIdentity.apply(ap.identity, parsed.attrs, IdSource.WSC_M1)) return
        ap.wps = true
    }

    private fun onEapol(pkt: EapolPacket, timestamp: Double) {
        val ap = accessPoints[pkt.bssid] ?: return
        onWpsM1Frame(pkt, ap)
        val clientMac = pkt.clientMac ?: return
        val replay = pkt.replayCounter ?: return
        val hs = ap.handshakes.getOrPut(clientMac) { Handshake(pkt.bssid, clientMac) }
        hs.akmOffered = ap.akmSuites
        hs.vendorAkmOffered = ap.vendorAkmOffered
        hs.rsnIeSeen = ap.rsnIe != null
        if (hs.beaconFrame == null) hs.beaconFrame = ap.lastBeaconFrame
        var akm = pkt.akm
        if (akm == null && !pkt.akmSelectionRejected) {
            val c = clients[clientMac]
            if (c != null && c.bssid == pkt.bssid) akm = c.akmSelected
        }
        if (clientMac !in ownMacs && !hs.hasMessage(pkt.raw)) {
            val msg = HandshakeMessage.fromPacket(pkt, akm, timestamp)
            if (msg != null) {
                hs.addMessage(msg)
                val label = if (msg.msgNum != 0) "M${msg.msgNum}" else "EAPOL-?"
                log("[$label] ${pkt.bssid} <-> $clientMac (replay ${msg.replayHex})")
            }
        }
        val pmkid = pkt.pmkid
        if (pmkid != null && hs.pmkid == null) {
            hs.pmkid = pmkid
            pkt.keyInfo?.let { hs.pmkidKeyDescriptorVersion = it and 0x07 }
            hs.pmkidAkm = akm
            log("[PMKID] ${pkt.bssid} <-> $clientMac captured ${pmkid.hex()}")
        }
        confirmPmkidAkm(hs, pkt)
        if (hs.pmkid != null && HandshakeValidation.pmkidCrackable(hs)) {
            val pkey = "${pkt.bssid}|$clientMac"
            if (pmkidNotified.add(pkey)) onPmkidCaptured?.invoke(ap, hs)
        }
        val newPairs = ArrayList<Pair<HandshakeMessage, HandshakeMessage>>()
        for (p in HandshakeValidation.crackablePairs(hs)) {
            val key = "${pkt.bssid}|$clientMac|${p.anonceFrame.nonce.hex()}|${p.pairByte}"
            if (completeNotified.add(key)) newPairs.add(Pair(p.anonceFrame, p.micFrame))
        }
        if (newPairs.isNotEmpty()) {
            log("[HS] ${pkt.bssid} <-> $clientMac captured ${hs.messagesLabel}")
            onHandshakeComplete?.invoke(ap, hs)
        }
    }

    private fun pairwiseKeyFrame(pkt: EapolPacket, keyInfoFlags: Int): Boolean {
        if (pkt.payload.size <= 4) return false
        if (pkt.payload.u8(4) != 2) return false
        val ki = pkt.keyInfo ?: return false
        if ((ki and 0x0007.inv()) != (0x0008 or keyInfoFlags)) return false
        val nonce = pkt.nonce
        if (nonce == null || nonce.all { it.toInt() == 0 }) return false
        val mic = pkt.mic
        val hasMic = mic != null && mic.any { it.toInt() != 0 }
        return hasMic == ((keyInfoFlags and 0x0100) != 0)
    }

    /** Active PMKID harvest forced AKM=PSK in our Assoc Req; record that once M1's PMKID arrives. */
    fun setPmkidAkm(ap: AccessPoint, hs: Handshake, akm: Int) {
        synchronized(lock) {
            if (hs.pmkidAkm == null) hs.pmkidAkm = akm
            if (hs.pmkid != null && HandshakeValidation.pmkidCrackable(hs)) {
                val pkey = "${hs.bssid}|${hs.clientMac}"
                if (pmkidNotified.add(pkey)) onPmkidCaptured?.invoke(ap, hs)
            }
        }
    }

    private fun confirmPmkidAkm(hs: Handshake, pkt: EapolPacket) {
        val key = "${hs.bssid}|${hs.clientMac}"
        val m1 = pmkidM1AwaitingM2.remove(key)
        if (hs.pmkidAkm != null) return
        if (pkt.msgNum == 1) {
            if (pkt.pmkid != null && pkt.pmkid!!.contentEquals(hs.pmkid) &&
                pkt.fromDs && !pkt.toDs && pkt.source == hs.bssid &&
                pairwiseKeyFrame(pkt, 0x0080)) {
                pmkidM1AwaitingM2[key] = pkt
            }
            return
        }
        val expectedVersion = when (pkt.akm) { AKM_PSK -> 2; AKM_PSK_SHA256 -> 3; AKM_FT_PSK -> 3; else -> 0 }
        if (m1 == null || m1.keyInfo == null || pkt.keyInfo == null || pkt.msgNum != 2 ||
            expectedVersion == 0 || !pkt.toDs || pkt.fromDs || pkt.source != hs.clientMac ||
            !pairwiseKeyFrame(pkt, 0x0100) || pkt.replayCounter == null || m1.replayCounter == null ||
            !pkt.replayCounter!!.contentEquals(m1.replayCounter!!)) return
        if ((m1.keyInfo!! and 0x07) == expectedVersion && (pkt.keyInfo!! and 0x07) == expectedVersion) {
            hs.pmkidAkm = pkt.akm
        }
    }

    private fun onSaeAuth(pkt: AuthPacket) {
        val ap = accessPoints[pkt.bssid] ?: return
        if (pkt.source != pkt.bssid) return
        val commit = parseSaeCommit(pkt) ?: return
        val key = commit.scalar.toString(16).padStart(64, '0')
        if (ap.saeCommits.size >= 8 && pkt.dest !in ownMacs && !ap.saeCommits.containsKey(key)) return
        if (!ap.saeCommits.containsKey(key)) {
            ap.saeCommits[key] = commit
            log("[SAE] ${pkt.bssid} Commit captured (${if (commit.method == PWE_METHOD_HASH_TO_ELEMENT) "H2E" else "H&P"}, scalar ${key.take(16)}…)")
            onSaeCommit?.invoke(ap, commit)
        }
    }

    fun recordTx(frameBytes: ByteArray) {
        try {
            val p = WlanFrameParser.parse80211Frame(frameBytes, 0) ?: return
            if (p.bssid.isNotEmpty() && p.bssid != "Unknown" && p.bssid != "ff:ff:ff:ff:ff:ff") {
                packetStats.recordTx(p.bssid, p.type == "deauth")
            }
        } catch (_: Exception) { }
    }

    fun registerOwnMac(mac: String) {
        ownMacs.add(mac.lowercase())
        clients.remove(mac.lowercase())
    }

    fun unregisterOwnMac(mac: String) { ownMacs.remove(mac.lowercase()) }

    fun getAp(bssid: String): AccessPoint? = synchronized(lock) { accessPoints[bssid.lowercase()] ?: accessPoints[bssid] }

    fun getHandshake(bssid: String, clientMac: String): Handshake? =
        getAp(bssid)?.handshakes?.get(clientMac.lowercase())

    fun clientsForAp(bssid: String): List<ClientView> = synchronized(lock) {
        val associated = apClients[bssid] ?: emptySet()
        clients.values.filter { it.mac in associated || it.bssid?.equals(bssid, ignoreCase = true) == true }
            .map { ClientView(it.mac, it.signal, it.packets, it.akmSelected, it.lastSeen, it.bssid, OuiDb.vendorForMac(it.mac)) }
            .sortedByDescending { it.packets }
    }

    /** Called when the hopper starts a dwell on [channel]; clears the per-AP seen flag for that channel. */
    fun onChannelScanStart(channel: Int) = synchronized(lock) {
        for (ap in accessPoints.values) if (ap.channel == channel) ap.scanSeen = false
    }

    /** Called after a full dwell on [channel]; APs not heard during it accrue one missed channel scan. */
    fun onChannelScanEnd(channel: Int) = synchronized(lock) {
        for (ap in accessPoints.values) if (ap.channel == channel) {
            if (ap.scanSeen) ap.scanMisses = 0
            else if (ap.scanMisses < 3) ap.scanMisses += 1
        }
    }

    fun snapshotRows(): List<ApRowView> = synchronized(lock) {
        val now = System.currentTimeMillis()
        accessPoints.values.map { ap ->
            val beaconTimes = apBeaconTimes[ap.bssid]
            val beaconRate = if (beaconTimes != null) synchronized(beaconTimes) {
                val cutoff = now - 5000
                beaconTimes.count { it >= cutoff } / 5.0
            } else 0.0
            val clientCount = clients.values.count { it.bssid?.equals(ap.bssid, ignoreCase = true) == true }
            ApRowView(
                bssid = ap.bssid,
                ssid = ap.ssid,
                hidden = ap.isHidden,
                guessId = if (ap.isHidden) ap.guessId { b -> accessPoints[b] } else null,
                channel = ap.channel,
                frequency = ap.frequency,
                band = frequencyBand(ap.channel),
                signal = ap.signal,
                beacons = ap.beacons,
                beaconRate = beaconRate,
                clients = clientCount,
                encryption = ap.encryption,
                encryptionType = EncryptionType.fromAp(ap),
                akms = ap.akms,
                wps = ap.wps,
                wpsVersion = ap.wpsVersion,
                wpsLocked = ap.wpsLocked,
                chipset = ap.chipset,
                identity = ap.identity.summary(),
                hasHandshake = ap.hasHandshake,
                hasPmkid = ap.hasPmkid,
                hasSae = ap.hasSaeCommit,
                stale = ap.scanMisses >= 3,
                lastSeen = ap.lastSeen,
                pmfPosture = ap.pmfPosture(),
                wpsConfigMethods = ap.wpsConfigMethods,
                vendor = OuiDb.vendorForMac(ap.bssid)
            )
        }.sortedByDescending { it.signal }
    }

    fun detail(bssid: String): ApDetailView? = synchronized(lock) {
        val ap = accessPoints[bssid] ?: accessPoints[bssid.lowercase()] ?: return null
        val row = snapshotRows().firstOrNull { it.bssid == ap.bssid } ?: return null
        val hss = ap.handshakes.values.map {
            HandshakeView(it.clientMac, it.messagesLabel, it.isComplete, it.pmkid?.hex(), it.pmkidAkm)
        }
        val commits = ap.saeCommits.map { (k, v) -> SaeCommitView(k, v.method, v.group) }
        ApDetailView(
            row = row,
            vendorAkmOffered = ap.vendorAkmOffered,
            pairwiseCipher = ap.pairwiseCipher,
            beaconProtection = ap.beaconProtection,
            hiddenSsidLen = ap.hiddenSsidLen,
            wpsManufacturer = ap.identity.manufacturer,
            wpsModelName = ap.identity.modelName,
            wpsDeviceName = ap.identity.deviceName,
            decloakMethod = ap.decloakMethod,
            channelSwitch = ap.channelSwitch,
            saeH2eOnly = ap.lastBeaconFrame?.let { raw ->
                val p = WlanFrameParser.parse80211Frame(raw, 0) as? BeaconPacket
                p?.elements?.saeH2eOnly ?: false
            } ?: false,
            handshakes = hss,
            saeCommits = commits,
            wepUniqueIvs = ap.wepUniqueIvs,
            signalByCard = apSignalMergers[ap.bssid]?.byCard() ?: emptyMap()
        )
    }

    fun packetSnapshot(bssid: String): PacketCounters = packetStats.snapshot(bssid)

    fun signalHistory(bssid: String): List<Int> = synchronized(lock) {
        val ap = accessPoints[bssid] ?: accessPoints[bssid.lowercase()] ?: return emptyList()
        synchronized(ap.signalHistory) { ap.signalHistory.toList() }
    }

    fun evictStale(nowSec: Double, apMaxAge: Double = 30.0, clientMaxAge: Double = 60.0): Int = synchronized(lock) {
        var removed = 0
        val goneAps = accessPoints.values.filter { nowSec - it.lastSeen > apMaxAge }.map { it.bssid }
        for (bssid in goneAps) {
            val goneAp = accessPoints.remove(bssid)
            if (goneAp != null) for (sib in goneAp.siblingBssids) accessPoints[sib]?.siblingBssids?.remove(bssid)
            apBeaconTimes.remove(bssid)
            wepIvs.remove(bssid)
            wepStore.remove(bssid)
            apClients.remove(bssid)
            apSignalMergers.remove(bssid)
            packetStats.remove(bssid)
            pmkidM1AwaitingM2.keys.removeAll { it.startsWith("$bssid|") }
            assocRequests.keys.removeAll { it.startsWith("$bssid|") }
            pmkidNotified.removeAll { it.startsWith("$bssid|") }
            completeNotified.removeAll { it.startsWith("$bssid|") }
            val orphaned = clients.values.filter { it.bssid?.equals(bssid, ignoreCase = true) == true }.map { it.mac }
            for (mac in orphaned) { clients.remove(mac); clientSignalMergers.remove(mac); removed++ }
            removed++
        }
        val goneClients = clients.values.filter { nowSec - it.lastSeen > clientMaxAge }.map { it.mac }
        for (mac in goneClients) { if (clients.remove(mac) != null) { removed++; clientSignalMergers.remove(mac) } }
        if (goneClients.isNotEmpty()) {
            for (set in apClients.values) set.removeAll(goneClients.toSet())
        }
        removed
    }

    private fun recomputeSiblings(bssid: String) {
        val ap = accessPoints[bssid] ?: return
        for (stale in ap.siblingBssids) {
            accessPoints[stale]?.siblingBssids?.remove(bssid)
        }
        val octets = macOctets(bssid) ?: return
        val out = ArrayList<String>()
        for ((otherBssid, otherAp) in accessPoints) {
            if (otherBssid == bssid || otherAp.channel != ap.channel) continue
            val otherOctets = macOctets(otherBssid) ?: continue
            if (isSibling(octets, otherOctets)) {
                out.add(otherBssid)
                if (bssid !in otherAp.siblingBssids) otherAp.siblingBssids.add(bssid)
            }
        }
        ap.siblingBssids.clear()
        ap.siblingBssids.addAll(out)
    }

    private fun macOctets(mac: String): ByteArray? {
        val parts = mac.split(":")
        if (parts.size != 6) return null
        return try { ByteArray(6) { parts[it].toInt(16).toByte() } } catch (_: Exception) { null }
    }

    private fun isSibling(a: ByteArray, b: ByteArray): Boolean {
        var bitDiff = 0; var byteDiff = 0
        for (i in 0 until 6) {
            val d = (a[i].toInt() xor b[i].toInt()) and 0xFF
            if (d != 0) { byteDiff++; bitDiff += Integer.bitCount(d) }
        }
        return bitDiff > 0 && (bitDiff <= 4 || byteDiff == 1)
    }
}

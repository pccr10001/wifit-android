package li.power.app.wifitandroid.model

import li.power.app.wifitandroid.dot11.*

import li.power.app.wifitandroid.dot11.ChannelSwitchAnnouncement
import li.power.app.wifitandroid.dot11.EapolPacket
import li.power.app.wifitandroid.dot11.SaeCommit
import li.power.app.wifitandroid.dot11.isGroupMac
import java.util.concurrent.CopyOnWriteArrayList

enum class EncryptionType(val label: String) {
    OPEN("OPEN"), WEP("WEP"), WPA1("WPA"), WPA2("WPA2"),
    WPA3_TRANSITION("WPA3→2"), WPA3("WPA3"), OWE("OWE"), UNKNOWN("UNKNOWN");

    companion object {
        fun fromAp(ap: AccessPoint): EncryptionType {
            if (ap.wpa3 && ap.transitionMode) return WPA3_TRANSITION
            if (ap.wpa3) return WPA3
            if (ap.akms.contains("OWE")) return OWE
            val enc = ap.encryption.uppercase()
            if (enc == "WPA" || enc.startsWith("WPA-")) return WPA1
            if (ap.akms.isNotEmpty()) return WPA2
            if (enc.isEmpty() || enc == "OPEN" || enc == "UNKNOWN") return OPEN
            if (enc == "WEP") return WEP
            return UNKNOWN
        }
    }
}

class HandshakeMessage(
    val raw: ByteArray,
    val msgNum: Int,
    val replayHex: String,
    val nonce: ByteArray,
    val mic: ByteArray,
    val eapolPayload: ByteArray,
    val timestamp: Double,
    val akm: Int?,
    val akmSelectionRejected: Boolean,
    val mdid: ByteArray = ByteArray(0),
    val r0khid: ByteArray = ByteArray(0),
    val r1khid: ByteArray = ByteArray(0)
) {
    companion object {
        fun fromPacket(pkt: EapolPacket, akm: Int?, timestamp: Double): HandshakeMessage? {
            val replay = pkt.replayCounter ?: return null
            return HandshakeMessage(
                pkt.raw, pkt.msgNum, replay.hex(), pkt.nonce ?: ByteArray(0), pkt.mic ?: ByteArray(0),
                pkt.payload, timestamp, akm, pkt.akmSelectionRejected, pkt.mdid, pkt.r0khid, pkt.r1khid
            )
        }
    }
}

class Handshake(val bssid: String, val clientMac: String) {
    @Volatile var beaconFrame: ByteArray? = null
    val messages = CopyOnWriteArrayList<HandshakeMessage>()
    private val rawMessages = java.util.Collections.synchronizedSet(HashSet<ByteArray>())
    @Volatile var pmkid: ByteArray? = null
    @Volatile var pmkidAkm: Int? = null
    @Volatile var pmkidKeyDescriptorVersion: Int? = null
    @Volatile var akmOffered: List<Int> = emptyList()
    @Volatile var vendorAkmOffered: Boolean = false
    @Volatile var rsnIeSeen: Boolean = false
    @Volatile var lastUpdated: Long = System.currentTimeMillis()

    fun hasMessage(raw: ByteArray): Boolean {
        for (m in rawMessages) if (m.contentEquals(raw)) return true
        return false
    }

    fun addMessage(m: HandshakeMessage): Boolean {
        if (hasMessage(m.raw)) return false
        rawMessages.add(m.raw)
        if (messages.size >= 192) messages.removeAt(0)
        messages.add(m)
        lastUpdated = System.currentTimeMillis()
        return true
    }

    val capturedMessages: Set<Int> get() = messages.map { it.msgNum }.filter { it != 0 }.toSet()

    val completePairs: List<Pair<HandshakeMessage, HandshakeMessage>>
        get() = li.power.app.wifitandroid.crack.HandshakeValidation.crackablePairs(this).map {
            Pair(it.anonceFrame, it.micFrame)
        }

    val isComplete: Boolean get() = beaconFrame != null && completePairs.isNotEmpty()
    val messagesLabel: String get() = capturedMessages.sorted().joinToString("+") { "M$it" }
}

class Client(val mac: String) {
    @Volatile var bssid: String? = null
    @Volatile var packets: Int = 0
    @Volatile var akmSelected: Int? = null
    @Volatile var lastSeen: Double = 0.0
    val signalHistory = ArrayDeque<Int>(8)
    @Volatile var signal: Int = -100
}

class AccessPoint(val bssid: String) {
    @Volatile var ssid: String? = null
    @Volatile var ssidBytes: ByteArray? = null
    @Volatile var channel: Int = 1
    @Volatile var encryption: String = "Unknown"
    @Volatile var akms: List<String> = emptyList()
    @Volatile var akmSuites: List<Int> = emptyList()
    @Volatile var rsnValid: Boolean = false
    @Volatile var vendorAkmOffered: Boolean = false
    @Volatile var pairwiseCipher: String? = null
    @Volatile var beacons: Int = 0
    @Volatile var lastSeen: Double = 0.0
    @Volatile var scanMisses: Int = 0
    @Volatile var scanSeen: Boolean = false
    @Volatile var wpa3: Boolean = false
    @Volatile var transitionMode: Boolean = false
    @Volatile var pmfCapable: Boolean = false
    @Volatile var pmfRequired: Boolean = false
    @Volatile var beaconProtection: Boolean = false
    @Volatile var channelSwitch: ChannelSwitchAnnouncement? = null
    @Volatile var chipset: String? = null
    @Volatile var wps: Boolean = false
    @Volatile var wpsLocked: Boolean = false
    @Volatile var wpsVersion: String? = null
    @Volatile var wpsConfigMethods: Int = 0
    @Volatile var wpsDevicePasswordId: Int? = null
    @Volatile var wpsSelectedRegistrar: Boolean = false
    val identity = ApIdentity()
    @Volatile var lastBeaconFrame: ByteArray? = null
    @Volatile var lastBeaconTime: Long = 0
    @Volatile var rsnIe: ByteArray? = null
    @Volatile var hiddenSsidLen: Int? = null
    @Volatile var decloakMethod: String? = null
    @Volatile var signal: Int = -100
    val signalHistory = ArrayDeque<Int>(8)
    val siblingBssids = CopyOnWriteArrayList<String>()
    val handshakes = java.util.concurrent.ConcurrentHashMap<String, Handshake>()
    val saeCommits = java.util.concurrent.ConcurrentHashMap<String, SaeCommit>()
    @Volatile var wepUniqueIvs: Int = 0
    val beaconTimes = ArrayDeque<Long>(32)
    @Volatile var lastChannelHint: Int = 1
    @Volatile var firstSeen: Double = 0.0
    @Volatile var dataFrames: Int = 0
    @Volatile var eapolFrames: Int = 0
    @Volatile var lastRssiUpdate: Long = 0

    val isHidden: Boolean get() = ssidBytes == null
    val frequency: Int get() = channelFrequency(channel)
    val hasPmkid: Boolean get() = handshakes.values.any { it.pmkid != null }
    val hasHandshake: Boolean get() = handshakes.values.any { it.isComplete }
    val hasSaeCommit: Boolean get() = saeCommits.isNotEmpty()

    fun guessId(apLookup: (String) -> AccessPoint?): String? {
        val names = siblingBssids.mapNotNull { apLookup(it)?.takeIf { a -> !a.isHidden }?.ssid }
        return names.minOrNull()
    }

    fun pmfPosture(): String = when {
        pmfRequired && pmfCapable -> "required"
        pmfRequired && !pmfCapable -> "invalid"
        pmfCapable -> "optional"
        else -> "disabled"
    }
}

fun channelFrequency(channel: Int): Int = when {
    channel == 14 -> 2484
    channel in 1..13 -> 2407 + channel * 5
    channel >= 32 -> 5000 + channel * 5
    else -> 0
}

fun frequencyBand(channel: Int): String = if (channel <= 14) "2.4G" else "5G"

val CHANNELS_2G = (1..14).toList()
val CHANNELS_5G = listOf(36, 40, 44, 48, 52, 56, 60, 64, 100, 104, 108, 112, 116, 120, 124, 128, 132, 136, 140, 144, 149, 153, 157, 161, 165)
val CHANNELS_DFS = listOf(52, 56, 60, 64, 100, 104, 108, 112, 116, 120, 124, 128, 132, 136, 140, 144)

fun isDfsChannel(ch: Int): Boolean = ch in CHANNELS_DFS

data class PacketCounters(
    val beacon: Long = 0, val data: Long = 0, val wepIv: Long = 0,
    val inject: Long = 0, val deauth: Long = 0, val eapol: Long = 0
)

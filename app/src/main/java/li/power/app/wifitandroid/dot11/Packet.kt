package li.power.app.wifitandroid.dot11

data class ChannelSwitchAnnouncement(val newChannel: Int, val count: Int)

data class RsnElement(
    val groupCipherSuite: Int?,
    val pairwiseCipher: String?,
    val pairwiseCipherSuites: List<Int>,
    val pairwiseCipherCount: Int,
    val akms: List<String>,
    val akmSuites: List<Int>,
    val akmSuiteCount: Int,
    val vendorAkmOffered: Boolean,
    val pmfCapable: Boolean,
    val pmfRequired: Boolean,
    val groupManagementCipherSuite: Int?
)

data class WpaElement(
    val pairwiseCipher: String?,
    val akms: List<String>,
    val akmSuites: List<Int>,
    val vendorAkmOffered: Boolean
)

data class WpsElement(
    val locked: Boolean = false,
    val state: Int? = null,
    val version: String? = null,
    val configMethods: Int = 0,
    val devicePasswordId: Int? = null,
    val selectedRegistrar: Boolean = false,
    val manufacturer: String? = null,
    val modelName: String? = null,
    val modelNumber: String? = null,
    val deviceName: String? = null,
    val deviceType: String? = null
)

data class Elements(
    val ssid: String?,
    val ssidBytes: ByteArray?,
    val channel: Int?,
    val encryption: String,
    val rsn: RsnElement?,
    val rsnElementRaw: ByteArray?,
    val wpa: WpaElement?,
    val wps: WpsElement?,
    val chipset: String?,
    val beaconProtection: Boolean,
    val wpa3: Boolean,
    val transitionMode: Boolean,
    val channelSwitch: ChannelSwitchAnnouncement? = null,
    val saeH2eOnly: Boolean = false
) {
    val pairwiseCipher: String? get() = rsn?.pairwiseCipher ?: wpa?.pairwiseCipher
    val akms: List<String> get() = rsn?.akms ?: wpa?.akms ?: emptyList()
    val akmSuites: List<Int> get() = rsn?.akmSuites ?: wpa?.akmSuites ?: emptyList()
    val vendorAkmOffered: Boolean get() = rsn?.vendorAkmOffered ?: wpa?.vendorAkmOffered ?: false
    val pmfCapable: Boolean get() = rsn?.pmfCapable ?: false
    val pmfRequired: Boolean get() = rsn?.pmfRequired ?: false
}

open class Packet(
    val type: String,
    val typeId: Int,
    val subtypeId: Int,
    val bssid: String,
    val source: String,
    val dest: String,
    val toDs: Boolean,
    val fromDs: Boolean,
    val rssi: Int,
    val raw: ByteArray,
    val ssid: String? = null,
    val ssidBytes: ByteArray? = null
) {
    val transmitter: String get() = if (raw.size >= 16) macBytesToStr(raw, 10) else bssid
    val clientMac: String?
        get() {
            val mac = when {
                toDs && !fromDs -> source
                fromDs && !toDs -> dest
                !toDs && !fromDs -> {
                    if (source.isNotEmpty() && source != "Unknown" && source != bssid) source
                    else if (dest.isNotEmpty() && dest != "Unknown" && dest != bssid) dest
                    else null
                }
                else -> null
            }
            return if (mac != null && !isGroupMac(mac)) mac else null
        }
}

class BeaconPacket(
    bssid: String, source: String, dest: String, toDs: Boolean, fromDs: Boolean, rssi: Int, raw: ByteArray,
    ssid: String?, ssidBytes: ByteArray?, val elements: Elements, type: String
) : Packet(type, 0, if (type == "beacon") 8 else 5, bssid, source, dest, toDs, fromDs, rssi, raw, ssid, ssidBytes)

class ProbeReqPacket(
    bssid: String, source: String, dest: String, toDs: Boolean, fromDs: Boolean, rssi: Int, raw: ByteArray,
    ssid: String?, ssidBytes: ByteArray?
) : Packet("probe_req", 0, 4, bssid, source, dest, toDs, fromDs, rssi, raw, ssid, ssidBytes)

class EapolPacket(
    bssid: String, source: String, dest: String, toDs: Boolean, fromDs: Boolean, rssi: Int, raw: ByteArray,
    val msgNum: Int = 0,
    val replayCounter: ByteArray? = null,
    val nonce: ByteArray? = null,
    val mic: ByteArray? = null,
    val payload: ByteArray = ByteArray(0),
    val pmkid: ByteArray? = null,
    val akm: Int? = null,
    val akmSelectionRejected: Boolean = false,
    val keyInfo: Int? = null,
    val mdid: ByteArray = ByteArray(0),
    val r0khid: ByteArray = ByteArray(0),
    val r1khid: ByteArray = ByteArray(0)
) : Packet("eapol", 2, 0, bssid, source, dest, toDs, fromDs, rssi, raw)

class EapPacket(
    bssid: String, source: String, dest: String, toDs: Boolean, fromDs: Boolean, rssi: Int, raw: ByteArray,
    val eapType: Int?
) : Packet("eap", 2, 0, bssid, source, dest, toDs, fromDs, rssi, raw)

class WepDataPacket(
    bssid: String, source: String, dest: String, toDs: Boolean, fromDs: Boolean, rssi: Int, raw: ByteArray,
    val iv: ByteArray?, val cipher: ByteArray?
) : Packet("wep_data", 2, 0, bssid, source, dest, toDs, fromDs, rssi, raw)

class AssocRequestPacket(
    bssid: String, source: String, dest: String, toDs: Boolean, fromDs: Boolean, rssi: Int, raw: ByteArray,
    ssid: String?, ssidBytes: ByteArray?, val assocAkm: Int?, type: String
) : Packet(type, 0, if (type == "assoc_req") 0 else 2, bssid, source, dest, toDs, fromDs, rssi, raw, ssid, ssidBytes)

class AuthPacket(
    bssid: String, source: String, dest: String, toDs: Boolean, fromDs: Boolean, rssi: Int, raw: ByteArray,
    val algorithm: Int?, val transactionSequence: Int?, val status: Int?
) : Packet("mgmt_11", 0, 11, bssid, source, dest, toDs, fromDs, rssi, raw)

class AssocRespPacket(
    bssid: String, source: String, dest: String, toDs: Boolean, fromDs: Boolean, rssi: Int, raw: ByteArray,
    val status: Int?, type: String
) : Packet(type, 0, if (type == "assoc_resp") 1 else 3, bssid, source, dest, toDs, fromDs, rssi, raw)

class DeauthPacket(
    bssid: String, source: String, dest: String, toDs: Boolean, fromDs: Boolean, rssi: Int, raw: ByteArray,
    val reason: Int?, type: String
) : Packet(type, 0, if (type == "deauth") 12 else 10, bssid, source, dest, toDs, fromDs, rssi, raw)

fun isGroupMacBytes(b: ByteArray): Boolean = b.isNotEmpty() && (b[0].toInt() and 1) != 0

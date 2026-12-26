package li.power.app.wifitandroid.persist

import li.power.app.wifitandroid.core.EngineSettings
import java.util.Base64

data class PersistedHandshakeMsg(
    val msgNum: Int, val replayHex: String, val nonce: ByteArray, val mic: ByteArray,
    val payload: ByteArray, val timestamp: Double, val akm: Int?, val rejected: Boolean, val raw: ByteArray,
    val mdid: ByteArray = ByteArray(0), val r0khid: ByteArray = ByteArray(0), val r1khid: ByteArray = ByteArray(0)
)
data class PersistedHandshake(
    val bssid: String, val clientMac: String, val beaconFrame: ByteArray?, val pmkid: ByteArray?,
    val pmkidAkm: Int?, val pmkidKdv: Int?, val akmOffered: List<Int>, val vendorAkm: Boolean,
    val rsnIeSeen: Boolean, val messages: List<PersistedHandshakeMsg>
)
data class PersistedSae(val bssid: String, val scalar: String, val x: String, val y: String, val method: Int, val group: Int, val sender: ByteArray, val receiver: ByteArray)
data class PersistedAp(
    val bssid: String, val ssid: String?, val ssidBytes: ByteArray?, val channel: Int, val encryption: String,
    val akms: List<String>, val akmSuites: List<Int>, val rsnValid: Boolean, val vendorAkmOffered: Boolean,
    val pairwiseCipher: String?, val beacons: Int, val lastSeen: Double, val wpa3: Boolean, val transitionMode: Boolean,
    val pmfCapable: Boolean, val pmfRequired: Boolean, val beaconProtection: Boolean, val chipset: String?,
    val wps: Boolean, val wpsLocked: Boolean, val wpsVersion: String?, val wpsConfigMethods: Int,
    val wpsDevicePasswordId: Int?, val wpsSelectedRegistrar: Boolean, val lastBeaconFrame: ByteArray?,
    val rsnIe: ByteArray?, val hiddenSsidLen: Int?, val decloakMethod: String?, val signal: Int,
    val manufacturer: String?, val modelName: String?, val deviceName: String?, val wepUniqueIvs: Int,
    val firstSeen: Double, val dataFrames: Int, val eapolFrames: Int
)
data class PersistedClient(val mac: String, val bssid: String?, val signal: Int, val packets: Int, val akmSelected: Int?, val lastSeen: Double)
data class SessionState(
    val logs: List<String> = emptyList(),
    val focusBssid: String? = null,
    val settings: EngineSettings = EngineSettings(),
    val aps: List<PersistedAp> = emptyList(),
    val handshakes: List<PersistedHandshake> = emptyList(),
    val saeCommits: List<PersistedSae> = emptyList(),
    val clients: List<PersistedClient> = emptyList(),
    val scanChannels: List<Int> = emptyList()
)

object SessionStateCodec {
    private const val VERSION = "WIFITSTATE2"
    private const val VERSION_V1 = "WIFITSTATE1"
    private fun b64(b: ByteArray): String = Base64.getEncoder().encodeToString(b)
    private fun unb64(s: String): ByteArray? = try { if (s == "-" || s.isEmpty()) null else Base64.getDecoder().decode(s) } catch (_: Exception) { null }
    private fun z(s: String?): String = if (s == null) "-" else b64(s.toByteArray(Charsets.UTF_8))
    private fun uz(s: String): String? = unb64(s)?.let { String(it, Charsets.UTF_8) }
    private fun bz(b: ByteArray?): String = if (b == null) "-" else b64(b)
    private fun nz(v: Int?): String = v?.toString() ?: "-"
    private fun ns(v: String?): String = v ?: "-"
    private fun joinList(l: List<String>): String = if (l.isEmpty()) "-" else b64(l.joinToString("\u0001").toByteArray(Charsets.UTF_8))
    private fun splitList(s: String): List<String> {
        val b = unb64(s) ?: return emptyList()
        val str = String(b, Charsets.UTF_8)
        return if (str.isEmpty()) emptyList() else str.split("\u0001")
    }
    private fun intList(l: List<Int>): String = if (l.isEmpty()) "-" else l.joinToString(",")
    private fun parseIntList(s: String): List<Int> = if (s == "-" || s.isEmpty()) emptyList() else s.split(",").mapNotNull { it.toIntOrNull() }

    fun encode(st: SessionState): String {
        val sb = StringBuilder()
        sb.append(VERSION).append('\n')
        st.logs.forEach { sb.append("LOG\t").append(z(it)).append('\n') }
        sb.append("FOCUS\t").append(ns(st.focusBssid)).append('\n')
        val s = st.settings
        sb.append("SET\tdwell\t").append(s.dwellMs).append('\n')
        sb.append("SET\tdfs\t").append(if (s.dfsEnabled) 1 else 0).append('\n')
        sb.append("SET\tpaused\t").append(if (s.paused) 1 else 0).append('\n')
        sb.append("SET\thideSilenced\t").append(if (s.hideSilenced) 1 else 0).append('\n')
        sb.append("SET\tdisabledChannels\t").append(intList(s.disabledChannels.sorted())).append('\n')
        sb.append("SET\tsilenced\t").append(joinList(s.silenced.toList())).append('\n')
        sb.append("SET\tnicknames\t").append(joinList(s.nicknames.map { "${it.key}=${it.value}" })).append('\n')
        sb.append("SET\tfilterText\t").append(z(s.filterText)).append('\n')
        sb.append("SET\tfilterEncryption\t").append(ns(s.filterEncryption)).append('\n')
        sb.append("SET\tfilterBand\t").append(ns(s.filterBand)).append('\n')
        sb.append("SET\tfilterChannels\t").append(intList(s.filterChannels.sorted())).append('\n')
        sb.append("SET\tfilterChannel\t").append(nz(s.filterChannel)).append('\n')
        sb.append("SET\tfilterMinSignal\t").append(nz(s.filterMinSignal)).append('\n')
        sb.append("SET\tsortBy\t").append(ns(s.sortBy)).append('\n')
        sb.append("SET\tascending\t").append(if (s.ascending) 1 else 0).append('\n')
        sb.append("SET\tpreferred\t").append(ns(s.preferredVidPid)).append('\n')
        sb.append("SET\ttxCard\t").append(ns(s.txDeviceKey)).append('\n')
        sb.append("SET\tautoCrack\t").append(if (s.autoCrackEnabled) 1 else 0).append('\n')
        sb.append("SET\tautoCrackDefaults\t").append(if (s.autoCrackDefaults) 1 else 0).append('\n')
        sb.append("SET\tautoCrackSsid\t").append(if (s.autoCrackSsidVariants) 1 else 0).append('\n')
        sb.append("SET\tautoCrackWordlists\t").append(joinList(s.autoCrackWordlists)).append('\n')
        sb.append("SET\thashcatPath\t").append(z(s.hashcatPath)).append('\n')
        sb.append("SET\thashcatArgs\t").append(z(s.hashcatArgs)).append('\n')
        sb.append("SET\thashcatWordlists\t").append(joinList(s.hashcatWordlists)).append('\n')
        sb.append("CHANS\t").append(intList(st.scanChannels)).append('\n')
        for (ap in st.aps) {
            vb(sb, "AP", ap.bssid, z(ap.ssid), bz(ap.ssidBytes), ap.channel.toString(), z(ap.encryption),
                joinList(ap.akms), intList(ap.akmSuites), if (ap.rsnValid) "1" else "0", if (ap.vendorAkmOffered) "1" else "0",
                z(ap.pairwiseCipher), ap.beacons.toString(), ap.lastSeen.toString(), if (ap.wpa3) "1" else "0",
                if (ap.transitionMode) "1" else "0", if (ap.pmfCapable) "1" else "0", if (ap.pmfRequired) "1" else "0",
                if (ap.beaconProtection) "1" else "0", z(ap.chipset), if (ap.wps) "1" else "0", if (ap.wpsLocked) "1" else "0",
                z(ap.wpsVersion), ap.wpsConfigMethods.toString(), nz(ap.wpsDevicePasswordId), if (ap.wpsSelectedRegistrar) "1" else "0",
                bz(ap.lastBeaconFrame), bz(ap.rsnIe), nz(ap.hiddenSsidLen), z(ap.decloakMethod), ap.signal.toString(),
                z(ap.manufacturer), z(ap.modelName), z(ap.deviceName), ap.wepUniqueIvs.toString(), ap.firstSeen.toString(),
                ap.dataFrames.toString(), ap.eapolFrames.toString())
        }
        for (hs in st.handshakes) {
            vb(sb, "HS", hs.bssid, hs.clientMac, bz(hs.beaconFrame), bz(hs.pmkid), nz(hs.pmkidAkm), nz(hs.pmkidKdv),
                intList(hs.akmOffered), if (hs.vendorAkm) "1" else "0", if (hs.rsnIeSeen) "1" else "0")
            for (m in hs.messages) {
                vb(sb, "MSG", hs.bssid, hs.clientMac, m.msgNum.toString(), m.replayHex, bz(m.nonce), bz(m.mic),
                    bz(m.payload), m.timestamp.toString(), nz(m.akm), if (m.rejected) "1" else "0", bz(m.raw),
                    bz(m.mdid), bz(m.r0khid), bz(m.r1khid))
            }
        }
        for (sc in st.saeCommits) {
            vb(sb, "SAE", sc.bssid, sc.scalar, sc.x, sc.y, sc.method.toString(), sc.group.toString(), bz(sc.sender), bz(sc.receiver))
        }
        for (c in st.clients) {
            vb(sb, "CL", c.mac, ns(c.bssid), c.signal.toString(), c.packets.toString(), nz(c.akmSelected), c.lastSeen.toString())
        }
        return sb.toString()
    }

    private fun vb(sb: StringBuilder, vararg fields: String) {
        sb.append(fields.joinToString("\t")).append('\n')
    }

    fun decode(text: String): SessionState {
        val logs = ArrayList<String>()
        var focus: String? = null
        var settings = EngineSettings()
        val aps = ArrayList<PersistedAp>()
        val hsList = ArrayList<PersistedHandshake>()
        val msgs = HashMap<String, ArrayList<PersistedHandshakeMsg>>()
        val sae = ArrayList<PersistedSae>()
        val clients = ArrayList<PersistedClient>()
        var chans = emptyList<Int>()
        val lines = text.split('\n')
        if (lines.isEmpty() || (lines[0] != VERSION && lines[0] != VERSION_V1)) return SessionState()
        val legacyV1 = lines[0] == VERSION_V1
        var nicknameList: List<String> = emptyList()
        var silencedList: List<String> = emptyList()
        for (line in lines.drop(1)) {
            if (line.isEmpty()) continue
            val f = line.split('\t')
            try {
                when (f[0]) {
                    "LOG" -> uz(f[1])?.let { logs.add(it) }
                    "FOCUS" -> focus = f.getOrNull(1)?.takeIf { it != "-" }
                    "CHANS" -> chans = parseIntList(f[1])
                    "SET" -> when (f[1]) {
                        "dwell" -> settings = settings.copy(dwellMs = f[2].toLong())
                        "dfs" -> settings = settings.copy(dfsEnabled = f[2] == "1")
                        "paused" -> settings = settings.copy(paused = f[2] == "1")
                        "hideSilenced" -> settings = settings.copy(hideSilenced = f[2] == "1")
                        "disabledChannels" -> settings = settings.copy(disabledChannels = parseIntList(f[2]).toSet())
                        "silenced" -> silencedList = splitList(f[2])
                        "nicknames" -> nicknameList = splitList(f[2])
                        "filterText" -> settings = settings.copy(filterText = uz(f[2]) ?: "")
                        "filterEncryption" -> settings = settings.copy(filterEncryption = f[2])
                        "filterBand" -> settings = settings.copy(filterBand = f[2])
                        "filterChannels" -> settings = settings.copy(filterChannels = parseIntList(f[2]).toSet())
                        "filterChannel" -> settings = settings.copy(filterChannel = f[2].takeIf { it != "-" }?.toIntOrNull())
                        "filterMinSignal" -> settings = settings.copy(filterMinSignal = f[2].takeIf { it != "-" }?.toIntOrNull())
                        "sortBy" -> settings = settings.copy(sortBy = f[2])
                        "ascending" -> settings = settings.copy(ascending = f[2] == "1")
                        "preferred" -> settings = settings.copy(preferredVidPid = f[2].takeIf { it != "-" })
                        "txCard" -> settings = settings.copy(txDeviceKey = f[2].takeIf { it != "-" })
                        "autoCrack" -> settings = settings.copy(autoCrackEnabled = f[2] == "1")
                        "autoCrackDefaults" -> settings = settings.copy(autoCrackDefaults = f[2] == "1")
                        "autoCrackSsid" -> settings = settings.copy(autoCrackSsidVariants = f[2] == "1")
                        "autoCrackWordlists" -> settings = settings.copy(autoCrackWordlists = splitList(f[2]))
                        "hashcatPath" -> settings = settings.copy(hashcatPath = uz(f[2]) ?: "")
                        "hashcatArgs" -> settings = settings.copy(hashcatArgs = uz(f[2]) ?: "")
                        "hashcatWordlists" -> settings = settings.copy(hashcatWordlists = splitList(f[2]))
                    }
                    "AP" -> aps.add(PersistedAp(
                        f[1], uz(f[2]), unb64(f[3]), f[4].toInt(), uz(f[5]) ?: "Unknown", splitList(f[6]), parseIntList(f[7]),
                        f[8] == "1", f[9] == "1", uz(f[10]), f[11].toInt(), f[12].toDouble(), f[13] == "1", f[14] == "1",
                        f[15] == "1", f[16] == "1", f[17] == "1", uz(f[18]), f[19] == "1", f[20] == "1", uz(f[21]),
                        f[22].toInt(), f[23].takeIf { it != "-" }?.toIntOrNull(), f[24] == "1", unb64(f[25]), unb64(f[26]),
                        f[27].takeIf { it != "-" }?.toIntOrNull(), uz(f[28]), f[29].toInt(), uz(f[30]), uz(f[31]), uz(f[32]),
                        f[33].toInt(), f[34].toDouble(), f[35].toInt(), f[36].toInt()
                    ))
                    "HS" -> hsList.add(PersistedHandshake(
                        f[1], f[2], unb64(f[3]), unb64(f[4]), f[5].takeIf { it != "-" }?.toIntOrNull(),
                        f[6].takeIf { it != "-" }?.toIntOrNull(), parseIntList(f[7]), f[8] == "1", f[9] == "1", emptyList()
                    ))
                    "MSG" -> {
                        val key = f[1] + "|" + f[2]
                        msgs.getOrPut(key) { ArrayList() }.add(PersistedHandshakeMsg(
                            f[3].toInt(), f[4], unb64(f[5]) ?: ByteArray(0), unb64(f[6]) ?: ByteArray(0),
                            unb64(f[7]) ?: ByteArray(0), f[8].toDouble(), f[9].takeIf { it != "-" }?.toIntOrNull(), f[10] == "1",
                            unb64(f[11]) ?: ByteArray(0), unb64(f.getOrNull(12) ?: "-") ?: ByteArray(0),
                            unb64(f.getOrNull(13) ?: "-") ?: ByteArray(0), unb64(f.getOrNull(14) ?: "-") ?: ByteArray(0)
                        ))
                    }
                    "SAE" -> sae.add(PersistedSae(f[1], f[2], f[3], f[4], f[5].toInt(), f[6].toInt(),
                        unb64(f[7]) ?: ByteArray(6), unb64(f[8]) ?: ByteArray(6)))
                    "CL" -> clients.add(PersistedClient(f[1], f[2].takeIf { it != "-" }, f[3].toInt(), f[4].toInt(),
                        f[5].takeIf { it != "-" }?.toIntOrNull(), f[6].toDouble()))
                }
            } catch (_: Exception) { }
        }
        settings = settings.copy(
            silenced = silencedList.toSet(),
            nicknames = nicknameList.mapNotNull { val i = it.indexOf('='); if (i <= 0) null else it.substring(0, i) to it.substring(i + 1) }.toMap()
        )
        // v1 used Signal descending as its default; move migrated users to the new Channel ascending default.
        if (legacyV1 && settings.sortBy == "SIGNAL" && !settings.ascending) {
            settings = settings.copy(sortBy = "CHANNEL", ascending = true)
        }
        val hsFinal = hsList.map { h -> h.copy(messages = msgs["${h.bssid}|${h.clientMac}"] ?: emptyList()) }
        return SessionState(logs, focus, settings, aps, hsFinal, sae, clients, chans)
    }
}

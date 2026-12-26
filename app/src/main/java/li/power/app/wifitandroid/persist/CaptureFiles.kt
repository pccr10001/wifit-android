package li.power.app.wifitandroid.persist

import li.power.app.wifitandroid.crack.HandshakeValidation
import li.power.app.wifitandroid.dot11.SaeCommit
import li.power.app.wifitandroid.dot11.hex
import li.power.app.wifitandroid.model.AccessPoint
import li.power.app.wifitandroid.model.Handshake
import java.io.File
import java.math.BigInteger

object PcapFormat {
    const val LINKTYPE_IEEE802_11 = 105
    const val PCAP_MAGIC = 0xA1B2C3D4.toInt()
    const val SNAPLEN = 65535

    fun write(records: List<Pair<ByteArray, Double>>, fallbackTs: Double = System.currentTimeMillis() / 1000.0): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        fun w32(v: Int) {
            out.write(v and 0xFF); out.write((v ushr 8) and 0xFF); out.write((v ushr 16) and 0xFF); out.write((v ushr 24) and 0xFF)
        }
        fun w16(v: Int) { out.write(v and 0xFF); out.write((v ushr 8) and 0xFF) }
        w32(PCAP_MAGIC); w16(2); w16(4); w32(0); w32(0); w32(SNAPLEN); w32(LINKTYPE_IEEE802_11)
        for ((frame, tsIn) in records) {
            if (frame.isEmpty()) continue
            val t = if (tsIn > 0) tsIn else fallbackTs
            val sec = t.toLong().toInt()
            val usec = (((t - t.toLong()) * 1_000_000.0).toLong().toInt()).coerceIn(0, 999_999)
            w32(sec); w32(usec); w32(frame.size); w32(frame.size)
            out.write(frame)
        }
        return out.toByteArray()
    }
}

data class SaePweData(
    val lfsrState: BigInteger? = null, val mask: BigInteger? = null,
    val pweX: BigInteger? = null, val pweY: BigInteger? = null
)

object SaeJson {
    private fun hexPad64(v: BigInteger): String = v.toString(16).padStart(64, '0')
    private fun jstr(s: String?): String = if (s == null) "null" else "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\""

    fun encode(capture: SaeCaptureRecord): String {
        val sb = StringBuilder()
        sb.append("{\n")
        sb.append("  \"bssid\": ").append(jstr(capture.bssid)).append(",\n")
        sb.append("  \"ssid\": ").append(jstr(capture.ssid)).append(",\n")
        sb.append("  \"ssid_bytes\": ").append(jstr(capture.ssidBytes?.hex())).append(",\n")
        sb.append("  \"client_mac\": ").append(jstr(capture.clientMac)).append(",\n")
        sb.append("  \"status\": ").append(capture.method).append(",\n")
        sb.append("  \"group\": ").append(capture.group).append(",\n")
        sb.append("  \"captured_at\": ").append(capture.capturedAt).append(",\n")
        sb.append("  \"scalar\": ").append(jstr(hexPad64(capture.scalar))).append(",\n")
        sb.append("  \"element_x\": ").append(jstr(hexPad64(capture.elementX))).append(",\n")
        sb.append("  \"element_y\": ").append(jstr(hexPad64(capture.elementY))).append(",\n")
        sb.append("  \"lfsr_state\": ").append(capture.pwe?.lfsrState?.let { jstr(it.toString(16).padStart(8, '0')) } ?: "null").append(",\n")
        sb.append("  \"mask\": ").append(capture.pwe?.mask?.let { jstr(hexPad64(it)) } ?: "null").append(",\n")
        sb.append("  \"pwe_x\": ").append(capture.pwe?.pweX?.let { jstr(hexPad64(it)) } ?: "null").append(",\n")
        sb.append("  \"pwe_y\": ").append(capture.pwe?.pweY?.let { jstr(hexPad64(it)) } ?: "null").append("\n")
        sb.append("}\n")
        return sb.toString()
    }
}

data class SaeCaptureRecord(
    val bssid: String, val ssid: String?, val ssidBytes: ByteArray?, val clientMac: String,
    val method: Int, val group: Int, val capturedAt: Long,
    val scalar: BigInteger, val elementX: BigInteger, val elementY: BigInteger,
    val pwe: SaePweData? = null
)

data class SaveResult(val path: File, val wasNew: Boolean, val lines: List<String> = emptyList())

class CaptureFiles(val dir: File) {
    private val indexFile = File(dir, "index.tsv")

    private fun safeSsid(ssid: String?): String {
        val s = (ssid ?: "").map { ch -> if (ch.isLetterOrDigit() || ch in "._-") ch else '_' }.joinToString("").take(32)
        return s.ifEmpty { "hidden" }
    }

    private fun dashed(bssid: String) = bssid.replace(":", "-").lowercase()

    private fun freshPath(ssid: String?, bssid: String, suffix: String, epochIn: Long? = null): File {
        dir.mkdirs()
        var epoch = epochIn ?: (System.currentTimeMillis() / 1000)
        while (true) {
            val f = File(dir, "${safeSsid(ssid)}_${dashed(bssid)}_${epoch}${suffix}")
            if (!f.exists()) return f
            epoch++
        }
    }

    private fun appendUnique(file: File, lines: List<String>): Boolean {
        dir.mkdirs()
        val existing = if (file.isFile) file.readLines().toMutableSet() else LinkedHashSet()
        var added = false
        for (l in lines) if (l.isNotEmpty() && existing.add(l)) added = true
        if (added || !file.exists()) {
            file.writeText(existing.joinToString("\n") + (if (existing.isNotEmpty()) "\n" else ""))
        }
        return added
    }

    private fun appendIndex(type: String, path: File, bssid: String, ssid: String?, client: String, value: String, epoch: Long) {
        dir.mkdirs()
        val line = listOf(type, path.name, bssid, ssid ?: "", client, value, epoch.toString()).joinToString("\t")
        try { indexFile.appendText(line + "\n") } catch (_: Exception) { }
    }

    fun saveHandshake(ap: AccessPoint, hs: Handshake): SaveResult? {
        val ssidBytes = ap.ssidBytes ?: return null
        if (ssidBytes.isEmpty()) return null
        val lines = HandshakeValidation.eapolHashlines(ssidBytes, hs)
        if (lines.isEmpty()) return null
        dir.mkdirs()
        val hcFile = File(dir, "${safeSsid(ap.ssid)}_${dashed(ap.bssid)}.hc22000")
        val wasNew = appendUnique(hcFile, lines)
        if (!wasNew) return SaveResult(hcFile, false, lines)
        val records = ArrayList<Pair<ByteArray, Double>>()
        hs.beaconFrame?.let { records.add(Pair(it, 0.0)) }
        for (m in hs.messages) records.add(Pair(m.raw, m.timestamp))
        val epoch = System.currentTimeMillis() / 1000
        val pcap = freshPath(ap.ssid, ap.bssid, "_handshake.pcap", epoch)
        pcap.writeBytes(PcapFormat.write(records))
        appendIndex("HS", hcFile, ap.bssid, ap.ssid, hs.clientMac, lines.firstOrNull()?.split("*")?.getOrNull(6) ?: "", epoch)
        return SaveResult(hcFile, true, lines)
    }

    fun savePmkid(ap: AccessPoint, hs: Handshake): SaveResult? {
        val ssidBytes = ap.ssidBytes ?: return null
        if (ssidBytes.isEmpty()) return null
        val line = HandshakeValidation.pmkidHashline(ssidBytes, hs) ?: return null
        dir.mkdirs()
        val hcFile = File(dir, "${safeSsid(ap.ssid)}_${dashed(ap.bssid)}.hc22000")
        val wasNew = appendUnique(hcFile, listOf(line))
        if (!wasNew) return SaveResult(hcFile, false, listOf(line))
        val records = ArrayList<Pair<ByteArray, Double>>()
        hs.beaconFrame?.let { records.add(Pair(it, 0.0)) }
        for (m in hs.messages) records.add(Pair(m.raw, m.timestamp))
        val epoch = System.currentTimeMillis() / 1000
        val pcap = freshPath(ap.ssid, ap.bssid, "_pmkid.pcap", epoch)
        if (records.isNotEmpty()) pcap.writeBytes(PcapFormat.write(records))
        appendIndex("PMKID", hcFile, ap.bssid, ap.ssid, hs.clientMac, hs.pmkid?.hex() ?: "", epoch)
        return SaveResult(hcFile, true, listOf(line))
    }

    fun saveSae(ap: AccessPoint, commit: SaeCommit, clientMac: String, pwe: SaePweData? = null, epoch: Long? = null): SaveResult? {
        // Do not persist an SAE capture unless its PWE recovered and a .hc49800 line can be written.
        val pweX = pwe?.pweX ?: return null
        val ssidBytes = ap.ssidBytes ?: return null
        if (ssidBytes.isEmpty()) return null
        dir.mkdirs()
        val now = epoch ?: (System.currentTimeMillis() / 1000)
        val record = SaeCaptureRecord(
            ap.bssid, ap.ssid, ssidBytes, clientMac, commit.method, commit.group, now,
            commit.scalar, commit.elementX, commit.elementY, pwe
        )
        val line = HandshakeValidation.hc49800Line(pweX, commit.sender, commit.receiver, ssidBytes)
        val json = freshPath(ap.ssid, ap.bssid, "_sae.json", now)
        json.writeText(SaeJson.encode(record))
        val hcFile = File(dir, "${safeSsid(ap.ssid)}_${dashed(ap.bssid)}.hc49800")
        appendUnique(hcFile, listOf(line))
        appendIndex("SAE", json, ap.bssid, ap.ssid, clientMac, commit.scalar.toString(16).padStart(64, '0').take(16), now)
        return SaveResult(hcFile, true, listOf(line))
    }

    fun saveCredential(kind: String, ap: AccessPoint, value: String, extra: String? = null): SaveResult {
        dir.mkdirs()
        val epoch = System.currentTimeMillis() / 1000
        val file = freshPath(ap.ssid, ap.bssid, "_${kind.lowercase()}.cred", epoch)
        val lines = buildString {
            append("type=").append(kind).append('\n')
            append("bssid=").append(ap.bssid).append('\n')
            append("ssid=").append(ap.ssid ?: "").append('\n')
            append("value=").append(value).append('\n')
            if (!extra.isNullOrEmpty()) append("extra=").append(extra).append('\n')
            append("epoch=").append(epoch).append('\n')
        }
        file.writeText(lines)
        appendIndex(kind, file, ap.bssid, ap.ssid, "", value, epoch)
        return SaveResult(file, true)
    }

    fun saveRawPcap(ssid: String?, bssid: String, records: List<Pair<ByteArray, Double>>, kind: String): SaveResult {
        dir.mkdirs()
        val epoch = System.currentTimeMillis() / 1000
        val file = freshPath(ssid, bssid, "_${kind}.pcap", epoch)
        file.writeBytes(PcapFormat.write(records))
        appendIndex(kind.uppercase(), file, bssid, ssid, "", "", epoch)
        return SaveResult(file, true)
    }
}

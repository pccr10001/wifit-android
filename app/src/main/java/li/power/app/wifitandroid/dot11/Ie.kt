package li.power.app.wifitandroid.dot11

import li.power.app.wifitandroid.dot11.*

const val TAG_SSID = 0
const val TAG_RSN = 48
const val TAG_VENDOR = 221

val RSN_OUI = byteArrayOf(0x00, 0x0f, 0xac.toByte())
val WPA_OUI = byteArrayOf(0x00, 0x50, 0xf2.toByte())
val WFA_OUI = byteArrayOf(0x50, 0x6f, 0x9a.toByte())

const val AKM_802_1X = 1
const val AKM_PSK = 2
const val AKM_FT_802_1X = 3
const val AKM_FT_PSK = 4
const val AKM_802_1X_SHA256 = 5
const val AKM_PSK_SHA256 = 6
const val AKM_SAE = 8
const val AKM_FT_SAE = 9
const val AKM_802_1X_SUITE_B = 11
const val AKM_802_1X_SUITE_B_192 = 12
const val AKM_FT_802_1X_SUITE_B_192 = 13
const val AKM_FILS_SHA256 = 14
const val AKM_FILS_SHA384 = 15
const val AKM_FT_FILS_SHA256 = 16
const val AKM_FT_FILS_SHA384 = 17
const val AKM_OWE = 18
const val AKM_FT_PSK_SHA384 = 19
const val AKM_PSK_SHA384 = 20
const val AKM_FT_802_1X_SHA384 = 22
const val AKM_802_1X_SHA384 = 23
const val AKM_SAE_EXT_KEY = 24
const val AKM_FT_SAE_EXT_KEY = 25

const val CIPHER_WEP40 = 1
const val CIPHER_TKIP = 2
const val CIPHER_CCMP = 4
const val CIPHER_WEP104 = 5
const val CIPHER_AES_128_CMAC = 6
const val CIPHER_GCMP = 8
const val CIPHER_GCMP_256 = 9
const val CIPHER_CCMP_256 = 10
const val CIPHER_BIP_GMAC_256 = 12

val ENTERPRISE_AKM_SUITES = setOf(
    AKM_802_1X, AKM_FT_802_1X, AKM_802_1X_SHA256, AKM_802_1X_SUITE_B, AKM_802_1X_SUITE_B_192,
    AKM_FT_802_1X_SUITE_B_192, AKM_FILS_SHA256, AKM_FILS_SHA384, AKM_FT_FILS_SHA256,
    AKM_FT_FILS_SHA384, AKM_FT_802_1X_SHA384, AKM_802_1X_SHA384
)
val SAE_AKM_SUITES = setOf(AKM_SAE, AKM_FT_SAE, AKM_SAE_EXT_KEY, AKM_FT_SAE_EXT_KEY)
val PSK_AKM_SUITES = setOf(AKM_PSK, AKM_FT_PSK, AKM_PSK_SHA256, AKM_FT_PSK_SHA384, AKM_PSK_SHA384)
val PSK_CAPTURE_AKMS = PSK_AKM_SUITES

private val CIPHER_NAMES = mapOf(
    CIPHER_WEP40 to "WEP-40", CIPHER_TKIP to "TKIP", CIPHER_CCMP to "CCMP",
    CIPHER_WEP104 to "WEP-104", CIPHER_AES_128_CMAC to "BIP-CMAC-128",
    CIPHER_GCMP to "GCMP-128", CIPHER_GCMP_256 to "GCMP-256", CIPHER_CCMP_256 to "CCMP-256"
)

private val AKM_NAMES = mapOf(
    AKM_802_1X to "EAP", AKM_PSK to "PSK", AKM_FT_802_1X to "FT-EAP", AKM_FT_PSK to "FT-PSK",
    AKM_802_1X_SHA256 to "EAP-SHA256", AKM_PSK_SHA256 to "PSK-SHA256", AKM_SAE to "SAE",
    AKM_FT_SAE to "FT-SAE", AKM_802_1X_SUITE_B to "EAP-SUITE-B",
    AKM_802_1X_SUITE_B_192 to "EAP-SUITE-B-192", AKM_FT_802_1X_SUITE_B_192 to "FT-EAP-SUITE-B-192",
    AKM_FILS_SHA256 to "FILS-SHA256", AKM_FILS_SHA384 to "FILS-SHA384",
    AKM_FT_FILS_SHA256 to "FT-FILS-SHA256", AKM_FT_FILS_SHA384 to "FT-FILS-SHA384",
    AKM_OWE to "OWE", AKM_FT_PSK_SHA384 to "FT-PSK-SHA384", AKM_PSK_SHA384 to "PSK-SHA384",
    AKM_FT_802_1X_SHA384 to "FT-EAP-SHA384", AKM_802_1X_SHA384 to "EAP-SHA384",
    AKM_SAE_EXT_KEY to "SAE-EXT-KEY", AKM_FT_SAE_EXT_KEY to "FT-SAE-EXT-KEY"
)

private val WPA_AKM_SUITES = mapOf(1 to AKM_802_1X, 2 to AKM_PSK)
private val WPA3_DATA_CIPHERS = setOf(CIPHER_CCMP, CIPHER_GCMP, CIPHER_GCMP_256, CIPHER_CCMP_256)

data class Ie(val tagId: Int, val body: ByteArray, val raw: ByteArray)

fun iterInspectionElements(data: ByteArray, start: Int = 0): List<Ie> {
    val out = ArrayList<Ie>()
    var i = start
    val n = data.size
    while (i + 2 <= n) {
        val tag = data.u8(i)
        val len = data.u8(i + 1)
        val end = i + 2 + len
        if (end > n) break
        out.add(Ie(tag, data.copyOfRange(i + 2, end), data.copyOfRange(i, end)))
        i = end
    }
    return out
}

fun iterInformationElements(data: ByteArray, start: Int = 0): List<Ie> = iterInspectionElements(data, start)

private fun suiteName(suite: ByteArray, table: Map<Int, String>): String? {
    if (suite.size != 4) return null
    if (!suite.copyOfRange(0, 3).contentEquals(RSN_OUI)) return null
    return table[suite.u8(3)]
}

fun parseRsnElement(tagData: ByteArray): RsnElement? {
    try {
        val n = tagData.size
        if (n < 10) return null
        if (tagData.le16(0) != 1) return null
        val group = if (tagData.copyOfRange(2, 5).contentEquals(RSN_OUI)) tagData.u8(5) else null
        var p = 6
        val pwCount = tagData.le16(p); p += 2
        if (p + 4 * pwCount > n) return null
        var pairwise: String? = null
        val pairwiseSuites = ArrayList<Int>()
        for (i in 0 until pwCount) {
            val suite = tagData.copyOfRange(p, p + 4)
            val name = suiteName(suite, CIPHER_NAMES)
            if (suite.copyOfRange(0, 3).contentEquals(RSN_OUI)) pairwiseSuites.add(suite.u8(3))
            if (pairwise == null && name != null) pairwise = name
            p += 4
        }
        if (p + 2 > n) return null
        val akmCount = tagData.le16(p); p += 2
        if (p + 4 * akmCount > n) return null
        val akms = ArrayList<String>()
        val akmSuites = ArrayList<Int>()
        var vendorAkm = false
        for (i in 0 until akmCount) {
            val suite = tagData.copyOfRange(p, p + 4); p += 4
            if (suite.size != 4) continue
            if (suite.copyOfRange(0, 3).contentEquals(RSN_OUI)) {
                val sid = suite.u8(3)
                if (!akmSuites.contains(sid)) akmSuites.add(sid)
                val name = AKM_NAMES[sid] ?: ("AKM-" + suite.hex())
                if (!akms.contains(name)) akms.add(name)
            } else {
                vendorAkm = true
                val name = when {
                    suite.contentEquals(WFA_OUI + byteArrayOf(1)) -> "OSEN"
                    suite.contentEquals(WFA_OUI + byteArrayOf(2)) -> "DPP"
                    else -> "Vendor"
                }
                if (!akms.contains(name)) akms.add(name)
            }
        }
        var pmfCapable = false
        var pmfRequired = false
        var gmcs: Int? = null
        if (p < n) {
            if (p + 2 > n) return null
            val caps = tagData.le16(p)
            pmfCapable = (caps and 0x0080) != 0
            pmfRequired = (caps and 0x0040) != 0
            p += 2
            if (p < n) {
                if (p + 2 > n) return null
                val pmkidCount = tagData.le16(p); p += 2
                val pmkidBytes = 16 * pmkidCount
                if (p + pmkidBytes > n) return null
                p += pmkidBytes
                if (p < n && p + 4 > n) return null
                if (p + 4 <= n && tagData.copyOfRange(p, p + 3).contentEquals(RSN_OUI)) gmcs = tagData.u8(p + 3)
            }
        }
        return RsnElement(group, pairwise, pairwiseSuites, pwCount, akms, akmSuites, akmCount, vendorAkm, pmfCapable, pmfRequired, gmcs)
    } catch (e: Exception) {
        return null
    }
}

fun parseWpaElement(tagData: ByteArray): WpaElement? {
    val n = tagData.size
    if (n < 12 || tagData.le16(4) != 1) return null
    val pwCount = tagData.le16(10)
    var p = 12
    if (p + 4 * pwCount + 2 > n) return null
    var pairwise: String? = null
    for (i in 0 until pwCount) {
        val suite = tagData.copyOfRange(p, p + 4)
        if (pairwise == null && suite.copyOfRange(0, 3).contentEquals(WPA_OUI)) pairwise = CIPHER_NAMES[suite.u8(3)]
        p += 4
    }
    val akmCount = tagData.le16(p); p += 2
    if (p + 4 * akmCount > n) return null
    val akms = ArrayList<String>()
    val akmSuites = ArrayList<Int>()
    var vendor = false
    for (i in 0 until akmCount) {
        val suite = tagData.copyOfRange(p, p + 4); p += 4
        val akm = if (suite.copyOfRange(0, 3).contentEquals(WPA_OUI)) WPA_AKM_SUITES[suite.u8(3)] else null
        if (akm == null) {
            vendor = true
            if (!akms.contains("Vendor")) akms.add("Vendor")
        } else {
            val name = AKM_NAMES[akm] ?: "AKM-$akm"
            if (!akmSuites.contains(akm)) akmSuites.add(akm)
            if (!akms.contains(name)) akms.add(name)
        }
    }
    return WpaElement(pairwise, akms, akmSuites, vendor)
}

private fun enterpriseAkmsOnly(rsn: RsnElement): Boolean =
    rsn.akmSuiteCount == rsn.akmSuites.size && rsn.akmSuites.isNotEmpty() && rsn.akmSuites.all { it in ENTERPRISE_AKM_SUITES }

private fun modernRsnCiphers(rsn: RsnElement): Boolean =
    rsn.groupCipherSuite in WPA3_DATA_CIPHERS &&
        rsn.pairwiseCipherCount == rsn.pairwiseCipherSuites.size &&
        rsn.pairwiseCipherSuites.isNotEmpty() &&
        rsn.pairwiseCipherSuites.all { it in WPA3_DATA_CIPHERS }

private fun wpa3Enterprise192(rsn: RsnElement): Boolean =
    rsn.pmfRequired && rsn.pairwiseCipherCount == 1 &&
        rsn.pairwiseCipherSuites == listOf(CIPHER_GCMP_256) &&
        rsn.groupCipherSuite == CIPHER_GCMP_256 && rsn.groupManagementCipherSuite == CIPHER_BIP_GMAC_256

fun classifyWpa3Enterprise(rsn: RsnElement, hasWpa: Boolean): Pair<Boolean, Boolean> {
    if (hasWpa || !rsn.pmfCapable || !enterpriseAkmsOnly(rsn)) return Pair(false, false)
    val suites = rsn.akmSuites.toSet()
    if (wpa3Enterprise192(rsn)) {
        if (suites == setOf(AKM_802_1X_SUITE_B_192)) return Pair(true, false)
        val ft192 = setOf(AKM_802_1X_SUITE_B_192, AKM_FT_802_1X_SUITE_B_192)
        if (AKM_FT_802_1X_SUITE_B_192 in suites && suites.all { it in ft192 }) return Pair(true, false)
    }
    if (!modernRsnCiphers(rsn) || AKM_802_1X_SHA256 !in suites) return Pair(false, false)
    if (AKM_802_1X in suites) return Pair(!rsn.pmfRequired, !rsn.pmfRequired)
    return Pair(rsn.pmfRequired, false)
}

fun rsnAkmSelection(data: ByteArray, start: Int = 0): Pair<Int?, Boolean> {
    var end = start
    for (ie in iterInformationElements(data, start)) {
        if (ie.tagId == 48) {
            val rsn = parseRsnElement(ie.body)
            if (rsn != null && rsn.akmSuiteCount == 1 && rsn.akmSuites.size == 1) return Pair(rsn.akmSuites[0], false)
            return Pair(null, true)
        }
        end += ie.raw.size
    }
    return Pair(null, end < data.size && data.u8(end) == 48)
}

private fun isPyPrintable(cp: Int): Boolean {
    return when (Character.getType(cp)) {
        Character.CONTROL.toInt(), Character.FORMAT.toInt(), Character.SURROGATE.toInt(),
        Character.PRIVATE_USE.toInt(), Character.UNASSIGNED.toInt(),
        Character.LINE_SEPARATOR.toInt(), Character.PARAGRAPH_SEPARATOR.toInt(),
        Character.SPACE_SEPARATOR.toInt() -> cp == ' '.code
        else -> true
    }
}

fun ssidText(ssidBytes: ByteArray): String {
    val decoder = Charsets.UTF_8.newDecoder()
        .onMalformedInput(java.nio.charset.CodingErrorAction.IGNORE)
        .onUnmappableCharacter(java.nio.charset.CodingErrorAction.IGNORE)
    val text = decoder.decode(java.nio.ByteBuffer.wrap(ssidBytes)).toString()
    if (text.isEmpty()) return ssidBytes.joinToString("") { "\\x%02x".format(it.toInt() and 0xFF) }
    val sb = StringBuilder()
    var i = 0
    while (i < text.length) {
        val cp = text.codePointAt(i)
        val piece = String(Character.toChars(cp))
        if (isPyPrintable(cp)) sb.append(piece)
        else for (b in piece.toByteArray(Charsets.UTF_8)) sb.append("\\x%02x".format(b.toInt() and 0xFF))
        i += Character.charCount(cp)
    }
    return sb.toString()
}

private val CHIPSET_BY_VENDOR_IE_OUI = mapOf(
    "001018" to "Broadcom", "000c43" to "MediaTek", "000ce7" to "MediaTek",
    "00037f" to "Qualcomm", "8cfdf0" to "Qualcomm", "00e04c" to "Realtek"
)

fun wpsText(valBytes: ByteArray): String {
    var end = valBytes.size
    while (end > 0 && valBytes[end - 1].toInt() == 0) end--
    return String(valBytes, 0, end, Charsets.UTF_8).trim()
}

private val WPS_DEVICE_CATEGORIES = mapOf(
    1 to "computer", 2 to "input_device", 3 to "printer", 4 to "camera", 5 to "storage",
    7 to "display", 8 to "multimedia", 9 to "gaming", 10 to "telephone", 11 to "audio"
)

fun deviceTypeLabel(valBytes: ByteArray): String? {
    if (valBytes.size < 2) return null
    val category = valBytes.be16(0)
    return WPS_DEVICE_CATEGORIES[category]
}

private fun wpsVersion2(vext: ByteArray): Int? {
    if (vext.size < 3) return null
    if (!vext.copyOfRange(0, 3).contentEquals(byteArrayOf(0x00, 0x37, 0x2a))) return null
    var j = 3
    while (j + 2 <= vext.size) {
        val subId = vext.u8(j)
        val subLen = vext.u8(j + 1)
        j += 2
        if (j + subLen > vext.size) break
        if (subId == 0x00 && subLen >= 1) return vext.u8(j)
        j += subLen
    }
    return null
}

fun parseWpsElement(data: ByteArray): WpsElement {
    var locked = false
    var state: Int? = null
    var configMethods = 0
    var devicePasswordId: Int? = null
    var selectedRegistrar = false
    var manufacturer: String? = null
    var modelName: String? = null
    var modelNumber: String? = null
    var deviceName: String? = null
    var deviceType: String? = null
    var version1 = false
    var version2 = 0
    var i = 0
    while (i + 4 <= data.size) {
        val attr = data.be16(i)
        val ln = data.be16(i + 2)
        i += 4
        if (i + ln > data.size) break
        val v = data.copyOfRange(i, i + ln)
        i += ln
        when (attr) {
            0x1057 -> if (ln >= 1) locked = v.u8(0) == 1
            0x1044 -> if (ln >= 1) state = v.u8(0)
            0x1008 -> if (ln >= 2) configMethods = (v.u8(0) shl 8) or v.u8(1)
            0x1012 -> if (ln >= 2) devicePasswordId = (v.u8(0) shl 8) or v.u8(1)
            0x1041 -> if (ln >= 1) selectedRegistrar = v.u8(0) == 1
            0x1021 -> wpsText(v).takeIf { it.isNotEmpty() }?.let { manufacturer = it }
            0x1023 -> wpsText(v).takeIf { it.isNotEmpty() }?.let { modelName = it }
            0x1024 -> wpsText(v).takeIf { it.isNotEmpty() }?.let { modelNumber = it }
            0x1011 -> wpsText(v).takeIf { it.isNotEmpty() }?.let { deviceName = it }
            0x1054 -> deviceTypeLabel(v)?.let { deviceType = it }
            0x104a -> if (ln >= 1) version1 = true
            0x1049 -> wpsVersion2(v)?.let { version2 = it }
        }
    }
    val version = when {
        version2 >= 0x20 -> "2.0"
        version1 -> "1.0"
        else -> null
    }
    return WpsElement(locked, state, version, configMethods, devicePasswordId, selectedRegistrar,
        manufacturer, modelName, modelNumber, deviceName, deviceType)
}

fun parseElements(elements: ByteArray, privacy: Boolean): Elements {
    var ssid: String? = null
    var ssidBytes: ByteArray? = null
    var hasWpa = false
    var hasRsn = false
    var hasWpa3 = false
    var transitionMode = false
    var beaconProtection = false
    var rsnElement: RsnElement? = null
    var rsnElementRaw: ByteArray? = null
    var wpaElement: WpaElement? = null
    var chipset: String? = null
    var channelDs: Int? = null
    var channelHt: Int? = null
    var channelVht: Int? = null
    var channelSwitch: ChannelSwitchAnnouncement? = null
    var saeH2eOnly = false
    var seenSsid = false
    val wpsPayloads = ArrayList<ByteArray>()

    for (ie in iterInformationElements(elements)) {
        val td = ie.body
        when (ie.tagId) {
            0 -> if (!seenSsid) {
                seenSsid = true
                if (td.size <= 32 && td.all { it.toInt() == 0 }) {
                    ssidBytes = td
                } else if (td.size <= 32) {
                    ssid = ssidText(td)
                    ssidBytes = td
                }
            }
            1, 50 -> if (td.any { (it.toInt() and 0xFF) == 0xFB }) saeH2eOnly = true
            3 -> if (td.size == 1) channelDs = td.u8(0)
            61 -> if (td.isNotEmpty()) channelHt = td.u8(0)
            192 -> if (td.size >= 2) channelVht = td.u8(1)
            37 -> if (td.size == 3 && channelSwitch == null) channelSwitch = ChannelSwitchAnnouncement(td.u8(1), td.u8(2))
            60 -> if (td.size == 4) channelSwitch = ChannelSwitchAnnouncement(td.u8(2), td.u8(3))
            127 -> if (td.size >= 11) beaconProtection = (td.u8(10) and 0x10) != 0
            48 -> {
                hasRsn = true
                val rsn = parseRsnElement(td)
                if (rsn != null) {
                    rsnElementRaw = ie.raw
                    rsnElement = rsn
                    hasWpa3 = rsn.akmSuites.any { it in SAE_AKM_SUITES }
                    transitionMode = hasWpa3 && rsn.akmSuites.any { it in PSK_AKM_SUITES }
                } else if (rsnElement == null && rsnElementRaw == null) {
                    rsnElementRaw = ie.raw
                }
            }
            221 -> if (td.size >= 4) {
                val oui = td.copyOfRange(0, 3)
                val ouiType = td.u8(3)
                if (oui.contentEquals(WPA_OUI)) {
                    if (ouiType == 1) {
                        hasWpa = true
                        if (wpaElement == null) wpaElement = parseWpaElement(td)
                    } else if (ouiType == 4) {
                        wpsPayloads.add(td.copyOfRange(4, td.size))
                    }
                } else {
                    val cs = CHIPSET_BY_VENDOR_IE_OUI[oui.hex()]
                    if (cs != null && chipset == null) chipset = cs
                }
            }
        }
    }
    val wps = if (wpsPayloads.isNotEmpty()) parseWpsElement(wpsPayloads.reduce { a, b -> a + b }) else null
    if (rsnElement == null && wpaElement != null) hasRsn = false
    if (rsnElement != null) {
        val (ent3, entTrans) = classifyWpa3Enterprise(rsnElement, hasWpa)
        hasWpa3 = hasWpa3 || ent3
        transitionMode = transitionMode || entTrans
    }
    val channel = channelDs ?: channelHt ?: channelVht
    val akms: List<String> = rsnElement?.akms ?: wpaElement?.akms ?: emptyList()
    val pairwise = rsnElement?.pairwiseCipher ?: wpaElement?.pairwiseCipher
    val enc = encryptionLabel(privacy, hasRsn, hasWpa, hasWpa3, transitionMode, akms, pairwise)
    return Elements(ssid, ssidBytes, channel, enc, rsnElement, rsnElementRaw, wpaElement, wps, chipset,
        beaconProtection, hasWpa3, transitionMode, channelSwitch, saeH2eOnly)
}

private fun encryptionLabel(
    privacy: Boolean, hasRsn: Boolean, hasWpa: Boolean, hasWpa3: Boolean, transitionMode: Boolean,
    akms: List<String>, pairwise: String?
): String {
    if (hasRsn) {
        val hasSae = akms.any { it.contains("SAE") }
        val hasPsk = akms.any { it.contains("PSK") }
        val ent = akms.filter { it.startsWith("EAP") || it.startsWith("FT-EAP") }
        val hasOwe = akms.contains("OWE")
        val wpaTag = when {
            transitionMode -> "WPA2/WPA3"
            hasWpa3 -> "WPA3"
            hasOwe -> "OWE"
            else -> "WPA2"
        }
        val akmTag = when {
            hasSae && hasPsk -> "PSK+SAE"
            hasSae -> "SAE"
            hasOwe -> null
            ent.isNotEmpty() && hasPsk -> "PSK+" + ent.joinToString("+")
            ent.isNotEmpty() -> ent.joinToString("+")
            hasPsk -> "PSK"
            else -> if (akms.isNotEmpty()) akms.joinToString("+") else null
        }
        val parts = ArrayList<String>()
        parts.add(wpaTag)
        if (akmTag != null) parts.add(akmTag)
        if (pairwise != null) parts.add(pairwise)
        return parts.joinToString("-")
    }
    if (hasWpa) {
        if (akms.isEmpty()) return "WPA-PSK-TKIP"
        val parts = ArrayList<String>()
        parts.add("WPA"); parts.add(akms.joinToString("+")); if (pairwise != null) parts.add(pairwise)
        return parts.joinToString("-")
    }
    return if (privacy) "WEP" else "OPEN"
}

fun forcePskAkm(rsnIe: ByteArray, akm: Int = AKM_PSK, pmfCapable: Boolean = false): ByteArray? {
    if (rsnIe.size < 2 || rsnIe.u8(0) != 0x30) return null
    val len = rsnIe.u8(1)
    val body = if (2 + len <= rsnIe.size) rsnIe.copyOfRange(2, 2 + len) else return null
    if (body.size < 8) return null
    val pwCount = body.le16(6)
    val akmOff = 8 + 4 * pwCount
    if (akmOff + 2 > body.size) return null
    val akmCount = body.le16(akmOff)
    val akmEnd = akmOff + 2 + 4 * akmCount
    if (akmEnd > body.size) return null
    val newAkm = byteArrayOf(0x01, 0x00) + RSN_OUI + byteArrayOf(akm.toByte())
    val tail = if (pmfCapable) byteArrayOf(0x80.toByte(), 0x00, 0x00, 0x00) + RSN_OUI + byteArrayOf(CIPHER_AES_128_CMAC.toByte())
    else byteArrayOf(0x00, 0x00)
    val newBody = body.copyOfRange(0, akmOff) + newAkm + tail
    return byteArrayOf(0x30, newBody.size.toByte()) + newBody
}

val GENERIC_RSN_IE: ByteArray = byteArrayOf(
    0x30, 0x14, 0x01, 0x00, 0x00, 0x0f, 0xac.toByte(), 0x04,
    0x01, 0x00, 0x00, 0x0f, 0xac.toByte(), 0x04,
    0x01, 0x00, 0x00, 0x0f, 0xac.toByte(), 0x02,
    0x00, 0x00
)

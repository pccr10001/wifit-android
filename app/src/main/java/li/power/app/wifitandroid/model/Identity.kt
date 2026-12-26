package li.power.app.wifitandroid.model

/** wifit3 models/identity.py: text cleaning, canonical vendor names, source-priority identity. */
object IdentityRules {
    private val DUMMY_STRINGS = setOf(
        "0", "00000000", "12345", "123456", "12345678", "1.0", "n/a", "na", "none",
        "default", "unknown", "null", "undefined", "generic", "string",
        "wi-fi protected setup router", "wifi protected setup router", "wps router",
        "ralink wireless access point", "ralink wireless ap", "ralinkaps",
        "realtek wireless access point", "realtek wireless ap"
    )
    private val CANONICAL_PATTERNS = listOf(
        Regex("\\basus(?:tek)?\\b", RegexOption.IGNORE_CASE) to "ASUS",
        Regex("\\bnetgear\\b", RegexOption.IGNORE_CASE) to "Netgear",
        Regex("\\btp[-\\s]?link\\b", RegexOption.IGNORE_CASE) to "TP-Link",
        Regex("\\bcisco\\b", RegexOption.IGNORE_CASE) to "Cisco",
        Regex("\\blinksys\\b", RegexOption.IGNORE_CASE) to "Linksys",
        Regex("\\bd[-\\s]?link\\b", RegexOption.IGNORE_CASE) to "D-Link",
        Regex("\\bbelkin\\b", RegexOption.IGNORE_CASE) to "Belkin",
        Regex("\\bkaon\\b", RegexOption.IGNORE_CASE) to "Kaon",
        Regex("\\b(?:mikrotik|routerboard(?:\\.com)?)\\b", RegexOption.IGNORE_CASE) to "MikroTik",
        Regex("\\bubiquiti\\b", RegexOption.IGNORE_CASE) to "Ubiquiti",
        Regex("\\btechnicolor\\b", RegexOption.IGNORE_CASE) to "Technicolor",
        Regex("\\bavm\\b|audiovisuelles marketing", RegexOption.IGNORE_CASE) to "AVM",
        Regex("\\bamv\\b|amv audio", RegexOption.IGNORE_CASE) to "AMV",
        Regex("\\bepson\\b", RegexOption.IGNORE_CASE) to "Epson",
        Regex("\\bapple\\b", RegexOption.IGNORE_CASE) to "Apple",
        Regex("\\bralink\\b", RegexOption.IGNORE_CASE) to "Ralink",
        Regex("\\bnokia\\b", RegexOption.IGNORE_CASE) to "Nokia",
        Regex("\\b(?:hewlett[-\\s]?packard|hp)\\b", RegexOption.IGNORE_CASE) to "HP",
        Regex("\\bcommscope\\b", RegexOption.IGNORE_CASE) to "CommScope",
        Regex("\\bjensen\\b", RegexOption.IGNORE_CASE) to "Jensen"
    )
    val SILICON_ODMS = setOf("Ralink", "Realtek", "Celeno", "Broadcom", "MediaTek", "Qualcomm Atheros")

    fun cleanText(value: String?): String? {
        if (value == null) return null
        val cleaned = value.trim().trim('\u0000')
        if (cleaned.isEmpty() || cleaned.lowercase() in DUMMY_STRINGS) return null
        if (cleaned.all { it == '?' }) return null
        return cleaned
    }

    fun canonicalVendor(name: String?): String? {
        val cleaned = cleanText(name) ?: return null
        for ((pattern, canonical) in CANONICAL_PATTERNS) {
            if (pattern.containsMatchIn(cleaned)) return canonical
        }
        return cleaned
    }
}

enum class IdSource(val label: String) {
    WSC_M1("WSC M1"), WSC_BEACON("WSC Beacon"), OUI("IEEE OUI")
}

enum class IdKey { MANUFACTURER, MODEL_NAME, MODEL_NUMBER, DEVICE_NAME, DEVICE_TYPE, SERIAL_NUMBER }

class ApIdentity {
    private val evidence = HashMap<IdKey, HashMap<IdSource, String>>()

    @Synchronized
    fun set(source: IdSource, key: IdKey, value: String?) {
        var cleaned = IdentityRules.cleanText(value) ?: return
        if (key == IdKey.MANUFACTURER) cleaned = IdentityRules.canonicalVendor(cleaned) ?: cleaned
        evidence.getOrPut(key) { HashMap() }[source] = cleaned
    }

    fun update(
        source: IdSource,
        manufacturer: String? = null, modelName: String? = null, modelNumber: String? = null,
        deviceName: String? = null, serialNumber: String? = null, deviceType: String? = null
    ) {
        set(source, IdKey.MANUFACTURER, manufacturer)
        set(source, IdKey.MODEL_NAME, modelName)
        set(source, IdKey.MODEL_NUMBER, modelNumber)
        set(source, IdKey.DEVICE_NAME, deviceName)
        set(source, IdKey.SERIAL_NUMBER, serialNumber)
        set(source, IdKey.DEVICE_TYPE, deviceType)
    }

    fun get(key: IdKey): Pair<String?, IdSource?> {
        val sources = evidence[key] ?: return Pair(null, null)
        for (src in IdSource.values()) sources[src]?.let { return Pair(it, src) }
        return Pair(null, null)
    }

    fun getSourceValue(key: IdKey, source: IdSource): String? = evidence[key]?.get(source)
    fun hasSource(source: IdSource): Boolean = evidence.values.any { source in it }

    val manufacturer: String?
        get() {
            val (val0, _) = get(IdKey.MANUFACTURER)
            if (val0 in IdentityRules.SILICON_ODMS) {
                val oui = getSourceValue(IdKey.MANUFACTURER, IdSource.OUI)
                if (oui != null && oui !in IdentityRules.SILICON_ODMS) return oui
            }
            return val0
        }
    val modelName: String? get() = get(IdKey.MODEL_NAME).first
    val modelNumber: String? get() = get(IdKey.MODEL_NUMBER).first
    val deviceName: String? get() = get(IdKey.DEVICE_NAME).first
    val deviceType: String? get() = get(IdKey.DEVICE_TYPE).first

    private fun validModel(v: String?): Boolean {
        if (v.isNullOrEmpty()) return false
        val m = manufacturer
        if (m != null && v.trim().lowercase() == m.trim().lowercase()) return false
        return true
    }

    val model: String?
        get() = when {
            validModel(modelName) -> modelName
            validModel(modelNumber) -> modelNumber
            validModel(deviceName) -> deviceName
            else -> null
        }

    private fun nameSummary(): String {
        val m = manufacturer
        val md = model
        if (m == null) return md ?: ""
        if (md == null) return m
        val ml = m.lowercase(); val mol = md.lowercase()
        if (ml in mol || mol.startsWith(ml.split(" ")[0])) return md
        return "$m $md"
    }

    fun summary(): String {
        val dt = deviceType
        return if (dt != null) "${nameSummary()} ($dt)".trim() else nameSummary()
    }

    fun updateWps(wps: li.power.app.wifitandroid.dot11.WpsElement, source: IdSource = IdSource.WSC_BEACON) {
        update(source, manufacturer = wps.manufacturer, modelName = wps.modelName,
            modelNumber = wps.modelNumber, deviceName = wps.deviceName, deviceType = wps.deviceType)
    }
}

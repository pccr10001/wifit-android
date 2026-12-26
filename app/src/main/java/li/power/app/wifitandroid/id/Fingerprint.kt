package li.power.app.wifitandroid.id

data class Fingerprint(val emoji: String, val label: String)

object FingerprintDb {
    private val RING = setOf("00b463", "187f88", "242bd6", "343ea4", "50e467", "54e019", "5c475e", "649a63", "90486c", "9c7613", "ac9fc3", "c4dbad", "cc3bfb")
    private val ROKU = setOf("000d4b", "080581", "105932", "20efbd", "345e08", "5006f5", "544ef0", "6092c8", "7c67ab", "84eaed", "88dea9", "8ac72e", "8c4962", "9cf1d4", "a8b57c", "ac3a7a", "acae19", "b0a737", "b0ee7b", "b83e59", "b8a175", "bcd7d4", "c83a6b", "cc6da0", "d04d2c", "d4bedc", "d4e22f", "d83134", "dc3a5e", "ec9b75", "f8b22c")
    private val SONOS = setOf("000e58", "347e5c", "38420b", "48a6b8", "542a1b", "5caafd", "60f620", "74ca60", "7828ca", "804af2", "949f3e", "b8e937", "c43875", "eabea7", "f0f6c1", "f85c24")
    private val NEST = setOf("18b430", "641666")
    private val IROBOT = setOf("4cb9ea", "501479", "acf473")
    private val TESLA = setOf("0c298f", "4cfcaa", "54f8f0", "90e643", "98ed5c", "d44f14")

    private fun matchVendor(vendor: String?, regex: String): Boolean =
        vendor != null && Regex(regex, RegexOption.IGNORE_CASE).containsMatchIn(vendor)

    fun fingerprint(mac: String?): Fingerprint? {
        if (mac == null) return null
        val raw = mac.replace(":", "").replace("-", "").lowercase()
        val oui = if (raw.length >= 6) raw.substring(0, 6) else ""
        val vendor = OuiDb.vendorForMac(mac)
        val ouis = listOfNotNull(oui, if (raw.length >= 7) raw.substring(0, 7) else null)
        if (RING.any { it in ouis }) return Fingerprint("🔔", "Ring device")
        if (ROKU.any { it in ouis }) return Fingerprint("📺", "Roku")
        if (SONOS.any { it in ouis }) return Fingerprint("🔊", "Sonos speaker")
        if (NEST.any { it in ouis }) return Fingerprint("🏠", "Nest device")
        if (IROBOT.any { it in ouis }) return Fingerprint("🧹", "iRobot vacuum")
        if (TESLA.any { it in ouis }) return Fingerprint("🚘", "Tesla vehicle")
        val rules = listOf(
            "📦" to "\\bamazon\\b", "🍎" to "\\bapple\\b", "🤖" to "\\bgoogle\\b", "🪟" to "\\bmicrosoft\\b",
            "🍓" to "\\braspberry pi\\b", "🔵" to "\\bsamsung\\b", "🔊" to "^bose$", "🔊" to "\\bsennheiser\\b",
            "🎮" to "\\bSony Interactive Entertainment\\b", "🎮" to "\\bNintendo\\b", "🥽" to "\\bOculus\\b",
            "📱" to "\\b(Xiaomi Mobile)\\b", "📱" to "\\b(Motorola Mobility)\\b",
            "📑" to "(\\bhewlett packard\\b|^hp [^t]|^hp$)", "📑" to "\\bcanon\\b", "📑" to "\\bbrother\\b", "📑" to "^seiko epson",
            "🛜" to "\\bComcast\\b", "🛜" to "\\bVantiva\\b", "🛜" to "\\bASUSTek\\b", "🛜" to "\\b(CommScope|arris)\\b",
            "🛜" to "\\b(arcadyan|ubiquiti|tp-link|netgear|linksys|aruba|eero)\\b",
            "🔒" to "\\bassa abloy\\b", "📹" to "\\bwyze labs\\b", "🚨" to "\\bsimplisafe\\b", "📺" to "\\bvizio\\b",
            "⌚" to "\\b(garmin|fitbit)\\b", "🚲" to "\\bpeloton\\b", "🌄" to "\\baura home\\b"
        )
        for ((emoji, regex) in rules) if (matchVendor(vendor, regex)) return Fingerprint(emoji, "${vendor ?: "Unknown"} device")
        return if (vendor != null) Fingerprint(" ", "$vendor device") else null
    }
}

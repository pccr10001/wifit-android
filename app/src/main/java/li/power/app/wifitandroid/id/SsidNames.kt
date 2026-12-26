package li.power.app.wifitandroid.id

object SsidNames {
    private val SUFFIX_RE = Regex("[\\s_-]+(?:(?:2[._]?4|5|6)(?:g(?:hz)?)?|guest|visitor|iot|smart)$", RegexOption.IGNORE_CASE)

    fun stripSuffix(ssid: String): String {
        var current = ssid
        var stripped = SUFFIX_RE.replace(current, "")
        while (stripped != current) {
            current = stripped
            stripped = SUFFIX_RE.replace(current, "")
        }
        return current
    }

    val SIBLING_SUFFIXES: List<String> = listOf(
        "",
        "-Guest", "_Guest", " Guest", "-guest", "_guest", " guest", "-GUEST", "_GUEST", " GUEST",
        "-Visitor", "_Visitor", " Visitor",
        "-IoT", "_IoT", " IoT", "-iot", "_iot", " iot", "-IOT", "_IOT", " IOT", "-Smart", "_Smart", " Smart",
        "-2.4G", "_2.4G", " 2.4G", "-2.4GHz", "_2.4GHz", " 2.4GHz", "-2G", "_2G", " 2G", "-2", "_2", " 2", "2",
        "-5G", "_5G", " 5G", "-5GHz", "_5GHz", " 5GHz", "-5", "_5",
        "-Guest-2.4G", "_Guest_2G", "-Guest 2G", "-Guest-2.4G", "-Guest-5G", "_Guest_5G", "-Guest 5G", "-Guest-5G",
        "-5G-GUEST", "_5G-GUEST", "-2.4G-GUEST", "_2.4G-GUEST", "-5G_Guest", "_5G_Guest", "-2.4G_Guest", "_2.4G_Guest",
        "-EXT", "_EXT", " EXT", "-Ext", "_Ext", " Ext", "-ext", "_ext", " ext", "-EXT2G", "_EXT2G", "-EXT5G", "_EXT5G",
        "-RE", "_RE"
    )

    fun candidatesFromSibling(siblingSsid: String?): List<String> {
        if (siblingSsid.isNullOrEmpty()) return emptyList()
        val base = stripSuffix(siblingSsid)
        val out = ArrayList<String>()
        out.add(siblingSsid)
        for (suffix in SIBLING_SUFFIXES) {
            val cand = (base + suffix).trimEnd()
            if (cand.isNotEmpty() && cand !in out && cand.toByteArray(Charsets.UTF_8).size <= 32) out.add(cand)
        }
        return out
    }
}

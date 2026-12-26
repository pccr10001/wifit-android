package li.power.app.wifitandroid.crack

import kotlinx.coroutines.yield
import java.io.File

data class CrackerConfig(
    val wordlists: List<String> = emptyList(),
    val defaultPasswords: Boolean = true,
    val ssidVariants: Boolean = true,
    val probedSsidPasswords: Boolean = true,
    val probedSsids: List<String> = emptyList(),
    val extraPasswords: List<String> = emptyList(),
    val defaultPasswordList: List<String> = emptyList()
)

data class CrackProgress(
    val tried: Long = 0, val total: Long = 0, val source: String = "",
    val cracked: Map<String, String> = emptyMap()
)

data class CrackResult(
    val cracked: Map<String, String>, val tried: Long, val total: Long,
    val exhausted: Boolean, val stopped: Boolean = false, val error: String? = null
)

object CpuCracker {
    private fun buildSources(lines: List<Hc22000Line>, config: CrackerConfig): List<Pair<String, Sequence<String>>> {
        val sources = ArrayList<Pair<String, Sequence<String>>>()
        val ssids = lines.map { String(it.ssidBytes, Charsets.UTF_8) }.distinct()
        val bssids = lines.map { it.bssid }.distinct()
        if (config.ssidVariants) {
            val networks = lines.map { Pair(it.ssidBytes, it.bssid) }.distinctBy { Pair(String(it.first), it.second) }
            val variants = PasswordSources.allSsidVariants(networks)
            if (variants.isNotEmpty()) sources.add("SSID variants" to variants.asSequence())
        }
        if (config.probedSsidPasswords && config.probedSsids.isNotEmpty()) {
            val p = PasswordSources.ssidPasswords(config.probedSsids)
            if (p.isNotEmpty()) sources.add("Probed SSIDs" to p.asSequence())
        }
        if (config.extraPasswords.isNotEmpty()) sources.add("Extra passwords" to config.extraPasswords.asSequence())
        if (config.defaultPasswords && config.defaultPasswordList.isNotEmpty()) {
            sources.add("Default passwords" to config.defaultPasswordList.asSequence().filter { WpaCrypto.isValidPsk(it) })
        }
        for (path in PasswordSources.expandWordlists(config.wordlists)) {
            sources.add(File(path).name to PasswordSources.readPasswords(File(path)))
        }
        return sources
    }

    suspend fun crack(
        lines: List<Hc22000Line>,
        config: CrackerConfig,
        shouldStop: () -> Boolean = { false },
        onProgress: (CrackProgress) -> Unit = {}
    ): CrackResult {
        val uniqueLines = lines.distinctBy { it.raw }
        if (uniqueLines.isEmpty()) return CrackResult(emptyMap(), 0, 0, exhausted = true, error = "No valid hash lines")
        val groups = uniqueLines.groupBy { it.essid }
        val cracked = LinkedHashMap<String, String>() // raw line -> psk
        var tried = 0L
        val sources = buildSources(uniqueLines, config)
        if (sources.isEmpty()) return CrackResult(emptyMap(), 0, 0, exhausted = true, error = "No passwords to try")
        for ((name, seq) in sources) {
            if (shouldStop()) return CrackResult(HashMap(cracked), tried, sources.size.toLong(), exhausted = false, stopped = true)
            for (psk in seq) {
                if (shouldStop()) return CrackResult(HashMap(cracked), tried, sources.size.toLong(), exhausted = false, stopped = true)
                tried++
                for ((_, lineList) in groups) {
                    val pending = lineList.filter { !cracked.containsKey(it.raw) }
                    if (pending.isEmpty()) continue
                    val pmk: ByteArray = try {
                        if (psk.length == 64 && WpaCrypto.isHex(psk)) WpaCrypto.hexDecode(psk)
                        else WpaCrypto.derivePmk(psk, pending.first().ssidBytes)
                    } catch (_: Exception) { continue }
                    for (line in pending) {
                        if (WpaPsk.pmkMatches(pmk, line)) cracked[line.raw] = psk
                    }
                }
                if (tried % 64L == 0L) {
                    onProgress(CrackProgress(tried, sources.size.toLong(), name, HashMap(cracked)))
                    yield()
                }
                if (cracked.size == uniqueLines.size) {
                    onProgress(CrackProgress(tried, sources.size.toLong(), name, HashMap(cracked)))
                    return CrackResult(HashMap(cracked), tried, sources.size.toLong(), exhausted = false)
                }
            }
            onProgress(CrackProgress(tried, sources.size.toLong(), name, HashMap(cracked)))
            yield()
        }
        return CrackResult(HashMap(cracked), tried, sources.size.toLong(), exhausted = true)
    }

    fun loadDefaultPasswords(file: File): List<String> = try {
        file.readLines().map { it.trim() }.filter { it.isNotEmpty() && WpaCrypto.isValidPsk(it) }
    } catch (_: Exception) { emptyList() }
}

object AutoCrackPolicy {
    fun crossesThreshold(beforeAuthorized: Boolean, afterAuthorizedCount: Int, afterHasLines: Boolean): Boolean =
        if (!afterHasLines) false else !beforeAuthorized
}

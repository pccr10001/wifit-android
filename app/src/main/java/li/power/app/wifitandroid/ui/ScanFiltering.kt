package li.power.app.wifitandroid.ui

import li.power.app.wifitandroid.core.EngineSettings
import li.power.app.wifitandroid.wlan.ApRowView
import java.util.Locale

object ScanFiltering {
    fun apply(rows: List<ApRowView>, f: ScanFilterState, settings: EngineSettings): List<ApRowView> {
        val tokens = f.text.lowercase(Locale.ROOT).trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        val filtered = rows.filter { row ->
            if (settings.hideSilenced && (row.bssid in settings.silenced || row.silenced)) return@filter false
            if (!f.encryption.matches(row.encryptionType)) return@filter false
            when (f.band) {
                BandFilter.BAND_2_4 -> if (row.channel > 14) return@filter false
                BandFilter.BAND_5 -> if (row.channel <= 14) return@filter false
                else -> {}
            }
            if (f.channels.isNotEmpty() && row.channel !in f.channels) return@filter false
            if (f.minSignal != null && row.signal <= f.minSignal) return@filter false
            if (tokens.isNotEmpty()) {
                val ssid = (row.ssid ?: "").lowercase(Locale.ROOT)
                val bssid = row.bssid.lowercase(Locale.ROOT)
                val nick = (settings.nicknames[row.bssid] ?: "").lowercase(Locale.ROOT)
                val name = "$ssid $nick " + (row.guessId ?: "")
                for (t in tokens) {
                    val hit = if (t.length == 1) t in name else (t in bssid || t in name)
                    if (!hit) return@filter false
                }
            }
            true
        }
        val cmp: Comparator<ApRowView> = when (f.sortBy) {
            SortColumn.SIGNAL -> compareBy<ApRowView> { it.signal }
            SortColumn.CHANNEL -> compareBy<ApRowView> { it.channel }
            SortColumn.FREQUENCY -> compareBy<ApRowView> { it.frequency }
            SortColumn.SSID -> compareBy<ApRowView> { it.ssid?.lowercase(Locale.ROOT) ?: "\uFFFF" }
            SortColumn.BEACONS -> compareBy<ApRowView> { it.beacons }
            SortColumn.CLIENTS -> compareBy<ApRowView> { it.clients }
            SortColumn.ENCRYPTION -> compareBy<ApRowView> { it.encryptionType.ordinal }
        }
        return if (f.ascending) filtered.sortedWith(cmp) else filtered.sortedWith(cmp.reversed())
    }
}

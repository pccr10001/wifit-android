package li.power.app.wifitandroid.id

import android.content.Context

object OuiDb {
    private val BUILTIN = mapOf(
        "00:0c:43" to "MediaTek", "00:0c:e7" to "MediaTek", "00:17:a5" to "MediaTek",
        "00:e0:4c" to "Realtek", "00:0b:da" to "Realtek", "00:50:f2" to "Microsoft",
        "00:1a:11" to "Google", "00:1c:42" to "Parallels", "00:1e:64" to "Apple",
        "00:23:12" to "Apple", "00:25:00" to "Apple", "b8:27:eb" to "Raspberry Pi",
        "dc:a6:32" to "Raspberry Pi", "e4:5f:01" to "Raspberry Pi", "00:1d:7e" to "Cisco",
        "00:0c:29" to "VMware", "00:05:69" to "VMware", "08:00:27" to "VirtualBox",
        "00:15:5d" to "Microsoft Hyper-V", "00:16:3e" to "Xen", "02:11:22" to "Locally administered",
        "00:50:56" to "VMware", "00:1a:79" to "TP-Link", "50:c7:bf" to "TP-Link",
        "a4:2b:b0" to "TP-Link", "c4:6e:1f" to "TP-Link", "00:1e:58" to "D-Link",
        "00:17:9a" to "D-Link", "00:0f:b5" to "Netgear", "00:1f:33" to "Netgear",
        "44:94:fc" to "Netgear", "00:01:36" to "Intel", "00:1b:21" to "Intel",
        "3c:a9:f4" to "Intel", "84:fd:d1" to "Intel", "00:13:02" to "Intel",
        "00:23:14" to "Intel", "00:19:d2" to "Intel", "00:0d:0b" to "Buffalo",
        "00:24:a5" to "Buffalo", "00:1d:73" to "Buffalo", "00:07:40" to "Buffalo",
        "00:04:ed" to "ASUS", "00:1b:fc" to "ASUS", "00:26:18" to "ASUS",
        "2c:56:dc" to "ASUS", "1c:87:2c" to "ASUS", "00:18:e7" to "Cameo",
        "00:1c:df" to "Belkin", "00:22:75" to "Belkin", "ec:1a:59" to "Belkin",
        "00:22:6b" to "Cisco-Linksys", "00:25:9c" to "Cisco", "58:6d:8f" to "Cisco",
        "00:15:6d" to "Ubiquiti", "00:27:22" to "Ubiquiti", "04:18:d6" to "Ubiquiti",
        "44:d9:e7" to "Ubiquiti", "f0:9f:c2" to "Ubiquiti",
        "00:1a:2b" to "Samsung", "00:21:19" to "Samsung", "00:23:39" to "Samsung",
        "00:26:37" to "Samsung", "5c:0a:5b" to "Samsung", "00:1a:8c" to "Huawei",
        "00:1e:10" to "Huawei", "00:25:68" to "Huawei", "00:e0:fc" to "Huawei"
    )
    private val EXTRA = HashMap<String, String>()

    fun init(context: Context) {
        try {
            context.assets.open("oui.tsv").bufferedReader(Charsets.UTF_8).useLines { lines ->
                loadFromLines(lines.toList())
            }
        } catch (_: Exception) { }
    }

    fun loadFromLines(lines: Iterable<String>) {
        for (line in lines) {
            val tab = line.indexOf('\t')
            if (tab <= 0) continue
            val key = line.substring(0, tab).trim().uppercase()
            val vendor = line.substring(tab + 1).trim()
            if (key.isNotEmpty() && vendor.isNotEmpty()) EXTRA[key] = vendor
        }
    }

    fun vendorForMac(mac: String?): String? {
        if (mac == null) return null
        val raw = mac.replace(":", "").replace("-", "").uppercase()
        if (raw.length < 6) return null
        for (len in intArrayOf(9, 7, 6)) {
            if (raw.length >= len) EXTRA[raw.substring(0, len)]?.let { return li.power.app.wifitandroid.model.IdentityRules.canonicalVendor(it) ?: it }
        }
        val prefix = raw.substring(0, 6).chunked(2).joinToString(":") { it.lowercase() }
        return BUILTIN[prefix]?.let { li.power.app.wifitandroid.model.IdentityRules.canonicalVendor(it) ?: it }
    }
}

package li.power.app.wifitandroid.persist

import li.power.app.wifitandroid.crack.Hc22000
import li.power.app.wifitandroid.crack.Hc22000Line
import java.io.File
import java.util.Base64

data class VaultCaptureItem(
    val id: String, val kind: String, val fileName: String, val ssid: String?, val bssid: String?,
    val client: String?, val value: String, val epoch: Long
)

data class VaultCredentialItem(
    val id: String, val kind: String, val ssid: String?, val bssid: String?, val value: String,
    val note: String?, val epoch: Long
)

class VaultStore(val dir: File) {
    private val credsFile = File(dir, "vault_credentials.tsv")

    private fun b64(s: String): String = Base64.getUrlEncoder().withoutPadding().encodeToString(s.toByteArray(Charsets.UTF_8))
    private fun unb64(s: String): String = try { String(Base64.getUrlDecoder().decode(s), Charsets.UTF_8) } catch (_: Exception) { "" }

    fun refresh(): List<VaultCaptureItem> {
        val out = LinkedHashMap<String, VaultCaptureItem>()
        val seenFiles = HashSet<String>()
        val index = File(dir, "index.tsv")
        if (index.isFile) {
            try {
                index.readLines(Charsets.UTF_8).forEach { line ->
                    if (line.isBlank()) return@forEach
                    val f = line.split('\t')
                    if (f.size < 7) return@forEach
                    val kind = f[0]; val file = f[1]; val bssid = f[2]; val ssid = f[3]
                    val client = f[4]; val value = f[5]; val epoch = f[6].toLongOrNull() ?: 0L
                    val id = "cap:$line"
                    out[id] = VaultCaptureItem(id, kind, file, ssid.ifEmpty { null }, bssid.ifEmpty { null }, client.ifEmpty { null }, value, epoch)
                    seenFiles.add(file)
                }
            } catch (_: Exception) { }
        }
        if (dir.isDirectory) {
            val files = dir.listFiles()?.filter { it.isFile && it.name != "index.tsv" && it.name != "vault_credentials.tsv" }?.sortedBy { it.name } ?: emptyList()
            for (file in files) {
                if (file.name in seenFiles) continue
                when {
                    file.name.endsWith(".hc22000") -> out["file:${file.name}"] = VaultCaptureItem("file:${file.name}", "HS", file.name, null, null, null, "", file.lastModified() / 1000)
                    file.name.endsWith(".hc49800") -> out["file:${file.name}"] = VaultCaptureItem("file:${file.name}", "SAE", file.name, null, null, null, "", file.lastModified() / 1000)
                    file.name.endsWith("_sae.json") -> {
                        // Old builds stored failed captures (pwe_x null) with no .hc49800; drop them from the vault.
                        val txt = try { file.readText(Charsets.UTF_8) } catch (_: Exception) { null }
                        if (txt != null && Regex("\"pwe_x\"\\s*:\\s*null").containsMatchIn(txt)) {
                            try { file.delete() } catch (_: Exception) { }
                        } else {
                            out["file:${file.name}"] = VaultCaptureItem("file:${file.name}", "SAE", file.name, null, null, null, "", file.lastModified() / 1000)
                        }
                    }
                    file.name.endsWith(".cred") -> parseCredFile(file)?.let { out["file:${file.name}"] = it }
                    file.name.endsWith(".pcap") -> out["file:${file.name}"] = VaultCaptureItem("file:${file.name}", "PCAP", file.name, null, null, null, "", file.lastModified() / 1000)
                }
            }
        }
        return out.values.toList()
    }

    private fun parseCredFile(file: File): VaultCaptureItem? {
        try {
            val map = HashMap<String, String>()
            file.readLines(Charsets.UTF_8).forEach { line ->
                val i = line.indexOf('='); if (i > 0) map[line.substring(0, i)] = line.substring(i + 1)
            }
            val kind = map["type"] ?: return null
            return VaultCaptureItem("file:${file.name}", kind, file.name, map["ssid"], map["bssid"], null, map["value"] ?: "", map["epoch"]?.toLongOrNull() ?: (file.lastModified() / 1000))
        } catch (_: Exception) { return null }
    }

    fun credentials(): List<VaultCredentialItem> {
        if (!credsFile.isFile) return emptyList()
        val out = ArrayList<VaultCredentialItem>()
        try {
            credsFile.readLines(Charsets.UTF_8).forEach { line ->
                if (line.isBlank()) return@forEach
                val f = line.split('\t')
                if (f.size < 7) return@forEach
                out.add(VaultCredentialItem(f[0], unb64(f[1]), unb64(f[2]).ifEmpty { null }, unb64(f[3]).ifEmpty { null }, unb64(f[4]), unb64(f[5]).ifEmpty { null }, f[6].toLongOrNull() ?: 0L))
            }
        } catch (_: Exception) { }
        return out.sortedByDescending { it.epoch }
    }

    fun addCredential(kind: String, ssid: String?, bssid: String?, value: String, note: String? = null, epoch: Long = System.currentTimeMillis() / 1000): VaultCredentialItem? {
        if (value.isBlank()) return null
        dir.mkdirs()
        val cleanKind = kind.trim().uppercase().replace('\t', '_').replace('\n', '_')
        val id = "man:${epoch}:${java.util.UUID.randomUUID().toString().take(8)}"
        val item = VaultCredentialItem(id, cleanKind, ssid, bssid, value, note, epoch)
        val line = listOf(id, b64(cleanKind), b64(ssid ?: ""), b64(bssid ?: ""), b64(value), b64(note ?: ""), epoch.toString()).joinToString("\t")
        try { credsFile.appendText(line + "\n") } catch (_: Exception) { return null }
        return item
    }

    fun deleteCredential(id: String): Boolean {
        if (!credsFile.isFile) return false
        val lines = credsFile.readLines(Charsets.UTF_8)
        val kept = lines.filter { !it.startsWith("$id\t") }
        if (kept.size == lines.size) return false
        credsFile.writeText(kept.joinToString("\n") + if (kept.isNotEmpty()) "\n" else "")
        return true
    }

    fun fileFor(item: VaultCaptureItem): File? {
        return try {
            val canonicalDir = dir.canonicalFile
            val file = File(canonicalDir, item.fileName).canonicalFile
            if (file.parentFile == canonicalDir && file.isFile) file else null
        } catch (_: Exception) { null }
    }

    fun deleteCapture(item: VaultCaptureItem): Boolean {
        val f = File(dir, item.fileName)
        return try { f.delete() } catch (_: Exception) { false }
    }

    fun hc22000Files(): List<File> =
        dir.listFiles()?.filter { it.isFile && it.name.endsWith(".hc22000") }?.sortedBy { it.name } ?: emptyList()

    fun allHcLines(): List<Hc22000Line> = hc22000Files().flatMap { Hc22000.readFile(it) }.distinctBy { it.raw }

    fun findCredential(kind: String, bssid: String?, value: String? = null): VaultCredentialItem? =
        credentials().firstOrNull { it.kind.equals(kind, true) && (bssid == null || it.bssid.equals(bssid, true)) && (value == null || it.value == value) }
}

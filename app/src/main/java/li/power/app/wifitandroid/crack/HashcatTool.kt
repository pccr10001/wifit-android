package li.power.app.wifitandroid.crack

import java.io.File

data class HashcatConfig(
    val executable: String,
    val args: List<String> = emptyList(),
    val potfilePath: String,
    val hashFile: String,
    val wordlist: String
)

data class HashcatProgress(val status: String, val progress: Long?, val total: Long?)

object HashcatTool {
    fun buildCommand(config: HashcatConfig): List<String> {
        val cmd = ArrayList<String>()
        cmd.add(config.executable)
        cmd.add("-m"); cmd.add("22000")
        cmd.add("--potfile-path"); cmd.add(config.potfilePath)
        cmd.add("--status")
        cmd.add("--status-json")
        cmd.add("--status-timer"); cmd.add("1")
        cmd.addAll(config.args)
        cmd.add(config.hashFile)
        cmd.add(config.wordlist)
        return cmd
    }

    fun shellSplit(raw: String): List<String> {
        if (raw.isBlank()) return emptyList()
        val out = ArrayList<String>()
        val cur = StringBuilder()
        var quote: Char? = null
        for (ch in raw) {
            when {
                quote != null -> if (ch == quote) quote = null else cur.append(ch)
                ch == '"' || ch == '\'' -> quote = ch
                ch.isWhitespace() -> if (cur.isNotEmpty()) { out.add(cur.toString()); cur.clear() }
                else -> cur.append(ch)
            }
        }
        if (cur.isNotEmpty()) out.add(cur.toString())
        return out
    }

    /** Parse a potfile (`hash:plain` lines) into (raw hash, decoded password). */
    fun parsePotfile(text: String): List<Pair<String, String>> {
        val out = ArrayList<Pair<String, String>>()
        for (rawLine in text.split('\n')) {
            val line = rawLine.trimEnd('\r')
            if (line.isEmpty()) continue
            val idx = line.indexOf(':')
            if (idx <= 0) continue
            val hash = line.substring(0, idx)
            val plain = WpaPsk.hashcatPlain(line.substring(idx + 1))
            if (hash.isNotEmpty() && plain.isNotEmpty()) out.add(Pair(hash, plain))
        }
        return out
    }

    fun parseProgressLine(line: String): HashcatProgress? {
        val t = line.trim()
        if (t.startsWith("{") && t.endsWith("}")) {
            val status = Regex("\"status\"\\s*:\\s*(\\d+)").find(t)?.groupValues?.get(1)?.toIntOrNull()
            val arr = Regex("\"progress\"\\s*:\\s*\\[\\s*(\\d+)\\s*,\\s*(\\d+)\\s*]").find(t)
            val p = arr?.groupValues?.get(1)?.toLongOrNull()
            val total = arr?.groupValues?.get(2)?.toLongOrNull()
            val label = when (status) { 2 -> "Autotuning"; 3 -> "Running"; 4 -> "Paused"; 5 -> "Exhausted"; 6 -> "Cracked"; else -> "Running" }
            return HashcatProgress(label, p, total)
        }
        val m = Regex("Status\\.+\\s*:\\s*(.+)$").find(t) ?: return null
        return HashcatProgress(m.groupValues[1].trim(), null, null)
    }

    fun potfileMatches(lines: List<Hc22000Line>, potfileText: String): List<Triple<Hc22000Line, String, String>> {
        val out = ArrayList<Triple<Hc22000Line, String, String>>()
        val entries = parsePotfile(potfileText)
        for (line in lines) {
            for ((hash, plain) in entries) {
                if (hash.equals(line.raw, ignoreCase = true) || hash == line.raw) {
                    out.add(Triple(line, hash, plain))
                    break
                }
            }
        }
        return out
    }

    fun hashFileText(lines: List<Hc22000Line>): String = lines.joinToString("\n") { it.raw } + if (lines.isNotEmpty()) "\n" else ""
}

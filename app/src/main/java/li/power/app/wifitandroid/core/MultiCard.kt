package li.power.app.wifitandroid.core


data class CardInfo(
    val key: String,
    val label: String,
    val mac: String?,
    val chip: ChipKind,
    val currentChannel: Int?,
    val scanChannels: List<Int>,
    val isPrimary: Boolean,
    val isTx: Boolean
)

object ChannelPlan {
    /** Split channels across cards round-robin so their union covers the whole plan. */
    fun assign(channels: List<Int>, cardIndex: Int, cardCount: Int): List<Int> {
        if (channels.isEmpty()) return emptyList()
        val n = cardCount.coerceAtLeast(1)
        if (n == 1) return channels
        val out = channels.filterIndexed { i, _ -> i % n == cardIndex % n }
        if (out.isNotEmpty()) return out
        // More cards than channels: every card falls back to scanning the whole plan.
        return channels
    }
}

/** Drops frames heard by more than one card (or repeated within the window) so the sink counts once. */
class FrameDeduper(private val windowMs: Long = 75L) {
    private data class Entry(val cardId: String, val firstMs: Long)
    private val entries = HashMap<String, Entry>()

    fun isDuplicate(frameKey: String, cardId: String, nowMs: Long): Boolean {
        if (windowMs <= 0) return false
        val e = entries[frameKey]
        if (e != null && nowMs - e.firstMs <= windowMs) {
            // Same card immediately re-delivering is also a duplicate; update card only when different.
            return true
        }
        entries[frameKey] = Entry(cardId, nowMs)
        if (entries.size > 512) prune(nowMs)
        return false
    }

    private fun prune(nowMs: Long) {
        val it = entries.entries.iterator()
        while (it.hasNext()) {
            val e = it.next()
            if (nowMs - e.value.firstMs > windowMs) it.remove()
        }
    }

    fun clear() { entries.clear() }
    fun size(): Int = entries.size
}

/** Smooths RSSI per card and merges cards by keeping the strongest card's smoothed value. */
class CardSignalMerger(private val windowSize: Int = 8) {
    private val histories = HashMap<String, ArrayDeque<Int>>()
    private val smoothed = HashMap<String, Int>()

    fun observe(cardId: String, rssi: Int): Int? {
        if (rssi > -100) {
            val q = histories.getOrPut(cardId) { ArrayDeque() }
            if (q.size >= windowSize) q.removeFirst()
            q.addLast(rssi)
            smoothed[cardId] = kotlin.math.round(q.average()).toInt()
        }
        return merged()
    }

    fun merged(): Int? = smoothed.values.maxOrNull()
    fun byCard(): Map<String, Int> = HashMap(smoothed)
    fun removeCard(cardId: String) { histories.remove(cardId); smoothed.remove(cardId) }
}

object TxCard {
    /** Resolve the TX card: explicit preference when present, else the primary, else any card. */
    fun resolve(preferred: String?, primary: String?, available: Collection<String>): String? {
        if (preferred != null && preferred in available) return preferred
        if (primary != null && primary in available) return primary
        return available.firstOrNull()
    }
}

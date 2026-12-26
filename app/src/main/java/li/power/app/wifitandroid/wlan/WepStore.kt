package li.power.app.wifitandroid.wlan

import li.power.app.wifitandroid.dot11.WepDataPacket

class WepStore {
    companion object {
        val ARP_REQUEST_LENGTHS = setOf(68, 70, 86, 88)
        const val ARP_RING_MAX = 256
        const val CHOP_RING_MAX = 64
        const val CHOP_MIN_LEN = 68
        const val CRACK_IV_THRESHOLD = 10_000
    }

    private val uniqueIvs = HashMap<String, HashSet<String>>()
    private val arpRing = HashMap<String, ArrayDeque<ByteArray>>()
    private val chopRing = HashMap<String, ArrayDeque<ByteArray>>()
    private val broadcastCount = HashMap<String, Int>()
    private val crackSamples = HashMap<String, ArrayList<Pair<ByteArray, ByteArray>>>()
    private val crackIvs = HashMap<String, HashSet<String>>()

    fun observe(bssid: String, pkt: WepDataPacket): Int {
        val iv = pkt.iv ?: return uniqueCount(bssid)
        val ivHex = iv.joinToString("") { "%02x".format(it.toInt() and 0xFF) }
        val set = uniqueIvs.getOrPut(bssid) { HashSet() }
        set.add(ivHex)
        val raw = pkt.raw
        if (pkt.dest == "ff:ff:ff:ff:ff:ff" && raw.isNotEmpty()) {
            broadcastCount[bssid] = (broadcastCount[bssid] ?: 0) + 1
            if (raw.size >= CHOP_MIN_LEN) {
                val ring = chopRing.getOrPut(bssid) { ArrayDeque() }
                if (ring.size >= CHOP_RING_MAX) ring.removeFirst()
                ring.addLast(raw.copyOf())
            }
            if (raw.size in ARP_REQUEST_LENGTHS) {
                val ring = arpRing.getOrPut(bssid) { ArrayDeque() }
                if (ring.size >= ARP_RING_MAX) ring.removeFirst()
                ring.addLast(raw.copyOf())
                val cipher = pkt.cipher
                if (cipher != null && cipher.size == 16) {
                    val seen = crackIvs.getOrPut(bssid) { HashSet() }
                    if (seen.add(ivHex)) {
                        crackSamples.getOrPut(bssid) { ArrayList() }.add(Pair(iv.copyOf(), cipher.copyOf()))
                    }
                }
            }
        }
        return set.size
    }

    fun addArpCandidate(bssid: String, raw: ByteArray) {
        val ring = arpRing.getOrPut(bssid) { ArrayDeque() }
        if (ring.size >= ARP_RING_MAX) ring.removeFirst()
        ring.addLast(raw.copyOf())
    }

    fun arpCandidates(bssid: String): List<ByteArray> = arpRing[bssid]?.toList() ?: emptyList()
    fun chopCandidates(bssid: String): List<ByteArray> = chopRing[bssid]?.toList() ?: emptyList()
    fun uniqueCount(bssid: String): Int = uniqueIvs[bssid]?.size ?: 0
    fun crackSampleCount(bssid: String): Int = crackSamples[bssid]?.size ?: 0
    fun samples(bssid: String): List<Pair<ByteArray, ByteArray>> = crackSamples[bssid]?.toList() ?: emptyList()
    fun broadcastSeen(bssid: String): Int = broadcastCount[bssid] ?: 0
    fun remove(bssid: String) {
        uniqueIvs.remove(bssid); arpRing.remove(bssid); chopRing.remove(bssid)
        broadcastCount.remove(bssid); crackSamples.remove(bssid); crackIvs.remove(bssid)
    }
}

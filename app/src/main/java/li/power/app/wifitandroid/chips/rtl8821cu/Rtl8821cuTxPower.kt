package li.power.app.wifitandroid.chips.rtl8821cu

/** Per-path PG TX-power base + the 1T BW20-relevant diffs (both bands). */
data class TxpwrPG(
    val cckBase: Array<IntArray>,          // [path][group] (6 groups)
    val bw40Base2g: Array<IntArray>,       // [path][group] (5 groups)
    val ofdm1t: IntArray,                  // [path]
    val bw20_1t: IntArray,                 // [path]
    val bw40Base5g: Array<IntArray>,       // [path][group] (14 groups)
    val ofdm5g1t: IntArray,                // [path]
    val bw20_5g_1t: IntArray               // [path]
)

/** RTL8821CU per-channel TX power (TXAGC) and EFUSE PG TX-power parse (wifit3 txpower.py). */
object Rtl8821cuTxPower {
    private const val TXAGC_BASE_A = 0x1D00
    private const val PG_SADDR = 0x10
    private const val PG_1PATH = 18 + 24
    private const val GRP_2G = 6
    private const val SWITCH_TO_BTG = 0
    private const val BYTES_2G = 18
    private const val GRP_5G = 14
    private const val TXGI_MAX = 63
    private const val IC_DEF_BASE_2G = 0x2D
    private const val IC_DEF_BASE_5G = 0x28
    private const val VHTSS1MCS9 = 53

    // 5G BW40-1S group boundaries (upper channel of each group).
    private val GRP_5G_HI = intArrayOf(42, 48, 58, 64, 106, 114, 122, 130, 138, 144, 155, 161, 171, 177)

    private val SECTIONS: List<Pair<String, IntRange>> = listOf(
        "cck" to 0..3,       // CCK 1/2/5.5/11M
        "ofdm" to 4..11,     // OFDM 6..54M
        "ht" to 12..19,      // HT MCS0-7 (1ss)
        "vht" to 44..53      // VHT 1SS MCS0-9 (DESC 0x2c-0x35)
    )
    private val SECTIONS_5G: List<Pair<String, IntRange>> = SECTIONS.drop(1)

    private fun baseOrDef(raw: Int, icDef: Int): Int = if (raw <= TXGI_MAX) raw else icDef

    private fun s4(nib: Int): Int = if ((nib and 0x8) != 0) nib - 16 else nib

    fun parsePg(logMap: ByteArray, npaths: Int = 2): TxpwrPG {
        val cck = Array(npaths) { IntArray(GRP_2G) }
        val bw40 = Array(npaths) { IntArray(GRP_2G - 1) }
        val ofdm1t = IntArray(npaths)
        val bw20_1t = IntArray(npaths)
        val bw40_5g = Array(npaths) { IntArray(GRP_5G) }
        val ofdm_5g = IntArray(npaths)
        val bw20_5g = IntArray(npaths)
        for (p in 0 until npaths) {
            val base = PG_SADDR + p * PG_1PATH
            for (g in 0 until GRP_2G) {
                cck[p][g] = baseOrDef(logMap[base + g].toInt() and 0xFF, IC_DEF_BASE_2G)
            }
            for (g in 0 until GRP_2G - 1) {
                bw40[p][g] = baseOrDef(logMap[base + GRP_2G + g].toInt() and 0xFF, IC_DEF_BASE_2G)
            }
            val d0 = logMap[base + GRP_2G + (GRP_2G - 1)].toInt() and 0xFF
            ofdm1t[p] = s4(d0 and 0xF)
            bw20_1t[p] = s4(d0 shr 4)
            val base5 = base + BYTES_2G
            for (g in 0 until GRP_5G) {
                bw40_5g[p][g] = baseOrDef(logMap[base5 + g].toInt() and 0xFF, IC_DEF_BASE_5G)
            }
            val d5 = logMap[base5 + GRP_5G].toInt() and 0xFF
            ofdm_5g[p] = s4(d5 and 0xF)
            bw20_5g[p] = s4(d5 shr 4)
        }
        return TxpwrPG(cck, bw40, ofdm1t, bw20_1t, bw40_5g, ofdm_5g, bw20_5g)
    }

    private fun chGroup2g(ch: Int): Pair<Int, Int> {
        val g = when {
            ch <= 2 -> 0
            ch <= 5 -> 1
            ch <= 8 -> 2
            ch <= 11 -> 3
            else -> 4
        }
        return g to (if (ch == 14) 5 else g)
    }

    private fun chGroup5g(ch: Int): Int {
        for (g in GRP_5G_HI.indices) {
            if (ch <= GRP_5G_HI[g]) return g
        }
        return GRP_5G - 1
    }

    private fun pgBase(pg: TxpwrPG, path: Int, ch: Int, section: String, is5g: Boolean): Int {
        if (is5g) {
            val base = pg.bw40Base5g[path][chGroup5g(ch)]
            return base + (if (section == "ofdm") pg.ofdm5g1t[path] else pg.bw20_5g_1t[path])
        }
        val (g, cckG) = chGroup2g(ch)
        if (section == "cck") return pg.cckBase[path][cckG]
        val base = pg.bw40Base2g[path][g]
        return if (section == "ofdm") base + pg.ofdm1t[path] else base + pg.bw20_1t[path]
    }

    fun phyGetTxPowerIndex(info: Rtl8821cuEfuseInfo, path: Int, section: String, channel: Int): Int {
        val pg = parsePg(info.logMap)
        return minOf(TXGI_MAX, maxOf(0, pgBase(pg, path, channel, section, channel > 14)))
    }

    fun setTxPowerLevel(t: Rtl8821cuTransport, info: Rtl8821cuEfuseInfo, channel: Int) {
        val btg = info.defaultRfSet == SWITCH_TO_BTG
        val is5g = channel > 14
        val path = if (channel <= 14 && btg) 1 else 0      // RF_PATH_B for a BTG 2.4 GHz card
        var buf = 0
        for ((section, hwRates) in (if (is5g) SECTIONS_5G else SECTIONS)) {
            val value = phyGetTxPowerIndex(info, path, section, channel)
            for (hw in hwRates) {
                val shift = hw and 0x3
                buf = buf or (value shl (shift * 8))
                if (shift == 3 || hw == VHTSS1MCS9) {
                    t.write32(TXAGC_BASE_A + (hw and 0xFC), buf)
                    buf = 0
                }
            }
        }
    }
}

package li.power.app.wifitandroid.chips.rtl8821cu

/**
 * PHYDM conditional-table walker for the 8821c init tables (PHY_REG, AGC, RF-A).
 *
 * The tables embed per-cut/rfe/package branches as BIT31/BIT30 marker rows. The walker mirrors
 * odm_read_and_config_mp_8821c_* and check_positive
 * [SRC] hal/phydm/rtl8821c/halhwimg8821c_bb.c.
 */
object Rtl8821cuPhyCond {
    private const val BIT31 = 0x80000000L
    private const val BIT30 = 0x40000000L
    private const val BIT29 = 0x20000000L
    private const val BIT28 = 0x10000000L
    private const val COND_ELSE = 2
    private const val COND_ENDIF = 3
    const val ODM_CUT_A = 0
    const val ODM_ITRF_USB = 0x2
    const val ODM_CE = 0x04

    fun checkPositive(cfg: PhyCondConfig, cond1: Int): Boolean =
        checkPositive(cfg, cond1.toLong() and 0xFFFFFFFFL)

    /** [SRC] check_positive: cond1 vs driver1 (cut/package/interface value checks + rfe exact). */
    fun checkPositive(cfg: PhyCondConfig, cond1: Long): Boolean {
        val cut = if (cfg.cut == ODM_CUT_A) 15 else cfg.cut
        val pkg = if (cfg.packageType == 0) 15 else cfg.packageType
        val driver1 = ((cut.toLong() shl 24) or
            ((cfg.interfaceType and 0xF0).toLong() shl 16) or
            (cfg.platform.toLong() shl 16) or
            (pkg.toLong() shl 12) or
            ((cfg.interfaceType and 0x0F).toLong() shl 8) or
            cfg.rfe.toLong()) and 0xFFFFFFFFL
        val cond = cond1 and 0xFFFFFFFFL
        if ((cond and 0x0F000000L) != 0L && (cond and 0x0F000000L) != (driver1 and 0x0F000000L)) return false
        if ((cond and 0x0000F000L) != 0L && (cond and 0x0000F000L) != (driver1 and 0x0000F000L)) return false
        if ((cond and 0x00000F00L) != 0L && (cond and 0x00000F00L) != (driver1 and 0x00000F00L)) return false
        return (cond and 0xFFL) == (driver1 and 0xFFL)
    }

    /** Run odm_read_and_config_mp_8821c_*: call apply(addr, value) for each in-branch row. */
    fun walk(table: Array<LongArray>, cfg: PhyCondConfig, apply: (Long, Long) -> Unit) {
        var matched = true
        var skipped = false
        var preCond1 = 0L
        for (row in table) {
            val v1 = row[0]
            val v2 = row[1]
            if ((v1 and (BIT31 or BIT30)) != 0L) {
                if ((v1 and BIT31) != 0L) {
                    val cCond = ((v1 and (BIT29 or BIT28)) ushr 28).toInt()
                    when (cCond) {
                        COND_ENDIF -> { matched = true; skipped = false }
                        COND_ELSE -> matched = !skipped
                        else -> preCond1 = v1
                    }
                } else {
                    if (!skipped) {
                        if (checkPositive(cfg, preCond1)) {
                            matched = true
                            skipped = true
                        } else {
                            matched = false
                            skipped = false
                        }
                    } else {
                        matched = false
                    }
                }
            } else if (matched) {
                apply(v1, v2)
            }
        }
    }
}

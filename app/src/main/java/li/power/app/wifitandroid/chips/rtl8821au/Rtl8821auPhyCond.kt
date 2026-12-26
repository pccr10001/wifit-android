package li.power.app.wifitandroid.chips.rtl8821au

class JaguarParams(
    val cutVersion: Int = 0,
    val supportInterface: Int = 0x02,
    val supportPlatform: Int = 0x04,
    val packageType: Int = 0,
    val boardType: Int = 0,
    val typeGlna: Int = 0,
    val typeGpa: Int = 0,
    val typeAlna: Int = 0,
    val typeApa: Int = 0
)

object Rtl8821auPhyCond {
    private const val COND_ELSE = 2
    private const val COND_ENDIF = 3
    private const val BIT30 = 1 shl 30
    private const val BIT31 = 1 shl 31

    private fun checkPositive(p: JaguarParams, cond1In: Int, cond2: Int, cond3: Int, cond4: Int): Boolean {
        var cond1 = cond1In
        val boardType = (((p.boardType and (1 shl 4)) ushr 4) shl 0) or
            (((p.boardType and (1 shl 3)) ushr 3) shl 1) or
            (((p.boardType and (1 shl 7)) ushr 7) shl 2) or
            (((p.boardType and (1 shl 6)) ushr 6) shl 3) or
            (((p.boardType and (1 shl 2)) ushr 2) shl 4)
        var driver1 = (p.cutVersion shl 24) or
            ((p.supportInterface and 0xF0) shl 16) or
            (p.supportPlatform shl 16) or
            (p.packageType shl 12) or
            ((p.supportInterface and 0x0F) shl 8) or boardType
        val driver2 = (p.typeGlna and 0xFF) or ((p.typeGpa and 0xFF) shl 8) or
            ((p.typeAlna and 0xFF) shl 16) or ((p.typeApa and 0xFF) shl 24)
        val driver4 = ((p.typeGlna and 0xFF00) ushr 8) or (p.typeGpa and 0xFF00) or
            ((p.typeAlna and 0xFF00) shl 8) or ((p.typeApa and 0xFF00) shl 16)

        if ((cond1 and 0xF000) != 0 && (cond1 and 0xF000) != (driver1 and 0xF000)) return false
        if ((cond1 and 0x0F000000) != 0 && (cond1 and 0x0F000000) != (driver1 and 0x0F000000)) return false
        cond1 = cond1 and 0x00FF0FFF
        driver1 = driver1 and 0x00FF0FFF
        if ((cond1 and driver1) != cond1) return false
        if ((cond1 and 0x0F) == 0) return true
        var bitMask = 0
        if ((cond1 and (1 shl 0)) != 0) bitMask = bitMask or 0x000000FF
        if ((cond1 and (1 shl 1)) != 0) bitMask = bitMask or 0x0000FF00
        if ((cond1 and (1 shl 2)) != 0) bitMask = bitMask or 0x00FF0000
        if ((cond1 and (1 shl 3)) != 0) bitMask = bitMask or 0xFF000000.toInt()
        return (cond2 and bitMask) == (driver2 and bitMask) && (cond4 and bitMask) == (driver4 and bitMask)
    }

    fun applyTable(array: IntArray, writeFn: (Int, Int) -> Unit, params: JaguarParams) {
        var isMatched = true
        var isSkipped = false
        var preV1 = 0
        var preV2 = 0
        var i = 0
        val n = array.size
        while (i + 1 < n) {
            val v1 = array[i]
            val v2 = array[i + 1]
            if ((v1 and (BIT31 or BIT30)) != 0) {
                if ((v1 and BIT31) != 0) {
                    val cCond = (v1 and ((1 shl 29) or (1 shl 28))) ushr 28
                    if (cCond == COND_ENDIF) { isMatched = true; isSkipped = false }
                    else if (cCond == COND_ELSE) isMatched = !isSkipped
                    else { preV1 = v1; preV2 = v2 }
                } else if ((v1 and BIT30) != 0) {
                    if (!isSkipped) {
                        if (checkPositive(params, preV1, preV2, v1, v2)) { isMatched = true; isSkipped = true }
                        else { isMatched = false; isSkipped = false }
                    } else isMatched = false
                }
            } else if (isMatched) {
                writeFn(v1, v2)
            }
            i += 2
        }
    }
}

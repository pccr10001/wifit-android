package li.power.app.wifitandroid.chips.rtl8192cu

/**
 * TX power swing tables from wifit3 chips/rtl8192cu/dm_common.py (dm_common.c:25-135).
 * Generated; OFDMSWING_TABLE is the TX AGC word, CCK rows are the 8 bytes written at 0xa22.
 */
object Rtl8192cuDmTables {
    val OFDMSWING_TABLE: IntArray = intArrayOf(
        2139095550, 2021655010, 1908408775, 1803551150, 1698693525, 1606418815,
        1514144105, 1430258005, 1350566210, 1275068720, 1203765535, 1136656655,
        1073742080, 1015021810, 956301540, 901775575, 851443915, 805306560,
        759169205, 717226155, 679477410, 637534360, 603979920, 570425480,
        536871040, 507510905, 478150770, 452984940, 427819110, 402653280,
        381681755, 360710230, 339738705, 318767180, 301989960, 285212740,
        268435520
    )
    val CCKSWING_TABLE_CH1CH13: Array<IntArray> = arrayOf(
        intArrayOf(54, 53, 46, 37, 28, 18, 9, 4),
        intArrayOf(51, 50, 43, 35, 26, 17, 8, 4),
        intArrayOf(48, 47, 41, 33, 25, 16, 8, 3),
        intArrayOf(45, 45, 39, 31, 24, 15, 8, 3),
        intArrayOf(43, 42, 37, 30, 22, 14, 7, 3),
        intArrayOf(40, 40, 34, 28, 21, 13, 7, 3),
        intArrayOf(38, 37, 33, 27, 20, 13, 6, 3),
        intArrayOf(36, 35, 31, 25, 19, 12, 6, 3),
        intArrayOf(34, 33, 29, 24, 17, 11, 6, 2),
        intArrayOf(32, 32, 27, 22, 17, 8, 5, 2),
        intArrayOf(31, 30, 26, 21, 16, 10, 5, 2),
        intArrayOf(29, 28, 24, 20, 15, 10, 5, 2),
        intArrayOf(27, 26, 23, 19, 14, 9, 4, 2),
        intArrayOf(26, 25, 22, 18, 13, 9, 4, 2),
        intArrayOf(24, 23, 21, 17, 12, 8, 4, 2),
        intArrayOf(23, 22, 19, 16, 12, 8, 4, 2),
        intArrayOf(22, 21, 18, 15, 11, 7, 4, 1),
        intArrayOf(20, 20, 17, 14, 11, 7, 3, 2),
        intArrayOf(19, 19, 16, 13, 10, 6, 3, 1),
        intArrayOf(18, 18, 15, 12, 9, 6, 3, 1),
        intArrayOf(17, 17, 15, 12, 9, 6, 3, 1),
        intArrayOf(16, 16, 14, 11, 8, 5, 3, 1),
        intArrayOf(15, 15, 13, 11, 8, 5, 3, 1),
        intArrayOf(14, 14, 12, 10, 8, 5, 2, 1),
        intArrayOf(13, 13, 12, 10, 7, 5, 2, 1),
        intArrayOf(13, 12, 11, 9, 7, 4, 2, 1),
        intArrayOf(12, 12, 10, 9, 6, 4, 2, 1),
        intArrayOf(11, 11, 10, 8, 6, 4, 2, 1),
        intArrayOf(11, 10, 9, 8, 6, 4, 2, 1),
        intArrayOf(10, 10, 9, 7, 5, 3, 2, 1),
        intArrayOf(10, 9, 8, 7, 5, 3, 2, 1),
        intArrayOf(9, 9, 8, 6, 5, 3, 1, 1),
        intArrayOf(9, 8, 7, 6, 4, 3, 1, 1)
    )
    val CCKSWING_TABLE_CH14: Array<IntArray> = arrayOf(
        intArrayOf(54, 53, 46, 27, 0, 0, 0, 0),
        intArrayOf(51, 50, 43, 25, 0, 0, 0, 0),
        intArrayOf(48, 47, 41, 24, 0, 0, 0, 0),
        intArrayOf(45, 45, 23, 23, 0, 0, 0, 0),
        intArrayOf(43, 42, 37, 21, 0, 0, 0, 0),
        intArrayOf(40, 40, 36, 20, 0, 0, 0, 0),
        intArrayOf(38, 37, 33, 19, 0, 0, 0, 0),
        intArrayOf(36, 35, 31, 18, 0, 0, 0, 0),
        intArrayOf(34, 33, 29, 17, 0, 0, 0, 0),
        intArrayOf(32, 32, 27, 16, 0, 0, 0, 0),
        intArrayOf(31, 30, 26, 15, 0, 0, 0, 0),
        intArrayOf(29, 28, 24, 14, 0, 0, 0, 0),
        intArrayOf(27, 26, 23, 14, 0, 0, 0, 0),
        intArrayOf(26, 25, 22, 13, 0, 0, 0, 0),
        intArrayOf(24, 23, 21, 12, 0, 0, 0, 0),
        intArrayOf(23, 22, 19, 11, 0, 0, 0, 0),
        intArrayOf(22, 21, 18, 11, 0, 0, 0, 0),
        intArrayOf(20, 20, 17, 10, 0, 0, 0, 0),
        intArrayOf(19, 19, 16, 10, 0, 0, 0, 0),
        intArrayOf(18, 18, 15, 9, 0, 0, 0, 0),
        intArrayOf(17, 17, 15, 9, 0, 0, 0, 0),
        intArrayOf(16, 16, 14, 8, 0, 0, 0, 0),
        intArrayOf(15, 15, 13, 8, 0, 0, 0, 0),
        intArrayOf(14, 14, 12, 7, 0, 0, 0, 0),
        intArrayOf(13, 13, 12, 7, 0, 0, 0, 0),
        intArrayOf(13, 12, 11, 6, 0, 0, 0, 0),
        intArrayOf(12, 12, 10, 6, 0, 0, 0, 0),
        intArrayOf(11, 11, 10, 6, 0, 0, 0, 0),
        intArrayOf(11, 10, 9, 5, 0, 0, 0, 0),
        intArrayOf(10, 10, 9, 5, 0, 0, 0, 0),
        intArrayOf(10, 9, 8, 5, 0, 0, 0, 0),
        intArrayOf(9, 9, 8, 5, 0, 0, 0, 0),
        intArrayOf(9, 8, 7, 4, 0, 0, 0, 0)
    )
}

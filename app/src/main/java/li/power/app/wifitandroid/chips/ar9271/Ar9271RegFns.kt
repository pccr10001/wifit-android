package li.power.app.wifitandroid.chips.ar9271

import li.power.app.wifitandroid.dot11.*

import li.power.app.wifitandroid.chips.Ar9271Reg as R

fun shiftOf(mask: Int): Int = if (mask == 0) 0 else Integer.numberOfTrailingZeros(mask)
fun sm(value: Int, mask: Int): Int = (value shl shiftOf(mask)) and mask
fun ms(value: Int, mask: Int): Int = (value and mask) ushr shiftOf(mask)
fun arQsts(i: Int): Int = R.AR_Q0_STS + (i shl 2)
fun arKeytable(n: Int): Int = R.AR_KEYTABLE_0 + (n * 32)
fun arPhy(n: Int): Int = R.AR_PHY_BASE + (n shl 2)
fun ath9kPowSm(r: Int, s: Int): Int = (r and 0x3f) shl s
fun ctlEdgeTpower(ctl: Int): Int = ctl and 0x3f
fun ctlEdgeFlags(ctl: Int): Int = (ctl ushr 6) and 0x03
fun chansel2g(freq: Int): Int = (freq * 0x10000) / R.CHANSEL_DIV
fun arDqcumask(i: Int): Int = R.AR_D0_QCUMASK + (i shl 2)
fun arQtxdp(i: Int): Int = R.AR_Q0_TXDP + (i shl 2)
fun arQrdytimecfg(i: Int): Int = R.AR_Q0_RDYTIMECFG + (i shl 2)
fun arQcbrcfg(i: Int): Int = R.AR_Q0_CBRCFG + (i shl 2)
fun arQmisc(i: Int): Int = R.AR_Q0_MISC + (i shl 2)
fun arDlclIfs(i: Int): Int = R.AR_D0_LCL_IFS + (i shl 2)
fun arDretryLimit(i: Int): Int = R.AR_D0_RETRY_LIMIT + (i shl 2)
fun arDchntime(i: Int): Int = R.AR_D0_CHNTIME + (i shl 2)
fun arDmisc(i: Int): Int = R.AR_D0_MISC + (i shl 2)

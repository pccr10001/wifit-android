package li.power.app.wifitandroid.chips.common

import li.power.app.wifitandroid.dot11.*

fun fieldPrep(mask: Int, value: Int): Int {
    val shift = Integer.numberOfTrailingZeros(mask)
    val width = Integer.bitCount(mask ushr shift)
    val max = if (width >= 32) -1 else (1 shl width) - 1
    return (value and max) shl shift
}

fun fieldGet(mask: Int, value: Int): Int = (value and mask) ushr Integer.numberOfTrailingZeros(mask)

fun bit(n: Int): Int = 1 shl n

fun u16le(b: ByteArray, off: Int): Int = (b[off].toInt() and 0xFF) or ((b[off + 1].toInt() and 0xFF) shl 8)
fun u32le(b: ByteArray, off: Int): Int =
    (b[off].toInt() and 0xFF) or ((b[off + 1].toInt() and 0xFF) shl 8) or
        ((b[off + 2].toInt() and 0xFF) shl 16) or ((b[off + 3].toInt() and 0xFF) shl 24)
fun i32leAt(b: ByteArray, off: Int): Int = u32le(b, off)

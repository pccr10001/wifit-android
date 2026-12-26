package li.power.app.wifitandroid.chips.ar9271

const val CHANNEL_5GHZ = 0x1
const val CHANNEL_HALF = 0x2
const val CHANNEL_QUARTER = 0x4
const val CHANNEL_HT = 0x8
const val CHANNEL_HT40PLUS = 0x10
const val CHANNEL_HT40MINUS = 0x20

data class Channel(val channel: Int, val centerFreq: Int, val channelFlags: Int = 0) {
    fun is5ghz() = (channelFlags and CHANNEL_5GHZ) != 0
    fun is2ghz() = !is5ghz()
    fun isHalfRate() = (channelFlags and CHANNEL_HALF) != 0
    fun isQuarterRate() = (channelFlags and CHANNEL_QUARTER) != 0
    fun isHt40() = (channelFlags and (CHANNEL_HT40PLUS or CHANNEL_HT40MINUS)) != 0
    fun isHt20() = (channelFlags and CHANNEL_HT) != 0 && !isHt40()
}

fun channel2ghz(ch: Int): Channel {
    val freq = if (ch == 14) 2484 else 2407 + ch * 5
    return Channel(ch, freq, 0)
}

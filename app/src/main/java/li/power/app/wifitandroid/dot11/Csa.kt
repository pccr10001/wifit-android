package li.power.app.wifitandroid.dot11

object Csa {
    private const val BEACON_BODY_LEN = 36
    private const val ELEMID_CSA = 0x25
    private const val ELEMID_ECSA = 0x3C

    fun channelOperatingClass(channel: Int): Int = when {
        channel in 1..13 -> 81
        channel == 14 -> 82
        channel in 36..48 -> 115
        channel in 52..64 -> 118
        channel in 100..144 -> 121
        channel in 149..177 -> 125
        else -> throw IllegalArgumentException("no operating class mapping for channel $channel")
    }

    fun sameBand(a: Int, b: Int): Boolean = (a <= 14) == (b <= 14)

    fun csaTargetChannel(apChannel: Int): Int {
        if (apChannel > 14) return if (apChannel == 36) 40 else 36
        return if (apChannel == 1) 6 else 1
    }

    private fun csaIe(newChannel: Int, mode: Int = 1, count: Int = 0): ByteArray =
        byteArrayOf(ELEMID_CSA.toByte(), 0x03, mode.toByte(), newChannel.toByte(), count.toByte())

    private fun ecsaIe(newChannel: Int, operatingClass: Int, mode: Int = 1, count: Int = 0): ByteArray =
        byteArrayOf(ELEMID_ECSA.toByte(), 0x04, mode.toByte(), operatingClass.toByte(), newChannel.toByte(), count.toByte())

    private fun secondaryChannelOffsetIe(offset: Int = 0): ByteArray =
        byteArrayOf(0x3E, 0x01, offset.toByte())

    fun buildCsaBeacon(beacon: ByteArray, newChannel: Int, fromChannel: Int, count: Int = 0): ByteArray {
        if (beacon.size < BEACON_BODY_LEN) throw IllegalArgumentException("beacon too short to rewrite: ${beacon.size} bytes")
        val header = beacon.copyOfRange(0, BEACON_BODY_LEN)
        header[22] = 0; header[23] = 0
        val tags = beacon.copyOfRange(BEACON_BODY_LEN, beacon.size)
        val kept = java.io.ByteArrayOutputStream()
        for (ie in iterInformationElements(tags)) {
            if (ie.tagId != ELEMID_CSA && ie.tagId != ELEMID_ECSA) kept.write(ie.raw)
        }
        val switch = java.io.ByteArrayOutputStream()
        if (sameBand(fromChannel, newChannel)) switch.write(csaIe(newChannel, count = count))
        switch.write(ecsaIe(newChannel, channelOperatingClass(newChannel), count = count))
        return header + kept.toByteArray() + switch.toByteArray() + secondaryChannelOffsetIe(0)
    }
}

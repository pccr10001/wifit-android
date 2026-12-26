package li.power.app.wifitandroid.chips.ar9271

import li.power.app.wifitandroid.chips.Ar9271Constants as C

object Ar9271Firmware {
    fun download(t: Ar9271Transport, fw: ByteArray) {
        var addr = C.AR9271_FIRMWARE
        var off = 0
        while (off < fw.size) {
            val chunk = fw.copyOfRange(off, minOf(off + C.FW_CHUNK, fw.size))
            t.controlOut(C.FIRMWARE_DOWNLOAD, addr ushr 8, chunk)
            off += chunk.size
            addr += chunk.size
        }
        t.controlOut(C.FIRMWARE_DOWNLOAD_COMP, C.AR9271_FIRMWARE_TEXT ushr 8, null)
    }
}

package li.power.app.wifitandroid.core

import android.hardware.usb.UsbDevice

enum class ChipKind(val label: String, val supports5G: Boolean) {
    RTL8821AU("RTL8821AU/8811AU", true),
    RTL8821CU("RTL8821CU", true),
    AR9271("AR9271", false),
    MT7601U("MT7601U", false)
}

data class SupportedDevice(val chip: ChipKind, val vid: Int, val pid: Int, val product: String)

object SupportedDevices {
    private fun row(chip: ChipKind, vid: Int, pid: Int, product: String = "") = SupportedDevice(chip, vid, pid, product)

    val ALL: List<SupportedDevice> = listOf(
        // RTL8821AU / RTL8811AU
        row(ChipKind.RTL8821AU, 0x0BDA, 0x0811, "ALFA AWUS036ACS"),
        row(ChipKind.RTL8821AU, 0x0BDA, 0x0821, "Realtek RTL8821AU"),
        row(ChipKind.RTL8821AU, 0x0BDA, 0x8822, "Realtek RTL8821AU 802.11ac"),
        row(ChipKind.RTL8821AU, 0x0BDA, 0xA811, "Realtek RTL8811AU 802.11abgnac"),
        row(ChipKind.RTL8821AU, 0x0BDA, 0x0820, "Realtek RTL8821AU"),
        row(ChipKind.RTL8821AU, 0x0BDA, 0x0823, "Realtek RTL8821AU"),
        row(ChipKind.RTL8821AU, 0x0411, 0x0242, "Buffalo WI-U2-433DM"),
        row(ChipKind.RTL8821AU, 0x0411, 0x029B, "Buffalo WI-U2-433DHP"),
        row(ChipKind.RTL8821AU, 0x04BB, 0x0953, "IODATA WN-AC867U"),
        row(ChipKind.RTL8821AU, 0x056E, 0x4007, "Elecom WDC-433DU2HBK"),
        row(ChipKind.RTL8821AU, 0x056E, 0x400E, "Elecom WDC-433SU2M2"),
        row(ChipKind.RTL8821AU, 0x056E, 0x400F, "Elecom WDB-433SU2M2"),
        row(ChipKind.RTL8821AU, 0x056E, 0x4010, "Elecom LD-USB20"),
        row(ChipKind.RTL8821AU, 0x0846, 0x9052, "Netgear A6100"),
        row(ChipKind.RTL8821AU, 0x0E66, 0x0023, "Hawking HD65U-23"),
        row(ChipKind.RTL8821AU, 0x2001, 0x3314, "D-Link DWA-171 rev A1"),
        row(ChipKind.RTL8821AU, 0x2001, 0x3318, "D-Link DWA-172"),
        row(ChipKind.RTL8821AU, 0x2019, 0xAB32, "Planex GW-450S"),
        row(ChipKind.RTL8821AU, 0x2357, 0x011E, "TP-Link Archer T2U Nano"),
        row(ChipKind.RTL8821AU, 0x2357, 0x011F, "TP-Link Archer T2U v3"),
        row(ChipKind.RTL8821AU, 0x2357, 0x0120, "TP-Link Archer T2U Plus"),
        row(ChipKind.RTL8821AU, 0x3823, 0x6249, "Obihai OBiWiFi"),
        row(ChipKind.RTL8821AU, 0x7392, 0xA811, "Edimax EW-7811UTC"),
        row(ChipKind.RTL8821AU, 0x7392, 0xA812, "Edimax EW-7811UTC AC"),
        row(ChipKind.RTL8821AU, 0x7392, 0xA813, "Edimax EW-7811UAC"),
        row(ChipKind.RTL8821AU, 0x7392, 0xB611, "Edimax EW-7811UCB"),
        // RTL8821CU / 8811CU (wifit3 rtl8821cu_dkms SUPPORTED_IDS)
        row(ChipKind.RTL8821CU, 0x0BDA, 0xC820, "Realtek RTL8821CU"),
        row(ChipKind.RTL8821CU, 0x0BDA, 0xB82B, "Realtek RTL8821CU"),
        row(ChipKind.RTL8821CU, 0x0BDA, 0xB820, "Realtek RTL8821CU"),
        row(ChipKind.RTL8821CU, 0x0BDA, 0xC821, "Realtek RTL8821CU"),
        row(ChipKind.RTL8821CU, 0x0BDA, 0xC82A, "Realtek RTL8821CU"),
        row(ChipKind.RTL8821CU, 0x0BDA, 0xC82B, "Realtek RTL8821CU"),
        row(ChipKind.RTL8821CU, 0x0BDA, 0xC811, "Mercusys MU6H v1.0"),
        row(ChipKind.RTL8821CU, 0x0BDA, 0x8811, "Realtek RTL8821CU"),
        row(ChipKind.RTL8821CU, 0x0BDA, 0x2006, "TOTOLINK A650UA v3"),
        row(ChipKind.RTL8821CU, 0x0BDA, 0x8731, "Realtek RTL8821CU"),
        row(ChipKind.RTL8821CU, 0x0BDA, 0xC80C, "Realtek RTL8821CU"),
        row(ChipKind.RTL8821CU, 0x7392, 0xC811, "Edimax 8811CU"),
        row(ChipKind.RTL8821CU, 0x7392, 0xD811, "Edimax 8811CU"),
        row(ChipKind.RTL8821CU, 0x2001, 0x331D, "D-Link DWA-171 rev C"),
        row(ChipKind.RTL8821CU, 0x2C4E, 0x0105, "Mercusys MU6H v1.3"),
        // AR9271
        row(ChipKind.AR9271, 0x0CF3, 0x9271, "TP-Link TL-WN722N v1 / ALFA AWUS036NHA"),
        row(ChipKind.AR9271, 0x0CF3, 0x1006, "TP-Link TL-WN322G v2/v3"),
        row(ChipKind.AR9271, 0x0846, 0x9030, "Netgear N150"),
        row(ChipKind.AR9271, 0x07B8, 0x9271, "Altai WA1011N-GU"),
        row(ChipKind.AR9271, 0x07D1, 0x3A10, "D-Link DWA-126"),
        row(ChipKind.AR9271, 0x13D3, 0x3327, "IMC AW-NU137"),
        row(ChipKind.AR9271, 0x13D3, 0x3328, "IMC AR9271 R28"),
        row(ChipKind.AR9271, 0x13D3, 0x3346, "IMC UB93"),
        row(ChipKind.AR9271, 0x13D3, 0x3348, "IMC AR9271 R48"),
        row(ChipKind.AR9271, 0x13D3, 0x3349, "IMC AR9271 R49"),
        row(ChipKind.AR9271, 0x13D3, 0x3350, "IMC AR9271 R50"),
        row(ChipKind.AR9271, 0x04CA, 0x4605, "LiteOn AR9271"),
        row(ChipKind.AR9271, 0x040D, 0x3801, "VIA 802.11bgn"),
        row(ChipKind.AR9271, 0x0CF3, 0xB003, "Ubiquiti WiFiStation EXT"),
        row(ChipKind.AR9271, 0x0CF3, 0xB002, "Ubiquiti WiFiStation"),
        row(ChipKind.AR9271, 0x057C, 0x8403, "AVM FRITZ!WLAN N v2"),
        row(ChipKind.AR9271, 0x0471, 0x209E, "Philips PTA01"),
        row(ChipKind.AR9271, 0x1EDA, 0x2315, "AirTies USB2"),
        // MT7601U
        row(ChipKind.MT7601U, 0x0B05, 0x17D3, "ASUS USB-N10 v2"),
        row(ChipKind.MT7601U, 0x0E8D, 0x760A, "MediaTek MT7601U"),
        row(ChipKind.MT7601U, 0x0E8D, 0x760B, "MediaTek MT7601U"),
        row(ChipKind.MT7601U, 0x13D3, 0x3431, "IMC MT7601U"),
        row(ChipKind.MT7601U, 0x13D3, 0x3434, "IMC MT7601U"),
        row(ChipKind.MT7601U, 0x148F, 0x7601, "TP-Link TL-WN727N v4"),
        row(ChipKind.MT7601U, 0x148F, 0x760A, "Ralink MT7601U"),
        row(ChipKind.MT7601U, 0x148F, 0x760B, "Ralink MT7601U"),
        row(ChipKind.MT7601U, 0x148F, 0x760C, "Ralink MT7601U"),
        row(ChipKind.MT7601U, 0x148F, 0x760D, "Ralink MT7601U"),
        row(ChipKind.MT7601U, 0x2001, 0x3D04, "D-Link DWA-127 rev B1"),
        row(ChipKind.MT7601U, 0x2717, 0x4106, "Xiaomi MT7601U"),
        row(ChipKind.MT7601U, 0x2955, 0x0001, "MT7601U"),
        row(ChipKind.MT7601U, 0x2955, 0x1001, "MT7601U"),
        row(ChipKind.MT7601U, 0x2955, 0x1003, "MT7601U"),
        row(ChipKind.MT7601U, 0x2A5F, 0x1000, "MT7601U"),
        row(ChipKind.MT7601U, 0x7392, 0x7710, "Edimax EW-7711UAN v2")
    )

    private val byVidPid: Map<Pair<Int, Int>, SupportedDevice> = ALL.associateBy { Pair(it.vid, it.pid) }

    fun lookup(device: UsbDevice): SupportedDevice? = byVidPid[Pair(device.vendorId, device.productId)]

    fun lookup(vid: Int, pid: Int): SupportedDevice? = byVidPid[Pair(vid, pid)]
    val ZEROCD_IDS: List<Pair<Int, Int>> = listOf(Pair(0x0BDA, 0x1A2B))
    fun isZeroCd(vid: Int, pid: Int): Boolean = Pair(vid, pid) in ZEROCD_IDS
}

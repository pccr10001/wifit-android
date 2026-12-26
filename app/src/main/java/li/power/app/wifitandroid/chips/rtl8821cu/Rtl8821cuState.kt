package li.power.app.wifitandroid.chips.rtl8821cu

data class Rtl8821cuChipVersion(
    var rawCfg1: Int = 0,
    var cut: Int = 0,
    var isTestChip: Boolean = false,
    var vendorRaw: Int = 0,
    var rf2t2r: Boolean = false,
    var ldoRegulator: Boolean = false,
    var romVer: Int = 0
)

data class Rtl8821cuEfuseInfo(
    var bautoloadFailFlag: Boolean = true,
    var logMap: ByteArray = ByteArray(512) { 0xFF.toByte() },
    var btCoexist: Boolean = false,
    var rfeType: Int = 0,
    var singleAntPath: Int = 0,
    var antNum: Int = 1,
    var physMap: ByteArray = ByteArray(0),
    var chipVer: Int = 0,
    var packageType: Int = 0,
    var phydmRfeType: Int = 0,
    var phydmPackageType: Int = 0,
    var defaultRfSet: Int = 0,
    var crystalCap: Int = 0,
    var eepromThermal: Int = 0x12,
    var txBbswing2g: Int = 0,
    var txBbswing5g: Int = 0
)

data class PhyCondConfig(
    val cut: Int,
    val rfe: Int,
    val packageType: Int = 0,
    val interfaceType: Int = 0x2,
    val platform: Int = 0x04
)

class Rtl8821cuDmState {
    var cckNewAgc: Boolean = false
    var isCckHighPower: Boolean = false
    var rfPathRxEnable: Int = 0
    var curIgValue: Int = 0
    var aaaDefault: Int = 0
    var cckNRx: Int = 0xFF
    var nhmIgi: Int = 0xFF
    var fahmIgi: Int = 0xFF
    var rrsrValInit: Int = 0
}

class Rtl8821cuRfCalibration {
    var thermalValue: Int = 0
    var thermalValueLck: Int = 0
    var isLckInProgress: Boolean = false
    val thermalValueAvg: IntArray = IntArray(8)
    var thermalValueAvgIndex: Int = 0
    val powerIndexOffset: IntArray = IntArray(1)
    val deltaPowerIndex: IntArray = IntArray(1)
    val deltaPowerIndexLast: IntArray = IntArray(1)
    val bbSwingIdxOfdm: IntArray = IntArray(1)
    val absoluteOfdmSwingIdx: IntArray = IntArray(1)
    val remnantOfdmSwingIdx: IntArray = IntArray(1)
    var bbSwingDiff2g: Int = 0
    var bbSwingDiff5g: Int = 0
    var defaultBbSwingIndexFlag: Boolean = false
    var defaultOfdmIndex: Int = 0
    var deltaSwingTableIdx2gaP: IntArray = IntArray(0)
    var deltaSwingTableIdx2gaN: IntArray = IntArray(0)
    var deltaSwingTableIdx5gaP: Array<IntArray> = emptyArray()
    var deltaSwingTableIdx5gaN: Array<IntArray> = emptyArray()
}

class Rtl8821cuTrxStop {
    var txQueueBitmap: Int = 0
    var ccktxPath: Int = 0
}

class Rtl8821cuTrafficStatistics {
    var txBytes: Long = 0
    var curTxBytes: Long = 0
    var lastTxBytes: Long = 0
    var curTxTp: Long = 0
}

class Rtl8821cuWatchdogState(
    var curIgValue: Int = 0,
    var cckNRx: Int = 0xFF,
    var aaaDefault: Int = 0,
    var nhmIgi: Int = 0xFF,
    var fahmIgi: Int = 0xFF,
    var rrsrValInit: Int = 0,
    var info: Rtl8821cuEfuseInfo? = null,
    var pRateIndex: Int = 0,
    var rrsrValCurr: Int = 0,
    var cckPdLv: Int = 1,
    var cckFaMa: Int = -1,
    var firstTick: Boolean = true,
    var tmTrigger: Boolean = false,
    var nhmPeriod: Int = 0,
    var fahmPeriod: Int = 0,
    var clmPeriod: Int = 0xFFFF,
    var nhmIncludeSet: Boolean = false,
    var fahmIncludeSet: Boolean = false,
    var eepromThermal: Int = 0x12,
    var thermalOffset: Int = 0,
    var aacChecked: Boolean = false,
    var rfkForbidden: Boolean = false
)

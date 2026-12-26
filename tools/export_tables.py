import os, sys, importlib
from pathlib import Path

OUT = Path(__file__).resolve().parent.parent / "app/src/main/java/li/power/app/wifitandroid/chips"
OUT.mkdir(parents=True, exist_ok=True)

def s32(v):
    v = int(v) & 0xFFFFFFFF
    return v - 0x100000000 if v >= 0x80000000 else v

def emit_consts(path, objname, mod, exclude=()):
    lines = [f"// Generated from wifit3 ({mod.__name__}) by tools/export_tables.py. Do not edit.", f"package li.power.app.wifitandroid.chips", "", f"object {objname} {{"]
    items = []
    for k, v in vars(mod).items():
        if k.startswith("_") or k in exclude:
            continue
        if isinstance(v, bool):
            continue
        if isinstance(v, int):
            items.append((k, s32(v)))
    for k, v in sorted(items):
        lines.append(f"    const val {k}: Int = {v}")
    lines.append("}")
    path.write_text("\n".join(lines) + "\n", encoding="utf-8")
    print(objname, len(items), "constants")

def emit_pairs(path, objname, pairs_dict):
    lines = [f"package li.power.app.wifitandroid.chips", "", f"object {objname} {{"]
    for name, pairs in pairs_dict.items():
        lines.append(f"    val {name}: Array<IntArray> = arrayOf(")
        row_lines = []
        for a, b in pairs:
            row_lines.append(f"        intArrayOf({s32(a)}, {s32(b)})")
        lines.append(",\n".join(row_lines))
        lines.append("    )")
    lines.append("}")
    path.write_text("\n".join(lines) + "\n", encoding="utf-8")
    print(objname, {k: len(v) for k, v in pairs_dict.items()})

def emit_int_tables(path, objname, tables):
    lines = [f"package li.power.app.wifitandroid.chips", "", f"object {objname} {{"]
    for name, tab in tables.items():
        if tab and isinstance(tab[0], (list, tuple)):
            lines.append(f"    val {name}: Array<IntArray> = arrayOf(")
            lines.append(",\n".join("        intArrayOf(" + ", ".join(str(s32(x)) for x in row) + ")" for row in tab))
            lines.append("    )")
        else:
            lines.append(f"    val {name}: IntArray = intArrayOf(" + ", ".join(str(s32(x)) for x in tab) + ")")
    lines.append("}")
    path.write_text("\n".join(lines) + "\n", encoding="utf-8")
    print(objname, {k: len(v) for k, v in tables.items()})

root = Path(os.environ.get("WIFIT3_SRC", str(Path(__file__).resolve().parents[2] / "wifit3/src/wifit3")))
sys.path.insert(0, str(root))

# mt7601u
import wifit3.chips.mt7601u.constants as MC
import wifit3.chips.mt7601u.initvals_mac as MM
import wifit3.chips.mt7601u.initvals_phy as MP
emit_consts(OUT / "Mt7601uConstants.kt", "Mt7601uConstants", MC)
emit_pairs(OUT / "Mt7601uInitvals.kt", "Mt7601uInitvals", {
    "mac_common_vals": MM.mac_common_vals, "mac_chip_vals": MM.mac_chip_vals,
    "bbp_common_vals": MM.bbp_common_vals, "bbp_chip_vals": MM.bbp_chip_vals,
    "rf_central": MP.rf_central, "rf_channel": MP.rf_channel, "rf_vga": MP.rf_vga,
    "bbp_normal_temp": MP.bbp_normal_temp, "bbp_normal_temp_bw20": MP.bbp_normal_temp_bw20,
    "bbp_normal_temp_bw40": MP.bbp_normal_temp_bw40,
    "bbp_high_temp": MP.bbp_high_temp, "bbp_high_temp_bw20": MP.bbp_high_temp_bw20,
    "bbp_high_temp_bw40": MP.bbp_high_temp_bw40,
    "bbp_low_temp": MP.bbp_low_temp, "bbp_low_temp_bw20": MP.bbp_low_temp_bw20,
    "bbp_low_temp_bw40": MP.bbp_low_temp_bw40,
})
# bbp_mode_table: [mode][0 common, 1 bw20, 2 bw40?] inspect: row[2] common, row[phy.bw]
mode_rows = []
for row in MP.bbp_mode_table:
    print("mode row types", len(row), [len(x) for x in row])
    mode_rows.append(row)
(OUT / "Mt7601uBbpMode.kt").write_text(
    "package li.power.app.wifitandroid.chips\n\nobject Mt7601uBbpMode {\n" +
    "\n".join("    val MODE%d: Array<Array<IntArray>> = arrayOf(\n%s\n    )" % (
        i, ",\n".join("        arrayOf(" + ", ".join("intArrayOf(%d, %d)" % (s32(a), s32(b)) for a, b in tbl) + ")" for tbl in row))
        for i, row in enumerate(mode_rows)) + "\n}\n", encoding="utf-8")

# ar9271
import wifit3.chips.ar9271_v2.constants as AC
import wifit3.chips.ar9271_v2.reg as AR
import wifit3.chips.ar9271_v2.initvals as AI
emit_consts(OUT / "Ar9271Constants.kt", "Ar9271Constants", AC)
exclude = {"SM", "MS", "AR_QSTS", "AR_KEYTABLE", "AR_PHY", "ATH9K_POW_SM", "CTL_EDGE_TPOWER", "CTL_EDGE_FLAGS", "CHANSEL_2G", "AR_DQCUMASK", "AR_QTXDP", "AR_QRDYTIMECFG", "AR_QCBRCFG", "AR_QMISC", "AR_DLCL_IFS", "AR_DRETRY_LIMIT", "AR_DCHNTIME", "AR_DMISC"}
emit_consts(OUT / "Ar9271Reg.kt", "Ar9271Reg", AR, exclude=exclude)
emit_int_tables(OUT / "Ar9271Initvals.kt", "Ar9271Initvals", {
    "MODES_9271": AI.MODES_9271, "COMMON_9271": AI.COMMON_9271,
    "MODES_9271_ANI_reg": AI.MODES_9271_ANI_reg,
    "MODES_NORMAL_POWER_TX_GAIN_9271": AI.MODES_NORMAL_POWER_TX_GAIN_9271,
    "MODES_HIGH_POWER_TX_GAIN_9271": AI.MODES_HIGH_POWER_TX_GAIN_9271,
})

# rtl8821au
import wifit3.chips.rtl8821au_dkms.constants as RC
emit_consts(OUT / "Rtl8821auConstants.kt", "Rtl8821auConstants", RC, exclude={"BIT"})
import wifit3.chips.rtl8821au_dkms.bb_agc_tbl as RB1
import wifit3.chips.rtl8821au_dkms.bb_phy_reg_tbl as RB2
import wifit3.chips.rtl8821au_dkms.rf_radioa_tbl as RB3
import wifit3.chips.rtl8821au_dkms.mac_reg_tbl as RB4
import wifit3.chips.rtl8821au_dkms.txpowertrack_usb_tbl as RB5
emit_int_tables(OUT / "Rtl8821auInitvals.kt", "Rtl8821auInitvals", {
    "BB_AGC_TAB": RB1.BB_AGC_TAB, "BB_PHY_REG": RB2.BB_PHY_REG,
    "RF_RADIOA": RB3.RF_RADIOA, "MAC_REG_TABLE": RB4.MAC_REG_TABLE,
})
tpt = {}
for k, v in vars(RB5).items():
    if isinstance(v, (list, tuple)) and not k.startswith("_"):
        tpt[k] = v
emit_int_tables(OUT / "Rtl8821auTxpowertrack.kt", "Rtl8821auTxpowertrack", tpt)
import wifit3.chips.rtl8821au_dkms.efuse as RE
# extra numeric constants from modules that use inline literals / local consts
import wifit3.chips.rtl8821au_dkms.mac as RM
import wifit3.chips.rtl8821au_dkms.led as RL
import wifit3.chips.rtl8821au_dkms.monitor as RMO
emit_consts(OUT / "Rtl8821auMacConst.kt", "Rtl8821auMacConst", RM, exclude={"MAC_REG_TABLE"})
emit_consts(OUT / "Rtl8821auLedConst.kt", "Rtl8821auLedConst", RL)
emit_consts(OUT / "Rtl8821auMonitorConst.kt", "Rtl8821auMonitorConst", RMO)
import wifit3.chips.rtl8821au_dkms.dig as RD
emit_consts(OUT / "Rtl8821auDigConst.kt", "Rtl8821auDigConst", RD, exclude={"PathTxPwr", "dm_rf_calibration_struct"})
print("DONE")

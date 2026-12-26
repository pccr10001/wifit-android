# wifitandroid ↔ wifit3 parity audit

Baseline: [`derv82/wifit3`](https://github.com/derv82/wifit3) (Python reference;
ground truth generated with its venv). Result classes: **Matched** (checked and equivalent), **Fixed** (divergence
found and repaired with test), **Limit** (hardware unavailable or wifit3 itself
does not port the feature; listed so nothing is silently omitted).

## Module-by-module results

| Android module(s) | wifit3 reference | Result | Evidence / notes |
|---|---|---|---|
| `core/WifiEngine.kt`, `WifiSessionService.kt`, `persist/SessionState.kt`, `SessionStore.kt`, `core/EngineSettings.kt` | `core`, `persist/config.py`, `persist/*`, `ui/screens` | Matched | FGS + persisted APs/HS/SAE/clients/LOG/focus/settings/captures; backoff/limits tested (`PlatformTest`). |
| `dot11/Parser.kt`, `Ie.kt`, `Frames.kt`, `Bytes.kt` | `dot11/parser.py`, `ie.py`, `rsn.py`, `wsc/element.py`, `wsc/identity.py` | Fixed | `ssidText` now UTF-8 IGNORE + Python `isprintable` escaping; `wpsText` trims trailing NUL only; WSC device type maps to wifit3 category labels; WSC identity source priority; `AuditCoreTest`. |
| `id/OuiDb.kt`, `id/Fingerprint.kt`, `model/Identity.kt`, `model/Models.kt` | `id/vendors.py`, `id/common.py`, `id/client.py`, `id/ssid.py`, `models/identity.py` | Fixed | Full 58,688-prefix OUI asset (`assets/oui.tsv`); `vendorForMac` applies `canonical_vendor` (e.g. Seiko Epson→Epson, Asustek→ASUS, Apple, Inc.→Apple); `ApIdentity` ports clean_text/dummy drop, source priority WSC_M1>WSC_BEACON>OUI, silicon-ODM OUI fallback, model fallback, `summary` format. |
| `crack/HandshakeValidation.kt` | `crack/handshake.py`, `crack/hc22000_format.py` | Fixed | AKM/PMKID/key-descriptor/replay rules, FT-PSK identifiers, PMKID SHA256 flag; M2 AKM confirmation (`WlanSink`) and per-(ANonce,pair) handshake notifications fixed; golden hashline tests (`CaptureTest`, `AuditCoreTest`). |
| `persist/CaptureFiles.kt`, `persist/Vault.kt`, `ui/VaultScreen.kt` | `persist/save.py`, `persist/sae_capture.py`, `persist/vault.py`, `persist/pcap.py` | Matched/Fixed | `.pcap` (linktype 105), `.hc22000` (`WPA*01–04`), `.hc49800`/`_sae.json`, `index.tsv`, credentials; vault capture/manual credentials persistence (`CaptureTest`, `GoalM6Test`, `GoalM8Test`). Auto-save tied to capture events. |
| `wlan/WlanSink.kt`, `wlan/WepStore.kt` | `wlan/sink.py`, `wlan/wep_store.py`, `wlan/packet_stats.py` | Fixed | PMKID M2 AKM confirmation/deferred crackable notification; AssocResp 0.1s-gated decloak; passive WPS M1 identity; stale eviction clears stats/siblings/awaiting maps; pending PMKID M1 cleared on re-assoc/deauth and client AP change; multi-card dedupe + per-card/max RSSI; IV/ARP/chop/probe counters. |
| `campaign/Campaigns.kt` (PMKID/SAE/Deauth) | `campaigns/pmkid.py`, `campaigns/deauth.py`, `campaigns/eviltwin/campaign.py` | Matched/Fixed | PMKID M1-terminal retry/rotation, SAE commit/anti-clogging, 10-round two-way Deauth + ACK tally + 20 broadcast + CSA + 6s settle, PMF CSA-only; `GoalM3Test`. |
| `campaign/Wps*.kt`, `dot11/wsc/WpsPins.kt`, `WpsPinDb.kt`, `Pixie.kt`, `WpsPrng.kt` | `campaigns/wps/*`, `crack/prng.py`, `campaigns/wps/pins.py`, `wps_algos.py`, `wps_pindb.py` | Fixed | Checksum-valid first-half PINs; full wifit3 PIN database (7 model / 235 OUI_ALGO / 605 OUI_PINS), SSID patterns, vendor fallbacks (incl. empty vendor fallback fix), PBC, PIN brute, M1 probe, lock tracker, Pixie null/static/RALINK/RTL819X + first-half online completion; `WpsTest`, `GoalM10Test`, `AuditAttacksTest`. |
| `campaign/Wep*.kt`, `crack/WepCrypto.kt` | `campaigns/wep/*`, `crack/wep.py`, `dot11/wep/crypto.py` | Matched/Fixed | Fake Auth, ARP replay, PTW, ChopChop ARP/IP head reconstruction, 17-byte boundary brute, multi-seed retry; `WepTest`, `GoalM10Test`. |
| `campaign/EvilTwinCampaign.kt`, `DecloakCampaigns.kt`, `dot11/ApFrames.kt`, `crack/SaeRecovery.kt` | `campaigns/eviltwin/*`, `campaigns/decloak.py`, `dot11/ap.py`, `dot11/probe.py`, `crack/sae*.py`, `crack/prng.py` | Matched/Fixed | WPA2 twin responder + M1/M2 capture, `default_punt_modes` (PMF required/invalid → CSA only; normal DEAUTH+CSA+BTM); Decloak sibling/suffix candidates + probe/broadcast/auth-assoc methods; SAE Ralink weak-state search + PWE + `SAE*01` hc49800; `GoalM6Test`, `GoalM10Test`. |
| `crack/CpuCracker.kt`, `HashcatTool.kt`, `WpaCrypto.kt`, `WpaPsk.kt`, `Passwords.kt` | `crack/*`, `vault/tools/*` | Fixed | WPA/FT/CMAC vectors, hc22000 matching, CPU cracker + stop, Hashcat command/potfile/progress (library only in this build; CPU/Hashcat UI removed, Vault is export-only); `PasswordSources`/`WpaCrypto` non-UTF-8 SSID surrogateescape→`$HEX[...]`, invalid-UTF-8 IGNORE wordlist reading, exact network dedupe; `GoalM8Test`, `AuditAttacksTest`. |
| `core/MultiCard.kt`, `ZeroCd.kt`, `SupportedDevices.kt`, `campaign` gating/UI | `wlan/array.py`, `device/zerocd.py`, chips `__init__.py` | Matched/Fixed | ChannelPlan/FrameDeduper/CardSignalMerger/TxCard, multi-card dedupe+RSSI merge, TX-card UI, ZeroCD CBW/rate-limiter/permission flow, 15 RTL8821CU IDs; `GoalM7Test`, `Rtl8821cuIntegrationTest`. |
| `chips/rtl8821cu/*` (23 files) | `chips/rtl8821cu_dkms/*` | Matched/Fixed | Transport (vendor req + 0x4E0 ON-section mirror), chipid, pwrseq, EFUSE, txpower, BB/RF/PHYCND, MAC/init/btcoex/LED, firmware, DM/PHYDM, watchdog tick, jgr2 RX/RSSI/C2H, TX descriptor, chan 2.4/5 GHz, bringup, driver; five generated tables SHA-256 equal to Python; firmware SHA-256 equal; fake-transport cold bringup test; `Rtl8821cuCoreTest`, `Rtl8821cuIntegrationTest`. |
| `chips/rtl8821au`, `ar9271`, `mt7601u` | wifit3 drivers | Matched (preserved) | Existing TX framing/parser tests (`DriverFramingTest`, `CoreTest`) pass; no hardware verification available. |

## Explicitly unported / out-of-scope wifit3 features (recorded, not silent)

- `campaigns/verify` (`VerifyPin`, `VerifyPsk`, `VerifyWep` live verification campaigns): not ported; Vault keeps recovered/manual credentials and does not run confirmation attacks. (No prior success criterion required these; listed per parity audit.)
- `campaigns/probe/broadcom_wps.py` and wifit3's general `ap_probe` probe-framework orchestration: not ported; the specific WPS M1 identity probe and probe-request SSID collection that were required are implemented.
- BT-coex full 1-Ant/2-Ant module (`halbtc8821c1ant`): not ported; only wifit3's WiFi-only cast path.
- RTL8821CU IQK calibration and warm reattach: not ported (same as wifit3).
- PixieDust experimental eCos/Knuth modes (not in wifit3 `DEFAULT_MODES`): not ported.
- EvilTwin dedicated second-interface/twin-channel operation: single-card same-channel clone + same-channel CSA decoy as in wifit3 fallback.
- Hashcat external binary and real USB Wi-Fi / Android-device hardware behavior: not verifiable in this environment; Hashcat command/parser logic and fake-transport bring-up are tested. CPU cracker / Hashcat UI is intentionally not exposed in this release.

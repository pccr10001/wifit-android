# wifitandroid

Native Android (Kotlin + Jetpack Compose) USB Wi-Fi auditor driving supported
USB adapters directly through Android's `UsbManager` / `UsbDeviceConnection`
API (no root, no kernel Wi-Fi stack).

Greatly inspired by and modeled after
[**wifit3**](https://github.com/derv82/wifit3) by
[derv82](https://github.com/derv82) — protocol behavior, capture formats,
attack logic, driver ports, tables, firmware handling, and test vectors are
cross-checked against that project. This Android port is an independent
reimplementation and is not affiliated with the wifit3 author.

Application ID: `li.power.app.wifitandroid`

> For authorized security testing only. Use only on networks and devices you own
> or have explicit permission to test.

## Supported USB adapters

| Chipset | Driver port | Bands | Notes |
|---|---|---|---|
| RTL8811AU / RTL8821AU | `chips/rtl8821au` (from wifit3 `rtl8821au_dkms`) | 2.4 / 5 GHz | EFUSE parse, firmware upload, MAC/BB/RF init tables, 20 MHz tune, per-rate TX power, monitor mode, RX/TX |
| RTL8821CU / RTL8811CU | `chips/rtl8821cu` (from wifit3 `rtl8821cu_dkms`) | 2.4 / 5 GHz | HALMAC power/FW, EFUSE + rfe/cut/package branches, MAC/BB/RF/PHYDM init, 2.4/5 GHz 20 MHz tune + kfree, TXAGC, jgr2 RX/RSSI/C2H, TX desc, active monitor ACK, watchdog tick, ZeroCD handling |
| AR9271 | `chips/ar9271` (from wifit3 `ar9271_v2`) | 2.4 GHz | cold firmware download + USB re-enumeration, HTC/WMI init, EEPROM/PHY/board/TX-power/calibration, monitor mode, RX/TX, warm re-attach |
| MT7601U | `chips/mt7601u` (from wifit3 `mt7601u`) | 2.4 GHz | EEPROM, firmware download, init, calibration, channel tune, monitor RX, TX descriptors/queues |
| RTL8188CUS / RTL8192CU | `chips/rtl8192cu` (from wifit3 `rtl8192cu`, mainline rtlwifi) | 2.4 GHz | Vendor-control register transport, EFUSE + hw info parse, A/B/TMSC firmware selection, power-on/MAC/BB/RF tables + IQK/LCK, channel tune 1–14 (20 MHz), monitor RX/TX with TX descriptor + software sequence stamp, active-monitor ACK filter, watchdog, card-disable |

VID:PID tables come from wifit3's chip packages (`core/SupportedDevices.kt`).
Firmware blobs are bundled under `app/src/main/assets/firmware/` with their
original licences/provenance notes (`rtl8821cu_fw_nic.bin` + `rtl8821cu_fw_nic.LICENSE.txt`).
Only these chipsets are supported. RTL8821CU's mass-storage ZeroCD stub
(`0bda:1a2b`) is detected on USB attach/resume; the app requests USB permission,
sends the wifit3 USB Bulk-Only `SCSI START STOP UNIT` eject CBW (rate-limited to
3 attempts per port per 60 s) and logs the re-enumeration to its Wi-Fi VID:PID.

## Features

### Platform & session
- **Foreground service** (`WifiSessionService`, connected-device type, status
  notification + Stop action) keeps scanning/campaigns alive in the background.
- **Persistent session state** (`filesDir/session.state`, atomic write): APs,
  handshakes, SAE commits, clients, LOG ring, Focus target, settings, scan
  channel plan, TX-card preference, vault settings, and `captures/`
  files survive process restart.
- **USB disconnect recovery**: bounded exponential backoff (1/2/4/8/16/30s ×,
  max 8 attempts), permission-denied detection, no repeated permission popups,
  manual **Reconnect** / **Stop retry**, AR9271 re-enumeration handling, RTL8821CU
  ZeroCD stub eject/notice handling.
- **Multiple adapters**: supported cards attached simultaneously are opened as
  additional scan cards when permission is already granted. Channels are split
  across cards (`ChannelPlan`), RX frames are de-duplicated (`FrameDeduper`),
  per-card RSSI is smoothed and merged (strongest card wins, shown per card in
  Focus), and the UI can pick the active TX card (`TxCard`, Device screen/dialog).

### Scanner / Focus UI
- English UI; compact top bar (`Channel` + channel number, `VAULT`, `DEV`).
- Channel-hopping scan with separate rows for search/sort, observation filters
  (Enc/Band/Ch/PWR/Clear), and scan operations (Pause/Resume, DFS, Dwell, Plan,
  HideSil, Clear LOG); sort direction is selected inside the sort menu.
- Default sort is **Channel ascending** with a stable BSSID tie-break, so rows do
  not reshuffle as RSSI changes. An AP turns gray only after its channel has been
  scanned **3 times** without hearing a beacon from it; hearing a beacon resets
  the counter. Pause cancels the channel hoppers immediately (current channel is
  held) and Resume restarts them. Editing the scan channel plan (channel
  checkboxes, DFS, enable all/clear) restarts the hopper at the first channel of
  the new plan instead of finishing the old cycle.
- Multi-channel filter dialog, channel-plan dialog (enable/disable each scan
  channel, DFS on/off, dwell time, pause/resume), hide-silenced, nicknames,
  clear/copy LOG.
- AP/client eviction (`WlanSink.evictStale`: AP 30s, client 60s), last-seen age,
  per-AP connected station list and client detail dialog (vendor + device
  fingerprint), vendor lookup from the bundled OUI database (`assets/oui.tsv`).
- Focus dashboard: packet counters/rates (beacon/data/EAPOL/deauth/inject/WEP IV),
  signal history/sparkline, per-card RSSI, 6-row rate bars, channel/CSA/PMF/WPS/
  hidden-SSID length/SAE commit/handshake info; scrollable connected-station
  list; latest event line.
- LOG is in a right-side drawer opened from the top-right log icon on phones
  and shown permanently on the right on wide/foldable screens (>= 600 dp).
- Capability gating (`CampaignGating`) hides unavailable attack buttons per AP
  and shows a "No attack tools available for this AP" message when none apply.

### Capture formats & validation
- `HandshakeValidation` ports wifit3's crackability rules: AKM selection, PMKID
  (HMAC-SHA1 / PSK-SHA256 / FT-PSK with FT identifiers), key-descriptor version
  (HMAC-MD5/HMAC-SHA1/AES-CMAC), replay/nonce-correction pairing, M1+M2/M2+M3/
  M1+M4/M3+M4 pair selection.
- Captures stored automatically under `filesDir/captures`:
  - `.pcap` (linktype 105, original beacon + EAPOL frames),
  - `.hc22000` (`WPA*01`/`*02`/`*03`/`*04`, deduplicated),
  - `.hc49800` (`SAE*01*<pwe_x>*<ap-raw-mac>*<sta>/<client-raw-mac>*<ssid-hex>`)
    plus `_sae.json` metadata (only saved when PWE recovery succeeds and the
    `.hc49800` line can be written; failed recoveries are not persisted),
  - `index.tsv` capture index and `.cred` credential files.
- Vault captures can be shared or saved to the phone via Android share sheet
  (`FileProvider`) and the system "Save as" document picker (SAF).
- Handshake / PMKID / successfully-recovered SAE captures are saved
  automatically on sink events.
  Ie/WSC parsing matches wifit3 `ssid_text`, `wps_text` and WSC identity
  (`device_type_label` category labels + passive WPS M1 identity learned from
  EAPOL in WlanSink). WlanSink mirrors wifit3's PMKID AKM confirmation: an M1 PMKID is saved only
  when crackable, and an unknown/mixed-AKM PMKID is confirmed by the matching M2
  (key descriptor version, replay, pairwise-key flags, FT identifiers) before
  the `WPA*01/03` line is written. Handshake save events are keyed per
  crackable `(ANonce, message-pair)` instance, so an authorized M2+M3/M3+M4
  upgrade adds new hash lines instead of being suppressed by the earlier M1+M2.
  Hidden-SSID decloak from a client Association Request is only accepted after
  a successful Association Response within wifit3's 0.1 s window.

### Campaigns (wifit3 parity)
- **PMKID** (active harvester supports AKM PSK=2, preferring plain PSK, and
  PSK-SHA256=6 as hcxdumptool does; forged client MAC, active monitor ACK,
  retry rotating MACs; M1 is terminal — a PMKID-less M1 is not retried). The
  PMKID KDE in M1 is enough for hashcat WPA*01 (`***03` for keyver 3); FT-PSK
  PMKID is passive-only and needs M2-confirmed FT identifiers for WPA*03.
  M1-only never produces an EAPOL handshake hash — EAPOL hashes require a
  MIC-bearing M2/M4 paired with M1/M3.
- **SAEnguine**: Auth Commit elicitation (H&P / H2E, anti-clogging token) and
  offline weak-PRNG PWE recovery (`SaeRecovery`: Ralink forward stream, 32-bit
  state search, P-256 point math) producing `_sae.json` + `.hc49800` only when
  `pwe_x` is recovered.
- **Deauth**: wifit3 pacing — 10 rounds two-way AP↔client deauth, hardware ACK
  tally per direction, 20 broadcast deauths, AutoDeauth round-robin per client,
  settle window, PMF-aware CSA (`Csa.buildCsaBeacon` with CSA/ECSA rewrite),
  per-client state.
- **WPS**: WSC crypto/message codec (M1–M8/NACK/DONE/EAP/EAPOL), registrar PIN
  exchange, enrollee PBC exchange, M1 identity probe, PIN brute-force (known and
  vendor candidate first-half/second-half sweep with checksum-valid probe PINs;
  full wifit3 `wps_pindb` OUI_PINS/OUI_ALGOS/MODEL_PINS tables, SSID-pattern pins
  and vendor fallbacks),
  PixieDust recovery (null/static secret, Ralink LFSR forward/backward secret
  pairs, RTL819x glibc-timestamp seed search, partial first-half result finished
  online via the PIN second-half sweep), lock/fingerprint detection
  (`WpsLockTracker`), credential decryption.
- **WEP**: Fake Auth, ARP replay with replayability probes/re-auth/injection,
  PTW key recovery, ChopChop with forged-ARP candidates (ARP/IP seed head
  reconstruction with ICV verification, 17-byte boundary-byte brute force,
  multi-seed retry when a seed stalls/fails), live IV statistics (`WepStore`),
  key saved to Vault.
- **EvilTwin (WPA3 downgrade)**: clones the captured AP's SSID/BSSID/country as
  a WPA2-PSK beacon + responder (probe/auth/assoc, SAE refused with status
  13/53), injects M1 with per-client ANonce/replay resends, captures M2 into a
  crackable handshake, and punts real clients with wifit3 `default_punt_modes`
  semantics: DEAUTH + CSA + 802.11v BTM for normal APs, CSA-only (no
  unprotected deauth/BTM) for PMF-required or invalid PMF posture, using the
  in-band decoy CSA channel when twin/target channels match.
- **Active Decloak**: hidden-SSID candidates derived from named sibling APs
  (`SsidNames` suffix strip/list), directed probe → broadcast probe →
  auth/assoc sweep with invented-SSID check; reveals SSID in sink.
- **Probe SSID collection** and **WEP IV statistics** are tracked in `WlanSink`.
- **Fingerprint DB**: full wifit3 OUI table (`assets/oui.tsv`, 58k prefixes) and
  device/client fingerprint rules (`id/Fingerprint.kt`).
- Multi-card TX selection uses the chosen TX card for campaigns; scan hoppers
  keep running on the other cards.

### Vault
- Vault is reachable from the Device screen (VAULT button) even with no USB adapter attached.
- `VaultStore` indexes `captures/` (handshake/PMKID/SAE/WEP/WPS/PCAP/credential
  files) and persists manual credentials (`vault_credentials.tsv`, Base64
  encoded). Vault screen shows captures with **Share** and **Save** actions
  (FileProvider + Android share sheet; SAF document picker) for exporting
  `.hc22000`, `.hc49800`, and `.pcap` files, plus delete and refresh. Manual
  credentials can still be added/deleted.
- CPU cracker and Hashcat UI are **not exposed in this build**. The internal
  crypto/parser modules remain for future work and unit tests, but captures are
  export-only in the app.

## Build & test

```bash
./gradlew.bat --offline :app:testDebugUnitTest :app:assembleDebug
# Debug APK: app/build/outputs/apk/debug/app-debug.apk
```

Requires Android SDK 35, JDK 17, Gradle 8.11.1 (wrapper properties included).
Create `local.properties` with your own `sdk.dir=...` before building; it is
git-ignored. All dependencies in this project are standard AndroidX/Kotlin
artifacts resolved by Gradle (use `--offline` only if they are already cached).
Current suite: 15 test classes / 79 tests / 0 failures (the RTL8821CU firmware
SHA-256 and table counts/samples are cross-checked against wifit3).

Unit tests (`app/src/test/java/li/power/app/wifitandroid/`):
- `CoreTest` — dot11 IE/parser, handshake, PMKID/WlanSink basics.
- `DriverFramingTest` — TX framing for RTL8821AU / AR9271 / MT7601U.
- `PlatformTest` — recovery backoff bounds, session-state round-trip, corrupt state.
- `CaptureTest` — handshake validator vs wifit3 golden hash lines, PCAP header/
  records, hc22000/hc49800/SAE JSON/index writes.
- `GoalM3Test` — gating, CSA/ECSA, scan filters/sort, eviction, deauth pacing/ACK.
- `WpsTest` — WSC crypto vectors, PIN checksum, Pixie recovery, lock tracker,
  credential decryption, fake registrar/enrollee state machines.
- `WepTest` — RC4/ICV/ChopChop fixup, ARP forge, PTW recovery, WepStore, ARP
  replay flow.
- `GoalM6Test` — SAE PWE recovery + hc49800, OUI/fingerprint, sibling/suffix
  candidates, decloak probe/assoc, EvilTwin WPA3→WPA2 M2 capture + gating.
- `GoalM7Test` — channel plan partition, frame dedupe, RSSI merge, TX card
  resolution, sink multi-card dedupe/RSSI, settings persistence.
- `GoalM8Test` — WPA/FT/CMAC crypto vectors, hc22000 parsing/matching, default/
  SSID password sources, CPU cracker + stop, Hashcat commands/potfile/progress,
  Vault persistence, cracking settings persistence.
- `GoalM10Test` — WPS first-half checksum-valid PIN probes, Pixie RALINK/RTL819x
  recovery + partial first-half result, EvilTwin PMF CSA-only punting, ChopChop
  ARP/IP head reconstruction, boundary byte brute force, multi-seed retry.
- `AuditCoreTest` — PMKID M2 AKM confirmation/FT-PSK identifiers + deferred
  notification, per-instance handshake save, AssocResp-gated decloak, stale
  eviction cleanup (packet stats/siblings), wifit3 `ssid_text` (`ssidText`),
  `wps_text` (`wpsText`), WSC `device_type_label` categories and passive WPS
  M1 identity parsing in `WlanSink`.
- `AuditAttacksTest` — full WPS `pins_for` candidate parity against wifit3
  (OUI_PINS/OUI_ALGOS/model/SSID/vendor fallbacks), `PasswordSources`
  `ssid_variants`/`all_ssid_variants`/`ssid_passwords`/`read_passwords`/
  `expand_wordlists` edge cases incl. non-UTF-8 SSIDs (`$HEX[...]`).
- `Rtl8821cuCoreTest` — EFUSE parser + readEfuse golden fixture vs wifit3,
  chip-id/version, TX power PG/index/register writes, TX descriptor byte-exact
  ground truth, RX descriptor/RSSI/iterFrames, conditional table walker,
  channel tune 2.4/5 GHz, MAC active-monitor write/restore, bulk-out ID map,
  and full cold bringup phases over a fake transport with the real firmware.
- `Rtl8821cuIntegrationTest` — 15 RTL8821CU VID:PIDs + ZeroCD ID, ZeroCD CBW
  bytes and rate limiter, driver channel plan/chipset, bundled firmware size.

See [AUDIT.md](AUDIT.md) for the module-by-module parity matrix, fixed divergences and explicitly unported wifit3 features.

## Audit fixes (against wifit3)

- `WlanSink`: PMKID AKM confirmed from M2 (replay/key-descriptor/pairwise flags
  + FT identifiers) before hashline save; crackable-per-instance handshake
  notifications; Association-Response-gated hidden-SSID decloak (0.1 s window);
  passive WPS M1 identity; stale eviction clears stats/siblings/awaiting maps.
- `Ie`/WSC: `ssidText` uses UTF-8 IGNORE + Python `isprintable` escaping;
  `wpsText` strips trailing NULs only; WSC primary device type decoded to wifit3
  category labels (`computer`, `printer`, `telephone`, ...); shared
  `WscIdentity` used by passive sink and active WPS campaigns.
- `PasswordSources`/`WpaCrypto`: surrogateescape-compatible PSK byte handling,
  non-UTF-8 SSID variants emitted as `$HEX[...]`, invalid UTF-8 ignored when
  streaming wordlists, full wifit3 `wps_pindb` OUI/model/SSID/vendor PIN tables.
- Earlier approved fixes retained: checksum-valid PIN first-half probes,
  PixieDust RALINK/RTL819x + first-half completion, EvilTwin PMF CSA-only
  punting, ChopChop IP/boundary/multi-seed recovery, SAE PWE + hc49800.
- RTL8821CU tables/firmware hash and cold bringup verified against wifit3; see
  test matrix above.

## Scope notes / known limitations

- **Hardware verification**: this development environment has no USB Wi-Fi
  adapters/Android device, so all four drivers' bring-up, RF calibration, real
  over-the-air capture/attack/ACK behavior, and on-device foreground-service
  behavior are compiled and unit-tested at the logic/frame level but **not
  verified on hardware**. RTL8821CU cold bringup is exercised through the real
  Kotlin port over a fake transport with the actual firmware image, matching
  wifit3's hardware-free smoke-test strategy; non-reference EFUSE burns
  (rfe/cut/package) are ported/gated but not hardware-verified (as in wifit3).
- **PixieDust** implements wifit3's default modes (null/static/Ralink/RTL819x)
  and partial first-half completion; the experimental eCos/Knuth modes (not in
  wifit3 `DEFAULT_MODES`) are not implemented.
- **EvilTwin** runs a single-card, same-channel WPA2 clone (wifit3's same-channel
  CSA decoy fallback) rather than a dedicated second-interface twin channel;
  real clients may still prefer the original AP depending on RF conditions.
  PMF-required/invalid APs use CSA-only punting, never unprotected deauth/BTM.
- **RTL8821CU** follows wifit3 `rtl8821cu_dkms`: only the WiFi-only
  `btcwifionly` coex path is included (full BT-coex is not ported), and IQK /
  warm reattach are not ported (every `connect()` cold-inits as in wifit3);
  runtime phydm watchdog is run every 2 s.
- **CPU cracker / Hashcat UI**: intentionally removed from this release build;
  Vault is capture-management/export only (`.hc22000`, `.hc49800`, `.pcap`).
  Internal cracker/crypto modules are retained for future work and unit tests.
- **WPS PIN brute-force** is resumable and lock-aware but, like wifit3, can take
  hours; lock delays are honored and may stop the run.
- Runtime PHYDM DIG/AGC watchdog (RTL8821AU) and runtime ANI tuning (AR9271) are
  not run periodically (cold init is ported); RTL8821CU does run its phydm
  watchdog tick on a 2 s cadence.

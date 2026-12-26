package li.power.app.wifitandroid.campaign

import kotlinx.coroutines.*
import li.power.app.wifitandroid.chips.common.WifiDriver
import li.power.app.wifitandroid.dot11.*
import li.power.app.wifitandroid.id.SsidNames
import li.power.app.wifitandroid.model.AccessPoint

data class DecloakInput(
    val candidateSsids: List<String>,
    val useDirectedProbe: Boolean = true,
    val useBroadcastProbe: Boolean = true,
    val useAuthAssocProbe: Boolean = true
)

object DecloakCampaign {
    const val PROBE_RESPONSE_WAIT_MS = 150L
    const val AUTH_TIMEOUT_MS = 500L
    const val ASSOC_TIMEOUT_MS = 1000L

    fun candidatesFor(ap: AccessPoint, siblingSsid: String?): List<String> =
        SsidNames.candidatesFromSibling(siblingSsid)

    private suspend fun waitFor(host: CampaignHost, timeoutMs: Long, cond: () -> Boolean): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline && !host.stopFlag.get()) {
            if (cond()) return true
            delay(15)
        }
        return cond()
    }

    suspend fun run(host: CampaignHost, ap: AccessPoint, input: DecloakInput? = null): String? {
        if (!ap.isHidden) { host.log("[Decloak] AP SSID already known: ${ap.ssid}"); return ap.ssid }
        val sibling = ap.guessId { b -> host.sink.getAp(b) }
        val candidates = input?.candidateSsids ?: candidatesFor(ap, sibling)
        if (candidates.isEmpty()) { host.log("[Decloak] No guesses (no named sibling SSID)"); return null }
        val plan = input ?: DecloakInput(candidates)
        val driver = host.driverOrNull
        val bssid = strToMac(ap.bssid)
        val ourMac = randomClientMac()
        val ourStr = ourMac.macToStr()
        host.log("[Decloak] ${ap.bssid}: sweeping ${candidates.size} candidate(s) from ${sibling ?: "(none)"} as $ourStr")
        host.acquireChannel(ap.channel)
        host.registerOwnMac(ourStr)
        var activeMon = false
        try {
            driver?.enableActiveMonitor(ourMac, bssid); activeMon = true
            if (plan.useDirectedProbe) {
                sweepProbes(host, ap, bssid, ourMac, candidates, directed = true)?.let { return it }
            }
            if (plan.useBroadcastProbe) {
                sweepProbes(host, ap, bssid, ourMac, candidates, directed = false)?.let { return it }
            }
            if (plan.useAuthAssocProbe) {
                assocSweep(host, ap, bssid, ourMac, candidates)?.let { return it }
            }
            if (!host.stopFlag.get()) host.log("[Decloak] ${ap.bssid}: no candidate matched")
            return null
        } finally {
            if (activeMon) { try { driver?.exitActiveMonitor() } catch (_: Exception) { } }
            host.unregisterOwnMac(ourStr)
            host.releaseChannel()
        }
    }

    private fun isRevealed(host: CampaignHost, ap: AccessPoint, beforeSsid: String?): String? {
        val now = host.sink.getAp(ap.bssid) ?: ap
        val ssid = now.ssid
        return if (!ssid.isNullOrEmpty() && ssid != beforeSsid) ssid else null
    }

    private suspend fun sweepProbes(
        host: CampaignHost, ap: AccessPoint, bssid: ByteArray, ourMac: ByteArray,
        candidates: List<String>, directed: Boolean
    ): String? {
        val before = ap.ssid
        val dest = if (directed) bssid else ByteArray(6) { 0xFF.toByte() }
        val method = if (directed) "directed" else "broadcast"
        for (ssid in candidates) {
            if (host.stopFlag.get()) return null
            if (isRevealed(host, ap, before) != null) break
            host.sendFrame(ApFrames.probeReq(dest, ourMac, ssid, ap.channel))
            val hit = waitFor(host, PROBE_RESPONSE_WAIT_MS) { isRevealed(host, ap, before) != null }
            if (hit) {
                val revealed = isRevealed(host, ap, before) ?: ssid
                host.sink.decloakPublic(ap, revealed, "probe", revealed.toByteArray(Charsets.UTF_8), null)
                host.log("[Decloak] $method probe hit on \"$ssid\" → \"$revealed\"")
                return revealed
            }
        }
        return null
    }

    private suspend fun assocSweep(
        host: CampaignHost, ap: AccessPoint, bssid: ByteArray, ourMac: ByteArray,
        candidates: List<String>
    ): String? {
        val before = ap.ssid
        var authStatus: Int? = null
        var assocStatus: Int? = null
        var deauthed = false
        val sub = host.addFrameObserver { pkt ->
            val raw = pkt.raw
            if (raw.size < 24) return@addFrameObserver
            if (!raw.copyOfRange(4, 10).contentEquals(ourMac) || !raw.copyOfRange(10, 16).contentEquals(bssid)) return@addFrameObserver
            when (pkt) {
                is AuthPacket -> authStatus = pkt.status
                is AssocRespPacket -> assocStatus = pkt.status
                is DeauthPacket -> deauthed = true
                else -> {}
            }
        }
        suspend fun authenticate(): Boolean {
            authStatus = null
            host.sendFrame(authReq(bssid, ourMac))
            val deadline = System.currentTimeMillis() + AUTH_TIMEOUT_MS
            while (System.currentTimeMillis() < deadline && authStatus == null && !host.stopFlag.get()) delay(10)
            val st = authStatus
            if (st == null) { host.log("[Decloak] No Auth response from ${ap.bssid}"); return false }
            if (st != 0) { host.log("[Decloak] Auth refused (status $st: ${statusDescription(st)})"); return false }
            return true
        }
        suspend fun associateAs(ssid: ByteArray): Int? {
            assocStatus = null; deauthed = false
            val frame = assocReq(bssid, ourMac, ssid, ap.rsnIe ?: ByteArray(0), ap.channel, null, ap.lastBeaconFrame)
            val deadline = System.currentTimeMillis() + ASSOC_TIMEOUT_MS
            var nextSend = 0L
            while (System.currentTimeMillis() < deadline && assocStatus == null && !deauthed && !host.stopFlag.get()) {
                if (System.currentTimeMillis() >= nextSend) {
                    host.sendFrame(frame); nextSend = System.currentTimeMillis() + 250
                }
                delay(10)
            }
            return assocStatus
        }
        try {
            if (!authenticate()) return null
            host.log("[Decloak] associating through ${candidates.size} candidate(s)")
            val invented = "%016x".format(java.util.Random().nextLong())
            val inventedStatus = associateAs(invented.toByteArray(Charsets.UTF_8))
            if (inventedStatus == 0) {
                host.log("[Decloak] AP accepts any SSID; association proves nothing")
                return null
            }
            for (ssid in candidates) {
                if (host.stopFlag.get()) return null
                if (deauthed) {
                    host.log("[Decloak] Deauthenticated mid-sweep")
                    return null
                }
                if (authStatus != 0) {
                    if (!authenticate()) return null
                }
                val bytes = ssid.toByteArray(Charsets.UTF_8)
                val st = associateAs(bytes)
                if (st == 0) {
                    host.sink.decloakPublic(ap, ssid, "assoc", bytes, null)
                    host.log("[Decloak] assoc accepted \"$ssid\"")
                    return ssid
                }
            }
            return isRevealed(host, ap, before)
        } finally { sub.close() }
    }

    fun start(host: CampaignHost, ap: AccessPoint): Job =
        host.scope.launch {
            try { run(host, ap) } catch (e: CancellationException) { throw e }
            catch (e: Exception) { host.log("[Decloak] error: ${e.message}") }
        }
}

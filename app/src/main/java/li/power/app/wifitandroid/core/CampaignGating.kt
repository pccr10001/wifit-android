package li.power.app.wifitandroid.core

import li.power.app.wifitandroid.dot11.AKM_FT_PSK
import li.power.app.wifitandroid.dot11.AKM_PSK
import li.power.app.wifitandroid.dot11.AKM_PSK_SHA256
import li.power.app.wifitandroid.dot11.SAE_AKM_SUITES
import li.power.app.wifitandroid.model.AccessPoint
import li.power.app.wifitandroid.model.EncryptionType

data class Gate(val ok: Boolean, val reason: String? = null)

object CampaignGating {
    // hcxdumptool's active association for PMKID supports PSK (preferred) and
    // PSK-SHA256; FT-PSK PMKID needs M2 + FT identifiers and is passive-only.
    val PMKID_AKMS = listOf(AKM_PSK, AKM_PSK_SHA256)
    val PMKID_AKM_SET = setOf(AKM_PSK, AKM_PSK_SHA256)

    fun pmkid(ap: AccessPoint): Gate {
        if (ap.isHidden) return Gate(false, "hidden SSID: can't associate")
        if (ap.pmfRequired && ap.pmfCapable) return Gate(false, "PMF required: AP won't engage")
        if (ap.pmfRequired && !ap.pmfCapable) return Gate(false, "invalid PMF posture (MFPR without MFPC)")
        if (ap.akmSuites.isEmpty()) return Gate(false, "encryption not confirmed yet (no beacon RSN)")
        if (ap.akmSuites.none { it in PMKID_AKM_SET }) return Gate(false, "AP offers no harvestable PSK AKM (${ap.akmSuites})")
        return Gate(true)
    }

    fun sae(ap: AccessPoint): Gate {
        if (ap.isHidden) return Gate(false, "hidden SSID: the PWE is salted with it")
        val hasSae = ap.wpa3 || ap.akmSuites.any { it in SAE_AKM_SUITES }
        if (!hasSae) return Gate(false, "AP is not advertising WPA3/SAE")
        return Gate(true)
    }

    fun autoDeauth(ap: AccessPoint): Gate {
        if (ap.pmfRequired && ap.lastBeaconFrame == null) return Gate(false, "PMF required: CSA needs a captured beacon")
        return Gate(true)
    }

    fun deauthAll(ap: AccessPoint): Gate = Gate(true)

    fun wep(ap: AccessPoint): Gate {
        val enc = EncryptionType.fromAp(ap)
        if (enc != EncryptionType.WEP && !ap.encryption.equals("WEP", ignoreCase = true) && !ap.encryption.uppercase().startsWith("WEP"))
            return Gate(false, "AP is not WEP (${ap.encryption})")
        return Gate(true)
    }

    fun wps(ap: AccessPoint): Gate {
        if (!ap.wps) return Gate(false, "AP is not advertising WPS")
        return Gate(true)
    }

    fun decloak(ap: AccessPoint): Gate {
        if (!ap.isHidden) return Gate(false, "SSID already known: ${ap.ssid}")
        return Gate(true)
    }

    fun evilTwin(ap: AccessPoint): Gate {
        if (ap.isHidden) return Gate(false, "hidden SSID: need a known SSID to clone")
        val ssid = ap.ssidBytes ?: ap.ssid?.toByteArray(Charsets.UTF_8)
        if (ssid == null || ssid.isEmpty()) return Gate(false, "SSID unknown")
        if (ap.lastBeaconFrame == null || ap.lastBeaconFrame!!.size < 36) return Gate(false, "no captured beacon to clone")
        val enc = ap.encryption.uppercase()
        if (enc == "OPEN" || enc.startsWith("WEP")) return Gate(false, "AP is not WPA/WPA3 (${ap.encryption})")
        if (ap.akmSuites.isEmpty() && !ap.wpa3) return Gate(false, "encryption not confirmed yet (no beacon RSN)")
        return Gate(true)
    }
}

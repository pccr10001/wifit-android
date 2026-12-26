package li.power.app.wifitandroid.core

import li.power.app.wifitandroid.persist.VaultCaptureItem
import li.power.app.wifitandroid.persist.VaultCredentialItem

data class VaultUiState(
    val captures: List<VaultCaptureItem> = emptyList(),
    val credentials: List<VaultCredentialItem> = emptyList(),
    val manualCredentials: List<VaultCredentialItem> = emptyList(),
    val jobRunning: Boolean = false,
    val jobName: String? = null,
    val jobStatus: String = "",
    val progressTried: Long = 0,
    val progressTotal: Long = 0,
    val keys: List<String> = emptyList()
)

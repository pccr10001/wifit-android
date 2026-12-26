package li.power.app.wifitandroid.core

data class EngineSettings(
    val dwellMs: Long = 280L,
    val dfsEnabled: Boolean = false,
    val paused: Boolean = false,
    val hideSilenced: Boolean = false,
    val disabledChannels: Set<Int> = emptySet(),
    val nicknames: Map<String, String> = emptyMap(),
    val silenced: Set<String> = emptySet(),
    val filterText: String = "",
    val filterEncryption: String = "ALL",
    val filterBand: String = "ALL",
    val filterChannels: Set<Int> = emptySet(),
    val filterChannel: Int? = null,
    val filterMinSignal: Int? = null,
    val sortBy: String = "CHANNEL",
    val ascending: Boolean = true,
    val preferredVidPid: String? = null,
    val txDeviceKey: String? = null,
    val autoCrackEnabled: Boolean = false,
    val autoCrackDefaults: Boolean = true,
    val autoCrackSsidVariants: Boolean = true,
    val autoCrackWordlists: List<String> = emptyList(),
    val hashcatPath: String = "",
    val hashcatArgs: String = "",
    val hashcatWordlists: List<String> = emptyList()
)

object RecoveryBackoff {
    const val MAX_ATTEMPTS = 8
    private val DELAYS = longArrayOf(1_000, 2_000, 4_000, 8_000, 16_000, 30_000, 30_000, 30_000)

    fun delayForAttempt(attempt: Int): Long = DELAYS[attempt.coerceIn(0, DELAYS.size - 1)]

    fun isExhausted(attempt: Int): Boolean = attempt >= MAX_ATTEMPTS
}

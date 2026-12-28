package li.power.app.wifitandroid.chips.rtl8192cu

/** Minimal logger: android.util.Log on device, JVM stdout under unit tests. */
internal object Rtl8192cuLog {
    private const val TAG = "Rtl8192cu"
    private fun emit(priority: Int, msg: String) {
        try {
            android.util.Log.println(priority, TAG, msg)
        } catch (_: Throwable) {
            println("$TAG: $msg")
        }
    }
    fun d(msg: String) { emit(3, msg) }
    fun i(msg: String) { emit(4, msg) }
    fun w(msg: String) { emit(5, msg) }
    fun e(msg: String) { emit(6, msg) }
}

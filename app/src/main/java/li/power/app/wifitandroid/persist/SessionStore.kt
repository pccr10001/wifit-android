package li.power.app.wifitandroid.persist

import android.content.Context
import java.io.File

class SessionStore(context: Context) {
    private val file = File(context.filesDir, "session.state")
    private val tmp = File(context.filesDir, "session.state.tmp")

    fun load(): SessionState? {
        return try {
            if (!file.isFile) null else SessionStateCodec.decode(file.readText(Charsets.UTF_8))
        } catch (_: Exception) { null }
    }

    fun save(state: SessionState) {
        try {
            tmp.writeText(SessionStateCodec.encode(state), Charsets.UTF_8)
            if (!tmp.renameTo(file)) {
                file.writeText(SessionStateCodec.encode(state), Charsets.UTF_8)
                tmp.delete()
            }
        } catch (_: Exception) { }
    }
}

package li.power.app.wifitandroid

import android.app.Application
import li.power.app.wifitandroid.id.OuiDb
import li.power.app.wifitandroid.core.WifiEngine

class WifiApplication : Application() {
    val engine: WifiEngine by lazy { WifiEngine(this) }

    override fun onCreate() {
        super.onCreate()
        OuiDb.init(this)
    }
}

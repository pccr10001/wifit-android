package li.power.app.wifitandroid

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import li.power.app.wifitandroid.ui.WifiApp
import li.power.app.wifitandroid.ui.WifiTheme
import li.power.app.wifitandroid.ui.WifiViewModel

class MainActivity : ComponentActivity() {
    private val vm: WifiViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            try { requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 4101) } catch (_: Exception) { }
        }
        setContent {
            WifiTheme { WifiApp(vm) }
        }
    }

    override fun onResume() {
        super.onResume()
        vm.onHostResume()
    }
}

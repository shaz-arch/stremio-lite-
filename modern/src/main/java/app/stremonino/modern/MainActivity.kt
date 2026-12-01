package app.stremonino.modern

import android.app.UiModeManager
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        ModernPlatform.install(this)
        Setup.init(this)
        SearchModel.init(this)
        // Waiting is checked in the background on a phone; a notification opens Ready.
        WaitingCheck.schedule(this)
        openFrom(intent)
        // VLC reports back here when it closes: where it got to, so the play is filed.
        Playback.launcher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r -> Playback.returned(r.data) }
        val tv = isTv()
        setContent {
            StremoninoTheme {
                var signedIn by remember { mutableStateOf(Account.authKey != null) }
                Box(Modifier.fillMaxSize().background(Ink.ground)) {
                    if (!signedIn) {
                        SignInScreen(tv) { signedIn = true }
                    } else {
                        Shell(tv) {
                            Account.signOut()
                            HomeModel.forget()
                            signedIn = false
                        }
                        UpNextBar(tv)
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (Account.authKey != null) Library.pull()
        Updates.check()
    }

    /** A TV (Fire TV, Android TV) gets the remote-first layout; anything else the phone one. */
    private fun isTv(): Boolean {
        val ui = getSystemService(UI_MODE_SERVICE) as? UiModeManager
        return ui?.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION ||
            packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (Updates.status(this, intent)) return
        openFrom(intent)
    }

    private fun openFrom(i: Intent?) {
        if (i?.getBooleanExtra(WaitingCheck.OPEN_READY, false) == true) { QueueNav.folder = WFolder.READY; i.removeExtra(WaitingCheck.OPEN_READY) }
    }
}

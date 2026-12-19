package pl.mat.swiatlo.tile

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import pl.mat.swiatlo.SwiatloApp

/** Po restarcie telefonu przywraca powiadomienie na ekranie blokady (jeśli jest włączone). */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val app = context.applicationContext as SwiatloApp
        val pending = goAsync()
        CoroutineScope(Dispatchers.Main).launch {
            try {
                if (app.store.current().lockControls) LockControlService.start(app)
            } finally {
                pending.finish()
            }
        }
    }
}

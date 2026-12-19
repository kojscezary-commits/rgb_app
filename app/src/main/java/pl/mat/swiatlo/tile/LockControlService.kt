package pl.mat.swiatlo.tile

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.media.app.NotificationCompat.MediaStyle
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import pl.mat.swiatlo.R
import pl.mat.swiatlo.SwiatloApp
import pl.mat.swiatlo.data.RoomState
import pl.mat.swiatlo.data.Scene
import pl.mat.swiatlo.ui.MainActivity

/**
 * Stałe powiadomienie „Światło” widoczne na ekranie blokady (jak w Apka.nowa):
 * - przycisk „Wł./Wył.” w zwiniętym widoku przełącza całość,
 * - po rozwinięciu dochodzą przyciski pierwszych 4 scen.
 * Działa bez odblokowania telefonu.
 */
class LockControlService : Service() {
    private val app get() = application as SwiatloApp
    private var status: String = "Łączenie…"
    private var lastRoom: RoomState? = null
    private var watchJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createChannel(this)
        ServiceCompat.startForeground(
            this,
            NOTIF_ID,
            build(app.repo.scenes.value),
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            } else 0,
        )
        // Odświeżaj powiadomienie, gdy aplikacja zna nowy stan albo zmienią się sceny.
        watchJob = app.appScope.launch {
            app.repo.room.combine(app.repo.scenes) { r, s -> r to s }.collect { (room, scenes) ->
                lastRoom = room
                status = describe(room)
                notifyNow(scenes)
            }
        }
        refresh()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_TOGGLE -> {
                status = "Przełączam…"
                notifyNow(app.repo.scenes.value)
                app.appScope.launch {
                    val on = app.repo.toggleAllOneShot()
                    status = when (on) {
                        null -> "Brak połączenia z W0"
                        true -> "Włączone"
                        false -> "Wyłączone"
                    }
                    notifyNow(app.repo.scenes.value)
                }
            }
            ACTION_SCENE -> {
                val id = intent.getStringExtra(EXTRA_SCENE)
                val scene = app.repo.scenes.value.firstOrNull { it.id == id }
                if (scene != null) {
                    status = "Scena: ${scene.name}…"
                    notifyNow(app.repo.scenes.value)
                    app.appScope.launch {
                        status = if (app.repo.applySceneOneShot(scene)) "Scena: ${scene.name}" else "Brak połączenia z W0"
                        notifyNow(app.repo.scenes.value)
                    }
                }
            }
            ACTION_STOP -> {
                app.appScope.launch { app.store.update { it.copy(lockControls = false) } }
                stopSelf()
            }
            else -> refresh()
        }
        return START_STICKY
    }

    override fun onDestroy() {
        watchJob?.cancel()
        super.onDestroy()
    }

    private fun refresh() {
        app.appScope.launch {
            val room = app.repo.refreshOneShot()
            status = if (room == null) "Brak połączenia z W0" else describe(room)
            notifyNow(app.repo.scenes.value)
        }
    }

    private fun describe(room: RoomState) =
        if (room.anyOn) "Świeci ${room.onCount} z 3 stref" else "Wyłączone"

    private fun notifyNow(scenes: List<Scene>) {
        val nm = getSystemService(NotificationManager::class.java) ?: return
        nm.notify(NOTIF_ID, build(scenes))
    }

    private fun build(scenes: List<Scene>): android.app.Notification {
        val open = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val toggle = servicePi(1, Intent(this, LockControlService::class.java).setAction(ACTION_TOGGLE))
        val toggleLabel = when (lastRoom?.anyOn) {
            true -> "Wyłącz"
            false -> "Włącz"
            null -> "Wł./Wył."
        }
        val b = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_tile)
            .setContentTitle("Światło")
            .setContentText(status)
            .setContentIntent(open)
            .setOngoing(true)
            .setSilent(true)
            .setShowWhen(false)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .addAction(R.drawable.ic_power, toggleLabel, toggle)
        scenes.take(MAX_SCENES).forEachIndexed { i, sc ->
            val pi = servicePi(
                10 + i,
                Intent(this, LockControlService::class.java).setAction(ACTION_SCENE).putExtra(EXTRA_SCENE, sc.id),
            )
            b.addAction(R.drawable.ic_scene, sc.name, pi)
        }
        b.setStyle(MediaStyle().setShowActionsInCompactView(0))
        return b.build()
    }

    private fun servicePi(code: Int, intent: Intent) =
        PendingIntent.getService(this, code, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    companion object {
        private const val CHANNEL_ID = "lock_controls"
        private const val NOTIF_ID = 1
        private const val MAX_SCENES = 4
        const val ACTION_TOGGLE = "pl.mat.swiatlo.TOGGLE"
        const val ACTION_SCENE = "pl.mat.swiatlo.SCENE"
        const val ACTION_REFRESH = "pl.mat.swiatlo.REFRESH"
        const val ACTION_STOP = "pl.mat.swiatlo.STOP"
        const val EXTRA_SCENE = "scene"

        fun canNotify(context: Context) =
            Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED

        fun start(context: Context) {
            if (!canNotify(context)) return
            val i = Intent(context, LockControlService::class.java).setAction(ACTION_REFRESH)
            runCatching { ContextCompat.startForegroundService(context, i) }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, LockControlService::class.java))
        }

        private fun createChannel(context: Context) {
            val ch = NotificationChannel(CHANNEL_ID, "Sterowanie światłem", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Przyciski Wł./Wył. i scen na ekranie blokady"
                setShowBadge(false)
                lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
            }
            context.getSystemService(NotificationManager::class.java)?.createNotificationChannel(ch)
        }
    }
}

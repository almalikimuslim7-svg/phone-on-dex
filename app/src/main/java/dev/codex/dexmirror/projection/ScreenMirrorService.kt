package dev.codex.dexmirror.projection

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Binder
import android.os.Build
import android.os.IBinder
import android.view.Surface
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import androidx.core.app.NotificationCompat
import dev.codex.dexmirror.R

class ScreenMirrorService : Service() {
    private val binder = LocalBinder()
    private var projection: MediaProjection? = null
    private var display: VirtualDisplay? = null
    private var surface: Surface? = null
    private var width = 1080
    private var height = 2400
    private var density = 1

    inner class LocalBinder : Binder() {
        fun service(): ScreenMirrorService = this@ScreenMirrorService
    }

    override fun onCreate() {
        super.onCreate()
        createChannel()
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .setContentTitle("DeX Mirror")
            .setContentText("Mirroring the phone screen")
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        val resultCode = intent?.getIntExtra(EXTRA_RESULT_CODE, 0) ?: 0
        val data = intent?.getParcelableExtra<Intent>(EXTRA_RESULT_DATA)
        width = intent?.getIntExtra(EXTRA_WIDTH, width) ?: width
        height = intent?.getIntExtra(EXTRA_HEIGHT, height) ?: height
        density = intent?.getIntExtra(EXTRA_DENSITY, density) ?: density
        if (projection == null && data != null) {
            val manager = getSystemService(MediaProjectionManager::class.java)
            projection = manager.getMediaProjection(resultCode, data)
            projection?.registerCallback(object : MediaProjection.Callback() {
                override fun onStop() = stopSelf()
            }, mainLooper)
            createVirtualDisplayIfPossible()
        }
        return START_NOT_STICKY
    }

    fun setSurface(newSurface: Surface?, newWidth: Int, newHeight: Int, newDensity: Int) {
        if (newSurface == null) return
        val oldSurface = surface
        surface = newSurface
        width = newWidth.coerceAtLeast(1)
        height = newHeight.coerceAtLeast(1)
        density = newDensity.coerceAtLeast(1)
        display?.release()
        display = null
        if (oldSurface != null && oldSurface !== newSurface) oldSurface.release()
        createVirtualDisplayIfPossible()
    }

    private fun createVirtualDisplayIfPossible() {
        val currentProjection = projection ?: return
        val currentSurface = surface ?: return
        display = currentProjection.createVirtualDisplay(
            "DexMirror",
            width,
            height,
            density,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            currentSurface,
            null,
            null
        )
    }

    override fun onDestroy() {
        display?.release()
        projection?.stop()
        surface?.release()
        display = null
        projection = null
        surface = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder = binder

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Screen mirroring", NotificationManager.IMPORTANCE_LOW)
            )
        }
    }

    companion object {
        const val ACTION_STOP = "dev.codex.dexmirror.STOP"
        const val EXTRA_RESULT_CODE = "result_code"
        const val EXTRA_RESULT_DATA = "result_data"
        const val EXTRA_WIDTH = "width"
        const val EXTRA_HEIGHT = "height"
        const val EXTRA_DENSITY = "density"
        private const val CHANNEL_ID = "screen_mirror"
        private const val NOTIFICATION_ID = 1001
    }
}


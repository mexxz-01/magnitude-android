package dev.magnitude.android.server

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import dev.magnitude.android.MainActivity
import dev.magnitude.android.MagnitudeApplication
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class MagnitudeServerService : Service() {

    companion object {
        private const val CHANNEL_ID = "magnitude_api_server"
        private const val NOTIFICATION_ID = 1001
        const val ACTION_START = "dev.magnitude.android.START_SERVER"
        const val ACTION_STOP = "dev.magnitude.android.STOP_SERVER"
        const val EXTRA_PORT = "port"
        const val EXTRA_ALLOW_LAN = "allow_lan"

        private val _serverRunning = MutableStateFlow(false)
        val serverRunning: StateFlow<Boolean> = _serverRunning.asStateFlow()

        private val _serverEndpoint = MutableStateFlow("http://127.0.0.1:11434")
        val serverEndpoint: StateFlow<String> = _serverEndpoint.asStateFlow()

        fun start(context: Context, port: Int = 11434, allowLan: Boolean = false) {
            val intent = Intent(context, MagnitudeServerService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_PORT, port)
                putExtra(EXTRA_ALLOW_LAN, allowLan)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            val intent = Intent(context, MagnitudeServerService::class.java).apply {
                action = ACTION_STOP
            }
            context.startService(intent)
        }
    }

    private var httpServer: OpenAiHttpServer? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                httpServer?.stop()
                httpServer = null
                _serverRunning.value = false
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            else -> {
                val port = intent?.getIntExtra(EXTRA_PORT, 11434) ?: 11434
                val allowLan = intent?.getBooleanExtra(EXTRA_ALLOW_LAN, false) ?: false
                val bindAddr = if (allowLan) "0.0.0.0" else "127.0.0.1"
                createChannel()
                startForeground(NOTIFICATION_ID, buildNotification(port, allowLan))

                if (httpServer == null || httpServer?.isRunning == false) {
                    val app = application as MagnitudeApplication
                    httpServer = OpenAiHttpServer(
                        engine = app.engineManager,
                        port = port,
                        bindAddress = bindAddr
                    ).also { it.start() }
                }

                _serverEndpoint.value = "http://$bindAddr:$port"
                _serverRunning.value = true
                return START_STICKY
            }
        }
    }

    override fun onDestroy() {
        httpServer?.stop()
        httpServer = null
        _serverRunning.value = false
        super.onDestroy()
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java)
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Magnitude Local API Server",
                NotificationManager.IMPORTANCE_LOW
            )
            nm.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(port: Int, allowLan: Boolean): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE
        )
        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, MagnitudeServerService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_IMMUTABLE
        )
        val host = if (allowLan) "0.0.0.0" else "127.0.0.1"
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Magnitude API Server Active")
            .setContentText("OpenAI-compatible endpoint at http://$host:$port/v1")
            .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
            .setContentIntent(openIntent)
            .addAction(android.R.drawable.ic_media_pause, "Stop", stopIntent)
            .setOngoing(true)
            .build()
    }
}

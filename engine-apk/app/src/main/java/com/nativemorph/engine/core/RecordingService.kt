package com.nativemorph.engine.core

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.IBinder
import android.os.SystemClock

class RecordingService : Service() {
    companion object {
        private const val CHANNEL_ID = "nm_recording"
        private const val NOTIFICATION_ID = 4210
        const val ACTION_START = "com.nativemorph.engine.RECORD_START"
        const val ACTION_STOP = "com.nativemorph.engine.RECORD_STOP"
        const val EXTRA_RESULT_CODE = "result_code"
        const val EXTRA_RESULT_DATA = "result_data"
        const val START_TIMEOUT_MS = 12_000L

        private val lock = Object()
        private var projectionRef: android.media.projection.MediaProjection? = null

        fun launch(ctx: Context, resultCode: Int, data: Intent) {
            val svc = Intent(ctx, RecordingService::class.java)
                .setAction(ACTION_START)
                .putExtra(EXTRA_RESULT_CODE, resultCode)
                .putExtra(EXTRA_RESULT_DATA, data)
            if (Build.VERSION.SDK_INT >= 26) {
                ctx.startForegroundService(svc)
            } else {
                ctx.startService(svc)
            }
        }

        fun awaitProjection(ms: Long): android.media.projection.MediaProjection? {
            val deadline = SystemClock.elapsedRealtime() + ms
            synchronized(lock) {
                while (projectionRef == null) {
                    val left = deadline - SystemClock.elapsedRealtime()
                    if (left <= 0) break
                    (lock as Object).wait(left)
                }
                return projectionRef
            }
        }

        fun deliverProjection(p: android.media.projection.MediaProjection?) {
            synchronized(lock) {
                projectionRef = p
                (lock as Object).notifyAll()
            }
        }

        fun stopProjection() {
            synchronized(lock) {
                try {
                    projectionRef?.stop()
                } catch (e: Exception) {
                }
                projectionRef = null
            }
        }
    }

    private var started = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_START -> {
                startForegroundCompat(NOTIFICATION_ID, buildNotification())
                started = true
                val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, 0)
                val resultData = intent.getParcelableExtra<Intent>(EXTRA_RESULT_DATA)
                if (resultData == null) {
                    deliverProjection(null)
                    stopSelf()
                    return START_NOT_STICKY
                }
                try {
                    val mpm = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                    val proj = mpm.getMediaProjection(resultCode, resultData)
                    if (proj == null) {
                        deliverProjection(null)
                        stopSelf()
                        return START_NOT_STICKY
                    }
                    proj.registerCallback(object :
                        android.media.projection.MediaProjection.Callback() {
                        override fun onStop() {
                            synchronized(lock) {
                                if (projectionRef === proj) projectionRef = null
                            }
                        }
                    }, null)
                    deliverProjection(proj)
                } catch (e: Exception) {
                    deliverProjection(null)
                    stopSelf()
                }
                return START_NOT_STICKY
            }
            else -> return START_NOT_STICKY
        }
    }

    private fun buildNotification(): Notification {
        if (Build.VERSION.SDK_INT >= 26) {
            val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    "Screen recording",
                    NotificationManager.IMPORTANCE_LOW,
                ).apply {
                    setShowBadge(false)
                },
            )
        }
        val pi = PendingIntent.getService(
            this, 0,
            Intent(this, RecordingService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val builder = if (Build.VERSION.SDK_INT >= 26) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            Notification.Builder(this)
        }
        return builder
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle("NativeMorph")
            .setContentText("Recording game audio")
            .setOngoing(true)
            .setContentIntent(pi)
            .build()
    }

    override fun onDestroy() {
        if (started) {
            stopProjection()
        }
        super.onDestroy()
    }

    private fun startForegroundCompat(id: Int, notification: Notification) {
        if (Build.VERSION.SDK_INT >= 29 &&
            Build.VERSION.SDK_INT < 33
        ) {
            try {
                val method = Service::class.java.getMethod(
                    "startForeground",
                    Int::class.javaPrimitiveType,
                    Notification::class.java,
                    Int::class.javaPrimitiveType,
                )
                method.invoke(this, id, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
            } catch (e: Exception) {
                startForeground(id, notification)
            }
        } else {
            startForeground(id, notification)
        }
    }
}

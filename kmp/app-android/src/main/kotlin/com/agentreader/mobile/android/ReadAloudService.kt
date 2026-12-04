package com.agentreader.mobile.android

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import androidx.core.app.NotificationCompat
import androidx.media.app.NotificationCompat.MediaStyle
import com.agentreader.mobile.tts.ReadAloudState
import com.agentreader.mobile.tts.ReadAloudStatus

/**
 * Keeps read-aloud alive with the screen off and puts the controls where they belong.
 *
 * A foreground service is what stops Android from freezing the app while it speaks (and from
 * killing it when memory gets tight); the `MediaSessionCompat` is what makes the play/pause and
 * previous/next buttons appear on the lock screen and on headphone/Bluetooth remotes.
 */
class ReadAloudService : Service() {

    companion object {
        const val ACTION_START = "com.agentreader.mobile.READ_ALOUD_START"
        const val ACTION_STOP = "com.agentreader.mobile.READ_ALOUD_STOP"

        private const val CHANNEL_ID = "read-aloud"
        private const val NOTIFICATION_ID = 41

        fun start(context: Context) {
            val intent = Intent(context, ReadAloudService::class.java).setAction(ACTION_START)
            runCatching { context.startForegroundService(intent) }
        }

        fun stop(context: Context) {
            val intent = Intent(context, ReadAloudService::class.java).setAction(ACTION_STOP)
            runCatching { context.startService(intent) }
        }
    }

    private lateinit var session: MediaSessionCompat

    private val host: ReadAloudHost?
        get() = (application as? AgentReaderApplication)?.readAloud

    override fun onCreate() {
        super.onCreate()
        createChannel()
        session = MediaSessionCompat(this, "AgentReader").apply {
            setCallback(object : MediaSessionCompat.Callback() {
                override fun onPlay() = host?.controller?.start() ?: Unit
                override fun onPause() = host?.controller?.pause() ?: Unit
                override fun onStop() = host?.controller?.stop() ?: Unit
                override fun onSkipToNext() = host?.controller?.nextSentence() ?: Unit
                override fun onSkipToPrevious() = host?.controller?.previousSentence() ?: Unit
            })
            isActive = true
        }
        host?.controller?.onStatusChanged = { status -> publish(status) }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            host?.controller?.stop()
            stopSelfSafely()
            return START_NOT_STICKY
        }
        startInForeground(host?.controller?.status ?: ReadAloudStatus())
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        host?.controller?.onStatusChanged = null
        session.isActive = false
        session.release()
        super.onDestroy()
    }

    /** Called from the activity when reading stops, so the notification disappears with it. */
    fun stopSelfSafely() {
        session.isActive = false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } else {
            @Suppress("DEPRECATION")
            stopForeground(true)
        }
        stopSelf()
    }

    private fun createChannel() {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "朗读",
            // Low: the controls matter, a sound for every sentence does not.
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "正在朗读的书与播放控制"
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    private fun startInForeground(status: ReadAloudStatus) {
        val notification = buildNotification(status)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
        publishSessionState(status)
    }

    private fun publish(status: ReadAloudStatus) {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        if (status.state == ReadAloudState.Idle && status.error == null) {
            stopSelfSafely()
            return
        }
        manager.notify(NOTIFICATION_ID, buildNotification(status))
        publishSessionState(status)
    }

    private fun publishSessionState(status: ReadAloudStatus) {
        val playing = status.state == ReadAloudState.Speaking
        val actions = PlaybackStateCompat.ACTION_PLAY or
            PlaybackStateCompat.ACTION_PAUSE or
            PlaybackStateCompat.ACTION_STOP or
            PlaybackStateCompat.ACTION_SKIP_TO_NEXT or
            PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS or
            PlaybackStateCompat.ACTION_PLAY_PAUSE

        session.setMetadata(
            MediaMetadataCompat.Builder()
                .putString(MediaMetadataCompat.METADATA_KEY_TITLE, status.text.take(80))
                .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, "朗读 ${status.index + 1}/${status.total}")
                .build(),
        )
        session.setPlaybackState(
            PlaybackStateCompat.Builder()
                .setActions(actions)
                .setState(
                    if (playing) PlaybackStateCompat.STATE_PLAYING else PlaybackStateCompat.STATE_PAUSED,
                    PlaybackStateCompat.PLAYBACK_POSITION_UNKNOWN,
                    if (playing) 1f else 0f,
                )
                .build(),
        )
    }

    private fun buildNotification(status: ReadAloudStatus): Notification {
        val open = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val playing = status.state == ReadAloudState.Speaking

        // The actions drive the service itself: the activity may be gone, the host is not.
        val toggle = PendingIntent.getBroadcast(
            this, 1, Intent(this, ReadAloudActionReceiver::class.java).setAction(
                if (playing) ReadAloudActionReceiver.ACTION_PAUSE else ReadAloudActionReceiver.ACTION_RESUME,
            ),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val previous = PendingIntent.getBroadcast(
            this, 2, Intent(this, ReadAloudActionReceiver::class.java).setAction(ReadAloudActionReceiver.ACTION_PREVIOUS),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val next = PendingIntent.getBroadcast(
            this, 3, Intent(this, ReadAloudActionReceiver::class.java).setAction(ReadAloudActionReceiver.ACTION_NEXT),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val close = PendingIntent.getBroadcast(
            this, 4, Intent(this, ReadAloudActionReceiver::class.java).setAction(ReadAloudActionReceiver.ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        val title = status.text.ifBlank { "朗读" }
        val subtitle = when (status.state) {
            ReadAloudState.Speaking -> "朗读中 ${status.index + 1}/${status.total}"
            ReadAloudState.Paused -> "已暂停 ${status.index + 1}/${status.total}"
            ReadAloudState.Idle -> status.error ?: "朗读"
        }

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle(title)
            .setContentText(subtitle)
            .setStyle(
                MediaStyle()
                    .setMediaSession(session.sessionToken)
                    .setShowActionsInCompactView(0, 1, 2),
            )
            .setContentIntent(open)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(playing)
            .setOnlyAlertOnce(true)
            .addAction(
                android.R.drawable.ic_media_previous, "上一句", previous,
            )
            .addAction(
                if (playing) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play,
                if (playing) "暂停" else "继续",
                toggle,
            )
            .addAction(android.R.drawable.ic_media_next, "下一句", next)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "停止", close)
            .build()
    }
}

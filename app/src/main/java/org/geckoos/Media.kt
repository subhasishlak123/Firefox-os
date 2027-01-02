package org.geckoos

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper

private const val CHANNEL = "media"
private const val PLAY = "play"
private const val PAUSE = "pause"
private const val STOP = "stop"

/** What is playing now, shared between the browser and the notification. */
object Media {
    var web: org.mozilla.geckoview.MediaSession? = null
    var owner: Any? = null
    var title = ""
    var artist = ""
    var playing = false
    var service: MediaService? = null
    var sleep: (() -> Unit)? = null
    private val handler = Handler(Looper.getMainLooper())
    private val idle = Runnable {
        web = null
        owner = null
        service?.finish()
        sleep?.invoke()
    }

    /** Five minutes without sound ends the background service. */
    private fun rest() {
        handler.removeCallbacks(idle)
        if (!playing) handler.postDelayed(idle, 5 * 60_000L)
    }

    fun refresh(context: Context) {
        rest()
        val running = service
        if (running != null) running.render()
        else if (web != null && playing) runCatching {
            context.startForegroundService(Intent(context, MediaService::class.java))
        }
    }

    fun stop() {
        web = null
        owner = null
        title = ""
        artist = ""
        playing = false
        service?.finish()
        rest()
    }
}

/** Keeps audio alive in the background and shows the media notification. */
class MediaService : Service() {
    private lateinit var session: MediaSession

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "Media playback", NotificationManager.IMPORTANCE_LOW))
        session = MediaSession(this, "browser").apply {
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() { Media.web?.play() }
                override fun onPause() { Media.web?.pause() }
                override fun onStop() = stopPlayback()
            })
            isActive = true
        }
        Media.service = this
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        render() // Android requires the notification right after starting
        when (intent?.action) {
            PLAY -> Media.web?.play()
            PAUSE -> Media.web?.pause()
            STOP -> stopPlayback()
        }
        if (Media.web == null) finish()
        return START_NOT_STICKY
    }

    private fun stopPlayback() {
        Media.web?.stop()
        Media.stop()
        finish()
    }

    private fun command(action: String) = PendingIntent.getService(this, action.hashCode(),
        Intent(this, MediaService::class.java).setAction(action), PendingIntent.FLAG_IMMUTABLE)

    private fun button(icon: Int, name: String, action: String) = Notification.Action.Builder(
        Icon.createWithResource(this, icon), name, command(action)).build()

    fun render() {
        val title = Media.title.ifEmpty { "Playing in browser" }
        session.setMetadata(MediaMetadata.Builder()
            .putString(MediaMetadata.METADATA_KEY_TITLE, title)
            .putString(MediaMetadata.METADATA_KEY_ARTIST, Media.artist)
            .build())
        session.setPlaybackState(PlaybackState.Builder()
            .setActions(PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or
                PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_STOP)
            .setState(if (Media.playing) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED,
                PlaybackState.PLAYBACK_POSITION_UNKNOWN, 1f)
            .build())
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE)
        val notification = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_play)
            .setContentTitle(title)
            .setContentText(Media.artist)
            .setContentIntent(open)
            .setOngoing(Media.playing)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .addAction(if (Media.playing) button(R.drawable.ic_pause, "Pause", PAUSE)
                       else button(R.drawable.ic_play, "Play", PLAY))
            .addAction(button(R.drawable.ic_close, "Stop", STOP))
            .setStyle(Notification.MediaStyle().setMediaSession(session.sessionToken)
                .setShowActionsInCompactView(0, 1))
            .build()
        runCatching {
            if (Build.VERSION.SDK_INT >= 29) startForeground(1, notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
            else startForeground(1, notification)
        }
    }

    fun finish() {
        if (Media.service === this) Media.service = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        stopPlayback()
    }

    override fun onDestroy() {
        if (Media.service === this) Media.service = null
        session.release()
        super.onDestroy()
    }
}

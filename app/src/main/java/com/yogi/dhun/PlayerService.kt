package com.yogi.dhun

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.MediaPlayer
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.content.ContextCompat
import java.util.Random

/** Plays the queue in the background, with lock screen / notification / headset controls. */
class PlayerService : Service() {

    companion object {
        const val A_PLAY = "play"       // arg = index in Now.queue
        const val A_TOGGLE = "toggle"
        const val A_NEXT = "next"
        const val A_PREV = "prev"
        const val A_SLEEP = "sleep"     // arg = minutes, 0 = off
        const val A_STOP = "stop"

        var me: PlayerService? = null

        fun send(ctx: Context, action: String, arg: Int = 0) {
            val i = Intent(ctx, PlayerService::class.java).setAction(action).putExtra("arg", arg)
            try {
                if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i) else ctx.startService(i)
            } catch (_: Exception) {
            }
        }
    }

    private var mp: MediaPlayer? = null
    private var prepared = false
    private var resumeOnFocus = false
    private var errors = 0
    private var noisyOn = false
    private val h = Handler(Looper.getMainLooper())
    private val rnd = Random()
    private lateinit var am: AudioManager
    private lateinit var nm: NotificationManager
    private lateinit var session: MediaSession

    private val noisy = object : BroadcastReceiver() {
        // headphones pulled out: do not blast the room
        override fun onReceive(c: Context?, i: Intent?) { pause() }
    }

    private val focus = AudioManager.OnAudioFocusChangeListener { f ->
        when (f) {
            AudioManager.AUDIOFOCUS_LOSS -> pause()
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> if (Now.playing) { pause(); resumeOnFocus = true }   // a phone call
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> try { mp?.setVolume(0.3f, 0.3f) } catch (_: Exception) {}
            AudioManager.AUDIOFOCUS_GAIN -> {
                try { mp?.setVolume(1f, 1f) } catch (_: Exception) {}
                if (resumeOnFocus) { resumeOnFocus = false; play() }
            }
        }
    }

    private val sleepRun = Runnable { Now.sleepAt = 0L; pause() }

    override fun onBind(intent: Intent?): IBinder? = null

    @Suppress("DEPRECATION")
    override fun onCreate() {
        super.onCreate()
        me = this
        Store.init(this)
        am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel("play") == null) {
            nm.createNotificationChannel(NotificationChannel("play", "Now playing", NotificationManager.IMPORTANCE_LOW).apply {
                setShowBadge(false)
            })
        }
        session = MediaSession(this, "YogiDhun")
        session.setFlags(MediaSession.FLAG_HANDLES_MEDIA_BUTTONS or MediaSession.FLAG_HANDLES_TRANSPORT_CONTROLS)
        session.setCallback(object : MediaSession.Callback() {
            override fun onPlay() { play() }
            override fun onPause() { pause() }
            override fun onStop() { pause() }
            override fun onSkipToNext() { next(true) }
            override fun onSkipToPrevious() { prev() }
            override fun onSeekTo(pos: Long) { seek(pos.toInt()) }
        })
        try { session.isActive = true } catch (_: Exception) {}
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        fg()   // must come first: the system expects it within seconds of startForegroundService
        val arg = intent?.getIntExtra("arg", 0) ?: 0
        when (intent?.action) {
            A_PLAY -> if (arg in Now.queue.indices) { Now.index = arg; load(0, true) }
            A_TOGGLE -> if (Now.playing) pause() else play()
            A_NEXT -> next(true)
            A_PREV -> prev()
            A_SLEEP -> setSleep(arg)
            A_STOP -> { pause(); unFg(true); stopSelf(); return START_NOT_STICKY }
        }
        if (!Now.playing) unFg(false)
        return START_NOT_STICKY
    }

    // ---------- playback ----------

    /** After the app was closed, bring back the whole library and the last song. */
    private fun ensureQueue() {
        if (Now.queue.isNotEmpty()) return
        val all = if (Library.songs.isNotEmpty()) Library.songs else Library.load(this)
        Now.queue = all
        val last = Store.long("lastId", -1L)
        Now.index = all.indexOfFirst { it.id == last }.coerceAtLeast(0)
    }

    private fun gainFocus(): Boolean {
        @Suppress("DEPRECATION")
        val r = am.requestAudioFocus(focus, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN)
        return r == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
    }

    fun play() {
        ensureQueue()
        val s = Now.cur() ?: return
        val p = mp
        if (p != null && prepared) {
            if (!gainFocus()) return
            try { p.start() } catch (_: Exception) {}
            Now.playing = true
            changed()
        } else {
            // continue where the listener stopped last time
            val at = if (Store.long("lastId", -1L) == s.id) Store.int("lastPos", 0) else 0
            load(at, true)
        }
    }

    fun pause() {
        resumeOnFocus = false
        try { if (prepared && mp?.isPlaying == true) mp?.pause() } catch (_: Exception) {}
        Now.playing = false
        savePos()
        @Suppress("DEPRECATION")
        am.abandonAudioFocus(focus)
        changed()
    }

    private fun load(seekTo: Int, autoplay: Boolean) {
        val s = Now.cur() ?: return
        release()
        Now.playing = autoplay
        Store.setLong("lastId", s.id)
        Store.setInt("lastPos", seekTo)
        val p = MediaPlayer()
        mp = p
        try {
            p.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            p.setWakeMode(applicationContext, PowerManager.PARTIAL_WAKE_LOCK)
            p.setDataSource(applicationContext, s.uri)
            p.setOnPreparedListener { x ->
                if (mp === x) {
                    prepared = true
                    errors = 0
                    try {
                        if (seekTo > 0 && seekTo < x.duration - 3000) x.seekTo(seekTo)
                        if (Now.playing && gainFocus()) x.start() else Now.playing = false
                    } catch (_: Exception) {
                        Now.playing = false
                    }
                    changed()
                }
            }
            p.setOnCompletionListener { x -> if (mp === x) next(false) }
            p.setOnErrorListener { x, _, _ -> if (mp === x) failed(); true }
            p.prepareAsync()
        } catch (_: Exception) {
            failed()
            return
        }
        changed()
    }

    /** A file that cannot be played (deleted, broken): skip it, but never loop forever. */
    private fun failed() {
        release()
        errors++
        if (errors >= minOf(Now.queue.size, 5)) {
            errors = 0
            Now.playing = false
            changed()
        } else {
            h.post { next(true) }
        }
    }

    /** user = pressed Next; false = the song ended by itself */
    fun next(user: Boolean) {
        ensureQueue()
        val n = Now.queue.size
        if (n == 0) return
        val rep = Store.int("repeat", 1)   // 0 off, 1 all, 2 one
        if (!user && rep == 2) { load(0, true); return }
        if (Store.bool("shuffle", false) && n > 1) {
            var j: Int
            do { j = rnd.nextInt(n) } while (j == Now.index)
            Now.index = j
        } else if (Now.index + 1 < n) {
            Now.index++
        } else if (user || rep == 1) {
            Now.index = 0
        } else {
            // end of the list and repeat is off: stop on the first song
            Now.index = 0
            load(0, false)
            return
        }
        load(0, true)
    }

    fun prev() {
        ensureQueue()
        val n = Now.queue.size
        if (n == 0) return
        if (pos() > 3000) { seek(0); return }
        Now.index = if (Now.index > 0) Now.index - 1 else n - 1
        load(0, true)
    }

    fun seek(ms: Int) {
        try { if (prepared) mp?.seekTo(ms) } catch (_: Exception) {}
        updateSession()
    }

    fun pos(): Int = try { if (prepared) mp?.currentPosition ?: 0 else 0 } catch (_: Exception) { 0 }

    fun dur(): Int {
        val d = try { if (prepared) mp?.duration ?: 0 else 0 } catch (_: Exception) { 0 }
        return if (d > 0) d else (Now.cur()?.dur ?: 0L).toInt()
    }

    private fun setSleep(min: Int) {
        h.removeCallbacks(sleepRun)
        if (min > 0) {
            Now.sleepAt = System.currentTimeMillis() + min * 60000L
            h.postDelayed(sleepRun, min * 60000L)
        } else {
            Now.sleepAt = 0L
        }
    }

    private fun savePos() {
        val s = Now.cur() ?: return
        if (prepared) {
            Store.setLong("lastId", s.id)
            Store.setInt("lastPos", pos())
        }
    }

    private fun release() {
        prepared = false
        val p = mp
        mp = null
        try { p?.reset() } catch (_: Exception) {}
        try { p?.release() } catch (_: Exception) {}
    }

    // ---------- notification, lock screen, headset ----------

    private fun changed() {
        updateSession()
        if (Now.playing) {
            if (!noisyOn) {
                try {
                    ContextCompat.registerReceiver(
                        this, noisy, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY),
                        ContextCompat.RECEIVER_NOT_EXPORTED
                    )
                    noisyOn = true
                } catch (_: Exception) {
                }
            }
            fg()
        } else {
            if (noisyOn) {
                try { unregisterReceiver(noisy) } catch (_: Exception) {}
                noisyOn = false
            }
            unFg(false)
            try { nm.notify(1, notification()) } catch (_: Exception) {}
        }
    }

    private fun updateSession() {
        val s = Now.cur()
        try {
            if (s != null) {
                session.setMetadata(
                    MediaMetadata.Builder()
                        .putString(MediaMetadata.METADATA_KEY_TITLE, s.title)
                        .putString(MediaMetadata.METADATA_KEY_ARTIST, s.artist)
                        .putString(MediaMetadata.METADATA_KEY_ALBUM, s.album)
                        .putLong(MediaMetadata.METADATA_KEY_DURATION, dur().toLong())
                        .build()
                )
            }
            session.setPlaybackState(
                PlaybackState.Builder()
                    .setActions(
                        PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or
                            PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS or
                            PlaybackState.ACTION_SEEK_TO or PlaybackState.ACTION_STOP
                    )
                    .setState(
                        if (Now.playing) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED,
                        pos().toLong(), if (Now.playing) 1f else 0f, SystemClock.elapsedRealtime()
                    )
                    .build()
            )
        } catch (_: Exception) {
        }
    }

    private fun pi(action: String, code: Int): PendingIntent {
        val i = Intent(this, PlayerService::class.java).setAction(action)
        val f = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 23) PendingIntent.FLAG_IMMUTABLE else 0)
        return if (Build.VERSION.SDK_INT >= 26) PendingIntent.getForegroundService(this, code, i, f)
        else PendingIntent.getService(this, code, i, f)
    }

    @Suppress("DEPRECATION")
    private fun notification(): Notification {
        val s = Now.cur()
        val f = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 23) PendingIntent.FLAG_IMMUTABLE else 0)
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), f)
        val b = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, "play") else Notification.Builder(this)
        b.setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(s?.title ?: "Yogi Dhun")
            .setContentText(s?.artist ?: "")
            .setContentIntent(open)
            .setOngoing(Now.playing)
            .setShowWhen(false)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .addAction(R.drawable.ic_prev, "Previous", pi(A_PREV, 1))
            .addAction(
                if (Now.playing) R.drawable.ic_pause else R.drawable.ic_play,
                if (Now.playing) "Pause" else "Play", pi(A_TOGGLE, 2)
            )
            .addAction(R.drawable.ic_next, "Next", pi(A_NEXT, 3))
            .setStyle(Notification.MediaStyle().setMediaSession(session.sessionToken).setShowActionsInCompactView(0, 1, 2))
        return b.build()
    }

    private fun fg() {
        try {
            val n = notification()
            if (Build.VERSION.SDK_INT >= 29) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
            else startForeground(1, n)
        } catch (_: Exception) {
        }
    }

    /** remove = also take the notification away */
    @Suppress("DEPRECATION")
    private fun unFg(remove: Boolean) {
        try {
            if (Build.VERSION.SDK_INT >= 24) stopForeground(if (remove) STOP_FOREGROUND_REMOVE else STOP_FOREGROUND_DETACH)
            else stopForeground(remove)
        } catch (_: Exception) {
        }
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        // app swiped away while paused: nothing to keep alive
        if (!Now.playing) { unFg(true); stopSelf() }
    }

    override fun onDestroy() {
        savePos()
        h.removeCallbacksAndMessages(null)
        Now.sleepAt = 0L
        Now.playing = false
        if (noisyOn) { try { unregisterReceiver(noisy) } catch (_: Exception) {}; noisyOn = false }
        @Suppress("DEPRECATION")
        am.abandonAudioFocus(focus)
        release()
        try { session.isActive = false; session.release() } catch (_: Exception) {}
        try { nm.cancel(1) } catch (_: Exception) {}
        me = null
        super.onDestroy()
    }
}

package com.zak.iqra

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.Typeface
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat

/** État envoyé par la page : titre, sous-titre, position et durée du verset, vitesse, sourate (pochette),
 *  et « track » quand une liste de lecture est en cours (précédent/suivant = piste). */
data class MediaInfo(
    val playing: Boolean, val title: String, val sub: String,
    val posMs: Long, val durMs: Long, val rate: Float,
    val surahN: Int, val surahAr: String, val surahLat: String,
    val track: Boolean = false
)

/**
 * Service de lecture au premier plan, façon VLC : la récitation continue écran éteint ou dans une
 * autre appli ; notification et écran verrouillé avec pochette, barre de progression déplaçable,
 * −10 s / +10 s, verset (ou piste) précédent/suivant ; boutons du casque Bluetooth.
 * V2 23 : focus audio (pause pendant un appel ou quand une autre appli joue, reprise ensuite)
 * et pause quand le casque est débranché.
 */
class PlaybackService : Service() {

    companion object {
        private const val CHANNEL = "iqra_lecture"
        private const val NOTIF_ID = 7
        const val ACTION_TOGGLE = "com.zak.iqra.TOGGLE"
        const val ACTION_NEXT = "com.zak.iqra.NEXT"
        const val ACTION_PREV = "com.zak.iqra.PREV"
        const val ACTION_REW = "com.zak.iqra.REW"
        const val ACTION_FWD = "com.zak.iqra.FWD"
        const val ACTION_STOP = "com.zak.iqra.STOP"
        private const val CUSTOM_REW = "rew10"
        private const val CUSTOM_FWD = "fwd10"
        private const val PAUSE_TIMEOUT_MS = 20 * 60 * 1000L

        /** Reçoit « toggle », « play », « pause », « next », « prev », « rew », « fwd », « stop », « seek:ms »,
         *  et pour la pause automatique : « fpause », « fresume », « flost », « noisy ». */
        @Volatile var onAction: ((String) -> Unit)? = null
        @Volatile private var instance: PlaybackService? = null
        @Volatile private var pending: MediaInfo? = null
        val running: Boolean get() = instance != null

        fun update(ctx: Context, info: MediaInfo) {
            val s = instance
            if (s != null) { s.applyInfo(info); return }
            if (!info.playing) return
            pending = info
            ContextCompat.startForegroundService(ctx, Intent(ctx, PlaybackService::class.java))
        }

        fun stop(ctx: Context) {
            if (instance != null) ctx.stopService(Intent(ctx, PlaybackService::class.java))
        }
    }

    private lateinit var session: MediaSessionCompat
    private var wake: PowerManager.WakeLock? = null
    private var wifi: WifiManager.WifiLock? = null
    private val handler = Handler(Looper.getMainLooper())
    private val stopWhenIdle = Runnable { send("stop"); stopSelf() }
    private var info = MediaInfo(true, "Takbira", "", 0, 0, 1f, 0, "", "")
    private var art: Bitmap? = null
    private var artKey = -1

    /* ---- V2 23 : focus audio + casque débranché ---- */
    private lateinit var am: AudioManager
    private var focusReq: Any? = null          // AudioFocusRequest (Android 8+)
    private var hasFocus = false
    private var focusPaused = false
    private var noisyOn = false
    private val focusListener = AudioManager.OnAudioFocusChangeListener { c -> handler.post { onFocus(c) } }
    private val noisy = object : BroadcastReceiver() {
        override fun onReceive(c: Context?, i: Intent?) {
            if (i?.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY && info.playing) send("noisy")
        }
    }

    private fun onFocus(change: Int) {
        when (change) {
            AudioManager.AUDIOFOCUS_GAIN -> {
                hasFocus = true
                if (focusPaused) { focusPaused = false; send("fresume") }
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT, AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                if (info.playing) { focusPaused = true; send("fpause") }
            }
            AudioManager.AUDIOFOCUS_LOSS -> {
                focusPaused = false
                if (info.playing) send("flost")
                abandonFocus()
            }
        }
    }

    private fun requestFocus() {
        if (hasFocus) return
        val r = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val req = (focusReq as? AudioFocusRequest) ?: AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                .setWillPauseWhenDucked(true)
                .setOnAudioFocusChangeListener(focusListener, handler)
                .build().also { focusReq = it }
            am.requestAudioFocus(req)
        } else {
            @Suppress("DEPRECATION")
            am.requestAudioFocus(focusListener, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN)
        }
        hasFocus = r == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
    }

    private fun abandonFocus() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                (focusReq as? AudioFocusRequest)?.let { am.abandonAudioFocusRequest(it) }
            } else {
                @Suppress("DEPRECATION")
                am.abandonAudioFocus(focusListener)
            }
        } catch (_: Exception) { }
        hasFocus = false
    }

    private fun noisyReceiver(on: Boolean) {
        if (on == noisyOn) return
        try {
            val f = IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY)
            if (on) {
                if (Build.VERSION.SDK_INT >= 33) registerReceiver(noisy, f, Context.RECEIVER_NOT_EXPORTED)
                else registerReceiver(noisy, f)
            } else unregisterReceiver(noisy)
            noisyOn = on
        } catch (_: Exception) { }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        instance = this
        am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(CHANNEL, "Récitation en cours", NotificationManager.IMPORTANCE_LOW)
            ch.description = "Commandes de lecture du Coran"
            ch.setShowBadge(false)
            (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).createNotificationChannel(ch)
        }
        session = MediaSessionCompat(this, "Takbira").apply {
            setCallback(object : MediaSessionCompat.Callback() {
                override fun onPlay() = send("play")
                override fun onPause() = send("pause")
                override fun onSkipToNext() = send("next")
                override fun onSkipToPrevious() = send("prev")
                override fun onFastForward() = send("fwd")
                override fun onRewind() = send("rew")
                override fun onSeekTo(pos: Long) = send("seek:$pos")
                override fun onStop() = send("stop")
                override fun onCustomAction(action: String?, extras: android.os.Bundle?) {
                    when (action) { CUSTOM_REW -> send("rew"); CUSTOM_FWD -> send("fwd") }
                }
            })
            setSessionActivity(PendingIntent.getActivity(this@PlaybackService, 0,
                Intent(this@PlaybackService, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
            isActive = true
        }
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        wake = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Iqra:lecture").apply { setReferenceCounted(false) }
        val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        @Suppress("DEPRECATION")
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) WifiManager.WIFI_MODE_FULL_LOW_LATENCY else WifiManager.WIFI_MODE_FULL_HIGH_PERF
        wifi = wm.createWifiLock(mode, "Iqra:lecture").apply { setReferenceCounted(false) }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_TOGGLE -> send("toggle")
            ACTION_NEXT -> send("next")
            ACTION_PREV -> send("prev")
            ACTION_REW -> send("rew")
            ACTION_FWD -> send("fwd")
            ACTION_STOP -> { send("stop"); show(); stopSelf(); return START_NOT_STICKY }
            else -> pending?.let { info = it; pending = null }
        }
        show()
        updateLocks()
        return START_NOT_STICKY
    }

    fun applyInfo(i: MediaInfo) {
        handler.post { info = i; show(); updateLocks() }
    }

    private fun send(action: String) { handler.post { onAction?.invoke(action) } }

    private fun updateLocks() {
        handler.removeCallbacks(stopWhenIdle)
        if (info.playing) {
            if (wake?.isHeld != true) wake?.acquire(3 * 60 * 60 * 1000L)
            if (wifi?.isHeld != true) wifi?.acquire()
            requestFocus()
            noisyReceiver(true)
        } else {
            if (wake?.isHeld == true) wake?.release()
            if (wifi?.isHeld == true) wifi?.release()
            noisyReceiver(false)                       // le focus est gardé : reprise possible après un appel
            handler.postDelayed(stopWhenIdle, PAUSE_TIMEOUT_MS)
        }
    }

    private fun pi(action: String, code: Int): PendingIntent =
        PendingIntent.getService(this, code, Intent(this, PlaybackService::class.java).setAction(action),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    /** Pochette dessinée pour chaque sourate : nom arabe, numéro et nom latin. */
    private fun artwork(): Bitmap? {
        if (info.surahN <= 0) return null
        if (artKey == info.surahN && art != null) return art
        val s = 512f
        val b = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        c.drawRect(0f, 0f, s, s, Paint().apply {
            shader = RadialGradient(s / 2, s * 0.35f, s * 0.85f, Color.parseColor("#1B5A45"), Color.parseColor("#071A14"), Shader.TileMode.CLAMP)
        })
        val gold = Color.parseColor("#DCC49A")
        val frame = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 5f; color = gold; alpha = 90 }
        c.save(); c.translate(s / 2, s * 0.42f)
        c.drawRect(-155f, -155f, 155f, 155f, frame); c.rotate(45f); c.drawRect(-155f, -155f, 155f, 155f, frame)
        c.restore()
        val ar = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#F7EED6"); textSize = 120f; textAlign = Paint.Align.CENTER }
        val arText = info.surahAr.ifBlank { "سورة" }
        while (ar.measureText(arText) > s * 0.78f && ar.textSize > 40f) ar.textSize -= 6f
        c.drawText(arText, s / 2, s * 0.42f + ar.textSize * 0.35f, ar)
        val lat = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = gold; textSize = 44f; textAlign = Paint.Align.CENTER; typeface = Typeface.DEFAULT_BOLD }
        val latText = "${info.surahN}. ${info.surahLat}"
        while (lat.measureText(latText) > s * 0.86f && lat.textSize > 22f) lat.textSize -= 2f
        c.drawText(latText, s / 2, s * 0.82f, lat)
        val brand = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#95B4A7"); textSize = 28f; textAlign = Paint.Align.CENTER }
        c.drawText("Takbira", s / 2, s * 0.92f, brand)
        art = b; artKey = info.surahN
        return b
    }

    private fun show() {
        val meta = MediaMetadataCompat.Builder()
            .putString(MediaMetadataCompat.METADATA_KEY_TITLE, info.title)
            .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, info.sub)
            .putString(MediaMetadataCompat.METADATA_KEY_ALBUM, if (info.surahLat.isNotBlank()) "${info.surahN}. ${info.surahLat}" else "Takbira")
        if (info.durMs > 0) meta.putLong(MediaMetadataCompat.METADATA_KEY_DURATION, info.durMs)
        artwork()?.let { meta.putBitmap(MediaMetadataCompat.METADATA_KEY_ART, it); meta.putBitmap(MediaMetadataCompat.METADATA_KEY_ALBUM_ART, it) }
        session.setMetadata(meta.build())

        var actions = PlaybackStateCompat.ACTION_PLAY or PlaybackStateCompat.ACTION_PAUSE or
            PlaybackStateCompat.ACTION_PLAY_PAUSE or PlaybackStateCompat.ACTION_SKIP_TO_NEXT or
            PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS or PlaybackStateCompat.ACTION_STOP or
            PlaybackStateCompat.ACTION_FAST_FORWARD or PlaybackStateCompat.ACTION_REWIND
        if (info.durMs > 0) actions = actions or PlaybackStateCompat.ACTION_SEEK_TO
        session.setPlaybackState(
            PlaybackStateCompat.Builder()
                .setActions(actions)
                .setState(
                    if (info.playing) PlaybackStateCompat.STATE_PLAYING else PlaybackStateCompat.STATE_PAUSED,
                    info.posMs, if (info.playing) info.rate else 0f, SystemClock.elapsedRealtime())
                .addCustomAction(PlaybackStateCompat.CustomAction.Builder(CUSTOM_REW, "Reculer de 10 s", R.drawable.ic_rew10).build())
                .addCustomAction(PlaybackStateCompat.CustomAction.Builder(CUSTOM_FWD, "Avancer de 10 s", R.drawable.ic_fwd10).build())
                .build()
        )

        val n = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_iqra)
            .setLargeIcon(artwork())
            .setContentTitle(info.title)
            .setContentText(info.sub)
            .setSubText("Takbira")
            .setContentIntent(session.controller.sessionActivity)
            .setDeleteIntent(pi(ACTION_STOP, 6))
            .setOngoing(info.playing)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setCategory(NotificationCompat.CATEGORY_TRANSPORT)
            .addAction(R.drawable.ic_rew10, "Reculer de 10 s", pi(ACTION_REW, 1))
            .addAction(R.drawable.ic_prev, if (info.track) "Piste précédente" else "Verset précédent", pi(ACTION_PREV, 2))
            .addAction(if (info.playing) R.drawable.ic_pause else R.drawable.ic_play,
                if (info.playing) "Pause" else "Lecture", pi(ACTION_TOGGLE, 3))
            .addAction(R.drawable.ic_next, if (info.track) "Piste suivante" else "Verset suivant", pi(ACTION_NEXT, 4))
            .addAction(R.drawable.ic_fwd10, "Avancer de 10 s", pi(ACTION_FWD, 5))
            .setStyle(
                androidx.media.app.NotificationCompat.MediaStyle()
                    .setMediaSession(session.sessionToken)
                    .setShowActionsInCompactView(1, 2, 3)
            )
            .build()
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK else 0
        try { ServiceCompat.startForeground(this, NOTIF_ID, n, type) } catch (_: Exception) { }
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        send("stop"); stopSelf()
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        noisyReceiver(false)
        abandonFocus()
        if (wake?.isHeld == true) wake?.release()
        if (wifi?.isHeld == true) wifi?.release()
        session.isActive = false
        session.release()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        instance = null
        super.onDestroy()
    }
}

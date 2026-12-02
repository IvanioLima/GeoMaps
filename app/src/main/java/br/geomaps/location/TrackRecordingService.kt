package br.geomaps.location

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
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import br.geomaps.GeoMapsApp
import br.geomaps.MainActivity
import br.geomaps.core.Coord
import br.geomaps.core.CoordFormat
import br.geomaps.core.GeoMath
import br.geomaps.data.Db
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

data class RecState(
    val active: Boolean = false,
    val paused: Boolean = false,
    val segments: List<List<Coord>> = emptyList(),
    val distance: Double = 0.0,
    val elapsedMs: Long = 0,
    val resumedAt: Long = 0,
    val speed: Float? = null,
    val startedAt: Long = 0,
) {
    val points get() = segments.sumOf { it.size }
    fun elapsedNow() = elapsedMs + if (active && !paused && resumedAt > 0) System.currentTimeMillis() - resumedAt else 0
}

/** Estado da gravação de trilha (persistido no banco a cada ponto, sobrevive ao fechamento do app). */
class TrackRecorder(private val db: Db) {
    private val _state = MutableStateFlow(RecState())
    val state: StateFlow<RecState> = _state
    var maxAccuracy = 50f

    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val writeQueue = kotlinx.coroutines.channels.Channel<Pair<Int, Coord>?>(kotlinx.coroutines.channels.Channel.UNLIMITED)

    init {
        ioScope.launch {
            for (item in writeQueue) {
                if (item == null) runCatching { db.recClear() }
                else runCatching { db.recAdd(item.first, item.second) }
            }
        }
    }

    /** Recupera uma gravação interrompida (ex.: o sistema encerrou o app). */
    fun restore(autoResume: Boolean = false): Boolean {
        val pts = db.recPoints()
        if (pts.isEmpty()) return false
        val segs = pts.groupBy { it.first }.toSortedMap().values.map { l -> l.map { it.second } }
        val elapsed = pts.mapNotNull { it.second.time }.let { if (it.size > 1) it.last() - it.first() else 0 }
        val now = System.currentTimeMillis()
        _state.value = RecState(
            active = true,
            paused = !autoResume,
            segments = if (autoResume) segs + listOf(emptyList()) else segs,
            distance = segs.sumOf { GeoMath.length(it) },
            elapsedMs = elapsed,
            resumedAt = if (autoResume) now else 0,
            startedAt = pts.first().second.time ?: now,
        )
        return true
    }

    fun start() {
        writeQueue.trySend(null)
        val now = System.currentTimeMillis()
        _state.value = RecState(active = true, paused = false, segments = listOf(emptyList()), resumedAt = now, startedAt = now)
    }

    fun pause() {
        val s = _state.value
        if (!s.active || s.paused) return
        _state.value = s.copy(paused = true, elapsedMs = s.elapsedNow(), resumedAt = 0)
    }

    fun resume() {
        val s = _state.value
        if (!s.active || !s.paused) return
        _state.value = s.copy(paused = false, resumedAt = System.currentTimeMillis(), segments = s.segments + listOf(emptyList()))
    }

    /** Encerra e devolve os segmentos gravados. */
    fun finish(): List<List<Coord>> {
        val segs = _state.value.segments.filter { it.size >= 2 }
        _state.value = RecState()
        writeQueue.trySend(null)
        return segs
    }

    fun discard() {
        _state.value = RecState()
        writeQueue.trySend(null)
    }

    fun onFix(f: Fix) {
        val s = _state.value
        if (!s.active || s.paused) { _state.value = s.copy(speed = f.speed); return }
        if (f.source == "Rede") return
        if (f.accuracy != null && f.accuracy > maxAccuracy) { _state.value = s.copy(speed = f.speed); return }
        val c = Coord(f.lat, f.lon, f.altitude, f.time, f.accuracy?.toDouble())
        val segs = s.segments.toMutableList()
        if (segs.isEmpty()) segs += emptyList<Coord>()
        val cur = segs.last()
        var add = 0.0
        val last = cur.lastOrNull()
        if (last != null) {
            val d = GeoMath.distance(last, c)
            val dt = ((c.time ?: 0) - (last.time ?: 0)) / 1000.0
            // descarta saltos impossíveis (> 300 km/h) e pontos repetidos
            if (dt > 0 && d / dt > 83) return
            if (d < 0.5 && dt < 30) { _state.value = s.copy(speed = f.speed); return }
            add = d
        }
        segs[segs.size - 1] = cur + c
        writeQueue.trySend((segs.size - 1) to c)
        _state.value = s.copy(segments = segs, distance = s.distance + add, speed = f.speed)
    }
}

class TrackRecordingService : Service() {
    companion object {
        const val CHANNEL = "gravacao"
        const val ACTION_START = "start"
        const val ACTION_STOP = "stop"
        const val ACTION_PAUSE = "pause"
        const val ACTION_RESUME = "resume"
        const val ACTION_MARK_WPT = "mark_wpt"
        const val NOTIF_ID = 42
        private const val WAKELOCK_MS = 10 * 60 * 1000L

        fun start(ctx: Context) {
            ContextCompat.startForegroundService(ctx, Intent(ctx, TrackRecordingService::class.java).setAction(ACTION_START))
        }

        fun stop(ctx: Context) {
            runCatching { ctx.startService(Intent(ctx, TrackRecordingService::class.java).setAction(ACTION_STOP)) }
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var wakeLock: PowerManager.WakeLock? = null
    private var job: Job? = null
    private var acquired = false
    private var lastNote: String? = null
    private var lastNoteAt = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val app = application as GeoMapsApp
        when (intent?.action) {
            ACTION_STOP -> {
                stopForegroundCompat()
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_PAUSE -> {
                app.recorder.pause()
                updateNotification(app)
                return START_STICKY
            }
            ACTION_RESUME -> {
                app.recorder.resume()
                updateNotification(app)
                return START_STICKY
            }
            ACTION_MARK_WPT -> {
                markQuickWaypoint(app)
                return START_STICKY
            }
        }
        createChannel()
        val notif = build("Iniciando gravação…", paused = app.recorder.state.value.paused)
        ServiceCompat.startForeground(
            this, NOTIF_ID, notif,
            if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION else 0,
        )
        if (!acquired) {
            app.locationHub.acquire("recording")
            acquired = true
        }
        renewWakeLock()
        if (job == null) {
            job = scope.launch {
                // Se o processo foi recriado pelo Android (START_STICKY), recupera a gravação persistida no banco
                if (!app.recorder.state.value.active) {
                    val restored = kotlinx.coroutines.withContext(Dispatchers.IO) {
                        app.recorder.restore(autoResume = true)
                    }
                    if (!restored) {
                        stopForegroundCompat()
                        stopSelf()
                        return@launch
                    }
                }
                launch { app.locationHub.fix.collect { f -> if (f != null) app.recorder.onFix(f) } }
                while (true) {
                    val s = app.recorder.state.value
                    if (!s.active) break
                    renewWakeLock()
                    updateNotification(app)
                    delay(5000)
                }
            }
        }
        return START_STICKY
    }

    private fun renewWakeLock() {
        val wl = wakeLock ?: (getSystemService(Context.POWER_SERVICE) as PowerManager)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "GeoMaps:gravacao")
            .apply { setReferenceCounted(false) }
            .also { wakeLock = it }
        runCatching { wl.acquire(WAKELOCK_MS) }
    }

    private fun markQuickWaypoint(app: GeoMapsApp) {
        val f = app.locationHub.fix.value
        if (f == null) {
            lastNote = "Sem GPS p/ ponto"
            lastNoteAt = System.currentTimeMillis()
            updateNotification(app)
            return
        }
        scope.launch {
            val stamp = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale("pt", "BR")).format(System.currentTimeMillis())
            val name = "Ponto $stamp"
            kotlinx.coroutines.withContext(Dispatchers.IO) {
                val pid = app.settings.value.activeProjectId.takeIf { id -> id > 0 && app.repo.projects().any { it.id == id } }
                    ?: app.repo.ensureDefaultProject()
                val ele = f.altitude ?: app.dem.sample(f.lat, f.lon)
                app.repo.insert(
                    br.geomaps.core.GeoFeature(
                        projectId = pid,
                        name = name,
                        category = "Campo",
                        geom = br.geomaps.core.Geom.Pt(Coord(f.lat, f.lon, ele, f.time, f.accuracy?.toDouble())),
                    ),
                )
            }
            lastNote = "✓ $name salvo"
            lastNoteAt = System.currentTimeMillis()
            updateNotification(app)
        }
    }

    private fun updateNotification(app: GeoMapsApp) {
        val s = app.recorder.state.value
        val km = app.settings.value.useKm
        val note = if (lastNote != null && System.currentTimeMillis() - lastNoteAt < 10_000) " · $lastNote" else ""
        val txt = (if (s.paused) "Pausada · " else "") +
            CoordFormat.distance(s.distance, km) + " · " + CoordFormat.duration(s.elapsedNow()) + note
        (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).notify(NOTIF_ID, build(txt, paused = s.paused))
    }

    private fun stopForegroundCompat() {
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
    }

    override fun onDestroy() {
        scope.cancel()
        if (acquired) (application as GeoMapsApp).locationHub.release("recording")
        acquired = false
        runCatching { if (wakeLock?.isHeld == true) wakeLock?.release() }
        wakeLock = null
        super.onDestroy()
    }

    private fun createChannel() {
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL, "Gravação de trilha", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Mostra a gravação de trilha em andamento"
            })
        }
    }

    private fun actionIntent(action: String, reqCode: Int): PendingIntent = PendingIntent.getService(
        this, reqCode, Intent(this, TrackRecordingService::class.java).setAction(action),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun build(text: String, paused: Boolean = false): Notification {
        val pi = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val toggleAction = if (paused) ACTION_RESUME else ACTION_PAUSE
        val toggleLabel = if (paused) "Continuar" else "Pausar"
        val toggleIcon = if (paused) android.R.drawable.ic_media_play else android.R.drawable.ic_media_pause
        return NotificationCompat.Builder(this, CHANNEL)
            .setContentTitle("GeoMaps — gravando trilha")
            .setContentText(text)
            .setSmallIcon(android.R.drawable.ic_menu_mylocation)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(pi)
            .addAction(toggleIcon, toggleLabel, actionIntent(toggleAction, 1))
            .addAction(android.R.drawable.ic_input_add, "Marcar ponto", actionIntent(ACTION_MARK_WPT, 2))
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }
}

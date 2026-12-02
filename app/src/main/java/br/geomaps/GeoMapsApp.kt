package br.geomaps

import android.app.Application
import br.geomaps.data.Backup
import br.geomaps.data.Db
import br.geomaps.data.IconFactory
import br.geomaps.data.MediaStore
import br.geomaps.data.Repo
import br.geomaps.data.SettingsStore
import br.geomaps.location.Compass
import br.geomaps.location.LocationHub
import br.geomaps.location.TrackRecorder
import br.geomaps.map.DemManager
import br.geomaps.map.OfflineStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import org.maplibre.android.MapLibre

class GeoMapsApp : Application() {
    lateinit var settings: SettingsStore
    lateinit var db: Db
    lateinit var media: MediaStore
    lateinit var icons: IconFactory
    lateinit var repo: Repo
    lateinit var locationHub: LocationHub
    lateinit var compass: Compass
    lateinit var recorder: TrackRecorder
    lateinit var dem: DemManager
    lateinit var offline: OfflineStore
    lateinit var sync: br.geomaps.data.SyncManager
    lateinit var tileServer: br.geomaps.map.LocalTileServer
    lateinit var externalGnss: br.geomaps.location.ExternalGnss

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val _glyphsReady = MutableStateFlow(false)
    val glyphsReady: StateFlow<Boolean> = _glyphsReady

    override fun onCreate() {
        super.onCreate()
        MapLibre.getInstance(this)
        appScope.launch {
            runCatching { br.geomaps.map.Glyphs.ensure(this@GeoMapsApp) }
            _glyphsReady.value = true
        }
        settings = SettingsStore(this)
        db = Db(this)
        media = MediaStore(this)
        icons = IconFactory(this, media)
        repo = Repo(this, db, media, icons)
        locationHub = LocationHub(this, settings)
        compass = Compass(this)
        recorder = TrackRecorder(db).also { it.maxAccuracy = settings.value.recMaxAccuracyM.toFloat() }
        dem = DemManager(this, settings)
        offline = OfflineStore(this, db, settings, dem)
        offline.configureAmbientCache()
        tileServer = br.geomaps.map.LocalTileServer(this)
        externalGnss = br.geomaps.location.ExternalGnss(this).apply {
            onFix = { nf -> locationHub.onExternalFix(nf) }
            onStatus = { st -> locationHub.onExternalStatus(st) }
        }
        applyExternalGnssSettings()
        sync = br.geomaps.data.SyncManager(this)
        // toda alteração local agenda o envio ao Google Drive (se a sincronização estiver ligada)
        repo.onChanged = { sync.onLocalChange() }
        runCatching { Backup.schedule(this, settings.value.autoBackup) }
    }

    /** Aplica o modo GNSS configurado (interno, Bluetooth SPP ou TCP/IP NMEA). */
    fun applyExternalGnssSettings() {
        val s = settings.value
        when (s.gnssMode) {
            "bt" -> if (s.gnssBtAddress.isNotBlank()) externalGnss.connectBluetooth(s.gnssBtAddress, s.gnssBtName.ifBlank { s.gnssBtAddress }) else externalGnss.disconnect()
            "tcp" -> if (s.gnssTcpHost.isNotBlank()) externalGnss.connectTcp(s.gnssTcpHost, s.gnssTcpPort) else externalGnss.disconnect()
            else -> externalGnss.disconnect()
        }
    }
}

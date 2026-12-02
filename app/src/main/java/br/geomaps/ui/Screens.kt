package br.geomaps.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.CropSquare
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Route
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import br.geomaps.core.CoordFormat
import br.geomaps.core.CoordSystem
import br.geomaps.core.DatumChoice
import br.geomaps.core.FieldType
import br.geomaps.core.FormField
import br.geomaps.core.GeoMath
import br.geomaps.core.Geom
import br.geomaps.core.GeomType
import br.geomaps.data.Db
import br.geomaps.data.GpsProfile
import br.geomaps.data.Settings
import java.text.SimpleDateFormat
import java.util.Locale

@Composable
fun FullScreen(title: String, onBack: () -> Unit, actions: @Composable () -> Unit = {}, content: @Composable ColumnScope.() -> Unit) {
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            Surface(color = MaterialTheme.colorScheme.primary, shadowElevation = 3.dp) {
                Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Voltar", tint = Color.White) }
                    Text(title, color = Color.White, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    actions()
                }
            }
            content()
        }
    }
}

@Composable
fun SectionTitle(t: String) = Text(t, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary,
    fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 16.dp, bottom = 4.dp))

// ====================================================================== Meus Mapas

@Composable
fun ProjectsScreen(vm: MainViewModel, onImport: (Long?) -> Unit) {
    val projects by vm.projects.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val sync by vm.syncState.collectAsStateWithLifecycle()
    FullScreen("Meus Mapas", { vm.screen.value = Screen.NONE }, actions = {
        if (settings.syncAccount.isNotBlank()) IconButton(onClick = { vm.syncNow() }, enabled = !sync.running) {
            Icon(Icons.Default.Sync, "Sincronizar", tint = Color.White)
        }
        TextButton(onClick = { onImport(null) }) { Text("Importar", color = Color.White) }
        IconButton(onClick = { vm.dialog.value = Dialog.NewProject() }) { Icon(Icons.Default.Add, "Novo", tint = Color.White) }
    }) {
        Text("Marque os projetos visíveis (podem ser sobrepostos). O projeto ativo recebe os novos elementos.",
            style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(12.dp))
        if (settings.syncAccount.isNotBlank()) Text(
            when {
                sync.running -> "Sincronizando com o Google Drive…"
                sync.error != null -> sync.error!!
                sync.lastSync > 0 -> "Google Drive: sincronizado em " + SimpleDateFormat("dd/MM HH:mm", Locale("pt", "BR")).format(sync.lastSync)
                else -> "Google Drive: aguardando a primeira sincronização"
            },
            style = MaterialTheme.typography.labelSmall,
            color = if (sync.error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(horizontal = 12.dp),
        )
        LazyColumn(Modifier.fillMaxSize()) {
            items(projects, key = { it.id }) { p ->
                var menu by remember { mutableStateOf(false) }
                Row(Modifier.fillMaxWidth().clickable { vm.setActive(p.id) }.padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(p.visible, { vm.setVisible(p.id, it) })
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(p.name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (p.id == settings.activeProjectId) Text("  ATIVO", color = MaterialTheme.colorScheme.secondary, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                            if (settings.syncAccount.isNotBlank()) {
                                Spacer(Modifier.width(6.dp))
                                Icon(
                                    if (p.inCloud && !p.pendingSync) Icons.Default.CloudDone else Icons.Default.CloudUpload,
                                    if (p.inCloud && !p.pendingSync) "Sincronizado" else "Aguardando envio",
                                    tint = if (p.inCloud && !p.pendingSync) MaterialTheme.colorScheme.primary else Color.Gray,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                        Text("${p.featureCount} elemento(s) · atualizado em " + SimpleDateFormat("dd/MM/yyyy HH:mm", Locale("pt", "BR")).format(p.updated),
                            style = MaterialTheme.typography.bodySmall)
                    }
                    Box {
                        IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, "Opções") }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            @Composable
                            fun mi(t: String, a: () -> Unit) = DropdownMenuItem(text = { Text(t) }, onClick = { menu = false; a() })
                            mi("Tornar ativo") { vm.setActive(p.id) }
                            mi("Ver no mapa") { if (!p.visible) vm.setVisible(p.id, true); vm.screen.value = Screen.NONE; vm.zoomToProject(p.id) }
                            mi("Renomear / descrição") { vm.dialog.value = Dialog.RenameProject(p.id) }
                            mi("Importar arquivo para este projeto") { onImport(p.id) }
                            mi("Exportar / compartilhar") { vm.dialog.value = Dialog.Export(p.id, null, p.name) }
                            mi("Duplicar") { vm.duplicateProject(p.id) }
                            mi("Mesclar com outros projetos") { vm.dialog.value = Dialog.MergeProjects(p.id) }
                            mi("Formulário de atributos") { vm.screenArg.value = p.id; vm.screen.value = Screen.FORM }
                            mi("Aplicar MDE em lote") { vm.dialog.value = Dialog.ApplyDem(null, p.id, p.name) }
                            mi("Histórico de versões") { vm.screenArg.value = p.id; vm.screen.value = Screen.VERSIONS }
                            mi("Excluir") {
                                vm.dialog.value = Dialog.Confirm("Excluir projeto", "Excluir \"${p.name}\" e seus ${p.featureCount} elementos? Esta ação não pode ser desfeita.") { vm.deleteProject(p.id) }
                            }
                        }
                    }
                }
                HorizontalDivider()
            }
        }
    }
}

// ====================================================================== Lista e busca

@Composable
fun FeatureListScreen(vm: MainViewModel) {
    val features by vm.features.collectAsStateWithLifecycle()
    val projects by vm.projects.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val fix by vm.fix.collectAsStateWithLifecycle()
    var q by remember { mutableStateOf("") }
    var type by remember { mutableStateOf<GeomType?>(null) }
    var byDistance by remember { mutableStateOf(false) }
    var onlyActive by remember { mutableStateOf(false) }
    val active = vm.activeProjectId()
    val list = remember(features, q, type, byDistance, onlyActive, fix?.lat) {
        val ql = q.trim().lowercase()
        features.filter { f ->
            (type == null || f.type == type) && (!onlyActive || f.projectId == active) &&
                (ql.isEmpty() || f.name.lowercase().contains(ql) || f.category.lowercase().contains(ql) || f.description.lowercase().contains(ql) ||
                    f.attrs.values.any { it.lowercase().contains(ql) })
        }.let { l ->
            val fx = fix
            if (byDistance && fx != null) l.sortedBy { f -> val c = GeoMath.centroid(f.geom.allCoords()); GeoMath.haversine(fx.lat, fx.lon, c.lat, c.lon) }
            else l.sortedBy { it.name.lowercase() }
        }
    }
    FullScreen("Elementos (${list.size})", { vm.screen.value = Screen.NONE }) {
        OutlinedTextField(q, { q = it }, label = { Text("Buscar por nome, categoria, descrição ou atributo") }, singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp))
        ScrollRow {
            Spacer(Modifier.width(6.dp))
            FilterChip(type == null, { type = null }, label = { Text("Todos") })
            FilterChip(type == GeomType.POINT, { type = GeomType.POINT }, label = { Text("Pontos") })
            FilterChip(type == GeomType.LINE, { type = GeomType.LINE }, label = { Text("Trilhas") })
            FilterChip(type == GeomType.POLYGON, { type = GeomType.POLYGON }, label = { Text("Áreas") })
            FilterChip(byDistance, { byDistance = !byDistance }, label = { Text("Mais próximos") })
            FilterChip(onlyActive, { onlyActive = !onlyActive }, label = { Text("Só projeto ativo") })
        }
        LazyColumn(Modifier.fillMaxSize()) {
            items(list, key = { it.id }) { f ->
                Row(Modifier.fillMaxWidth().clickable { vm.select(f.id) }.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    val icon = when (f.type) { GeomType.POINT -> Icons.Default.Place; GeomType.LINE -> Icons.Default.Route; GeomType.POLYGON -> Icons.Default.CropSquare }
                    Icon(icon, null, tint = Color(f.style.color or 0xFF000000.toInt()))
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(f.name.ifBlank { "(sem nome)" }, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val proj = projects.firstOrNull { it.id == f.projectId }?.name ?: ""
                        val extra = remember(f.id, f.geom, settings.coordPrefs, settings.useKm) {
                            when (val g = f.geom) {
                                is Geom.Pt -> CoordFormat.format(g.c.lat, g.c.lon, settings.coordPrefs)
                                is Geom.Line -> CoordFormat.distance(GeoMath.length(g), settings.useKm)
                                is Geom.Poly -> CoordFormat.area(GeoMath.area(g), settings.useKm)
                            }
                        }
                        Text(listOf(f.category, proj, extra).filter { it.isNotBlank() }.joinToString(" · "), style = MaterialTheme.typography.bodySmall, maxLines = 2)
                    }
                    fix?.let { fx ->
                        val c = remember(f.id, f.geom) { GeoMath.centroid(f.geom.allCoords()) }
                        Text(CoordFormat.distance(GeoMath.haversine(fx.lat, fx.lon, c.lat, c.lon), settings.useKm), style = MaterialTheme.typography.labelSmall)
                    }
                }
                HorizontalDivider()
            }
        }
    }
}

// ====================================================================== Configurações

@Composable
fun SettingsScreen(vm: MainViewModel) {
    val s by vm.settings.collectAsStateWithLifecycle()
    val st = vm.app.settings
    FullScreen("Configurações", { vm.screen.value = Screen.NONE }) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
            SyncSettings(vm, s)
            ExternalGnssSettings(vm, s)

            SectionTitle("Atualização do GPS")
            for (p in GpsProfile.entries) Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { st.update { it.copy(gpsProfile = p) } }) {
                RadioButton(s.gpsProfile == p, { st.update { it.copy(gpsProfile = p) } }); Text(p.label + if (p == GpsProfile.HIGH) " — padrão" else "")
            }
            if (s.gpsProfile == GpsProfile.CUSTOM) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NumField("Intervalo (s)", s.customIntervalSec.toString(), Modifier.weight(1f)) { v -> v.toIntOrNull()?.let { n -> st.update { it.copy(customIntervalSec = n.coerceIn(1, 3600)) } } }
                    NumField("Distância mínima (m)", s.customDistanceM.toString(), Modifier.weight(1f)) { v -> v.toIntOrNull()?.let { n -> st.update { it.copy(customDistanceM = n.coerceIn(0, 10000)) } } }
                }
            }
            Text("Precisão máxima aceita na gravação: ${s.recMaxAccuracyM} m")
            Slider(s.recMaxAccuracyM.toFloat(), { v -> st.update { it.copy(recMaxAccuracyM = v.toInt()) } }, valueRange = 5f..200f)

            SectionTitle("Unidades")
            Row(verticalAlignment = Alignment.CenterVertically) {
                RadioButton(!s.useKm, { st.update { it.copy(useKm = false) } }); Text("Metro")
                Spacer(Modifier.width(16.dp))
                RadioButton(s.useKm, { st.update { it.copy(useKm = true) } }); Text("Quilômetro (acima de 1000 m)")
            }

            SectionTitle("Coordenadas")
            for (c in CoordSystem.entries) Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { st.update { it.copy(coordSystem = c) } }) {
                RadioButton(s.coordSystem == c, { st.update { it.copy(coordSystem = c) } }); Text(c.label)
            }
            Text("Datum", fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 6.dp))
            for (d in DatumChoice.entries) Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { st.update { it.copy(datum = d) } }) {
                RadioButton(s.datum == d, { st.update { it.copy(datum = d) } }); Text(d.label)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Switch(s.fixedZone != null, { on ->
                    val z = vm.fix.value?.let { br.geomaps.core.Utm.zoneFor(it.lat, it.lon) } ?: vm.map.center().let { br.geomaps.core.Utm.zoneFor(it.lat, it.lon) }
                    st.update { it.copy(fixedZone = if (on) z else null) }
                })
                Spacer(Modifier.width(8.dp))
                Text("Fuso UTM fixo (todo o levantamento no mesmo fuso)")
            }
            if (s.fixedZone != null) Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                NumField("Fuso", s.fixedZone.toString(), Modifier.width(100.dp)) { v -> v.toIntOrNull()?.takeIf { it in 1..60 }?.let { n -> st.update { it.copy(fixedZone = n) } } }
                FilterChip(s.fixedSouth, { st.update { it.copy(fixedSouth = true) } }, label = { Text("Sul") })
                FilterChip(!s.fixedSouth, { st.update { it.copy(fixedSouth = false) } }, label = { Text("Norte") })
            }
            Text("No Rio Grande do Norte: fusos 24S e 25S. EPSG SIRGAS 2000: 31984 (24S) e 31985 (25S).", style = MaterialTheme.typography.labelSmall, color = Color.Gray)

            SectionTitle("Altitude e modelo de elevação")
            Text("Fonte padrão para trilhas gravadas:")
            Row(verticalAlignment = Alignment.CenterVertically) {
                RadioButton(s.eleSourceDefault == "gps", { st.update { it.copy(eleSourceDefault = "gps") } }); Text("GPS")
                Spacer(Modifier.width(16.dp))
                RadioButton(s.eleSourceDefault == "dem", { st.update { it.copy(eleSourceDefault = "dem") } }); Text("Modelo de elevação")
            }
            Text("MDE preferido:")
            Row(verticalAlignment = Alignment.CenterVertically) {
                RadioButton(s.demSource == "copernicus", { st.update { it.copy(demSource = "copernicus") } }); Text("Copernicus GLO-30")
                Spacer(Modifier.width(16.dp))
                RadioButton(s.demSource == "srtm", { st.update { it.copy(demSource = "srtm") } }); Text("SRTM 1\"")
            }

            SectionTitle("Fotos em campo")
            Row(verticalAlignment = Alignment.CenterVertically) {
                Switch(s.photoWatermark, { v -> st.update { it.copy(photoWatermark = v) } })
                Spacer(Modifier.width(8.dp))
                Text("Estampar coordenada e data nas fotos da câmera")
            }
            Text("Adiciona faixa discreta na base da foto com UTM/LatLon, datum, altitude e data, preservando o EXIF.", style = MaterialTheme.typography.labelSmall, color = Color.Gray)

            SectionTitle("Mapas e cache")
            Text("Limite do cache offline: ${s.cacheLimitMb} MB")
            Slider(s.cacheLimitMb.toFloat(), { v -> st.update { it.copy(cacheLimitMb = (v / 256).toInt() * 256) } }, valueRange = 256f..8192f)
            Row(verticalAlignment = Alignment.CenterVertically) { Switch(s.labels, { v -> st.update { it.copy(labels = v) } }); Spacer(Modifier.width(8.dp)); Text("Mostrar nomes dos pontos") }
            OutlinedTextField(s.googleKey, { v -> st.update { it.copy(googleKey = v) } }, label = { Text("Chave Google Map Tiles API (opcional)") }, placeholder = { Text("Usando a chave padrão do GeoMaps") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Text("Crie em console.cloud.google.com (ative \"Map Tiles API\"). Uso somente online; há cota gratuita mensal.", style = MaterialTheme.typography.labelSmall, color = Color.Gray)
            OutlinedTextField(s.arcgisKey, { v -> st.update { it.copy(arcgisKey = v) } }, label = { Text("Chave ArcGIS (API key)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Text("Necessária para baixar o Esri World Imagery offline pelo serviço oficial de exportação (conta gratuita de desenvolvedor ArcGIS, com privilégio de basemaps offline).",
                style = MaterialTheme.typography.labelSmall, color = Color.Gray)

            SectionTitle("Edição")
            Row(verticalAlignment = Alignment.CenterVertically) { Switch(s.snapping, { v -> st.update { it.copy(snapping = v) } }); Spacer(Modifier.width(8.dp)); Text("Encaixar em vértices existentes (snapping)") }
            Text("Tolerância do snapping: ${s.snapPx} px")
            Slider(s.snapPx.toFloat(), { v -> st.update { it.copy(snapPx = v.toInt()) } }, valueRange = 8f..60f)

            SectionTitle("Navegação")
            Text("Alerta de desvio ao seguir trilha: ${s.deviationAlertM} m")
            Slider(s.deviationAlertM.toFloat(), { v -> st.update { it.copy(deviationAlertM = v.toInt()) } }, valueRange = 5f..200f)
            Row(verticalAlignment = Alignment.CenterVertically) { Switch(s.keepScreenOn, { v -> st.update { it.copy(keepScreenOn = v) } }); Spacer(Modifier.width(8.dp)); Text("Manter a tela ligada com o app aberto") }

            SectionTitle("Dados")
            Row(verticalAlignment = Alignment.CenterVertically) {
                Switch(s.autoBackup, { v -> st.update { it.copy(autoBackup = v) }; br.geomaps.data.Backup.schedule(vm.app, v) })
                Spacer(Modifier.width(8.dp))
                Text("Backup automático diário (mantém os 7 últimos)")
            }
            Text("Pasta: Android/data/br.geomaps.app/files/backups. Para guardar no Google Drive use Menu → Fazer backup.", style = MaterialTheme.typography.labelSmall, color = Color.Gray)
            Gap(24)
        }
    }
}

/** Seção "GNSS externo (NMEA)" das configurações: Bluetooth SPP ou TCP/IP NMEA. */
@Composable
fun ExternalGnssSettings(vm: MainViewModel, s: Settings) {
    val ctx = LocalContext.current
    val gnssStatus by vm.app.externalGnss.status.collectAsStateWithLifecycle()
    val gnssConnected by vm.app.externalGnss.connected.collectAsStateWithLifecycle()
    var btDevices by remember { mutableStateOf(br.geomaps.location.ExternalGnss.pairedDevices(ctx)) }
    var tcpHost by remember(s.gnssTcpHost) { mutableStateOf(s.gnssTcpHost) }
    var tcpPort by remember(s.gnssTcpPort) { mutableStateOf(s.gnssTcpPort.toString()) }

    val btPermLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            btDevices = br.geomaps.location.ExternalGnss.pairedDevices(ctx)
            vm.app.applyExternalGnssSettings()
        } else {
            vm.toast("Permissão Bluetooth recusada")
        }
    }

    SectionTitle("Receptor GNSS externo (NMEA 0183)")
    Text("Conecta receptores RTK/DGPS via Bluetooth (SPP) ou TCP/IP NMEA. Se o sinal cair, volta automaticamente para o GPS interno.", style = MaterialTheme.typography.bodySmall)
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 6.dp)) {
        FilterChip(s.gnssMode == "internal", { vm.saveExternalGnss("internal", s.gnssBtAddress, s.gnssBtName, tcpHost, tcpPort.toIntOrNull() ?: 10110) }, label = { Text("GPS interno") })
        FilterChip(s.gnssMode == "bt", {
            if (Build.VERSION.SDK_INT >= 31 && !br.geomaps.location.ExternalGnss.hasBtPermission(ctx)) {
                btPermLauncher.launch(Manifest.permission.BLUETOOTH_CONNECT)
            } else {
                btDevices = br.geomaps.location.ExternalGnss.pairedDevices(ctx)
            }
            vm.saveExternalGnss("bt", s.gnssBtAddress, s.gnssBtName, tcpHost, tcpPort.toIntOrNull() ?: 10110)
        }, label = { Text("Bluetooth SPP") })
        FilterChip(s.gnssMode == "tcp", {
            vm.saveExternalGnss("tcp", s.gnssBtAddress, s.gnssBtName, tcpHost, tcpPort.toIntOrNull() ?: 10110)
        }, label = { Text("TCP/IP NMEA") })
    }
    if (s.gnssMode != "internal") {
        Text(
            "Status: $gnssStatus",
            style = MaterialTheme.typography.bodySmall,
            color = if (gnssConnected) Color(0xFF2E7D32) else MaterialTheme.colorScheme.secondary,
            modifier = Modifier.padding(vertical = 4.dp),
        )
    }
    if (s.gnssMode == "bt") {
        if (Build.VERSION.SDK_INT >= 31 && !br.geomaps.location.ExternalGnss.hasBtPermission(ctx)) {
            OutlinedButton(onClick = { btPermLauncher.launch(Manifest.permission.BLUETOOTH_CONNECT) }) { Text("Autorizar Bluetooth") }
        } else {
            if (btDevices.isEmpty()) {
                Text("Nenhum aparelho Bluetooth pareado. Pareie o receptor GNSS nas configurações do Android.", style = MaterialTheme.typography.labelSmall, color = Color.Gray)
            } else {
                for ((name, addr) in btDevices) {
                    Row(
                        Modifier.fillMaxWidth().clickable { vm.saveExternalGnss("bt", addr, name, tcpHost, tcpPort.toIntOrNull() ?: 10110) },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(s.gnssBtAddress == addr, { vm.saveExternalGnss("bt", addr, name, tcpHost, tcpPort.toIntOrNull() ?: 10110) })
                        Column {
                            Text(name, fontWeight = FontWeight.Medium)
                            Text(addr, style = MaterialTheme.typography.labelSmall, color = Color.Gray)
                        }
                    }
                }
            }
            TextButton(onClick = { btDevices = br.geomaps.location.ExternalGnss.pairedDevices(ctx) }) { Text("Atualizar lista pareada") }
        }
    }
    if (s.gnssMode == "tcp") {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(tcpHost, { tcpHost = it }, label = { Text("Host / IP") }, placeholder = { Text("192.168.4.1") }, singleLine = true, modifier = Modifier.weight(2f))
            NumField("Porta", tcpPort, Modifier.weight(1f)) { tcpPort = it }
        }
        Button(
            onClick = { vm.saveExternalGnss("tcp", s.gnssBtAddress, s.gnssBtName, tcpHost, tcpPort.toIntOrNull() ?: 10110) },
            modifier = Modifier.padding(top = 6.dp),
        ) { Text("Conectar TCP NMEA") }
    }
}

/** Seção "Sincronização com o Google Drive" das configurações. */
@Composable
fun SyncSettings(vm: MainViewModel, s: Settings) {
    val sync by vm.syncState.collectAsStateWithLifecycle()
    val authLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { res ->
        vm.onSyncAuthResult(res.resultCode, res.data)
    }
    fun connect() = vm.startSyncSignIn { pi ->
        authLauncher.launch(androidx.activity.result.IntentSenderRequest.Builder(pi.intentSender).build())
    }
    SectionTitle("Sincronização com o Google Drive")
    Text("Mantém os projetos de Meus Mapas iguais em todos os aparelhos conectados à mesma conta Google. Os dados ficam numa pasta oculta do GeoMaps no seu Drive.",
        style = MaterialTheme.typography.bodySmall)
    Gap(6)
    if (s.syncAccount.isBlank()) {
        Button(onClick = { connect() }) { Text("Conectar conta Google") }
    } else {
        Text("Conta: ${s.syncAccount}", fontWeight = FontWeight.SemiBold)
        val last = if (sync.lastSync > 0) SimpleDateFormat("dd/MM/yyyy HH:mm", Locale("pt", "BR")).format(sync.lastSync) else "nunca"
        Text(
            when {
                sync.running -> "Sincronizando…"
                sync.error != null -> sync.error!!
                else -> "Última sincronização: $last"
            },
            style = MaterialTheme.typography.bodySmall,
            color = if (sync.error != null) MaterialTheme.colorScheme.error else Color.Gray,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 4.dp)) {
            Button(onClick = { vm.syncNow() }, enabled = !sync.running) { Text("Sincronizar agora") }
            if (sync.needsSignIn) OutlinedButton(onClick = { connect() }) { Text("Reconectar") }
            TextButton(onClick = {
                vm.dialog.value = Dialog.Confirm("Desligar sincronização", "Os projetos continuam neste aparelho e no Drive, mas deixam de ser sincronizados.") { vm.disconnectSync() }
            }) { Text("Desligar") }
        }
        Text("Sincroniza ao abrir o app, alguns segundos após cada alteração e quando você toca em Sincronizar. Se o mesmo projeto for editado em dois aparelhos antes de sincronizar, as duas versões são mantidas (a deste aparelho fica como \"(conflito …)\").",
            style = MaterialTheme.typography.labelSmall, color = Color.Gray)
    }
}

// ====================================================================== Offline

@Composable
fun OfflineScreen(vm: MainViewModel) {
    val areas by vm.offline.areas.collectAsStateWithLifecycle()
    val progress by vm.offline.progress.collectAsStateWithLifecycle()
    val s by vm.settings.collectAsStateWithLifecycle()
    val total = areas.sumOf { it.size }
    FullScreen("Mapas offline e MDE", { vm.screen.value = Screen.NONE }) {
        Column(Modifier.padding(12.dp)) {
            Text("Ocupado: ${"%.1f".format(Locale.US, total / 1e6)} MB de ${s.cacheLimitMb} MB")
            LinearProgressIndicator(progress = { (total / (s.cacheLimitMb * 1048576.0)).toFloat().coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp))
            Text("Novo download de mapa", fontWeight = FontWeight.SemiBold)
            ScrollRow {
                OutlinedButton(onClick = { vm.startPickArea("map", false) }) { Text("Retângulo") }
                OutlinedButton(onClick = { vm.startPickArea("map", true) }) { Text("Área livre") }
                OutlinedButton(onClick = { vm.pickVisibleArea("map") }) { Text("Tela atual") }
            }
            Text("Novo download do modelo de elevação", fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 6.dp))
            ScrollRow {
                OutlinedButton(onClick = { vm.startPickArea("dem", false) }) { Text("Retângulo") }
                OutlinedButton(onClick = { vm.pickVisibleArea("dem") }) { Text("Tela atual") }
            }
            TextButton(onClick = { vm.offline.clearAmbientCache { vm.toast(it) } }) { Text("Limpar cache de navegação online") }
            Text("Google: somente online. Esri: download oficial com chave ArcGIS. OSM: offline pelo mapa vetorial. Ao passar do limite, as áreas mais antigas são apagadas.",
                style = MaterialTheme.typography.labelSmall, color = Color.Gray)
        }
        HorizontalDivider()
        LazyColumn(Modifier.fillMaxSize()) {
            items(areas, key = { it.id }) { a ->
                val p = progress[a.id]
                Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(a.name, fontWeight = FontWeight.SemiBold)
                        val kind = when (a.kind) { "dem" -> "MDE ${if (a.source == "srtm") "SRTM" else "Copernicus"}"; "vector" -> "OSM vetorial"; else -> vm.allBases().firstOrNull { it.id == a.source }?.name ?: a.source }
                        Text("$kind · ${if (a.kind != "dem") "zoom ${a.minZoom}–${a.maxZoom} · " else ""}${"%.1f".format(Locale.US, a.size / 1e6)} MB · ${a.status}",
                            style = MaterialTheme.typography.bodySmall)
                        Text(SimpleDateFormat("dd/MM/yyyy HH:mm", Locale("pt", "BR")).format(a.created), style = MaterialTheme.typography.labelSmall, color = Color.Gray)
                        if (p != null) {
                            LinearProgressIndicator(progress = { if (p.total > 0) (p.done.toFloat() / p.total).coerceIn(0f, 1f) else 0f }, modifier = Modifier.fillMaxWidth().padding(top = 4.dp))
                            Text("${p.done}/${p.total}" + (if (p.failed > 0) " · ${p.failed} falhas" else "") + if (p.message.isNotEmpty()) " · ${p.message}" else "",
                                style = MaterialTheme.typography.labelSmall)
                        }
                    }
                    if (p != null) {
                        TextButton(onClick = { vm.offline.cancel(a.id) }) { Text("Parar") }
                    } else {
                        TextButton(onClick = { vm.map.fit(listOf(br.geomaps.core.Coord(a.minLat, a.minLon), br.geomaps.core.Coord(a.maxLat, a.maxLon))); vm.screen.value = Screen.NONE }) { Text("Ver") }
                    }
                    IconButton(onClick = {
                        vm.dialog.value = Dialog.Confirm("Excluir área offline", "Apagar \"${a.name}\"?") { vm.offline.delete(a) { vm.applyBase() } }
                    }) { Icon(Icons.Default.Delete, "Excluir") }
                }
                HorizontalDivider()
            }
        }
    }
}

// ====================================================================== Camadas personalizadas (XYZ / WMS / MBTiles)

@Composable
fun CustomLayersScreen(vm: MainViewModel) {
    val sources by vm.customSources.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    var showAdd by remember { mutableStateOf(false) }
    var mbTilesAsOverlay by remember { mutableStateOf(true) }
    val pickMbTiles = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.importMbTiles(uri, asOverlay = mbTilesAsOverlay)
    }

    FullScreen("Camadas personalizadas", { vm.screen.value = Screen.NONE }, actions = {
        IconButton(onClick = { showAdd = true }) { Icon(Icons.Default.Add, "Nova camada", tint = Color.White) }
    }) {
        Column(Modifier.padding(12.dp)) {
            Text("Adicione camadas WMS, XYZ (tiles) ou ortomosaicos/mapas locais em MBTiles como mapa base ou sobreposição com transparência.",
                style = MaterialTheme.typography.bodySmall)
            Gap(8)
            ScrollRow {
                Button(onClick = { showAdd = true }) { Text("+ XYZ / WMS") }
                OutlinedButton(onClick = { mbTilesAsOverlay = true; pickMbTiles.launch(arrayOf("*/*")) }) { Text("Importar MBTiles (sobreposição)") }
                OutlinedButton(onClick = { mbTilesAsOverlay = false; pickMbTiles.launch(arrayOf("*/*")) }) { Text("MBTiles (base)") }
            }
        }
        HorizontalDivider()
        if (sources.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                Text("Nenhuma camada personalizada adicionada ainda.", color = Color.Gray)
            }
        } else {
            LazyColumn(Modifier.fillMaxSize()) {
                items(sources, key = { it.id }) { src ->
                    val isBaseSelected = !src.overlay && settings.baseMap == "custom_${src.id}"
                    val isOverlayOn = src.overlay && src.id in settings.activeOverlays
                    Column(Modifier.fillMaxWidth().padding(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (src.overlay) {
                                Switch(checked = isOverlayOn, onCheckedChange = { vm.toggleOverlay(src.id, it) })
                            } else {
                                RadioButton(selected = isBaseSelected, onClick = { vm.setBase("custom_${src.id}"); vm.toast("Mapa base: ${src.name}") })
                            }
                            Spacer(Modifier.width(8.dp))
                            Column(Modifier.weight(1f)) {
                                Text(src.name, fontWeight = FontWeight.SemiBold)
                                val role = if (src.overlay) "Sobreposição" else "Mapa base"
                                Text("${src.type.uppercase()} · $role · zoom ${src.minZoom}–${src.maxZoom}", style = MaterialTheme.typography.bodySmall, color = Color.Gray)
                            }
                            if (src.type.equals("mbtiles", true)) {
                                TextButton(onClick = { vm.zoomToMbTiles(src) }) { Text("Ver") }
                            }
                            IconButton(onClick = {
                                vm.dialog.value = Dialog.Confirm("Remover camada", "Excluir \"${src.name}\"?") { vm.deleteCustomSource(src) }
                            }) { Icon(Icons.Default.Delete, "Excluir") }
                        }
                        if (src.overlay) {
                            var op by remember(src.id, src.opacity) { mutableStateOf(src.opacity) }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("Opacidade: ${(op * 100).toInt()}%", style = MaterialTheme.typography.labelSmall, modifier = Modifier.width(105.dp))
                                Slider(
                                    value = op,
                                    onValueChange = { op = it },
                                    onValueChangeFinished = { vm.setCustomOpacity(src, op) },
                                    valueRange = 0.1f..1f,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                    HorizontalDivider()
                }
            }
        }
    }

    if (showAdd) {
        var name by remember { mutableStateOf("") }
        var type by remember { mutableStateOf("xyz") }
        var url by remember { mutableStateOf("") }
        var layers by remember { mutableStateOf("") }
        var maxZ by remember { mutableStateOf("19") }
        var overlay by remember { mutableStateOf(true) }
        var allowOffline by remember { mutableStateOf(false) }
        FormDialog("Nova camada XYZ / WMS", { showAdd = false }, "Salvar", onConfirm = {
            if (name.isBlank() || url.isBlank()) {
                vm.toast("Informe nome e URL")
            } else if (type == "wms" && layers.isBlank() && !url.contains("{bbox-epsg-3857}", true)) {
                vm.toast("Informe o nome da camada (LAYERS) do WMS")
            } else {
                vm.saveCustomSource(
                    Db.CustomSource(
                        name = name.trim(),
                        type = type,
                        url = url.trim(),
                        layers = layers.trim(),
                        maxZoom = (maxZ.toIntOrNull() ?: 19).coerceIn(1, 22),
                        overlay = overlay,
                        opacity = if (overlay) 0.75f else 1f,
                        allowOffline = allowOffline,
                    ),
                )
                showAdd = false
            }
        }) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(type == "xyz", { type = "xyz" }, label = { Text("XYZ Tiles") })
                FilterChip(type == "wms", { type = "wms" }, label = { Text("WMS (EPSG:3857)") })
            }
            OutlinedTextField(name, { name = it }, label = { Text("Nome") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(
                url, { url = it },
                label = { Text(if (type == "wms") "URL base do WMS" else "URL do tile ({z}/{x}/{y})") },
                placeholder = { Text(if (type == "wms") "https://servidor/geoserver/wms" else "https://servidor/tiles/{z}/{x}/{y}.png") },
                modifier = Modifier.fillMaxWidth(),
            )
            if (type == "wms") {
                OutlinedTextField(layers, { layers = it }, label = { Text("Camada (parâmetro LAYERS)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            }
            NumField("Zoom máximo", maxZ, Modifier.fillMaxWidth()) { maxZ = it }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Switch(overlay, { overlay = it }); Spacer(Modifier.width(8.dp)); Text("Usar como sobreposição (acima do mapa base)")
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Switch(allowOffline, { allowOffline = it }); Spacer(Modifier.width(8.dp)); Text("Permitir download offline")
            }
        }
    }
}

// ====================================================================== Versões

@Composable
fun VersionsScreen(vm: MainViewModel) {
    val pid by vm.screenArg.collectAsStateWithLifecycle()
    val tick by vm.versionsTick.collectAsStateWithLifecycle()
    var versions by remember { mutableStateOf(emptyList<Db.Version>()) }
    LaunchedEffect(pid, tick) {
        versions = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { vm.app.db.versions(pid) }
    }
    val name = vm.projects.value.firstOrNull { it.id == pid }?.name ?: ""
    FullScreen("Versões: $name", { vm.screen.value = Screen.PROJECTS }, actions = {
        TextButton(onClick = { vm.snapshot(pid, "Ponto de restauração manual") }) { Text("Salvar agora", color = Color.White) }
    }) {
        Text("Pontos de restauração do projeto (mantidos os 30 mais recentes). Restaurar substitui os elementos atuais — uma cópia do estado atual é salva antes.",
            style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(12.dp))
        LazyColumn {
            items(versions, key = { it.id }) { v ->
                Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(v.label, fontWeight = FontWeight.SemiBold)
                        Text(SimpleDateFormat("dd/MM/yyyy HH:mm:ss", Locale("pt", "BR")).format(v.created) + " · ${v.count} elemento(s)", style = MaterialTheme.typography.bodySmall)
                    }
                    TextButton(onClick = {
                        vm.dialog.value = Dialog.Confirm("Restaurar versão", "Restaurar \"${v.label}\"?") { vm.restoreVersion(pid, v.id) }
                    }) { Text("Restaurar") }
                    IconButton(onClick = { vm.deleteVersion(v.id) }) { Icon(Icons.Default.Delete, "Excluir") }
                }
                HorizontalDivider()
            }
        }
    }
}

// ====================================================================== Formulário de atributos

@Composable
fun FormScreen(vm: MainViewModel) {
    val pid by vm.screenArg.collectAsStateWithLifecycle()
    val project = vm.projects.value.firstOrNull { it.id == pid } ?: return
    val fields = remember(pid) { mutableStateListOf<FormField>().apply { addAll(project.form) } }
    var editIdx by remember { mutableStateOf<Int?>(null) }
    FullScreen("Formulário: ${project.name}", { vm.screen.value = Screen.PROJECTS }, actions = {
        TextButton(onClick = { vm.updateProject(project.copy(form = fields.toList())); vm.toast("Formulário salvo"); vm.screen.value = Screen.PROJECTS }) { Text("Salvar", color = Color.White) }
    }) {
        Text("Campos preenchidos ao criar ou editar elementos deste projeto.", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(12.dp))
        LazyColumn(Modifier.weight(1f)) {
            items(fields.size) { i ->
                val f = fields[i]
                Row(Modifier.fillMaxWidth().clickable { editIdx = i }.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(f.name + if (f.required) " *" else "", fontWeight = FontWeight.SemiBold)
                        Text(f.type.label + if (f.type == FieldType.CHOICE) ": " + f.options.joinToString(", ") else "", style = MaterialTheme.typography.bodySmall)
                    }
                    IconButton(onClick = { fields.removeAt(i) }) { Icon(Icons.Default.Delete, "Remover") }
                }
                HorizontalDivider()
            }
        }
        Button(onClick = { fields.add(FormField("Campo ${fields.size + 1}")); editIdx = fields.size - 1 }, modifier = Modifier.padding(12.dp)) { Text("Adicionar campo") }
    }
    editIdx?.let { i ->
        val f = fields.getOrNull(i) ?: return@let
        var name by remember(i) { mutableStateOf(f.name) }
        var type by remember(i) { mutableStateOf(f.type) }
        var opts by remember(i) { mutableStateOf(f.options.joinToString("\n")) }
        var req by remember(i) { mutableStateOf(f.required) }
        FormDialog("Campo", { editIdx = null }, "OK", onConfirm = {
            fields[i] = FormField(name.trim().ifEmpty { "Campo" }, type, opts.lines().map { it.trim() }.filter { it.isNotEmpty() }, req)
            editIdx = null
        }) {
            OutlinedTextField(name, { name = it }, label = { Text("Nome do campo") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            for (t in FieldType.entries) Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { type = t }) { RadioButton(type == t, { type = t }); Text(t.label) }
            if (type == FieldType.CHOICE) OutlinedTextField(opts, { opts = it }, label = { Text("Opções (uma por linha)") }, modifier = Modifier.fillMaxWidth(), minLines = 3)
            Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(req, { req = it }); Text("Obrigatório") }
        }
    }
}

// ====================================================================== Sobre

@Composable
fun AboutScreen(vm: MainViewModel) {
    FullScreen("Sobre o GeoMaps", { vm.screen.value = Screen.NONE }) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
            Text("GeoMaps ${br.geomaps.BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.primary)
            Text("Gestão de dados espaciais e edição avançada de KML, KMZ, GPX e Shapefile.")
            OutlinedButton(onClick = { vm.playUpdateCheck?.invoke(true) }, modifier = Modifier.padding(top = 8.dp)) { Text("Verificar atualizações no Google Play") }
            SectionTitle("Fontes de dados")
            Text("• OpenStreetMap © colaboradores do OSM (ODbL)\n• OpenFreeMap / OpenMapTiles (mapa vetorial)\n• OpenTopoMap (CC-BY-SA)\n• Esri World Imagery © Esri e fornecedores\n• Google Map Tiles API © Google (somente online)\n• Copernicus DEM GLO-30 © DLR/Airbus, ESA\n• SRTM (NASA/USGS) via AWS Terrain Tiles",
                style = MaterialTheme.typography.bodySmall)
            SectionTitle("Bibliotecas")
            Text("MapLibre Native (BSD), JTS Topology Suite (EPL/EDL), AndroidX e Jetpack Compose (Apache 2.0).", style = MaterialTheme.typography.bodySmall)
            SectionTitle("Dicas")
            Text("• Toque longo no mapa cria um ponto ali.\n• Na edição de vértices escolha Mover, Inserir ou Excluir; o toque no mapa (ou a mira com \"+ Centro\") funciona como na criação de trilhas.\n• Para mesclar, toque em \"Mesclar\" numa trilha e depois nas outras trilhas no mapa.\n• Toque num atributo do ponto para copiá-lo.\n• Toque na coordenada (canto superior direito) para abrir o conversor.",
                style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.height(16.dp))
            Box(Modifier.size(1.dp))
        }
    }
}

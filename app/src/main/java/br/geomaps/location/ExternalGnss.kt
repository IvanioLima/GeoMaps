package br.geomaps.location

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothSocket
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import br.geomaps.core.NmeaFix
import br.geomaps.core.NmeaParser
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.Closeable
import java.io.InputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.util.UUID

/**
 * Cliente de receptor GNSS externo (NMEA 0183) com suporte a:
 *  - Bluetooth clássico (perfil serial SPP / RFCOMM)
 *  - TCP/IP NMEA (host:porta — receptores RTK Wi-Fi, RTKLIB, SW Maps Bridge etc.)
 *
 * Mantém reconexão automática com backoff exponencial enquanto ativo.
 */
class ExternalGnss(private val context: Context) {
    companion object {
        val SPP: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")

        fun hasBtPermission(context: Context): Boolean =
            Build.VERSION.SDK_INT < 31 ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

        @SuppressLint("MissingPermission")
        fun pairedDevices(context: Context): List<Pair<String, String>> {
            if (!hasBtPermission(context)) return emptyList()
            return runCatching {
                val bm = context.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
                bm.adapter?.bondedDevices?.map { (it.name ?: it.address) to it.address }?.sortedBy { it.first } ?: emptyList()
            }.getOrDefault(emptyList())
        }
    }

    var onFix: ((NmeaFix) -> Unit)? = null
    var onStatus: ((String?) -> Unit)? = null

    private val _connected = MutableStateFlow(false)
    val connected: StateFlow<Boolean> = _connected
    private val _status = MutableStateFlow("Desconectado")
    val status: StateFlow<String> = _status

    @Volatile private var active = false
    @Volatile private var resource: Closeable? = null
    private var thread: Thread? = null

    private fun updateStatus(msg: String, isConn: Boolean) {
        _connected.value = isConn
        _status.value = msg
        onStatus?.invoke(msg)
    }

    @SuppressLint("MissingPermission")
    fun connectBluetooth(address: String, label: String = address) {
        disconnect()
        if (address.isBlank()) return
        if (!hasBtPermission(context)) {
            updateStatus("Permissão de Bluetooth necessária", false)
            return
        }
        active = true
        updateStatus("Conectando Bluetooth ($label)…", false)
        thread = Thread({
            loopRead("Bluetooth ($label)") {
                val bm = context.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
                val adapter: BluetoothAdapter = bm.adapter ?: throw IllegalStateException("Bluetooth indisponível")
                val dev: BluetoothDevice = adapter.getRemoteDevice(address)
                runCatching { adapter.cancelDiscovery() }
                val sock: BluetoothSocket = runCatching { dev.createRfcommSocketToServiceRecord(SPP).also { it.connect() } }
                    .getOrElse { dev.createInsecureRfcommSocketToServiceRecord(SPP).also { it.connect() } }
                sock to sock.inputStream
            }
        }, "geomaps-gnss-bt").apply { isDaemon = true; start() }
    }

    fun connectTcp(host: String, port: Int) {
        disconnect()
        val h = host.trim()
        if (h.isBlank() || port !in 1..65535) return
        active = true
        updateStatus("Conectando TCP ($h:$port)…", false)
        thread = Thread({
            loopRead("TCP ($h:$port)") {
                val sock = Socket()
                sock.connect(InetSocketAddress(h, port), 8000)
                sock.soTimeout = 15000
                sock to sock.getInputStream()
            }
        }, "geomaps-gnss-tcp").apply { isDaemon = true; start() }
    }

    private fun loopRead(label: String, open: () -> Pair<Closeable, InputStream>) {
        val parser = NmeaParser()
        var attempt = 0
        while (active) {
            try {
                val (res, ins) = open()
                resource = res
                attempt = 0
                updateStatus("GNSS externo conectado: $label", true)
                val reader = ins.bufferedReader(Charsets.US_ASCII)
                while (active) {
                    val line = reader.readLine() ?: break
                    parser.feed(line)?.let { fix -> onFix?.invoke(fix) }
                }
            } catch (e: Exception) {
                if (!active) break
                attempt++
                updateStatus("GNSS externo ($label): ${e.message ?: "falha na conexão"} — reconectando…", false)
                try {
                    Thread.sleep((2000L * attempt).coerceAtMost(15_000L))
                } catch (_: InterruptedException) {
                    break
                }
            } finally {
                runCatching { resource?.close() }
                resource = null
                if (active) _connected.value = false
            }
        }
    }

    fun disconnect() {
        active = false
        runCatching { resource?.close() }
        resource = null
        thread?.interrupt()
        thread = null
        _connected.value = false
        _status.value = "Desconectado"
        onStatus?.invoke(null)
    }
}

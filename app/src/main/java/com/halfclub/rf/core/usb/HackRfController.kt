package com.halfclub.rf.core.usb

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager
import android.hardware.usb.UsbRequest
import androidx.core.content.ContextCompat
import com.halfclub.rf.core.model.FrequencyMath
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import java.nio.ByteBuffer
import java.util.concurrent.TimeoutException
import kotlin.coroutines.resume

enum class RadioFamily(val label: String) {
    HackRf("HackRF"),
    Airspy("Airspy"),
    PlutoSdr("PlutoSDR"),
    RtlSdr("RTL-SDR"),
}

data class DetectedSdr(
    val name: String,
    val family: RadioFamily,
    val device: UsbDevice,
    val vid: Int = device.vendorId,
    val pid: Int = device.productId,
)

sealed interface UsbSessionState {
    data object Detached : UsbSessionState
    data class Attached(val radio: DetectedSdr, val hasPermission: Boolean) : UsbSessionState
    data class Connected(val radio: DetectedSdr, val firmware: String?) : UsbSessionState
    data class StreamingRx(val radio: DetectedSdr, val sampleRateHz: Int, val centerHz: Long) : UsbSessionState
    data class Error(val message: String) : UsbSessionState
}

/**
 * Recognized USB VID/PID catalog matching `res/xml/usb_devices.xml`.
 */
object SdrDeviceCatalog {
    const val HACKRF_VID = 0x1D50
    val HACKRF_PIDS = mapOf(
        0x6089 to "HackRF One",
        0x604B to "HackRF Jawbreaker",
        0xCC15 to "rad1o",
    )
    const val AIRSPY_PID = 0x60A1
    const val PLUTO_VID = 0x0456
    const val PLUTO_PID = 0xB673

    private val RTL_SDR_IDS = setOf(
        0x0BDA to 0x2832, 0x0BDA to 0x2838, 0x0413 to 0x6680, 0x0413 to 0x6F0F,
        0x0458 to 0x707F, 0x0CCD to 0x00A9, 0x0CCD to 0x00B3, 0x0CCD to 0x00B4,
        0x0CCD to 0x00B5, 0x0CCD to 0x00B7, 0x0CCD to 0x00B8, 0x0CCD to 0x00B9,
        0x0CCD to 0x00C0, 0x0CCD to 0x00C6, 0x0CCD to 0x00D3, 0x0CCD to 0x00D7,
        0x0CCD to 0x00E0, 0x1554 to 0x5020, 0x15F4 to 0x0131, 0x15F4 to 0x0133,
        0x185B to 0x0620, 0x185B to 0x0650, 0x185B to 0x0680, 0x1B80 to 0xD393,
        0x1B80 to 0xD394, 0x1B80 to 0xD395, 0x1B80 to 0xD397, 0x1B80 to 0xD398,
        0x1B80 to 0xD39D, 0x1B80 to 0xD3A4, 0x1B80 to 0xD3A8, 0x1B80 to 0xD3AF,
        0x1B80 to 0xD3B0, 0x1D19 to 0x1101, 0x1D19 to 0x1102, 0x1D19 to 0x1103,
        0x1D19 to 0x1104, 0x1F4D to 0xA803, 0x1F4D to 0xB803, 0x1F4D to 0xC803,
        0x1F4D to 0xD286, 0x1F4D to 0xD803,
    )

    fun identify(device: UsbDevice): DetectedSdr? {
        val vid = device.vendorId
        val pid = device.productId
        return when {
            vid == HACKRF_VID && pid in HACKRF_PIDS -> {
                val baseName = HACKRF_PIDS.getValue(pid)
                val label = if (pid == 0x6089 && device.productName?.contains("Pro", ignoreCase = true) == true) {
                    "HackRF Pro"
                } else {
                    baseName
                }
                DetectedSdr(label, RadioFamily.HackRf, device)
            }
            vid == HACKRF_VID && pid == AIRSPY_PID ->
                DetectedSdr(device.productName ?: "Airspy", RadioFamily.Airspy, device)
            vid == PLUTO_VID && pid == PLUTO_PID ->
                DetectedSdr("PlutoSDR", RadioFamily.PlutoSdr, device)
            (vid to pid) in RTL_SDR_IDS ->
                DetectedSdr(device.productName ?: "RTL-SDR", RadioFamily.RtlSdr, device)
            else -> null
        }
    }
}

/**
 * High-depth async USB driver for HackRF One / HackRF Pro / Jawbreaker / rad1o.
 * Improvements over reference implementations:
 *  - Claims interface once on open (not per control transfer like hackrf_android).
 *  - 16 x 131 KB direct ByteBuffer USB requests (~2 MB in flight, 4x deeper than All-Radio-Tools).
 *  - Safe cancel -> drain stale completions -> close teardown (prevents SIGABRT on reopen).
 *  - Zero DSP executed on the USB reader thread; hands raw cs8 blocks straight to native ring.
 */
class HackRfDevice private constructor(
    private val conn: UsbDeviceConnection,
    private val iface: UsbInterface,
    private val epIn: UsbEndpoint,
    private val epOut: UsbEndpoint?,
) {
    @Volatile private var streaming = false
    @Volatile private var closed = false
    private var rxThread: Thread? = null

    private fun controlOut(request: Int, value: Int, index: Int, data: ByteArray? = null): Boolean {
        if (closed) return false
        return runCatching {
            conn.controlTransfer(TYPE_OUT, request, value, index, data, data?.size ?: 0, CTRL_TIMEOUT_MS) >= (data?.size ?: 0)
        }.getOrDefault(false)
    }

    private fun controlIn(request: Int, value: Int, index: Int, length: Int): ByteArray? {
        if (closed) return null
        val buf = ByteArray(length)
        val n = runCatching {
            conn.controlTransfer(TYPE_IN, request, value, index, buf, length, CTRL_TIMEOUT_MS)
        }.getOrDefault(-1)
        return if (n < 0) null else buf.copyOf(n)
    }

    private fun le32(a: Long, b: Long): ByteArray = ByteArray(8) { i ->
        val v = if (i < 4) a else b
        (v shr (8 * (i % 4))).toByte()
    }

    fun readVersion(): String? =
        controlIn(REQ_VERSION_STRING_READ, 0, 0, 255)
            ?.toString(Charsets.US_ASCII)
            ?.trim { it <= ' ' }

    fun setFrequency(hz: Long): Boolean =
        controlOut(REQ_SET_FREQ, 0, 0, le32(hz / 1_000_000L, hz % 1_000_000L))

    fun setSampleRate(sampleRateHz: Int): Boolean {
        val filterHz = FrequencyMath.hackRfFilterFor(sampleRateHz)
        return controlOut(REQ_SAMPLE_RATE_SET, 0, 0, le32(sampleRateHz.toLong(), 1L)) &&
            controlOut(REQ_BASEBAND_FILTER_BW_SET, filterHz and 0xFFFF, filterHz ushr 16)
    }

    fun setLnaGain(db: Int): Boolean =
        (controlIn(REQ_SET_LNA_GAIN, 0, FrequencyMath.quantizeLnaGain(db), 1)?.firstOrNull()?.toInt() ?: 0) != 0

    fun setVgaGain(db: Int): Boolean =
        (controlIn(REQ_SET_VGA_GAIN, 0, FrequencyMath.quantizeVgaGain(db), 1)?.firstOrNull()?.toInt() ?: 0) != 0

    fun setTxVgaGain(db: Int): Boolean =
        (controlIn(REQ_SET_TXVGA_GAIN, 0, FrequencyMath.quantizeTxGain(db), 1)?.firstOrNull()?.toInt() ?: 0) != 0

    fun setAmp(enabled: Boolean): Boolean =
        controlOut(REQ_AMP_ENABLE, if (enabled) 1 else 0, 0)

    fun setBiasTee(enabled: Boolean): Boolean =
        controlOut(REQ_ANTENNA_ENABLE, if (enabled) 1 else 0, 0)

    fun canTransmit(): Boolean = epOut != null

    fun startRx(onChunk: (ByteArray, Int) -> Unit, onError: (String) -> Unit): Boolean {
        if (closed) {
            onError("USB device is closed")
            return false
        }
        if (streaming) return true
        if (!controlOut(REQ_SET_TRANSCEIVER_MODE, MODE_RECEIVE, 0)) {
            onError("HackRF rejected RX mode")
            return false
        }
        streaming = true
        rxThread = Thread({
            val reqs = List(TRANSFERS) { UsbRequest().apply { initialize(conn, epIn) } }
            val bufs = List(TRANSFERS) { ByteBuffer.allocateDirect(TRANSFER_SIZE) }
            val scratch = ByteArray(TRANSFER_SIZE)
            reqs.forEachIndexed { i, req ->
                req.clientData = i
                req.queue(bufs[i])
            }
            var timeouts = 0
            try {
                while (streaming) {
                    val req = try {
                        waitOwn(1000L)
                    } catch (_: TimeoutException) {
                        if (++timeouts >= 4) {
                            onError("HackRF USB stream timed out")
                            break
                        }
                        continue
                    }
                    if (req == null) {
                        onError("USB connection lost")
                        break
                    }
                    timeouts = 0
                    val idx = req.clientData as? Int ?: continue
                    val buf = bufs[idx]
                    val len = buf.position()
                    buf.flip()
                    if (len > 0) {
                        buf.get(scratch, 0, len)
                    }
                    buf.clear()
                    if (streaming) req.queue(buf)
                    if (len > 0) onChunk(scratch, len)
                }
            } catch (e: Exception) {
                if (streaming) onError(e.message ?: "USB stream error")
            } finally {
                retireRequests(reqs)
            }
        }, "halfclubrf-usb-rx").apply {
            priority = Thread.MAX_PRIORITY
            start()
        }
        return true
    }

    private fun waitOwn(timeoutMs: Long): UsbRequest? {
        var stale = 0
        while (true) {
            try {
                return conn.requestWait(timeoutMs)
            } catch (e: NullPointerException) {
                if (++stale > 32) throw e
            }
        }
    }

    /** Cancel, drain stale completions, then close so subsequent streams never SIGABRT. */
    private fun retireRequests(reqs: List<UsbRequest>) {
        reqs.forEach { runCatching { it.cancel() } }
        var left = reqs.size + 4
        while (left-- > 0) {
            val done = try {
                conn.requestWait(120L)
            } catch (_: TimeoutException) {
                break
            } catch (_: Exception) {
                continue
            }
            if (done == null) break
        }
        reqs.forEach { runCatching { it.close() } }
    }

    fun stopRx() {
        streaming = false
        val t = rxThread
        rxThread = null
        if (t != null && t !== Thread.currentThread()) {
            runCatching { t.join(1500L) }
        }
        if (!closed) {
            runCatching { controlOut(REQ_SET_TRANSCEIVER_MODE, MODE_OFF, 0) }
        }
    }

    fun close() {
        if (closed) return
        stopRx()
        runCatching { setBiasTee(false) }
        closed = true
        runCatching { conn.releaseInterface(iface) }
        runCatching { conn.close() }
    }

    companion object {
        private const val TYPE_OUT = UsbConstants.USB_TYPE_VENDOR or UsbConstants.USB_DIR_OUT
        private const val TYPE_IN = UsbConstants.USB_TYPE_VENDOR or UsbConstants.USB_DIR_IN
        private const val CTRL_TIMEOUT_MS = 500
        private const val TRANSFERS = 16
        private const val TRANSFER_SIZE = 131_072 // 16 * 128 KB = 2 MB in flight

        private const val REQ_SET_TRANSCEIVER_MODE = 1
        private const val REQ_SAMPLE_RATE_SET = 6
        private const val REQ_BASEBAND_FILTER_BW_SET = 7
        private const val REQ_VERSION_STRING_READ = 15
        private const val REQ_SET_FREQ = 16
        private const val REQ_AMP_ENABLE = 17
        private const val REQ_SET_LNA_GAIN = 19
        private const val REQ_SET_VGA_GAIN = 20
        private const val REQ_SET_TXVGA_GAIN = 21
        private const val REQ_ANTENNA_ENABLE = 23

        private const val MODE_OFF = 0
        private const val MODE_RECEIVE = 1

        fun open(manager: UsbManager, device: UsbDevice): HackRfDevice? {
            if (device.interfaceCount <= 0) return null
            val iface = device.getInterface(0)
            var epIn: UsbEndpoint? = null
            var epOut: UsbEndpoint? = null
            for (i in 0 until iface.endpointCount) {
                val ep = iface.getEndpoint(i)
                if (ep.type == UsbConstants.USB_ENDPOINT_XFER_BULK) {
                    if (ep.direction == UsbConstants.USB_DIR_IN) epIn = ep
                    else if (ep.direction == UsbConstants.USB_DIR_OUT) epOut = ep
                }
            }
            val input = epIn ?: return null
            val conn = manager.openDevice(device) ?: return null
            if (!conn.claimInterface(iface, true)) {
                conn.close()
                return null
            }
            return HackRfDevice(conn, iface, input, epOut)
        }
    }
}

/**
 * Monitors USB attach/detach events and requests no-root Android USB Host permission.
 */
class UsbRepository(private val context: Context) {
    private val manager: UsbManager? = context.getSystemService(UsbManager::class.java)

    val detectedRadio: Flow<DetectedSdr?> = callbackFlow {
        val scan = {
            val all = manager?.deviceList?.values.orEmpty()
            // Prioritize HackRF first, then Airspy, PlutoSDR, RTL-SDR.
            val hit = all.mapNotNull { SdrDeviceCatalog.identify(it) }
                .minByOrNull { it.family.ordinal }
            trySend(hit)
        }
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                scan()
            }
        }
        val filter = IntentFilter().apply {
            addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
        }
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        val poll = launch {
            while (true) {
                scan()
                delay(2000L)
            }
        }
        awaitClose {
            poll.cancel()
            runCatching { context.unregisterReceiver(receiver) }
        }
    }.distinctUntilChanged { a, b -> a?.device?.deviceName == b?.device?.deviceName }

    fun hasPermission(radio: DetectedSdr): Boolean =
        manager?.hasPermission(radio.device) == true

    suspend fun requestPermission(radio: DetectedSdr): Boolean = suspendCancellableCoroutine { cont ->
        val m = manager ?: return@suspendCancellableCoroutine cont.resume(false)
        if (m.hasPermission(radio.device)) return@suspendCancellableCoroutine cont.resume(true)

        val action = "${context.packageName}.USB_PERMISSION"
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, intent: Intent) {
                val target = androidx.core.content.IntentCompat.getParcelableExtra(
                    intent,
                    UsbManager.EXTRA_DEVICE,
                    UsbDevice::class.java,
                )
                if (target != null && target.deviceName != radio.device.deviceName) return
                runCatching { context.unregisterReceiver(this) }
                if (cont.isActive) {
                    cont.resume(intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false))
                }
            }
        }
        ContextCompat.registerReceiver(context, receiver, IntentFilter(action), ContextCompat.RECEIVER_NOT_EXPORTED)
        val pi = PendingIntent.getBroadcast(
            context,
            radio.device.deviceId,
            Intent(action).setPackage(context.packageName),
            PendingIntent.FLAG_MUTABLE,
        )
        runCatching {
            m.requestPermission(radio.device, pi)
        }.onFailure {
            runCatching { context.unregisterReceiver(receiver) }
            if (cont.isActive) cont.resume(false)
        }
        cont.invokeOnCancellation { runCatching { context.unregisterReceiver(receiver) } }
    }

    fun openHackRf(radio: DetectedSdr): HackRfDevice? {
        val m = manager ?: return null
        if (radio.family != RadioFamily.HackRf) return null
        return HackRfDevice.open(m, radio.device)
    }
}

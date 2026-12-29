package com.halfclub.rf

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.halfclub.rf.core.dsp.NativeDspEngine
import com.halfclub.rf.core.model.FrequencyMath
import com.halfclub.rf.core.model.SdrSettings
import com.halfclub.rf.core.registry.SdrToolController
import com.halfclub.rf.core.registry.ToolCategory
import com.halfclub.rf.core.registry.ToolRegistry
import com.halfclub.rf.core.storage.CaptureMetadata
import com.halfclub.rf.core.storage.FreqmanEntry
import com.halfclub.rf.core.storage.FreqmanParser
import com.halfclub.rf.core.storage.MetadataWriters
import com.halfclub.rf.core.ui.WaterfallRing
import com.halfclub.rf.core.usb.DetectedSdr
import com.halfclub.rf.core.usb.HackRfDevice
import com.halfclub.rf.core.usb.RadioFamily
import com.halfclub.rf.core.usb.UsbSessionState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class CaptureItem(
    val file: File,
    val bytes: Long,
    val hasTxtSidecar: Boolean,
    val hasSigMfSidecar: Boolean,
)

data class SpectrumUiState(
    val spectrum: FloatArray? = null,
    val peakHold: FloatArray? = null,
    val noiseFloorDb: Float = -95f,
    val peakDb: Float = -95f,
    val peakFreqHz: Long = 433_920_000L,
    val zoom: Float = 1f,
    val peakHoldEnabled: Boolean = true,
    val running: Boolean = false,
    val droppedBytes: Long = 0L,
    val nativeLoaded: Boolean = false,
    val stepHz: Long = 100_000L,
)

data class RecordingUiState(
    val recording: Boolean = false,
    val activeFileName: String? = null,
    val bytesWritten: Long = 0L,
    val samplesWritten: Long = 0L,
    val statusMessage: String? = null,
)

class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val g = app as HalfClubApp
    val prefs = g.preferences
    val usbRepo = g.usbRepository
    val dsp = NativeDspEngine(fftSize = 1024, ringCapacityBytes = 8 * 1024 * 1024)
    val waterfall = WaterfallRing(width = 512, height = 180)
    val registry = ToolRegistry()

    val settings: StateFlow<SdrSettings> = prefs.settings
        .stateIn(viewModelScope, SharingStarted.Eagerly, SdrSettings())

    private val _usbState = MutableStateFlow<UsbSessionState>(UsbSessionState.Detached)
    val usbState: StateFlow<UsbSessionState> = _usbState.asStateFlow()

    private val _detected = MutableStateFlow<DetectedSdr?>(null)
    val detectedRadio: StateFlow<DetectedSdr?> = _detected.asStateFlow()

    private val _spectrumState = MutableStateFlow(SpectrumUiState(nativeLoaded = dsp.ready))
    val spectrumState: StateFlow<SpectrumUiState> = _spectrumState.asStateFlow()

    private val _recordingState = MutableStateFlow(RecordingUiState())
    val recordingState: StateFlow<RecordingUiState> = _recordingState.asStateFlow()

    private val _captures = MutableStateFlow<List<CaptureItem>>(emptyList())
    val captures: StateFlow<List<CaptureItem>> = _captures.asStateFlow()

    private val _freqmanEntries = MutableStateFlow<List<FreqmanEntry>>(FreqmanParser.DefaultBank)
    val freqmanEntries: StateFlow<List<FreqmanEntry>> = _freqmanEntries.asStateFlow()

    private val _selectedCategory = MutableStateFlow(ToolCategory.Spectrum)
    val selectedCategory: StateFlow<ToolCategory> = _selectedCategory.asStateFlow()

    private var hackRf: HackRfDevice? = null
    private var streamJob: Job? = null
    private var recordingFile: File? = null
    private var recordingMeta: CaptureMetadata? = null

    val appFilesDir: File = app.filesDir
    val capturesDir: File = File(app.filesDir, "captures").apply { mkdirs() }
    val freqmanDir: File = File(app.filesDir, "freqman").apply { mkdirs() }
    val notesDir: File = File(app.filesDir, "notes").apply { mkdirs() }
    val playlistsDir: File = File(app.filesDir, "playlists").apply { mkdirs() }
    val subDir: File = File(app.filesDir, "subghz").apply { mkdirs() }
    val audioDir: File = File(app.filesDir, "audio").apply { mkdirs() }

    val audioTestController = com.halfclub.rf.apps.utilities.ToneGeneratorController("audio_test", "Audio Test Gen")
    val metronomeController = com.halfclub.rf.apps.utilities.ToneGeneratorController("metronome", "Metronome")
    val morseController = com.halfclub.rf.apps.utilities.ToneGeneratorController("morse_practice", "Morse Practice")
    val rxControllers: Map<String, com.halfclub.rf.apps.rx.RxDecoderController> =
        com.halfclub.rf.apps.rx.allBatchBDecoders().associate { dec ->
            dec.id to com.halfclub.rf.apps.rx.RxDecoderController(dec)
        }
    val batchCControllers: Map<String, com.halfclub.rf.apps.batchc.BaseBatchCController> =
        com.halfclub.rf.apps.batchc.allBatchCControllers().associateBy { it.toolId }
    val batchDTxControllers: Map<String, com.halfclub.rf.apps.batchd.AuthorizedTxController> =
        com.halfclub.rf.apps.batchd.allBatchDTxControllers().associateBy { it.toolId }
    val batchDRxControllers: Map<String, com.halfclub.rf.apps.batchd.SpecializedRxController> =
        com.halfclub.rf.apps.batchd.allBatchDRxControllers().associateBy { it.toolId }

    private val spectrumController = object : SdrToolController {
        override val toolId = "spectrum"
        override val displayName = "Spectrum & Waterfall"
        override val category = ToolCategory.Spectrum
        private val _run = MutableStateFlow(false)
        override val isRunning: StateFlow<Boolean> = _run.asStateFlow()
        fun markRunning(v: Boolean) { _run.value = v }
        override fun stop() = stopStreamInternal()
    }

    private val captureController = object : SdrToolController {
        override val toolId = "capture"
        override val displayName = "IQ Capture"
        override val category = ToolCategory.Capture
        private val _run = MutableStateFlow(false)
        override val isRunning: StateFlow<Boolean> = _run.asStateFlow()
        fun markRunning(v: Boolean) { _run.value = v }
        override fun stop() = stopRecording()
    }

    init {
        registry.register(spectrumController)
        registry.register(captureController)
        registry.register(audioTestController)
        registry.register(metronomeController)
        registry.register(morseController)
        rxControllers.values.forEach { registry.register(it) }
        batchCControllers.values.forEach { registry.register(it) }
        batchDTxControllers.values.forEach { registry.register(it) }
        batchDRxControllers.values.forEach { registry.register(it) }
        loadFreqman()
        refreshCaptures()

        viewModelScope.launch {
            usbRepo.detectedRadio.collect { radio ->
                _detected.value = radio
                if (radio == null) {
                    stopStreamInternal()
                    registry.stopAll()
                    closeHackRf()
                    dsp.clearRing()
                    _usbState.value = UsbSessionState.Detached
                } else if (hackRf == null) {
                    _usbState.value = UsbSessionState.Attached(radio, usbRepo.hasPermission(radio))
                }
            }
        }

        // Start in Demo mode so the user immediately sees the native C++20 FFT + waterfall
        viewModelScope.launch {
            val s = prefs.settings.first()
            if (s.demoMode) {
                startStream()
            }
        }
    }

    fun selectCategory(category: ToolCategory) {
        _selectedCategory.value = category
    }

    fun updateSettings(transform: (SdrSettings) -> SdrSettings) {
        viewModelScope.launch {
            val before = prefs.settings.first()
            prefs.update(transform)
            val after = prefs.settings.first()
            val rf = hackRf
            if (rf != null) {
                withContext(Dispatchers.IO) {
                    if (before.centerFreqHz != after.centerFreqHz ||
                        before.ppmCorrection != after.ppmCorrection ||
                        before.converterOffsetHz != after.converterOffsetHz
                    ) {
                        rf.setFrequency(FrequencyMath.applyCorrection(after.centerFreqHz, after.ppmCorrection, after.converterOffsetHz))
                    }
                    if (before.sampleRateHz != after.sampleRateHz) rf.setSampleRate(after.sampleRateHz)
                    if (before.lnaGainDb != after.lnaGainDb) rf.setLnaGain(after.lnaGainDb)
                    if (before.vgaGainDb != after.vgaGainDb) rf.setVgaGain(after.vgaGainDb)
                    if (before.ampEnabled != after.ampEnabled) rf.setAmp(after.ampEnabled)
                    if (before.biasTeeEnabled != after.biasTeeEnabled) rf.setBiasTee(after.biasTeeEnabled)
                }
            }
            if (before.colormap != after.colormap) {
                waterfall.clear()
            }
        }
    }

    fun tuneBy(deltaHz: Long) {
        updateSettings { s ->
            s.copy(centerFreqHz = (s.centerFreqHz + deltaHz).coerceIn(FrequencyMath.HACKRF_MIN_HZ, FrequencyMath.HACKRF_MAX_HZ))
        }
    }

    fun tuneTo(freqHz: Long) {
        updateSettings { s ->
            s.copy(centerFreqHz = freqHz.coerceIn(FrequencyMath.HACKRF_MIN_HZ, FrequencyMath.HACKRF_MAX_HZ))
        }
    }

    fun setZoom(zoom: Float) {
        _spectrumState.value = _spectrumState.value.copy(zoom = zoom.coerceIn(1f, 16f))
    }

    fun setStepHz(stepHz: Long) {
        _spectrumState.value = _spectrumState.value.copy(stepHz = stepHz)
    }

    fun togglePeakHold() {
        val enabled = !_spectrumState.value.peakHoldEnabled
        _spectrumState.value = _spectrumState.value.copy(
            peakHoldEnabled = enabled,
            peakHold = if (enabled) _spectrumState.value.peakHold else null,
        )
    }

    fun clearPeakHold() {
        _spectrumState.value = _spectrumState.value.copy(peakHold = null)
    }

    fun requestUsbAndStart() {
        val radio = _detected.value ?: return
        viewModelScope.launch {
            if (!usbRepo.hasPermission(radio)) {
                val granted = usbRepo.requestPermission(radio)
                if (!granted) {
                    _usbState.value = UsbSessionState.Error("USB permission denied")
                    return@launch
                }
            }
            if (radio.family != RadioFamily.HackRf) {
                _usbState.value = UsbSessionState.Error("${radio.family.label} driver scheduled for v1.0; HackRF One active in v0.1")
                return@launch
            }
            val opened = withContext(Dispatchers.IO) { usbRepo.openHackRf(radio) }
            if (opened == null) {
                _usbState.value = UsbSessionState.Error("Failed to open ${radio.name}")
                return@launch
            }
            hackRf = opened
            val fw = withContext(Dispatchers.IO) { opened.readVersion() }
            _usbState.value = UsbSessionState.Connected(radio, fw)
            updateSettings { it.copy(demoMode = false) }
            startStream()
        }
    }

    fun startStream() {
        if (streamJob?.isActive == true) return
        if (!_recordingState.value.recording) {
            registry.acquireRadio("spectrum")
        }
        val s = settings.value
        val rf = hackRf
        dsp.clearRing()
        spectrumController.markRunning(true)
        _spectrumState.value = _spectrumState.value.copy(running = true)

        if (rf != null) {
            val radio = _detected.value
            viewModelScope.launch(Dispatchers.IO) {
                val hwFreq = FrequencyMath.applyCorrection(s.centerFreqHz, s.ppmCorrection, s.converterOffsetHz)
                rf.setSampleRate(s.sampleRateHz)
                rf.setFrequency(hwFreq)
                rf.setLnaGain(s.lnaGainDb)
                rf.setVgaGain(s.vgaGainDb)
                rf.setAmp(s.ampEnabled)
                rf.setBiasTee(s.biasTeeEnabled)
                val ok = rf.startRx(
                    onChunk = { bytes, len -> dsp.pushIq(bytes, len) },
                    onError = { msg ->
                        viewModelScope.launch {
                            _usbState.value = UsbSessionState.Error(msg)
                            stopStreamInternal()
                        }
                    },
                )
                if (ok && radio != null) {
                    _usbState.value = UsbSessionState.StreamingRx(radio, s.sampleRateHz, s.centerFreqHz)
                }
            }
        }

        streamJob = viewModelScope.launch(Dispatchers.Default) {
            var phase = 0.0
            while (true) {
                val cfg = settings.value
                val frame = if (hackRf != null) {
                    dsp.computeFrame(maxBlocks = 4)
                } else {
                    phase += 0.14
                    dsp.generateTestFrame(phase)
                }

                if (frame != null) {
                    val minDb = if (cfg.autoScale) (frame.noiseFloorDb - 6f).coerceIn(-120f, -60f) else cfg.scaleMinDb
                    val maxDb = if (cfg.autoScale) (frame.noiseFloorDb + 58f).coerceAtLeast(minDb + 20f) else cfg.scaleMaxDb
                    waterfall.pushRow(frame.db, minDb, maxDb, cfg.colormap)

                    val prev = _spectrumState.value
                    val nextHold = if (!prev.peakHoldEnabled) {
                        null
                    } else {
                        prev.peakHold?.let { h ->
                            if (h.size == frame.db.size) FloatArray(h.size) { i -> maxOf(h[i], frame.db[i]) }
                            else frame.db.copyOf()
                        } ?: frame.db.copyOf()
                    }
                    val peakFreq = cfg.centerFreqHz + ((frame.peakBin - frame.db.size / 2).toDouble() / frame.db.size * cfg.sampleRateHz).toLong()
                    _spectrumState.value = prev.copy(
                        spectrum = frame.db,
                        peakHold = nextHold,
                        noiseFloorDb = frame.noiseFloorDb,
                        peakDb = frame.peakDb,
                        peakFreqHz = peakFreq,
                        droppedBytes = dsp.droppedBytes(),
                    )
                }

                if (_recordingState.value.recording) {
                    _recordingState.value = _recordingState.value.copy(
                        bytesWritten = dsp.recordedBytes(),
                        samplesWritten = dsp.recordedSamples(),
                    )
                }

                delay(if (hackRf != null) 45L else 66L)
            }
        }
    }

    fun stopStream() = stopStreamInternal()

    private fun stopStreamInternal() {
        streamJob?.cancel()
        streamJob = null
        hackRf?.let { rf ->
            viewModelScope.launch(Dispatchers.IO) { rf.stopRx() }
        }
        spectrumController.markRunning(false)
        _spectrumState.value = _spectrumState.value.copy(running = false)
    }

    private fun closeHackRf() {
        val rf = hackRf ?: return
        hackRf = null
        viewModelScope.launch(Dispatchers.IO) { rf.close() }
    }

    fun startRecording(label: String = "") {
        if (_recordingState.value.recording) return
        val s = settings.value
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val safeLabel = label.trim().replace(Regex("[^A-Za-z0-9_-]"), "_").take(24)
        val stem = buildString {
            append(if (safeLabel.isNotBlank()) "${safeLabel}_" else "CAP_")
            append(s.centerFreqHz / 1000L).append("k_")
            append(stamp)
        }
        val outFile = File(capturesDir, "$stem.${s.captureFormat.extension}")
        val ok = dsp.startRecording(outFile.absolutePath, s.captureFormat)
        if (!ok) {
            _recordingState.value = RecordingUiState(statusMessage = "Could not open capture file (native DSP loaded: ${dsp.ready})")
            return
        }
        recordingFile = outFile
        recordingMeta = CaptureMetadata(
            centerFreqHz = s.centerFreqHz,
            sampleRateHz = s.sampleRateHz,
            format = s.captureFormat,
            hardware = _detected.value?.name ?: "HalfClubRF Demo Generator",
            description = label.ifBlank { "Captured by HalfClubRF v0.1" },
            lnaGainDb = s.lnaGainDb,
            vgaGainDb = s.vgaGainDb,
            ampEnabled = s.ampEnabled,
            ppmCorrection = s.ppmCorrection,
        )
        captureController.markRunning(true)
        _recordingState.value = RecordingUiState(
            recording = true,
            activeFileName = outFile.name,
            statusMessage = "Recording ${s.captureFormat.label}…",
        )
    }

    fun stopRecording() {
        if (!_recordingState.value.recording) return
        dsp.stopRecording()
        val f = recordingFile
        val m = recordingMeta
        recordingFile = null
        recordingMeta = null
        captureController.markRunning(false)
        if (f != null && m != null) {
            runCatching { MetadataWriters.writeSidecars(f, m) }
        }
        _recordingState.value = RecordingUiState(
            recording = false,
            statusMessage = f?.let { "Saved ${it.name} + .TXT + .sigmf-meta" },
        )
        refreshCaptures()
    }

    fun deleteCapture(item: CaptureItem) {
        val stem = item.file.nameWithoutExtension
        val dir = item.file.parentFile ?: return
        item.file.delete()
        File(dir, "$stem.TXT").delete()
        File(dir, "$stem.sigmf-meta").delete()
        refreshCaptures()
    }

    fun refreshCaptures() {
        val files = capturesDir.listFiles()
            ?.filter { it.isFile && (it.extension.equals("C16", true) || it.extension.equals("cs8", true)) }
            ?.sortedByDescending { it.lastModified() }
            .orEmpty()
        _captures.value = files.map { f ->
            val stem = f.nameWithoutExtension
            CaptureItem(
                file = f,
                bytes = f.length(),
                hasTxtSidecar = File(capturesDir, "$stem.TXT").exists(),
                hasSigMfSidecar = File(capturesDir, "$stem.sigmf-meta").exists(),
            )
        }
    }

    private fun loadFreqman() {
        val defaultFile = File(freqmanDir, "DEFAULT.TXT")
        if (!defaultFile.exists()) {
            defaultFile.writeText(FreqmanParser.formatFile(FreqmanParser.DefaultBank), Charsets.UTF_8)
        }
        _freqmanEntries.value = FreqmanParser.parse(defaultFile.readText(Charsets.UTF_8))
    }

    fun addFreqmanEntry(entry: FreqmanEntry) {
        val next = _freqmanEntries.value + entry
        _freqmanEntries.value = next
        File(freqmanDir, "DEFAULT.TXT").writeText(FreqmanParser.formatFile(next), Charsets.UTF_8)
    }

    fun removeFreqmanEntry(entry: FreqmanEntry) {
        val next = _freqmanEntries.value - entry
        _freqmanEntries.value = next
        File(freqmanDir, "DEFAULT.TXT").writeText(FreqmanParser.formatFile(next), Charsets.UTF_8)
    }

    fun exportFreqmanText(): String = FreqmanParser.formatFile(_freqmanEntries.value)

    fun importFreqmanText(raw: String): Int {
        val parsed = FreqmanParser.parse(raw)
        if (parsed.isNotEmpty()) {
            _freqmanEntries.value = parsed
            File(freqmanDir, "DEFAULT.TXT").writeText(FreqmanParser.formatFile(parsed), Charsets.UTF_8)
        }
        return parsed.size
    }

    override fun onCleared() {
        registry.releaseAll()
        closeHackRf()
        dsp.close()
        super.onCleared()
    }
}

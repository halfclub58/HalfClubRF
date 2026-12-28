package com.halfclub.rf.core.storage

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.halfclub.rf.core.model.CaptureFormat
import com.halfclub.rf.core.model.ColormapType
import com.halfclub.rf.core.model.ItuRegion
import com.halfclub.rf.core.model.SdrSettings
import com.halfclub.rf.core.model.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.halfClubStore: DataStore<Preferences> by preferencesDataStore(name = "halfclubrf_settings")

/**
 * Persistent SDR & UI settings backed by Jetpack DataStore.
 * Fixes All-Radio-Tools' non-persistent bias-tee/converter/gain resets and adds PPM + ITU region.
 */
class SdrPreferences(private val context: Context) {
    private object K {
        val centerFreq = longPreferencesKey("center_freq_hz")
        val sampleRate = intPreferencesKey("sample_rate_hz")
        val lnaGain = intPreferencesKey("lna_gain_db")
        val vgaGain = intPreferencesKey("vga_gain_db")
        val txVgaGain = intPreferencesKey("tx_vga_gain_db")
        val amp = booleanPreferencesKey("amp_enabled")
        val biasTee = booleanPreferencesKey("bias_tee_enabled")
        val ppm = doublePreferencesKey("ppm_correction")
        val converter = longPreferencesKey("converter_offset_hz")
        val itu = stringPreferencesKey("itu_region")
        val theme = stringPreferencesKey("theme_mode")
        val colormap = stringPreferencesKey("colormap")
        val captureFormat = stringPreferencesKey("capture_format")
        val autoScale = booleanPreferencesKey("auto_scale")
        val scaleMin = floatPreferencesKey("scale_min_db")
        val scaleMax = floatPreferencesKey("scale_max_db")
        val demoMode = booleanPreferencesKey("demo_mode")
    }

    val settings: Flow<SdrSettings> = context.halfClubStore.data.map { p ->
        val d = SdrSettings()
        SdrSettings(
            centerFreqHz = p[K.centerFreq] ?: d.centerFreqHz,
            sampleRateHz = p[K.sampleRate] ?: d.sampleRateHz,
            lnaGainDb = p[K.lnaGain] ?: d.lnaGainDb,
            vgaGainDb = p[K.vgaGain] ?: d.vgaGainDb,
            txVgaGainDb = p[K.txVgaGain] ?: d.txVgaGainDb,
            ampEnabled = p[K.amp] ?: d.ampEnabled,
            biasTeeEnabled = p[K.biasTee] ?: d.biasTeeEnabled,
            ppmCorrection = p[K.ppm] ?: d.ppmCorrection,
            converterOffsetHz = p[K.converter] ?: d.converterOffsetHz,
            ituRegion = p[K.itu]?.let { runCatching { ItuRegion.valueOf(it) }.getOrNull() } ?: d.ituRegion,
            themeMode = p[K.theme]?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() } ?: d.themeMode,
            colormap = p[K.colormap]?.let { runCatching { ColormapType.valueOf(it) }.getOrNull() } ?: d.colormap,
            captureFormat = p[K.captureFormat]?.let { runCatching { CaptureFormat.valueOf(it) }.getOrNull() } ?: d.captureFormat,
            autoScale = p[K.autoScale] ?: d.autoScale,
            scaleMinDb = p[K.scaleMin] ?: d.scaleMinDb,
            scaleMaxDb = p[K.scaleMax] ?: d.scaleMaxDb,
            demoMode = p[K.demoMode] ?: d.demoMode,
        )
    }

    suspend fun update(transform: (SdrSettings) -> SdrSettings) {
        context.halfClubStore.edit { p ->
            val current = SdrSettings(
                centerFreqHz = p[K.centerFreq] ?: 433_920_000L,
                sampleRateHz = p[K.sampleRate] ?: 2_000_000,
                lnaGainDb = p[K.lnaGain] ?: 24,
                vgaGainDb = p[K.vgaGain] ?: 20,
                txVgaGainDb = p[K.txVgaGain] ?: 20,
                ampEnabled = p[K.amp] ?: false,
                biasTeeEnabled = p[K.biasTee] ?: false,
                ppmCorrection = p[K.ppm] ?: 0.0,
                converterOffsetHz = p[K.converter] ?: 0L,
                ituRegion = p[K.itu]?.let { runCatching { ItuRegion.valueOf(it) }.getOrNull() } ?: ItuRegion.R3,
                themeMode = p[K.theme]?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() } ?: ThemeMode.Amoled,
                colormap = p[K.colormap]?.let { runCatching { ColormapType.valueOf(it) }.getOrNull() } ?: ColormapType.Turbo,
                captureFormat = p[K.captureFormat]?.let { runCatching { CaptureFormat.valueOf(it) }.getOrNull() } ?: CaptureFormat.C16,
                autoScale = p[K.autoScale] ?: true,
                scaleMinDb = p[K.scaleMin] ?: -100f,
                scaleMaxDb = p[K.scaleMax] ?: -20f,
                demoMode = p[K.demoMode] ?: true,
            )
            val next = transform(current)
            p[K.centerFreq] = next.centerFreqHz
            p[K.sampleRate] = next.sampleRateHz
            p[K.lnaGain] = next.lnaGainDb
            p[K.vgaGain] = next.vgaGainDb
            p[K.txVgaGain] = next.txVgaGainDb
            p[K.amp] = next.ampEnabled
            p[K.biasTee] = next.biasTeeEnabled
            p[K.ppm] = next.ppmCorrection
            p[K.converter] = next.converterOffsetHz
            p[K.itu] = next.ituRegion.name
            p[K.theme] = next.themeMode.name
            p[K.colormap] = next.colormap.name
            p[K.captureFormat] = next.captureFormat.name
            p[K.autoScale] = next.autoScale
            p[K.scaleMin] = next.scaleMinDb
            p[K.scaleMax] = next.scaleMaxDb
            p[K.demoMode] = next.demoMode
        }
    }
}

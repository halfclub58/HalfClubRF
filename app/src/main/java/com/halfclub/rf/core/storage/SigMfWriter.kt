package com.halfclub.rf.core.storage

import com.halfclub.rf.core.model.CaptureFormat
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.Instant
import java.time.format.DateTimeFormatter
import java.util.Locale

data class CaptureMetadata(
    val centerFreqHz: Long,
    val sampleRateHz: Int,
    val format: CaptureFormat,
    val hardware: String = "HackRF One (HalfClubRF)",
    val recorder: String = "HalfClubRF 0.1.0",
    val description: String = "",
    val datetimeUtcIso: String = DateTimeFormatter.ISO_INSTANT.format(Instant.now()),
    val latitude: Double? = null,
    val longitude: Double? = null,
    val satellitesInUse: Int? = null,
    val lnaGainDb: Int? = null,
    val vgaGainDb: Int? = null,
    val ampEnabled: Boolean? = null,
    val ppmCorrection: Double = 0.0,
)

/**
 * Writes both PortaPack Mayhem `.TXT` sidecars and SigMF v1.2.0 `.sigmf-meta` JSON files.
 */
object MetadataWriters {
    /** Exact format verified against `mayhem-firmware/firmware/application/metadata_file.cpp`. */
    fun toPortaPackTxt(meta: CaptureMetadata): String = buildString {
        append("center_frequency=").append(meta.centerFreqHz).append('\n')
        append("sample_rate=").append(meta.sampleRateHz).append('\n')
        val lat = meta.latitude
        val lon = meta.longitude
        if (lat != null && lon != null && lat != 0.0 && lon != 0.0 && lat < 200.0 && lon < 200.0) {
            append("latitude=").append("%.7f".format(Locale.US, lat)).append('\n')
            append("longitude=").append("%.7f".format(Locale.US, lon)).append('\n')
            if (meta.satellitesInUse != null) {
                append("satinuse=").append(meta.satellitesInUse).append('\n')
            }
        }
    }

    /** Generates standard SigMF v1.2.0 `.sigmf-meta` JSON. */
    fun toSigMfJson(meta: CaptureMetadata, prettyIndent: Int = 2): String {
        val global = JSONObject().apply {
            put("core:datatype", meta.format.sigmfDatatype)
            put("core:sample_rate", meta.sampleRateHz)
            put("core:hw", meta.hardware)
            put("core:recorder", meta.recorder)
            put("core:version", "1.2.0")
            if (meta.description.isNotBlank()) {
                put("core:description", meta.description)
            }
            if (meta.latitude != null && meta.longitude != null) {
                put(
                    "core:geolocation",
                    JSONObject().apply {
                        put("type", "Point")
                        put("coordinates", JSONArray().put(meta.longitude).put(meta.latitude))
                    },
                )
            }
            if (meta.lnaGainDb != null) put("halfclubrf:lna_gain_db", meta.lnaGainDb)
            if (meta.vgaGainDb != null) put("halfclubrf:vga_gain_db", meta.vgaGainDb)
            if (meta.ampEnabled != null) put("halfclubrf:amp_enabled", meta.ampEnabled)
            if (meta.ppmCorrection != 0.0) put("halfclubrf:ppm_correction", meta.ppmCorrection)
        }
        val capture = JSONObject().apply {
            put("core:sample_start", 0)
            put("core:frequency", meta.centerFreqHz)
            put("core:datetime", meta.datetimeUtcIso)
        }
        val root = JSONObject().apply {
            put("global", global)
            put("captures", JSONArray().put(capture))
            put("annotations", JSONArray())
        }
        return root.toString(prettyIndent)
    }

    fun writeSidecars(baseFile: File, meta: CaptureMetadata) {
        val dir = baseFile.parentFile ?: return
        val stem = baseFile.nameWithoutExtension
        File(dir, "$stem.TXT").writeText(toPortaPackTxt(meta), Charsets.UTF_8)
        File(dir, "$stem.sigmf-meta").writeText(toSigMfJson(meta), Charsets.UTF_8)
    }
}

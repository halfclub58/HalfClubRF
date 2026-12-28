package com.halfclub.rf.core.storage

enum class FreqmanEntryType { Single, Range, HamRadio, Repeater, Raw }

data class FreqmanEntry(
    val type: FreqmanEntryType,
    val frequencyA: Long = 0L,
    val frequencyB: Long = 0L,
    val step: String? = null,
    val tone: String? = null,
    val modulation: String? = null,
    val bandwidth: String? = null,
    val description: String = "",
)

/**
 * Parser & serializer compatible with PortaPack Mayhem FREQMAN `.TXT` files
 * (verified against `mayhem-firmware/firmware/application/freqman_db.cpp`).
 */
object FreqmanParser {
    fun parse(text: String): List<FreqmanEntry> =
        text.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") }
            .map(::parseLine)
            .toList()

    fun parseLine(line: String): FreqmanEntry {
        if (!line.contains('=')) {
            return FreqmanEntry(type = FreqmanEntryType.Raw, description = line)
        }
        val fields = LinkedHashMap<String, String>()
        for (part in line.split(',')) {
            val eq = part.indexOf('=')
            if (eq > 0) {
                val key = part.substring(0, eq).trim()
                val value = part.substring(eq + 1).trim()
                fields[key] = value
            }
        }
        val mod = fields["m"]
        val bw = fields["bw"]
        val desc = fields["d"].orEmpty()

        return when {
            fields.containsKey("f") -> FreqmanEntry(
                type = FreqmanEntryType.Single,
                frequencyA = fields["f"]?.toLongOrNull() ?: 0L,
                modulation = mod,
                bandwidth = bw,
                description = desc,
            )
            fields.containsKey("a") && fields.containsKey("b") -> FreqmanEntry(
                type = FreqmanEntryType.Range,
                frequencyA = fields["a"]?.toLongOrNull() ?: 0L,
                frequencyB = fields["b"]?.toLongOrNull() ?: 0L,
                step = fields["s"],
                modulation = mod,
                bandwidth = bw,
                description = desc,
            )
            fields.containsKey("r") && fields.containsKey("t") -> FreqmanEntry(
                type = FreqmanEntryType.HamRadio,
                frequencyA = fields["r"]?.toLongOrNull() ?: 0L,
                frequencyB = fields["t"]?.toLongOrNull() ?: 0L,
                tone = fields["c"],
                modulation = mod,
                bandwidth = bw,
                description = desc,
            )
            fields.containsKey("l") && fields.containsKey("t") -> FreqmanEntry(
                type = FreqmanEntryType.Repeater,
                frequencyA = fields["l"]?.toLongOrNull() ?: 0L,
                frequencyB = fields["t"]?.toLongOrNull() ?: 0L,
                modulation = mod,
                bandwidth = bw,
                description = desc,
            )
            else -> FreqmanEntry(type = FreqmanEntryType.Raw, description = line)
        }
    }

    fun formatLine(entry: FreqmanEntry): String {
        if (entry.type == FreqmanEntryType.Raw) return entry.description
        val parts = mutableListOf<String>()
        when (entry.type) {
            FreqmanEntryType.Single -> parts += "f=${entry.frequencyA}"
            FreqmanEntryType.Range -> {
                parts += "a=${entry.frequencyA}"
                parts += "b=${entry.frequencyB}"
                if (!entry.step.isNullOrBlank()) parts += "s=${entry.step}"
            }
            FreqmanEntryType.HamRadio -> {
                parts += "r=${entry.frequencyA}"
                parts += "t=${entry.frequencyB}"
                if (!entry.tone.isNullOrBlank()) parts += "c=${entry.tone}"
            }
            FreqmanEntryType.Repeater -> {
                parts += "l=${entry.frequencyA}"
                parts += "t=${entry.frequencyB}"
            }
            FreqmanEntryType.Raw -> Unit
        }
        if (!entry.modulation.isNullOrBlank()) {
            parts += "m=${entry.modulation}"
            if (!entry.bandwidth.isNullOrBlank()) {
                parts += "bw=${entry.bandwidth}"
            }
        }
        if (entry.description.isNotBlank()) {
            parts += "d=${entry.description}"
        }
        return parts.joinToString(",")
    }

    fun formatFile(entries: List<FreqmanEntry>): String =
        entries.joinToString(separator = "\n", postfix = "\n", transform = ::formatLine)

    /** Useful default starter bank showcasing PortaPack-compatible frequencies. */
    val DefaultBank: List<FreqmanEntry> = listOf(
        FreqmanEntry(FreqmanEntryType.Single, 98_000_000L, modulation = "WFM", bandwidth = "200k", description = "FM Broadcast"),
        FreqmanEntry(FreqmanEntryType.Single, 121_500_000L, modulation = "AM", bandwidth = "DSB 9k", description = "Air Guard"),
        FreqmanEntry(FreqmanEntryType.Single, 137_100_000L, modulation = "SPEC", bandwidth = "150k", description = "Meteor-M LRPT"),
        FreqmanEntry(FreqmanEntryType.Single, 144_800_000L, modulation = "NFM", bandwidth = "12k5", description = "APRS EU"),
        FreqmanEntry(FreqmanEntryType.Single, 162_000_000L, modulation = "SPEC", bandwidth = "50k", description = "AIS Marine"),
        FreqmanEntry(FreqmanEntryType.Single, 433_920_000L, modulation = "AM", bandwidth = "DSB 9k", description = "ISM / TPMS 433"),
        FreqmanEntry(FreqmanEntryType.Range, 446_006_250L, 446_193_750L, step = "12.5kHz", modulation = "NFM", bandwidth = "12k5", description = "PMR446"),
        FreqmanEntry(FreqmanEntryType.Single, 868_300_000L, modulation = "SPEC", bandwidth = "250k", description = "SRD / LoRa 868"),
        FreqmanEntry(FreqmanEntryType.Single, 1_090_000_000L, modulation = "SPEC", bandwidth = "2000k", description = "ADS-B 1090"),
    )
}

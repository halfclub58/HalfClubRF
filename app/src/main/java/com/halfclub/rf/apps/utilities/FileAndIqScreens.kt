package com.halfclub.rf.apps.utilities

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.halfclub.rf.core.model.CaptureFormat
import com.halfclub.rf.core.storage.CaptureMetadata
import java.io.File

/** Shares any file inside app storage via Android Share Sheet (`FileProvider`). */
object FileShareHelper {
    fun shareFile(context: Context, file: File, mimeType: String = "*/*"): Boolean = runCatching {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "Share ${file.name}"))
        true
    }.getOrDefault(false)
}

@Composable
fun FileManagerScreen(rootDir: File, onBack: () -> Unit) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val dirs = remember(rootDir) {
        listOf("captures", "freqman", "notes", "playlists", "subghz", "audio")
            .map { File(rootDir, it).apply { mkdirs() } }
    }
    var selectedDir by remember { mutableStateOf(dirs.first()) }
    var tick by remember { mutableIntStateOf(0) }
    var message by remember { mutableStateOf<String?>(null) }
    val files = remember(selectedDir, tick) {
        selectedDir.listFiles()?.filter { it.isFile }?.sortedByDescending { it.lastModified() }.orEmpty()
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            dirs.forEach { d ->
                FilterChip(selected = selectedDir == d, onClick = { selectedDir = d }, label = { Text(d.name) })
            }
        }
        Text("${files.size} file(s) in /${selectedDir.name}", style = MaterialTheme.typography.labelMedium, color = cs.primary)
        message?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = cs.tertiary) }
        files.forEach { f ->
            Card(colors = CardDefaults.cardColors(containerColor = cs.surfaceContainer)) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(f.name, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold)
                        Text("${"%.1f".format(f.length() / 1024.0)} KB", style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant)
                    }
                    IconButton(onClick = {
                        val ok = FileShareHelper.shareFile(context, f)
                        message = if (ok) "Opened Share Sheet for ${f.name}" else "Share failed for ${f.name}"
                    }) { Icon(Icons.Default.Share, contentDescription = "Share") }
                    IconButton(onClick = { f.delete(); tick++; message = "Deleted ${f.name}" }) {
                        Icon(Icons.Default.Delete, contentDescription = "Delete")
                    }
                }
            }
        }
        if (files.isEmpty()) {
            Text("Folder is empty.", style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
        }
    }
}

@Composable
fun IqTrimScreen(capturesDir: File, defaultFreqHz: Long, defaultRateHz: Int, onTrimSaved: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val files = remember(capturesDir) {
        capturesDir.listFiles()?.filter { it.extension.equals("C16", true) || it.extension.equals("cs8", true) }.orEmpty()
    }
    var selected by remember(files) { mutableStateOf(files.firstOrNull()) }
    var range by remember { mutableStateOf(0.1f..0.9f) }
    var status by remember { mutableStateOf<String?>(null) }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Crop `.C16` or `.cs8` captures on exact sample boundaries and auto-update `.TXT` + `.sigmf-meta`.", style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
        if (files.isEmpty()) {
            Text("No captures yet. Record one in Capture tab first.", color = cs.tertiary)
        } else {
            Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                files.forEach { f ->
                    FilterChip(selected = selected == f, onClick = { selected = f }, label = { Text(f.name) })
                }
            }
            selected?.let { src ->
                val fmt = if (src.extension.equals("C16", true)) CaptureFormat.C16 else CaptureFormat.CS8
                val total = IqTrimmer.sampleCount(src.length(), fmt)
                val lo = (range.start * total).toLong()
                val hi = (range.endInclusive * total).toLong()
                Card(colors = CardDefaults.cardColors(containerColor = cs.surfaceContainerLow)) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("${src.name} · $total samples (${fmt.extension})", style = MaterialTheme.typography.labelMedium)
                        RangeSlider(value = range, onValueChange = { range = it })
                        Text("Trim window: $lo → $hi (${hi - lo} samples)", style = MaterialTheme.typography.labelSmall, color = cs.primary)
                        Button(onClick = {
                            val out = File(capturesDir, "${src.nameWithoutExtension}_trim.${fmt.extension}")
                            val res = IqTrimmer.trimFile(
                                src, out, fmt, lo, hi,
                                CaptureMetadata(defaultFreqHz, defaultRateHz, fmt, description = "Trimmed from ${src.name}"),
                            )
                            status = "Saved ${out.name} (${res.samplesWritten} samples, ${res.bytesWritten} B)"
                            onTrimSaved()
                        }) { Text("Save Trimmed Capture") }
                    }
                }
            }
        }
        status?.let { Text(it, style = MaterialTheme.typography.labelMedium, color = cs.primary) }
    }
}

@Composable
fun WavViewerScreen(audioDir: File) {
    val cs = MaterialTheme.colorScheme
    var status by remember { mutableStateOf("Previewing 1 kHz test WAV") }
    var info by remember {
        mutableStateOf(WavParser.parseBytes(WavParser.generateToneWav(1000.0, 0.25, 16000), 120))
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = {
                val wav = WavParser.generateToneWav(880.0, 0.5, 16000)
                val f = File(audioDir.apply { mkdirs() }, "tone_880hz.wav").apply { writeBytes(wav) }
                info = WavParser.parseBytes(wav, 120)
                status = "Generated & saved ${f.name}"
            }) { Text("Gen 880Hz WAV") }
            OutlinedButton(onClick = {
                val wav = audioDir.listFiles()?.firstOrNull { it.extension.equals("wav", true) }
                if (wav != null) {
                    info = WavParser.parseBytes(wav.readBytes(), 120)
                    status = "Loaded ${wav.name}"
                } else {
                    status = "No .wav in /audio yet"
                }
            }) { Text("Open Latest") }
        }
        info?.let { w ->
            Card(colors = CardDefaults.cardColors(containerColor = cs.surfaceContainerLowest)) {
                Canvas(modifier = Modifier.fillMaxWidth().height(140.dp).padding(8.dp)) {
                    val midY = size.height / 2f
                    drawLine(cs.outlineVariant, Offset(0f, midY), Offset(size.width, midY), 1f)
                    val step = size.width / w.peaks.size.coerceAtLeast(1)
                    w.peaks.forEachIndexed { idx, amp ->
                        val x = idx * step + step / 2f
                        val h = amp * midY * 0.9f
                        drawLine(cs.primary, Offset(x, midY - h), Offset(x, midY + h), strokeWidth = (step * 0.65f).coerceAtLeast(1.5f))
                    }
                }
            }
            Text("${w.sampleRateHz} Hz · ${w.channels}ch · ${w.bitsPerSample}-bit · ${"%.2f".format(w.durationSec)}s", style = MaterialTheme.typography.labelMedium, color = cs.primary)
        }
        Text(status, style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
    }
}

@Composable
fun NotepadScreen(notesDir: File) {
    val cs = MaterialTheme.colorScheme
    val dir = remember(notesDir) { notesDir.apply { mkdirs() } }
    var filename by remember { mutableStateOf("field_notes.txt") }
    var content by remember {
        val f = File(dir, "field_notes.txt")
        mutableStateOf(if (f.exists()) f.readText() else "# HalfClubRF field notes\n")
    }
    var status by remember { mutableStateOf<String?>(null) }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(value = filename, onValueChange = { filename = it }, label = { Text("Filename") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = content, onValueChange = { content = it }, label = { Text("Content") }, minLines = 6, maxLines = 14, modifier = Modifier.fillMaxWidth())
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = {
                val safe = filename.trim().ifBlank { "note.txt" }.replace(Regex("[^A-Za-z0-9._-]"), "_")
                File(dir, safe).writeText(content, Charsets.UTF_8)
                status = "Saved /notes/$safe (${content.length} chars)"
            }) { Text("Save") }
            OutlinedButton(onClick = {
                val f = File(dir, filename.trim())
                if (f.exists()) { content = f.readText(); status = "Loaded ${f.name}" }
                else status = "File not found: ${f.name}"
            }) { Text("Load") }
        }
        status?.let { Text(it, style = MaterialTheme.typography.labelMedium, color = cs.primary) }
    }
}

@Composable
fun PlaylistEditorScreen(playlistsDir: File, capturesDir: File, defaultFreqHz: Long) {
    val cs = MaterialTheme.colorScheme
    val file = remember(playlistsDir) { File(playlistsDir.apply { mkdirs() }, "default.ppl") }
    var text by remember {
        mutableStateOf(
            if (file.exists()) file.readText()
            else PlaylistParser.format(
                capturesDir.listFiles()?.take(3)?.map { PlaylistItem(it.name, defaultFreqHz, 1) }.orEmpty(),
            ),
        )
    }
    var status by remember { mutableStateOf<String?>(null) }
    val items = remember(text) { PlaylistParser.parse(text) }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Format: `path,freq_hz,repeats` (PortaPack replay playlist).", style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
        OutlinedTextField(value = text, onValueChange = { text = it }, label = { Text("Playlist entries (${items.size})") }, minLines = 5, modifier = Modifier.fillMaxWidth())
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = {
                val formatted = PlaylistParser.format(items)
                file.writeText(formatted, Charsets.UTF_8)
                text = formatted
                status = "Saved ${items.size} entries to default.ppl"
            }) { Text("Save Playlist") }
            OutlinedButton(onClick = {
                val next = items + PlaylistItem("sample.C16", defaultFreqHz, 1)
                text = PlaylistParser.format(next)
            }) { Text("+ Entry") }
        }
        status?.let { Text(it, style = MaterialTheme.typography.labelMedium, color = cs.primary) }
    }
}

@Composable
fun OokEditorScreen(subDir: File) {
    val cs = MaterialTheme.colorScheme
    val file = remember(subDir) { File(subDir.apply { mkdirs() }, "sample.sub") }
    var text by remember {
        mutableStateOf(
            if (file.exists()) file.readText()
            else OokSubParser.format(
                OokSubFile(rawTimingsUs = listOf(500, -500, 1000, -500, 500, -1000, 1500, -500, 500, -500, 1000, -1000)),
            ),
        )
    }
    val parsed = remember(text) { OokSubParser.parse(text) }
    var status by remember { mutableStateOf<String?>(null) }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Offline Flipper `.sub` inspector & editor (view/edit only; no unauthorized TX).", style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(72.dp)
                .background(cs.surfaceContainerLowest, RoundedCornerShape(10.dp))
                .padding(8.dp),
        ) {
            val total = parsed.rawTimingsUs.sumOf { kotlin.math.abs(it).toLong() }.coerceAtLeast(1L).toFloat()
            var x = 0f
            parsed.rawTimingsUs.forEach { t ->
                val w = (kotlin.math.abs(t) / total) * size.width
                val y = if (t >= 0) size.height * 0.25f else size.height * 0.78f
                drawLine(if (t >= 0) cs.primary else cs.outlineVariant, Offset(x, y), Offset(x + w, y), strokeWidth = 5f)
                x += w
            }
        }
        Text("${parsed.frequencyHz / 1_000_000.0} MHz · ${parsed.rawTimingsUs.size} pulses · ${parsed.protocol}", style = MaterialTheme.typography.labelSmall, color = cs.primary)
        OutlinedTextField(value = text, onValueChange = { text = it }, label = { Text(".sub text") }, minLines = 5, maxLines = 10, modifier = Modifier.fillMaxWidth())
        Button(onClick = {
            file.writeText(OokSubParser.format(parsed), Charsets.UTF_8)
            status = "Saved /subghz/sample.sub (${parsed.rawTimingsUs.size} pulses)"
        }) { Text("Save .sub") }
        status?.let { Text(it, style = MaterialTheme.typography.labelMedium, color = cs.primary) }
    }
}

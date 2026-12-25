import android.content.ContentValues
import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaMetadataRetriever
import android.media.MediaFormat
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteOrder

@Composable
actual fun AudioEditingPanel(strings: Map<String, String>, disabled: Boolean, mode: Int, repository: VoiceRepository, onBack: () -> Unit, onSaved: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val saved by rememberUpdatedState(onSaved)
    val ru = strings["hub_extract_title"]?.contains("Аудио", ignoreCase = true) == true
    fun tr(en: String, russian: String) = if (ru) russian else en
    var files by remember { mutableStateOf(emptyList<Uri>()) }
    var duration by remember { mutableStateOf(0f) }
    var start by remember { mutableStateOf(0f) }
    var end by remember { mutableStateOf(0f) }
    var gain by remember { mutableStateOf(1f) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(false) }
    var libraryOpen by remember { mutableStateOf(false) }
    var library by remember { mutableStateOf(emptyList<RecordedAudio>()) }
    var libraryError by remember { mutableStateOf(false) }
    fun select(uri: Uri) {
        files = listOf(uri); duration = 0f; start = 0f; end = 0f
        if (mode == 1) scope.launch {
            val seconds = withContext(Dispatchers.IO) {
                val reader = MediaMetadataRetriever()
                try {
                    reader.setDataSource(context, uri)
                    (reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L) / 1000f
                } catch (_: Exception) { 0f } finally { runCatching { reader.release() } }
            }
            if (files == listOf(uri)) { duration = seconds; end = seconds }
        }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { result ->
        if (result.isNotEmpty()) files = result
    }
    val singlePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) select(uri)
    }
    val enabled = !disabled && !busy && Build.VERSION.SDK_INT >= 29
    val from = if (mode == 1) start.toDouble() else 0.0
    val to = if (mode == 1) end.toDouble() else null
    val valid = when (mode) {
        1 -> duration > 0f && end > start
        2 -> files.size >= 2
        else -> files.size == 1
    }
    val titles = listOf(tr("Trim audio", "Обрезать аудио"), tr("Join audio", "Объединить аудио"), tr("Adjust volume", "Изменить громкость"), tr("Convert to WAV", "Конвертировать в WAV"))
    OutlinedButton(onClick = onBack, enabled = !busy, modifier = Modifier.fillMaxWidth()) { Text(tr("Back to tools", "К инструментам")) }
    Text(titles[mode - 1], color = CleanRecColors.TextPrimary)
    Button(onClick = {
        libraryError = false
        libraryOpen = true
        scope.launch { try { library = repository.getRecordedAudios("") } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { libraryError = true } }
    }, enabled = enabled, modifier = Modifier.fillMaxWidth()) { Text(tr("Choose from my audio", "Выбрать из моих аудио")) }
    OutlinedButton(onClick = { if (mode == 2) picker.launch("audio/*") else singlePicker.launch("audio/*") }, enabled = enabled, modifier = Modifier.fillMaxWidth()) { Text(tr("Choose from phone", "Выбрать файл с телефона")) }
    if (libraryOpen) {
        AlertDialog(onDismissRequest = { libraryOpen = false }, title = { Text(tr("My audio", "Мои аудио")) }, text = {
            androidx.compose.foundation.lazy.LazyColumn(Modifier.heightIn(max = 320.dp)) {
                if (library.isEmpty()) item { Text(if (libraryError) tr("Cannot load audio", "Не удалось загрузить аудио") else tr("No audio found", "Нет аудиозаписей")) }
                items(library.size) { index ->
                    val audio = library[index]
                    OutlinedButton(onClick = {
                        val uri = Uri.parse(audio.id)
                        if (mode == 2) { if (uri !in files) files = files + uri } else { select(uri); libraryOpen = false }
                    }, modifier = Modifier.fillMaxWidth(), enabled = mode != 2 || Uri.parse(audio.id) !in files) { Text(audio.name) }
                }
            }
        }, confirmButton = { Button(onClick = { libraryOpen = false }) { Text(tr("Done", "Готово")) } })
    }
    files.forEachIndexed { index, uri ->
        val name = remember(uri) {
            runCatching { context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } }.getOrNull() ?: uri.lastPathSegment.orEmpty()
        }
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Text(name, modifier = Modifier.weight(1f), color = CleanRecColors.TextSecondary)
            if (mode == 2) {
                OutlinedButton(enabled = enabled && index > 0, onClick = { files = files.toMutableList().apply { add(index - 1, removeAt(index)) } }) { Text("↑") }
                OutlinedButton(enabled = enabled && index < files.lastIndex, onClick = { files = files.toMutableList().apply { add(index + 1, removeAt(index)) } }) { Text("↓") }
            }
        }
    }
    if (mode == 1 && duration > 0f) {
        Text(tr("Start: ${start.toInt()} s", "Начало: ${start.toInt()} с"))
        Slider(value = start, onValueChange = { start = it.coerceAtMost(end) }, valueRange = 0f..duration, enabled = enabled)
        Text(tr("End: ${end.toInt()} s", "Конец: ${end.toInt()} с"))
        Slider(value = end, onValueChange = { end = it.coerceAtLeast(start) }, valueRange = 0f..duration, enabled = enabled)
    }
    if (mode == 3 && files.isNotEmpty()) {
        Text(tr("Volume: ${(gain * 100).toInt()}%", "Громкость: ${(gain * 100).toInt()}%"))
        Slider(value = gain, onValueChange = { gain = it }, valueRange = 0f..2f, enabled = enabled)
    }
    Button(enabled = enabled && valid && files.isNotEmpty(), onClick = {
        val input = files.toList()
        val begin = from
        val finish = to
        val volume = gain
        busy = true
        error = false
        scope.launch {
            try {
                withContext(Dispatchers.IO) { exportEditedWav(context, input, begin, finish, volume) }
                saved()
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (_: Exception) { error = true }
            finally { busy = false }
        }
    }) { Text(tr("Save (WAV)", "Сохранить (WAV)")) }
    if (busy) CircularProgressIndicator()
    if (error) Text(tr("Export failed. Check format, matching sample rates/channels, and free space.", "Ошибка. Проверьте формат, частоту, число каналов и свободное место."), color = CleanRecColors.AccentRed)
}

private fun exportEditedWav(context: Context, files: List<Uri>, start: Double, end: Double?, gain: Float) {
    val temp = File.createTempFile("edited_", ".wav", context.cacheDir)
    var rate = 0
    var channels = 0
    var frames = 0L
    var written = 0L
    try {
        RandomAccessFile(temp, "rw").use { out ->
            out.write(ByteArray(44))
            for (uri in files) {
                val extractor = MediaExtractor()
                var codec: MediaCodec? = null
                try {
                    extractor.setDataSource(context, uri, null)
                    val track = (0 until extractor.trackCount).first { extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true }
                    val format = extractor.getTrackFormat(track)
                    extractor.selectTrack(track)
                    val decoder = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
                    codec = decoder
                    decoder.configure(format, null, null, 0)
                    decoder.start()
                    val info = MediaCodec.BufferInfo()
                    var inputDone = false
                    var outputDone = false
                    var idle = 0
                    while (!outputDone) {
                        var progress = false
                        if (!inputDone) {
                            val index = decoder.dequeueInputBuffer(10000)
                            if (index >= 0) {
                                val buffer = decoder.getInputBuffer(index)!!
                                buffer.clear()
                                val size = extractor.readSampleData(buffer, 0)
                                if (size < 0) {
                                    decoder.queueInputBuffer(index, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                    inputDone = true
                                } else {
                                    decoder.queueInputBuffer(index, 0, size, extractor.sampleTime, 0)
                                    extractor.advance()
                                }
                                progress = true
                            }
                        }
                        val index = decoder.dequeueOutputBuffer(info, 10000)
                        if (index >= 0) {
                            progress = true
                            try {
                                if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                                    val pcm = decoder.outputFormat
                                    val r = pcm.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                                    val c = pcm.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                                    require(r > 0 && c in 1..2)
                                    require(!pcm.containsKey(MediaFormat.KEY_PCM_ENCODING) || pcm.getInteger(MediaFormat.KEY_PCM_ENCODING) == 2)
                                    if (rate == 0) { rate = r; channels = c }
                                    require(rate == r && channels == c)
                                    val buffer = decoder.getOutputBuffer(index)!!.order(ByteOrder.LITTLE_ENDIAN)
                                    buffer.position(info.offset)
                                    buffer.limit(info.offset + info.size)
                                    require(info.size % (2 * channels) == 0)
                                    val bytes = ByteArray(info.size)
                                    var count = 0
                                    while (buffer.remaining() >= 2 * channels) {
                                        val keep = frames >= (start * rate).toLong() && (end == null || frames < (end * rate).toLong())
                                        repeat(channels) {
                                            val sample = (buffer.short * gain).toInt().coerceIn(-32768, 32767)
                                            if (keep) { bytes[count++] = sample.toByte(); bytes[count++] = (sample shr 8).toByte() }
                                        }
                                        frames++
                                    }
                                    written += count
                                    require(written <= 0xFFFFFFFFL - 36)
                                    out.write(bytes, 0, count)
                                }
                                outputDone = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                            } finally { decoder.releaseOutputBuffer(index, false) }
                        } else if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) progress = true
                        idle = if (progress) 0 else idle + 1
                        check(idle < 500)
                    }
                } finally {
                    runCatching { codec?.stop() }; runCatching { codec?.release() }; extractor.release()
                }
            }
            require(written > 0)
            out.seek(0)
            fun le(value: Long, count: Int) { repeat(count) { out.write((value shr (it * 8)).toInt() and 255) } }
            out.writeBytes("RIFF"); le(written + 36, 4); out.writeBytes("WAVEfmt "); le(16, 4)
            le(1, 2); le(channels.toLong(), 2); le(rate.toLong(), 4); le(rate.toLong() * channels * 2, 4)
            le(channels.toLong() * 2, 2); le(16, 2); out.writeBytes("data"); le(written, 4)
        }
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Audio.Media.DISPLAY_NAME, "Edited_${System.currentTimeMillis()}.wav")
            put(MediaStore.Audio.Media.MIME_TYPE, "audio/wav")
            put(MediaStore.Audio.Media.RELATIVE_PATH, "Music/CleanKit")
            put(MediaStore.Audio.Media.IS_PENDING, 1)
        }
        val uri = checkNotNull(resolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values))
        try {
            checkNotNull(resolver.openOutputStream(uri)).use { output -> temp.inputStream().use { it.copyTo(output) } }
            check(resolver.update(uri, ContentValues().apply { put(MediaStore.Audio.Media.IS_PENDING, 0) }, null, null) > 0)
        } catch (e: Exception) { resolver.delete(uri, null, null); throw e }
    } finally { temp.delete() }
}

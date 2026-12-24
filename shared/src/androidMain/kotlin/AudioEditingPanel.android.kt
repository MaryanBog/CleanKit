import android.content.ContentValues
import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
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
actual fun AudioEditingPanel(strings: Map<String, String>, disabled: Boolean, onSaved: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val saved by rememberUpdatedState(onSaved)
    val ru = strings["hub_extract_title"]?.contains("Аудио", ignoreCase = true) == true
    fun tr(en: String, russian: String) = if (ru) russian else en
    var files by remember { mutableStateOf(emptyList<Uri>()) }
    var start by remember { mutableStateOf("0") }
    var end by remember { mutableStateOf("") }
    var gain by remember { mutableStateOf(1f) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { result ->
        if (result.isNotEmpty()) files = result
    }
    val enabled = !disabled && !busy && Build.VERSION.SDK_INT >= 29
    val from = start.toDoubleOrNull()
    val to = end.toDoubleOrNull()
    val valid = from != null && from.isFinite() && from >= 0 && from <= 86400 &&
        (end.isBlank() || (to != null && to.isFinite() && to > from && to <= 86400))
    Divider()
    Text(tr("Audio editing · WAV", "Редактирование аудио · WAV"), color = CleanRecColors.TextPrimary)
    Button(onClick = { picker.launch("audio/*") }, enabled = enabled) {
        Text(tr("Select audio files", "Выбрать аудиофайлы"))
    }
    Text(tr("Selected: ${files.size}", "Выбрано: ${files.size}"), color = CleanRecColors.TextSecondary)
    Text(tr("Files are joined in selection order. Trim applies to the combined audio.", "Файлы объединяются в порядке выбора. Обрезка применяется к общему аудио."), color = CleanRecColors.TextSecondary)
    OutlinedTextField(start, { start = it }, label = { Text(tr("Start (seconds)", "Начало (секунды)")) }, enabled = enabled, singleLine = true, modifier = Modifier.fillMaxWidth())
    OutlinedTextField(end, { end = it }, label = { Text(tr("End (empty = full)", "Конец (пусто = до конца)")) }, enabled = enabled, singleLine = true, modifier = Modifier.fillMaxWidth())
    Text(tr("Volume: ${(gain * 100).toInt()}%", "Громкость: ${(gain * 100).toInt()}%"), color = CleanRecColors.TextPrimary)
    Slider(value = gain, onValueChange = { gain = it }, valueRange = 0f..2f, enabled = enabled)
    Button(enabled = enabled && valid && files.isNotEmpty(), onClick = {
        val input = files.toList()
        val begin = from ?: 0.0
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
    }) { Text(tr("Export WAV", "Сохранить WAV")) }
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

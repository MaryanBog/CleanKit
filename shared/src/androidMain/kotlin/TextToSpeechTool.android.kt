import java.nio.ByteOrder
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.speech.tts.TextToSpeech
import androidx.compose.material.AlertDialog
import androidx.compose.material.Text
import androidx.compose.material.TextButton
import androidx.compose.ui.graphics.Color
import android.media.MediaPlayer
import kotlinx.coroutines.Job
import kotlinx.coroutines.CancellationException
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID


@Composable
actual fun rememberTextToSpeechController(): TextToSpeechController {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var missingVoices by remember { mutableStateOf<Set<String>>(emptySet()) }
    var setupFailed by remember { mutableStateOf(false) }
    val russian = androidx.compose.ui.text.intl.Locale.current.language == "ru"
    if (missingVoices.isNotEmpty() || setupFailed) {
        val names = missingVoices.sorted().joinToString(", ") { if (it == "ru") (if (russian) "русский" else "Russian") else (if (russian) "английский" else "English") }
        AlertDialog(
            onDismissRequest = { missingVoices = emptySet(); setupFailed = false },
            title = { Text(if (russian) "Требуется установка голоса" else "Voice installation required") },
            text = { Text(if (setupFailed) {
                if (russian) "Откройте настройки Android → Синтез речи и установите голос вручную." else "Open Android text-to-speech settings and install the voice manually."
            } else if (russian) "Отсутствует офлайн-голос: $names.\n\nЧто нужно делать:\n1. Нажмите «Установить голос».\n2. Выберите язык и скачайте голос.\n3. Вернитесь в CleanKit и повторите озвучивание." else "Missing offline voice: $names.\n\nWhat to do:\n1. Tap Install voice.\n2. Select the language and download the voice.\n3. Return to CleanKit and try again.") },
            confirmButton = { TextButton(onClick = {
                missingVoices = emptySet(); setupFailed = false
                val engine = android.provider.Settings.Secure.getString(context.contentResolver, "tts_default_synth")
                val install = Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA).apply {
                    if (!engine.isNullOrBlank()) setPackage(engine)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                if (runCatching { context.startActivity(install) }.isFailure &&
                    runCatching { context.startActivity(Intent("com.android.settings.TTS_SETTINGS").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isFailure) setupFailed = true
            }) { Text(if (russian) "Установить голос" else "Install voice", color = TtsCoral) } },
            dismissButton = { TextButton(onClick = { missingVoices = emptySet(); setupFailed = false }) { Text(if (russian) "Отмена" else "Cancel") } },
            backgroundColor = Color(0xFF20232D), contentColor = Color.White
        )
    }

    val isReadyFlow = remember { MutableStateFlow(true) }
    val isSpeakingFlow = remember { MutableStateFlow(false) }
    val saveStateFlow = remember { MutableStateFlow(TtsSaveState.IDLE) }

    val targetVideoUriFlow = remember { MutableStateFlow<String?>(null) }
    val targetVideoNameFlow = remember { MutableStateFlow<String?>(null) }
    val targetVideoDurationFlow = remember { MutableStateFlow(0L) }

    var pendingPickCallback by remember { mutableStateOf<((Float?) -> Unit)?>(null) }
    var pendingExistingAudioUri by remember { mutableStateOf<String?>(null) }
    var pendingExistingAudioDone by remember { mutableStateOf<(() -> Unit)?>(null) }
    var lastScriptForCalc by remember { mutableStateOf("") }

    var previewJob by remember { mutableStateOf<Job?>(null) }
    var player by remember { mutableStateOf<MediaPlayer?>(null) }
    fun stopPreview() {
        previewJob?.cancel()
        previewJob = null
        player?.release()
        player = null
        isSpeakingFlow.value = false
    }

    val videoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        val existingAudio = pendingExistingAudioUri
        val existingDone = pendingExistingAudioDone
        pendingExistingAudioUri = null
        pendingExistingAudioDone = null

        if (existingAudio != null) {
            if (uri != null) {
                scope.launch {
                    saveStateFlow.value = TtsSaveState.SAVING
                    val ok = dubAudioUriToVideoUri(context, Uri.parse(existingAudio), uri)
                    saveStateFlow.value = if (ok) TtsSaveState.SUCCESS_VIDEO else TtsSaveState.ERROR
                    if (ok) existingDone?.invoke()
                }
            }
            return@rememberLauncherForActivityResult
        }

        val cb = pendingPickCallback
        pendingPickCallback = null
        if (uri != null) {
            scope.launch(Dispatchers.IO) {
                val info = inspectVideoInfo(context, uri)
                targetVideoUriFlow.value = uri.toString()
                targetVideoNameFlow.value = info.first
                targetVideoDurationFlow.value = info.second
                saveStateFlow.value = TtsSaveState.IDLE

                val recSpeed = calculateRecommendedSpeechRate(lastScriptForCalc, info.second)
                withContext(Dispatchers.Main) {
                    cb?.invoke(recSpeed)
                }
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose { stopPreview() }
    }

    return remember(context) {
        object : TextToSpeechController {
            override val isReady: StateFlow<Boolean> = isReadyFlow.asStateFlow()
            override val isSpeaking: StateFlow<Boolean> = isSpeakingFlow.asStateFlow()
            override val saveState: StateFlow<TtsSaveState> = saveStateFlow.asStateFlow()
            override val targetVideoUri: StateFlow<String?> = targetVideoUriFlow.asStateFlow()
            override val targetVideoName: StateFlow<String?> = targetVideoNameFlow.asStateFlow()
            override val targetVideoDurationMs: StateFlow<Long> = targetVideoDurationFlow.asStateFlow()

            override fun updateDetectedVoices(text: String) { lastScriptForCalc = text }

            override fun speakPreview(config: TtsConfig) {
                if (config.text.isBlank() || saveStateFlow.value == TtsSaveState.SAVING) return
                stopPreview()
                saveStateFlow.value = TtsSaveState.IDLE
                isSpeakingFlow.value = true
                previewJob = scope.launch {
                    val wav = File(context.cacheDir, "preview_${UUID.randomUUID()}.wav")
                    try {
                        withContext(Dispatchers.IO) {
                            SystemVoiceEngine.synthesize(context, config.text.trim(), config.speechRate, wav, config.sentencePauseMs)
                        }
                        val mp = MediaPlayer()
                        player = mp
                        mp.setDataSource(wav.absolutePath)
                        mp.setOnCompletionListener {
                            if (player === it) { player = null; isSpeakingFlow.value = false; it.release() }
                        }
                        mp.setOnErrorListener { failed, _, _ ->
                            if (player === failed) { player = null; isSpeakingFlow.value = false; failed.release(); saveStateFlow.value = TtsSaveState.ERROR }
                            true
                        }
                        mp.prepare()
                        mp.start()
                    } catch (e: MissingOfflineVoice) {
                        isSpeakingFlow.value = false
                        saveStateFlow.value = TtsSaveState.IDLE
                        missingVoices = e.languages
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        stopPreview()
                        saveStateFlow.value = TtsSaveState.ERROR
                    } finally { wav.delete() }
                }
            }

            override fun stopSpeaking() { stopPreview() }

            override fun synthesizeToFile(config: TtsConfig, onSaved: () -> Unit) {
                if (config.text.isBlank() || saveStateFlow.value == TtsSaveState.SAVING) return
                stopPreview()
                saveStateFlow.value = TtsSaveState.SAVING
                val videoUri = targetVideoUriFlow.value?.let { Uri.parse(it) }
                scope.launch {
                    val wav = File(context.cacheDir, "tts_${UUID.randomUUID()}.wav")
                    try {
                        withContext(Dispatchers.IO) {
                            SystemVoiceEngine.synthesize(context, config.text.trim(), config.speechRate, wav, config.sentencePauseMs)
                        }
                        val ok = if (videoUri != null) dubWavFileToVideoUri(context, wav, videoUri)
                            else moveTempWavToMediaStore(context, wav)
                        saveStateFlow.value = if (!ok) TtsSaveState.ERROR else if (videoUri != null) TtsSaveState.SUCCESS_VIDEO else TtsSaveState.SUCCESS
                        if (ok) onSaved()
                    } catch (e: MissingOfflineVoice) {
                        saveStateFlow.value = TtsSaveState.IDLE
                        missingVoices = e.languages
                    } catch (e: CancellationException) { throw e }
                    catch (e: Exception) { saveStateFlow.value = TtsSaveState.ERROR }
                    finally { wav.delete() }
                }
            }

            override fun pickVideoForTts(onVideoPicked: (Float?) -> Unit) {
                pendingPickCallback = onVideoPicked
                videoPickerLauncher.launch("video/*")
            }

            override fun clearTargetVideo() {
                targetVideoUriFlow.value = null
                targetVideoNameFlow.value = null
                targetVideoDurationFlow.value = 0L
                saveStateFlow.value = TtsSaveState.IDLE
            }

            override fun dubExistingAudioToVideo(audioUriString: String, onDone: () -> Unit) {
                pendingExistingAudioUri = audioUriString
                pendingExistingAudioDone = onDone
                videoPickerLauncher.launch("video/*")
            }

            override fun resetSaveState() {
                saveStateFlow.value = TtsSaveState.IDLE
            }
        }
    }
}

private fun calculateRecommendedSpeechRate(text: String, videoDurationMs: Long): Float? {
    val clean = text.trim()
    if (clean.isEmpty() || videoDurationMs <= 1000L) return null
    val charsPerSecAt1x = 13.5f
    val estimatedSecondsAt1x = clean.length / charsPerSecAt1x
    val targetSeconds = (videoDurationMs / 1000f) * 0.94f
    val rawSpeed = estimatedSecondsAt1x / targetSeconds
    val rounded = ((rawSpeed * 10f).toInt() / 10f).coerceIn(0.7f, 1.5f)
    return rounded
}

private fun inspectVideoInfo(context: Context, uri: Uri): Pair<String, Long> {
    var name = "video.mp4"
    runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                name = c.getString(0) ?: name
            }
        }
    }
    val retriever = MediaMetadataRetriever()
    val durationMs = try {
        retriever.setDataSource(context, uri)
        retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
    } catch (_: Exception) {
        0L
    } finally {
        runCatching { retriever.release() }
    }
    return name to durationMs
}

private suspend fun dubAudioUriToVideoUri(
    context: Context,
    audioUri: Uri,
    videoUri: Uri
): Boolean = withContext(Dispatchers.IO) {
    val tempWav = File(context.cacheDir, "dub_in_${System.currentTimeMillis()}.wav")
    return@withContext try {
        context.contentResolver.openInputStream(audioUri)?.use { input ->
            tempWav.outputStream().use { out -> input.copyTo(out) }
        } ?: return@withContext false
        dubWavFileToVideoUri(context, tempWav, videoUri)
    } catch (_: Exception) {
        false
    } finally {
        tempWav.delete()
    }
}

private suspend fun dubWavFileToVideoUri(
    context: Context,
    wavFile: File,
    videoUri: Uri
): Boolean = withContext(Dispatchers.IO) {
    if (!wavFile.exists() || wavFile.length() <= 44L) return@withContext false

    val tempAacFile = File(context.cacheDir, "dub_aac_${System.currentTimeMillis()}.m4a")
    val tempOutMp4 = File(context.cacheDir, "dub_out_${System.currentTimeMillis()}.mp4")

    return@withContext try {
        if (!encodeWavToAacM4a(wavFile, tempAacFile)) return@withContext false

        val videoExtractor = MediaExtractor()
        val audioExtractor = MediaExtractor()
        videoExtractor.setDataSource(context, videoUri, null)
        audioExtractor.setDataSource(tempAacFile.absolutePath)

        var videoTrackIdx = -1
        var videoFormat: MediaFormat? = null
        var videoDurationUs = 0L

        for (i in 0 until videoExtractor.trackCount) {
            val fmt = videoExtractor.getTrackFormat(i)
            val mime = fmt.getString(MediaFormat.KEY_MIME) ?: ""
            if (mime.startsWith("video/")) {
                videoTrackIdx = i
                videoFormat = fmt
                if (fmt.containsKey(MediaFormat.KEY_DURATION)) {
                    videoDurationUs = fmt.getLong(MediaFormat.KEY_DURATION)
                }
                break
            }
        }

        var audioTrackIdx = -1
        var audioFormat: MediaFormat? = null
        for (i in 0 until audioExtractor.trackCount) {
            val fmt = audioExtractor.getTrackFormat(i)
            val mime = fmt.getString(MediaFormat.KEY_MIME) ?: ""
            if (mime.startsWith("audio/")) {
                audioTrackIdx = i
                audioFormat = fmt
                break
            }
        }

        if (videoTrackIdx < 0 || videoFormat == null || audioTrackIdx < 0 || audioFormat == null) {
            videoExtractor.release()
            audioExtractor.release()
            return@withContext false
        }

        val muxer = MediaMuxer(tempOutMp4.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        val outVideoTrack = muxer.addTrack(videoFormat)
        val outAudioTrack = muxer.addTrack(audioFormat)
        muxer.start()

        val buffer = ByteBuffer.allocate(1024 * 1024)
        val bufferInfo = MediaCodec.BufferInfo()

        // 1. Копируем видеоряд 1-в-1 без потери качества (Zero-Loss)
        videoExtractor.selectTrack(videoTrackIdx)
        var maxVideoPtsUs = 0L
        while (true) {
            val sampleSize = videoExtractor.readSampleData(buffer, 0)
            if (sampleSize < 0) break
            bufferInfo.offset = 0
            bufferInfo.size = sampleSize
            bufferInfo.presentationTimeUs = videoExtractor.sampleTime
            bufferInfo.flags = videoExtractor.sampleFlags
            if (bufferInfo.presentationTimeUs > maxVideoPtsUs) {
                maxVideoPtsUs = bufferInfo.presentationTimeUs
            }
            muxer.writeSampleData(outVideoTrack, buffer, bufferInfo)
            videoExtractor.advance()
        }

        val limitUs = if (maxVideoPtsUs > 0L) maxVideoPtsUs else videoDurationUs

        // 2. Накладываем озвучку (обрезая по длине видео, если диктор говорил дольше)
        audioExtractor.selectTrack(audioTrackIdx)
        while (true) {
            val sampleSize = audioExtractor.readSampleData(buffer, 0)
            if (sampleSize < 0) break
            val pts = audioExtractor.sampleTime
            if (limitUs > 0L && pts > limitUs) break
            bufferInfo.offset = 0
            bufferInfo.size = sampleSize
            bufferInfo.presentationTimeUs = pts
            bufferInfo.flags = audioExtractor.sampleFlags
            muxer.writeSampleData(outAudioTrack, buffer, bufferInfo)
            audioExtractor.advance()
        }

        muxer.stop()
        muxer.release()
        videoExtractor.release()
        audioExtractor.release()

        // 3. Сохраняем итоговый ролик в Movies/CleanKit
        val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val outName = "Dubbed_$timestamp.mp4"
        saveVideoFileToMediaStore(context, tempOutMp4, outName)
    } catch (_: Exception) {
        false
    } finally {
        tempAacFile.delete()
        tempOutMp4.delete()
    }
}

private fun encodeWavToAacM4a(wavFile: File, outM4a: File): Boolean {
    if (!wavFile.exists() || wavFile.length() <= 44) return false
    val bytes = wavFile.readBytes()
    if (bytes.size < 12) return false
    if (String(bytes, 0, 4, Charsets.US_ASCII) != "RIFF") return false
    if (String(bytes, 8, 4, Charsets.US_ASCII) != "WAVE") return false

    fun le16(b: ByteArray, o: Int): Int =
        (b[o].toInt() and 0xFF) or ((b[o + 1].toInt() and 0xFF) shl 8)
    fun le32(b: ByteArray, o: Int): Int =
        (b[o].toInt() and 0xFF) or ((b[o + 1].toInt() and 0xFF) shl 8) or
            ((b[o + 2].toInt() and 0xFF) shl 16) or ((b[o + 3].toInt() and 0xFF) shl 24)

    var sampleRate = 0
    var channels = 0
    var bitsPerSample = 0
    var audioFormat = 0
    var dataStart = -1
    var dataLen = 0

    var pos = 12
    while (pos + 8 <= bytes.size) {
        val id = String(bytes, pos, 4, Charsets.US_ASCII)
        val size = le32(bytes, pos + 4)
        val body = pos + 8
        if (size < 0 || body + size > bytes.size) break
        if (id == "fmt ") {
            audioFormat = le16(bytes, body)
            channels = le16(bytes, body + 2)
            sampleRate = le32(bytes, body + 4)
            bitsPerSample = le16(bytes, body + 14)
        } else if (id == "data") {
            dataStart = body
            dataLen = size
        }
        pos = body + size + (size % 2)
    }

    if (sampleRate <= 0 || channels <= 0 || bitsPerSample != 16 || audioFormat != 1) return false
    if (dataStart < 0 || dataLen <= 0) return false

    val pcm = ByteBuffer.wrap(bytes, dataStart, dataLen).order(ByteOrder.LITTLE_ENDIAN)

    val aacFormat = MediaFormat.createAudioFormat(
        MediaFormat.MIMETYPE_AUDIO_AAC, sampleRate, channels
    ).apply {
        setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
        setInteger(MediaFormat.KEY_BIT_RATE, 128_000)
        setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 65536)
    }
    val encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC).apply {
        configure(aacFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        start()
    }
    val muxer = MediaMuxer(outM4a.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
    var muxerTrack = -1
    var muxerStarted = false
    val info = MediaCodec.BufferInfo()
    var sawInputEos = false
    var sawOutputEos = false
    var ptsUs = 0L
    val bytesPerFrame = channels * 2
    val samplesPerBuffer = 1024
    val bytesPerBuffer = samplesPerBuffer * bytesPerFrame

    try {
        while (!sawOutputEos) {
            if (!sawInputEos) {
                val inIdx = encoder.dequeueInputBuffer(10_000L)
                if (inIdx >= 0) {
                    val inBuf = encoder.getInputBuffer(inIdx)!!
                    inBuf.clear()
                    val remaining = pcm.remaining()
                    val toRead = minOf(inBuf.remaining(), remaining, bytesPerBuffer)
                    if (toRead > 0) {
                        val chunk = ByteArray(toRead)
                        pcm.get(chunk, 0, toRead)
                        inBuf.put(chunk, 0, toRead)
                        encoder.queueInputBuffer(inIdx, 0, toRead, ptsUs, 0)
                        ptsUs += ((toRead / bytesPerFrame).toLong() * 1_000_000L) / sampleRate
                    } else {
                        encoder.queueInputBuffer(inIdx, 0, 0, ptsUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        sawInputEos = true
                    }
                }
            }
            val outIdx = encoder.dequeueOutputBuffer(info, 10_000L)
            if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                muxerTrack = muxer.addTrack(encoder.outputFormat)
                muxer.start()
                muxerStarted = true
            } else if (outIdx >= 0) {
                val outBuf = encoder.getOutputBuffer(outIdx)
                if (outBuf != null && info.size > 0 &&
                    (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 && muxerStarted) {
                    outBuf.position(info.offset)
                    outBuf.limit(info.offset + info.size)
                    muxer.writeSampleData(muxerTrack, outBuf, info)
                }
                encoder.releaseOutputBuffer(outIdx, false)
                if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) sawOutputEos = true
            }
        }
    } finally {
        runCatching { encoder.stop() }
        runCatching { encoder.release() }
        if (muxerStarted) runCatching { muxer.stop() }
        runCatching { muxer.release() }
    }
    return muxerStarted && outM4a.exists() && outM4a.length() > 0
}



private fun saveVideoFileToMediaStore(context: Context, sourceFile: File, fileName: String): Boolean {
    return try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/CleanRec")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
            val uri = context.contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                ?: return false
            context.contentResolver.openOutputStream(uri)?.use { out ->
                sourceFile.inputStream().use { input -> input.copyTo(out) }
            }
            val done = ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }
            context.contentResolver.update(uri, done, null, null)
        } else {
            @Suppress("DEPRECATION")
            val dir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES),
                "CleanRec"
            ).apply { mkdirs() }
            sourceFile.inputStream().use { input ->
                File(dir, fileName).outputStream().use { out -> input.copyTo(out) }
            }
        }
        true
    } catch (_: Exception) {
        false
    }
}

private suspend fun moveTempWavToMediaStore(
    context: Context,
    tempFile: File
): Boolean = withContext(Dispatchers.IO) {
    if (!tempFile.exists() || tempFile.length() == 0L) {
        tempFile.delete()
        return@withContext false
    }

    val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
    val outName = "Voiceover_$timestamp.wav"

    return@withContext try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Audio.Media.DISPLAY_NAME, outName)
                put(MediaStore.Audio.Media.MIME_TYPE, "audio/wav")
                put(MediaStore.Audio.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MUSIC}/CleanKit")
                put(MediaStore.Audio.Media.IS_PENDING, 1)
            }
            val outUri: Uri = context.contentResolver.insert(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                values
            ) ?: return@withContext false

            context.contentResolver.openOutputStream(outUri)?.use { out ->
                tempFile.inputStream().use { input -> input.copyTo(out) }
            }

            val doneValues = ContentValues().apply { put(MediaStore.Audio.Media.IS_PENDING, 0) }
            context.contentResolver.update(outUri, doneValues, null, null)
        } else {
            @Suppress("DEPRECATION")
            val dir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC),
                "CleanKit"
            ).apply { mkdirs() }
            val destFile = File(dir, outName)
            tempFile.inputStream().use { input ->
                destFile.outputStream().use { out -> input.copyTo(out) }
            }
        }
        true
    } catch (_: Exception) {
        false
    } finally {
        tempFile.delete()
    }
}

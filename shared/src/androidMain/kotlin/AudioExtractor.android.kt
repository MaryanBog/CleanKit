import android.content.ContentValues
import android.content.Context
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
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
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
import java.nio.ByteOrder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class AudioOpMode { EXTRACT, MUTE, QUIET }

@Composable
actual fun rememberAudioExtractor(onSuccess: () -> Unit): AudioExtractorController {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val statusFlow = remember { MutableStateFlow(ExtractStatus.IDLE) }
    val lastNameFlow = remember { MutableStateFlow<String?>(null) }
    var opMode by remember { mutableStateOf(AudioOpMode.EXTRACT) }

    val pickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null) {
            val mode = opMode
            scope.launch {
                statusFlow.value = ExtractStatus.EXTRACTING
                val (resultStatus, fileName) = when (mode) {
                    AudioOpMode.EXTRACT -> extractAudioTrack(context, uri)
                    AudioOpMode.MUTE -> muteVideoTrack(context, uri)
                    AudioOpMode.QUIET -> quietVideoTrack(context, uri, gain = 0.15f)
                }
                lastNameFlow.value = fileName
                statusFlow.value = resultStatus
                if (resultStatus == ExtractStatus.SUCCESS ||
                    resultStatus == ExtractStatus.SUCCESS_MUTED ||
                    resultStatus == ExtractStatus.SUCCESS_QUIET
                ) {
                    onSuccess()
                }
            }
        }
    }

    return remember(context) {
        object : AudioExtractorController {
            override val status: StateFlow<ExtractStatus> = statusFlow.asStateFlow()
            override val lastExtractedName: StateFlow<String?> = lastNameFlow.asStateFlow()

            override fun pickAndExtractVideo() {
                if (statusFlow.value != ExtractStatus.EXTRACTING) {
                    opMode = AudioOpMode.EXTRACT
                    pickerLauncher.launch("video/*")
                }
            }

            override fun pickAndMuteVideo() {
                if (statusFlow.value != ExtractStatus.EXTRACTING) {
                    opMode = AudioOpMode.MUTE
                    pickerLauncher.launch("video/*")
                }
            }

            override fun pickAndQuietVideo() {
                if (statusFlow.value != ExtractStatus.EXTRACTING) {
                    opMode = AudioOpMode.QUIET
                    pickerLauncher.launch("video/*")
                }
            }

            override fun resetStatus() {
                statusFlow.value = ExtractStatus.IDLE
            }
        }
    }
}

private suspend fun quietVideoTrack(
    context: Context,
    sourceUri: Uri,
    gain: Float
): Pair<ExtractStatus, String?> = withContext(Dispatchers.IO) {
    val videoExtractor = MediaExtractor()
    val audioExtractor = MediaExtractor()
    val tempOut = File(context.cacheDir, "quiet_tmp_${System.currentTimeMillis()}.mp4")

    try {
        videoExtractor.setDataSource(context, sourceUri, null)
        audioExtractor.setDataSource(context, sourceUri, null)

        var videoTrack = -1
        var videoFormat: MediaFormat? = null
        for (i in 0 until videoExtractor.trackCount) {
            val fmt = videoExtractor.getTrackFormat(i)
            if ((fmt.getString(MediaFormat.KEY_MIME) ?: "").startsWith("video/")) {
                videoTrack = i
                videoFormat = fmt
                break
            }
        }

        var audioTrack = -1
        var audioFormat: MediaFormat? = null
        for (i in 0 until audioExtractor.trackCount) {
            val fmt = audioExtractor.getTrackFormat(i)
            if ((fmt.getString(MediaFormat.KEY_MIME) ?: "").startsWith("audio/")) {
                audioTrack = i
                audioFormat = fmt
                break
            }
        }

        if (videoTrack < 0 || videoFormat == null) return@withContext ExtractStatus.ERROR to null
        if (audioTrack < 0 || audioFormat == null) return@withContext ExtractStatus.NO_AUDIO to null

        val rotation = runCatching {
            val retriever = MediaMetadataRetriever()
            retriever.setDataSource(context, sourceUri)
            val rot = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            retriever.release()
            rot
        }.getOrDefault(0)

        val audioMime = audioFormat.getString(MediaFormat.KEY_MIME) ?: return@withContext ExtractStatus.ERROR to null
        val sampleRate = audioFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        val channels = audioFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)

        val decoder = MediaCodec.createDecoderByType(audioMime).apply {
            configure(audioFormat, null, null, 0)
            start()
        }

        val encFormat = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, sampleRate, channels).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, 128_000)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 65536)
        }
        val encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC).apply {
            configure(encFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            start()
        }

        val muxer = MediaMuxer(tempOut.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4).apply {
            if (rotation != 0) setOrientationHint(rotation)
        }
        val outVideoTrack = muxer.addTrack(videoFormat)
        var outAudioTrack = -1
        var muxerStarted = false

        audioExtractor.selectTrack(audioTrack)
        val decInfo = MediaCodec.BufferInfo()
        val encInfo = MediaCodec.BufferInfo()
        var sawInputEos = false
        var sawDecoderEos = false
        var sawEncoderEos = false

        while (!sawEncoderEos) {
            if (!sawInputEos) {
                val inIdx = decoder.dequeueInputBuffer(10_000L)
                if (inIdx >= 0) {
                    val inBuf = decoder.getInputBuffer(inIdx)!!
                    val size = audioExtractor.readSampleData(inBuf, 0)
                    if (size < 0) {
                        decoder.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        sawInputEos = true
                    } else {
                        decoder.queueInputBuffer(inIdx, 0, size, audioExtractor.sampleTime, 0)
                        audioExtractor.advance()
                    }
                }
            }

            if (!sawDecoderEos) {
                val outDecIdx = decoder.dequeueOutputBuffer(decInfo, 10_000L)
                if (outDecIdx >= 0) {
                    val decBuf = decoder.getOutputBuffer(outDecIdx)
                    val isEos = (decInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0

                    if (decBuf != null && decInfo.size > 0) {
                        decBuf.position(decInfo.offset)
                        decBuf.limit(decInfo.offset + decInfo.size)
                        val pcmBytes = ByteArray(decInfo.size)
                        decBuf.get(pcmBytes)

                        val shortBuf = ByteBuffer.wrap(pcmBytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                        for (i in 0 until shortBuf.limit()) {
                            val scaled = (shortBuf.get(i) * gain).toInt()
                                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
                            shortBuf.put(i, scaled)
                        }

                        var offset = 0
                        while (offset < pcmBytes.size) {
                            val encInIdx = encoder.dequeueInputBuffer(10_000L)
                            if (encInIdx >= 0) {
                                val encInBuf = encoder.getInputBuffer(encInIdx)!!
                                encInBuf.clear()
                                val chunk = minOf(encInBuf.remaining(), pcmBytes.size - offset)
                                encInBuf.put(pcmBytes, offset, chunk)
                                encoder.queueInputBuffer(encInIdx, 0, chunk, decInfo.presentationTimeUs, 0)
                                offset += chunk
                            }
                        }
                    }

                    decoder.releaseOutputBuffer(outDecIdx, false)

                    if (isEos) {
                        sawDecoderEos = true
                        var sentEos = false
                        while (!sentEos) {
                            val encInIdx = encoder.dequeueInputBuffer(10_000L)
                            if (encInIdx >= 0) {
                                encoder.queueInputBuffer(encInIdx, 0, 0, decInfo.presentationTimeUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                sentEos = true
                            }
                        }
                    }
                }
            }

            var outEncIdx = encoder.dequeueOutputBuffer(encInfo, 0L)
            while (outEncIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED || outEncIdx >= 0) {
                if (outEncIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    if (outAudioTrack < 0) {
                        outAudioTrack = muxer.addTrack(encoder.outputFormat)
                        muxer.start()
                        muxerStarted = true

                        // Записываем видеодорожку 1-в-1 без потери качества
                        videoExtractor.selectTrack(videoTrack)
                        val vBuf = ByteBuffer.allocate(1024 * 1024)
                        val vInfo = MediaCodec.BufferInfo()
                        while (true) {
                            val sz = videoExtractor.readSampleData(vBuf, 0)
                            if (sz < 0) break
                            vInfo.offset = 0
                            vInfo.size = sz
                            vInfo.presentationTimeUs = videoExtractor.sampleTime
                            vInfo.flags = if ((videoExtractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) {
                                MediaCodec.BUFFER_FLAG_KEY_FRAME
                            } else 0
                            muxer.writeSampleData(outVideoTrack, vBuf, vInfo)
                            videoExtractor.advance()
                        }
                    }
                } else if (outEncIdx >= 0) {
                    val outBuf = encoder.getOutputBuffer(outEncIdx)
                    if (outBuf != null && encInfo.size > 0 && (encInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 && muxerStarted) {
                        outBuf.position(encInfo.offset)
                        outBuf.limit(encInfo.offset + encInfo.size)
                        muxer.writeSampleData(outAudioTrack, outBuf, encInfo)
                    }
                    encoder.releaseOutputBuffer(outEncIdx, false)
                    if ((encInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                        sawEncoderEos = true
                    }
                }
                outEncIdx = encoder.dequeueOutputBuffer(encInfo, 0L)
            }
        }

        decoder.stop(); decoder.release()
        encoder.stop(); encoder.release()
        if (muxerStarted) muxer.stop()
        muxer.release()

        val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val outName = "Quiet_$timestamp.mp4"
        val saved = saveVideoToMovies(context, tempOut, outName)
        if (saved) ExtractStatus.SUCCESS_QUIET to outName else ExtractStatus.ERROR to null
    } catch (_: Exception) {
        ExtractStatus.ERROR to null
    } finally {
        tempOut.delete()
        runCatching { videoExtractor.release() }
        runCatching { audioExtractor.release() }
    }
}

private fun saveVideoToMovies(context: Context, sourceFile: File, outName: String): Boolean {
    return try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, outName)
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/CleanRec")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
            val uri = context.contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values) ?: return false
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
                File(dir, outName).outputStream().use { out -> input.copyTo(out) }
            }
        }
        true
    } catch (_: Exception) {
        false
    }
}

private suspend fun muteVideoTrack(
    context: Context,
    sourceUri: Uri
): Pair<ExtractStatus, String?> = withContext(Dispatchers.IO) {
    val extractor = MediaExtractor()
    var muxer: MediaMuxer? = null
    var outUri: Uri? = null

    try {
        extractor.setDataSource(context, sourceUri, null)

        var videoTrackIndex = -1
        var videoFormat: MediaFormat? = null
        for (i in 0 until extractor.trackCount) {
            val format = extractor.getTrackFormat(i)
            val mime = format.getString(MediaFormat.KEY_MIME) ?: ""
            if (mime.startsWith("video/")) {
                videoTrackIndex = i
                videoFormat = format
                break
            }
        }

        if (videoTrackIndex == -1 || videoFormat == null) {
            return@withContext ExtractStatus.ERROR to null
        }

        val rotation = runCatching {
            val retriever = MediaMetadataRetriever()
            retriever.setDataSource(context, sourceUri)
            val rot = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            retriever.release()
            rot
        }.getOrDefault(0)

        extractor.selectTrack(videoTrackIndex)

        val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val outName = "Muted_$timestamp.mp4"

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, outName)
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/CleanRec")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
            outUri = context.contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                ?: return@withContext ExtractStatus.ERROR to null

            val pfd = context.contentResolver.openFileDescriptor(outUri, "rw")
                ?: return@withContext ExtractStatus.ERROR to null

            pfd.use { descriptor ->
                muxer = MediaMuxer(descriptor.fileDescriptor, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4).apply {
                    if (rotation != 0) setOrientationHint(rotation)
                }
                copyTrackSamples(extractor, muxer!!, videoFormat)
            }

            val doneValues = ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }
            context.contentResolver.update(outUri, doneValues, null, null)
        } else {
            @Suppress("DEPRECATION")
            val dir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES),
                "CleanRec"
            ).apply { mkdirs() }
            val outFile = File(dir, outName)
            muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4).apply {
                if (rotation != 0) setOrientationHint(rotation)
            }
            copyTrackSamples(extractor, muxer!!, videoFormat)
        }

        ExtractStatus.SUCCESS_MUTED to outName
    } catch (_: Exception) {
        if (outUri != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching { context.contentResolver.delete(outUri, null, null) }
        }
        ExtractStatus.ERROR to null
    } finally {
        runCatching { muxer?.stop() }
        runCatching { muxer?.release() }
        runCatching { extractor.release() }
    }
}

private suspend fun extractAudioTrack(
    context: Context,
    sourceUri: Uri
): Pair<ExtractStatus, String?> = withContext(Dispatchers.IO) {
    val extractor = MediaExtractor()
    var muxer: MediaMuxer? = null
    var outUri: Uri? = null

    try {
        extractor.setDataSource(context, sourceUri, null)

        var audioTrackIndex = -1
        var audioFormat: MediaFormat? = null
        for (i in 0 until extractor.trackCount) {
            val format = extractor.getTrackFormat(i)
            val mime = format.getString(MediaFormat.KEY_MIME) ?: ""
            if (mime.startsWith("audio/")) {
                audioTrackIndex = i
                audioFormat = format
                break
            }
        }

        if (audioTrackIndex == -1 || audioFormat == null) {
            return@withContext ExtractStatus.NO_AUDIO to null
        }

        extractor.selectTrack(audioTrackIndex)

        val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val outName = "Audio_$timestamp.m4a"

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Audio.Media.DISPLAY_NAME, outName)
                put(MediaStore.Audio.Media.MIME_TYPE, "audio/mp4")
                put(MediaStore.Audio.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MUSIC}/CleanKit")
                put(MediaStore.Audio.Media.IS_PENDING, 1)
            }
            outUri = context.contentResolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values)
                ?: return@withContext ExtractStatus.ERROR to null

            val pfd = context.contentResolver.openFileDescriptor(outUri, "rw")
                ?: return@withContext ExtractStatus.ERROR to null

            pfd.use { descriptor ->
                muxer = MediaMuxer(descriptor.fileDescriptor, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
                copyTrackSamples(extractor, muxer!!, audioFormat)
            }

            val doneValues = ContentValues().apply { put(MediaStore.Audio.Media.IS_PENDING, 0) }
            context.contentResolver.update(outUri, doneValues, null, null)
        } else {
            @Suppress("DEPRECATION")
            val dir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC),
                "CleanKit"
            ).apply { mkdirs() }
            val outFile = File(dir, outName)
            muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            copyTrackSamples(extractor, muxer!!, audioFormat)
        }

        ExtractStatus.SUCCESS to outName
    } catch (_: Exception) {
        if (outUri != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                context.contentResolver.delete(outUri, null, null)
            } catch (_: Exception) {
            }
        }
        ExtractStatus.ERROR to null
    } finally {
        try {
            muxer?.stop()
            muxer?.release()
        } catch (_: Exception) {
        }
        try {
            extractor.release()
        } catch (_: Exception) {
        }
    }
}

private fun copyTrackSamples(
    extractor: MediaExtractor,
    muxer: MediaMuxer,
    format: MediaFormat
) {
    val muxerTrack = muxer.addTrack(format)
    muxer.start()

    val maxInputSize = if (format.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
        format.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE).coerceAtLeast(512 * 1024)
    } else {
        1024 * 1024
    }

    val buffer = ByteBuffer.allocate(maxInputSize)
    val bufferInfo = MediaCodec.BufferInfo()

    while (true) {
        bufferInfo.offset = 0
        bufferInfo.size = extractor.readSampleData(buffer, 0)
        if (bufferInfo.size < 0) {
            bufferInfo.size = 0
            break
        }
        bufferInfo.presentationTimeUs = extractor.sampleTime
        val sampleFlags = extractor.sampleFlags
        var codecFlags = 0
        if ((sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) {
            codecFlags = codecFlags or MediaCodec.BUFFER_FLAG_KEY_FRAME
        }
        bufferInfo.flags = codecFlags
        muxer.writeSampleData(muxerTrack, buffer, bufferInfo)
        extractor.advance()
    }
}

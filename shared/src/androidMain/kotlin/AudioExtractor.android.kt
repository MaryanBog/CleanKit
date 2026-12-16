import android.content.ContentValues
import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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

@Composable
actual fun rememberAudioExtractor(onSuccess: () -> Unit): AudioExtractorController {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val statusFlow = remember { MutableStateFlow(ExtractStatus.IDLE) }
    val lastNameFlow = remember { MutableStateFlow<String?>(null) }

    val pickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                statusFlow.value = ExtractStatus.EXTRACTING
                val (resultStatus, fileName) = extractAudioTrack(context, uri)
                lastNameFlow.value = fileName
                statusFlow.value = resultStatus
                if (resultStatus == ExtractStatus.SUCCESS) {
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
                    pickerLauncher.launch("video/*")
                }
            }

            override fun resetStatus() {
                statusFlow.value = ExtractStatus.IDLE
            }
        }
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
        val outName = "CleanKit_Extract_$timestamp.m4a"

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
        format.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE).coerceAtLeast(256 * 1024)
    } else {
        512 * 1024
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

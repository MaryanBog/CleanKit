import android.content.ClipData
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.SurfaceTexture
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.net.Uri
import android.opengl.EGL14
import android.opengl.EGLExt
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.view.Surface
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
actual fun rememberMediaWorkshop(onFileCreated: () -> Unit): MediaWorkshopController {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val statusFlow = remember { MutableStateFlow(WorkshopStatus.IDLE) }
    val lastNameFlow = remember { MutableStateFlow<String?>(null) }

    val trimFlow = remember { MutableStateFlow<RecordedVideo?>(null) }
    val coverUriFlow = remember { MutableStateFlow<String?>(null) }
    val coverDurationFlow = remember { MutableStateFlow(0L) }
    val coverPreviewFlow = remember { MutableStateFlow<ImageBitmap?>(null) }

    var pendingOp by remember { mutableStateOf<MediaWorkshopOp?>(null) }
    var currentTimeMs by remember { mutableStateOf(0L) }
    var seekJob by remember { mutableStateOf<Job?>(null) }

    val loadFrameAt: (Uri, Long, Boolean) -> Unit = { uri, timeMs, debounce ->
        currentTimeMs = timeMs
        seekJob?.cancel()
        seekJob = scope.launch(Dispatchers.IO) {
            if (debounce) delay(35L)
            val bmp = extractScaledPreviewBitmap(context, uri, timeMs * 1000L, maxDim = 540)
            if (bmp != null) {
                coverPreviewFlow.value = bmp.asImageBitmap()
            }
        }
    }

    val multiVideoLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetMultipleContents()
    ) { uris: List<Uri> ->
        if (uris.size >= 2) {
            scope.launch {
                statusFlow.value = WorkshopStatus.PROCESSING
                val (resStatus, fileName) = mergeVideosContinuous(context, uris)
                lastNameFlow.value = fileName
                statusFlow.value = resStatus
                if (resStatus == WorkshopStatus.SUCCESS) onFileCreated()
            }
        } else if (uris.size == 1) {
            statusFlow.value = WorkshopStatus.ERROR
        }
    }

    var audioTargetVideo by remember { mutableStateOf<Uri?>(null) }
    val audioLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { audioUri: Uri? ->
        val videoUri = audioTargetVideo
        audioTargetVideo = null
        if (audioUri != null && videoUri != null) {
            statusFlow.value = WorkshopStatus.PROCESSING
            scope.launch {
                val (resStatus, fileName) = replaceVideoAudio(context, videoUri, audioUri)
                lastNameFlow.value = fileName
                statusFlow.value = resStatus
                if (resStatus == WorkshopStatus.SUCCESS) onFileCreated()
            }
        }
    }

    val pickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        val op = pendingOp
        pendingOp = null
        if (uri != null && op != null) {
            when (op) {
                MediaWorkshopOp.REPLACE_AUDIO -> {
                    audioTargetVideo = uri
                    audioLauncher.launch("audio/*")
                }
                MediaWorkshopOp.TRIM_VIDEO -> {
                    scope.launch {
                        statusFlow.value = WorkshopStatus.PROCESSING
                        val duration = withContext(Dispatchers.IO) { getVideoDurationMs(context, uri) }
                        if (duration >= 500L) {
                            trimFlow.value = RecordedVideo(uri.toString(), "Video", duration, 0L, 0L)
                            statusFlow.value = WorkshopStatus.IDLE
                        } else statusFlow.value = WorkshopStatus.ERROR
                    }
                }
                MediaWorkshopOp.GRAB_COVER -> {
                    scope.launch(Dispatchers.IO) {
                        val durMs = getVideoDurationMs(context, uri)
                        if (durMs > 0L) {
                            coverDurationFlow.value = durMs
                            coverUriFlow.value = uri.toString()
                            val initialMs = minOf(1000L, durMs / 2L)
                            loadFrameAt(uri, initialMs, false)
                        } else {
                            statusFlow.value = WorkshopStatus.ERROR
                        }
                    }
                }
                MediaWorkshopOp.ROTATE_90, MediaWorkshopOp.ROTATE_180, MediaWorkshopOp.ROTATE_270 -> {
                    scope.launch {
                        statusFlow.value = WorkshopStatus.PROCESSING
                        val angle = when (op) {
                            MediaWorkshopOp.ROTATE_90 -> 90
                            MediaWorkshopOp.ROTATE_180 -> 180
                            else -> 270
                        }
                        val (resStatus, fileName) = rotateVideoMetadata(context, uri, angle)
                        lastNameFlow.value = fileName
                        statusFlow.value = resStatus
                        if (resStatus == WorkshopStatus.SUCCESS) onFileCreated()
                    }
                }
                MediaWorkshopOp.SPEED_050, MediaWorkshopOp.SPEED_075, MediaWorkshopOp.SPEED_125, MediaWorkshopOp.SPEED_150, MediaWorkshopOp.SPEED_200 -> {
                    scope.launch {
                        statusFlow.value = WorkshopStatus.PROCESSING
                        val speed = when (op) {
                            MediaWorkshopOp.SPEED_050 -> 0.5
                            MediaWorkshopOp.SPEED_075 -> 0.75
                            MediaWorkshopOp.SPEED_125 -> 1.25
                            MediaWorkshopOp.SPEED_150 -> 1.5
                            else -> 2.0
                        }
                        val (resStatus, fileName) = rotateVideoMetadata(context, uri, 0, speed)
                        lastNameFlow.value = fileName
                        statusFlow.value = resStatus
                        if (resStatus == WorkshopStatus.SUCCESS) onFileCreated()
                    }
                }
                MediaWorkshopOp.MIRROR_VIDEO, MediaWorkshopOp.COMPRESS_VIDEO -> {
                    scope.launch {
                        statusFlow.value = WorkshopStatus.PROCESSING
                        val (resStatus, fileName) = mirrorVideoOpenGl(context, uri, compress = op == MediaWorkshopOp.COMPRESS_VIDEO)
                        lastNameFlow.value = fileName
                        statusFlow.value = resStatus
                        if (resStatus == WorkshopStatus.SUCCESS) onFileCreated()
                    }
                }
                else -> {
                    scope.launch {
                        statusFlow.value = WorkshopStatus.PROCESSING
                        val (resStatus, fileName) = executePhotoOp(context, uri, op)
                        lastNameFlow.value = fileName
                        statusFlow.value = resStatus
                        if (resStatus == WorkshopStatus.SUCCESS) onFileCreated()
                    }
                }
            }
        }
    }

    return remember(context) {
        object : MediaWorkshopController {
            override val status: StateFlow<WorkshopStatus> = statusFlow.asStateFlow()
            override val lastOutputName: StateFlow<String?> = lastNameFlow.asStateFlow()
            override val coverPickerUri: StateFlow<String?> = coverUriFlow.asStateFlow()
            override val coverDurationMs: StateFlow<Long> = coverDurationFlow.asStateFlow()
            override val coverPreview: StateFlow<ImageBitmap?> = coverPreviewFlow.asStateFlow()

            override val trimVideo: StateFlow<RecordedVideo?> = trimFlow.asStateFlow()
            override fun closeTrimEditor() { trimFlow.value = null }
            override fun saveTrim(startMs: Long, endMs: Long) {
                val video = trimFlow.value ?: return
                if (statusFlow.value == WorkshopStatus.PROCESSING) return
                if (startMs < 0L || endMs > video.durationMs || endMs - startMs < 500L) return
                trimFlow.value = null
                statusFlow.value = WorkshopStatus.PROCESSING
                scope.launch {
                    val ok = try { AndroidVideoTrimmer.trim(context, video, startMs, endMs) }
                    catch (e: kotlinx.coroutines.CancellationException) { throw e }
                    catch (_: Exception) { false }
                    lastNameFlow.value = null
                    statusFlow.value = if (ok) WorkshopStatus.SUCCESS else WorkshopStatus.ERROR
                    if (ok) onFileCreated()
                }
            }

            override fun runOperation(op: MediaWorkshopOp) {
                if (statusFlow.value == WorkshopStatus.PROCESSING) return
                if (op == MediaWorkshopOp.MERGE_VIDEOS) {
                    multiVideoLauncher.launch("video/*")
                    return
                }
                pendingOp = op
                val mime = if (op in setOf(MediaWorkshopOp.REPLACE_AUDIO, MediaWorkshopOp.SPEED_050, MediaWorkshopOp.SPEED_075, MediaWorkshopOp.SPEED_125, MediaWorkshopOp.SPEED_150, MediaWorkshopOp.SPEED_200, MediaWorkshopOp.COMPRESS_VIDEO, MediaWorkshopOp.TRIM_VIDEO, MediaWorkshopOp.GRAB_COVER, MediaWorkshopOp.MIRROR_VIDEO, MediaWorkshopOp.ROTATE_90, MediaWorkshopOp.ROTATE_180, MediaWorkshopOp.ROTATE_270)) {
                    "video/*"
                } else {
                    "image/*"
                }
                pickerLauncher.launch(mime)
            }

            override fun seekCoverFrame(timeMs: Long) {
                val uriStr = coverUriFlow.value ?: return
                loadFrameAt(Uri.parse(uriStr), timeMs, true)
            }

            override fun saveCurrentCover() {
                val uriStr = coverUriFlow.value ?: return
                val targetMs = currentTimeMs
                seekJob?.cancel()
                coverUriFlow.value = null
                coverPreviewFlow.value = null

                scope.launch {
                    statusFlow.value = WorkshopStatus.PROCESSING
                    val (resStatus, fileName) = withContext(Dispatchers.IO) {
                        val bmp = extractFullFrameBitmap(context, Uri.parse(uriStr), targetMs * 1000L)
                            ?: return@withContext WorkshopStatus.ERROR to null
                        val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
                        val outName = "Cover_$timestamp.jpg"
                        val ok = saveBitmapToPictures(context, bmp, outName, quality = 95)
                        bmp.recycle()
                        if (ok) WorkshopStatus.SUCCESS to outName else WorkshopStatus.ERROR to null
                    }
                    lastNameFlow.value = fileName
                    statusFlow.value = resStatus
                    if (resStatus == WorkshopStatus.SUCCESS) onFileCreated()
                }
            }

            override fun closeCoverPicker() {
                seekJob?.cancel()
                coverUriFlow.value = null
                coverPreviewFlow.value = null
            }

            override fun resetStatus() {
                statusFlow.value = WorkshopStatus.IDLE
            }

            override suspend fun getCreatedFiles(): List<WorkshopFileItem> = withContext(Dispatchers.IO) {
                queryImagesFromMediaStore(context)
            }

            override fun shareFile(item: WorkshopFileItem) {
                val uri = Uri.parse(item.id)
                val sendIntent = Intent(Intent.ACTION_SEND).apply {
                    type = "image/jpeg"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    clipData = ClipData.newRawUri(item.name, uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                val chooser = Intent.createChooser(sendIntent, item.name).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                context.startActivity(chooser)
            }

            override suspend fun deleteFile(item: WorkshopFileItem): Boolean = withContext(Dispatchers.IO) {
                try {
                    context.contentResolver.delete(Uri.parse(item.id), null, null) > 0
                } catch (_: Exception) {
                    false
                }
            }
        }
    }
}

private suspend fun mergeVideosZeroLoss(
    context: Context,
    uris: List<Uri>
): Pair<WorkshopStatus, String?> = withContext(Dispatchers.IO) {
    val tempOut = File(context.cacheDir, "merge_tmp_${System.currentTimeMillis()}.mp4")
    var muxer: MediaMuxer? = null

    try {
        val firstExtractor = MediaExtractor()
        firstExtractor.setDataSource(context, uris.first(), null)
        var baseVideoFormat: MediaFormat? = null
        var baseAudioFormat: MediaFormat? = null
        for (i in 0 until firstExtractor.trackCount) {
            val fmt = firstExtractor.getTrackFormat(i)
            val mime = fmt.getString(MediaFormat.KEY_MIME) ?: ""
            if (mime.startsWith("video/") && baseVideoFormat == null) baseVideoFormat = fmt
            if (mime.startsWith("audio/") && baseAudioFormat == null) baseAudioFormat = fmt
        }
        firstExtractor.release()

        val vFmt = baseVideoFormat ?: return@withContext WorkshopStatus.ERROR to null
        val rotation = runCatching {
            val r = MediaMetadataRetriever()
            r.setDataSource(context, uris.first())
            val rot = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            r.release()
            rot
        }.getOrDefault(0)

        muxer = MediaMuxer(tempOut.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4).apply {
            if (rotation != 0) setOrientationHint(rotation)
        }
        val outVideoTrack = muxer.addTrack(vFmt)
        val outAudioTrack = if (baseAudioFormat != null) muxer.addTrack(baseAudioFormat) else -1
        muxer.start()

        val buffer = ByteBuffer.allocate(2 * 1024 * 1024)
        val info = MediaCodec.BufferInfo()
        var timeOffsetUs = 0L

        for (uri in uris) {
            val extractor = MediaExtractor()
            extractor.setDataSource(context, uri, null)

            var vIdx = -1
            var aIdx = -1
            for (i in 0 until extractor.trackCount) {
                val mime = extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME) ?: ""
                if (mime.startsWith("video/") && vIdx < 0) vIdx = i
                if (mime.startsWith("audio/") && aIdx < 0) aIdx = i
            }

            if (vIdx < 0) {
                extractor.release()
                continue
            }

            var clipMaxPtsUs = 0L
            extractor.selectTrack(vIdx)
            while (true) {
                val sz = extractor.readSampleData(buffer, 0)
                if (sz < 0) break
                val pts = extractor.sampleTime
                if (pts > clipMaxPtsUs) clipMaxPtsUs = pts
                info.offset = 0
                info.size = sz
                info.presentationTimeUs = timeOffsetUs + pts
                info.flags = if ((extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) {
                    MediaCodec.BUFFER_FLAG_KEY_FRAME
                } else 0
                muxer.writeSampleData(outVideoTrack, buffer, info)
                extractor.advance()
            }
            extractor.unselectTrack(vIdx)

            if (aIdx >= 0 && outAudioTrack >= 0) {
                extractor.selectTrack(aIdx)
                while (true) {
                    val sz = extractor.readSampleData(buffer, 0)
                    if (sz < 0) break
                    val pts = extractor.sampleTime
                    if (pts > clipMaxPtsUs) clipMaxPtsUs = pts
                    info.offset = 0
                    info.size = sz
                    info.presentationTimeUs = timeOffsetUs + pts
                    info.flags = if ((extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) {
                        MediaCodec.BUFFER_FLAG_KEY_FRAME
                    } else 0
                    muxer.writeSampleData(outAudioTrack, buffer, info)
                    extractor.advance()
                }
                extractor.unselectTrack(aIdx)
            }

            extractor.release()
            timeOffsetUs += clipMaxPtsUs + 33_333L
        }

        muxer.stop()
        muxer.release()
        muxer = null

        val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val outName = "Merged_$timestamp.mp4"
        val ok = saveVideoFileToMovies(context, tempOut, outName)
        if (ok) WorkshopStatus.SUCCESS to outName else WorkshopStatus.ERROR to null
    } catch (_: Exception) {
        WorkshopStatus.ERROR to null
    } finally {
        runCatching { muxer?.stop() }
        runCatching { muxer?.release() }
        tempOut.delete()
    }
}

internal suspend fun mirrorVideoOpenGl(
    context: Context,
    sourceUri: Uri,
    compress: Boolean = false
): Pair<WorkshopStatus, String?> = withContext(Dispatchers.IO) {
    val videoExtractor = MediaExtractor()
    val audioExtractor = MediaExtractor()
    val tempOut = File(context.cacheDir, "mirror_tmp_${System.currentTimeMillis()}.mp4")

    var eglDisplay = EGL14.EGL_NO_DISPLAY
    var eglContext = EGL14.EGL_NO_CONTEXT
    var eglSurface = EGL14.EGL_NO_SURFACE
    var decoder: MediaCodec? = null
    var encoder: MediaCodec? = null
    var muxer: MediaMuxer? = null
    var decoderSurface: Surface? = null
    var surfaceTexture: SurfaceTexture? = null

    try {
        videoExtractor.setDataSource(context, sourceUri, null)
        var videoTrack = -1
        var inVideoFormat: MediaFormat? = null
        for (i in 0 until videoExtractor.trackCount) {
            val fmt = videoExtractor.getTrackFormat(i)
            if ((fmt.getString(MediaFormat.KEY_MIME) ?: "").startsWith("video/")) {
                videoTrack = i
                inVideoFormat = fmt
                break
            }
        }
        val vFmt = inVideoFormat ?: return@withContext WorkshopStatus.ERROR to null

        val rotation = runCatching {
            val r = MediaMetadataRetriever()
            r.setDataSource(context, sourceUri)
            val rot = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            r.release()
            rot
        }.getOrDefault(0)

        val rawW = vFmt.getInteger(MediaFormat.KEY_WIDTH)
        val rawH = vFmt.getInteger(MediaFormat.KEY_HEIGHT)
        val scale = if (compress) minOf(1.0, 1280.0 / maxOf(rawW, rawH), 720.0 / minOf(rawW, rawH)) else 1.0
        val width = ((rawW * scale).toInt() / 16 * 16).coerceAtLeast(16)
        val height = ((rawH * scale).toInt() / 16 * 16).coerceAtLeast(16)
        val bitrate = if (compress) {
            val target = (width.toLong() * height * 2).coerceIn(150_000L, 2_000_000L).toInt()
            if (vFmt.containsKey(MediaFormat.KEY_BIT_RATE)) minOf(target, (vFmt.getInteger(MediaFormat.KEY_BIT_RATE) / 2).coerceAtLeast(1)) else target
        } else if (vFmt.containsKey(MediaFormat.KEY_BIT_RATE)) {
            vFmt.getInteger(MediaFormat.KEY_BIT_RATE).coerceIn(2_000_000, 8_000_000)
        } else 4_000_000
        val fps = if (vFmt.containsKey(MediaFormat.KEY_FRAME_RATE)) {
            vFmt.getInteger(MediaFormat.KEY_FRAME_RATE).coerceIn(24, 60)
        } else 30

        val outVideoFormat = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, bitrate)
            setInteger(MediaFormat.KEY_FRAME_RATE, fps)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        }

        encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC).apply {
            configure(outVideoFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        }
        val encoderInputSurface = encoder.createInputSurface()
        encoder.start()

        eglDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        val version = IntArray(2)
        EGL14.eglInitialize(eglDisplay, version, 0, version, 1)
        val attribList = intArrayOf(
            EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8,
            EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
            0x3142, 1,
            EGL14.EGL_NONE
        )
        val configs = arrayOfNulls<android.opengl.EGLConfig>(1)
        val numConfigs = IntArray(1)
        EGL14.eglChooseConfig(eglDisplay, attribList, 0, configs, 0, 1, numConfigs, 0)
        val ctxAttribs = intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE)
        eglContext = EGL14.eglCreateContext(eglDisplay, configs[0], EGL14.EGL_NO_CONTEXT, ctxAttribs, 0)
        val surfAttribs = intArrayOf(EGL14.EGL_NONE)
        eglSurface = EGL14.eglCreateWindowSurface(eglDisplay, configs[0], encoderInputSurface, surfAttribs, 0)
        EGL14.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext)

        val textures = IntArray(1)
        GLES20.glGenTextures(1, textures, 0)
        val texId = textures[0]
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, texId)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)

        val frameSync = Object()
        var frameAvailable = false
        surfaceTexture = SurfaceTexture(texId).apply {
            setOnFrameAvailableListener {
                synchronized(frameSync) {
                    frameAvailable = true
                    frameSync.notifyAll()
                }
            }
        }
        decoderSurface = Surface(surfaceTexture)

        val program = createMirrorGlProgram(flipHorizontal = (rotation == 0 || rotation == 180), mirror = !compress)
        val quadBuffer = createQuadBuffer()

        val inMime = vFmt.getString(MediaFormat.KEY_MIME)!!
        decoder = MediaCodec.createDecoderByType(inMime).apply {
            configure(vFmt, decoderSurface, null, 0)
            start()
        }

        muxer = MediaMuxer(tempOut.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4).apply {
            if (rotation != 0) setOrientationHint(rotation)
        }
        var outVideoTrack = -1
        var muxerStarted = false

        videoExtractor.selectTrack(videoTrack)
        val decInfo = MediaCodec.BufferInfo()
        val encInfo = MediaCodec.BufferInfo()
        var inputDone = false
        var outputDone = false
        val stMatrix = FloatArray(16)

        while (!outputDone) {
            if (!inputDone) {
                val inIdx = decoder.dequeueInputBuffer(10_000L)
                if (inIdx >= 0) {
                    val inBuf = decoder.getInputBuffer(inIdx)!!
                    val sz = videoExtractor.readSampleData(inBuf, 0)
                    if (sz < 0) {
                        decoder.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        inputDone = true
                    } else {
                        decoder.queueInputBuffer(inIdx, 0, sz, videoExtractor.sampleTime, 0)
                        videoExtractor.advance()
                    }
                }
            }

            val outDecIdx = decoder.dequeueOutputBuffer(decInfo, 10_000L)
            if (outDecIdx >= 0) {
                val doRender = decInfo.size > 0
                val isEos = (decInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                decoder.releaseOutputBuffer(outDecIdx, doRender)

                if (doRender) {
                    synchronized(frameSync) {
                        while (!frameAvailable) {
                            frameSync.wait(500L)
                            break
                        }
                        frameAvailable = false
                    }
                    surfaceTexture.updateTexImage()
                    surfaceTexture.getTransformMatrix(stMatrix)

                    GLES20.glViewport(0, 0, width, height)
                    drawMirroredQuad(program, quadBuffer, texId, stMatrix)
                    EGLExt.eglPresentationTimeANDROID(eglDisplay, eglSurface, decInfo.presentationTimeUs * 1000L)
                    EGL14.eglSwapBuffers(eglDisplay, eglSurface)
                }

                if (isEos) {
                    encoder.signalEndOfInputStream()
                }
            }

            var outEncIdx = encoder.dequeueOutputBuffer(encInfo, 0L)
            while (outEncIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED || outEncIdx >= 0) {
                if (outEncIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    if (outVideoTrack < 0) {
                        outVideoTrack = muxer.addTrack(encoder.outputFormat)
                        muxer.start()
                        muxerStarted = true
                    }
                } else if (outEncIdx >= 0) {
                    val outBuf = encoder.getOutputBuffer(outEncIdx)
                    if (outBuf != null && encInfo.size > 0 && (encInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 && muxerStarted) {
                        outBuf.position(encInfo.offset)
                        outBuf.limit(encInfo.offset + encInfo.size)
                        muxer.writeSampleData(outVideoTrack, outBuf, encInfo)
                    }
                    encoder.releaseOutputBuffer(outEncIdx, false)
                    if ((encInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                        outputDone = true
                    }
                }
                outEncIdx = encoder.dequeueOutputBuffer(encInfo, 0L)
            }
        }

        // Копируем аудиодорожку 1-в-1 без потерь во второй временный файл
        if (muxerStarted) muxer.stop()
        muxer.release()
        muxer = null

        val finalOut = File(context.cacheDir, "mirror_av_${System.currentTimeMillis()}.mp4")
        val mergedAudioOk = muxVideoAndOriginalAudio(context, tempOut, sourceUri, rotation, finalOut)
        if (compress && !mergedAudioOk) {
            audioExtractor.setDataSource(context, sourceUri, null)
            val hasAudio = (0 until audioExtractor.trackCount).any {
                audioExtractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            }
            if (hasAudio) {
                finalOut.delete()
                return@withContext WorkshopStatus.ERROR to null
            }
        }
        val resultFile = if (mergedAudioOk) finalOut else tempOut

        val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val outName = if (compress) "Compressed_$timestamp.mp4" else "Mirrored_$timestamp.mp4"
        val saved = saveVideoFileToMovies(context, resultFile, outName)
        finalOut.delete()
        if (saved) WorkshopStatus.SUCCESS to outName else WorkshopStatus.ERROR to null
    } catch (_: Exception) {
        WorkshopStatus.ERROR to null
    } finally {
        runCatching { decoder?.stop(); decoder?.release() }
        runCatching { encoder?.stop(); encoder?.release() }
        runCatching { muxer?.stop(); muxer?.release() }
        runCatching { decoderSurface?.release() }
        runCatching { surfaceTexture?.release() }
        if (eglDisplay != EGL14.EGL_NO_DISPLAY) {
            EGL14.eglMakeCurrent(eglDisplay, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
            EGL14.eglDestroySurface(eglDisplay, eglSurface)
            EGL14.eglDestroyContext(eglDisplay, eglContext)
            EGL14.eglTerminate(eglDisplay)
        }
        tempOut.delete()
        runCatching { videoExtractor.release() }
        runCatching { audioExtractor.release() }
    }
}

private fun muxVideoAndOriginalAudio(
    context: Context,
    videoOnlyFile: File,
    originalUri: Uri,
    rotation: Int,
    outFile: File
): Boolean {
    val vExt = MediaExtractor()
    val aExt = MediaExtractor()
    return try {
        vExt.setDataSource(videoOnlyFile.absolutePath)
        aExt.setDataSource(context, originalUri, null)

        var vTrack = -1
        var vFmt: MediaFormat? = null
        for (i in 0 until vExt.trackCount) {
            val f = vExt.getTrackFormat(i)
            if ((f.getString(MediaFormat.KEY_MIME) ?: "").startsWith("video/")) {
                vTrack = i; vFmt = f; break
            }
        }
        var aTrack = -1
        var aFmt: MediaFormat? = null
        for (i in 0 until aExt.trackCount) {
            val f = aExt.getTrackFormat(i)
            if ((f.getString(MediaFormat.KEY_MIME) ?: "").startsWith("audio/")) {
                aTrack = i; aFmt = f; break
            }
        }
        if (vTrack < 0 || vFmt == null || aTrack < 0 || aFmt == null) return false

        val muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4).apply {
            if (rotation != 0) setOrientationHint(rotation)
        }
        val outV = muxer.addTrack(vFmt)
        val outA = muxer.addTrack(aFmt)
        muxer.start()

        val buf = ByteBuffer.allocate(1024 * 1024)
        val info = MediaCodec.BufferInfo()

        vExt.selectTrack(vTrack)
        while (true) {
            val sz = vExt.readSampleData(buf, 0)
            if (sz < 0) break
            info.offset = 0; info.size = sz; info.presentationTimeUs = vExt.sampleTime
            info.flags = if ((vExt.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0
            muxer.writeSampleData(outV, buf, info)
            vExt.advance()
        }

        aExt.selectTrack(aTrack)
        while (true) {
            val sz = aExt.readSampleData(buf, 0)
            if (sz < 0) break
            info.offset = 0; info.size = sz; info.presentationTimeUs = aExt.sampleTime
            info.flags = if ((aExt.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0
            muxer.writeSampleData(outA, buf, info)
            aExt.advance()
        }

        muxer.stop()
        muxer.release()
        true
    } catch (_: Exception) {
        false
    } finally {
        runCatching { vExt.release() }
        runCatching { aExt.release() }
    }
}

private fun createMirrorGlProgram(flipHorizontal: Boolean, mirror: Boolean = true): Int {
    val vs = """
        attribute vec4 aPos;
        attribute vec2 aTex;
        uniform mat4 uSTMatrix;
        varying vec2 vTex;
        void main() {
            gl_Position = aPos;
            vec2 flipped = ${if (!mirror) "aTex" else if (flipHorizontal) "vec2(1.0 - aTex.x, aTex.y)" else "vec2(aTex.x, 1.0 - aTex.y)"};
            vTex = (uSTMatrix * vec4(flipped, 0.0, 1.0)).xy;
        }
    """.trimIndent()
    val fs = """
        #extension GL_OES_EGL_image_external : require
        precision mediump float;
        varying vec2 vTex;
        uniform samplerExternalOES sTex;
        void main() {
            gl_FragColor = texture2D(sTex, vTex);
        }
    """.trimIndent()
    val vShader = GLES20.glCreateShader(GLES20.GL_VERTEX_SHADER).also {
        GLES20.glShaderSource(it, vs); GLES20.glCompileShader(it)
    }
    val fShader = GLES20.glCreateShader(GLES20.GL_FRAGMENT_SHADER).also {
        GLES20.glShaderSource(it, fs); GLES20.glCompileShader(it)
    }
    return GLES20.glCreateProgram().also {
        GLES20.glAttachShader(it, vShader)
        GLES20.glAttachShader(it, fShader)
        GLES20.glLinkProgram(it)
    }
}

private fun createQuadBuffer(): FloatBuffer {
    val data = floatArrayOf(
        -1f, -1f, 0f, 0f,
         1f, -1f, 1f, 0f,
        -1f,  1f, 0f, 1f,
         1f,  1f, 1f, 1f
    )
    return ByteBuffer.allocateDirect(data.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().apply {
        put(data); position(0)
    }
}

private fun drawMirroredQuad(program: Int, quad: FloatBuffer, texId: Int, stMatrix: FloatArray) {
    GLES20.glUseProgram(program)
    val aPos = GLES20.glGetAttribLocation(program, "aPos")
    val aTex = GLES20.glGetAttribLocation(program, "aTex")
    val uMat = GLES20.glGetUniformLocation(program, "uSTMatrix")

    quad.position(0)
    GLES20.glVertexAttribPointer(aPos, 2, GLES20.GL_FLOAT, false, 16, quad)
    GLES20.glEnableVertexAttribArray(aPos)

    quad.position(2)
    GLES20.glVertexAttribPointer(aTex, 2, GLES20.GL_FLOAT, false, 16, quad)
    GLES20.glEnableVertexAttribArray(aTex)

    GLES20.glUniformMatrix4fv(uMat, 1, false, stMatrix, 0)
    GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
    GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, texId)
    GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
}

private fun saveVideoFileToMovies(context: Context, sourceFile: File, outName: String): Boolean {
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

private fun queryImagesFromMediaStore(context: Context): List<WorkshopFileItem> {
    val result = mutableListOf<WorkshopFileItem>()
    val collectionUri = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
    val projection = arrayOf(
        MediaStore.MediaColumns._ID,
        MediaStore.MediaColumns.DISPLAY_NAME,
        MediaStore.MediaColumns.SIZE,
        MediaStore.MediaColumns.DATE_ADDED
    )
    val selection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        "${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?"
    } else {
        "${MediaStore.MediaColumns.DISPLAY_NAME} LIKE ? OR ${MediaStore.MediaColumns.DISPLAY_NAME} LIKE ? OR ${MediaStore.MediaColumns.DISPLAY_NAME} LIKE ? OR ${MediaStore.MediaColumns.DISPLAY_NAME} LIKE ?"
    }
    val selectionArgs = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        arrayOf("%CleanKit%")
    } else {
        arrayOf("Cover_%", "CleanPhoto_%", "LitePhoto_%", "CleanKit_%")
    }
    val sortOrder = "${MediaStore.MediaColumns.DATE_ADDED} DESC"

    context.contentResolver.query(
        collectionUri,
        projection,
        selection,
        selectionArgs,
        sortOrder
    )?.use { cursor ->
        val idCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
        val nameCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME)
        val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.SIZE)
        val dateCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_ADDED)

        while (cursor.moveToNext()) {
            val id = cursor.getLong(idCol)
            val contentUri = ContentUris.withAppendedId(collectionUri, id)
            result.add(
                WorkshopFileItem(
                    id = contentUri.toString(),
                    name = cursor.getString(nameCol) ?: "CleanKit",
                    isImage = true,
                    sizeBytes = cursor.getLong(sizeCol),
                    dateAddedSec = cursor.getLong(dateCol)
                )
            )
        }
    }
    return result
}

private fun getVideoDurationMs(context: Context, uri: Uri): Long {
    val retriever = MediaMetadataRetriever()
    return try {
        retriever.setDataSource(context, uri)
        retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
    } catch (_: Exception) {
        0L
    } finally {
        runCatching { retriever.release() }
    }
}

private fun extractScaledPreviewBitmap(context: Context, uri: Uri, timeUs: Long, maxDim: Int): Bitmap? {
    val retriever = MediaMetadataRetriever()
    return try {
        retriever.setDataSource(context, uri)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            retriever.getScaledFrameAtTime(
                timeUs,
                MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                maxDim,
                maxDim
            )
        } else {
            val raw = retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC) ?: return null
            val scale = maxDim.toFloat() / maxOf(raw.width, raw.height).coerceAtLeast(1)
            if (scale < 1f) {
                val scaled = Bitmap.createScaledBitmap(
                    raw,
                    (raw.width * scale).toInt().coerceAtLeast(1),
                    (raw.height * scale).toInt().coerceAtLeast(1),
                    true
                )
                raw.recycle()
                scaled
            } else raw
        }
    } catch (_: Exception) {
        null
    } finally {
        runCatching { retriever.release() }
    }
}

internal fun extractFullFrameBitmap(context: Context, uri: Uri, timeUs: Long): Bitmap? {
    val retriever = MediaMetadataRetriever()
    return try {
        retriever.setDataSource(context, uri)
        retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST)
            ?: retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
    } catch (_: Exception) {
        null
    } finally {
        runCatching { retriever.release() }
    }
}

internal suspend fun executePhotoOp(
    context: Context,
    sourceUri: Uri,
    op: MediaWorkshopOp
): Pair<WorkshopStatus, String?> = withContext(Dispatchers.IO) {
    return@withContext try {
        val raw = context.contentResolver.openInputStream(sourceUri)?.use { input ->
            BitmapFactory.decodeStream(input)
        } ?: return@withContext WorkshopStatus.ERROR to null
        val decoded = try {
            normalizePhotoOrientation(context, sourceUri, raw)
        } catch (e: Exception) {
            raw.recycle()
            throw e
        }
        if (decoded !== raw) raw.recycle()

        val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())

        if (op.name.startsWith("PHOTO_")) {
            try {
                val result = transformPhoto(decoded, op)
                try {
                    val format = when (op) {
                        MediaWorkshopOp.PHOTO_PNG -> Bitmap.CompressFormat.PNG
                        MediaWorkshopOp.PHOTO_WEBP -> webpPhotoFormat()
                        else -> Bitmap.CompressFormat.JPEG
                    }
                    val extension = when (format) {
                        Bitmap.CompressFormat.PNG -> "png"
                        webpPhotoFormat() -> "webp"
                        else -> "jpg"
                    }
                    val quality = when (op) {
                        MediaWorkshopOp.PHOTO_QUALITY_50 -> 50
                        MediaWorkshopOp.PHOTO_QUALITY_90 -> 90
                        else -> 95
                    }
                    val name = "CleanKit_${op.name}_${timestamp}_${java.util.UUID.randomUUID()}.$extension"
                    return@withContext if (saveBitmapToPictures(context, result, name, quality, format))
                        WorkshopStatus.SUCCESS to name else WorkshopStatus.ERROR to null
                } finally {
                    if (result !== decoded) result.recycle()
                }
            } finally { decoded.recycle() }
        }
        val (outBitmap, outName, quality) = if (op == MediaWorkshopOp.COMPRESS_PHOTO) {
            val maxSide = 1600
            val biggest = maxOf(decoded.width, decoded.height)
            val scaled = if (biggest > maxSide) {
                val ratio = maxSide.toFloat() / biggest
                val s = Bitmap.createScaledBitmap(
                    decoded,
                    (decoded.width * ratio).toInt().coerceAtLeast(1),
                    (decoded.height * ratio).toInt().coerceAtLeast(1),
                    true
                )
                decoded.recycle()
                s
            } else {
                decoded
            }
            Triple(scaled, "LitePhoto_$timestamp.jpg", 78)
        } else {
            Triple(decoded, "CleanPhoto_$timestamp.jpg", 95)
        }

        val ok = saveBitmapToPictures(context, outBitmap, outName, quality)
        outBitmap.recycle()
        if (ok) WorkshopStatus.SUCCESS to outName else WorkshopStatus.ERROR to null
    } catch (_: Exception) {
        WorkshopStatus.ERROR to null
    }
}

private fun normalizePhotoOrientation(context: Context, uri: Uri, source: Bitmap): Bitmap {
    val orientation = if (Build.VERSION.SDK_INT >= 24) {
        runCatching {
            context.contentResolver.openInputStream(uri)?.use {
                android.media.ExifInterface(it).getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION, 1)
            }
        }.getOrNull() ?: 1
    } else {
        // Framework ExifInterface requires a file path before API 24.
        val temp = File.createTempFile("photo_exif_", ".img", context.cacheDir)
        try {
            runCatching {
                context.contentResolver.openInputStream(uri)?.use { input ->
                    temp.outputStream().use { input.copyTo(it) }
                }
                android.media.ExifInterface(temp.absolutePath).getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION, 1)
            }.getOrDefault(1)
        } finally { temp.delete() }
    }
    val matrix = android.graphics.Matrix().apply {
        when (orientation) {
            2 -> setScale(-1f, 1f)
            3 -> setRotate(180f)
            4 -> setScale(1f, -1f)
            5 -> { setRotate(90f); postScale(-1f, 1f) }
            6 -> setRotate(90f)
            7 -> { setRotate(-90f); postScale(-1f, 1f) }
            8 -> setRotate(-90f)
            else -> return source
        }
    }
    return Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true)
}

private fun transformPhoto(source: Bitmap, op: MediaWorkshopOp): Bitmap {
    val angle = when (op) {
        MediaWorkshopOp.PHOTO_ROTATE_90 -> 90f
        MediaWorkshopOp.PHOTO_ROTATE_180 -> 180f
        MediaWorkshopOp.PHOTO_ROTATE_270 -> 270f
        else -> 0f
    }
    if (angle != 0f || op == MediaWorkshopOp.PHOTO_FLIP_H || op == MediaWorkshopOp.PHOTO_FLIP_V) {
        val matrix = android.graphics.Matrix().apply {
            if (angle != 0f) setRotate(angle)
            else setScale(if (op == MediaWorkshopOp.PHOTO_FLIP_H) -1f else 1f,
                if (op == MediaWorkshopOp.PHOTO_FLIP_V) -1f else 1f)
        }
        return Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true)
    }
    val ratio = when (op) {
        MediaWorkshopOp.PHOTO_CROP_SQUARE -> 1f
        MediaWorkshopOp.PHOTO_CROP_43 -> 4f / 3f
        MediaWorkshopOp.PHOTO_CROP_169 -> 16f / 9f
        MediaWorkshopOp.PHOTO_CROP_916 -> 9f / 16f
        else -> 0f
    }
    if (ratio > 0f) {
        val w = minOf(source.width, (source.height * ratio).toInt().coerceAtLeast(1))
        val h = minOf(source.height, (source.width / ratio).toInt().coerceAtLeast(1))
        return Bitmap.createBitmap(source, (source.width - w) / 2, (source.height - h) / 2, w, h)
    }
    val limit = when (op) {
        MediaWorkshopOp.PHOTO_RESIZE_1080 -> 1080
        MediaWorkshopOp.PHOTO_RESIZE_2160 -> 2160
        else -> 0
    }
    if (limit > 0 && maxOf(source.width, source.height) > limit) {
        val scale = limit.toFloat() / maxOf(source.width, source.height)
        return Bitmap.createScaledBitmap(source, (source.width * scale).toInt().coerceAtLeast(1),
            (source.height * scale).toInt().coerceAtLeast(1), true)
    }
    return source
}

@Suppress("DEPRECATION")
private fun webpPhotoFormat(): Bitmap.CompressFormat =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) Bitmap.CompressFormat.WEBP_LOSSY
    else Bitmap.CompressFormat.WEBP

private fun saveBitmapToPictures(
    context: Context,
    bitmap: Bitmap,
    fileName: String,
    quality: Int,
    format: Bitmap.CompressFormat = Bitmap.CompressFormat.JPEG
): Boolean {
    return try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Images.Media.MIME_TYPE, when (format) {
                    Bitmap.CompressFormat.PNG -> "image/png"
                    webpPhotoFormat() -> "image/webp"
                    else -> "image/jpeg"
                })
                put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/CleanKit")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
            val uri = context.contentResolver.insert(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                values
            ) ?: return false

            try {
                val saved = context.contentResolver.openOutputStream(uri)?.use { out ->
                    bitmap.compress(format, quality, out)
                } == true
                if (!saved) { context.contentResolver.delete(uri, null, null); return false }
            } catch (e: Exception) {
                context.contentResolver.delete(uri, null, null)
                throw e
            }
            val done = ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }
            context.contentResolver.update(uri, done, null, null)
        } else {
            @Suppress("DEPRECATION")
            val dir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES),
                "CleanKit"
            ).apply { mkdirs() }
            val file = File(dir, fileName)
            if (!file.outputStream().use { out -> bitmap.compress(format, quality, out) }) {
                file.delete()
                return false
            }
            android.media.MediaScannerConnection.scanFile(context, arrayOf(file.absolutePath), null, null)
        }
        true
    } catch (_: Exception) {
        false
    }
}


internal suspend fun rotateVideoMetadata(context: Context, uri: Uri, angle: Int, speed: Double = 1.0): Pair<WorkshopStatus, String?> = withContext(Dispatchers.IO) {
    val temp = File.createTempFile("rotate_", ".mp4", context.cacheDir)
    val extractor = MediaExtractor()
    val metadata = MediaMetadataRetriever()
    var muxer: MediaMuxer? = null
    var adjustedAudio: File? = null
    var audioReader: MediaExtractor? = null
    try {
        metadata.setDataSource(context, uri)
        val rotation = metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
        extractor.setDataSource(context, uri, null)
        val output = MediaMuxer(temp.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        muxer = output
        output.setOrientationHint(((rotation + angle) % 360 + 360) % 360)
        val tracks = mutableMapOf<Int, Int>()
        var hasVideo = false
        var capacity = 1024 * 1024
        for (i in 0 until extractor.trackCount) {
            val format = extractor.getTrackFormat(i)
            val mime = format.getString(MediaFormat.KEY_MIME) ?: continue
            if (!mime.startsWith("video/") && !mime.startsWith("audio/")) continue
            if (speed != 1.0 && !mime.startsWith("video/")) continue
            if (mime.startsWith("video/")) hasVideo = true
            if (format.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) capacity = maxOf(capacity, format.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE))
            tracks[i] = output.addTrack(format)
            extractor.selectTrack(i)
        }
        check(hasVideo)
        var adjustedTrack = -1
        if (speed != 1.0 && (0 until extractor.trackCount).any {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            }) {
            adjustedAudio = File.createTempFile("speed_audio_", ".m4a", context.cacheDir)
            encodeSpeedAudio(context, uri, speed, adjustedAudio!!)
            val reader = MediaExtractor()
            audioReader = reader
            reader.setDataSource(adjustedAudio.absolutePath)
            adjustedTrack = output.addTrack(reader.getTrackFormat(0))
            reader.selectTrack(0)
        }
        output.start()
        val buffer = ByteBuffer.allocateDirect(capacity)
        val info = MediaCodec.BufferInfo()
        while (extractor.sampleTrackIndex >= 0) {
            buffer.clear()
            val size = extractor.readSampleData(buffer, 0)
            if (size < 0) break
            val flags = if (extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0
            info.set(0, size, (extractor.sampleTime / speed).toLong(), flags)
            output.writeSampleData(tracks.getValue(extractor.sampleTrackIndex), buffer, info)
            extractor.advance()
        }
        audioReader?.let { reader ->
            while (reader.sampleTrackIndex >= 0) {
                buffer.clear()
                val size = reader.readSampleData(buffer, 0)
                if (size < 0) break
                info.set(0, size, reader.sampleTime, 0)
                output.writeSampleData(adjustedTrack, buffer, info)
                reader.advance()
            }
        }
        output.stop()
        output.release()
        muxer = null
        val name = if (speed == 1.0) "CleanRec_Rotate_${System.currentTimeMillis()}.mp4"
        else "CleanRec_Speed_${speed}x_${System.currentTimeMillis()}.mp4"
        if (saveVideoFileToMovies(context, temp, name)) WorkshopStatus.SUCCESS to name else WorkshopStatus.ERROR to null
    } catch (_: Exception) {
        WorkshopStatus.ERROR to null
    } finally {
        runCatching { muxer?.release() }
        runCatching { extractor.release() }
        runCatching { metadata.release() }
        runCatching { audioReader?.release() }
        adjustedAudio?.delete()
        temp.delete()
    }
}


// Decode to PCM, resample in frame units, then encode a new AAC track.
// Unlike retimestamping compressed AAC, this changes the actual sample count.
private suspend fun encodeSpeedAudio(context: Context, uri: Uri, speed: Double, target: File) {
    require(speed.isFinite() && speed > 0.0)
    val source = MediaExtractor()
    val pcm = File.createTempFile("speed_pcm_", ".raw", context.cacheDir)
    var decoder: MediaCodec? = null
    var encoder: MediaCodec? = null
    var muxer: MediaMuxer? = null
    try {
        source.setDataSource(context, uri, null)
        val track = (0 until source.trackCount).first { source.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true }
        val format = source.getTrackFormat(track)
        source.selectTrack(track)
        val dec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
        decoder = dec
        dec.configure(format, null, null, 0)
        dec.start()
        var rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
        var inputDone = false
        var outputDone = false
        var frame = 0L
        var next = 0.0
        var lastProgress = android.os.SystemClock.elapsedRealtime()
        val info = MediaCodec.BufferInfo()
        pcm.outputStream().buffered().use { out ->
            while (!outputDone) {
                kotlinx.coroutines.currentCoroutineContext().ensureActive()
                check(android.os.SystemClock.elapsedRealtime() - lastProgress < 30000) { "Audio decoder stalled" }
                if (!inputDone) {
                    val i = dec.dequeueInputBuffer(10000)
                    if (i >= 0) {
                        val b = dec.getInputBuffer(i)!!
                        b.clear()
                        val n = source.readSampleData(b, 0)
                        if (n < 0) {
                            dec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            dec.queueInputBuffer(i, 0, n, source.sampleTime, 0)
                            source.advance()
                        }
                        lastProgress = android.os.SystemClock.elapsedRealtime()
                    }
                }
                val i = dec.dequeueOutputBuffer(info, 10000)
                if (i == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    val f = dec.outputFormat
                    rate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    channels = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    check(!f.containsKey("pcm-encoding") || f.getInteger("pcm-encoding") == android.media.AudioFormat.ENCODING_PCM_16BIT)
                } else if (i >= 0) {
                    val b = dec.getOutputBuffer(i)!!
                    b.position(info.offset)
                    b.limit(info.offset + info.size)
                    val sample = ByteArray(channels * 2)
                    while (b.remaining() >= sample.size) {
                        b.get(sample)
                        while (next < frame + 1.0) {
                            out.write(sample)
                            next += speed
                        }
                        frame++
                    }
                    outputDone = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                    dec.releaseOutputBuffer(i, false)
                    lastProgress = android.os.SystemClock.elapsedRealtime()
                }
            }
        }
        dec.stop(); dec.release(); decoder = null
        check(pcm.length() > 0)
        val enc = MediaCodec.createEncoderByType("audio/mp4a-latm")
        encoder = enc
        val aac = MediaFormat.createAudioFormat("audio/mp4a-latm", rate, channels)
        aac.setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
        aac.setInteger(MediaFormat.KEY_BIT_RATE, 128000)
        enc.configure(aac, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        enc.start()
        val writer = MediaMuxer(target.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        muxer = writer
        var outputTrack = -1
        var samples = 0L
        inputDone = false; outputDone = false
        lastProgress = android.os.SystemClock.elapsedRealtime()
        pcm.inputStream().buffered().use { input ->
            while (!outputDone) {
                kotlinx.coroutines.currentCoroutineContext().ensureActive()
                check(android.os.SystemClock.elapsedRealtime() - lastProgress < 30000) { "Audio encoder stalled" }
                if (!inputDone) {
                    val i = enc.dequeueInputBuffer(10000)
                    if (i >= 0) {
                        val b = enc.getInputBuffer(i)!!
                        b.clear()
                        val frameBytes = channels * 2
                        val bytes = ByteArray(minOf(b.remaining(), 16384) / frameBytes * frameBytes)
                        check(bytes.isNotEmpty())
                        var n = 0
                        while (n < bytes.size) {
                            val count = input.read(bytes, n, bytes.size - n)
                            if (count < 0) break
                            n += count
                        }
                        val pts = samples * 1000000L / rate
                        if (n == 0) {
                            enc.queueInputBuffer(i, 0, 0, pts, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            check(n % frameBytes == 0)
                            b.put(bytes, 0, n)
                            enc.queueInputBuffer(i, 0, n, pts, 0)
                            samples += n / frameBytes
                        }
                        lastProgress = android.os.SystemClock.elapsedRealtime()
                    }
                }
                val i = enc.dequeueOutputBuffer(info, 10000)
                if (i == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    outputTrack = writer.addTrack(enc.outputFormat)
                    writer.start()
                } else if (i >= 0) {
                    if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                        check(outputTrack >= 0)
                        val b = enc.getOutputBuffer(i)!!
                        b.position(info.offset); b.limit(info.offset + info.size)
                        writer.writeSampleData(outputTrack, b, info)
                    }
                    outputDone = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                    enc.releaseOutputBuffer(i, false)
                    lastProgress = android.os.SystemClock.elapsedRealtime()
                }
            }
        }
        writer.stop(); writer.release(); muxer = null
    } finally {
        runCatching { decoder?.release() }
        runCatching { encoder?.release() }
        runCatching { muxer?.release() }
        runCatching { source.release() }
        pcm.delete()
    }
}

internal suspend fun replaceVideoAudio(context: Context, videoUri: Uri, audioUri: Uri): Pair<WorkshopStatus, String?> = withContext(Dispatchers.IO) {
    val video = MediaExtractor()
    val audio = MediaExtractor()
    val metadata = MediaMetadataRetriever()
    var temp: File? = null
    var muxer: MediaMuxer? = null
    try {
        video.setDataSource(context, videoUri, null)
        audio.setDataSource(context, audioUri, null)
        val vi = (0 until video.trackCount).first { video.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true }
        val ai = (0 until audio.trackCount).first { audio.getTrackFormat(it).getString(MediaFormat.KEY_MIME) == MediaFormat.MIMETYPE_AUDIO_AAC }
        val vf = video.getTrackFormat(vi)
        val af = audio.getTrackFormat(ai)
        metadata.setDataSource(context, videoUri)
        val durationUs = if (vf.containsKey(MediaFormat.KEY_DURATION)) vf.getLong(MediaFormat.KEY_DURATION)
            else (metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L) * 1000L
        check(durationUs > 0L)
        val rotation = metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
        val file = File.createTempFile("replace_audio_", ".mp4", context.cacheDir)
        temp = file
        val output = MediaMuxer(file.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        muxer = output
        output.setOrientationHint(rotation)
        val vt = output.addTrack(vf)
        val at = output.addTrack(af)
        video.selectTrack(vi)
        audio.selectTrack(ai)
        val videoStart = video.sampleTime
        val audioStart = audio.sampleTime
        check(videoStart >= 0 && audioStart >= 0)
        output.start()
        var buffer = ByteBuffer.allocateDirect(maxOf(1024 * 1024,
            if (vf.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) vf.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE) else 0,
            if (af.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) af.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE) else 0))
        val info = MediaCodec.BufferInfo()
        var videoCount = 0
        var audioCount = 0
        while (true) {
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            val vp = if (video.sampleTrackIndex >= 0) video.sampleTime - videoStart else Long.MAX_VALUE
            val ap = if (audio.sampleTrackIndex >= 0) audio.sampleTime - audioStart else Long.MAX_VALUE
            if (vp == Long.MAX_VALUE && ap >= durationUs) break
            val useVideo = vp != Long.MAX_VALUE && (vp <= ap || ap >= durationUs)
            val source = if (useVideo) video else audio
            val pts = if (useVideo) vp else ap
            if (Build.VERSION.SDK_INT >= 28) {
                val needed = source.sampleSize
                check(needed in 1L..Int.MAX_VALUE.toLong())
                if (needed > buffer.capacity()) buffer = ByteBuffer.allocateDirect(needed.toInt())
            }
            buffer.clear()
            val size = source.readSampleData(buffer, 0)
            check(size > 0 && size <= buffer.capacity())
            check(source.sampleFlags and MediaExtractor.SAMPLE_FLAG_ENCRYPTED == 0)
            val flags = if (source.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0
            info.set(0, size, pts, flags)
            output.writeSampleData(if (useVideo) vt else at, buffer, info)
            if (useVideo) videoCount++ else audioCount++
            source.advance()
        }
        check(videoCount > 0 && audioCount > 0)
        output.stop()
        output.release()
        muxer = null
        val name = "CleanRec_Audio_${System.currentTimeMillis()}.mp4"
        if (saveVideoFileToMovies(context, file, name)) WorkshopStatus.SUCCESS to name else WorkshopStatus.ERROR to null
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (_: Exception) {
        WorkshopStatus.ERROR to null
    } finally {
        runCatching { muxer?.release() }
        runCatching { video.release() }
        runCatching { audio.release() }
        runCatching { metadata.release() }
        temp?.delete()
    }
}

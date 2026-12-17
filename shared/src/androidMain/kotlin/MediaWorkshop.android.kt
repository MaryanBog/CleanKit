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

    val pickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        val op = pendingOp
        pendingOp = null
        if (uri != null && op != null) {
            when (op) {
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
                MediaWorkshopOp.MIRROR_VIDEO -> {
                    scope.launch {
                        statusFlow.value = WorkshopStatus.PROCESSING
                        val (resStatus, fileName) = mirrorVideoOpenGl(context, uri)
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

            override fun runOperation(op: MediaWorkshopOp) {
                if (statusFlow.value == WorkshopStatus.PROCESSING) return
                if (op == MediaWorkshopOp.MERGE_VIDEOS) {
                    multiVideoLauncher.launch("video/*")
                    return
                }
                pendingOp = op
                val mime = if (op == MediaWorkshopOp.GRAB_COVER || op == MediaWorkshopOp.MIRROR_VIDEO) {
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

private suspend fun mirrorVideoOpenGl(
    context: Context,
    sourceUri: Uri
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
        val width = (rawW / 16) * 16
        val height = (rawH / 16) * 16
        val bitrate = if (vFmt.containsKey(MediaFormat.KEY_BIT_RATE)) {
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

        val program = createMirrorGlProgram(flipHorizontal = (rotation == 0 || rotation == 180))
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
        val resultFile = if (mergedAudioOk) finalOut else tempOut

        val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val outName = "Mirrored_$timestamp.mp4"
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

private fun createMirrorGlProgram(flipHorizontal: Boolean): Int {
    val vs = """
        attribute vec4 aPos;
        attribute vec2 aTex;
        uniform mat4 uSTMatrix;
        varying vec2 vTex;
        void main() {
            gl_Position = aPos;
            vec2 flipped = ${if (flipHorizontal) "vec2(1.0 - aTex.x, aTex.y)" else "vec2(aTex.x, 1.0 - aTex.y)"};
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

private fun extractFullFrameBitmap(context: Context, uri: Uri, timeUs: Long): Bitmap? {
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

private suspend fun executePhotoOp(
    context: Context,
    sourceUri: Uri,
    op: MediaWorkshopOp
): Pair<WorkshopStatus, String?> = withContext(Dispatchers.IO) {
    return@withContext try {
        val decoded = context.contentResolver.openInputStream(sourceUri)?.use { input ->
            BitmapFactory.decodeStream(input)
        } ?: return@withContext WorkshopStatus.ERROR to null

        val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())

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

private fun saveBitmapToPictures(
    context: Context,
    bitmap: Bitmap,
    fileName: String,
    quality: Int
): Boolean {
    return try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/CleanKit")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
            val uri = context.contentResolver.insert(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                values
            ) ?: return false

            context.contentResolver.openOutputStream(uri)?.use { out ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, quality, out)
            }
            val done = ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }
            context.contentResolver.update(uri, done, null, null)
        } else {
            @Suppress("DEPRECATION")
            val dir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES),
                "CleanKit"
            ).apply { mkdirs() }
            File(dir, fileName).outputStream().use { out ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, quality, out)
            }
        }
        true
    } catch (_: Exception) {
        false
    }
}

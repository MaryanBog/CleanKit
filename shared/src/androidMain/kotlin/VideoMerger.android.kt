import android.content.ContentValues
import android.content.Context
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal suspend fun mergeVideosContinuous(
    context: Context,
    uris: List<Uri>
): Pair<WorkshopStatus, String?> = withContext(Dispatchers.IO) {
    val videoOnlyTmp = File(context.cacheDir, "merge_v_${System.currentTimeMillis()}.mp4")
    val audioOnlyTmp = File(context.cacheDir, "merge_a_${System.currentTimeMillis()}.m4a")
    val finalTmp = File(context.cacheDir, "merge_final_${System.currentTimeMillis()}.mp4")

    var eglDisplay = EGL14.EGL_NO_DISPLAY
    var eglContext = EGL14.EGL_NO_CONTEXT
    var eglSurface = EGL14.EGL_NO_SURFACE
    var encoder: MediaCodec? = null
    var videoMuxer: MediaMuxer? = null

    try {
        val firstExt = MediaExtractor()
        firstExt.setDataSource(context, uris.first(), null)
        var baseW = 0
        var baseH = 0
        for (i in 0 until firstExt.trackCount) {
            val fmt = firstExt.getTrackFormat(i)
            if ((fmt.getString(MediaFormat.KEY_MIME) ?: "").startsWith("video/")) {
                baseW = fmt.getInteger(MediaFormat.KEY_WIDTH)
                baseH = fmt.getInteger(MediaFormat.KEY_HEIGHT)
                break
            }
        }
        firstExt.release()
        if (baseW <= 0 || baseH <= 0) return@withContext WorkshopStatus.ERROR to null

        val firstRotation = runCatching {
            val r = MediaMetadataRetriever()
            r.setDataSource(context, uris.first())
            val rot = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            r.release()
            rot
        }.getOrDefault(0)

        val width = (baseW / 16) * 16
        val height = (baseH / 16) * 16

        val outVideoFormat = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, 4_000_000)
            setInteger(MediaFormat.KEY_FRAME_RATE, 30)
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
        eglContext = EGL14.eglCreateContext(eglDisplay, configs[0], EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0)
        eglSurface = EGL14.eglCreateWindowSurface(eglDisplay, configs[0], encoderInputSurface, intArrayOf(EGL14.EGL_NONE), 0)
        EGL14.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext)

        val program = createMergeGlProgram()
        val quadBuffer = createMergeQuadBuffer()

        videoMuxer = MediaMuxer(videoOnlyTmp.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4).apply {
            if (firstRotation != 0) setOrientationHint(firstRotation)
        }
        var outVideoTrack = -1
        var muxerStarted = false
        val encInfo = MediaCodec.BufferInfo()
        var videoOffsetUs = 0L
        val clipDurationsUs = mutableListOf<Long>()

        for (uri in uris) {
            val extractor = MediaExtractor()
            extractor.setDataSource(context, uri, null)
            var vTrack = -1
            var vFmt: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                if ((fmt.getString(MediaFormat.KEY_MIME) ?: "").startsWith("video/")) {
                    vTrack = i
                    vFmt = fmt
                    break
                }
            }
            if (vTrack < 0 || vFmt == null) {
                extractor.release()
                continue
            }

            val textures = IntArray(1)
            GLES20.glGenTextures(1, textures, 0)
            val texId = textures[0]
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, texId)
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)

            val frameSync = Object()
            var frameAvailable = false
            val st = SurfaceTexture(texId).apply {
                setOnFrameAvailableListener {
                    synchronized(frameSync) {
                        frameAvailable = true
                        frameSync.notifyAll()
                    }
                }
            }
            val decSurface = Surface(st)

            val decoder = MediaCodec.createDecoderByType(vFmt.getString(MediaFormat.KEY_MIME)!!).apply {
                configure(vFmt, decSurface, null, 0)
                start()
            }

            extractor.selectTrack(vTrack)
            val decInfo = MediaCodec.BufferInfo()
            var inDone = false
            var decDone = false
            var firstClipPts = -1L
            var lastClipPts = 0L
            var prevClipPts = 0L
            val stMatrix = FloatArray(16)

            while (!decDone) {
                if (!inDone) {
                    val inIdx = decoder.dequeueInputBuffer(10_000L)
                    if (inIdx >= 0) {
                        val inBuf = decoder.getInputBuffer(inIdx)!!
                        val sz = extractor.readSampleData(inBuf, 0)
                        if (sz < 0) {
                            decoder.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inDone = true
                        } else {
                            decoder.queueInputBuffer(inIdx, 0, sz, extractor.sampleTime, 0)
                            extractor.advance()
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
                        st.updateTexImage()
                        st.getTransformMatrix(stMatrix)

                        val rawPts = decInfo.presentationTimeUs.coerceAtLeast(0L)
                        if (firstClipPts < 0L) firstClipPts = rawPts
                        val normPts = (rawPts - firstClipPts).coerceAtLeast(0L)
                        if (normPts > lastClipPts) {
                            prevClipPts = lastClipPts
                            lastClipPts = normPts
                        }

                        GLES20.glViewport(0, 0, width, height)
                        drawMergeQuad(program, quadBuffer, texId, stMatrix)
                        EGLExt.eglPresentationTimeANDROID(eglDisplay, eglSurface, (videoOffsetUs + normPts) * 1000L)
                        EGL14.eglSwapBuffers(eglDisplay, eglSurface)
                    }

                    if (isEos) decDone = true
                }

                var outEncIdx = encoder.dequeueOutputBuffer(encInfo, 0L)
                while (outEncIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED || outEncIdx >= 0) {
                    if (outEncIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        if (outVideoTrack < 0) {
                            outVideoTrack = videoMuxer.addTrack(encoder.outputFormat)
                            videoMuxer.start()
                            muxerStarted = true
                        }
                    } else if (outEncIdx >= 0) {
                        val outBuf = encoder.getOutputBuffer(outEncIdx)
                        if (outBuf != null && encInfo.size > 0 && (encInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 && muxerStarted) {
                            outBuf.position(encInfo.offset)
                            outBuf.limit(encInfo.offset + encInfo.size)
                            videoMuxer.writeSampleData(outVideoTrack, outBuf, encInfo)
                        }
                        encoder.releaseOutputBuffer(outEncIdx, false)
                    }
                    outEncIdx = encoder.dequeueOutputBuffer(encInfo, 0L)
                }
            }

            runCatching { decoder.stop(); decoder.release() }
            runCatching { decSurface.release() }
            runCatching { st.release() }
            GLES20.glDeleteTextures(1, textures, 0)
            extractor.release()

            val stepUs = (lastClipPts - prevClipPts).takeIf { it in 10_000L..100_000L } ?: 33_333L
            val clipDur = lastClipPts + stepUs
            clipDurationsUs.add(clipDur)
            videoOffsetUs += clipDur
        }

        encoder.signalEndOfInputStream()
        var encFinished = false
        while (!encFinished) {
            val outEncIdx = encoder.dequeueOutputBuffer(encInfo, 10_000L)
            if (outEncIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                if (outVideoTrack < 0) {
                    outVideoTrack = videoMuxer.addTrack(encoder.outputFormat)
                    videoMuxer.start()
                    muxerStarted = true
                }
            } else if (outEncIdx >= 0) {
                val outBuf = encoder.getOutputBuffer(outEncIdx)
                if (outBuf != null && encInfo.size > 0 && (encInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 && muxerStarted) {
                    outBuf.position(encInfo.offset)
                    outBuf.limit(encInfo.offset + encInfo.size)
                    videoMuxer.writeSampleData(outVideoTrack, outBuf, encInfo)
                }
                encoder.releaseOutputBuffer(outEncIdx, false)
                if ((encInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                    encFinished = true
                }
            }
        }

        if (muxerStarted) videoMuxer.stop()
        videoMuxer.release()
        videoMuxer = null

        val hasMergedAudio = mergeAudioContinuous(context, uris, clipDurationsUs, audioOnlyTmp)
        val outputToSave = if (hasMergedAudio && muxMergeAv(videoOnlyTmp, audioOnlyTmp, firstRotation, finalTmp)) {
            finalTmp
        } else {
            videoOnlyTmp
        }

        val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val outName = "Merged_$timestamp.mp4"
        val ok = saveMergedToMovies(context, outputToSave, outName)
        if (ok) WorkshopStatus.SUCCESS to outName else WorkshopStatus.ERROR to null
    } catch (_: Exception) {
        WorkshopStatus.ERROR to null
    } finally {
        runCatching { encoder?.stop(); encoder?.release() }
        runCatching { videoMuxer?.stop(); videoMuxer?.release() }
        if (eglDisplay != EGL14.EGL_NO_DISPLAY) {
            EGL14.eglMakeCurrent(eglDisplay, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
            EGL14.eglDestroySurface(eglDisplay, eglSurface)
            EGL14.eglDestroyContext(eglDisplay, eglContext)
            EGL14.eglTerminate(eglDisplay)
        }
        videoOnlyTmp.delete()
        audioOnlyTmp.delete()
        finalTmp.delete()
    }
}

private fun mergeAudioContinuous(
    context: Context,
    uris: List<Uri>,
    clipDurationsUs: List<Long>,
    outM4a: File
): Boolean {
    var encoder: MediaCodec? = null
    var muxer: MediaMuxer? = null
    return try {
        val sampleRate = 44100
        val encFormat = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, sampleRate, 1).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, 128_000)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 65536)
        }
        encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC).apply {
            configure(encFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            start()
        }
        muxer = MediaMuxer(outM4a.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        var outAudioTrack = -1
        var muxerStarted = false
        val encInfo = MediaCodec.BufferInfo()
        var totalSamples = 0L
        var anyAudio = false

        for ((idx, uri) in uris.withIndex()) {
            val targetSamples = ((clipDurationsUs.getOrNull(idx) ?: 0L) * sampleRate) / 1_000_000L
            var clipSamples = 0L
            val ext = MediaExtractor()
            ext.setDataSource(context, uri, null)
            var aTrack = -1; var aFmt: MediaFormat? = null
            for (i in 0 until ext.trackCount) {
                val f = ext.getTrackFormat(i)
                if ((f.getString(MediaFormat.KEY_MIME) ?: "").startsWith("audio/")) { aTrack = i; aFmt = f; break }
            }

            if (aTrack >= 0 && aFmt != null) {
                anyAudio = true
                val inRate = aFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                val inCh = aFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                val dec = MediaCodec.createDecoderByType(aFmt.getString(MediaFormat.KEY_MIME)!!).apply {
                    configure(aFmt, null, null, 0); start()
                }
                ext.selectTrack(aTrack)
                val decInfo = MediaCodec.BufferInfo()
                var inDone = false; var decDone = false
                while (!decDone) {
                    if (!inDone) {
                        val inIdx = dec.dequeueInputBuffer(10_000L)
                        if (inIdx >= 0) {
                            val sz = ext.readSampleData(dec.getInputBuffer(inIdx)!!, 0)
                            if (sz < 0) { dec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM); inDone = true }
                            else { dec.queueInputBuffer(inIdx, 0, sz, ext.sampleTime, 0); ext.advance() }
                        }
                    }
                    val outIdx = dec.dequeueOutputBuffer(decInfo, 10_000L)
                    if (outIdx >= 0) {
                        val buf = dec.getOutputBuffer(outIdx)
                        val isEos = (decInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                        if (buf != null && decInfo.size > 0) {
                            buf.position(decInfo.offset); buf.limit(decInfo.offset + decInfo.size)
                            val raw = ByteArray(decInfo.size); buf.get(raw)
                            val mono = resampleMergeMono(raw, inRate, inCh)
                            var off = 0
                            while (off < mono.size) {
                                val eIn = encoder.dequeueInputBuffer(10_000L)
                                if (eIn >= 0) {
                                    val eBuf = encoder.getInputBuffer(eIn)!!; eBuf.clear()
                                    val chunk = minOf(eBuf.remaining(), mono.size - off)
                                    eBuf.put(mono, off, chunk)
                                    val pts = (totalSamples * 1_000_000L) / sampleRate
                                    totalSamples += (chunk / 2); clipSamples += (chunk / 2)
                                    encoder.queueInputBuffer(eIn, 0, chunk, pts, 0)
                                    off += chunk
                                }
                            }
                        }
                        dec.releaseOutputBuffer(outIdx, false)
                        if (isEos) decDone = true
                    }
                    var eOut = encoder.dequeueOutputBuffer(encInfo, 0L)
                    while (eOut == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED || eOut >= 0) {
                        if (eOut == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED && outAudioTrack < 0) {
                            outAudioTrack = muxer.addTrack(encoder.outputFormat); muxer.start(); muxerStarted = true
                        } else if (eOut >= 0) {
                            val oBuf = encoder.getOutputBuffer(eOut)
                            if (oBuf != null && encInfo.size > 0 && (encInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 && muxerStarted) {
                                oBuf.position(encInfo.offset); oBuf.limit(encInfo.offset + encInfo.size)
                                muxer.writeSampleData(outAudioTrack, oBuf, encInfo)
                            }
                            encoder.releaseOutputBuffer(eOut, false)
                        }
                        eOut = encoder.dequeueOutputBuffer(encInfo, 0L)
                    }
                }
                runCatching { dec.stop(); dec.release() }
            }
            ext.release()

            if (anyAudio && targetSamples > clipSamples) {
                var pad = ((targetSamples - clipSamples) * 2).toInt()
                val zeros = ByteArray(4096)
                while (pad > 0) {
                    val eIn = encoder.dequeueInputBuffer(10_000L)
                    if (eIn >= 0) {
                        val eBuf = encoder.getInputBuffer(eIn)!!; eBuf.clear()
                        val chunk = minOf(eBuf.remaining(), minOf(zeros.size, pad))
                        eBuf.put(zeros, 0, chunk)
                        val pts = (totalSamples * 1_000_000L) / sampleRate
                        totalSamples += (chunk / 2)
                        encoder.queueInputBuffer(eIn, 0, chunk, pts, 0)
                        pad -= chunk
                    }
                }
            }
        }
        if (!anyAudio) return false

        var sentEos = false
        while (!sentEos) {
            val eIn = encoder.dequeueInputBuffer(10_000L)
            if (eIn >= 0) {
                encoder.queueInputBuffer(eIn, 0, 0, (totalSamples * 1_000_000L) / sampleRate, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                sentEos = true
            }
        }
        var done = false
        while (!done) {
            val eOut = encoder.dequeueOutputBuffer(encInfo, 10_000L)
            if (eOut >= 0) {
                val oBuf = encoder.getOutputBuffer(eOut)
                if (oBuf != null && encInfo.size > 0 && (encInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 && muxerStarted) {
                    oBuf.position(encInfo.offset); oBuf.limit(encInfo.offset + encInfo.size)
                    muxer.writeSampleData(outAudioTrack, oBuf, encInfo)
                }
                encoder.releaseOutputBuffer(eOut, false)
                if ((encInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) done = true
            }
        }
        if (muxerStarted) muxer.stop()
        muxer.release(); muxer = null
        true
    } catch (_: Exception) {
        false
    } finally {
        runCatching { encoder?.stop(); encoder?.release() }
        runCatching { muxer?.stop(); muxer?.release() }
    }
}

private fun resampleMergeMono(pcm: ByteArray, srcRate: Int, srcCh: Int): ByteArray {
    val sb = ByteBuffer.wrap(pcm).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
    val frames = sb.limit() / srcCh.coerceAtLeast(1)
    if (frames <= 0) return ByteArray(0)
    val mono = ShortArray(frames)
    for (i in 0 until frames) {
        var sum = 0
        for (c in 0 until srcCh) sum += sb.get(i * srcCh + c).toInt()
        mono[i] = (sum / srcCh).toShort()
    }
    if (srcRate == 44100) {
        val out = ByteArray(mono.size * 2)
        ByteBuffer.wrap(out).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().put(mono)
        return out
    }
    val ratio = srcRate.toDouble() / 44100.0
    val outFrames = (frames / ratio).toInt().coerceAtLeast(1)
    val res = ShortArray(outFrames)
    for (i in 0 until outFrames) res[i] = mono[(i * ratio).toInt().coerceIn(0, frames - 1)]
    val out = ByteArray(res.size * 2)
    ByteBuffer.wrap(out).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().put(res)
    return out
}

private fun muxMergeAv(vFile: File, aFile: File, rotation: Int, outFile: File): Boolean {
    val vExt = MediaExtractor()
    val aExt = MediaExtractor()
    return try {
        vExt.setDataSource(vFile.absolutePath)
        aExt.setDataSource(aFile.absolutePath)
        var vT = -1; var vF: MediaFormat? = null
        for (i in 0 until vExt.trackCount) {
            val f = vExt.getTrackFormat(i)
            if ((f.getString(MediaFormat.KEY_MIME) ?: "").startsWith("video/")) { vT = i; vF = f; break }
        }
        var aT = -1; var aF: MediaFormat? = null
        for (i in 0 until aExt.trackCount) {
            val f = aExt.getTrackFormat(i)
            if ((f.getString(MediaFormat.KEY_MIME) ?: "").startsWith("audio/")) { aT = i; aF = f; break }
        }
        if (vT < 0 || vF == null || aT < 0 || aF == null) return false
        val muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4).apply {
            if (rotation != 0) setOrientationHint(rotation)
        }
        val oV = muxer.addTrack(vF)
        val oA = muxer.addTrack(aF)
        muxer.start()
        val buf = ByteBuffer.allocate(1024 * 1024)
        val info = MediaCodec.BufferInfo()
        vExt.selectTrack(vT)
        while (true) {
            val sz = vExt.readSampleData(buf, 0)
            if (sz < 0) break
            info.offset = 0; info.size = sz; info.presentationTimeUs = vExt.sampleTime
            info.flags = if ((vExt.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0
            muxer.writeSampleData(oV, buf, info)
            vExt.advance()
        }
        aExt.selectTrack(aT)
        while (true) {
            val sz = aExt.readSampleData(buf, 0)
            if (sz < 0) break
            info.offset = 0; info.size = sz; info.presentationTimeUs = aExt.sampleTime
            info.flags = if ((aExt.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0
            muxer.writeSampleData(oA, buf, info)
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

private fun createMergeGlProgram(): Int {
    val vs = "attribute vec4 aPos; attribute vec2 aTex; uniform mat4 uSTMatrix; varying vec2 vTex; void main() { gl_Position = aPos; vTex = (uSTMatrix * vec4(aTex, 0.0, 1.0)).xy; }"
    val fs = "#extension GL_OES_EGL_image_external : require\nprecision mediump float; varying vec2 vTex; uniform samplerExternalOES sTex; void main() { gl_FragColor = texture2D(sTex, vTex); }"
    val vS = GLES20.glCreateShader(GLES20.GL_VERTEX_SHADER).also { GLES20.glShaderSource(it, vs); GLES20.glCompileShader(it) }
    val fS = GLES20.glCreateShader(GLES20.GL_FRAGMENT_SHADER).also { GLES20.glShaderSource(it, fs); GLES20.glCompileShader(it) }
    return GLES20.glCreateProgram().also { GLES20.glAttachShader(it, vS); GLES20.glAttachShader(it, fS); GLES20.glLinkProgram(it) }
}

private fun createMergeQuadBuffer(): FloatBuffer {
    val d = floatArrayOf(-1f, -1f, 0f, 0f, 1f, -1f, 1f, 0f, -1f, 1f, 0f, 1f, 1f, 1f, 1f, 1f)
    return ByteBuffer.allocateDirect(64).order(ByteOrder.nativeOrder()).asFloatBuffer().apply { put(d); position(0) }
}

private fun drawMergeQuad(prog: Int, quad: FloatBuffer, tex: Int, mat: FloatArray) {
    GLES20.glUseProgram(prog)
    val aP = GLES20.glGetAttribLocation(prog, "aPos"); val aT = GLES20.glGetAttribLocation(prog, "aTex"); val uM = GLES20.glGetUniformLocation(prog, "uSTMatrix")
    quad.position(0); GLES20.glVertexAttribPointer(aP, 2, GLES20.GL_FLOAT, false, 16, quad); GLES20.glEnableVertexAttribArray(aP)
    quad.position(2); GLES20.glVertexAttribPointer(aT, 2, GLES20.GL_FLOAT, false, 16, quad); GLES20.glEnableVertexAttribArray(aT)
    GLES20.glUniformMatrix4fv(uM, 1, false, mat, 0); GLES20.glActiveTexture(GLES20.GL_TEXTURE0); GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, tex)
    GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
}

private fun saveMergedToMovies(context: Context, src: File, name: String): Boolean {
    return try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val v = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, name)
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/CleanRec")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
            val u = context.contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, v) ?: return false
            context.contentResolver.openOutputStream(u)?.use { o -> src.inputStream().use { i -> i.copyTo(o) } }
            context.contentResolver.update(u, ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }, null, null)
        } else {
            @Suppress("DEPRECATION")
            val d = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES), "CleanRec").apply { mkdirs() }
            src.inputStream().use { i -> File(d, name).outputStream().use { o -> i.copyTo(o) } }
        }
        true
    } catch (_: Exception) {
        false
    }
}

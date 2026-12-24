package com.lockrion.cleanrec.common

import android.annotation.SuppressLint
import android.content.Context
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.media.MediaRecorder
import android.media.projection.MediaProjection
import android.net.Uri
import android.os.Build
import android.view.Surface
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicBoolean

internal class AvCaptureEngine(
    private val context: Context,
    private val projection: MediaProjection,
    private val outputUri: Uri?,
    private val width: Int,
    private val height: Int,
    private val density: Int,
    private val recordMic: Boolean,
    private val recordInternal: Boolean,
    private val frameRate: Int = 30,
    private val videoBitrate: Int = 6_000_000
) {
    private var virtualDisplay: VirtualDisplay? = null
    private var videoEncoder: MediaCodec? = null
    private var audioEncoder: MediaCodec? = null
    private var inputSurface: Surface? = null
    private var mediaMuxer: MediaMuxer? = null
    private var tempFile: File? = null

    private var micRecord: AudioRecord? = null
    private var internalRecord: AudioRecord? = null

    private var videoTrackIndex = -1
    private var audioTrackIndex = -1
    private var muxerStarted = false
    private val muxerLock = Any()
    private val isCapturing = AtomicBoolean(false)

    private var videoThread: Thread? = null
    private var audioThread: Thread? = null

    @SuppressLint("MissingPermission")
    fun start() {
        val file = File(context.cacheDir, "rec_${System.currentTimeMillis()}.mp4")
        tempFile = file
        mediaMuxer = MediaMuxer(file.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)

        val videoFormat = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, videoBitrate)
            setInteger(MediaFormat.KEY_FRAME_RATE, frameRate)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                setFloat(MediaFormat.KEY_MAX_FPS_TO_ENCODER, frameRate.toFloat())
            }
        }
        videoEncoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC).apply {
            configure(videoFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            inputSurface = createInputSurface()
            start()
        }

        val sampleRate = 44100
        val channelConfig = AudioFormat.CHANNEL_IN_MONO
        val pcmEncoding = AudioFormat.ENCODING_PCM_16BIT
        val minBufSize = AudioRecord.getMinBufferSize(sampleRate, channelConfig, pcmEncoding).coerceAtLeast(2048)

        val canCaptureInternal = recordInternal && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
        if (recordMic || canCaptureInternal) {
            val aacFormat = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, sampleRate, 1).apply {
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                setInteger(MediaFormat.KEY_BIT_RATE, 128_000)
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, minBufSize * 2)
            }
            audioEncoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC).apply {
                configure(aacFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                start()
            }

            if (recordMic) {
                micRecord = AudioRecord(
                    MediaRecorder.AudioSource.MIC, sampleRate, channelConfig, pcmEncoding, minBufSize * 2
                ).takeIf { it.state == AudioRecord.STATE_INITIALIZED }?.apply { startRecording() }
            }

            if (canCaptureInternal) {
                val playbackConfig = AudioPlaybackCaptureConfiguration.Builder(projection)
                    .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                    .addMatchingUsage(AudioAttributes.USAGE_GAME)
                    .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
                    .build()
                val audioFormat = AudioFormat.Builder()
                    .setEncoding(pcmEncoding)
                    .setSampleRate(sampleRate)
                    .setChannelMask(channelConfig)
                    .build()
                internalRecord = AudioRecord.Builder()
                    .setAudioFormat(audioFormat)
                    .setBufferSizeInBytes(minBufSize * 2)
                    .setAudioPlaybackCaptureConfig(playbackConfig)
                    .build()
                    .takeIf { it.state == AudioRecord.STATE_INITIALIZED }?.apply { startRecording() }
            }
        }

        val activeAudio = micRecord != null || internalRecord != null
        isCapturing.set(true)

        videoThread = Thread { drainVideo(activeAudio) }.apply { start() }
        if (activeAudio) {
            audioThread = Thread { captureAndEncodeAudio(minBufSize, sampleRate) }.apply { start() }
        }

        virtualDisplay = projection.createVirtualDisplay(
            "CleanRecDisplay", width, height, density,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, inputSurface, null, null
        )
    }

    private fun tryStartMuxer(expectAudio: Boolean) {
        synchronized(muxerLock) {
            if (!muxerStarted && videoTrackIndex >= 0 && (!expectAudio || audioTrackIndex >= 0)) {
                mediaMuxer?.start()
                muxerStarted = true
            }
        }
    }

    private fun drainVideo(expectAudio: Boolean) {
        val encoder = videoEncoder ?: return
        val info = MediaCodec.BufferInfo()
        while (isCapturing.get()) {
            val outIndex = runCatching { encoder.dequeueOutputBuffer(info, 10_000L) }.getOrNull() ?: break
            if (outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                synchronized(muxerLock) {
                    if (videoTrackIndex < 0) {
                        videoTrackIndex = mediaMuxer?.addTrack(encoder.outputFormat) ?: -1
                        tryStartMuxer(expectAudio)
                    }
                }
            } else if (outIndex >= 0) {
                writeSample(encoder, outIndex, info, videoTrackIndex)
                if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break
            }
        }
    }

    private fun captureAndEncodeAudio(bufferSize: Int, sampleRate: Int) {
        val encoder = audioEncoder ?: return
        val shortCount = bufferSize / 2
        val micShorts = ShortArray(shortCount)
        val internalShorts = ShortArray(shortCount)
        val mixedBytes = ByteArray(bufferSize)
        val info = MediaCodec.BufferInfo()

        // Используем ту же базовую шкалу времени (System.nanoTime / 1000), что и Surface у VideoEncoder
        val basePtsUs = System.nanoTime() / 1000L
        var totalSamplesEncoded = 0L

        while (isCapturing.get()) {
            val mic = micRecord
            val internal = internalRecord

            val micRead: Int
            val intRead: Int

            if (mic != null && internal != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                micRead = mic.read(micShorts, 0, shortCount)
                val toRead = if (micRead > 0) micRead else shortCount
                intRead = internal.read(internalShorts, 0, toRead, AudioRecord.READ_NON_BLOCKING)
            } else {
                micRead = mic?.read(micShorts, 0, shortCount) ?: 0
                intRead = internal?.read(internalShorts, 0, shortCount) ?: 0
            }

            val samples = maxOf(micRead, intRead)

            if (samples > 0) {
                val buf = ByteBuffer.wrap(mixedBytes).order(ByteOrder.LITTLE_ENDIAN)
                for (i in 0 until samples) {
                    val m = if (i < micRead) micShorts[i].toInt() else 0
                    val s = if (i < intRead) internalShorts[i].toInt() else 0
                    buf.putShort((m + s).coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort())
                }
                val inIndex = runCatching { encoder.dequeueInputBuffer(10_000L) }.getOrDefault(-1)
                if (inIndex >= 0) {
                    encoder.getInputBuffer(inIndex)?.apply {
                        clear()
                        put(mixedBytes, 0, samples * 2)
                    }
                    val ptsUs = basePtsUs + (totalSamplesEncoded * 1_000_000L) / sampleRate
                    totalSamplesEncoded += samples.toLong()
                    encoder.queueInputBuffer(inIndex, 0, samples * 2, ptsUs, 0)
                }
            }

            var outIndex = runCatching { encoder.dequeueOutputBuffer(info, 0L) }.getOrDefault(-1)
            while (outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED || outIndex >= 0) {
                if (outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    synchronized(muxerLock) {
                        if (audioTrackIndex < 0) {
                            audioTrackIndex = mediaMuxer?.addTrack(encoder.outputFormat) ?: -1
                            tryStartMuxer(expectAudio = true)
                        }
                    }
                } else {
                    writeSample(encoder, outIndex, info, audioTrackIndex)
                }
                outIndex = runCatching { encoder.dequeueOutputBuffer(info, 0L) }.getOrDefault(-1)
            }
        }
    }

    private fun writeSample(encoder: MediaCodec, index: Int, info: MediaCodec.BufferInfo, track: Int) {
        val data = encoder.getOutputBuffer(index)
        if (data != null && info.size > 0 && (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
            synchronized(muxerLock) {
                if (muxerStarted && track >= 0) {
                    data.position(info.offset)
                    data.limit(info.offset + info.size)
                    mediaMuxer?.writeSampleData(track, data, info)
                }
            }
        }
        encoder.releaseOutputBuffer(index, false)
    }

    fun stop() {
        if (!isCapturing.getAndSet(false)) return
        runCatching { videoEncoder?.signalEndOfInputStream() }
        runCatching { videoThread?.join(1500); audioThread?.join(1500) }
        videoThread = null
        audioThread = null

        listOf(micRecord, internalRecord).forEach { runCatching { it?.stop(); it?.release() } }
        micRecord = null
        internalRecord = null

        listOf(videoEncoder, audioEncoder).forEach { runCatching { it?.stop(); it?.release() } }
        videoEncoder = null
        audioEncoder = null
        inputSurface?.release()
        inputSurface = null

        synchronized(muxerLock) {
            if (muxerStarted) runCatching { mediaMuxer?.stop() }
            runCatching { mediaMuxer?.release() }
            mediaMuxer = null
            muxerStarted = false
        }
        virtualDisplay?.release()
        virtualDisplay = null

        tempFile?.let { file ->
            val uri = outputUri
            if (file.exists() && uri != null) {
                runCatching {
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        file.inputStream().use { input -> input.copyTo(out) }
                    }
                }
            }
            file.delete()
        }
        tempFile = null
    }
}

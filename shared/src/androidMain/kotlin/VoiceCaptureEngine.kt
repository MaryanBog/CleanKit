package com.lockrion.cleanrec.common

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.media.MediaRecorder
import android.media.audiofx.AutomaticGainControl
import android.media.audiofx.NoiseSuppressor
import android.net.Uri
import android.os.Build
import android.os.ParcelFileDescriptor
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.sqrt

internal class VoiceCaptureEngine(
    private val context: Context,
    private val noiseSuppressorEnabled: Boolean,
    private val autoGainEnabled: Boolean,
    private val onAmplitude: (Float) -> Unit
) {
    private val isRunning = AtomicBoolean(false)
    private val paused = AtomicBoolean(false)
    fun setPaused(value: Boolean) {
        paused.set(value)
        if (value) onAmplitude(0f)
    }
    private var captureThread: Thread? = null

    private var audioRecord: AudioRecord? = null
    private var noiseSuppressor: NoiseSuppressor? = null
    private var autoGainControl: AutomaticGainControl? = null
    private var mediaCodec: MediaCodec? = null
    private var mediaMuxer: MediaMuxer? = null
    private var pfd: ParcelFileDescriptor? = null

    private var useSoftwareNs = false
    private var useSoftwareAgc = false
    private var currentSoftGain = 1.0f
    private var gateEnvelope = 1.0f

    @SuppressLint("MissingPermission")
    fun start(outputUri: Uri?, fallbackFile: File?) {
        if (isRunning.getAndSet(true)) return

        val sampleRate = 44100
        val channelConfig = AudioFormat.CHANNEL_IN_MONO
        val audioFormat = AudioFormat.ENCODING_PCM_16BIT

        val minBufSize = AudioRecord.getMinBufferSize(sampleRate, channelConfig, audioFormat)
            .coerceAtLeast(4096)

        val audioSource = if (noiseSuppressorEnabled || autoGainEnabled) {
            MediaRecorder.AudioSource.VOICE_RECOGNITION
        } else {
            MediaRecorder.AudioSource.MIC
        }

        val recorder = AudioRecord(
            audioSource,
            sampleRate,
            channelConfig,
            audioFormat,
            minBufSize * 2
        )
        audioRecord = recorder

        val sessionId = recorder.audioSessionId

        if (noiseSuppressorEnabled) {
            val hwNs = if (NoiseSuppressor.isAvailable()) {
                NoiseSuppressor.create(sessionId)?.apply { enabled = true }
            } else null
            noiseSuppressor = hwNs
            useSoftwareNs = (hwNs == null)
        }

        if (autoGainEnabled) {
            val hwAgc = if (AutomaticGainControl.isAvailable()) {
                AutomaticGainControl.create(sessionId)?.apply { enabled = true }
            } else null
            autoGainControl = hwAgc
            useSoftwareAgc = (hwAgc == null)
        }

        val format = MediaFormat.createAudioFormat(
            MediaFormat.MIMETYPE_AUDIO_AAC,
            sampleRate,
            1
        ).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, 128_000)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, minBufSize * 2)
        }

        val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        codec.start()
        mediaCodec = codec

        val muxer = if (outputUri != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val descriptor = context.contentResolver.openFileDescriptor(outputUri, "rw")
                ?: throw IllegalStateException("Cannot open output Uri")
            pfd = descriptor
            MediaMuxer(descriptor.fileDescriptor, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        } else if (fallbackFile != null) {
            MediaMuxer(fallbackFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        } else {
            throw IllegalArgumentException("No output target provided")
        }
        mediaMuxer = muxer

        recorder.startRecording()

        captureThread = Thread({
            runCaptureLoop(recorder, codec, muxer, minBufSize, sampleRate)
        }, "CleanKit-VoiceCapture").apply {
            start()
        }
    }

    private fun runCaptureLoop(
        recorder: AudioRecord,
        codec: MediaCodec,
        muxer: MediaMuxer,
        bufferSize: Int,
        sampleRate: Int
    ) {
        val pcmBuffer = ByteArray(bufferSize)
        val bufferInfo = MediaCodec.BufferInfo()
        var trackIndex = -1
        var muxerStarted = false
        var totalSamplesRead = 0L

        try {
            while (isRunning.get()) {
                val readBytes = recorder.read(pcmBuffer, 0, pcmBuffer.size)
                if (readBytes > 0 && !paused.get()) {
                    if (useSoftwareNs || useSoftwareAgc) {
                        applySoftwareDsp(pcmBuffer, readBytes)
                    }
                    onAmplitude(calculateNormalizedRms(pcmBuffer, readBytes))

                    val inIndex = codec.dequeueInputBuffer(10_000)
                    if (inIndex >= 0) {
                        val inBuf: ByteBuffer? = codec.getInputBuffer(inIndex)
                        if (inBuf != null) {
                            inBuf.clear()
                            val toCopy = readBytes.coerceAtMost(inBuf.remaining())
                            inBuf.put(pcmBuffer, 0, toCopy)
                            val ptsUs = (totalSamplesRead * 1_000_000L) / sampleRate
                            totalSamplesRead += toCopy / 2L
                            codec.queueInputBuffer(inIndex, 0, toCopy, ptsUs, 0)
                        }
                    }
                }

                drainEncoder(codec, muxer, bufferInfo, false, trackIndex, muxerStarted).let {
                    trackIndex = it.first
                    muxerStarted = it.second
                }
            }

            val endInIndex = codec.dequeueInputBuffer(10_000)
            if (endInIndex >= 0) {
                val ptsUs = (totalSamplesRead * 1_000_000L) / sampleRate
                codec.queueInputBuffer(
                    endInIndex,
                    0,
                    0,
                    ptsUs,
                    MediaCodec.BUFFER_FLAG_END_OF_STREAM
                )
            }
            drainEncoder(codec, muxer, bufferInfo, true, trackIndex, muxerStarted)
        } catch (_: Exception) {
        } finally {
            onAmplitude(0f)
        }
    }

    private fun applySoftwareDsp(buffer: ByteArray, length: Int) {
        if (length < 2) return
        val shortBuf = ByteBuffer.wrap(buffer, 0, length)
            .order(ByteOrder.LITTLE_ENDIAN)
            .asShortBuffer()
        val count = shortBuf.remaining()
        if (count == 0) return

        var sumSquares = 0.0
        var peak = 0
        for (i in 0 until count) {
            val s = shortBuf.get(i).toInt()
            val a = abs(s)
            if (a > peak) peak = a
            sumSquares += s.toDouble() * s.toDouble()
        }
        val rms = sqrt(sumSquares / count).toFloat()

        // 1. Soft Noise Gate: плавно приглушает тихий фоновый шум ниже порога
        val targetGate = if (useSoftwareNs) {
            if (rms < 320f) 0.12f else 1.0f
        } else {
            1.0f
        }
        gateEnvelope += (targetGate - gateEnvelope) * 0.25f

        // 2. Soft AGC: вытягивает тихую речь до комфортного уровня без клиппинга
        val targetGain = if (useSoftwareAgc && rms > 280f) {
            (5500f / rms).coerceIn(1.0f, 3.2f)
        } else {
            1.0f
        }
        currentSoftGain += (targetGain - currentSoftGain) * 0.12f

        val totalGain = gateEnvelope * currentSoftGain
        if (abs(totalGain - 1.0f) < 0.02f) return

        for (i in 0 until count) {
            val sample = (shortBuf.get(i) * totalGain).toInt().coerceIn(-32767, 32767)
            shortBuf.put(i, sample.toShort())
        }
    }

    private fun drainEncoder(
        codec: MediaCodec,
        muxer: MediaMuxer,
        bufferInfo: MediaCodec.BufferInfo,
        endOfStream: Boolean,
        currentTrackIndex: Int,
        currentMuxerStarted: Boolean
    ): Pair<Int, Boolean> {
        var trackIndex = currentTrackIndex
        var muxerStarted = currentMuxerStarted

        while (true) {
            val outIndex = codec.dequeueOutputBuffer(bufferInfo, if (endOfStream) 10_000 else 0)
            if (outIndex == MediaCodec.INFO_TRY_AGAIN_LATER) {
                if (!endOfStream) break
            } else if (outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                if (!muxerStarted) {
                    trackIndex = muxer.addTrack(codec.outputFormat)
                    muxer.start()
                    muxerStarted = true
                }
            } else if (outIndex >= 0) {
                val encodedData = codec.getOutputBuffer(outIndex)
                if (encodedData != null && bufferInfo.size > 0 && muxerStarted) {
                    if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                        encodedData.position(bufferInfo.offset)
                        encodedData.limit(bufferInfo.offset + bufferInfo.size)
                        muxer.writeSampleData(trackIndex, encodedData, bufferInfo)
                    }
                }
                codec.releaseOutputBuffer(outIndex, false)
                if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                    break
                }
            }
        }
        return trackIndex to muxerStarted
    }

    private fun calculateNormalizedRms(buffer: ByteArray, length: Int): Float {
        if (length < 2) return 0f
        val shortBuffer = ByteBuffer.wrap(buffer, 0, length)
            .order(ByteOrder.LITTLE_ENDIAN)
            .asShortBuffer()
        val count = shortBuffer.remaining()
        if (count == 0) return 0f

        var sumSquares = 0.0
        for (i in 0 until count) {
            val sample = shortBuffer.get(i).toDouble()
            sumSquares += sample * sample
        }
        val rms = sqrt(sumSquares / count)
        return (rms / 12000.0).toFloat().coerceIn(0f, 1f)
    }

    fun stop() {
        if (!isRunning.getAndSet(false)) return
        try {
            captureThread?.join(1500)
        } catch (_: Exception) {
        }
        captureThread = null

        try {
            audioRecord?.stop()
        } catch (_: Exception) {
        }
        try {
            noiseSuppressor?.release()
        } catch (_: Exception) {
        }
        try {
            autoGainControl?.release()
        } catch (_: Exception) {
        }
        try {
            audioRecord?.release()
        } catch (_: Exception) {
        }
        try {
            mediaCodec?.stop()
            mediaCodec?.release()
        } catch (_: Exception) {
        }
        try {
            mediaMuxer?.stop()
            mediaMuxer?.release()
        } catch (_: Exception) {
        }
        try {
            pfd?.close()
        } catch (_: Exception) {
        }

        audioRecord = null
        noiseSuppressor = null
        autoGainControl = null
        mediaCodec = null
        mediaMuxer = null
        pfd = null
    }
}

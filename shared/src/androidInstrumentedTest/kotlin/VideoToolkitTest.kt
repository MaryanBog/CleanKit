import android.media.MediaExtractor
import android.content.ContentUris
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.net.Uri
import android.provider.MediaStore
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = 29)
class VideoToolkitTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    // Generate a 3-second AVC clip using the device encoder, without external assets.
    private fun fixture(file: File, width: Int = 128, height: Int = 96) {
        val codec = MediaCodec.createEncoderByType("video/avc")
        val muxer = MediaMuxer(file.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        var started = false
        try {
            val format = MediaFormat.createVideoFormat("video/avc", width, height).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
                setInteger(MediaFormat.KEY_BIT_RATE, 200000)
                setInteger(MediaFormat.KEY_FRAME_RATE, 20)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            }
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            codec.start()
            val info = MediaCodec.BufferInfo()
            var frame = 0
            var eos = false
            var done = false
            var track = -1
            val deadline = android.os.SystemClock.elapsedRealtime() + 30000
            while (!done) {
                check(android.os.SystemClock.elapsedRealtime() < deadline) { "Encoder timeout" }
                if (!eos) {
                    val index = codec.dequeueInputBuffer(10000)
                    if (index >= 0) {
                        if (frame == 60) {
                            codec.queueInputBuffer(index, 0, 0, 3000000, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            eos = true
                        } else {
                            val image = checkNotNull(codec.getInputImage(index))
                            for ((i, plane) in image.planes.withIndex()) {
                                val w = if (i == 0) width else width / 2
                                val h = if (i == 0) height else height / 2
                                for (y in 0 until h) for (x in 0 until w) {
                                    plane.buffer.put(y * plane.rowStride + x * plane.pixelStride, (if (i == 0) 32 + (x + frame) % 180 else 128).toByte())
                                }
                            }
                            codec.queueInputBuffer(index, 0, width * height * 3 / 2, frame * 50000L, 0)
                            frame++
                        }
                    }
                }
                val out = codec.dequeueOutputBuffer(info, 10000)
                if (out == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    track = muxer.addTrack(codec.outputFormat)
                    muxer.start()
                    started = true
                } else if (out >= 0) {
                    if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                        val buffer = checkNotNull(codec.getOutputBuffer(out))
                        buffer.position(info.offset)
                        buffer.limit(info.offset + info.size)
                        muxer.writeSampleData(track, buffer, info)
                    }
                    done = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                    codec.releaseOutputBuffer(out, false)
                }
            }
        } finally {
            runCatching { codec.stop() }
            codec.release()
            if (started) muxer.stop()
            muxer.release()
        }
    }

    private fun verify(angle: Int, speed: Double) = runBlocking {
        val input = File.createTempFile("video_test_", ".mp4", context.cacheDir)
        var output: Uri? = null
        try {
            fixture(input)
            val original = input.readBytes()
            val (status, name) = rotateVideoMetadata(context, Uri.fromFile(input), angle, speed)
            assertEquals(WorkshopStatus.SUCCESS, status)
            assertNotNull(name)
            val collection = MediaStore.Video.Media.EXTERNAL_CONTENT_URI
            context.contentResolver.query(collection, arrayOf(MediaStore.Video.Media._ID), "${MediaStore.Video.Media.DISPLAY_NAME} = ?", arrayOf(checkNotNull(name)), null)?.use {
                assertTrue("Output missing", it.moveToFirst())
                output = ContentUris.withAppendedId(collection, it.getLong(0))
            }
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(context, checkNotNull(output))
                assertEquals(angle, retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toInt())
                val duration = checkNotNull(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)).toLong()
                assertEquals(3000.0 / speed, duration.toDouble(), 200.0)
                val frame = retriever.getFrameAtTime(0)
                assertNotNull("Output cannot be decoded", frame)
                frame?.recycle()
            } finally { retriever.release() }
            assertArrayEquals(original, input.readBytes())
        } finally {
            output?.let { context.contentResolver.delete(it, null, null) }
            input.delete()
        }
    }

    @Test fun rotate90() = verify(90, 1.0)
    @Test fun rotate180() = verify(180, 1.0)
    @Test fun rotate270() = verify(270, 1.0)
    @Test fun speed050() = verify(0, 0.5)
    @Test fun speed075() = verify(0, 0.75)
    @Test fun speed125() = verify(0, 1.25)
    @Test fun speed150() = verify(0, 1.5)
    @Test fun speed200() = verify(0, 2.0)
    @Test fun invalidInput() = runBlocking {
        val input = File.createTempFile("invalid_", ".mp4", context.cacheDir)
        try {
            assertEquals(WorkshopStatus.ERROR, rotateVideoMetadata(context, Uri.fromFile(input), 90).first)
        } finally { input.delete() }
    }
    // Snapshot IDs so cleanup never deletes an existing user file with the same name.
    private fun videoIds(): Set<Long> {
        val ids = mutableSetOf<Long>()
        context.contentResolver.query(MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
            arrayOf(MediaStore.Video.Media._ID), null, null, null)?.use { cursor ->
            while (cursor.moveToNext()) ids.add(cursor.getLong(0))
        } ?: error("Cannot query MediaStore")
        return ids
    }

    private fun outputUri(before: Set<Long>): Uri {
        val added = videoIds() - before
        assertEquals("Expected exactly one new video", 1, added.size)
        return ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, added.single())
    }

    private fun inspect(uri: Uri, expectedMs: Long, tolerance: Double = 250.0) {
        val r = MediaMetadataRetriever()
        try {
            r.setDataSource(context, uri)
            assertEquals(expectedMs.toDouble(), checkNotNull(r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)).toDouble(), tolerance)
            val frame = r.getFrameAtTime(0)
            assertNotNull("Cannot decode output", frame)
            frame?.recycle()
        } finally { r.release() }
    }

    private suspend fun withClip(width: Int = 128, height: Int = 96, block: suspend (File, Set<Long>) -> Unit) {
        val input = File.createTempFile("video_test2_", ".mp4", context.cacheDir)
        val before = videoIds()
        try {
            fixture(input, width, height)
            val original = input.readBytes()
            block(input, before)
            assertArrayEquals(original, input.readBytes())
        } finally {
            // Only delete newly created rows with the expected test operation prefixes.
            for (id in videoIds() - before) {
                val uri = ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, id)
                val name = context.contentResolver.query(uri, arrayOf(MediaStore.Video.Media.DISPLAY_NAME), null, null, null)?.use {
                    if (it.moveToFirst()) it.getString(0) else null
                }
                if (name != null && listOf("Trim_", "Merged_", "Mirrored_", "Compressed_").any { name.startsWith(it) }) {
                    context.contentResolver.delete(uri, null, null)
                }
            }
            input.delete()
        }
    }

    @Test fun trimFirstSecond() = runBlocking {
        withClip { input, before ->
            val video = RecordedVideo(Uri.fromFile(input).toString(), input.name, 3000, input.length(), 0)
            assertTrue(AndroidVideoTrimmer.trim(context, video, 0, 1000))
            inspect(outputUri(before), 1000)
        }
    }

    @Test fun trimTooShort() = runBlocking {
        withClip { input, before ->
            val video = RecordedVideo(Uri.fromFile(input).toString(), input.name, 3000, input.length(), 0)
            assertFalse(AndroidVideoTrimmer.trim(context, video, 0, 100))
            assertEquals(before, videoIds())
        }
    }

    @Test fun mergeTwoClips() = runBlocking {
        withClip { input, before ->
            val uri = Uri.fromFile(input)
            assertEquals(WorkshopStatus.SUCCESS, mergeVideosContinuous(context, listOf(uri, uri)).first)
            inspect(outputUri(before), 6000, 400.0)
        }
    }

    @Test fun mirrorClip() = runBlocking {
        withClip { input, before ->
            assertEquals(WorkshopStatus.SUCCESS, mirrorVideoOpenGl(context, Uri.fromFile(input)).first)
            val output = outputUri(before)
            inspect(output, 3000)
            val sourceFrame = checkNotNull(extractFullFrameBitmap(context, Uri.fromFile(input), 0))
            try {
                val resultFrame = checkNotNull(extractFullFrameBitmap(context, output, 0))
                try {
                    fun contrast(b: android.graphics.Bitmap): Int {
                        return android.graphics.Color.red(b.getPixel(b.width * 3 / 4, b.height / 2)) -
                            android.graphics.Color.red(b.getPixel(b.width / 4, b.height / 2))
                    }
                    assertTrue("Fixture must have a horizontal gradient", contrast(sourceFrame) > 20)
                    assertTrue("Horizontal gradient must reverse", contrast(resultFrame) < -20)
                } finally { resultFrame.recycle() }
            } finally { sourceFrame.recycle() }
        }
    }

    @Test fun compressClip() = runBlocking {
        withClip { input, before ->
            assertEquals(WorkshopStatus.SUCCESS, mirrorVideoOpenGl(context, Uri.fromFile(input), compress = true).first)
            inspect(outputUri(before), 3000)
        }
    }

    @Test fun extractFrame() = runBlocking {
        withClip { input, _ ->
            val frame = checkNotNull(extractFullFrameBitmap(context, Uri.fromFile(input), 1000000))
            try {
                assertEquals(128, frame.width)
                assertEquals(96, frame.height)
            } finally { frame.recycle() }
        }
    }
    // Generate an AAC tone independently of the AVC fixture.
    private fun audioFixture(file: File, hz: Int, seconds: Int) {
        val codec = MediaCodec.createEncoderByType("audio/mp4a-latm")
        val muxer = MediaMuxer(file.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        var started = false
        try {
            val format = MediaFormat.createAudioFormat("audio/mp4a-latm", 44100, 1).apply {
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                setInteger(MediaFormat.KEY_BIT_RATE, 64000)
            }
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            codec.start()
            val info = MediaCodec.BufferInfo()
            var samples = 0
            var eos = false
            var done = false
            var track = -1
            val deadline = android.os.SystemClock.elapsedRealtime() + 30000
            while (!done) {
                check(android.os.SystemClock.elapsedRealtime() < deadline)
                if (!eos) {
                    val i = codec.dequeueInputBuffer(10000)
                    if (i >= 0) {
                        val b = checkNotNull(codec.getInputBuffer(i)).order(java.nio.ByteOrder.LITTLE_ENDIAN)
                        b.clear()
                        val n = minOf(1024, b.remaining() / 2, seconds * 44100 - samples)
                        for (j in 0 until n) b.putShort((12000 * kotlin.math.sin(2 * Math.PI * hz * (samples + j) / 44100)).toInt().toShort())
                        codec.queueInputBuffer(i, 0, n * 2, samples * 1000000L / 44100, if (n == 0) MediaCodec.BUFFER_FLAG_END_OF_STREAM else 0)
                        samples += n
                        eos = n == 0
                    }
                }
                val i = codec.dequeueOutputBuffer(info, 10000)
                if (i == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    track = muxer.addTrack(codec.outputFormat)
                    muxer.start()
                    started = true
                } else if (i >= 0) {
                    if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                        val b = checkNotNull(codec.getOutputBuffer(i))
                        b.position(info.offset); b.limit(info.offset + info.size)
                        muxer.writeSampleData(track, b, info)
                    }
                    done = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                    codec.releaseOutputBuffer(i, false)
                }
            }
        } finally {
            runCatching { codec.stop() }; codec.release()
            if (started) muxer.stop()
            muxer.release()
        }
    }

    private fun audioPackets(uri: Uri): List<String> {
        val e = android.media.MediaExtractor()
        try {
            e.setDataSource(context, uri, null)
            val track = (0 until e.trackCount).firstOrNull { e.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true } ?: return emptyList()
            e.selectTrack(track)
            val b = java.nio.ByteBuffer.allocate(1024 * 1024)
            val result = mutableListOf<String>()
            while (e.sampleTrackIndex >= 0) {
                b.clear()
                val n = e.readSampleData(b, 0)
                if (n < 0) break
                val bytes = ByteArray(n)
                b.position(0); b.get(bytes)
                result.add(android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP))
                e.advance()
            }
            return result
        } finally { e.release() }
    }

    private suspend fun withSound(block: suspend (Uri, Uri, Set<Long>) -> Unit) {
        val clip = File.createTempFile("sound_video_", ".mp4", context.cacheDir)
        val tone = File.createTempFile("sound_tone_", ".m4a", context.cacheDir)
        val before = videoIds()
        try {
            fixture(clip); audioFixture(tone, 440, 3)
            val original = clip.readBytes()
            val audioOriginal = tone.readBytes()
            assertEquals(WorkshopStatus.SUCCESS, replaceVideoAudio(context, Uri.fromFile(clip), Uri.fromFile(tone)).first)
            val sound = outputUri(before)
            assertTrue(audioPackets(sound).isNotEmpty())
            block(sound, Uri.fromFile(tone), videoIds())
            assertArrayEquals(original, clip.readBytes())
            assertArrayEquals(audioOriginal, tone.readBytes())
        } finally {
            for (id in videoIds() - before) {
                val uri = ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, id)
                val name = context.contentResolver.query(uri, arrayOf(MediaStore.Video.Media.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
                if (name != null && listOf("CleanRec_Audio_", "CleanRec_Rotate_", "CleanRec_Speed_", "Trim_", "Mirrored_", "Compressed_", "Merged_").any { name.startsWith(it) }) context.contentResolver.delete(uri, null, null)
            }
            clip.delete(); tone.delete()
        }
    }

    @Test fun audioReplacement() = runBlocking {
        withSound { sound, _, before ->
            val tone = File.createTempFile("replacement_", ".m4a", context.cacheDir)
            try {
                audioFixture(tone, 880, 2)
                assertEquals(WorkshopStatus.SUCCESS, replaceVideoAudio(context, sound, Uri.fromFile(tone)).first)
                val output = outputUri(before)
                inspect(output, 3000)
                val packets = audioPackets(output)
                assertTrue(packets.isNotEmpty())
                assertEquals(audioPackets(Uri.fromFile(tone)), packets)
                assertNotEquals(audioPackets(sound), packets)
            } finally { tone.delete() }
        }
    }

    @Test fun rotatePreservesAudio() = runBlocking {
        withSound { sound, _, before ->
            assertEquals(WorkshopStatus.SUCCESS, rotateVideoMetadata(context, sound, 90).first)
            assertEquals(audioPackets(sound), audioPackets(outputUri(before)))
        }
    }

    @Test fun mirrorPreservesAudio() = runBlocking {
        withSound { sound, _, before ->
            assertEquals(WorkshopStatus.SUCCESS, mirrorVideoOpenGl(context, sound).first)
            assertEquals(audioPackets(sound), audioPackets(outputUri(before)))
        }
    }

    @Test fun compressionPreservesAudio() = runBlocking {
        withSound { sound, _, before ->
            assertEquals(WorkshopStatus.SUCCESS, mirrorVideoOpenGl(context, sound, compress = true).first)
            assertEquals(audioPackets(sound), audioPackets(outputUri(before)))
        }
    }

    @Test fun trimPreservesAudio() = runBlocking {
        withSound { sound, _, before ->
            val video = RecordedVideo(sound.toString(), "test.mp4", 3000, 0, 0)
            assertTrue(AndroidVideoTrimmer.trim(context, video, 0, 1000))
            val output = outputUri(before)
            inspect(output, 1000)
            val packets = audioPackets(output)
            assertTrue(packets.isNotEmpty())
            assertTrue(packets.size < audioPackets(sound).size)
        }
    }

    private fun audioDurationMs(uri: Uri): Long {
        val e = MediaExtractor()
        try {
            e.setDataSource(context, uri, null)
            val track = (0 until e.trackCount).first { e.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true }
            return e.getTrackFormat(track).getLong(MediaFormat.KEY_DURATION) / 1000
        } finally { e.release() }
    }

    @Test fun speedPreservesAudio() = runBlocking {
        withSound { sound, _, before ->
            assertEquals(WorkshopStatus.SUCCESS, rotateVideoMetadata(context, sound, 0, 2.0).first)
            val output = outputUri(before)
            inspect(output, 1500)
            assertTrue("Speed change must not silently discard audio", audioPackets(output).isNotEmpty())
            assertEquals(audioDurationMs(sound) / 2.0, audioDurationMs(output).toDouble(), 150.0)
        }
    }

    private fun speedWithSound(speed: Double) = runBlocking {
        withSound { sound, _, before ->
            val cacheBefore = speedTempFiles()
            assertEquals(WorkshopStatus.SUCCESS, rotateVideoMetadata(context, sound, 0, speed).first)
            val output = outputUri(before)
            inspect(output, (3000 / speed).toLong(), 250.0)
            assertTrue(audioPackets(output).isNotEmpty())
            assertEquals(audioDurationMs(sound) / speed, audioDurationMs(output).toDouble(), 150.0)
            val videoMs = trackDurationMs(output, "video/")
            assertEquals("Audio/video duration mismatch", videoMs.toDouble(), audioDurationMs(output).toDouble(), 200.0)
            assertEquals(cacheBefore, speedTempFiles())
        }
    }

    private fun trackDurationMs(uri: Uri, prefix: String): Long {
        val e = MediaExtractor()
        try {
            e.setDataSource(context, uri, null)
            val track = (0 until e.trackCount).first { e.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith(prefix) == true }
            return e.getTrackFormat(track).getLong(MediaFormat.KEY_DURATION) / 1000
        } finally { e.release() }
    }

    private fun speedTempFiles(): Set<String> = context.cacheDir.list().orEmpty()
        .filter { it.startsWith("speed_audio_") || it.startsWith("speed_pcm_") || it.startsWith("rotate_") }.toSet()

    @Test fun soundSpeed050() = speedWithSound(0.5)
    @Test fun soundSpeed075() = speedWithSound(0.75)
    @Test fun soundSpeed125() = speedWithSound(1.25)
    @Test fun soundSpeed150() = speedWithSound(1.5)
    @Test fun soundSpeed200() = speedWithSound(2.0)

    @Test fun verticalVideo() = runBlocking {
        withClip(96, 128) { input, before ->
            assertEquals(WorkshopStatus.SUCCESS, mirrorVideoOpenGl(context, Uri.fromFile(input)).first)
            val output = outputUri(before)
            inspect(output, 3000)
            val frame = checkNotNull(extractFullFrameBitmap(context, output, 0))
            try { assertEquals(96, frame.width); assertEquals(128, frame.height) }
            finally { frame.recycle() }
        }
    }

    @Test fun mergeDifferentSizes() = runBlocking {
        withClip { input, before ->
            val second = File.createTempFile("merge_fixture_", ".mp4", context.cacheDir)
            try {
                fixture(second, 96, 128)
                val original = second.readBytes()
                assertEquals(WorkshopStatus.SUCCESS, mergeVideosContinuous(context, listOf(Uri.fromFile(input), Uri.fromFile(second))).first)
                inspect(outputUri(before), 6000, 400.0)
                assertArrayEquals(original, second.readBytes())
            } finally { second.delete() }
        }
    }

    @Test fun replacementLongerThanVideo() = runBlocking {
        withSound { sound, _, before ->
            val tone = File.createTempFile("long_tone_", ".m4a", context.cacheDir)
            try {
                audioFixture(tone, 880, 6)
                assertEquals(WorkshopStatus.SUCCESS, replaceVideoAudio(context, sound, Uri.fromFile(tone)).first)
                val output = outputUri(before)
                inspect(output, 3000)
                assertEquals(3000.0, audioDurationMs(output).toDouble(), 150.0)
                assertTrue(audioPackets(output).size < audioPackets(Uri.fromFile(tone)).size)
            } finally { tone.delete() }
        }
    }

    @Test fun invalidRotation() = runBlocking {
        withClip { input, before ->
            assertEquals(WorkshopStatus.ERROR, rotateVideoMetadata(context, Uri.fromFile(input), 45).first)
            assertEquals(before, videoIds())
        }
    }

    @Test fun mergeEmptyList() = runBlocking {
        val before = videoIds()
        assertEquals(WorkshopStatus.ERROR, mergeVideosContinuous(context, emptyList()).first)
        assertEquals(before, videoIds())
    }
}

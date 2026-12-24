import android.content.ContentValues
import android.media.MediaExtractor
import android.media.MediaMuxer
import android.media.MediaFormat
import android.media.MediaCodec
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import java.nio.ByteBuffer
import android.content.ClipData
import android.content.ContentUris
import android.content.Intent
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

@Composable
actual fun rememberVoiceRepository(): VoiceRepository {
    val context = LocalContext.current

    val repo = remember(context) {
        object : VoiceRepository {
            private val _playingId = MutableStateFlow<String?>(null)
            override val playingId: StateFlow<String?> = _playingId.asStateFlow()

            private var mediaPlayer: MediaPlayer? = null
            private var loadedId: String? = null

            override suspend fun getRecordedAudios(prefix: String): List<RecordedAudio> = withContext(Dispatchers.IO) {
                val result = mutableListOf<RecordedAudio>()
                val projection = arrayOf(
                    MediaStore.Audio.Media._ID,
                    MediaStore.Audio.Media.DISPLAY_NAME,
                    MediaStore.Audio.Media.DURATION,
                    MediaStore.Audio.Media.SIZE,
                    MediaStore.Audio.Media.DATE_ADDED
                )

                val selection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    "${MediaStore.Audio.Media.RELATIVE_PATH} LIKE ? AND ${MediaStore.Audio.Media.DISPLAY_NAME} LIKE ?"
                } else {
                    "${MediaStore.Audio.Media.DISPLAY_NAME} LIKE ?"
                }
                val selectionArgs = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    arrayOf("%CleanKit%", "${prefix}%")
                } else {
                    arrayOf("${prefix}%")
                }

                val sortOrder = "${MediaStore.Audio.Media.DATE_ADDED} DESC"

                context.contentResolver.query(
                    MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                    projection,
                    selection,
                    selectionArgs,
                    sortOrder
                )?.use { cursor ->
                    val idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                    val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DISPLAY_NAME)
                    val durCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
                    val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.SIZE)
                    val dateCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_ADDED)

                    while (cursor.moveToNext()) {
                        val id = cursor.getLong(idCol)
                        val contentUri = ContentUris.withAppendedId(
                            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                            id
                        )
                        result.add(
                            RecordedAudio(
                                id = contentUri.toString(),
                                name = cursor.getString(nameCol) ?: "Voice.m4a",
                                durationMs = cursor.getLong(durCol),
                                sizeBytes = cursor.getLong(sizeCol),
                                dateAddedSec = cursor.getLong(dateCol)
                            )
                        )
                    }
                }
                result
            }

            override fun togglePlay(audio: RecordedAudio) {
                val player = mediaPlayer

                // 1. Если эта же запись сейчас играет -> ставим на настоящую паузу
                if (_playingId.value == audio.id && player != null) {
                    try {
                        if (player.isPlaying) {
                            player.pause()
                        }
                    } catch (_: Exception) {
                    }
                    _playingId.value = null
                    return
                }

                // 2. Если эта же запись была на паузе -> продолжаем с места остановки
                if (loadedId == audio.id && player != null) {
                    try {
                        player.start()
                        _playingId.value = audio.id
                        return
                    } catch (_: Exception) {
                        stopPlayback()
                    }
                }

                // 3. Иначе сбрасываем предыдущий трек и запускаем новый с начала
                stopPlayback()

                try {
                    val uri = Uri.parse(audio.id)
                    val newPlayer = MediaPlayer().apply {
                        setDataSource(context, uri)
                        setOnCompletionListener {
                            stopPlayback()
                        }
                        prepare()
                        start()
                    }
                    mediaPlayer = newPlayer
                    loadedId = audio.id
                    _playingId.value = audio.id
                } catch (_: Exception) {
                    stopPlayback()
                }
            }

            private val previewHandler = Handler(Looper.getMainLooper())
            private val previewStop = Runnable { stopPlayback() }

            override fun previewRange(audio: RecordedAudio, startMs: Long, endMs: Long): Boolean {
                stopPlayback()
                if (startMs < 0 || endMs <= startMs || endMs > audio.durationMs) return false
                return try {
                    val player = MediaPlayer()
                    mediaPlayer = player
                    player.setDataSource(context, Uri.parse(audio.id))
                    player.setOnCompletionListener { stopPlayback() }
                    player.prepare()
                    player.setOnSeekCompleteListener {
                        if (mediaPlayer === player) {
                            player.start()
                            _playingId.value = audio.id
                            previewHandler.postDelayed(previewStop, endMs - startMs)
                        }
                    }
                    player.seekTo(startMs.toInt())
                    true
                } catch (_: Exception) {
                    stopPlayback()
                    false
                }
            }

            override suspend fun trimAudio(audio: RecordedAudio, startMs: Long, endMs: Long): Boolean = withContext(Dispatchers.IO) {
                if (Build.VERSION.SDK_INT < 29 || startMs < 0 || endMs <= startMs || endMs > audio.durationMs) return@withContext false
                val resolver = context.contentResolver
                val extractor = MediaExtractor()
                var output: Uri? = null
                var success = false
                try {
                    extractor.setDataSource(context, Uri.parse(audio.id), null)
                    val track = (0 until extractor.trackCount).firstOrNull {
                        extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME) == MediaFormat.MIMETYPE_AUDIO_AAC
                    } ?: return@withContext false
                    val format = extractor.getTrackFormat(track)
                    extractor.selectTrack(track)
                    extractor.seekTo(startMs * 1000, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
                    val values = ContentValues().apply {
                        put(MediaStore.Audio.Media.DISPLAY_NAME, "Voice_Trim_${System.currentTimeMillis()}.m4a")
                        put(MediaStore.Audio.Media.MIME_TYPE, "audio/mp4")
                        put(MediaStore.Audio.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MUSIC}/CleanKit")
                        put(MediaStore.Audio.Media.IS_PENDING, 1)
                    }
                    val uri = resolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values) ?: return@withContext false
                    output = uri
                    resolver.openFileDescriptor(uri, "rw")?.use { fd ->
                        val muxer = MediaMuxer(fd.fileDescriptor, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
                        try {
                            val outTrack = muxer.addTrack(format)
                            muxer.start()
                            val buffer = ByteBuffer.allocate(1024 * 1024)
                            val info = MediaCodec.BufferInfo()
                            var first = -1L
                            while (true) {
                                val time = extractor.sampleTime
                                if (time < 0 || time >= endMs * 1000) break
                                if (time >= startMs * 1000) {
                                    buffer.clear()
                                    val count = extractor.readSampleData(buffer, 0)
                                    if (count <= 0) break
                                    if (first < 0) first = time
                                    info.set(0, count, time - first, 0)
                                    muxer.writeSampleData(outTrack, buffer, info)
                                }
                                if (!extractor.advance()) break
                            }
                            muxer.stop()
                            if (first < 0) error("Empty audio range")
                        } finally { muxer.release() }
                    } ?: return@withContext false
                    success = resolver.update(uri, ContentValues().apply {
                        put(MediaStore.Audio.Media.IS_PENDING, 0)
                    }, null, null) > 0
                    success
                } catch (_: Exception) { false }
                finally {
                    extractor.release()
                    if (!success) output?.let { runCatching { resolver.delete(it, null, null) } }
                }
            }

            override fun stopPlayback() {
                previewHandler.removeCallbacks(previewStop)
                try {
                    mediaPlayer?.stop()
                } catch (_: Exception) {
                }
                try {
                    mediaPlayer?.release()
                } catch (_: Exception) {
                }
                mediaPlayer = null
                loadedId = null
                _playingId.value = null
            }

            override fun shareAudio(audio: RecordedAudio) {
                val uri = Uri.parse(audio.id)
                val sendIntent = Intent(Intent.ACTION_SEND).apply {
                    type = "audio/mp4"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    clipData = ClipData.newRawUri(audio.name, uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                val chooser = Intent.createChooser(sendIntent, audio.name).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                context.startActivity(chooser)
            }

            override suspend fun deleteAudio(audio: RecordedAudio): Boolean = withContext(Dispatchers.IO) {
                if (loadedId == audio.id || _playingId.value == audio.id) {
                    stopPlayback()
                }
                try {
                    val uri = Uri.parse(audio.id)
                    context.contentResolver.delete(uri, null, null) > 0
                } catch (_: Exception) {
                    false
                }
            }
        }
    }

    DisposableEffect(repo) {
        onDispose { repo.stopPlayback() }
    }

    return repo
}

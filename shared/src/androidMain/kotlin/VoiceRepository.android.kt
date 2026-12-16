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
                                name = cursor.getString(nameCol) ?: "CleanKit_Voice.m4a",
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

            override fun stopPlayback() {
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

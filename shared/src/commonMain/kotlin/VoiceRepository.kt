import androidx.compose.runtime.Composable
import kotlinx.coroutines.flow.StateFlow

data class RecordedAudio(
    val id: String,
    val name: String,
    val durationMs: Long,
    val sizeBytes: Long,
    val dateAddedSec: Long
)

interface VoiceRepository {
    val playingId: StateFlow<String?>
    suspend fun getRecordedAudios(prefix: String = "Voice_"): List<RecordedAudio>
    fun togglePlay(audio: RecordedAudio)
    fun previewRange(audio: RecordedAudio, startMs: Long, endMs: Long): Boolean = false
    suspend fun trimAudio(audio: RecordedAudio, startMs: Long, endMs: Long): Boolean = false
    fun stopPlayback()
    fun shareAudio(audio: RecordedAudio)
    suspend fun deleteAudio(audio: RecordedAudio): Boolean
}

@Composable
expect fun rememberVoiceRepository(): VoiceRepository

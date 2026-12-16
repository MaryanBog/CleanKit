import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

@Composable
actual fun rememberVoiceRepository(): VoiceRepository {
    return remember {
        object : VoiceRepository {
            override val playingId: StateFlow<String?> = MutableStateFlow(null)
            override suspend fun getRecordedAudios(prefix: String): List<RecordedAudio> = emptyList()
            override fun togglePlay(audio: RecordedAudio) {}
            override fun stopPlayback() {}
            override fun shareAudio(audio: RecordedAudio) {}
            override suspend fun deleteAudio(audio: RecordedAudio): Boolean = false
        }
    }
}

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.ImageBitmap
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

@Composable
actual fun rememberMediaWorkshop(onFileCreated: () -> Unit): MediaWorkshopController {
    return remember {
        object : MediaWorkshopController {
            override val status: StateFlow<WorkshopStatus> = MutableStateFlow(WorkshopStatus.IDLE)
            override val lastOutputName: StateFlow<String?> = MutableStateFlow(null)
            override val coverPickerUri: StateFlow<String?> = MutableStateFlow(null)
            override val coverDurationMs: StateFlow<Long> = MutableStateFlow(0L)
            override val coverPreview: StateFlow<ImageBitmap?> = MutableStateFlow(null)
            override val trimVideo: StateFlow<RecordedVideo?> = MutableStateFlow(null)
            override fun closeTrimEditor() {}
            override fun saveTrim(startMs: Long, endMs: Long) {}
            override fun runOperation(op: MediaWorkshopOp) {}
            override fun seekCoverFrame(timeMs: Long) {}
            override fun saveCurrentCover() {}
            override fun closeCoverPicker() {}
            override fun resetStatus() {}
            override suspend fun getCreatedFiles(): List<WorkshopFileItem> = emptyList()
            override fun shareFile(item: WorkshopFileItem) {}
            override suspend fun deleteFile(item: WorkshopFileItem): Boolean = false
        }
    }
}

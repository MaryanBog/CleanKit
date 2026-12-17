import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.ImageBitmap
import kotlinx.coroutines.flow.StateFlow

enum class MediaWorkshopOp {
    GRAB_COVER,
    MERGE_VIDEOS,
    MIRROR_VIDEO,
    CLEAN_PHOTO_EXIF,
    COMPRESS_PHOTO
}

enum class WorkshopStatus {
    IDLE,
    PROCESSING,
    SUCCESS,
    ERROR
}

data class WorkshopFileItem(
    val id: String,
    val name: String,
    val isImage: Boolean,
    val sizeBytes: Long,
    val dateAddedSec: Long
)

interface MediaWorkshopController {
    val status: StateFlow<WorkshopStatus>
    val lastOutputName: StateFlow<String?>
    val coverPickerUri: StateFlow<String?>
    val coverDurationMs: StateFlow<Long>
    val coverPreview: StateFlow<ImageBitmap?>
    fun runOperation(op: MediaWorkshopOp)
    fun seekCoverFrame(timeMs: Long)
    fun saveCurrentCover()
    fun closeCoverPicker()
    fun resetStatus()
    suspend fun getCreatedFiles(): List<WorkshopFileItem>
    fun shareFile(item: WorkshopFileItem)
    suspend fun deleteFile(item: WorkshopFileItem): Boolean
}

@Composable
expect fun rememberMediaWorkshop(onFileCreated: () -> Unit = {}): MediaWorkshopController

@Composable
expect fun WorkshopFilePreviewDialog(
    item: WorkshopFileItem,
    strings: Map<String, String>,
    onDismiss: () -> Unit
)

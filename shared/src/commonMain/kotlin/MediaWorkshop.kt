import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.ImageBitmap
import kotlinx.coroutines.flow.StateFlow

enum class MediaWorkshopOp {
    GRAB_COVER,
    MERGE_VIDEOS,
    MIRROR_VIDEO,
    TRIM_VIDEO,
    COMPRESS_VIDEO,
    REPLACE_AUDIO,
    SPEED_050,
    SPEED_075,
    SPEED_125,
    SPEED_150,
    SPEED_200,
    ROTATE_90,
    ROTATE_180,
    ROTATE_270,
    CLEAN_PHOTO_EXIF,
    COMPRESS_PHOTO,
    PHOTO_ROTATE_90,
    PHOTO_ROTATE_180,
    PHOTO_ROTATE_270,
    PHOTO_FLIP_H,
    PHOTO_FLIP_V,
    PHOTO_CROP_SQUARE,
    PHOTO_CROP_43,
    PHOTO_CROP_169,
    PHOTO_CROP_916,
    PHOTO_RESIZE_1080,
    PHOTO_RESIZE_2160,
    PHOTO_JPEG,
    PHOTO_PNG,
    PHOTO_WEBP,
    PHOTO_QUALITY_50,
    PHOTO_QUALITY_90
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
    val trimVideo: StateFlow<RecordedVideo?>
    fun closeTrimEditor()
    fun saveTrim(startMs: Long, endMs: Long)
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

import android.content.ClipData
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
actual fun rememberMediaWorkshop(onFileCreated: () -> Unit): MediaWorkshopController {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val statusFlow = remember { MutableStateFlow(WorkshopStatus.IDLE) }
    val lastNameFlow = remember { MutableStateFlow<String?>(null) }

    val coverUriFlow = remember { MutableStateFlow<String?>(null) }
    val coverDurationFlow = remember { MutableStateFlow(0L) }
    val coverPreviewFlow = remember { MutableStateFlow<ImageBitmap?>(null) }

    var pendingOp by remember { mutableStateOf<MediaWorkshopOp?>(null) }
    var currentTimeMs by remember { mutableStateOf(0L) }
    var seekJob by remember { mutableStateOf<Job?>(null) }

    val loadFrameAt: (Uri, Long, Boolean) -> Unit = { uri, timeMs, debounce ->
        currentTimeMs = timeMs
        seekJob?.cancel()
        seekJob = scope.launch(Dispatchers.IO) {
            if (debounce) delay(90L)
            val bmp = extractScaledPreviewBitmap(context, uri, timeMs * 1000L, maxDim = 540)
            if (bmp != null) {
                coverPreviewFlow.value = bmp.asImageBitmap()
            }
        }
    }

    val pickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        val op = pendingOp
        pendingOp = null
        if (uri != null && op != null) {
            if (op == MediaWorkshopOp.GRAB_COVER) {
                scope.launch(Dispatchers.IO) {
                    val durMs = getVideoDurationMs(context, uri)
                    if (durMs > 0L) {
                        coverDurationFlow.value = durMs
                        coverUriFlow.value = uri.toString()
                        val initialMs = minOf(1000L, durMs / 2L)
                        loadFrameAt(uri, initialMs, false)
                    } else {
                        statusFlow.value = WorkshopStatus.ERROR
                    }
                }
            } else {
                scope.launch {
                    statusFlow.value = WorkshopStatus.PROCESSING
                    val (resStatus, fileName) = executePhotoOp(context, uri, op)
                    lastNameFlow.value = fileName
                    statusFlow.value = resStatus
                    if (resStatus == WorkshopStatus.SUCCESS) onFileCreated()
                }
            }
        }
    }

    return remember(context) {
        object : MediaWorkshopController {
            override val status: StateFlow<WorkshopStatus> = statusFlow.asStateFlow()
            override val lastOutputName: StateFlow<String?> = lastNameFlow.asStateFlow()
            override val coverPickerUri: StateFlow<String?> = coverUriFlow.asStateFlow()
            override val coverDurationMs: StateFlow<Long> = coverDurationFlow.asStateFlow()
            override val coverPreview: StateFlow<ImageBitmap?> = coverPreviewFlow.asStateFlow()

            override fun runOperation(op: MediaWorkshopOp) {
                if (statusFlow.value == WorkshopStatus.PROCESSING) return
                pendingOp = op
                val mime = if (op == MediaWorkshopOp.GRAB_COVER) "video/*" else "image/*"
                pickerLauncher.launch(mime)
            }

            override fun seekCoverFrame(timeMs: Long) {
                val uriStr = coverUriFlow.value ?: return
                loadFrameAt(Uri.parse(uriStr), timeMs, true)
            }

            override fun saveCurrentCover() {
                val uriStr = coverUriFlow.value ?: return
                val targetMs = currentTimeMs
                seekJob?.cancel()
                coverUriFlow.value = null
                coverPreviewFlow.value = null

                scope.launch {
                    statusFlow.value = WorkshopStatus.PROCESSING
                    val (resStatus, fileName) = withContext(Dispatchers.IO) {
                        val bmp = extractFullFrameBitmap(context, Uri.parse(uriStr), targetMs * 1000L)
                            ?: return@withContext WorkshopStatus.ERROR to null
                        val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
                        val outName = "Cover_$timestamp.jpg"
                        val ok = saveBitmapToPictures(context, bmp, outName, quality = 95)
                        bmp.recycle()
                        if (ok) WorkshopStatus.SUCCESS to outName else WorkshopStatus.ERROR to null
                    }
                    lastNameFlow.value = fileName
                    statusFlow.value = resStatus
                    if (resStatus == WorkshopStatus.SUCCESS) onFileCreated()
                }
            }

            override fun closeCoverPicker() {
                seekJob?.cancel()
                coverUriFlow.value = null
                coverPreviewFlow.value = null
            }

            override fun resetStatus() {
                statusFlow.value = WorkshopStatus.IDLE
            }

            override suspend fun getCreatedFiles(): List<WorkshopFileItem> = withContext(Dispatchers.IO) {
                queryImagesFromMediaStore(context)
            }

            override fun shareFile(item: WorkshopFileItem) {
                val uri = Uri.parse(item.id)
                val sendIntent = Intent(Intent.ACTION_SEND).apply {
                    type = "image/jpeg"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    clipData = ClipData.newRawUri(item.name, uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                val chooser = Intent.createChooser(sendIntent, item.name).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                context.startActivity(chooser)
            }

            override suspend fun deleteFile(item: WorkshopFileItem): Boolean = withContext(Dispatchers.IO) {
                try {
                    context.contentResolver.delete(Uri.parse(item.id), null, null) > 0
                } catch (_: Exception) {
                    false
                }
            }
        }
    }
}

private fun queryImagesFromMediaStore(context: Context): List<WorkshopFileItem> {
    val result = mutableListOf<WorkshopFileItem>()
    val collectionUri = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
    val projection = arrayOf(
        MediaStore.MediaColumns._ID,
        MediaStore.MediaColumns.DISPLAY_NAME,
        MediaStore.MediaColumns.SIZE,
        MediaStore.MediaColumns.DATE_ADDED
    )
    val selection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        "${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?"
    } else {
        "${MediaStore.MediaColumns.DISPLAY_NAME} LIKE ? OR ${MediaStore.MediaColumns.DISPLAY_NAME} LIKE ? OR ${MediaStore.MediaColumns.DISPLAY_NAME} LIKE ? OR ${MediaStore.MediaColumns.DISPLAY_NAME} LIKE ?"
    }
    val selectionArgs = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        arrayOf("%CleanKit%")
    } else {
        arrayOf("Cover_%", "CleanPhoto_%", "LitePhoto_%", "CleanKit_%")
    }
    val sortOrder = "${MediaStore.MediaColumns.DATE_ADDED} DESC"

    context.contentResolver.query(
        collectionUri,
        projection,
        selection,
        selectionArgs,
        sortOrder
    )?.use { cursor ->
        val idCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
        val nameCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME)
        val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.SIZE)
        val dateCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_ADDED)

        while (cursor.moveToNext()) {
            val id = cursor.getLong(idCol)
            val contentUri = ContentUris.withAppendedId(collectionUri, id)
            result.add(
                WorkshopFileItem(
                    id = contentUri.toString(),
                    name = cursor.getString(nameCol) ?: "CleanKit",
                    isImage = true,
                    sizeBytes = cursor.getLong(sizeCol),
                    dateAddedSec = cursor.getLong(dateCol)
                )
            )
        }
    }
    return result
}

private fun getVideoDurationMs(context: Context, uri: Uri): Long {
    val retriever = MediaMetadataRetriever()
    return try {
        retriever.setDataSource(context, uri)
        retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
    } catch (_: Exception) {
        0L
    } finally {
        runCatching { retriever.release() }
    }
}

private fun extractScaledPreviewBitmap(context: Context, uri: Uri, timeUs: Long, maxDim: Int): Bitmap? {
    val retriever = MediaMetadataRetriever()
    return try {
        retriever.setDataSource(context, uri)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            retriever.getScaledFrameAtTime(
                timeUs,
                MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                maxDim,
                maxDim
            )
        } else {
            val raw = retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC) ?: return null
            val scale = maxDim.toFloat() / maxOf(raw.width, raw.height).coerceAtLeast(1)
            if (scale < 1f) {
                val scaled = Bitmap.createScaledBitmap(
                    raw,
                    (raw.width * scale).toInt().coerceAtLeast(1),
                    (raw.height * scale).toInt().coerceAtLeast(1),
                    true
                )
                raw.recycle()
                scaled
            } else raw
        }
    } catch (_: Exception) {
        null
    } finally {
        runCatching { retriever.release() }
    }
}

private fun extractFullFrameBitmap(context: Context, uri: Uri, timeUs: Long): Bitmap? {
    val retriever = MediaMetadataRetriever()
    return try {
        retriever.setDataSource(context, uri)
        retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST)
            ?: retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
    } catch (_: Exception) {
        null
    } finally {
        runCatching { retriever.release() }
    }
}

private suspend fun executePhotoOp(
    context: Context,
    sourceUri: Uri,
    op: MediaWorkshopOp
): Pair<WorkshopStatus, String?> = withContext(Dispatchers.IO) {
    return@withContext try {
        val decoded = context.contentResolver.openInputStream(sourceUri)?.use { input ->
            BitmapFactory.decodeStream(input)
        } ?: return@withContext WorkshopStatus.ERROR to null

        val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())

        val (outBitmap, outName, quality) = if (op == MediaWorkshopOp.COMPRESS_PHOTO) {
            val maxSide = 1600
            val biggest = maxOf(decoded.width, decoded.height)
            val scaled = if (biggest > maxSide) {
                val ratio = maxSide.toFloat() / biggest
                val s = Bitmap.createScaledBitmap(
                    decoded,
                    (decoded.width * ratio).toInt().coerceAtLeast(1),
                    (decoded.height * ratio).toInt().coerceAtLeast(1),
                    true
                )
                decoded.recycle()
                s
            } else {
                decoded
            }
            Triple(scaled, "LitePhoto_$timestamp.jpg", 78)
        } else {
            Triple(decoded, "CleanPhoto_$timestamp.jpg", 95)
        }

        val ok = saveBitmapToPictures(context, outBitmap, outName, quality)
        outBitmap.recycle()
        if (ok) WorkshopStatus.SUCCESS to outName else WorkshopStatus.ERROR to null
    } catch (_: Exception) {
        WorkshopStatus.ERROR to null
    }
}

private fun saveBitmapToPictures(
    context: Context,
    bitmap: Bitmap,
    fileName: String,
    quality: Int
): Boolean {
    return try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/CleanKit")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
            val uri = context.contentResolver.insert(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                values
            ) ?: return false

            context.contentResolver.openOutputStream(uri)?.use { out ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, quality, out)
            }
            val done = ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }
            context.contentResolver.update(uri, done, null, null)
        } else {
            @Suppress("DEPRECATION")
            val dir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES),
                "CleanKit"
            ).apply { mkdirs() }
            File(dir, fileName).outputStream().use { out ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, quality, out)
            }
        }
        true
    } catch (_: Exception) {
        false
    }
}

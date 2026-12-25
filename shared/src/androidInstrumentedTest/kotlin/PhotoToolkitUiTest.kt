import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.test.*
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import org.junit.After
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PhotoToolkitUiTest {
    @get:Rule val compose = createEmptyComposeRule()
    private var scenario: ActivityScenario<ComponentActivity>? = null

    @After fun closeActivity() {
        scenario?.close()
        scenario = null
    }
    private val controller = FakeWorkshop()
    private var galleryRequests = 0
    private fun show() {
        val launched = ActivityScenario.launch(ComponentActivity::class.java)
        scenario = launched
        launched.onActivity { activity ->
            @Suppress("DEPRECATION")
            activity.window.addFlags(
                WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON or
                    WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED
            )
            activity.setContent {
                MediaWorkshopScreen(controller, 0, true, emptyMap()) { galleryRequests++ }
            }
        }
        launched.moveToState(Lifecycle.State.RESUMED)
        compose.waitUntil(timeoutMillis = 10000) {
            try {
                compose.onAllNodesWithText("Photo Toolkit").fetchSemanticsNodes().isNotEmpty()
            } catch (_: IllegalStateException) {
                false
            }
        }
    }
    private fun click(text: String) {
        compose.onNodeWithText(text).performScrollTo().performClick()
    }
    private fun verify(tool: String, action: String, op: MediaWorkshopOp) {
        show()
        click(tool)
        compose.onNodeWithText("Back to tools").assertExists()
        // The action row also contains the title, unlike the standalone heading.
        compose.onNode(hasText(action) and hasClickAction()).performScrollTo().performClick()
        compose.runOnIdle { assertEquals(listOf(op), controller.operations) }
        click("Back to tools")
        compose.onNodeWithText("Back to tools").assertDoesNotExist()
        compose.onNodeWithText(tool).performScrollTo().assertIsDisplayed()
    }
    @Test fun metadataNavigation() = verify("Clean Photo Metadata", "Clean Photo Metadata", MediaWorkshopOp.CLEAN_PHOTO_EXIF)
    @Test fun compressionNavigation() = verify("Compress Photo", "Compress Photo", MediaWorkshopOp.COMPRESS_PHOTO)
    @Test fun quality50Navigation() = verify("Compress Photo", "JPEG quality 50%", MediaWorkshopOp.PHOTO_QUALITY_50)
    @Test fun quality90Navigation() = verify("Compress Photo", "JPEG quality 90%", MediaWorkshopOp.PHOTO_QUALITY_90)
    @Test fun rotate90Navigation() = verify("Rotate and mirror", "Rotate 90°", MediaWorkshopOp.PHOTO_ROTATE_90)
    @Test fun rotate180Navigation() = verify("Rotate and mirror", "Rotate 180°", MediaWorkshopOp.PHOTO_ROTATE_180)
    @Test fun rotate270Navigation() = verify("Rotate and mirror", "Rotate 270°", MediaWorkshopOp.PHOTO_ROTATE_270)
    @Test fun flipHorizontalNavigation() = verify("Rotate and mirror", "Flip horizontally", MediaWorkshopOp.PHOTO_FLIP_H)
    @Test fun flipVerticalNavigation() = verify("Rotate and mirror", "Flip vertically", MediaWorkshopOp.PHOTO_FLIP_V)
    @Test fun cropSquareNavigation() = verify("Crop photo", "Center crop 1:1", MediaWorkshopOp.PHOTO_CROP_SQUARE)
    @Test fun crop43Navigation() = verify("Crop photo", "Center crop 4:3", MediaWorkshopOp.PHOTO_CROP_43)
    @Test fun crop169Navigation() = verify("Crop photo", "Center crop 16:9", MediaWorkshopOp.PHOTO_CROP_169)
    @Test fun crop916Navigation() = verify("Crop photo", "Center crop 9:16", MediaWorkshopOp.PHOTO_CROP_916)
    @Test fun resize1080Navigation() = verify("Resize photo", "Resize to 1080 px", MediaWorkshopOp.PHOTO_RESIZE_1080)
    @Test fun resize2160Navigation() = verify("Resize photo", "Resize to 2160 px", MediaWorkshopOp.PHOTO_RESIZE_2160)
    @Test fun jpegNavigation() = verify("Convert format", "Convert to JPEG", MediaWorkshopOp.PHOTO_JPEG)
    @Test fun pngNavigation() = verify("Convert format", "Convert to PNG", MediaWorkshopOp.PHOTO_PNG)
    @Test fun webpNavigation() = verify("Convert format", "Convert to WebP", MediaWorkshopOp.PHOTO_WEBP)
    @Test fun processingDisablesTools() {
        controller.status.value = WorkshopStatus.PROCESSING
        show()
        compose.onNodeWithText("Processing...").assertExists()
        listOf("Clean Photo Metadata", "Compress Photo", "Rotate and mirror",
            "Crop photo", "Resize photo", "Convert format").forEach {
            compose.onNodeWithText(it).assertIsNotEnabled()
        }
    }
    @Test fun errorMessage() {
        compose.mainClock.autoAdvance = false
        controller.status.value = WorkshopStatus.ERROR
        show()
        compose.mainClock.advanceTimeByFrame()
        compose.onNodeWithText("Could not process selected file").assertExists()
    }
    @Test fun successOpensGallery() {
        compose.mainClock.autoAdvance = false
        controller.lastOutputName.value = "test.png"
        controller.status.value = WorkshopStatus.SUCCESS
        show()
        compose.mainClock.advanceTimeByFrame()
        compose.onNodeWithText("Saved: test.png").performClick()
        compose.runOnIdle { assertEquals(1, galleryRequests) }
    }
    private class FakeWorkshop : MediaWorkshopController {
        override val status = MutableStateFlow(WorkshopStatus.IDLE)
        override val lastOutputName = MutableStateFlow<String?>(null)
        override val coverPickerUri = MutableStateFlow<String?>(null)
        override val coverDurationMs = MutableStateFlow(0L)
        override val coverPreview = MutableStateFlow<ImageBitmap?>(null)
        override val trimVideo = MutableStateFlow<RecordedVideo?>(null)
        val operations = mutableListOf<MediaWorkshopOp>()
        override fun runOperation(op: MediaWorkshopOp) { operations.add(op) }
        override fun closeTrimEditor() {}
        override fun saveTrim(startMs: Long, endMs: Long) {}
        override fun seekCoverFrame(timeMs: Long) {}
        override fun saveCurrentCover() {}
        override fun closeCoverPicker() {}
        override fun resetStatus() { status.value = WorkshopStatus.IDLE }
        override suspend fun getCreatedFiles() = emptyList<WorkshopFileItem>()
        override fun shareFile(item: WorkshopFileItem) {}
        override suspend fun deleteFile(item: WorkshopFileItem) = false
    }
}

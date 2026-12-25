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
class VideoToolkitUiTest {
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
                MediaWorkshopScreen(controller, 0, false, emptyMap()) { galleryRequests++ }
            }
        }
        launched.moveToState(Lifecycle.State.RESUMED)
        compose.waitUntil(timeoutMillis = 10000) {
            try {
                compose.onAllNodesWithText("Video Toolkit").fetchSemanticsNodes().isNotEmpty()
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
        compose.onNodeWithText(tool).assertExists()
    }
    @Test fun trimNavigation() = verify("Trim video", "Trim video", MediaWorkshopOp.TRIM_VIDEO)
    @Test fun speedNavigation() = verify("Video speed", "0.5×", MediaWorkshopOp.SPEED_050)
    @Test fun rotationNavigation() = verify("Rotate and mirror", "90°", MediaWorkshopOp.ROTATE_90)
    @Test fun audioNavigation() = verify("Manage audio", "Replace audio", MediaWorkshopOp.REPLACE_AUDIO)
    @Test fun mergeNavigation() = verify("Merge videos", "Merge videos", MediaWorkshopOp.MERGE_VIDEOS)
    @Test fun coverNavigation() = verify("Cover frame", "Cover frame", MediaWorkshopOp.GRAB_COVER)
    @Test fun compressionNavigation() = verify("Compress video", "Compress video", MediaWorkshopOp.COMPRESS_VIDEO)
    @Test fun processingDisablesTools() {
        controller.status.value = WorkshopStatus.PROCESSING
        show()
        compose.onNodeWithText("Processing...").assertExists()
        compose.onNodeWithText("Trim video").assertIsNotEnabled()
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
        controller.lastOutputName.value = "test.mp4"
        controller.status.value = WorkshopStatus.SUCCESS
        show()
        compose.mainClock.advanceTimeByFrame()
        compose.onNodeWithText("Saved: test.mp4").performClick()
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

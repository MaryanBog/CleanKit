import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember

@Composable
actual fun rememberHiddenSettingsController(): HiddenSettingsController {
    return remember {
        object : HiddenSettingsController {
            override val items: List<HiddenScreenItem> = emptyList()
            override fun openScreen(id: String): Boolean = false
        }
    }
}

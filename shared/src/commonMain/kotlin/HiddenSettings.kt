import androidx.compose.runtime.Composable

data class HiddenScreenItem(
    val id: String,
    val badge: String,
    val titleKey: String,
    val titleFallback: String,
    val descKey: String,
    val descFallback: String,
    val isSupported: Boolean
)

interface HiddenSettingsController {
    val items: List<HiddenScreenItem>
    fun openScreen(id: String): Boolean
}

@Composable
expect fun rememberHiddenSettingsController(): HiddenSettingsController

import androidx.compose.runtime.*
import platform.Foundation.NSUserDefaults

@Composable
actual fun rememberShouldShowOnboarding(key: String): Pair<Boolean, () -> Unit> {
    val defaults = remember { NSUserDefaults.standardUserDefaults }
    var shouldShow by remember(key) {
        mutableStateOf(!defaults.boolForKey(key))
    }

    val markDone: () -> Unit = {
        defaults.setBool(true, forKey = key)
        shouldShow = false
    }

    return shouldShow to markDone
}

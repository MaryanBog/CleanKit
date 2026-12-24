import platform.Foundation.NSUserDefaults
import androidx.compose.runtime.*

@Composable
internal actual fun rememberDesktopModules(): Pair<Set<CleanKitTool>, (CleanKitTool, Boolean) -> Unit> {
    val prefs = remember { NSUserDefaults.standardUserDefaults }
    var hidden by remember(prefs) { mutableStateOf(desktopModules.map { it.tool }.filter { prefs.boolForKey("desktop_hidden_" + it.name) }.toSet()) }
    val update: (CleanKitTool, Boolean) -> Unit = { tool, visible ->
        if (tool != CleanKitTool.HUB) {
            prefs.setBool(!visible, forKey = "desktop_hidden_" + tool.name)
            hidden = if (visible) hidden - tool else hidden + tool
        }
    }
    return hidden to update
}

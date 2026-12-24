import android.content.Context
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.*

@Composable
internal actual fun rememberDesktopModules(): Pair<Set<CleanKitTool>, (CleanKitTool, Boolean) -> Unit> {
    val context = LocalContext.current
    val prefs = remember(context) { context.getSharedPreferences("cleanrec_prefs", Context.MODE_PRIVATE) }
    var hidden by remember(prefs) { mutableStateOf(desktopModules.map { it.tool }.filter { prefs.getBoolean("desktop_hidden_" + it.name, false) }.toSet()) }
    val update: (CleanKitTool, Boolean) -> Unit = { tool, visible ->
        if (tool != CleanKitTool.HUB) {
            prefs.edit().putBoolean("desktop_hidden_" + tool.name, !visible).apply()
            hidden = if (visible) hidden - tool else hidden + tool
        }
    }
    return hidden to update
}

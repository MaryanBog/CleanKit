import android.content.Context
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext

@Composable
actual fun rememberShouldShowOnboarding(key: String): Pair<Boolean, () -> Unit> {
    val context = LocalContext.current
    val prefs = remember {
        context.getSharedPreferences("cleanrec_prefs", Context.MODE_PRIVATE)
    }
    var shouldShow by remember(key) {
        mutableStateOf(!prefs.getBoolean(key, false))
    }

    val markDone: () -> Unit = {
        prefs.edit().putBoolean(key, true).apply()
        shouldShow = false
    }

    return shouldShow to markDone
}

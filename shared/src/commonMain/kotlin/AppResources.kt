import androidx.compose.runtime.*
import androidx.compose.ui.text.intl.Locale
import cleankit.shared.generated.resources.Res
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.ExperimentalResourceApi

private val StringRegex = Regex("""<string name="([^"]+)">([^<]*)</string>""")

val SUPPORTED_LANGUAGES = listOf("en", "ru")

fun nextLanguage(current: String): String {
    val idx = SUPPORTED_LANGUAGES.indexOfFirst { it.equals(current, ignoreCase = true) }
    return if (idx == -1) SUPPORTED_LANGUAGES.first()
    else SUPPORTED_LANGUAGES[(idx + 1) % SUPPORTED_LANGUAGES.size]
}

@OptIn(ExperimentalResourceApi::class)
@Composable
fun rememberAppStrings(selectedLang: String): Map<String, String> {
    var strings by remember { mutableStateOf<Map<String, String>>(emptyMap()) }

    LaunchedEffect(selectedLang) {
        strings = withContext(Dispatchers.IO) {
            val code = selectedLang.lowercase().substringBefore("-").takeIf { it in SUPPORTED_LANGUAGES } ?: "en"
            val path = if (code == "en") "files/values/strings.xml" else "files/values-$code/strings.xml"

            val xmlBytes = try {
                Res.readBytes(path)
            } catch (_: Exception) {
                Res.readBytes("files/values/strings.xml")
            }
            val xmlText = xmlBytes.decodeToString()
            StringRegex.findAll(xmlText).associate { match ->
                match.groupValues[1] to match.groupValues[2].replace("&amp;", "&")
            }
        }
    }

    return strings
}

@Composable
fun defaultSystemLanguage(): String {
    return remember {
        val sysLang = Locale.current.language.lowercase().substringBefore("-")
        if (SUPPORTED_LANGUAGES.contains(sysLang)) sysLang else "en"
    }
}

@Composable
fun stringRes(strings: Map<String, String>, key: String, fallback: String = key): String {
    return strings[key] ?: fallback
}

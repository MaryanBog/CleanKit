import androidx.compose.runtime.Composable

@Composable
expect fun AudioEditingPanel(strings: Map<String, String>, disabled: Boolean, mode: Int, repository: VoiceRepository, onBack: () -> Unit, onSaved: () -> Unit)

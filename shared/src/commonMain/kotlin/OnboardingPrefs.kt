import androidx.compose.runtime.Composable

@Composable
expect fun rememberShouldShowOnboarding(key: String = "onboarding_done"): Pair<Boolean, () -> Unit>

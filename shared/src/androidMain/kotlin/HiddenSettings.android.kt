import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext

private data class NativeIntentSpec(
    val id: String,
    val badge: String,
    val titleKey: String,
    val titleFallback: String,
    val descKey: String,
    val descFallback: String,
    val candidates: List<() -> Intent>
)

@Composable
actual fun rememberHiddenSettingsController(): HiddenSettingsController {
    val context = LocalContext.current

    return remember(context) {
        val specs = listOf(
            NativeIntentSpec(
                id = "notif_history",
                badge = "NOTIF",
                titleKey = "hs_notif_title",
                titleFallback = "Notification History",
                descKey = "hs_notif_desc",
                descFallback = "View dismissed & deleted notifications from the last 24h",
                candidates = listOf(
                    { Intent("android.settings.NOTIFICATION_HISTORY_SETTINGS") },
                    {
                        Intent().setComponent(
                            ComponentName(
                                "com.android.settings",
                                "com.android.settings.notification.history.NotificationHistoryActivity"
                            )
                        )
                    }
                )
            ),
            NativeIntentSpec(
                id = "radio_info",
                badge = "4G / 5G",
                titleKey = "hs_radio_title",
                titleFallback = "Network & Radio Info",
                descKey = "hs_radio_desc",
                descFallback = "Force LTE/5G only mode & signal dBm (use system Back gesture to exit)",
                candidates = listOf(
                    {
                        Intent().setComponent(
                            ComponentName("com.android.phone", "com.android.phone.settings.RadioInfo")
                        )
                    },
                    {
                        Intent().setComponent(
                            ComponentName("com.android.settings", "com.android.settings.RadioInfo")
                        )
                    }
                )
            ),
            NativeIntentSpec(
                id = "battery_opt",
                badge = "POWER",
                titleKey = "hs_battery_title",
                titleFallback = "Battery Optimization",
                descKey = "hs_battery_desc",
                descFallback = "Stop Android from killing background apps & notifications",
                candidates = listOf(
                    { Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS) }
                )
            ),
            NativeIntentSpec(
                id = "usage_access",
                badge = "STATS",
                titleKey = "hs_usage_title",
                titleFallback = "App Usage Access",
                descKey = "hs_usage_desc",
                descFallback = "Manage system screen-time & app usage permissions",
                candidates = listOf(
                    { Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS) }
                )
            ),
            NativeIntentSpec(
                id = "dev_options",
                badge = "DEV",
                titleKey = "hs_dev_title",
                titleFallback = "Developer Options",
                descKey = "hs_dev_desc",
                descFallback = "Direct shortcut to USB debugging, animations & GPU tools",
                candidates = listOf(
                    { Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS) },
                    { Intent(Settings.ACTION_DEVICE_INFO_SETTINGS) }
                )
            ),
            NativeIntentSpec(
                id = "device_status",
                badge = "SYS",
                titleKey = "hs_device_title",
                titleFallback = "Device & SIM Status",
                descKey = "hs_device_desc",
                descFallback = "Detailed hardware, IP address, IMEI & SIM network state",
                candidates = listOf(
                    { Intent(Settings.ACTION_DEVICE_INFO_SETTINGS) }
                )
            )
        )

        val resolvedMap = mutableMapOf<String, Intent>()
        val uiItems = specs.map { spec ->
            val validIntent = findWorkingIntent(context, spec.candidates)
            if (validIntent != null) {
                resolvedMap[spec.id] = validIntent
            }
            HiddenScreenItem(
                id = spec.id,
                badge = spec.badge,
                titleKey = spec.titleKey,
                titleFallback = spec.titleFallback,
                descKey = spec.descKey,
                descFallback = spec.descFallback,
                isSupported = validIntent != null
            )
        }

        object : HiddenSettingsController {
            override val items: List<HiddenScreenItem> = uiItems

            override fun openScreen(id: String): Boolean {
                val baseIntent = if (id == "dev_options") {
                    val isDevEnabled = try {
                        Settings.Global.getInt(
                            context.contentResolver,
                            Settings.Global.DEVELOPMENT_SETTINGS_ENABLED,
                            0
                        ) == 1
                    } catch (_: Exception) {
                        false
                    }
                    if (isDevEnabled) {
                        resolvedMap["dev_options"]
                    } else {
                        findWorkingIntent(context, listOf({ Intent(Settings.ACTION_DEVICE_INFO_SETTINGS) }))
                            ?: resolvedMap["dev_options"]
                    }
                } else {
                    resolvedMap[id]
                } ?: return false

                return try {
                    val launchIntent = Intent(baseIntent).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    context.startActivity(launchIntent)
                    true
                } catch (_: Exception) {
                    false
                }
            }
        }
    }
}

private fun findWorkingIntent(context: Context, candidates: List<() -> Intent>): Intent? {
    val pm = context.packageManager
    for (factory in candidates) {
        try {
            val intent = factory()
            val resolved = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.resolveActivity(intent, android.content.pm.PackageManager.ResolveInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                pm.resolveActivity(intent, 0)
            }
            if (resolved != null && resolved.activityInfo?.exported != false) {
                return intent
            }
        } catch (_: Exception) {
        }
    }
    return null
}

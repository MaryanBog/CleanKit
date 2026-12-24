import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.Divider
import androidx.compose.material.Text
import androidx.compose.material.IconButton
import androidx.compose.material.RadioButton
import androidx.compose.material.RadioButtonDefaults
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.Switch
import androidx.compose.material.SwitchDefaults
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.semantics.Role
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun CleanKitSettingsScreen(
    currentLang: String,
    strings: Map<String, String>,
    hiddenTools: Set<CleanKitTool>,
    onToolVisibilityChanged: (CleanKitTool, Boolean) -> Unit,
    onLanguageChanged: (String) -> Unit,
    onBack: () -> Unit
) {
    SettingsBackHandler(onBack)
    val ru = currentLang == "ru"
    Box(Modifier.fillMaxSize().background(CleanRecColors.BgDark)) {
        DarkHexagonBackground(Modifier.fillMaxSize())
        Column(Modifier.fillMaxSize().padding(16.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(if (ru) "НАСТРОЙКИ" else "SETTINGS", fontSize = 24.sp,
                    fontWeight = FontWeight.Black, color = CleanRecColors.TextPrimary)
                Spacer(Modifier.weight(1f))
                IconButton(onClick = onBack) {
                    Text("←", fontSize = 26.sp, color = CleanRecColors.AccentCyan,
                        modifier = Modifier.padding(4.dp))
                }
            }
            Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Spacer(Modifier.height(4.dp))
                Text(if (ru) "Язык" else "Language", color = CleanRecColors.AccentCyan,
                    fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                Column(Modifier.fillMaxWidth().clip(CleanRecShapes.Card)
                    .background(CleanRecColors.SurfaceDark)
                    .border(1.dp, CleanRecColors.TextSecondary.copy(alpha = 0.20f), CleanRecShapes.Card)
                    .selectableGroup()) {
                    listOf("en" to "English", "ru" to "Русский").forEachIndexed { index, (code, label) ->
                        if (index > 0) Divider(color = CleanRecColors.TextSecondary.copy(alpha = 0.18f))
                        val selected = currentLang == code
                        Row(Modifier.fillMaxWidth().selectable(selected = selected,
                            onClick = { if (!selected) onLanguageChanged(code) }, role = Role.RadioButton)
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Text(label, Modifier.weight(1f), fontSize = 16.sp,
                                color = if (selected) CleanRecColors.AccentCyan else CleanRecColors.TextPrimary)
                            RadioButton(selected = selected, onClick = null,
                                colors = RadioButtonDefaults.colors(selectedColor = CleanRecColors.AccentCyan,
                                    unselectedColor = CleanRecColors.TextSecondary))
                        }
                    }
                }
                Text(if (ru) "Модули рабочего стола" else "Desktop modules",
                    color = CleanRecColors.AccentCyan, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                Column(Modifier.fillMaxWidth().clip(CleanRecShapes.Card)
                    .background(CleanRecColors.SurfaceDark)
                    .border(1.dp, CleanRecColors.TextSecondary.copy(alpha = 0.20f), CleanRecShapes.Card)) {
                    desktopModules.forEachIndexed { index, module ->
                        if (index > 0) Divider(color = CleanRecColors.TextSecondary.copy(alpha = 0.18f))
                        val visible = module.tool !in hiddenTools
                        Row(Modifier.fillMaxWidth().toggleable(value = visible, role = Role.Switch,
                            onValueChange = { onToolVisibilityChanged(module.tool, it) })
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            CleanToolIcon(module.tool, module.color, Modifier.size(26.dp))
                            Spacer(Modifier.width(12.dp))
                            Text(stringRes(strings, module.titleKey, if (ru) module.ru else module.en),
                                Modifier.weight(1f), fontSize = 15.sp, color = CleanRecColors.TextPrimary)
                            Switch(checked = visible, onCheckedChange = null,
                                colors = SwitchDefaults.colors(checkedThumbColor = CleanRecColors.AccentCyan))
                        }
                    }
                }
                Text(if (ru) "Видимые модули: ${desktopModules.count { it.tool !in hiddenTools }} / ${desktopModules.size}"
                    else "Visible modules: ${desktopModules.count { it.tool !in hiddenTools }} / ${desktopModules.size}",
                    color = CleanRecColors.TextSecondary, fontSize = 12.sp)
                Divider(color = CleanRecColors.TextSecondary.copy(alpha = 0.25f))
                SettingsInfoCard(
                    title = if (ru) "О CleanKit" else "About CleanKit",
                    body = if (ru) "${desktopModules.size} автономных инструментов • Версия 2.2.1"
                        else "${desktopModules.size} offline tools • Version 2.2.1"
                )
                SettingsInfoCard(
                    title = if (ru) "Конфиденциальность" else "Privacy",
                    body = if (ru) "Запись экрана, микрофона и обработка медиа выполняются на устройстве. Встроенная озвучка не требует подключения к интернету. Сохранённые файлы доступны в памяти устройства. Системное резервное копирование Android может применяться в зависимости от настроек устройства."
                        else "Screen and microphone recording and media processing take place on your device. Embedded voiceover does not require an internet connection. Saved files are available in device storage. Android system backup may apply depending on device settings."
                )
                SettingsInfoCard(
                    title = if (ru) "Сторонние компоненты и лицензии" else "Third-party components and licenses",
                    body = if (ru) "Sherpa-ONNX 1.12.7 — Apache License 2.0.\nONNX Runtime — MIT.\nГолосовые модели Piper: Joe (EN), Irina (RU).\nЛицензии конкретных версий моделей и обучающих данных ещё проверяются."
                        else "Sherpa-ONNX 1.12.7 — Apache License 2.0.\nONNX Runtime — MIT.\nPiper voice models: Joe (EN), Irina (RU).\nLicenses of the specific model versions and training data are still under review."
                )
                Spacer(Modifier.height(12.dp))
            }
        }
    }
}

@Composable
private fun SettingsInfoCard(title: String, body: String) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, color = CleanRecColors.AccentCyan,
            fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        Column(Modifier.fillMaxWidth().clip(CleanRecShapes.Card)
            .background(CleanRecColors.SurfaceDark)
            .border(1.dp, CleanRecColors.TextSecondary.copy(alpha = 0.20f), CleanRecShapes.Card)
            .padding(16.dp)) {
            Text(body, color = CleanRecColors.TextSecondary, fontSize = 14.sp,
                lineHeight = 21.sp)
        }
    }
}

@Composable
internal expect fun SettingsBackHandler(onBack: () -> Unit)

package dev.sigil.android.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import dev.sigil.android.SigilViewModel
import dev.sigil.android.core.*
import dev.sigil.android.visual.SymbolRenderer

@Composable fun SettingsScreen(vm: SigilViewModel) {
    val prefs = vm.preferences; val visual = prefs.visual
    var profileDialog by remember { mutableStateOf(false) }
    var profileName by remember { mutableStateOf("") }
    Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
        Text(tx("Всё под вашим\nконтролем.", "Make it\nyour own."), style = MaterialTheme.typography.displaySmall)
        Panel {
            SectionLabel(tx("Интерфейс", "Appearance"), Icons.Outlined.Palette)
            Text(tx("Оформление", "Theme"), style = MaterialTheme.typography.labelMedium)
            ChoiceRow(listOf(false, true), prefs.light, { if (it) vm.tr("Светлая", "Paper") else vm.tr("Тёмная", "Obsidian") }) { vm.updatePreferences(prefs.copy(light = it)) }
            Text(tx("Язык", "Language"), style = MaterialTheme.typography.labelMedium)
            ChoiceRow(listOf("ru", "en"), prefs.language, { if (it == "ru") "Русский" else "English" }) { vm.updatePreferences(prefs.copy(language = it)) }
            OutlinedTextField(prefs.author, { vm.updatePreferences(prefs.copy(author = TextBudget.truncate(it, 48))) }, Modifier.fillMaxWidth(), label = { Text(tx("Тег автора по умолчанию", "Default author tag")) }, singleLine = true, shape = RoundedCornerShape(14.dp))
            SwitchRow(tx("Защита экрана", "Screen protection"), tx("Блокировать снимки экрана и превью в списке приложений", "Block screenshots and recent-app previews"), prefs.secureScreen) { vm.updatePreferences(prefs.copy(secureScreen = it)) }
        }
        Panel {
            SectionLabel(tx("Геометрия кода", "Symbol geometry"), Icons.Outlined.Tune)
            Text(tx("Визуальный формат", "Visual format"), style = MaterialTheme.typography.labelMedium)
            ChoiceRow(VisualStyle.entries, visual.style, { it.name }) { vm.updateVisual(visual.copy(style = it)) }
            Text(tx("Плотность", "Density"), style = MaterialTheme.typography.labelMedium)
            ChoiceRow(listOf(0, 49, 65, 81, 97), visual.grid, { if (it == 0) vm.tr("Авто", "Auto") else "$it" }) { vm.updateVisual(visual.copy(grid = it)) }
            Text(tx("Авто выбирает минимальную сетку. Если выбранной плотности недостаточно, приложение увеличит её: новый код всегда остаётся одним изображением. Общий лимит текста — 320 байт UTF-8.", "Auto selects the lowest density. The app increases it when needed so each new symbol stays in one image. Total text limit: 320 UTF-8 bytes."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(tx("Коррекция ошибок", "Error correction"), style = MaterialTheme.typography.labelMedium)
            ChoiceRow(Correction.entries, visual.correction, { "${it.parity} ECC" }) { vm.updateVisual(visual.copy(correction = it)) }
            Text(tx("На блок исправляется до половины числа ECC повреждённых байтов. Геометрия и контрольные суммы проверяются отдельно.", "Each block can repair up to half its ECC count in damaged bytes. Geometry and checksums are verified separately."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(tx("Палитра", "Palette"), style = MaterialTheme.typography.labelMedium)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                SymbolRenderer.palettes.forEachIndexed { index, palette ->
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        Surface(Modifier.size(45.dp).clickable { vm.updateVisual(visual.copy(palette = index)) }, shape = CircleShape,
                            color = Color(android.graphics.Color.parseColor(palette.paper)), border = BorderStroke(if (visual.palette == index) 3.dp else 1.dp, if (visual.palette == index) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline)) {
                            Box(contentAlignment = Alignment.Center) { Box(Modifier.size(20.dp).background(Color(android.graphics.Color.parseColor(palette.ink)), CircleShape)) }
                        }
                        Text(palette.name, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            Text(tx("Толщина элементов · ${(visual.weight * 100).toInt()}%", "Element weight · ${(visual.weight * 100).toInt()}%"), style = MaterialTheme.typography.labelMedium)
            Slider(visual.weight, { vm.updateVisual(visual.copy(weight = it)) }, valueRange = .65f..0.9f, steps = 4)
            Text(tx("Декоративное кольцо", "Decorative ring"), style = MaterialTheme.typography.labelMedium)
            ChoiceRow(listOf(0, 1, 2), visual.decoration, { when (it) { 0 -> vm.tr("Нет", "Off"); 1 -> vm.tr("Контур", "Outline"); else -> vm.tr("Детали", "Detailed") } }) { vm.updateVisual(visual.copy(decoration = it)) }
            Text(tx("Разрешение экспорта", "Export resolution"), style = MaterialTheme.typography.labelMedium)
            ChoiceRow(listOf(1024, 1536, 2048, 3072), visual.resolution, { "$it px" }) { vm.updateVisual(visual.copy(resolution = it)) }
            Text(tx("Палитры и диапазон толщины ограничены, чтобы сохранить контраст и промежутки между элементами.", "Palettes and weight are constrained to preserve contrast and spacing."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
        }
        Panel {
            SectionLabel(tx("Содержимое и защита", "Content & security"), Icons.Outlined.Shield)
            Text(tx("Сжатие перед шифрованием", "Compression before encryption"), style = MaterialTheme.typography.labelMedium)
            ChoiceRow(Compression.entries, prefs.compression, { when (it) { Compression.NONE -> vm.tr("Нет", "Off"); Compression.BALANCED -> vm.tr("Обычное", "Balanced"); Compression.MAXIMUM -> vm.tr("Максимум", "Maximum") } }) { vm.updatePreferences(prefs.copy(compression = it)) }
            Text(tx("Усиление пароля · Argon2id", "Password hardening · Argon2id"), style = MaterialTheme.typography.labelMedium)
            ChoiceRow(Protection.entries, prefs.protection, { "${it.memoryKiB / 1024} MB · ${it.iterations}×" }) { vm.updatePreferences(prefs.copy(protection = it)) }
            Text(tx("Больше памяти и проходов повышают стоимость перебора пароля и время открытия.", "More memory and iterations increase the cost of password guessing and unlocking time."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            SwitchRow(tx("Подпись автора", "Author signature"), tx("Ed25519 · ключ хранится под защитой Android Keystore", "Ed25519 · key protected by Android Keystore"), prefs.sign) { vm.updatePreferences(prefs.copy(sign = it)) }
            OutlinedButton(vm::loadFingerprint, Modifier.fillMaxWidth()) { Icon(Icons.Outlined.Fingerprint, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text(tx("Отпечаток моего ключа", "My key fingerprint")) }
            vm.fingerprint?.let { fingerprint -> androidx.compose.foundation.text.selection.SelectionContainer { Text(fingerprint, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.secondary) } }
            Text(tx("Новые коды содержат только текст и занимают одно изображение. Вложения отключены.", "New symbols contain text only and always occupy one image. Attachments are disabled."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
        }
        Panel {
            SectionLabel(tx("Камера и сканер", "Camera & scanner"), Icons.Outlined.CameraAlt)
            SwitchRow(tx("Автоматическая фиксация", "Automatic capture"), tx("Фокус, проверка резкости и стабильности, затем фотоснимок", "Focus, measured sharpness and stability, then still capture"), prefs.autoScan) { vm.updatePreferences(prefs.copy(autoScan = it)) }
            SwitchRow(tx("Фронтальная камера", "Front camera"), tx("Использовать переднюю камеру вместо основной", "Use the front camera instead of the rear camera"), prefs.frontCamera) { vm.updatePreferences(prefs.copy(frontCamera = it)) }
            Text(tx("Разрешение анализа", "Analysis resolution"), style = MaterialTheme.typography.labelMedium)
            ChoiceRow(listOf(960, 1280, 1920), prefs.cameraSize, { "$it px" }) { vm.updatePreferences(prefs.copy(cameraSize = it)) }
            Text(tx("Интервал анализа", "Analysis interval"), style = MaterialTheme.typography.labelMedium)
            ChoiceRow(listOf(250, 350, 700), prefs.interval, { when (it) { 250 -> vm.tr("Быстро", "Fast"); 350 -> vm.tr("Баланс", "Balanced"); else -> vm.tr("Экономно", "Efficient") } }) { vm.updatePreferences(prefs.copy(interval = it)) }
            Text(tx("Сканер выбирает резкие стабильные кадры. Если фотоснимок не прочитан, пробует лучший кадр и совмещённую серию.", "The scanner selects sharp stable frames. If the still image cannot be read, it tries the best frame and an aligned burst."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(tx("Компенсация экспозиции: ${prefs.exposure}", "Exposure compensation: ${prefs.exposure}"), style = MaterialTheme.typography.labelMedium)
            Slider(prefs.exposure.toFloat(), { vm.updatePreferences(prefs.copy(exposure = it.toInt())) }, valueRange = -3f..3f, steps = 5)
            SwitchRow(tx("Вибрация при считывании", "Scan haptics"), tx("Короткое подтверждение принятой страницы", "Brief feedback for each accepted page"), prefs.haptics) { vm.updatePreferences(prefs.copy(haptics = it)) }
            if (dev.sigil.android.BuildConfig.DEBUG) SwitchRow(tx("Диагностика сканера", "Scanner diagnostics"), tx("Время анализа и количество найденных ориентиров", "Analysis timing and detected anchor count"), prefs.diagnostics) { vm.updatePreferences(prefs.copy(diagnostics = it)) }
        }
        Panel {
            SectionLabel(tx("Профили", "Profiles"), Icons.Outlined.Bookmarks)
            Text(tx("Сохраните текущие настройки и переключайтесь между сценариями.", "Save these settings and switch between workflows."), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            vm.profiles.forEach { name -> Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton({ vm.loadProfile(name) }, Modifier.weight(1f)) { Text(name, Modifier.fillMaxWidth()) }
                IconButton({ vm.deleteProfile(name) }) { Icon(Icons.Outlined.DeleteOutline, tx("Удалить профиль", "Delete profile"), Modifier.size(18.dp)) }
            } }
            OutlinedButton({ profileName = ""; profileDialog = true }, Modifier.fillMaxWidth()) { Icon(Icons.Outlined.Add, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text(tx("Сохранить профиль", "Save profile")) }
        }
        Panel {
            SigilMark(Modifier.size(28.dp))
            Text("SIGIL ${dev.sigil.android.BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.titleMedium)
            Text(tx("Собственные визуальные коды. Без аккаунта, сети и облачного хранения.\n\nКлавиатура: Ctrl+1…5 — разделы; Ctrl+O — импорт; Ctrl+Enter — сохранить код.\n\nОптический формат v1 · Контейнер v1\nOpenCV 4.13 · Reed–Solomon · AES-256-GCM · Argon2id · Ed25519", "Custom visual symbols. No account, network, or cloud storage.\n\nKeyboard: Ctrl+1…5 — navigation; Ctrl+O — import; Ctrl+Enter — save symbol.\n\nOptical format v1 · Envelope v1\nOpenCV 4.13 · Reed–Solomon · AES-256-GCM · Argon2id · Ed25519"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    if (profileDialog) AlertDialog(onDismissRequest = { profileDialog = false }, title = { Text(tx("Новый профиль", "New profile")) }, text = {
        OutlinedTextField(profileName, { profileName = it.take(32) }, label = { Text(tx("Название", "Name")) }, singleLine = true)
    }, confirmButton = { TextButton({ vm.saveProfile(profileName); profileDialog = false }, enabled = profileName.isNotBlank()) { Text(tx("Сохранить", "Save")) } }, dismissButton = { TextButton({ profileDialog = false }) { Text(tx("Отмена", "Cancel")) } })
}

package dev.sigil.android.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.sigil.android.SigilViewModel
import dev.sigil.android.core.*
import dev.sigil.android.data.LibraryEntry
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable fun CreateScreen(vm: SigilViewModel, onExport: () -> Unit, onShare: () -> Unit) {
    val styleScroll = rememberScrollState()
    val density = LocalDensity.current
    LaunchedEffect(vm.preferences.visual.style) { styleScroll.animateScrollTo(with(density) { (VisualStyle.entries.indexOf(vm.preferences.visual.style) * 118).dp.roundToPx() }) }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(20.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
            Text(tx("Смысл,\nставший знаком.", "Meaning,\nmade visible."), style = MaterialTheme.typography.displaySmall, modifier = Modifier.weight(1f))
            Text("01 / CREATE", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(bottom = 6.dp))
        }
        CodeHero(vm.preview, vm.createPage, vm.previewBusy, vm.previewError) { vm.changePage(true, it) }
        Text(tx("Форматы · ${VisualStyle.entries.size}   →", "Formats · ${VisualStyle.entries.size}   →"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(Modifier.fillMaxWidth().horizontalScroll(styleScroll), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            VisualStyle.entries.forEachIndexed { index, style ->
                val active = vm.preferences.visual.style == style
                Surface(Modifier.width(110.dp).clickable { vm.updateVisual(vm.preferences.visual.copy(style = style)) }.testTag("style-${style.name}"),
                    shape = RoundedCornerShape(16.dp), color = if (active) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, if (active) MaterialTheme.colorScheme.primary.copy(alpha = .6f) else MaterialTheme.colorScheme.outlineVariant)) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Icon(styleIcon(style), null, Modifier.size(19.dp), tint = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                            Text("0${index + 1}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Text(style.name, style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }
        vm.preview?.let { generated ->
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                Metric("${vm.draft.byteCount} / 320 B", tx("текст", "text"))
                Metric(readableSize(generated.plan.envelope.size), tx("контейнер", "container"))
                Metric("${generated.plan.count}", tx("изображений", "images"))
            }
        }
        Text(tx("Только текст · осталось ${320 - vm.draft.byteCount} байт UTF-8 · всегда одно изображение", "Text only · ${320 - vm.draft.byteCount} UTF-8 bytes remaining · always one image"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
        Column {
            SectionLabel(tx("Открытая часть", "Public layer"), Icons.Outlined.Public, tx("ВИДНО ВСЕМ", "VISIBLE TO ALL"))
            OutlinedTextField(vm.draft.author, { vm.updateDraft(vm.draft.copy(author = it)) }, Modifier.fillMaxWidth().testTag("author-input"),
                label = { Text(tx("Тег автора", "Author tag")) }, placeholder = { Text("@yourname") }, singleLine = true, shape = RoundedCornerShape(16.dp), supportingText = { Text("${TextBudget.bytes(vm.draft.author)} / 48 B") })
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(vm.draft.message, { vm.updateDraft(vm.draft.copy(message = it)) }, Modifier.fillMaxWidth().testTag("public-input"),
                label = { Text(tx("Публичное сообщение", "Public message")) }, placeholder = { Text(tx("Что прочтёт каждый", "What everyone can read")) },
                minLines = 2, maxLines = 5, shape = RoundedCornerShape(16.dp))
        }
        Panel {
            SectionLabel(tx("Защищённая часть", "Protected layer"), Icons.Outlined.Lock, "AES-256")
            Text(tx("Откроется только с паролем. Можно оставить пустой.", "A password is required to open this layer. It is optional."), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
            OutlinedTextField(vm.draft.secret, { vm.updateDraft(vm.draft.copy(secret = it)) }, Modifier.fillMaxWidth().testTag("secret-input"),
                label = { Text(tx("Секретный текст", "Private text")) }, minLines = 3, maxLines = 7, shape = RoundedCornerShape(14.dp))
            PasswordField(vm.draft.password, { vm.updateDraft(vm.draft.copy(password = it)) }, tx("Пароль · от 8 символов", "Password · 8+ characters"))
            var metadataExpanded by remember { mutableStateOf(false) }
            TextButton({ metadataExpanded = !metadataExpanded }) { Text(tx("Дополнительные метаданные", "Additional metadata")); Icon(if (metadataExpanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null) }
            if (metadataExpanded) OutlinedTextField(vm.draft.note, { vm.updateDraft(vm.draft.copy(note = it)) }, Modifier.fillMaxWidth(), label = { Text(tx("Закрытая заметка", "Private note")) }, maxLines = 4, shape = RoundedCornerShape(14.dp))
        }
        vm.previewError?.let { Text(errorDescription(it), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error) }
        val ready = vm.preview != null && !vm.previewBusy && vm.previewError == null && !vm.draft.empty
        Button(vm::saveDraft, Modifier.fillMaxWidth().testTag("create-save"), enabled = ready, shape = RoundedCornerShape(17.dp), contentPadding = PaddingValues(19.dp)) {
            Text(tx("Сохранить сигил", "Save sigil"), Modifier.weight(1f)); Icon(Icons.Outlined.ArrowForward, null, Modifier.size(20.dp))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton(onExport, Modifier.weight(1f), enabled = ready, shape = RoundedCornerShape(16.dp), contentPadding = PaddingValues(16.dp)) { Icon(Icons.Outlined.FileDownload, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text(tx("Экспорт и печать", "Export & print")) }
            FilledTonalButton(onShare, Modifier.weight(1f), enabled = ready, shape = RoundedCornerShape(16.dp), contentPadding = PaddingValues(16.dp)) { Icon(Icons.Outlined.Share, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text(tx("Поделиться", "Share")) }
        }
        vm.preview?.let { generated ->
            Panel {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Outlined.Shield, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.secondary)
                    Text(tx("Детали кода", "Symbol details"), style = MaterialTheme.typography.titleMedium)
                }
                Text(tx("Полезная ёмкость страницы: ${generated.plan.capacity} Б\nКриптографические расходы: ${generated.cryptoOverhead} Б\nКоррекция: до ${generated.plan.options.correction.parity / 2} повреждённых байтов на блок\nФормат SIGIL Optical v1 / Envelope v1", "Page payload capacity: ${generated.plan.capacity} B\nCryptographic overhead: ${generated.cryptoOverhead} B\nCorrection: up to ${generated.plan.options.correction.parity / 2} damaged bytes per block\nSIGIL Optical v1 / Envelope v1"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (generated.plan.count > 10) Text(tx("Большие файлы требуют много изображений. Для прямой передачи удобнее формат .sigil.", "Large files require many images. Use .sigil for direct transfer."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
            }
        }
    }
}

@Composable fun PasswordField(value: String, onChange: (String) -> Unit, label: String) {
    var visible by remember { mutableStateOf(false) }
    OutlinedTextField(value, onChange, Modifier.fillMaxWidth().testTag("password-input"), label = { Text(label) }, singleLine = true, shape = RoundedCornerShape(14.dp),
        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        trailingIcon = { IconButton({ visible = !visible }) { Icon(if (visible) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility, tx("Показать или скрыть пароль", "Show or hide password")) } })
}

@Composable fun DecodeScreen(vm: SigilViewModel, onImport: () -> Unit, onExport: () -> Unit, onShare: () -> Unit, onSaveAttachment: (Attachment) -> Unit) {
    val selected = vm.selected
    Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
        Text(tx("За знаком —\nваша история.", "Behind the symbol,\nyour story."), style = MaterialTheme.typography.displaySmall)
        if (selected == null) {
            EmptyState(Icons.Outlined.LockOpen, tx("Пока нет кода", "No symbol yet"), tx("Считайте знак камерой, загрузите изображение или откройте код из библиотеки.", "Scan a symbol, import an image, or open an item from your library."), tx("Открыть файл", "Open file"), onImport)
            OutlinedButton({ vm.changeTab(1) }, Modifier.fillMaxWidth()) { Icon(Icons.Outlined.CameraAlt, null); Spacer(Modifier.width(8.dp)); Text(tx("Перейти к камере", "Open camera")) }
        } else {
            CodeHero(selected, vm.selectedPage) { vm.changePage(false, it) }
            Panel {
                SectionLabel(tx("Публичное сообщение", "Public message"), Icons.Outlined.Public)
                if (selected.info.author.isNotBlank()) Text(selected.info.author, color = MaterialTheme.colorScheme.secondary, style = MaterialTheme.typography.titleMedium)
                SelectionContainer { Text(selected.info.message.ifEmpty { tx("Без открытого сообщения", "No public message") }, style = MaterialTheme.typography.bodyLarge) }
                Text(SimpleDateFormat("dd MMM yyyy · HH:mm", Locale.getDefault()).format(Date(selected.info.created)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                selected.info.fingerprint?.let { fingerprint ->
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Outlined.VerifiedUser, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.secondary)
                        Text(tx("Подпись Ed25519 верна", "Ed25519 signature verified"), style = MaterialTheme.typography.bodyMedium)
                    }
                    SelectionContainer { Text(fingerprint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary) }
                    Text(tx("Подпись подтверждает ключ, а не личность. Сравните отпечаток с автором по доверенному каналу.", "The signature identifies a key, not a person. Compare this fingerprint with the author through a trusted channel."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (selected.info.encrypted) Panel {
                SectionLabel(if (vm.unlocked == null) tx("Защищённое содержимое", "Protected content") else tx("Содержимое расшифровано", "Content decrypted"), if (vm.unlocked == null) Icons.Outlined.Lock else Icons.Outlined.LockOpen)
                if (vm.unlocked == null) {
                    Text("AES-256-GCM · Argon2id · ${selected.info.protection.memoryKiB / 1024} MB", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    PasswordField(vm.unlockPassword, { vm.unlockPassword = it }, tx("Пароль", "Password"))
                    Button(vm::decrypt, Modifier.fillMaxWidth().testTag("decrypt-button"), enabled = vm.unlockPassword.isNotEmpty(), contentPadding = PaddingValues(15.dp)) { Icon(Icons.Outlined.Key, null, Modifier.size(18.dp)); Spacer(Modifier.width(9.dp)); Text(tx("Расшифровать", "Decrypt")) }
                } else {
                    val content = vm.unlocked!!
                    if (content.text.isNotEmpty()) SelectionContainer { Text(content.text, style = MaterialTheme.typography.bodyLarge) }
                    if (content.metadata.isNotEmpty()) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        Text(tx("Метаданные", "Metadata"), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        content.metadata.forEach { (key, value) -> SelectionContainer { Text("$key: $value", style = MaterialTheme.typography.bodyMedium) } }
                    }
                    content.files.forEach { file ->
                        OutlinedButton({ onSaveAttachment(file) }, Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp)) {
                            Icon(Icons.Outlined.FileDownload, null, Modifier.size(18.dp)); Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f).padding(vertical = 5.dp)) {
                                Text(file.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(readableSize(file.bytes.size), style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                    TextButton(vm::lock) { Icon(Icons.Outlined.Lock, null, Modifier.size(16.dp)); Spacer(Modifier.width(8.dp)); Text(tx("Закрыть содержимое", "Lock content")) }
                }
            } else StatusPill(tx("ТОЛЬКО ОТКРЫТЫЕ ДАННЫЕ", "PUBLIC DATA ONLY"), Icons.Outlined.Public)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(onExport, Modifier.weight(1f), contentPadding = PaddingValues(16.dp)) { Icon(Icons.Outlined.FileDownload, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text(tx("Экспорт", "Export")) }
                FilledTonalButton(onShare, Modifier.weight(1f), contentPadding = PaddingValues(16.dp)) { Icon(Icons.Outlined.Share, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text(tx("Поделиться", "Share")) }
            }
        }
    }
}

@Composable fun LibraryScreen(vm: SigilViewModel, onImport: () -> Unit) {
    var query by remember { mutableStateOf("") }
    var deleting by remember { mutableStateOf<LibraryEntry?>(null) }
    Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
        Row(verticalAlignment = Alignment.Bottom) {
            Column(Modifier.weight(1f)) {
                Text(tx("Личная коллекция.", "Your collection."), style = MaterialTheme.typography.headlineLarge)
                Text(tx("${vm.library.size} кодов · только на устройстве", "${vm.library.size} symbols · only on this device"), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            FilledTonalIconButton(onImport) { Icon(Icons.Outlined.Add, tx("Импортировать", "Import")) }
        }
        if (vm.sessions.isNotEmpty()) Panel {
            SectionLabel(tx("Незавершённые последовательности", "Incomplete sequences"), Icons.Outlined.Layers)
            vm.sessions.forEach { item ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("${item.id.take(8).uppercase()} · ${item.received}/${item.count}", style = MaterialTheme.typography.bodyMedium)
                        LinearProgressIndicator(progress = { item.received.toFloat() / item.count }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
                    }
                    IconButton({ vm.clearSession(item.id) }) { Icon(Icons.Outlined.Close, tx("Удалить последовательность", "Discard sequence"), Modifier.size(18.dp)) }
                }
            }
        }
        if (vm.library.isEmpty()) EmptyState(Icons.Outlined.CollectionsBookmark, tx("Здесь будут ваши знаки", "A place for your symbols"), tx("Сохранённые и распознанные коды останутся здесь. Закрытое содержимое хранится зашифрованным.", "Saved and scanned symbols appear here. Private content stays encrypted."), tx("Создать первый сигил", "Create your first sigil"), { vm.changeTab(0) })
        else {
            OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), placeholder = { Text(tx("Поиск по автору и сообщению", "Search author and message")) }, leadingIcon = { Icon(Icons.Outlined.Search, null) }, singleLine = true, shape = RoundedCornerShape(16.dp))
            val entries = vm.library.filter { it.info.author.contains(query, true) || it.info.message.contains(query, true) }
            if (entries.isEmpty()) Text(tx("Ничего не найдено", "Nothing found"), color = MaterialTheme.colorScheme.onSurfaceVariant)
            entries.forEach { entry ->
                Surface(Modifier.fillMaxWidth().clickable { vm.select(entry) }, color = MaterialTheme.colorScheme.surface, shape = RoundedCornerShape(22.dp), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
                    Row(Modifier.padding(17.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
                            Icon(styleIcon(entry.visual.style), null, Modifier.padding(15.dp).size(24.dp), tint = MaterialTheme.colorScheme.secondary)
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Text(entry.info.message.ifBlank { entry.info.author.ifBlank { tx("Защищённый сигил", "Protected sigil") } }, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                            Text("${entry.visual.style} · ${readableSize(entry.info.totalSize)} · ${SimpleDateFormat("dd.MM", Locale.ROOT).format(Date(entry.saved))}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            if (entry.info.author.isNotBlank()) Text(entry.info.author, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.secondary)
                        }
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(if (entry.info.encrypted) Icons.Outlined.Lock else Icons.Outlined.Public, null, Modifier.size(15.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            IconButton({ deleting = entry }, Modifier.size(36.dp)) { Icon(Icons.Outlined.DeleteOutline, tx("Удалить код", "Delete symbol"), Modifier.size(17.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant) }
                        }
                    }
                }
            }
        }
        Text(tx("Пароли и расшифрованное содержимое в библиотеку не записываются.", "Passwords and decrypted content are never stored in the library."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    deleting?.let { entry -> AlertDialog(onDismissRequest = { deleting = null }, title = { Text(tx("Удалить сигил?", "Delete this sigil?")) }, text = { Text(tx("Локальная запись будет удалена. Экспортированные копии сохранятся.", "This local item will be deleted. Exported copies will remain.")) }, confirmButton = { TextButton({ vm.delete(entry); deleting = null }) { Text(tx("Удалить", "Delete"), color = MaterialTheme.colorScheme.error) } }, dismissButton = { TextButton({ deleting = null }) { Text(tx("Отмена", "Cancel")) } }) }
}

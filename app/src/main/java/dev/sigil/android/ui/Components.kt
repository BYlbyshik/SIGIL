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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.sigil.android.Generated
import dev.sigil.android.core.*
import kotlin.math.*

fun styleIcon(style: VisualStyle): ImageVector = when (style) {
    VisualStyle.ASTER -> Icons.Outlined.AutoAwesome
    VisualStyle.PRISM -> Icons.Outlined.Diamond
    VisualStyle.FLOW -> Icons.Outlined.Waves
    VisualStyle.MAZE -> Icons.Outlined.Route
    VisualStyle.WEAVE -> Icons.Outlined.Texture
}

@Composable fun SigilMark(modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.primary) {
    Canvas(modifier) {
        val center = Offset(size.width / 2, size.height / 2)
        for (r in listOf(0.44f, 0.26f)) {
            val path = Path()
            repeat(6) { i ->
                val angle = (i * 60 - 90) * PI / 180
                val p = center + Offset(cos(angle).toFloat() * size.width * r, sin(angle).toFloat() * size.height * r)
                if (i == 0) path.moveTo(p.x, p.y) else path.lineTo(p.x, p.y)
            }
            path.close(); drawPath(path, color, style = Stroke(size.width * 0.052f))
        }
        repeat(3) { i ->
            val a = (i * 120 - 90) * PI / 180
            drawLine(color, center + Offset(cos(a).toFloat() * size.width * .44f, sin(a).toFloat() * size.height * .44f), center + Offset(cos(a).toFloat() * size.width * .10f, sin(a).toFloat() * size.height * .10f), size.width * .052f)
        }
    }
}
@Composable fun SectionLabel(title: String, icon: ImageVector? = null, trailing: String? = null) {
    Row(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        icon?.let { Icon(it, null, Modifier.size(17.dp), tint = MaterialTheme.colorScheme.secondary); Spacer(Modifier.width(9.dp)) }
        Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
        trailing?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}
@Composable fun Panel(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Surface(modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
    }
}
@Composable fun StatusPill(text: String, icon: ImageVector? = null, modifier: Modifier = Modifier) {
    Surface(modifier, shape = CircleShape, color = MaterialTheme.colorScheme.primaryContainer) {
        Row(Modifier.padding(horizontal = 11.dp, vertical = 7.dp), horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
            icon?.let { Icon(it, null, Modifier.size(12.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer) }
            Text(text, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onPrimaryContainer, letterSpacing = .4.sp)
        }
    }
}
@Composable fun CodeHero(value: Generated?, page: Int, busy: Boolean = false, error: ErrorKind? = null, onPage: (Int) -> Unit) {
    Surface(shape = RoundedCornerShape(28.dp), color = Color(0xFF152E33), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(17.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(value?.plan?.options?.style?.name ?: "SIGIL", color = Mint, style = MaterialTheme.typography.labelSmall, letterSpacing = 2.sp)
                Text(if (value?.info?.encrypted == true) tx("ЗАЩИЩЁН", "ENCRYPTED") else tx("ОТКРЫТЫЙ", "PUBLIC"), color = Color(0xFF9FBDBB), style = MaterialTheme.typography.labelSmall)
            }
            Box(Modifier.fillMaxWidth().aspectRatio(1.12f).padding(12.dp), contentAlignment = Alignment.Center) {
                Canvas(Modifier.fillMaxSize()) {
                    drawCircle(Mint.copy(alpha = .10f), size.minDimension * .49f, style = Stroke(1f))
                    for (i in 0..3) {
                        val x = if (i % 2 == 0) 8f else size.width - 8f
                        val y = if (i < 2) 8f else size.height - 8f
                        drawLine(Mint.copy(alpha = .5f), Offset(x - 5, y), Offset(x + 5, y), 1f)
                        drawLine(Mint.copy(alpha = .5f), Offset(x, y - 5), Offset(x, y + 5), 1f)
                    }
                }
                if (value != null) Image(value.bitmap.asImageBitmap(), tx("Визуальный код SIGIL", "SIGIL visual code"), Modifier.fillMaxHeight().aspectRatio(1f).clip(CircleShape))
                else CircularProgressIndicator(Modifier.size(28.dp), color = Mint, strokeWidth = 2.dp)
                if (busy || error != null) Surface(shape = RoundedCornerShape(14.dp), color = Ink.copy(alpha = .92f)) {
                    Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (busy) CircularProgressIndicator(Modifier.size(16.dp), color = Mint, strokeWidth = 2.dp)
                        else Icon(Icons.Outlined.Lock, null, Modifier.size(16.dp), tint = Mint)
                        Text(if (busy) tx("Обновление", "Updating") else tx("Проверьте поля ниже", "Check the fields below"), color = Color.White, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Text("${value?.plan?.grid ?: "—"} · ${value?.plan?.options?.correction?.parity ?: 48} ECC", style = MaterialTheme.typography.labelSmall, color = Color(0xFF9FBDBB))
                if (value != null && value.plan.count > 1) Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton({ onPage(-1) }, enabled = page > 0, modifier = Modifier.size(30.dp)) { Icon(Icons.Outlined.ChevronLeft, tx("Предыдущая", "Previous"), tint = Mint) }
                    Text("${page + 1} / ${value.plan.count}", color = Color.White, style = MaterialTheme.typography.labelMedium)
                    IconButton({ onPage(1) }, enabled = page + 1 < value.plan.count, modifier = Modifier.size(30.dp)) { Icon(Icons.Outlined.ChevronRight, tx("Следующая", "Next"), tint = Mint) }
                } else Text("01 / 01", color = Color.White, style = MaterialTheme.typography.labelMedium)
                Icon(if (value?.info?.publicKey != null) Icons.Outlined.VerifiedUser else Icons.Outlined.BlurOn, null, Modifier.size(16.dp), tint = Mint)
            }
        }
    }
}
@Composable fun Metric(value: String, label: String, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(value, style = MaterialTheme.typography.titleMedium)
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
@Composable fun EmptyState(icon: ImageVector, title: String, description: String, action: String? = null, onAction: () -> Unit = {}) {
    Column(Modifier.fillMaxWidth().padding(vertical = 54.dp, horizontal = 16.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Surface(shape = CircleShape, color = MaterialTheme.colorScheme.surfaceVariant) { Icon(icon, null, Modifier.padding(22.dp).size(32.dp), tint = MaterialTheme.colorScheme.secondary) }
        Text(title, style = MaterialTheme.typography.headlineSmall)
        Text(description, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        action?.let { FilledTonalButton(onClick = onAction) { Text(it) } }
    }
}
@Composable fun SwitchRow(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked, onChange)
    }
}
@Composable fun <T> ChoiceRow(values: List<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        values.forEach { value -> FilterChip(selected == value, { onSelect(value) }, label = { Text(label(value), maxLines = 1) }) }
    }
}
@Composable fun errorDescription(error: ErrorKind): String = when (error) {
    ErrorKind.INVALID -> tx("Заполните сообщение или добавьте защищённые данные.", "Enter a message or add protected content.")
    ErrorKind.PASSWORD -> tx("Нужен пароль от 8 символов. При расшифровке это сообщение также означает неверный пароль или изменение защищённых данных.", "Use a password of at least 8 characters. During decryption this also means an incorrect password or modified protected data.")
    ErrorKind.VERSION -> tx("Эта версия формата пока не поддерживается.", "This format version is not supported.")
    ErrorKind.LIMIT -> tx("Лимит нового кода — 320 байт UTF-8 текста, включая открытые и закрытые поля. Файлы не добавляются. Все данные должны помещаться в одно изображение.", "New symbols are limited to 320 UTF-8 bytes across public and private text. Attachments are disabled. All data must fit one image.")
    ErrorKind.INCOMPLETE -> tx("Нужны остальные страницы этой последовательности.", "The remaining pages of this sequence are required.")
    ErrorKind.CONFLICT -> tx("Страницы не принадлежат одной совместимой последовательности.", "The pages do not belong to one compatible sequence.")
    ErrorKind.IMAGE -> tx("SIGIL не найден. Покажите код целиком, увеличьте его размер и избегайте бликов. Для загрузки подходят PNG, JPEG, WebP и PDF.", "No SIGIL found. Show the entire symbol, move closer, and avoid glare. Import PNG, JPEG, WebP, or PDF.")
    ErrorKind.STORAGE -> tx("Не удалось прочитать или сохранить файл. Проверьте свободное место и доступ. Библиотека рассчитана на 200 записей / 128 МБ.", "Cannot read or save the file. Check storage and access. Library limit: 200 items / 128 MB.")
    ErrorKind.CAMERA -> tx("Камера недоступна. Разрешите доступ в настройках Android либо загрузите изображение.", "Camera unavailable. Allow camera access in Android settings or import an image.")
    ErrorKind.CORRUPT -> tx("Данные повреждены, подпись недействительна или формат файла неверен. Успешное восстановление не подтверждено.", "Corrupted data, invalid signature, or invalid file format. Successful recovery could not be confirmed.")
}

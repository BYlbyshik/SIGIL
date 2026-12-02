package dev.sigil.android.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.sigil.android.core.*

@Composable fun CaptureProgress(status: CaptureStatus) {
    val progress by animateFloatAsState(status.progress, tween(360), label = "capture-progress")
    val title = when (status.stage) {
        CaptureStage.SEARCH -> tx("Ищем ваш знак", "Looking for your symbol")
        CaptureStage.ALIGN -> tx("Поднесите камеру ближе", "Move closer to the symbol")
        CaptureStage.FOCUS -> tx("Наводим фокус", "Focusing on the symbol")
        CaptureStage.STEADY -> tx("Фиксируем резкий кадр", "Locking a sharp frame")
        CaptureStage.CAPTURE -> tx("Делаем снимок", "Taking a photograph")
        CaptureStage.DECODE -> tx("Считываем узор", "Reading the pattern")
        CaptureStage.VERIFY -> tx("Проверяем целостность", "Verifying integrity")
        CaptureStage.COMPLETE -> tx("Код восстановлен", "Symbol recovered")
        CaptureStage.RETRY -> tx("Попробуем ещё раз", "Let's try again")
    }
    Panel {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(13.dp)) {
            Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primaryContainer) {
                Icon(when (status.stage) { CaptureStage.COMPLETE -> Icons.Outlined.Check; CaptureStage.CAPTURE -> Icons.Outlined.CameraAlt; CaptureStage.DECODE, CaptureStage.VERIFY -> Icons.Outlined.Shield; else -> Icons.Outlined.CenterFocusStrong }, null, Modifier.padding(12.dp).size(21.dp), tint = MaterialTheme.colorScheme.primary)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(when (status.stage) {
                    CaptureStage.SEARCH, CaptureStage.ALIGN -> tx("Все четыре ориентира должны быть видны", "Keep all four anchors visible")
                    CaptureStage.FOCUS, CaptureStage.STEADY -> tx("Держите телефон неподвижно", "Hold your phone steady")
                    CaptureStage.CAPTURE, CaptureStage.DECODE, CaptureStage.VERIFY -> tx("Обработка снимка на устройстве", "Processing the still image locally")
                    CaptureStage.COMPLETE -> tx("Открываем содержимое", "Opening the recovered content")
                    CaptureStage.RETRY -> tx("Увеличьте знак и избегайте бликов", "Move closer and avoid reflections")
                }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth().height(4.dp), trackColor = MaterialTheme.colorScheme.surfaceVariant)
        val labels = listOf(tx("Поиск", "Find"), tx("Фокус", "Focus"), tx("Снимок", "Photo"), tx("Данные", "Data"), tx("Готово", "Done"))
        val step = when (status.stage) { CaptureStage.SEARCH, CaptureStage.ALIGN, CaptureStage.RETRY -> 0; CaptureStage.FOCUS, CaptureStage.STEADY -> 1; CaptureStage.CAPTURE -> 2; CaptureStage.DECODE, CaptureStage.VERIFY -> 3; CaptureStage.COMPLETE -> 4 }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            labels.forEachIndexed { index, label -> Text(label, style = MaterialTheme.typography.labelSmall, color = if (index <= step) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .5f)) }
        }
        if (status.stage == CaptureStage.FOCUS || status.stage == CaptureStage.STEADY) Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(tx("Резкость кадра", "Frame sharpness"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                LinearProgressIndicator(progress = { status.sharpness }, modifier = Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.secondary)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(tx("Стабильность", "Stability"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                LinearProgressIndicator(progress = { status.stability }, modifier = Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.secondary)
            }
        }
    }
}

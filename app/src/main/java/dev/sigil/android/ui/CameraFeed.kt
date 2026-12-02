package dev.sigil.android.ui

import android.Manifest
import android.content.pm.PackageManager
import android.view.MotionEvent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.*
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.sigil.android.SigilViewModel
import dev.sigil.android.core.ErrorKind
import dev.sigil.android.core.CaptureStage
import dev.sigil.android.core.CaptureStatus
import dev.sigil.android.visual.CameraController
import dev.sigil.android.visual.OpticalScanner
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

@Composable fun CameraPanel(vm: SigilViewModel, onImport: () -> Unit) {
    val context = LocalContext.current
    var allowed by remember { mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed = it }
    var torch by remember { mutableStateOf(false) }
    var shot by remember { mutableIntStateOf(0) }
    var hasFlash by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { vm.updateCapture(CaptureStatus()) }
    Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Column {
                Text(tx("Найдите знак.", "Find the symbol."), style = MaterialTheme.typography.headlineLarge)
                Text(tx("Наведите камеру на SIGIL", "Point your camera at a SIGIL"), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
            }
            StatusPill(if (vm.preferences.autoScan) "AUTO" else "MANUAL", Icons.Outlined.CenterFocusWeak)
        }
        Box(Modifier.fillMaxWidth().aspectRatio(.88f).clip(RoundedCornerShape(28.dp)).background(Color(0xFF081014)), contentAlignment = Alignment.Center) {
            if (allowed && vm.visionReady) {
                LivePreview(vm, torch, shot) { hasFlash = it }
                Canvas(Modifier.fillMaxSize().padding(34.dp)) {
                    val c = if (vm.scannerStats.corners.isNotEmpty()) Acid else Color.White.copy(alpha = .65f)
                    val width = size.width; val height = size.height; val length = 28.dp.toPx()
                    for (i in 0..3) {
                        val x = if (i % 2 == 0) 0f else width
                        val y = if (i < 2) 0f else height
                        val sx = if (i % 2 == 0) 1 else -1; val sy = if (i < 2) 1 else -1
                        drawLine(c, Offset(x, y), Offset(x + length * sx, y), 2.dp.toPx())
                        drawLine(c, Offset(x, y), Offset(x, y + length * sy), 2.dp.toPx())
                    }
                    drawCircle(Color.White.copy(alpha = .3f), 4.dp.toPx(), center = center, style = Stroke(1.dp.toPx()))
                }
                Surface(Modifier.align(Alignment.BottomCenter).padding(20.dp), shape = RoundedCornerShape(20.dp), color = Ink.copy(alpha = .85f)) {
                    Row(Modifier.padding(horizontal = 14.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Outlined.FiberManualRecord, null, Modifier.size(7.dp), tint = Acid)
                        Text(if (vm.scannerStats.corners.isNotEmpty()) tx("Знак найден · проверка данных", "Symbol found · verifying data") else tx("Весь код должен быть в кадре", "Keep the entire code in frame"), color = Color.White, style = MaterialTheme.typography.bodySmall)
                    }
                }
            } else Column(Modifier.padding(26.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(18.dp)) {
                Icon(Icons.Outlined.CameraAlt, null, Modifier.size(46.dp), tint = Mint)
                Text(tx("Камера для ваших знаков", "A camera for your symbols"), style = MaterialTheme.typography.titleLarge, color = Color.White)
                Text(tx("Обработка происходит на устройстве. Кадры никуда не отправляются.", "All processing stays on this device. Frames are never uploaded."), color = Color(0xFFA4B5B8), style = MaterialTheme.typography.bodyMedium)
                Button({ permission.launch(Manifest.permission.CAMERA) }) { Text(tx("Разрешить камеру", "Allow camera")) }
                TextButton(onImport) { Text(tx("Загрузить изображение", "Import image"), color = Mint) }
            }
        }
        CaptureProgress(vm.captureStatus)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            FilledTonalIconButton({ torch = !torch }, enabled = allowed && hasFlash) { Icon(if (torch) Icons.Outlined.FlashOn else Icons.Outlined.FlashOff, tx("Фонарик", "Torch")) }
            Button({ shot++ }, Modifier.weight(1f), enabled = allowed && !vm.preferences.autoScan && vm.captureStatus.stage !in listOf(CaptureStage.CAPTURE, CaptureStage.DECODE, CaptureStage.VERIFY, CaptureStage.COMPLETE), contentPadding = PaddingValues(16.dp)) {
                Icon(Icons.Outlined.CenterFocusStrong, null, Modifier.size(18.dp)); Spacer(Modifier.width(9.dp)); Text(if (vm.preferences.autoScan) tx("Автофиксация включена", "Auto capture enabled") else tx("Сфокусировать и снять", "Focus & capture"))
            }
            FilledTonalIconButton({ vm.updatePreferences(vm.preferences.copy(frontCamera = !vm.preferences.frontCamera)) }, enabled = allowed) { Icon(Icons.Outlined.FlipCameraAndroid, tx("Сменить камеру", "Switch camera")) }
        }
        OutlinedButton(onImport, Modifier.fillMaxWidth(), contentPadding = PaddingValues(15.dp)) { Icon(Icons.Outlined.FolderOpen, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text(tx("Открыть изображение или файл", "Open image or file")) }
        vm.collection?.takeIf { it.count > 1 }?.let { collection ->
            Panel {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Icon(Icons.Outlined.Layers, null, tint = MaterialTheme.colorScheme.secondary)
                    Text(tx("Собрано ${collection.received} из ${collection.count}", "Collected ${collection.received} of ${collection.count}"), style = MaterialTheme.typography.titleMedium)
                }
                LinearProgressIndicator(progress = { collection.received.toFloat() / collection.count }, modifier = Modifier.fillMaxWidth())
                Text(tx("Можно сканировать страницы в любом порядке. Прогресс сохраняется.", "Scan pages in any order. Your progress is saved."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Panel {
            Text(tx("Чтобы прочитать с первого раза", "For a clean scan"), style = MaterialTheme.typography.titleMedium)
            Text(tx("Разместите знак целиком и держите телефон неподвижно. Камера наведёт фокус, выберет резкий стабильный кадр и сделает снимок. Плотным орнаментам нужен более крупный знак без бликов.", "Include the entire symbol and hold steady. The camera focuses, waits for a sharp stable frame, and takes a still photograph. Dense ornaments need a larger, glare-free symbol."), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (dev.sigil.android.BuildConfig.DEBUG && vm.preferences.diagnostics) Text("${vm.scannerStats.milliseconds} ms · ${vm.scannerStats.candidates} anchors · ECC ${vm.preferences.visual.correction.parity}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
        }
    }
}

@Composable private fun LivePreview(vm: SigilViewModel, torch: Boolean, shot: Int, flashAvailable: (Boolean) -> Unit) {
    val context = LocalContext.current; val lifecycle = LocalLifecycleOwner.current
    val preferences = vm.preferences
    val previewView = remember { PreviewView(context).apply { scaleType = PreviewView.ScaleType.FIT_CENTER; implementationMode = PreviewView.ImplementationMode.COMPATIBLE } }
    val latestFlashCallback by rememberUpdatedState(flashAvailable)
    val controller = remember(preferences.frontCamera, preferences.cameraSize, lifecycle) {
        CameraController(context, lifecycle, previewView, preferences, vm::updateCapture, vm::scanStats,
            { page, finished -> vm.acceptCamera(page, finished) }, { vm.error = ErrorKind.CAMERA }, { latestFlashCallback(it) })
    }
    var seenShot by remember(controller) { mutableIntStateOf(shot) }
    AndroidView({ previewView }, Modifier.fillMaxSize())
    SideEffect { controller.preferences = preferences; controller.paused = vm.working != null || vm.error != null }
    LaunchedEffect(controller, torch) { controller.setTorch(torch) }
    LaunchedEffect(controller, preferences.exposure) { controller.applyExposure() }
    LaunchedEffect(shot) { if (shot != seenShot) { seenShot = shot; controller.requestCapture() } }
    DisposableEffect(controller) {
        controller.bind()
        onDispose { controller.close() }
    }
}

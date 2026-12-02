package dev.sigil.android

import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import androidx.core.view.WindowCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.activity.viewModels
import dev.sigil.android.core.Attachment
import dev.sigil.android.data.*
import dev.sigil.android.ui.*

class MainActivity : ComponentActivity() {
    private val model: SigilViewModel by viewModels()
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState); enableEdgeToEdge()
        setContent {
            val vm = model
            SideEffect {
                val sensitive = vm.preferences.secureScreen || (vm.tab == 2 && vm.selected?.info?.encrypted == true) || (vm.tab == 0 && !vm.draft.content.isEmpty)
                if (sensitive) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE) else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                window.decorView.filterTouchesWhenObscured = true
                if (android.os.Build.VERSION.SDK_INT >= 31) window.setHideOverlayWindows(sensitive)
                WindowCompat.getInsetsController(window, window.decorView).isAppearanceLightStatusBars = vm.preferences.light
            }
            SigilTheme(vm.preferences.light, vm.preferences.language == "en") { Studio(vm) }
        }
    }
    override fun onStop() { model.lock(); super.onStop() }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable private fun Studio(vm: SigilViewModel) {
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }
    var help by remember { mutableStateOf(false) }
    var exportMenu by remember { mutableStateOf(false) }
    var exportCreate by remember { mutableStateOf(true) }
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { vm.importFiles(it) }
    val saver = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result -> vm.writeExport(if (result.resultCode == android.app.Activity.RESULT_OK) result.data?.data else null) }
    fun import() = importer.launch(arrayOf("image/*", "application/pdf"))
    fun save(spec: ExportSpec) {
        saver.launch(Intent(Intent.ACTION_CREATE_DOCUMENT).apply { addCategory(Intent.CATEGORY_OPENABLE); type = spec.mime; putExtra(Intent.EXTRA_TITLE, spec.filename) })
    }
    fun share(create: Boolean) {
        vm.share(create) { file ->
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
            context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                type = "image/png"; putExtra(Intent.EXTRA_STREAM, uri); addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                clipData = android.content.ClipData.newRawUri("SIGIL", uri)
            }, vm.tr("Поделиться изображением", "Share image")))
        }
    }
    LaunchedEffect(vm.notice) { vm.notice?.let { snackbar.showSnackbar(it); vm.notice = null } }
    LaunchedEffect(vm.tab) { snackbar.currentSnackbarData?.dismiss() }
    BackHandler(vm.working != null || vm.tab != 0) { if (vm.working != null) vm.cancel() else vm.changeTab(0) }
    val sections = listOf(tx("Создать", "Create"), tx("Сканер", "Scan"), tx("Открыть", "Unlock"), tx("Библиотека", "Library"), tx("Настройки", "Settings"))
    val icons = listOf(Icons.Outlined.AddCircleOutline, Icons.Outlined.CenterFocusWeak, Icons.Outlined.LockOpen, Icons.Outlined.CollectionsBookmark, Icons.Outlined.Tune)
    Box(Modifier.fillMaxSize().onPreviewKeyEvent { event ->
        if (event.type != KeyEventType.KeyDown || !event.isCtrlPressed) false else {
            when (event.key) {
                Key.One -> vm.changeTab(0); Key.Two -> vm.changeTab(1); Key.Three -> vm.changeTab(2); Key.Four -> vm.changeTab(3); Key.Five -> vm.changeTab(4)
                Key.O -> import(); Key.Enter -> if (vm.tab == 0) vm.saveDraft()
                else -> return@onPreviewKeyEvent false
            }; true
        }
    }) {
        Scaffold(containerColor = MaterialTheme.colorScheme.background, snackbarHost = { SnackbarHost(snackbar) },
            topBar = {
                Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.background).statusBarsPadding().padding(horizontal = 23.dp, vertical = 13.dp), verticalAlignment = Alignment.CenterVertically) {
                    SigilMark(Modifier.size(30.dp)); Spacer(Modifier.width(10.dp))
                    Text("SIGIL", fontSize = 20.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 4.sp, modifier = Modifier.weight(1f))
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        Icon(Icons.Outlined.FiberManualRecord, null, Modifier.size(5.dp), tint = MaterialTheme.colorScheme.secondary)
                        Text(tx("БЕЗ СЕТИ", "OFFLINE"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Spacer(Modifier.width(6.dp)); IconButton({ help = true }, Modifier.size(32.dp)) { Icon(Icons.Outlined.HelpOutline, tx("Как это работает", "How it works"), Modifier.size(19.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
            }, bottomBar = {
                NavigationBar(containerColor = MaterialTheme.colorScheme.background, tonalElevation = 0.dp) {
                    sections.forEachIndexed { index, label -> NavigationBarItem(vm.tab == index, { vm.changeTab(index) }, modifier = Modifier.testTag("nav-$index"), icon = { Icon(icons[index], label, Modifier.size(22.dp)) },
                        label = { Text(label, fontSize = 9.sp, fontWeight = FontWeight.Medium, maxLines = 1) },
                        colors = NavigationBarItemDefaults.colors(selectedIconColor = MaterialTheme.colorScheme.primary, selectedTextColor = MaterialTheme.colorScheme.onSurface, indicatorColor = MaterialTheme.colorScheme.primaryContainer)) }
                }
            }) { padding ->
            Crossfade(vm.tab, label = "section", modifier = Modifier.padding(padding)) { tab ->
                val scroll = rememberScrollState()
                Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(horizontal = 23.dp).padding(top = 15.dp, bottom = 30.dp)) {
                    when (tab) {
                        0 -> CreateScreen(vm, { exportCreate = true; exportMenu = true }, { share(true) })
                        1 -> CameraPanel(vm, ::import)
                        2 -> DecodeScreen(vm, ::import, { exportCreate = false; exportMenu = true }, { share(false) }, { save(vm.prepareAttachment(it)) })
                        3 -> LibraryScreen(vm, ::import)
                        4 -> SettingsScreen(vm)
                    }
                }
            }
        }
        if (vm.working != null) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .55f)).clickable(remember { MutableInteractionSource() }, indication = null) {}, contentAlignment = Alignment.Center) {
            Surface(Modifier.padding(30.dp).fillMaxWidth(), shape = RoundedCornerShape(26.dp), color = MaterialTheme.colorScheme.surface) {
                Column(Modifier.padding(26.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
                    Text(vm.working ?: "", style = MaterialTheme.typography.titleLarge)
                    if (vm.progress > 0) LinearProgressIndicator(progress = { vm.progress }, modifier = Modifier.fillMaxWidth()) else LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text(tx("Обработка на этом устройстве", "Processing on this device"), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    TextButton(vm::cancel, Modifier.align(Alignment.End)) { Text(tx("Отмена", "Cancel")) }
                }
            }
        }
    }
    vm.error?.let { error -> AlertDialog(onDismissRequest = { vm.error = null }, icon = { Icon(Icons.Outlined.Info, null) }, title = { Text(tx("Не удалось завершить", "Unable to complete")) }, text = { Text(errorDescription(error)) }, confirmButton = { TextButton({ vm.error = null }) { Text(tx("Понятно", "OK")) } }) }
    if (help) AlertDialog(onDismissRequest = { help = false }, icon = { SigilMark(Modifier.size(40.dp)) }, title = { Text(tx("Ваш смысл. Ваш знак.", "Your meaning. Your symbol.")) },
        text = { Text(tx("1. Добавьте открытый и при желании закрытый текст. Общий лимит — 320 байт UTF-8, примерно 160 русских букв. Файлы не добавляются.\n\n2. Каждый новый сигил помещается в одно изображение. Сохраните его, поделитесь или отправьте на печать.\n\n3. Читайте SIGIL камерой этого приложения. MAZE и WEAVE скрывают данные в направлениях орнаментальных линий.\n\nОбычные QR-сканеры не читают SIGIL. Сильно размытые или мелкие изображения могут не распознаваться.", "1. Add public and optionally private text. Total limit: 320 UTF-8 bytes. No attachments.\n\n2. Each new sigil fits one image. Save, share, or print it.\n\n3. Read SIGIL with this app. MAZE and WEAVE encode data in ornamental line directions.\n\nStandard QR readers cannot read SIGIL. Severely blurred or undersized images may not be readable."), style = MaterialTheme.typography.bodyMedium) },
        confirmButton = { TextButton({ help = false }) { Text(tx("Начать", "Got it")) } })
    if (exportMenu) ModalBottomSheet(onDismissRequest = { exportMenu = false }, containerColor = MaterialTheme.colorScheme.surface) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(tx("Знак можно отправить.", "Take your symbol anywhere."), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(bottom = 14.dp))
            ExportAction(Icons.Outlined.Share, tx("Поделиться изображением", "Share image"), tx("Текущая страница · PNG", "Current page · PNG")) { exportMenu = false; share(exportCreate) }
            ExportAction(Icons.Outlined.Print, tx("Отправить на печать", "Print"), tx("Системное окно Android · выбор принтера", "Android print dialog · choose a printer")) {
                exportMenu = false
                val plan = (if (exportCreate) vm.preview else vm.selected)?.plan
                plan?.let { SigilPrinter.print(context, it, vm.preferences.language == "en") }
            }
            HorizontalDivider(Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.outlineVariant)
            for (kind in listOf(ExportKind.PNG, ExportKind.SVG, ExportKind.PDF)) ExportAction(
                if (kind == ExportKind.CONTAINER) Icons.Outlined.Lock else Icons.Outlined.FileDownload,
                when (kind) { ExportKind.PNG -> tx("Сохранить PNG", "Save PNG"); ExportKind.SVG -> tx("Сохранить SVG", "Save SVG"); ExportKind.PDF -> tx("Сохранить PDF", "Save PDF"); ExportKind.CONTAINER -> tx("Сохранить контейнер .sigil", "Save .sigil container") },
                if (kind == ExportKind.PDF) tx("Документ для печати", "Print document") else tx("Один код · одно изображение", "One symbol · one image")) {
                exportMenu = false; vm.prepareExport(kind, exportCreate)?.let(::save)
            }
        }
    }
}
@Composable private fun ExportAction(icon: ImageVector, title: String, subtitle: String, action: () -> Unit) {
    Surface(Modifier.fillMaxWidth().clickable(onClick = action), color = MaterialTheme.colorScheme.surface, shape = RoundedCornerShape(14.dp)) {
        Row(Modifier.padding(13.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(15.dp)) {
            Icon(icon, null, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.secondary)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) { Text(title, style = MaterialTheme.typography.bodyLarge); Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            Icon(Icons.Outlined.ChevronRight, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

package dev.sigil.android

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import android.os.VibrationEffect
import android.os.Vibrator
import android.util.Log
import androidx.compose.runtime.*
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.sigil.android.core.*
import dev.sigil.android.data.*
import dev.sigil.android.visual.*
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File

data class Draft(val author: String = "", val message: String = "", val secret: String = "", val note: String = "", val password: String = "") {
    val content get() = SecretContent(secret, emptyList(), if (note.isBlank()) emptyMap() else mapOf("note" to note))
    val byteCount get() = TextBudget.bytes(author, message, secret, note)
    val empty get() = author.isBlank() && message.isBlank() && content.isEmpty
}
data class Generated(val plan: SymbolPlan, val info: EnvelopeInfo, val bitmap: Bitmap, val rawSize: Int, val cryptoOverhead: Int)
data class PendingExport(val plan: SymbolPlan?, val kind: ExportKind?, val attachment: Attachment? = null)

class SigilViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as SigilApplication
    val visionReady get() = app.visionReady
    var preferences by mutableStateOf(app.settings.load()); private set
    var draft by mutableStateOf(Draft(author = TextBudget.truncate(preferences.author, 48))); private set
    var tab by mutableIntStateOf(0); private set
    var preview by mutableStateOf<Generated?>(null); private set
    var previewError by mutableStateOf<ErrorKind?>(null); private set
    var previewBusy by mutableStateOf(false); private set
    var selected by mutableStateOf<Generated?>(null); private set
    var selectedId by mutableStateOf<String?>(null); private set
    var unlocked by mutableStateOf<SecretContent?>(null); private set
    var unlockPassword by mutableStateOf("")
    var library by mutableStateOf<List<LibraryEntry>>(emptyList()); private set
    var sessions by mutableStateOf<List<CollectionProgress>>(emptyList()); private set
    var collection by mutableStateOf<CollectionProgress?>(null); private set
    var scannerStats by mutableStateOf(ScanOutcome(null)); private set
    var captureStatus by mutableStateOf(CaptureStatus()); private set
    var error by mutableStateOf<ErrorKind?>(null)
    var notice by mutableStateOf<String?>(null)
    var working by mutableStateOf<String?>(null); private set
    var progress by mutableFloatStateOf(0f); private set
    var createPage by mutableIntStateOf(0); private set
    var selectedPage by mutableIntStateOf(0); private set
    var profiles by mutableStateOf(app.settings.profiles()); private set
    var fingerprint by mutableStateOf<String?>(null); private set
    private var previewJob: Job? = null
    private var previewRevision = 0L
    private var operation: Job? = null
    private val cryptoMutex = Mutex()
    private var cachedInput: List<Any>? = null
    private var cachedEnvelope: ByteArray? = null
    private var pendingExport: PendingExport? = null
    private var accepting = false
    private var unlockRevision = 0L

    init { reload(); refreshPreview() }
    fun tr(ru: String, en: String) = if (preferences.language == "en") en else ru
    fun changeTab(value: Int) { if (tab == 2 && value != 2) lock(); tab = value }
    fun updateDraft(value: Draft) {
        var next = value
        if (next.author != draft.author) next = next.copy(author = TextBudget.truncate(next.author, minOf(TextBudget.AUTHOR_BYTES, TextBudget.MAX_BYTES - TextBudget.bytes(next.message, next.secret, next.note))))
        if (next.message != draft.message) next = next.copy(message = TextBudget.truncate(next.message, TextBudget.MAX_BYTES - TextBudget.bytes(next.author, next.secret, next.note)))
        if (next.secret != draft.secret) next = next.copy(secret = TextBudget.truncate(next.secret, TextBudget.MAX_BYTES - TextBudget.bytes(next.author, next.message, next.note)))
        if (next.note != draft.note) next = next.copy(note = TextBudget.truncate(next.note, TextBudget.MAX_BYTES - TextBudget.bytes(next.author, next.message, next.secret)))
        draft = next.copy(password = next.password.take(128)); refreshPreview()
    }
    fun updatePreferences(value: Preferences) { preferences = value; app.settings.save(value); refreshPreview() }
    fun updateVisual(value: VisualOptions) = updatePreferences(preferences.copy(visual = value))
    fun cancel() { operation?.cancel() }
    fun lock() { unlockRevision++; unlocked = null; unlockPassword = "" }
    private fun reload() {
        viewModelScope.launch {
            val values = withContext(Dispatchers.IO) { app.repository.list() to app.repository.sessions() }
            library = values.first; sessions = values.second
        }
    }
    private fun refreshPreview() {
        val revision = ++previewRevision
        previewJob?.cancel(); createPage = 0; previewBusy = true; previewError = null
        val currentDraft = draft; val currentPrefs = preferences
        previewJob = viewModelScope.launch {
            try {
                delay(550)
                val generated = generate(currentDraft, currentPrefs)
                if (revision == previewRevision) preview = generated
            }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { if (revision == previewRevision) previewError = kind(e) }
            finally { if (revision == previewRevision) previewBusy = false }
        }
    }
    private suspend fun generate(draft: Draft, prefs: Preferences): Generated = withContext(Dispatchers.Default) {
        val bytes = cryptoMutex.withLock {
            val key = listOf(draft, prefs.protection, prefs.compression, prefs.sign)
            if (key == cachedInput && cachedEnvelope != null) cachedEnvelope!! else {
                val password = draft.password.toCharArray()
                val seed = if (prefs.sign) app.identity.seed() else null
                try {
                    currentCoroutineContext().ensureActive()
                    val envelope = Envelope.createText(draft.author, draft.message, draft.secret, draft.note, password, prefs.protection, prefs.compression, seed)
                    currentCoroutineContext().ensureActive()
                    cachedInput = key; cachedEnvelope = envelope; envelope
                } finally { password.fill('\u0000'); seed?.fill(0) }
            }
        }
        currentCoroutineContext().ensureActive()
        checkInput(draft.byteCount <= TextBudget.MAX_BYTES && TextBudget.bytes(draft.author) <= TextBudget.AUTHOR_BYTES, ErrorKind.LIMIT)
        val minimum = OpticalFormat.GRIDS.firstOrNull { OpticalFormat.capacity(prefs.visual.style, it, prefs.visual.correction) >= bytes.size } ?: fail(ErrorKind.LIMIT)
        val plan = SymbolPlan(bytes, prefs.visual.copy(grid = maxOf(minimum, prefs.visual.grid)))
        checkInput(plan.count == 1, ErrorKind.LIMIT)
        val info = Envelope.inspect(bytes)
        val bitmap = SymbolRenderer.bitmap(plan, 0, 768)
        Generated(plan, info, bitmap, draft.byteCount, 32 + (if (info.encrypted) 44 else 0) + if (info.publicKey != null) 96 else 0)
    }
    fun saveDraft() {
        if (draft.empty) { error = ErrorKind.INVALID; return }
        val current = draft; val prefs = preferences
        perform(tr("Создание сигила", "Creating sigil")) {
            val generated = generate(current, prefs)
            ensureActive()
            val id = withContext(Dispatchers.IO) { app.repository.save(generated.plan.envelope, generated.plan.options) }
            preview = generated; createPage = 0; selected = generated; selectedId = id
            notice = tr("Сигил сохранён в библиотеке", "Sigil saved to library"); reload()
        }
    }
    fun select(entry: LibraryEntry) = selectId(entry.id, true)
    private fun selectId(id: String, navigate: Boolean) {
        perform(tr("Открытие сигила", "Opening sigil")) { openSelection(id, navigate) }
    }
    private suspend fun openSelection(id: String, navigate: Boolean) {
        lock()
        val bytes = withContext(Dispatchers.IO) { app.repository.load(id) }
        val visual = withContext(Dispatchers.IO) { app.repository.list().firstOrNull { it.id == id }?.visual ?: preferences.visual }
        val generated = withContext(Dispatchers.Default) {
            val plan = SymbolPlan(bytes, visual); val info = Envelope.inspect(bytes)
            Generated(plan, info, SymbolRenderer.bitmap(plan, 0, 768), 0, (if (info.encrypted) 44 else 0) + if (info.publicKey != null) 96 else 0)
        }
        selectedId = id; selected = generated; selectedPage = 0
        if (!generated.info.encrypted) unlocked = Envelope.open(bytes, charArrayOf())
        if (navigate) tab = 2
    }
    fun openPreview() {
        preview?.let { selected = it; selectedId = null; selectedPage = createPage; lock(); tab = 2 }
    }
    fun changePage(create: Boolean, delta: Int) {
        val value = if (create) preview else selected
        if (value == null) return
        val page = ((if (create) createPage else selectedPage) + delta).coerceIn(0, value.plan.count - 1)
        viewModelScope.launch {
            val bitmap = withContext(Dispatchers.Default) { SymbolRenderer.bitmap(value.plan, page, 768) }
            if (create) { createPage = page; preview = value.copy(bitmap = bitmap) } else { selectedPage = page; selected = value.copy(bitmap = bitmap) }
        }
    }
    fun decrypt() {
        val bytes = selected?.plan?.envelope ?: return
        val revision = unlockRevision
        val password = unlockPassword.toCharArray()
        perform(tr("Расшифровка · Argon2id", "Decrypting · Argon2id")) {
            try {
                val content = withContext(Dispatchers.Default) { cryptoMutex.withLock { Envelope.open(bytes, password) } }
                checkInput(content.files.isEmpty(), ErrorKind.LIMIT)
                ensureActive()
                if (revision == unlockRevision && tab == 2) unlocked = content
                unlockPassword = ""
            } finally { password.fill('\u0000') }
        }
    }
    fun delete(entry: LibraryEntry) {
        perform(tr("Удаление", "Deleting")) {
            withContext(Dispatchers.IO) { app.repository.delete(entry.id) }
            if (selectedId == entry.id) { selected = null; selectedId = null; lock() }; reload()
        }
    }
    fun clearSession(id: String) {
        perform(tr("Очистка последовательности", "Clearing sequence")) {
            withContext(Dispatchers.IO) { app.repository.clearSession(id) }; if (collection?.id == id) collection = null; reload()
        }
    }
    fun importFiles(uris: List<Uri>) {
        if (uris.isEmpty()) return
        perform(tr("Распознавание файлов", "Reading files")) {
            var completed: String? = null; var accepted = 0
            withContext(Dispatchers.Default) {
                for ((index, uri) in uris.withIndex()) {
                    ensureActive()
                    accepted += Transfer.importUri(app, uri,
                        onEnvelope = { bytes -> completed = withContext(Dispatchers.IO) { app.repository.save(bytes, preferences.visual) } },
                        onPage = { page ->
                            val result = withContext(Dispatchers.IO) { app.repository.accept(page) }
                            withContext(Dispatchers.Main) { collection = result }
                            result.completed?.let { completed = it }
                        })
                    withContext(Dispatchers.Main) { progress = (index + 1f) / uris.size }
                }
            }
            reload(); completed?.let { openSelection(it, true) }
            notice = tr("Распознано страниц: $accepted", "Pages read: $accepted")
        }
    }
    fun scanStats(outcome: ScanOutcome) { viewModelScope.launch { scannerStats = outcome.copy(page = null) } }
    fun updateCapture(status: CaptureStatus) { viewModelScope.launch { captureStatus = status } }
    fun acceptCamera(page: DecodedPage, finished: (Boolean) -> Unit = {}) {
        if (accepting || working != null) { finished(false); return }
        accepting = true
        viewModelScope.launch {
            try {
                captureStatus = CaptureStatus(CaptureStage.VERIFY, .93f, 1f, 1f)
                val result = withContext(Dispatchers.IO) { app.repository.accept(page) }
                collection = result; reload()
                if (preferences.haptics) (app.getSystemService(Vibrator::class.java))?.vibrate(VibrationEffect.createOneShot(50, VibrationEffect.DEFAULT_AMPLITUDE))
                captureStatus = CaptureStatus(CaptureStage.COMPLETE, 1f, 1f, 1f)
                finished(true); delay(450)
                result.completed?.let { openSelection(it, true) }
            } catch (e: Exception) { error = kind(e); captureStatus = CaptureStatus(CaptureStage.RETRY, .12f); finished(false) }
            finally { accepting = false }
        }
    }
    fun prepareExport(kind: ExportKind, useCreate: Boolean): ExportSpec? {
        val value = (if (useCreate) preview else selected) ?: return null
        if (kind == ExportKind.PDF && value.plan.count > 128) { error = ErrorKind.LIMIT; return null }
        pendingExport = PendingExport(value.plan, kind)
        return Transfer.spec(value.plan, kind)
    }
    fun prepareAttachment(file: Attachment): ExportSpec {
        pendingExport = PendingExport(null, null, file)
        return ExportSpec(safeName(file.name), file.mime.takeIf { it.contains('/') } ?: "application/octet-stream")
    }
    fun writeExport(uri: Uri?) {
        val request = pendingExport; pendingExport = null
        if (uri == null || request == null) return
        perform(tr("Экспорт", "Exporting")) {
            withContext(Dispatchers.Default) {
                val output = app.contentResolver.openOutputStream(uri, "wt") ?: fail(ErrorKind.STORAGE)
                output.use {
                    request.attachment?.let { file -> it.write(file.bytes) } ?: Transfer.write(it, request.plan!!, request.kind!!) { done, total ->
                        viewModelScope.launch { progress = done.toFloat() / total }
                    }
                }
            }
            notice = tr("Файл экспортирован", "File exported")
        }
    }
    fun share(useCreate: Boolean, callback: (File) -> Unit) {
        val value = (if (useCreate) preview else selected) ?: return
        val page = if (useCreate) createPage else selectedPage
        perform(tr("Подготовка изображения", "Preparing image")) {
            val file = withContext(Dispatchers.Default) {
                val directory = File(app.cacheDir, "exports").apply { mkdirs() }
                directory.listFiles().orEmpty().filter { System.currentTimeMillis() - it.lastModified() > 86_400_000 }.forEach(File::delete)
                val output = File(directory, "SIGIL-${value.plan.id.copyOf(4).hex()}-${page + 1}.png")
                val bitmap = SymbolRenderer.bitmap(value.plan, page)
                try { output.outputStream().use { checkInput(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it), ErrorKind.STORAGE) } }
                finally { bitmap.recycle() }
                output
            }
            callback(file)
        }
    }
    fun saveProfile(name: String) {
        runCatching { app.settings.saveProfile(name, preferences); profiles = app.settings.profiles() }.onFailure { error = kind(it) }
    }
    fun loadProfile(name: String) { runCatching { updatePreferences(app.settings.profile(name)) }.onFailure { error = kind(it) } }
    fun deleteProfile(name: String) { app.settings.deleteProfile(name); profiles = app.settings.profiles() }
    fun loadFingerprint() {
        perform(tr("Ключ автора", "Author key")) { fingerprint = withContext(Dispatchers.IO) { app.identity.fingerprint() } }
    }
    private fun perform(label: String, block: suspend CoroutineScope.() -> Unit) {
        if (working != null) return
        working = label; progress = 0f
        operation = viewModelScope.launch {
            try { block() }
            catch (e: CancellationException) { notice = tr("Операция отменена", "Operation cancelled") }
            catch (e: Exception) { error = kind(e); Log.e("SIGIL", "operation failed: ${e.javaClass.simpleName}; ${kind(e)}") }
            finally { working = null; progress = 0f }
        }
    }
    private fun kind(error: Throwable): ErrorKind = (error as? SigilError)?.kind ?: if (error is java.io.IOException) ErrorKind.STORAGE else ErrorKind.CORRUPT
}

package dev.sigil.android.visual

import android.content.Context
import android.graphics.ImageFormat
import android.util.Log
import android.util.Size
import android.view.MotionEvent
import androidx.camera.core.*
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import dev.sigil.android.core.*
import dev.sigil.android.data.Preferences
import dev.sigil.android.data.Transfer
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.*

/** Search -> measured focus/stability -> native high-quality still capture -> verified decoding. */
class CameraController(
    private val context: Context, private val owner: LifecycleOwner, private val view: PreviewView,
    initial: Preferences,
    private val status: (CaptureStatus) -> Unit,
    private val stats: (ScanOutcome) -> Unit,
    private val decoded: (DecodedPage, (Boolean) -> Unit) -> Unit,
    private val error: () -> Unit,
    private val flashAvailable: (Boolean) -> Unit
) {
    @Volatile var preferences = initial
    @Volatile var paused = false
    private val executor = Executors.newSingleThreadExecutor()
    private val main = ContextCompat.getMainExecutor(context)
    private val scanner = OpticalScanner()
    private val gate = CaptureGate()
    private val disposed = AtomicBoolean(false)
    private val capturing = AtomicBoolean(false)
    private val manual = AtomicBoolean(false)
    private val camera = AtomicReference<Camera?>(null)
    private var provider: ProcessCameraProvider? = null
    private var analysis: ImageAnalysis? = null
    private var preview: Preview? = null
    private var capture: ImageCapture? = null
    private var best: Mat? = null
    private val sharpFrames = ArrayDeque<Mat>()
    private var focusEpoch = 0
    private var lastFrame = 0L
    private var retryUntil = 0L
    private var torch = false

    fun bind() {
        val future = ProcessCameraProvider.getInstance(context)
        future.addListener({
            if (disposed.get()) return@addListener
            try {
                provider = future.get()
                preview = Preview.Builder().build().also { it.setSurfaceProvider(view.surfaceProvider) }
                val width = preferences.cameraSize
                analysis = ImageAnalysis.Builder().setTargetResolution(Size(width, width * 3 / 4))
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()
                capture = ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY).setJpegQuality(97).build()
                analysis!!.setAnalyzer(executor, ::analyze)
                camera.set(provider!!.bindToLifecycle(owner, if (preferences.frontCamera) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA, preview!!, analysis!!, capture!!))
                flashAvailable(camera.get()!!.cameraInfo.hasFlashUnit())
                setTorch(torch); applyExposure()
                view.setOnTouchListener { _, event ->
                    if (event.action == MotionEvent.ACTION_UP && !capturing.get()) {
                        val point = view.meteringPointFactory.createPoint(event.x, event.y)
                        camera.get()?.cameraControl?.startFocusAndMetering(FocusMeteringAction.Builder(point).setAutoCancelDuration(3, TimeUnit.SECONDS).build())
                        executor.execute { gate.reset(); best?.release(); best = null; focusEpoch++ }
                        view.performClick()
                    }
                    true
                }
            } catch (e: Exception) { Log.e("SIGIL", "camera bind: ${e.javaClass.simpleName}"); error() }
        }, main)
    }
    fun requestCapture() { manual.set(true) }
    fun setTorch(enabled: Boolean) { torch = enabled; camera.get()?.let { if (it.cameraInfo.hasFlashUnit()) it.cameraControl.enableTorch(enabled) } }
    fun applyExposure() {
        camera.get()?.let {
            val state = it.cameraInfo.exposureState
            if (state.isExposureCompensationSupported) it.cameraControl.setExposureCompensationIndex(preferences.exposure.coerceIn(state.exposureCompensationRange.lower, state.exposureCompensationRange.upper))
        }
    }
    private fun gray(frame: ImageProxy): Mat {
        val plane = frame.planes[0]; val buffer = plane.buffer
        val bytes = ByteArray(frame.width * frame.height)
        for (y in 0 until frame.height) for (x in 0 until frame.width) bytes[y * frame.width + x] = buffer.get(y * plane.rowStride + x * plane.pixelStride)
        val raw = Mat(frame.height, frame.width, CvType.CV_8UC1); raw.put(0, 0, bytes)
        val result = Mat()
        try {
            when (frame.imageInfo.rotationDegrees) {
                90 -> Core.rotate(raw, result, Core.ROTATE_90_CLOCKWISE)
                180 -> Core.rotate(raw, result, Core.ROTATE_180)
                270 -> Core.rotate(raw, result, Core.ROTATE_90_COUNTERCLOCKWISE)
                else -> raw.copyTo(result)
            }
        } finally { raw.release() }
        return result
    }
    private fun analyze(frame: ImageProxy) {
        var image: Mat? = null
        try {
            val now = System.currentTimeMillis()
            if (disposed.get() || paused || capturing.get() || now < retryUntil || now - lastFrame < preferences.interval) return
            lastFrame = now; image = gray(frame)
            val started = System.nanoTime()
            val aim = scanner.locateGray(image)
            stats(ScanOutcome(null, aim.corners, aim.corners.size, (System.nanoTime() - started) / 1_000_000))
            val cx = aim.corners.map { it.first.toDouble() }.average().takeIf { it.isFinite() } ?: .5
            val cy = aim.corners.map { it.second.toDouble() }.average().takeIf { it.isFinite() } ?: .5
            val decision = gate.update(FocusMeasure(aim.found, cx, cy, sqrt(aim.coverage), aim.sharpness, aim.contrast, aim.brightness), now, preferences.autoScan || manual.get())
            status(decision.status)
            if (decision.focus) {
                best?.release(); best = null; sharpFrames.forEach(Mat::release); sharpFrames.clear(); scanner.close()
            }
            if (decision.keep) { best?.release(); best = image.clone() }
            if (!decision.focus && decision.status.sharpness >= .8f && decision.status.stability >= .5f) {
                sharpFrames.addLast(image.clone()); while (sharpFrames.size > 3) sharpFrames.removeFirst().release()
            }
            if (decision.focus) focus(cx.toFloat(), cy.toFloat(), image.width().toFloat() / image.height())
            if (decision.capture && capturing.compareAndSet(false, true)) takePicture()
        } catch (e: Exception) { Log.w("SIGIL", "camera frame: ${e.javaClass.simpleName}") }
        finally { image?.release(); frame.close() }
    }
    private fun focus(cx: Float, cy: Float, aspect: Float) {
        val epoch = ++focusEpoch
        main.execute {
            if (disposed.get()) return@execute
            val width = view.width.toFloat(); val height = view.height.toFloat()
            val contentWidth = min(width, height * aspect); val contentHeight = contentWidth / aspect
            val viewX = if (preferences.frontCamera) 1 - cx else cx
            val point = view.meteringPointFactory.createPoint((width - contentWidth) / 2 + contentWidth * viewX, (height - contentHeight) / 2 + contentHeight * cy)
            try {
                val future = camera.get()?.cameraControl?.startFocusAndMetering(FocusMeteringAction.Builder(point, FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE or FocusMeteringAction.FLAG_AWB).disableAutoCancel().build())
                future?.addListener({ if (!disposed.get() && epoch == focusEpoch) gate.focused() }, executor)
            } catch (_: Exception) { /* Fixed-focus devices still have to pass the measured sharpness gate. */ }
        }
    }
    private fun takePicture() {
        status(CaptureStatus(CaptureStage.CAPTURE, .66f, 1f, 1f))
        main.execute {
            if (disposed.get()) return@execute
            capture?.takePicture(executor, object : ImageCapture.OnImageCapturedCallback() {
                override fun onCaptureSuccess(image: ImageProxy) {
                    try {
                        if (disposed.get()) return
                        status(CaptureStatus(CaptureStage.DECODE, .78f, 1f, 1f))
                        var result: ScanOutcome? = null
                        if (image.format == ImageFormat.JPEG || image.format == 4101) {
                            val buffer = image.planes[0].buffer
                            checkInput(buffer.remaining() <= 32 * 1024 * 1024, ErrorKind.IMAGE)
                            val bytes = ByteArray(buffer.remaining()).also { buffer.get(it) }
                            result = scanner.scanEncoded(bytes)
                        } else {
                            val mat = gray(image)
                            try { result = scanner.scanGray(mat) } finally { mat.release() }
                        }
                        if (result?.page == null) result = recoverFromBurst()
                        stats(result ?: ScanOutcome(null))
                        val page = result?.page
                        if (page == null) retry()
                        else if (!disposed.get()) decoded(page) { success -> if (!success && !disposed.get()) executor.execute { retry() } }
                    } catch (e: Exception) { Log.w("SIGIL", "still decode: ${e.javaClass.simpleName}"); retry() }
                    finally { image.close(); main.execute { camera.get()?.cameraControl?.cancelFocusAndMetering() } }
                }
                override fun onError(exception: ImageCaptureException) {
                    Log.w("SIGIL", "still capture: ${exception.imageCaptureError}")
                    if (!disposed.get()) {
                        val result = recoverFromBurst()
                        if (result?.page != null) decoded(result.page) { success -> if (!success && !disposed.get()) executor.execute { retry() } }
                        else retry()
                    }
                }
            })
        }
    }
    private fun recoverFromBurst(): ScanOutcome? {
        var result = best?.let { scanner.scanGray(it, true) }
        if (result?.page != null) return result
        for (frame in sharpFrames.toList().reversed()) {
            if (disposed.get()) return null
            result = scanner.scanGray(frame, true)
            if (result.page != null) return result
        }
        return result
    }
    private fun retry() {
        if (disposed.get()) return
        gate.reset(); focusEpoch++; manual.set(false); capturing.set(false); best?.release(); best = null
        sharpFrames.forEach(Mat::release); sharpFrames.clear()
        retryUntil = System.currentTimeMillis() + 900
        status(CaptureStatus(CaptureStage.RETRY, .12f))
        main.execute { camera.get()?.cameraControl?.cancelFocusAndMetering() }
    }
    fun close() {
        disposed.set(true); analysis?.clearAnalyzer(); view.setOnTouchListener(null)
        preview?.let { provider?.unbind(it) }; analysis?.let { provider?.unbind(it) }; capture?.let { provider?.unbind(it) }
        camera.getAndSet(null)?.cameraControl?.cancelFocusAndMetering()
        executor.execute { scanner.close(); best?.release(); best = null; sharpFrames.forEach(Mat::release); sharpFrames.clear() }
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ executor.shutdown() }, 2000)
    }
}

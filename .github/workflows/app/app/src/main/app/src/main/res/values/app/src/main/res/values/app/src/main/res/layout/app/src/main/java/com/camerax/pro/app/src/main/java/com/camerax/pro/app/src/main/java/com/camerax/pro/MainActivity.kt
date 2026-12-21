package com.camerax.pro

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Matrix
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import android.view.WindowManager
import android.widget.Button
import android.widget.CheckBox
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.AspectRatio
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

class MainActivity : ComponentActivity() {

    private lateinit var previewView: PreviewView
    private lateinit var overlay: OverlayView
    private lateinit var statusText: TextView

    private var engine: LandmarkEngine? = null
    private var cameraProvider: ProcessCameraProvider? = null
    private val executor: ExecutorService = Executors.newSingleThreadExecutor()

    @Volatile private var lensFacing = CameraSelector.LENS_FACING_BACK
    @Volatile private var fps = 0
    private var frameCount = 0
    private var fpsStart = SystemClock.elapsedRealtime()
    private var lastStatusUpdate = 0L

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) startEngine() else statusText.text = "Kamera izni gerekli"
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        previewView = findViewById(R.id.previewView)
        overlay = findViewById(R.id.overlay)
        statusText = findViewById(R.id.statusText)
        previewView.scaleType = PreviewView.ScaleType.FILL_CENTER
        previewView.implementationMode = PreviewView.ImplementationMode.COMPATIBLE

        findViewById<CheckBox>(R.id.chkPose)
            .setOnCheckedChangeListener { _, c -> engine?.setPoseEnabled(c) }
        findViewById<CheckBox>(R.id.chkFace)
            .setOnCheckedChangeListener { _, c -> engine?.setFaceEnabled(c) }
        findViewById<CheckBox>(R.id.chkHands)
            .setOnCheckedChangeListener { _, c -> engine?.setHandsEnabled(c) }
        findViewById<Button>(R.id.btnSwitch).setOnClickListener { switchCamera() }

        val granted = ContextCompat.checkSelfPermission(
            this, Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED

        if (granted) startEngine() else permissionLauncher.launch(Manifest.permission.CAMERA)
    }

    private fun startEngine() {
        statusText.text = "Modeller yükleniyor..."
        executor.execute {
            try {
                if (engine == null) {
                    engine = LandmarkEngine(applicationContext) { snap -> onSnapshot(snap) }
                }
                runOnUiThread { startCamera() }
            } catch (t: Throwable) {
                Log.e(TAG, "Model yükleme hatası", t)
                runOnUiThread { statusText.text = "Model hatası: ${t.message}" }
            }
        }
    }

    private fun startCamera() {
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            try {
                cameraProvider = future.get()
                bindCamera()
            } catch (t: Throwable) {
                Log.e(TAG, "Kamera başlatma hatası", t)
                statusText.text = "Kamera hatası: ${t.message}"
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun bindCamera() {
        val provider = cameraProvider ?: return
        val selector = CameraSelector.Builder().requireLensFacing(lensFacing).build()

        if (!provider.hasCamera(selector)) {
            Toast.makeText(this, "Bu kamera cihazda yok", Toast.LENGTH_SHORT).show()
            lensFacing = if (lensFacing == CameraSelector.LENS_FACING_BACK)
                CameraSelector.LENS_FACING_FRONT else CameraSelector.LENS_FACING_BACK
            return
        }

        val resolution = ResolutionSelector.Builder()
            .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
            .build()

        val preview = Preview.Builder()
            .setResolutionSelector(resolution)
            .build()
            .also { it.setSurfaceProvider(previewView.surfaceProvider) }

        val analysis = ImageAnalysis.Builder()
            .setResolutionSelector(resolution)
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
            .build()
            .also { it.setAnalyzer(executor) { proxy -> process(proxy) } }

        try {
            provider.unbindAll()
            provider.bindToLifecycle(this, selector, preview, analysis)
        } catch (t: Throwable) {
            Log.e(TAG, "Bind hatası", t)
            statusText.text = "Kamera bağlanamadı: ${t.message}"
        }
    }

    private fun switchCamera() {
        lensFacing = if (lensFacing == CameraSelector.LENS_FACING_BACK)
            CameraSelector.LENS_FACING_FRONT else CameraSelector.LENS_FACING_BACK
        overlay.clear()
        engine?.clearResults()
        bindCamera()
    }

    private fun process(proxy: ImageProxy) {
        val eng = engine
        if (eng == null) {
            proxy.close()
            return
        }
        try {
            val bitmap = toUprightBitmap(proxy, lensFacing == CameraSelector.LENS_FACING_FRONT)
            eng.detect(bitmap)

            frameCount++
            val now = SystemClock.elapsedRealtime()
            if (now - fpsStart >= 1000) {
                fps = frameCount
                frameCount = 0
                fpsStart = now
            }
        } catch (t: Throwable) {
            Log.e(TAG, "Kare işleme hatası", t)
        } finally {
            proxy.close()
        }
    }

    /** RGBA kareyi dik hale getirir; ön kamerada ekranla aynı olacak şekilde aynalar. */
    private fun toUprightBitmap(proxy: ImageProxy, mirror: Boolean): Bitmap {
        val plane = proxy.planes[0]
        val buffer = plane.buffer
        buffer.rewind()
        val pixelStride = plane.pixelStride
        val rowPadding = plane.rowStride - pixelStride * proxy.width
        val raw = Bitmap.createBitmap(
            proxy.width + rowPadding / pixelStride,
            proxy.height,
            Bitmap.Config.ARGB_8888
        )
        raw.copyPixelsFromBuffer(buffer)

        val matrix = Matrix()
        matrix.postRotate(proxy.imageInfo.rotationDegrees.toFloat())
        if (mirror) matrix.postScale(-1f, 1f)
        return Bitmap.createBitmap(raw, 0, 0, proxy.width, proxy.height, matrix, true)
    }

    private fun onSnapshot(s: LandmarkEngine.Snapshot) {
        overlay.update(s)
        val now = SystemClock.elapsedRealtime()
        if (now - lastStatusUpdate < 300) return
        lastStatusUpdate = now

        val body = if ((s.pose?.landmarks()?.size ?: 0) > 0) "✓ 33 nokta" else "✗"
        val face = if ((s.face?.faceLandmarks()?.size ?: 0) > 0) "✓ 478 nokta" else "✗"
        val hands = s.hands?.landmarks()?.size ?: 0
        val cam = if (lensFacing == CameraSelector.LENS_FACING_FRONT) "Ön" else "Arka"
        val text = "$cam kamera  |  $fps FPS\nVücut: $body   Yüz: $face   El: $hands"
        runOnUiThread { statusText.text = text }
    }

    override fun onDestroy() {
        super.onDestroy()
        try { cameraProvider?.unbindAll() } catch (_: Throwable) {}
        executor.shutdown()
        engine?.close()
        engine = null
    }

    companion object {
        private const val TAG = "CameraXPro"
    }
}

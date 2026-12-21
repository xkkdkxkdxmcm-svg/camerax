package com.camerax.pro

import android.content.Context
import android.graphics.Bitmap
import android.os.SystemClock
import android.util.Log
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.facelandmarker.FaceLandmarker
import com.google.mediapipe.tasks.vision.facelandmarker.FaceLandmarkerResult
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarker
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarkerResult
import com.google.mediapipe.tasks.vision.poselandmarker.PoseLandmarker
import com.google.mediapipe.tasks.vision.poselandmarker.PoseLandmarkerResult

/**
 * Vücut (33 nokta), yüz (478 nokta) ve el (21 nokta x 2) takibini
 * tamamen cihaz üzerinde (internetsiz) çalıştırır.
 */
class LandmarkEngine(
    context: Context,
    private val onUpdate: (Snapshot) -> Unit
) {

    data class Snapshot(
        val pose: PoseLandmarkerResult?,
        val face: FaceLandmarkerResult?,
        val hands: HandLandmarkerResult?,
        val width: Int,
        val height: Int
    )

    @Volatile private var poseEnabled = true
    @Volatile private var faceEnabled = true
    @Volatile private var handsEnabled = true

    @Volatile private var poseResult: PoseLandmarkerResult? = null
    @Volatile private var faceResult: FaceLandmarkerResult? = null
    @Volatile private var handResult: HandLandmarkerResult? = null

    @Volatile private var frameW = 0
    @Volatile private var frameH = 0
    private var lastTs = 0L
    @Volatile private var closed = false

    private val poseLandmarker: PoseLandmarker
    private val faceLandmarker: FaceLandmarker
    private val handLandmarker: HandLandmarker

    init {
        poseLandmarker = PoseLandmarker.createFromOptions(
            context,
            PoseLandmarker.PoseLandmarkerOptions.builder()
                .setBaseOptions(
                    BaseOptions.builder().setModelAssetPath("pose_landmarker_full.task").build()
                )
                .setRunningMode(RunningMode.LIVE_STREAM)
                .setNumPoses(1)
                .setMinPoseDetectionConfidence(0.5f)
                .setMinPosePresenceConfidence(0.5f)
                .setMinTrackingConfidence(0.5f)
                .setResultListener { result, _ ->
                    if (poseEnabled && !closed) {
                        poseResult = result
                        publish()
                    }
                }
                .setErrorListener { e -> Log.e(TAG, "Pose hata: ${e.message}") }
                .build()
        )

        faceLandmarker = FaceLandmarker.createFromOptions(
            context,
            FaceLandmarker.FaceLandmarkerOptions.builder()
                .setBaseOptions(
                    BaseOptions.builder().setModelAssetPath("face_landmarker.task").build()
                )
                .setRunningMode(RunningMode.LIVE_STREAM)
                .setNumFaces(1)
                .setMinFaceDetectionConfidence(0.5f)
                .setMinFacePresenceConfidence(0.5f)
                .setMinTrackingConfidence(0.5f)
                .setResultListener { result, _ ->
                    if (faceEnabled && !closed) {
                        faceResult = result
                        publish()
                    }
                }
                .setErrorListener { e -> Log.e(TAG, "Yüz hata: ${e.message}") }
                .build()
        )

        handLandmarker = HandLandmarker.createFromOptions(
            context,
            HandLandmarker.HandLandmarkerOptions.builder()
                .setBaseOptions(
                    BaseOptions.builder().setModelAssetPath("hand_landmarker.task").build()
                )
                .setRunningMode(RunningMode.LIVE_STREAM)
                .setNumHands(2)
                .setMinHandDetectionConfidence(0.5f)
                .setMinHandPresenceConfidence(0.5f)
                .setMinTrackingConfidence(0.5f)
                .setResultListener { result, _ ->
                    if (handsEnabled && !closed) {
                        handResult = result
                        publish()
                    }
                }
                .setErrorListener { e -> Log.e(TAG, "El hata: ${e.message}") }
                .build()
        )
    }

    fun setPoseEnabled(enabled: Boolean) {
        poseEnabled = enabled
        if (!enabled) { poseResult = null; publish() }
    }

    fun setFaceEnabled(enabled: Boolean) {
        faceEnabled = enabled
        if (!enabled) { faceResult = null; publish() }
    }

    fun setHandsEnabled(enabled: Boolean) {
        handsEnabled = enabled
        if (!enabled) { handResult = null; publish() }
    }

    fun clearResults() {
        poseResult = null
        faceResult = null
        handResult = null
        publish()
    }

    /** Dik duruma getirilmiş (ön kamerada aynalanmış) kareyi işler. */
    fun detect(bitmap: Bitmap) {
        if (closed) return
        val image = BitmapImageBuilder(bitmap).build()
        var ts = SystemClock.uptimeMillis()
        if (ts <= lastTs) ts = lastTs + 1
        lastTs = ts
        frameW = bitmap.width
        frameH = bitmap.height

        if (poseEnabled) poseLandmarker.detectAsync(image, ts)
        if (faceEnabled) faceLandmarker.detectAsync(image, ts)
        if (handsEnabled) handLandmarker.detectAsync(image, ts)
    }

    private fun publish() {
        if (closed) return
        onUpdate(Snapshot(poseResult, faceResult, handResult, frameW, frameH))
    }

    fun close() {
        closed = true
        try { poseLandmarker.close() } catch (_: Throwable) {}
        try { faceLandmarker.close() } catch (_: Throwable) {}
        try { handLandmarker.close() } catch (_: Throwable) {}
    }

    companion object {
        private const val TAG = "LandmarkEngine"
    }
}

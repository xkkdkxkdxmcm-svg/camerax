package com.camerax.pro

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View
import com.google.mediapipe.tasks.vision.facelandmarker.FaceLandmarker
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarker
import com.google.mediapipe.tasks.vision.poselandmarker.PoseLandmarker
import kotlin.math.max

class OverlayView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    @Volatile private var snapshot: LandmarkEngine.Snapshot? = null

    private val density = resources.displayMetrics.density

    private val faceLine = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(200, 0, 229, 255)
        strokeWidth = 1.2f * density
        style = Paint.Style.STROKE
    }
    private val poseLine = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(230, 0, 255, 120)
        strokeWidth = 3f * density
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val poseDot = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.YELLOW
        style = Paint.Style.FILL
    }
    private val handLine = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(230, 255, 64, 200)
        strokeWidth = 2.5f * density
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val handDot = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.FILL
    }

    fun update(s: LandmarkEngine.Snapshot) {
        snapshot = s
        postInvalidate()
    }

    fun clear() {
        snapshot = null
        postInvalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val s = snapshot ?: return
        if (s.width <= 0 || s.height <= 0) return

        // PreviewView FILL_CENTER ile aynı ölçekleme
        val scale = max(width.toFloat() / s.width, height.toFloat() / s.height)
        val dx = (width - s.width * scale) / 2f
        val dy = (height - s.height * scale) / 2f
        val px = { x: Float -> x * s.width * scale + dx }
        val py = { y: Float -> y * s.height * scale + dy }

        // Yüz
        s.face?.faceLandmarks()?.forEach { lms ->
            FaceLandmarker.FACE_LANDMARKS_CONNECTORS.forEach { c ->
                val a = lms[c.start()]
                val b = lms[c.end()]
                canvas.drawLine(px(a.x()), py(a.y()), px(b.x()), py(b.y()), faceLine)
            }
        }

        // Vücut
        s.pose?.landmarks()?.forEach { lms ->
            PoseLandmarker.POSE_LANDMARKS.forEach { c ->
                val a = lms[c.start()]
                val b = lms[c.end()]
                canvas.drawLine(px(a.x()), py(a.y()), px(b.x()), py(b.y()), poseLine)
            }
            lms.forEach { p ->
                canvas.drawCircle(px(p.x()), py(p.y()), 4f * density, poseDot)
            }
        }

        // Eller
        s.hands?.landmarks()?.forEach { lms ->
            HandLandmarker.HAND_CONNECTIONS.forEach { c ->
                val a = lms[c.start()]
                val b = lms[c.end()]
                canvas.drawLine(px(a.x()), py(a.y()), px(b.x()), py(b.y()), handLine)
            }
            lms.forEach { p ->
                canvas.drawCircle(px(p.x()), py(p.y()), 3.5f * density, handDot)
            }
        }
    }
}

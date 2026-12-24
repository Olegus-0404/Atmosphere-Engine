package com.atmosphere.engine

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.os.SystemClock
import kotlin.math.min

class DesktopSurfaceService : AccessibilityService() {
    private var overlay: IconEffectsView? = null
    private var windowManager: WindowManager? = null
    private var homePackage: String? = null
    private var videoOverlayController: WidgetVideoOverlayController? = null
    private val foundBounds = ArrayList<Rect>()
    private val handler = Handler(Looper.getMainLooper())

    private val scanTask = Runnable { scanHome() }

    override fun onServiceConnected() {
        super.onServiceConnected()

        homePackage = packageManager.resolveActivity(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME),
            PackageManager.MATCH_DEFAULT_ONLY
        )?.activityInfo?.packageName

        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        videoOverlayController = WidgetVideoOverlayController(this)

        serviceInfo = serviceInfo.apply {
            eventTypes =
                AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED or
                AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED or
                AccessibilityEvent.TYPE_WINDOWS_CHANGED or
                AccessibilityEvent.TYPE_VIEW_SCROLLED or
                AccessibilityEvent.TYPE_VIEW_CLICKED
            feedbackType = AccessibilityServiceInfo.FEEDBACK_GENERIC
            notificationTimeout = 80
            flags = flags or
                AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
        }

        ensureOverlay()
        scanHome()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        handler.removeCallbacks(scanTask)
        handler.postDelayed(scanTask, 90)
    }

    override fun onInterrupt() {
        hideOverlay()
        videoOverlayController?.update(emptyList())
    }

    override fun onDestroy() {
        handler.removeCallbacks(scanTask)
        hideOverlay()
        videoOverlayController?.release()
        videoOverlayController = null
        overlay?.let {
            try { windowManager?.removeView(it) } catch (_: Exception) {}
        }
        overlay = null
        super.onDestroy()
    }

    private fun ensureOverlay() {
        if (overlay != null) return

        val view = IconEffectsView(this)
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        )

        try {
            windowManager?.addView(view, params)
            overlay = view
        } catch (_: Exception) {
            overlay = null
        }
    }

    private fun scanHome() {
        val root = rootInActiveWindow
        if (root == null || homePackage == null ||
            root.packageName?.toString() != homePackage) {
            hideOverlay()
            videoOverlayController?.update(emptyList())
            return
        }

        ensureOverlay()
        foundBounds.clear()

        val metrics = resources.displayMetrics
        collectBounds(root, metrics.widthPixels, metrics.heightPixels, 0)
        overlay?.setBounds(foundBounds)
        val widgetVideos = ArrayList<WidgetVideoBounds>()
        collectWidgetVideos(root, widgetVideos, 0)
        videoOverlayController?.update(widgetVideos)
    }

    private fun collectBounds(
        node: AccessibilityNodeInfo,
        screenWidth: Int,
        screenHeight: Int,
        depth: Int
    ) {
        if (depth > 20 || foundBounds.size >= 100) return

        val bounds = Rect()
        node.getBoundsInScreen(bounds)

        val w = bounds.width()
        val h = bounds.height()
        val ratio = if (h > 0) w.toFloat() / h else 0f

        // Отсекаем поиск, панели и слишком крупные области.
        val candidate = node.isClickable &&
            w >= 72 && h >= 72 &&
            w < screenWidth * 0.38f &&
            h < screenHeight * 0.30f &&
            ratio in 0.65f..1.40f &&
            bounds.left < screenWidth &&
            bounds.top < screenHeight &&
            bounds.right > 0 &&
            bounds.bottom > 0

        if (candidate) {
            val duplicate = foundBounds.any {
                val intersection = Rect(it)
                intersection.intersect(bounds)
                intersection.width().toLong() *
                    intersection.height() >
                    min(
                        it.width().toLong() * it.height(),
                        w.toLong() * h
                    ) * 0.65
            }
            if (!duplicate) foundBounds.add(Rect(bounds))
        }

        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            collectBounds(child, screenWidth, screenHeight, depth + 1)
            if (foundBounds.size >= 100) break
        }
    }

    private fun collectWidgetVideos(
        node: AccessibilityNodeInfo,
        out: MutableList<WidgetVideoBounds>,
        depth: Int
    ) {
        if (depth > 20 || out.size >= 24) return
        val description = node.contentDescription?.toString()
        if (description != null && description.startsWith("atmosfiks_widget_video:")) {
            val id = description.substringAfter("atmosfiks_widget_video:").trim()
            val bounds = Rect()
            node.getBoundsInScreen(bounds)
            if (id.isNotBlank() && bounds.width() > 24 && bounds.height() > 24) {
                out.add(WidgetVideoBounds(id, Rect(bounds)))
            }
        }
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            collectWidgetVideos(child, out, depth + 1)
            if (out.size >= 24) break
        }
    }

    private fun hideOverlay() {
        overlay?.setBounds(emptyList())
    }
}

private class IconEffectsView(
    context: android.content.Context
) : View(context) {

    private val bounds = ArrayList<Rect>()
    private val location = IntArray(2)

    private val glassPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.5f
        color = Color.argb(105, 235, 248, 255)
    }
    private val highlightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.2f
        strokeCap = Paint.Cap.ROUND
        color = Color.argb(125, 255, 255, 255)
    }
    private val dropPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.0f
        strokeCap = Paint.Cap.ROUND
        color = Color.argb(125, 205, 235, 255)
    }

    fun setBounds(items: List<Rect>) {
        bounds.clear()
        items.forEach { bounds.add(Rect(it)) }
        visibility = if (bounds.isEmpty()) GONE else VISIBLE
        postInvalidateOnAnimation()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (bounds.isEmpty()) return

        getLocationOnScreen(location)
        val now = SystemClock.uptimeMillis()

        bounds.forEachIndexed { index, cell ->
            // Приближаем границы изображения внутри кликабельной ячейки.
            val size = min(
                cell.width() * 0.70f,
                cell.height() * 0.62f
            )
            if (size < 30f) return@forEachIndexed

            val left = cell.centerX() - size / 2f - location[0]
            val top = cell.top + cell.height() * 0.09f - location[1]
            val rect = RectF(left, top, left + size, top + size)
            val radius = size * 0.20f

            val save = canvas.save()
            val clip = Path().apply {
                addRoundRect(rect, radius, radius, Path.Direction.CW)
            }
            canvas.clipPath(clip)

            glassPaint.shader = LinearGradient(
                rect.left, rect.top, rect.right, rect.bottom,
                intArrayOf(
                    Color.argb(48, 225, 245, 255),
                    Color.argb(13, 180, 220, 255),
                    Color.argb(34, 225, 240, 255)
                ),
                floatArrayOf(0f, 0.55f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawRoundRect(rect, radius, radius, glassPaint)
            glassPaint.shader = null

            // Верхний стеклянный блик.
            val shine = Path().apply {
                moveTo(rect.left + size * 0.12f, rect.top + size * 0.18f)
                cubicTo(
                    rect.left + size * 0.32f, rect.top + size * 0.02f,
                    rect.right - size * 0.28f, rect.top + size * 0.04f,
                    rect.right - size * 0.10f, rect.top + size * 0.20f
                )
            }
            canvas.drawPath(shine, highlightPaint)

            canvas.drawRoundRect(rect, radius, radius, borderPaint)

            // Короткие движущиеся дорожки дождя.
            val phase = (now % 2400L) / 2400f
            for (drop in 0 until 3) {
                val x = rect.left + size * (0.25f + drop * 0.25f)
                val progress = (phase + drop * 0.31f + index * 0.13f) % 1f
                val y = rect.top + size * (0.18f + progress * 0.68f)
                val length = size * (0.045f + drop * 0.008f)

                val path = Path().apply {
                    moveTo(x, y)
                    cubicTo(
                        x - size * 0.012f, y + length * 0.35f,
                        x + size * 0.012f, y + length * 0.65f,
                        x + size * 0.004f, y + length
                    )
                }
                canvas.drawPath(path, dropPaint)
            }

            canvas.restoreToCount(save)
        }

        // Обновление только пока слой виден на рабочем столе.
        postInvalidateDelayed(33)
    }
}

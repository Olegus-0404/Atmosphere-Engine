package com.atmosphere.engine

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

class DesktopSurfaceService : AccessibilityService() {
    private var overlay: DesktopBoundsView? = null
    private var windowManager: WindowManager? = null
    private var homePackage: String? = null
    private val foundBounds = ArrayList<Rect>()

    override fun onServiceConnected() {
        super.onServiceConnected()

        homePackage = packageManager.resolveActivity(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME),
            PackageManager.MATCH_DEFAULT_ONLY
        )?.activityInfo?.packageName

        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager

        serviceInfo = serviceInfo.apply {
            eventTypes =
                AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED or
                AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED or
                AccessibilityEvent.TYPE_WINDOWS_CHANGED
            feedbackType = AccessibilityServiceInfo.FEEDBACK_GENERIC
            notificationTimeout = 150
            flags = flags or
                AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
        }

        ensureOverlay()
        scanHome()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        scanHome()
    }

    override fun onInterrupt() {
        hideOverlay()
    }

    override fun onDestroy() {
        hideOverlay()
        overlay?.let {
            try { windowManager?.removeView(it) } catch (_: Exception) {}
        }
        overlay = null
        super.onDestroy()
    }

    private fun ensureOverlay() {
        if (overlay != null) return

        val view = DesktopBoundsView(this)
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
        val activePackage = root?.packageName?.toString()

        if (root == null || homePackage == null ||
            activePackage != homePackage) {
            hideOverlay()
            return
        }

        ensureOverlay()
        foundBounds.clear()

        val metrics = resources.displayMetrics
        collectBounds(root, metrics.widthPixels, metrics.heightPixels, 0)
        overlay?.setBounds(foundBounds)
    }

    private fun collectBounds(
        node: AccessibilityNodeInfo,
        screenWidth: Int,
        screenHeight: Int,
        depth: Int
    ) {
        if (depth > 18 || foundBounds.size >= 140) return

        val bounds = Rect()
        node.getBoundsInScreen(bounds)

        val valid = bounds.width() >= 32 &&
            bounds.height() >= 32 &&
            bounds.left < screenWidth &&
            bounds.top < screenHeight &&
            bounds.right > 0 &&
            bounds.bottom > 0 &&
            bounds.width() < screenWidth &&
            bounds.height() < screenHeight

        if (valid && node.isClickable) {
            val duplicate = foundBounds.any {
                val overlap = Rect(it)
                overlap.intersect(bounds) &&
                    overlap.width().toLong() * overlap.height() >
                    bounds.width().toLong() * bounds.height() * 0.72
            }

            if (!duplicate) foundBounds.add(Rect(bounds))
        }

        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            collectBounds(child, screenWidth, screenHeight, depth + 1)
            if (foundBounds.size >= 140) break
        }
    }

    private fun hideOverlay() {
        overlay?.setBounds(emptyList())
    }
}

private class DesktopBoundsView(
    context: android.content.Context
) : View(context) {

    private val bounds = ArrayList<Rect>()
    private val location = IntArray(2)

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3f
        color = android.graphics.Color.rgb(70, 190, 255)
    }

    fun setBounds(items: List<Rect>) {
        bounds.clear()
        items.forEach { bounds.add(Rect(it)) }
        postInvalidateOnAnimation()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        getLocationOnScreen(location)

        for (rect in bounds) {
            canvas.drawRoundRect(
                rect.left - location[0].toFloat(),
                rect.top - location[1].toFloat(),
                rect.right - location[0].toFloat(),
                rect.bottom - location[1].toFloat(),
                12f, 12f, paint
            )
        }
    }
}

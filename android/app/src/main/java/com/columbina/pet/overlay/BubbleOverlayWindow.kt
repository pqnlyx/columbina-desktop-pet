package com.columbina.pet.overlay

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.TextView
import com.columbina.pet.data.VisibleInsets
import kotlin.math.roundToInt

/**
 * Independent non-touchable floating speech bubble anchored above the pet's head.
 */
class BubbleOverlayWindow(private val context: Context) {

    private val windowManager = context.getSystemService(WindowManager::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private val density = context.resources.displayMetrics.density

    private var container: FrameLayout? = null
    private var textView: TextView? = null
    private var layoutParams: WindowManager.LayoutParams? = null
    private var isAdded = false
    private var isVisible = false

    private var lastPetX = 0
    private var lastPetY = 0
    private var lastPetW = 0
    private var lastPetH = 0
    private var lastInsets = VisibleInsets.ZERO
    private var lastSafeBounds: PetBoundsPhysics.Bounds? = null

    private val hideRunnable = Runnable { hide() }

    private fun ensureView() {
        if (container != null) return

        val padH = (14 * density).roundToInt()
        val padV = (9 * density).roundToInt()
        val maxTextWidth = (220 * density).roundToInt()

        val bg = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 16f * density
            setColor(Color.parseColor("#F2FAF8FF"))
            setStroke((1.4f * density).roundToInt().coerceAtLeast(1), Color.parseColor("#D9CCF5"))
        }

        val tv = TextView(context).apply {
            setTextColor(Color.parseColor("#3B264D"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setLineSpacing(2f * density, 1.0f)
            maxWidth = maxTextWidth
            setPadding(padH, padV, padH, padV)
            background = bg
        }

        val root = FrameLayout(context).apply {
            visibility = View.GONE
            addView(
                tv,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT
                )
            )
        }

        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }

        container = root
        textView = tv
        layoutParams = lp
    }

    fun showQuote(
        text: String,
        petX: Int,
        petY: Int,
        petW: Int,
        petH: Int,
        safeBounds: PetBoundsPhysics.Bounds,
        insets: VisibleInsets = VisibleInsets.ZERO,
        durationMs: Long = 3800L
    ) {
        if (text.isBlank()) return
        ensureView()

        val root = container ?: return
        val tv = textView ?: return
        val lp = layoutParams ?: return

        lastPetX = petX
        lastPetY = petY
        lastPetW = petW
        lastPetH = petH
        lastInsets = insets
        lastSafeBounds = safeBounds

        tv.text = text
        val maxBubbleW = (safeBounds.width - (24 * density).roundToInt()).coerceAtLeast((140 * density).roundToInt())
        tv.maxWidth = minOf((230 * density).roundToInt(), maxBubbleW)

        root.measure(
            View.MeasureSpec.makeMeasureSpec(maxBubbleW, View.MeasureSpec.AT_MOST),
            View.MeasureSpec.makeMeasureSpec(safeBounds.height, View.MeasureSpec.AT_MOST)
        )
        val bubbleW = root.measuredWidth
        val bubbleH = root.measuredHeight

        val (bx, by) = PetBoundsPhysics.computeBubblePosition(
            petX = petX,
            petY = petY,
            petW = petW,
            petH = petH,
            bubbleW = bubbleW,
            bubbleH = bubbleH,
            safe = safeBounds,
            marginPx = (10 * density).roundToInt(),
            gapPx = (8 * density).roundToInt(),
            insets = insets
        )
        lp.x = bx
        lp.y = by

        if (!isAdded) {
            runCatching {
                windowManager.addView(root, lp)
                isAdded = true
            }
        } else {
            runCatching { windowManager.updateViewLayout(root, lp) }
        }

        root.visibility = View.VISIBLE
        root.alpha = 0f
        root.animate().alpha(1f).setDuration(180L).start()
        isVisible = true

        handler.removeCallbacks(hideRunnable)
        handler.postDelayed(hideRunnable, durationMs)
    }

    fun updateAnchor(
        petX: Int,
        petY: Int,
        petW: Int,
        petH: Int,
        safeBounds: PetBoundsPhysics.Bounds,
        insets: VisibleInsets = lastInsets
    ) {
        lastPetX = petX
        lastPetY = petY
        lastPetW = petW
        lastPetH = petH
        lastInsets = insets
        lastSafeBounds = safeBounds
        if (!isVisible || !isAdded) return

        val root = container ?: return
        val lp = layoutParams ?: return
        val bubbleW = root.width.takeIf { it > 0 } ?: root.measuredWidth
        val bubbleH = root.height.takeIf { it > 0 } ?: root.measuredHeight

        val (bx, by) = PetBoundsPhysics.computeBubblePosition(
            petX = petX,
            petY = petY,
            petW = petW,
            petH = petH,
            bubbleW = bubbleW,
            bubbleH = bubbleH,
            safe = safeBounds,
            marginPx = (10 * density).roundToInt(),
            gapPx = (8 * density).roundToInt(),
            insets = insets
        )
        if (lp.x != bx || lp.y != by) {
            lp.x = bx
            lp.y = by
            runCatching { windowManager.updateViewLayout(root, lp) }
        }
    }

    fun hide() {
        handler.removeCallbacks(hideRunnable)
        isVisible = false
        container?.visibility = View.GONE
    }

    fun destroy() {
        handler.removeCallbacks(hideRunnable)
        isVisible = false
        if (isAdded) {
            container?.let { runCatching { windowManager.removeViewImmediate(it) } }
            isAdded = false
        }
        container = null
        textView = null
        layoutParams = null
    }
}

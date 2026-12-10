package com.columbina.pet.overlay

import android.content.Context
import android.graphics.Rect
import android.os.Build
import android.util.DisplayMetrics
import android.view.WindowInsets
import android.view.WindowManager
import com.columbina.pet.data.VisibleInsets
import kotlin.math.roundToInt

/**
 * Pure math helpers for visible-silhouette window clamping, bubble positioning, and fling physics.
 * Window coordinates are in physical screen pixels (0,0 = physical top-left via FLAG_LAYOUT_IN_SCREEN).
 */
object PetBoundsPhysics {

    data class Bounds(val left: Int, val top: Int, val right: Int, val bottom: Int) {
        val width: Int get() = (right - left).coerceAtLeast(1)
        val height: Int get() = (bottom - top).coerceAtLeast(1)
    }

    data class PhysicsStep(
        val x: Float,
        val y: Float,
        val vx: Float,
        val vy: Float,
        val bouncedHorizontal: Boolean,
        val bouncedVertical: Boolean
    )

    data class WindowLimits(val minX: Int, val maxX: Int, val minY: Int, val maxY: Int)

    fun computeWindowLimits(
        winW: Int,
        winH: Int,
        safe: Bounds,
        insets: VisibleInsets = VisibleInsets.ZERO
    ): WindowLimits {
        val insetL = (winW * insets.left).roundToInt()
        val insetT = (winH * insets.top).roundToInt()
        val insetR = (winW * insets.right).roundToInt()
        val insetB = (winH * insets.bottom).roundToInt()

        val minX = safe.left - insetL
        val maxX = (safe.right - winW + insetR).coerceAtLeast(minX)
        val minY = safe.top - insetT
        val maxY = (safe.bottom - winH + insetB).coerceAtLeast(minY)
        return WindowLimits(minX, maxX, minY, maxY)
    }

    fun clampPosition(
        x: Int,
        y: Int,
        winW: Int,
        winH: Int,
        safe: Bounds,
        insets: VisibleInsets = VisibleInsets.ZERO
    ): Pair<Int, Int> {
        val limits = computeWindowLimits(winW, winH, safe, insets)
        return x.coerceIn(limits.minX, limits.maxX) to y.coerceIn(limits.minY, limits.maxY)
    }

    /**
     * Compute bubble top-left (x, y) anchored above the pet's visible head,
     * clamped horizontally and vertically within the safe screen bounds.
     */
    fun computeBubblePosition(
        petX: Int,
        petY: Int,
        petW: Int,
        petH: Int,
        bubbleW: Int,
        bubbleH: Int,
        safe: Bounds,
        marginPx: Int,
        gapPx: Int,
        insets: VisibleInsets = VisibleInsets.ZERO
    ): Pair<Int, Int> {
        val insetL = (petW * insets.left).roundToInt()
        val insetT = (petH * insets.top).roundToInt()
        val insetR = (petW * insets.right).roundToInt()
        val insetB = (petH * insets.bottom).roundToInt()

        val visibleLeft = petX + insetL
        val visibleWidth = (petW - insetL - insetR).coerceAtLeast(1)
        val visibleTop = petY + insetT
        val visibleBottom = petY + petH - insetB

        val desiredX = visibleLeft + (visibleWidth - bubbleW) / 2
        val minX = safe.left + marginPx
        val maxX = (safe.right - bubbleW - marginPx).coerceAtLeast(minX)
        val clampedX = desiredX.coerceIn(minX, maxX)

        val aboveY = visibleTop - bubbleH - gapPx
        val clampedY = if (aboveY >= safe.top + marginPx) {
            aboveY
        } else {
            (visibleBottom + gapPx).coerceAtMost(
                (safe.bottom - bubbleH - marginPx).coerceAtLeast(safe.top + marginPx)
            )
        }
        return clampedX to clampedY
    }

    fun stepFling(
        x: Float,
        y: Float,
        vx: Float,
        vy: Float,
        dtSec: Float,
        winW: Int,
        winH: Int,
        safe: Bounds,
        insets: VisibleInsets = VisibleInsets.ZERO,
        airDrag: Float = 1.35f,
        restitution: Float = 0.75f
    ): PhysicsStep {
        val dragFactor = kotlin.math.exp((-airDrag * dtSec).toDouble()).toFloat()
        var nextVx = vx * dragFactor
        var nextVy = vy * dragFactor
        var nextX = x + nextVx * dtSec
        var nextY = y + nextVy * dtSec

        val limits = computeWindowLimits(winW, winH, safe, insets)
        val minX = limits.minX.toFloat()
        val maxX = limits.maxX.toFloat()
        val minY = limits.minY.toFloat()
        val maxY = limits.maxY.toFloat()

        var bouncedH = false
        var bouncedV = false

        if (nextX < minX) {
            nextX = minX
            nextVx = kotlin.math.abs(nextVx) * restitution
            bouncedH = true
        } else if (nextX > maxX) {
            nextX = maxX
            nextVx = -kotlin.math.abs(nextVx) * restitution
            bouncedH = true
        }

        if (nextY < minY) {
            nextY = minY
            nextVy = kotlin.math.abs(nextVy) * restitution
            bouncedV = true
        } else if (nextY > maxY) {
            nextY = maxY
            nextVy = -kotlin.math.abs(nextVy) * restitution
            bouncedV = true
        }

        return PhysicsStep(nextX, nextY, nextVx, nextVy, bouncedH, bouncedV)
    }
}

object ScreenBoundsHelper {
    fun getSafeBounds(context: Context): PetBoundsPhysics.Bounds {
        val wm = context.getSystemService(WindowManager::class.java)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val metrics = wm.currentWindowMetrics
            val bounds: Rect = metrics.bounds
            val insets = metrics.windowInsets.getInsetsIgnoringVisibility(
                WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()
            )
            PetBoundsPhysics.Bounds(
                left = bounds.left + insets.left,
                top = bounds.top + insets.top,
                right = bounds.right - insets.right,
                bottom = bounds.bottom - insets.bottom
            )
        } else {
            @Suppress("DEPRECATION")
            val realMetrics = DisplayMetrics().also { wm.defaultDisplay.getRealMetrics(it) }
            val statusBarH = getSystemDimenPx(context, "status_bar_height")
            val navBarH = getSystemDimenPx(context, "navigation_bar_height")
            PetBoundsPhysics.Bounds(
                left = 0,
                top = statusBarH,
                right = realMetrics.widthPixels,
                bottom = (realMetrics.heightPixels - navBarH).coerceAtLeast(statusBarH + 1)
            )
        }
    }

    private fun getSystemDimenPx(context: Context, name: String): Int {
        val id = context.resources.getIdentifier(name, "dimen", "android")
        return if (id > 0) context.resources.getDimensionPixelSize(id) else 0
    }
}

package com.columbina.pet.overlay

import com.columbina.pet.data.VisibleInsets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PetBoundsPhysicsTest {

    private val safe = PetBoundsPhysics.Bounds(left = 0, top = 80, right = 1080, bottom = 2280)

    @Test
    fun clampPosition_keepsWindowWithinSafeBounds() {
        val (x1, y1) = PetBoundsPhysics.clampPosition(-120, 10, 300, 280, safe)
        assertEquals(0, x1)
        assertEquals(80, y1)

        val (x2, y2) = PetBoundsPhysics.clampPosition(1000, 2200, 300, 280, safe)
        assertEquals(780, x2)
        assertEquals(2000, y2)
    }

    @Test
    fun clampPosition_withVisibleInsets_allowsNegativeWindowXAndPreventsBottomSinking() {
        // 30% transparent padding on left (90px), 10% on top (28px), 20% on right (60px), 5% on bottom (14px)
        val insets = VisibleInsets(left = 0.30f, top = 0.10f, right = 0.20f, bottom = 0.05f)

        // Pushing to top-left: window x can be -90 so visible left sits flush at safe.left (0)
        // window y can be 80 - 28 = 52 so visible top sits flush at safe.top (80)
        val (minX, minY) = PetBoundsPhysics.clampPosition(-300, -100, 300, 280, safe, insets)
        assertEquals(-90, minX)
        assertEquals(52, minY)
        assertTrue(minX < 0)

        // Pushing to bottom-right: visible right sits flush at safe.right (1080 -> x = 1080 - 300 + 60 = 840)
        // visible bottom sits strictly at safe.bottom (2280 -> y = 2280 - 280 + 14 = 2014)
        val (maxX, maxY) = PetBoundsPhysics.clampPosition(1200, 2500, 300, 280, safe, insets)
        assertEquals(840, maxX)
        assertEquals(2014, maxY)
        // Verify visible bottom never exceeds safe.bottom
        val visibleBottom = maxY + 280 - 14
        assertEquals(safe.bottom, visibleBottom)
    }

    @Test
    fun computeBubblePosition_clampsNearLeftAndRightEdges() {
        val (leftBx, _) = PetBoundsPhysics.computeBubblePosition(
            petX = 0,
            petY = 600,
            petW = 300,
            petH = 280,
            bubbleW = 460,
            bubbleH = 110,
            safe = safe,
            marginPx = 20,
            gapPx = 12
        )
        assertEquals(20, leftBx)

        val (rightBx, _) = PetBoundsPhysics.computeBubblePosition(
            petX = 780,
            petY = 600,
            petW = 300,
            petH = 280,
            bubbleW = 460,
            bubbleH = 110,
            safe = safe,
            marginPx = 20,
            gapPx = 12
        )
        assertEquals(1080 - 460 - 20, rightBx)
    }

    @Test
    fun computeBubblePosition_centersOverVisibleSilhouetteWithAsymmetricInsets() {
        // Visible box inside 300x280 at (300, 500): left=300+90=390, width=300-90-60=150 -> center=465
        val insets = VisibleInsets(left = 0.30f, top = 0.10f, right = 0.20f, bottom = 0.05f)
        val (bx, by) = PetBoundsPhysics.computeBubblePosition(
            petX = 300,
            petY = 500,
            petW = 300,
            petH = 280,
            bubbleW = 200,
            bubbleH = 80,
            safe = safe,
            marginPx = 20,
            gapPx = 12,
            insets = insets
        )
        // 390 + (150 - 200)/2 = 365
        assertEquals(365, bx)
        // 500 + 28 - 80 - 12 = 436
        assertEquals(436, by)
    }

    @Test
    fun computeBubblePosition_flipsBelowPetWhenNearTopSafeEdge() {
        val (_, by) = PetBoundsPhysics.computeBubblePosition(
            petX = 350,
            petY = 90,
            petW = 300,
            petH = 280,
            bubbleW = 300,
            bubbleH = 100,
            safe = safe,
            marginPx = 20,
            gapPx = 12
        )
        assertEquals(90 + 280 + 12, by)
    }

    @Test
    fun stepFling_bouncesOffRightAndBottomWallsWithRestitution() {
        val step = PetBoundsPhysics.stepFling(
            x = 770f,
            y = 1995f,
            vx = 600f,
            vy = 400f,
            dtSec = 0.05f,
            winW = 300,
            winH = 280,
            safe = safe,
            airDrag = 0f,
            restitution = 0.75f
        )
        assertTrue(step.bouncedHorizontal)
        assertTrue(step.bouncedVertical)
        assertEquals(780f, step.x, 0.01f)
        assertEquals(2000f, step.y, 0.01f)
        assertEquals(-450f, step.vx, 0.01f)
        assertEquals(-300f, step.vy, 0.01f)
    }
}

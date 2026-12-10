package com.columbina.pet.state

import kotlin.math.abs
import kotlin.random.Random

enum class PetBehaviorState {
    IDLE,
    IDLE_VARIATION,
    TEST_CLIP,
    ROAMING,
    SPIRIT_ENTER,
    SPIRIT_EXIT,
    SLEEP_ENTER,
    SLEEP_LOOP,
    SLEEP_WAKE,
    EDGE_DOCKED_LEFT,
    EDGE_DOCKED_RIGHT,
    DRAGGING,
    FLINGING
}

enum class Facing {
    LEFT,
    RIGHT
}

enum class DockSide {
    NONE,
    LEFT,
    RIGHT
}

enum class RoamPhase {
    NONE,
    ENTER,
    EXIT
}

enum class RoamDirection(val vxSign: Float, val vySign: Float, val facing: Facing) {
    LEFT(-1f, 0f, Facing.LEFT),
    RIGHT(1f, 0f, Facing.RIGHT),
    UP_LEFT(-0.88f, -0.38f, Facing.LEFT),
    UP_RIGHT(0.88f, -0.38f, Facing.RIGHT),
    DOWN_LEFT(-0.88f, 0.38f, Facing.LEFT),
    DOWN_RIGHT(0.88f, 0.38f, Facing.RIGHT)
}

/**
 * Pure Kotlin state machine for Columbina's behaviors (6-dir roaming with turn dead-zone,
 * 2s edge dock peek, 3-stage crescent sleep, spirit interaction, and power-saving pause).
 */
class PetStateMachine(
    private val listener: Listener,
    private val random: Random = Random.Default,
    private val idleCycleDurationMs: Long = 3900L
) {
    interface Listener {
        fun onPlayClip(clipName: String, onFinished: (() -> Unit)? = null)
        fun onShowSpeech(quoteOverride: String? = null)
        fun onMoveStep(dxPx: Float, dyPx: Float)
        fun onEdgeDockChanged(side: DockSide)
        fun onSleepStateChanged(sleeping: Boolean)
        fun onLandscapeYieldChanged(yielded: Boolean)
        fun onAnimationPauseChanged(paused: Boolean)
        fun onTestClipChanged(clipName: String?) {}
    }

    var state: PetBehaviorState = PetBehaviorState.IDLE
        private set
    var facing: Facing = Facing.RIGHT
        private set
    var roamDirection: RoamDirection = RoamDirection.RIGHT
        private set
    var roamPhase: RoamPhase = RoamPhase.NONE
        private set
    var dockSide: DockSide = DockSide.NONE
        private set

    var roamEnabled: Boolean = true
    var autoSpiritEnabled: Boolean = true
    var edgeDockEnabled: Boolean = true
        set(value) {
            field = value
            if (!value && dockSide != DockSide.NONE) {
                clearEdgeDock()
                if (!isSleeping && !isLandscapeYielded && state != PetBehaviorState.DRAGGING) {
                    state = PetBehaviorState.IDLE
                    scheduleNextAutoAction()
                    listener.onPlayClip("idle_float", null)
                }
            }
        }
    var landscapeAutoHideEnabled: Boolean = false
        set(value) {
            field = value
            setLandscape(isDeviceLandscape)
        }
    var landscapeTranslucentEnabled: Boolean = false

    var isScreenOff: Boolean = false
        private set
    var isDeviceLandscape: Boolean = false
        private set
    var isLandscapeYielded: Boolean = false
        private set

    val isLandscapeTranslucentActive: Boolean
        get() = isDeviceLandscape && landscapeTranslucentEnabled

    val isSleeping: Boolean
        get() = state == PetBehaviorState.SLEEP_ENTER ||
            state == PetBehaviorState.SLEEP_LOOP ||
            state == PetBehaviorState.SLEEP_WAKE

    private var edgeStayMs: Long = 0L
    private var roamPhaseElapsedMs: Long = 0L
    internal var nextAutoActionMs: Long = 3500L
        private set
    private var atLeftEdge: Boolean = false
    private var atRightEdge: Boolean = false

    fun start() {
        state = PetBehaviorState.IDLE
        scheduleNextAutoAction()
        listener.onPlayClip("idle_float", null)
    }

    fun updateEdgeProximity(nearLeft: Boolean, nearRight: Boolean) {
        atLeftEdge = nearLeft
        atRightEdge = nearRight
        if (!nearLeft && !nearRight) {
            edgeStayMs = 0L
        }
    }

    fun tick(dtMs: Long, roamSpeedPxPerSec: Float = 68f) {
        if (dtMs <= 0L || isScreenOff || isLandscapeYielded) return
        if (state == PetBehaviorState.DRAGGING || state == PetBehaviorState.FLINGING) return
        if (isSleeping ||
            state == PetBehaviorState.IDLE_VARIATION ||
            state == PetBehaviorState.TEST_CLIP ||
            state == PetBehaviorState.SPIRIT_ENTER ||
            state == PetBehaviorState.SPIRIT_EXIT
        ) {
            return
        }

        // 2-second edge dock detection (only from pure IDLE or ROAMING, never interrupting transitions)
        if (edgeDockEnabled && (state == PetBehaviorState.IDLE || state == PetBehaviorState.ROAMING)) {
            if (atLeftEdge || atRightEdge) {
                edgeStayMs += dtMs
                if (edgeStayMs >= EDGE_DOCK_DELAY_MS) {
                    val targetSide = if (atLeftEdge) DockSide.LEFT else DockSide.RIGHT
                    enterEdgeDock(targetSide)
                    return
                }
            } else {
                edgeStayMs = 0L
            }
        }

        if (state == PetBehaviorState.EDGE_DOCKED_LEFT || state == PetBehaviorState.EDGE_DOCKED_RIGHT) {
            return
        }

        if (state == PetBehaviorState.ROAMING) {
            if (!roamEnabled) {
                roamPhase = RoamPhase.NONE
                state = PetBehaviorState.IDLE
                scheduleNextAutoAction()
                listener.onPlayClip("idle_float", null)
                return
            }
            roamPhaseElapsedMs += dtMs
            val speedMult = computeRoamSpeedMultiplier(roamDirection.facing, roamPhase, roamPhaseElapsedMs)
            if (speedMult > 0f) {
                val dtSec = dtMs / 1000f
                listener.onMoveStep(
                    roamDirection.vxSign * roamSpeedPxPerSec * speedMult * dtSec,
                    roamDirection.vySign * roamSpeedPxPerSec * speedMult * dtSec
                )
            }
            return
        }

        // IDLE auto-chain timer
        nextAutoActionMs -= dtMs
        if (nextAutoActionMs <= 0L) {
            triggerAutoChainAction()
        }
    }

    fun onRoamHitHorizontalWall(hitLeftWall: Boolean) {
        if (state != PetBehaviorState.ROAMING) return
        if (roamPhase == RoamPhase.ENTER) {
            beginRoamExitPhase()
        }
    }

    /**
     * Choose horizontal facing with a dead-zone to prevent rapid left/right flipping.
     */
    fun resolveFacingWithDeadZone(dx: Float, deadZonePx: Float = 24f): Facing {
        return when {
            abs(dx) < deadZonePx -> facing
            dx < 0f -> Facing.LEFT
            else -> Facing.RIGHT
        }
    }

    fun startRoam(direction: RoamDirection? = null, forceManual: Boolean = false) {
        if ((!roamEnabled && !forceManual) || isSleeping || isScreenOff || isLandscapeYielded) return
        clearEdgeDock()
        val dir = direction ?: pickRoamDirectionWithDeadZone()
        roamDirection = dir
        facing = dir.facing
        roamPhase = RoamPhase.ENTER
        roamPhaseElapsedMs = 0L
        state = PetBehaviorState.ROAMING
        listener.onTestClipChanged("roam")
        val enterClip = if (facing == Facing.LEFT) "run_left_enter" else "run_right_enter"
        listener.onPlayClip(enterClip) {
            if (state == PetBehaviorState.ROAMING && roamPhase == RoamPhase.ENTER) {
                beginRoamExitPhase()
            }
        }
    }

    private fun beginRoamExitPhase() {
        roamPhase = RoamPhase.EXIT
        roamPhaseElapsedMs = 0L
        val exitClip = if (facing == Facing.LEFT) "run_left_exit" else "run_right_exit"
        listener.onPlayClip(exitClip) {
            if (state == PetBehaviorState.ROAMING && roamPhase == RoamPhase.EXIT) {
                roamPhase = RoamPhase.NONE
                state = PetBehaviorState.IDLE
                listener.onTestClipChanged("idle_float")
                scheduleNextAutoAction()
                listener.onPlayClip("idle_float", null)
            }
        }
    }

    private fun computeRoamSpeedMultiplier(facing: Facing, phase: RoamPhase, elapsedMs: Long): Float {
        // Exact timings from PC config.json / pet.py
        val startMoveMs = if (facing == Facing.LEFT) 1670f else 1040f
        val accelMs = 300f
        val stopMoveMs = if (facing == Facing.LEFT) 2400f else 2450f
        val decelMs = 350f
        val t = elapsedMs.toFloat()

        return when (phase) {
            RoamPhase.ENTER -> {
                if (t < startMoveMs) 0f else smoothstep((t - startMoveMs) / accelMs)
            }
            RoamPhase.EXIT -> {
                when {
                    t >= stopMoveMs -> 0f
                    t > stopMoveMs - decelMs -> smoothstep((stopMoveMs - t) / decelMs)
                    else -> 1f
                }
            }
            RoamPhase.NONE -> 0f
        }
    }

    private fun smoothstep(x: Float): Float {
        val t = x.coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    fun triggerSpiritInteraction() {
        if (isSleeping || isScreenOff || isLandscapeYielded) return
        clearEdgeDock()
        state = PetBehaviorState.SPIRIT_ENTER
        listener.onTestClipChanged("spirit_interact")
        listener.onShowSpeech(SPIRIT_QUOTES[random.nextInt(SPIRIT_QUOTES.size)])
        listener.onPlayClip("spirit_enter") {
            if (state == PetBehaviorState.SPIRIT_ENTER) {
                state = PetBehaviorState.SPIRIT_EXIT
                listener.onPlayClip("spirit_exit") {
                    if (state == PetBehaviorState.SPIRIT_EXIT) {
                        state = PetBehaviorState.IDLE
                        listener.onTestClipChanged("idle_float")
                        scheduleNextAutoAction()
                        listener.onPlayClip("idle_float", null)
                    }
                }
            }
        }
    }

    fun triggerSemanticAction(actionId: String) {
        if (isScreenOff || isLandscapeYielded) return
        when (actionId) {
            "idle_float" -> {
                clearEdgeDock()
                roamPhase = RoamPhase.NONE
                roamPhaseElapsedMs = 0L
                if (isSleeping) {
                    listener.onSleepStateChanged(false)
                }
                state = PetBehaviorState.IDLE
                listener.onTestClipChanged("idle_float")
                scheduleNextAutoAction()
                listener.onPlayClip("idle_float", null)
            }
            "spirit_interact" -> {
                if (isSleeping) {
                    listener.onSleepStateChanged(false)
                    state = PetBehaviorState.IDLE
                }
                triggerSpiritInteraction()
            }
            "roam" -> {
                if (isSleeping) {
                    listener.onSleepStateChanged(false)
                    state = PetBehaviorState.IDLE
                }
                startRoam(forceManual = true)
            }
            "sleep_loop" -> toggleSleep()
            else -> playTestClip(actionId)
        }
    }

    fun playTestClip(clipName: String) {
        if (isScreenOff || isLandscapeYielded) return
        clearEdgeDock()
        edgeStayMs = 0L
        roamPhase = RoamPhase.NONE
        roamPhaseElapsedMs = 0L
        if (isSleeping) {
            listener.onSleepStateChanged(false)
        }
        state = PetBehaviorState.TEST_CLIP
        listener.onTestClipChanged(clipName)
        listener.onPlayClip(clipName) {
            if (state == PetBehaviorState.TEST_CLIP) {
                listener.onTestClipChanged(null)
                state = PetBehaviorState.IDLE
                scheduleNextAutoAction()
                listener.onPlayClip("idle_float", null)
            }
        }
    }

    fun toggleSleep() {
        if (isSleeping) {
            wakeUp()
        } else {
            enterSleep()
        }
    }

    fun enterSleep() {
        if (isSleeping) return
        clearEdgeDock()
        edgeStayMs = 0L
        roamPhase = RoamPhase.NONE
        roamPhaseElapsedMs = 0L
        state = PetBehaviorState.SLEEP_ENTER
        listener.onSleepStateChanged(true)
        listener.onPlayClip("sleep_enter") {
            if (state == PetBehaviorState.SLEEP_ENTER) {
                state = PetBehaviorState.SLEEP_LOOP
                listener.onPlayClip("sleep_loop", null)
            }
        }
    }

    fun wakeUp() {
        if (!isSleeping) return
        state = PetBehaviorState.SLEEP_WAKE
        listener.onSleepStateChanged(false)
        listener.onPlayClip("sleep_wake") {
            if (state == PetBehaviorState.SLEEP_WAKE) {
                state = PetBehaviorState.IDLE
                scheduleNextAutoAction()
                listener.onPlayClip("idle_float", null)
            }
        }
    }

    fun onSingleTap() {
        if (isSleeping) {
            wakeUp()
            return
        }
        if (dockSide != DockSide.NONE) {
            clearEdgeDock()
            state = PetBehaviorState.IDLE
            listener.onPlayClip("idle_float", null)
        }
        listener.onShowSpeech(null)
    }

    fun onDragStart() {
        clearEdgeDock()
        if (state == PetBehaviorState.TEST_CLIP) {
            listener.onTestClipChanged(null)
        }
        edgeStayMs = 0L
        roamPhase = RoamPhase.NONE
        roamPhaseElapsedMs = 0L
        if (!isSleeping) {
            state = PetBehaviorState.DRAGGING
            listener.onPlayClip("held_dangle", null)
        }
    }

    fun onDragEnd(willFling: Boolean) {
        if (isSleeping) return
        if (willFling) {
            state = PetBehaviorState.FLINGING
        } else {
            state = PetBehaviorState.IDLE
            scheduleNextAutoAction()
            listener.onPlayClip("idle_float", null)
        }
    }

    fun onFlingEnd() {
        if (state == PetBehaviorState.FLINGING) {
            state = PetBehaviorState.IDLE
            scheduleNextAutoAction()
            listener.onPlayClip("idle_float", null)
        }
    }

    fun setScreenOff(screenOff: Boolean) {
        if (isScreenOff == screenOff) return
        isScreenOff = screenOff
        listener.onAnimationPauseChanged(screenOff)
        if (!screenOff && !isLandscapeYielded) {
            scheduleNextAutoAction()
        }
    }

    fun setLandscape(landscape: Boolean) {
        isDeviceLandscape = landscape
        val shouldYield = landscape && landscapeAutoHideEnabled
        if (isLandscapeYielded == shouldYield) return
        isLandscapeYielded = shouldYield
        if (shouldYield) {
            clearEdgeDock()
            roamPhase = RoamPhase.NONE
            roamPhaseElapsedMs = 0L
            if (state == PetBehaviorState.ROAMING || state == PetBehaviorState.IDLE_VARIATION) {
                state = PetBehaviorState.IDLE
            }
        } else if (!isScreenOff) {
            scheduleNextAutoAction()
            if (!isSleeping) {
                listener.onPlayClip("idle_float", null)
            }
        }
        listener.onLandscapeYieldChanged(shouldYield)
    }

    private fun enterEdgeDock(side: DockSide) {
        dockSide = side
        edgeStayMs = 0L
        roamPhase = RoamPhase.NONE
        roamPhaseElapsedMs = 0L
        state = if (side == DockSide.LEFT) {
            PetBehaviorState.EDGE_DOCKED_LEFT
        } else {
            PetBehaviorState.EDGE_DOCKED_RIGHT
        }
        listener.onEdgeDockChanged(side)
        listener.onPlayClip("idle_float", null)
    }

    private fun clearEdgeDock() {
        if (dockSide != DockSide.NONE) {
            dockSide = DockSide.NONE
            listener.onEdgeDockChanged(DockSide.NONE)
        }
    }

    private fun triggerAutoChainAction() {
        val roamWeight = if (roamEnabled) 16 else 0
        val spiritWeight = if (autoSpiritEnabled) 6 else 0
        val entries = listOf(
            "idle_float" to 28,
            "float_sway" to 18,
            "happy_tilt" to 18,
            "sing_hum" to 12,
            "bow_curtsy" to 8,
            "spirit_interact" to spiritWeight,
            "roam" to roamWeight
        )
        val total = entries.sumOf { it.second }
        var roll = random.nextInt(total)
        var picked = "idle_float"
        for ((name, weight) in entries) {
            if (weight <= 0) continue
            if (roll < weight) {
                picked = name
                break
            }
            roll -= weight
        }

        when (picked) {
            "roam" -> startRoam()
            "spirit_interact" -> triggerSpiritInteraction()
            "idle_float" -> {
                scheduleNextAutoAction()
                listener.onPlayClip("idle_float", null)
            }
            else -> {
                // Play idle variation (sway/tilt/sing/curtsy) for 1 full cycle without interruption
                state = PetBehaviorState.IDLE_VARIATION
                listener.onPlayClip(picked) {
                    if (state == PetBehaviorState.IDLE_VARIATION) {
                        state = PetBehaviorState.IDLE
                        scheduleNextAutoAction()
                        listener.onPlayClip("idle_float", null)
                    }
                }
            }
        }
    }

    private fun pickRoamDirectionWithDeadZone(): RoamDirection {
        val candidates = RoamDirection.entries
        val picked = candidates[random.nextInt(candidates.size)]
        // Bias against immediate reversal when already facing one side (70% keep facing)
        return if (picked.facing != facing && random.nextFloat() < 0.45f) {
            candidates.filter { it.facing == facing }.random(random)
        } else {
            picked
        }
    }

    private fun scheduleNextAutoAction() {
        val cycleMs = idleCycleDurationMs.coerceAtLeast(1000L)
        val cycles = if (random.nextFloat() < 0.72f) 1 else 2
        nextAutoActionMs = cycleMs * cycles
    }

    companion object {
        const val EDGE_DOCK_DELAY_MS = 2000L
        const val DOCK_TILT_DEG = 45f

        /**
         * Returns rotation in degrees matching PC pet.py (_dock_tilt_for):
         * LEFT = +45 (clockwise, head tilts right into screen)
         * RIGHT = -45 (counter-clockwise, head tilts left into screen)
         */
        fun dockTiltDegrees(side: DockSide): Float = when (side) {
            DockSide.LEFT -> DOCK_TILT_DEG
            DockSide.RIGHT -> -DOCK_TILT_DEG
            DockSide.NONE -> 0f
        }

        fun computeEffectiveOpacity(
            baseOpacity: Float,
            clickThrough: Boolean,
            landscapeTranslucentActive: Boolean
        ): Float {
            val clamped = baseOpacity.coerceIn(0.3f, 1.0f)
            return when {
                landscapeTranslucentActive -> clamped * 0.38f
                clickThrough -> clamped * 0.72f
                else -> clamped
            }
        }

        private val SPIRIT_QUOTES = listOf(
            "月灵好像很喜欢你呢，正在你指尖附近转圈圈。",
            "嘘……月灵说今晚的月色特别温柔哦。",
            "小月灵跑过来凑热闹啦，要一起发呆吗？"
        )
    }
}

package com.columbina.pet.state

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class PetStateMachineTest {

    private class RecordingListener : PetStateMachine.Listener {
        val playedClips = mutableListOf<String>()
        var lastOnFinished: (() -> Unit)? = null
        var speechCount = 0
        var moveSteps = 0
        val dockHistory = mutableListOf<DockSide>()
        var lastSleeping: Boolean? = null
        var lastLandscapeYield: Boolean? = null
        var lastPaused: Boolean? = null

        override fun onPlayClip(clipName: String, onFinished: (() -> Unit)?) {
            playedClips.add(clipName)
            lastOnFinished = onFinished
        }

        override fun onShowSpeech(quoteOverride: String?) {
            speechCount++
        }

        override fun onMoveStep(dxPx: Float, dyPx: Float) {
            moveSteps++
        }

        override fun onEdgeDockChanged(side: DockSide) {
            dockHistory.add(side)
        }

        override fun onSleepStateChanged(sleeping: Boolean) {
            lastSleeping = sleeping
        }

        override fun onLandscapeYieldChanged(yielded: Boolean) {
            lastLandscapeYield = yielded
        }

        override fun onAnimationPauseChanged(paused: Boolean) {
            lastPaused = paused
        }

        var activeTestClip: String? = null
        override fun onTestClipChanged(clipName: String?) {
            activeTestClip = clipName
        }
    }

    @Test
    fun resolveFacingWithDeadZone_preventsJitterWithinThreshold() {
        val listener = RecordingListener()
        val sm = PetStateMachine(listener, Random(42))
        sm.start()
        // Default facing is RIGHT
        assertEquals(Facing.RIGHT, sm.facing)

        // Small negative delta inside dead-zone (24px) must NOT flip to LEFT
        assertEquals(Facing.RIGHT, sm.resolveFacingWithDeadZone(-15f, deadZonePx = 24f))

        // Large negative delta outside dead-zone flips to LEFT
        assertEquals(Facing.LEFT, sm.resolveFacingWithDeadZone(-30f, deadZonePx = 24f))
    }

    @Test
    fun edgeDock_triggersAfterTwoSecondsAndClearsOnTap() {
        val listener = RecordingListener()
        val sm = PetStateMachine(listener, Random(1))
        sm.start()

        sm.updateEdgeProximity(nearLeft = true, nearRight = false)
        sm.tick(1500L)
        assertEquals(PetBehaviorState.IDLE, sm.state)
        assertEquals(DockSide.NONE, sm.dockSide)

        // Reach 2000ms threshold -> dock left
        sm.tick(500L)
        assertEquals(PetBehaviorState.EDGE_DOCKED_LEFT, sm.state)
        assertEquals(DockSide.LEFT, sm.dockSide)
        assertEquals(DockSide.LEFT, listener.dockHistory.last())

        // Single tap restores normal facing & triggers speech
        sm.onSingleTap()
        assertEquals(PetBehaviorState.IDLE, sm.state)
        assertEquals(DockSide.NONE, sm.dockSide)
        assertEquals(1, listener.speechCount)
    }

    @Test
    fun crescentSleep_suspendsRoamAndDock_andResumesAfterWake() {
        val listener = RecordingListener()
        val sm = PetStateMachine(listener, Random(7))
        sm.start()

        sm.enterSleep()
        assertEquals(PetBehaviorState.SLEEP_ENTER, sm.state)
        assertTrue(sm.isSleeping)
        assertEquals(true, listener.lastSleeping)
        assertEquals("sleep_enter", listener.playedClips.last())

        // Complete sleep_enter -> transitions to sleep_loop
        listener.lastOnFinished?.invoke()
        assertEquals(PetBehaviorState.SLEEP_LOOP, sm.state)
        assertEquals("sleep_loop", listener.playedClips.last())

        // Even at edge for 3s or calling startRoam(), sleep suspends both
        sm.updateEdgeProximity(nearLeft = false, nearRight = true)
        sm.tick(3000L)
        sm.startRoam(RoamDirection.LEFT)
        assertEquals(PetBehaviorState.SLEEP_LOOP, sm.state)
        assertEquals(0, listener.moveSteps)

        // Wake up -> sleep_wake -> complete -> idle_float & roam works again
        sm.wakeUp()
        assertEquals(PetBehaviorState.SLEEP_WAKE, sm.state)
        assertEquals(false, listener.lastSleeping)
        assertEquals("sleep_wake", listener.playedClips.last())

        listener.lastOnFinished?.invoke()
        assertEquals(PetBehaviorState.IDLE, sm.state)
        assertFalse(sm.isSleeping)
        assertEquals("idle_float", listener.playedClips.last())

        sm.startRoam(RoamDirection.LEFT)
        assertEquals(PetBehaviorState.ROAMING, sm.state)
    }

    @Test
    fun landscapeYield_pausesAndRestoresOnPortrait() {
        val listener = RecordingListener()
        val sm = PetStateMachine(listener, Random(3))
        sm.landscapeAutoHideEnabled = true
        sm.start()
        sm.startRoam(RoamDirection.RIGHT)
        assertEquals(PetBehaviorState.ROAMING, sm.state)

        sm.setLandscape(true)
        assertTrue(sm.isLandscapeYielded)
        assertEquals(true, listener.lastLandscapeYield)
        assertEquals(PetBehaviorState.IDLE, sm.state)

        // Tick while yielded does not roam
        sm.tick(500L)
        assertEquals(0, listener.moveSteps)

        sm.setLandscape(false)
        assertFalse(sm.isLandscapeYielded)
        assertEquals(false, listener.lastLandscapeYield)
        assertEquals("idle_float", listener.playedClips.last())
    }

    @Test
    fun roamSequence_turnsInPlaceBeforeMoving_thenExitsBackToIdle() {
        val listener = RecordingListener()
        val sm = PetStateMachine(listener, Random(9))
        sm.start()

        // 1. Trigger LEFT roam -> must play run_left_enter and stay stationary during first 1670ms
        sm.startRoam(RoamDirection.LEFT)
        assertEquals(PetBehaviorState.ROAMING, sm.state)
        assertEquals(RoamPhase.ENTER, sm.roamPhase)
        assertEquals("run_left_enter", listener.playedClips.last())

        sm.tick(1000L)
        assertEquals(0, listener.moveSteps) // Still turning in place
        sm.tick(600L)
        assertEquals(0, listener.moveSteps) // Total 1600ms < 1670ms, still turning

        // 2. Past 1670ms -> begins moving left
        sm.tick(200L) // Total 1800ms > 1670ms
        assertTrue(listener.moveSteps > 0)

        // 3. run_left_enter finishes -> transitions to run_left_exit
        val stepsAtEnterEnd = listener.moveSteps
        listener.lastOnFinished?.invoke()
        assertEquals(RoamPhase.EXIT, sm.roamPhase)
        assertEquals("run_left_exit", listener.playedClips.last())

        // Moves during exit cruise/deceleration (< 2400ms), then stops for turn-back-to-front
        sm.tick(500L)
        assertTrue(listener.moveSteps > stepsAtEnterEnd)
        sm.tick(2000L) // Total 2500ms >= 2400ms -> stationary turn-back
        val stepsAfterStop = listener.moveSteps
        sm.tick(500L)
        assertEquals(stepsAfterStop, listener.moveSteps)

        // 4. run_left_exit finishes -> returns to IDLE & idle_float
        listener.lastOnFinished?.invoke()
        assertEquals(PetBehaviorState.IDLE, sm.state)
        assertEquals(RoamPhase.NONE, sm.roamPhase)
        assertEquals("idle_float", listener.playedClips.last())
    }

    @Test
    fun dockTiltDegrees_matchesPcSignConvention_leftPositiveRightNegative() {
        assertEquals(45f, PetStateMachine.dockTiltDegrees(DockSide.LEFT), 0.01f)
        assertEquals(-45f, PetStateMachine.dockTiltDegrees(DockSide.RIGHT), 0.01f)
        assertEquals(0f, PetStateMachine.dockTiltDegrees(DockSide.NONE), 0.01f)
    }

    @Test
    fun edgeDockToggleOff_preventsDockingAndExitsActiveDock() {
        val listener = RecordingListener()
        val sm = PetStateMachine(listener, Random(11))
        sm.start()

        // Disabled -> 3s at edge does not dock
        sm.edgeDockEnabled = false
        sm.updateEdgeProximity(nearLeft = true, nearRight = false)
        sm.tick(3000L)
        assertEquals(DockSide.NONE, sm.dockSide)
        assertEquals(PetBehaviorState.IDLE, sm.state)

        // Re-enable -> 2s docks; then disable -> immediately clears dock
        sm.edgeDockEnabled = true
        sm.tick(2000L)
        assertEquals(DockSide.LEFT, sm.dockSide)

        sm.edgeDockEnabled = false
        assertEquals(DockSide.NONE, sm.dockSide)
        assertEquals(PetBehaviorState.IDLE, sm.state)
        assertEquals("idle_float", listener.playedClips.last())
    }

    @Test
    fun idleRhythm_isShortenedAndTransitionsAreNotCutOffByTick() {
        val listener = RecordingListener()
        val sm = PetStateMachine(listener, Random(5), idleCycleDurationMs = 3900L)
        sm.start()
        assertTrue(sm.nextAutoActionMs == 3900L || sm.nextAutoActionMs == 7800L)

        // Trigger spirit interaction and tick past idle interval -> must stay SPIRIT_ENTER until callback
        sm.triggerSpiritInteraction()
        assertEquals(PetBehaviorState.SPIRIT_ENTER, sm.state)
        sm.tick(6000L)
        assertEquals(PetBehaviorState.SPIRIT_ENTER, sm.state)

        listener.lastOnFinished?.invoke()
        assertEquals(PetBehaviorState.SPIRIT_EXIT, sm.state)
        sm.tick(6000L)
        assertEquals(PetBehaviorState.SPIRIT_EXIT, sm.state)

        listener.lastOnFinished?.invoke()
        assertEquals(PetBehaviorState.IDLE, sm.state)
    }

    @Test
    fun idleVariation_isNotInterruptedByTicksOrEdgeDockUntilOnFinishedCallback() {
        val listener = RecordingListener()
        // Seed chosen so auto-chain picks an idle variation (not idle_float / roam / spirit)
        val sm = PetStateMachine(listener, Random(123))
        sm.autoSpiritEnabled = false
        sm.roamEnabled = false
        sm.start()

        // Advance past nextAutoActionMs until an IDLE_VARIATION is picked
        var safety = 0
        while (sm.state == PetBehaviorState.IDLE && safety < 20) {
            sm.tick(6000L)
            safety++
        }
        assertEquals(PetBehaviorState.IDLE_VARIATION, sm.state)
        val activeVariationClip = listener.playedClips.last()

        // Even with edge proximity >= 2s and large ticks, IDLE_VARIATION must NOT be interrupted
        sm.updateEdgeProximity(nearLeft = true, nearRight = false)
        sm.tick(10_000L)
        assertEquals(PetBehaviorState.IDLE_VARIATION, sm.state)
        assertEquals(DockSide.NONE, sm.dockSide)
        assertEquals(activeVariationClip, listener.playedClips.last())

        // Only after onFinished callback does it return to IDLE & idle_float
        listener.lastOnFinished?.invoke()
        assertEquals(PetBehaviorState.IDLE, sm.state)
        assertEquals("idle_float", listener.playedClips.last())
    }

    @Test
    fun playTestClip_isNotInterruptedByTicks_andReturnsToIdleAfterCompletion() {
        val listener = RecordingListener()
        val sm = PetStateMachine(listener, Random(42), idleCycleDurationMs = 3900L)
        sm.start()

        sm.playTestClip("bow_curtsy")
        assertEquals(PetBehaviorState.TEST_CLIP, sm.state)
        assertEquals("bow_curtsy", listener.activeTestClip)
        assertEquals("bow_curtsy", listener.playedClips.last())

        // Ticks & edge proximity must not interrupt TEST_CLIP
        sm.updateEdgeProximity(nearLeft = true, nearRight = false)
        sm.tick(10_000L)
        assertEquals(PetBehaviorState.TEST_CLIP, sm.state)
        assertEquals(DockSide.NONE, sm.dockSide)

        // Completion callback clears test state & returns to idle_float
        listener.lastOnFinished?.invoke()
        assertEquals(PetBehaviorState.IDLE, sm.state)
        assertEquals(null, listener.activeTestClip)
        assertEquals("idle_float", listener.playedClips.last())
    }

    @Test
    fun landscapeTranslucent_onlyDimsWhenEnabledAndDeviceIsLandscape() {
        val listener = RecordingListener()
        val sm = PetStateMachine(listener, Random(15))
        sm.start()

        // Default landscapeTranslucentEnabled is false -> entering landscape keeps full opacity
        assertFalse(sm.landscapeTranslucentEnabled)
        sm.setLandscape(true)
        assertTrue(sm.isDeviceLandscape)
        assertFalse(sm.isLandscapeTranslucentActive)
        assertEquals(
            0.9f,
            PetStateMachine.computeEffectiveOpacity(0.9f, clickThrough = false, sm.isLandscapeTranslucentActive),
            0.001f
        )

        // Enabling landscapeTranslucentEnabled while already in landscape immediately activates dimming
        sm.landscapeTranslucentEnabled = true
        assertTrue(sm.isLandscapeTranslucentActive)
        assertEquals(
            0.9f * 0.38f,
            PetStateMachine.computeEffectiveOpacity(0.9f, clickThrough = false, sm.isLandscapeTranslucentActive),
            0.001f
        )

        // Returning to portrait restores normal opacity
        sm.setLandscape(false)
        assertFalse(sm.isLandscapeTranslucentActive)
        assertEquals(
            0.9f,
            PetStateMachine.computeEffectiveOpacity(0.9f, clickThrough = false, sm.isLandscapeTranslucentActive),
            0.001f
        )
    }

    @Test
    fun landscapeWithRetreatDisabled_allowsNormalActionsAndRoaming() {
        val listener = RecordingListener()
        val sm = PetStateMachine(listener, Random(21), idleCycleDurationMs = 3900L)
        sm.start()

        // Default landscapeAutoHideEnabled is false -> entering landscape must NOT yield
        assertFalse(sm.landscapeAutoHideEnabled)
        sm.setLandscape(true)
        assertTrue(sm.isDeviceLandscape)
        assertFalse(sm.isLandscapeYielded)

        // Random ticks in landscape still trigger auto-chain actions & roaming
        sm.tick(8000L)
        assertTrue(listener.playedClips.size > 1)

        sm.startRoam(RoamDirection.RIGHT)
        assertEquals(PetBehaviorState.ROAMING, sm.state)

        // Turning retreat ON yields, then turning it OFF in landscape immediately resumes
        sm.landscapeAutoHideEnabled = true
        assertTrue(sm.isLandscapeYielded)
        sm.landscapeAutoHideEnabled = false
        assertFalse(sm.isLandscapeYielded)
        assertEquals("idle_float", listener.playedClips.last())
    }
}

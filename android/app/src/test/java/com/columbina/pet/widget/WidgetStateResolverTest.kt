package com.columbina.pet.widget

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WidgetStateResolverTest {

    private val sampleQuotes = listOf("台词A", "台词B", "台词C")

    @Test
    fun floatingOut_showsEmptyMoonAndRecallButton() {
        val state = WidgetStateResolver.resolve(
            isFloatingOut = true,
            hourOfDay = 14,
            batteryPercent = 80,
            poseIndex = 1,
            quotes = sampleQuotes
        )
        assertTrue(state.isFloatingOut)
        assertEquals(WidgetPose.MOON_EMPTY, state.pose)
        assertEquals("召回小窝", state.buttonLabel)
        assertEquals("哥伦比娅出去散步啦，月灵看家中~", state.quote)
    }

    @Test
    fun lowBattery_overridesRestingPoseWithSleepAndCareQuote() {
        val state = WidgetStateResolver.resolve(
            isFloatingOut = false,
            hourOfDay = 14,
            batteryPercent = 15,
            poseIndex = 2,
            quotes = sampleQuotes
        )
        assertFalse(state.isFloatingOut)
        assertEquals(WidgetPose.SLEEP, state.pose)
        assertEquals("放出来玩", state.buttonLabel)
        assertTrue(state.quote.contains("电量"))
    }

    @Test
    fun lateNight_showsCrescentSleepPoseAndNightQuote() {
        val state23 = WidgetStateResolver.resolve(
            isFloatingOut = false,
            hourOfDay = 23,
            batteryPercent = 90,
            poseIndex = 0,
            quotes = sampleQuotes
        )
        assertEquals(WidgetPose.SLEEP, state23.pose)
        assertTrue(state23.quote.contains("夜深"))

        val state3 = WidgetStateResolver.resolve(
            isFloatingOut = false,
            hourOfDay = 3,
            batteryPercent = 90,
            poseIndex = 0,
            quotes = sampleQuotes
        )
        assertEquals(WidgetPose.SLEEP, state3.pose)
    }

    @Test
    fun daytimeResting_cyclesAcrossFivePosesAndQuotes() {
        val s0 = WidgetStateResolver.resolve(false, 12, 85, 0, sampleQuotes)
        val s1 = WidgetStateResolver.resolve(false, 12, 85, 1, sampleQuotes)
        val s2 = WidgetStateResolver.resolve(false, 12, 85, 2, sampleQuotes)
        assertEquals(WidgetPose.IDLE, s0.pose)
        assertEquals("台词A", s0.quote)
        assertEquals(WidgetPose.HAPPY, s1.pose)
        assertEquals("台词B", s1.quote)
        assertEquals(WidgetPose.SPIRIT, s2.pose)
        assertEquals("台词C", s2.quote)
    }
}

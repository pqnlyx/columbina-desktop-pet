package com.columbina.pet.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateCheckerTest {

    @Test
    fun parseSemver_handlesPrefixAndPrerelease() {
        assertEquals(Triple(2, 0, 0), UpdateChecker.parseSemver("v2.0.0"))
        assertEquals(Triple(2, 1, 3), UpdateChecker.parseSemver("V2.1.3-beta.1"))
        assertEquals(Triple(2, 4, 0), UpdateChecker.parseSemver("2.4"))
    }

    @Test
    fun isNewerVersion_comparesSemantically() {
        assertFalse(UpdateChecker.isNewerVersion(UpdateChecker.APP_VERSION, "v2.0.0"))
        assertFalse(UpdateChecker.isNewerVersion("2.0.0", "1.9.9"))
        assertTrue(UpdateChecker.isNewerVersion("2.0.0", "v2.0.1"))
        assertTrue(UpdateChecker.isNewerVersion("2.0.0", "v2.1.0"))
        assertTrue(UpdateChecker.isNewerVersion("2.0.0", "3.0.0"))
    }
}

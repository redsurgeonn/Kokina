package com.kisisel.maruzkalma.domain.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VersionComparatorTest {

    @Test
    fun `v0_10 is newer than v0_9`() {
        assertTrue(VersionComparator.isNewer("v0.10", "0.9"))
        assertTrue(VersionComparator.isNewer("v0.10", "v0.9"))
        assertFalse(VersionComparator.isNewer("v0.9", "0.10"))
    }

    @Test
    fun `v0_9_1 is newer than v0_9`() {
        assertTrue(VersionComparator.isNewer("v0.9.1", "0.9"))
        assertFalse(VersionComparator.isNewer("v0.9", "0.9.1"))
    }

    @Test
    fun `equal versions return zero and are not newer`() {
        assertEquals(0, VersionComparator.compare("v0.9", "0.9"))
        assertEquals(0, VersionComparator.compare("v0.9.0", "0.9"))
        assertFalse(VersionComparator.isNewer("v0.9", "0.9"))
        assertFalse(VersionComparator.isNewer("", "0.9"))
    }
}

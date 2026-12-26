package com.miahina.ongekimai

import org.junit.Assert.assertEquals
import org.junit.Test

class IntimacyCalculatorTest {
    @Test
    fun getPointsForLevel_handlesNegativeAndStandardRanges() {
        assertEquals(0.0, IntimacyCalculator.getPointsForLevel(-1), 0.0001)
        assertEquals(6.0, IntimacyCalculator.getPointsForLevel(0), 0.0001)
        assertEquals(12.0, IntimacyCalculator.getPointsForLevel(10), 0.0001)
        assertEquals(22.8, IntimacyCalculator.getPointsForLevel(600), 0.0001)
        assertEquals(31.2, IntimacyCalculator.getPointsForLevel(700), 0.0001)
        assertEquals(22.8, IntimacyCalculator.getPointsForLevel(800), 0.0001)
        assertEquals(31.2, IntimacyCalculator.getPointsForLevel(1000), 0.0001)
    }

    @Test
    fun calculateRequiredPoints_returnsZeroWhenAtOrAboveGoal() {
        assertEquals(0.0, IntimacyCalculator.calculateRequiredPoints(800, 800), 0.0001)
        assertEquals(0.0, IntimacyCalculator.calculateRequiredPoints(900, 800), 0.0001)
        assertEquals(60.0, IntimacyCalculator.calculateRequiredPoints(0, 10), 0.0001)
    }

    @Test
    fun calculateRequiredItems_optimizesBundleAndHandlesNonPositive() {
        assertEquals(IntimacyCalculator.ItemRequirement(0, 0, 0, 0), IntimacyCalculator.calculateRequiredItems(0.0))
        assertEquals(IntimacyCalculator.ItemRequirement(0, 0, 0, 0), IntimacyCalculator.calculateRequiredItems(-5.0))
        assertEquals(IntimacyCalculator.ItemRequirement(0, 1, 0, 2500), IntimacyCalculator.calculateRequiredItems(18.0))
        assertEquals(IntimacyCalculator.ItemRequirement(1, 0, 0, 20000), IntimacyCalculator.calculateRequiredItems(160.0))
        assertEquals(IntimacyCalculator.ItemRequirement(1, 0, 1, 20900), IntimacyCalculator.calculateRequiredItems(201.0))
    }
}

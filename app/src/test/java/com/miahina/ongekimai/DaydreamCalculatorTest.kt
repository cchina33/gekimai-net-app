package com.miahina.ongekimai

import org.junit.Assert.assertEquals
import org.junit.Test

class DaydreamCalculatorTest {
    @Test
    fun calculate_returnsExpectedTotalsAndRemaining() {
        assertEquals(DaydreamCalculator.CalculationResult(43000, 43000), DaydreamCalculator.calculate(0, 0))
        assertEquals(DaydreamCalculator.CalculationResult(38000, 33000), DaydreamCalculator.calculate(1, 5000))
        assertEquals(DaydreamCalculator.CalculationResult(33000, 0), DaydreamCalculator.calculate(2, 40000))
        assertEquals(DaydreamCalculator.CalculationResult(27000, 7000), DaydreamCalculator.calculate(3, 20000))
        assertEquals(DaydreamCalculator.CalculationResult(20000, 15000), DaydreamCalculator.calculate(4, 5000))
        assertEquals(DaydreamCalculator.CalculationResult(10000, 1000), DaydreamCalculator.calculate(5, 9000))
        assertEquals(DaydreamCalculator.CalculationResult(0, 0), DaydreamCalculator.calculate(6, 5000))
    }

    @Test
    fun calculate_clampsNegativeInputs() {
        assertEquals(DaydreamCalculator.CalculationResult(43000, 43000), DaydreamCalculator.calculate(-2, -100))
    }
}

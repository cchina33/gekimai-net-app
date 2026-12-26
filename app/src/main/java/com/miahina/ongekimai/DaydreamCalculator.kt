package com.miahina.ongekimai

/**
 * デイドリーム・フェアリーズからエンジェルズ獲得までに必要なジュエル数の計算ロジック。
 */
object DaydreamCalculator {

    data class CalculationResult(
        val requiredTotal: Int,
        val remaining: Int
    )

    // 1枚目: 5,000, 2枚目: 5,000, 3枚目: 6,000, 4枚目: 7,000, 5枚目: 10,000
    // エンジェルズ 1枚目: 10,000 (フェアリーズ5枚が必要)
    fun calculate(fairyCount: Int, currentJewels: Int): CalculationResult {
        val clampedCount = fairyCount.coerceAtLeast(0)
        val clampedJewels = currentJewels.coerceAtLeast(0)

        val requiredTotal = when (clampedCount) {
            0 -> 5000 + 5000 + 6000 + 7000 + 10000 + 10000
            1 -> 5000 + 6000 + 7000 + 10000 + 10000
            2 -> 6000 + 7000 + 10000 + 10000
            3 -> 7000 + 10000 + 10000
            4 -> 10000 + 10000
            5 -> 10000
            else -> 0
        }

        val remaining = (requiredTotal - clampedJewels).coerceAtLeast(0)
        return CalculationResult(requiredTotal = requiredTotal, remaining = remaining)
    }
}

package com.mstarzak.xmeter

object AnsiLumensCalculator {
    @JvmRecord
    data class Result(
        val averageLux: Double,
        val lumens: Double,
        val minimumLux: Double,
        val maximumLux: Double,
        val uniformityPercent: Double,
    )

    @JvmStatic
    fun calculate(widthMetres: Double, heightMetres: Double, lux: DoubleArray): Result {
        require(widthMetres > 0 && heightMetres > 0) { "Image dimensions must be greater than zero" }
        require(lux.size == 9) { "Nine readings are required" }
        require(lux.all { it.isFinite() && it >= 0 }) { "Readings must be finite and non-negative" }

        val average = lux.average()
        val minimum = lux.min()
        val maximum = lux.max()
        return Result(
            averageLux = average,
            lumens = average * widthMetres * heightMetres,
            minimumLux = minimum,
            maximumLux = maximum,
            uniformityPercent = if (maximum > 0) 100.0 * minimum / maximum else 0.0,
        )
    }
}

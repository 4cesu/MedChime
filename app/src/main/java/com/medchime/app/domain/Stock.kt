package com.medchime.app.domain

import com.medchime.app.data.Medicine
import com.medchime.app.data.Pattern
import kotlin.math.floor

data class StockLeft(val text: String, val low: Boolean)

fun amountText(value: Double): String =
    if (value == floor(value) && value < 1e9) value.toLong().toString() else "%.2f".format(java.util.Locale.ROOT, value).trimEnd('0').trimEnd('.')

private fun Medicine.usePerDay(): Double = times.size * amount * when (pattern) {
    Pattern.DAILY -> 1.0
    Pattern.WEEKDAYS -> weekdays.size / 7.0
    Pattern.INTERVAL -> 1.0 / intervalDays.coerceAtLeast(1)
    Pattern.AS_NEEDED -> 0.0
}

/** Null when the user does not count this medicine. */
fun Medicine.stockLeft(): StockLeft? {
    val left = stock ?: return null
    val perDay = usePerDay()
    if (perDay <= 0) return StockLeft("${amountText(left)} left", left <= refillAt)
    val days = floor(left / perDay + 1e-9).toLong()
    return StockLeft(if (days == 1L) "1 day left" else "$days days left", days <= refillAt)
}

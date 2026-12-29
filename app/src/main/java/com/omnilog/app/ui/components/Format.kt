package com.omnilog.app.ui.components

import androidx.annotation.StringRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BakeryDining
import androidx.compose.material.icons.rounded.DinnerDining
import androidx.compose.material.icons.rounded.LunchDining
import androidx.compose.material.icons.rounded.Icecream
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import com.omnilog.app.R
import com.omnilog.app.domain.Meal
import java.text.DecimalFormatSymbols
import java.text.NumberFormat
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlin.math.roundToLong

fun Number.grouped(): String = NumberFormat.getIntegerInstance().format(toDouble().roundToLong())

/** Up to one decimal, no trailing zero: 80, 82.5 */
fun Double.short(maxDecimals: Int = 1): String =
    NumberFormat.getNumberInstance().apply { maximumFractionDigits = maxDecimals }.format(this)

/** Bodyweight, always with two decimals: 83.90 */
fun Double.kilos(): String =
    NumberFormat.getNumberInstance().apply { minimumFractionDigits = 2; maximumFractionDigits = 2 }.format(this)

/** Same as [short], without grouping, for text fields. */
fun Double.forInput(maxDecimals: Int = 1): String =
    NumberFormat.getNumberInstance().apply { maximumFractionDigits = maxDecimals; isGroupingUsed = false }.format(this)

/** 940, 8.2k, 12k */
fun Double.compact(): String = when {
    this < 1_000 -> grouped()
    this < 10_000 -> (this / 1_000).short() + "k"
    this < 1_000_000 -> (this / 1_000).grouped() + "k"
    else -> (this / 1_000_000).short() + "M"
}

/** Accepts both decimal separators, whatever the phone's language. */
fun String.toNumber(): Double? = trim().replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0 }

fun String.filterNumber(decimal: Boolean): String {
    val separator = DecimalFormatSymbols.getInstance().decimalSeparator
    var seen = false
    return buildString {
        for (c in this@filterNumber) when {
            c.isDigit() -> append(c)
            decimal && !seen && (c == '.' || c == ',') -> { append(separator); seen = true }
        }
    }.take(7)
}

private val dayFormat get() = DateTimeFormatter.ofPattern("EEEE, d MMMM")

@Composable
fun LocalDate.title(): String {
    val today = LocalDate.now()
    return when (this) {
        today -> stringResource(R.string.today)
        today.minusDays(1) -> stringResource(R.string.yesterday)
        else -> format(DateTimeFormatter.ofPattern("EEEE"))
    }
}

fun LocalDate.full(): String = if (year == LocalDate.now().year) format(dayFormat)
else format(DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG))

@get:StringRes
val Meal.label: Int
    get() = when (this) {
        Meal.BREAKFAST -> R.string.breakfast
        Meal.LUNCH -> R.string.lunch
        Meal.DINNER -> R.string.dinner
        Meal.SNACK -> R.string.snacks
    }

val Meal.icon: ImageVector
    get() = when (this) {
        Meal.BREAKFAST -> Icons.Rounded.BakeryDining
        Meal.LUNCH -> Icons.Rounded.LunchDining
        Meal.DINNER -> Icons.Rounded.DinnerDining
        Meal.SNACK -> Icons.Rounded.Icecream
    }

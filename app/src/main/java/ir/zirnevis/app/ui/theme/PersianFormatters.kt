package ir.zirnevis.app.ui.theme

fun String.toPersianDigits(): String {
    val sb = StringBuilder(length)
    for (ch in this) {
        sb.append(
            when (ch) {
                '0' -> '۰'
                '1' -> '۱'
                '2' -> '۲'
                '3' -> '۳'
                '4' -> '۴'
                '5' -> '۵'
                '6' -> '۶'
                '7' -> '۷'
                '8' -> '۸'
                '9' -> '۹'
                else -> ch
            }
        )
    }
    return sb.toString()
}

fun Int.toPersian(): String = toString().toPersianDigits()

fun formatPersianPercent(percent: Int): String = "${percent.coerceIn(0, 100)}٪".toPersianDigits()

fun formatElapsedPersian(seconds: Int): String {
    val safe = seconds.coerceAtLeast(0)
    val min = safe / 60
    val sec = safe % 60
    return String.format(java.util.Locale.US, "%02d:%02d", min, sec).toPersianDigits()
}

fun formatMbDecimal(bytes: Long): String {
    val mb = bytes / 1_000_000.0
    return String.format(java.util.Locale.US, "%.0f", mb).toPersianDigits()
}

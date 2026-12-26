package ru.siriusbiotech.app.data

/**
 * Formats Russian phone input as +7 (999)-123-45-67 while typing/pasting.
 * Accepts digits, leading 7 or 8, and strips other characters.
 */
fun formatPhoneInput(raw: String): String {
    var digits = raw.filter { it.isDigit() }
    if (digits.startsWith("8")) digits = "7" + digits.drop(1)
    if (digits.startsWith("7")) digits = digits.drop(1)
    digits = digits.take(10)
    if (digits.isEmpty()) return ""
    val area = digits.take(3)
    val part1 = digits.drop(3).take(3)
    val part2 = digits.drop(6).take(2)
    val part3 = digits.drop(8).take(2)
    return buildString {
        append("+7 (")
        append(area)
        if (part1.isEmpty()) {
            if (digits.length == 3) append(")")
        } else {
            append(")-")
            append(part1)
            if (part2.isNotEmpty()) {
                append("-")
                append(part2)
            }
            if (part3.isNotEmpty()) {
                append("-")
                append(part3)
            }
        }
    }
}

fun formatPhoneDisplay(raw: String): String {
    val clean = raw.trim()
    if (clean.isEmpty()) return ""
    return formatPhoneInput(clean).ifBlank { clean }
}

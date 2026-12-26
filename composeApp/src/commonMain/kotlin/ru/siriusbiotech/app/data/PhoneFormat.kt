package ru.siriusbiotech.app.data

/** Country calling code (digits only, without '+') and national number (digits only). */
data class PhoneParts(
    val countryCode: String,
    val nationalDigits: String,
)

fun phoneDigits(raw: String): String = raw.filter { it.isDigit() }

fun looksLikeFullPhoneInput(raw: String): Boolean {
    val digits = phoneDigits(raw)
    val startsPlus = raw.trimStart().startsWith("+")
    return (startsPlus && digits.length >= 11) ||
        ((digits.startsWith("7") || digits.startsWith("8")) && digits.length >= 11)
}

/** Parses old and new phone formats into country code + national digits for the split editor. */
fun parsePhoneParts(raw: String): PhoneParts {
    val trimmed = raw.trim()
    val digits = phoneDigits(trimmed)
    if (digits.isEmpty()) return PhoneParts("7", "")
    if (trimmed.startsWith("+")) {
        return when {
            digits.startsWith("7") -> PhoneParts("7", digits.drop(1).take(10))
            digits.startsWith("375") -> PhoneParts("375", digits.drop(3).take(10))
            digits.startsWith("380") -> PhoneParts("380", digits.drop(3).take(10))
            digits.startsWith("994") -> PhoneParts("994", digits.drop(3).take(10))
            digits.length > 10 -> {
                val codeLength = when {
                    digits.startsWith("1") -> 1
                    digits.length <= 11 -> 2
                    else -> 3
                }.coerceAtMost(3)
                PhoneParts(digits.take(codeLength), digits.drop(codeLength).take(10))
            }
            else -> PhoneParts("7", digits.take(10))
        }
    }
    if ((digits.startsWith("8") || digits.startsWith("7")) && digits.length >= 11) {
        return PhoneParts("7", digits.drop(1).take(10))
    }
    if (digits.length > 10) return PhoneParts("7", digits.takeLast(10))
    return PhoneParts("7", digits)
}

/** Formats national digits as 123-456-78-90 while typing. */
fun formatPhoneNationalInput(raw: String): String {
    val digits = phoneDigits(raw).take(10)
    if (digits.isEmpty()) return ""
    val part1 = digits.take(3)
    val part2 = digits.drop(3).take(3)
    val part3 = digits.drop(6).take(2)
    val part4 = digits.drop(8).take(2)
    return buildString {
        append(part1)
        if (part2.isNotEmpty()) {
            append("-")
            append(part2)
        }
        if (part3.isNotEmpty()) {
            append("-")
            append(part3)
        }
        if (part4.isNotEmpty()) {
            append("-")
            append(part4)
        }
    }
}

fun formatPhoneCountryInput(raw: String): String = phoneDigits(raw).take(3)

fun updatePhoneCountry(raw: String, currentNationalDigits: String): PhoneParts {
    if (looksLikeFullPhoneInput(raw)) {
        val parts = parsePhoneParts(raw)
        return parts.copy(nationalDigits = parts.nationalDigits.take(10))
    }
    return PhoneParts(formatPhoneCountryInput(raw), currentNationalDigits)
}

fun updatePhoneNational(raw: String, currentCountryCode: String): PhoneParts {
    if (looksLikeFullPhoneInput(raw)) {
        val parts = parsePhoneParts(raw)
        return PhoneParts(
            countryCode = parts.countryCode.ifBlank { currentCountryCode },
            nationalDigits = parts.nationalDigits.take(10),
        )
    }
    return PhoneParts(currentCountryCode, phoneDigits(raw).take(10))
}

fun formatPhoneStorage(countryCode: String, nationalDigits: String): String {
    val country = phoneDigits(countryCode).ifBlank { "7" }
    val national = phoneDigits(nationalDigits)
    if (national.isEmpty()) return ""
    return "+$country$national"
}

fun formatPhoneDisplay(raw: String): String {
    val clean = raw.trim()
    if (clean.isEmpty()) return ""
    val parts = parsePhoneParts(clean)
    if (parts.nationalDigits.isEmpty()) return "+${parts.countryCode}"
    return "+${parts.countryCode} ${formatPhoneNationalInput(parts.nationalDigits)}"
}

// Backwards-compatible helper for any remaining callers.
fun formatPhoneInput(raw: String): String = formatPhoneDisplay(raw)

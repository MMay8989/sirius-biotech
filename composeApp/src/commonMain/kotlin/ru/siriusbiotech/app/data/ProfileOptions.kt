package ru.siriusbiotech.app.data

val ONBOARDING_CATEGORIES = listOf(
    "Сотрудник научно-образовательной организации",
    "Студент",
    "Сотрудник коммерческой организации или НКО",
    "Спикер",
    "Партнёр",
    "Организатор",
)

val BIOPHARMA_INTERESTS = listOf(
    "Генная терапия",
    "CAR-T",
    "CRISPR",
    "мРНК",
    "AAV-векторы",
    "Липидные наночастицы",
    "Онкология",
    "Гематология",
    "Иммунология",
    "Иммунотерапия",
    "Моноклональные антитела",
    "Вакцины",
    "Клеточные технологии",
    "Регенеративная медицина",
    "Доклиника",
    "Клинические исследования",
    "Биоинформатика",
    "Поиск лекарств",
    "Биомаркеры",
    "Фармакокинетика",
    "Биосимиляры",
    "GMP-производство",
    "Редкие заболевания",
    "Нейронауки",
    "Метаболическая терапия",
    "Трансфер технологий",
    "Партнёрство",
    "Инвестиции",
    "Стартапы",
)

fun normalizeProfileCategory(raw: String): String {
    val value = raw.trim()
    if (value in ONBOARDING_CATEGORIES) return value
    return when {
        value.contains("научно-образователь", ignoreCase = true) || value.contains("научный сотрудник", ignoreCase = true) ->
            ONBOARDING_CATEGORIES[0]
        value.contains("студент", ignoreCase = true) -> ONBOARDING_CATEGORIES[1]
        value.contains("коммерческ", ignoreCase = true) || value.contains("нко", ignoreCase = true) ||
            value.contains("основател", ignoreCase = true) || value.contains("врач", ignoreCase = true) -> ONBOARDING_CATEGORIES[2]
        value.contains("спикер", ignoreCase = true) -> ONBOARDING_CATEGORIES[3]
        value.contains("партн", ignoreCase = true) || value.contains("инвестор", ignoreCase = true) -> ONBOARDING_CATEGORIES[4]
        value.contains("организатор", ignoreCase = true) -> ONBOARDING_CATEGORIES[5]
        else -> ONBOARDING_CATEGORIES[2]
    }
}

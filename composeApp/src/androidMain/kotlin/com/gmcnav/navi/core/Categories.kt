package com.gmcnav.navi.core

/**
 * Venue search categories (chips) for Floor 2 (Sirius.Biotech 2026/2027) and filtering of technical/circulation spaces.
 */
object Categories {
    /** Chips in the search screen, in order: id, title. Only non-empty categories are displayed. */
    val CHIPS = listOf(
        "hall" to "Залы",
        "meet" to "Партнеринг",
        "entrance" to "Входы",
        "food" to "Кофе",
        "wc" to "Туалеты",
        "escalator" to "Эскалаторы",
        "lift" to "Лифты",
        "stair" to "Лестницы",
        "home" to "Сервисы",
    )

    private fun n(s: String) = s.lowercase().replace('ё', 'е').trim()
    private const val B = "(^|[^а-яa-z0-9])"
    private const val E = "([^а-яa-z0-9]|$)"

    private val TECHNICAL = Regex(
        listOf(
            "электрощит", "элекрощит", "щитов", "слаботоч", "насосн", "венткамер", "вентилятор", "вентиляц", "тепловой пункт", "${B}итп$E",
            "трансформатор", "дизельн", "генератор", "распредел", "распедел", "узел связи", "${B}кросс", "демаркац", "${B}атс$E", "${B}ввод",
            "серверн", "аппаратн", "пультов", "операторск", "диспетчерск", "${B}цпу$E", "машинный зал", "холодильн", "морозильн",
            "шахт", "${B}ниша", "техническ", "техзон", "помещение для оборудования", "люминесцент", "пожаротуш",
            "${B}кск$E", "${B}сс$E", "скест", "${B}тжк$E", "сукс",
            "уборочн", "уборки", "${B}куи$E", "${B}пуи$E", "инвентар", "инвентор", "мусор", "отход", "дезинф", "дезсредств", "моющих",
            "кладов", "склад", "${B}скад", "подсобн", "бельев", "сервизн", "хранени",
            "моечн", "${B}мойк", "мытье", "${B}цех", "раздаточн", "доготовочн", "заготовочн", "остывочн", "обработк[а-я]* яиц", "резк[а-я]* хлеба",
            "нарезк", "просев", "приготовлени", "подготовк", "кейтеринг", "заведующ", "зав\\. ?производ", "экспедиц", "загрузк", "загрузочн",
        ).joinToString("|"),
    )

    private val CIRCULATION = Regex(
        listOf(
            "коридор", "тамбур", "циркуляц", "лифтов[а-я]* холл", "лестничн[а-я]* клетк",
            "^лестница$", "^чердак", "помещение без номера", "^проход$", "шкафчик",
        ).joinToString("|"),
    )
    private val STAND = Regex("^стенд\\b|выставочн[а-я]*\\s+стенд")
    private val WC = Regex("сан\\.?\\s*уз(ел|лы)|санузел|уборн|туалет|${B}с/у")
    private val PRIVATE_WC = Regex("^(сан\\.?\\s*узел|санузел)\\s*\\d{3}[а-я]?$")
    private val FOOD = Regex("обеденн|ресторан|кафе|буфет|${B}столовая$E|кофейн|кофе-брейк|фудкорт|${B}бар$E|${B}питани")
    private val HALL = Regex("${B}зал(а|ы)?$E|конференц|коференц|аудитори|амфитеатр|лекционн|пленарн|учебный класс|библиотек|комната спикер")
    private val NOT_HALL = Regex("^(зона|холл|коридор|рекреац|помещение|склад|офис)|${B}фойе$E")
    private val MEET = Regex("переговорн|партнеринг|партнерств|консультац|постерн")
    private val ENTRANCE = Regex("^вход\\b|кпп|регистрац")
    private val ESCALATOR = Regex("^эскалатор\\b")
    private val SERVICE_AREA = Regex("гардероб|инфо|фотозон|укрыт")
    private val LAB = Regex("лаборатор|мастерск|студи")
    private val KITCHEN = Regex("${B}кухн")

    fun isTechnical(name: String, residential: Boolean = false): Boolean {
        val s = n(name)
        return TECHNICAL.containsMatchIn(s) || (!residential && KITCHEN.containsMatchIn(s))
    }

    fun isService(name: String, residential: Boolean = false): Boolean =
        isTechnical(name, residential) || CIRCULATION.containsMatchIn(n(name))

    fun of(name: String, residential: Boolean = false): String {
        val s = n(name)
        if (s.isEmpty() || isService(s, residential)) return ""
        return when {
            STAND.containsMatchIn(s) -> "stand"
            WC.containsMatchIn(s) -> if (PRIVATE_WC.matches(s)) "" else "wc"
            ENTRANCE.containsMatchIn(s) -> "entrance"
            ESCALATOR.containsMatchIn(s) -> "escalator"
            FOOD.containsMatchIn(s) -> "food"
            SERVICE_AREA.containsMatchIn(s) -> "home"
            MEET.containsMatchIn(s) -> "meet"
            HALL.containsMatchIn(s) && !NOT_HALL.containsMatchIn(s) -> "hall"
            LAB.containsMatchIn(s) -> "lab"
            else -> ""
        }
    }
}

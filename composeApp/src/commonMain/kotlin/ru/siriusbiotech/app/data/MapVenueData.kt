package ru.siriusbiotech.app.data

object MapVenueData {
    const val ASSET_WIDTH = 2096
    const val ASSET_HEIGHT = 1430
    private const val PAGE_X = 170f
    private const val PAGE_Y = 88f
    private const val PAGE_W = 655f
    private const val PAGE_H = 447f

    private fun point(x: Float, y: Float) = MapPoint((x - PAGE_X) / PAGE_W, (y - PAGE_Y) / PAGE_H)

    private fun poly(vararg coords: Float): List<MapPoint> =
        coords.toList().chunked(2).map { point(it[0], it[1]) }

    private fun box(cx: Float, cy: Float, halfW: Float, halfH: Float): List<MapPoint> =
        poly(cx - halfW, cy - halfH, cx + halfW, cy - halfH, cx + halfW, cy + halfH, cx - halfW, cy + halfH)

    private fun orientedBox(cx: Float, cy: Float, halfW: Float, halfH: Float, angleDeg: Float): List<MapPoint> {
        val a = angleDeg * kotlin.math.PI.toFloat() / 180f
        val c = kotlin.math.cos(a)
        val s = kotlin.math.sin(a)
        fun corner(dx: Float, dy: Float): MapPoint {
            val px = dx * c - dy * s
            val py = dx * s + dy * c
            return point(cx + px, cy + py)
        }
        return listOf(corner(-halfW, -halfH), corner(halfW, -halfH), corner(halfW, halfH), corner(-halfW, halfH))
    }

    private val standQuadsPage: Map<Int, List<Pair<Float, Float>>> = mapOf(
        9 to listOf(428.1f to 286.7f, 442.5f to 286.7f, 442.5f to 298.4f, 428.1f to 298.4f),
        10 to listOf(448.4f to 298.8f, 447.2f to 305.5f, 453.9f to 306.7f, 455.1f to 300.0f),
        11 to listOf(443.2f to 304.9f, 442.1f to 311.6f, 448.8f to 312.8f, 449.9f to 306.1f),
        12 to listOf(439.5f to 312.7f, 438.3f to 319.4f, 445.0f to 320.6f, 446.2f to 313.9f),
        13 to listOf(436.1f to 319.5f, 434.9f to 326.2f, 441.6f to 327.4f, 442.8f to 320.7f),
        14 to listOf(432.6f to 326.7f, 431.4f to 333.4f, 438.1f to 334.6f, 439.3f to 327.9f),
        15 to listOf(429.5f to 334.0f, 428.3f to 340.7f, 435.0f to 341.9f, 436.2f to 335.2f),
        16 to listOf(426.9f to 341.4f, 425.7f to 348.1f, 432.4f to 349.3f, 433.6f to 342.6f),
        17 to listOf(424.3f to 349.0f, 423.1f to 355.7f, 429.8f to 356.9f, 431.0f to 350.2f),
        18 to listOf(409.6f to 298.9f, 421.2f to 298.9f, 421.2f to 310.5f, 409.6f to 310.5f),
        19 to listOf(396.8f to 309.8f, 408.5f to 309.8f, 408.5f to 321.5f, 396.8f to 321.5f),
        20 to listOf(380.7f to 336.3f, 378.8f to 341.7f, 385.2f to 344.0f, 387.2f to 338.6f),
        21 to listOf(380.3f to 343.7f, 378.3f to 349.1f, 383.7f to 351.0f, 385.6f to 345.7f),
        22 to listOf(377.9f to 349.8f, 376.0f to 355.2f, 381.3f to 357.1f, 383.3f to 351.8f),
        23 to listOf(375.3f to 356.1f, 373.4f to 361.5f, 378.7f to 363.4f, 380.7f to 358.1f),
        24 to listOf(372.7f to 362.8f, 370.8f to 368.2f, 376.1f to 370.1f, 378.1f to 364.8f),
        25 to listOf(369.3f to 369.4f, 367.3f to 374.8f, 372.7f to 376.7f, 374.6f to 371.3f),
        26 to listOf(365.6f to 375.7f, 363.7f to 381.1f, 369.0f to 383.0f, 371.0f to 377.7f),
        27 to listOf(362.1f to 381.7f, 360.1f to 387.1f, 365.5f to 389.0f, 367.4f to 383.6f),
        28 to listOf(358.9f to 388.8f, 357.0f to 394.2f, 362.4f to 396.1f, 364.3f to 390.7f),
        29 to listOf(354.6f to 395.3f, 352.6f to 400.7f, 358.0f to 402.6f, 359.9f to 397.3f),
        30 to listOf(350.4f to 401.3f, 348.5f to 406.7f, 353.9f to 408.6f, 355.8f to 403.2f),
        31 to listOf(346.7f to 407.6f, 344.8f to 413.0f, 350.2f to 414.9f, 352.1f to 409.5f),
    )

    private fun normRoom(value: String): String = value
        .lowercase()
        .replace('ё', 'е')
        .replace("«", "")
        .replace("»", "")
        .replace("\"", "")
        .replace(Regex("\\s+"), " ")
        .trim()

    private val standData = listOf(
        Triple(9, 434.5f to 293.5f, "ТД ХИММЕД"),
        Triple(10, 450.2f to 304.6f, "Епитопе"),
        Triple(11, 445.4f to 314.4f, "Компания Хеликон"),
        Triple(12, 442.0f to 324.4f, "ДИАЭМ"),
        Triple(13, 438.8f to 333.6f, "BioEngine"),
        Triple(14, 434.6f to 342.6f, "Озон фармацевтика / Мабскейл"),
        Triple(15, 431.4f to 350.0f, "Физлабприбор"),
        Triple(16, 427.6f to 357.6f, "Лакока"),
        Triple(17, 424.6f to 364.6f, "Артбиолент"),
        Triple(18, 416.5f to 307.5f, "АстраЗенека"),
        Triple(19, 404.0f to 318.0f, "Генериум"),
        Triple(20, 382.8f to 338.8f, "Биолаф"),
        Triple(21, 380.6f to 346.6f, "НИИ ХимРар"),
        Triple(22, 378.4f to 354.0f, "Биомикрик"),
        Triple(23, 375.6f to 360.2f, "Владисарт"),
        Triple(24, 372.6f to 366.6f, "Биолабмикс"),
        Triple(25, 370.4f to 372.4f, "Компания Пущинские Лаборатории"),
        Triple(26, 367.6f to 378.6f, "Алиантбио"),
        Triple(27, 364.6f to 384.4f, "Гринвиск"),
        Triple(28, 361.0f to 392.0f, "Техноинфо"),
        Triple(29, 355.2f to 398.2f, "Фармасирвис"),
        Triple(30, 352.0f to 405.0f, "БМК Групп"),
        Triple(31, 348.8f to 412.0f, "Информ. партнер"),
    )

    val zones: List<MapZone> = listOf(
        MapZone(
            id = "hall-1", number = 1, name = "Мишень", category = "hall",
            description = "Зал №1 «Мишень», левое верхнее крыло. Научные и технологические сессии, разработка лекарств.",
            polygon = poly(352.7f, 197.2f, 371.5f, 201.2f, 362.7f, 220.2f, 344.2f, 215.9f),
            aliases = listOf("Зал «Мишень»", "Зал Мишень", "Зал «Технологии»", "Технологии"),
        ),
        MapZone(
            id = "hall-2", number = 2, name = "Зима", category = "hall",
            description = "Зал №2 «Зима», нижняя левая часть у кофе-брейка. Научные и практические сессии, воркшопы.",
            polygon = poly(314.5f, 456.9f, 385.0f, 465.9f, 381.7f, 489.9f, 303.1f, 488.0f),
            aliases = listOf("Зал «Зима»", "Зал Зима", "Зал «Стартапы»", "Стартапы"),
        ),
        MapZone(
            id = "hall-3", number = 3, name = "Молекула", category = "hall",
            description = "Зал №3 «Молекула», верхнее левое крыло. Биология, генетика и молекулярные технологии.",
            polygon = poly(422.2f, 173.3f, 448.0f, 179.2f, 441.6f, 194.1f, 415.5f, 187.9f),
            aliases = listOf("Зал «Молекула»", "Зал Молекула"),
        ),
        MapZone(
            id = "hall-4", number = 4, name = "Геном", category = "hall",
            description = "Зал №4 «Геном», верхнее левое крыло. Генная терапия, CRISPR, онкология и доклиника.",
            polygon = poly(429.9f, 156.3f, 455.8f, 162.3f, 449.5f, 177.6f, 423.0f, 171.4f),
            aliases = listOf("Зал «Геном»", "Зал Геном"),
        ),
        MapZone(
            id = "hall-5", number = 5, name = "Вектор", category = "hall",
            description = "Зал №5 «Вектор», центр слева у постерной зоны. Научные и технологические сессии, клеточные технологии и доставка препаратов.",
            polygon = poly(484.3f, 193.9f, 515.5f, 200.7f, 502.3f, 229.5f, 471.2f, 222.4f),
            aliases = listOf("Зал «Вектор»", "Зал Вектор", "Зал «Биотех»", "Биотех"),
        ),
        MapZone(
            id = "hall-6", number = 6, name = "Лиганд", category = "hall",
            description = "Зал №6 «Лиганд», верхнее левое крыло. Деловые и научные сессии, встречи с инвесторами.",
            polygon = poly(385.8f, 139.3f, 404.6f, 143.4f, 395.8f, 162.3f, 377.3f, 158.1f),
            aliases = listOf("Зал «Лиганд»", "Зал Лиганд", "Зал «Инвестор»", "Инвестор"),
        ),
        MapZone(
            id = "hall-7", number = 7, name = "Динамика", category = "hall",
            description = "Зал №7 «Динамика», верхнее левое крыло. Практические и научные сессии, разборы кейсов.",
            polygon = poly(366.4f, 168.8f, 385.2f, 172.9f, 376.4f, 191.8f, 357.9f, 187.6f),
            aliases = listOf("Зал «Динамика»", "Зал Динамика"),
        ),
        MapZone(
            id = "hall-8", number = 8, name = "Комната спикеров", category = "hall",
            description = "Комната спикеров №8, верхнее левое крыло. Подготовка спикеров и организаторов.",
            polygon = poly(397.2f, 115.4f, 416.0f, 119.5f, 407.3f, 138.4f, 388.7f, 134.2f),
            aliases = listOf("Комната спикеров", "Спикерская"),
        ),
        MapZone(
            id = "plenary", name = "Зал пленарных заседаний", category = "hall",
            description = "Зал пленарных заседаний, центр сверху. Пленарные сессии, открытие и закрытие Саммита.",
            polygon = poly(558.7f, 244.9f, 602.0f, 254.7f, 595.1f, 274.7f, 551.5f, 264.6f),
            aliases = listOf("Зал пленарных заседаний", "Главный зал", "Пленарный зал", "Зал «Главный»"),
        ),
        MapZone(
            id = "atom", name = "Зал «Атом»", category = "hall",
            description = "Зал «Атом», правая часть площадки у библиотеки. Крупные пленарные и тематические сессии.",
            polygon = poly(784.6f, 317.9f, 801.6f, 318.0f, 800.2f, 393.7f, 783.8f, 393.7f, 766.0f, 386.0f, 752.0f, 371.0f, 748.2f, 357.0f, 748.3f, 352.6f, 756.0f, 335.0f, 769.0f, 322.0f),
            aliases = listOf("Зал «Атом»", "Зал Атом", "Атом"),
        ),
        MapZone(
            id = "partner", name = "Партнёрство", category = "partner",
            description = "Зона «Партнеринг», центр площадки. Деловые встречи с 09:00 до 19:00, слоты по 30 минут, номер стола указан в карточке встречи.",
            polygon = poly(571.8f, 279.7f, 651.7f, 299.6f, 649.8f, 307.3f, 569.9f, 287.5f),
            aliases = listOf("Зона партнёринга", "Партнёрство", "Партнеринг", "Партнёринг"),
        ),
        MapZone(
            id = "registration", name = "КПП 1, Регистрация", category = "service",
            description = "КПП 1 и регистрация, нижний центр у входа №1. Выдача бейджей и информации о Саммите.",
            polygon = poly(443.1f, 486.7f, 570.3f, 486.7f, 570.3f, 519.0f, 443.1f, 519.0f),
            aliases = listOf("КПП 1", "Регистрация", "КПП 1, Регистрация"),
        ),
        MapZone(
            id = "cafe", name = "Кофе-брейк", category = "service",
            description = "Кофе-брейк, нижняя левая часть у зала №2. Кофе, напитки и перерывы.",
            polygon = poly(357.7f, 430.6f, 379.3f, 430.6f, 397.8f, 444.6f, 386.0f, 464.3f, 357.7f, 460.7f),
            aliases = listOf("Кофе-брейк", "Кофе"),
        ),
        MapZone(
            id = "library", name = "Библиотека", category = "service",
            description = "Библиотека, справа перед залом «Атом». Тихая зона для работы и чтения.",
            polygon = poly(664.7f, 325.3f, 681.9f, 325.3f, 681.9f, 378.8f, 664.7f, 378.8f),
            aliases = listOf("Библиотека"),
        ),
        MapZone(
            id = "shelter", name = "Укрытие", category = "service",
            description = "Укрытие, верхнее левое крыло рядом с залом №1. Безопасное помещение без окон.",
            polygon = poly(398.17f, 213.11f, 395.64f, 223.97f, 372.18f, 218.48f, 374.71f, 207.63f),
            aliases = listOf("Укрытие"),
        ),
        MapZone(
            id = "info", name = "Информационно-сервисный пункт", category = "service",
            description = "Информационно-сервисный пункт, справа у библиотеки. Помощь с программой и навигацией.",
            point = point(670.2f, 404.9f), polygon = box(670.2f, 404.9f, 9f, 9f),
            aliases = listOf("Инфо-пункт", "Информация"),
        ),
        MapZone(
            id = "wardrobe", name = "Гардероб", category = "service",
            description = "Гардероб, нижняя левая часть у кофе-брейка. Верхняя одежда и багаж.",
            point = point(391.4f, 428.7f), polygon = poly(375.3f, 427.56f, 391.42f, 414.42f, 405.94f, 432.64f, 396.1f, 443.31f),
            aliases = listOf("Гардероб"),
        ),
        MapZone(
            id = "photozone", name = "Фотозона", category = "service",
            description = "Фотозона, верхняя левая часть у постерной сессии. Фото у стенда Саммита.",
            point = point(395.0f, 234.0f), polygon = box(395.0f, 234.0f, 9f, 9f),
            aliases = listOf("Фотозона"),
        ),
        MapZone(
            id = "poster-1", name = "Постерная сессия, зона A", category = "service",
            description = "Постерная сессия, зона A, левый центральный коридор. Стенды с научными постерами.",
            point = point(414.0f, 251.0f), polygon = poly(394.9f, 234.4f, 437.6f, 247.6f, 434.4f, 258.1f, 391.6f, 245.0f),
            aliases = listOf("Постерная сессия"),
        ),
        MapZone(
            id = "poster-2", name = "Постерная сессия, зона B", category = "service",
            description = "Постерная сессия, зона B, вдоль центрального коридора. Стенды с научными постерами.",
            point = point(452.0f, 266.0f), polygon = poly(438.7f, 283.9f, 459.9f, 256.6f, 468.1f, 263.0f, 446.9f, 290.3f),
            aliases = listOf("Постерная сессия 2"),
        ),
        MapZone(
            id = "entrance-1", name = "Вход №1", category = "entrance",
            description = "Вход №1, нижний центр со стороны КПП 1. Эскалаторы наверх.",
            point = point(426.5f, 417.5f),
            polygon = poly(405.6f, 398.6f, 420.6f, 391.8f, 426.2f, 394.2f, 446.9f, 428.0f, 447.5f, 431.1f, 432.5f, 438.6f, 428.8f, 438.0f, 425.6f, 434.2f, 406.9f, 403.6f, 405.6f, 401.1f),
            aliases = listOf("Вход №1", "Вход 1"),
        ),
        MapZone(
            id = "entrance-2", name = "Вход №2", category = "entrance",
            description = "Вход №2, нижняя правая часть. Эскалаторы наверх.",
            point = point(617.0f, 433.0f),
            polygon = poly(593.8f, 444.9f, 615.0f, 414.9f, 623.1f, 409.2f, 640.0f, 417.4f, 640.0f, 419.9f, 615.6f, 453.0f, 610.6f, 456.1f, 600.6f, 451.1f, 593.8f, 447.4f),
            aliases = listOf("Вход №2", "Вход 2"),
        ),
        MapZone(
            id = "evac", name = "Место сбора на эвакуацию", category = "service",
            description = "Место сбора на эвакуацию, у входа №1 в нижнем центре. Ориентир при эвакуации.",
            point = point(462.0f, 450.0f), polygon = poly(440.6f, 444.2f, 441.2f, 442.4f, 441.9f, 441.1f, 449.4f, 439.9f, 455.0f, 439.9f, 469.4f, 446.8f, 470.0f, 448.0f, 470.6f, 449.9f, 455.0f, 455.5f, 444.4f, 458.0f, 443.8f, 458.0f, 443.1f, 456.1f, 440.6f, 446.1f),
            aliases = listOf("Место сбора"),
        ),
        MapZone(
            id = "toilet-1", name = "Туалеты, верхнее крыло", category = "service",
            description = "Туалеты, верхнее левое крыло. Доступны для маломобильных участников.",
            point = point(432.6f, 214.3f), polygon = poly(427.81f, 213.31f, 415.62f, 210.50f, 423.75f, 192.38f, 449.69f, 198.00f, 432.50f, 236.44f, 420.31f, 233.31f),
            aliases = listOf("Туалеты", "WC"),
        ),
        MapZone(
            id = "toilet-2", name = "Туалеты, центр", category = "service",
            description = "Туалеты, центр рядом с залом №5. Доступны для маломобильных участников.",
            point = point(474.5f, 312.4f), polygon = poly(468.44f, 299.25f, 491.25f, 304.25f, 480.62f, 325.81f, 456.88f, 319.88f),
            aliases = listOf("Туалеты", "WC"),
        ),
        MapZone(
            id = "toilet-3", name = "Туалеты, правое крыло", category = "service",
            description = "Туалеты, правая часть у зала «Атом». Доступны для маломобильных участников.",
            point = point(798.8f, 428.3f), polygon = poly(792.50f, 415.19f, 806.80f, 415.50f, 806.00f, 441.60f, 792.20f, 441.60f),
            aliases = listOf("Туалеты", "WC"),
        ),
        MapZone(
            id = "consult", name = "Консультации по биопроцессам", category = "service",
            description = "Консультации по биопроцессам, слева у постерной зоны. Вопросы по биотехнологическим процессам и производству.",
            point = point(345f, 261.5f),
            polygon = poly(323.2f, 277.4f, 343.8f, 236.2f, 366.2f, 244.9f, 365.0f, 250.5f, 350.0f, 266.8f, 332.9f, 282.2f),
            aliases = listOf("Консультации по биопроцессам", "Консультация по биопроцессам"),
        ),
    ) + standData.map { (number, _, company) ->
        val quad = standQuadsPage[number] ?: emptyList()
        val cx = if (quad.isEmpty()) 0f else quad.sumOf { it.first.toDouble() }.toFloat() / quad.size
        val cy = if (quad.isEmpty()) 0f else quad.sumOf { it.second.toDouble() }.toFloat() / quad.size
        MapZone(
            id = "stand-$number",
            number = number,
            name = company,
            category = "stand",
            description = "Стенд №$number, компания $company. Партнёрский стенд в проходной зоне.",
            polygon = poly(*quad.flatMap { listOf(it.first, it.second) }.toFloatArray()),
            point = point(cx, cy),
            aliases = listOf(company, "Стенд $number"),
        )
    }

    val allZones: List<MapZone> get() = zones

    fun zoneById(id: String): MapZone? = zones.firstOrNull { it.id == id }

    fun zoneForRoom(room: String?, kind: String = "", category: String = ""): MapZone {
        val clean = normRoom(room.orEmpty())
        val fallback = when (kind.lowercase()) {
            "registration" -> "registration"
            "break", "lunch" -> "cafe"
            "plenary", "closing", "social" -> "plenary"
            "workshop" -> "partner"
            "business" -> "hall-6"
            "tech" -> "hall-5"
            else -> when {
                category.contains("Пленар", true) -> "plenary"
                category.contains("Бизнес", true) -> "hall-6"
                category.contains("Технолог", true) -> "hall-5"
                category.contains("Практик", true) -> "partner"
                else -> "hall-4"
            }
        }
        if (clean.isNotEmpty()) {
            zones.firstOrNull { zone ->
                normRoom(zone.name) == clean || zone.aliases.any { normRoom(it) == clean }
            }?.let { return it }
            if (clean.contains("партнер") || clean.contains("партнёр")) return zoneById("partner")!!
            if (clean.contains("главн") || clean.contains("пленар")) return zoneById("plenary")!!
        }
        return zoneById(fallback) ?: zones.first()
    }

    fun sessionsForZone(zone: MapZone, sessions: List<SessionItem>): List<SessionItem> {
        if (zone.category != "hall") return emptyList()
        val names = (listOf(zone.name) + zone.aliases).map(::normRoom).toSet()
        return sessions.filter { session ->
            val room = normRoom(session.room)
            room.isNotEmpty() && (room in names || names.any { it.isNotEmpty() && room.contains(it) })
        }
    }

    fun tableByNumber(zone: MapZone, number: Int?): MapTable? =
        number?.let { n -> zone.tables.firstOrNull { it.number == n } }
}

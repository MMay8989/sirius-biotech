package ru.siriusbiotech.app.data

/**
 * Sanitized Floor-2 vector metadata for Sirius.Biotech 2026/2027 (НТУ «Сириус», 2 этаж).
 * Coordinates match `assets/map/places.json` and `assets/map/event-map.json` 1:1:
 *   abs = local + (200.0, 110.0)
 */
data class Floor2PoiMeta(
    val id: String,
    val eventMapId: String,
    val shortName: String,
    val subtitle: String,
    val badge: String,
    val roomId: Int,
    val localX: Float,
    val localY: Float,
    val absX: Double,
    val absY: Double,
    val visualAbsX: Double = absX,
    val visualAbsY: Double = absY,
    val colorHex: Long = 0xFF0F9D8AL,
    val priority: Int = 1,
)

object MapVenueData {
    const val FLOOR_NUMBER = 2
    const val CENTER_X = 200.0
    const val CENTER_Y = 110.0
    const val ENTRANCE_1_ID = "entrance-1"
    const val ENTRANCE_2_ID = "entrance-2"

    // Legacy normalized bounds kept for compatibility with existing MapPoint fields
    const val ASSET_WIDTH = 2096
    const val ASSET_HEIGHT = 1430
    private const val LOCAL_MIN_X = -147.5f
    private const val LOCAL_MAX_X = 162.4f
    private const val LOCAL_MIN_Y = -80.3f
    private const val LOCAL_MAX_Y = 204.4f

    private fun normPoint(localX: Float, localY: Float): MapPoint {
        val u = ((localX - LOCAL_MIN_X) / (LOCAL_MAX_X - LOCAL_MIN_X)).coerceIn(0f, 1f)
        val v = (1f - (localY - LOCAL_MIN_Y) / (LOCAL_MAX_Y - LOCAL_MIN_Y)).coerceIn(0f, 1f)
        return MapPoint(u, v)
    }

    private fun normRoom(value: String): String = value
        .lowercase()
        .replace('ё', 'е')
        .replace("«", "")
        .replace("»", "")
        .replace("\"", "")
        .replace(Regex("\\s+"), " ")
        .trim()

    private data class BoothSpec(
        val number: Int,
        val name: String,
        val localX: Float,
        val localY: Float,
        val extraAliases: List<String> = emptyList(),
    )

    // Exact 23 Biotech exhibition booths (9–31) from sanitized Floor-2 event-map.json / places.json
    private val boothSpecs: List<BoothSpec> = listOf(
        BoothSpec(9, "ТД ХИММЕД", -71.45f, 93.25f, listOf("химмед")),
        BoothSpec(10, "Eminence", -65.15f, 89.95f, listOf("Епитопе")),
        BoothSpec(11, "Компания Хеликон", -65.15f, 83.95f, listOf("Хеликон")),
        BoothSpec(12, "ДИАЭМ", -65.15f, 77.95f, listOf("Диаэм")),
        BoothSpec(13, "BioEngine", -65.15f, 71.95f, listOf("Биоэнджин")),
        BoothSpec(14, "Озон фармацевтика / Мабскейл", -65.15f, 65.95f, listOf("Озон", "Мабскейл")),
        BoothSpec(15, "Физлабприбор", -65.15f, 59.95f),
        BoothSpec(16, "Лакопа", -65.15f, 53.95f, listOf("Лакока")),
        BoothSpec(17, "Артбиолент", -65.15f, 47.95f),
        BoothSpec(18, "АстраЗенека", -79.25f, 80.35f, listOf("AstraZeneca")),
        BoothSpec(19, "Генериум", -83.15f, 70.15f, listOf("Generium")),
        BoothSpec(20, "Биолайн", -83.15f, 46.15f, listOf("Биолаф")),
        BoothSpec(21, "НИИ ХимРар", -82.55f, 40.45f, listOf("ХимРар")),
        BoothSpec(22, "Биомирикс", -82.55f, 35.05f, listOf("Биомикрик")),
        BoothSpec(23, "Владисарт", -82.55f, 29.65f),
        BoothSpec(24, "Биолабмикс", -82.55f, 23.95f),
        BoothSpec(25, "Компания Пущинские Лаборатории", -82.55f, 18.55f, listOf("Пущинские лаборатории")),
        BoothSpec(26, "АлианБио", -82.55f, 13.15f, listOf("Алиантбио")),
        BoothSpec(27, "Гринвэн", -83.15f, 7.45f, listOf("Гринвиск")),
        BoothSpec(28, "Техноинфо", -83.45f, 2.05f),
        BoothSpec(29, "Фармсервис", -84.65f, -3.35f, listOf("Фармасирвис")),
        BoothSpec(30, "БМК Групп", -85.55f, -9.05f),
        BoothSpec(31, "Информац. партнер", -87.05f, -14.45f, listOf("Информ. партнер", "Информационный партнер")),
    )

    // All 51 Floor-2 POIs: 8 conference halls + 4 major spaces + 16 services/entrances + 23 exhibition booths
    private val basePoiMeta: List<Floor2PoiMeta> = listOf(
        // Halls 1–8
        Floor2PoiMeta("hall-1", "hall_1", "Зал «Мишень»", "Конференц-зал № 1 · 163 м²", "1", 1245, -132.65f, 140.95f, 67.35, 250.95, colorHex = 0xFF0F9D8AL, priority = 3),
        Floor2PoiMeta("hall-2", "hall_2", "Зал «Зима»", "Конференц-зал № 2 · 501 м²", "2", 1579, -74.15f, -63.95f, 125.85, 46.05, colorHex = 0xFF0F9D8AL, priority = 3),
        Floor2PoiMeta("hall-3", "hall_3", "Зал «Молекула»", "Конференц-зал № 3 · 346 м²", "3", 1139, -98.75f, 173.65f, 101.25, 283.65, colorHex = 0xFF0F9D8AL, priority = 3),
        Floor2PoiMeta("hall-4", "hall_4", "Зал «Геном»", "Конференц-зал № 4 · 297 м²", "4", 1067, -99.65f, 189.55f, 100.35, 299.55, colorHex = 0xFF0F9D8AL, priority = 3),
        Floor2PoiMeta("hall-5", "hall_5", "Зал «Вектор»", "Конференц-зал № 5 · 456 м²", "5", 1141, -59.45f, 161.95f, 140.55, 271.95, colorHex = 0xFF0F9D8AL, priority = 3),
        Floor2PoiMeta("hall-6", "hall_6", "Зал «Лиганд»", "Конференц-зал № 6 · 189 м²", "6", 1138, -131.15f, 173.65f, 68.85, 283.65, colorHex = 0xFF0F9D8AL, priority = 3),
        Floor2PoiMeta("hall-7", "hall_7", "Зал «Динамика»", "Конференц-зал № 7 · 155 м²", "7", 1162, -132.65f, 157.15f, 67.35, 267.15, colorHex = 0xFF0F9D8AL, priority = 3),
        Floor2PoiMeta("hall-8", "hall_8", "Комната спикеров", "Зал № 8 · 213 м²", "8", 1066, -131.15f, 189.55f, 68.85, 299.55, colorHex = 0xFF0F9D8AL, priority = 3),
        // Major spaces
        Floor2PoiMeta("plenary", "plenary", "Зал пленарных заседаний", "Главный зал · 2800 м²", "ПЗ", 1055, 4.15f, 173.95f, 204.15, 283.95, colorHex = 0xFF0B7A6BL, priority = 4),
        Floor2PoiMeta("atom", "atom", "Зал «Атом»", "Лекционный зал · 4277 м²", "А", 1165, 123.55f, 98.05f, 323.55, 208.05, colorHex = 0xFF0B7A6BL, priority = 4),
        Floor2PoiMeta("library", "library", "Библиотека", "Тихая зона · 294 м²", "Б", 1325, 82.45f, 98.05f, 282.45, 208.05, colorHex = 0xFF249BA0L, priority = 3),
        Floor2PoiMeta("shelter", "ukrytie", "Укрытие", "Безопасное помещение · 214 м²", "У", 1251, -103.25f, 140.95f, 96.75, 250.95, colorHex = 0xFF7C3AEDL, priority = 2),
        // Entrances & Registration (registration anchor offset SE in open room 1108 toward KPP 1 to avoid 0 m collision with entrance-1)
        Floor2PoiMeta("entrance-1", "entrance_1", "Вход № 1", "Эскалатор · Главный вход", "В1", 1108, -51.95f, 2.65f, 148.05, 112.65, colorHex = 0xFF0F9D8AL, priority = 4),
        Floor2PoiMeta("entrance-2", "entrance_2", "Вход № 2", "Эскалатор · К залу «Атом»", "В2", 1108, 71.95f, 34.75f, 271.95, 144.75, colorHex = 0xFF0F9D8AL, priority = 4),
        Floor2PoiMeta("registration", "kpp_1_registration", "КПП 1 · Регистрация", "1 этаж, входная площадь (спуск по эскалатору Вход № 1 / № 2)", "Р", 1108, -46.95f, -3.35f, 153.05, 106.65, visualAbsX = 217.0, visualAbsY = 66.5, colorHex = 0xFF0B7A6BL, priority = 3),
        // Core services & zones
        Floor2PoiMeta("partner", "partnering", "Партнеринг", "Зона деловых встреч", "П", 1108, 23.95f, 125.05f, 223.95, 235.05, colorHex = 0xFF1EA7E1L, priority = 3),
        Floor2PoiMeta("poster-1", "poster_session", "Постерная сессия", "Стендовые научные доклады", "ПС", 1108, -78.05f, 113.95f, 121.95, 223.95, colorHex = 0xFF1EA7E1L, priority = 2),
        Floor2PoiMeta("consult", "consultations", "Консультации по биопроцессам", "Экспертные консультации", "КБ", 1108, -133.55f, 96.55f, 66.45, 206.55, colorHex = 0xFF1EA7E1L, priority = 2),
        Floor2PoiMeta("cafe", "coffee_break", "Кофе-брейк", "Напитки и перерывы", "К", 1108, -80.45f, -50.45f, 119.55, 59.55, colorHex = 0xFF1EA7E1L, priority = 2),
        Floor2PoiMeta("wardrobe", "wardrobe", "Гардероб", "Верхняя одежда и багаж", "Г", 1579, -72.05f, -51.95f, 127.95, 58.05, colorHex = 0xFF1EA7E1L, priority = 2),
        Floor2PoiMeta("info", "info_1", "Инфопункт · Вход № 1", "Место сбора на экскурсию", "i", 1108, -44.15f, 10.15f, 155.85, 120.15, colorHex = 0xFF1EA7E1L, priority = 2),
        Floor2PoiMeta("info-2", "info_2", "Инфопункт · Библиотека", "Стойка информации", "i", 1108, 81.55f, 60.55f, 281.55, 170.55, colorHex = 0xFF1EA7E1L, priority = 2),
        Floor2PoiMeta("photozone", "photozone_1", "Фотозона · Север", "У зала «Мишень»", "Ф", 1108, -107.15f, 126.55f, 92.85, 236.55, colorHex = 0xFF1EA7E1L, priority = 1),
        Floor2PoiMeta("photozone-2", "photozone_2", "Фотозона · Атриум", "У Входа № 1", "Ф", 1108, -46.25f, 40.15f, 153.75, 150.15, colorHex = 0xFF1EA7E1L, priority = 1),
        Floor2PoiMeta("escalator-poster", "escalator_mini", "Эскалатор · Постеры", "Эскалатор у постерной сессии", "Э", 1108, -75.95f, 121.75f, 124.05, 231.75, colorHex = 0xFF38B2ACL, priority = 1),
        Floor2PoiMeta("toilet-1", "wc_1", "Туалеты · Залы 1–8", "Включая МГН", "WC", 1031, -91.55f, 158.05f, 108.45, 268.05, colorHex = 0xFF7C858EL, priority = 1),
        Floor2PoiMeta("toilet-2", "wc_2", "Туалеты · Выставка", "Включая МГН", "WC", 1371, -39.65f, 90.55f, 160.35, 200.55, colorHex = 0xFF7C858EL, priority = 1),
        Floor2PoiMeta("toilet-3", "wc_3", "Туалеты · Атом", "Включая МГН", "WC", 1434, 146.95f, 58.15f, 346.95, 168.15, colorHex = 0xFF7C858EL, priority = 1),
    )

    val allPoiMeta: List<Floor2PoiMeta> = basePoiMeta + boothSpecs.map { b ->
        Floor2PoiMeta(
            id = "stand-${b.number}",
            eventMapId = "booth_${b.number}",
            shortName = b.name,
            subtitle = "Выставочный стенд № ${b.number}",
            badge = b.number.toString(),
            roomId = 1108,
            localX = b.localX,
            localY = b.localY,
            absX = CENTER_X + b.localX.toDouble(),
            absY = CENTER_Y + b.localY.toDouble(),
            colorHex = 0xFF0F9D8AL,
            priority = 1,
        )
    }

    private val metaByIdMap: Map<String, Floor2PoiMeta> = allPoiMeta.associateBy { it.id }

    private val legacyToCanonicalId: Map<String, String> = buildMap {
        allPoiMeta.forEach { m ->
            put(m.id, m.id)
            put(m.eventMapId, m.id)
        }
        boothSpecs.forEach { b ->
            val standId = "stand-${b.number}"
            put("partner-booth-${b.number}", standId)
            put("partner_booth_${b.number}", standId)
            put("booth-${b.number}", standId)
            put("stand_${b.number}", standId)
        }
        // Compatibility & slug aliases for older / hyphenated references
        put("poster-2", "poster-1")
        put("evac", "info")
        put("info-1", "info")
        put("photozone-1", "photozone")
        put("photo-zone", "photozone")
        put("photo-zone-1", "photozone")
        put("photo-zone-2", "photozone-2")
        put("wc-1", "toilet-1")
        put("wc-2", "toilet-2")
        put("wc-3", "toilet-3")
        put("toilet_1", "toilet-1")
        put("toilet_2", "toilet-2")
        put("toilet_3", "toilet-3")
        put("coffee-break", "cafe")
        put("kpp-1-registration", "registration")
        put("kpp-1", "registration")
        put("kpp_1", "registration")
        put("escalator-mini", "escalator-poster")
        put("escalator_poster", "escalator-poster")
        put("dia-m", "stand-12")
    }

    // Maps sanitized Floor-2 nav2.u16 room IDs directly to their POI IDs for tap-anywhere room selection
    private val roomIdToPoiId: Map<Int, String> = mapOf(
        1245 to "hall-1",
        1579 to "hall-2",
        1139 to "hall-3",
        1067 to "hall-4",
        1141 to "hall-5",
        1138 to "hall-6",
        1162 to "hall-7",
        1066 to "hall-8",
        1055 to "plenary",
        1165 to "atom",
        1325 to "library",
        1251 to "shelter",
        // WC cluster 1 (near halls 1–8)
        1159 to "toilet-1",
        1160 to "toilet-1",
        1173 to "toilet-1",
        1193 to "toilet-1",
        1202 to "toilet-1",
        // WC cluster 2 (exhibition zone)
        1348 to "toilet-2",
        1370 to "toilet-2",
        1371 to "toilet-2",
        // WC cluster 3 (near Atom)
        1432 to "toilet-3",
        1434 to "toilet-3",
        1440 to "toilet-3",
        1443 to "toilet-3",
        1448 to "toilet-3",
    )

    val zones: List<MapZone> = listOf(
        MapZone(
            id = "hall-1", number = 1, name = "Мишень", category = "hall",
            description = "Зал № 1 «Мишень», левое верхнее крыло (163 м²). Научные и технологические сессии, разработка лекарств.",
            point = normPoint(-132.65f, 140.95f),
            aliases = listOf("1. Зал «Мишень»", "Зал «Мишень»", "Зал Мишень", "Зал 1", "Мишень", "mishen", "Зал «Технологии»", "Технологии"),
        ),
        MapZone(
            id = "hall-2", number = 2, name = "Зима", category = "hall",
            description = "Зал № 2 «Зима», южное крыло рядом с кофе-брейком и гардеробом (501 м²). Научные и практические сессии, воркшопы.",
            point = normPoint(-74.15f, -63.95f),
            aliases = listOf("2. Зал «Зима»", "Зал «Зима»", "Зал Зима", "Зал 2", "Зима", "zima", "Зал «Стартапы»", "Стартапы"),
        ),
        MapZone(
            id = "hall-3", number = 3, name = "Молекула", category = "hall",
            description = "Зал № 3 «Молекула», северное крыло (346 м²). Молекулярная биология, генетика и биотехнологии.",
            point = normPoint(-98.75f, 173.65f),
            aliases = listOf("3. Зал «Молекула»", "Зал «Молекула»", "Зал Молекула", "Зал 3", "Молекула", "molekula"),
        ),
        MapZone(
            id = "hall-4", number = 4, name = "Геном", category = "hall",
            description = "Зал № 4 «Геном», северное крыло (297 м²). Генная терапия, CRISPR, онкология и доклинические исследования.",
            point = normPoint(-99.65f, 189.55f),
            aliases = listOf("4. Зал «Геном»", "Зал «Геном»", "Зал Геном", "Зал 4", "Геном", "genom"),
        ),
        MapZone(
            id = "hall-5", number = 5, name = "Вектор", category = "hall",
            description = "Зал № 5 «Вектор», центральное фойе у постерной сессии (456 м²). Клеточные технологии и доставка препаратов.",
            point = normPoint(-59.45f, 161.95f),
            aliases = listOf("5. Зал «Вектор»", "Зал «Вектор»", "Зал Вектор", "Зал 5", "Вектор", "vektor", "Зал «Биотех»", "Биотех"),
        ),
        MapZone(
            id = "hall-6", number = 6, name = "Лиганд", category = "hall",
            description = "Зал № 6 «Лиганд», левое верхнее крыло (189 м²). Деловые и научные сессии, встречи с инвесторами.",
            point = normPoint(-131.15f, 173.65f),
            aliases = listOf("6. Зал «Лиганд»", "Зал «Лиганд»", "Зал Лиганд", "Зал 6", "Лиганд", "ligand", "Зал «Инвестор»", "Инвестор"),
        ),
        MapZone(
            id = "hall-7", number = 7, name = "Динамика", category = "hall",
            description = "Зал № 7 «Динамика», левое верхнее крыло (155 м²). Практические и научные сессии, разборы кейсов.",
            point = normPoint(-132.65f, 157.15f),
            aliases = listOf("7. Зал «Динамика»", "Зал «Динамика»", "Зал Динамика", "Зал 7", "Динамика", "dinamika"),
        ),
        MapZone(
            id = "hall-8", number = 8, name = "Комната спикеров", category = "hall",
            description = "Комната спикеров № 8, верхнее левое крыло (213 м²). Зона подготовки докладчиков и модераторов.",
            point = normPoint(-131.15f, 189.55f),
            aliases = listOf("8. Комната спикеров", "Комната спикеров", "Спикерская", "Зал 8", "speakers"),
        ),
        MapZone(
            id = "plenary", name = "Зал пленарных заседаний", category = "hall",
            description = "Зал пленарных заседаний, центральное северное крыло (2800 м²). Пленарные сессии, открытие и закрытие Саммита.",
            point = normPoint(4.15f, 173.95f),
            aliases = listOf("Зал пленарных заседаний", "Пленарный зал", "Главный зал", "Зал «Главный»", "plenary"),
        ),
        MapZone(
            id = "atom", name = "Зал «Атом»", category = "hall",
            description = "Зал «Атом», восточное крыло за Библиотекой (4277 м²). Крупные пленарные и тематические сессии.",
            point = normPoint(123.55f, 98.05f),
            aliases = listOf("Зал «Атом»", "Зал Атом", "Атом", "atom"),
        ),
        MapZone(
            id = "library", name = "Библиотека", category = "hall",
            description = "Библиотека, восточное крыло перед залом «Атом» (294 м²). Тихая зона для чтения, подготовки и работы.",
            point = normPoint(82.45f, 98.05f),
            aliases = listOf("Библиотека", "library", "читальный зал"),
        ),
        MapZone(
            id = "shelter", name = "Укрытие", category = "service",
            description = "Укрытие, верхнее левое крыло рядом с залом № 1 «Мишень» (214 м²). Безопасное помещение.",
            point = normPoint(-103.25f, 140.95f),
            aliases = listOf("Укрытие", "shelter", "безопасное помещение"),
        ),
        MapZone(
            id = "entrance-1", name = "Вход № 1", category = "entrance",
            description = "Вход № 1 — главный эскалаторный подъём на 2 этаж со стороны КПП 1 и регистрации.",
            point = normPoint(-51.95f, 2.65f),
            aliases = listOf("Вход № 1", "Вход №1", "Вход 1", "Эскалатор 1", "Главный вход"),
        ),
        MapZone(
            id = "entrance-2", name = "Вход № 2", category = "entrance",
            description = "Вход № 2 — восточный эскалаторный подъём на 2 этаж в сторону Библиотеки и зала «Атом».",
            point = normPoint(71.95f, 34.75f),
            aliases = listOf("Вход № 2", "Вход №2", "Вход 2", "Эскалатор 2", "Восточный вход"),
        ),
        MapZone(
            id = "registration", name = "КПП 1 · Регистрация", category = "service",
            description = "КПП 1 и стойки регистрации (1 этаж, входная площадь — спуск по эскалатору Входа № 1 / № 2). Выдача бейджей.",
            point = normPoint(-46.95f, -3.35f),
            aliases = listOf("КПП 1", "КПП", "Регистрация", "КПП 1, Регистрация", "КПП 1 · Регистрация", "Бейджи", "Аккредитация"),
        ),
        MapZone(
            id = "partner", name = "Партнёрство", category = "partner",
            description = "Зона «Партнеринг», центральная галерея у Зала пленарных заседаний. Деловые встречи 09:00–19:00, слоты по 30 минут.",
            point = normPoint(23.95f, 125.05f),
            aliases = listOf("Партнеринг", "Партнёринг", "Зона партнёринга", "Партнёрство", "partnering", "Деловые встречи", "Биржа контактов"),
        ),
        MapZone(
            id = "poster-1", name = "Постерная сессия", category = "service",
            description = "Постерная сессия, центральная выставочная галерея у зала № 5 «Вектор». Стендовые научные доклады.",
            point = normPoint(-78.05f, 113.95f),
            aliases = listOf("Постерная сессия", "Постеры", "Стендовые доклады", "posters"),
        ),
        MapZone(
            id = "consult", name = "Консультации по биопроцессам", category = "service",
            description = "Зона консультаций по биопроцессам, западная галерея. Экспертная поддержка по биотехнологическим процессам.",
            point = normPoint(-133.55f, 96.55f),
            aliases = listOf("Консультации по биопроцессам", "Консультация по биопроцессам", "Консультации", "Биопроцессы"),
        ),
        MapZone(
            id = "cafe", name = "Кофе-брейк", category = "service",
            description = "Зона кофе-брейка, южное крыло у зала № 2 «Зима». Кофе, напитки и перерывы между сессиями.",
            point = normPoint(-80.45f, -50.45f),
            aliases = listOf("Кофе-брейк", "Кофе", "Питание", "Фуршет", "coffee"),
        ),
        MapZone(
            id = "wardrobe", name = "Гардероб", category = "service",
            description = "Гардероб участников, южное крыло рядом с залом № 2 «Зима» и кофе-брейком. Верхняя одежда и багаж.",
            point = normPoint(-72.05f, -51.95f),
            aliases = listOf("Гардероб", "Раздевалка", "wardrobe", "Одежда"),
        ),
        MapZone(
            id = "info", name = "Информационно-сервисный пункт (Вход № 1)", category = "service",
            description = "Информационно-сервисный пункт у Входа № 1. Помощь с программой, навигацией и место сбора на экскурсию.",
            point = normPoint(-44.15f, 10.15f),
            aliases = listOf("Инфопункт · Вход № 1", "Инфо-пункт", "Информация", "Инфостойка", "Место сбора на экскурсию", "Экскурсия"),
        ),
        MapZone(
            id = "info-2", name = "Информационно-сервисный пункт (Библиотека)", category = "service",
            description = "Информационно-сервисный пункт в восточном крыле у Библиотеки и Входа № 2.",
            point = normPoint(81.55f, 60.55f),
            aliases = listOf("Инфопункт · Библиотека", "Инфостойка Библиотека", "Стойка информации", "Информация"),
        ),
        MapZone(
            id = "photozone", name = "Фотозона (у зала «Мишень»)", category = "service",
            description = "Фотозона в северной части галереи рядом с залом № 1 «Мишень» и Укрытием.",
            point = normPoint(-107.15f, 126.55f),
            aliases = listOf("Фотозона · Север", "Фотозона", "Фото", "photo"),
        ),
        MapZone(
            id = "photozone-2", name = "Фотозона (у Входа № 1)", category = "service",
            description = "Фотозона в центральном атриуме напротив Входа № 1 и выставочных стендов.",
            point = normPoint(-46.25f, 40.15f),
            aliases = listOf("Фотозона · Атриум", "Фотозона 2", "Фотозона", "Фото", "photo"),
        ),
        MapZone(
            id = "escalator-poster", name = "Эскалатор (Постерная сессия)", category = "service",
            description = "Внутренний эскалатор рядом с постерной сессией и залом № 5 «Вектор».",
            point = normPoint(-75.95f, 121.75f),
            aliases = listOf("Эскалатор · Постеры", "Эскалатор", "Подъём"),
        ),
        MapZone(
            id = "toilet-1", name = "Туалеты (конференц-залы)", category = "service",
            description = "Туалеты в северном крыле у залов 1–8. Доступны для маломобильных участников (МГН).",
            point = normPoint(-91.55f, 158.05f),
            aliases = listOf("Туалеты · Залы 1–8", "Туалеты", "Туалет", "Санузел", "WC", "Уборная", "МГН"),
        ),
        MapZone(
            id = "toilet-2", name = "Туалеты (выставочная зона)", category = "service",
            description = "Туалеты в центре рядом с выставочными стендами 9–17 и залом № 5 «Вектор». Доступны для МГН.",
            point = normPoint(-39.65f, 90.55f),
            aliases = listOf("Туалеты · Выставка", "Туалеты", "Туалет", "Санузел", "WC", "Уборная", "МГН"),
        ),
        MapZone(
            id = "toilet-3", name = "Туалеты (зал «Атом»)", category = "service",
            description = "Туалеты в восточном крыле за залом «Атом». Доступны для маломобильных участников (МГН).",
            point = normPoint(146.95f, 58.15f),
            aliases = listOf("Туалеты · Атом", "Туалеты", "Туалет", "Санузел", "WC", "Уборная", "МГН"),
        ),
    ) + boothSpecs.map { b ->
        MapZone(
            id = "stand-${b.number}",
            number = b.number,
            name = b.name,
            category = "stand",
            description = "Выставочный стенд № ${b.number} — ${b.name}. Главная выставочная галерея, 2 этаж.",
            point = normPoint(b.localX, b.localY),
            aliases = listOf(b.name, "Стенд ${b.number}", "Стенд № ${b.number}", "Стенд ${b.number} · ${b.name}", "booth ${b.number}") + b.extraAliases,
        )
    }

    val allZones: List<MapZone> get() = zones

    private val zonesByIdMap: Map<String, MapZone> = zones.associateBy { it.id }

    fun canonicalId(id: String): String = legacyToCanonicalId[id] ?: id

    fun zoneById(id: String): MapZone? = zonesByIdMap[canonicalId(id)]

    fun poiMetaById(id: String): Floor2PoiMeta? = metaByIdMap[canonicalId(id)]

    fun poiByRoomId(roomId: Int): MapZone? = roomIdToPoiId[roomId]?.let(::zoneById)

    private val boothNumberRegex = Regex("""(?:^|[^a-zа-я0-9])(?:partner[-_\s]*)?(?:стенд|stand|booth|экспо|павильон)[-_\s]*(?:№|#)?[-_\s]*(\d{1,2})(?=$|[^\d])""")
    private val pureNumberRegex = Regex("""^(?:№|#)?\s*(\d{1,2})$""")
    private val hallNumberRegex = Regex("""(?:^|[^\d])(?:зал|hall|room|ауд\.?|аудитория|конференц[-\s]?зал)\s*(?:№|#)?\s*([1-8])(?:\b|[^\d])""")
    private val leadingHallNumRegex = Regex("""^([1-8])\.\s*""")
    private val atomRoomRegex = Regex("""(?:^|[^\d])816(?:\b|[^\d])""")
    private val customServerPoiIdRegex = Regex("""^[A-Za-z][A-Za-z0-9]*(?:[_.:-][A-Za-z0-9]+)+$""")
    private val photoWordRegex = Regex("""(?:^|[^a-zа-я0-9])(?:фото|photo)""")
    private val wcWordRegex = Regex("""(?:^|[^a-zа-я0-9])wc(?=$|[^a-zа-я0-9])""")
    private val infoWordRegex = Regex("""(?:^|[^a-zа-я0-9])(?:инфо|info(?=$|[^a-zа-я0-9]))""")
    private val digit2Regex = Regex("""(?:^|[^\d])2(?=$|[^\d])""")
    private val digit3Regex = Regex("""(?:^|[^\d])3(?=$|[^\d])""")

    private val extraBoothMatchTokens: Map<Int, List<String>> = mapOf(
        9 to listOf("химмед", "himmed", "chimmed"),
        10 to listOf("eminence", "эминенс", "епитопе", "epitope"),
        11 to listOf("хеликон", "helicon"),
        12 to listOf("диаэм", "diaem", "dia-m"),
        13 to listOf("bioengine", "биоэнджин"),
        14 to listOf("озон фармацевтика", "озон", "ozon", "мабскейл", "mabscale"),
        15 to listOf("физлабприбор", "fizlabpribor"),
        16 to listOf("лакопа", "лакока", "lakopa"),
        17 to listOf("артбиолент", "artbiolent"),
        18 to listOf("астразенека", "астра зенека", "astrazeneca"),
        19 to listOf("генериум", "generium"),
        20 to listOf("биолайн", "биолаф", "bioline"),
        21 to listOf("химрар", "chemrar", "himrar"),
        22 to listOf("биомирикс", "биомикрик", "biomirix"),
        23 to listOf("владисарт", "vladisart"),
        24 to listOf("биолабмикс", "biolabmix"),
        25 to listOf("пущинские", "pushchino"),
        26 to listOf("алианбио", "алиантбио", "alianbio"),
        27 to listOf("гринвэн", "гринвен", "гринвиск", "greenvan"),
        28 to listOf("техноинфо", "technoinfo"),
        29 to listOf("фармсервис", "фармасирвис", "pharmservice"),
        30 to listOf("бмк групп", "бмк", "bmk"),
        31 to listOf("информац. партнер", "информ. партнер", "информационный партнер"),
    )

    private fun boothTokenRegex(token: String): Regex = when {
        token == "озон" -> Regex("""(?:^|[^a-zа-я0-9])озон(?:[ауе]|ом)?(?=$|[^a-zа-я0-9])""")
        token.length <= 4 -> Regex("""(?:^|[^a-zа-я0-9])""" + Regex.escape(token) + """(?=$|[^a-zа-я0-9])""")
        else -> Regex("""(?:^|[^a-zа-я0-9])""" + Regex.escape(token))
    }

    private val boothSearchIndex: List<Pair<String, List<Regex>>> = boothSpecs.map { b ->
        val tokens = buildList {
            val fullName = normRoom(b.name)
            if (fullName.isNotBlank()) add(fullName)
            b.name.split('/').forEach { part ->
                val p = normRoom(part)
                if (p.length >= 3 && p != "партнер") add(p)
            }
            b.extraAliases.forEach { alias ->
                val a = normRoom(alias)
                if (a.length >= 3 && a != "партнер") add(a)
            }
            extraBoothMatchTokens[b.number].orEmpty().forEach { token ->
                val t = normRoom(token)
                if (t.isNotBlank()) add(t)
            }
        }.distinct()
        "stand-${b.number}" to tokens.map(::boothTokenRegex)
    }

    private val exactOfficialNameToId: Map<String, String> = buildMap {
        allPoiMeta.forEach { m ->
            val key = normRoom(m.shortName)
            if (key.isNotEmpty() && key !in this) put(key, m.id)
        }
        zones.forEach { z ->
            val key = normRoom(z.name)
            if (key.isNotEmpty() && key !in this) put(key, z.id)
        }
    }

    /**
     * Returns true when [raw] looks like an admin-defined custom server POI slug from `/api/v1/map/config`
     * (e.g. `custom_coffee_vip`, `vip-lounge`, `press_center`) that is not a static built-in POI ID.
     */
    fun isCustomServerPoiId(raw: String): Boolean {
        val clean = raw.trim()
        if (clean.length !in 2..100) return false
        val lower = clean.lowercase()
        if (lower in legacyToCanonicalId) return false
        if (lower.startsWith("pov_")) return false
        return customServerPoiIdRegex.matches(clean)
    }

    /**
     * Resolves a venue/hall/booth/meeting location string into a canonical Floor-2 POI ID
     * (or preserves a custom server POI slug), returning `null` if no deterministic token is present.
     */
    fun resolvePoiIdOrNull(location: String?, fallbackKind: String = "session"): String? {
        val raw = location.orEmpty().trim()
        if (raw.isBlank()) return null
        val lowerRaw = raw.lowercase()
        val clean = normRoom(raw)

        // 1. Direct canonical or legacy POI ID match (e.g. "hall-4", "booth_18", "partner-booth-18", "partnering")
        legacyToCanonicalId[lowerRaw]?.let { return it }
        legacyToCanonicalId[clean]?.let { return it }

        // 2. Explicit exhibition booth number 9..31 (supports "Стенд 18", "booth-18", "partner-booth-18", "stand_18")
        boothNumberRegex.find(clean)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { num ->
            if (num in 9..31) return "stand-$num"
        }
        val kindLower = fallbackKind.trim().lowercase()
        if (kindLower in setOf("booth", "stand", "exhibitor", "partner_booth")) {
            pureNumberRegex.find(clean)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { num ->
                if (num in 9..31) return "stand-$num"
            }
        }

        // 3. Preserve admin-defined custom server POI IDs (e.g. "custom_coffee_vip", "vip-press-zone")
        // so native navigators resolve them against live `/api/v1/map/config` overrides instead of overwriting.
        if (isCustomServerPoiId(raw)) return raw

        // 4. Exact match on official Floor-2 POI shortName / zone name (all 51 are unique)
        exactOfficialNameToId[clean]?.let { return it }

        // 5. Specific multi-location services BEFORE generic halls / library / entrances / booths
        // 5a. Photozones (checked before booths & halls so "Фотозона" never matches "озон" or "Мишень")
        if (clean.contains("фотозон") || photoWordRegex.containsMatchIn(clean)) {
            return if (clean.contains("атриум") || clean.contains("вход") || digit2Regex.containsMatchIn(clean)) {
                "photozone-2"
            } else {
                "photozone"
            }
        }

        // 5b. Toilets (distinguishes Залы 1-8 / Выставка / Атом before "атом" or halls hijack them)
        if (clean.contains("туалет") || clean.contains("санузел") || clean.contains("сан узел") ||
            clean.contains("сан.узел") || clean.contains("уборн") || clean.contains("с/у") ||
            wcWordRegex.containsMatchIn(clean)
        ) {
            return when {
                clean.contains("атом") || clean.contains("atom") || clean.contains("1434") ||
                    digit3Regex.containsMatchIn(clean) -> "toilet-3"
                clean.contains("выстав") || clean.contains("стенд") || clean.contains("экспо") ||
                    clean.contains("вектор") || clean.contains("1371") ||
                    digit2Regex.containsMatchIn(clean) -> "toilet-2"
                else -> "toilet-1"
            }
        }

        // 5c. Escalators (distinguishes Entrance 1 / Entrance 2 / Poster escalator before "постер" hijacks it)
        if (clean.contains("эскалатор") || clean.contains("escalator")) {
            return when {
                clean.contains("вход 2") || clean.contains("вход № 2") || clean.contains("вход №2") ||
                    clean.contains("эскалатор 2") || clean.contains("атом") || clean.contains("восточн") -> "entrance-2"
                clean.contains("вход 1") || clean.contains("вход № 1") || clean.contains("вход №1") ||
                    clean.contains("эскалатор 1") || clean.contains("главн") -> "entrance-1"
                else -> "escalator-poster"
            }
        }

        // 5d. Info points (checked before "библиотек" and "вход 1", while not hijacking Stand 28/31)
        val isInfoBooth = clean.contains("техноинфо") || clean.contains("technoinfo") ||
            (clean.contains("информ") && clean.contains("партнер"))
        if (!isInfoBooth && (
                infoWordRegex.containsMatchIn(clean) ||
                    clean.contains("экскурс") ||
                    clean.contains("стойка информац")
                )
        ) {
            return if (clean.contains("библиотек") || clean.contains("library") ||
                clean.contains("вход 2") || clean.contains("вход № 2") || clean.contains("вход №2") ||
                digit2Regex.containsMatchIn(clean)
            ) {
                "info-2"
            } else {
                "info"
            }
        }

        // 5e. Registration, wardrobe, shelter, coffee break (before halls/entrances)
        when {
            clean.contains("регистрац") || clean.contains("кпп") || clean.contains("бейдж") ||
                clean.contains("аккредитац") || clean.contains("registration") -> return "registration"
            clean.contains("гардероб") || clean.contains("wardrobe") || clean.contains("раздевалк") -> return "wardrobe"
            clean.contains("укрыти") || clean.contains("shelter") -> return "shelter"
            clean.contains("кофе") || clean.contains("coffee") || clean.contains("фуршет") ||
                clean.contains("обед") || clean.contains("lunch") || clean.contains("питани") ||
                clean.contains("кафе") || clean.contains("cafe") -> return "cafe"
        }

        // 6. Exhibition company name / alias word-boundary match (booths 9..31)
        boothSearchIndex.firstOrNull { (_, regexes) ->
            regexes.any { it.containsMatchIn(clean) }
        }?.let { return it.first }

        // 7. Conference halls 1..8 (Russian & English names, aliases, room numbers, nav IDs)
        val explicitHallNum = hallNumberRegex.find(clean)?.groupValues?.getOrNull(1)?.toIntOrNull()
        when {
            explicitHallNum == 1 || clean.contains("мишен") || clean.contains("mishen") || clean.contains("target") ||
                clean == "технологии" || clean.contains("зал технолог") || clean.contains("1245") -> return "hall-1"
            explicitHallNum == 2 || clean.contains("зим") || clean.contains("zima") || clean.contains("winter") ||
                clean == "стартапы" || clean.contains("зал стартап") || clean.contains("1579") -> return "hall-2"
            explicitHallNum == 3 || clean.contains("молекул") || clean.contains("molekul") || clean.contains("molecule") ||
                clean.contains("1139") -> return "hall-3"
            explicitHallNum == 4 || clean.contains("геном") || clean.contains("genom") ||
                clean.contains("1067") -> return "hall-4"
            explicitHallNum == 5 || clean.contains("вектор") || clean.contains("vektor") || clean.contains("vector") ||
                clean == "биотех" || clean.contains("зал биотех") || clean.contains("1141") -> return "hall-5"
            explicitHallNum == 6 || clean.contains("лиганд") || clean.contains("ligand") ||
                clean == "инвестор" || clean.contains("зал инвестор") || clean.contains("1138") -> return "hall-6"
            explicitHallNum == 7 || clean.contains("динамик") || clean.contains("dinamik") || clean.contains("dynamic") ||
                clean.contains("1162") -> return "hall-7"
            explicitHallNum == 8 || clean.contains("спикер") || clean.contains("speaker") ||
                clean.contains("1066") -> return "hall-8"
        }

        // 8. Major halls, entrances & conference zones
        when {
            clean.contains("пленар") || clean.contains("plenary") || clean.contains("главн") ||
                clean.contains("main hall") || clean.contains("большой зал") || clean.contains("1055") -> return "plenary"
            clean.contains("атом") || clean.contains("atom") || clean.contains("росатом") ||
                clean.contains("rosatom") || atomRoomRegex.containsMatchIn(clean) || clean.contains("1165") -> return "atom"
            clean.contains("библиотек") || clean.contains("library") || clean.contains("читальн") ||
                clean.contains("1325") -> return "library"
            clean.contains("постер") || clean.contains("poster") || clean.contains("стендов") -> return "poster-1"
            clean.contains("биопроцесс") || clean.contains("bioprocess") ||
                clean.contains("консультац") || clean.contains("consult") -> return "consult"
            clean.contains("партнер") || clean.contains("partner") || clean.contains("стол") ||
                clean.contains("table") || clean.contains("переговор") || clean.contains("meeting") ||
                clean.contains("1:1") || clean.contains("лаунж") || clean.contains("lounge") ||
                clean.contains("биржа контакт") || clean.contains("нетворк") || clean.contains("network") -> return "partner"
            clean.contains("вход 2") || clean.contains("вход № 2") || clean.contains("вход №2") ||
                clean.contains("entrance 2") || clean.contains("восточн") -> return "entrance-2"
            clean.contains("вход 1") || clean.contains("вход № 1") || clean.contains("вход №1") ||
                clean.contains("entrance 1") -> return "entrance-1"
        }

        // 9. Exact alias match across all 51 Floor-2 zones
        zones.firstOrNull { zone ->
            zone.aliases.any { normRoom(it) == clean }
        }?.let { return it.id }

        // 10. Numbered hall list prefix like "1. Мишень" / "4. Геном" (never matches "2 этаж")
        leadingHallNumRegex.find(clean)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { num ->
            if (num in 1..8) return "hall-$num"
        }

        return null
    }

    /**
     * Resolves known Floor-2 POI/venue strings to canonical IDs while preserving any custom server POI ID
     * verbatim for native navigator resolution against `/api/v1/map/config`.
     */
    fun resolvePoiForLaunch(raw: String?): String? {
        val clean = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return zoneById(clean)?.id ?: resolvePoiIdOrNull(clean) ?: clean
    }

    /**
     * Deterministic Venue/Hall/Booth/Meeting -> Floor-2 POI ID resolver.
     * Always returns a valid canonical POI ID present in [allPoiMeta] and [zones].
     */
    fun resolvePoiForVenue(location: String?, fallbackKind: String = "session"): String {
        resolvePoiIdOrNull(location, fallbackKind)?.let { return it }
        return when (fallbackKind.trim().lowercase()) {
            "meeting", "1:1", "partner", "partnering", "workshop" -> "partner"
            "booth", "stand", "exhibitor", "partner_booth" -> "stand-9"
            "registration" -> "registration"
            "break", "lunch", "coffee", "cafe" -> "cafe"
            "poster" -> "poster-1"
            "consult", "consultation" -> "consult"
            "plenary", "closing", "social" -> "plenary"
            "business" -> "hall-6"
            "tech" -> "hall-5"
            else -> "plenary"
        }
    }

    fun resolveZoneForVenue(location: String?, fallbackKind: String = "session"): MapZone =
        zoneById(resolvePoiForVenue(location, fallbackKind)) ?: zones.first()

    fun zoneForRoom(room: String?, kind: String = "", category: String = ""): MapZone {
        resolvePoiIdOrNull(room, kind.ifBlank { "session" })?.let { resolved ->
            zoneById(resolved)?.let { return it }
        }
        val fallback = when (kind.lowercase()) {
            "registration" -> "registration"
            "break", "lunch" -> "cafe"
            "plenary", "closing", "social" -> "plenary"
            "workshop", "meeting" -> "partner"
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

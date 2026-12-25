package ru.siriusbiotech.app.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import ru.siriusbiotech.app.AppFontFamily
import ru.siriusbiotech.app.PlatformBackHandler
import ru.siriusbiotech.app.design.AppSpacing
import ru.siriusbiotech.app.design.MssAnimatedChevron
import ru.siriusbiotech.app.design.MssBottomSheet
import ru.siriusbiotech.app.design.MssDivider
import ru.siriusbiotech.app.design.MssElevation
import ru.siriusbiotech.app.design.MssEmptyState
import ru.siriusbiotech.app.design.MssExpandableCardContent
import ru.siriusbiotech.app.design.MssFavoriteToggle
import ru.siriusbiotech.app.design.MssFilterChip
import ru.siriusbiotech.app.design.MssMotion
import ru.siriusbiotech.app.design.MssRouteActionBanner
import ru.siriusbiotech.app.design.MssScrollElevationShadow
import ru.siriusbiotech.app.design.MssSearchField
import ru.siriusbiotech.app.design.MssShapes
import ru.siriusbiotech.app.design.MssTopBar
import ru.siriusbiotech.app.design.MssTopBarActionButton
import ru.siriusbiotech.app.design.SegmentedTabs
import ru.siriusbiotech.app.design.SiriusButton
import ru.siriusbiotech.app.design.SiriusColors
import ru.siriusbiotech.app.design.SiriusTextField
import ru.siriusbiotech.app.design.SwipeRefreshBox
import ru.siriusbiotech.app.design.Tag
import ru.siriusbiotech.app.design.WireIcons
import ru.siriusbiotech.app.design.WireText
import ru.siriusbiotech.app.design.mssFadeTransition
import ru.siriusbiotech.app.design.mssMenuViewPress
import ru.siriusbiotech.app.design.mssSpringFromRight

// ---------------------------------------------------------------------------
// Authentic MSS Ticket Vector (`res/drawable/icon_ticket_16.xml`, 32x32)
// Used inside `catalog_item_booking.xml` (`24dp × 24dp`, tinted `colorPrimary`)
// ---------------------------------------------------------------------------

private val MssTicketIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "mss_icon_ticket_16",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 32f,
        viewportHeight = 32f,
    ).apply {
        addPath(
            pathData = PathParser()
                .parsePathString(
                    "M8,22.193L8,22a1.33,1.33 0,0 1,1.333 -1.332c0.737,0 1.334,0.59 1.334,1.332v0.194a4.676,4.676 0,0 1,2.5 1.813c0.49,-0.005 16.167,-0.005 16.167,-0.005v-16S13.691,8 13.168,7.993a4.676,4.676 0,0 1,-2.501 1.814L10.667,10a1.33,1.33 0,0 1,-1.334 1.332c-0.736,0 -1.333,-0.59 -1.333,-1.332v-0.194A4.676,4.676 0,0 1,5.504 8L2.668,8v16s2.305,0 2.836,-0.002A4.676,4.676 0,0 1,8 22.193zM1.334,26.667A1.331,1.331 0,0 1,0 25.332L0,6.668c0,-0.737 0.597,-1.335 1.334,-1.335h5.334c0.368,0 0.749,0.278 0.891,0.633 0,0 0.231,1.367 1.774,1.367 1.544,0 1.774,-1.367 1.774,-1.367 0.125,-0.35 0.53,-0.633 0.892,-0.633h18.667c0.737,0 1.334,0.593 1.334,1.335v18.664c0,0.737 -0.597,1.335 -1.334,1.335L11.999,26.667c-0.368,0 -0.76,-0.278 -0.903,-0.611 0,0 -0.302,-1.39 -1.763,-1.39 -1.46,0 -1.763,1.39 -1.763,1.39 -0.13,0.337 -0.526,0.61 -0.902,0.61L1.334,26.666zM8,14a1.33,1.33 0,0 1,1.333 -1.333A1.33,1.33 0,0 1,10.667 14a1.33,1.33 0,0 1,-1.334 1.333A1.33,1.33 0,0 1,8 14zM8,18a1.33,1.33 0,0 1,1.333 -1.333A1.33,1.33 0,0 1,10.667 18a1.33,1.33 0,0 1,-1.334 1.333A1.33,1.33 0,0 1,8 18zM14.667,12c0,-0.736 0.595,-1.333 1.33,-1.333h9.34c0.734,0 1.33,0.591 1.33,1.333 0,0.736 -0.595,1.333 -1.33,1.333h-9.34c-0.735,0 -1.33,-0.591 -1.33,-1.333zM14.667,16c0,-0.736 0.598,-1.333 1.337,-1.333h6.659C23.4,14.667 24,15.258 24,16c0,0.736 -0.598,1.333 -1.337,1.333h-6.66A1.332,1.332 0,0 1,14.668 16zM14.667,20c0,-0.736 0.598,-1.333 1.337,-1.333h6.659C23.4,18.667 24,19.258 24,20c0,0.736 -0.598,1.333 -1.337,1.333h-6.66A1.332,1.332 0,0 1,14.668 20z",
                )
                .toNodes(),
            pathFillType = PathFillType.EvenOdd,
            fill = SolidColor(Color.White),
        )
    }.build()
}

// ---------------------------------------------------------------------------
// Self-contained Models & Complete 23-Booth Sirius Biotech 2027 Exhibitor Catalog
// ---------------------------------------------------------------------------

enum class BoothMeetingSpecialty(
    val code: String,
    val title: String,
    val subtitle: String,
) {
    BD("BD", "BD", "Партнёрство, лицензирование, коммерция"),
    RD("R&D", "R&D", "Наука, технологии, совместные исследования"),
    HR("HR", "HR", "Поиск работы, стажировки, вакансии"),
}

data class PartnerBoothUi(
    val id: String,
    val boothNumber: Int,
    val zoneId: String,
    val floor: Int = 2,
    val name: String,
    val category: String,
    val description: String,
    val tags: List<String> = emptyList(),
    val specialties: List<BoothMeetingSpecialty> = BoothMeetingSpecialty.entries,
)

data class BoothMeetingBookingRequest(
    val partnerId: String,
    val partnerName: String,
    val boothNumber: Int,
    val zoneId: String,
    val floor: Int,
    val specialty: BoothMeetingSpecialty,
    val dayLabel: String,
    val dateIso: String,
    val slotLabel: String,
    val note: String,
)

/**
 * Canonical 23 Biotech exhibitors/booths matching Floor-2 stand polygons `stand-9`..`stand-31`
 * from `MapVenueData.kt` and `SEED_PARTNERS` from `backend/partners_router.py`.
 */
val SIRIUS_BIOTECH_2027_EXHIBITORS: List<PartnerBoothUi> = listOf(
    PartnerBoothUi(
        id = "partner-booth-9",
        boothNumber = 9,
        zoneId = "stand-9",
        name = "ТД ХИММЕД",
        category = "Оборудование и реагенты",
        description = "Крупнейший поставщик химических реактивов, растворителей высокой чистоты, фармсубстанций и аналитического оборудования для R&D и фармацевтических лабораторий.",
        tags = listOf("Реактивы", "Фармсубстанции", "Лабораторное оборудование"),
    ),
    PartnerBoothUi(
        id = "partner-booth-10",
        boothNumber = 10,
        zoneId = "stand-10",
        name = "Eminence",
        category = "Оборудование и реагенты",
        description = "Технологические решения для биофармацевтических производств: биореакторы, одноразовые системы, хроматографические линии и инжиниринг чистых помещений.",
        tags = listOf("Биореакторы", "Одноразовые системы", "Хроматография"),
    ),
    PartnerBoothUi(
        id = "partner-booth-11",
        boothNumber = 11,
        zoneId = "stand-11",
        name = "Компания Хеликон",
        category = "Оборудование и реагенты",
        description = "Комплексное оснащение молекулярно-биологических, генетических и клеточных лабораторий: реагенты, платформы секвенирования и ПЦР, пластик и сервис.",
        tags = listOf("Секвенирование и ПЦР", "Клеточные лаборатории", "Реагенты"),
    ),
    PartnerBoothUi(
        id = "partner-booth-12",
        boothNumber = 12,
        zoneId = "stand-12",
        name = "ДИАЭМ",
        category = "Оборудование и реагенты",
        description = "Поставщик научного, лабораторного и биотехнологического оборудования, реагентов и расходных материалов для биофармацевтики и лабораторий контроля качества.",
        tags = listOf("Аналитическое оборудование", "Биореакторы", "Контроль качества"),
    ),
    PartnerBoothUi(
        id = "partner-booth-13",
        boothNumber = 13,
        zoneId = "stand-13",
        name = "BioEngine",
        category = "Биотех и R&D",
        description = "Разработчик химически определённых бессывороточных питательных сред, добавок и решений для культивирования клеточных линий и производства вирусных векторов.",
        tags = listOf("Питательные среды", "Культивирование", "Вирусные векторы"),
    ),
    PartnerBoothUi(
        id = "partner-booth-14",
        boothNumber = 14,
        zoneId = "stand-14",
        name = "Озон фармацевтика / Мабскейл",
        category = "Фарма и производство",
        description = "Фармацевтическая группа полного цикла и биотехнологическая компания «Мабскейл»: R&D, доклиника, клинические исследования и фармпроизводство моноклональных антител и биосимиляров.",
        tags = listOf("Антитела", "Биосимиляры", "Фармпроизводство"),
    ),
    PartnerBoothUi(
        id = "partner-booth-15",
        boothNumber = 15,
        zoneId = "stand-15",
        name = "Физлабприбор",
        category = "Оборудование и реагенты",
        description = "Поставщик систем стерилизующей фильтрации, хроматографии, тангенциальной фильтрации и микробиологического контроля для фармацевтических площадок.",
        tags = listOf("Стерилизующая фильтрация", "Хроматография", "Контроль качества"),
    ),
    PartnerBoothUi(
        id = "partner-booth-16",
        boothNumber = 16,
        zoneId = "stand-16",
        name = "Лакопа",
        category = "Оборудование и реагенты",
        description = "Инженерные решения для стерильного розлива, первичной упаковки, укупорочных систем и квалификации фармацевтического оборудования.",
        tags = listOf("Стерильный розлив", "Упаковка", "Квалификация оборудования"),
    ),
    PartnerBoothUi(
        id = "partner-booth-17",
        boothNumber = 17,
        zoneId = "stand-17",
        name = "Артбиолент",
        category = "Биотех и R&D",
        description = "Биотехнологическая компания в области лентивирусных векторов, клеточной инженерии и платформенных инструментов для создания CAR-T и генной терапии.",
        tags = listOf("Лентивирусные векторы", "CAR-T", "Генная терапия"),
    ),
    PartnerBoothUi(
        id = "partner-booth-18",
        boothNumber = 18,
        zoneId = "stand-18",
        name = "АстраЗенека",
        category = "Фарма и производство",
        description = "Глобальная научно-ориентированная биофармацевтическая компания с фокусом на онкологию, орфанные, кардиометаболические, респираторные и иммунологические заболевания.",
        tags = listOf("Онкология", "Лицензирование", "Биопрепараты"),
    ),
    PartnerBoothUi(
        id = "partner-booth-19",
        boothNumber = 19,
        zoneId = "stand-19",
        name = "Генериум",
        category = "Фарма и производство",
        description = "Лидер российской биофармацевтики: полный цикл разработки и фармпроизводства оригинальных биопрепаратов, средств для орфанных заболеваний, клеточной и генной терапии.",
        tags = listOf("Орфанные", "Клеточная терапия", "Фармпроизводство"),
    ),
    PartnerBoothUi(
        id = "partner-booth-20",
        boothNumber = 20,
        zoneId = "stand-20",
        name = "Биолайн",
        category = "Оборудование и реагенты",
        description = "Поставщик аналитического, клеточного и диагностического оборудования: проточная цитометрия, секвенирование, автоматизация пробоподготовки и реагентика.",
        tags = listOf("Проточная цитометрия", "Секвенирование", "Автоматизация"),
    ),
    PartnerBoothUi(
        id = "partner-booth-21",
        boothNumber = 21,
        zoneId = "stand-21",
        name = "НИИ ХимРар",
        category = "Исследования и наука",
        description = "Интегрированный исследовательский центр: контрактная медицинская химия, скрининг, фармакокинетика и токсикология, доклинические исследования и масштабирование технологий синтеза АФС.",
        tags = listOf("Доклиника", "Медхимия", "Контрактные исследования"),
    ),
    PartnerBoothUi(
        id = "partner-booth-22",
        boothNumber = 22,
        zoneId = "stand-22",
        name = "Биомирикс",
        category = "Биотех и R&D",
        description = "Биотехнологический разработчик мультиомиксных платформ, биоинформатического поиска мишеней и AI-инженерии терапевтических белков и систем доставки.",
        tags = listOf("Мультиомикс", "Биоинформатика", "Белковая инженерия"),
    ),
    PartnerBoothUi(
        id = "partner-booth-23",
        boothNumber = 23,
        zoneId = "stand-23",
        name = "Владисарт",
        category = "Оборудование и реагенты",
        description = "Российский производитель мембранных фильтров, капсул и кассет тангенциальной фильтрации для биофармацевтики, вакцинного и LNP-производства.",
        tags = listOf("Фильтрация", "Очистка и фильтрация", "Фармпроизводство"),
    ),
    PartnerBoothUi(
        id = "partner-booth-24",
        boothNumber = 24,
        zoneId = "stand-24",
        name = "Биолабмикс",
        category = "Оборудование и реагенты",
        description = "Отечественный производитель ферментов, модифицированных нуклеотидов, кэп-аналогов для синтеза мРНК, наборов для ПЦР и секвенирования, а также реагентов для редактирования генома.",
        tags = listOf("мРНК", "Ферменты", "ПЦР и диагностика"),
    ),
    PartnerBoothUi(
        id = "partner-booth-25",
        boothNumber = 25,
        zoneId = "stand-25",
        name = "Компания Пущинские Лаборатории",
        category = "Исследования и наука",
        description = "Контрактные исследования и разработка биотехнологических продуктов: создание штаммов-продуцентов, биоаналитика, иммуногенность и доклинические модели.",
        tags = listOf("Штаммы-продуценты", "Биоаналитика", "Доклинические модели"),
    ),
    PartnerBoothUi(
        id = "partner-booth-26",
        boothNumber = 26,
        zoneId = "stand-26",
        name = "АлианБио",
        category = "Оборудование и реагенты",
        description = "Специализированные реагенты, рекомбинантные цитокины, антитела для проточной цитометрии и питательные среды для клеточной терапии и иммунологии.",
        tags = listOf("Цитокины", "Антитела", "Питательные среды"),
    ),
    PartnerBoothUi(
        id = "partner-booth-27",
        boothNumber = 27,
        zoneId = "stand-27",
        name = "Гринвэн",
        category = "Оборудование и реагенты",
        description = "Лабораторное и хроматографическое оборудование, системы очистки воды, климатические камеры стабильности и комплектация аналитических лабораторий.",
        tags = listOf("Хроматография", "Очистка воды", "Аналитика"),
    ),
    PartnerBoothUi(
        id = "partner-booth-28",
        boothNumber = 28,
        zoneId = "stand-28",
        name = "Техноинфо",
        category = "Оборудование и реагенты",
        description = "Инженерный центр поставки, методической поддержки и сервиса масс-спектрометрического, ЯМР, хроматографического и биофизического оборудования.",
        tags = listOf("Масс-спектрометрия", "Хроматография", "Контроль качества"),
    ),
    PartnerBoothUi(
        id = "partner-booth-29",
        boothNumber = 29,
        zoneId = "stand-29",
        name = "Фармсервис",
        category = "Исследования и наука",
        description = "Регуляторное сопровождение, организация клинических исследований I–IV фаз, регистрация лекарственных средств в РФ и ЕАЭС, фармаконадзор и производственный аудит.",
        tags = listOf("Регуляторика", "Клинические исследования", "Фармаконадзор"),
    ),
    PartnerBoothUi(
        id = "partner-booth-30",
        boothNumber = 30,
        zoneId = "stand-30",
        name = "БМК Групп",
        category = "Исследования и наука",
        description = "Контрактная разработка биомедицинских клеточных продуктов (БМКП), проектирование производственных участков, валидация чистых помещений и трансфер биотехнологий.",
        tags = listOf("Клеточные продукты", "Чистые производства", "Трансфер технологий"),
    ),
    PartnerBoothUi(
        id = "partner-booth-31",
        boothNumber = 31,
        zoneId = "stand-31",
        name = "Информац. партнер",
        category = "Медиа",
        description = "Объединённый пресс-стенд официальных информационных партнёров саммита (GxP News, ПЦР.Новости, Биомолекула): интервью, репортажи и освещение сделок.",
        tags = listOf("Медиа", "Пресса", "Аналитика"),
        specialties = BoothMeetingSpecialty.entries,
    ),
)

private val PARTNER_CATEGORIES: List<String> = listOf(
    "Фарма и производство",
    "Биотех и R&D",
    "Оборудование и реагенты",
    "Исследования и наука",
    "Медиа",
)

private val BOOTH_BOOKING_DAYS: List<Pair<String, String>> = listOf(
    "2027-05-20" to "20 мая",
    "2027-05-21" to "21 мая",
    "2027-05-22" to "22 мая",
)

private val BOOTH_15_MIN_SLOTS: List<String> = listOf(
    "10:00–10:15",
    "10:30–10:45",
    "11:00–11:15",
    "11:30–11:45",
    "12:00–12:15",
    "14:00–14:15",
    "14:30–14:45",
    "15:00–15:15",
    "15:30–15:45",
    "16:00–16:15",
    "16:30–16:45",
    "17:00–17:15",
)

// ---------------------------------------------------------------------------
// Authentic MSS Catalog Screen (`catalog_view.xml` + `catalog_search_view.xml`)
// ---------------------------------------------------------------------------

@Composable
fun PartnersCatalogScreen(
    exhibitors: List<PartnerBoothUi> = SIRIUS_BIOTECH_2027_EXHIBITORS,
    initialBookmarkedIds: Set<String> = emptySet(),
    onToggleBookmark: (partnerId: String, bookmarked: Boolean) -> Unit = { _, _ -> },
    onOpenOnFloor2Map: (zoneId: String, boothNumber: Int) -> Unit = { _, _ -> },
    onBookBoothMeeting: (BoothMeetingBookingRequest) -> Unit = {},
    onBack: () -> Unit = {},
    refreshing: Boolean = false,
    onRefresh: (() -> Unit)? = null,
) {
    var searchActive by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf<String?>(null) }
    var onlyBookmarked by remember { mutableStateOf(false) }
    var expandedIds by remember { mutableStateOf(setOf<String>()) }
    var bookingTarget by remember { mutableStateOf<PartnerBoothUi?>(null) }
    var bookedSlotByPartnerId by remember { mutableStateOf(mapOf<String, String>()) }
    var lastConfirmationText by remember { mutableStateOf<String?>(null) }

    // Authoritative bookmark count computed strictly against visible exhibitors (fixes P2-37 dual IDs)
    val activeBookmarkedCount = remember(exhibitors, initialBookmarkedIds) {
        exhibitors.count { it.id in initialBookmarkedIds }
    }

    val categories = remember(exhibitors) {
        (PARTNER_CATEGORIES + exhibitors.mapNotNull { it.category.trim().takeIf { c -> c.isNotEmpty() } }).distinct()
    }

    // Gate initial staggered entrance so subsequent scrolling / filtering stays instantaneous
    var initialEntranceFinished by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(1500L)
        initialEntranceFinished = true
    }

    PlatformBackHandler(enabled = searchActive) {
        searchActive = false
        query = ""
    }

    val browseFiltered = remember(exhibitors, selectedCategory, onlyBookmarked, initialBookmarkedIds) {
        exhibitors.filter { item ->
            val categoryOk = selectedCategory == null || item.category == selectedCategory
            val bookmarkOk = !onlyBookmarked || item.id in initialBookmarkedIds
            categoryOk && bookmarkOk
        }
    }

    val searchFiltered = remember(exhibitors, query) {
        val needle = query.trim().lowercase()
        if (needle.isEmpty()) {
            emptyList()
        } else {
            exhibitors.filter { item -> matchesPartnerQuery(item, needle) }
        }
    }

    // Delegate bookmark changes directly to AppState so guest guards and server rollbacks are authoritative
    fun togglePartnerBookmark(partner: PartnerBoothUi) {
        val next = partner.id !in initialBookmarkedIds
        onToggleBookmark(partner.id, next)
    }

    fun togglePartnerExpanded(partnerId: String) {
        expandedIds = if (partnerId in expandedIds) expandedIds - partnerId else expandedIds + partnerId
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(SiriusColors.Background),
    ) {
        AnimatedContent(
            targetState = searchActive,
            transitionSpec = { mssFadeTransition() },
            label = "CatalogSearchTransition",
            modifier = Modifier.fillMaxSize(),
        ) { isSearchMode ->
            if (!isSearchMode) {
                // -----------------------------------------------------------------
                // Exact `catalog_view.xml`: Dynamic Toolbar + Filter Rail + ContentCard
                // -----------------------------------------------------------------
                val browseScrollState = rememberScrollState()
                val isScrolled = browseScrollState.value > 0

                Column(modifier = Modifier.fillMaxSize()) {
                    MssTopBar(
                        title = "Партнёры",
                        onBack = onBack,
                        scrolled = false,
                        backgroundColor = SiriusColors.Background,
                        actions = {
                            MssTopBarActionButton(
                                icon = WireIcons.Search,
                                contentDescription = "Поиск",
                                onClick = { searchActive = true },
                            )
                        },
                    )

                    // Staggered horizontal MSS filter chips (`spring_from_right_layout_animation.xml`)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(
                                start = AppSpacing.contentCardMarginH,
                                end = AppSpacing.contentCardMarginH,
                                top = 2.dp,
                                bottom = 8.dp,
                            ),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        val animateChips = remember { !initialEntranceFinished }
                        MssFilterChip(
                            text = "Все",
                            count = exhibitors.size,
                            selected = !onlyBookmarked && selectedCategory == null,
                            onClick = {
                                onlyBookmarked = false
                                selectedCategory = null
                            },
                            modifier = Modifier.mssSpringFromRight(index = 0, enabled = animateChips),
                        )
                        MssFilterChip(
                            text = "Избранные",
                            leadingIcon = WireIcons.StarFilled,
                            count = activeBookmarkedCount.takeIf { it > 0 },
                            selected = onlyBookmarked,
                            onClick = { onlyBookmarked = !onlyBookmarked },
                            modifier = Modifier.mssSpringFromRight(index = 1, enabled = animateChips),
                        )
                        categories.forEachIndexed { catIdx, category ->
                            MssFilterChip(
                                text = category,
                                selected = !onlyBookmarked && selectedCategory == category,
                                onClick = {
                                    onlyBookmarked = false
                                    selectedCategory = if (selectedCategory == category) null else category
                                },
                                modifier = Modifier.mssSpringFromRight(index = catIdx + 2, enabled = animateChips),
                            )
                        }
                    }

                    // Signature floating white `Widget.Eventicious.ContentCard` (`6dp` top corners, `10dp` horizontal margin)
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .padding(
                                start = AppSpacing.contentCardMarginH,
                                end = AppSpacing.contentCardMarginH,
                                top = 1.dp,
                            )
                            .then(
                                if (!SiriusColors.isDark) {
                                    Modifier.shadow(MssElevation.ContentCard, MssShapes.ContentCardTop)
                                } else {
                                    Modifier
                                },
                            )
                            .clip(MssShapes.ContentCardTop)
                            .background(SiriusColors.Surface)
                            .border(1.dp, SiriusColors.OutlineVariant, MssShapes.ContentCardTop),
                    ) {
                        SwipeRefreshBox(
                            refreshing = refreshing,
                            onRefresh = onRefresh ?: {},
                            modifier = Modifier.fillMaxSize(),
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .verticalScroll(browseScrollState)
                                    .navigationBarsPadding(),
                            ) {
                                AnimatedVisibility(
                                    visible = !lastConfirmationText.isNullOrBlank(),
                                    enter = expandVertically(
                                        animationSpec = tween(
                                            durationMillis = MssMotion.ExpandDurationMs,
                                            easing = MssMotion.FastOutExtraSlowIn,
                                        ),
                                    ) + fadeIn(tween(MssMotion.ShortAnimMs)),
                                    exit = shrinkVertically(
                                        animationSpec = tween(
                                            durationMillis = MssMotion.CollapseDurationMs,
                                            easing = MssMotion.Standard,
                                        ),
                                    ) + fadeOut(tween(150)),
                                ) {
                                    CatalogBookingConfirmationBanner(
                                        text = lastConfirmationText.orEmpty(),
                                        onDismiss = { lastConfirmationText = null },
                                    )
                                }

                                if (browseFiltered.isEmpty()) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(top = 48.dp, bottom = 32.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        if (onlyBookmarked) {
                                            MssEmptyState(
                                                message = "Нет избранных стендов",
                                                icon = WireIcons.EmptyFavourites,
                                                iconSize = 48.dp,
                                                iconTint = SiriusColors.Outline,
                                                actionText = "Показать все",
                                                onAction = { onlyBookmarked = false },
                                            )
                                        } else {
                                            MssEmptyState(
                                                message = "Стенды не найдены",
                                                icon = WireIcons.EmptyContent,
                                                iconSize = 88.dp,
                                                actionText = "Сбросить фильтры",
                                                onAction = {
                                                    selectedCategory = null
                                                    onlyBookmarked = false
                                                },
                                            )
                                        }
                                    }
                                } else {
                                    browseFiltered.forEachIndexed { index, partner ->
                                        key(partner.id) {
                                            val shouldSpring = remember(partner.id) {
                                                !initialEntranceFinished && index < 8
                                            }
                                            PartnerCatalogItemRow(
                                                partner = partner,
                                                bookmarked = partner.id in initialBookmarkedIds,
                                                expanded = partner.id in expandedIds,
                                                bookedSlotLabel = bookedSlotByPartnerId[partner.id],
                                                onToggleExpand = { togglePartnerExpanded(partner.id) },
                                                onToggleBookmark = { togglePartnerBookmark(partner) },
                                                onOpenOnMap = {
                                                    onOpenOnFloor2Map(partner.zoneId, partner.boothNumber)
                                                },
                                                onOpenBooking = { bookingTarget = partner },
                                                modifier = Modifier.mssSpringFromRight(
                                                    index = index,
                                                    enabled = shouldSpring,
                                                ),
                                            )
                                            // Exact `eb/a.java`: 1dp `colorOutlineVariant` hairline except after last row
                                            if (index < browseFiltered.lastIndex) {
                                                MssDivider()
                                            }
                                        }
                                    }
                                }
                                Spacer(Modifier.height(20.dp))
                            }
                        }

                        // Exact `toolbar_shadow_animator.xml` scroll elevation shadow over list top
                        MssScrollElevationShadow(
                            scrolled = isScrolled,
                            modifier = Modifier.align(Alignment.TopCenter),
                        )
                    }
                }
            } else {
                // -----------------------------------------------------------------
                // Exact `catalog_search_view.xml`: Floating ContentCard + SearchInputView
                // -----------------------------------------------------------------
                val searchScrollState = rememberScrollState()
                val isSearchScrolled = searchScrollState.value > 0

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .statusBarsPadding()
                        .padding(
                            start = AppSpacing.contentCardMarginH,
                            end = AppSpacing.contentCardMarginH,
                            top = 10.dp,
                        )
                        .then(
                            if (!SiriusColors.isDark) {
                                Modifier.shadow(MssElevation.ContentCard, MssShapes.ContentCardTop)
                            } else {
                                Modifier
                            },
                        )
                        .clip(MssShapes.ContentCardTop)
                        .background(SiriusColors.Surface)
                        .border(1.dp, SiriusColors.OutlineVariant, MssShapes.ContentCardTop),
                ) {
                    Column(modifier = Modifier.fillMaxSize()) {
                        // Exact `search_input_view.xml` (`56dp` bar, Back `←`, `16sp Medium`, animated clear, `1dp` divider)
                        MssSearchField(
                            value = query,
                            onValueChange = { query = it },
                            placeholder = "Поиск компании или № стенда",
                            onBack = {
                                searchActive = false
                                query = ""
                            },
                            showDivider = true,
                            filledStyle = false,
                        )

                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .verticalScroll(searchScrollState)
                                    .navigationBarsPadding(),
                            ) {
                                when {
                                    query.isBlank() -> {
                                        // Exact `catalog_search_view.xml`: `icon_search_96` tinted `colorOutline`, vertical_bias ~0.2
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(top = 56.dp, bottom = 32.dp),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            MssEmptyState(
                                                message = "Поиск по всей информации",
                                                icon = WireIcons.EmptySearch,
                                                iconSize = 96.dp,
                                                iconTint = SiriusColors.Outline,
                                            )
                                        }
                                    }

                                    searchFiltered.isEmpty() -> {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(top = 56.dp, bottom = 32.dp),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            MssEmptyState(
                                                message = "Ничего не найдено",
                                                icon = WireIcons.EmptySearch,
                                                iconSize = 96.dp,
                                                iconTint = SiriusColors.Outline,
                                            )
                                        }
                                    }

                                    else -> {
                                        searchFiltered.forEachIndexed { index, partner ->
                                            key("search-${partner.id}") {
                                                PartnerSearchResultRow(
                                                    partner = partner,
                                                    bookmarked = partner.id in initialBookmarkedIds,
                                                    expanded = partner.id in expandedIds,
                                                    bookedSlotLabel = bookedSlotByPartnerId[partner.id],
                                                    onToggleExpand = { togglePartnerExpanded(partner.id) },
                                                    onToggleBookmark = { togglePartnerBookmark(partner) },
                                                    onOpenOnMap = {
                                                        onOpenOnFloor2Map(partner.zoneId, partner.boothNumber)
                                                    },
                                                    onOpenBooking = { bookingTarget = partner },
                                                )
                                                if (index < searchFiltered.lastIndex) {
                                                    MssDivider()
                                                }
                                            }
                                        }
                                    }
                                }
                                Spacer(Modifier.height(20.dp))
                            }

                            MssScrollElevationShadow(
                                scrolled = isSearchScrolled,
                                modifier = Modifier.align(Alignment.TopCenter),
                            )
                        }
                    }
                }
            }
        }
    }

    bookingTarget?.let { target ->
        BoothMeetingBookingSheet(
            partner = target,
            onDismiss = { bookingTarget = null },
            onConfirm = { request ->
                val shortSlot = "${request.dayLabel}, ${request.slotLabel.substringBefore('–')} · ${request.specialty.title}"
                bookedSlotByPartnerId = bookedSlotByPartnerId + (target.id to shortSlot)
                lastConfirmationText = "Вы записаны · $shortSlot · Стенд №${request.boothNumber}"
                bookingTarget = null
                onBookBoothMeeting(request)
            },
        )
    }
}

private fun matchesPartnerQuery(item: PartnerBoothUi, needle: String): Boolean =
    item.name.lowercase().contains(needle) ||
        item.category.lowercase().contains(needle) ||
        item.description.lowercase().contains(needle) ||
        "стенд №${item.boothNumber}".contains(needle) ||
        "стенд ${item.boothNumber}".contains(needle) ||
        "№${item.boothNumber}" == needle ||
        item.boothNumber.toString() == needle ||
        item.tags.any { it.lowercase().contains(needle) }

// ---------------------------------------------------------------------------
// Exact `catalog_item_text_image.xml` + `MssExpandableCardContent` + `catalog_item_booking.xml`
// ---------------------------------------------------------------------------

@Composable
private fun PartnerCatalogItemRow(
    partner: PartnerBoothUi,
    bookmarked: Boolean,
    expanded: Boolean,
    bookedSlotLabel: String?,
    onToggleExpand: () -> Unit,
    onToggleBookmark: () -> Unit,
    onOpenOnMap: () -> Unit,
    onOpenBooking: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        // Header + portrait-friendly 2-line description preview matching `catalog_item_text_image.xml`
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .mssMenuViewPress()
                .clickable(onClick = onToggleExpand)
                .padding(start = 16.dp, end = 12.dp, top = 12.dp, bottom = 12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // Leading Booth Tile (`catalog_item_text_image.xml` @android:id/icon)
                Column(
                    modifier = Modifier
                        .size(46.dp)
                        .clip(MssShapes.Badge)
                        .background(SiriusColors.AvatarPlaceholderBg)
                        .border(1.dp, SiriusColors.PrimaryContainer, MssShapes.Badge),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    WireText(
                        text = "№${partner.boothNumber}",
                        size = 13.5.sp,
                        lineHeight = 16.sp,
                        weight = FontWeight.SemiBold,
                        color = SiriusColors.Accent,
                        letterSpacing = 0.sp,
                        maxLines = 1,
                        softWrap = false,
                    )
                    WireText(
                        text = "${partner.floor} эт.",
                        size = 10.sp,
                        lineHeight = 12.sp,
                        weight = FontWeight.Normal,
                        color = SiriusColors.Muted,
                        letterSpacing = 0.sp,
                        maxLines = 1,
                        softWrap = false,
                    )
                }

                Spacer(Modifier.width(12.dp))

                Column(modifier = Modifier.weight(1f)) {
                    WireText(
                        text = partner.name,
                        size = 16.sp,
                        lineHeight = 21.sp,
                        weight = FontWeight.Medium,
                        color = SiriusColors.Ink,
                        letterSpacing = 0.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (partner.category.isNotBlank()) {
                        Spacer(Modifier.height(2.dp))
                        WireText(
                            text = partner.category,
                            size = 13.sp,
                            lineHeight = 18.sp,
                            weight = FontWeight.Normal,
                            color = SiriusColors.Muted,
                            letterSpacing = 0.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (!bookedSlotLabel.isNullOrBlank()) {
                        Spacer(Modifier.height(4.dp))
                        Box(
                            modifier = Modifier
                                .clip(MssShapes.Badge)
                                .background(SiriusColors.TertiaryContainer)
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                        ) {
                            WireText(
                                text = "Вы записаны · $bookedSlotLabel",
                                size = 11.sp,
                                lineHeight = 14.sp,
                                weight = FontWeight.Medium,
                                color = SiriusColors.OnTertiaryContainer,
                                letterSpacing = 0.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }

                Spacer(Modifier.width(4.dp))

                MssFavoriteToggle(
                    isFavorite = bookmarked,
                    onToggle = onToggleBookmark,
                )

                MssAnimatedChevron(
                    expanded = expanded,
                    tint = SiriusColors.Muted,
                )
            }

            if (!expanded && partner.description.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                WireText(
                    text = partner.description,
                    size = 13.sp,
                    lineHeight = 18.sp,
                    weight = FontWeight.Normal,
                    color = SiriusColors.Muted,
                    letterSpacing = 0.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(end = 4.dp),
                )
            }
        }

        // Smooth expandable catalog details (`MssExpandableCardContent`)
        MssExpandableCardContent(expanded = expanded) {
            PartnerCatalogExpandedDetails(
                partner = partner,
                bookedSlotLabel = bookedSlotLabel,
                onOpenOnMap = onOpenOnMap,
                onOpenBooking = onOpenBooking,
            )
        }
    }
}

// ---------------------------------------------------------------------------
// Exact `catalog_search_item_folder.xml` Row (2-line title + subtitle + chevron)
// ---------------------------------------------------------------------------

@Composable
private fun PartnerSearchResultRow(
    partner: PartnerBoothUi,
    bookmarked: Boolean,
    expanded: Boolean,
    bookedSlotLabel: String?,
    onToggleExpand: () -> Unit,
    onToggleBookmark: () -> Unit,
    onOpenOnMap: () -> Unit,
    onOpenBooking: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .mssMenuViewPress()
                .clickable(onClick = onToggleExpand)
                .padding(start = 16.dp, end = 12.dp, top = 12.dp, bottom = 12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    WireText(
                        text = partner.name,
                        size = 16.sp,
                        lineHeight = 21.sp,
                        weight = FontWeight.Medium,
                        color = SiriusColors.Ink,
                        letterSpacing = 0.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    WireText(
                        text = "Стенд №${partner.boothNumber} · ${partner.category} · ${partner.floor} этаж",
                        size = 13.sp,
                        lineHeight = 18.sp,
                        weight = FontWeight.Normal,
                        color = SiriusColors.Muted,
                        letterSpacing = 0.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (!bookedSlotLabel.isNullOrBlank()) {
                        Spacer(Modifier.height(4.dp))
                        Box(
                            modifier = Modifier
                                .clip(MssShapes.Badge)
                                .background(SiriusColors.TertiaryContainer)
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                        ) {
                            WireText(
                                text = "Вы записаны · $bookedSlotLabel",
                                size = 11.sp,
                                lineHeight = 14.sp,
                                weight = FontWeight.Medium,
                                color = SiriusColors.OnTertiaryContainer,
                                letterSpacing = 0.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                Spacer(Modifier.width(4.dp))
                MssFavoriteToggle(
                    isFavorite = bookmarked,
                    onToggle = onToggleBookmark,
                )
                MssAnimatedChevron(
                    expanded = expanded,
                    tint = SiriusColors.Muted,
                )
            }

            if (!expanded && partner.description.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                WireText(
                    text = partner.description,
                    size = 13.sp,
                    lineHeight = 18.sp,
                    weight = FontWeight.Normal,
                    color = SiriusColors.Muted,
                    letterSpacing = 0.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(end = 4.dp),
                )
            }
        }

        MssExpandableCardContent(expanded = expanded) {
            PartnerCatalogExpandedDetails(
                partner = partner,
                bookedSlotLabel = bookedSlotLabel,
                onOpenOnMap = onOpenOnMap,
                onOpenBooking = onOpenBooking,
            )
        }
    }
}

// ---------------------------------------------------------------------------
// Expanded Catalog Module Stack:
// `expandable_item_view.xml` + Badges + MSS «Маршрут к стенду» + `catalog_item_booking.xml`
// ---------------------------------------------------------------------------

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PartnerCatalogExpandedDetails(
    partner: PartnerBoothUi,
    bookedSlotLabel: String?,
    onOpenOnMap: () -> Unit,
    onOpenBooking: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
    ) {
        if (partner.description.isNotBlank()) {
            CatalogExpandableDescription(text = partner.description)
        }

        // Tags & Floor badge row (`Widget.Eventicious.Badge`, `8dp` corner radius)
        FlowRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Tag(
                text = "Стенд №${partner.boothNumber} · ${partner.floor} этаж",
                background = SiriusColors.PrimaryContainer,
                color = SiriusColors.Accent,
            )
            partner.tags.forEach { tag ->
                Tag(
                    text = tag,
                    background = SiriusColors.SecondaryContainer,
                    color = SiriusColors.Ink,
                )
            }
        }

        Spacer(Modifier.height(12.dp))

        // Authentic MSS-styled «Маршрут к стенду» Floor-2 navigation action
        MssRouteActionBanner(
            title = "Маршрут к стенду",
            subtitle = "Стенд №${partner.boothNumber} · ${partner.floor} этаж",
            actionLabel = "На карте",
            icon = WireIcons.Pin,
            onClick = onOpenOnMap,
        )

        Spacer(Modifier.height(10.dp))

        // Exact `catalog_item_booking.xml`:
        // CardView `colorSurfaceContainerHighest` (`#F2F3F5`), `12dp` corner, `0dp` elevation,
        // `16dp/12dp` padding, `14sp/16sp` title, `12sp` status (`colorPrimary` / `colorTertiary`), `24dp` ticket icon.
        CatalogBookingCard(
            title = "Встреча 15 мин у стенда",
            statusText = if (!bookedSlotLabel.isNullOrBlank()) {
                "Вы записаны · $bookedSlotLabel"
            } else {
                "Регистрация открыта · ${partner.specialties.joinToString(" / ") { it.title }}"
            },
            isRegistered = !bookedSlotLabel.isNullOrBlank(),
            onClick = onOpenBooking,
        )
    }
}

/**
 * Exact `expandable_item_view.xml` + Compose `ExpandableRichText` (`q.java`):
 * `14sp/21sp` body text with `animateContentSize` and `colorPrimary` «Читать далее» / «Свернуть» toggle
 * whenever text overflows [collapsedMaxLines].
 */
@Composable
private fun CatalogExpandableDescription(
    text: String,
    collapsedMaxLines: Int = 6,
) {
    var expanded by remember(text) { mutableStateOf(false) }
    var hasOverflow by remember(text) { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .animateContentSize(
                animationSpec = tween(
                    durationMillis = MssMotion.ExpandDurationMs,
                    easing = MssMotion.FastOutExtraSlowIn,
                ),
            ),
    ) {
        Text(
            text = text,
            fontFamily = AppFontFamily,
            fontSize = 14.sp,
            lineHeight = 21.sp,
            fontWeight = FontWeight.Normal,
            letterSpacing = 0.sp,
            color = SiriusColors.Ink,
            maxLines = if (expanded) Int.MAX_VALUE else collapsedMaxLines,
            overflow = TextOverflow.Ellipsis,
            onTextLayout = { layoutResult ->
                if (!expanded) {
                    hasOverflow = layoutResult.hasVisualOverflow
                }
            },
        )
        if (hasOverflow || expanded) {
            WireText(
                text = if (expanded) "Свернуть" else "Читать далее",
                size = 14.sp,
                lineHeight = 20.sp,
                weight = FontWeight.Medium,
                color = SiriusColors.Accent,
                letterSpacing = 0.sp,
                modifier = Modifier
                    .padding(top = 6.dp)
                    .clip(MssShapes.Badge)
                    .mssMenuViewPress()
                    .clickable { expanded = !expanded }
                    .padding(vertical = 2.dp),
            )
        }
    }
}

/**
 * Exact `res/layout/catalog_item_booking.xml` (`module/d.java`, `module/b0.java`):
 * `colorSurfaceContainerHighest` (`#F2F3F5`) card, `12dp` radius, `0dp` elevation,
 * `16dp × 12dp` padding, `14sp/18sp` title, `12sp` booking status (`colorPrimary` or `colorTertiary`),
 * and trailing `24dp` `icon_ticket_16` vector.
 */
@Composable
private fun CatalogBookingCard(
    title: String,
    statusText: String,
    isRegistered: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val statusColor = if (isRegistered) SiriusColors.Green else SiriusColors.Accent
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(MssShapes.Control)
            .background(SiriusColors.SurfaceContainerHighest)
            .mssMenuViewPress()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            WireText(
                text = title,
                size = 14.sp,
                lineHeight = 18.sp,
                weight = FontWeight.Medium,
                color = SiriusColors.Ink,
                letterSpacing = 0.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            WireText(
                text = statusText,
                size = 12.sp,
                lineHeight = 16.sp,
                weight = FontWeight.Normal,
                color = statusColor,
                letterSpacing = 0.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
        Spacer(Modifier.width(12.dp))
        Icon(
            imageVector = MssTicketIcon,
            contentDescription = null,
            tint = statusColor,
            modifier = Modifier.size(24.dp),
        )
    }
}

/**
 * MSS tertiary completion confirmation strip (`ev_sys_tertiaryContainer` `#E7F9EA`,
 * `ev_sys_onTertiaryContainer` `#0FC42E`, `icon_check_filled_tertiary_16`).
 */
@Composable
private fun CatalogBookingConfirmationBanner(
    text: String,
    onDismiss: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp)
            .clip(MssShapes.Badge)
            .background(SiriusColors.TertiaryContainer)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = WireIcons.CheckFilledTertiary,
            contentDescription = null,
            tint = Color.Unspecified,
            modifier = Modifier.size(16.dp),
        )
        Spacer(Modifier.width(8.dp))
        WireText(
            text = text,
            size = 13.sp,
            lineHeight = 18.sp,
            weight = FontWeight.Medium,
            color = SiriusColors.OnTertiaryContainer,
            letterSpacing = 0.sp,
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(4.dp))
        Box(
            modifier = Modifier
                .size(28.dp)
                .clip(CircleShape)
                .mssMenuViewPress()
                .clickable(onClick = onDismiss),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = WireIcons.Close,
                contentDescription = "Закрыть",
                tint = SiriusColors.OnTertiaryContainer,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}

// ---------------------------------------------------------------------------
// Authentic MSS 15-Min Booth Meeting Bottom Sheet (`MssBottomSheet`)
// ---------------------------------------------------------------------------

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BoothMeetingBookingSheet(
    partner: PartnerBoothUi,
    onDismiss: () -> Unit,
    onConfirm: (BoothMeetingBookingRequest) -> Unit,
) {
    var selectedSpecialty by remember(partner.id) {
        mutableStateOf(partner.specialties.firstOrNull() ?: BoothMeetingSpecialty.BD)
    }
    var selectedDayIndex by remember(partner.id) { mutableIntStateOf(0) }
    var selectedSlot by remember(partner.id) { mutableStateOf(BOOTH_15_MIN_SLOTS[2]) }
    var note by remember(partner.id) { mutableStateOf("") }

    val (dateIso, dayLabel) = BOOTH_BOOKING_DAYS[selectedDayIndex.coerceIn(BOOTH_BOOKING_DAYS.indices)]

    MssBottomSheet(
        visible = true,
        onDismiss = onDismiss,
        title = "Встреча 15 мин у стенда",
        showCloseButton = true,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
        ) {
            // Location badge strip (`PrimaryContainer` + `icon_pin_16`)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(MssShapes.Badge)
                    .background(SiriusColors.PrimaryContainer)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = WireIcons.PinSmall,
                    contentDescription = null,
                    tint = SiriusColors.Accent,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.width(8.dp))
                WireText(
                    text = "${partner.name} · Стенд №${partner.boothNumber} (${partner.floor} этаж)",
                    size = 13.sp,
                    lineHeight = 18.sp,
                    weight = FontWeight.Medium,
                    color = SiriusColors.Ink,
                    letterSpacing = 0.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }

            Spacer(Modifier.height(16.dp))
            WireText(
                text = "Направление встречи",
                size = 12.sp,
                lineHeight = 16.sp,
                weight = FontWeight.Medium,
                color = SiriusColors.Muted,
                letterSpacing = 0.sp,
            )
            Spacer(Modifier.height(8.dp))

            // MSS segmented specialty selector (`SurfaceDim` track, `10dp` segment pills)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(MssShapes.Control)
                    .background(SiriusColors.SurfaceDim)
                    .padding(2.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                BoothMeetingSpecialty.entries.forEach { spec ->
                    val available = spec in partner.specialties
                    val active = selectedSpecialty == spec
                    val cellBg by animateColorAsState(
                        targetValue = if (active) SiriusColors.Surface else Color.Transparent,
                        animationSpec = tween(MssMotion.ShortAnimMs, easing = MssMotion.Standard),
                        label = "SpecialtyBg",
                    )
                    val titleColor by animateColorAsState(
                        targetValue = when {
                            active -> SiriusColors.Ink
                            !available -> SiriusColors.Muted.copy(alpha = MssMotion.DisabledAlpha)
                            else -> SiriusColors.Muted
                        },
                        animationSpec = tween(MssMotion.ShortAnimMs, easing = MssMotion.Standard),
                        label = "SpecialtyTitle",
                    )
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clip(MssShapes.SegmentPill)
                            .background(cellBg)
                            .mssMenuViewPress(enabled = available)
                            .clickable(enabled = available) { selectedSpecialty = spec }
                            .padding(horizontal = 8.dp, vertical = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        WireText(
                            text = spec.title,
                            size = 14.sp,
                            lineHeight = 18.sp,
                            weight = FontWeight.Medium,
                            color = titleColor,
                            letterSpacing = 0.sp,
                            softWrap = false,
                        )
                        WireText(
                            text = when (spec) {
                                BoothMeetingSpecialty.BD -> "Сделки"
                                BoothMeetingSpecialty.RD -> "Наука"
                                BoothMeetingSpecialty.HR -> "Карьера"
                            },
                            size = 11.sp,
                            lineHeight = 14.sp,
                            color = if (active) {
                                SiriusColors.Accent
                            } else if (!available) {
                                SiriusColors.Muted.copy(alpha = MssMotion.DisabledAlpha)
                            } else {
                                SiriusColors.Muted
                            },
                            letterSpacing = 0.sp,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                }
            }
            WireText(
                text = "${selectedSpecialty.title}: ${selectedSpecialty.subtitle}",
                size = 12.sp,
                lineHeight = 16.sp,
                color = SiriusColors.Muted,
                letterSpacing = 0.sp,
                modifier = Modifier.padding(top = 6.dp),
            )

            Spacer(Modifier.height(14.dp))
            WireText(
                text = "День",
                size = 12.sp,
                lineHeight = 16.sp,
                weight = FontWeight.Medium,
                color = SiriusColors.Muted,
                letterSpacing = 0.sp,
            )
            Spacer(Modifier.height(8.dp))
            SegmentedTabs(
                options = BOOTH_BOOKING_DAYS.map { it.second },
                selectedIndex = selectedDayIndex,
                onSelect = { selectedDayIndex = it },
            )

            Spacer(Modifier.height(14.dp))
            WireText(
                text = "Слот 15 мин (МСК)",
                size = 12.sp,
                lineHeight = 16.sp,
                weight = FontWeight.Medium,
                color = SiriusColors.Muted,
                letterSpacing = 0.sp,
            )
            Spacer(Modifier.height(8.dp))
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                BOOTH_15_MIN_SLOTS.forEach { slot ->
                    MssFilterChip(
                        text = slot,
                        selected = selectedSlot == slot,
                        onClick = { selectedSlot = slot },
                        selectedContainerColor = SiriusColors.Dark,
                        selectedContentColor = Color.White,
                    )
                }
            }

            Spacer(Modifier.height(14.dp))
            SiriusTextField(
                label = "Тема встречи (необязательно)",
                value = note,
                onValueChange = { note = it.take(180) },
                placeholder = "Например: совместный R&D-пилот или вакансии",
                singleLine = false,
            )

            Spacer(Modifier.height(18.dp))
            SiriusButton(
                text = "Подтвердить · $dayLabel, ${selectedSlot.substringBefore('–')} (${selectedSpecialty.title})",
                onClick = {
                    onConfirm(
                        BoothMeetingBookingRequest(
                            partnerId = partner.id,
                            partnerName = partner.name,
                            boothNumber = partner.boothNumber,
                            zoneId = partner.zoneId,
                            floor = partner.floor,
                            specialty = selectedSpecialty,
                            dayLabel = dayLabel,
                            dateIso = dateIso,
                            slotLabel = selectedSlot,
                            note = note.trim(),
                        ),
                    )
                },
            )
        }
    }
}

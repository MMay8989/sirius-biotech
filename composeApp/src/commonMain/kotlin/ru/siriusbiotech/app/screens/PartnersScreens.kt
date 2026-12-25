package ru.siriusbiotech.app.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.siriusbiotech.app.design.AppCard
import ru.siriusbiotech.app.design.CloseButton
import ru.siriusbiotech.app.design.DetailTopBar
import ru.siriusbiotech.app.design.DividerLine
import ru.siriusbiotech.app.design.EmptyState
import ru.siriusbiotech.app.design.PillButton
import ru.siriusbiotech.app.design.SearchField
import ru.siriusbiotech.app.design.SiriusButton
import ru.siriusbiotech.app.design.SiriusColors
import ru.siriusbiotech.app.design.SiriusShape
import ru.siriusbiotech.app.design.SiriusTextField
import ru.siriusbiotech.app.design.Tag
import ru.siriusbiotech.app.design.WireBottomSheet
import ru.siriusbiotech.app.design.WireChip
import ru.siriusbiotech.app.design.WireIcons
import ru.siriusbiotech.app.design.WireStatus
import ru.siriusbiotech.app.design.WireStatusTone
import ru.siriusbiotech.app.design.WireText

// ---------------------------------------------------------------------------
// Self-contained Models & Complete 23-Booth Sirius Biotech 2027 Exhibitor Catalog
// ---------------------------------------------------------------------------

enum class BoothMeetingSpecialty(
    val code: String,
    val title: String,
    val subtitle: String,
) {
    BD("BD", "BD", "Лицензирование, коммерция, партнёрства"),
    RD("R&D", "R&D", "Наука, технологии, совместные пилоты"),
    GMP("GMP", "GMP", "Производство, CDMO, качество и QC"),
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
 * from `MapVenueData.kt`.
 */
val SIRIUS_BIOTECH_2027_EXHIBITORS: List<PartnerBoothUi> = listOf(
    PartnerBoothUi(
        id = "stand-9",
        boothNumber = 9,
        zoneId = "stand-9",
        name = "ТД ХИММЕД",
        category = "Оборудование и реагенты",
        description = "Комплексные поставки лабораторного оборудования, реагентов и расходных материалов для биофармы и R&D.",
        tags = listOf("Реактивы", "Лабораторное оборудование", "Биоаналитика"),
    ),
    PartnerBoothUi(
        id = "stand-10",
        boothNumber = 10,
        zoneId = "stand-10",
        name = "Епитопе",
        category = "Биотех и R&D",
        description = "Пептидный синтез, антигены, биотехнологические реагенты и решения для иммунодиагностики.",
        tags = listOf("Пептиды", "Антитела", "R&D"),
    ),
    PartnerBoothUi(
        id = "stand-11",
        boothNumber = 11,
        zoneId = "stand-11",
        name = "Компания Хеликон",
        category = "Оборудование и реагенты",
        description = "Оснащение молекулярно-биологических и клеточных лабораторий, биореакторы, автоматизация и сервис.",
        tags = listOf("Биореакторы", "Клеточные лаборатории", "ПЦР"),
    ),
    PartnerBoothUi(
        id = "stand-12",
        boothNumber = 12,
        zoneId = "stand-12",
        name = "ДИАЭМ",
        category = "Оборудование и реагенты",
        description = "Оборудование и расходные материалы для геномики, протеомики, микробиологии и биотехнологических производств.",
        tags = listOf("Геномика", "Протеомика", "Оборудование"),
    ),
    PartnerBoothUi(
        id = "stand-13",
        boothNumber = 13,
        zoneId = "stand-13",
        name = "BioEngine",
        category = "Биотех и R&D",
        description = "Безсывороточные питательные среды и технологии культивирования клеток для биофармацевтического производства.",
        tags = listOf("Питательные среды", "Культивирование", "Upstream"),
    ),
    PartnerBoothUi(
        id = "stand-14",
        boothNumber = 14,
        zoneId = "stand-14",
        name = "Озон фармацевтика / Мабскейл",
        category = "Фарма и CDMO",
        description = "Разработка и GMP-производство биотехнологических препаратов, моноклональных антител и биоаналогов.",
        tags = listOf("mAbs", "Биосимиляры", "GMP"),
    ),
    PartnerBoothUi(
        id = "stand-15",
        boothNumber = 15,
        zoneId = "stand-15",
        name = "Физлабприбор",
        category = "Оборудование и реагенты",
        description = "Аналитические приборы, системы контроля качества и валидационные решения для фармацевтических лабораторий.",
        tags = listOf("QC / QA", "Аналитика", "Приборы"),
    ),
    PartnerBoothUi(
        id = "stand-16",
        boothNumber = 16,
        zoneId = "stand-16",
        name = "Лакока",
        category = "Биотех и R&D",
        description = "Инновационные биотехнологические решения, специализированные компоненты и научная поддержка проектов.",
        tags = listOf("Биотехнологии", "R&D", "Компоненты"),
    ),
    PartnerBoothUi(
        id = "stand-17",
        boothNumber = 17,
        zoneId = "stand-17",
        name = "Артбиолент",
        category = "Биотех и R&D",
        description = "Разработка биотехнологических продуктов, клеточных и молекулярных решений для биомедицины.",
        tags = listOf("Клеточные технологии", "Биомедицина", "R&D"),
    ),
    PartnerBoothUi(
        id = "stand-18",
        boothNumber = 18,
        zoneId = "stand-18",
        name = "АстраЗенека",
        category = "Фарма и CDMO",
        description = "Международная биофармацевтическая компания: онкология, биопрепараты, редкие заболевания и открытые инновации.",
        tags = listOf("Онкология", "In-licensing", "Биопрепараты"),
    ),
    PartnerBoothUi(
        id = "stand-19",
        boothNumber = 19,
        zoneId = "stand-19",
        name = "Генериум",
        category = "Фарма и CDMO",
        description = "Полный цикл разработки и GMP-выпуска оригинальных биотехнологических, клеточных и орфанных препаратов.",
        tags = listOf("Орфанные", "Клеточная терапия", "GMP"),
    ),
    PartnerBoothUi(
        id = "stand-20",
        boothNumber = 20,
        zoneId = "stand-20",
        name = "Биолаф",
        category = "Оборудование и реагенты",
        description = "Лабораторные и биотехнологические комплексы, системы подготовки проб и чистых помещений.",
        tags = listOf("Лаб-комплексы", "Чистые помещения", "Инжиниринг"),
    ),
    PartnerBoothUi(
        id = "stand-21",
        boothNumber = 21,
        zoneId = "stand-21",
        name = "НИИ ХимРар",
        category = "CRO и наука",
        description = "Контрактные доклинические исследования, медицинская химия, DMPK и разработка инновационных лекарств.",
        tags = listOf("Доклиника", "Медхимия", "CRO"),
    ),
    PartnerBoothUi(
        id = "stand-22",
        boothNumber = 22,
        zoneId = "stand-22",
        name = "Биомикрик",
        category = "Биотех и R&D",
        description = "Молекулярные платформы, биоаналитика и инструменты ускоренного скрининга кандидатов.",
        tags = listOf("Скрининг", "Биоаналитика", "Молекулярные платформы"),
    ),
    PartnerBoothUi(
        id = "stand-23",
        boothNumber = 23,
        zoneId = "stand-23",
        name = "Владисарт",
        category = "Фарма и CDMO",
        description = "Мембранная фильтрация, тангенциальная очистка и технологические узлы для downstream-биопроцессов.",
        tags = listOf("Фильтрация", "Downstream", "GMP"),
    ),
    PartnerBoothUi(
        id = "stand-24",
        boothNumber = 24,
        zoneId = "stand-24",
        name = "Биолабмикс",
        category = "Биотех и R&D",
        description = "Ферменты, наборы для ПЦР, синтеза мРНК, выделения нуклеиновых кислот и молекулярной диагностики.",
        tags = listOf("мРНК", "Ферменты", "ПЦР / IVD"),
    ),
    PartnerBoothUi(
        id = "stand-25",
        boothNumber = 25,
        zoneId = "stand-25",
        name = "Компания Пущинские Лаборатории",
        category = "CRO и наука",
        description = "Научно-производственные лабораторные комплексы, аналитические сервисы и биореагенты.",
        tags = listOf("R&D-сервис", "Аналитика", "Биореагенты"),
    ),
    PartnerBoothUi(
        id = "stand-26",
        boothNumber = 26,
        zoneId = "stand-26",
        name = "Алиантбио",
        category = "Биотех и R&D",
        description = "Биофармацевтические технологии, сырьё и партнёрские решения для разработки биологических препаратов.",
        tags = listOf("Биопрепараты", "Сырьё", "Партнёрство"),
    ),
    PartnerBoothUi(
        id = "stand-27",
        boothNumber = 27,
        zoneId = "stand-27",
        name = "Гринвиск",
        category = "Биотех и R&D",
        description = "Биотехнологические субстанции, вспомогательные компоненты и аналитическое сопровождение.",
        tags = listOf("Субстанции", "Формуляция", "R&D"),
    ),
    PartnerBoothUi(
        id = "stand-28",
        boothNumber = 28,
        zoneId = "stand-28",
        name = "Техноинфо",
        category = "Оборудование и реагенты",
        description = "Хроматография, масс-спектрометрия (LC-MS/MS) и аналитические комплексы для фармы и науки.",
        tags = listOf("Хроматография", "LC-MS/MS", "Контроль качества"),
    ),
    PartnerBoothUi(
        id = "stand-29",
        boothNumber = 29,
        zoneId = "stand-29",
        name = "Фармасирвис",
        category = "CRO и наука",
        description = "Контрактный фарм-сервис, регуляторное сопровождение, досье CTD и управление клиническими проектами.",
        tags = listOf("Регуляторика", "CTD", "КИ / CRO"),
    ),
    PartnerBoothUi(
        id = "stand-30",
        boothNumber = 30,
        zoneId = "stand-30",
        name = "БМК Групп",
        category = "Оборудование и реагенты",
        description = "Проектирование, оснащение и инженерная инфраструктура биомедицинских и GMP-объектов.",
        tags = listOf("Инфраструктура", "GMP-объекты", "Оснащение"),
    ),
    PartnerBoothUi(
        id = "stand-31",
        boothNumber = 31,
        zoneId = "stand-31",
        name = "Информац. партнер",
        category = "Медиа",
        description = "Отраслевые биотех-медиа, пресс-поддержка, аналитика рынка и информационное партнёрство Саммита.",
        tags = listOf("Медиа", "Пресса", "Аналитика"),
        specialties = listOf(BoothMeetingSpecialty.BD, BoothMeetingSpecialty.RD),
    ),
)

private val PARTNER_CATEGORIES: List<String?> = listOf(
    null,
    "Фарма и CDMO",
    "Биотех и R&D",
    "Оборудование и реагенты",
    "CRO и наука",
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
// Searchable & Filterable Partners / Exhibitors Catalog Screen
// ---------------------------------------------------------------------------

@Composable
fun PartnersCatalogScreen(
    exhibitors: List<PartnerBoothUi> = SIRIUS_BIOTECH_2027_EXHIBITORS,
    initialBookmarkedIds: Set<String> = emptySet(),
    onToggleBookmark: (partnerId: String, bookmarked: Boolean) -> Unit = { _, _ -> },
    onOpenOnFloor2Map: (zoneId: String, boothNumber: Int) -> Unit = { _, _ -> },
    onBookBoothMeeting: (BoothMeetingBookingRequest) -> Unit = {},
    onBack: () -> Unit = {},
) {
    var query by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf<String?>(null) }
    var onlyBookmarked by remember { mutableStateOf(false) }
    var bookmarkedIds by remember(initialBookmarkedIds) { mutableStateOf(initialBookmarkedIds) }
    var bookingTarget by remember { mutableStateOf<PartnerBoothUi?>(null) }
    var bookedPartnerIds by remember { mutableStateOf(setOf<String>()) }
    var lastConfirmationText by remember { mutableStateOf<String?>(null) }

    val filtered = remember(exhibitors, query, selectedCategory, onlyBookmarked, bookmarkedIds) {
        val needle = query.trim().lowercase()
        exhibitors.filter { item ->
            val categoryOk = selectedCategory == null || item.category == selectedCategory
            val bookmarkOk = !onlyBookmarked || item.id in bookmarkedIds
            val queryOk = needle.isEmpty() ||
                item.name.lowercase().contains(needle) ||
                item.category.lowercase().contains(needle) ||
                item.description.lowercase().contains(needle) ||
                "стенд №${item.boothNumber}".contains(needle) ||
                "стенд ${item.boothNumber}".contains(needle) ||
                item.boothNumber.toString() == needle ||
                item.tags.any { it.lowercase().contains(needle) }
            categoryOk && bookmarkOk && queryOk
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(SiriusColors.Background),
    ) {
        DetailTopBar(
            title = "Партнёры и стенды",
            onBack = onBack,
            trailing = {
                Tag(
                    text = "${filtered.size} из ${exhibitors.size}",
                    background = SiriusColors.TealTint,
                    color = SiriusColors.TealDeep,
                )
            },
        )

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 17.dp),
        ) {
            SearchField(
                value = query,
                onValueChange = { query = it },
                placeholder = "Поиск компании, направления или № стенда…",
                minHeight = 46.dp,
            )
            Spacer(Modifier.height(10.dp))

            // Horizontal category chips + Bookmarked filter chip
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                WireChip(
                    text = "Избранные (${bookmarkedIds.size})",
                    selected = onlyBookmarked,
                    onClick = { onlyBookmarked = !onlyBookmarked },
                )
                PARTNER_CATEGORIES.forEach { cat ->
                    WireChip(
                        text = cat ?: "Все (${exhibitors.size})",
                        selected = !onlyBookmarked && selectedCategory == cat,
                        onClick = {
                            onlyBookmarked = false
                            selectedCategory = cat
                        },
                    )
                }
            }

            if (!lastConfirmationText.isNullOrBlank()) {
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(SiriusShape)
                        .background(SiriusColors.OkBg)
                        .border(1.dp, SiriusColors.OkInk.copy(alpha = 0.25f), SiriusShape)
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = WireIcons.Check,
                        contentDescription = null,
                        tint = SiriusColors.OkInk,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    WireText(
                        text = lastConfirmationText.orEmpty(),
                        size = 12.sp,
                        lineHeight = 16.sp,
                        weight = FontWeight.SemiBold,
                        color = SiriusColors.OkInk,
                        modifier = Modifier.weight(1f),
                    )
                    WireText(
                        text = "×",
                        size = 16.sp,
                        color = SiriusColors.OkInk,
                        modifier = Modifier
                            .clickable { lastConfirmationText = null }
                            .padding(horizontal = 4.dp),
                    )
                }
            }
        }

        Spacer(Modifier.height(10.dp))

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 17.dp),
            verticalArrangement = Arrangement.spacedBy(11.dp),
        ) {
            if (filtered.isEmpty()) {
                EmptyState(
                    title = if (onlyBookmarked) "Нет сохранённых стендов" else "Стенды не найдены",
                    text = if (onlyBookmarked) {
                        "Отметьте нужные компании закладкой, чтобы быстро спланировать обход 2-го этажа."
                    } else {
                        "Попробуйте изменить поисковый запрос или сбросить фильтр категории."
                    },
                    actionText = "Сбросить фильтры",
                    onAction = {
                        query = ""
                        selectedCategory = null
                        onlyBookmarked = false
                    },
                )
            } else {
                filtered.forEach { partner ->
                    val bookmarked = partner.id in bookmarkedIds
                    val booked = partner.id in bookedPartnerIds
                    PartnerExhibitorCard(
                        partner = partner,
                        bookmarked = bookmarked,
                        hasBookedMeeting = booked,
                        onToggleBookmark = {
                            val next = !bookmarked
                            bookmarkedIds = if (next) bookmarkedIds + partner.id else bookmarkedIds - partner.id
                            onToggleBookmark(partner.id, next)
                        },
                        onOpenOnMap = { onOpenOnFloor2Map(partner.zoneId, partner.boothNumber) },
                        onOpenBooking = { bookingTarget = partner },
                    )
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }

    bookingTarget?.let { target ->
        BoothMeetingBookingSheet(
            partner = target,
            onDismiss = { bookingTarget = null },
            onConfirm = { request ->
                bookedPartnerIds = bookedPartnerIds + target.id
                lastConfirmationText = "Слот ${request.dayLabel}, ${request.slotLabel} у стенда №${request.boothNumber} (${request.specialty.title}) запрошен"
                bookingTarget = null
                onBookBoothMeeting(request)
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PartnerExhibitorCard(
    partner: PartnerBoothUi,
    bookmarked: Boolean,
    hasBookedMeeting: Boolean,
    onToggleBookmark: () -> Unit,
    onOpenOnMap: () -> Unit,
    onOpenBooking: () -> Unit,
) {
    AppCard(padding = PaddingValues(15.dp)) {
        // Header row: Booth Badge + Category + Bookmark Toggle
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Crisp Booth Badge: "Стенд №18"
            Box(
                modifier = Modifier
                    .clip(SiriusShape)
                    .background(SiriusColors.TealTint)
                    .border(1.dp, SiriusColors.TealTintStrong, SiriusShape)
                    .padding(horizontal = 9.dp, vertical = 4.dp),
            ) {
                WireText(
                    text = "Стенд №${partner.boothNumber}",
                    size = 11.5.sp,
                    lineHeight = 14.sp,
                    weight = FontWeight.ExtraBold,
                    color = SiriusColors.TealDeep,
                    softWrap = false,
                )
            }
            Spacer(Modifier.width(7.dp))
            Tag(
                text = partner.category,
                background = SiriusColors.SoftBg,
                color = SiriusColors.Muted,
                modifier = Modifier.weight(1f, fill = false),
            )
            Spacer(Modifier.weight(1f))
            if (hasBookedMeeting) {
                WireStatus("15 мин ✓", WireStatusTone.Ok)
                Spacer(Modifier.width(6.dp))
            }
            // Bookmark toggle button
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(SiriusShape)
                    .background(if (bookmarked) SiriusColors.TealTint else SiriusColors.Surface)
                    .border(
                        width = 1.5.dp,
                        color = if (bookmarked) SiriusColors.TealDark else SiriusColors.Line,
                        shape = SiriusShape,
                    )
                    .clickable(onClick = onToggleBookmark),
                contentAlignment = Alignment.Center,
            ) {
                BookmarkGlyph(
                    filled = bookmarked,
                    size = 17.dp,
                    tint = if (bookmarked) SiriusColors.TealDark else SiriusColors.Muted,
                )
            }
        }

        Spacer(Modifier.height(10.dp))
        WireText(
            text = "${partner.boothNumber}. ${partner.name}",
            size = 16.5.sp,
            lineHeight = 20.sp,
            weight = FontWeight.Bold,
            color = SiriusColors.Ink,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(4.dp))
        WireText(
            text = partner.description,
            size = 13.sp,
            lineHeight = 18.sp,
            color = SiriusColors.Muted,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
        )

        if (partner.tags.isNotEmpty()) {
            Spacer(Modifier.height(9.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Tag(
                    text = "Этаж ${partner.floor}",
                    background = SiriusColors.AccentSoft,
                    color = SiriusColors.Accent,
                )
                partner.tags.forEach { tag ->
                    Tag(text = tag)
                }
            }
        }

        Spacer(Modifier.height(12.dp))
        DividerLine()
        Spacer(Modifier.height(11.dp))

        // Action row: "На карте" (Floor-2 map deep-link) + "Назначить 15 мин у стенда"
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier
                    .height(40.dp)
                    .clip(SiriusShape)
                    .background(SiriusColors.Surface)
                    .border(1.5.dp, SiriusColors.LineStrong, SiriusShape)
                    .clickable(onClick = onOpenOnMap)
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = WireIcons.Map,
                    contentDescription = "Показать на карте 2-го этажа",
                    tint = SiriusColors.TealDark,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.width(6.dp))
                WireText(
                    text = "На карте",
                    size = 12.5.sp,
                    lineHeight = 15.sp,
                    weight = FontWeight.Bold,
                    color = SiriusColors.Ink,
                    softWrap = false,
                )
            }

            PillButton(
                text = "Назначить 15 мин у стенда",
                onClick = onOpenBooking,
                primary = true,
                height = 40.dp,
                horizontalPadding = 12.dp,
                fontSize = 12.sp,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

// ---------------------------------------------------------------------------
// "Назначить 15 мин у стенда" Bottom Sheet with Specialty Selector (BD / R&D / GMP)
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

    WireBottomSheet(onDismiss = onDismiss) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                WireText(
                    text = "Назначить 15 мин у стенда",
                    size = 19.sp,
                    lineHeight = 23.sp,
                    weight = FontWeight.Bold,
                    color = SiriusColors.Ink,
                )
                Spacer(Modifier.height(3.dp))
                WireText(
                    text = "${partner.name} · Стенд №${partner.boothNumber} (Этаж ${partner.floor})",
                    size = 13.sp,
                    lineHeight = 17.sp,
                    color = SiriusColors.TealDark,
                    weight = FontWeight.SemiBold,
                )
            }
            Spacer(Modifier.width(8.dp))
            CloseButton(onClick = onDismiss)
        }

        Spacer(Modifier.height(10.dp))
        Tag(
            text = "15 мин · Non-confidential triage (без NDA) · автоподбор профильного специалиста",
            background = SiriusColors.TealTint,
            color = SiriusColors.TealDeep,
        )

        Spacer(Modifier.height(14.dp))
        WireText(
            text = "Профиль представителя у стенда",
            size = 13.sp,
            lineHeight = 16.sp,
            weight = FontWeight.Bold,
            color = SiriusColors.Ink,
        )
        Spacer(Modifier.height(8.dp))

        // Specialty selector: BD / R&D / GMP
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            BoothMeetingSpecialty.entries.forEach { spec ->
                val available = spec in partner.specialties
                val active = selectedSpecialty == spec
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(SiriusShape)
                        .background(
                            when {
                                active -> SiriusColors.Dark
                                !available -> SiriusColors.SoftBg
                                else -> SiriusColors.Surface
                            },
                        )
                        .border(
                            width = 1.5.dp,
                            color = if (active) SiriusColors.Dark else SiriusColors.Line,
                            shape = SiriusShape,
                        )
                        .clickable(enabled = available) { selectedSpecialty = spec }
                        .padding(horizontal = 10.dp, vertical = 10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    WireText(
                        text = spec.title,
                        size = 14.sp,
                        lineHeight = 17.sp,
                        weight = FontWeight.ExtraBold,
                        color = when {
                            active -> Color.White
                            !available -> SiriusColors.Soft
                            else -> SiriusColors.Ink
                        },
                        softWrap = false,
                    )
                    Spacer(Modifier.height(3.dp))
                    WireText(
                        text = when (spec) {
                            BoothMeetingSpecialty.BD -> "Сделки"
                            BoothMeetingSpecialty.RD -> "Наука"
                            BoothMeetingSpecialty.GMP -> "Завод"
                        },
                        size = 10.5.sp,
                        lineHeight = 13.sp,
                        color = when {
                            active -> Color.White.copy(alpha = 0.82f)
                            !available -> SiriusColors.Soft
                            else -> SiriusColors.Muted
                        },
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }
        Spacer(Modifier.height(5.dp))
        WireText(
            text = "${selectedSpecialty.title}: ${selectedSpecialty.subtitle}",
            size = 11.5.sp,
            lineHeight = 15.sp,
            color = SiriusColors.Muted,
        )

        Spacer(Modifier.height(14.dp))
        WireText(
            text = "День саммита",
            size = 13.sp,
            lineHeight = 16.sp,
            weight = FontWeight.Bold,
            color = SiriusColors.Ink,
        )
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            BOOTH_BOOKING_DAYS.forEachIndexed { idx, (_, label) ->
                WireChip(
                    text = label,
                    selected = idx == selectedDayIndex,
                    onClick = { selectedDayIndex = idx },
                    modifier = Modifier.weight(1f),
                )
            }
        }

        Spacer(Modifier.height(14.dp))
        WireText(
            text = "Свободный 15-минутный слот (МСК)",
            size = 13.sp,
            lineHeight = 16.sp,
            weight = FontWeight.Bold,
            color = SiriusColors.Ink,
        )
        Spacer(Modifier.height(8.dp))
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(7.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            BOOTH_15_MIN_SLOTS.forEach { slot ->
                WireChip(
                    text = slot,
                    selected = selectedSlot == slot,
                    onClick = { selectedSlot = slot },
                )
            }
        }

        Spacer(Modifier.height(14.dp))
        SiriusTextField(
            label = "Короткая тема встречи (необязательно)",
            value = note,
            onValueChange = { note = it.take(180) },
            placeholder = "Например: обсудить пилот по LNP или мощности GMP",
            singleLine = false,
        )

        Spacer(Modifier.height(16.dp))
        SiriusButton(
            text = "Подтвердить: $dayLabel, ${selectedSlot.substringBefore('–')} (${selectedSpecialty.title})",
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
            height = 50.dp,
        )
    }
}

@Composable
private fun BookmarkGlyph(
    filled: Boolean,
    size: Dp,
    tint: Color,
) {
    Canvas(modifier = Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val path = Path().apply {
            moveTo(w * 0.22f, h * 0.12f)
            lineTo(w * 0.78f, h * 0.12f)
            lineTo(w * 0.78f, h * 0.88f)
            lineTo(w * 0.50f, h * 0.67f)
            lineTo(w * 0.22f, h * 0.88f)
            close()
        }
        if (filled) {
            drawPath(path = path, color = tint, style = Fill)
        } else {
            drawPath(
                path = path,
                color = tint,
                style = Stroke(width = 1.8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
            )
        }
    }
}

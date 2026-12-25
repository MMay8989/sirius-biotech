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

private val TAXONOMY_LABELS_RU: Map<String, String> = mapOf(
    // Modalities
    "small_molecules" to "Малые молекулы",
    "biologics" to "Биопрепараты и антитела",
    "biologics_adc" to "Биопрепараты и ADC",
    "biologics_mab_adc" to "Антитела, ADC и биопрепараты",
    "cell_gene" to "Клеточная и генная терапия",
    "cell_gene_therapy" to "Генная и клеточная терапия",
    "rna_lnp" to "мРНК и доставка (LNP)",
    "rna_mrna" to "мРНК и РНК-терапия",
    "rna_mrna_lnp" to "мРНК и LNP-доставка",
    "diagnostics_ai" to "Диагностика и AI-Bio",
    "diagnostics_ai_bio" to "Диагностика и AI-Bio",
    "gmp_cdmo" to "Производство и GMP",
    "gmp_manufacturing" to "GMP-производство",
    "gmp_cdmo_analytical" to "Доклиника, регуляторика и GMP",
    // Therapeutic areas
    "oncology" to "Онкология",
    "immunology" to "Иммунология и вакцины",
    "cns_neuro" to "Неврология и ЦНС",
    "rare_orphan" to "Редкие заболевания",
    "metabolic_infectious" to "Метаболизм и инфекции",
    "platform_agnostic" to "Платформенные технологии",
    "autoimmune" to "Аутоиммунные заболевания",
    "infectious" to "Инфекционные болезни",
    "metabolic" to "Метаболические болезни",
    "cardiovascular" to "Кардиология",
    "hematology" to "Гематология",
    // Personas
    "pharma_bd" to "Фармкомпания / BD",
    "biotech_startup" to "Биотех-стартап",
    "investor_vc" to "Инвестор / Фонд",
    "academia_talent" to "Наука / Карьера",
    "academia_career" to "Наука / Карьера",
    "cro_cdmo" to "CRO / CDMO",
    // Dev stages
    "discovery" to "Discovery / R&D",
    "preclinical_ind" to "Доклиника",
    "phase_1_2" to "Клиника I–II",
    "phase_3_gmp" to "Фаза III и GMP",
    "student_phd" to "Студент / Магистрант",
    "student_phd_cand" to "Аспирант",
    "postdoc_junior" to "Постдок / Учёный",
    "senior_pi" to "Руководитель / TTO",
    // Intents
    "in_licensing" to "Лицензирование разработок",
    "out_licensing" to "Фарм-партнёрство",
    "deal_flow" to "Инвестиции / проекты",
    "fundraising" to "Привлечение инвестиций",
    "seek_investment" to "Привлечение инвестиций",
    "provide_investment_early" to "Ранние проекты (Seed–A)",
    "provide_investment_late" to "Поздние стадии (B+)",
    "co_development" to "Совместная разработка",
    "pilot_partner" to "Поиск пилотного решения",
    "pilot_deployment" to "Пилотное внедрение",
    "outsource_cro_cdmo" to "Поиск CRO / CDMO",
    "seek_cro_cdmo" to "Поиск CRO / CDMO",
    "contract_services" to "Контрактные R&D / GMP",
    "offer_cro_preclinical" to "Доклиника и КИ",
    "offer_cdmo_gmp" to "Производство GMP",
    "offer_cro_cdmo" to "Услуги CRO / CDMO",
    "hiring" to "Поиск специалистов",
    "mentorship_offer" to "Наставничество",
    "mentorship" to "Наставничество",
    "job_mentorship" to "Карьера и менторство",
    "seek_job_internship" to "Работа или стажировка",
    "sponsored_research" to "Заказное R&D и гранты",
    "ip_licensing" to "Лицензирование IP",
    "tech_transfer_ip" to "Трансфер технологий",
    "rd_collaboration" to "Научная коллаборация",
    // Partner categories
    "pharma" to "Фарма и CDMO",
    "biotech" to "Биотех и R&D",
    "equipment" to "Оборудование и реагенты",
    "reagents" to "Оборудование и реагенты",
    "media" to "Медиа",
)

private val TAXONOMY_LABELS_EN: Map<String, String> = mapOf(
    "small_molecules" to "Small molecules",
    "biologics" to "Biologics & antibodies",
    "biologics_adc" to "Biologics & ADC",
    "biologics_mab_adc" to "Antibodies, ADC & biologics",
    "cell_gene" to "Cell & gene therapy",
    "cell_gene_therapy" to "Cell & gene therapy",
    "rna_lnp" to "mRNA & LNP delivery",
    "rna_mrna" to "mRNA therapeutics",
    "rna_mrna_lnp" to "mRNA & LNP delivery",
    "diagnostics_ai" to "Diagnostics & AI-Bio",
    "diagnostics_ai_bio" to "Diagnostics & AI-Bio",
    "gmp_cdmo" to "GMP & CDMO",
    "gmp_manufacturing" to "GMP manufacturing",
    "gmp_cdmo_analytical" to "Preclinical, regulatory & GMP",
    "oncology" to "Oncology",
    "immunology" to "Immunology & vaccines",
    "cns_neuro" to "Neuroscience & CNS",
    "rare_orphan" to "Rare diseases",
    "metabolic_infectious" to "Metabolic & infectious",
    "platform_agnostic" to "Platform technologies",
    "pharma_bd" to "Pharma / BD",
    "biotech_startup" to "Biotech Startup",
    "investor_vc" to "Investor / VC",
    "academia_talent" to "Academia / Career",
    "academia_career" to "Academia / Career",
    "cro_cdmo" to "CRO / CDMO",
    "in_licensing" to "In-licensing",
    "out_licensing" to "Out-licensing",
    "deal_flow" to "Deal flow",
    "fundraising" to "Fundraising",
    "co_development" to "Co-development",
    "outsource_cro_cdmo" to "Find CRO / CDMO",
    "contract_services" to "CRO / GMP services",
    "hiring" to "Hiring",
    "job_mentorship" to "Career & mentorship",
    "sponsored_research" to "Sponsored R&D",
    "ip_licensing" to "IP licensing",
    "rd_collaboration" to "R&D collaboration",
    "pharma" to "Pharma & CDMO",
    "biotech" to "Biotech & R&D",
    "equipment" to "Equipment & reagents",
    "reagents" to "Equipment & reagents",
    "media" to "Media",
)

fun localizeTaxonomyTag(raw: String, ru: Boolean = true): String {
    val clean = raw.trim()
    if (clean.isEmpty()) return ""
    val key = clean.lowercase()
    val mapped = if (ru) TAXONOMY_LABELS_RU[key] else (TAXONOMY_LABELS_EN[key] ?: TAXONOMY_LABELS_RU[key])
    if (mapped != null) return mapped
    if (clean.contains('_') && clean.all { it.isLowerCase() || it.isDigit() || it == '_' }) {
        return clean.split('_').filter { it.isNotBlank() }.joinToString(" ") { part ->
            part.replaceFirstChar { ch -> ch.uppercase() }
        }
    }
    return clean
}

fun localizePartnerCategory(raw: String, ru: Boolean = true): String {
    val clean = raw.trim()
    if (clean.isEmpty()) return if (ru) "Биотех и R&D" else "Biotech & R&D"
    val key = clean.lowercase()
    return when (key) {
        "pharma" -> if (ru) "Фарма и CDMO" else "Pharma & CDMO"
        "biotech" -> if (ru) "Биотех и R&D" else "Biotech & R&D"
        "cro_cdmo", "cro", "science" -> if (ru) "CRO и наука" else "CRO & Science"
        "equipment", "reagents" -> if (ru) "Оборудование и реагенты" else "Equipment & reagents"
        "media" -> if (ru) "Медиа" else "Media"
        else -> localizeTaxonomyTag(clean, ru)
    }
}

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
    "Фармпроизводство",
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
    "diagnostics_ai" to "Диагностика и биоинформатика",
    "diagnostics_ai_bio" to "Диагностика и биоинформатика",
    "gmp_cdmo" to "Производство",
    "gmp_manufacturing" to "Фармпроизводство",
    "gmp_cdmo_analytical" to "Доклиника и регуляторика",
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
    "cro_cdmo" to "Контрактные R&D и производство",
    // Dev stages
    "discovery" to "Исследования (R&D)",
    "discovery / r&d" to "Поиск разработок (R&D)",
    "preclinical_ind" to "Доклиника",
    "phase_1_2" to "Клиника I–II",
    "phase_3_gmp" to "Фаза III и производство",
    "student_phd" to "Студент / Магистрант",
    "student_phd_cand" to "Аспирант",
    "postdoc_junior" to "Постдок / Учёный",
    "senior_pi" to "Руководитель / трансфер технологий",
    // Intents
    "in_licensing" to "Лицензирование разработок",
    "in-licensing" to "Лицензирование разработок",
    "out_licensing" to "Партнёрство с фармой",
    "out-licensing" to "Партнёрство с фармой",
    "deal_flow" to "Инвестиционные проекты",
    "deal flow" to "Инвестиционные проекты",
    "fundraising" to "Привлечение инвестиций",
    "seek_investment" to "Привлечение инвестиций",
    "provide_investment_early" to "Ранние стадии проектов",
    "provide_investment_late" to "Поздние стадии проектов",
    "co_development" to "Совместная разработка",
    "pilot_partner" to "Поиск пилотного решения",
    "pilot_deployment" to "Пилотное внедрение",
    "outsource_cro_cdmo" to "Поиск подрядчиков (R&D)",
    "seek_cro_cdmo" to "Поиск подрядчиков (R&D)",
    "contract_services" to "Контрактные R&D и производство",
    "offer_cro_preclinical" to "Доклиника и клинические исследования",
    "offer_cdmo_gmp" to "Контрактное производство",
    "offer_cro_cdmo" to "Контрактные R&D и производство",
    "hiring" to "Поиск специалистов",
    "hr" to "Карьера и HR",
    "career_hr" to "Карьера и HR",
    "careers" to "Карьера и HR",
    "gene_therapy" to "Генная терапия",
    "car_t" to "CAR-T",
    "crispr" to "CRISPR",
    "mrna" to "мРНК",
    "aav_vectors" to "AAV-векторы",
    "lipid_nanoparticles" to "Липидные наночастицы",
    "lnp" to "Липидные наночастицы",
    "immunotherapy" to "Иммунотерапия",
    "monoclonal_antibodies" to "Моноклональные антитела",
    "vaccines" to "Вакцины",
    "cell_technologies" to "Клеточные технологии",
    "regenerative_medicine" to "Регенеративная медицина",
    "preclinical" to "Доклиника",
    "clinical_trials" to "Клинические исследования",
    "bioinformatics" to "Биоинформатика",
    "drug_discovery" to "Поиск лекарств",
    "biomarkers" to "Биомаркеры",
    "pharmacokinetics" to "Фармакокинетика",
    "biosimilars" to "Биосимиляры",
    "rare_diseases" to "Редкие заболевания",
    "neuroscience" to "Нейронауки",
    "metabolic_therapy" to "Метаболическая терапия",
    "partnerships" to "Партнёрство",
    "partnership" to "Партнёрство",
    "investments" to "Инвестиции",
    "investment" to "Инвестиции",
    "startups" to "Стартапы",
    "startup" to "Стартапы",
    "mentorship_offer" to "Наставничество",
    "mentorship" to "Наставничество",
    "job_mentorship" to "Карьера и наставничество",
    "seek_job_internship" to "Работа или стажировка",
    "sponsored_research" to "Заказное R&D и гранты",
    "ip_licensing" to "Лицензирование патентов",
    "tech_transfer_ip" to "Трансфер технологий",
    "rd_collaboration" to "Научная коллаборация",
    // Technical & industry tags (normalizing stray English tokens)
    "gmp" to "Производство",
    "gmp-производство" to "Фармпроизводство",
    "gmp-объекты" to "Чистые производства",
    "cdmo" to "Контрактное производство",
    "cro" to "Контрактные исследования",
    "cro / cdmo" to "Контрактные R&D и производство",
    "qc" to "Контроль качества",
    "qa" to "Контроль качества",
    "qc / qa" to "Контроль качества",
    "qc_qa" to "Контроль качества",
    "single_use" to "Одноразовые системы",
    "single-use" to "Одноразовые системы",
    "mabs" to "Антитела",
    "upstream" to "Культивирование",
    "downstream" to "Очистка и фильтрация",
    "dmpk" to "Фармакокинетика",
    "lc-ms/ms" to "Масс-спектрометрия",
    "lc_ms_ms" to "Масс-спектрометрия",
    "ctd" to "Регистрация препаратов",
    "ки / cro" to "Клинические исследования",
    "пцр / ivd" to "ПЦР и диагностика",
    "ivd" to "Диагностика",
    "glp" to "Доклинические исследования",
    "tto" to "Трансфер технологий",
    // Partner categories
    "pharma" to "Фарма и производство",
    "фарма и cdmo" to "Фарма и производство",
    "biotech" to "Биотех и R&D",
    "cro и наука" to "Исследования и наука",
    "science" to "Исследования и наука",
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
    "gmp_cdmo" to "Biomanufacturing",
    "gmp_manufacturing" to "Biomanufacturing",
    "gmp_cdmo_analytical" to "Preclinical & regulatory",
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
    "discovery" to "Discovery (R&D)",
    "in_licensing" to "In-licensing",
    "out_licensing" to "Out-licensing",
    "deal_flow" to "Deal flow",
    "fundraising" to "Fundraising",
    "co_development" to "Co-development",
    "outsource_cro_cdmo" to "Find CRO / CDMO",
    "contract_services" to "Contract R&D & manufacturing",
    "hiring" to "Hiring",
    "hr" to "Career & HR",
    "career_hr" to "Career & HR",
    "careers" to "Career & HR",
    "gene_therapy" to "Gene therapy",
    "car_t" to "CAR-T",
    "crispr" to "CRISPR",
    "mrna" to "mRNA",
    "aav_vectors" to "AAV vectors",
    "lipid_nanoparticles" to "Lipid nanoparticles",
    "lnp" to "Lipid nanoparticles",
    "immunotherapy" to "Immunotherapy",
    "monoclonal_antibodies" to "Monoclonal antibodies",
    "vaccines" to "Vaccines",
    "cell_technologies" to "Cell technologies",
    "regenerative_medicine" to "Regenerative medicine",
    "preclinical" to "Preclinical",
    "preclinical_ind" to "Preclinical & IND",
    "phase_1_2" to "Phase I–II",
    "phase_3_gmp" to "Phase III & manufacturing",
    "student_phd" to "Student / MSc",
    "student_phd_cand" to "PhD Candidate",
    "postdoc_junior" to "Postdoc / Scientist",
    "senior_pi" to "Senior PI / TTO",
    "clinical_trials" to "Clinical trials",
    "bioinformatics" to "Bioinformatics",
    "drug_discovery" to "Drug discovery",
    "biomarkers" to "Biomarkers",
    "pharmacokinetics" to "Pharmacokinetics",
    "biosimilars" to "Biosimilars",
    "rare_diseases" to "Rare diseases",
    "neuroscience" to "Neuroscience",
    "metabolic_therapy" to "Metabolic therapy",
    "partnerships" to "Partnerships",
    "partnership" to "Partnerships",
    "investments" to "Investments",
    "investment" to "Investments",
    "startups" to "Startups",
    "startup" to "Startups",
    "seek_investment" to "Fundraising",
    "provide_investment_early" to "Early-stage investing",
    "provide_investment_late" to "Late-stage investing",
    "pilot_partner" to "Pilot partner",
    "pilot_deployment" to "Pilot deployment",
    "seek_cro_cdmo" to "Find CRO / CDMO",
    "offer_cro_preclinical" to "Preclinical & clinical CRO",
    "offer_cdmo_gmp" to "Contract manufacturing",
    "offer_cro_cdmo" to "Contract R&D & manufacturing",
    "mentorship" to "Mentorship",
    "mentorship_offer" to "Mentorship",
    "seek_job_internship" to "Job or internship",
    "tech_transfer_ip" to "Tech transfer & IP",
    "gmp" to "Manufacturing",
    "cdmo" to "Contract manufacturing",
    "cro" to "Contract research",
    "qc" to "Quality control",
    "single_use" to "Single-use systems",
    "mabs" to "Antibodies",
    "upstream" to "Upstream",
    "downstream" to "Downstream",
    "job_mentorship" to "Career & mentorship",
    "sponsored_research" to "Sponsored R&D",
    "ip_licensing" to "IP licensing",
    "rd_collaboration" to "R&D collaboration",
    "pharma" to "Pharma & Manufacturing",
    "biotech" to "Biotech & R&D",
    "science" to "Research & Science",
    "equipment" to "Equipment & reagents",
    "reagents" to "Equipment & reagents",
    "media" to "Media",
)

private fun containsCyrillic(value: String): Boolean = value.any { it in '\u0400'..'\u04FF' }

private fun isAsciiLetter(ch: Char): Boolean = ch in 'a'..'z' || ch in 'A'..'Z'

private fun replaceAsciiToken(input: String, token: String, replacement: String): String {
    if (input.isEmpty() || token.isEmpty()) return input
    val sb = StringBuilder(input.length)
    var i = 0
    while (i < input.length) {
        if (input.regionMatches(i, token, 0, token.length, ignoreCase = true)) {
            val prevOk = i == 0 || !isAsciiLetter(input[i - 1])
            val nextIdx = i + token.length
            val nextOk = nextIdx == input.length || !isAsciiLetter(input[nextIdx])
            if (prevOk && nextOk) {
                sb.append(replacement)
                i = nextIdx
                continue
            }
        }
        sb.append(input[i])
        i++
    }
    return sb.toString()
}

fun localizePartnerDescription(raw: String, ru: Boolean = true): String {
    val clean = raw.trim()
    if (clean.isEmpty() || !ru) return clean
    var out = clean
    out = replaceAsciiToken(out, "single-use", "одноразовые системы")
    out = replaceAsciiToken(out, "single use", "одноразовые системы")
    out = replaceAsciiToken(out, "GMP-производство", "фармпроизводство")
    out = replaceAsciiToken(out, "GMP-производства", "фармпроизводства")
    out = replaceAsciiToken(out, "GMP-выпуска", "промышленного выпуска")
    out = replaceAsciiToken(out, "GMP-объектов", "чистых производств")
    out = replaceAsciiToken(out, "GMP-площадкам", "производственным площадкам")
    out = replaceAsciiToken(out, "GMP-площадок", "производственных площадок")
    out = replaceAsciiToken(out, "downstream-биопроцессов", "процессов очистки и фильтрации")
    out = replaceAsciiToken(out, "downstream", "очистка и фильтрация")
    out = replaceAsciiToken(out, "upstream", "культивирование")
    out = replaceAsciiToken(out, "QC / QA", "контроль качества")
    out = replaceAsciiToken(out, "QC/QA", "контроль качества")
    out = replaceAsciiToken(out, "QA / QC", "контроль качества")
    out = replaceAsciiToken(out, "CRO / CDMO", "контрактные R&D и производство")
    out = replaceAsciiToken(out, "CRO/CDMO", "контрактные R&D и производство")
    out = replaceAsciiToken(out, "in-licensing", "лицензирование")
    out = replaceAsciiToken(out, "out-licensing", "партнёрство с фармой")
    out = replaceAsciiToken(out, "mAbs", "антитела")
    out = replaceAsciiToken(out, "DMPK", "фармакокинетика")
    out = replaceAsciiToken(out, " (LC-MS/MS)", "")
    out = replaceAsciiToken(out, "LC-MS/MS", "масс-спектрометрия")
    out = replaceAsciiToken(out, "досье CTD", "регистрационные досье")
    out = replaceAsciiToken(out, "CTD", "регистрация препаратов")
    out = replaceAsciiToken(out, "ПЦР / IVD", "ПЦР и диагностика")
    out = replaceAsciiToken(out, "IVD", "диагностика")
    out = replaceAsciiToken(out, "КИ / CRO", "клинические исследования")
    out = replaceAsciiToken(out, "GMP", "фармпроизводство")
    out = replaceAsciiToken(out, "CDMO", "контрактное производство")
    out = replaceAsciiToken(out, "CRO", "контрактные исследования")
    return out
}

fun localizeTaxonomyTag(raw: String, ru: Boolean = true): String {
    val clean = raw.trim()
    if (clean.isEmpty()) return ""
    val key = clean.lowercase()
    val normalizedKey = key.replace(Regex("[\\s\\-/]+"), "_").trim('_')
    val mapped = if (ru) {
        TAXONOMY_LABELS_RU[key] ?: TAXONOMY_LABELS_RU[normalizedKey]
    } else {
        TAXONOMY_LABELS_EN[key]
            ?: TAXONOMY_LABELS_EN[normalizedKey]
            ?: TAXONOMY_LABELS_RU[key]
            ?: TAXONOMY_LABELS_RU[normalizedKey]
    }
    if (mapped != null) return mapped
    if (ru) {
        val cleaned = localizePartnerDescription(clean, ru = true)
        if (cleaned != clean) {
            return cleaned.replaceFirstChar { ch -> if (ch.isLowerCase()) ch.uppercase() else ch.toString() }
        }
    }
    if (clean.contains('_') && clean.all { it.isLowerCase() || it.isDigit() || it == '_' }) {
        return clean.split('_').filter { it.isNotBlank() }.joinToString(" ") { part ->
            part.replaceFirstChar { ch -> ch.uppercase() }
        }
    }
    return clean
}

private val BIOPHARMA_CANONICAL_RU_BY_KEY: Map<String, String> =
    BIOPHARMA_INTERESTS.associateBy { it.trim().lowercase().replace('ё', 'е') }

private val TAXONOMY_RU_TO_EN: Map<String, String> = buildMap {
    TAXONOMY_LABELS_RU.forEach { (slug, ruLabel) ->
        val enLabel = TAXONOMY_LABELS_EN[slug]
        if (enLabel != null) {
            val k = ruLabel.trim().lowercase().replace('ё', 'е')
            if (k !in this) put(k, enLabel)
        }
    }
    put("генная терапия", "Gene therapy")
    put("кар-т", "CAR-T")
    put("car-t", "CAR-T")
    put("crispr", "CRISPR")
    put("мрнк", "mRNA")
    put("aav-векторы", "AAV vectors")
    put("липидные наночастицы", "Lipid nanoparticles")
    put("онкология", "Oncology")
    put("гематология", "Hematology")
    put("иммунология", "Immunology")
    put("иммунотерапия", "Immunotherapy")
    put("моноклональные антитела", "Monoclonal antibodies")
    put("вакцины", "Vaccines")
    put("клеточные технологии", "Cell technologies")
    put("регенеративная медицина", "Regenerative medicine")
    put("доклиника", "Preclinical")
    put("клинические исследования", "Clinical trials")
    put("биоинформатика", "Bioinformatics")
    put("поиск лекарств", "Drug discovery")
    put("биомаркеры", "Biomarkers")
    put("фармакокинетика", "Pharmacokinetics")
    put("биосимиляры", "Biosimilars")
    put("фармпроизводство", "Biomanufacturing")
    put("редкие заболевания", "Rare diseases")
    put("нейронауки", "Neuroscience")
    put("метаболическая терапия", "Metabolic therapy")
    put("трансфер технологий", "Tech transfer")
    put("партнерство", "Partnerships")
    put("инвестиции", "Investments")
    put("стартапы", "Startups")
}

private val INTEREST_SLUG_TO_BIOPHARMA_RU: Map<String, String> = mapOf(
    "oncology" to "Онкология",
    "hematology" to "Гематология",
    "immunology" to "Иммунология",
    "immunotherapy" to "Иммунотерапия",
    "gene_therapy" to "Генная терапия",
    "cell_gene" to "Генная терапия",
    "cell_gene_therapy" to "Генная терапия",
    "rna_lnp" to "мРНК",
    "rna_mrna" to "мРНК",
    "rna_mrna_lnp" to "мРНК",
    "mrna" to "мРНК",
    "aav_vectors" to "AAV-векторы",
    "lipid_nanoparticles" to "Липидные наночастицы",
    "lnp" to "Липидные наночастицы",
    "car_t" to "CAR-T",
    "crispr" to "CRISPR",
    "monoclonal_antibodies" to "Моноклональные антитела",
    "vaccines" to "Вакцины",
    "cell_technologies" to "Клеточные технологии",
    "regenerative_medicine" to "Регенеративная медицина",
    "preclinical" to "Доклиника",
    "preclinical_ind" to "Доклиника",
    "clinical_trials" to "Клинические исследования",
    "bioinformatics" to "Биоинформатика",
    "diagnostics_ai" to "Биоинформатика",
    "diagnostics_ai_bio" to "Биоинформатика",
    "drug_discovery" to "Поиск лекарств",
    "biomarkers" to "Биомаркеры",
    "pharmacokinetics" to "Фармакокинетика",
    "biosimilars" to "Биосимиляры",
    "gmp_manufacturing" to "Фармпроизводство",
    "gmp_cdmo" to "Фармпроизводство",
    "rare_orphan" to "Редкие заболевания",
    "rare_diseases" to "Редкие заболевания",
    "cns_neuro" to "Нейронауки",
    "neuroscience" to "Нейронауки",
    "metabolic_therapy" to "Метаболическая терапия",
    "tech_transfer_ip" to "Трансфер технологий",
    "partnerships" to "Партнёрство",
    "partnership" to "Партнёрство",
    "investments" to "Инвестиции",
    "investment" to "Инвестиции",
    "startups" to "Стартапы",
    "startup" to "Стартапы",
)

fun normalizeInterestTag(raw: String, ru: Boolean = true): String {
    val clean = raw.trim()
    if (clean.isEmpty()) return ""
    val key = clean.lowercase()
    val normKey = key.replace('ё', 'е')
    val slugKey = key.replace(Regex("[\\s\\-/]+"), "_").trim('_')
    if (ru) {
        BIOPHARMA_CANONICAL_RU_BY_KEY[normKey]?.let { return it }
        INTEREST_SLUG_TO_BIOPHARMA_RU[slugKey]?.let { return it }
        return localizeTaxonomyTag(clean, ru = true)
    } else {
        TAXONOMY_LABELS_EN[key]?.let { return it }
        TAXONOMY_LABELS_EN[slugKey]?.let { return it }
        TAXONOMY_RU_TO_EN[normKey]?.let { return it }
        return localizeTaxonomyTag(clean, ru = false)
    }
}

fun normalizeInterestTags(tags: List<String>, ru: Boolean = true): List<String> {
    if (tags.isEmpty()) return emptyList()
    val seen = LinkedHashSet<String>()
    val result = ArrayList<String>(tags.size)
    for (raw in tags) {
        val label = normalizeInterestTag(raw, ru = ru).trim()
        if (label.isEmpty()) continue
        val dedupKey = label.lowercase().replace('ё', 'е')
        if (seen.add(dedupKey)) {
            result.add(label)
        }
    }
    return result
}

fun partnerCategoryChips(ru: Boolean = true): List<String> = if (ru) {
    listOf(
        "Фарма и производство",
        "Биотех и R&D",
        "Исследования и наука",
        "Оборудование и реагенты",
        "Медиа",
    )
} else {
    listOf(
        "Pharma & Manufacturing",
        "Biotech & R&D",
        "Research & Science",
        "Equipment & reagents",
        "Media",
    )
}

fun localizePartnerCategory(raw: String, ru: Boolean = true): String {
    val clean = raw.trim()
    if (clean.isEmpty()) return if (ru) "Биотех и R&D" else "Biotech & R&D"
    val key = clean.lowercase()
    return when (key) {
        "pharma", "фарма и cdmo", "фарма и производство", "pharma & cdmo", "pharma & manufacturing" ->
            if (ru) "Фарма и производство" else "Pharma & Manufacturing"
        "biotech", "биотех и r&d", "biotech & r&d" ->
            if (ru) "Биотех и R&D" else "Biotech & R&D"
        "cro_cdmo", "cro", "science", "cro и наука", "исследования и наука", "cro & science", "research & science" ->
            if (ru) "Исследования и наука" else "Research & Science"
        "equipment", "reagents", "оборудование и реагенты", "equipment & reagents" ->
            if (ru) "Оборудование и реагенты" else "Equipment & reagents"
        "media", "медиа", "информационные партнеры", "информационные партнёры", "media_archive", "media partner", "media partners" ->
            if (ru) "Медиа" else "Media"
        else -> localizeTaxonomyTag(clean, ru)
    }
}

fun localizeServerStatusMessage(
    raw: String?,
    ru: Boolean = true,
    fallback: String = "",
): String {
    val clean = raw?.trim().orEmpty()
    if (clean.isEmpty()) return fallback
    if (!ru) return clean
    val lower = clean.lowercase()
    return when {
        "organizer review requested" in lower || "review requested" in lower ->
            "Запрос отправлен организаторам на проверку"
        containsCyrillic(clean) -> clean
        else -> localizeUserFacingError(clean, ru = true, fallback = fallback.ifBlank { clean })
    }
}

fun localizeUserFacingError(
    raw: String?,
    ru: Boolean = true,
    fallback: String = if (ru) "Произошла ошибка. Попробуйте ещё раз" else "",
): String {
    val clean = raw?.trim().orEmpty()
    if (clean.isEmpty()) return fallback
    if (!ru) return clean
    val lower = clean.lowercase()

    return when {
        // Authentication / expired session
        "bearer token" in lower ||
            "authentication required" in lower ||
            "not authenticated" in lower ||
            "unauthorized" in lower ||
            "session expired" in lower ||
            "invalid token" in lower ||
            "invalid or expired token" in lower ||
            "token expired" in lower ->
            "Требуется повторный вход в аккаунт"

        // Onboarding gate
        "onboarding_required" in lower ||
            "onboarding required" in lower ||
            "email_verification_required" in lower ->
            "Завершите заполнение профиля"

        // Permissions / archive read-only
        "forbidden" in lower ||
            "access denied" in lower ||
            "permission denied" in lower ||
            "read-only" in lower ||
            "read only" in lower ->
            "Недостаточно прав для этого действия"

        // Polls
        "poll is closed" in lower ||
            "poll closed" in lower ->
            "Голосование по этому опросу закрыто"

        // Meetings / tables / slot conflicts
        "no free meeting tables" in lower ->
            "На это время нет свободных столов — выберите другой слот"
        "daily meeting limit reached" in lower ->
            "Достигнут дневной лимит встреч на эту дату"
        "meeting start time must be in the future" in lower ->
            "Выберите будущее время для встречи"
        "within summit dates" in lower ->
            "Дата встречи должна быть в дни саммита (20–22 мая 2027)"
        "unknown or inactive meeting table" in lower ->
            "Выбранный стол недоступен"
        "organizer review requested" in lower ->
            "Запрос отправлен организаторам на проверку"
        "question text cannot be empty" in lower ->
            "Введите текст вопроса"
        "at most 1000 characters" in lower || "string_too_long" in lower ->
            "Превышена максимальная длина текста"
        "already booked" in lower ||
            ("table" in lower && ("conflict" in lower || "occupied" in lower || "booked" in lower || "taken" in lower || "unavailable" in lower)) ||
            "slot is occupied" in lower ||
            "slot already" in lower ||
            ("occupied" in lower && !containsCyrillic(clean)) ->
            "Этот стол или слот уже занят — выберите другой"
        "not available" in lower && ("slot" in lower || "time" in lower || "participant" in lower || "availability" in lower) ->
            "Участник недоступен в выбранное время — выберите другой слот"
        "only pending" in lower && "reschedul" in lower ->
            "Перенести можно только ожидающую встречу"

        // Rate limiting
        "rate limit" in lower ||
            "too many requests" in lower ||
            "too many attempts" in lower ->
            "Слишком много запросов. Повторите через минуту"

        // Email allowlist / lookup (must precede generic "not found")
        "email" in lower && ("not found" in lower || "not allowed" in lower || "not registered" in lower || "unknown" in lower) ->
            "Почта не найдена в списке допущенных участников"

        // Login code / PIN
        ("invalid" in lower || "incorrect" in lower || "wrong" in lower || "expired" in lower) &&
            ("code" in lower || "pin" in lower || "otp" in lower) ->
            "Неверный код входа"

        // Password / credentials
        ("invalid" in lower || "incorrect" in lower || "wrong" in lower) &&
            ("password" in lower || "credentials" in lower) ->
            "Неверная почта или пароль"

        // Generic 404
        "not found" in lower ->
            "Запись не найдена"

        // Connectivity / transport / iOS NSURLError / Android IOException
        "network" in lower ||
            "timeout" in lower ||
            "timed out" in lower ||
            "unable to resolve host" in lower ||
            "failed to connect" in lower ||
            "connection refused" in lower ||
            "connection reset" in lower ||
            "connection abort" in lower ||
            "cannot find host" in lower ||
            "could not connect to the server" in lower ||
            "internet connection appears to be offline" in lower ||
            "specified hostname could not be found" in lower ||
            "socket closed" in lower ||
            "eofexception" in lower ->
            "Нет соединения с сервером"

        // Generic HTTP / server errors in English
        "internal server error" in lower ->
            "Ошибка сервера. Повторите попытку позже"
        "service unavailable" in lower || "bad gateway" in lower ->
            "Сервер временно недоступен. Повторите попытку позже"
        "unprocessable entity" in lower || "validation error" in lower || "field required" in lower ->
            "Проверьте корректность введённых данных"
        "payload too large" in lower || "file too large" in lower ->
            "Файл слишком большой"
        "bad request" in lower ->
            "Некорректный запрос"
        "conflict" in lower && !containsCyrillic(clean) ->
            "Действие конфликтует с текущим состоянием"

        // Already Russian text -> keep as-is
        containsCyrillic(clean) -> clean

        // Unrecognized raw English/system error -> never leak to Russian UI
        else -> fallback
    }
}

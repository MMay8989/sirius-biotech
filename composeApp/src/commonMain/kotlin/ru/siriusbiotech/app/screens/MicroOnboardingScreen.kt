package ru.siriusbiotech.app.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.siriusbiotech.app.PlatformBackHandler
import ru.siriusbiotech.app.design.AppSpacing
import ru.siriusbiotech.app.design.MssAnimatedProgressBar
import ru.siriusbiotech.app.design.MssDivider
import ru.siriusbiotech.app.design.MssElevation
import ru.siriusbiotech.app.design.MssExpandableCardContent
import ru.siriusbiotech.app.design.MssFiltersHeader
import ru.siriusbiotech.app.design.MssMotion
import ru.siriusbiotech.app.design.MssShakeContainer
import ru.siriusbiotech.app.design.MssShapes
import ru.siriusbiotech.app.design.MssTopBar
import ru.siriusbiotech.app.design.SiriusColors
import ru.siriusbiotech.app.design.WireIcons
import ru.siriusbiotech.app.design.WireText
import ru.siriusbiotech.app.design.mssFadeTransition
import ru.siriusbiotech.app.design.mssMenuViewPress
import ru.siriusbiotech.app.design.mssSpringFromRight

// ---------------------------------------------------------------------------
// Public Models for 2-Tap MSS Interest Onboarding (RU / EN)
// ---------------------------------------------------------------------------

enum class MicroOnboardingLanguage { RU, EN }

enum class OnboardingPersonaOption(
    val id: String,
    val titleRu: String,
    val titleEn: String,
    val hintRu: String,
    val hintEn: String,
) {
    PHARMA_BD(
        id = "pharma_bd",
        titleRu = "Фармкомпания / Развитие бизнеса",
        titleEn = "Pharma / Business Development",
        hintRu = "Лицензирование, поиск проектов и партнёрств",
        hintEn = "Licensing, scouting, and R&D partnerships",
    ),
    BIOTECH_STARTUP(
        id = "biotech_startup",
        titleRu = "Биотех-стартап",
        titleEn = "Biotech Startup",
        hintRu = "Разработка препаратов, инвестиции и пилоты",
        hintEn = "Asset development, fundraising, and pilots",
    ),
    INVESTOR_VC(
        id = "investor_vc",
        titleRu = "Инвестор / Фонд",
        titleEn = "Investor / Fund",
        hintRu = "Венчурные инвестиции, гранты и соинвестиции",
        hintEn = "Venture capital, grants, and syndicates",
    ),
    ACADEMIA_CAREER(
        id = "academia_talent",
        titleRu = "Наука / Карьера",
        titleEn = "Academia / Career",
        hintRu = "Лаборатории, трансфер технологий, студенты",
        hintEn = "Labs, tech transfer, postdocs, and students",
    ),
    CRO_CDMO(
        id = "cro_cdmo",
        titleRu = "Контрактные R&D и производство",
        titleEn = "CRO / CDMO",
        hintRu = "Доклиника, клинические исследования и производство",
        hintEn = "Preclinical, clinical trials, and manufacturing",
    ),
}

data class OnboardingChipOption(
    val id: String,
    val labelRu: String,
    val labelEn: String,
    val hintRu: String = "",
    val hintEn: String = "",
)

data class MicroOnboardingResult(
    val personaId: String,
    val personaLabel: String,
    val intentIds: List<String>,
    val stageId: String,
    val topicIds: List<String>,
    val skipped: Boolean,
    val language: MicroOnboardingLanguage,
)

private const val MAX_TOPIC_CHIPS = 5
private const val MAX_INTENT_CHIPS = 2

// Exact MSS tag palette from res/values/colors.xml & res/drawable/icon_tags_24.xml
private val MssTagPrimaryBlue = Color(0xFF356AFF)
private val MssTagGreen = Color(0xFF0FC42E)
private val MssTagPurple = Color(0xFF511BDF)
private val MssTagAzure = Color(0xFF0F94F3)
private val MssTagCyan = Color(0xFF3BC9DB)
private val MssTagCoral = Color(0xFFFA5251)
private val MssTagYellow = Color(0xFFFFD800)
private val MssTagLime = Color(0xFF94D82E)

private fun personaTagDotColor(persona: OnboardingPersonaOption): Color = when (persona) {
    OnboardingPersonaOption.PHARMA_BD -> MssTagPrimaryBlue
    OnboardingPersonaOption.BIOTECH_STARTUP -> MssTagGreen
    OnboardingPersonaOption.INVESTOR_VC -> MssTagPurple
    OnboardingPersonaOption.ACADEMIA_CAREER -> MssTagAzure
    OnboardingPersonaOption.CRO_CDMO -> MssTagCyan
}

private fun topicTagDotColor(id: String): Color = when (id) {
    "small_molecules" -> MssTagPrimaryBlue
    "biologics_mab_adc", "biologics_adc" -> MssTagPurple
    "cell_gene_therapy", "cell_gene" -> MssTagGreen
    "rna_mrna_lnp", "rna_lnp" -> MssTagCyan
    "diagnostics_ai_bio", "diagnostics_ai" -> MssTagAzure
    "gmp_cdmo_analytical", "gmp_cdmo" -> MssTagLime
    "oncology" -> MssTagCoral
    "immunology" -> MssTagPrimaryBlue
    "cns_neuro" -> MssTagPurple
    "rare_orphan" -> MssTagYellow
    "metabolic_infectious" -> MssTagGreen
    "platform_agnostic" -> MssTagCyan
    else -> MssTagPrimaryBlue
}

// Canonical backend RecSys intent keys (`recsys_engine.py`: INTENT_LABELS_RU & DIRECTIONAL_COMPAT)
private fun intentsForPersona(persona: OnboardingPersonaOption): List<OnboardingChipOption> = when (persona) {
    OnboardingPersonaOption.PHARMA_BD -> listOf(
        OnboardingChipOption("in_licensing", "Лицензирование разработок", "In-licensing & assets"),
        OnboardingChipOption("co_development", "Совместная разработка", "Co-development"),
        OnboardingChipOption("outsource_cro_cdmo", "Поиск подрядчиков (R&D)", "Find CRO / CDMO"),
        OnboardingChipOption("hiring", "Поиск специалистов (HR)", "Talent scouting"),
    )
    OnboardingPersonaOption.BIOTECH_STARTUP -> listOf(
        OnboardingChipOption("out_licensing", "Партнёрство с фармой", "Pharma partner"),
        OnboardingChipOption("fundraising", "Привлечение инвестиций", "Fundraising"),
        OnboardingChipOption("outsource_cro_cdmo", "Поиск подрядчиков (R&D)", "Find CRO / CDMO"),
        OnboardingChipOption("hiring", "Поиск команды (HR)", "R&D hiring"),
    )
    OnboardingPersonaOption.INVESTOR_VC -> listOf(
        OnboardingChipOption("deal_flow", "Инвестиции и поиск проектов", "Deal flow & investing"),
        OnboardingChipOption("co_development", "Соинвестиции и R&D", "Co-investment & R&D"),
        OnboardingChipOption("ip_licensing", "Трансфер технологий", "Tech transfer & IP"),
        OnboardingChipOption("pilot_partner", "Пилотные внедрения", "Pilot partnerships"),
    )
    OnboardingPersonaOption.ACADEMIA_CAREER -> listOf(
        OnboardingChipOption("ip_licensing", "Коммерциализация и патенты", "Tech transfer & IP"),
        OnboardingChipOption("rd_collaboration", "Научная коллаборация", "R&D collaboration"),
        OnboardingChipOption("job_mentorship", "Работа, стажировка и менторство", "Job, internship & mentorship"),
        OnboardingChipOption("sponsored_research", "Заказное R&D и гранты", "Sponsored R&D & grants"),
    )
    OnboardingPersonaOption.CRO_CDMO -> listOf(
        OnboardingChipOption("contract_services", "Контрактные R&D и производство", "Contract R&D & manufacturing"),
        OnboardingChipOption("co_development", "Совместные пилоты и R&D", "Joint pilots & R&D"),
        OnboardingChipOption("pilot_deployment", "Пилотное внедрение", "Pilot deployment"),
        OnboardingChipOption("hiring", "Поиск специалистов (HR)", "Hiring & internships"),
    )
}

// Canonical backend RecSys development stage keys (`recsys_engine.py`: DEV_STAGES)
private fun stagesForPersona(persona: OnboardingPersonaOption): List<OnboardingChipOption> =
    if (persona == OnboardingPersonaOption.ACADEMIA_CAREER) {
        listOf(
            OnboardingChipOption("discovery", "Студент / Исследования (R&D)", "Student / Discovery (R&D)"),
            OnboardingChipOption("preclinical_ind", "Аспирант / Постдок / Доклиника", "PhD / Postdoc / Preclinical"),
            OnboardingChipOption("phase_1_2", "Учёный / Руководитель лаборатории", "Scientist / Lab Lead"),
            OnboardingChipOption("phase_3_gmp", "Трансфер технологий и внедрение", "Tech Transfer & Scale-up"),
        )
    } else {
        listOf(
            OnboardingChipOption("discovery", "Поиск разработок (R&D)", "Discovery (R&D)"),
            OnboardingChipOption("preclinical_ind", "Доклиника", "Preclinical"),
            OnboardingChipOption("phase_1_2", "Клиника I–II", "Clinical Phase I–II"),
            OnboardingChipOption("phase_3_gmp", "Фаза III и производство", "Phase III & Manufacturing"),
        )
    }

// Canonical backend RecSys modality keys (`recsys_engine.py`: MODALITY_LABELS_RU)
private val MODALITY_OPTIONS = listOf(
    OnboardingChipOption("small_molecules", "Малые молекулы", "Small molecules"),
    OnboardingChipOption("biologics_mab_adc", "Антитела, ADC и биопрепараты", "Biologics & antibodies"),
    OnboardingChipOption("cell_gene_therapy", "Генная и клеточная терапия", "Cell & gene therapy"),
    OnboardingChipOption("rna_mrna_lnp", "мРНК и доставка (LNP)", "mRNA & LNP delivery"),
    OnboardingChipOption("diagnostics_ai_bio", "Диагностика и биоинформатика", "Diagnostics & bioinformatics"),
    OnboardingChipOption("gmp_cdmo_analytical", "Доклиника и фармпроизводство", "Preclinical & biomanufacturing"),
)

// Canonical backend RecSys therapeutic area keys (`recsys_engine.py`: TA_LABELS_RU)
private val THERAPEUTIC_AREA_OPTIONS = listOf(
    OnboardingChipOption("oncology", "Онкология", "Oncology"),
    OnboardingChipOption("immunology", "Иммунология", "Immunology"),
    OnboardingChipOption("cns_neuro", "Неврология", "Neurology"),
    OnboardingChipOption("rare_orphan", "Редкие заболевания", "Rare diseases"),
    OnboardingChipOption("metabolic_infectious", "Метаболизм и инфекции", "Metabolic & infectious"),
    OnboardingChipOption("platform_agnostic", "Широкий профиль", "Broad focus"),
)

private val CANONICAL_TOPIC_IDS: Set<String> =
    (MODALITY_OPTIONS + THERAPEUTIC_AREA_OPTIONS).map { it.id }.toSet()

private fun canonicalizeMicroIntentId(raw: String, persona: OnboardingPersonaOption): String =
    when (raw.trim().lowercase()) {
        "seek_investment", "raise_funding", "vc_funding", "fundraising" -> "fundraising"
        "provide_investment", "provide_investment_early", "provide_investment_late", "deal_flow" -> "deal_flow"
        "seek_cro_cdmo", "outsource", "outsource_cro_cdmo" -> "outsource_cro_cdmo"
        "offer_cro_preclinical", "offer_cdmo_gmp", "offer_cro_cdmo", "contract_services" -> "contract_services"
        "tech_transfer_ip", "ip_licensing" -> "ip_licensing"
        "seek_job_internship", "seek_job", "job_mentorship" -> "job_mentorship"
        "mentorship" -> if (persona == OnboardingPersonaOption.ACADEMIA_CAREER) "job_mentorship" else "mentorship_offer"
        "offer_hiring", "hiring" -> "hiring"
        "grants", "rd_grants", "sponsored_research" -> "sponsored_research"
        "rd_collaboration" -> "rd_collaboration"
        "in_licensing" -> "in_licensing"
        "out_licensing" -> "out_licensing"
        "co_development" -> "co_development"
        "pilot_partner" -> "pilot_partner"
        "pilot_deployment" -> "pilot_deployment"
        else -> raw.trim().lowercase()
    }

private fun canonicalizeMicroStageId(raw: String): String =
    when (raw.trim().lowercase()) {
        "discovery", "student_phd", "student_phd_cand" -> "discovery"
        "preclinical_ind", "preclinical", "postdoc_junior" -> "preclinical_ind"
        "phase_1_2", "clinical_early", "senior_pi" -> "phase_1_2"
        "phase_3_gmp", "phase_3_commercial", "clinical_late", "commercial", "gmp" -> "phase_3_gmp"
        else -> ""
    }

private fun canonicalizeMicroTopicId(raw: String): String =
    when (raw.trim().lowercase()) {
        "small_molecules", "small_molecule" -> "small_molecules"
        "biologics_mab_adc", "biologics_adc", "biologics" -> "biologics_mab_adc"
        "cell_gene_therapy", "cell_gene" -> "cell_gene_therapy"
        "rna_mrna_lnp", "rna_lnp", "rna_mrna" -> "rna_mrna_lnp"
        "diagnostics_ai_bio", "diagnostics_ai" -> "diagnostics_ai_bio"
        "gmp_cdmo_analytical", "gmp_cdmo", "gmp_manufacturing" -> "gmp_cdmo_analytical"
        "oncology" -> "oncology"
        "immunology" -> "immunology"
        "cns_neuro", "cns", "neuro" -> "cns_neuro"
        "rare_orphan", "rare" -> "rare_orphan"
        "metabolic_infectious", "metabolic", "infectious" -> "metabolic_infectious"
        "platform_agnostic", "platform" -> "platform_agnostic"
        else -> ""
    }

/**
 * 2-tap interest onboarding rebuilt 1:1 on authentic MSS `tags_selection_view.xml`,
 * `filters_header_item_view.xml`, `tag_selection_item_view.xml`, `MssTopBar`,
 * `MssAnimatedProgressBar`, `Modifier.mssSpringFromRight`, and animated MSS fill chips.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MicroOnboardingScreen(
    initialLanguage: MicroOnboardingLanguage = MicroOnboardingLanguage.RU,
    preselectedPersona: OnboardingPersonaOption? = null,
    preselectedIntents: List<String> = emptyList(),
    preselectedStage: String? = null,
    preselectedTopics: List<String> = emptyList(),
    userDisplayName: String = "",
    onComplete: (MicroOnboardingResult) -> Unit,
    onSkip: () -> Unit,
    onBack: (() -> Unit)? = null,
) {
    var lang by remember(initialLanguage) { mutableStateOf(initialLanguage) }
    var step by remember { mutableIntStateOf(0) }
    var selectedPersona by remember(preselectedPersona) { mutableStateOf(preselectedPersona) }
    var selectedIntents by remember(preselectedPersona, preselectedIntents) {
        val resolved = preselectedPersona?.let { persona ->
            val validIds = intentsForPersona(persona).map { it.id }.toSet()
            val matched = preselectedIntents
                .map { canonicalizeMicroIntentId(it, persona) }
                .filter { it in validIds }
                .distinct()
                .take(MAX_INTENT_CHIPS)
                .toSet()
            matched.ifEmpty { setOf(intentsForPersona(persona).first().id) }
        } ?: emptySet()
        mutableStateOf(resolved)
    }
    var selectedStage by remember(preselectedPersona, preselectedStage) {
        val resolved = preselectedPersona?.let { persona ->
            val validIds = stagesForPersona(persona).map { it.id }.toSet()
            val canonical = preselectedStage?.let(::canonicalizeMicroStageId).orEmpty()
            canonical.takeIf { it in validIds } ?: stagesForPersona(persona).first().id
        }
        mutableStateOf(resolved)
    }
    var selectedTopics by remember(preselectedTopics) {
        val resolved = preselectedTopics
            .map(::canonicalizeMicroTopicId)
            .filter { it in CANONICAL_TOPIC_IDS }
            .distinct()
            .take(MAX_TOPIC_CHIPS)
            .toSet()
        mutableStateOf(resolved)
    }
    var capShakeKey by remember { mutableIntStateOf(0) }
    var contentScrolled by remember { mutableStateOf(false) }

    // P2-29: System Back on step 2 returns cleanly to step 1 instead of dismissing onboarding.
    PlatformBackHandler(enabled = step > 0) {
        step = 0
    }

    val ru = lang == MicroOnboardingLanguage.RU

    val progress = when {
        step == 0 && selectedPersona == null -> 0.25f
        step == 0 -> 0.50f
        selectedTopics.isEmpty() -> 0.75f
        else -> 1.0f
    }

    val canContinue = when (step) {
        0 -> selectedPersona != null
        else -> true
    }

    fun selectPersona(option: OnboardingPersonaOption) {
        if (selectedPersona != option) {
            selectedPersona = option
            selectedIntents = setOf(intentsForPersona(option).first().id)
            selectedStage = stagesForPersona(option).first().id
        }
    }

    fun toggleTopic(topicId: String) {
        if (topicId in selectedTopics) {
            selectedTopics = selectedTopics - topicId
        } else if (selectedTopics.size < MAX_TOPIC_CHIPS) {
            selectedTopics = selectedTopics + topicId
        } else {
            capShakeKey += 1
        }
    }

    fun finishOnboarding() {
        val persona = selectedPersona ?: OnboardingPersonaOption.BIOTECH_STARTUP
        val resolvedIntents = selectedIntents.ifEmpty {
            setOf(intentsForPersona(persona).first().id)
        }
        val resolvedStage = selectedStage ?: stagesForPersona(persona).first().id
        onComplete(
            MicroOnboardingResult(
                personaId = persona.id,
                personaLabel = if (ru) persona.titleRu else persona.titleEn,
                intentIds = resolvedIntents.toList(),
                stageId = resolvedStage,
                topicIds = selectedTopics.toList(),
                skipped = false,
                language = lang,
            ),
        )
    }

    val topBarBackHandler: () -> Unit = {
        if (step > 0) {
            step = 0
        } else {
            onBack?.invoke() ?: onSkip()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(SiriusColors.Background),
    ) {
        // Authentic MSS TopBar (56dp actionBarSize, icon_back_24, 20sp/26sp Medium, scroll shadow, clean «Пропустить»)
        MssTopBar(
            title = if (ru) "Интересы" else "Interests",
            subtitle = if (ru) "Шаг ${step + 1} из 2" else "Step ${step + 1} of 2",
            onBack = topBarBackHandler,
            scrolled = contentScrolled,
            backContentDescription = if (ru) "Назад" else "Back",
            backgroundColor = SiriusColors.Background,
            contentColor = SiriusColors.Ink,
            actions = {
                WireText(
                    text = if (ru) "EN" else "RU",
                    size = 13.sp,
                    lineHeight = 16.sp,
                    weight = FontWeight.Medium,
                    color = SiriusColors.Muted,
                    letterSpacing = 0.sp,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .mssMenuViewPress()
                        .clickable {
                            lang = if (ru) MicroOnboardingLanguage.EN else MicroOnboardingLanguage.RU
                        }
                        .padding(horizontal = 8.dp, vertical = 8.dp),
                )
                Spacer(Modifier.width(2.dp))
                // Exact tags_selection_view.xml #actionView (14sp Medium, 8dp padding, 4dp cornerRadius)
                WireText(
                    text = if (ru) "Пропустить" else "Skip",
                    size = 14.sp,
                    lineHeight = 18.sp,
                    weight = FontWeight.Medium,
                    color = SiriusColors.Accent,
                    letterSpacing = 0.sp,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .mssMenuViewPress()
                        .clickable(onClick = onSkip)
                        .padding(horizontal = 8.dp, vertical = 8.dp),
                )
            },
        )

        // Authentic MssAnimatedProgressBar (300ms FastOutExtraSlowIn + completion sheen pulse)
        MssAnimatedProgressBar(
            progress = progress,
            trackColor = SiriusColors.OutlineVariant,
            fillColor = SiriusColors.Accent,
            modifier = Modifier.padding(
                start = AppSpacing.contentCardMarginH,
                end = AppSpacing.contentCardMarginH,
                top = 2.dp,
                bottom = 8.dp,
            ),
        )

        // Authentic MSS tags_selection_view.xml ContentCard (10dp H margins, 6dp top corners, 1dp elevation)
        Column(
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
                .background(SiriusColors.Surface),
        ) {
            AnimatedContent(
                targetState = step,
                transitionSpec = { mssFadeTransition() },
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                label = "MssOnboardingStepContent",
            ) { currentStep ->
                val scrollState = rememberScrollState()
                LaunchedEffect(scrollState.value > 0) {
                    contentScrolled = scrollState.value > 0
                }

                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(scrollState),
                ) {
                    if (currentStep == 0) {
                        // Tap 1: Role checklist (tag_selection_item_view.xml) + expandable quick focus chips
                        val greeting = userDisplayName.trim().takeIf { it.isNotBlank() }
                        MssFiltersHeader(
                            title = if (ru) "Ваша роль на саммите" else "Your role at the summit",
                            description = if (greeting != null) {
                                if (ru) "$greeting, выберите направление для подбора встреч."
                                else "$greeting, choose your focus for relevant matches."
                            } else {
                                if (ru) "Выберите направление для точного подбора встреч."
                                else "Choose your focus for relevant summit matches."
                            },
                            showTagsGlyph = true,
                        )

                        OnboardingPersonaOption.entries.forEachIndexed { index, option ->
                            MssTagSelectionRow(
                                title = if (ru) option.titleRu else option.titleEn,
                                subtitle = if (ru) option.hintRu else option.hintEn,
                                dotColor = personaTagDotColor(option),
                                selected = selectedPersona == option,
                                showDivider = index < OnboardingPersonaOption.entries.lastIndex,
                                onClick = { selectPersona(option) },
                                modifier = Modifier.mssSpringFromRight(index = index),
                            )
                        }

                        // Optional 1-tap refinement chips revealed smoothly once role is picked
                        val activePersona = selectedPersona
                        MssExpandableCardContent(expanded = activePersona != null) {
                            if (activePersona != null) {
                                val intents = remember(activePersona) { intentsForPersona(activePersona) }
                                val stages = remember(activePersona) { stagesForPersona(activePersona) }
                                val isCareerBranch = activePersona == OnboardingPersonaOption.ACADEMIA_CAREER

                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = 8.dp),
                                ) {
                                    MssDivider()
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 16.dp, vertical = 16.dp),
                                    ) {
                                        WireText(
                                            text = if (ru) "Цель встреч · до $MAX_INTENT_CHIPS" else "Meeting goals · up to $MAX_INTENT_CHIPS",
                                            size = 12.sp,
                                            lineHeight = 16.sp,
                                            weight = FontWeight.Medium,
                                            color = SiriusColors.Muted,
                                            letterSpacing = 0.sp,
                                        )
                                        Spacer(Modifier.height(10.dp))
                                        FlowRow(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            verticalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            intents.forEach { intent ->
                                                val isSelected = intent.id in selectedIntents
                                                MssAnimatedChoiceChip(
                                                    label = if (ru) intent.labelRu else intent.labelEn,
                                                    dotColor = personaTagDotColor(activePersona),
                                                    selected = isSelected,
                                                    onClick = {
                                                        selectedIntents = if (isSelected) {
                                                            if (selectedIntents.size > 1) selectedIntents - intent.id else selectedIntents
                                                        } else if (selectedIntents.size < MAX_INTENT_CHIPS) {
                                                            selectedIntents + intent.id
                                                        } else {
                                                            selectedIntents.drop(1).toSet() + intent.id
                                                        }
                                                    },
                                                )
                                            }
                                        }

                                        Spacer(Modifier.height(16.dp))

                                        WireText(
                                            text = if (isCareerBranch) {
                                                if (ru) "Этап карьеры" else "Career stage"
                                            } else {
                                                if (ru) "Этап проектов" else "Project stage"
                                            },
                                            size = 12.sp,
                                            lineHeight = 16.sp,
                                            weight = FontWeight.Medium,
                                            color = SiriusColors.Muted,
                                            letterSpacing = 0.sp,
                                        )
                                        Spacer(Modifier.height(10.dp))
                                        FlowRow(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            verticalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            stages.forEach { st ->
                                                MssAnimatedChoiceChip(
                                                    label = if (ru) st.labelRu else st.labelEn,
                                                    dotColor = null,
                                                    selected = selectedStage == st.id,
                                                    onClick = { selectedStage = st.id },
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    } else {
                        // Tap 2: Authentic MSS tags_selection_view + animated chips + tag_selection_item_view rows
                        val count = selectedTopics.size
                        val atCap = count >= MAX_TOPIC_CHIPS

                        MssFiltersHeader(
                            title = if (ru) "Выберите темы" else "Pick some topics",
                            description = if (ru) {
                                "Выберите до $MAX_TOPIC_CHIPS направлений — их можно изменить позже в профиле."
                            } else {
                                "Choose up to $MAX_TOPIC_CHIPS topics — you can update them later in your profile."
                            },
                            showTagsGlyph = true,
                        )

                        // Section 1: Technologies & platforms as MSS animated fill chips
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 16.dp, end = 16.dp, bottom = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            WireText(
                                text = if (ru) "Технологии и платформы" else "Technologies & platforms",
                                size = 12.sp,
                                lineHeight = 16.sp,
                                weight = FontWeight.Medium,
                                color = SiriusColors.Muted,
                                letterSpacing = 0.sp,
                                modifier = Modifier.weight(1f),
                            )
                            MssShakeContainer(triggerKey = capShakeKey) {
                                val badgeBg by animateColorAsState(
                                    targetValue = if (atCap) SiriusColors.Accent else SiriusColors.SecondaryContainer,
                                    animationSpec = tween(MssMotion.ShortAnimMs, easing = MssMotion.Standard),
                                    label = "MssTopicCapBadgeBg",
                                )
                                val badgeFg by animateColorAsState(
                                    targetValue = if (atCap) Color.White else SiriusColors.OnSecondaryContainer,
                                    animationSpec = tween(MssMotion.ShortAnimMs, easing = MssMotion.Standard),
                                    label = "MssTopicCapBadgeFg",
                                )
                                Box(
                                    modifier = Modifier
                                        .clip(MssShapes.Badge)
                                        .background(badgeBg)
                                        .padding(horizontal = 8.dp, vertical = 4.dp),
                                ) {
                                    WireText(
                                        text = "$count / $MAX_TOPIC_CHIPS",
                                        size = 12.sp,
                                        lineHeight = 16.sp,
                                        weight = FontWeight.Medium,
                                        color = badgeFg,
                                        letterSpacing = 0.sp,
                                        maxLines = 1,
                                        softWrap = false,
                                    )
                                }
                            }
                        }

                        FlowRow(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 16.dp, end = 16.dp, bottom = 18.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            MODALITY_OPTIONS.forEachIndexed { index, chip ->
                                val isSelected = chip.id in selectedTopics
                                val locked = !isSelected && atCap
                                MssAnimatedChoiceChip(
                                    label = if (ru) chip.labelRu else chip.labelEn,
                                    dotColor = topicTagDotColor(chip.id),
                                    selected = isSelected,
                                    locked = locked,
                                    onClick = { toggleTopic(chip.id) },
                                    modifier = Modifier.mssSpringFromRight(index = index),
                                )
                            }
                        }

                        MssDivider()

                        // Section 2: Therapeutic areas as authentic tag_selection_item_view.xml checklist rows
                        WireText(
                            text = if (ru) "Области медицины" else "Therapeutic areas",
                            size = 12.sp,
                            lineHeight = 16.sp,
                            weight = FontWeight.Medium,
                            color = SiriusColors.Muted,
                            letterSpacing = 0.sp,
                            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp),
                        )

                        THERAPEUTIC_AREA_OPTIONS.forEachIndexed { index, topic ->
                            val isSelected = topic.id in selectedTopics
                            val locked = !isSelected && atCap
                            MssTagSelectionRow(
                                title = if (ru) topic.labelRu else topic.labelEn,
                                dotColor = topicTagDotColor(topic.id),
                                selected = isSelected,
                                locked = locked,
                                showDivider = index < THERAPEUTIC_AREA_OPTIONS.lastIndex,
                                onClick = { toggleTopic(topic.id) },
                                modifier = Modifier.mssSpringFromRight(index = index + 4),
                            )
                        }
                    }

                    Spacer(Modifier.height(16.dp))
                }
            }

            // Authentic tags_selection_view.xml bottom MaterialDivider + confirmButton
            MssDivider()
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 10.dp, vertical = 6.dp),
            ) {
                val buttonText = when {
                    step == 0 -> if (ru) "Далее" else "Next"
                    selectedTopics.isNotEmpty() -> {
                        val n = selectedTopics.size
                        if (ru) "Применить выбор ($n)" else "Apply ($n)"
                    }
                    else -> if (ru) "Применить выбор" else "Apply"
                }
                MssTagsConfirmButton(
                    text = buttonText,
                    enabled = canContinue,
                    onClick = {
                        if (step == 0) {
                            step = 1
                        } else {
                            finishOnboarding()
                        }
                    },
                )
            }
        }
    }
}

/**
 * Exact `res/layout/tag_selection_item_view.xml` (`com.eventicious.ui.schedule.tags.h`):
 * - `12dp` circular color dot (`@+id/colorView`, `marginStart = 14dp`)
 * - `16sp` Regular `colorOnSurface` title (`@+id/nameView`, `marginHorizontal = 16dp`, `marginVertical = 14dp`)
 * - Animated trailing `24dp` `icon_check_24` tinted `colorPrimary` (`#356AFF`, `marginHorizontal = 16dp`)
 * - Inset `1dp` `MaterialDivider` (`startIndent = 42dp` = `14dp + 12dp + 16dp`)
 */
@Composable
private fun MssTagSelectionRow(
    title: String,
    dotColor: Color,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    locked: Boolean = false,
    showDivider: Boolean = true,
) {
    val rowBg by animateColorAsState(
        targetValue = if (selected) SiriusColors.AccentSoft.copy(alpha = 0.55f) else Color.Transparent,
        animationSpec = tween(MssMotion.ShortAnimMs, easing = MssMotion.Standard),
        label = "MssTagRowBg",
    )
    val contentAlpha by animateFloatAsState(
        targetValue = if (locked) MssMotion.DisabledAlpha else 1f,
        animationSpec = tween(MssMotion.ShortAnimMs, easing = MssMotion.Standard),
        label = "MssTagRowAlpha",
    )

    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 48.dp)
                .background(rowBg)
                .mssMenuViewPress(enabled = !locked || selected)
                .clickable(onClick = onClick)
                .alpha(contentAlpha)
                .padding(start = 14.dp, end = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // @+id/colorView (12dp x 12dp @drawable/circle)
            Box(
                modifier = Modifier
                    .size(12.dp)
                    .clip(CircleShape)
                    .background(dotColor),
            )
            // @+id/nameView (16sp Regular, 16dp H / 14dp V margins, letterSpacing = 0sp)
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 16.dp, vertical = 14.dp),
            ) {
                WireText(
                    text = title,
                    size = 16.sp,
                    lineHeight = 20.sp,
                    weight = if (selected) FontWeight.Medium else FontWeight.Normal,
                    color = SiriusColors.Ink,
                    letterSpacing = 0.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!subtitle.isNullOrBlank()) {
                    Spacer(Modifier.height(2.dp))
                    WireText(
                        text = subtitle,
                        size = 13.sp,
                        lineHeight = 17.sp,
                        weight = FontWeight.Normal,
                        color = SiriusColors.Muted,
                        letterSpacing = 0.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            // @+id/selectedView (24dp icon_check_24 tinted colorPrimary #356AFF)
            Box(
                modifier = Modifier.size(24.dp),
                contentAlignment = Alignment.Center,
            ) {
                androidx.compose.animation.AnimatedVisibility(
                    visible = selected,
                    enter = fadeIn(tween(180, easing = MssMotion.Standard)) +
                        scaleIn(tween(200, easing = MssMotion.FastOutExtraSlowIn), initialScale = 0.65f),
                    exit = fadeOut(tween(140, easing = MssMotion.Standard)) +
                        scaleOut(tween(140, easing = MssMotion.Standard), targetScale = 0.65f),
                ) {
                    Icon(
                        imageVector = WireIcons.Check,
                        contentDescription = null,
                        tint = SiriusColors.Accent,
                        modifier = Modifier.size(24.dp),
                    )
                }
            }
        }
        if (showDivider) {
            // Inset divider aligned exactly to @+id/nameView (14dp + 12dp + 16dp = 42dp)
            MssDivider(startIndent = 42.dp)
        }
    }
}

/**
 * MSS filter/topic chip (`MssShapes.FilterChip` 20dp radius) with smooth animated fill,
 * border, label tint, morphing leading dot -> checkmark, and crisp selection scale pop.
 */
@Composable
private fun MssAnimatedChoiceChip(
    label: String,
    dotColor: Color?,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    locked: Boolean = false,
) {
    val shape = MssShapes.FilterChip
    val containerColor by animateColorAsState(
        targetValue = if (selected) SiriusColors.Accent else SiriusColors.SurfaceContainer,
        animationSpec = tween(MssMotion.ShortAnimMs, easing = MssMotion.Standard),
        label = "MssChoiceChipFill",
    )
    val contentColor by animateColorAsState(
        targetValue = if (selected) Color.White else SiriusColors.Ink,
        animationSpec = tween(MssMotion.ShortAnimMs, easing = MssMotion.Standard),
        label = "MssChoiceChipText",
    )
    val borderColor by animateColorAsState(
        targetValue = if (selected) SiriusColors.Accent else SiriusColors.OutlineVariant,
        animationSpec = tween(MssMotion.ShortAnimMs, easing = MssMotion.Standard),
        label = "MssChoiceChipBorder",
    )
    val chipAlpha by animateFloatAsState(
        targetValue = if (locked) MssMotion.DisabledAlpha else 1f,
        animationSpec = tween(MssMotion.ShortAnimMs, easing = MssMotion.Standard),
        label = "MssChoiceChipAlpha",
    )

    val popScale = remember { Animatable(1f) }
    var initialized by remember { mutableStateOf(false) }
    LaunchedEffect(selected) {
        if (!initialized) {
            initialized = true
            return@LaunchedEffect
        }
        if (selected) {
            popScale.animateTo(
                targetValue = 1f,
                animationSpec = keyframes {
                    durationMillis = 220
                    0.94f at 45 using MssMotion.Accelerate
                    1.03f at 135 using MssMotion.Decelerate
                    1.0f at 220 using MssMotion.Standard
                },
            )
        }
    }

    Row(
        modifier = modifier
            .graphicsLayer {
                scaleX = popScale.value
                scaleY = popScale.value
            }
            .alpha(chipAlpha)
            .defaultMinSize(minHeight = 36.dp)
            .clip(shape)
            .background(containerColor)
            .border(1.dp, borderColor, shape)
            .mssMenuViewPress(enabled = !locked || selected)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        if (dotColor != null) {
            AnimatedContent(
                targetState = selected,
                transitionSpec = {
                    (fadeIn(tween(160)) + scaleIn(tween(180), initialScale = 0.6f)) togetherWith
                        (fadeOut(tween(120)) + scaleOut(tween(120), targetScale = 0.6f))
                },
                label = "MssChipLeadingGlyph",
            ) { isChecked ->
                if (isChecked) {
                    Icon(
                        imageVector = WireIcons.CheckSingle,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(15.dp),
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(dotColor),
                    )
                }
            }
            Spacer(Modifier.width(7.dp))
        } else {
            AnimatedVisibility(
                visible = selected,
                enter = fadeIn(tween(160, easing = MssMotion.Standard)) +
                    expandHorizontally(tween(180, easing = MssMotion.FastOutExtraSlowIn)),
                exit = fadeOut(tween(120, easing = MssMotion.Standard)) +
                    shrinkHorizontally(tween(140, easing = MssMotion.Standard)),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = WireIcons.CheckSingle,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(15.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                }
            }
        }
        WireText(
            text = label,
            size = 14.sp,
            lineHeight = 18.sp,
            weight = FontWeight.Medium,
            color = contentColor,
            letterSpacing = 0.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            softWrap = false,
        )
    }
}

/**
 * Exact `tags_selection_view.xml` `#confirmButton` (`Widget.Eventicious.Button`):
 * `minHeight = 52dp`, `cornerRadius = 12dp` (`MssShapes.Control`), `14sp/20sp Medium`,
 * `0sp` letterSpacing, smooth animated enabled/disabled fill, `mssMenuViewPress()`.
 */
@Composable
private fun MssTagsConfirmButton(
    text: String,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = MssShapes.Control
    val containerColor by animateColorAsState(
        targetValue = if (enabled) SiriusColors.Dark else SiriusColors.Ink.copy(alpha = 0.12f),
        animationSpec = tween(MssMotion.ShortAnimMs, easing = MssMotion.Standard),
        label = "MssConfirmBtnBg",
    )
    val contentColor by animateColorAsState(
        targetValue = if (enabled) Color.White else SiriusColors.Ink.copy(alpha = MssMotion.DisabledAlpha),
        animationSpec = tween(MssMotion.ShortAnimMs, easing = MssMotion.Standard),
        label = "MssConfirmBtnFg",
    )

    Box(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 52.dp)
            .clip(shape)
            .background(containerColor)
            .mssMenuViewPress(enabled = enabled)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 24.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        AnimatedContent(
            targetState = text,
            transitionSpec = {
                fadeIn(tween(160, easing = MssMotion.Standard)) togetherWith
                    fadeOut(tween(120, easing = MssMotion.Standard))
            },
            label = "MssConfirmBtnLabel",
        ) { label ->
            WireText(
                text = label,
                size = 14.sp,
                lineHeight = 20.sp,
                weight = FontWeight.Medium,
                color = contentColor,
                letterSpacing = 0.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

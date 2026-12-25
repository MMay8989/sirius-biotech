package ru.siriusbiotech.app.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.siriusbiotech.app.design.BrandWordmark
import ru.siriusbiotech.app.design.SiriusButton
import ru.siriusbiotech.app.design.SiriusButtonKind
import ru.siriusbiotech.app.design.SiriusColors
import ru.siriusbiotech.app.design.SiriusShape
import ru.siriusbiotech.app.design.Tag
import ru.siriusbiotech.app.design.WireIcons
import ru.siriusbiotech.app.design.WireText
import kotlin.math.roundToInt

// ---------------------------------------------------------------------------
// Self-contained Models for <=15s Zero-Text 4-Step Chip Micro-Onboarding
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
        titleRu = "Pharma BD",
        titleEn = "Pharma BD",
        hintRu = "Скаутинг, лицензирование, R&D-партнёрства",
        hintEn = "Scouting, in-licensing, R&D partnering",
    ),
    BIOTECH_STARTUP(
        id = "biotech_startup",
        titleRu = "Биотех-стартап",
        titleEn = "Biotech Startup",
        hintRu = "Разработка актива, фандрайзинг, пилоты",
        hintEn = "Asset R&D, fundraising, pharma pilots",
    ),
    INVESTOR_VC(
        id = "investor_vc",
        titleRu = "Инвестор / VC",
        titleEn = "Investor / VC",
        hintRu = "Венчурный капитал, CVC, гранты и синдикаты",
        hintEn = "Venture capital, CVC, grants & syndicates",
    ),
    ACADEMIA_CAREER(
        id = "academia_career",
        titleRu = "Академия / Карьера",
        titleEn = "Academia / Career",
        hintRu = "Учёные, лаборатории, TTO, постдоки и студенты",
        hintEn = "Scientists, labs, TTO, postdocs & students",
    ),
    CRO_CDMO(
        id = "cro_cdmo",
        titleRu = "CRO / CDMO",
        titleEn = "CRO / CDMO",
        hintRu = "Доклиника, КИ, контрактное GMP-производство",
        hintEn = "Preclinical, clinical CRO, GMP manufacturing",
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

private fun intentsForPersona(persona: OnboardingPersonaOption): List<OnboardingChipOption> = when (persona) {
    OnboardingPersonaOption.PHARMA_BD -> listOf(
        OnboardingChipOption("in_licensing", "In-licensing / Покупка актива", "In-licensing / Asset acquisition", "Готовые молекулы и платформы", "Assets & platforms"),
        OnboardingChipOption("co_development", "Со-разработка (Co-dev)", "Co-development", "Совместные R&D-программы и пилоты", "Joint R&D & pilots"),
        OnboardingChipOption("seek_cro_cdmo", "Поиск CRO / CDMO", "Find CRO / CDMO", "Доклиника, КИ, масштабирование", "Preclinical, trials, GMP"),
        OnboardingChipOption("hiring", "Технологии и таланты", "Tech & talent scouting", "Поиск R&D-специалистов и команд", "R&D experts & teams"),
    )
    OnboardingPersonaOption.BIOTECH_STARTUP -> listOf(
        OnboardingChipOption("out_licensing", "Out-licensing / Фарм-партнёр", "Out-licensing / Pharma partner", "Лицензирование и пилоты с фармой", "Licensing & pharma pilots"),
        OnboardingChipOption("seek_investment", "Привлечение инвестиций", "Fundraising", "Встречи с VC, CVC и фондами", "VC, CVC & funds"),
        OnboardingChipOption("seek_cro_cdmo", "Поиск CRO / CDMO", "Find CRO / CDMO", "GLP-доклиника, синтез, GMP", "GLP, synthesis, GMP"),
        OnboardingChipOption("hiring", "Найм R&D-команды", "R&D hiring", "Поиск исследователей и лидов", "Scientists & R&D leads"),
    )
    OnboardingPersonaOption.INVESTOR_VC -> listOf(
        OnboardingChipOption("provide_investment_early", "Deal flow (Seed – Series A)", "Deal flow (Seed – Series A)", "Ранние биотех-стартапы и спинауты", "Early startups & spinouts"),
        OnboardingChipOption("provide_investment_late", "Series B+ / Поздние стадии", "Series B+ / Late stage", "Клинические и коммерческие активы", "Clinical & commercial assets"),
        OnboardingChipOption("co_development", "Со-инвестиции и синдикаты", "Co-investment & syndicates", "Партнёрство с фондами и фармой", "Syndicates & corporate VCs"),
        OnboardingChipOption("tech_transfer_ip", "Трансфер технологий / IP", "Tech transfer / IP", "Университетские проекты и патенты", "University spinouts & IP"),
    )
    OnboardingPersonaOption.ACADEMIA_CAREER -> listOf(
        OnboardingChipOption("tech_transfer_ip", "Лицензирование IP / Спинаут", "IP licensing / Spinout", "Коммерциализация разработок и TTO", "Commercialization & TTO"),
        OnboardingChipOption("co_development", "Гранты и заказное R&D", "Grants & sponsored R&D", "Индустриальные партнёры для лабораторий", "Industry lab collaborations"),
        OnboardingChipOption("seek_job_internship", "Работа / Постдок / Стажировка", "Job / Postdoc / Internship", "Карьера в фарме и биотехе", "Pharma & biotech careers"),
        OnboardingChipOption("mentorship", "Наставничество (Менторство)", "Mentorship", "Экспертный разбор и соруководство", "Expert advice & mentoring"),
    )
    OnboardingPersonaOption.CRO_CDMO -> listOf(
        OnboardingChipOption("offer_cro_preclinical", "Предлагаю доклинику / CRO", "Offer Preclinical / CRO", "DMPK, токсикология, биоаналитика, КИ", "DMPK, tox, bioanalytics, trials"),
        OnboardingChipOption("offer_cdmo_gmp", "Предлагаю GMP / CDMO", "Offer GMP / CDMO", "Масштабирование, API, розлив, QC", "Scale-up, API, fill-finish, QC"),
        OnboardingChipOption("offer_cro_cdmo", "Ищу заказчиков-спонсоров", "Find biotech/pharma sponsors", "Биотех-проекты и фарм-компании", "Biotech & pharma sponsors"),
        OnboardingChipOption("co_development", "R&D-пилоты и технологии", "R&D pilots & tech", "Совместная валидация платформ", "Joint platform validation"),
    )
}

private fun stagesForPersona(persona: OnboardingPersonaOption): List<OnboardingChipOption> =
    if (persona == OnboardingPersonaOption.ACADEMIA_CAREER) {
        listOf(
            OnboardingChipOption("student_phd", "Студент / Магистрант", "Student / MSc", "Ищу стажировку, диплом или первый проект", "Internship, thesis or first role"),
            OnboardingChipOption("student_phd_cand", "Аспирант (PhD)", "PhD Candidate", "Диссертация, гранты, индустриальный трек", "Thesis, grants, industry track"),
            OnboardingChipOption("postdoc_junior", "Постдок / Младший научный", "Postdoc / Junior Scientist", "R&D-позиции, коллаборации, менторство", "R&D roles, collaborations"),
            OnboardingChipOption("senior_pi", "Ведущий учёный / PI / TTO", "Senior Scientist / PI / TTO", "Руководитель группы, трансфер IP и спинауты", "Lab head, IP transfer & spinouts"),
        )
    } else {
        listOf(
            OnboardingChipOption("discovery", "Discovery / Target ID", "Discovery / Target ID", "Поиск мишеней, хиты, ранняя наука", "Target ID, hits, early research"),
            OnboardingChipOption("preclinical", "Доклиника / IND-enabling", "Preclinical / IND-enabling", "In vivo, DMPK, подготовка к КИ", "In vivo, DMPK, IND package"),
            OnboardingChipOption("phase_1_2", "КИ Phase I–II", "Clinical Phase I–II", "Клинический PoC, безопасность и эффективность", "Clinical PoC, safety & efficacy"),
            OnboardingChipOption("phase_3_commercial", "КИ Phase III+ / Коммерция / GMP", "Phase III+ / Commercial / GMP", "Регистрация, масштабирование, выпуск", "Registration, scale-up, launch"),
        )
    }

private val MODALITY_OPTIONS = listOf(
    OnboardingChipOption("small_molecules", "Малые молекулы", "Small Molecules"),
    OnboardingChipOption("biologics_adc", "Биопрепараты (mAbs / ADC)", "Biologics (mAbs / ADC)"),
    OnboardingChipOption("cell_gene", "Клеточная и генная терапия", "Cell & Gene Therapy"),
    OnboardingChipOption("rna_lnp", "РНК / мРНК и LNP", "RNA / mRNA & LNP"),
    OnboardingChipOption("diagnostics_ai", "Диагностика / AI-Bio", "Diagnostics / AI-Bio"),
    OnboardingChipOption("gmp_cdmo", "GMP / Производство", "GMP / Manufacturing"),
)

private val THERAPEUTIC_AREA_OPTIONS = listOf(
    OnboardingChipOption("oncology", "Онкология", "Oncology"),
    OnboardingChipOption("immunology", "Иммунология / I&I", "Immunology / I&I"),
    OnboardingChipOption("cns_neuro", "ЦНС / Нейро", "CNS / Neuro"),
    OnboardingChipOption("rare_orphan", "Орфанные / Редкие", "Rare / Orphan"),
    OnboardingChipOption("metabolic_infectious", "Метаболика / Инфекции", "Metabolic / Infectious"),
    OnboardingChipOption("platform_agnostic", "Платформенный фокус", "Platform-agnostic"),
)

/**
 * 4-step <=15s Zero-Text Chip Micro-Onboarding Wizard (RU/EN ready).
 *
 * Key UX guarantees:
 * - Endowed Progress Bar starts at 35% (pre-filled from registration/PIN).
 * - Strictly 4–7 crisp tappable chips per step, zero text inputs.
 * - Dynamic branching on Step 2 (Directional Intent) and Step 3 (R&D Stage vs Career Seniority).
 * - Step 4 multi-select capped strictly at 5 chips with live counter (`3/5`).
 * - Prominent `Пропустить (автоподбор)` button on every step (never wipes profile).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MicroOnboardingScreen(
    initialLanguage: MicroOnboardingLanguage = MicroOnboardingLanguage.RU,
    preselectedPersona: OnboardingPersonaOption? = null,
    userDisplayName: String = "",
    onComplete: (MicroOnboardingResult) -> Unit,
    onSkip: () -> Unit,
    onBack: (() -> Unit)? = null,
) {
    var lang by remember(initialLanguage) { mutableStateOf(initialLanguage) }
    var step by remember { mutableIntStateOf(0) } // 0..3
    var selectedPersona by remember(preselectedPersona) { mutableStateOf(preselectedPersona) }
    var selectedIntents by remember { mutableStateOf(setOf<String>()) }
    var selectedStage by remember { mutableStateOf<String?>(null) }
    var selectedTopics by remember { mutableStateOf(setOf<String>()) }

    val ru = lang == MicroOnboardingLanguage.RU

    // Endowed Progress starts at 35% on Step 1 and advances smoothly to 100%
    val targetProgress = when (step) {
        0 -> if (selectedPersona != null) 0.45f else 0.35f
        1 -> if (selectedIntents.isNotEmpty()) 0.65f else 0.55f
        2 -> if (selectedStage != null) 0.85f else 0.78f
        else -> if (selectedTopics.isNotEmpty()) 1.00f else 0.92f
    }
    val animatedProgress by animateFloatAsState(
        targetValue = targetProgress,
        animationSpec = tween(durationMillis = 320, easing = FastOutSlowInEasing),
        label = "endowedProgress",
    )
    val progressPercent = (animatedProgress * 100f).roundToInt().coerceIn(35, 100)

    val canContinue = when (step) {
        0 -> selectedPersona != null
        1 -> selectedIntents.isNotEmpty()
        2 -> selectedStage != null
        else -> true // Step 4 allows finishing with 0..5 topics (no blocking wall)
    }

    fun finishWizard() {
        val persona = selectedPersona ?: OnboardingPersonaOption.BIOTECH_STARTUP
        onComplete(
            MicroOnboardingResult(
                personaId = persona.id,
                personaLabel = if (ru) persona.titleRu else persona.titleEn,
                intentIds = selectedIntents.toList(),
                stageId = selectedStage.orEmpty(),
                topicIds = selectedTopics.toList(),
                skipped = false,
                language = lang,
            ),
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(SiriusColors.Background)
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        // Top header: Brand + RU/EN pill + Prominent Skip button
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 17.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (step > 0 || onBack != null) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(SiriusShape)
                        .background(SiriusColors.Surface)
                        .border(1.5.dp, SiriusColors.Line, SiriusShape)
                        .clickable {
                            if (step > 0) step -= 1 else onBack?.invoke()
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    WireText("←", size = 19.sp, lineHeight = 20.sp, color = SiriusColors.Ink, softWrap = false)
                }
                Spacer(Modifier.width(10.dp))
            } else {
                BrandWordmark(compact = true)
            }

            Spacer(Modifier.weight(1f))

            // Compact RU / EN language switcher
            Row(
                modifier = Modifier
                    .clip(SiriusShape)
                    .background(SiriusColors.SoftBg)
                    .border(1.dp, SiriusColors.Line, SiriusShape)
                    .padding(2.dp),
            ) {
                LanguageMiniPill(
                    label = "RU",
                    active = ru,
                    onClick = { lang = MicroOnboardingLanguage.RU },
                )
                LanguageMiniPill(
                    label = "EN",
                    active = !ru,
                    onClick = { lang = MicroOnboardingLanguage.EN },
                )
            }

            Spacer(Modifier.width(8.dp))

            // Prominent "Пропустить (автоподбор)" action
            Box(
                modifier = Modifier
                    .clip(SiriusShape)
                    .background(SiriusColors.TealTint)
                    .border(1.dp, SiriusColors.TealTintStrong, SiriusShape)
                    .clickable(onClick = onSkip)
                    .padding(horizontal = 10.dp, vertical = 7.dp),
            ) {
                WireText(
                    text = if (ru) "Пропустить (автоподбор)" else "Skip (auto-match)",
                    size = 11.5.sp,
                    lineHeight = 14.sp,
                    weight = FontWeight.Bold,
                    color = SiriusColors.TealDeep,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }

        // Endowed Progress Bar (starts at 35%)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 17.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                WireText(
                    text = if (ru) "Шаг ${step + 1} из 4 · Настройка рекомендаций" else "Step ${step + 1} of 4 · Smart Matching",
                    size = 12.sp,
                    lineHeight = 15.sp,
                    weight = FontWeight.SemiBold,
                    color = SiriusColors.Muted,
                    modifier = Modifier.weight(1f),
                )
                Tag(
                    text = "$progressPercent%",
                    background = SiriusColors.TealTint,
                    color = SiriusColors.TealDeep,
                )
            }
            Spacer(Modifier.height(7.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .clip(SiriusShape)
                    .background(SiriusColors.SoftBg),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(animatedProgress.coerceIn(0.35f, 1f))
                        .fillMaxHeight()
                        .clip(SiriusShape)
                        .background(SiriusColors.HeroGradient),
                )
            }
            Spacer(Modifier.height(5.dp))
            WireText(
                text = if (ru) {
                    val greet = userDisplayName.trim().takeIf { it.isNotEmpty() }?.let { "$it, профиль" } ?: "Профиль"
                    "$greet уже готов на 35% из регистрации — осталось до 15 секунд"
                } else {
                    val greet = userDisplayName.trim().takeIf { it.isNotEmpty() }?.let { "$it, your profile" } ?: "Your profile"
                    "$greet is already 35% ready from registration — takes <=15 sec"
                },
                size = 11.5.sp,
                lineHeight = 15.sp,
                color = SiriusColors.TealDark,
            )
        }

        Spacer(Modifier.height(14.dp))

        // Step content
        AnimatedContent(
            targetState = step,
            transitionSpec = {
                fadeIn(animationSpec = tween(220)) togetherWith fadeOut(animationSpec = tween(160))
            },
            modifier = Modifier.weight(1f),
            label = "microOnboardingStep",
        ) { currentStep ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 17.dp),
            ) {
                when (currentStep) {
                    0 -> {
                        StepHeading(
                            title = if (ru) "Кто вы на саммите?" else "What is your role at the summit?",
                            subtitle = if (ru) "Выберите 1 роль — это отсечёт нерелевантные встречи и подстроит шаги ниже." else "Pick 1 persona to unlock tailored partnering matches.",
                        )
                        Spacer(Modifier.height(14.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                            OnboardingPersonaOption.entries.forEach { option ->
                                val isSelected = selectedPersona == option
                                OnboardingOptionCard(
                                    title = if (ru) option.titleRu else option.titleEn,
                                    subtitle = if (ru) option.hintRu else option.hintEn,
                                    selected = isSelected,
                                    onClick = {
                                        if (selectedPersona != option) {
                                            selectedPersona = option
                                            // Reset branched selections when persona changes
                                            selectedIntents = emptySet()
                                            selectedStage = null
                                        }
                                    },
                                )
                            }
                        }
                    }

                    1 -> {
                        val persona = selectedPersona ?: OnboardingPersonaOption.BIOTECH_STARTUP
                        val intents = remember(persona) { intentsForPersona(persona) }
                        StepHeading(
                            title = if (ru) "Главная цель встреч?" else "What is your primary goal?",
                            subtitle = if (ru) {
                                "Ветка для «${persona.titleRu}» · можно выбрать 1–2 направления."
                            } else {
                                "Tailored for ${persona.titleEn} · select 1–2 intents."
                            },
                        )
                        Spacer(Modifier.height(14.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                            intents.forEach { intent ->
                                val isSelected = intent.id in selectedIntents
                                OnboardingOptionCard(
                                    title = if (ru) intent.labelRu else intent.labelEn,
                                    subtitle = if (ru) intent.hintRu else intent.hintEn,
                                    selected = isSelected,
                                    onClick = {
                                        selectedIntents = if (isSelected) {
                                            selectedIntents - intent.id
                                        } else if (selectedIntents.size < 2) {
                                            selectedIntents + intent.id
                                        } else {
                                            // Replace oldest when picking a 3rd to stay crisp
                                            selectedIntents.drop(1).toSet() + intent.id
                                        }
                                    },
                                )
                            }
                        }
                    }

                    2 -> {
                        val persona = selectedPersona ?: OnboardingPersonaOption.BIOTECH_STARTUP
                        val isCareerBranch = persona == OnboardingPersonaOption.ACADEMIA_CAREER
                        val stages = remember(persona) { stagesForPersona(persona) }
                        StepHeading(
                            title = if (isCareerBranch) {
                                if (ru) "Ваш академический / карьерный уровень?" else "Your career / academic level?"
                            } else {
                                if (ru) "Целевая стадия разработки?" else "Target development stage?"
                            },
                            subtitle = if (isCareerBranch) {
                                if (ru) "Подберём подходящие лаборатории, стажировки или TTO-контакты." else "Matches you with labs, internships, or TTO leads."
                            } else {
                                if (ru) "Stage-Gate фильтр: показываем только совместимые по стадии активы и партнёров." else "Stage-Gate filter: only stage-compatible assets & partners."
                            },
                        )
                        Spacer(Modifier.height(14.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                            stages.forEach { st ->
                                OnboardingOptionCard(
                                    title = if (ru) st.labelRu else st.labelEn,
                                    subtitle = if (ru) st.hintRu else st.hintEn,
                                    selected = selectedStage == st.id,
                                    onClick = { selectedStage = st.id },
                                )
                            }
                        }
                    }

                    else -> {
                        val count = selectedTopics.size
                        val atCap = count >= MAX_TOPIC_CHIPS
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.Top,
                        ) {
                            Column(Modifier.weight(1f)) {
                                StepHeading(
                                    title = if (ru) "Модальность и терапия" else "Modality & Therapeutic Area",
                                    subtitle = if (ru) {
                                        "Выберите до 5 тем — точный фокус без информационного шума."
                                    } else {
                                        "Pick up to 5 topics for focused, high-precision matches."
                                    },
                                )
                            }
                            Spacer(Modifier.width(10.dp))
                            // Live counter strictly capped at 5 (e.g., 3/5)
                            Box(
                                modifier = Modifier
                                    .clip(SiriusShape)
                                    .background(if (atCap) SiriusColors.Dark else SiriusColors.TealTint)
                                    .border(1.5.dp, if (atCap) SiriusColors.Dark else SiriusColors.Teal, SiriusShape)
                                    .padding(horizontal = 12.dp, vertical = 7.dp),
                            ) {
                                WireText(
                                    text = "$count/$MAX_TOPIC_CHIPS",
                                    size = 13.5.sp,
                                    lineHeight = 16.sp,
                                    weight = FontWeight.ExtraBold,
                                    color = if (atCap) Color.White else SiriusColors.TealDeep,
                                    softWrap = false,
                                )
                            }
                        }

                        Spacer(Modifier.height(14.dp))
                        WireText(
                            text = if (ru) "Модальность и платформа" else "Modality & Platform",
                            size = 12.5.sp,
                            lineHeight = 16.sp,
                            weight = FontWeight.Bold,
                            color = SiriusColors.Muted,
                        )
                        Spacer(Modifier.height(8.dp))
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            MODALITY_OPTIONS.forEach { chip ->
                                val isSelected = chip.id in selectedTopics
                                val locked = !isSelected && atCap
                                CappedTopicChip(
                                    label = if (ru) chip.labelRu else chip.labelEn,
                                    selected = isSelected,
                                    locked = locked,
                                    onClick = {
                                        selectedTopics = if (isSelected) {
                                            selectedTopics - chip.id
                                        } else if (selectedTopics.size < MAX_TOPIC_CHIPS) {
                                            selectedTopics + chip.id
                                        } else {
                                            selectedTopics
                                        }
                                    },
                                )
                            }
                        }

                        Spacer(Modifier.height(16.dp))
                        WireText(
                            text = if (ru) "Терапевтическая область" else "Macro Therapeutic Area",
                            size = 12.5.sp,
                            lineHeight = 16.sp,
                            weight = FontWeight.Bold,
                            color = SiriusColors.Muted,
                        )
                        Spacer(Modifier.height(8.dp))
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            THERAPEUTIC_AREA_OPTIONS.forEach { chip ->
                                val isSelected = chip.id in selectedTopics
                                val locked = !isSelected && atCap
                                CappedTopicChip(
                                    label = if (ru) chip.labelRu else chip.labelEn,
                                    selected = isSelected,
                                    locked = locked,
                                    onClick = {
                                        selectedTopics = if (isSelected) {
                                            selectedTopics - chip.id
                                        } else if (selectedTopics.size < MAX_TOPIC_CHIPS) {
                                            selectedTopics + chip.id
                                        } else {
                                            selectedTopics
                                        }
                                    },
                                )
                            }
                        }

                        Spacer(Modifier.height(14.dp))
                        // Instant feedback preview card
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(SiriusShape)
                                .background(SiriusColors.OkBg)
                                .padding(horizontal = 13.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = WireIcons.Check,
                                contentDescription = null,
                                tint = SiriusColors.OkInk,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(9.dp))
                            val estSessions = 10 + count * 3
                            val estContacts = 5 + count * 2
                            WireText(
                                text = if (ru) {
                                    if (atCap) "Выбрано 5/5 (максимум) · подобрано ~$estSessions сессий и $estContacts контактов"
                                    else "Выбрано $count/5 · уже готово ~$estSessions сессий и $estContacts контактов"
                                } else {
                                    if (atCap) "5/5 selected (limit) · ~$estSessions sessions & $estContacts matches ready"
                                    else "$count/5 selected · ~$estSessions sessions & $estContacts matches ready"
                                },
                                size = 12.5.sp,
                                lineHeight = 16.sp,
                                weight = FontWeight.SemiBold,
                                color = SiriusColors.OkInk,
                            )
                        }
                    }
                }
                Spacer(Modifier.height(20.dp))
            }
        }

        // Bottom CTA footer
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(SiriusColors.Surface)
                .border(1.dp, SiriusColors.Line)
                .padding(horizontal = 17.dp, vertical = 12.dp),
        ) {
            SiriusButton(
                text = when {
                    step < 3 -> if (ru) "Далее (${step + 2}/4)" else "Continue (${step + 2}/4)"
                    else -> if (ru) "Показать мои рекомендации" else "Show my recommendations"
                },
                onClick = {
                    if (step < 3) step += 1 else finishWizard()
                },
                enabled = canContinue,
                height = 50.dp,
            )
            if (step == 0) {
                Spacer(Modifier.height(6.dp))
                SiriusButton(
                    text = if (ru) "Пропустить (автоподбор по профилю)" else "Skip (auto-match from profile)",
                    onClick = onSkip,
                    kind = SiriusButtonKind.Ghost,
                    height = 38.dp,
                )
            }
        }
    }
}

@Composable
private fun LanguageMiniPill(
    label: String,
    active: Boolean,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .clip(SiriusShape)
            .background(if (active) SiriusColors.Surface else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 5.dp),
    ) {
        WireText(
            text = label,
            size = 11.sp,
            lineHeight = 13.sp,
            weight = if (active) FontWeight.Bold else FontWeight.Medium,
            color = if (active) SiriusColors.Ink else SiriusColors.Muted,
            softWrap = false,
        )
    }
}

@Composable
private fun StepHeading(title: String, subtitle: String) {
    WireText(
        text = title,
        size = 22.sp,
        lineHeight = 26.sp,
        weight = FontWeight.ExtraBold,
        color = SiriusColors.Ink,
        letterSpacing = (-0.5).sp,
    )
    Spacer(Modifier.height(5.dp))
    WireText(
        text = subtitle,
        size = 13.5.sp,
        lineHeight = 19.sp,
        color = SiriusColors.Muted,
    )
}

@Composable
private fun OnboardingOptionCard(
    title: String,
    subtitle: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val bg = if (selected) SiriusColors.TealTint else SiriusColors.Surface
    val border = if (selected) SiriusColors.TealDark else SiriusColors.Line
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(SiriusShape)
            .background(bg)
            .border(1.5.dp, border, SiriusShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 15.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            WireText(
                text = title,
                size = 15.sp,
                lineHeight = 19.sp,
                weight = FontWeight.Bold,
                color = if (selected) SiriusColors.TealDeep else SiriusColors.Ink,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (subtitle.isNotBlank()) {
                Spacer(Modifier.height(2.dp))
                WireText(
                    text = subtitle,
                    size = 12.sp,
                    lineHeight = 16.sp,
                    color = if (selected) SiriusColors.TealDark else SiriusColors.Muted,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.width(10.dp))
        Box(
            modifier = Modifier
                .size(24.dp)
                .clip(SiriusShape)
                .background(if (selected) SiriusColors.TealDark else SiriusColors.SoftBg)
                .border(1.5.dp, if (selected) SiriusColors.TealDark else SiriusColors.LineStrong, SiriusShape),
            contentAlignment = Alignment.Center,
        ) {
            if (selected) {
                Icon(
                    imageVector = WireIcons.Check,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(15.dp),
                )
            }
        }
    }
}

@Composable
private fun CappedTopicChip(
    label: String,
    selected: Boolean,
    locked: Boolean,
    onClick: () -> Unit,
) {
    val bg = when {
        selected -> SiriusColors.Dark
        else -> SiriusColors.Surface
    }
    val border = when {
        selected -> SiriusColors.Dark
        else -> SiriusColors.Line
    }
    val textColor = when {
        selected -> Color.White
        else -> SiriusColors.Ink
    }
    Row(
        modifier = Modifier
            .alpha(if (locked) 0.45f else 1f)
            .clip(SiriusShape)
            .background(bg)
            .border(1.5.dp, border, SiriusShape)
            .clickable(enabled = !locked || selected, onClick = onClick)
            .padding(horizontal = 13.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (selected) {
            Icon(
                imageVector = WireIcons.Check,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(14.dp),
            )
            Spacer(Modifier.width(5.dp))
        }
        WireText(
            text = label,
            size = 13.sp,
            lineHeight = 16.sp,
            weight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = textColor,
            maxLines = 1,
            softWrap = false,
        )
    }
}

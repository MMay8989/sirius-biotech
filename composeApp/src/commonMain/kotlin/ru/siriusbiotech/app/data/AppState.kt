package ru.siriusbiotech.app.data

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.random.Random
import ru.siriusbiotech.app.PickedPhoto
import ru.siriusbiotech.app.currentMoscowClock
import ru.siriusbiotech.app.currentMoscowDate
import ru.siriusbiotech.app.currentMoscowMillis
import ru.siriusbiotech.app.parseMoscowDateTimeMillis

enum class AppStage { Loading, Welcome, Login, Splash, Main }

enum class AuthScreen { Login, Otp, NoAccess, Onboarding, Recovery }

enum class LoginMethod(val label: String) {
    EmailCode("По коду"),
    Password("По паролю"),
    ParticipantCode("Код участника"),
}

enum class MainTab(val label: String, val compactLabel: String) {
    Home("Главная", "Главная"),
    Schedule("Расписание", "План"),
    People("Люди", "Люди"),
    Chats("Чаты", "Чаты"),
    Map("Карта", "Карта"),
}

sealed interface Route {
    data class PostDetail(val postId: String) : Route
    data class SessionDetail(val sessionId: String) : Route
    data class Speaker(val name: String, val personId: String? = null) : Route
    data class PersonDetail(val personId: String) : Route
    data class ChatDetail(val chatId: String) : Route
    data class GroupChat(val groupId: String) : Route
    data class GroupInfo(val groupId: String) : Route
    data class GroupEditor(val groupId: String? = null) : Route
    data class GroupSettings(val groupId: String) : Route
    data class GroupAddMembers(val groupId: String) : Route
    data class Booking(val personId: String) : Route
    data class BookingSuccess(val meetingId: String, val isCounter: Boolean = false) : Route
    data class MeetingDetail(val meetingId: String, val fromSuccess: Boolean = false) : Route
    data class CounterOffer(val meetingId: String) : Route
    data object Profile : Route
    data object EditProfile : Route
    data object ContactVisibility : Route
    data object Settings : Route
    data object Notifications : Route
    data object BlockedUsers : Route
    data object HiddenRecommendations : Route
    data object PrivacyPolicy : Route
    data object Support : Route
    data object NotificationSettings : Route
    data object AboutApp : Route
    data object Sessions : Route
    data object DeleteAccount : Route
    data object PasswordSetup : Route
    data object MicroOnboarding : Route
    data object Polls : Route
    data object Partners : Route
    data object QrBadge : Route
    data object MeetingAvailability : Route
    data object NewsFeed : Route
}

data class UpcomingRouteSuggestion(
    val id: String,
    val kind: String,
    val title: String,
    val subtitle: String,
    val timeLabel: String,
    val venueLabel: String,
    val poiId: String,
    val poiTitle: String,
    val autoStartRoute: Boolean = true,
)

data class BookedPartnerSlot(
    val id: String,
    val partnerId: String,
    val partnerName: String,
    val boothNumber: Int?,
    val zoneId: String,
    val date: String,
    val time: String,
    val topic: String,
)

/**
 * Stateful on-device RecSys facade wrapping the pure KMP vector/bandit/rerank
 * primitives from `LocalRecSysEngine.kt` for instant offline fallback and
 * real-time session-level re-ranking after diagnostic hide feedback.
 */
class LocalRecSysEngine {
    private val bandit = LocalLinUcbBandit(dim = 8, alpha = 0.25f)
    private val hideEvents = mutableListOf<HideFeedbackEvent>()
    private val savedIds = mutableSetOf<String>()
    private var vectorPack: SbsvPack? = null
    private val vectorByKey = HashMap<String, SbsvVectorEntry>()

    fun reset() {
        bandit.reset()
        hideEvents.clear()
        savedIds.clear()
        vectorPack = null
        vectorByKey.clear()
    }

    fun ingestVectorPack(bytes: ByteArray): Boolean {
        if (bytes.size < 10) return false
        return runCatching {
            val parsed = parseSbsvPack(bytes)
            vectorPack = parsed
            vectorByKey.clear()
            for (entry in parsed.entries) {
                if (!entry.deleted) {
                    val key = "${entry.entityType.code}:${entry.entityId}"
                    vectorByKey[key] = entry
                }
            }
            true
        }.getOrDefault(false)
    }

    fun recordFeedback(
        targetId: String,
        action: String,
        reason: String = "",
        person: Person? = null,
        nowMs: Long = 0L,
    ) {
        val normAction = action.trim().lowercase()
        val persona = person?.let { inferPersona(it) }
        val stage = person?.let { inferStage(it) }
        val topics = person?.interestList?.map { it.trim().lowercase() }?.toSet().orEmpty()
        val emb = vectorByKey["${SbsvEntityType.PERSON_OFFER.code}:$targetId"]?.vector

        when (normAction) {
            "save" -> {
                if (targetId in savedIds) savedIds.remove(targetId) else savedIds.add(targetId)
                bandit.update(featureVector(0.75f, 0.70f, 0.5f, 0.5f, persona), 0.5f)
            }
            "like", "book", "intro" -> {
                bandit.update(featureVector(0.85f, 0.80f, 0.6f, 0.6f, persona), 1.0f)
            }
            "hide", "skip" -> {
                val hideReason = HideReason.fromCode(reason)
                hideEvents.removeAll { it.candidateId == targetId }
                hideEvents.add(
                    HideFeedbackEvent(
                        candidateId = targetId,
                        reason = hideReason,
                        persona = persona,
                        stage = stage,
                        topics = topics,
                        embeddingInt8 = emb,
                        timestampMs = nowMs,
                    ),
                )
                if (hideReason == HideReason.NOT_MY_TOPIC || hideReason == HideReason.WRONG_ROLE_STAGE) {
                    bandit.update(featureVector(0.5f, 0.5f, 0.4f, 0.3f, persona), -0.55f)
                }
            }
        }
    }

    fun clearHideEvent(targetId: String) {
        hideEvents.removeAll { it.candidateId == targetId }
    }

    fun applyLocalFilters(
        serverResponse: RecPeopleResponse,
        me: UserProfile?,
        interestProfile: InterestProfile,
        people: List<Person>,
        hiddenIds: Set<String>,
        limit: Int = 3,
        nowMs: Long = 0L,
        ru: Boolean = true,
    ): RecPeopleResponse {
        if (serverResponse.abstained && serverResponse.items.isEmpty()) return serverResponse
        val personById = people.associateBy { it.id }
        val combined = (serverResponse.items + serverResponse.reserveItems).distinctBy { it.personId }
        val snoozeWindowMs = 12L * 3600L * 1000L
        val excluded = hiddenIds.toMutableSet()
        for (ev in hideEvents) {
            when (ev.reason) {
                HideReason.NO_TIME_TODAY -> {
                    val age = if (nowMs > 0L && ev.timestampMs > 0L) (nowMs - ev.timestampMs).coerceAtLeast(0L) else 0L
                    if (age < snoozeWindowMs) excluded.add(ev.candidateId)
                }
                else -> excluded.add(ev.candidateId)
            }
        }
        val kept = combined
            .filter { it.personId.isNotBlank() && it.personId != me?.id && it.personId !in excluded }
            .map { card ->
                val resolvedPerson = card.person ?: personById[card.personId]
                val localizedMatchedTags = normalizeInterestTags(card.matchedTags, ru = ru)
                val normalizedCard = card.copy(
                    name = card.name.ifBlank { resolvedPerson?.name.orEmpty() },
                    company = card.company.ifBlank { resolvedPerson?.company.orEmpty() },
                    position = card.position.ifBlank { resolvedPerson?.position.orEmpty() },
                    category = card.category.ifBlank { resolvedPerson?.categoryLabel.orEmpty() },
                    avatarUrl = card.avatarUrl.ifBlank { resolvedPerson?.avatarUrl.orEmpty() },
                    matchedTags = localizedMatchedTags,
                    person = resolvedPerson,
                )
                val icebreakers = card.icebreakers.ifEmpty {
                    resolvedPerson?.let { buildIcebreakers(me, interestProfile, it, normalizedCard, ru = ru) }.orEmpty()
                }
                normalizedCard.copy(icebreakers = icebreakers)
            }
        val active = kept.take(limit)
        val reserve = kept.drop(limit)
        return serverResponse.copy(
            items = active,
            reserveItems = reserve,
            abstained = active.isEmpty(),
            abstentionMessage = if (active.isEmpty()) {
                serverResponse.abstentionMessage.ifBlank {
                    "На сегодня все сильные совпадения просмотрены. Обновите интересы или откройте каталог участников."
                }
            } else {
                serverResponse.abstentionMessage
            },
        )
    }

    fun rankPeopleOffline(
        me: UserProfile?,
        interestProfile: InterestProfile,
        people: List<Person>,
        hiddenIds: Set<String>,
        limit: Int = 3,
        nowMs: Long = 0L,
        ru: Boolean = true,
    ): RecPeopleResponse {
        val myId = me?.id.orEmpty()
        val myCompany = me?.company.orEmpty().trim()
        val userPersona = BiotechPersona.parse(
            interestProfile.personaRole.ifBlank { me?.category.orEmpty().ifBlank { me?.position.orEmpty() } },
        )
        val userStage = BiotechStage.parse(interestProfile.stageFocus.firstOrNull().orEmpty())
        val userIntentRaw = interestProfile.seekingIntents.firstOrNull()
            ?: interestProfile.goals.firstOrNull()
            ?: interestProfile.offeringIntents.firstOrNull()
        val userIntent = userIntentRaw?.takeIf { it.isNotBlank() }?.let(BiotechIntent::parse)
        val userTagsRaw = (
            interestProfile.modalities +
                interestProfile.therapeuticAreas +
                interestProfile.interests +
                interestProfile.customTags +
                me?.interests.orEmpty()
            ).map { it.trim() }.filter { it.isNotBlank() }.distinct()
        val userTagNorms = buildSet {
            userTagsRaw.forEach { raw ->
                add(normalizeTopic(raw))
                val localizedRu = normalizeInterestTag(raw, ru = true)
                if (localizedRu.isNotBlank()) add(normalizeTopic(localizedRu))
                val localizedEn = normalizeInterestTag(raw, ru = false)
                if (localizedEn.isNotBlank()) add(normalizeTopic(localizedEn))
            }
        }
        val mySeekVec = vectorByKey["${SbsvEntityType.PERSON_SEEK.code}:$myId"]?.vector
        val myOfferVec = vectorByKey["${SbsvEntityType.PERSON_OFFER.code}:$myId"]?.vector

        val personById = HashMap<String, Person>()
        val matchedTagsByPerson = HashMap<String, List<String>>()
        val candidates = ArrayList<RecSysCandidate>()

        for (person in people) {
            if (person.id.isBlank() || person.id == myId || person.id in hiddenIds) continue
            personById[person.id] = person
            val candPersona = inferPersona(person)
            val candStage = inferStage(person)
            val candIntent = inferIntent(candPersona)
            val candTags = person.localizedInterests(ru = ru)
            val candTagNorms = buildSet {
                candTags.forEach { tag -> add(normalizeTopic(tag)) }
                person.interests.forEach { raw ->
                    add(normalizeTopic(raw))
                    val localizedRu = normalizeInterestTag(raw, ru = true)
                    if (localizedRu.isNotBlank()) add(normalizeTopic(localizedRu))
                }
            }

            val shared = candTags.filter { tag ->
                val norm = normalizeTopic(tag)
                val ruNorm = normalizeTopic(normalizeInterestTag(tag, ru = true))
                norm in userTagNorms ||
                    ruNorm in userTagNorms ||
                    userTagNorms.any { u -> u.length >= 3 && (norm.contains(u) || u.contains(norm) || ruNorm.contains(u) || u.contains(ruNorm)) }
            }.let { normalizeInterestTags(it, ru = ru) }
            matchedTagsByPerson[person.id] = shared

            val topicOverlap = if (userTagNorms.isEmpty() || candTagNorms.isEmpty()) {
                0.32f
            } else {
                val denom = (userTagNorms.size + candTagNorms.size - shared.size).coerceAtLeast(1)
                (shared.size.toFloat() / denom.toFloat()).coerceIn(0f, 1f)
            }

            val candOfferVec = vectorByKey["${SbsvEntityType.PERSON_OFFER.code}:${person.id}"]?.vector
            val candSeekVec = vectorByKey["${SbsvEntityType.PERSON_SEEK.code}:${person.id}"]?.vector
            val vecUv = if (mySeekVec != null && candOfferVec != null) {
                ((cosineInt8(mySeekVec, candOfferVec) + 1f) * 0.5f).coerceIn(0f, 1f)
            } else {
                topicOverlap
            }
            val vecVu = if (candSeekVec != null && myOfferVec != null) {
                ((cosineInt8(candSeekVec, myOfferVec) + 1f) * 0.5f).coerceIn(0f, 1f)
            } else {
                topicOverlap
            }

            val roleUv = biotechRoleStageCompat(userPersona, candPersona, userStage, candStage, userIntent, candIntent)
            val roleVu = biotechRoleStageCompat(candPersona, userPersona, candStage, userStage, candIntent, userIntent)
            val ucbBonus = (bandit.score(featureVector(roleUv, roleVu, topicOverlap, vecUv, candPersona)) * 0.08f).coerceIn(-0.15f, 0.12f)

            val pUv = (0.54f * roleUv + 0.28f * topicOverlap + 0.18f * vecUv + ucbBonus).coerceIn(0.05f, 0.98f)
            val pVu = (0.56f * roleVu + 0.26f * topicOverlap + 0.18f * vecVu).coerceIn(0.05f, 0.98f)

            val sameCompany = myCompany.isNotBlank() &&
                person.company.isNotBlank() &&
                myCompany.equals(person.company.trim(), ignoreCase = true)

            candidates.add(
                RecSysCandidate(
                    id = person.id,
                    pUv = pUv,
                    pVu = pVu,
                    persona = candPersona,
                    stage = candStage,
                    organization = person.company,
                    topics = candTagNorms,
                    embeddingInt8 = candOfferVec,
                    hasSlotOverlap = true,
                    sameCompanyAsUser = sameCompany,
                ),
            )
        }

        val ranked = rerankWithHideReasons(
            candidates = candidates,
            hideEvents = hideEvents,
            limit = limit + 3,
            mmrLambda = 0.72f,
            abstentionThreshold = 0.25f,
            nowMs = nowMs,
            maxPerOrganization = 1,
            includeExploratorySlot = true,
        )

        if (ranked.isEmpty()) {
            return RecPeopleResponse(
                items = emptyList(),
                reserveItems = emptyList(),
                degraded = true,
                abstained = true,
                abstentionMessage = "На сегодня все сильные совпадения показаны или не прошли порог взаимной релевантности. Уточните интересы или откройте каталог.",
                dailyLimit = limit,
                sourceLabel = "on-device",
            )
        }

        val cards = ranked.mapNotNull { item ->
            val person = personById[item.candidate.id] ?: return@mapNotNull null
            val sharedTags = matchedTagsByPerson[person.id].orEmpty()
            val displayTags = normalizeInterestTags(sharedTags.ifEmpty { person.localizedInterests(ru = ru) }, ru = ru).take(3)
            val roleHeadline = if (item.isExploratory) {
                "Смежное направление: ${personaTitleRu(item.candidate.persona)}"
            } else if (sharedTags.isNotEmpty()) {
                "Общий фокус: ${sharedTags.take(2).joinToString(" · ")}"
            } else {
                "Взаимодополняющие роли: ${personaTitleRu(userPersona)} ↔ ${personaTitleRu(item.candidate.persona)}"
            }
            val bullets = buildList {
                if (sharedTags.isNotEmpty()) {
                    add("Совпадают темы: ${sharedTags.take(3).joinToString(", ")}")
                }
                add("Ролевой баланс: ${personaTitleRu(item.candidate.persona)} (${person.company.ifBlank { person.categoryLabel }})")
                if (item.isExploratory) {
                    add("Открывает новый контекст за пределами привычного круга")
                } else {
                    add("Есть совместимые окна 1:1 в зоне партнёринга")
                }
            }
            val cardDraft = RecMatchCard(
                personId = person.id,
                name = person.name,
                company = person.company,
                position = person.position,
                category = person.categoryLabel,
                avatarUrl = person.avatarUrl,
                personaRole = item.candidate.persona.code,
                score = item.finalMmrScore.toDouble(),
                mutualProbability = item.adjustedRelevance.toDouble(),
                reasonCode = if (item.isExploratory) "explore" else "mutual_match",
                reasonHeadline = roleHeadline,
                reasonBullets = bullets,
                matchedTags = displayTags,
                slotCompatible = item.candidate.hasSlotOverlap,
                freeSlotsCount = 3,
                nextCommonSlot = "Завтра · 11:00–11:30",
                isExploratory = item.isExploratory,
                scrutabilityTag = if (item.isExploratory) "Новое направление" else "Взаимный подбор",
                person = person,
            )
            cardDraft.copy(icebreakers = buildIcebreakers(me, interestProfile, person, cardDraft, ru = ru))
        }

        return RecPeopleResponse(
            items = cards.take(limit),
            reserveItems = cards.drop(limit),
            degraded = vectorPack == null,
            abstained = cards.isEmpty(),
            dailyLimit = limit,
            sourceLabel = if (vectorPack != null) "on-device-sbsv" else "on-device",
        )
    }

    fun buildIcebreakers(
        me: UserProfile?,
        interestProfile: InterestProfile,
        target: Person,
        matchCard: RecMatchCard? = null,
        ru: Boolean = true,
    ): List<IcebreakerDraft> {
        val firstName = target.firstName.ifBlank { target.name.substringBefore(' ').ifBlank { "коллега" } }
        val sharedTopics = normalizeInterestTags(
            matchCard?.matchedTags.orEmpty().ifEmpty { target.localizedInterests(ru = ru) },
            ru = ru,
        ).take(2)
        val topicPhrase = sharedTopics.joinToString(" и ").ifBlank { "биотехнологические проекты" }
        val orgContext = target.company.takeIf { it.isNotBlank() }?.let { " ($it)" }.orEmpty()
        val myOrg = me?.company?.takeIf { it.isNotBlank() }?.let { " из $it" }.orEmpty()
        val facts = buildList {
            if (sharedTopics.isNotEmpty()) add("Общая тема: ${sharedTopics.joinToString(", ")}")
            if (target.company.isNotBlank()) add("Организация: ${target.company}")
            if (target.position.isNotBlank()) add("Роль: ${target.position}")
            if (interestProfile.personaRole.isNotBlank()) add("Ваш фокус: ${personaTitleRu(BiotechPersona.parse(interestProfile.personaRole))}")
        }
        return listOf(
            IcebreakerDraft(
                id = "business-${target.id}",
                tone = "business",
                toneLabel = "Деловой",
                text = "Здравствуйте, $firstName! Я${myOrg}, работаю с направлением «$topicPhrase». Увидел ваш профиль$orgContext на Сириус.Биотех 2027 — предлагаю провести короткую 15-минутную ознакомительную встречу в зоне партнёринга, чтобы обсудить точки пересечения.",
                groundedFacts = facts,
                nonConfidentialFrame = true,
            ),
            IcebreakerDraft(
                id = "brief-${target.id}",
                tone = "brief",
                toneLabel = "Краткий",
                text = "Добрый день, $firstName! Пересекаемся по теме «$topicPhrase». Буду рад короткому знакомству на 15 минут в зоне партнёринга — удобен ли слот на Саммите?",
                groundedFacts = facts,
                nonConfidentialFrame = true,
            ),
            IcebreakerDraft(
                id = "scientific-${target.id}",
                tone = "scientific",
                toneLabel = "Научный",
                text = "Здравствуйте, $firstName! Очень интересен опыт вашей команды$orgContext в области «$topicPhrase». Хотел бы обменяться научными наблюдениями и обсудить возможные R&D-коллаборации без раскрытия конфиденциальных данных.",
                groundedFacts = facts,
                nonConfidentialFrame = true,
            ),
        )
    }

    private fun featureVector(
        roleUv: Float,
        roleVu: Float,
        topicOverlap: Float,
        vecSim: Float,
        persona: BiotechPersona?,
    ): FloatArray = floatArrayOf(
        1f,
        roleUv,
        roleVu,
        harmonicMutual(roleUv, roleVu),
        topicOverlap,
        vecSim,
        if (persona == BiotechPersona.INVESTOR_VC || persona == BiotechPersona.PHARMA_BD) 1f else 0f,
        if (persona == BiotechPersona.BIOTECH_STARTUP || persona == BiotechPersona.CRO_CDMO) 1f else 0f,
    )

    private fun normalizeTopic(raw: String): String = raw.trim().lowercase()
        .replace('ё', 'е')
        .replace("_", " ")

    private fun inferPersona(person: Person): BiotechPersona {
        val raw = listOf(person.categoryLabel, person.position, person.role, person.company).joinToString(" ")
        return BiotechPersona.parse(raw)
    }

    private fun inferStage(person: Person): BiotechStage {
        val raw = listOf(person.position, person.bio, person.interestList.joinToString(" ")).joinToString(" ")
        return BiotechStage.parse(raw)
    }

    private fun inferIntent(persona: BiotechPersona): BiotechIntent = when (persona) {
        BiotechPersona.PHARMA_BD -> BiotechIntent.IN_LICENSING
        BiotechPersona.BIOTECH_STARTUP -> BiotechIntent.OUT_LICENSING
        BiotechPersona.INVESTOR_VC -> BiotechIntent.PROVIDE_INVESTMENT
        BiotechPersona.CRO_CDMO -> BiotechIntent.OFFER_CRO_CDMO
        BiotechPersona.ACADEMIA_CAREER -> BiotechIntent.TECH_TRANSFER_IP
    }

    private fun personaTitleRu(persona: BiotechPersona): String = when (persona) {
        BiotechPersona.PHARMA_BD -> "Фармкомпания / BD"
        BiotechPersona.BIOTECH_STARTUP -> "Биотех-стартап"
        BiotechPersona.INVESTOR_VC -> "Инвестор / Фонд"
        BiotechPersona.ACADEMIA_CAREER -> "Наука / Карьера"
        BiotechPersona.CRO_CDMO -> "Контрактные R&D и производство"
    }
}

private fun newClientMessageId(): String {
    val hex = "0123456789abcdef"
    val raw = CharArray(32) { hex[Random.nextInt(16)] }.concatToString()
    return "${raw.substring(0, 8)}-${raw.substring(8, 12)}-${raw.substring(12, 16)}-${raw.substring(16, 20)}-${raw.substring(20)}"
}

private fun pendingCreatedAt(): String = "${currentMoscowDate()}T${currentMoscowClock()}:00+03:00"

class AppState(private val repo: AppRepository) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    var stage by mutableStateOf(AppStage.Loading)
        private set
    var loginMethod by mutableStateOf(LoginMethod.ParticipantCode)
        private set
    var loginBusy by mutableStateOf(false)
        private set
    var loginError by mutableStateOf<String?>(null)
        private set
    var serverUrl by mutableStateOf(repo.getBaseUrl())
        private set
    var authScreen by mutableStateOf(AuthScreen.Login)
        private set
    var authCandidates by mutableStateOf<List<AuthCandidate>>(emptyList())
        private set
    var otpContact by mutableStateOf("")
        private set
    var otpDemoCode by mutableStateOf("")
        private set
    private var otpEmail: String = ""
    private var otpChallengeId: String = ""

    var onboardingStep by mutableStateOf(0)
        private set
    var onboardingBusy by mutableStateOf(false)
        private set
    var onboardingError by mutableStateOf<String?>(null)
        private set
    var onboardingDone by mutableStateOf(false)
        private set
    var onboardingConsentAccepted by mutableStateOf(false)
    var onboardingRequiresConsent by mutableStateOf(false)
        private set
    var onboardingNotice by mutableStateOf<String?>(null)
        private set
    var onboardingEmailVerificationRequired by mutableStateOf(false)
        private set
    val needsEmailVerificationForOnboarding: Boolean
        get() = onboardingEmailVerificationRequired || profile?.emailVerified == false
    var draftEmail by mutableStateOf("")
    var draftSurname by mutableStateOf("")
    var draftGivenName by mutableStateOf("")
    var draftPatronymic by mutableStateOf("")
    var draftCategory by mutableStateOf("")
    var draftCompany by mutableStateOf("")
    var draftPosition by mutableStateOf("")
    var draftPhone by mutableStateOf("")
    var draftBio by mutableStateOf("")
    var draftInterests by mutableStateOf<List<String>>(emptyList())

    var recoveryBusy by mutableStateOf(false)
        private set
    var recoveryError by mutableStateOf<String?>(null)
        private set
    var recoveryMessage by mutableStateOf<String?>(null)
        private set
    var recoveryStage by mutableStateOf(0)
        private set
    var recoveryEmail by mutableStateOf("")
        private set
    var recoveryContact by mutableStateOf("")
        private set
    var recoveryDemoCode by mutableStateOf("")
        private set

    var profile by mutableStateOf<UserProfile?>(null)
        private set
    var sessions by mutableStateOf<List<SessionItem>>(emptyList())
        private set
    var posts by mutableStateOf<List<PostItem>>(emptyList())
        private set
    var people by mutableStateOf<List<Person>>(emptyList())
        private set
    var favorites by mutableStateOf<List<FavoriteRef>>(emptyList())
        private set
    var chats by mutableStateOf<List<ChatSummary>>(emptyList())
        private set
    var meetings by mutableStateOf<List<Meeting>>(emptyList())
        private set

    var tab by mutableStateOf(MainTab.Home)
        private set
    var mapFocus by mutableStateOf<MapFocusRequest?>(null)
        private set
    private var mapFocusCounter = 0L
    var peopleTab by mutableStateOf(0)
    var meetingsTab by mutableStateOf(0)
    var stack by mutableStateOf<List<Route>>(emptyList())
        private set
    var toastMessage by mutableStateOf<String?>(null)
        private set
    var toastId by mutableStateOf(0L)
        private set
    var scheduleDate by mutableStateOf("")
    var scheduleTab by mutableStateOf(0)
    var scheduleProgramQuery by mutableStateOf("")
    var scheduleProgramCategory by mutableStateOf<String?>(null)
    var scheduleProgramRoom by mutableStateOf<String?>(null)
    val scheduleChoices: SnapshotStateMap<String, String> = mutableStateMapOf()
    var readNotificationIds by mutableStateOf<Set<String>>(emptySet())
        private set
    var dismissedNotificationIds by mutableStateOf<Set<String>>(emptySet())
        private set
    var presence by mutableStateOf<Map<String, PresenceInfo>>(emptyMap())
        private set
    var chatActivities by mutableStateOf<Map<String, ChatActivity>>(emptyMap())
        private set
    var mutedPeople by mutableStateOf<Set<String>>(emptySet())
        private set
    var inAppBanner by mutableStateOf<AppNotification?>(null)
        private set
    private val typingActive = mutableSetOf<String>()
    private val typingJobs = mutableMapOf<String, Job>()
    private var unauthorizedHandling = false
    private var loggingOut = false

    val threads: SnapshotStateMap<String, List<ChatMessage>> = mutableStateMapOf()
    val attachmentBytes: SnapshotStateMap<String, ByteArray> = mutableStateMapOf()
    val attachmentLoading: SnapshotStateMap<String, Boolean> = mutableStateMapOf()
    val chatAttachmentSending: SnapshotStateMap<String, Boolean> = mutableStateMapOf()
    val pendingForwards: SnapshotStateMap<String, ForwardDraft> = mutableStateMapOf()
    val groupInfo: SnapshotStateMap<String, GroupInfo> = mutableStateMapOf()
    val groupLoading: SnapshotStateMap<String, Boolean> = mutableStateMapOf()
    val threadLoading: SnapshotStateMap<String, Boolean> = mutableStateMapOf()
    val threadSending: SnapshotStateMap<String, Boolean> = mutableStateMapOf()
    var groupActionBusy by mutableStateOf(false)
        private set
    var groupError by mutableStateOf<String?>(null)
        private set
    var refreshing by mutableStateOf(false)
        private set
    var isOffline by mutableStateOf(false)
        private set
    var isGuest by mutableStateOf(false)
        private set
    var forumClosed by mutableStateOf(false)
        private set
    var maintenance by mutableStateOf(false)
        private set
    var guestPrompt by mutableStateOf<String?>(null)
        private set
    var serverNotifications by mutableStateOf<List<ServerNotification>>(emptyList())
        private set
    private var notifiedServerIds: Set<String> = emptySet()
    var lastSyncAt by mutableStateOf("")
        private set
    private val outgoingQueue = mutableListOf<PendingOutgoing>()
    private var flushingOutgoing = false
    val meetingOptions: SnapshotStateMap<String, MeetingOptions> = mutableStateMapOf()
    val meetingOptionsLoading: SnapshotStateMap<String, Boolean> = mutableStateMapOf()
    val availableTablesBySlot: SnapshotStateMap<String, List<MeetingTableSlot>> = mutableStateMapOf()
    val availableTablesLoading: SnapshotStateMap<String, Boolean> = mutableStateMapOf()
    var activeAvailableTableNumbers by mutableStateOf<Set<Int>?>(null)
        private set
    var newsRefreshing by mutableStateOf(false)
        private set
    var checkedInMeetingIds by mutableStateOf<Set<String>>(emptySet())
        private set
    var creatingChat by mutableStateOf(false)
        private set
    var meetingActionId by mutableStateOf<String?>(null)
        private set
    var bookingSubmitting by mutableStateOf(false)
        private set
    var bookingError by mutableStateOf<String?>(null)
        private set
    var profileSaving by mutableStateOf(false)
        private set
    var profileError by mutableStateOf<String?>(null)
        private set
    var avatarUploading by mutableStateOf(false)
        private set
    var blockedUsers by mutableStateOf<List<Person>>(emptyList())
        private set
    var hiddenRecommendations by mutableStateOf<List<Person>>(emptyList())
        private set
    var accountSessions by mutableStateOf<List<SessionInfo>>(emptyList())
        private set
    var sessionsLoading by mutableStateOf(false)
        private set
    var notificationSettings by mutableStateOf(NotificationSettings())
        private set
    var settingsBusy by mutableStateOf(false)
        private set
    var settingsError by mutableStateOf<String?>(null)
        private set
    var deleteChallenge by mutableStateOf<DeleteCodeChallenge?>(null)
        private set
    var deleteBusy by mutableStateOf(false)
        private set
    var deleteError by mutableStateOf<String?>(null)
        private set
    var passwordSetupBusy by mutableStateOf(false)
        private set
    var passwordSetupError by mutableStateOf<String?>(null)
        private set
    var passwordChangeChallenge by mutableStateOf<PasswordResetChallenge?>(null)
        private set
    var reportBusy by mutableStateOf(false)
        private set
    var reportError by mutableStateOf<String?>(null)
        private set
    private var nextTempMessageId = -(currentMoscowMillis().coerceAtLeast(1L) * 1000L)
    private var recLoadJob: Job? = null
    private var recLoadSeq = 0L

    // ---------------------------------------------------------------------
    // 2027 Unified MSS & RecSys Reactive State
    // ---------------------------------------------------------------------

    private val _darkTheme = mutableStateOf(false)
    val darkTheme: Boolean
        get() = _darkTheme.value
    private val _lang = mutableStateOf("ru")
    val lang: String
        get() = _lang.value
    var showOnboarding by mutableStateOf(false)
        private set
    var interestProfile by mutableStateOf(InterestProfile())
        private set
    var recommendedMatches by mutableStateOf<List<RecMatchCard>>(emptyList())
        private set
    var recResponse by mutableStateOf(RecPeopleResponse())
        private set
    var recLoading by mutableStateOf(false)
        private set
    var savedRecIds by mutableStateOf<Set<String>>(emptySet())
        private set
    val icebreakersCache: SnapshotStateMap<String, List<IcebreakerDraft>> = mutableStateMapOf()
    val icebreakersLoading: SnapshotStateMap<String, Boolean> = mutableStateMapOf()
    var polls by mutableStateOf<List<PollItem>>(emptyList())
        private set
    var pollsLoading by mutableStateOf(false)
        private set
    var partners by mutableStateOf<List<PartnerBoothItem>>(emptyList())
        private set
    var partnersLoading by mutableStateOf(false)
        private set
    var bookmarkedPartnerIds by mutableStateOf<Set<String>>(emptySet())
        private set
    var qrBadge by mutableStateOf<QrBadgePayload?>(null)
        private set
    val qrBadgeToken: String
        get() = qrBadge?.token.orEmpty()
    val qrBadgeExpiresAt: String
        get() = qrBadge?.expiresAt.orEmpty()
    var qrBadgeError by mutableStateOf<String?>(null)
        private set
    var qrContacts by mutableStateOf<List<QrContactItem>>(emptyList())
        private set
    var qrLoading by mutableStateOf(false)
        private set
    var availabilitySlots by mutableStateOf<List<AvailabilitySlot>>(emptyList())
        private set
    var availabilityDailyCap by mutableStateOf(6)
        private set
    var availabilityUnavailableAll by mutableStateOf(false)
        private set
    var availabilitySaving by mutableStateOf(false)
        private set
    var sessionRatingSubmitting by mutableStateOf(false)
        private set
    var sessionQaSubmitting by mutableStateOf(false)
        private set
    var selectedMapPoiId by mutableStateOf<String?>(null)
        private set
    private val _pendingAutoRoutePoiId = mutableStateOf<String?>(null)
    var pendingAutoRoutePoiId: String?
        get() = _pendingAutoRoutePoiId.value
        set(value) {
            _pendingAutoRoutePoiId.value = value
        }
    var bookedPartnerSlots by mutableStateOf<List<BookedPartnerSlot>>(emptyList())
        private set
    val sessionQaMap: SnapshotStateMap<String, List<SessionQaItem>> = mutableStateMapOf()
    val sessionRatingsMap: SnapshotStateMap<String, SessionRatingSummary> = mutableStateMapOf()
    val localRecSys = LocalRecSysEngine()

    val currentRoute: Route? get() = stack.lastOrNull()
    val favoriteSessionIds: Set<String>
        get() = favorites.filter { it.kind == "sessions" }.map { it.itemId }.toSet()
    val incomingPending: List<Meeting>
        get() = profile?.let { p -> meetings.filter { it.isIncoming(p.id) && it.status == "pending" } }.orEmpty()
    val incomingAccepted: List<Meeting>
        get() = profile?.let { p -> meetings.filter { it.personId == p.id && it.status == "accepted" } }.orEmpty()
    val unreadChats: Int get() = chats.sumOf { it.unread }

    val notifications: List<AppNotification>
        get() {
            val items = mutableListOf<AppNotification>()
            val todayMoscow = currentMoscowDate()
            val nowClock = currentMoscowClock()
            val me = profile?.id.orEmpty()
            incomingPending.firstOrNull()?.let { meeting ->
                val otherId = if (meeting.ownerId == me) meeting.personId else meeting.ownerId
                val otherName = people.firstOrNull { it.id == otherId }?.name ?: "Участник"
                items += AppNotification(
                    id = "meeting:${meeting.id}",
                    kind = AppNotificationKind.Meeting,
                    title = "$otherName предлагает встречу",
                    body = "${meeting.dayLabel}, ${meeting.startClock}, ${meeting.location}",
                    timeLabel = nowClock,
                    isToday = true,
                    unread = "meeting:${meeting.id}" !in readNotificationIds,
                    target = AppNotificationTarget.Meeting(meeting.id),
                )
            }
            val unreadList = chats.filter { it.unread > 0 }
            val notificationChat = unreadList.firstOrNull {
                it.personId == "maria-kim" && isoMoscowDate(it.updatedAt) == todayMoscow
            } ?: unreadList.firstOrNull { isoMoscowDate(it.updatedAt) == todayMoscow }
                ?: unreadList.firstOrNull()
            notificationChat?.let { chat ->
                val chatDate = isoMoscowDate(chat.updatedAt)
                val chatTime = isoMoscowClock(chat.updatedAt).ifBlank { "09:13" }
                val id = "chat:${chat.id}:${chat.lastMessageId}"
                items += AppNotification(
                    id = id,
                    kind = AppNotificationKind.Chat,
                    title = "Новое сообщение: ${chat.title}",
                    body = chat.lastMessage,
                    timeLabel = if (chatDate == todayMoscow) chatTime else formatDayMonth(chatDate),
                    isToday = chatDate == todayMoscow,
                    unread = id !in readNotificationIds,
                    target = AppNotificationTarget.Chat(chat.id),
                )
            }
            val nowMs = currentMoscowMillis()
            val nearest = sessions
                .mapNotNull { session ->
                    val target = parseMoscowDateTimeMillis(session.date, session.startTime) ?: return@mapNotNull null
                    session to target
                }
                .filter { (_, target) -> target > nowMs }
                .minByOrNull { (_, target) -> target }
            nearest?.let { (session, target) ->
                val minutesLeft = ((target - nowMs) / 60_000L).toInt()
                val soon = minutesLeft in 0..30
                val id = "session:${session.id}"
                items += AppNotification(
                    id = id,
                    kind = AppNotificationKind.Program,
                    title = if (soon) "Сессия начнётся через $minutesLeft минут" else "Ближайшая сессия",
                    body = session.title,
                    timeLabel = if (soon) session.startTime else formatDayMonth(session.date),
                    isToday = true,
                    unread = id !in readNotificationIds,
                    target = AppNotificationTarget.Session(session.id),
                )
            }
            posts.firstOrNull()?.let { post ->
                val id = "news:${post.id}"
                items += AppNotification(
                    id = id,
                    kind = AppNotificationKind.News,
                    title = "Новый пост: ${post.title}",
                    body = post.category.ifBlank { "Новости форума" },
                    timeLabel = nowClock,
                    isToday = true,
                    unread = id !in readNotificationIds,
                    target = AppNotificationTarget.Post(post.id),
                )
            }
            posts.drop(1).lastOrNull()?.let { post ->
                val id = "news:${post.id}"
                items += AppNotification(
                    id = id,
                    kind = AppNotificationKind.News,
                    title = post.title,
                    body = post.category.ifBlank { "Новости форума" },
                    timeLabel = post.date.substringBefore(" 2027").substringBefore(" 2026"),
                    isToday = false,
                    unread = false,
                    target = AppNotificationTarget.Post(post.id),
                )
            }
            if (isGuest) return items.filter { it.kind == AppNotificationKind.News && it.id !in dismissedNotificationIds }
            val serverItems = serverNotifications.mapNotNull { serverNotificationToApp(it) }
            if (serverItems.isEmpty()) return items.filterNot { it.id in dismissedNotificationIds }
            return (serverItems + items.filter { it.kind == AppNotificationKind.Program || it.kind == AppNotificationKind.News })
                .filterNot { it.id in dismissedNotificationIds }
        }

    private fun serverNotificationToApp(item: ServerNotification): AppNotification? {
        val kind = when (item.kind) {
            "chat" -> AppNotificationKind.Chat
            "meeting" -> AppNotificationKind.Meeting
            "program" -> AppNotificationKind.Program
            "news" -> AppNotificationKind.News
            else -> return null
        }
        val target = when (item.targetType) {
            "chat", "group" -> AppNotificationTarget.Chat(item.targetId)
            "meeting" -> AppNotificationTarget.Meeting(item.targetId)
            "session" -> AppNotificationTarget.Session(item.targetId)
            "post" -> AppNotificationTarget.Post(item.targetId)
            else -> return null
        }
        val date = isoMoscowDate(item.createdAt)
        val today = date == currentMoscowDate()
        val time = isoMoscowClock(item.createdAt)
        return AppNotification(
            id = "server:${item.id}",
            kind = kind,
            title = item.title,
            body = item.body,
            timeLabel = if (today) time else formatDayMonth(date),
            isToday = today,
            unread = !item.read && "server:${item.id}" !in readNotificationIds,
            target = target,
        )
    }

    val unreadNotificationsCount: Int
        get() = notifications.count { it.unread }

    fun openNotification(item: AppNotification) {
        readNotificationIds = readNotificationIds + item.id
        persistReadNotificationIds()
        if (item.id.startsWith("server:") && !isGuest) {
            val rawId = item.id.removePrefix("server:")
            scope.launch {
                try {
                    repo.markServerNotificationsRead(listOf(rawId), all = false)
                    serverNotifications = serverNotifications.map { if (it.id == rawId) it.copy(read = true) else it }
                } catch (_: Exception) {
                }
            }
        }
        when (val target = item.target) {
            is AppNotificationTarget.Meeting -> openMeeting(target.meetingId)
            is AppNotificationTarget.Chat -> openChat(target.chatId)
            is AppNotificationTarget.Session -> openSession(target.sessionId)
            is AppNotificationTarget.Post -> openPost(target.postId)
        }
    }

    fun refreshServerNotifications() {
        if (isGuest || profile == null) return
        scope.launch {
            try {
                val items = repo.getServerNotifications()
                val userId = profile?.id.orEmpty()
                val initialized = notifiedServerIds.isNotEmpty() || repo.hasSeenNotificationState(userId)
                val newOnes = items.filter { !it.read && it.id !in notifiedServerIds }
                val foreground = repo.isForegroundActive()
                val activeChatId = when (val next = stack.lastOrNull()) {
                    is Route.ChatDetail -> next.chatId
                    is Route.GroupChat -> next.groupId
                    else -> null
                }
                if (initialized) {
                    newOnes.forEach { item ->
                        val deliverable = repo.claimNotificationDelivery(item.id)
                        val muted = item.actorId.isNotBlank() && item.actorId in mutedPeople
                        val inActiveChat = activeChatId != null && item.targetType in listOf("chat", "group") && item.targetId == activeChatId
                        if (!deliverable || muted || inActiveChat) return@forEach
                        if (foreground) {
                            val mapped = serverNotificationToApp(item)
                            if (mapped != null) inAppBanner = mapped
                        } else {
                            repo.showSystemNotification(item.title, item.body)
                        }
                    }
                }
                notifiedServerIds = notifiedServerIds + items.map { it.id }
                if (userId.isNotBlank()) repo.saveSeenNotificationIds(userId, notifiedServerIds)
                serverNotifications = items
            } catch (_: Exception) {
            }
        }
    }

    fun dismissInAppBanner() {
        inAppBanner = null
    }

    fun handleRealtimeEvent(event: RealtimeEvent) {
        scope.launch {
            when (event.type) {
                "ready" -> {
                    refreshServerNotifications()
                    refreshChats()
                    if (event.chatId.isBlank()) {
                        val ids = chats.filterNot { it.isGroup }.map { it.personId }
                        if (ids.isNotEmpty()) refreshPresence(ids)
                    }
                }
                "presence" -> {
                    if (event.personId.isNotBlank()) {
                        presence = presence + (event.personId to PresenceInfo(
                            id = event.personId,
                            online = event.online,
                            lastSeen = presence[event.personId]?.lastSeen.orEmpty(),
                        ))
                    }
                }
                "typing", "message" -> {
                    if (event.chatId.isNotBlank()) {
                        if (event.type == "typing") refreshChatActivity(event.chatId)
                        else {
                            refreshThread(event.chatId)
                            refreshChatsQuietly()
                        }
                    }
                }
                "notification" -> refreshServerNotifications()
                "content_updated" -> {
                    if (!isGuest && profile != null) {
                        loadPolls()
                        loadPartners()
                        refreshPeopleQuietly()
                        refreshNews()
                    }
                }
            }
        }
    }

    suspend fun runRealtimeForeground() {
        while (currentCoroutineContext().isActive) {
            if (isGuest || profile == null || !repo.isForegroundActive()) {
                delay(400)
                continue
            }
            try {
                repo.streamEvents { event -> handleRealtimeEvent(event) }
            } catch (_: Exception) {
            }
            delay(1200)
        }
    }

    fun isPersonMuted(personId: String): Boolean = personId in mutedPeople

    fun toggleMutePerson(personId: String) {
        if (!requireAccount() || !ensureWritable()) return
        val currentlyMuted = personId in mutedPeople
        scope.launch {
            try {
                if (currentlyMuted) repo.unmutePerson(personId) else repo.mutePerson(personId)
                mutedPeople = if (currentlyMuted) mutedPeople - personId else mutedPeople + personId
                showToast(if (currentlyMuted) "Беззвучный режим выключен" else "Беззвучный режим включён")
            } catch (e: Exception) {
                showErrorToast(e, "Не удалось изменить беззвучный режим")
            }
        }
    }

    init {
        lastSyncAt = repo.getLastSyncAt()
        repo.setCacheFallbackListener {
            scope.launch { isOffline = true }
        }
        repo.setUnauthorizedListener { handleUnauthorizedSession() }
        repo.startNetworkMonitoring { online ->
            scope.launch {
                val wasOffline = isOffline
                isOffline = !online
                if (!online) {
                    presence = emptyMap()
                    chatActivities = emptyMap()
                    stopAllTyping()
                }
                if (online && wasOffline) {
                    refreshAllInternal(showToast = false)
                    flushOutgoingQueue()
                }
            }
        }
        restoreSession()
    }

    fun dispose() {
        recLoadSeq += 1
        recLoadJob?.cancel()
        recLoadJob = null
        stopAllTyping()
        repo.stopNetworkMonitoring()
        scope.cancel()
    }

    private fun normalizeUserProfile(user: UserProfile): UserProfile =
        user.copy(interests = normalizeInterestTags(user.interests, ru = lang != "en"))

    private fun allocateTempMessageId(): Long {
        val minExisting = outgoingQueue.minOfOrNull { it.tempId } ?: 0L
        if (nextTempMessageId >= minExisting) {
            nextTempMessageId = minExisting - 1L
        }
        return nextTempMessageId--
    }

    private fun reconcileRestoredOutbox() {
        val deduped = ArrayList<PendingOutgoing>(outgoingQueue.size)
        val seenClientIds = HashSet<String>()
        val usedTempIds = HashSet<Long>()
        var floor = minOf(
            nextTempMessageId,
            (outgoingQueue.minOfOrNull { it.tempId } ?: 0L) - 1L,
            -(currentMoscowMillis().coerceAtLeast(1L) * 1000L),
        )
        for (raw in outgoingQueue) {
            val clientId = raw.clientMessageId.ifBlank { newClientMessageId() }
            if (!seenClientIds.add(clientId)) continue
            var resolvedTempId = if (raw.tempId < 0L && raw.tempId !in usedTempIds) {
                raw.tempId
            } else {
                floor--
            }
            while (resolvedTempId in usedTempIds) {
                resolvedTempId = floor--
            }
            usedTempIds.add(resolvedTempId)
            val resolvedAttIds = raw.attachments.mapIndexed { index, pending ->
                val attId = raw.tempAttachmentIds.getOrNull(index)
                    ?.takeIf { it.isNotBlank() }
                    ?: "temp-${-resolvedTempId}-$index"
                if (pending.bytes.isNotEmpty() && !attachmentBytes.containsKey(attId)) {
                    attachmentBytes[attId] = pending.bytes
                }
                attId
            }
            deduped.add(
                raw.copy(
                    tempId = resolvedTempId,
                    clientMessageId = clientId,
                    tempAttachmentIds = resolvedAttIds,
                ),
            )
        }
        outgoingQueue.clear()
        outgoingQueue.addAll(deduped)
        val minExisting = outgoingQueue.minOfOrNull { it.tempId } ?: 0L
        nextTempMessageId = minOf(floor, minExisting - 1L)
    }

    private fun restoreSession() {
        scope.launch {
            refreshSystemConfig()
            if (maintenance) return@launch
            try {
                val restored = repo.restoreSession()
                if (restored == null) {
                    stage = AppStage.Welcome
                } else {
                    val normalized = normalizeUserProfile(restored)
                    profile = normalized
                    isGuest = false
                    outgoingQueue.clear()
                    outgoingQueue.addAll(runCatching { repo.loadCachedOutbox() }.getOrDefault(emptyList()))
                    reconcileRestoredOutbox()
                    if (isProfileMarkedOnboardingRequired(normalized)) {
                        beginServerOnboardingFlow(normalized)
                        return@launch
                    }
                    stage = AppStage.Splash
                    val load = async { loadRemoteData() }
                    delay(1500)
                    try {
                        load.await()
                        stage = AppStage.Main
                        tab = MainTab.Home
                        stack = emptyList()
                        flushOutgoingQueue()
                    } catch (e: Exception) {
                        if (isOnboardingRequiredError(e)) {
                            val current = runCatching { repo.getProfile() }.getOrNull()?.let(::normalizeUserProfile) ?: normalized
                            beginServerOnboardingFlow(current)
                        } else {
                            stage = AppStage.Welcome
                        }
                    }
                }
            } catch (e: Exception) {
                if (isOnboardingRequiredError(e)) {
                    val partial = runCatching { repo.getProfile() }.getOrNull()?.let(::normalizeUserProfile) ?: profile
                    beginServerOnboardingFlow(partial)
                } else {
                    stage = AppStage.Welcome
                }
            }
        }
    }

    private suspend fun refreshSystemConfig() {
        try {
            val config = repo.getAppConfig()
            maintenance = config.maintenance
            forumClosed = config.forumClosed
        } catch (_: Exception) {
        }
    }

    fun retrySystemConfig() {
        scope.launch {
            refreshSystemConfig()
            if (!maintenance) restoreSession()
        }
    }

    private suspend fun loadRemoteData() {
        refreshSystemConfig()
        val boot = repo.loadBootstrap()
        val currentProfile = normalizeUserProfile(repo.getProfile())
        val fav = repo.getFavorites()
        val loadedChats = repo.getChats()
        val loadedMeetings = repo.getMeetings()
        hiddenRecommendations = runCatching { repo.getHiddenRecommendations() }.getOrDefault(emptyList())
        blockedUsers = runCatching { repo.getBlockedUsers() }.getOrDefault(emptyList())
        accountSessions = runCatching { repo.getSessions() }.getOrDefault(emptyList())
        notificationSettings = repo.getNotificationSettings()
        profile = currentProfile
        readNotificationIds = runCatching { repo.getReadNotificationIds(currentProfile.id) }.getOrDefault(emptySet())
        dismissedNotificationIds = runCatching { repo.getDismissedNotificationIds(currentProfile.id) }.getOrDefault(emptySet())
        mutedPeople = runCatching { repo.getMutedPeople().map { it.id }.toSet() }.getOrDefault(emptySet())
        inAppBanner = null
        presence = emptyMap()
        chatActivities = emptyMap()
        stopAllTyping()
        sessions = boot.sessions
        posts = boot.posts
        people = boot.people
        val bootExhibitors = boot.partners.filter { it.hasBoothAssignment }
        if (bootExhibitors.isNotEmpty() && partners.isEmpty()) {
            partners = bootExhibitors
            bookmarkedPartnerIds = bootExhibitors.filter { it.bookmarked }.map { it.id }.toSet()
        }
        favorites = fav
        chats = loadedChats
        meetings = loadedMeetings
        loadRecommendations(force = true)
        loadPolls()
        loadPartners()
        loadAvailability()
        serverNotifications = runCatching { repo.getServerNotifications() }.getOrDefault(emptyList())
        notifiedServerIds = (repo.getSeenNotificationIds(currentProfile.id) + serverNotifications.map { it.id }).toSet()
        repo.saveSeenNotificationIds(currentProfile.id, notifiedServerIds)
        val usedCache = repo.consumeCacheFallback() || !repo.isNetworkAvailable() || isOffline
        if (usedCache) {
            isOffline = true
        } else {
            isOffline = false
            threads.clear()
            attachmentLoading.clear()
            chatAttachmentSending.clear()
            pendingForwards.clear()
            groupInfo.clear()
            groupLoading.clear()
            meetingOptions.clear()
            meetingOptionsLoading.clear()
            availableTablesBySlot.clear()
            availableTablesLoading.clear()
            activeAvailableTableNumbers = null
            lastSyncAt = currentMoscowClock()
            repo.saveLastSyncAt(lastSyncAt)
            warmChatCache()
        }
    }

    private fun warmChatCache() {
        if (isGuest) return
        val snapshot = chats.map { it.id to it.isGroup }
        if (snapshot.isEmpty()) return
        scope.launch {
            snapshot.forEach { (id, isGroup) ->
                if (isOffline) return@launch
                runCatching { repo.getMessages(id) }
                if (isGroup && !isOffline) runCatching { repo.getGroup(id) }
            }
        }
    }

    private suspend fun refreshPeopleQuietly() {
        if (isGuest || profile == null) return
        try {
            val boot = repo.loadBootstrap()
            if (!isGuest && profile != null) {
                sessions = boot.sessions
                posts = boot.posts
                people = boot.people
            }
        } catch (_: Exception) {
            // background refresh error keeps the current snapshot
        }
    }

    fun showLogin() {
        loginMethod = LoginMethod.ParticipantCode
        loginError = null
        authScreen = AuthScreen.Login
        authCandidates = emptyList()
        otpDemoCode = ""
        onboardingRequiresConsent = false
        onboardingNotice = null
        recoveryError = null
        resetRecoveryState()
        stage = AppStage.Login
    }

    fun backToWelcome() {
        loginError = null
        authScreen = AuthScreen.Login
        stage = AppStage.Welcome
    }

    fun selectLoginMethod(method: LoginMethod) {
        loginMethod = method
        loginError = null
        authCandidates = emptyList()
    }

    private fun isOnboardingRequiredError(error: Throwable): Boolean {
        val msg = error.message.orEmpty().lowercase()
        val is403 = error is ApiException && error.code == 403
        return "onboarding_required" in msg ||
            "onboarding required" in msg ||
            "завершите заполнение профиля" in msg ||
            "verify_email" in msg ||
            "email_verification_required" in msg ||
            "profile_completed" in msg ||
            "email_verified" in msg ||
            (is403 && "onboarding" in msg)
    }

    private fun isProfileMarkedOnboardingRequired(user: UserProfile): Boolean =
        user.role.equals("onboarding_required", ignoreCase = true) ||
            !user.profileCompleted ||
            !user.emailVerified

    private fun beginServerOnboardingFlow(user: UserProfile?, notice: String? = null) {
        if (user != null) {
            val normalized = normalizeUserProfile(user)
            profile = normalized
            onboardingEmailVerificationRequired = !normalized.emailVerified
            if (!normalized.emailVerified) {
                // P0-13: Avoid deadlocking in AuthScreen.Onboarding when email_verified=0.
                // Offer / launch the email OTP verification path first; once verified,
                // verifyOtp() seamlessly transitions to Onboarding (if profile incomplete) or Main.
                initOnboarding(normalized)
                onboardingRequiresConsent = !normalized.profileCompleted || normalized.consentAcceptedAt.isBlank()
                onboardingConsentAccepted = normalized.consentAcceptedAt.isNotBlank()
                val verifyNotice = notice ?: if (lang == "en") {
                    "Verify your email with a one-time code to continue"
                } else {
                    "Подтвердите электронную почту одноразовым кодом для завершения входа"
                }
                onboardingNotice = verifyNotice
                startOnboardingEmailVerification(normalized.email)
                return
            }
            onboardingRequiresConsent = true
            initOnboarding(normalized)
            onboardingConsentAccepted = normalized.consentAcceptedAt.isNotBlank()
            onboardingNotice = notice ?: "Заполните обязательные данные профиля и подтвердите согласие"
            onboardingStep = 0
            onboardingError = null
            loginError = null
            stage = AppStage.Login
            authScreen = AuthScreen.Onboarding
        } else {
            onboardingEmailVerificationRequired = true
            loginMethod = LoginMethod.EmailCode
            authScreen = AuthScreen.Login
            stage = AppStage.Login
            loginError = notice ?: "Для первого входа подтвердите почту и согласие на обработку данных"
        }
    }

    fun startOnboardingEmailVerification(emailOverride: String = "") {
        val targetEmail = emailOverride.trim()
            .ifBlank { draftEmail.trim() }
            .ifBlank { profile?.email.orEmpty().trim() }
        onboardingError = null
        loginError = null
        onboardingEmailVerificationRequired = true
        loginMethod = LoginMethod.EmailCode
        stage = AppStage.Login
        if (targetEmail.isNotBlank() && '@' in targetEmail) {
            draftEmail = targetEmail
            launchEmailCode(targetEmail, ignoreBusy = true)
        } else {
            authScreen = AuthScreen.Login
            loginError = if (lang == "en") {
                "Enter your registration email to verify your account with a one-time code"
            } else {
                "Введите почту, указанную при регистрации, чтобы подтвердить её кодом из письма"
            }
        }
    }

    fun login(participantCode: String) {
        val code = participantCode.trim()
        if (code.length != 6 || code.any { !it.isDigit() }) {
            loginError = "Введите 6-значный код участника"
            return
        }
        if (loginBusy) return
        scope.launch {
            loginBusy = true
            loginError = null
            try {
                val loggedIn = normalizeUserProfile(repo.loginByCode(code))
                profile = loggedIn
                loginBusy = false
                if (isProfileMarkedOnboardingRequired(loggedIn)) {
                    beginServerOnboardingFlow(loggedIn)
                    return@launch
                }
                stage = AppStage.Splash
                val load = async { loadRemoteData() }
                delay(1400)
                try {
                    load.await()
                    stage = AppStage.Main
                    tab = MainTab.Home
                    stack = emptyList()
                } catch (e: Exception) {
                    if (isOnboardingRequiredError(e)) {
                        val current = runCatching { repo.getProfile() }.getOrNull()?.let(::normalizeUserProfile) ?: loggedIn
                        beginServerOnboardingFlow(current)
                    } else {
                        repo.logout()
                        profile = null
                        stage = AppStage.Login
                        loginError = userErrorMessage(e, "Не удалось загрузить данные")
                    }
                }
            } catch (e: Exception) {
                loginBusy = false
                if (isOnboardingRequiredError(e)) {
                    val partial = runCatching { repo.getProfile() }.getOrNull()?.let(::normalizeUserProfile)
                    beginServerOnboardingFlow(partial)
                } else {
                    loginError = userErrorMessage(e, "Не удалось войти")
                }
            }
        }
    }

    fun loginByParticipantCode(participantCode: String) = login(participantCode)

    fun backToLoginScreen() {
        authScreen = AuthScreen.Login
        loginError = null
        otpDemoCode = ""
        authCandidates = emptyList()
        recoveryError = null
        resetRecoveryState()
    }

    fun startEmailCode(email: String) {
        launchEmailCode(email, ignoreBusy = false)
    }

    private fun launchEmailCode(email: String, ignoreBusy: Boolean) {
        val clean = email.trim()
        if (clean.isEmpty() || '@' !in clean) {
            loginError = "Введите почту, указанную при регистрации"
            return
        }
        if (loginBusy && !ignoreBusy) return
        scope.launch {
            loginBusy = true
            loginError = null
            authCandidates = emptyList()
            otpEmail = clean
            try {
                val items = repo.searchEmail(clean)
                when {
                    items.isEmpty() -> authScreen = AuthScreen.NoAccess
                    items.size == 1 -> requestPinNow(items.first().selectionId)
                    else -> {
                        authScreen = AuthScreen.Login
                        authCandidates = items
                    }
                }
            } catch (e: Exception) {
                authScreen = AuthScreen.Login
                loginError = userErrorMessage(e, "Не удалось найти участника")
            } finally {
                loginBusy = false
            }
        }
    }

    fun chooseAuthCandidate(candidate: AuthCandidate) {
        if (loginBusy) return
        scope.launch {
            loginBusy = true
            loginError = null
            try {
                requestPinNow(candidate.selectionId)
            } catch (e: Exception) {
                loginError = userErrorMessage(e, "Не удалось отправить код")
            } finally {
                loginBusy = false
            }
        }
    }

    private suspend fun requestPinNow(selectionId: String) {
        val challenge = repo.sendPin(selectionId)
        otpChallengeId = challenge.challengeId
        otpContact = challenge.contact
        otpDemoCode = challenge.demoCode
        loginError = null
        authScreen = AuthScreen.Otp
    }

    fun resendOtpCode() {
        if (loginBusy) return
        val email = otpEmail
        if (email.isBlank()) {
            loginError = "Не удалось определить почту. Вернитесь ко входу."
            return
        }
        scope.launch {
            loginBusy = true
            loginError = null
            try {
                val items = repo.searchEmail(email)
                val candidate = items.firstOrNull() ?: run {
                    loginError = "Участник не найден"
                    return@launch
                }
                requestPinNow(candidate.selectionId)
            } catch (e: Exception) {
                loginError = userErrorMessage(e, "Не удалось отправить код повторно")
            } finally {
                loginBusy = false
            }
        }
    }

    fun verifyOtp(code: String) {
        val clean = code.filter { it.isDigit() }.take(6)
        if (clean.length != 6) {
            loginError = "Введите 6-значный код"
            return
        }
        if (otpChallengeId.isBlank()) {
            loginError = "Код устарел. Запросите новый."
            return
        }
        if (loginBusy) return
        scope.launch {
            loginBusy = true
            loginError = null
            var delegated = false
            try {
                repo.verifyPin(otpChallengeId, clean)
                val details = normalizeUserProfile(repo.getProfile())
                profile = details
                onboardingEmailVerificationRequired = !details.emailVerified
                otpChallengeId = ""
                otpEmail = ""
                otpDemoCode = ""
                if (profileCompleteForMain(details) && !isProfileMarkedOnboardingRequired(details)) {
                    stage = AppStage.Splash
                    val load = async { loadRemoteData() }
                    delay(1500)
                    try {
                        load.await()
                        stage = AppStage.Main
                        tab = MainTab.Home
                        stack = emptyList()
                        authScreen = AuthScreen.Login
                    } catch (e: Exception) {
                        if (isOnboardingRequiredError(e)) {
                            delegated = true
                            loginBusy = false
                            beginServerOnboardingFlow(details)
                        } else {
                            repo.logout()
                            profile = null
                            stage = AppStage.Login
                            authScreen = AuthScreen.Login
                            loginError = userErrorMessage(e, "Не удалось загрузить данные")
                        }
                    }
                } else {
                    onboardingRequiresConsent = !details.profileCompleted || details.consentAcceptedAt.isBlank()
                    initOnboarding(details)
                    onboardingConsentAccepted = details.consentAcceptedAt.isNotBlank() || !onboardingRequiresConsent
                    onboardingStep = 0
                    onboardingError = null
                    authScreen = AuthScreen.Onboarding
                }
            } catch (e: Exception) {
                if (isOnboardingRequiredError(e)) {
                    val partial = runCatching { repo.getProfile() }.getOrNull()?.let(::normalizeUserProfile) ?: profile
                    delegated = true
                    loginBusy = false
                    beginServerOnboardingFlow(partial)
                } else {
                    loginError = userErrorMessage(e, "Неверный или просроченный код")
                }
            } finally {
                if (!delegated) loginBusy = false
            }
        }
    }

    private fun profileCompleteForMain(details: UserProfile): Boolean =
        details.profileCompleted &&
            details.emailVerified &&
            details.surname.isNotBlank() &&
            details.givenName.isNotBlank() &&
            details.category.isNotBlank() &&
            details.company.isNotBlank() &&
            details.position.isNotBlank()

    fun passwordLogin(email: String, password: String) {
        if (email.isBlank() || password.isBlank()) {
            loginError = "Введите почту и пароль"
            return
        }
        if (loginBusy) return
        scope.launch {
            loginBusy = true
            loginError = null
            try {
                val loggedIn = normalizeUserProfile(repo.passwordLogin(email, password))
                profile = loggedIn
                loginBusy = false
                if (isProfileMarkedOnboardingRequired(loggedIn)) {
                    beginServerOnboardingFlow(loggedIn)
                    return@launch
                }
                stage = AppStage.Splash
                val load = async { loadRemoteData() }
                delay(1400)
                try {
                    load.await()
                    stage = AppStage.Main
                    tab = MainTab.Home
                    stack = emptyList()
                    authScreen = AuthScreen.Login
                } catch (e: Exception) {
                    if (isOnboardingRequiredError(e)) {
                        val current = runCatching { repo.getProfile() }.getOrNull()?.let(::normalizeUserProfile) ?: loggedIn
                        beginServerOnboardingFlow(current)
                    } else {
                        repo.logout()
                        profile = null
                        stage = AppStage.Login
                        loginError = userErrorMessage(e, "Не удалось загрузить данные")
                    }
                }
            } catch (e: Exception) {
                loginBusy = false
                if (isOnboardingRequiredError(e)) {
                    val partial = runCatching { repo.getProfile() }.getOrNull()?.let(::normalizeUserProfile)
                    beginServerOnboardingFlow(partial)
                } else {
                    loginError = userErrorMessage(e, "Не удалось войти")
                }
            }
        }
    }

    private fun clearOnboardingDrafts() {
        onboardingStep = 0
        onboardingBusy = false
        onboardingError = null
        onboardingDone = false
        onboardingConsentAccepted = false
        onboardingRequiresConsent = false
        onboardingNotice = null
        onboardingEmailVerificationRequired = false
        draftEmail = ""
        draftSurname = ""
        draftGivenName = ""
        draftPatronymic = ""
        draftCategory = ""
        draftCompany = ""
        draftPosition = ""
        draftPhone = ""
        draftBio = ""
        draftInterests = emptyList()
    }

    private fun initOnboarding(profile: UserProfile) {
        val nameParts = profile.name.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
        draftEmail = profile.email
        draftSurname = profile.surname.ifBlank { nameParts.lastOrNull().orEmpty() }
        draftGivenName = profile.givenName.ifBlank { nameParts.firstOrNull().orEmpty() }
        draftPatronymic = profile.patronymic
        draftCategory = normalizeProfileCategory(profile.category.ifBlank { personCategory(profile.id).takeIf { it != "Участник" }.orEmpty() })
        draftCompany = profile.company
        draftPosition = profile.position
        draftPhone = profile.phone
        draftBio = profile.bio
        draftInterests = normalizeInterestTags(profile.interests, ru = lang != "en")
        onboardingConsentAccepted = !onboardingRequiresConsent
        onboardingNotice = null
        onboardingDone = false
    }

    fun onboardingBack() {
        if (onboardingBusy) return
        onboardingError = null
        when {
            onboardingStep > 0 -> onboardingStep -= 1
            else -> {
                scope.launch {
                    val completed = withTimeoutOrNull(2500L) {
                        runCatching { repo.logoutRemote() }.isSuccess
                    } ?: false
                    if (!completed) runCatching { repo.logout() }
                    profile = null
                    clearOnboardingDrafts()
                    otpContact = ""
                    otpDemoCode = ""
                    otpChallengeId = ""
                    otpEmail = ""
                    authScreen = AuthScreen.Login
                    authCandidates = emptyList()
                }
            }
        }
    }

    fun onboardingNext() {
        onboardingError = null
        when (onboardingStep) {
            0 -> {
                if (draftSurname.isBlank() || draftGivenName.isBlank()) {
                    onboardingError = "Укажите фамилию и имя"
                    return
                }
                if (draftCategory.isBlank()) {
                    onboardingError = "Выберите категорию участника"
                    return
                }
                if (onboardingRequiresConsent && !onboardingConsentAccepted) {
                    onboardingError = "Подтвердите согласие на обработку персональных данных"
                    return
                }
                onboardingStep = 1
            }
            1 -> {
                if (draftCompany.isBlank() || draftPosition.isBlank()) {
                    onboardingError = "Укажите организацию и должность"
                    return
                }
                onboardingStep = 2
            }
            2 -> onboardingStep = 3
            3 -> if (profile?.passwordSet == true) finishOnboarding(null) else onboardingStep = 4
            else -> Unit
        }
    }

    fun onboardingStepNext() {
        onboardingError = null
        when {
            onboardingStep == 3 && profile?.passwordSet == true -> finishOnboarding(null)
            onboardingStep < 4 -> onboardingStep += 1
        }
    }

    fun finishOnboarding(password: String?) {
        if (onboardingBusy) return
        val passwordAlreadySet = profile?.passwordSet == true
        // P3-06: Preserve leading/trailing whitespace in non-empty passwords to match passwordLogin & backend
        val cleanPassword = if (passwordAlreadySet || password.isNullOrEmpty()) "" else password
        if (cleanPassword.isNotEmpty() && (cleanPassword.length < 12 || cleanPassword.length > 128)) {
            onboardingError = "Пароль должен содержать 12–128 символов"
            return
        }
        if (onboardingRequiresConsent && !onboardingConsentAccepted) {
            onboardingStep = 0
            onboardingError = "Подтвердите согласие на обработку персональных данных"
            return
        }
        scope.launch {
            onboardingBusy = true
            onboardingError = null
            try {
                val consentFlag = if (onboardingConsentAccepted) true else null
                val normalizedInterests = normalizeInterestTags(draftInterests, ru = lang != "en")
                var updated = normalizeUserProfile(
                    repo.patchOwnProfile(
                        OwnProfilePatch(
                            surname = draftSurname.trim(),
                            givenName = draftGivenName.trim(),
                            patronymic = draftPatronymic.trim(),
                            category = draftCategory.trim(),
                            company = draftCompany.trim(),
                            position = draftPosition.trim(),
                            phone = draftPhone.trim(),
                            bio = draftBio.trim(),
                            interests = normalizedInterests,
                            consent = consentFlag,
                        ),
                    ),
                )
                if (cleanPassword.isNotEmpty() && !updated.passwordSet) {
                    updated = normalizeUserProfile(repo.setPassword(cleanPassword))
                }
                profile = updated
                onboardingDone = true
                onboardingRequiresConsent = false
                onboardingNotice = null
                onboardingBusy = false
                // P0-13: If email is still unverified, transition cleanly into email OTP verification instead of deadlocking
                if (!updated.emailVerified) {
                    onboardingEmailVerificationRequired = true
                    onboardingNotice = if (lang == "en") {
                        "Profile saved. Verify your email with a one-time code to continue."
                    } else {
                        "Профиль сохранён. Подтвердите почту одноразовым кодом из письма для входа."
                    }
                    startOnboardingEmailVerification(updated.email.ifBlank { draftEmail })
                    return@launch
                }
                stage = AppStage.Splash
                val load = async { loadRemoteData() }
                delay(1600)
                try {
                    load.await()
                    stage = AppStage.Main
                    tab = MainTab.Home
                    stack = emptyList()
                    authScreen = AuthScreen.Login
                } catch (e: Exception) {
                    if (isOnboardingRequiredError(e)) {
                        val current = runCatching { repo.getProfile() }.getOrNull()?.let(::normalizeUserProfile) ?: updated
                        if (!current.emailVerified) {
                            onboardingEmailVerificationRequired = true
                            onboardingNotice = "Профиль сохранён. Подтвердите почту одноразовым кодом из письма для входа."
                            startOnboardingEmailVerification(current.email.ifBlank { draftEmail })
                        } else {
                            beginServerOnboardingFlow(current)
                        }
                    } else {
                        stage = AppStage.Login
                        authScreen = AuthScreen.Onboarding
                        onboardingStep = if (updated.passwordSet) 3 else 4
                        onboardingError = userErrorMessage(e, "Не удалось загрузить данные")
                    }
                }
            } catch (e: Exception) {
                onboardingError = userErrorMessage(e, "Не удалось сохранить профиль")
            } finally {
                onboardingBusy = false
            }
        }
    }

    private fun resetRecoveryState() {
        recoveryStage = 0
        recoveryEmail = ""
        recoveryContact = ""
        recoveryDemoCode = ""
        recoveryMessage = null
    }

    fun openRecovery() {
        authScreen = AuthScreen.Recovery
        loginError = null
        recoveryError = null
        resetRecoveryState()
    }

    fun editRecoveryEmail() {
        if (recoveryBusy) return
        recoveryStage = 0
        recoveryError = null
        recoveryDemoCode = ""
    }

    fun requestPasswordReset(email: String) {
        val clean = email.trim()
        if (clean.isBlank() || '@' !in clean) {
            recoveryError = "Введите почту, указанную при регистрации"
            return
        }
        if (recoveryBusy) return
        scope.launch {
            recoveryBusy = true
            recoveryError = null
            try {
                val challenge = repo.requestPasswordReset(clean)
                recoveryEmail = clean
                recoveryContact = challenge.contact
                recoveryDemoCode = challenge.demoCode
                recoveryStage = 1
            } catch (e: Exception) {
                recoveryError = userErrorMessage(e, "Не удалось отправить код")
            } finally {
                recoveryBusy = false
            }
        }
    }

    fun confirmPasswordReset(code: String, password: String) {
        val cleanCode = code.filter { it.isDigit() }.take(6)
        if (cleanCode.length != 6) {
            recoveryError = "Введите 6-значный код из письма"
            return
        }
        if (password.length < 12) {
            recoveryError = "Пароль должен содержать 12–128 символов"
            return
        }
        if (recoveryBusy) return
        scope.launch {
            recoveryBusy = true
            recoveryError = null
            try {
                repo.confirmPasswordReset(recoveryEmail, cleanCode, password)
                recoveryStage = 2
                recoveryDemoCode = ""
            } catch (e: Exception) {
                recoveryError = userErrorMessage(e, "Не удалось изменить пароль")
            } finally {
                recoveryBusy = false
            }
        }
    }

    fun submitRecovery(surname: String, contact: String) {
        val cleanSurname = surname.trim()
        val cleanContact = contact.trim()
        if (cleanSurname.isBlank() || cleanContact.isBlank()) {
            recoveryError = if (lang == "en") {
                "Enter your surname and contact details"
            } else {
                "Укажите фамилию и контакт для связи"
            }
            return
        }
        if (recoveryBusy) return
        scope.launch {
            recoveryBusy = true
            recoveryError = null
            try {
                val raw = repo.submitRecovery(cleanSurname, cleanContact)
                val localized = localizeServerStatusMessage(
                    raw = raw,
                    ru = lang != "en",
                    fallback = if (lang == "en") {
                        "Organizer review requested"
                    } else {
                        "Запрос отправлен организаторам на проверку"
                    },
                )
                recoveryMessage = localized
                recoveryStage = 2
            } catch (e: Exception) {
                recoveryError = userErrorMessage(e, "Не удалось отправить запрос на восстановление")
            } finally {
                recoveryBusy = false
            }
        }
    }

    fun showAuthUnavailableHint() {
        showToast("Этот способ входа пока недоступен. Используйте «Код участника».")
    }

    fun enterGuest() {
        if (maintenance) return
        if (isOffline) {
            showToast("Нет подключения к интернету")
            return
        }
        scope.launch {
            try {
                refreshSystemConfig()
                if (maintenance) return@launch
                val boot = repo.loadPublicBootstrap()
                isGuest = true
                profile = null
                chats = emptyList()
                meetings = emptyList()
                favorites = emptyList()
                blockedUsers = emptyList()
                hiddenRecommendations = emptyList()
                accountSessions = emptyList()
                serverNotifications = emptyList()
                notifiedServerIds = emptySet()
                sessions = boot.sessions
                posts = boot.posts
                people = boot.people
                // P1-36: Never overwrite 23 exhibitor booths with archival 2026 media records from boot.partners
                partners = boot.partners.filter { it.hasBoothAssignment }
                bookmarkedPartnerIds = emptySet()
                recommendedMatches = emptyList()
                recResponse = RecPeopleResponse()
                showOnboarding = false
                clearOnboardingDrafts()
                qrBadge = null
                qrBadgeError = null
                qrContacts = emptyList()
                availabilitySlots = emptyList()
                availabilityUnavailableAll = false
                selectedMapPoiId = null
                _pendingAutoRoutePoiId.value = null
                bookedPartnerSlots = emptyList()
                polls = emptyList()
                loadPartners()
                threads.clear()
                groupInfo.clear()
                pendingForwards.clear()
                scheduleDate = ""
                scheduleTab = 1
                scheduleProgramQuery = ""
                scheduleProgramCategory = null
                scheduleProgramRoom = null
                scheduleChoices.clear()
                readNotificationIds = emptySet()
                dismissedNotificationIds = emptySet()
                mutedPeople = emptySet()
                inAppBanner = null
                presence = emptyMap()
                chatActivities = emptyMap()
                stopAllTyping()
                stack = emptyList()
                tab = MainTab.Home
                stage = AppStage.Splash
                delay(1200)
                stage = AppStage.Main
            } catch (e: Exception) {
                if (e is ApiException && e.code == 0) isOffline = true
                showErrorToast(e, "Не удалось открыть гостевой режим")
            }
        }
    }

    fun showGuestUnavailable() {
        showGuestPrompt()
    }

    fun showGuestPrompt(message: String = "Чтобы получить доступ, Вам необходимо авторизоваться") {
        guestPrompt = message
    }

    fun dismissGuestPrompt() {
        guestPrompt = null
    }

    fun openGuestLogin() {
        guestPrompt = null
        isGuest = false
        loginMethod = LoginMethod.ParticipantCode
        loginBusy = false
        loginError = null
        authCandidates = emptyList()
        otpContact = ""
        otpDemoCode = ""
        clearOnboardingDrafts()
        authScreen = AuthScreen.Login
        stage = AppStage.Login
    }

    private fun ensureWritable(): Boolean {
        if (!forumClosed) return true
        showToast("Саммит завершён: доступен только архив")
        return false
    }

    private fun requireAccount(): Boolean {
        if (!isGuest) return true
        showGuestPrompt()
        return false
    }

    fun showNotificationsHint() {
        showToast("Уведомления временно недоступны")
    }

    fun showBookingUnavailable() {
        showToast("Бронирование встреч подключим на следующем этапе")
    }

    fun showShareUnavailable() {
        showToast("Поделиться подключим после переноса всех экранов")
    }

    fun showSettingsUnavailable() {
        showToast("Настройки и редактирование профиля подключим на следующем этапе")
    }

    fun showReportUnavailable() {
        showToast("Жалобы и блокировки подключим на следующем этапе")
    }

    fun showMeetingDetailsUnavailable() {
        showToast("Подробная карточка встречи будет на следующем этапе")
    }

    fun showTableMapUnavailable() {
        showToast("Карта столов появится позже")
    }

    fun showEventSelected(isMeeting: Boolean) {
        showToast(if (isMeeting) "Встреча выбрана" else "Мероприятие выбрано")
    }

    fun showSupportUnavailable() {
        showToast("Поддержка: support@siriusbiotech.ru")
    }

    fun showAboutUnavailable() {
        showToast("Сириус.Биотех 2027 · ${repo.appVersionName()}")
    }

    fun showCatalogFiltersUnavailable() {
        showToast("Фильтры каталога подключим на следующем этапе")
    }

    fun showPhotoUnavailable() {
        showToast("Разворот фото подключим после переноса профиля")
    }

    fun showAvatarUploadUnavailable() {
        showToast("Не удалось выбрать фото")
    }

    fun showPhotoPickFailed() {
        showToast("Не удалось открыть изображение")
    }

    fun showGroupCreateUnavailable() {
        showToast("Создание групп подключим на следующем этапе")
    }

    fun showAttachUnavailable() {
        showToast("Вложения подключим на следующем этапе")
    }

    fun showChatMenuUnavailable() {
        showToast("Меню чата подключим на следующем этапе")
    }

    fun forgetLoginError() {
        loginError = null
    }

    fun updateServerUrl(url: String) {
        repo.setBaseUrl(url)
        serverUrl = repo.getBaseUrl()
        loginError = null
    }

    fun getSuggestedServerUrls(): List<String> = repo.getSuggestedBaseUrls()

    private fun handleUnauthorizedSession() {
        scope.launch {
            if (unauthorizedHandling || isGuest) return@launch
            if (profile == null && stage != AppStage.Main && stage != AppStage.Splash) return@launch
            unauthorizedHandling = true
            try {
                logoutSuspending()
                showToast("Сессия завершена. Войдите снова.")
            } finally {
                unauthorizedHandling = false
            }
        }
    }

    fun logout() {
        if (loggingOut) return
        scope.launch { logoutSuspending() }
    }

    suspend fun logoutSuspending() {
        if (loggingOut) return
        loggingOut = true
        stopAllTyping()
        try {
            val completed = withTimeoutOrNull(2500L) {
                runCatching { repo.logoutRemote() }.isSuccess
            } ?: false
            if (!completed) {
                runCatching { repo.logout() }
            }
        } finally {
            resetLocalStateAfterLogout()
            loggingOut = false
        }
    }

    private fun resetLocalStateAfterLogout() {
        profile = null
        isGuest = false
        toastMessage = null
        stopAllTyping()
        presence = emptyMap()
        chatActivities = emptyMap()
        dismissedNotificationIds = emptySet()
        mutedPeople = emptySet()
        inAppBanner = null
        serverNotifications = emptyList()
        notifiedServerIds = emptySet()
        outgoingQueue.clear()
        lastSyncAt = ""
        repo.clearLocalCache()
        sessions = emptyList()
        posts = emptyList()
        people = emptyList()
        favorites = emptyList()
        chats = emptyList()
        meetings = emptyList()
        notificationSettings = repo.getNotificationSettings()
        profileSaving = false
        profileError = null
        avatarUploading = false
        blockedUsers = emptyList()
        hiddenRecommendations = emptyList()
        accountSessions = emptyList()
        sessionsLoading = false
        settingsBusy = false
        settingsError = null
        deleteChallenge = null
        deleteBusy = false
        deleteError = null
        passwordSetupBusy = false
        passwordSetupError = null
        passwordChangeChallenge = null
        reportBusy = false
        reportError = null
        scheduleDate = ""
        scheduleTab = 0
        scheduleProgramQuery = ""
        scheduleProgramCategory = null
        scheduleProgramRoom = null
        scheduleChoices.clear()
        readNotificationIds = emptySet()
        threads.clear()
        attachmentBytes.clear()
        attachmentLoading.clear()
        chatAttachmentSending.clear()
        pendingForwards.clear()
        groupInfo.clear()
        groupLoading.clear()
        meetingOptions.clear()
        meetingOptionsLoading.clear()
        availableTablesBySlot.clear()
        availableTablesLoading.clear()
        activeAvailableTableNumbers = null
        checkedInMeetingIds = emptySet()
        meetingActionId = null
        bookingSubmitting = false
        bookingError = null
        meetingsTab = 0
        stack = emptyList()
        tab = MainTab.Home
        mapFocus = null
        selectedMapPoiId = null
        _pendingAutoRoutePoiId.value = null
        bookedPartnerSlots = emptyList()
        recLoadSeq += 1
        recLoadJob?.cancel()
        recLoadJob = null
        showOnboarding = false
        interestProfile = InterestProfile()
        recommendedMatches = emptyList()
        recResponse = RecPeopleResponse()
        recLoading = false
        savedRecIds = emptySet()
        icebreakersCache.clear()
        icebreakersLoading.clear()
        polls = emptyList()
        partners = emptyList()
        bookmarkedPartnerIds = emptySet()
        qrBadge = null
        qrBadgeError = null
        qrContacts = emptyList()
        availabilitySlots = emptyList()
        availabilityDailyCap = 6
        availabilityUnavailableAll = false
        availabilitySaving = false
        sessionRatingSubmitting = false
        sessionQaSubmitting = false
        sessionQaMap.clear()
        sessionRatingsMap.clear()
        localRecSys.reset()
        loginError = null
        authScreen = AuthScreen.Login
        authCandidates = emptyList()
        otpContact = ""
        otpDemoCode = ""
        otpChallengeId = ""
        otpEmail = ""
        clearOnboardingDrafts()
        loginMethod = LoginMethod.ParticipantCode
        recoveryBusy = false
        recoveryError = null
        resetRecoveryState()
        stage = AppStage.Welcome
    }

    fun selectTab(next: MainTab) {
        pendingForwards.clear()
        mapFocus = null
        selectedMapPoiId = null
        _pendingAutoRoutePoiId.value = null
        stack = emptyList()
        tab = next
    }

    fun goHome() {
        pendingForwards.clear()
        mapFocus = null
        selectedMapPoiId = null
        _pendingAutoRoutePoiId.value = null
        stack = emptyList()
        tab = MainTab.Home
    }

    fun openProgram() {
        scheduleTab = 1
        selectTab(MainTab.Schedule)
    }

    fun openMySchedule() {
        scheduleTab = 0
        selectTab(MainTab.Schedule)
    }

    fun openNewsFeed() {
        stack = stack + Route.NewsFeed
        refreshNews()
    }

    fun refreshNews() {
        if (newsRefreshing) return
        scope.launch {
            newsRefreshing = true
            try {
                val fresh = runCatching { repo.getNews() }.getOrDefault(emptyList())
                if (fresh.isNotEmpty()) {
                    posts = fresh
                } else {
                    val boot = if (isGuest || profile == null) repo.loadPublicBootstrap() else repo.loadBootstrap()
                    posts = boot.posts
                }
            } catch (e: Exception) {
                if (isConnectivityFailure(e)) isOffline = true
            } finally {
                newsRefreshing = false
            }
        }
    }

    fun openMeetingsHub() {
        peopleTab = 2
        meetingsTab = 0
        selectTab(MainTab.People)
    }

    fun openChats() {
        selectTab(MainTab.Chats)
    }

    fun openMap() {
        selectTab(MainTab.Map)
    }

    fun clearMapFocus() {
        mapFocus = null
        selectedMapPoiId = null
        _pendingAutoRoutePoiId.value = null
    }

    fun consumePendingAutoRoute() {
        _pendingAutoRoutePoiId.value = null
    }

    fun openMapWithRouteTo(
        poiId: String,
        title: String = "",
        subtitle: String = "",
        tableNumber: Int? = null,
    ) {
        val clean = poiId.trim()
        val resolvedId = MapVenueData.zoneById(clean)?.id
            ?: MapVenueData.resolvePoiForVenue(clean)
        val zone = MapVenueData.zoneById(resolvedId)
        selectedMapPoiId = resolvedId
        _pendingAutoRoutePoiId.value = resolvedId
        mapFocusCounter += 1
        mapFocus = MapFocusRequest(
            zoneId = resolvedId,
            tableNumber = tableNumber,
            title = title.ifBlank { zone?.name.orEmpty() },
            subtitle = subtitle.ifBlank { zone?.description.orEmpty() },
            returnStack = stack,
            nonce = mapFocusCounter,
        )
        pendingForwards.clear()
        stack = emptyList()
        tab = MainTab.Map
    }

    fun upcomingRouteSuggestions(): List<UpcomingRouteSuggestion> {
        data class Candidate(
            val suggestion: UpcomingRouteSuggestion,
            val startMs: Long,
            val endMs: Long,
            val kindOrder: Int,
            val dedupKey: String,
        )

        val me = profile?.id.orEmpty()
        val favoriteIds = favoriteSessionIds
        val candidates = mutableListOf<Candidate>()
        val coveredSlotKeys = mutableSetOf<String>()

        // 1. Enrolled or bookmarked schedule sessions
        sessions
            .filter { it.scheduled || it.id in favoriteIds }
            .forEach { session ->
                val poiId = MapVenueData.resolvePoiForVenue(
                    location = session.room,
                    fallbackKind = session.kind.ifBlank { "session" },
                )
                val poiMeta = MapVenueData.poiMetaById(poiId)
                val poiZone = MapVenueData.zoneById(poiId)
                val poiTitle = poiMeta?.shortName ?: poiZone?.name ?: session.room.ifBlank { "Конференц-зал" }
                val startMs = parseMoscowDateTimeMillis(session.date, session.startTime) ?: Long.MAX_VALUE
                val endMs = parseMoscowDateTimeMillis(session.date, session.endTime)
                    ?: if (startMs < Long.MAX_VALUE) startMs + 60L * 60_000L else Long.MAX_VALUE
                val timeLabel = listOf(
                    formatDayMonth(session.date).takeIf { it.isNotBlank() },
                    session.timeRange.ifBlank { session.startTime }.takeIf { it.isNotBlank() },
                ).filterNotNull().joinToString(", ")
                val venueLabel = session.room.ifBlank { poiTitle }
                val subtitle = session.speakerLine.ifBlank { session.primaryDirection }
                candidates += Candidate(
                    suggestion = UpcomingRouteSuggestion(
                        id = "session:${session.id}",
                        kind = "session",
                        title = session.title,
                        subtitle = subtitle,
                        timeLabel = timeLabel,
                        venueLabel = venueLabel,
                        poiId = poiId,
                        poiTitle = poiTitle,
                        autoStartRoute = true,
                    ),
                    startMs = startMs,
                    endMs = endMs,
                    kindOrder = 1,
                    dedupKey = "session:${session.id}",
                )
            }

        // 2. Confirmed, accepted, or pending 1:1 meetings (including server-backed booth meetings)
        meetings
            .filter { meeting ->
                meeting.status in setOf("accepted", "confirmed", "pending") &&
                    (me.isBlank() || meeting.ownerId == me || meeting.personId == me || meeting.ownerId.isBlank())
            }
            .forEach { meeting ->
                val poiId = MapVenueData.resolvePoiForVenue(
                    location = meeting.location.ifBlank { meeting.title },
                    fallbackKind = "meeting",
                )
                val poiMeta = MapVenueData.poiMetaById(poiId)
                val poiZone = MapVenueData.zoneById(poiId)
                val poiTitle = poiMeta?.shortName ?: poiZone?.name ?: "Партнеринг"
                val isBooth = poiId.startsWith("stand-")
                val otherId = if (meeting.ownerId == me) meeting.personId else meeting.ownerId
                val otherName = people.firstOrNull { it.id == otherId }?.name
                val statusHint = when (meeting.status) {
                    "accepted", "confirmed" -> "Подтверждена"
                    "pending" -> "Ожидает ответа"
                    else -> meeting.statusLabel
                }
                val startMs = meetingTargetMillis(meeting.startsAt) ?: Long.MAX_VALUE
                val endMs = if (startMs < Long.MAX_VALUE) startMs + 30L * 60_000L else Long.MAX_VALUE
                val timeLabel = listOf(
                    meeting.dayLabel.takeIf { it.isNotBlank() },
                    "${meeting.startClock}–${meeting.endClock}".takeIf { meeting.startClock.isNotBlank() },
                ).filterNotNull().joinToString(", ")
                val venueLabel = meeting.location.ifBlank { poiTitle }
                val title = meeting.title.ifBlank {
                    otherName?.let { "Встреча с $it" } ?: if (isBooth) "Встреча у стенда $poiTitle" else "Встреча 1:1"
                }
                val subtitle = listOfNotNull(
                    otherName?.takeIf { it.isNotBlank() },
                    statusHint.takeIf { it.isNotBlank() },
                ).joinToString(" · ")
                val dateIso = meeting.moscowDate
                if (dateIso.isNotBlank() && meeting.startClock.isNotBlank()) {
                    coveredSlotKeys += "$poiId|$dateIso|${meeting.startClock}"
                }
                candidates += Candidate(
                    suggestion = UpcomingRouteSuggestion(
                        id = "meeting:${meeting.id}",
                        kind = if (isBooth) "booth" else "meeting",
                        title = title,
                        subtitle = subtitle,
                        timeLabel = timeLabel,
                        venueLabel = venueLabel,
                        poiId = poiId,
                        poiTitle = poiTitle,
                        autoStartRoute = true,
                    ),
                    startMs = startMs,
                    endMs = endMs,
                    kindOrder = if (meeting.status == "pending") 2 else 0,
                    dedupKey = "meeting:${meeting.id}",
                )
            }

        // 3. Booked partner booth slots (covers offline/local booth bookings too, deduplicated against meetings)
        bookedPartnerSlots.forEach { slot ->
            val locationHint = slot.zoneId.ifBlank {
                slot.boothNumber?.let { "Стенд $it" } ?: slot.partnerName
            }
            val poiId = MapVenueData.resolvePoiForVenue(locationHint, fallbackKind = "booth")
            val slotKey = "$poiId|${slot.date.take(10)}|${slot.time.take(5)}"
            if (slotKey in coveredSlotKeys) return@forEach
            coveredSlotKeys += slotKey

            val poiMeta = MapVenueData.poiMetaById(poiId)
            val poiZone = MapVenueData.zoneById(poiId)
            val poiTitle = poiMeta?.shortName ?: poiZone?.name ?: slot.partnerName.ifBlank { "Выставочный стенд" }
            val startClock = slot.time.take(5).ifBlank { "10:00" }
            val startMs = parseMoscowDateTimeMillis(slot.date, startClock) ?: Long.MAX_VALUE
            val endMs = if (startMs < Long.MAX_VALUE) startMs + 15L * 60_000L else Long.MAX_VALUE
            val timeLabel = listOf(
                formatDayMonth(slot.date).takeIf { it.isNotBlank() },
                startClock,
            ).filterNotNull().joinToString(", ")
            val venueLabel = slot.boothNumber?.let { "Стенд № $it · $poiTitle" } ?: poiTitle
            candidates += Candidate(
                suggestion = UpcomingRouteSuggestion(
                    id = "booth:${slot.id}",
                    kind = "booth",
                    title = slot.partnerName.ifBlank { poiTitle },
                    subtitle = slot.topic.ifBlank { "Встреча 15 мин у стенда" },
                    timeLabel = timeLabel,
                    venueLabel = venueLabel,
                    poiId = poiId,
                    poiTitle = poiTitle,
                    autoStartRoute = true,
                ),
                startMs = startMs,
                endMs = endMs,
                kindOrder = 0,
                dedupKey = "booth:$slotKey",
            )
        }

        if (candidates.isEmpty()) return emptyList()
        val nowMs = currentMoscowMillis()
        // Show bottom route suggestion ONLY when an event or meeting is truly imminent
        // (currently ongoing or starting within the next 3 hours, measured in hours/minutes).
        val imminentWindowMs = 3L * 60L * 60_000L
        val ru = lang != "en"
        val imminent = candidates.filter { c ->
            c.startMs < Long.MAX_VALUE &&
                c.endMs > nowMs &&
                (c.startMs - nowMs) <= imminentWindowMs
        }
        if (imminent.isEmpty()) return emptyList()
        return imminent
            .sortedWith(
                compareBy<Candidate> { it.startMs }
                    .thenBy { it.kindOrder }
                    .thenBy { it.suggestion.title },
            )
            .distinctBy { it.dedupKey }
            .map { c ->
                val deltaMs = c.startMs - nowMs
                val relativeTime = when {
                    deltaMs <= 0L -> if (ru) "Идёт сейчас" else "Now"
                    else -> {
                        val remMin = ((deltaMs + 59_999L) / 60_000L).coerceAtLeast(1L)
                        if (remMin < 60L) {
                            if (ru) "Через $remMin мин" else "In $remMin min"
                        } else {
                            val h = remMin / 60L
                            val m = remMin % 60L
                            if (m == 0L) {
                                if (ru) "Через $h ч" else "In $h h"
                            } else {
                                if (ru) "Через $h ч $m мин" else "In $h h $m min"
                            }
                        }
                    }
                }
                c.suggestion.copy(timeLabel = relativeTime)
            }
    }

    fun openMapToPoi(poiId: String, title: String = "", subtitle: String = "") {
        val clean = poiId.trim()
        val zone = MapVenueData.zoneById(clean)
            ?: clean.filter { it.isDigit() }.takeIf { it.isNotEmpty() }?.let { MapVenueData.zoneById("stand-$it") }
            ?: MapVenueData.allZones.firstOrNull { z ->
                z.name.equals(clean, ignoreCase = true) ||
                    z.aliases.any { it.equals(clean, ignoreCase = true) }
            }
        val resolvedId = zone?.id ?: clean
        selectedMapPoiId = resolvedId
        mapFocusCounter += 1
        mapFocus = MapFocusRequest(
            zoneId = resolvedId,
            title = title.ifBlank { zone?.name.orEmpty() },
            subtitle = subtitle.ifBlank { zone?.description.orEmpty() },
            returnStack = stack,
            nonce = mapFocusCounter,
        )
        pendingForwards.clear()
        stack = emptyList()
        tab = MainTab.Map
    }

    fun openMapForSession(session: SessionItem) {
        val zone = MapVenueData.zoneForRoom(session.room, session.kind, session.category)
        selectedMapPoiId = zone.id
        mapFocusCounter += 1
        mapFocus = MapFocusRequest(
            zoneId = zone.id,
            title = session.title,
            subtitle = listOf(formatDayMonth(session.date), session.timeRange, zone.name).filter { it.isNotBlank() }.joinToString(", "),
            returnStack = stack,
            nonce = mapFocusCounter,
        )
        pendingForwards.clear()
        stack = emptyList()
        tab = MainTab.Map
    }

    fun openScheduleForZone(zone: MapZone) {
        scheduleTab = 1
        scheduleProgramQuery = ""
        scheduleProgramCategory = null
        scheduleProgramRoom = zone.name
        val matching = sessions
            .filter { MapVenueData.zoneForRoom(it.room, it.kind, it.category).id == zone.id }
            .sortedWith(compareBy<SessionItem> { it.date }.thenBy { it.startTime })
        if (matching.none { it.date == scheduleDate }) {
            scheduleDate = matching.firstOrNull()?.date
                ?: summitDayDates(sessions).firstOrNull().orEmpty()
        }
        pendingForwards.clear()
        mapFocus = null
        stack = emptyList()
        tab = MainTab.Schedule
    }

    fun openMapForMeeting(meeting: Meeting) {
        val table = Regex("""(?:стол|table)\s*[#-]?\s*(\d+)""", RegexOption.IGNORE_CASE)
            .find(meeting.tableId.ifBlank { meeting.location })
            ?.groupValues
            ?.getOrNull(1)
            ?.toIntOrNull()
            ?: Regex("""(?:стол|table)\s*[#-]?\s*(\d+)""", RegexOption.IGNORE_CASE)
                .find(meeting.location)
                ?.groupValues
                ?.getOrNull(1)
                ?.toIntOrNull()
        val resolvedId = MapVenueData.resolvePoiForVenue(
            location = meeting.location.ifBlank { meeting.title },
            fallbackKind = "meeting",
        )
        selectedMapPoiId = resolvedId
        mapFocusCounter += 1
        mapFocus = MapFocusRequest(
            zoneId = resolvedId,
            tableNumber = table,
            title = meeting.title,
            subtitle = listOf(meeting.dayLabel, meeting.startClock, meeting.location).filter { it.isNotBlank() }.joinToString(", "),
            returnStack = stack,
            nonce = mapFocusCounter,
        )
        pendingForwards.clear()
        stack = emptyList()
        tab = MainTab.Map
    }

    fun openPeopleSearch() {
        peopleTab = 0
        selectTab(MainTab.People)
    }

    fun openPeopleRecommendations() {
        peopleTab = 1
        selectTab(MainTab.People)
    }

    fun openPeopleMeetings() {
        peopleTab = 2
        meetingsTab = 0
        selectTab(MainTab.People)
    }

    fun openPost(id: String) { stack = stack + Route.PostDetail(id) }
    fun openSession(id: String) { stack = stack + Route.SessionDetail(id) }
    fun openSpeaker(name: String, personId: String? = null) { stack = stack + Route.Speaker(name, personId) }
    fun openPerson(id: String) { stack = stack + Route.PersonDetail(id) }
    fun openProfile() { stack = stack + Route.Profile }
    fun openEditProfile() {
        if (!requireAccount() || !ensureWritable()) return
        profileError = null
        stack = stack + Route.EditProfile
    }
    fun openContactVisibility() {
        if (!requireAccount() || !ensureWritable()) return
        profileError = null
        stack = stack + Route.ContactVisibility
    }
    fun openSettings() {
        profileError = null
        stack = stack + Route.Settings
    }
    fun saveOwnProfile(patch: OwnProfilePatch, successMessage: String, onSuccess: () -> Unit) {
        if (!requireAccount() || !ensureWritable()) return
        if (profileSaving) return
        scope.launch {
            profileSaving = true
            profileError = null
            try {
                val normalizedPatch = if (patch.interests != null) {
                    patch.copy(interests = normalizeInterestTags(patch.interests, ru = lang != "en"))
                } else {
                    patch
                }
                profile = normalizeUserProfile(repo.patchOwnProfile(normalizedPatch))
                refreshPeopleQuietly()
                showToast(successMessage)
                onSuccess()
            } catch (e: Exception) {
                profileError = userErrorMessage(e, "Не удалось сохранить профиль")
            } finally {
                profileSaving = false
            }
        }
    }

    fun uploadAvatar(photo: PickedPhoto) {
        if (!requireAccount() || !ensureWritable()) return
        if (avatarUploading) return
        scope.launch {
            avatarUploading = true
            try {
                profile = repo.uploadAvatar(photo.bytes, photo.mimeType)
                refreshPeopleQuietly()
                showToast("Фото профиля обновлено")
            } catch (e: Exception) {
                showErrorToast(e, "Не удалось загрузить фото")
            } finally {
                avatarUploading = false
            }
        }
    }

    fun openBlockedUsers() {
        stack = stack + Route.BlockedUsers
        scope.launch { runCatching { blockedUsers = repo.getBlockedUsers() } }
    }
    fun openHiddenRecommendations() {
        stack = stack + Route.HiddenRecommendations
        if (!isGuest && profile != null) {
            scope.launch { runCatching { hiddenRecommendations = repo.getHiddenRecommendations() } }
        }
    }
    fun openPrivacyPolicy() { stack = stack + Route.PrivacyPolicy }
    fun openSupport() { stack = stack + Route.Support }
    fun openNotificationSettings() { stack = stack + Route.NotificationSettings }
    fun openAboutApp() { stack = stack + Route.AboutApp }
    fun openSessions() {
        stack = stack + Route.Sessions
        loadSessions()
    }
    fun openDeleteAccount() {
        deleteChallenge = null
        deleteError = null
        stack = stack + Route.DeleteAccount
    }
    fun openPasswordSetup() {
        passwordSetupError = null
        passwordChangeChallenge = null
        stack = stack + Route.PasswordSetup
    }

    fun hideRecommendation(person: Person) {
        if (hiddenRecommendations.any { it.id == person.id }) return
        val before = hiddenRecommendations
        hiddenRecommendations = listOf(person) + before
        scope.launch {
            try {
                repo.hideRecommendation(person.id)
                showToast("Скрыто. Вернуть можно в настройках")
            } catch (e: Exception) {
                hiddenRecommendations = before
                showErrorToast(e, "Не удалось скрыть рекомендацию")
            }
        }
    }

    fun restoreRecommendation(personId: String) {
        val before = hiddenRecommendations
        hiddenRecommendations = before.filterNot { it.id == personId }
        localRecSys.clearHideEvent(personId)
        scope.launch {
            try {
                repo.restoreRecommendation(personId)
                loadRecommendations(force = true)
                showToast("Участник возвращён в рекомендации")
            } catch (e: Exception) {
                hiddenRecommendations = before
                showErrorToast(e, "Не удалось вернуть рекомендацию")
            }
        }
    }

    fun blockPerson(person: Person, onBlocked: () -> Unit = {}) {
        if (blockedUsers.any { it.id == person.id }) return
        scope.launch {
            try {
                repo.blockPerson(person.id)
                blockedUsers = listOf(person) + blockedUsers.filterNot { it.id == person.id }
                hiddenRecommendations = hiddenRecommendations.filterNot { it.id == person.id }
                refreshPeopleQuietly()
                runCatching { chats = repo.getChats().sortedByDescending { it.updatedAt } }
                showToast("Пользователь заблокирован")
                onBlocked()
            } catch (e: Exception) {
                showErrorToast(e, "Не удалось заблокировать пользователя")
            }
        }
    }

    fun unblockPerson(personId: String) {
        scope.launch {
            try {
                repo.unblockPerson(personId)
                blockedUsers = blockedUsers.filterNot { it.id == personId }
                refreshPeopleQuietly()
                showToast("Пользователь разблокирован")
            } catch (e: Exception) {
                showErrorToast(e, "Не удалось разблокировать пользователя")
            }
        }
    }

    fun submitReport(targetType: String, targetId: String, reason: String, comment: String, onSuccess: () -> Unit) {
        if (!requireAccount() || !ensureWritable()) return
        if (reportBusy) return
        if (reason.isBlank()) {
            reportError = "Выберите причину"
            return
        }
        scope.launch {
            reportBusy = true
            reportError = null
            try {
                repo.sendReport(targetType, targetId, reason, comment)
                reportBusy = false
                onSuccess()
            } catch (e: Exception) {
                reportBusy = false
                reportError = userErrorMessage(e, "Не удалось отправить жалобу")
            }
        }
    }
    fun clearReportError() { reportError = null }

    fun loadSessions() {
        if (sessionsLoading) return
        scope.launch {
            sessionsLoading = true
            settingsError = null
            try {
                accountSessions = repo.getSessions()
            } catch (e: Exception) {
                settingsError = userErrorMessage(e, "Не удалось загрузить сеансы")
            } finally {
                sessionsLoading = false
            }
        }
    }

    fun revokeSession(sessionId: String) {
        if (settingsBusy) return
        scope.launch {
            settingsBusy = true
            settingsError = null
            try {
                repo.revokeSession(sessionId)
                accountSessions = repo.getSessions()
                showToast("Сеанс завершён")
            } catch (e: Exception) {
                settingsError = userErrorMessage(e, "Не удалось завершить сеанс")
            } finally {
                settingsBusy = false
            }
        }
    }

    fun revokeOtherSessions() {
        if (settingsBusy) return
        scope.launch {
            settingsBusy = true
            settingsError = null
            try {
                repo.revokeOtherSessions()
                accountSessions = repo.getSessions()
                showToast("Другие сеансы завершены")
            } catch (e: Exception) {
                settingsError = userErrorMessage(e, "Не удалось завершить сеансы")
            } finally {
                settingsBusy = false
            }
        }
    }

    fun updateNotificationSettings(settings: NotificationSettings) {
        notificationSettings = settings
        repo.saveNotificationSettings(settings)
    }

    fun setPasswordFromSettings(password: String) {
        if (passwordSetupBusy) return
        if (password.length < 12) {
            passwordSetupError = "Пароль должен содержать 12–128 символов"
            return
        }
        scope.launch {
            passwordSetupBusy = true
            passwordSetupError = null
            try {
                profile = repo.setPassword(password)
                passwordSetupBusy = false
                showToast("Пароль установлен")
                if (stack.isNotEmpty()) stack = stack.dropLast(1)
            } catch (e: Exception) {
                passwordSetupBusy = false
                passwordSetupError = userErrorMessage(e, "Не удалось установить пароль")
            }
        }
    }

    fun requestPasswordChangeCode() {
        if (passwordSetupBusy) return
        scope.launch {
            passwordSetupBusy = true
            passwordSetupError = null
            try {
                passwordChangeChallenge = repo.requestPasswordChangeCode()
            } catch (e: Exception) {
                passwordSetupError = userErrorMessage(e, "Не удалось отправить код")
            } finally {
                passwordSetupBusy = false
            }
        }
    }

    fun changePasswordWithCode(code: String, password: String) {
        if (passwordSetupBusy) return
        if (password.length < 12) {
            passwordSetupError = "Пароль должен содержать 12–128 символов"
            return
        }
        scope.launch {
            passwordSetupBusy = true
            passwordSetupError = null
            try {
                profile = repo.changePasswordWithCode(code, password)
                passwordChangeChallenge = null
                passwordSetupBusy = false
                showToast("Пароль изменён")
                if (stack.isNotEmpty()) stack = stack.dropLast(1)
            } catch (e: Exception) {
                passwordSetupBusy = false
                passwordSetupError = userErrorMessage(e, "Не удалось изменить пароль")
            }
        }
    }

    fun resetPasswordChangeCode() {
        passwordChangeChallenge = null
        passwordSetupError = null
    }

    fun clearPasswordSetupError() { passwordSetupError = null }

    fun requestDeleteAccountCode() {
        if (deleteBusy) return
        scope.launch {
            deleteBusy = true
            deleteError = null
            try {
                deleteChallenge = repo.requestAccountDeletion()
            } catch (e: Exception) {
                deleteError = userErrorMessage(e, "Не удалось отправить код")
            } finally {
                deleteBusy = false
            }
        }
    }

    fun confirmDeleteAccount(code: String) {
        if (deleteBusy) return
        if (code.length != 6) {
            deleteError = "Введите 6-значный код"
            return
        }
        scope.launch {
            deleteBusy = true
            deleteError = null
            try {
                repo.confirmAccountDeletion(code)
                deleteBusy = false
                deleteChallenge = null
                logoutSuspending()
                showToast("Аккаунт удалён")
            } catch (e: Exception) {
                deleteBusy = false
                deleteError = userErrorMessage(e, "Неверный или просроченный код")
            }
        }
    }

    fun appVersionName(): String = repo.appVersionName()
    fun appVersionCode(): Long = repo.appVersionCode()

    fun openNotifications() { stack = stack + Route.Notifications }
    fun openChat(chatId: String) {
        if (chats.firstOrNull { it.id == chatId }?.isGroup == true) openGroupChat(chatId)
        else stack = stack + Route.ChatDetail(chatId)
    }
    fun openGroupChat(groupId: String) {
        val previous = stack.dropLast(1).lastOrNull()
        if (previous is Route.GroupChat && previous.groupId == groupId) stack = stack.dropLast(1)
        else stack = stack + Route.GroupChat(groupId)
    }
    fun openGroupInfo(groupId: String) {
        stack = stack + Route.GroupInfo(groupId)
        loadGroup(groupId)
    }
    fun isChatReadOnly(chatId: String): Boolean =
        chats.firstOrNull { it.id == chatId }?.readOnly == true

    private fun ensureChatWritable(chatId: String): Boolean {
        if (!isChatReadOnly(chatId)) return true
        val isGroup = chats.firstOrNull { it.id == chatId }?.isGroup == true
        showToast(
            if (lang == "en") {
                if (isGroup) "You left this group — chat history is read-only" else "This chat is read-only"
            } else {
                if (isGroup) "Вы покинули эту группу — чат доступен только для чтения" else "Чат доступен только для чтения"
            },
        )
        return false
    }

    fun openGroupEditor(groupId: String? = null) {
        if (!requireAccount() || !ensureWritable()) return
        if (groupId != null && !ensureChatWritable(groupId)) return
        groupError = null
        stack = stack + Route.GroupEditor(groupId)
        if (groupId != null) loadGroup(groupId)
    }
    fun openGroupSettings(groupId: String) {
        if (!ensureChatWritable(groupId)) return
        stack = stack + Route.GroupSettings(groupId)
        loadGroup(groupId)
    }
    fun openGroupAddMembers(groupId: String) {
        if (!requireAccount() || !ensureWritable() || !ensureChatWritable(groupId)) return
        groupError = null
        stack = stack + Route.GroupAddMembers(groupId)
        loadGroup(groupId)
    }
    fun clearGroupError() { groupError = null }

    fun loadGroup(groupId: String) {
        if (isChatReadOnly(groupId)) {
            groupLoading[groupId] = false
            return
        }
        scope.launch {
            groupLoading[groupId] = true
            try {
                groupInfo[groupId] = repo.getGroup(groupId)
                groupError = null
            } catch (e: Exception) {
                groupError = userErrorMessage(e, "Не удалось загрузить группу")
            } finally {
                groupLoading[groupId] = false
            }
        }
    }

    fun createGroup(title: String, description: String, memberIds: List<String>, photo: PickedPhoto?, onCreated: (GroupInfo) -> Unit) {
        if (!requireAccount() || !ensureWritable()) return
        if (groupActionBusy) return
        scope.launch {
            groupActionBusy = true
            groupError = null
            try {
                var group = repo.createGroup(title, description, memberIds)
                if (photo != null) {
                    val updated = runCatching { repo.uploadGroupAvatar(group.id, photo.bytes, photo.mimeType) }.getOrNull()
                    if (updated != null) group = updated else showToast("Группа создана, но фото не загрузилось")
                }
                groupInfo[group.id] = group
                threads[group.id] = emptyList()
                refreshChatsQuietly()
                stack = stack.dropLastWhile { it is Route.GroupEditor } + Route.GroupChat(group.id)
                onCreated(group)
            } catch (e: Exception) {
                groupError = userErrorMessage(e, "Не удалось создать группу")
            } finally {
                groupActionBusy = false
            }
        }
    }

    fun updateGroup(groupId: String, title: String, description: String, photo: PickedPhoto?, onUpdated: () -> Unit) {
        if (!requireAccount() || !ensureWritable() || !ensureChatWritable(groupId)) return
        if (groupActionBusy) return
        scope.launch {
            groupActionBusy = true
            groupError = null
            try {
                var group = repo.updateGroup(groupId, title, description)
                if (photo != null) {
                    val updated = runCatching { repo.uploadGroupAvatar(groupId, photo.bytes, photo.mimeType) }.getOrNull()
                    if (updated != null) group = updated else showToast("Изменения сохранены, но фото не загрузилось")
                }
                groupInfo[groupId] = group
                refreshChatsQuietly()
                refreshThread(groupId)
                showToast("Группа обновлена")
                onUpdated()
            } catch (e: Exception) {
                groupError = userErrorMessage(e, "Не удалось сохранить группу")
            } finally {
                groupActionBusy = false
            }
        }
    }

    fun updateGroupPermissions(groupId: String, permissions: GroupPermissions) {
        if (!requireAccount() || !ensureWritable() || !ensureChatWritable(groupId)) return
        if (groupActionBusy) return
        scope.launch {
            groupActionBusy = true
            groupError = null
            try {
                val group = repo.updateGroupPermissions(groupId, permissions)
                groupInfo[groupId] = group
                refreshThread(groupId)
                showToast("Настройки доступа сохранены")
            } catch (e: Exception) {
                groupError = userErrorMessage(e, "Не удалось сохранить настройки доступа")
                showToast(groupError ?: "Не удалось сохранить настройки доступа")
            } finally {
                groupActionBusy = false
            }
        }
    }

    fun addGroupMembers(groupId: String, personIds: List<String>, onUpdated: () -> Unit = {}) {
        if (!requireAccount() || !ensureWritable() || !ensureChatWritable(groupId)) return
        if (groupActionBusy || personIds.isEmpty()) return
        scope.launch {
            groupActionBusy = true
            groupError = null
            try {
                val group = repo.addGroupMembers(groupId, personIds)
                groupInfo[groupId] = group
                refreshChatsQuietly()
                refreshThread(groupId)
                showToast("Участники добавлены")
                onUpdated()
            } catch (e: Exception) {
                groupError = userErrorMessage(e, "Не удалось добавить участников")
                showToast(groupError ?: "Не удалось добавить участников")
            } finally {
                groupActionBusy = false
            }
        }
    }

    fun updateGroupMemberRole(groupId: String, personId: String, role: String) {
        if (!requireAccount() || !ensureWritable() || !ensureChatWritable(groupId)) return
        if (groupActionBusy) return
        scope.launch {
            groupActionBusy = true
            try {
                groupInfo[groupId] = repo.updateGroupMemberRole(groupId, personId, role)
                refreshThread(groupId)
            } catch (e: Exception) {
                showErrorToast(e, "Не удалось изменить роль")
            } finally {
                groupActionBusy = false
            }
        }
    }

    fun removeGroupMember(groupId: String, personId: String) {
        if (!requireAccount() || !ensureWritable() || !ensureChatWritable(groupId)) return
        if (groupActionBusy) return
        scope.launch {
            groupActionBusy = true
            try {
                groupInfo[groupId] = repo.removeGroupMember(groupId, personId)
                refreshChatsQuietly()
                refreshThread(groupId)
                showToast("Участник удалён")
            } catch (e: Exception) {
                showErrorToast(e, "Не удалось удалить участника")
            } finally {
                groupActionBusy = false
            }
        }
    }

    fun leaveGroup(groupId: String) {
        if (!requireAccount() || !ensureWritable() || !ensureChatWritable(groupId)) return
        if (groupActionBusy) return
        scope.launch {
            groupActionBusy = true
            try {
                repo.leaveGroup(groupId)
                cleanupLeftGroup(groupId)
                showToast("Вы вышли из группы")
            } catch (e: Exception) {
                showErrorToast(e, "Не удалось покинуть группу")
            } finally {
                groupActionBusy = false
            }
        }
    }

    fun deleteGroup(groupId: String) {
        if (!requireAccount() || !ensureWritable() || !ensureChatWritable(groupId)) return
        if (groupActionBusy) return
        scope.launch {
            groupActionBusy = true
            try {
                repo.deleteGroup(groupId)
                cleanupLeftGroup(groupId)
                showToast("Группа удалена")
            } catch (e: Exception) {
                showErrorToast(e, "Не удалось удалить группу")
            } finally {
                groupActionBusy = false
            }
        }
    }

    private fun cleanupLeftGroup(groupId: String) {
        groupInfo.remove(groupId)
        groupLoading.remove(groupId)
        threads.remove(groupId)
        pendingForwards.remove(groupId)
        chats = chats.filterNot { it.id == groupId }
        stack = emptyList()
        tab = MainTab.Chats
        scope.launch { refreshChatsQuietly() }
    }

    fun refreshAll() {
        refreshAllInternal(showToast = true)
    }

    private fun refreshAllInternal(showToast: Boolean) {
        if (refreshing) return
        scope.launch {
            refreshing = true
            try {
                if (isGuest || profile == null) {
                    val boot = repo.loadPublicBootstrap()
                    if (isGuest || profile == null) {
                        sessions = boot.sessions
                        posts = boot.posts
                        val bootExhibitors = boot.partners.filter { it.hasBoothAssignment }
                        if (bootExhibitors.isNotEmpty() && partners.isEmpty()) partners = bootExhibitors
                        loadPartners()
                        val usedCache = repo.consumeCacheFallback() || !repo.isNetworkAvailable()
                        isOffline = usedCache
                        if (!usedCache) {
                            lastSyncAt = currentMoscowClock()
                            repo.saveLastSyncAt(lastSyncAt)
                        }
                    }
                    return@launch
                }
                val boot = repo.loadBootstrap()
                val currentProfile = normalizeUserProfile(repo.getProfile())
                val fav = runCatching { repo.getFavorites() }.getOrNull()
                val loadedChats = runCatching { repo.getChats() }.getOrNull()
                val loadedMeetings = runCatching { repo.getMeetings() }.getOrNull()
                val hidden = runCatching { repo.getHiddenRecommendations() }.getOrNull()
                val blocked = runCatching { repo.getBlockedUsers() }.getOrNull()
                val sessionsList = runCatching { repo.getSessions() }.getOrNull()
                if (isGuest || profile == null) return@launch
                profile = currentProfile
                sessions = boot.sessions
                posts = boot.posts
                people = boot.people
                val bootExhibitors = boot.partners.filter { it.hasBoothAssignment }
                if (bootExhibitors.isNotEmpty() && partners.isEmpty()) partners = bootExhibitors
                if (fav != null) favorites = fav
                if (loadedChats != null) chats = loadedChats.sortedByDescending { it.updatedAt }
                if (loadedMeetings != null) meetings = loadedMeetings
                if (hidden != null) hiddenRecommendations = hidden
                if (blocked != null) blockedUsers = blocked
                if (sessionsList != null) accountSessions = sessionsList
                loadRecommendations(force = true)
                loadPolls()
                loadPartners()
                val usedCache = repo.consumeCacheFallback() || !repo.isNetworkAvailable()
                if (usedCache) {
                    isOffline = true
                } else {
                    val openGroup = currentRoute
                    if (openGroup is Route.GroupChat && groupInfo.containsKey(openGroup.groupId) && !isChatReadOnly(openGroup.groupId)) {
                        runCatching { repo.getGroup(openGroup.groupId) }.getOrNull()?.let { groupInfo[openGroup.groupId] = it }
                    }
                    isOffline = false
                    lastSyncAt = currentMoscowClock()
                    repo.saveLastSyncAt(lastSyncAt)
                    warmChatCache()
                    refreshServerNotifications()
                    flushOutgoingQueue()
                }
            } catch (e: Exception) {
                if (e is ApiException && e.code == 401) {
                    if (!isGuest) {
                        handleUnauthorizedSession()
                        if (showToast) showToast("Сессия завершена. Войдите снова.")
                    }
                    return@launch
                }
                if (isOnboardingRequiredError(e)) {
                    val current = runCatching { repo.getProfile() }.getOrNull()?.let(::normalizeUserProfile) ?: profile
                    beginServerOnboardingFlow(current)
                    return@launch
                }
                if (e is ApiException && e.code == 0) isOffline = true
                if (showToast) showErrorToast(e, "Не удалось обновить данные")
            } finally {
                refreshing = false
            }
        }
    }

    fun openBooking(personId: String) {
        if (!requireAccount() || !ensureWritable()) return
        bookingError = null
        stack = stack + Route.Booking(personId)
    }
    fun openMeeting(meetingId: String) {
        stack = stack + Route.MeetingDetail(meetingId, fromSuccess = false)
    }
    fun openMeetingFromSuccess(meetingId: String) {
        stack = listOf(Route.MeetingDetail(meetingId, fromSuccess = true))
    }
    fun openCounterOffer(meetingId: String) {
        bookingError = null
        stack = stack + Route.CounterOffer(meetingId)
    }
    fun backToMeetingsOutgoing() {
        stack = emptyList()
        tab = MainTab.People
        peopleTab = 2
        meetingsTab = 1
    }
    fun clearBookingError() { bookingError = null }

    fun canHandleBack(): Boolean = when (stage) {
        AppStage.Login -> true
        AppStage.Main -> showOnboarding || stack.isNotEmpty() || tab != MainTab.Home
        else -> false
    }

    fun handleBack() {
        when (stage) {
            AppStage.Login -> when (authScreen) {
                AuthScreen.Login -> backToWelcome()
                AuthScreen.Otp, AuthScreen.NoAccess, AuthScreen.Recovery -> backToLoginScreen()
                AuthScreen.Onboarding -> onboardingBack()
            }
            AppStage.Main -> {
                val route = currentRoute
                when {
                    route is Route.MicroOnboarding -> {
                        showOnboarding = false
                        stack = stack.dropLast(1)
                    }
                    showOnboarding -> {
                        showOnboarding = false
                    }
                    route is Route.MeetingDetail && route.fromSuccess -> backToMeetingsOutgoing()
                    route is Route.BookingSuccess -> backToMeetingsOutgoing()
                    stack.isNotEmpty() -> {
                        if (route is Route.ChatDetail) pendingForwards.remove(route.chatId)
                        if (route is Route.GroupChat) pendingForwards.remove(route.groupId)
                        stack = stack.dropLast(1)
                    }
                    tab != MainTab.Home -> {
                        val focus = mapFocus
                        if (tab == MainTab.Map && focus != null && focus.returnStack.isNotEmpty()) {
                            mapFocus = null
                            selectedMapPoiId = null
                            _pendingAutoRoutePoiId.value = null
                            stack = focus.returnStack
                        } else {
                            pendingForwards.clear()
                            mapFocus = null
                            selectedMapPoiId = null
                            _pendingAutoRoutePoiId.value = null
                            tab = MainTab.Home
                        }
                    }
                }
            }
            else -> Unit
        }
    }

    fun consumeToast() {
        toastMessage = null
    }

    private fun isAuthRequiredMessage(message: String): Boolean {
        val lower = message.trim().lowercase()
        return lower == "bearer token required" ||
            "bearer token" in lower ||
            lower == "unauthorized" ||
            lower == "authentication required" ||
            lower.startsWith("authentication required") ||
            lower.startsWith("session expired") ||
            lower == "invalid or expired token"
    }

    private fun normalizeToastMessage(message: String): String {
        val trimmed = message.trim()
        if (trimmed.isEmpty()) return ""
        val ru = lang != "en"
        if (isAuthRequiredMessage(trimmed)) {
            return if (ru) "Требуется повторный вход в аккаунт" else "Please sign in again"
        }
        return if (ru) localizeUserFacingError(trimmed, ru = true, fallback = trimmed) else trimmed
    }

    private fun userErrorMessage(e: Throwable, fallback: String): String {
        val ru = lang != "en"
        if (e is ApiException && e.code == 401) {
            return if (ru) "Требуется повторный вход в аккаунт" else "Please sign in again"
        }
        val raw = e.message?.trim().orEmpty()
        if (raw.isBlank()) return fallback
        return localizeUserFacingError(raw, ru = ru, fallback = fallback).ifBlank { fallback }
    }

    private fun showToast(message: String) {
        val normalized = normalizeToastMessage(message)
        if (normalized.isBlank()) return
        toastMessage = normalized
        toastId += 1
    }

    private fun showErrorToast(e: Throwable, fallback: String) {
        showToast(userErrorMessage(e, fallback))
    }

    private fun persistReadNotificationIds() {
        val userId = profile?.id?.takeIf { it.isNotBlank() && !isGuest } ?: return
        repo.saveReadNotificationIds(userId, readNotificationIds)
    }

    private fun sessionDefaultScheduled(session: SessionItem, favoriteItems: List<FavoriteRef>): Boolean =
        session.matchesDirection || favoriteItems.any { it.kind == "sessions" && it.itemId == session.id }

    private fun applyScheduleState(session: SessionItem, favoriteItems: List<FavoriteRef>): SessionItem =
        session.copy(scheduled = session.scheduleOverride ?: sessionDefaultScheduled(session, favoriteItems))

    fun toggleFavorite(sessionId: String) {
        if (!requireAccount() || !ensureWritable()) return
        val before = favorites
        val beforeSessions = sessions
        val exists = before.any { it.kind == "sessions" && it.itemId == sessionId }
        val next = if (exists) {
            before.filterNot { it.kind == "sessions" && it.itemId == sessionId }
        } else {
            before + FavoriteRef("sessions", sessionId)
        }
        favorites = next
        sessions = sessions.map { if (it.id == sessionId) applyScheduleState(it, next) else it }
        scope.launch {
            try {
                repo.saveFavorites(next)
            } catch (e: Exception) {
                favorites = before
                sessions = beforeSessions
                showErrorToast(e, "Не удалось сохранить избранное")
            }
        }
    }

    fun toggleSessionScheduled(sessionId: String) {
        if (!requireAccount() || !ensureWritable()) return
        val current = sessions.firstOrNull { it.id == sessionId } ?: return
        val before = sessions
        val desired = !current.scheduled
        sessions = sessions.map {
            if (it.id == sessionId) it.copy(scheduled = desired, scheduleOverride = desired) else it
        }
        scope.launch {
            try {
                val updated = repo.setSessionScheduled(sessionId, desired)
                sessions = sessions.map { if (it.id == sessionId) updated else it }
            } catch (e: Exception) {
                sessions = before
                showErrorToast(e, "Не удалось изменить расписание")
            }
        }
    }

    private fun clockMinutes(value: String): Int? {
        val parts = value.trim().split(":")
        val hour = parts.getOrNull(0)?.toIntOrNull() ?: return null
        val minute = parts.getOrNull(1)?.toIntOrNull() ?: return null
        return hour * 60 + minute
    }

    private fun minutesOverlap(aStart: Int?, aEnd: Int?, bStart: Int?, bEnd: Int?): Boolean {
        if (aStart == null || aEnd == null || bStart == null || bEnd == null) return false
        return aStart < bEnd && bStart < aEnd
    }

    fun scheduleConflictsFor(
        date: String,
        startClock: String,
        endClock: String,
        excludeMeetingId: String? = null,
    ): List<ScheduleConflictItem> {
        val start = clockMinutes(startClock) ?: return emptyList()
        val end = clockMinutes(endClock) ?: return emptyList()
        val me = profile?.id.orEmpty()
        val found = mutableListOf<Pair<Int, ScheduleConflictItem>>()
        sessions.forEach { session ->
            if (session.date == date && session.scheduled) {
                val sStart = clockMinutes(session.startTime)
                val sEnd = clockMinutes(session.endTime)
                if (minutesOverlap(start, end, sStart, sEnd)) {
                    found += (sStart ?: Int.MAX_VALUE) to ScheduleConflictItem(
                        title = session.title,
                        timeLabel = "${session.startTime}–${session.endTime}",
                        isMeeting = false,
                    )
                }
            }
        }
        meetings.forEach { meeting ->
            if (
                meeting.id != excludeMeetingId &&
                meeting.status == "accepted" &&
                (meeting.ownerId == me || meeting.personId == me) &&
                meeting.moscowDate == date
            ) {
                val mStart = clockMinutes(meeting.startClock)
                val mEnd = clockMinutes(meeting.endClock)
                if (minutesOverlap(start, end, mStart, mEnd)) {
                    found += (mStart ?: Int.MAX_VALUE) to ScheduleConflictItem(
                        title = meeting.title,
                        timeLabel = "${meeting.startClock}–${meeting.endClock}",
                        isMeeting = true,
                    )
                }
            }
        }
        return found.sortedBy { it.first }.map { it.second }
    }

    fun respondMeeting(meetingId: String, status: String) {
        if (meetingActionId != null) return
        scope.launch {
            meetingActionId = meetingId
            try {
                val updated = repo.patchMeeting(meetingId, status)
                meetings = meetings.map { if (it.id == meetingId) updated else it }
                refreshPeopleQuietly()
                showToast(
                    when (status) {
                        "accepted" -> "Встреча принята"
                        "declined" -> "Встреча отклонена"
                        "cancelled" -> "Встреча отменена"
                        else -> "Статус обновлён"
                    }
                )
            } catch (e: Exception) {
                showErrorToast(e, "Не удалось обновить встречу")
            } finally {
                meetingActionId = null
            }
        }
    }

    fun cancelScheduledMeeting(meetingId: String, reason: String, onSuccess: () -> Unit) {
        val clean = reason.trim()
        if (clean.isEmpty()) {
            showToast("Укажите причину отмены")
            return
        }
        if (meetingActionId != null) return
        scope.launch {
            meetingActionId = meetingId
            try {
                val updated = repo.patchMeeting(meetingId, "cancelled", clean)
                meetings = meetings.map { if (it.id == meetingId) updated else it }
                refreshPeopleQuietly()
                showToast("Встреча отменена")
                onSuccess()
            } catch (e: Exception) {
                showErrorToast(e, "Не удалось отменить встречу")
            } finally {
                meetingActionId = null
            }
        }
    }

    fun loadMeetingOptions(personId: String, force: Boolean = false) {
        if (personId.isBlank()) return
        if (!force && meetingOptions.containsKey(personId)) return
        if (meetingOptionsLoading[personId] == true) return
        scope.launch {
            meetingOptionsLoading[personId] = true
            try {
                meetingOptions[personId] = repo.getMeetingOptions(personId)
            } catch (e: Exception) {
                showErrorToast(e, "Не удалось загрузить свободные слоты")
            } finally {
                meetingOptionsLoading[personId] = false
            }
        }
    }

    fun availableTablesSlotKey(date: String, time: String): String =
        "${date.take(10)}|${time.take(5)}"

    fun availableTablesFor(date: String, time: String): List<MeetingTableSlot>? =
        availableTablesBySlot[availableTablesSlotKey(date, time)]

    private fun normalizeServerTables(slots: List<MeetingTableSlot>): List<MeetingTableSlot> {
        if (slots.any { !it.available }) {
            return slots.sortedBy { it.tableNumber ?: Int.MAX_VALUE }
        }
        val byNumber = slots.mapNotNull { slot ->
            slot.tableNumber?.let { it to slot }
        }.toMap()
        val maxTable = maxOf(BOOKING_TABLE_COUNT, byNumber.keys.maxOrNull() ?: BOOKING_TABLE_COUNT)
        return (1..maxTable).map { num ->
            val freeSlot = byNumber[num]
            if (freeSlot != null) {
                freeSlot.copy(available = true)
            } else {
                MeetingTableSlot(
                    tableId = "table-$num",
                    label = "Стол $num",
                    zone = "Партнёринг",
                    capacity = 4,
                    available = false,
                )
            }
        }
    }

    fun loadAvailableTables(date: String, time: String, force: Boolean = false) {
        val cleanDate = date.take(10)
        val cleanTime = time.take(5)
        if (cleanDate.length != 10 || cleanTime.length != 5) return
        val key = availableTablesSlotKey(cleanDate, cleanTime)
        if (!force && availableTablesBySlot.containsKey(key)) {
            val cached = availableTablesBySlot[key].orEmpty()
            activeAvailableTableNumbers = cached
                .filter { it.available }
                .mapNotNull { it.tableNumber }
                .toSet()
            return
        }
        if (availableTablesLoading[key] == true) return
        scope.launch {
            availableTablesLoading[key] = true
            try {
                // P1-37: Normalize even when server returns 0 free tables (`emptyList()`),
                // so UI renders 0/20 instead of falling back to all 20 free.
                val rawSlots = repo.getAvailableTables(cleanDate, cleanTime)
                val normalized = normalizeServerTables(rawSlots)
                availableTablesBySlot[key] = normalized
                activeAvailableTableNumbers = normalized
                    .filter { it.available }
                    .mapNotNull { it.tableNumber }
                    .toSet()
            } catch (_: Exception) {
                // Gracefully fall back to local meeting table filtering when offline or unsupported
            } finally {
                availableTablesLoading[key] = false
            }
        }
    }

    private fun meetingErrorMessage(e: Exception, conflictMessage: String): String {
        val ru = lang != "en"
        if (e is ApiException && e.code == 401) {
            return if (ru) "Требуется повторный вход в аккаунт" else "Please sign in again"
        }
        val raw = e.message.orEmpty().trim()
        val lower = raw.lowercase()
        return when {
            isAuthRequiredMessage(raw) ->
                if (ru) "Требуется повторный вход в аккаунт" else "Please sign in again"
            e is ApiException && e.code == 409 -> when {
                "no free meeting tables" in lower || "нет свободных стол" in lower ->
                    if (!ru) "No free tables available for this time slot. Choose another time or custom location."
                    else "На это время нет свободных столов. Выберите другой слот или укажите своё место."
                "table" in lower || "стол" in lower ->
                    if (!ru) "Selected table is already booked for this time slot. Choose another table."
                    else "Выбранный стол уже занят на это время. Выберите другой стол."
                "not available" in lower || "недоступен" in lower || "availability" in lower ->
                    if (!ru) "Participant is not available in this time slot. Choose another time."
                    else "Участник недоступен в выбранное время. Выберите другой слот."
                "only pending" in lower || "reschedul" in lower || "перенес" in lower ->
                    if (!ru) "Only pending meetings can be rescheduled. Cancel and book a new meeting instead."
                    else "Перенести можно только ожидающую встречу. Отмените текущую и назначьте новую."
                "already booked" in lower || "время уже занято" in lower ->
                    conflictMessage
                raw.isNotBlank() -> localizeUserFacingError(raw, ru = ru, fallback = conflictMessage)
                else -> conflictMessage
            }
            e is ApiException && e.code == 422 ->
                localizeUserFacingError(
                    raw,
                    ru = ru,
                    fallback = if (!ru) "Check selected meeting details" else "Проверьте выбранные данные встречи",
                )
            else -> localizeUserFacingError(
                raw,
                ru = ru,
                fallback = if (!ru) "Failed to send meeting request" else "Не удалось отправить встречу",
            )
        }
    }

    fun createBooking(
        personId: String,
        date: String,
        slotRange: String,
        table: Int,
        title: String,
        message: String,
        customLocation: String = "",
        onSuccess: () -> Unit,
    ) {
        val cleanTitle = title.trim()
        if (personId.isBlank() || cleanTitle.isEmpty()) {
            bookingError = "Укажите тему встречи"
            return
        }
        val cleanCustomLocation = customLocation.trim()
        val isCustomLocation = cleanCustomLocation.isNotBlank()
        if (!isCustomLocation && table <= 0) {
            bookingError = if (lang == "en") {
                "Select an available table or enter your own location"
            } else {
                "Выберите свободный стол или укажите своё место"
            }
            return
        }
        if (bookingSubmitting) return
        scope.launch {
            bookingSubmitting = true
            bookingError = null
            val startClock = slotRange.substringBefore('–')
            val resolvedLocation = cleanCustomLocation.ifBlank { "Стол $table, партнёринг" }
            // P1-37: Pass customLocation=true & tableId="custom" so backend skips partnering table allocation
            val resolvedTableId = if (isCustomLocation) "custom" else "table-$table"
            try {
                val created = repo.createMeeting(
                    personId = personId,
                    startsAt = meetingSlotIso(date, startClock),
                    location = resolvedLocation,
                    title = cleanTitle,
                    message = message.trim(),
                    tableId = resolvedTableId,
                    customLocation = isCustomLocation,
                )
                meetings = meetings + created
                meetingOptions.remove(personId)
                availableTablesBySlot.remove(availableTablesSlotKey(date, startClock))
                stack = stack.dropLastWhile { it is Route.Booking } + Route.BookingSuccess(created.id, isCounter = false)
                onSuccess()
            } catch (e: Exception) {
                bookingError = meetingErrorMessage(e, "Это время уже занято. Выберите другой слот.")
                showToast(bookingError ?: "Не удалось создать встречу")
                loadMeetingOptions(personId, force = true)
                loadAvailableTables(date, startClock, force = true)
            } finally {
                bookingSubmitting = false
            }
        }
    }

    fun submitCounterOffer(
        meetingId: String,
        date: String,
        slotRange: String,
        table: Int,
        title: String,
        message: String,
        customLocation: String = "",
        onSuccess: () -> Unit,
    ) {
        val original = meetings.firstOrNull { it.id == meetingId }
        val me = profile?.id.orEmpty()
        if (original == null) {
            showToast("Встреча не найдена")
            return
        }
        val otherId = if (original.ownerId == me) original.personId else original.ownerId
        val cleanTitle = title.trim().ifBlank { original.title }
        val cleanCustomLocation = customLocation.trim()
        val isCustomLocation = cleanCustomLocation.isNotBlank()
        if (!isCustomLocation && table <= 0) {
            bookingError = if (lang == "en") {
                "Select an available table or enter your own location"
            } else {
                "Выберите свободный стол или укажите своё место"
            }
            return
        }
        if (bookingSubmitting) return
        scope.launch {
            bookingSubmitting = true
            bookingError = null
            val startClock = slotRange.substringBefore('–')
            val resolvedLocation = cleanCustomLocation.ifBlank { "Стол $table, партнёринг" }
            val resolvedTableId = if (isCustomLocation) "custom" else "table-$table"
            try {
                val created = repo.counterMeeting(
                    meetingId = meetingId,
                    startsAt = meetingSlotIso(date, startClock),
                    location = resolvedLocation,
                    title = cleanTitle,
                    message = message.trim(),
                    tableId = resolvedTableId,
                    customLocation = isCustomLocation,
                )
                val closedStatus = if (original.ownerId == me) "cancelled" else "declined"
                val closed = original.copy(status = closedStatus, reason = "Предложено другое время")
                meetings = meetings.map { if (it.id == meetingId) closed else it } + created
                meetingOptions.remove(otherId)
                availableTablesBySlot.remove(availableTablesSlotKey(date, startClock))
                stack = stack.dropLastWhile { it is Route.CounterOffer } +
                    Route.BookingSuccess(created.id, isCounter = true)
                onSuccess()
            } catch (e: Exception) {
                bookingError = meetingErrorMessage(e, "Это время уже занято. Выберите другое время.")
                showToast(bookingError ?: "Не удалось предложить другое время")
                loadMeetingOptions(otherId, force = true)
                loadAvailableTables(date, startClock, force = true)
            } finally {
                bookingSubmitting = false
            }
        }
    }

    private fun outboxPendingMessages(chatId: String): List<ChatMessage> {
        val me = profile?.id.orEmpty()
        return outgoingQueue.filter { it.chatId == chatId }.map { item ->
            val tempAttachments = item.attachments.mapIndexed { index, pending ->
                val tempAttId = item.tempAttachmentIds.getOrNull(index)
                    ?.takeIf { it.isNotBlank() }
                    ?: "temp-${-item.tempId}-$index"
                if (pending.bytes.isNotEmpty() && !attachmentBytes.containsKey(tempAttId)) {
                    attachmentBytes[tempAttId] = pending.bytes
                }
                ChatAttachment(
                    id = tempAttId,
                    name = pending.name.trim().ifBlank { if (pending.mime.startsWith("image/")) "Фото" else "Файл" },
                    mime = pending.mime.ifBlank { "application/octet-stream" },
                    size = pending.bytes.size.toLong(),
                )
            }
            ChatMessage(
                id = item.tempId,
                senderId = me,
                text = item.text,
                createdAt = item.createdAt.ifBlank { pendingCreatedAt() },
                attachmentId = tempAttachments.firstOrNull()?.id.orEmpty(),
                read = false,
                pending = true,
                attachments = tempAttachments,
                replyToId = item.replyToId,
                replyPreview = item.replyPreview,
                replySender = item.replySender,
                senderName = profile?.name.orEmpty(),
                senderAvatarUrl = profile?.avatarUrl.orEmpty(),
            )
        }
    }

    private fun mergePending(chatId: String, messages: List<ChatMessage>) {
        val fromOutbox = outboxPendingMessages(chatId)
        val outboxIds = fromOutbox.map { it.id }.toSet()
        val inMemory = threads[chatId].orEmpty().filter { it.pending && it.id !in outboxIds }
        threads[chatId] = (messages + fromOutbox + inMemory).distinctBy { it.id }
    }

    fun loadThread(chatId: String) {
        scope.launch {
            threadLoading[chatId] = true
            try {
                val messages = repo.getMessages(chatId)
                mergePending(chatId, messages)
                markThreadRead(chatId, messages)
            } catch (e: Exception) {
                if (isConnectivityFailure(e)) {
                    isOffline = true
                    mergePending(chatId, emptyList())
                } else {
                    showErrorToast(e, "Не удалось загрузить сообщения")
                }
            } finally {
                threadLoading[chatId] = false
            }
        }
    }

    fun refreshThread(chatId: String) {
        if (isOffline) return
        scope.launch {
            try {
                val messages = repo.getMessages(chatId)
                mergePending(chatId, messages)
                markThreadRead(chatId, messages)
            } catch (e: Exception) {
                if (isConnectivityFailure(e)) isOffline = true
                // poll errors are silent; explicit actions show errors
            }
        }
    }

    private suspend fun markThreadRead(chatId: String, messages: List<ChatMessage>) {
        if (isOffline) return
        val lastId = messages.maxOfOrNull { it.id } ?: return
        val cached = chats.firstOrNull { it.id == chatId }
        if (cached?.unread == 0 && cached.lastMessageId >= lastId) return
        try {
            repo.markChatRead(chatId, lastId)
            chats = chats.map { if (it.id == chatId) it.copy(unread = 0, lastMessageId = lastId) else it }
        } catch (_: Exception) {
            // not fatal for reading the thread
        }
    }

    private fun persistOutbox() {
        val snapshot = outgoingQueue.toList()
        scope.launch { runCatching { repo.saveCachedOutbox(snapshot) } }
    }

    private fun isConnectivityFailure(e: Exception): Boolean =
        isOffline || (e is ApiException && e.code == 0)

    private fun replyPreviewFor(chatId: String, replyToId: Long?, me: String): Pair<String, String> {
        val source = replyToId?.let { id -> threads[chatId].orEmpty().firstOrNull { it.id == id } } ?: return "" to ""
        val preview = source.text.ifBlank { "Вложение" }
        val sender = if (source.senderId == me) "Вы" else source.senderName.ifBlank {
            people.firstOrNull { it.id == source.senderId }?.name
                ?: chats.firstOrNull { it.id == chatId }?.title.orEmpty()
        }
        return preview to sender
    }

    fun sendMessage(chatId: String, text: String, replyToId: Long? = null, onSent: () -> Unit) {
        if (!requireAccount() || !ensureWritable() || !ensureChatWritable(chatId)) return
        val clean = text.trim()
        if (clean.isEmpty() || threadSending[chatId] == true) return
        val me = profile?.id.orEmpty()
        val tempId = allocateTempMessageId()
        val createdAt = pendingCreatedAt()
        val (replyPreview, replySender) = replyPreviewFor(chatId, replyToId, me)
        val pending = ChatMessage(
            id = tempId,
            senderId = me,
            text = clean,
            createdAt = createdAt,
            attachmentId = "",
            read = false,
            pending = true,
            replyToId = replyToId,
            replyPreview = replyPreview,
            replySender = replySender,
            senderName = profile?.name.orEmpty(),
            senderAvatarUrl = profile?.avatarUrl.orEmpty(),
        )
        threads[chatId] = threads[chatId].orEmpty() + pending
        onSent()
        val item = PendingOutgoing(
            chatId = chatId,
            tempId = tempId,
            clientMessageId = newClientMessageId(),
            text = clean,
            replyToId = replyToId,
            replyPreview = replyPreview,
            replySender = replySender,
            createdAt = createdAt,
        )
        if (isOffline) {
            if (outgoingQueue.none { it.clientMessageId == item.clientMessageId }) {
                outgoingQueue.add(item)
            }
            persistOutbox()
            showToast("Нет соединения. Сообщение отправится позже")
            return
        }
        threadSending[chatId] = true
        scope.launch {
            try {
                deliverOutgoing(item)
            } catch (e: Exception) {
                if (isConnectivityFailure(e)) {
                    isOffline = true
                    if (outgoingQueue.none { it.clientMessageId == item.clientMessageId }) {
                        outgoingQueue.add(item)
                    }
                    persistOutbox()
                    showToast("Нет соединения. Сообщение отправится позже")
                } else {
                    threads[chatId] = threads[chatId].orEmpty().filterNot { it.id == tempId }
                    showErrorToast(e, "Сообщение не отправлено")
                }
            } finally {
                threadSending[chatId] = false
            }
        }
    }

    private fun clearTempAttachmentCache(item: PendingOutgoing) {
        item.tempAttachmentIds.forEach { attachmentBytes.remove(it) }
        item.attachments.indices.forEach { index ->
            attachmentBytes.remove("temp-${-item.tempId}-$index")
        }
    }

    private suspend fun deliverOutgoing(item: PendingOutgoing) {
        val sent = if (item.attachments.isEmpty()) {
            repo.sendMessage(item.chatId, item.text, item.replyToId, clientMessageId = item.clientMessageId)
        } else {
            val uploaded = item.attachments.map { pending ->
                val cleanName = pending.name.trim().ifBlank { if (pending.mime.startsWith("image/")) "Фото" else "Файл" }
                val cleanMime = pending.mime.ifBlank { "application/octet-stream" }
                val uploadedAttachment = repo.uploadChatAttachment(item.chatId, pending.bytes, cleanName, cleanMime)
                attachmentBytes[uploadedAttachment.id] = pending.bytes
                uploadedAttachment
            }
            repo.sendAttachmentMessage(item.chatId, uploaded.map { it.id }, item.text, item.replyToId, clientMessageId = item.clientMessageId)
        }
        val finalized = sent.copy(read = false, pending = false)
        val current = threads[item.chatId].orEmpty().filterNot { it.id == item.tempId || it.id == finalized.id }
        threads[item.chatId] = current + finalized
        clearTempAttachmentCache(item)
        refreshChatsQuietly()
        runCatching { repo.getMessages(item.chatId) }
    }

    private fun queuePendingAttachments(
        chatId: String,
        attachments: List<PendingAttachment>,
        text: String,
        replyToId: Long?,
        onSent: () -> Unit,
    ) {
        val me = profile?.id.orEmpty()
        val tempId = allocateTempMessageId()
        val createdAt = pendingCreatedAt()
        val tempAttachments = attachments.mapIndexed { index, pending ->
            val tempAttachmentId = "temp-${-tempId}-$index"
            attachmentBytes[tempAttachmentId] = pending.bytes
            ChatAttachment(
                id = tempAttachmentId,
                name = pending.name.trim().ifBlank { if (pending.mime.startsWith("image/")) "Фото" else "Файл" },
                mime = pending.mime.ifBlank { "application/octet-stream" },
                size = pending.bytes.size.toLong(),
            )
        }
        val (replyPreview, replySender) = replyPreviewFor(chatId, replyToId, me)
        val pending = ChatMessage(
            id = tempId,
            senderId = me,
            text = text.trim(),
            createdAt = createdAt,
            attachmentId = tempAttachments.firstOrNull()?.id.orEmpty(),
            read = false,
            pending = true,
            attachments = tempAttachments,
            replyToId = replyToId,
            replyPreview = replyPreview,
            replySender = replySender,
            senderName = profile?.name.orEmpty(),
            senderAvatarUrl = profile?.avatarUrl.orEmpty(),
        )
        threads[chatId] = threads[chatId].orEmpty() + pending
        val item = PendingOutgoing(
            chatId = chatId,
            tempId = tempId,
            clientMessageId = newClientMessageId(),
            text = text.trim(),
            replyToId = replyToId,
            attachments = attachments,
            tempAttachmentIds = tempAttachments.map { it.id },
            replyPreview = replyPreview,
            replySender = replySender,
            createdAt = createdAt,
        )
        if (outgoingQueue.none { it.clientMessageId == item.clientMessageId }) {
            outgoingQueue.add(item)
        }
        persistOutbox()
        onSent()
        showToast("Нет соединения. Сообщение отправится позже")
    }

    private fun flushOutgoingQueue() {
        if (isGuest || profile == null || isOffline || flushingOutgoing || outgoingQueue.isEmpty()) return
        scope.launch {
            flushingOutgoing = true
            try {
                val snapshot = outgoingQueue.toList()
                for (item in snapshot) {
                    if (isOffline) break
                    threadSending[item.chatId] = true
                    try {
                        deliverOutgoing(item)
                        outgoingQueue.removeAll { it.clientMessageId == item.clientMessageId }
                    } catch (e: Exception) {
                        if (isConnectivityFailure(e)) {
                            isOffline = true
                            break
                        } else {
                            threads[item.chatId] = threads[item.chatId].orEmpty().filterNot { it.id == item.tempId }
                            clearTempAttachmentCache(item)
                            outgoingQueue.removeAll { it.clientMessageId == item.clientMessageId }
                            showErrorToast(e, "Сообщение не отправлено")
                        }
                    } finally {
                        threadSending[item.chatId] = false
                    }
                }
            } finally {
                flushingOutgoing = false
                persistOutbox()
            }
        }
    }

    fun showAttachmentLimit() {
        showToast("Можно прикрепить не больше 10 файлов")
    }

    fun sendChatAttachments(
        chatId: String,
        attachments: List<PendingAttachment>,
        text: String = "",
        replyToId: Long? = null,
        onSent: () -> Unit = {},
    ) {
        if (!requireAccount() || !ensureWritable() || !ensureChatWritable(chatId)) return
        if (chatAttachmentSending[chatId] == true || attachments.isEmpty()) return
        if (attachments.size > 10) {
            showToast("Можно прикрепить не больше 10 файлов")
            return
        }
        if (isOffline) {
            queuePendingAttachments(chatId, attachments, text, replyToId, onSent)
            return
        }
        scope.launch {
            chatAttachmentSending[chatId] = true
            try {
                val uploaded = attachments.map { pending ->
                    val cleanName = pending.name.trim().ifBlank { if (pending.mime.startsWith("image/")) "Фото" else "Файл" }
                    val cleanMime = pending.mime.ifBlank { "application/octet-stream" }
                    val uploadedAttachment = repo.uploadChatAttachment(chatId, pending.bytes, cleanName, cleanMime)
                    uploadedAttachment to pending.bytes
                }
                val sent = repo.sendAttachmentMessage(chatId, uploaded.map { it.first.id }, text.trim(), replyToId)
                uploaded.forEach { (attachment, bytes) -> attachmentBytes[attachment.id] = bytes }
                val current = threads[chatId].orEmpty().filterNot { it.id == sent.id }
                threads[chatId] = current + sent
                refreshChatsQuietly()
                runCatching { repo.getMessages(chatId) }
                onSent()
            } catch (e: Exception) {
                if (isConnectivityFailure(e)) {
                    isOffline = true
                    queuePendingAttachments(chatId, attachments, text, replyToId, onSent)
                } else {
                    showErrorToast(e, "Не удалось отправить вложения")
                }
            } finally {
                chatAttachmentSending[chatId] = false
            }
        }
    }

    fun deleteMessage(chatId: String, messageId: Long) {
        scope.launch {
            try {
                repo.deleteMessage(chatId, messageId)
                threads[chatId] = threads[chatId].orEmpty().filterNot { it.id == messageId }
                refreshChatsQuietly()
                showToast("Сообщение удалено")
            } catch (e: Exception) {
                showErrorToast(e, "Не удалось удалить сообщение")
            }
        }
    }

    fun beginForward(sourceChatId: String, senderName: String, message: ChatMessage, targetChatId: String) {
        pendingForwards[targetChatId] = ForwardDraft(sourceChatId = sourceChatId, message = message, senderName = senderName)
        val last = stack.lastOrNull()
        val targetIsGroup = chats.firstOrNull { it.id == targetChatId }?.isGroup == true
        val route: Route = if (targetIsGroup) Route.GroupChat(targetChatId) else Route.ChatDetail(targetChatId)
        if (last is Route.ChatDetail || last is Route.GroupChat) {
            stack = stack.dropLast(1) + route
        } else {
            stack = stack + route
        }
    }

    fun clearPendingForward(chatId: String) {
        pendingForwards.remove(chatId)
    }

    fun sendForwardAndText(chatId: String, draft: ForwardDraft, text: String, onSent: () -> Unit) {
        if (!requireAccount() || !ensureWritable() || !ensureChatWritable(chatId)) return
        if (chatAttachmentSending[chatId] == true) return
        scope.launch {
            chatAttachmentSending[chatId] = true
            try {
                val original = draft.message
                if (original.attachments.isEmpty()) {
                    repo.sendMessage(chatId, original.text, replyToId = null, forwardedFrom = draft.senderName)
                } else {
                    val ids = original.attachments.map { attachment ->
                        val isImage = attachment.mime.startsWith("image/")
                        val bytes = attachmentBytes[attachment.id]
                            ?: repo.downloadChatAttachment(draft.sourceChatId, attachment.id, isImage)
                        val uploaded = repo.uploadChatAttachment(chatId, bytes, attachment.name, attachment.mime)
                        attachmentBytes[uploaded.id] = bytes
                        uploaded.id
                    }
                    repo.sendAttachmentMessage(chatId, ids, original.text, replyToId = null, forwardedFrom = draft.senderName)
                }
                if (text.isNotBlank()) {
                    repo.sendMessage(chatId, text.trim())
                }
                val loaded = repo.getMessages(chatId)
                val pending = threads[chatId].orEmpty().filter { it.pending }
                threads[chatId] = loaded + pending
                pendingForwards.remove(chatId)
                refreshChatsQuietly()
                onSent()
            } catch (e: Exception) {
                showErrorToast(e, "Не удалось переслать сообщение")
            } finally {
                chatAttachmentSending[chatId] = false
            }
        }
    }

    fun loadAttachment(chatId: String, attachmentId: String, isImage: Boolean) {
        if (
            attachmentId.isBlank() ||
            attachmentId.startsWith("temp-") ||
            attachmentBytes.containsKey(attachmentId) ||
            attachmentLoading[attachmentId] == true
        ) return
        scope.launch {
            attachmentLoading[attachmentId] = true
            try {
                attachmentBytes[attachmentId] = repo.downloadChatAttachment(chatId, attachmentId, isImage)
            } catch (e: Exception) {
                showErrorToast(e, "Не удалось загрузить вложение")
            } finally {
                attachmentLoading[attachmentId] = false
            }
        }
    }

    fun clearChat(chatId: String, onCleared: () -> Unit) {
        scope.launch {
            try {
                repo.clearChat(chatId)
                threads[chatId] = emptyList()
                refreshChatsQuietly()
                showToast("Чат очищен")
                onCleared()
            } catch (e: Exception) {
                showErrorToast(e, "Не удалось очистить чат")
            }
        }
    }

    fun startChatWithPerson(person: Person) {
        if (!requireAccount() || !ensureWritable()) return
        val existing = chats.firstOrNull { it.personId == person.id }
        if (existing != null) {
            openChat(existing.id)
            return
        }
        if (creatingChat) return
        scope.launch {
            creatingChat = true
            try {
                val chat = repo.createChat(person.id)
                chats = (chats.filterNot { it.id == chat.id } + chat).sortedByDescending { it.updatedAt }
                openChat(chat.id)
            } catch (e: Exception) {
                showErrorToast(e, "Не удалось создать диалог")
            } finally {
                creatingChat = false
            }
        }
    }

    fun refreshChats() {
        scope.launch { refreshChatsQuietly() }
    }

    private suspend fun refreshChatsQuietly() {
        if (isGuest || profile == null) return
        try {
            chats = repo.getChats().sortedByDescending { it.updatedAt }
        } catch (e: Exception) {
            if (e is ApiException && e.code == 0) isOffline = true
            // keep previous state
        }
    }

    // ---------------------------------------------------------------------
    // Theme, Language, Onboarding & 2027 MSS Module Navigation + Loaders
    // ---------------------------------------------------------------------

    fun setDarkTheme(enabled: Boolean) {
        _darkTheme.value = enabled
    }

    fun toggleDarkTheme() {
        _darkTheme.value = !_darkTheme.value
    }

    fun setLang(code: String) {
        val normalized = if (code.trim().lowercase() == "en") "en" else "ru"
        _lang.value = normalized
        showToast(if (normalized == "en") "Language: English" else "Язык: Русский")
    }

    fun toggleLang() {
        setLang(if (lang == "ru") "en" else "ru")
    }

    fun openMicroOnboarding() {
        if (!requireAccount()) return
        showOnboarding = true
        if (currentRoute !is Route.MicroOnboarding) {
            stack = stack + Route.MicroOnboarding
        }
    }

    fun dismissMicroOnboarding() {
        showOnboarding = false
        if (currentRoute is Route.MicroOnboarding) {
            stack = stack.dropLast(1)
        }
    }

    private fun normalizeOnboardingPersonaId(raw: String): String = when (raw.trim().lowercase()) {
        "pharma_bd", "pharma" -> "pharma_bd"
        "biotech_startup", "startup" -> "biotech_startup"
        "investor_vc", "investor", "vc" -> "investor_vc"
        "academia_talent", "academia_career", "academia", "early_career", "student" -> "academia_talent"
        "cro_cdmo", "cro", "cdmo" -> "cro_cdmo"
        else -> raw.trim().lowercase()
    }

    private fun normalizeOnboardingStageId(raw: String): String = when (raw.trim().lowercase()) {
        "discovery", "student_phd", "student_phd_cand" -> "discovery"
        "preclinical_ind", "preclinical", "postdoc_junior" -> "preclinical_ind"
        "phase_1_2", "clinical_early", "senior_pi" -> "phase_1_2"
        "phase_3_gmp", "phase_3_commercial", "clinical_late", "commercial", "gmp" -> "phase_3_gmp"
        else -> raw.trim().lowercase()
    }

    private fun partitionOnboardingTopics(topicIds: List<String>): Pair<List<String>, List<String>> {
        val therapeuticAreaIds = setOf(
            "oncology",
            "immunology",
            "cns_neuro",
            "rare_orphan",
            "metabolic_infectious",
            "platform_agnostic",
        )
        val modalities = mutableListOf<String>()
        val therapeuticAreas = mutableListOf<String>()
        topicIds.map { it.trim() }.filter { it.isNotBlank() }.distinct().forEach { id ->
            if (id.lowercase() in therapeuticAreaIds) {
                if (therapeuticAreas.size < 5) therapeuticAreas += id
            } else {
                if (modalities.size < 5) modalities += id
            }
        }
        return modalities to therapeuticAreas
    }

    private fun computeLocalEndowedProgress(user: UserProfile?, interest: InterestProfile): Int {
        var pct = 35
        if (!user?.company.isNullOrBlank() || !user?.position.isNullOrBlank()) pct += 10
        if (user?.bio.orEmpty().trim().length >= 15) pct += 10
        if (interest.personaRole.isNotBlank() && !interest.inferredFromMetadata) pct += 5
        if (interest.stageFocus.isNotEmpty() && !interest.inferredFromMetadata) pct += 5
        val userInterests = user?.interests.orEmpty().filter { it.isNotBlank() }
        if (userInterests.isNotEmpty()) pct += 10
        if (interest.seekingIntents.isNotEmpty()) pct += 5
        if (interest.offeringIntents.isNotEmpty()) pct += 5
        if (interest.modalities.isNotEmpty()) pct += 8
        if (interest.therapeuticAreas.isNotEmpty()) pct += 7

        val hasAny = userInterests.isNotEmpty() ||
            interest.modalities.isNotEmpty() ||
            interest.therapeuticAreas.isNotEmpty() ||
            interest.seekingIntents.isNotEmpty() ||
            interest.offeringIntents.isNotEmpty()
        when {
            !hasAny -> pct = minOf(pct, 65)
            userInterests.isEmpty() -> pct = minOf(pct, 90)
            interest.modalities.isEmpty() && interest.therapeuticAreas.isEmpty() -> pct = minOf(pct, 85)
            interest.seekingIntents.isEmpty() && interest.offeringIntents.isEmpty() -> pct = minOf(pct, 90)
        }
        return pct.coerceIn(35, 100)
    }

    fun completeMicroOnboarding(
        personaId: String,
        intentIds: List<String>,
        stageId: String,
        topicIds: List<String>,
        languageCode: String = lang,
    ) {
        if (languageCode == "en" || languageCode == "ru") {
            _lang.value = languageCode
        }
        val normalizedPersona = normalizeOnboardingPersonaId(personaId)
        val normalizedStage = normalizeOnboardingStageId(stageId)
        val (selectedModalities, selectedTherapeuticAreas) = partitionOnboardingTopics(topicIds)
        val offering = intentIds.filter {
            val l = it.lowercase()
            l.startsWith("offer_") || l.startsWith("provide_") || l == "mentorship"
        }
        val seeking = intentIds.filterNot { it in offering }
        val draftProfile = interestProfile.copy(
            personaRole = normalizedPersona,
            goals = intentIds,
            seekingIntents = seeking.ifEmpty { intentIds },
            offeringIntents = offering,
            stageFocus = listOfNotNull(normalizedStage.takeIf { it.isNotBlank() }),
            modalities = selectedModalities,
            therapeuticAreas = selectedTherapeuticAreas,
            interests = normalizeInterestTags(topicIds, ru = lang != "en"),
            onboardingCompleted = true,
            onboardingSkipped = false,
            inferredFromMetadata = false,
        )
        val updatedProfile = draftProfile.copy(
            completionPercent = computeLocalEndowedProgress(profile, draftProfile),
        )
        interestProfile = updatedProfile
        dismissMicroOnboarding()
        scope.launch {
            runCatching {
                interestProfile = repo.updateInterestProfile(updatedProfile)
            }
            loadRecommendations(force = true)
            showToast(if (lang == "en") "Recommendations updated" else "Интересы сохранены · рекомендации обновлены")
        }
    }

    fun skipMicroOnboarding() {
        val updatedProfile = interestProfile.copy(
            onboardingSkipped = true,
            inferredFromMetadata = true,
        )
        interestProfile = updatedProfile
        dismissMicroOnboarding()
        scope.launch {
            runCatching { repo.updateInterestProfile(updatedProfile) }
            loadRecommendations(force = true)
            showToast(if (lang == "en") "Auto-matching enabled" else "Включён автоподбор по профилю")
        }
    }

    fun openPolls() {
        stack = stack + Route.Polls
        loadPolls()
    }

    fun openPartners() {
        stack = stack + Route.Partners
        loadPartners()
    }

    fun openQrBadge() {
        if (!requireAccount()) return
        stack = stack + Route.QrBadge
        loadQrBadge()
    }

    fun openMeetingAvailability() {
        if (!requireAccount()) return
        stack = stack + Route.MeetingAvailability
        loadAvailability()
    }

    fun loadRecommendations(force: Boolean = false) {
        if (isGuest || profile == null) return
        if (recLoading && !force) return
        // P2-12: Cancel any in-flight recommendation load before starting a forced reload
        val seq = ++recLoadSeq
        if (force) {
            recLoadJob?.cancel()
        }
        recLoadJob = scope.launch {
            recLoading = true
            val nowMs = currentMoscowMillis()
            val hiddenIds = hiddenRecommendations.map { it.id }.toSet()
            val ru = lang != "en"
            try {
                // Background-ingest compact INT8 SBSV vector pack if available
                runCatching { repo.downloadVectorPack() }.getOrNull()?.let { bytes ->
                    if (bytes.isNotEmpty()) localRecSys.ingestVectorPack(bytes)
                }
                val fetchedProfile = runCatching { repo.getInterestProfile() }.getOrNull()
                if (fetchedProfile != null && recLoadSeq == seq) {
                    interestProfile = fetchedProfile
                }
                val server = repo.getRecommendedPeople(limit = 3)
                if (recLoadSeq != seq || isGuest || profile == null) return@launch
                val resolved = if (server.items.isNotEmpty() || server.abstained) {
                    localRecSys.applyLocalFilters(
                        serverResponse = server,
                        me = profile,
                        interestProfile = interestProfile,
                        people = people,
                        hiddenIds = hiddenIds,
                        limit = 3,
                        nowMs = nowMs,
                        ru = ru,
                    )
                } else {
                    localRecSys.rankPeopleOffline(
                        me = profile,
                        interestProfile = interestProfile,
                        people = people,
                        hiddenIds = hiddenIds,
                        limit = 3,
                        nowMs = nowMs,
                        ru = ru,
                    )
                }
                recResponse = resolved
                recommendedMatches = resolved.items
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                if (recLoadSeq != seq || isGuest || profile == null) return@launch
                val offline = localRecSys.rankPeopleOffline(
                    me = profile,
                    interestProfile = interestProfile,
                    people = people,
                    hiddenIds = hiddenIds,
                    limit = 3,
                    nowMs = nowMs,
                    ru = ru,
                )
                recResponse = offline
                recommendedMatches = offline.items
            } finally {
                if (recLoadSeq == seq) {
                    recLoading = false
                }
            }
        }
    }

    fun submitRecFeedback(targetId: String, action: String, reason: String = "") {
        if (targetId.isBlank()) return
        val normAction = action.trim().lowercase()
        val matchCard = recommendedMatches.firstOrNull { it.personId == targetId }
        val person = people.firstOrNull { it.id == targetId }
            ?: matchCard?.person
            ?: matchCard?.let { card ->
                Person(
                    id = card.personId,
                    name = card.name,
                    role = card.personaRole,
                    company = card.company,
                    position = card.position,
                    bio = "",
                    avatarUrl = card.avatarUrl,
                    category = card.category,
                    interests = card.matchedTags,
                )
            }
        val nowMs = currentMoscowMillis()
        val ru = lang != "en"
        localRecSys.recordFeedback(
            targetId = targetId,
            action = normAction,
            reason = reason,
            person = person,
            nowMs = nowMs,
        )

        when (normAction) {
            "save" -> {
                val nextSaved = if (targetId in savedRecIds) savedRecIds - targetId else savedRecIds + targetId
                savedRecIds = nextSaved
                showToast(
                    if (targetId in nextSaved) {
                        if (lang == "en") "Saved to bookmarks" else "Контакт сохранён"
                    } else {
                        if (lang == "en") "Removed from bookmarks" else "Убрано из сохранённых"
                    },
                )
            }
            "hide" -> {
                val parsedReason = RecHideReason.fromCode(reason)
                if (parsedReason != RecHideReason.NoTimeToday && person != null && hiddenRecommendations.none { it.id == person.id }) {
                    hiddenRecommendations = listOf(person) + hiddenRecommendations
                }
                val hiddenIds = hiddenRecommendations.map { it.id }.toSet()
                val nextResponse = localRecSys.applyLocalFilters(
                    serverResponse = recResponse,
                    me = profile,
                    interestProfile = interestProfile,
                    people = people,
                    hiddenIds = hiddenIds,
                    limit = 3,
                    nowMs = nowMs,
                    ru = ru,
                )
                val finalResponse = if (nextResponse.items.isNotEmpty()) {
                    nextResponse
                } else {
                    localRecSys.rankPeopleOffline(
                        me = profile,
                        interestProfile = interestProfile,
                        people = people,
                        hiddenIds = hiddenIds,
                        limit = 3,
                        nowMs = nowMs,
                        ru = ru,
                    )
                }
                recResponse = finalResponse
                recommendedMatches = finalResponse.items
                showToast(
                    when (parsedReason) {
                        RecHideReason.AlreadyKnow -> "Скрыто · похожие профили сохранены"
                        RecHideReason.WrongRoleOrStage -> "Скрыто · фильтр ролей обновлён"
                        RecHideReason.NoTimeToday -> "Отложено до завтра"
                        RecHideReason.WrongTopic -> "Скрыто · скорректировали темы"
                        null -> "Рекомендация скрыта"
                    },
                )
            }
        }

        if (!isGuest && profile != null) {
            scope.launch {
                runCatching {
                    repo.sendRecFeedback(
                        RecFeedbackRequest(
                            targetId = targetId,
                            entityKind = "person",
                            action = normAction,
                            hideReason = RecHideReason.fromCode(reason),
                            reasonCode = reason,
                            surface = "for_you",
                        ),
                    )
                }
            }
        }
    }

    fun loadIcebreakers(targetId: String) {
        if (targetId.isBlank()) return
        val card = recommendedMatches.firstOrNull { it.personId == targetId }
        val targetPerson = card?.person ?: people.firstOrNull { it.id == targetId }
        if (icebreakersCache[targetId].isNullOrEmpty()) {
            val seed = card?.icebreakers.orEmpty().ifEmpty {
                targetPerson?.let { localRecSys.buildIcebreakers(profile, interestProfile, it, card, ru = lang != "en") }.orEmpty()
            }
            if (seed.isNotEmpty()) {
                icebreakersCache[targetId] = seed
            }
        }
        if (isGuest || profile == null) return
        scope.launch {
            icebreakersLoading[targetId] = true
            try {
                val remote = repo.getIcebreakers(targetId)
                if (remote.isNotEmpty()) {
                    icebreakersCache[targetId] = remote
                }
            } catch (_: Exception) {
                // Keep offline grounded icebreakers
            } finally {
                icebreakersLoading[targetId] = false
            }
        }
    }

    fun sendIntroMessage(person: Person, text: String) {
        if (!requireAccount() || !ensureWritable()) return
        val clean = text.trim()
        if (clean.isEmpty()) return
        submitRecFeedback(person.id, "like")
        val existing = chats.firstOrNull { it.personId == person.id }
        if (existing != null) {
            openChat(existing.id)
            sendMessage(existing.id, clean) {}
            return
        }
        if (creatingChat) return
        scope.launch {
            creatingChat = true
            try {
                val chat = repo.createChat(person.id)
                chats = (chats.filterNot { it.id == chat.id } + chat).sortedByDescending { it.updatedAt }
                openChat(chat.id)
                sendMessage(chat.id, clean) {}
            } catch (e: Exception) {
                showErrorToast(e, "Не удалось отправить интро")
            } finally {
                creatingChat = false
            }
        }
    }

    fun loadPolls() {
        scope.launch {
            if (isGuest || profile == null) {
                pollsLoading = false
                return@launch
            }
            pollsLoading = true
            try {
                val loaded = repo.getPolls()
                if (!isGuest && profile != null && (loaded.isNotEmpty() || polls.isNotEmpty())) {
                    polls = loaded
                }
            } catch (_: Exception) {
                // UI gracefully uses defaultSummitPolls() when empty/offline
            } finally {
                pollsLoading = false
            }
        }
    }

    fun votePoll(pollId: String, optionId: String) {
        if (!requireAccount() || !ensureWritable()) return
        if (isOffline) {
            showToast(
                if (lang == "en") "No connection. Reconnect to submit your vote."
                else "Нет соединения. Подключитесь к сети, чтобы проголосовать",
            )
            return
        }
        val before = polls
        polls = polls.map { poll ->
            if (poll.id != pollId) poll
            else {
                val nextTotal = poll.totalVotes + 1
                poll.copy(
                    myOptionId = optionId,
                    status = "completed",
                    totalVotes = nextTotal,
                    options = poll.options.map { opt ->
                        val nextVotes = if (opt.id == optionId) opt.votes + 1 else opt.votes
                        val pct = if (nextTotal > 0) ((nextVotes * 100) / nextTotal) else 0
                        opt.copy(votes = nextVotes, percent = pct, selected = opt.id == optionId)
                    },
                )
            }
        }
        scope.launch {
            try {
                val updated = repo.votePoll(pollId, optionId)
                if (updated.options.isNotEmpty()) {
                    polls = polls.map { if (it.id == pollId) updated else it }
                }
                showToast("Голос учтён")
            } catch (e: Exception) {
                // P3-06: Always roll back on failure — never promise offline vote persistence without an outbox
                polls = before
                if (isConnectivityFailure(e)) {
                    isOffline = true
                    showToast(
                        if (lang == "en") "No connection. Reconnect to submit your vote."
                        else "Нет соединения. Подключитесь к сети, чтобы проголосовать",
                    )
                } else {
                    showErrorToast(e, "Не удалось проголосовать")
                }
            }
        }
    }

    fun loadPartners(query: String = "", category: String = "") {
        scope.launch {
            partnersLoading = true
            try {
                val loaded = repo.getPartners(query = query, category = category)
                // P1-36: Only accept real 2027 exhibitor booths, never archival 2026 media_archive entries
                val exhibitors = loaded.filter { it.hasBoothAssignment }
                    .ifEmpty { loaded.filter { it.isExhibitor && !it.partnerKind.equals("media_archive", ignoreCase = true) } }
                if (exhibitors.isNotEmpty()) {
                    partners = exhibitors
                    // P2-37: Replace bookmarkedPartnerIds with authoritative server set on full loads
                    // so removed bookmarks are cleared and dual IDs (`stand-9` + `partner-booth-9`) cannot accumulate.
                    val serverBookmarks = exhibitors.filter { it.bookmarked }.map { it.id }.toSet()
                    bookmarkedPartnerIds = if (isGuest || profile == null) {
                        emptySet()
                    } else if (query.isBlank() && category.isBlank()) {
                        serverBookmarks
                    } else {
                        val loadedIds = exhibitors.map { it.id }.toSet()
                        (bookmarkedPartnerIds - loadedIds) + serverBookmarks
                    }
                }
            } catch (_: Exception) {
                // PartnersCatalogScreen falls back to canonical 23 booths when empty
            } finally {
                partnersLoading = false
            }
        }
    }

    fun togglePartnerBookmark(partnerId: String) {
        // P2-37: Guard guest & archive mode and roll back on error
        if (!requireAccount() || !ensureWritable()) return
        val beforeIds = bookmarkedPartnerIds
        val beforePartners = partners
        val currentlyBookmarked = partnerId in beforeIds
        val desired = !currentlyBookmarked
        bookmarkedPartnerIds = if (desired) beforeIds + partnerId else beforeIds - partnerId
        partners = beforePartners.map { if (it.id == partnerId) it.copy(bookmarked = desired) else it }
        scope.launch {
            try {
                val confirmed = repo.togglePartnerBookmark(partnerId)
                bookmarkedPartnerIds = if (confirmed) bookmarkedPartnerIds + partnerId else bookmarkedPartnerIds - partnerId
                partners = partners.map { if (it.id == partnerId) it.copy(bookmarked = confirmed) else it }
            } catch (e: Exception) {
                bookmarkedPartnerIds = beforeIds
                partners = beforePartners
                showErrorToast(e, "Не удалось обновить избранное")
            }
        }
    }

    fun bookPartnerSlot(
        partnerId: String,
        date: String,
        time: String,
        topic: String = "",
        partnerName: String = "",
        boothNumber: Int? = null,
        zoneId: String = "",
    ) {
        if (!requireAccount() || !ensureWritable()) return
        val matchedPartner = partners.firstOrNull { it.id == partnerId }
        val resolvedBooth = boothNumber
            ?: matchedPartner?.boothNumber?.filter { it.isDigit() }?.toIntOrNull()
            ?: zoneId.removePrefix("stand-").toIntOrNull()
        val resolvedZone = MapVenueData.resolvePoiForVenue(
            location = zoneId.ifBlank {
                matchedPartner?.mapZoneId.orEmpty().ifBlank {
                    resolvedBooth?.let { "Стенд $it" } ?: partnerName.ifBlank { matchedPartner?.name.orEmpty() }
                }
            },
            fallbackKind = "booth",
        )
        val resolvedName = partnerName.ifBlank {
            matchedPartner?.name.orEmpty().ifBlank {
                MapVenueData.poiMetaById(resolvedZone)?.shortName ?: "Выставочный стенд"
            }
        }
        val cleanTime = time.trim().take(5).ifBlank { "10:00" }
        val localSlot = BookedPartnerSlot(
            id = "${partnerId}_${date.take(10)}_$cleanTime",
            partnerId = partnerId,
            partnerName = resolvedName,
            boothNumber = resolvedBooth ?: resolvedZone.removePrefix("stand-").toIntOrNull(),
            zoneId = resolvedZone,
            date = date.take(10),
            time = cleanTime,
            topic = topic.trim(),
        )
        scope.launch {
            try {
                val created = repo.bookPartnerSlot(partnerId, date, time, topic)
                if (created.id.isNotBlank()) {
                    val enriched = if (created.location.isBlank()) {
                        val boothLabel = localSlot.boothNumber?.let { "$resolvedName, стенд $it" } ?: resolvedName
                        created.copy(location = boothLabel)
                    } else {
                        created
                    }
                    meetings = meetings.filterNot { it.id == enriched.id } + enriched
                }
                bookedPartnerSlots = bookedPartnerSlots.filterNot { it.id == localSlot.id } + localSlot
                showToast("Встреча 15 мин у стенда запрошена")
            } catch (e: Exception) {
                if (isConnectivityFailure(e)) {
                    bookedPartnerSlots = bookedPartnerSlots.filterNot { it.id == localSlot.id } + localSlot
                    showToast("Запрос на встречу у стенда сохранён")
                } else {
                    showErrorToast(e, "Не удалось забронировать слот у стенда")
                }
            }
        }
    }

    fun refreshQrBadge() = loadQrBadge()

    fun loadQrBadge() {
        if (isGuest || profile == null) return
        scope.launch {
            qrLoading = true
            qrBadgeError = null
            try {
                // P0-15: Always use real server HMAC-signed QR token from `/api/v1/qr/my-badge`.
                // Never fabricate unsigned local `"SBS27-..."` tokens on error.
                val badge = repo.getQrToken()
                if (badge.token.isNotBlank()) {
                    qrBadge = badge
                    qrBadgeError = null
                } else {
                    qrBadgeError = if (lang == "en") {
                        "Failed to load QR badge token"
                    } else {
                        "Не удалось получить QR-токен бейджа"
                    }
                }
            } catch (e: Exception) {
                qrBadgeError = userErrorMessage(
                    e,
                    if (lang == "en") "Connect to the network to load your QR badge"
                    else "Подключитесь к сети для получения QR-бейджа",
                )
            }
            runCatching { repo.getQrContacts() }.getOrNull()?.let { loaded ->
                qrContacts = loaded
            }
            qrLoading = false
        }
    }

    fun scanQr(
        token: String,
        context: String = "networking",
        meetingId: String? = null,
        onResult: (QrScanResult) -> Unit = {},
    ) {
        if (!requireAccount() || !ensureWritable()) {
            onResult(
                QrScanResult(
                    status = "error",
                    kind = context,
                    message = if (lang == "en") "Sign in required to scan QR codes" else "Для сканирования QR-кода требуется вход",
                ),
            )
            return
        }
        val clean = token.trim()
        if (clean.isEmpty()) {
            onResult(
                QrScanResult(
                    status = "error",
                    kind = context,
                    message = if (lang == "en") "Empty QR code" else "Пустой QR-код",
                ),
            )
            return
        }
        scope.launch {
            try {
                val result = repo.scanQrToken(clean, context = context, meetingId = meetingId)
                if (result.isSuccess) {
                    val confirmedMeetingId = result.meetingId.ifBlank { meetingId.orEmpty() }
                    if (context == "meeting_checkin" && confirmedMeetingId.isNotBlank()) {
                        checkedInMeetingIds = checkedInMeetingIds + confirmedMeetingId
                    }
                    runCatching { repo.getQrContacts() }.getOrNull()?.let { qrContacts = it }
                    showToast(result.message.ifBlank { "QR-код подтверждён" })
                } else {
                    val failMsg = localizeUserFacingError(
                        result.message,
                        ru = lang != "en",
                        fallback = if (lang == "en") "Failed to recognize QR code" else "Не удалось распознать QR-код",
                    )
                    showToast(failMsg)
                }
                onResult(result)
            } catch (e: Exception) {
                val ru = lang != "en"
                val errorMessage = when {
                    e is ApiException && e.code == 401 ->
                        if (ru) "Требуется повторный вход в аккаунт" else "Please sign in again"
                    isConnectivityFailure(e) ->
                        if (!ru) "No network connection. Retry QR scan when online."
                        else "Нет соединения. Повторите сканирование QR-кода при подключении к сети."
                    !e.message.isNullOrBlank() -> localizeUserFacingError(
                        e.message,
                        ru = ru,
                        fallback = if (!ru) "Failed to verify QR code" else "Не удалось проверить QR-код",
                    )
                    else ->
                        if (!ru) "Failed to verify QR code"
                        else "Не удалось проверить QR-код"
                }
                val failure = QrScanResult(
                    status = "error",
                    kind = context,
                    message = errorMessage,
                )
                showToast(errorMessage)
                onResult(failure)
            }
        }
    }

    fun loadAvailability() {
        if (isGuest || profile == null) return
        scope.launch {
            runCatching { repo.getMyAvailabilitySettings() }.getOrNull()?.let { loaded ->
                availabilitySlots = loaded.slots
                availabilityUnavailableAll = loaded.unavailableAll
                loaded.dailyCap?.let { availabilityDailyCap = it.coerceIn(1, 50) }
            }
        }
    }

    fun saveAvailability(slots: List<AvailabilitySlot>, dailyCap: Int = availabilityDailyCap) {
        if (!requireAccount() || !ensureWritable()) return
        val beforeSlots = availabilitySlots
        val beforeCap = availabilityDailyCap
        val beforeUnavailableAll = availabilityUnavailableAll
        val boundedCap = dailyCap.coerceIn(1, 50)
        val explicitlyUnavailable = slots.none { it.available }
        availabilitySlots = slots.filter { it.available }
        availabilityDailyCap = boundedCap
        availabilityUnavailableAll = explicitlyUnavailable
        scope.launch {
            availabilitySaving = true
            try {
                val saved = repo.updateMyAvailabilitySettings(slots, boundedCap)
                availabilitySlots = saved.slots
                availabilityUnavailableAll = saved.unavailableAll || explicitlyUnavailable
                availabilityDailyCap = saved.dailyCap?.coerceIn(1, 50) ?: boundedCap
                meetingOptions.clear()
                showToast(
                    if (availabilityUnavailableAll) {
                        if (lang == "en") "All days disabled — unavailable for new meetings"
                        else "Все дни отключены — новые встречи недоступны"
                    } else {
                        if (lang == "en") "Availability updated (limit $availabilityDailyCap/day)"
                        else "Свободные слоты обновлены (лимит $availabilityDailyCap/день)"
                    },
                )
            } catch (e: Exception) {
                availabilitySlots = beforeSlots
                availabilityDailyCap = beforeCap
                availabilityUnavailableAll = beforeUnavailableAll
                if (isConnectivityFailure(e)) {
                    isOffline = true
                    showToast(
                        if (lang == "en") "No connection. Reconnect to save availability."
                        else "Нет соединения. Подключитесь к сети, чтобы сохранить доступность",
                    )
                } else {
                    showErrorToast(e, "Не удалось сохранить доступность")
                }
            } finally {
                availabilitySaving = false
            }
        }
    }

    // ---------------------------------------------------------------------
    // Session Q&A & 1–5 Star Ratings
    // ---------------------------------------------------------------------

    fun loadSessionEngagement(sessionId: String) {
        if (sessionId.isBlank() || isGuest || profile == null) return
        scope.launch {
            runCatching { repo.getSessionQa(sessionId) }.getOrNull()?.let { loaded ->
                sessionQaMap[sessionId] = loaded
            }
            runCatching { repo.getSessionRating(sessionId) }.getOrNull()?.let { rating ->
                sessionRatingsMap[sessionId] = rating
            }
        }
    }

    fun rateSession(
        sessionId: String,
        stars: Int,
        comment: String,
        onResult: (Boolean) -> Unit = {},
    ) {
        if (!requireAccount() || !ensureWritable()) {
            onResult(false)
            return
        }
        val cleanComment = comment.trim()
        // P1-50: Match backend 1000-char limit cleanly before network call
        if (cleanComment.length > SESSION_RATING_COMMENT_MAX_LENGTH) {
            showToast(
                if (lang == "en") "Comment must be at most $SESSION_RATING_COMMENT_MAX_LENGTH characters"
                else "Комментарий не должен превышать $SESSION_RATING_COMMENT_MAX_LENGTH символов",
            )
            onResult(false)
            return
        }
        if (sessionRatingSubmitting) {
            onResult(false)
            return
        }
        val bounded = stars.coerceIn(1, 5)
        val prev = sessionRatingsMap[sessionId]
        sessionRatingsMap[sessionId] = (prev ?: SessionRatingSummary(sessionId = sessionId)).copy(
            myStars = bounded,
            myComment = cleanComment,
            totalRatings = (prev?.totalRatings ?: 0) + if (prev?.isRated == true) 0 else 1,
            averageStars = if (prev != null && prev.totalRatings > 0) prev.averageStars else bounded.toDouble(),
        )
        scope.launch {
            sessionRatingSubmitting = true
            try {
                sessionRatingsMap[sessionId] = repo.rateSession(sessionId, bounded, cleanComment)
                showToast("Спасибо! Оценка $bounded ★ сохранена")
                onResult(true)
            } catch (e: Exception) {
                // P1-50: Roll back optimistic rating on error and notify caller so UI does not show false success
                if (prev != null) {
                    sessionRatingsMap[sessionId] = prev
                } else {
                    sessionRatingsMap.remove(sessionId)
                }
                if (isConnectivityFailure(e)) {
                    isOffline = true
                    showToast(
                        if (lang == "en") "No connection. Reconnect to submit your rating."
                        else "Нет соединения. Подключитесь к сети, чтобы отправить оценку",
                    )
                } else {
                    showErrorToast(e, "Не удалось сохранить оценку")
                }
                onResult(false)
            } finally {
                sessionRatingSubmitting = false
            }
        }
    }

    fun postSessionQuestion(
        sessionId: String,
        text: String,
        anonymous: Boolean,
        onResult: (Boolean) -> Unit = {},
    ) {
        if (!requireAccount() || !ensureWritable()) {
            onResult(false)
            return
        }
        val clean = text.trim()
        if (clean.isEmpty()) {
            onResult(false)
            return
        }
        if (clean.length > SESSION_QA_MAX_LENGTH) {
            showToast(
                if (lang == "en") "Question must be at most $SESSION_QA_MAX_LENGTH characters"
                else "Вопрос не должен превышать $SESSION_QA_MAX_LENGTH символов",
            )
            onResult(false)
            return
        }
        if (sessionQaSubmitting) {
            onResult(false)
            return
        }
        scope.launch {
            sessionQaSubmitting = true
            try {
                val created = repo.postSessionQa(sessionId, clean, anonymous)
                val existing = sessionQaMap[sessionId].orEmpty().filterNot { it.id == created.id }
                sessionQaMap[sessionId] = listOf(created) + existing
                showToast("Вопрос отправлен спикерам")
                onResult(true)
            } catch (e: Exception) {
                // P1-49: Never fabricate unsynced phantom Q&A items with fake upvotes=1; refresh map to force UI resync
                sessionQaMap[sessionId] = sessionQaMap[sessionId].orEmpty().toList()
                if (isConnectivityFailure(e)) {
                    isOffline = true
                    showToast(
                        if (lang == "en") "No connection. Reconnect to ask a question."
                        else "Нет соединения. Подключитесь к сети, чтобы отправить вопрос",
                    )
                } else {
                    showErrorToast(e, "Не удалось отправить вопрос")
                }
                onResult(false)
            } finally {
                sessionQaSubmitting = false
            }
        }
    }

    fun upvoteSessionQuestion(sessionId: String, qaId: String) {
        if (!requireAccount() || !ensureWritable()) return
        if (qaId.isBlank() || qaId.startsWith("local-")) return
        val before = sessionQaMap[sessionId].orEmpty()
        sessionQaMap[sessionId] = before.map { item ->
            if (item.id != qaId) item
            else if (item.upvoted) item.copy(upvoted = false, upvotes = (item.upvotes - 1).coerceAtLeast(0))
            else item.copy(upvoted = true, upvotes = item.upvotes + 1)
        }
        scope.launch {
            try {
                val updated = repo.upvoteSessionQa(sessionId, qaId)
                sessionQaMap[sessionId] = sessionQaMap[sessionId].orEmpty().map { existing ->
                    if (existing.id != qaId) {
                        existing
                    } else {
                        existing.copy(
                            upvotes = updated.upvotes,
                            upvoted = updated.upvoted,
                            text = updated.text.ifBlank { existing.text },
                            authorName = updated.authorName.ifBlank { existing.authorName },
                            authorAvatarUrl = updated.authorAvatarUrl.ifBlank { existing.authorAvatarUrl },
                            answer = updated.answer.ifBlank { existing.answer },
                            answeredBy = updated.answeredBy.ifBlank { existing.answeredBy },
                            status = updated.status.ifBlank { existing.status },
                            createdAt = updated.createdAt.ifBlank { existing.createdAt },
                        )
                    }
                }
            } catch (e: Exception) {
                // P1-49: Roll back optimistic upvote on error
                sessionQaMap[sessionId] = before
                showErrorToast(e, "Не удалось оценить вопрос")
            }
        }
    }

    fun heartbeatPresence() {
        if (isGuest || profile == null || isOffline) return
        scope.launch { runCatching { repo.heartbeatPresence() } }
    }

    fun refreshPresence(ids: List<String>) {
        if (isGuest || profile == null || isOffline) return
        val clean = ids.filter { it.isNotBlank() }.distinct().take(100)
        if (clean.isEmpty()) return
        scope.launch {
            try {
                val fetched = repo.getPresence(clean)
                presence = presence + fetched.associateBy { it.id }
            } catch (e: Exception) {
                if (isConnectivityFailure(e)) {
                    isOffline = true
                    presence = emptyMap()
                }
            }
        }
    }

    fun refreshChatActivity(chatId: String) {
        if (isGuest || profile == null || isOffline) return
        scope.launch {
            try {
                val activity = repo.getChatActivity(chatId)
                chatActivities = chatActivities + (chatId to activity)
            } catch (e: Exception) {
                if (isConnectivityFailure(e)) {
                    isOffline = true
                    chatActivities = emptyMap()
                }
            }
        }
    }

    fun notifyTyping(chatId: String, typing: Boolean) {
        if (isGuest || profile == null) return
        if (typing && isChatReadOnly(chatId)) return
        if (typing) {
            if (!typingActive.add(chatId)) return
            typingJobs[chatId]?.cancel()
            typingJobs[chatId] = scope.launch {
                while (chatId in typingActive) {
                    if (!isOffline) runCatching { repo.sendTyping(chatId, true) }
                    delay(1500)
                }
            }
        } else {
            if (!typingActive.remove(chatId)) return
            typingJobs.remove(chatId)?.cancel()
            if (!isOffline) scope.launch { runCatching { repo.sendTyping(chatId, false) } }
        }
    }

    fun stopTyping(chatId: String) = notifyTyping(chatId, false)

    private fun stopAllTyping() {
        typingActive.clear()
        typingJobs.values.forEach { it.cancel() }
        typingJobs.clear()
    }

    fun dismissNotification(item: AppNotification) {
        if (item.id in dismissedNotificationIds) return
        dismissedNotificationIds = dismissedNotificationIds + item.id
        val userId = profile?.id?.takeIf { it.isNotBlank() && !isGuest }
        if (userId != null) repo.saveDismissedNotificationIds(userId, dismissedNotificationIds)
        if (item.id.startsWith("server:") && !isGuest) {
            val rawId = item.id.removePrefix("server:")
            scope.launch {
                runCatching {
                    repo.deleteServerNotification(rawId)
                    serverNotifications = serverNotifications.filterNot { it.id == rawId }
                }
            }
        }
    }

    fun markAllNotificationsRead() {
        readNotificationIds = readNotificationIds + notifications.map { it.id }
        persistReadNotificationIds()
        if (!isGuest && profile != null) {
            scope.launch {
                try {
                    repo.markServerNotificationsRead(emptyList(), all = true)
                    serverNotifications = serverNotifications.map { it.copy(read = true) }
                } catch (_: Exception) {
                }
            }
        }
        showToast("Все уведомления прочитаны")
    }

    fun initialsForCurrentUser(): String = profile?.initials ?: if (isGuest) "Г" else "?"

    fun userName(): String = profile?.name.orEmpty()

    fun firstName(): String = profile?.firstName.orEmpty()
}

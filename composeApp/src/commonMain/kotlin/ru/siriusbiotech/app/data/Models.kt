package ru.siriusbiotech.app.data

import ru.siriusbiotech.app.currentMoscowClock

fun initialsOf(name: String): String {
    val parts = name.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
    return when {
        parts.isEmpty() -> "?"
        parts.size == 1 -> parts.first().take(1).uppercase()
        else -> (parts.first().take(1) + parts[1].take(1)).uppercase()
    }
}

fun firstNameOf(name: String): String = name.trim().split(Regex("\\s+")).firstOrNull().orEmpty()

private val MONTHS_GENITIVE = listOf(
    "января", "февраля", "марта", "апреля", "мая", "июня",
    "июля", "августа", "сентября", "октября", "ноября", "декабря",
)

private val MONTHS_NOMINATIVE = listOf(
    "Январь", "Февраль", "Март", "Апрель", "Май", "Июнь",
    "Июль", "Август", "Сентябрь", "Октябрь", "Ноябрь", "Декабрь",
)

fun formatDayMonth(isoDate: String): String {
    val parts = isoDate.take(10).split("-")
    if (parts.size != 3) return isoDate
    val day = parts[2].trimStart('0').ifEmpty { "0" }
    val month = parts[1].toIntOrNull()?.minus(1)?.let { MONTHS_GENITIVE.getOrNull(it) } ?: return isoDate
    return "$day $month"
}

fun addMinutesToClock(clock: String, addMinutes: Int): String {
    val parts = clock.split(":")
    val hour = parts.getOrNull(0)?.toIntOrNull() ?: return clock
    val minute = parts.getOrNull(1)?.toIntOrNull() ?: return clock
    val total = (hour * 60 + minute + addMinutes) % (24 * 60)
    return "${(total / 60).toString().padStart(2, '0')}:${(total % 60).toString().padStart(2, '0')}"
}

/** Demo interests/categories for UI that are not part of the demo backend profiles yet. */
fun personInterests(personId: String): List<String> = when (personId) {
    "mark-levin" -> listOf("Инвестиции", "Биотех", "Генная терапия", "Онкология")
    "maria-kim" -> listOf("CRISPR", "Клеточные модели", "Научные исследования", "Доклиника")
    "dmitry-volkov" -> listOf("Стартап", "мРНК", "Доклиника", "Разработка препаратов")
    "elena-sokolova" -> listOf("Клеточные технологии", "Онкология", "Генная терапия", "Науки о жизни")
    "igor-smirnov" -> listOf("Стартап", "Биоинформатика", "Поиск лекарств")
    "olga-kuznetsova" -> listOf("Клинические исследования", "Онкология", "Терапия")
    "anna-petrova" -> listOf("Партнёрства", "Биотех", "Развитие")
    else -> listOf("Биотех", "Наука")
}

fun personCategory(personId: String): String = when (personId) {
    "mark-levin" -> "Инвестор"
    "maria-kim" -> "Научный сотрудник"
    "dmitry-volkov" -> "Основатель и CEO"
    "elena-sokolova" -> "Научный сотрудник"
    "igor-smirnov" -> "Основатель"
    "olga-kuznetsova" -> "Врач-исследователь"
    "anna-petrova" -> "Сотрудник коммерческой организации"
    else -> "Участник"
}

fun formatDayMonthYear(isoDate: String): String {
    val parts = isoDate.take(10).split("-")
    if (parts.size != 3) return isoDate
    return "${formatDayMonth(isoDate)} ${parts[0]}"
}

fun monthTitle(isoDate: String): String {
    val monthIndex = isoDate.take(10).split("-").getOrNull(1)?.toIntOrNull()?.minus(1)
    return MONTHS_NOMINATIVE.getOrNull(monthIndex ?: -1) ?: "Программа"
}

object Greeting {
    fun forHour(hour: Int): String = when (hour) {
        in 5..11 -> "Доброе утро"
        in 12..17 -> "Добрый день"
        in 18..22 -> "Добрый вечер"
        else -> "Доброй ночи"
    }
}

data class UserProfile(
    val id: String,
    val name: String,
    val role: String,
    val bio: String,
    val company: String,
    val position: String,
    val avatarUrl: String,
    val surname: String = "",
    val givenName: String = "",
    val patronymic: String = "",
    val email: String = "",
    val phone: String = "",
    val category: String = "",
    val interests: List<String> = emptyList(),
    val emailVisibility: String = "after_meeting",
    val phoneVisibility: String = "after_meeting",
    val passwordSet: Boolean = false,
    val passwordChangedAt: String = "",
    val emailVerified: Boolean = true,
    val profileCompleted: Boolean = true,
    val consentAcceptedAt: String = "",
) {
    val initials: String get() = initialsOf(name)
    val firstName: String get() = givenName.ifBlank { firstNameOf(name) }
    val subtitle: String get() = listOf(position, company).filter { it.isNotBlank() }.joinToString(", ")
    fun normalizedInterests(ru: Boolean = true): List<String> = normalizeInterestTags(interests, ru = ru)
}

data class AuthCandidate(
    val selectionId: String,
    val name: String,
    val contact: String,
)

data class PinChallenge(
    val challengeId: String,
    val contact: String,
    val demoCode: String = "",
)

data class OwnProfilePatch(
    val surname: String? = null,
    val givenName: String? = null,
    val patronymic: String? = null,
    val category: String? = null,
    val company: String? = null,
    val position: String? = null,
    val phone: String? = null,
    val bio: String? = null,
    val interests: List<String>? = null,
    val emailVisibility: String? = null,
    val phoneVisibility: String? = null,
    val consent: Boolean? = null,
)

data class SessionItem(
    val id: String,
    val title: String,
    val date: String,
    val startTime: String,
    val endTime: String,
    val room: String,
    val category: String,
    val kind: String,
    val speakers: List<String>,
    val description: String,
    val tags: List<String> = emptyList(),
    val scheduled: Boolean = false,
    val scheduleOverride: Boolean? = null,
    val matchesDirection: Boolean = false,
) {
    val timeRange: String
        get() = if (startTime.isNotBlank()) "$startTime–$endTime" else ""
    val dateLabel: String get() = formatDayMonth(date)
    val speakerLine: String get() = speakers.joinToString(", ")
    val primaryDirection: String get() = tags.firstOrNull() ?: category.ifBlank { "Программа" }
}

enum class AppNotificationKind { Meeting, Chat, Program, News }

sealed interface AppNotificationTarget {
    data class Meeting(val meetingId: String) : AppNotificationTarget
    data class Chat(val chatId: String) : AppNotificationTarget
    data class Session(val sessionId: String) : AppNotificationTarget
    data class Post(val postId: String) : AppNotificationTarget
}

data class AppNotification(
    val id: String,
    val kind: AppNotificationKind,
    val title: String,
    val body: String,
    val timeLabel: String,
    val isToday: Boolean,
    val unread: Boolean,
    val target: AppNotificationTarget,
)

data class AppConfig(
    val forumClosed: Boolean = false,
    val maintenance: Boolean = false,
)

data class ServerNotification(
    val id: String,
    val kind: String,
    val title: String,
    val body: String,
    val targetType: String,
    val targetId: String,
    val createdAt: String,
    val read: Boolean,
    val actorId: String = "",
)

data class RealtimeEvent(
    val type: String,
    val chatId: String = "",
    val personId: String = "",
    val online: Boolean = false,
    val typing: Boolean = false,
)

data class ScheduleConflictItem(
    val title: String,
    val timeLabel: String,
    val isMeeting: Boolean,
)


data class PostItem(
    val id: String,
    val title: String,
    val category: String,
    val date: String,
    val summary: String,
    val body: String,
    val tag: String,
) {
    val readingMinutes: Int
        get() = ((body.ifBlank { summary }.length / 180) + 1).coerceAtLeast(1)
    val paragraphs: List<String>
        get() = body.ifBlank { summary }.split("\n").map { it.trim() }.filter { it.isNotEmpty() }
}

data class Person(
    val id: String,
    val name: String,
    val role: String,
    val company: String,
    val position: String,
    val bio: String,
    val avatarUrl: String,
    val category: String = "",
    val interests: List<String> = emptyList(),
    val contactEmail: String = "",
    val contactPhone: String = "",
) {
    val initials: String get() = initialsOf(name)
    val subtitle: String get() = listOf(position, company).filter { it.isNotBlank() }.joinToString(", ")
    val firstName: String get() = firstNameOf(name)
    val categoryLabel: String get() = category.ifBlank { personCategory(id) }
    val interestList: List<String> get() = localizedInterests(ru = true)
    fun localizedInterests(ru: Boolean = true): List<String> = normalizeInterestTags(interests.ifEmpty { personInterests(id) }, ru = ru)
}

data class SessionInfo(
    val id: String,
    val device: String,
    val createdAt: String,
    val current: Boolean,
) {
    val createdLabel: String
        get() {
            if (createdAt.isBlank()) return ""
            return "${formatDayMonthYear(isoMoscowDate(createdAt))}, ${isoMoscowClock(createdAt)}"
        }
}

data class NotificationSettings(
    val meetings: Boolean = true,
    val messages: Boolean = true,
    val program: Boolean = false,
    val news: Boolean = true,
    val reminders: Boolean = true,
)

data class ChatAttachment(
    val id: String,
    val name: String,
    val mime: String,
    val size: Long,
)

data class PendingAttachment(
    val bytes: ByteArray,
    val name: String,
    val mime: String,
)

data class ForwardDraft(
    val sourceChatId: String,
    val message: ChatMessage,
    val senderName: String,
)

data class PendingOutgoing(
    val chatId: String,
    val tempId: Long,
    val clientMessageId: String,
    val text: String,
    val replyToId: Long? = null,
    val attachments: List<PendingAttachment> = emptyList(),
    val tempAttachmentIds: List<String> = emptyList(),
    val replyPreview: String = "",
    val replySender: String = "",
    val createdAt: String = "",
)

data class ChatSummary(
    val id: String,
    val personId: String,
    val title: String,
    val lastMessage: String,
    val updatedAt: String,
    val unread: Int,
    val lastMessageId: Long,
    val avatarUrl: String = "",
    val kind: String = "direct",
    val groupId: String = "",
    val memberCount: Int = 0,
    val lastSenderName: String = "",
    val online: Boolean = false,
    val readOnly: Boolean = false,
) {
    val initials: String get() = initialsOf(title)
    val isGroup: Boolean get() = kind == "group"
    val updatedMoscowDate: String get() = isoMoscowDate(updatedAt)
    val updatedMoscowClock: String get() = isoMoscowClock(updatedAt)
    val lastMessagePreview: String
        get() = if (isGroup && lastSenderName.isNotBlank() && lastMessage.isNotBlank()) "$lastSenderName: $lastMessage" else lastMessage
}

data class ChatReader(
    val id: String,
    val name: String,
    val avatarUrl: String = "",
)

data class PresenceInfo(
    val id: String,
    val online: Boolean = false,
    val lastSeen: String = "",
)

data class ChatActivity(
    val kind: String = "direct",
    val online: Boolean = false,
    val lastSeen: String = "",
    val typing: Boolean = false,
    val typingUsers: List<ChatReader> = emptyList(),
)

data class ChatMessage(
    val id: Long,
    val senderId: String,
    val text: String,
    val createdAt: String,
    val attachmentId: String,
    val read: Boolean = false,
    val pending: Boolean = false,
    val attachmentName: String = "",
    val attachmentMime: String = "",
    val attachmentSize: Long = 0L,
    val attachments: List<ChatAttachment> = emptyList(),
    val replyToId: Long? = null,
    val replyPreview: String = "",
    val replySender: String = "",
    val forwardedFrom: String = "",
    val senderName: String = "",
    val senderAvatarUrl: String = "",
    val readBy: List<ChatReader> = emptyList(),
    val kind: String = "message",
) {
    val moscowDate: String get() = isoMoscowDate(createdAt)
    val timeLabel: String
        get() = isoMoscowClock(createdAt).ifBlank { currentMoscowClock() }
}

data class GroupMember(
    val id: String,
    val name: String,
    val avatarUrl: String = "",
    val role: String = "member",
    val company: String = "",
    val position: String = "",
    val category: String = "",
) {
    val roleLabel: String
        get() = when (role) {
            "owner" -> "Владелец"
            "admin" -> "Админ"
            else -> "Участник"
        }
    val subtitle: String
        get() = listOf(position, company).filter { it.isNotBlank() }.joinToString(", ").ifBlank { category }
}

data class GroupPermissions(
    val editInfo: String = "admins",
    val addMembers: String = "all",
    val removeMembers: String = "admins",
    val changeRoles: String = "owner",
)

data class GroupCapabilities(
    val editInfo: Boolean = false,
    val addMembers: Boolean = false,
    val removeMembers: Boolean = false,
    val changeRoles: Boolean = false,
    val editAccess: Boolean = false,
    val delete: Boolean = false,
)

data class GroupInfo(
    val id: String,
    val title: String,
    val description: String = "",
    val avatarUrl: String = "",
    val ownerId: String = "",
    val myRole: String = "member",
    val memberCount: Int = 0,
    val members: List<GroupMember> = emptyList(),
    val permissions: GroupPermissions = GroupPermissions(),
    val can: GroupCapabilities = GroupCapabilities(),
) {
    val canEdit: Boolean get() = can.editInfo
    val canDelete: Boolean get() = can.delete
    val canReport: Boolean get() = myRole != "owner"
    fun roleOf(personId: String): String = members.firstOrNull { it.id == personId }?.role ?: ""
}

data class Meeting(
    val id: String,
    val ownerId: String,
    val personId: String,
    val startsAt: String,
    val location: String,
    val title: String,
    val status: String,
    val reason: String = "",
    val message: String = "",
    val tableId: String = "",
    val cancelReason: String = "",
) {
    fun isIncoming(userId: String): Boolean = ownerId != userId && personId == userId
    fun isOutgoing(userId: String): Boolean = ownerId == userId
    fun statusLabel(ru: Boolean): String = when (status.lowercase()) {
        "pending" -> if (ru) "Ожидает ответа" else "Pending"
        "accepted", "confirmed" -> if (ru) "Принята" else "Accepted"
        "declined" -> if (ru) "Отклонена" else "Declined"
        "cancelled", "canceled" -> if (ru) "Отменена" else "Cancelled"
        "expired" -> if (ru) "Истекла" else "Expired"
        "completed", "finished" -> if (ru) "Завершена" else "Completed"
        else -> status
    }
    val statusLabel: String
        get() = statusLabel(ru = true)
    val moscowDate: String
        get() = isoMoscowDate(startsAt)
    val startClock: String
        get() = isoMoscowClock(startsAt).ifBlank { "12:00" }
    val endClock: String
        get() = addMinutesToClock(startClock, 30)
    val timeRangeWithZone: String
        get() = "$startClock–$endClock МСК"
    val dayLabel: String
        get() = formatDayMonth(moscowDate)
    val timeLabel: String
        get() {
            val start = isoMoscowClock(startsAt)
            if (start.length != 5) return ""
            return "$start–${addMinutesToClock(start, 30)} МСК"
        }
    val whenLabel: String get() = "$dayLabel, $timeLabel"
}

data class MeetingTableSlot(
    val tableId: String,
    val label: String = "",
    val zone: String = "Партнёринг",
    val capacity: Int = 2,
    val available: Boolean = true,
) {
    val tableNumber: Int?
        get() = Regex("""(?:table|стол)\s*[#-]?\s*(\d+)""", RegexOption.IGNORE_CASE)
            .find(tableId)
            ?.groupValues
            ?.getOrNull(1)
            ?.toIntOrNull()
            ?: Regex("""(?:table|стол)\s*[#-]?\s*(\d+)""", RegexOption.IGNORE_CASE)
                .find(label)
                ?.groupValues
                ?.getOrNull(1)
                ?.toIntOrNull()
}

data class DeleteCodeChallenge(
    val contact: String,
    val demoCode: String = "",
)

data class PasswordResetChallenge(
    val contact: String,
    val demoCode: String = "",
)

data class MeetingBusy(val start: String, val end: String)

data class MeetingInterval(val start: String, val end: String)

data class MeetingOptions(
    val busy: List<MeetingBusy> = emptyList(),
    val selfAvailability: List<MeetingInterval> = emptyList(),
    val peerAvailability: List<MeetingInterval> = emptyList(),
    val selfUnavailableAll: Boolean = false,
    val peerUnavailableAll: Boolean = false,
    val selfDailyCap: Int? = null,
    val peerDailyCap: Int? = null,
)

data class FavoriteRef(val kind: String, val itemId: String)

data class BootstrapData(
    val sessions: List<SessionItem>,
    val posts: List<PostItem>,
    val people: List<Person>,
    val partners: List<PartnerBoothItem> = emptyList(),
)

class ApiException(message: String, val code: Int = 0) : Exception(message)


data class MapPoint(val x: Float, val y: Float)

data class MapTable(
    val number: Int,
    val x: Float,
    val y: Float,
)

data class MapZone(
    val id: String,
    val number: Int? = null,
    val name: String,
    val category: String,
    val description: String,
    val polygon: List<MapPoint> = emptyList(),
    val point: MapPoint? = null,
    val aliases: List<String> = emptyList(),
    val tables: List<MapTable> = emptyList(),
    val standaloneButton: Boolean = false,
    val outlines: List<List<MapPoint>> = emptyList(),
) {
    val highlightShapes: List<List<MapPoint>>
        get() = outlines.ifEmpty { if (polygon.size >= 3) listOf(polygon) else emptyList() }
    val center: MapPoint
        get() = point ?: polygon.let { pts ->
            if (pts.isEmpty()) MapPoint(0.5f, 0.5f)
            else MapPoint(pts.sumOf { it.x.toDouble() }.toFloat() / pts.size, pts.sumOf { it.y.toDouble() }.toFloat() / pts.size)
        }
    val categoryLabel: String
        get() = when (category) {
            "hall" -> "Зал"
            "partner" -> "Партнёрская зона"
            "stand" -> "Стенд"
            "entrance" -> "Вход"
            else -> "Сервис"
        }
}

data class MapFocusRequest(
    val zoneId: String,
    val tableNumber: Int? = null,
    val title: String = "",
    val subtitle: String = "",
    val returnStack: List<Route> = emptyList(),
    val nonce: Long = 0L,
)

// =========================================================================
// 2027 Unified Models: Recommendations, Polls, Q&A, Partners, QR, Availability
// =========================================================================

data class InterestProfile(
    val personaRole: String = "",
    val goals: List<String> = emptyList(),
    val seekingIntents: List<String> = emptyList(),
    val offeringIntents: List<String> = emptyList(),
    val stageFocus: List<String> = emptyList(),
    val modalities: List<String> = emptyList(),
    val therapeuticAreas: List<String> = emptyList(),
    val interests: List<String> = emptyList(),
    val customTags: List<String> = emptyList(),
    val lookingForText: String = "",
    val onboardingCompleted: Boolean = false,
    val onboardingSkipped: Boolean = false,
    val completionPercent: Int = 0,
    val inferredFromMetadata: Boolean = false,
    val updatedAt: String = "",
)

data class IcebreakerDraft(
    val id: String = "",
    val tone: String = "business",
    val toneLabel: String = "",
    val text: String,
    val groundedFacts: List<String> = emptyList(),
    val nonConfidentialFrame: Boolean = true,
) {
    val displayTone: String
        get() = toneLabel.ifBlank {
            when (tone.lowercase()) {
                "brief", "concise", "short" -> "Краткий"
                "scientific", "science" -> "Научный"
                else -> "Деловой"
            }
        }
}

data class RecMatchCard(
    val personId: String,
    val name: String = "",
    val company: String = "",
    val position: String = "",
    val category: String = "",
    val avatarUrl: String = "",
    val personaRole: String = "",
    val score: Double = 0.0,
    val mutualProbability: Double = 0.0,
    val reasonCode: String = "",
    val reasonHeadline: String = "",
    val reasonBullets: List<String> = emptyList(),
    val matchedTags: List<String> = emptyList(),
    val sharedSessionTitles: List<String> = emptyList(),
    val slotCompatible: Boolean = true,
    val freeSlotsCount: Int = 0,
    val nextCommonSlot: String = "",
    val isExploratory: Boolean = false,
    val scrutabilityTag: String = "",
    val icebreakers: List<IcebreakerDraft> = emptyList(),
    val person: Person? = null,
) {
    val initials: String get() = initialsOf(name.ifBlank { person?.name.orEmpty() })
    val subtitle: String
        get() = listOf(position, company).filter { it.isNotBlank() }.joinToString(", ")
            .ifBlank { person?.subtitle.orEmpty() }
}

data class RecPeopleResponse(
    val items: List<RecMatchCard> = emptyList(),
    val reserveItems: List<RecMatchCard> = emptyList(),
    val revision: String = "",
    val modelRevision: String = "",
    val degraded: Boolean = false,
    val abstained: Boolean = false,
    val abstentionMessage: String = "",
    val dailyLimit: Int = 3,
    val generatedAt: String = "",
    val sourceLabel: String = "",
)

/** Four structured diagnostic hide reasons for session-level re-ranking. */
enum class RecHideReason(val code: String, val label: String) {
    AlreadyKnow("already_know", "Уже знакомы"),
    WrongRoleOrStage("wrong_role_stage", "Не моя роль / стадия"),
    NoTimeToday("no_time_today", "Нет времени сегодня"),
    WrongTopic("not_my_topic", "Не моя тема");

    companion object {
        fun fromCode(code: String?): RecHideReason? = when (code?.trim()?.lowercase()) {
            "already_know" -> AlreadyKnow
            "wrong_role_stage" -> WrongRoleOrStage
            "no_time_today" -> NoTimeToday
            "not_my_topic", "wrong_topic" -> WrongTopic
            else -> null
        }
    }
}

data class RecFeedbackRequest(
    val targetId: String,
    val entityKind: String = "person",
    val action: String = "hide",
    val hideReason: RecHideReason? = null,
    val reasonCode: String = hideReason?.code.orEmpty(),
    val surface: String = "for_you",
    val score: Double? = null,
    val dwellMs: Long? = null,
    val comment: String = "",
)

data class RecSessionCard(
    val sessionId: String,
    val title: String = "",
    val date: String = "",
    val startTime: String = "",
    val endTime: String = "",
    val room: String = "",
    val track: String = "",
    val score: Double = 0.0,
    val reasonCode: String = "session_match",
    val reasonHeadline: String = "",
    val reasonBullets: List<String> = emptyList(),
    val matchedTags: List<String> = emptyList(),
    val hasTimeConflict: Boolean = false,
    val conflictTitle: String = "",
    val walkingMinutes: Int? = null,
    val crowdLevel: String = "",
    val socialProofCount: Int = 0,
    val isSerendipity: Boolean = false,
    val session: SessionItem? = null,
) {
    val timeRange: String
        get() = if (startTime.isNotBlank() && endTime.isNotBlank()) "$startTime–$endTime" else startTime
}

data class RecPartnerCard(
    val partnerId: String,
    val name: String = "",
    val category: String = "",
    val orgType: String = "",
    val booth: String = "",
    val mapZoneId: String = "",
    val logoUrl: String = "",
    val score: Double = 0.0,
    val reasonCode: String = "partner_match",
    val reasonHeadline: String = "",
    val reasonBullets: List<String> = emptyList(),
    val matchedTags: List<String> = emptyList(),
    val topRepId: String = "",
    val topRepName: String = "",
    val hasFreeBoothSlot: Boolean = false,
    val partner: PartnerBoothItem? = null,
) {
    val initials: String get() = initialsOf(name.ifBlank { partner?.name.orEmpty() })
}

data class PollOption(
    val id: String,
    val text: String,
    val imageUrl: String = "",
    val votes: Int = 0,
    val percent: Int = 0,
    val selected: Boolean = false,
)

data class PollItem(
    val id: String,
    val title: String,
    val description: String = "",
    val sessionId: String = "",
    val status: String = "available",
    val kind: String = "single",
    val options: List<PollOption> = emptyList(),
    val totalVotes: Int = 0,
    val myOptionId: String? = null,
    val myOptionIds: List<String> = emptyList(),
    val allowsMultiple: Boolean = false,
    val showResults: Boolean = true,
    val expiresAt: String = "",
    val createdAt: String = "",
) {
    val isVoted: Boolean
        get() = !myOptionId.isNullOrBlank() || myOptionIds.isNotEmpty() || status == "completed"
}

const val SESSION_RATING_COMMENT_MAX_LENGTH = 1000
const val SESSION_QA_MAX_LENGTH = 500

data class SessionQaItem(
    val id: String,
    val sessionId: String,
    val personId: String = "",
    val authorName: String = "",
    val authorAvatarUrl: String = "",
    val text: String,
    val anonymous: Boolean = false,
    val upvotes: Int = 0,
    val upvoted: Boolean = false,
    val status: String = "published",
    val answer: String = "",
    val answeredBy: String = "",
    val createdAt: String = "",
    val updatedAt: String = "",
) {
    val displayAuthor: String
        get() = if (anonymous) "Анонимный участник" else authorName.ifBlank { "Участник" }
    val hasAnswer: Boolean
        get() = answer.isNotBlank()
    val isAnswered: Boolean
        get() = answer.isNotBlank() || status.equals("answered", ignoreCase = true)
    val createdMoscowDate: String
        get() = isoMoscowDate(createdAt)
    val createdMoscowClock: String
        get() = isoMoscowClock(createdAt)
}

data class SessionRatingSummary(
    val sessionId: String,
    val myStars: Int? = null,
    val myComment: String = "",
    val averageStars: Double = 0.0,
    val totalRatings: Int = 0,
    val updatedAt: String = "",
) {
    val isRated: Boolean get() = (myStars ?: 0) in 1..5
}

data class PartnerRep(
    val personId: String,
    val name: String,
    val position: String = "",
    val avatarUrl: String = "",
    val specialty: String = "",
    val availableNow: Boolean = false,
) {
    val initials: String get() = initialsOf(name)
}

data class PartnerBoothItem(
    val id: String,
    val name: String,
    val category: String = "",
    val orgType: String = "",
    val description: String = "",
    val logoUrl: String = "",
    val coverUrl: String = "",
    val websiteUrl: String = "",
    val boothNumber: String = "",
    val mapZoneId: String = "",
    val tags: List<String> = emptyList(),
    val seekingTags: List<String> = emptyList(),
    val offeringTags: List<String> = emptyList(),
    val representatives: List<PartnerRep> = emptyList(),
    val sessionIds: List<String> = emptyList(),
    val bookmarked: Boolean = false,
    val bookingEnabled: Boolean = false,
    val availableSlots: List<String> = emptyList(),
    val isExhibitor: Boolean = true,
    val partnerKind: String = "",
) {
    val initials: String get() = initialsOf(name)
    val hasBoothAssignment: Boolean
        get() = isExhibitor &&
            !partnerKind.equals("media_archive", ignoreCase = true) &&
            (boothNumber.any { it.isDigit() } || mapZoneId.trim().startsWith("stand-", ignoreCase = true))
}

data class QrBadgePayload(
    val token: String,
    val personId: String = "",
    val fullName: String = "",
    val company: String = "",
    val position: String = "",
    val category: String = "",
    val vcard: String = "",
    val deepLinkUrl: String = "",
    val expiresAt: String = "",
    val refreshedAt: String = "",
)

data class QrScanResult(
    val status: String = "ok",
    val kind: String = "contact",
    val title: String = "",
    val message: String = "",
    val personId: String = "",
    val person: Person? = null,
    val meetingId: String = "",
    val sessionId: String = "",
    val partnerId: String = "",
    val scoreDelta: Int = 0,
    val scannedAt: String = "",
) {
    val isSuccess: Boolean
        get() = status in setOf("ok", "checked_in", "contact_saved", "already_saved")
}

data class QrContactItem(
    val id: String,
    val personId: String,
    val name: String,
    val company: String = "",
    val position: String = "",
    val category: String = "",
    val avatarUrl: String = "",
    val email: String = "",
    val phone: String = "",
    val context: String = "networking",
    val note: String = "",
    val scannedAt: String = "",
) {
    val initials: String get() = initialsOf(name)
    val subtitle: String get() = listOf(position, company).filter { it.isNotBlank() }.joinToString(", ")
    val scannedMoscowDate: String get() = isoMoscowDate(scannedAt)
    val scannedMoscowClock: String get() = isoMoscowClock(scannedAt)
}

data class AvailabilitySlot(
    val start: String,
    val end: String,
    val date: String = isoMoscowDate(start),
    val available: Boolean = true,
    val label: String = "",
) {
    val startClock: String get() = isoMoscowClock(start)
    val endClock: String get() = isoMoscowClock(end)
    val timeRange: String
        get() = if (startClock.isNotBlank() && endClock.isNotBlank()) "$startClock–$endClock" else ""
}

data class AvailabilitySettings(
    val slots: List<AvailabilitySlot> = emptyList(),
    val dailyCap: Int? = null,
    val unavailableAll: Boolean = false,
)

data class EventComponentFlag(
    val id: String,
    val title: String = "",
    val subtitle: String = "",
    val icon: String = "",
    val enabled: Boolean = true,
    val badgeCount: Int = 0,
    val order: Int = 0,
    val expiresAt: String = "",
)

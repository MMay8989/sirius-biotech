package ru.siriusbiotech.app.data

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.random.Random
import ru.siriusbiotech.app.PickedPhoto
import ru.siriusbiotech.app.currentMoscowClock
import ru.siriusbiotech.app.currentMoscowDate
import ru.siriusbiotech.app.currentMoscowMillis
import ru.siriusbiotech.app.parseMoscowDateTimeMillis
import ru.siriusbiotech.app.design.UI_SCALE_DEFAULT
import ru.siriusbiotech.app.design.normalizeUiScale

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
    data object UiScale : Route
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
    var splashProgress by mutableStateOf(0.06f)
        private set
    var loginMethod by mutableStateOf(LoginMethod.EmailCode)
        private set
    var loginBusy by mutableStateOf(false)
        private set
    var loginError by mutableStateOf<String?>(null)
        private set
    var serverUrl by mutableStateOf(repo.getBaseUrl())
        private set
    var uiScale by mutableStateOf(normalizeUiScale(repo.getUiScale()))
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
    var aiRecommendations by mutableStateOf<List<RecMatchCard>>(emptyList())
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
    private var nextTempMessageId = -1L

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
                it.personId == "maria-kim" && it.updatedAt.take(10) == todayMoscow
            } ?: unreadList.firstOrNull { it.updatedAt.take(10) == todayMoscow }
                ?: unreadList.firstOrNull()
            notificationChat?.let { chat ->
                val chatDate = chat.updatedAt.take(10)
                val chatTime = chat.updatedAt.substringAfter('T', "").take(5).ifBlank { "09:13" }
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
        val date = item.createdAt.take(10)
        val today = date == currentMoscowDate()
        val time = item.createdAt.substringAfter('T', "").take(5)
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
                showToast(e.message ?: "Не удалось изменить беззвучный режим")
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
        stopAllTyping()
        repo.stopNetworkMonitoring()
        scope.cancel()
    }

    private fun restoreSession() {
        scope.launch {
            splashProgress = 0.08f
            refreshSystemConfig()
            splashProgress = 0.22f
            if (maintenance) return@launch
            try {
                val restored = repo.restoreSession()
                if (restored == null) {
                    stage = AppStage.Welcome
                } else {
                    profile = restored
                    isGuest = false
                    outgoingQueue.clear()
                    outgoingQueue.addAll(runCatching { repo.loadCachedOutbox() }.getOrDefault(emptyList()))
                    splashProgress = 0.42f
                    stage = AppStage.Splash
                    val load = async { loadRemoteData() }
                    runSplashProgress(1500) { load.await() }
                    stage = AppStage.Main
                    tab = MainTab.Home
                    stack = emptyList()
                    flushOutgoingQueue()
                }
            } catch (_: Exception) {
                splashProgress = 0f
                stage = AppStage.Welcome
            }
        }
    }

    /**
     * Drives the SYS-01 progress bar while real startup work is running.
     * The bar approaches the cap smoothly, waits for both the task and the
     * minimum splash duration, then completes before the screen changes.
     */
    private suspend fun runSplashProgress(minDurationMs: Long, waitFor: suspend () -> Unit) {
        coroutineScope {
            var current = splashProgress.coerceAtLeast(0.08f)
            splashProgress = current
            val cap = 0.82f
            val ticker = launch {
                while (isActive && current < cap) {
                    delay(70)
                    current = (current + (cap - current) * 0.12f + 0.012f).coerceAtMost(cap)
                    splashProgress = current
                }
            }
            val minimum = launch { delay(minDurationMs) }
            waitFor()
            minimum.join()
            ticker.cancel()
        }
        splashProgress = 1f
        delay(260)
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
        val currentProfile = repo.getProfile()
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
        aiRecommendations = runCatching { repo.getRecSysPeople(limit = 3).items }.getOrDefault(emptyList())
        favorites = fav
        chats = loadedChats
        meetings = loadedMeetings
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
        try {
            val boot = repo.loadBootstrap()
            sessions = boot.sessions
            posts = boot.posts
            people = boot.people
        } catch (_: Exception) {
            // background refresh error keeps the current snapshot
        }
    }

    fun showLogin() {
        loginError = null
        authScreen = AuthScreen.Login
        authCandidates = emptyList()
        otpDemoCode = ""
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
                val loggedIn = repo.loginByCode(code)
                profile = loggedIn
                loginBusy = false
                splashProgress = 0.08f
                stage = AppStage.Splash
                val load = async { loadRemoteData() }
                try {
                    runSplashProgress(1700) { load.await() }
                    stage = AppStage.Main
                    tab = MainTab.Home
                    stack = emptyList()
                } catch (e: Exception) {
                    splashProgress = 0f
                    repo.logout()
                    profile = null
                    stage = AppStage.Login
                    loginError = e.message ?: "Не удалось загрузить данные"
                }
            } catch (e: Exception) {
                loginBusy = false
                loginError = e.message ?: "Не удалось войти"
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
        val clean = email.trim()
        if (clean.isEmpty() || '@' !in clean) {
            loginError = "Введите почту, указанную при регистрации"
            return
        }
        if (loginBusy) return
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
                    else -> authCandidates = items
                }
            } catch (e: Exception) {
                loginError = e.message ?: "Не удалось найти участника"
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
                loginError = e.message ?: "Не удалось отправить код"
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
                loginError = e.message ?: "Не удалось отправить код повторно"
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
            try {
                repo.verifyPin(otpChallengeId, clean)
                val details = repo.getProfile()
                profile = details
                otpChallengeId = ""
                otpEmail = ""
                otpDemoCode = ""
                if (profileCompleteForMain(details)) {
                    splashProgress = 0.08f
                    stage = AppStage.Splash
                    val load = async { loadRemoteData() }
                    try {
                        runSplashProgress(1500) { load.await() }
                        stage = AppStage.Main
                        tab = MainTab.Home
                        stack = emptyList()
                        authScreen = AuthScreen.Login
                    } catch (e: Exception) {
                        splashProgress = 0f
                        repo.logout()
                        profile = null
                        stage = AppStage.Login
                        authScreen = AuthScreen.Login
                        loginError = e.message ?: "Не удалось загрузить данные"
                    }
                } else {
                    initOnboarding(details)
                    onboardingStep = 0
                    onboardingError = null
                    authScreen = AuthScreen.Onboarding
                }
            } catch (e: Exception) {
                loginError = e.message ?: "Неверный или просроченный код"
            } finally {
                loginBusy = false
            }
        }
    }

    private fun profileCompleteForMain(details: UserProfile): Boolean =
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
                val loggedIn = repo.passwordLogin(email, password)
                profile = loggedIn
                loginBusy = false
                splashProgress = 0.08f
                stage = AppStage.Splash
                val load = async { loadRemoteData() }
                try {
                    runSplashProgress(1500) { load.await() }
                    stage = AppStage.Main
                    tab = MainTab.Home
                    stack = emptyList()
                    authScreen = AuthScreen.Login
                } catch (e: Exception) {
                    splashProgress = 0f
                    repo.logout()
                    profile = null
                    stage = AppStage.Login
                    loginError = e.message ?: "Не удалось загрузить данные"
                }
            } catch (e: Exception) {
                loginBusy = false
                loginError = e.message ?: "Не удалось войти"
            }
        }
    }

    private fun initOnboarding(profile: UserProfile) {
        val nameParts = profile.name.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
        draftSurname = profile.surname.ifBlank { nameParts.lastOrNull().orEmpty() }
        draftGivenName = profile.givenName.ifBlank { nameParts.firstOrNull().orEmpty() }
        draftPatronymic = profile.patronymic
        draftCategory = normalizeProfileCategory(profile.category.ifBlank { personCategory(profile.id).takeIf { it != "Участник" }.orEmpty() })
        draftCompany = profile.company
        draftPosition = profile.position
        draftPhone = profile.phone
        draftBio = profile.bio
        draftInterests = profile.interests
        onboardingDone = false
    }

    fun onboardingBack() {
        if (onboardingBusy) return
        onboardingError = null
        when {
            onboardingStep > 0 -> onboardingStep -= 1
            else -> {
                repo.logout()
                profile = null
                authScreen = AuthScreen.Login
                authCandidates = emptyList()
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
            3 -> onboardingStep = 4
            else -> Unit
        }
    }

    fun onboardingStepNext() {
        onboardingError = null
        if (onboardingStep < 4) onboardingStep += 1
    }

    fun finishOnboarding(password: String?) {
        if (onboardingBusy) return
        val cleanPassword = password?.trim().orEmpty()
        if (cleanPassword.isNotEmpty() && cleanPassword.length < 12) {
            onboardingError = "Пароль должен быть не короче 12 символов"
            return
        }
        scope.launch {
            onboardingBusy = true
            onboardingError = null
            try {
                var updated = repo.patchOwnProfile(
                    OwnProfilePatch(
                        surname = draftSurname.trim(),
                        givenName = draftGivenName.trim(),
                        patronymic = draftPatronymic.trim(),
                        category = draftCategory.trim(),
                        company = draftCompany.trim(),
                        position = draftPosition.trim(),
                        phone = draftPhone.trim(),
                        bio = draftBio.trim(),
                        interests = draftInterests,
                    ),
                )
                if (cleanPassword.isNotEmpty()) updated = repo.setPassword(cleanPassword)
                profile = updated
                onboardingDone = true
                onboardingBusy = false
                splashProgress = 0.08f
                stage = AppStage.Splash
                val load = async { loadRemoteData() }
                try {
                    runSplashProgress(1600) { load.await() }
                    stage = AppStage.Main
                    tab = MainTab.Home
                    stack = emptyList()
                    authScreen = AuthScreen.Login
                } catch (e: Exception) {
                    splashProgress = 0f
                    stage = AppStage.Login
                    authScreen = AuthScreen.Onboarding
                    onboardingStep = 4
                    onboardingError = e.message ?: "Не удалось загрузить данные"
                }
            } catch (e: Exception) {
                onboardingError = e.message ?: "Не удалось сохранить профиль"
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
                recoveryError = e.message ?: "Не удалось отправить код"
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
                recoveryError = e.message ?: "Не удалось изменить пароль"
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
        aiRecommendations = emptyList()
                aiRecommendations = emptyList()
                accountSessions = emptyList()
                serverNotifications = emptyList()
                notifiedServerIds = emptySet()
                sessions = boot.sessions
                posts = boot.posts
                people = boot.people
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
                splashProgress = 0.08f
                stage = AppStage.Splash
                runSplashProgress(1200) { }
                stage = AppStage.Main
            } catch (e: Exception) {
                if (e is ApiException && e.code == 0) isOffline = true
                showToast(e.message ?: "Не удалось открыть гостевой режим")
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
        loginBusy = false
        loginError = null
        authCandidates = emptyList()
        otpContact = ""
        otpDemoCode = ""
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
        showToast("Уведомления появятся после подключения backend")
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
        showToast("Поддержка: support@example.ru")
    }

    fun showAboutUnavailable() {
        showToast("Сириус.Биотех 2027, демо-прототип 0.1")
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
        showToast("Адрес сервера: $serverUrl")
    }

    fun getSuggestedServerUrls(): List<String> = repo.getSuggestedBaseUrls()

    private fun handleUnauthorizedSession() {
        scope.launch {
            if (unauthorizedHandling || isGuest) return@launch
            if (profile == null && stage != AppStage.Main && stage != AppStage.Splash) return@launch
            unauthorizedHandling = true
            try {
                logout()
            } finally {
                unauthorizedHandling = false
            }
        }
    }

    fun logout() {
        repo.logout()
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
        meetingActionId = null
        bookingSubmitting = false
        bookingError = null
        meetingsTab = 0
        stack = emptyList()
        tab = MainTab.Home
        mapFocus = null
        loginError = null
        authScreen = AuthScreen.Login
        authCandidates = emptyList()
        otpContact = ""
        otpDemoCode = ""
        otpChallengeId = ""
        otpEmail = ""
        onboardingStep = 0
        onboardingBusy = false
        onboardingError = null
        onboardingDone = false
        recoveryBusy = false
        recoveryError = null
        resetRecoveryState()
        stage = AppStage.Welcome
    }

    fun selectTab(next: MainTab) {
        pendingForwards.clear()
        mapFocus = null
        stack = emptyList()
        tab = next
    }

    fun clearMapFocus() { mapFocus = null }

    fun openMapForSession(session: SessionItem) {
        val zone = MapVenueData.zoneForRoom(session.room, session.kind, session.category)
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
        val table = Regex("""стол\s*(\d+)""", RegexOption.IGNORE_CASE).find(meeting.location)?.groupValues?.getOrNull(1)?.toIntOrNull()
        mapFocusCounter += 1
        mapFocus = MapFocusRequest(
            zoneId = "partner",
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
                profile = repo.patchOwnProfile(patch)
                refreshPeopleQuietly()
                showToast(successMessage)
                onSuccess()
            } catch (e: Exception) {
                profileError = e.message ?: "Не удалось сохранить профиль"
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
                showToast(e.message ?: "Не удалось загрузить фото")
            } finally {
                avatarUploading = false
            }
        }
    }

    fun openBlockedUsers() {
        stack = stack + Route.BlockedUsers
        scope.launch { runCatching { blockedUsers = repo.getBlockedUsers() } }
    }
    fun openHiddenRecommendations() { stack = stack + Route.HiddenRecommendations }
    fun openPrivacyPolicy() { stack = stack + Route.PrivacyPolicy }
    fun openSupport() { stack = stack + Route.Support }
    fun openNotificationSettings() { stack = stack + Route.NotificationSettings }
    fun openAboutApp() { stack = stack + Route.AboutApp }
    fun openUiScale() { stack = stack + Route.UiScale }

    fun updateUiScale(value: Float) {
        val next = normalizeUiScale(value)
        if (next == uiScale) return
        uiScale = next
        repo.saveUiScale(next)
    }

    fun resetUiScale() {
        updateUiScale(UI_SCALE_DEFAULT)
    }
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
                runCatching { repo.sendRecSysFeedback(person.id, "hide", "already_know") }
                showToast("Скрыто. Вернуть можно в настройках")
            } catch (e: Exception) {
                hiddenRecommendations = before
                showToast(e.message ?: "Не удалось скрыть рекомендацию")
            }
        }
    }

    fun restoreRecommendation(personId: String) {
        val before = hiddenRecommendations
        hiddenRecommendations = before.filterNot { it.id == personId }
        scope.launch {
            try {
                repo.restoreRecommendation(personId)
                showToast("Участник возвращён в рекомендации")
            } catch (e: Exception) {
                hiddenRecommendations = before
                showToast(e.message ?: "Не удалось вернуть рекомендацию")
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
                showToast(e.message ?: "Не удалось заблокировать пользователя")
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
                showToast(e.message ?: "Не удалось разблокировать пользователя")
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
                reportError = e.message ?: "Не удалось отправить жалобу"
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
                settingsError = e.message ?: "Не удалось загрузить сеансы"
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
                settingsError = e.message ?: "Не удалось завершить сеанс"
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
                settingsError = e.message ?: "Не удалось завершить сеансы"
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
                passwordSetupError = e.message ?: "Не удалось установить пароль"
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
                passwordSetupError = e.message ?: "Не удалось отправить код"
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
                passwordSetupError = e.message ?: "Не удалось изменить пароль"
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
                deleteError = e.message ?: "Не удалось отправить код"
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
                logout()
                showToast("Аккаунт удалён")
            } catch (e: Exception) {
                deleteBusy = false
                deleteError = e.message ?: "Неверный или просроченный код"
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
    fun openGroupEditor(groupId: String? = null) {
        if (!requireAccount() || !ensureWritable()) return
        groupError = null
        stack = stack + Route.GroupEditor(groupId)
        if (groupId != null) loadGroup(groupId)
    }
    fun openGroupSettings(groupId: String) {
        stack = stack + Route.GroupSettings(groupId)
        loadGroup(groupId)
    }
    fun openGroupAddMembers(groupId: String) {
        if (!requireAccount() || !ensureWritable()) return
        groupError = null
        stack = stack + Route.GroupAddMembers(groupId)
        loadGroup(groupId)
    }
    fun clearGroupError() { groupError = null }

    fun loadGroup(groupId: String) {
        scope.launch {
            groupLoading[groupId] = true
            try {
                groupInfo[groupId] = repo.getGroup(groupId)
                groupError = null
            } catch (e: Exception) {
                groupError = e.message ?: "Не удалось загрузить группу"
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
                groupError = e.message ?: "Не удалось создать группу"
            } finally {
                groupActionBusy = false
            }
        }
    }

    fun updateGroup(groupId: String, title: String, description: String, photo: PickedPhoto?, onUpdated: () -> Unit) {
        if (!requireAccount() || !ensureWritable()) return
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
                groupError = e.message ?: "Не удалось сохранить группу"
            } finally {
                groupActionBusy = false
            }
        }
    }

    fun updateGroupPermissions(groupId: String, permissions: GroupPermissions) {
        if (!requireAccount() || !ensureWritable()) return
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
                groupError = e.message ?: "Не удалось сохранить настройки доступа"
                showToast(groupError ?: "Не удалось сохранить настройки доступа")
            } finally {
                groupActionBusy = false
            }
        }
    }

    fun addGroupMembers(groupId: String, personIds: List<String>, onUpdated: () -> Unit = {}) {
        if (!requireAccount() || !ensureWritable()) return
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
                groupError = e.message ?: "Не удалось добавить участников"
                showToast(groupError ?: "Не удалось добавить участников")
            } finally {
                groupActionBusy = false
            }
        }
    }

    fun updateGroupMemberRole(groupId: String, personId: String, role: String) {
        if (groupActionBusy) return
        scope.launch {
            groupActionBusy = true
            try {
                groupInfo[groupId] = repo.updateGroupMemberRole(groupId, personId, role)
                refreshThread(groupId)
            } catch (e: Exception) {
                showToast(e.message ?: "Не удалось изменить роль")
            } finally {
                groupActionBusy = false
            }
        }
    }

    fun removeGroupMember(groupId: String, personId: String) {
        if (groupActionBusy) return
        scope.launch {
            groupActionBusy = true
            try {
                groupInfo[groupId] = repo.removeGroupMember(groupId, personId)
                refreshChatsQuietly()
                refreshThread(groupId)
                showToast("Участник удалён")
            } catch (e: Exception) {
                showToast(e.message ?: "Не удалось удалить участника")
            } finally {
                groupActionBusy = false
            }
        }
    }

    fun leaveGroup(groupId: String) {
        if (groupActionBusy) return
        scope.launch {
            groupActionBusy = true
            try {
                repo.leaveGroup(groupId)
                cleanupLeftGroup(groupId)
                showToast("Вы вышли из группы")
            } catch (e: Exception) {
                showToast(e.message ?: "Не удалось покинуть группу")
            } finally {
                groupActionBusy = false
            }
        }
    }

    fun deleteGroup(groupId: String) {
        if (groupActionBusy) return
        scope.launch {
            groupActionBusy = true
            try {
                repo.deleteGroup(groupId)
                cleanupLeftGroup(groupId)
                showToast("Группа удалена")
            } catch (e: Exception) {
                showToast(e.message ?: "Не удалось удалить группу")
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
                val boot = repo.loadBootstrap()
                val currentProfile = repo.getProfile()
                val fav = repo.getFavorites()
                val loadedChats = repo.getChats()
                val loadedMeetings = repo.getMeetings()
                val hidden = runCatching { repo.getHiddenRecommendations() }.getOrNull()
                val blocked = runCatching { repo.getBlockedUsers() }.getOrNull()
                val sessionsList = runCatching { repo.getSessions() }.getOrNull()
                profile = currentProfile
                sessions = boot.sessions
                posts = boot.posts
                people = boot.people
                aiRecommendations = runCatching { repo.getRecSysPeople(limit = 3).items }.getOrDefault(emptyList())
                favorites = fav
                chats = loadedChats.sortedByDescending { it.updatedAt }
                meetings = loadedMeetings
                if (hidden != null) hiddenRecommendations = hidden
                if (blocked != null) blockedUsers = blocked
                if (sessionsList != null) accountSessions = sessionsList
                val usedCache = repo.consumeCacheFallback() || !repo.isNetworkAvailable()
                if (usedCache) {
                    isOffline = true
                } else {
                    val openGroup = currentRoute
                    if (openGroup is Route.GroupChat && groupInfo.containsKey(openGroup.groupId)) {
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
                if (e is ApiException && e.code == 0) isOffline = true
                if (showToast) showToast(e.message ?: "Не удалось обновить данные")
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
        AppStage.Main -> stack.isNotEmpty() || tab != MainTab.Home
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
                            stack = focus.returnStack
                        } else {
                            pendingForwards.clear()
                            mapFocus = null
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

    private fun showToast(message: String) {
        toastMessage = message
        toastId += 1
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
                showToast(e.message ?: "Не удалось сохранить избранное")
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
                showToast(e.message ?: "Не удалось изменить расписание")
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
                meeting.startsAt.take(10) == date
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
                showToast(e.message ?: "Не удалось обновить встречу")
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
                showToast(e.message ?: "Не удалось отменить встречу")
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
                showToast(e.message ?: "Не удалось загрузить свободные слоты")
            } finally {
                meetingOptionsLoading[personId] = false
            }
        }
    }

    private fun meetingErrorMessage(e: Exception, conflictMessage: String): String = when {
        e is ApiException && e.code == 409 -> conflictMessage
        e is ApiException && e.code == 422 -> "Проверьте выбранные данные встречи"
        else -> e.message ?: "Не удалось отправить встречу"
    }

    fun createBooking(
        personId: String,
        date: String,
        slotRange: String,
        table: Int,
        title: String,
        message: String,
        onSuccess: () -> Unit,
    ) {
        val cleanTitle = title.trim()
        if (personId.isBlank() || cleanTitle.isEmpty()) {
            bookingError = "Укажите тему встречи"
            return
        }
        if (bookingSubmitting) return
        scope.launch {
            bookingSubmitting = true
            bookingError = null
            try {
                val startClock = slotRange.substringBefore('–')
                val created = repo.createMeeting(
                    personId = personId,
                    startsAt = meetingSlotIso(date, startClock),
                    location = "Стол $table, партнёринг",
                    title = cleanTitle,
                    message = message.trim(),
                )
                meetings = meetings + created
                meetingOptions.remove(personId)
                stack = stack.dropLastWhile { it is Route.Booking } + Route.BookingSuccess(created.id, isCounter = false)
                onSuccess()
            } catch (e: Exception) {
                bookingError = meetingErrorMessage(e, "Это время уже занято. Выберите другой слот.")
                showToast(bookingError ?: "Не удалось создать встречу")
                loadMeetingOptions(personId, force = true)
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
        if (bookingSubmitting) return
        scope.launch {
            bookingSubmitting = true
            bookingError = null
            try {
                val startClock = slotRange.substringBefore('–')
                val created = repo.counterMeeting(
                    meetingId = meetingId,
                    startsAt = meetingSlotIso(date, startClock),
                    location = "Стол $table, партнёринг",
                    title = cleanTitle,
                    message = message.trim(),
                )
                val closedStatus = if (original.ownerId == me) "cancelled" else "declined"
                val closed = original.copy(status = closedStatus, reason = "Предложено другое время")
                meetings = meetings.map { if (it.id == meetingId) closed else it } + created
                meetingOptions.remove(otherId)
                stack = stack.dropLastWhile { it is Route.CounterOffer } +
                    Route.BookingSuccess(created.id, isCounter = true)
                onSuccess()
            } catch (e: Exception) {
                bookingError = meetingErrorMessage(e, "Это время уже занято. Выберите другое время.")
                showToast(bookingError ?: "Не удалось предложить другое время")
                loadMeetingOptions(otherId, force = true)
            } finally {
                bookingSubmitting = false
            }
        }
    }

    private fun outboxPendingMessages(chatId: String): List<ChatMessage> {
        val me = profile?.id.orEmpty()
        return outgoingQueue.filter { it.chatId == chatId }.map { item ->
            val tempAttachments = item.attachments.mapIndexed { index, pending ->
                ChatAttachment(
                    id = "temp-${-item.tempId}-$index",
                    name = pending.name.trim().ifBlank { if (pending.mime.startsWith("image/")) "Фото" else "Файл" },
                    mime = pending.mime.ifBlank { "application/octet-stream" },
                    size = pending.bytes.size.toLong(),
                )
            }
            ChatMessage(
                id = item.tempId,
                senderId = me,
                text = item.text,
                createdAt = pendingCreatedAt(),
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
                    showToast(e.message ?: "Не удалось загрузить сообщения")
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
        if (!requireAccount() || !ensureWritable()) return
        val clean = text.trim()
        if (clean.isEmpty() || threadSending[chatId] == true) return
        val me = profile?.id.orEmpty()
        val tempId = nextTempMessageId--
        val (replyPreview, replySender) = replyPreviewFor(chatId, replyToId, me)
        val pending = ChatMessage(
            id = tempId,
            senderId = me,
            text = clean,
            createdAt = pendingCreatedAt(),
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
        )
        if (isOffline) {
            outgoingQueue.add(item)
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
                    if (outgoingQueue.none { it.tempId == tempId }) outgoingQueue.add(item)
                    persistOutbox()
                    showToast("Нет соединения. Сообщение отправится позже")
                } else {
                    threads[chatId] = threads[chatId].orEmpty().filterNot { it.id == tempId }
                    showToast(e.message ?: "Сообщение не отправлено")
                }
            } finally {
                threadSending[chatId] = false
            }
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
        item.tempAttachmentIds.forEach { attachmentBytes.remove(it) }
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
        val tempId = nextTempMessageId--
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
            createdAt = pendingCreatedAt(),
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
        outgoingQueue.add(
            PendingOutgoing(
                chatId = chatId,
                tempId = tempId,
                clientMessageId = newClientMessageId(),
                text = text.trim(),
                replyToId = replyToId,
                attachments = attachments,
                tempAttachmentIds = tempAttachments.map { it.id },
                replyPreview = replyPreview,
                replySender = replySender,
            ),
        )
        persistOutbox()
        onSent()
        showToast("Нет соединения. Сообщение отправится позже")
    }

    private fun flushOutgoingQueue() {
        if (isOffline || flushingOutgoing || outgoingQueue.isEmpty()) return
        scope.launch {
            flushingOutgoing = true
            try {
                val snapshot = outgoingQueue.toList()
                for (item in snapshot) {
                    if (isOffline) break
                    threadSending[item.chatId] = true
                    try {
                        deliverOutgoing(item)
                        outgoingQueue.remove(item)
                    } catch (e: Exception) {
                        if (isConnectivityFailure(e)) {
                            isOffline = true
                            break
                        } else {
                            threads[item.chatId] = threads[item.chatId].orEmpty().filterNot { it.id == item.tempId }
                            item.tempAttachmentIds.forEach { attachmentBytes.remove(it) }
                            outgoingQueue.remove(item)
                            showToast(e.message ?: "Сообщение не отправлено")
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
        if (!requireAccount() || !ensureWritable()) return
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
                    showToast(e.message ?: "Не удалось отправить вложения")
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
                showToast(e.message ?: "Не удалось удалить сообщение")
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
                showToast(e.message ?: "Не удалось переслать сообщение")
            } finally {
                chatAttachmentSending[chatId] = false
            }
        }
    }

    fun loadAttachment(chatId: String, attachmentId: String, isImage: Boolean) {
        if (attachmentId.isBlank() || attachmentBytes.containsKey(attachmentId) || attachmentLoading[attachmentId] == true) return
        scope.launch {
            attachmentLoading[attachmentId] = true
            try {
                attachmentBytes[attachmentId] = repo.downloadChatAttachment(chatId, attachmentId, isImage)
            } catch (e: Exception) {
                showToast(e.message ?: "Не удалось загрузить вложение")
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
                showToast(e.message ?: "Не удалось очистить чат")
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
                showToast(e.message ?: "Не удалось создать диалог")
            } finally {
                creatingChat = false
            }
        }
    }

    fun refreshChats() {
        scope.launch { refreshChatsQuietly() }
    }

    private suspend fun refreshChatsQuietly() {
        try {
            chats = repo.getChats().sortedByDescending { it.updatedAt }
        } catch (e: Exception) {
            if (e is ApiException && e.code == 0) isOffline = true
            // keep previous state
        }
    }

    fun recommendedPeople(): List<Person> {
        val me = profile?.id
        val hiddenIds = hiddenRecommendations.map { it.id }.toSet()
        val candidates = people.filter { it.id != me && it.id !in hiddenIds }
        val aiOrdered = aiRecommendations.mapNotNull { card ->
            candidates.firstOrNull { it.id == card.personId }
        }
        val preferred = listOf("mark-levin", "maria-kim", "dmitry-volkov")
        val curated = preferred.mapNotNull { id -> candidates.firstOrNull { it.id == id } }
        val rest = candidates.filterNot { it.id in preferred }
        return (aiOrdered + curated + rest).distinctBy { it.id }.take(3)
    }

    fun recommendationReasons(person: Person): List<String> {
        val ai = aiRecommendations.firstOrNull { it.personId == person.id }
        if (ai != null) {
            val merged = buildList {
                if (ai.reasonHeadline.isNotBlank()) add(ai.reasonHeadline)
                addAll(ai.reasonBullets.filter { it.isNotBlank() })
                if (isEmpty() && ai.matchedTags.isNotEmpty()) add("Общие интересы: " + ai.matchedTags.joinToString(", "))
            }.distinct()
            if (merged.isNotEmpty()) return merged.take(4)
        }
        return when (person.id) {
            "mark-levin" -> listOf(
                "Общие интересы: генная терапия, онкология, CAR-T",
                "Вы ищете партнёрство, Марк инвестирует в команды на ранних стадиях",
                "Оба работаете с генной терапией и онкологией",
            )
            "maria-kim" -> listOf(
                "Общие интересы: CRISPR, клеточные модели",
                "Оба работаете с научными исследованиями и доклиникой",
            )
            "dmitry-volkov" -> listOf(
                "Общие интересы: мРНК, доклиника",
                "Оба работаете с разработкой и запуском препаратов",
            )
            else -> listOf(
                "Общие интересы: биотехнологии и партнёрство",
            )
        }
    }

    /** Compact text for the expandable panel on NEWS-01. */
    fun recommendationSummary(person: Person): String {
        val ai = aiRecommendations.firstOrNull { it.personId == person.id }
        if (ai != null) {
            val parts = buildList {
                if (ai.reasonHeadline.isNotBlank()) add(ai.reasonHeadline)
                addAll(ai.reasonBullets.filter { it.isNotBlank() })
                if (isEmpty() && ai.matchedTags.isNotEmpty()) add("Общие интересы: " + ai.matchedTags.joinToString(", "))
            }.distinct()
            if (parts.isNotEmpty()) return parts.joinToString(". ") + "."
        }
        return when (person.id) {
        "mark-levin" -> "Общие интересы: генная терапия, онкология и CAR-T. Вы ищете партнёрство, Марк инвестирует в команды на ранних стадиях."
        "maria-kim" -> "Общие интересы: CRISPR и клеточные модели. Оба работаете с научными исследованиями и доклиникой."
        "dmitry-volkov" -> "Общие интересы: мРНК и доклиника. Оба работаете с разработкой и запуском препаратов."
        else -> recommendationReasons(person).joinToString(". ") + "."
        }
    }

    fun recommendationBrief(person: Person): String = when (person.id) {
        "mark-levin" -> "Общий фокус на генной терапии и онкологии"
        "maria-kim" -> "Общий интерес к CRISPR и клеточным моделям"
        "dmitry-volkov" -> "Общий интерес к мРНК и доклинике"
        else -> recommendationReasons(person).firstOrNull()?.replaceFirstChar { it.lowercase() }
            ?: "совпадение по интересам и темам программы"
    }

    fun recommendationTag(person: Person): String = when (person.id) {
        "mark-levin" -> "Генная терапия"
        "maria-kim" -> "CRISPR"
        "dmitry-volkov" -> "мРНК"
        else -> person.company.ifBlank { "Биотех" }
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

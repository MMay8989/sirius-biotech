package ru.siriusbiotech.app.data

interface AppRepository {
    fun getBaseUrl(): String
    fun setBaseUrl(url: String)
    fun getSuggestedBaseUrls(): List<String>
    fun startNetworkMonitoring(onChange: (Boolean) -> Unit)
    fun stopNetworkMonitoring()
    fun showSystemNotification(title: String, body: String) {}
    fun claimNotificationDelivery(id: String): Boolean = true
    fun setCacheFallbackListener(listener: () -> Unit)
    fun setUnauthorizedListener(listener: () -> Unit) {}
    fun isForegroundActive(): Boolean = true
    fun consumeCacheFallback(): Boolean
    fun isNetworkAvailable(): Boolean
    fun saveLastSyncAt(value: String)
    fun getLastSyncAt(): String
    fun clearLocalCache()
    suspend fun saveCachedOutbox(items: List<PendingOutgoing>)
    suspend fun loadCachedOutbox(): List<PendingOutgoing>
    fun isDemoBuild(): Boolean = true

    suspend fun restoreSession(): UserProfile?
    suspend fun loginByCode(code: String): UserProfile
    fun logout()
    suspend fun logoutRemote(): Boolean {
        logout()
        return false
    }

    suspend fun searchSurname(surname: String): List<AuthCandidate>
    suspend fun searchEmail(email: String): List<AuthCandidate>
    suspend fun sendPin(selectionId: String): PinChallenge
    suspend fun verifyPin(challengeId: String, code: String): UserProfile
    suspend fun passwordLogin(email: String, password: String): UserProfile
    suspend fun setPassword(password: String): UserProfile
    suspend fun submitRecovery(surname: String, contact: String): String
    suspend fun requestPasswordReset(email: String): PasswordResetChallenge
    suspend fun confirmPasswordReset(email: String, code: String, password: String)
    suspend fun requestPasswordChangeCode(): PasswordResetChallenge
    suspend fun changePasswordWithCode(code: String, password: String): UserProfile

    suspend fun getProfile(): UserProfile
    suspend fun patchOwnProfile(patch: OwnProfilePatch): UserProfile
    suspend fun uploadAvatar(bytes: ByteArray, mimeType: String): UserProfile
    suspend fun loadBootstrap(): BootstrapData
    suspend fun loadPublicBootstrap(): BootstrapData
    suspend fun getNews(): List<PostItem> = emptyList()
    suspend fun getAppConfig(): AppConfig
    suspend fun getServerNotifications(): List<ServerNotification>
    suspend fun markServerNotificationsRead(ids: List<String>, all: Boolean)
    suspend fun deleteServerNotification(id: String)
    fun getReadNotificationIds(userId: String): Set<String>
    fun saveReadNotificationIds(userId: String, ids: Set<String>)
    fun getDismissedNotificationIds(userId: String): Set<String>
    fun saveDismissedNotificationIds(userId: String, ids: Set<String>)
    fun getSeenNotificationIds(userId: String): Set<String> = emptySet()
    fun saveSeenNotificationIds(userId: String, ids: Set<String>) {}
    fun hasSeenNotificationState(userId: String): Boolean = false
    suspend fun heartbeatPresence()
    suspend fun getPresence(ids: List<String>): List<PresenceInfo>
    suspend fun getChatActivity(chatId: String): ChatActivity
    suspend fun sendTyping(chatId: String, typing: Boolean)
    suspend fun streamEvents(onEvent: (RealtimeEvent) -> Unit)
    suspend fun getMutedPeople(): List<Person>
    suspend fun mutePerson(personId: String)
    suspend fun unmutePerson(personId: String)

    suspend fun getBlockedUsers(): List<Person>
    suspend fun blockPerson(personId: String)
    suspend fun unblockPerson(personId: String)
    suspend fun getHiddenRecommendations(): List<Person>
    suspend fun hideRecommendation(personId: String)
    suspend fun restoreRecommendation(personId: String)
    suspend fun sendReport(targetType: String, targetId: String, reason: String, comment: String)
    suspend fun getSessions(): List<SessionInfo>
    suspend fun revokeSession(sessionId: String)
    suspend fun revokeOtherSessions()
    suspend fun requestAccountDeletion(): DeleteCodeChallenge
    suspend fun confirmAccountDeletion(code: String)
    fun getNotificationSettings(): NotificationSettings
    fun saveNotificationSettings(settings: NotificationSettings)
    fun appVersionName(): String
    fun appVersionCode(): Long

    suspend fun getFavorites(): List<FavoriteRef>
    suspend fun saveFavorites(items: List<FavoriteRef>)
    suspend fun setSessionScheduled(sessionId: String, included: Boolean): SessionItem

    suspend fun getChats(): List<ChatSummary>
    suspend fun getMessages(chatId: String): List<ChatMessage>
    suspend fun sendMessage(chatId: String, text: String, replyToId: Long? = null, forwardedFrom: String? = null, clientMessageId: String? = null): ChatMessage
    suspend fun deleteMessage(chatId: String, messageId: Long)
    suspend fun uploadChatAttachment(chatId: String, bytes: ByteArray, name: String, mime: String): ChatAttachment
    suspend fun sendAttachmentMessage(chatId: String, attachmentIds: List<String>, text: String, replyToId: Long? = null, forwardedFrom: String? = null, clientMessageId: String? = null): ChatMessage
    suspend fun downloadChatAttachment(chatId: String, attachmentId: String, isImage: Boolean): ByteArray
    suspend fun clearChat(chatId: String)
    suspend fun markChatRead(chatId: String, lastReadId: Long)
    suspend fun createChat(personId: String): ChatSummary

    suspend fun getGroup(groupId: String): GroupInfo
    suspend fun createGroup(title: String, description: String, memberIds: List<String>): GroupInfo
    suspend fun updateGroup(groupId: String, title: String?, description: String?): GroupInfo
    suspend fun updateGroupPermissions(groupId: String, permissions: GroupPermissions): GroupInfo
    suspend fun uploadGroupAvatar(groupId: String, bytes: ByteArray, mimeType: String): GroupInfo
    suspend fun addGroupMembers(groupId: String, personIds: List<String>): GroupInfo
    suspend fun updateGroupMemberRole(groupId: String, personId: String, role: String): GroupInfo
    suspend fun removeGroupMember(groupId: String, personId: String): GroupInfo
    suspend fun leaveGroup(groupId: String)
    suspend fun deleteGroup(groupId: String)

    suspend fun getMeetings(): List<Meeting>
    suspend fun patchMeeting(meetingId: String, status: String, reason: String? = null): Meeting
    suspend fun getMeetingOptions(personId: String): MeetingOptions
    suspend fun getAvailableTables(date: String, time: String): List<MeetingTableSlot> = emptyList()
    suspend fun createMeeting(
        personId: String,
        startsAt: String,
        location: String,
        title: String,
        message: String = "",
        tableId: String = "",
    ): Meeting
    suspend fun createMeeting(
        personId: String,
        startsAt: String,
        location: String,
        title: String,
        message: String = "",
        tableId: String = "",
        customLocation: Boolean,
    ): Meeting = createMeeting(
        personId = personId,
        startsAt = startsAt,
        location = location,
        title = title,
        message = message,
        tableId = if (customLocation) "custom" else tableId,
    )
    suspend fun counterMeeting(
        meetingId: String,
        startsAt: String,
        location: String,
        title: String,
        message: String = "",
        tableId: String = "",
    ): Meeting
    suspend fun counterMeeting(
        meetingId: String,
        startsAt: String,
        location: String,
        title: String,
        message: String = "",
        tableId: String = "",
        customLocation: Boolean,
    ): Meeting = counterMeeting(
        meetingId = meetingId,
        startsAt = startsAt,
        location = location,
        title = title,
        message = message,
        tableId = if (customLocation) "custom" else tableId,
    )

    // ---------------------------------------------------------------------
    // Recommendations, Interest Profiling & Hybrid Vector Pack
    // ---------------------------------------------------------------------

    suspend fun getInterestProfile(): InterestProfile = InterestProfile()
    suspend fun updateInterestProfile(profile: InterestProfile): InterestProfile = profile
    suspend fun getRecommendedPeople(limit: Int = 5): RecPeopleResponse = RecPeopleResponse()
    suspend fun getRecommendedSessions(limit: Int = 10): List<RecSessionCard> = emptyList()
    suspend fun getRecommendedPartners(limit: Int = 10): List<RecPartnerCard> = emptyList()
    suspend fun sendRecFeedback(request: RecFeedbackRequest) {}
    suspend fun getIcebreakers(targetId: String): List<IcebreakerDraft> = emptyList()
    suspend fun downloadVectorPack(): ByteArray = ByteArray(0)

    // ---------------------------------------------------------------------
    // Polls, Session Q&A & Session Ratings
    // ---------------------------------------------------------------------

    suspend fun getPolls(): List<PollItem> = emptyList()
    suspend fun votePoll(pollId: String, optionId: String): PollItem =
        PollItem(id = pollId, title = "", myOptionId = optionId, status = "completed")
    suspend fun getSessionQa(sessionId: String): List<SessionQaItem> = emptyList()
    suspend fun postSessionQa(sessionId: String, text: String, anonymous: Boolean = false): SessionQaItem =
        SessionQaItem(id = "", sessionId = sessionId, text = text, anonymous = anonymous)
    suspend fun upvoteSessionQa(sessionId: String, qaId: String): SessionQaItem =
        SessionQaItem(id = qaId, sessionId = sessionId, text = "", upvoted = true)
    suspend fun getSessionRating(sessionId: String): SessionRatingSummary =
        SessionRatingSummary(sessionId = sessionId)
    suspend fun rateSession(sessionId: String, stars: Int, comment: String = ""): SessionRatingSummary =
        SessionRatingSummary(sessionId = sessionId, myStars = stars, myComment = comment)

    // ---------------------------------------------------------------------
    // Partners & Exhibitor Booths
    // ---------------------------------------------------------------------

    suspend fun getPartners(query: String = "", category: String = ""): List<PartnerBoothItem> = emptyList()
    suspend fun togglePartnerBookmark(partnerId: String): Boolean = false
    suspend fun bookPartnerSlot(partnerId: String, date: String, time: String, topic: String = ""): Meeting =
        Meeting(
            id = "",
            ownerId = "",
            personId = partnerId,
            startsAt = "${date}T${time}:00+03:00",
            location = "",
            title = topic,
            status = "pending",
        )

    // ---------------------------------------------------------------------
    // Digital QR Badge, Scanner & Contacts
    // ---------------------------------------------------------------------

    suspend fun getMyQrBadge(): QrBadgePayload = QrBadgePayload(token = "")
    suspend fun getQrToken(): QrBadgePayload = getMyQrBadge()
    suspend fun scanQrToken(token: String, context: String = "networking", meetingId: String? = null): QrScanResult =
        QrScanResult(status = "invalid", message = "Сканирование временно недоступно")
    suspend fun getQrContacts(): List<QrContactItem> = emptyList()

    // ---------------------------------------------------------------------
    // Meeting Availability & Dynamic Event Components
    // ---------------------------------------------------------------------

    suspend fun getMyAvailability(): List<AvailabilitySlot> = emptyList()
    suspend fun updateMyAvailability(slots: List<AvailabilitySlot>): List<AvailabilitySlot> = slots
    suspend fun getMyAvailabilitySettings(): AvailabilitySettings {
        val slots = getMyAvailability()
        val explicitUnavailable = slots.isNotEmpty() && slots.none { it.available }
        return AvailabilitySettings(
            slots = slots.filter { it.available },
            dailyCap = null,
            unavailableAll = explicitUnavailable,
        )
    }
    suspend fun updateMyAvailabilitySettings(
        slots: List<AvailabilitySlot>,
        dailyCap: Int?,
    ): AvailabilitySettings {
        val updated = updateMyAvailability(slots)
        return AvailabilitySettings(
            slots = updated.filter { it.available },
            dailyCap = dailyCap,
            unavailableAll = slots.none { it.available },
        )
    }
    suspend fun getEventComponents(): List<EventComponentFlag> = emptyList()
}

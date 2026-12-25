package ru.siriusbiotech.app.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.siriusbiotech.app.design.siriusBackground
import ru.siriusbiotech.app.data.AppState
import ru.siriusbiotech.app.data.formatDayMonth
import ru.siriusbiotech.app.design.AppCard
import ru.siriusbiotech.app.design.DetailTopBar
import ru.siriusbiotech.app.design.RemotePhoto
import ru.siriusbiotech.app.design.SiriusColors
import ru.siriusbiotech.app.design.Tag
import ru.siriusbiotech.app.design.WireText

/**
 * SCH-04, карточка спикера: фото, данные, bio и сессии.
 * Для участников с заполненным профилем берём данные из people; для архивных
 * спикеров без профиля показываем имя и доступные сессии.
 */
@Composable
fun SpeakerScreen(state: AppState, name: String, personId: String? = null) {
    val person = remember(name, personId, state.people) {
        personId?.let { id -> state.people.firstOrNull { it.id == id } }
            ?: state.people.firstOrNull {
                it.name.equals(name.trim(), ignoreCase = true) ||
                    it.name.contains(name.trim(), ignoreCase = true) ||
                    name.trim().contains(it.name, ignoreCase = true)
            }
    }
    val displayName = person?.name ?: name.ifBlank { "Спикер" }
    val parts = displayName.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
    val lastName = parts.drop(1).joinToString(" ").ifBlank { parts.firstOrNull().orEmpty() }
    val firstName = if (parts.size > 1) parts.first() else ""
    val sessions = remember(name, person, state.sessions) {
        val keys = listOfNotNull(name.takeIf { it.isNotBlank() }, person?.name)
        state.sessions.filter { session ->
            session.speakers.any { speaker ->
                keys.any { key -> speaker.equals(key, ignoreCase = true) || speaker.contains(key, ignoreCase = true) }
            }
        }.sortedWith(compareBy({ it.date }, { it.startTime }, { it.title }))
    }

    Column(Modifier.fillMaxSize().siriusBackground()) {
        DetailTopBar(title = "Спикер", onBack = { state.handleBack() })
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 17.dp),
        ) {
            Spacer(Modifier.height(10.dp))
            AppCard(padding = PaddingValues(17.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    RemotePhoto(url = person?.avatarUrl, size = 78.dp)
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        if (lastName.isNotBlank()) {
                            WireText(
                                text = lastName,
                                size = 23.sp,
                                lineHeight = 26.sp,
                                weight = FontWeight.Bold,
                                color = SiriusColors.Ink,
                            )
                        }
                        if (firstName.isNotBlank()) {
                            WireText(
                                text = firstName,
                                size = 18.sp,
                                lineHeight = 21.sp,
                                weight = FontWeight.SemiBold,
                                color = SiriusColors.Ink,
                            )
                        }
                        if (person != null) {
                            val org = person.company
                            val role = person.position
                            if (org.isNotBlank()) {
                                WireText(
                                    text = org,
                                    size = 13.sp,
                                    lineHeight = 17.sp,
                                    weight = FontWeight.SemiBold,
                                    color = SiriusColors.TealDark,
                                    modifier = Modifier.padding(top = 5.dp),
                                )
                            }
                            if (role.isNotBlank()) {
                                WireText(
                                    text = role,
                                    size = 12.5.sp,
                                    lineHeight = 16.sp,
                                    color = SiriusColors.Muted,
                                    modifier = Modifier.padding(top = 2.dp),
                                )
                            }
                            val tags = person.interestList.take(3)
                            if (tags.isNotEmpty()) {
                                Spacer(Modifier.height(7.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    tags.forEach { Tag(it) }
                                }
                            }
                        } else {
                            WireText(
                                text = "Спикер программы",
                                size = 12.5.sp,
                                lineHeight = 16.sp,
                                color = SiriusColors.Muted,
                                modifier = Modifier.padding(top = 5.dp),
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(18.dp))
            WireText("О спикере", size = 18.sp, lineHeight = 22.sp, weight = FontWeight.Bold, color = SiriusColors.Ink)
            Spacer(Modifier.height(7.dp))
            WireText(
                text = person?.bio?.takeIf { it.isNotBlank() }
                    ?: "Информация о спикере появится позже.",
                size = 14.5.sp,
                lineHeight = 21.sp,
                color = SiriusColors.Muted,
            )
            Spacer(Modifier.height(20.dp))
            WireText("Сессии", size = 18.sp, lineHeight = 22.sp, weight = FontWeight.Bold, color = SiriusColors.Ink)
            Spacer(Modifier.height(9.dp))
            if (sessions.isEmpty()) {
                WireText(
                    text = "Сессии спикера не найдены",
                    size = 13.5.sp,
                    lineHeight = 18.sp,
                    color = SiriusColors.Muted,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    sessions.forEach { session ->
                        AppCard(
                            onClick = { state.openSession(session.id) },
                            padding = PaddingValues(15.dp),
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    WireText(
                                        text = session.title,
                                        size = 14.sp,
                                        lineHeight = 18.sp,
                                        weight = FontWeight.Bold,
                                        color = SiriusColors.Ink,
                                        maxLines = 2,
                                    )
                                    WireText(
                                        text = listOf(
                                            formatDayMonth(session.date),
                                            session.startTime,
                                            session.room.takeIf { it.isNotBlank() },
                                        ).filterNotNull().joinToString(", "),
                                        size = 12.sp,
                                        lineHeight = 15.sp,
                                        color = SiriusColors.Muted,
                                        modifier = Modifier.padding(top = 3.dp),
                                    )
                                }
                                Spacer(Modifier.width(8.dp))
                                WireText("→", size = 14.sp, lineHeight = 17.sp, color = SiriusColors.Muted, softWrap = false)
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(28.dp))
        }
    }
}

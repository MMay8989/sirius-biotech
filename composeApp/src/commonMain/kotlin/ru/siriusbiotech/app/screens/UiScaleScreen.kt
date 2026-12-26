package ru.siriusbiotech.app.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.siriusbiotech.app.design.siriusBackground
import ru.siriusbiotech.app.data.AppState
import ru.siriusbiotech.app.design.AppCard
import ru.siriusbiotech.app.design.LocalThemeRevealController
import ru.siriusbiotech.app.design.Avatar
import ru.siriusbiotech.app.design.DetailTopBar
import ru.siriusbiotech.app.design.SiriusButton
import ru.siriusbiotech.app.design.SiriusButtonKind
import ru.siriusbiotech.app.design.SiriusColors
import ru.siriusbiotech.app.design.UI_SCALE_OPTIONS
import ru.siriusbiotech.app.design.WireChip
import ru.siriusbiotech.app.design.WireText
import ru.siriusbiotech.app.design.ThemeSlider
import ru.siriusbiotech.app.design.formatUiScale
import ru.siriusbiotech.app.design.normalizeUiScale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun UiScaleScreen(state: AppState) {
    val themeReveal = LocalThemeRevealController.current
    var themeSwitchOrigin by remember { mutableStateOf(Offset.Zero) }
    val applyTheme: (Boolean) -> Unit = { next ->
        themeReveal.reveal(themeSwitchOrigin) { state.setDarkTheme(next) }
    }
    val selected = normalizeUiScale(state.uiScale)
    Column(Modifier.fillMaxSize().siriusBackground()) {
        DetailTopBar(title = "Масштаб интерфейса", onBack = { state.handleBack() })
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 17.dp),
        ) {
            Spacer(Modifier.height(10.dp))
            WireText(
                text = "Выберите удобный масштаб. Изменение применяется сразу и сохраняется на этом устройстве.",
                size = 14.sp,
                lineHeight = 20.sp,
                color = SiriusColors.Muted,
            )
            Spacer(Modifier.height(16.dp))
            AppCard(padding = PaddingValues(17.dp)) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    WireText(
                        text = "Текущий масштаб",
                        size = 12.sp,
                        lineHeight = 16.sp,
                        color = SiriusColors.Muted,
                    )
                    WireText(
                        text = formatUiScale(selected),
                        size = 34.sp,
                        lineHeight = 38.sp,
                        weight = FontWeight.ExtraBold,
                        color = SiriusColors.Ink,
                        letterSpacing = 0.sp,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                    WireText(
                        text = if (selected == 1f) "Базовый размер" else "Отличается от базового",
                        size = 11.5.sp,
                        lineHeight = 15.sp,
                        color = SiriusColors.Muted,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                    Spacer(Modifier.height(16.dp))
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        UI_SCALE_OPTIONS.forEach { option ->
                            WireChip(
                                text = formatUiScale(option),
                                selected = selected == option,
                                onClick = { state.updateUiScale(option) },
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
            AppCard(padding = PaddingValues(horizontal = 17.dp, vertical = 10.dp)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { applyTheme(!state.darkTheme) }
                        .padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        WireText(
                            text = "Тема приложения",
                            size = 14.5.sp,
                            lineHeight = 19.sp,
                            weight = FontWeight.Medium,
                            color = SiriusColors.Ink,
                        )
                        WireText(
                            text = if (state.darkTheme) "Тёмная" else "Светлая",
                            size = 11.5.sp,
                            lineHeight = 15.sp,
                            color = SiriusColors.Muted,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    ThemeSlider(
                        checked = state.darkTheme,
                        onCheckedChange = applyTheme,
                        modifier = Modifier.onGloballyPositioned { coordinates ->
                            themeSwitchOrigin = coordinates.boundsInWindow().center
                        },
                    )
                }
            }
            Spacer(Modifier.height(16.dp))
            AppCard(padding = PaddingValues(16.dp)) {
                WireText(
                    text = "Пример интерфейса",
                    size = 13.sp,
                    lineHeight = 17.sp,
                    weight = FontWeight.Bold,
                    color = SiriusColors.Ink,
                )
                WireText(
                    text = "Так будут выглядеть текст, карточки и элементы управления при выбранном масштабе.",
                    size = 13.sp,
                    lineHeight = 19.sp,
                    color = SiriusColors.Muted,
                    modifier = Modifier.padding(top = 4.dp),
                )
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Avatar("АП", size = 42.dp, fontSize = 12)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        WireText(
                            text = "Анна Петрова",
                            size = 14.5.sp,
                            lineHeight = 18.sp,
                            weight = FontWeight.Bold,
                            color = SiriusColors.Ink,
                        )
                        WireText(
                            text = "Руководитель направления, Биотех Лаб",
                            size = 11.5.sp,
                            lineHeight = 15.sp,
                            color = SiriusColors.Muted,
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                SiriusButton("Пример кнопки", onClick = {}, height = 48.dp)
            }
            Spacer(Modifier.height(14.dp))
            SiriusButton(
                text = "Сбросить к 100%",
                onClick = { state.resetUiScale() },
                kind = SiriusButtonKind.Secondary,
                enabled = selected != 1f,
                height = 50.dp,
            )
            Spacer(Modifier.height(28.dp))
        }
    }
}

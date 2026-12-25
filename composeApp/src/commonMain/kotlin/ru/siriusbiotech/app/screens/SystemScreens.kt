package ru.siriusbiotech.app.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.siriusbiotech.app.design.siriusBackground
import ru.siriusbiotech.app.design.AppCard
import ru.siriusbiotech.app.design.SiriusButton
import ru.siriusbiotech.app.design.SiriusButtonKind
import ru.siriusbiotech.app.design.SiriusColors
import ru.siriusbiotech.app.design.SiriusShape
import ru.siriusbiotech.app.design.WireText

@Composable
fun MaintenanceScreen(onRetry: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .siriusBackground()
            .padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(
            modifier = Modifier.size(72.dp).clip(SiriusShape).background(SiriusColors.WarnBg),
            contentAlignment = Alignment.Center,
        ) {
            WireText("!", size = 34.sp, lineHeight = 36.sp, weight = FontWeight.ExtraBold, color = SiriusColors.Warn)
        }
        Spacer(Modifier.height(20.dp))
        WireText(
            text = "Сервис временно недоступен",
            size = 22.sp,
            lineHeight = 27.sp,
            weight = FontWeight.ExtraBold,
            color = SiriusColors.Ink,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(10.dp))
        WireText(
            text = "Мы уже восстанавливаем работу приложения. Попробуйте повторить чуть позже.",
            size = 14.sp,
            lineHeight = 20.sp,
            color = SiriusColors.Muted,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(22.dp))
        AppCard(padding = androidx.compose.foundation.layout.PaddingValues(16.dp)) {
            WireText("Поддержка", size = 12.sp, lineHeight = 15.sp, weight = FontWeight.Bold, color = SiriusColors.Muted)
            Spacer(Modifier.height(5.dp))
            WireText("support@siriusbiotech.ru", size = 15.sp, lineHeight = 19.sp, weight = FontWeight.SemiBold, color = SiriusColors.TealDark)
            Spacer(Modifier.height(4.dp))
            WireText("Напишите нам, если проблема не исчезнет.", size = 12.5.sp, lineHeight = 16.sp, color = SiriusColors.Muted)
        }
        Spacer(Modifier.height(20.dp))
        SiriusButton("Повторить", onClick = onRetry, modifier = Modifier.fillMaxWidth())
    }
}

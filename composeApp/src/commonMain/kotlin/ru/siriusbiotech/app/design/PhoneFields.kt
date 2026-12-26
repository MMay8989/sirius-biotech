package ru.siriusbiotech.app.design

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.siriusbiotech.app.AppFontFamily
import ru.siriusbiotech.app.data.formatPhoneNationalInput
import ru.siriusbiotech.app.data.updatePhoneCountry
import ru.siriusbiotech.app.data.updatePhoneNational

private fun selectionAfterDigits(text: String, digitCount: Int): Int {
    if (digitCount <= 0) return 0
    var seen = 0
    text.forEachIndexed { index, ch ->
        if (ch.isDigit()) {
            seen += 1
            if (seen == digitCount) return index + 1
        }
    }
    return text.length
}

/**
 * Split phone editor: a compact country-code field with fixed '+' and a national
 * number field masked as 123-456-78-90.
 */
@Composable
fun PhoneNumberFields(
    countryCode: String,
    nationalDigits: String,
    onCountryChange: (String) -> Unit,
    onNationalDigitsChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    label: String = "Телефон",
    placeholder: String = "123-456-78-90",
    onDark: Boolean = false,
    enabled: Boolean = true,
    error: String? = null,
    compact: Boolean = false,
) {
    val shape = SiriusShape
    val codeInteraction = remember { MutableInteractionSource() }
    val nationalInteraction = remember { MutableInteractionSource() }
    val codeFocused by codeInteraction.collectIsFocusedAsState()
    val nationalFocused by nationalInteraction.collectIsFocusedAsState()
    val formattedNational = formatPhoneNationalInput(nationalDigits)
    var codeFieldValue by remember {
        mutableStateOf(
            TextFieldValue(
                text = countryCode,
                selection = TextRange(countryCode.length),
            ),
        )
    }
    var nationalFieldValue by remember {
        mutableStateOf(
            TextFieldValue(
                text = formattedNational,
                selection = TextRange(formattedNational.length),
            ),
        )
    }
    LaunchedEffect(countryCode) {
        if (codeFieldValue.text != countryCode) {
            codeFieldValue = TextFieldValue(
                text = countryCode,
                selection = TextRange(countryCode.length),
            )
        }
    }
    LaunchedEffect(formattedNational) {
        if (nationalFieldValue.text != formattedNational) {
            nationalFieldValue = TextFieldValue(
                text = formattedNational,
                selection = TextRange(formattedNational.length),
            )
        }
    }
    val hasError = !error.isNullOrBlank()
    val fieldBackground = if (onDark) {
        if (enabled) Color.White.copy(alpha = 0.97f) else Color.White.copy(alpha = 0.6f)
    } else {
        if (enabled) SiriusColors.Surface else SiriusColors.SoftBg
    }
    val fieldBorder = when {
        hasError -> SiriusColors.Danger
        onDark && codeFocused -> Color.White
        onDark && nationalFocused -> Color.White
        onDark -> Color.White.copy(alpha = 0.55f)
        codeFocused || nationalFocused -> SiriusColors.Teal
        else -> SiriusColors.Line
    }
    val focusedBorderWidth = if (onDark && (codeFocused || nationalFocused)) 2.dp else 1.5.dp
    val labelColor = if (onDark) Color.White.copy(alpha = 0.94f) else SiriusColors.Muted
    val codeMirror = rememberImeMirrorModifier(
        value = "+$countryCode",
        isPassword = false,
        focused = codeFocused,
        label = label,
        placeholder = "7",
        onDark = onDark,
        singleLine = true,
    )
    val nationalMirror = rememberImeMirrorModifier(
        value = formattedNational,
        isPassword = false,
        focused = nationalFocused,
        label = label,
        placeholder = placeholder,
        onDark = onDark,
        singleLine = true,
    )
    Column(modifier = modifier.fillMaxWidth()) {
        if (label.isNotBlank()) {
            WireText(
                text = label,
                size = 11.sp,
                lineHeight = 14.sp,
                weight = if (onDark) FontWeight.SemiBold else FontWeight.Normal,
                color = if (hasError) SiriusColors.Danger else labelColor,
                modifier = Modifier.padding(bottom = 6.dp),
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val codeWidth = if (compact) 72.dp else 80.dp
            Box(
                modifier = Modifier
                    .width(codeWidth)
                    .height(50.dp)
                    .clip(shape)
                    .background(fieldBackground)
                    .border(focusedBorderWidth, if (hasError) SiriusColors.Danger else fieldBorder, shape),
                contentAlignment = Alignment.CenterStart,
            ) {
                BasicTextField(
                    value = codeFieldValue,
                    onValueChange = { newValue ->
                        val raw = newValue.text
                        val parts = updatePhoneCountry(raw, nationalDigits)
                        val digitsBeforeCursor = raw.take(
                            newValue.selection.start.coerceIn(0, raw.length),
                        ).count { it.isDigit() }
                        val formattedCode = parts.countryCode
                        val newSelection = selectionAfterDigits(
                            formattedCode,
                            digitsBeforeCursor.coerceAtMost(formattedCode.count { it.isDigit() }),
                        )
                        codeFieldValue = TextFieldValue(
                            text = formattedCode,
                            selection = TextRange(newSelection),
                        )
                        onCountryChange(formattedCode)
                        if (parts.nationalDigits != nationalDigits) {
                            onNationalDigitsChange(parts.nationalDigits)
                        }
                    },
                    modifier = Modifier.fillMaxWidth().height(50.dp).then(codeMirror),
                    enabled = enabled,
                    singleLine = true,
                    textStyle = TextStyle(
                        fontFamily = AppFontFamily,
                        fontSize = 14.sp,
                        lineHeight = 18.sp,
                        color = if (onDark) Color(0xFF1F2A2C) else SiriusColors.Ink,
                    ),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                    interactionSource = codeInteraction,
                    cursorBrush = SolidColor(if (onDark) Color(0xFF0E7C82) else SiriusColors.Teal),
                    decorationBox = { inner ->
                        Row(
                            modifier = Modifier.fillMaxWidth().height(50.dp).padding(horizontal = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            WireText(
                                text = "+",
                                size = 14.sp,
                                lineHeight = 18.sp,
                                color = if (onDark) Color(0xFF1F2A2C) else SiriusColors.Ink,
                                softWrap = false,
                            )
                            Spacer(Modifier.width(3.dp))
                            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                                if (countryCode.isEmpty()) {
                                    WireText(
                                        text = "7",
                                        size = 14.sp,
                                        lineHeight = 18.sp,
                                        color = if (onDark) Color(0xFF8C9A9C) else SiriusColors.Placeholder,
                                        maxLines = 1,
                                        softWrap = false,
                                    )
                                }
                                inner()
                            }
                        }
                    },
                )
            }
            Spacer(Modifier.width(8.dp))
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(50.dp)
                    .clip(shape)
                    .background(fieldBackground)
                    .border(focusedBorderWidth, if (hasError) SiriusColors.Danger else fieldBorder, shape),
                contentAlignment = Alignment.CenterStart,
            ) {
                BasicTextField(
                    value = nationalFieldValue,
                    onValueChange = { newValue ->
                        val raw = newValue.text
                        val parts = updatePhoneNational(raw, countryCode)
                        val digitsBeforeCursor = raw.take(
                            newValue.selection.start.coerceIn(0, raw.length),
                        ).count { it.isDigit() }
                        val newFormatted = formatPhoneNationalInput(parts.nationalDigits)
                        val newSelection = selectionAfterDigits(
                            newFormatted,
                            digitsBeforeCursor.coerceAtMost(parts.nationalDigits.length),
                        )
                        nationalFieldValue = TextFieldValue(
                            text = newFormatted,
                            selection = TextRange(newSelection),
                        )
                        if (parts.countryCode != countryCode) {
                            onCountryChange(parts.countryCode)
                        }
                        onNationalDigitsChange(parts.nationalDigits)
                    },
                    modifier = Modifier.fillMaxWidth().height(50.dp).then(nationalMirror),
                    enabled = enabled,
                    singleLine = true,
                    textStyle = TextStyle(
                        fontFamily = AppFontFamily,
                        fontSize = 14.sp,
                        lineHeight = 18.sp,
                        color = if (onDark) Color(0xFF1F2A2C) else SiriusColors.Ink,
                    ),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                    interactionSource = nationalInteraction,
                    cursorBrush = SolidColor(if (onDark) Color(0xFF0E7C82) else SiriusColors.Teal),
                    decorationBox = { inner ->
                        Box(
                            modifier = Modifier.fillMaxWidth().height(50.dp).padding(horizontal = 15.dp),
                            contentAlignment = Alignment.CenterStart,
                        ) {
                            if (formattedNational.isEmpty()) {
                                WireText(
                                    text = placeholder,
                                    size = 14.sp,
                                    lineHeight = 18.sp,
                                    color = if (onDark) Color(0xFF8C9A9C) else SiriusColors.Placeholder,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                            inner()
                        }
                    },
                )
            }
        }
        if (hasError) {
            WireText(
                text = error.orEmpty(),
                size = 11.5.sp,
                lineHeight = 15.sp,
                color = SiriusColors.Danger,
                modifier = Modifier.padding(top = 5.dp, start = 2.dp),
            )
        }
    }
}

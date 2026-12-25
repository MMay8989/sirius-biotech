package ru.siriusbiotech.app

import androidx.compose.runtime.Composable

/**
 * true — светлые иконки на тёмном/градиентном фоне,
 * false — тёмные иконки на светлом фоне.
 */
@Composable
expect fun PlatformSystemBars(useLightStatusIcons: Boolean, useLightNavigationIcons: Boolean)

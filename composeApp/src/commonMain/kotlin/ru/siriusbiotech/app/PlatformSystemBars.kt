package ru.siriusbiotech.app

import androidx.compose.runtime.Composable

/**
 * true — светлые иконки системных баров на тёмном фоне (welcome, splash),
 * false — тёмные иконки на светлом фоне.
 */
@Composable
expect fun PlatformSystemBars(useLightIcons: Boolean)

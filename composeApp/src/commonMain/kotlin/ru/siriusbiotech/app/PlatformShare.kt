package ru.siriusbiotech.app

import androidx.compose.runtime.Composable

@Composable
expect fun rememberShareAction(): (title: String, text: String) -> Boolean

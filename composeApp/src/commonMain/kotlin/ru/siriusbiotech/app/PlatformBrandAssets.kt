package ru.siriusbiotech.app

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp

@Composable
expect fun FederalLogo(modifier: Modifier = Modifier, width: Dp)

@Composable
expect fun UniversityLogo(modifier: Modifier = Modifier, width: Dp)

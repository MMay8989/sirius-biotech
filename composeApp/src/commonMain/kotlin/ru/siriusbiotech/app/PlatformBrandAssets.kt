package ru.siriusbiotech.app

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

@Composable
expect fun FederalLogo(modifier: Modifier = Modifier, width: Dp)

@Composable
expect fun UniversityLogo(modifier: Modifier = Modifier, width: Dp)

@Composable
expect fun MssMenuLogo(size: Dp = 180.dp, modifier: Modifier = Modifier)

@Composable
expect fun MssSplashArtwork(modifier: Modifier = Modifier)

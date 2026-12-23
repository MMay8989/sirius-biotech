package ru.siriusbiotech.app

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp

@Composable
actual fun FederalLogo(modifier: Modifier, width: Dp) {
    Image(
        painter = painterResource(R.drawable.federal_territory_white),
        contentDescription = "Федеральная территория «Сириус»",
        modifier = modifier.width(width).aspectRatio(728f / 324f),
        contentScale = ContentScale.Fit,
    )
}

@Composable
actual fun UniversityLogo(modifier: Modifier, width: Dp) {
    Image(
        painter = painterResource(R.drawable.university_white),
        contentDescription = "Университет «Сириус»",
        modifier = modifier.width(width).aspectRatio(1005f / 369f),
        contentScale = ContentScale.Fit,
    )
}

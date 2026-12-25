package ru.siriusbiotech.app

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

enum class NavigatorCameraAction {
    ZoomIn,
    ZoomOut,
    ResetView,
}

data class NavigatorCameraCommand(
    val action: NavigatorCameraAction,
    val nonce: Long,
)

@Composable
expect fun NativeNavigatorMapView(
    selectedPoiId: String?,
    routeFromId: String?,
    routeToId: String?,
    onPoiSelected: (String) -> Unit,
    onRouteComputed: (distanceMeters: Int, etaMinutes: Int) -> Unit,
    modifier: Modifier = Modifier,
    categoryFilter: String? = null,
    cameraCommand: NavigatorCameraCommand? = null,
    onEmptyTap: (() -> Unit)? = null,
)

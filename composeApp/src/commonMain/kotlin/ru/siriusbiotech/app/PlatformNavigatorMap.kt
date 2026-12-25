package ru.siriusbiotech.app

import androidx.compose.runtime.Composable
import ru.siriusbiotech.app.data.UpcomingRouteSuggestion

/**
 * Parameters passed from the Sirius.Biotech MSS Compose UI into the authentic native
 * `mv/navigator` Floor-2 map activity ([com.gmcnav.navi.MainActivity]).
 */
data class NativeNavigatorLaunchRequest(
    val destPoiId: String? = null,
    val focusPoiId: String? = null,
    val suggestions: List<UpcomingRouteSuggestion> = emptyList(),
    val apiBaseUrl: String? = null,
)

/**
 * Remembers a platform launcher that opens the authentic native `mv/navigator` Floor-2 map
 * (`com.gmcnav.navi.MainActivity`) with `extra_dest_poi`, `extra_focus_poi`,
 * `extra_suggestions_json`, and `extra_api_base_url`. When the user exits the map
 * («В меню SBS» or Back), [onReturned] runs.
 */
@Composable
expect fun rememberNativeNavigatorLauncher(
    onReturned: () -> Unit,
): (NativeNavigatorLaunchRequest) -> Boolean

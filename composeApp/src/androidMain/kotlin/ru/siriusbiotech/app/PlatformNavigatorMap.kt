package ru.siriusbiotech.app

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import org.json.JSONArray
import org.json.JSONObject
import ru.siriusbiotech.app.data.MapVenueData
import ru.siriusbiotech.app.data.UpcomingRouteSuggestion
import java.net.URL

private const val SESSION_PREFS = "sirius_demo_session"
private const val KEY_BASE_URL = "base_url"
private const val META_API_BASE_URL = "ru.siriusbiotech.app.API_BASE_URL"
private val DEBUG_LOOPBACK_HOSTS = setOf("10.0.2.2", "127.0.0.1", "localhost", "::1")

private fun normalizeNavigatorApiBaseUrl(raw: String?, isDebugBuild: Boolean): String? {
    val trimmed = raw?.trim()?.trimEnd('/') ?: return null
    if (trimmed.isEmpty()) return null
    val parsed = runCatching { URL(trimmed) }.getOrNull() ?: return null
    val host = parsed.host?.trim().orEmpty()
    if (host.isBlank() || !parsed.userInfo.isNullOrBlank()) return null
    if (!parsed.query.isNullOrBlank() || !parsed.ref.isNullOrBlank()) return null
    val scheme = parsed.protocol.lowercase()
    val allowed = when (scheme) {
        "https" -> true
        "http" -> isDebugBuild && host.lowercase().removePrefix("[").removeSuffix("]") in DEBUG_LOOPBACK_HOSTS
        else -> false
    }
    return if (allowed) trimmed else null
}

private fun resolveNavigatorApiBaseUrl(context: Context, explicit: String?): String {
    val appCtx = context.applicationContext
    val isDebug = (appCtx.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
    normalizeNavigatorApiBaseUrl(explicit, isDebug)?.let { return it }
    val saved = runCatching {
        appCtx.getSharedPreferences(SESSION_PREFS, Context.MODE_PRIVATE).getString(KEY_BASE_URL, null)
    }.getOrNull()
    normalizeNavigatorApiBaseUrl(saved, isDebug)?.let { return it }
    val metaUrl = runCatching {
        val appInfo = if (Build.VERSION.SDK_INT >= 33) {
            appCtx.packageManager.getApplicationInfo(
                appCtx.packageName,
                PackageManager.ApplicationInfoFlags.of(PackageManager.GET_META_DATA.toLong()),
            )
        } else {
            @Suppress("DEPRECATION")
            appCtx.packageManager.getApplicationInfo(appCtx.packageName, PackageManager.GET_META_DATA)
        }
        appInfo.metaData?.getString(META_API_BASE_URL)
    }.getOrNull()
    normalizeNavigatorApiBaseUrl(metaUrl, isDebug)?.let { return it }
    return com.gmcnav.navi.MainActivity.DEFAULT_API_BASE_URL
}

private fun encodeSuggestionsJson(suggestions: List<UpcomingRouteSuggestion>): String? {
    if (suggestions.isEmpty()) return null
    val arr = JSONArray()
    for (s in suggestions.take(8)) {
        val canonicalPoi = MapVenueData.zoneById(s.poiId)?.id
            ?: MapVenueData.resolvePoiForVenue(s.poiId.ifBlank { s.venueLabel })
        arr.put(
            JSONObject().apply {
                put("title", s.title)
                put("time", s.timeLabel)
                put("venue", s.venueLabel.ifBlank { s.poiTitle })
                put("poiId", canonicalPoi)
            },
        )
    }
    return arr.toString()
}

@Composable
actual fun rememberNativeNavigatorLauncher(
    onReturned: () -> Unit,
): (NativeNavigatorLaunchRequest) -> Boolean {
    val context = LocalContext.current
    val latestOnReturned by rememberUpdatedState(onReturned)
    val launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) {
        latestOnReturned()
    }

    return remember(context, launcher) {
        { request ->
            val apiBaseUrl = resolveNavigatorApiBaseUrl(context, request.apiBaseUrl)
            val intent = Intent(context, com.gmcnav.navi.MainActivity::class.java).apply {
                val dest = request.destPoiId?.trim()?.takeIf { it.isNotEmpty() }
                val focus = request.focusPoiId?.trim()?.takeIf { it.isNotEmpty() }
                if (dest != null) {
                    putExtra(com.gmcnav.navi.MainActivity.EXTRA_DEST_POI, dest)
                } else if (focus != null) {
                    putExtra(com.gmcnav.navi.MainActivity.EXTRA_FOCUS_POI, focus)
                }
                encodeSuggestionsJson(request.suggestions)?.let { json ->
                    putExtra(com.gmcnav.navi.MainActivity.EXTRA_SUGGESTIONS_JSON, json)
                }
                putExtra(com.gmcnav.navi.MainActivity.EXTRA_API_BASE_URL, apiBaseUrl)
            }
            runCatching {
                launcher.launch(intent)
                true
            }.getOrDefault(false)
        }
    }
}

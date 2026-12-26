package ru.siriusbiotech.app.design

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

/**
 * Icons copied from the approved wireframe (stroke 1.8, round caps/joins,
 * 24x24 viewBox) so the APK does not substitute Material icons.
 */
object WireIcons {
    private fun stroke(name: String, vararg paths: String): ImageVector =
        ImageVector.Builder(
            name = name,
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            paths.forEach { data ->
                addPath(
                    pathData = PathParser().parsePathString(data).toNodes(),
                    pathFillType = PathFillType.NonZero,
                    stroke = SolidColor(Color.Black),
                    strokeLineWidth = 1.8f,
                    strokeLineCap = StrokeCap.Round,
                    strokeLineJoin = StrokeJoin.Round,
                )
            }
        }.build()

    private fun roundedStroke(name: String, width: Float, vararg paths: String): ImageVector =
        ImageVector.Builder(
            name = name,
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            paths.forEach { data ->
                addPath(
                    pathData = PathParser().parsePathString(data).toNodes(),
                    pathFillType = PathFillType.NonZero,
                    stroke = SolidColor(Color.Black),
                    strokeLineWidth = width,
                    strokeLineCap = StrokeCap.Round,
                    strokeLineJoin = StrokeJoin.Round,
                )
            }
        }.build()

    private fun filled(name: String, strokePaths: List<String>, fillPaths: List<String>): ImageVector =
        ImageVector.Builder(
            name = name,
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            strokePaths.forEach { data ->
                addPath(
                    pathData = PathParser().parsePathString(data).toNodes(),
                    pathFillType = PathFillType.NonZero,
                    stroke = SolidColor(Color.Black),
                    strokeLineWidth = 1.8f,
                    strokeLineCap = StrokeCap.Round,
                    strokeLineJoin = StrokeJoin.Round,
                )
            }
            fillPaths.forEach { data ->
                addPath(
                    pathData = PathParser().parsePathString(data).toNodes(),
                    pathFillType = PathFillType.NonZero,
                    fill = SolidColor(Color.Black),
                )
            }
        }.build()

    val Home: ImageVector = stroke(
        "home",
        "M3 10.5 12 3l9 7.5",
        "M5 9.5V21h14V9.5",
        "M9 21v-6h6v6",
    )

    val Calendar: ImageVector = stroke(
        "calendar",
        "M5 5h14a2 2 0 0 1 2 2v12a2 2 0 0 1 -2 2h-14a2 2 0 0 1 -2 -2v-12a2 2 0 0 1 2 -2z",
        "M3 9h18",
        "M8 3v4",
        "M16 3v4",
    )

    val CalendarPlus: ImageVector = stroke(
        "calendar-plus",
        "M5 5h14a2 2 0 0 1 2 2v12a2 2 0 0 1 -2 2h-14a2 2 0 0 1 -2 -2v-12a2 2 0 0 1 2 -2z",
        "M3 9h18",
        "M8 3v4",
        "M16 3v4",
        "M12 12v5",
        "M9.5 14.5h5",
    )

    val CalendarCross: ImageVector = stroke(
        "calendar-cross",
        "M5 5h14a2 2 0 0 1 2 2v12a2 2 0 0 1 -2 2h-14a2 2 0 0 1 -2 -2v-12a2 2 0 0 1 2 -2z",
        "M3 9h18",
        "M8 3v4",
        "M16 3v4",
        "M10 12.5l4 4",
        "M14 12.5l-4 4",
    )

    val People: ImageVector = stroke(
        "people",
        "M6 8a3 3 0 1 0 6 0a3 3 0 1 0 -6 0",
        "M3 20c0-3.3 2.7-6 6-6s6 2.7 6 6",
        "M14.5 9a2.5 2.5 0 1 0 5 0a2.5 2.5 0 1 0 -5 0",
        "M15.8 14.5c2.9 0 5.2 2.3 5.2 5.5",
    )

    val Chat: ImageVector = filled(
        "chat",
        strokePaths = listOf(
            "M7 4h10a2.5 2.5 0 0 1 2.5 2.5v8a2.5 2.5 0 0 1 -2.5 2.5h-6.8l-5 4.2v-5a2.7 2.7 0 0 1 -0.7 -2.2v-7.5a2.5 2.5 0 0 1 2.5 -2.5z",
        ),
        fillPaths = listOf(
            "M7 10.5a1 1 0 1 0 2 0a1 1 0 1 0 -2 0",
            "M11 10.5a1 1 0 1 0 2 0a1 1 0 1 0 -2 0",
            "M15 10.5a1 1 0 1 0 2 0a1 1 0 1 0 -2 0",
        ),
    )

    val Map: ImageVector = stroke(
        "map",
        "M9 18l-6 3V6l6-3 6 3 6-3v15l-6 3-6-3z",
        "M9 3v15",
        "M15 6v15",
    )

    val Bell: ImageVector = stroke(
        "bell",
        "M18 8a6 6 0 0 0 -12 0c0 7 -3 7 -3 9h18c0-2 -3-2 -3-9",
        "M10 21h4",
    )

    val ChevronDown: ImageVector = stroke("chevron-down", "M6 9l6 6 6-6")

    val News: ImageVector = stroke(
        "news",
        "M4 5h16v14H4z",
        "M8 9h8",
        "M8 13h8",
        "M8 17h5",
    )

    val Search: ImageVector = stroke(
        "search",
        "M10.5 4.5a6 6 0 1 0 0 12a6 6 0 1 0 0 -12",
        "M15 15l5 5",
    )

    val ArrowForward: ImageVector = stroke(
        "arrow-forward",
        "M5 12h14",
        "M13 6l6 6-6 6",
    )

    val SendArrow: ImageVector = stroke(
        "send",
        "M22 2 11 13",
        "M22 2 15 22l-4-9-9-4z",
    )

    val Check: ImageVector = stroke("check", "M5 12l5 5L20 7")

    val CheckSingle: ImageVector = roundedStroke(
        "check-single",
        2.5f,
        "M4.6 12.6l5.3 5.3L19.6 6.8",
    )

    val CheckDouble: ImageVector = roundedStroke(
        "check-double",
        2.3f,
        "M2.2 12.9l5.2 5.2L15.6 6.9",
        "M11.8 14.2l3.4 3.4L22.2 5.8",
    )

    val ClockSmall: ImageVector = roundedStroke(
        "clock-small",
        2.2f,
        "M12 7.5v5l3 1.8",
        "M3.8 12a8.2 8.2 0 1 0 16.4 0a8.2 8.2 0 1 0 -16.4 0",
    )

    val Person: ImageVector = stroke(
        "person",
        "M8 8a4 4 0 1 0 8 0a4 4 0 1 0 -8 0",
        "M4 21c0-4 3.6-7 8-7s8 3 8 7",
    )

    val Heart: ImageVector = stroke(
        "heart",
        "M20.8 4.6a5.5 5.5 0 0 0 -7.8 0L12 5.6l-1 -1a5.5 5.5 0 0 0 -7.8 7.8l1 1L12 21l7.8 -7.6 1 -1a5.5 5.5 0 0 0 0 -7.8z",
    )

    val Camera: ImageVector = stroke(
        "camera",
        "M4 7h3l2-3h6l2 3h3v13H4z",
        "M12 9a4 4 0 1 0 0 8a4 4 0 1 0 0 -8",
    )

    val Gallery: ImageVector = stroke(
        "gallery",
        "M5 5h14a2 2 0 0 1 2 2v10a2 2 0 0 1 -2 2H5a2 2 0 0 1 -2 -2V7a2 2 0 0 1 2 -2z",
        "M9 10a1.5 1.5 0 1 0 0 -0.01",
        "M21 15l-4 -4L5 19",
    )

    val FileText: ImageVector = stroke(
        "file-text",
        "M14 2H6a2 2 0 0 0 -2 2v16a2 2 0 0 0 2 2h12a2 2 0 0 0 2 -2V8z",
        "M14 2v6h6",
        "M8 13h8M8 17h5",
    )

    val Eye: ImageVector = stroke(
        "eye",
        "M2.5 12c3-5 6.2-7.5 9.5-7.5s6.5 2.5 9.5 7.5c-3 5-6.2 7.5-9.5 7.5S5.5 17 2.5 12z",
        "M12 9a3 3 0 1 0 0 6a3 3 0 1 0 0 -6",
    )

    val EyeOff: ImageVector = stroke(
        "eye-off",
        "M3 3l18 18",
        "M10.6 5.1c.5-.1.9-.1 1.4-.1c3.3 0 6.5 2.5 9.5 7.5c-.9 1.5-1.9 2.7-2.9 3.7",
        "M6.3 6.9C4.8 8.2 3.5 10 2.5 12c3 5 6.2 7.5 9.5 7.5c1.5 0 2.9-.5 4.2-1.4",
        "M9.9 9.9a3 3 0 0 0 4.2 4.2",
    )

    val Flag: ImageVector = stroke(
        "flag",
        "M5 21V4",
        "M5 4h11l-2 4 2 4H5",
    )

    val History: ImageVector = stroke(
        "history",
        "M3 12a9 9 0 1 0 3 -6.7L3 8",
        "M3 3v5h5",
        "M12 7v5l3 2",
    )

    val Pencil: ImageVector = stroke(
        "pencil",
        "M15.5 4.5a2.12 2.12 0 0 1 3 3L7 19l-4 1 1-4z",
        "M13.5 6.5l4 4",
    )

    val Trash: ImageVector = stroke(
        "trash",
        "M4 7h16",
        "M9 7V4h6v3",
        "M6 7l1 13h10l1 -13",
        "M10 11v5",
        "M14 11v5",
    )

    val SpeakerOff: ImageVector = stroke(
        "speaker-off",
        "M4 9v6h4l5 4V5L8 9H4z",
        "M16 9c1.3 1.2 1.3 4 0 6",
        "M3 3l18 18",
    )

    val Star: ImageVector = stroke(
        "star",
        "M12 3.3l2.7 5.5 6.1.9-4.4 4.3 1 6.1L12 17.2 6.6 20.1l1-6.1L3.2 9.7l6.1-.9z",
    )

    val StarFilled: ImageVector = filled(
        "star-filled",
        emptyList(),
        listOf("M12 3.3l2.7 5.5 6.1.9-4.4 4.3 1 6.1L12 17.2 6.6 20.1l1-6.1L3.2 9.7l6.1-.9z"),
    )

    val Reply: ImageVector = stroke(
        "reply",
        "M10 14 4 8l6-6",
        "M4 8h10a6 6 0 0 1 6 6v2",
    )
}

package com.onsu.ui.icons

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

/**
 * Bo icon net manh 1.75dp, dau/net tron, dong bo voi ngon ngu thi giac cua
 * cac app nhac hien dai (Apple Music, Spotify dung net outline + filled cho
 * trang thai active). Hinh hoc lay tu Lucide (ISC), xem NOTICE.
 */
object OnsuIcons {
    val Explore: ImageVector by lazy {
        strokeIcon("Explore", "m16.24 7.76-1.804 5.411a2 2 0 0 1-1.265 1.265L7.76 16.24l1.804-5.411a2 2 0 0 1 1.265-1.265z",
            "M22 12 A10 10 0 1 1 2 12 A10 10 0 1 1 22 12 Z")
    }
    val LibraryMusic: ImageVector by lazy {
        strokeIcon("LibraryMusic", "M4 3 H10 A1 1 0 0 1 11 4 V20 A1 1 0 0 1 10 21 H4 A1 1 0 0 1 3 20 V4 A1 1 0 0 1 4 3 Z",
            "M7 3v18",
            "M20.4 18.9c.2.5-.1 1.1-.6 1.3l-1.9.7c-.5.2-1.1-.1-1.3-.6L11.1 5.1c-.2-.5.1-1.1.6-1.3l1.9-.7c.5-.2 1.1.1 1.3.6Z")
    }
    val Search: ImageVector by lazy {
        strokeIcon("Search", "M19 11 A8 8 0 1 1 3 11 A8 8 0 1 1 19 11 Z",
            "m21 21-4.3-4.3")
    }
    val Settings: ImageVector by lazy {
        strokeIcon("Settings", "M12.22 2h-.44a2 2 0 0 0-2 2v.18a2 2 0 0 1-1 1.73l-.43.25a2 2 0 0 1-2 0l-.15-.08a2 2 0 0 0-2.73.73l-.22.38a2 2 0 0 0 .73 2.73l.15.1a2 2 0 0 1 1 1.72v.51a2 2 0 0 1-1 1.74l-.15.09a2 2 0 0 0-.73 2.73l.22.38a2 2 0 0 0 2.73.73l.15-.08a2 2 0 0 1 2 0l.43.25a2 2 0 0 1 1 1.73V20a2 2 0 0 0 2 2h.44a2 2 0 0 0 2-2v-.18a2 2 0 0 1 1-1.73l.43-.25a2 2 0 0 1 2 0l.15.08a2 2 0 0 0 2.73-.73l.22-.39a2 2 0 0 0-.73-2.73l-.15-.08a2 2 0 0 1-1-1.74v-.5a2 2 0 0 1 1-1.74l.15-.09a2 2 0 0 0 .73-2.73l-.22-.38a2 2 0 0 0-2.73-.73l-.15.08a2 2 0 0 1-2 0l-.43-.25a2 2 0 0 1-1-1.73V4a2 2 0 0 0-2-2z",
            "M15 12 A3 3 0 1 1 9 12 A3 3 0 1 1 15 12 Z")
    }
    val SportsEsports: ImageVector by lazy {
        strokeIcon("SportsEsports", "M6 11 L10 11",
            "M8 9 L8 13",
            "M15 12 L15.01 12",
            "M18 10 L18.01 10",
            "M17.32 5H6.68a4 4 0 0 0-3.978 3.59c-.006.052-.01.101-.017.152C2.604 9.416 2 14.456 2 16a3 3 0 0 0 3 3c1 0 1.5-.5 2-1l1.414-1.414A2 2 0 0 1 9.828 16h4.344a2 2 0 0 1 1.414.586L17 18c.5.5 1 1 2 1a3 3 0 0 0 3-3c0-1.545-.604-6.584-.685-7.258-.007-.05-.011-.1-.017-.151A4 4 0 0 0 17.32 5z")
    }
    val CheckCircle: ImageVector by lazy {
        strokeIcon("CheckCircle", "M22 12 A10 10 0 1 1 2 12 A10 10 0 1 1 22 12 Z",
            "m9 12 2 2 4-4")
    }
    val Close: ImageVector by lazy {
        strokeIcon("Close", "M18 6 6 18",
            "m6 6 12 12")
    }
    val MusicNote: ImageVector by lazy {
        strokeIcon("MusicNote", "M9 18V5l12-2v13",
            "M9 18 A3 3 0 1 1 3 18 A3 3 0 1 1 9 18 Z",
            "M21 16 A3 3 0 1 1 15 16 A3 3 0 1 1 21 16 Z")
    }
    val Check: ImageVector by lazy {
        strokeIcon("Check", "M20 6 9 17l-5-5")
    }
    val Folder: ImageVector by lazy {
        strokeIcon("Folder", "M20 20a2 2 0 0 0 2-2V8a2 2 0 0 0-2-2h-7.9a2 2 0 0 1-1.69-.9L9.6 3.9A2 2 0 0 0 7.93 3H4a2 2 0 0 0-2 2v13a2 2 0 0 0 2 2Z")
    }
    val Clear: ImageVector by lazy {
        strokeIcon("Clear", "M18 6 6 18",
            "m6 6 12 12")
    }
    val PlayArrow: ImageVector by lazy {
        filledIcon("PlayArrow", "M6 3 L20 12 L6 21 L6 3 Z")
    }
    val Add: ImageVector by lazy {
        strokeIcon("Add", "M5 12h14",
            "M12 5v14")
    }
    val QueueMusic: ImageVector by lazy {
        strokeIcon("QueueMusic", "M21 15V6",
            "M18.5 18a2.5 2.5 0 1 0 0-5 2.5 2.5 0 0 0 0 5Z",
            "M12 12H3",
            "M16 6H3",
            "M12 18H3")
    }
    val Lock: ImageVector by lazy {
        strokeIcon("Lock", "M5 11 H19 A2 2 0 0 1 21 13 V20 A2 2 0 0 1 19 22 H5 A2 2 0 0 1 3 20 V13 A2 2 0 0 1 5 11 Z",
            "M7 11V7a5 5 0 0 1 10 0v4")
    }
    val Delete: ImageVector by lazy {
        strokeIcon("Delete", "M3 6h18",
            "M19 6v14c0 1-1 2-2 2H7c-1 0-2-1-2-2V6",
            "M8 6V4c0-1 1-2 2-2h4c1 0 2 1 2 2v2",
            "M10 11 L10 17",
            "M14 11 L14 17")
    }
    val Refresh: ImageVector by lazy {
        strokeIcon("Refresh", "M3 12a9 9 0 0 1 9-9 9.75 9.75 0 0 1 6.74 2.74L21 8",
            "M21 3v5h-5",
            "M21 12a9 9 0 0 1-9 9 9.75 9.75 0 0 1-6.74-2.74L3 16",
            "M8 16H3v5")
    }
    val ChevronRight: ImageVector by lazy {
        strokeIcon("ChevronRight", "m9 18 6-6-6-6")
    }
    val Person: ImageVector by lazy {
        strokeIcon("Person", "M19 21v-2a4 4 0 0 0-4-4H9a4 4 0 0 0-4 4v2",
            "M16 7 A4 4 0 1 1 8 7 A4 4 0 1 1 16 7 Z")
    }
    val Warning: ImageVector by lazy {
        strokeIcon("Warning", "m21.73 18-8-14a2 2 0 0 0-3.48 0l-8 14A2 2 0 0 0 4 21h16a2 2 0 0 0 1.73-3",
            "M12 9v4",
            "M12 17h.01")
    }
    val Info: ImageVector by lazy {
        strokeIcon("Info", "M22 12 A10 10 0 1 1 2 12 A10 10 0 1 1 22 12 Z",
            "M12 16v-4",
            "M12 8h.01")
    }
    val FavoriteBorder: ImageVector by lazy {
        strokeIcon("FavoriteBorder", "M19 14c1.49-1.46 3-3.21 3-5.5A5.5 5.5 0 0 0 16.5 3c-1.76 0-3 .5-4.5 2-1.5-1.5-2.74-2-4.5-2A5.5 5.5 0 0 0 2 8.5c0 2.3 1.5 4.05 3 5.5l7 7Z")
    }
    val Favorite: ImageVector by lazy {
        filledIcon("Favorite", "M19 14c1.49-1.46 3-3.21 3-5.5A5.5 5.5 0 0 0 16.5 3c-1.76 0-3 .5-4.5 2-1.5-1.5-2.74-2-4.5-2A5.5 5.5 0 0 0 2 8.5c0 2.3 1.5 4.05 3 5.5l7 7Z")
    }
    val PlaylistAdd: ImageVector by lazy {
        strokeIcon("PlaylistAdd", "M11 12H3",
            "M16 6H3",
            "M16 18H3",
            "M18 9v6",
            "M21 12h-6")
    }
    val Download: ImageVector by lazy {
        strokeIcon("Download", "M21 15v4a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-4",
            "M7 10 L12 15 L17 10",
            "M12 15 L12 3")
    }
    val DownloadDone: ImageVector by lazy {
        strokeIcon("DownloadDone", "M22 12 A10 10 0 1 1 2 12 A10 10 0 1 1 22 12 Z",
            "m9 12 2 2 4-4")
    }
    val SkipNext: ImageVector by lazy {
        fillStrokeIcon("SkipNext", "M5 4 L15 12 L5 20 L5 4 Z",
            "M19 5 L19 19")
    }
    val SkipPrevious: ImageVector by lazy {
        fillStrokeIcon("SkipPrevious", "M19 20 L9 12 L19 4 L19 20 Z",
            "M5 19 L5 5")
    }
    val Mic: ImageVector by lazy {
        strokeIcon("Mic", "M12 2a3 3 0 0 0-3 3v7a3 3 0 0 0 6 0V5a3 3 0 0 0-3-3Z",
            "M19 10v2a7 7 0 0 1-14 0v-2",
            "M12 19 L12 22")
    }
    val MicOff: ImageVector by lazy {
        strokeIcon("MicOff", "M2 2 L22 22",
            "M18.89 13.23A7.12 7.12 0 0 0 19 12v-2",
            "M5 10v2a7 7 0 0 0 12 5",
            "M15 9.34V5a3 3 0 0 0-5.68-1.33",
            "M9 9v3a3 3 0 0 0 5.12 2.12",
            "M12 19 L12 22")
    }
    val Pause: ImageVector by lazy {
        filledIcon("Pause", "M15 4 H17 A1 1 0 0 1 18 5 V19 A1 1 0 0 1 17 20 H15 A1 1 0 0 1 14 19 V5 A1 1 0 0 1 15 4 Z",
            "M7 4 H9 A1 1 0 0 1 10 5 V19 A1 1 0 0 1 9 20 H7 A1 1 0 0 1 6 19 V5 A1 1 0 0 1 7 4 Z")
    }
    val ArrowBack: ImageVector by lazy {
        strokeIcon("ArrowBack", "m12 19-7-7 7-7",
            "M19 12H5")
    }
    val WifiOff: ImageVector by lazy {
        strokeIcon("WifiOff", "M12 20h.01",
            "M8.5 16.429a5 5 0 0 1 7 0",
            "M5 12.859a10 10 0 0 1 5.17-2.69",
            "M19 12.859a10 10 0 0 0-2.007-1.523",
            "M2 8.82a15 15 0 0 1 4.177-2.643",
            "M22 8.82a15 15 0 0 0-11.288-3.764",
            "m2 2 20 20")
    }
}

private const val STROKE = 1.75f

private fun strokeIcon(name: String, vararg paths: String): ImageVector =
    builder(name) {
        paths.forEach { d ->
            addPath(
                pathData = PathParser().parsePathString(d).toNodes(),
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = STROKE,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            )
        }
    }

private fun filledIcon(name: String, vararg paths: String): ImageVector =
    builder(name) {
        paths.forEach { d ->
            addPath(
                pathData = PathParser().parsePathString(d).toNodes(),
                fill = SolidColor(Color.Black)
            )
        }
    }

private fun fillStrokeIcon(name: String, vararg paths: String): ImageVector =
    builder(name) {
        paths.forEachIndexed { index, d ->
            addPath(
                pathData = PathParser().parsePathString(d).toNodes(),
                fill = if (index == 0) SolidColor(Color.Black) else null,
                stroke = if (index == 0) null else SolidColor(Color.Black),
                strokeLineWidth = STROKE,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            )
        }
    }

private fun builder(name: String, block: ImageVector.Builder.() -> Unit): ImageVector =
    ImageVector.Builder(
        name = name,
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).apply(block).build()

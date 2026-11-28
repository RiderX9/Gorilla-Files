package com.example.files.core.designsystem

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.RestoreFromTrash
import androidx.compose.material.icons.rounded.Share
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

/**
 * Exact inline SVGs copied from `files-home.html` (viewBox="0 0 24 24", strokeWidth=2, round caps & joins).
 */
object FilesIcons {

    private fun strokedSvg(
        name: String,
        vararg svgPaths: String,
        strokeWidth: Float = 2f
    ): ImageVector = ImageVector.Builder(
        name = name,
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).apply {
        val strokeBrush = SolidColor(Color.White)
        for (d in svgPaths) {
            addPath(
                pathData = PathParser().parsePathString(d).toNodes(),
                fill = null,
                stroke = strokeBrush,
                strokeLineWidth = strokeWidth,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            )
        }
    }.build()

    private fun filledSvg(
        name: String,
        vararg svgPaths: String
    ): ImageVector = ImageVector.Builder(
        name = name,
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).apply {
        val fillBrush = SolidColor(Color.White)
        for (d in svgPaths) {
            addPath(
                pathData = PathParser().parsePathString(d).toNodes(),
                fill = fillBrush,
                pathFillType = PathFillType.NonZero
            )
        }
    }.build()

    // Navigation & Global Chrome
    val Home: ImageVector by lazy {
        strokedSvg("Home", "M4 11l8-7 8 7v8a1 1 0 01-1 1h-4v-6H9v6H5a1 1 0 01-1-1z")
    }

    val Folder: ImageVector by lazy {
        strokedSvg("Folder", "M3 7a2 2 0 012-2h4l2 2h8a2 2 0 012 2v8a2 2 0 01-2 2H5a2 2 0 01-2-2z")
    }

    val FolderFilled: ImageVector by lazy {
        filledSvg("FolderFilled", "M10 4H4c-1.1 0-2 .9-2 2v12c0 1.1.9 2 2 2h16c1.1 0 2-.9 2-2V8c0-1.1-.9-2-2-2h-8l-2-2z")
    }

    val NewFolder: ImageVector by lazy {
        strokedSvg("NewFolder", "M12 10v6m-3-3h6M3 7a2 2 0 012-2h4l2 2h8a2 2 0 012 2v8a2 2 0 01-2 2H5a2 2 0 01-2-2z")
    }

    val NewFile: ImageVector by lazy {
        strokedSvg(
            "NewFile",
            "M14 2H6a2 2 0 00-2 2v16a2 2 0 002 2h12a2 2 0 002-2V8l-6-6z",
            "M14 2v6h6",
            "M12 11v6m-3-3h6"
        )
    }

    val BrightnessAuto: ImageVector by lazy {
        strokedSvg(
            "BrightnessAuto",
            "M12 3a9 9 0 100 18 9 9 0 000-18z",
            "M10.8 8.5L8.5 15h1.5l.5-1.5h3l.5 1.5h1.5l-2.3-6.5h-2.4zm.8 3.8l.4-1.5.4 1.5h-.8z"
        )
    }

    val LightMode: ImageVector by lazy {
        strokedSvg(
            "LightMode",
            "M12 7a5 5 0 100 10 5 5 0 000-10z",
            "M12 1v2m0 18v2M4.22 4.22l1.42 1.42m12.72 12.72l1.42 1.42M1 12h2m18 0h2M4.22 19.78l1.42-1.42m12.72-12.72l1.42-1.42"
        )
    }

    val DarkMode: ImageVector by lazy {
        strokedSvg(
            "DarkMode",
            "M21 12.79A9 9 0 1111.21 3 7 7 0 0021 12.79z"
        )
    }

    val Contrast: ImageVector by lazy {
        strokedSvg(
            "Contrast",
            "M12 3a9 9 0 100 18 9 9 0 000-18z",
            "M12 3v18"
        )
    }

    val Settings: ImageVector by lazy {
        filledSvg(
            "Settings",
            "M19.5,12.0c0.0,-0.23 -0.01,-0.45 -0.03,-0.68l1.86,-1.41c0.4,-0.3 0.51,-0.86 0.26,-1.3l-1.87,-3.23c-0.25,-0.44 -0.79,-0.62 -1.25,-0.42l-2.15,0.91c-0.37,-0.26 -0.76,-0.49 -1.17,-0.68l-0.29,-2.31C14.8,2.38 14.37,2.0 13.87,2.0h-3.73C9.63,2.0 9.2,2.38 9.14,2.88L8.85,5.19c-0.41,0.19 -0.8,0.42 -1.17,0.68L5.53,4.96c-0.46,-0.2 -1.0,-0.02 -1.25,0.42L2.41,8.62c-0.25,0.44 -0.14,0.99 0.26,1.3l1.86,1.41C4.51,11.55 4.5,11.77 4.5,12.0s0.01,0.45 0.03,0.68l-1.86,1.41c-0.4,0.3 -0.51,0.86 -0.26,1.3l1.87,3.23c0.25,0.44 0.79,0.62 1.25,0.42l2.15,-0.91c0.37,0.26 0.76,0.49 1.17,0.68l0.29,2.31C9.2,21.62 9.63,22.0 10.13,22.0h3.73c0.5,0.0 0.93,-0.38 0.99,-0.88l0.29,-2.31c0.41,-0.19 0.8,-0.42 1.17,-0.68l2.15,0.91c0.46,0.2 1.0,0.02 1.25,-0.42l1.87,-3.23c0.25,-0.44 0.14,-0.99 -0.26,-1.3l-1.86,-1.41C19.49,12.45 19.5,12.23 19.5,12.0zM12.04,15.5c-1.93,0.0 -3.5,-1.57 -3.5,-3.5s1.57,-3.5 3.5,-3.5s3.5,1.57 3.5,3.5S13.97,15.5 12.04,15.5z"
        )
    }

    val Search: ImageVector by lazy {
        strokedSvg(
            "Search",
            "M 11 4 A 7 7 0 1 0 11 18 A 7 7 0 1 0 11 4 Z",
            "M 16 16 L 20.5 20.5",
            strokeWidth = 2.2f
        )
    }

    val ChevronLeft: ImageVector by lazy {
        strokedSvg("ChevronLeft", "M15 6l-6 6 6 6", strokeWidth = 2.2f)
    }

    val ChevronRight: ImageVector by lazy {
        strokedSvg("ChevronRight", "M9 6l6 6-6 6", strokeWidth = 2f)
    }

    val ChevronUp: ImageVector by lazy {
        strokedSvg("ChevronUp", "M6 15l6-6 6 6", strokeWidth = 2.2f)
    }

    val ChevronDown: ImageVector by lazy {
        strokedSvg("ChevronDown", "M6 9l6 6 6-6", strokeWidth = 2.2f)
    }

    val Close: ImageVector by lazy {
        strokedSvg("Close", "M6 6l12 12M18 6L6 18", strokeWidth = 2.3f)
    }

    val Check: ImageVector by lazy {
        strokedSvg("Check", "M5 12l5 5L20 7", strokeWidth = 2.5f)
    }

    val Sort: ImageVector by lazy {
        strokedSvg("Sort", "M7 4v16m0 0l-3-3m3 3l3-3M17 20V4m0 0l-3 3m3-3l3 3")
    }

    val Grid: ImageVector by lazy {
        strokedSvg(
            "Grid",
            "M5.5 4h3.5a1.5 1.5 0 011.5 1.5v3.5a1.5 1.5 0 01-1.5 1.5h-3.5a1.5 1.5 0 01-1.5-1.5v-3.5a1.5 1.5 0 011.5-1.5z",
            "M15 4h3.5a1.5 1.5 0 011.5 1.5v3.5a1.5 1.5 0 01-1.5 1.5h-3.5a1.5 1.5 0 01-1.5-1.5v-3.5a1.5 1.5 0 011.5-1.5z",
            "M5.5 13.5h3.5a1.5 1.5 0 011.5 1.5v3.5a1.5 1.5 0 01-1.5 1.5h-3.5a1.5 1.5 0 01-1.5-1.5v-3.5a1.5 1.5 0 011.5-1.5z",
            "M15 13.5h3.5a1.5 1.5 0 011.5 1.5v3.5a1.5 1.5 0 01-1.5 1.5h-3.5a1.5 1.5 0 01-1.5-1.5v-3.5a1.5 1.5 0 011.5-1.5z"
        )
    }

    val ListRows: ImageVector by lazy {
        strokedSvg("ListRows", "M4 6h16M4 12h16M4 18h16")
    }

    val MoreVertical: ImageVector by lazy {
        Icons.Rounded.MoreVert
    }

    // Categories & Locations
    val Images: ImageVector by lazy {
        strokedSvg(
            "Images",
            "M6 4h12a3 3 0 013 3v10a3 3 0 01-3 3H6a3 3 0 01-3-3V7a3 3 0 013-3z",
            "M10.5 10a1.5 1.5 0 11-3 0 1.5 1.5 0 013 0z",
            "M21 16l-5-5-9 9"
        )
    }

    val Videos: ImageVector by lazy {
        strokedSvg(
            "Videos",
            "M6 5h12a3 3 0 013 3v8a3 3 0 01-3 3H6a3 3 0 01-3-3V8a3 3 0 013-3z",
            "M10 9.5v5l4-2.5z"
        )
    }

    val Audio: ImageVector by lazy {
        strokedSvg(
            "Audio",
            "M9 18V6l11-2v12",
            "M9 18a2.5 2.5 0 11-5 0 2.5 2.5 0 015 0z",
            "M20 16a2.5 2.5 0 11-5 0 2.5 2.5 0 015 0z"
        )
    }

    val Documents: ImageVector by lazy {
        strokedSvg(
            "Documents",
            "M14 3H7a2 2 0 00-2 2v14a2 2 0 002 2h10a2 2 0 002-2V8z",
            "M14 3v5h5M9 13h6M9 17h6"
        )
    }

    val TextFile: ImageVector by lazy {
        strokedSvg(
            "TextFile",
            "M14 3H7a2 2 0 00-2 2v14a2 2 0 002 2h10a2 2 0 002-2V8z",
            "M9 13h6M9 17h4"
        )
    }

    val Downloads: ImageVector by lazy {
        strokedSvg("Downloads", "M12 4v11m0 0l-4-4m4 4l4-4M5 20h14")
    }

    val Apps: ImageVector by lazy {
        strokedSvg(
            "Apps",
            "M6 4h3a2 2 0 012 2v3a2 2 0 01-2 2H6a2 2 0 01-2-2V6a2 2 0 012-2z",
            "M15 4h3a2 2 0 012 2v3a2 2 0 01-2 2h-3a2 2 0 01-2-2V6a2 2 0 012-2z",
            "M6 13h3a2 2 0 012 2v3a2 2 0 01-2 2H6a2 2 0 01-2-2v-3a2 2 0 012-2z",
            "M15 13h3a2 2 0 012 2v3a2 2 0 01-2 2h-3a2 2 0 01-2-2v-3a2 2 0 012-2z"
        )
    }

    val Archives: ImageVector by lazy {
        strokedSvg(
            "Archives",
            "M12 3l8 4.5v9L12 21l-8-4.5v-9z",
            "M4 7.5l8 4.5 8-4.5M12 12v9"
        )
    }

    val Star: ImageVector by lazy {
        strokedSvg("Star", "M12 2l3.09 6.26L22 9.27l-5 4.87 1.18 6.88L12 17.77l-6.18 3.25L7 14.14 2 9.27l6.91-1.01L12 2z")
    }

    val StarFilled: ImageVector by lazy {
        filledSvg("StarFilled", "M12 2l3.09 6.26L22 9.27l-5 4.87 1.18 6.88L12 17.77l-6.18 3.25L7 14.14 2 9.27l6.91-1.01L12 2z")
    }

    val Trash: ImageVector by lazy {
        Icons.Rounded.Delete
    }

    val LockClosed: ImageVector by lazy {
        strokedSvg(
            "LockClosed",
            "M8 11h8a3 3 0 013 3v4a3 3 0 01-3 3H8a3 3 0 01-3-3v-4a3 3 0 013-3z",
            "M8 11V8a4 4 0 018 0v3"
        )
    }

    val LockOpen: ImageVector by lazy {
        strokedSvg(
            "LockOpen",
            "M8 11h8a3 3 0 013 3v4a3 3 0 01-3 3H8a3 3 0 01-3-3v-4a3 3 0 013-3z",
            "M8 11V8a4 4 0 017.5-1.5"
        )
    }

    val ShieldCheck: ImageVector by lazy {
        strokedSvg(
            "ShieldCheck",
            "M12 3l8 3v6c0 4.5-3.2 8-8 9-4.8-1-8-4.5-8-9V6z",
            "M9 12l2 2 4-4"
        )
    }

    val Fingerprint: ImageVector by lazy {
        strokedSvg(
            "Fingerprint",
            "M12 11v3M8 15c0-5 1-8 4-8s4 3 4 8M5 14c0-6 2-10 7-10s7 4 7 10M9 20c1-2 1-4 1-6M15 20c-1-2-1-4-1-6",
            strokeWidth = 1.8f
        )
    }

    val ClockRecent: ImageVector by lazy {
        strokedSvg(
            "ClockRecent",
            "M 12 3 A 9 9 0 1 0 12 21 A 9 9 0 1 0 12 3 Z",
            "M 12 7 v 5 l 3 2"
        )
    }

    // File Action Bar & Media Controls
    val Share: ImageVector by lazy {
        Icons.Rounded.Share
    }

    val Copy: ImageVector by lazy {
        Icons.Rounded.ContentCopy
    }

    val Cut: ImageVector by lazy {
        Icons.Rounded.ContentCut
    }

    val Restore: ImageVector by lazy {
        strokedSvg("Restore", "M4 9h11a5 5 0 010 10H9M4 9l4-4M4 9l4 4")
    }

    val RestoreFromTrash: ImageVector by lazy {
        Icons.Rounded.RestoreFromTrash
    }

    val Undo: ImageVector by lazy {
        strokedSvg("Undo", "M9 14L4 9l5-5M4 9h10a6 6 0 010 12h-3")
    }

    val Redo: ImageVector by lazy {
        strokedSvg("Redo", "M15 14l5-5-5-5M20 9H10a6 6 0 000 12h3")
    }

    val Plus: ImageVector by lazy {
        strokedSvg("Plus", "M12 5v14M5 12h14")
    }

    val Minus: ImageVector by lazy {
        strokedSvg("Minus", "M5 12h14")
    }

    val RotateRight: ImageVector by lazy {
        strokedSvg("RotateRight", "M20 12a8 8 0 11-2.3-5.7M20 4v5h-5")
    }

    val Info: ImageVector by lazy {
        strokedSvg(
            "Info",
            "M 12 3 A 9 9 0 1 0 12 21 A 9 9 0 1 0 12 3 Z",
            "M 12 11 v 5 M 12 8 h .01"
        )
    }

    val PlayFilled: ImageVector by lazy {
        filledSvg("PlayFilled", "M8 5v14l11-7z")
    }

    val PauseFilled: ImageVector by lazy {
        filledSvg("PauseFilled", "M7 5h2a1 1 0 011 1v12a1 1 0 01-1 1H7a1 1 0 01-1-1V6a1 1 0 011-1z", "M15 5h2a1 1 0 011 1v12a1 1 0 01-1 1h-2a1 1 0 01-1-1V6a1 1 0 011-1z")
    }

    val SkipPrevFilled: ImageVector by lazy {
        filledSvg("SkipPrevFilled", "M6 5h2v14H6zM20 5v14L9 12z")
    }

    val SkipNextFilled: ImageVector by lazy {
        filledSvg("SkipNextFilled", "M16 5h2v14h-2zM4 5v14l11-7z")
    }

    val Rewind10: ImageVector by lazy {
        strokedSvg("Rewind10", "M12 5V2L7 6l5 4V7a6 6 0 11-6 6")
    }

    val Forward10: ImageVector by lazy {
        strokedSvg("Forward10", "M12 5V2l5 4-5 4V7a6 6 0 106 6")
    }

    val Loop: ImageVector by lazy {
        strokedSvg("Loop", "M17 2l4 4-4 4M3 11V9a3 3 0 013-3h15M7 22l-4-4 4-4M21 13v2a3 3 0 01-3 3H3")
    }

    val VolumeOn: ImageVector by lazy {
        strokedSvg("VolumeOn", "M4 9v6h4l5 4V5L8 9z", "M16 9a4 4 0 010 6M18.5 6.5a8 8 0 010 11")
    }

    val VolumeMute: ImageVector by lazy {
        strokedSvg("VolumeMute", "M4 9v6h4l5 4V5L8 9z", "M17 9l5 6M22 9l-5 6")
    }

    val FitScreen: ImageVector by lazy {
        strokedSvg("FitScreen", "M4 9V4h5M20 9V4h-5M4 15v5h5M20 15v5h-5")
    }

    val Pip: ImageVector by lazy {
        strokedSvg("Pip", "M19 7h-8v6h8V7z", "M5 5h14a2 2 0 012 2v10a2 2 0 01-2 2H5a2 2 0 01-2-2V7a2 2 0 012-2z")
    }

    val Subtitles: ImageVector by lazy {
        strokedSvg("Subtitles", "M5 5h14a2 2 0 012 2v10a2 2 0 01-2 2H5a2 2 0 01-2-2V7a2 2 0 012-2z", "M7 11h4M13 11h4M7 15h6M15 15h2")
    }

    val Clean: ImageVector by lazy {
        strokedSvg(
            "Clean",
            "M12 2v5",
            "M6 7h12a2 2 0 012 2v3H4V9a2 2 0 012-2z",
            "M5 12l-1 9h16l-1-9",
            "M9 17v4",
            "M12 16v5",
            "M15 17v4"
        )
    }

    val Bolt: ImageVector by lazy {
        strokedSvg("Bolt", "M13 3L5 14h6l-1 7 8-11h-6z")
    }

    val Sparkles: ImageVector by lazy {
        strokedSvg(
            "Sparkles",
            "M12 3l1.8 4.7L18.5 9.5l-4.7 1.8L12 16l-1.8-4.7L5.5 9.5l4.7-1.8z",
            "M19 15l.7 1.8 1.8.7-1.8.7L19 20l-.7-1.8-1.8-.7 1.8-.7z"
        )
    }

    fun iconForCategory(category: com.example.files.domain.model.FileCategory): ImageVector = when (category) {
        com.example.files.domain.model.FileCategory.IMAGES -> Images
        com.example.files.domain.model.FileCategory.VIDEOS -> Videos
        com.example.files.domain.model.FileCategory.AUDIO -> Audio
        com.example.files.domain.model.FileCategory.DOCUMENTS -> Documents
        com.example.files.domain.model.FileCategory.DOWNLOADS -> Downloads
        com.example.files.domain.model.FileCategory.APPS -> Apps
        com.example.files.domain.model.FileCategory.ARCHIVES -> Archives
        com.example.files.domain.model.FileCategory.TEXT -> TextFile
        com.example.files.domain.model.FileCategory.OTHER -> Documents
    }
}

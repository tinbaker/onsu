package com.onsu.ui.icons

import androidx.compose.ui.graphics.vector.ImageVector

/**
 * Lớp tên tương thích với `androidx.compose.material.icons.Icons`.
 *
 * Toàn bộ hình vẽ lấy từ [OnsuIcons] (nét 1.75dp, đầu nét tròn) thay cho bộ
 * Material filled cũ. Giữ nguyên cú pháp `Icons.Default.X` để hơn 60 chỗ dùng
 * không phải sửa; chỉ đổi import ở đầu file.
 */
object Icons {
    object Default {
        val Explore: ImageVector get() = OnsuIcons.Explore
        val LibraryMusic: ImageVector get() = OnsuIcons.LibraryMusic
        val Search: ImageVector get() = OnsuIcons.Search
        val Settings: ImageVector get() = OnsuIcons.Settings
        val SportsEsports: ImageVector get() = OnsuIcons.SportsEsports
        val CheckCircle: ImageVector get() = OnsuIcons.CheckCircle
        val Close: ImageVector get() = OnsuIcons.Close
        val MusicNote: ImageVector get() = OnsuIcons.MusicNote
        val Check: ImageVector get() = OnsuIcons.Check
        val Folder: ImageVector get() = OnsuIcons.Folder
        val Clear: ImageVector get() = OnsuIcons.Clear
        val PlayArrow: ImageVector get() = OnsuIcons.PlayArrow
        val Add: ImageVector get() = OnsuIcons.Add
        val QueueMusic: ImageVector get() = OnsuIcons.QueueMusic
        val Lock: ImageVector get() = OnsuIcons.Lock
        val Delete: ImageVector get() = OnsuIcons.Delete
        val Refresh: ImageVector get() = OnsuIcons.Refresh
        val ChevronRight: ImageVector get() = OnsuIcons.ChevronRight
        val Person: ImageVector get() = OnsuIcons.Person
        val Warning: ImageVector get() = OnsuIcons.Warning
        val Info: ImageVector get() = OnsuIcons.Info
        val FavoriteBorder: ImageVector get() = OnsuIcons.FavoriteBorder
        val Favorite: ImageVector get() = OnsuIcons.Favorite
        val PlaylistAdd: ImageVector get() = OnsuIcons.PlaylistAdd
        val Download: ImageVector get() = OnsuIcons.Download
        val DownloadDone: ImageVector get() = OnsuIcons.DownloadDone
        val SkipNext: ImageVector get() = OnsuIcons.SkipNext
        val SkipPrevious: ImageVector get() = OnsuIcons.SkipPrevious
        val Mic: ImageVector get() = OnsuIcons.Mic
        val MicOff: ImageVector get() = OnsuIcons.MicOff
        val Pause: ImageVector get() = OnsuIcons.Pause
        val WifiOff: ImageVector get() = OnsuIcons.WifiOff
    }

    object AutoMirrored {
        object Filled {
            val ArrowBack: ImageVector get() = OnsuIcons.ArrowBack
        }
    }
}

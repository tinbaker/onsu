package com.onsu.settings

import android.content.Context
import android.content.res.Configuration
import com.onsu.i18n.AppLanguage
import com.onsu.ui.theme.AppThemeMode

/**
 * Tuỳ chọn giao diện được lưu trên máy, tách khỏi dữ liệu tài khoản.
 *
 * Dùng SharedPreferences thay vì Room: hai giá trị đơn giản, cần đọc ngay trước
 * khi composition đầu tiên chạy (để không bị nháy sai theme/ngôn ngữ).
 */
class AppPreferences(context: Context) {

    private val appContext = context.applicationContext

    private val prefs = appContext.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)

    var language: AppLanguage
        get() = prefs.getString(KEY_LANGUAGE, null)
            ?.let { stored -> AppLanguage.entries.firstOrNull { it.name == stored } }
            ?: AppLanguage.ENGLISH
        set(value) {
            prefs.edit().putString(KEY_LANGUAGE, value.name).apply()
        }

    /**
     * Chỉ còn hai lựa chọn tối/sáng. Bản cũ lưu "SYSTEM" — lần đọc đầu tiên sẽ
     * chốt luôn theo giao diện hệ thống đang bật, để người dùng không thấy app
     * đổi màu đột ngột sau khi cập nhật.
     */
    var themeMode: AppThemeMode
        get() {
            val stored = prefs.getString(KEY_THEME, null)
            AppThemeMode.entries.firstOrNull { it.name == stored }?.let { return it }

            val migrated = if (stored == LEGACY_THEME_SYSTEM) {
                val nightMask = appContext.resources.configuration.uiMode and
                    Configuration.UI_MODE_NIGHT_MASK
                if (nightMask == Configuration.UI_MODE_NIGHT_YES) {
                    AppThemeMode.DARK
                } else {
                    AppThemeMode.LIGHT
                }
            } else {
                AppThemeMode.DARK
            }
            prefs.edit().putString(KEY_THEME, migrated.name).apply()
            return migrated
        }
        set(value) {
            prefs.edit().putString(KEY_THEME, value.name).apply()
        }

    /** Haptic feedback on BEAT presses in Onsu!. On by default. */
    var hapticsEnabled: Boolean
        get() = prefs.getBoolean(KEY_HAPTICS, true)
        set(value) {
            prefs.edit().putBoolean(KEY_HAPTICS, value).apply()
        }

    /**
     * Những cụm từ đã tìm gần đây, mới nhất đứng đầu.
     *
     * Lưu bằng chuỗi xuống dòng thay vì JSON: ô search là `singleLine` nên cụm từ
     * không thể chứa `\n`, và như vậy không có đường nào để dữ liệu hỏng làm hỏng
     * cả danh sách (một `JSONArray` lỗi sẽ nuốt sạch, còn ở đây tệ nhất là mất một dòng).
     *
     * Đây là **lịch sử tìm kiếm của riêng app**, không liên quan tới lịch sử bên
     * YouTube: nó không gửi gì lên mạng và xoá được bất cứ lúc nào.
     */
    var recentSearches: List<String>
        get() = prefs.getString(KEY_RECENT_SEARCHES, null)
            ?.split('\n')
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            ?.take(RECENT_SEARCH_LIMIT)
            .orEmpty()
        set(value) {
            val cleaned = value
                .map { it.trim().replace('\n', ' ') }
                .filter { it.isNotEmpty() }
                .distinct()
                .take(RECENT_SEARCH_LIMIT)
            prefs.edit().putString(KEY_RECENT_SEARCHES, cleaned.joinToString("\n")).apply()
        }

    /** Đưa một cụm từ lên đầu danh sách gần đây, không tạo bản trùng. */
    fun rememberSearch(query: String) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return
        recentSearches = listOf(trimmed) + recentSearches.filterNot { it.equals(trimmed, ignoreCase = true) }
    }

    /**
     * Người dùng đã đi qua màn đăng nhập hay chưa (đăng nhập Google **hoặc** chọn Khách).
     *
     * Cần một cờ riêng vì "chế độ khách" không có hồ sơ nào trong Room: không lưu cờ
     * này thì mỗi lần mở lại app, người dùng khách bị đẩy về màn đăng nhập và phải làm
     * lại onboarding từ đầu — dù gu nhạc của họ vẫn nằm nguyên trong DB.
     *
     * Chỉ đặt lại khi **đăng xuất**, không đặt lại khi đổi tài khoản: đổi tài khoản vẫn
     * là người đã dùng app, chỉ khác danh tính.
     */
    var hasEnteredApp: Boolean
        get() = prefs.getBoolean(KEY_ENTERED_APP, false)
        set(value) {
            prefs.edit().putBoolean(KEY_ENTERED_APP, value).apply()
        }

    private companion object {
        const val FILE_NAME = "onsu_ui_settings"
        const val KEY_LANGUAGE = "language"
        const val KEY_THEME = "theme"
        const val KEY_HAPTICS = "haptics"
        const val KEY_RECENT_SEARCHES = "recent_searches"
        const val KEY_ENTERED_APP = "entered_app"
        const val RECENT_SEARCH_LIMIT = 8
        const val LEGACY_THEME_SYSTEM = "SYSTEM"
    }
}

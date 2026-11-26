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

    /** Haptic feedback on BEAT presses in Auditsu!. On by default. */
    var hapticsEnabled: Boolean
        get() = prefs.getBoolean(KEY_HAPTICS, true)
        set(value) {
            prefs.edit().putBoolean(KEY_HAPTICS, value).apply()
        }

    private companion object {
        const val FILE_NAME = "onsu_ui_settings"
        const val KEY_LANGUAGE = "language"
        const val KEY_THEME = "theme"
        const val KEY_HAPTICS = "haptics"
        const val LEGACY_THEME_SYSTEM = "SYSTEM"
    }
}

package com.onsu.data.auth

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.util.Log
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Kho lưu cookie phiên YouTube, mã hoá bằng khoá trong Android Keystore.
 *
 * **Vì sao không dùng `EncryptedSharedPreferences`?** Thư viện `androidx.security`
 * đã bị deprecate và không có bản thay thế cho phần shared-preferences. Toàn bộ việc
 * nó làm là gọi Keystore + AES/GCM — đúng những gì ở dưới đây làm, chỉ khác là ở đây
 * không thêm một dependency đã ngừng phát triển vào một app sinh viên.
 *
 * **Cookie là gì trong ngữ cảnh này:** `SAPISID`/`SID` là *bearer credential* — ai có
 * chuỗi đó thì hành động được dưới tài khoản của người dùng, không cần mật khẩu. Vì
 * vậy chuỗi này:
 *
 * - không bao giờ được ghi log (kể cả khi lỗi — xem các `Log` bên dưới, không có chỗ
 *   nào in giá trị cookie);
 * - không nằm trong Room (DB thường, ai có file cũng đọc được);
 * - chỉ nằm trong bộ nhớ khi đang dùng, và trong prefs dưới dạng ciphertext.
 *
 * Khoá do Keystore sinh ra và **không rời khỏi** phần cứng/TEE: kể cả khi kẻ tấn công
 * lấy được cả file prefs lẫn file apk, chúng vẫn không giải mã được vì không trích
 * xuất được khoá.
 *
 * Giới hạn cần biết: đây **không phải** mã hoá "khi thiết bị bị root". Trên máy đã
 * root, kẻ tấn công có thể gọi chính app để giải mã. Nó chỉ bảo vệ chống đọc trộm
 * file (backup, adb pull, ứng dụng khác đọc nhầm) — đúng mức bảo vệ mà một cookie
 * phiên cần.
 */
class YouTubeCredentialStore(context: Context) {

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)

    /** Trả cookie đã lưu, hoặc `null` nếu chưa đăng nhập / không giải mã được. */
    fun loadCookie(): String? {
        val stored = prefs.getString(KEY_COOKIE, null) ?: return null
        return try {
            decrypt(stored)
        } catch (error: Exception) {
            // Giải mã hỏng nghĩa là khoá đã mất (khôi phục factory reset, đổi khoá
            // màn hình trên một số máy, hoặc dữ liệu prefs bị sửa). Không có cách
            // cứu: xoá đi và coi như chưa đăng nhập — im lặng dùng tiếp một chuỗi
            // rác sẽ khiến mọi request YouTube thất bại mà không rõ lý do.
            Log.w(TAG, "Stored cookie cannot be decrypted; clearing it: " + error.javaClass.simpleName)
            clear()
            null
        }
    }

    /**
     * Lưu cookie phiên.
     *
     * Chỉ nhận cookie có `SAPISID` (hoặc `SID`): hai cookie đó mới là thứ YouTube dùng
     * để nhận ra tài khoản. Cookie không có chúng là phiên ẩn danh — lưu lại chỉ tạo
     * cảm giác "đã đăng nhập" trong khi đề xuất vẫn không được cá nhân hoá.
     */
    fun saveCookie(cookie: String): Boolean {
        if (!looksAuthenticated(cookie)) return false
        return try {
            prefs.edit().putString(KEY_COOKIE, encrypt(cookie)).apply()
            true
        } catch (error: Exception) {
            Log.w(TAG, "Cannot store cookie: " + error.javaClass.simpleName)
            false
        }
    }

    fun clear() {
        prefs.edit().remove(KEY_COOKIE).apply()
    }

    fun hasCookie(): Boolean = prefs.contains(KEY_COOKIE)

    /** Tên tài khoản hiện trên YouTube, nếu đã lưu — chỉ để hiển thị, không phải bí mật. */
    var displayName: String?
        get() = prefs.getString(KEY_DISPLAY_NAME, null)
        set(value) {
            prefs.edit().putString(KEY_DISPLAY_NAME, value).apply()
        }

    // ---- Mã hoá ----

    private fun encrypt(plain: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        val iv = cipher.iv
        val body = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        // Ghép IV vào trước ciphertext: mỗi lần mã hoá GCM sinh IV mới, và lúc giải mã
        // phải dùng đúng IV đó. Không lưu IV thì không giải mã lại được.
        val packed = ByteArray(iv.size + body.size)
        iv.copyInto(packed)
        body.copyInto(packed, iv.size)
        return Base64.encodeToString(packed, Base64.NO_WRAP)
    }

    private fun decrypt(encoded: String): String {
        val packed = Base64.decode(encoded, Base64.NO_WRAP)
        val iv = packed.copyOfRange(0, GCM_IV_BYTES)
        val body = packed.copyOfRange(GCM_IV_BYTES, packed.size)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(GCM_TAG_BITS, iv))
        return String(cipher.doFinal(body), Charsets.UTF_8)
    }

    /**
     * Lấy khoá từ Keystore, sinh nếu chưa có.
     *
     * `setUserAuthenticationRequired(false)`: app không bắt người dùng quét vân tay mỗi
     * lần phát nhạc. Yêu cầu xác thực sẽ khiến khoá bị vô hiệu khi người dùng đổi khoá
     * màn hình — mất phiên đăng nhập mà không có lý do rõ ràng.
     */
    private fun secretKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (keyStore.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setUserAuthenticationRequired(false)
                .build()
        )
        return generator.generateKey()
    }

    companion object {
        private const val TAG = "OnsuCredentialStore"
        private const val FILE_NAME = "onsu_youtube_session"
        private const val KEY_COOKIE = "cookie_ciphertext"
        private const val KEY_DISPLAY_NAME = "display_name"
        private const val KEY_ALIAS = "onsu_youtube_cookie"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_IV_BYTES = 12
        private const val GCM_TAG_BITS = 128

        /**
         * Cookie có thuộc về một tài khoản thật hay không.
         *
         * `SAPISID` là cookie YouTube dùng cho các lời gọi InnerTube có xác thực;
         * `SID` xuất hiện ở phiên web cũ hơn. Thiếu cả hai thì đây là phiên ẩn danh.
         */
        internal fun looksAuthenticated(cookie: String): Boolean {
            if (cookie.isBlank()) return false
            return cookie.split(';').any { part ->
                val name = part.substringBefore('=').trim()
                (name == "SAPISID" || name == "SID") && part.substringAfter('=', "").trim().isNotEmpty()
            }
        }
    }
}

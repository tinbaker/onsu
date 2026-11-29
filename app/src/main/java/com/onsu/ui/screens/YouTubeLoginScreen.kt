package com.onsu.ui.screens

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.onsu.i18n.LocalStrings
import com.onsu.ui.theme.MixtapeTokens
import com.onsu.ui.theme.MixtapeTypography

/**
 * Đăng nhập YouTube bằng WebView.
 *
 * **Vì sao là WebView chứ không phải OAuth:** onsu cần *cookie phiên* chứ không cần
 * token API. Cookie là thứ duy nhất khiến InnerTube trả về đề xuất của chính người
 * dùng và phát không quảng cáo — đúng cách các bản mod YouTube và limusic làm. OAuth
 * cho ra access token của YouTube Data API, thứ **không** cá nhân hoá được luồng phát
 * và còn bị giới hạn quota.
 *
 * Luồng: người dùng đăng nhập trong WebView như trên web thật → sau khi vào được
 * `music.youtube.com`, đọc cookie của miền đó qua [CookieManager] → trả chuỗi cookie
 * ra ngoài. Việc mã hoá và lưu thuộc về `YouTubeCredentialStore`, không phải màn hình.
 *
 * **Tự phát hiện đăng nhập xong.** Bản trước chỉ lấy cookie khi người dùng bấm "Xong",
 * nên sau khi Google chuyển hướng về YouTube Music, màn hình vẫn nằm nguyên ở trang
 * web và người dùng tưởng app bị treo. Giờ mỗi lần một trang tải xong, màn hình tự
 * kiểm tra xem đã có cookie `SAPISID`/`SID` chưa; có thì đóng và đi tiếp ngay.
 *
 * Màn hình này **không** lưu gì: nó chỉ đưa cookie ra qua [onCookieCaptured].
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun YouTubeLoginScreen(
    /**
     * Email Google đã biết (từ lần đăng nhập app trước). Có thì trang đăng nhập của
     * Google được mở với email điền sẵn — người dùng chỉ cần gõ mật khẩu, đỡ một bước
     * và đỡ cảm giác "app lạ đòi đăng nhập từ đầu".
     */
    prefillEmail: String? = null,
    onCookieCaptured: (String) -> Unit,
    onCancel: () -> Unit
) {
    val strings = LocalStrings.current
    var isLoading by remember { mutableStateOf(true) }
    // Chốt chặn: mỗi lần một trang tải xong đều kiểm tra cookie, và mỗi redirect có
    // thể kích hoạt vài lần `onPageFinished`. Không khoá lại thì cookie được đưa ra
    // ngoài nhiều lần, và lần thứ hai chạy khi màn hình đã bị huỷ.
    var captured by remember { mutableStateOf(false) }
    // Đã qua màn hình đăng nhập của Google hay chưa. Dùng để hiện đúng thông báo:
    // "đang đăng nhập" khác với "đăng nhập xong, đang đọc tài khoản".
    var onAccountPage by remember { mutableStateOf(false) }

    /**
     * Host của trang đang mở, hiển thị ngay dưới thanh công cụ.
     *
     * Người dùng gõ mật khẩu Google **trong app** là điều đáng nghi ngờ theo bản năng
     * (đúng kiểu trang giả mạo). Hiện địa chỉ thật (accounts.google.com →
     * music.youtube.com) là bằng chứng trực tiếp rằng đây là trang của Google, không
     * phải trang giả: đối chiếu với thanh địa chỉ mà họ quen thấy trên trình duyệt.
     */
    var currentHost by remember { mutableStateOf<String?>(null) }

    // Chỉ xoá dữ liệu duyệt web của WebView khi người dùng **rời đi mà chưa đăng
    // nhập xong**. Bản trước xoá vô điều kiện, và đó là một nửa lý do lần nào mở màn
    // này Google cũng đòi gõ lại mật khẩu: phiên của lần đăng nhập trước đã bị app
    // tự xoá, Google không còn "Chọn tài khoản" để đưa ra. Giữ phiên sau khi capture
    // thì lần kế tiếp chỉ là một chạm chọn tài khoản — và người dùng không phải gõ
    // mật khẩu vào một trang nhúng lần nào nữa. Cookie phiên của app thì độc lập:
    // đã được đọc ra thành chuỗi và lưu mã hoá trong Keystore trước khi rời màn hình.
    DisposableEffect(Unit) {
        onDispose {
            if (!captured) {
                CookieManager.getInstance().removeAllCookies(null)
                CookieManager.getInstance().flush()
                WebStorage.getInstance().deleteAllData()
            }
        }
    }

    BackHandler { onCancel() }

    /** Đọc cookie của YouTube Music và đưa ra ngoài đúng một lần. */
    fun captureIfSignedIn() {
        if (captured) return
        val cookie = CookieManager.getInstance().getCookie(COOKIE_URL).orEmpty()
        if (!hasAccountCookie(cookie)) return
        captured = true
        onCookieCaptured(cookie)
    }

    Column(modifier = Modifier.fillMaxSize().testTag("screen_youtube_login")) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp)
        ) {
            IconButton(onClick = onCancel, modifier = Modifier.size(48.dp).testTag("youtube_login_back")) {
                Icon(
                    Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = strings.close,
                    tint = MixtapeTokens.TextPrimary
                )
            }
            Text(
                text = strings.youtubeLoginTitle,
                style = MixtapeTypography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                color = MixtapeTokens.TextPrimary,
                modifier = Modifier.weight(1f)
            )
            // Vẫn giữ nút "Xong": có trường hợp trang không tải xong được (mạng chập
            // chỏn ngay sau khi Google chuyển hướng) nhưng cookie đã có sẵn.
            TextButton(
                onClick = {
                    if (captured) return@TextButton
                    val cookie = CookieManager.getInstance().getCookie(COOKIE_URL).orEmpty()
                    // Chỉ chốt khi cookie THẬT SỰ có tài khoản. Chốt trên cookie rỗng
                    // là khoá vĩnh viễn cơ chế tự-đóng: `captureIfSignedIn` sẽ no-op
                    // suốt phần đời còn lại của màn hình — người dùng đăng nhập xong
                    // mà trang không bao giờ tự đóng, và cookie cũng không được dọn
                    // khi rời đi (nhánh captured==true bỏ qua cleanup).
                    if (!hasAccountCookie(cookie)) return@TextButton
                    captured = true
                    onCookieCaptured(cookie)
                },
                enabled = !captured,
                modifier = Modifier.testTag("youtube_login_done")
            ) {
                Text(strings.youtubeLoginDone, color = MixtapeTokens.AccentPrimary)
            }
        }

        // Địa chỉ thật của trang đang mở — bằng chứng "đây là trang của Google" mà
        // người dùng có thể đối chiếu, giống nhìn thanh địa chỉ trên trình duyệt.
        if (currentHost != null) {
            Text(
                text = currentHost.orEmpty(),
                style = MixtapeTypography.labelSmall,
                color = MixtapeTokens.TextSecondary,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)
            )
        }

        Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
            AndroidView(
                modifier = Modifier.fillMaxSize().testTag("youtube_login_webview"),
                factory = { viewContext ->
                    WebView(viewContext).apply {
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        )
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        // Cookie phiên cần lưu bền để `getCookie` đọc lại được sau khi
                        // trang điều hướng; không bật thì chúng chỉ sống trong RAM.
                        CookieManager.getInstance().setAcceptCookie(true)
                        CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)

                        webViewClient = object : WebViewClient() {
                            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                                isLoading = true
                                val host = runCatching {
                                    android.net.Uri.parse(url.orEmpty()).host
                                }.getOrNull()
                                currentHost = host
                                // Phải so **host**, không phải "chuỗi có chứa youtube.com":
                                // URL bắt đầu là
                                // `accounts.google.com/ServiceLogin?...continue=...youtube.com`
                                // nên so chuỗi khớp ngay từ trang đầu và màn hình báo
                                // "đã đăng nhập" khi người dùng còn chưa nhập gì.
                                if (isYouTubeHost(url)) onAccountPage = true
                            }

                            override fun onPageFinished(view: WebView?, url: String?) {
                                isLoading = false
                                // Phải flush trước khi đọc: cookie vừa set trong lần
                                // điều hướng này có thể còn nằm trong bộ đệm của WebView.
                                CookieManager.getInstance().flush()
                                if (isYouTubeHost(url)) captureIfSignedIn()
                            }
                        }
                        loadUrl(loginUrl(prefillEmail))
                    }
                }
            )

            if (isLoading) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(color = MixtapeTokens.AccentPrimary)
                }
            }
        }

        // Nói rõ vì sao phải đăng nhập và đăng nhập xong được gì. Không hứa "không
        // quảng cáo" như một tính năng của app: đó là hệ quả của việc dùng cookie tài
        // khoản có YouTube Premium, không phải thứ onsu tự bật được.
        Text(
            text = if (onAccountPage) strings.youtubeLoginFinishing else strings.youtubeLoginHint,
            style = MixtapeTypography.labelSmall,
            color = if (onAccountPage) MixtapeTokens.AccentPrimary else MixtapeTokens.TextSecondary,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)
        )
    }
}

/**
 * Chuỗi cookie có thuộc về một tài khoản thật hay không.
 *
 * Trùng logic với `YouTubeCredentialStore.looksAuthenticated`, nhưng phải kiểm ở đây
 * để quyết định **khi nào đóng màn hình**: nếu chờ tới lúc lưu mới phát hiện cookie
 * ẩn danh thì người dùng đã bị đưa ra khỏi WebView mà không có tài khoản nào.
 */
internal fun hasAccountCookie(cookie: String): Boolean {
    if (cookie.isBlank()) return false
    return cookie.split(';').any { part ->
        val name = part.substringBefore('=').trim()
        (name == "SAPISID" || name == "SID") && part.substringAfter('=', "").trim().isNotEmpty()
    }
}

/**
 * URL đang mở có phải một trang của YouTube (không phải trang đăng nhập Google)?
 *
 * So theo **host** đã parse, không theo "chuỗi có chứa": URL mở đầu là
 * `accounts.google.com/ServiceLogin?continue=https%3A%2F%2Fmusic.youtube.com%2F`,
 * nên phép so chuỗi khớp ngay từ trang đầu tiên — đúng lỗi làm màn hình hiện
 * "đã đăng nhập" khi người dùng còn chưa nhập gì.
 */
private fun isYouTubeHost(url: String?): Boolean {
    val host = runCatching { android.net.Uri.parse(url.orEmpty()).host }.getOrNull() ?: return false
    return host == "youtube.com" || host.endsWith(".youtube.com")
}

/** Trang bắt đầu: đăng nhập xong sẽ quay về đây, và đây là miền lấy cookie. */
private const val LOGIN_URL =
    "https://accounts.google.com/ServiceLogin?service=youtube&continue=https%3A%2F%2Fmusic.youtube.com%2F"

/**
 * URL đăng nhập, có thể điền sẵn email Google (`&Email=...` — tham số chuẩn của trang
 * ServiceLogin) để bỏ qua bước gõ email. Không có email thì dùng URL gốc.
 */
private fun loginUrl(prefillEmail: String?): String {
    val email = prefillEmail?.trim().orEmpty()
    if (email.isBlank()) return LOGIN_URL
    val encoded = android.net.Uri.encode(email)
    return "$LOGIN_URL&Email=$encoded"
}

/**
 * Miền dùng để đọc cookie. Phải là `music.youtube.com` vì đó là host InnerTube gọi
 * tới — cookie của `www.youtube.com` không gửi kèm request tới host này.
 */
internal const val COOKIE_URL = "https://music.youtube.com"

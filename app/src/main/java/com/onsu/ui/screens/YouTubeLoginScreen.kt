package com.onsu.ui.screens

import android.annotation.SuppressLint
import android.accounts.AccountManager
import android.app.Activity
import android.graphics.Bitmap
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import com.onsu.ui.icons.Icons
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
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
 * **Vì sao Google không hiện sẵn tài khoản — và cách sửa.** Hai lỗi cộng lại:
 *
 * 1. WebView của app **không dùng chung** kho cookie với trình duyệt/Play Services của
 *    máy. Tài khoản Google đã đăng nhập trên điện thoại nằm ở tài khoản hệ thống, còn
 *    `accounts.google.com` chỉ thấy những gì kho cookie của *chính WebView này* đang
 *    giữ. Bản đầu app xoá kho đó mỗi lần rời màn hình, nên lần nào Google cũng coi là
 *    trình duyệt mới và bắt gõ lại từ email. Giờ kho được **giữ lại** (xem chú thích
 *    ở `BackHandler`) → sau lần đăng nhập đầu, Google nhớ phiên WebView và lần sau
 *    chỉ còn "Chọn tài khoản", một chạm.
 * 2. Không được tự bịa `&Email=` khi chưa biết email. Tham số đó làm Google nhảy thẳng
 *    vào bước mật khẩu của đúng email đó, **bỏ qua** danh sách tài khoản mà WebView đã
 *    có — tức là xoá mất chính cái "chọn một chạm" mà ta muốn. Chỉ dùng `&Email=` khi
 *    người dùng đã đăng nhập app lần trước (email thật, không phải email suy đoán).
 *
 * **Tự phát hiện đăng nhập xong.** Mỗi lần một trang tải xong, màn hình tự kiểm tra
 * xem đã có cookie `SAPISID`/`SID` chưa; có thì đóng và đi tiếp ngay.
 *
 * Màn hình này **không** lưu gì: nó chỉ đưa cookie ra qua [onCookieCaptured].
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun YouTubeLoginScreen(
    /**
     * Email Google **đã biết chắc** — chỉ truyền khi app đã đăng nhập YouTube lần trước
     * và đọc được email thật từ tài khoản. Có thì trang đăng nhập mở thẳng ô mật khẩu
     * của email đó (bớt một bước). Không có thì để Google tự đưa danh sách tài khoản mà
     * WebView đang giữ — **không** suy đoán email từ hồ sơ app, vì Email= sai sẽ làm
     * Google bỏ qua danh sách chọn tài khoản.
     */
    prefillEmail: String? = null,
    onCookieCaptured: (String) -> Unit,
    onCancel: () -> Unit
) {
    val strings = LocalStrings.current
    val context = LocalContext.current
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

    // Email dùng để mở trang đăng nhập. Có sẵn (tài khoản YouTube cũ hoặc tài
    // khoản Google vừa đăng nhập app) thì dùng luôn; chưa có thì mở bộ chọn tài
    // khoản của hệ thống — cùng danh sách tài khoản Google mà các app khác thấy.
    // Đây không phải quyền đọc danh bạ: `newChooseAccountIntent` mở UI của hệ
    // thống và chỉ trả về đúng tài khoản người dùng chọn, không cần GET_ACCOUNTS.
    var loginEmail by remember {
        mutableStateOf(prefillEmail?.trim()?.takeIf { it.isNotBlank() })
    }

    val accountPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            result.data?.getStringExtra(AccountManager.KEY_ACCOUNT_NAME)
                ?.trim()
                ?.takeIf { it.isNotBlank() }
                ?.let { loginEmail = it }
        }
    }

    fun openAccountPicker() {
        val intent = AccountManager.newChooseAccountIntent(
            null,
            null,
            arrayOf("com.google"),
            true,
            null,
            null,
            null,
            null
        )
        runCatching { accountPicker.launch(intent) }
    }

    // Chưa biết tài khoản nào thì lấy tài khoản Google của máy. Một tài khoản: dùng
    // luôn, không bắt người dùng chọn lại thứ hệ thống đã biết — đúng cảm giác "app
    // thấy tài khoản của tôi". Nhiều tài khoản: mở bộ chọn để họ quyết định.
    LaunchedEffect(Unit) {
        if (loginEmail != null) return@LaunchedEffect
        val accounts = runCatching {
            AccountManager.get(context).getAccountsByType("com.google")
        }.getOrDefault(emptyArray())
        when {
            accounts.size == 1 -> loginEmail = accounts.first().name
            else -> openAccountPicker()
        }
    }

    // Email có thể đến muộn (đọc danh tính YouTube sau khi màn hình đã mở). Chỉ điền
    // khi người dùng chưa chọn tài khoản nào — không ghi đè lựa chọn của họ.
    LaunchedEffect(prefillEmail) {
        val email = prefillEmail?.trim()?.takeIf { it.isNotBlank() } ?: return@LaunchedEffect
        if (loginEmail == null) loginEmail = email
    }

    // **Không xoá kho cookie của WebView khi rời màn hình.** Đây từng là nguyên nhân
    // chính của "lần nào cũng phải gõ lại email/mật khẩu": kho cookie của WebView là
    // thứ duy nhất giữ phiên Google *bên trong app*, và xoá nó biến mỗi lần mở màn
    // hình thành một trình duyệt hoàn toàn mới — Google không còn gì để đưa vào danh
    // sách "Chọn tài khoản" nên bắt đầu lại từ ô email.
    //
    // limusic giữ kho này có chủ đích (session.rs: "Persistent (non-incognito) on
    // purpose: the webview keeps its own Google session, so a later re-login is one
    // click with no password"), và đó là hành vi người dùng mong đợi. Cookie phiên mà
    // *app* dùng thì độc lập: đã đọc ra thành chuỗi và mã hoá Keystore trước khi rời
    // màn hình, nên giữ kho cookie của WebView không làm lộ gì thêm — nó chỉ là phiên
    // Google của chính người dùng, trên chính máy họ.
    //
    // (Kho này đã được loại khỏi backup ở `backup_rules.xml`/`data_extraction_rules.xml`
    // nên không bị sao lưu lên đám mây dưới dạng không mã hoá.)
    BackHandler { onCancel() }

    /**
     * Đọc cookie của YouTube Music và đưa ra ngoài đúng một lần.
     *
     * Chỉ gọi khi **đã ở một trang của YouTube**, tức là vừa đi qua xong bước đăng
     * nhập. Không gọi trước khi nạp trang: kho cookie của WebView có thể còn phiên cũ
     * đã hết hạn, và chốt ngay từ đầu sẽ đưa ra ngoài một cookie chết — app báo "đã
     * kết nối" trong khi mọi request đều 401.
     */
    fun captureIfSignedIn() {
        if (captured) return
        CookieManager.getInstance().flush()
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
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = strings.youtubeLoginTitle,
                    style = MixtapeTypography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = MixtapeTokens.TextPrimary
                )
                // Hiện đúng email đang dùng: người dùng thấy app nhận ra tài khoản của
                // mình trước khi Google hỏi mật khẩu, thay vì một ô trống đáng ngờ.
                loginEmail?.let { email ->
                    Text(
                        text = email,
                        style = MixtapeTypography.labelSmall,
                        color = MixtapeTokens.TextSecondary,
                        maxLines = 1
                    )
                }
            }
            // Đổi tài khoản: mở lại bộ chọn của hệ thống. Cần thiết vì người dùng
            // có thể đã chọn nhầm, hoặc muốn dùng một tài khoản YouTube khác với
            // tài khoản Google đang đăng nhập app.
            TextButton(
                onClick = { openAccountPicker() },
                enabled = !captured,
                modifier = Modifier.testTag("youtube_login_switch")
            ) {
                Text(strings.change, color = MixtapeTokens.TextSecondary)
            }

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
            // Đổi email thì dựng lại WebView: URL `login_hint` chỉ được đọc lúc
            // `loadUrl`, không tự cập nhật khi state đổi.
            key(loginEmail) {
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
                        // Nạp trang đăng nhập. Vì kho cookie của WebView được giữ lại
                        // (xem chú thích ở `BackHandler`), Google sẽ thấy phiên của lần
                        // đăng nhập trước và mở thẳng danh sách "Chọn tài khoản" — đúng
                        // cái người dùng mong đợi, thay vì bắt gõ lại email.
                        loadUrl(loginUrl(loginEmail))
                    }
                }
                )
            }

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
 * URL đăng nhập, có thể điền sẵn tài khoản bằng `login_hint` — tham số chuẩn của
 * trang đăng nhập Google. Không dùng `Email=`: tham số đó đưa thẳng vào ô mật khẩu
 * của đúng email và bỏ qua danh sách tài khoản mà WebView đang giữ. `login_hint`
 * chỉ gợi ý tài khoản, Google vẫn hiện trang "Chọn tài khoản" bình thường.
 */
private fun loginUrl(prefillEmail: String?): String {
    val email = prefillEmail?.trim().orEmpty()
    if (email.isBlank()) return LOGIN_URL
    val encoded = android.net.Uri.encode(email)
    return "$LOGIN_URL&login_hint=$encoded"
}

/**
 * Miền dùng để đọc cookie. Phải là `music.youtube.com` vì đó là host InnerTube gọi
 * tới — cookie của `www.youtube.com` không gửi kèm request tới host này.
 */
internal const val COOKIE_URL = "https://music.youtube.com"

/**
 * Xoá phiên Google của chính WebView.
 *
 * Chỉ dùng khi người dùng **chủ động ngắt kết nối YouTube**. Kho cookie của WebView
 * được giữ lại có chủ đích để lần đăng nhập sau chỉ là một chạm chọn tài khoản; nhưng
 * nếu ngắt kết nối mà vẫn giữ nó thì lần mở lại màn đăng nhập sẽ **tự đăng nhập lại**
 * đúng tài khoản vừa ngắt — trái hẳn ý người dùng.
 */
fun clearWebViewAccountSession() {
    CookieManager.getInstance().removeAllCookies(null)
    CookieManager.getInstance().flush()
}

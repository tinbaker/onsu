package com.onsu

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import android.util.Log
import androidx.core.content.ContextCompat
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.QueueMusic
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SportsEsports
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.onsu.data.download.DownloadOutcome
import com.onsu.data.models.PlaybackSession
import com.onsu.data.auth.AuthConfig
import com.onsu.data.auth.GoogleAuthManager
import com.onsu.data.auth.OtpServiceSetup
import com.onsu.data.auth.OtpServices
import com.onsu.data.local.entities.GameScoreEntity
import com.onsu.data.models.Playlist
import com.onsu.data.models.TasteLevel
import com.onsu.data.models.Track
import com.onsu.data.models.TrackSource
import com.onsu.data.remote.Lyrics
import com.onsu.data.models.UserProfile
import com.onsu.data.network.NetworkMonitor
import com.onsu.data.auth.YouTubeCredentialStore
import com.onsu.data.remote.YouTubeMusicSource
import com.onsu.data.repository.MusicRepository
import com.onsu.data.scanner.LocalMusicScanner
import com.onsu.game.GameSongPool
import com.onsu.game.chart.ChartGenerator
import com.onsu.game.chart.ChartRepository
import com.onsu.game.chart.Difficulty
import com.onsu.game.chart.GameChart
import com.onsu.game.engine.ScoreSummary
import com.onsu.game.ui.screens.GamePlayScreen
import com.onsu.game.ui.screens.GameQuitDialog
import com.onsu.game.ui.screens.GameResultsScreen
import com.onsu.game.ui.screens.GameSetupScreen
import com.onsu.i18n.AppLanguage
import com.onsu.i18n.AppLocale
import com.onsu.i18n.LocalStrings
import com.onsu.i18n.appStrings
import com.onsu.player.PlayerConnection
import com.onsu.scoring.QueueManager
import com.onsu.settings.AppPreferences
import com.onsu.ui.DownloadUiState
import com.onsu.ui.components.AddToPlaylistDialog
import com.onsu.ui.components.MiniPlayer
import com.onsu.ui.components.NowPlayingSheet
import com.onsu.ui.screens.GoogleAuthScreen
import com.onsu.ui.screens.LibraryScreen
import com.onsu.ui.screens.LocalMusicScreen
import com.onsu.ui.screens.MainAutoPlaylistScreen
import com.onsu.ui.screens.OnboardingFolderGuideScreen
import com.onsu.ui.screens.OnboardingSeedsScreen
import com.onsu.ui.screens.PlaylistDetailScreen
import com.onsu.ui.screens.ProfileScreen
import com.onsu.ui.screens.SearchScreen
import com.onsu.ui.screens.YouTubeLoginScreen
import com.onsu.ui.screens.clearWebViewAccountSession
import com.onsu.ui.screens.SettingsScreen
import com.onsu.ui.theme.AppThemeMode
import com.onsu.ui.theme.MixtapeTheme
import com.onsu.ui.theme.MixtapeTokens
import com.onsu.ui.theme.MixtapeTypography
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class AppScreen {
    ONBOARDING_SEEDS,
    ONBOARDING_FOLDER,
    MAIN,
    LIBRARY,
    PLAYLIST_DETAIL,
    SEARCH,
    LOCAL_MUSIC,
    SETTINGS,
    PROFILE,
    YOUTUBE_LOGIN,
    AUTH,
    GAME_SETUP,
    GAME_LOADING,
    GAME_PLAY,
    GAME_RESULTS
}

/**
 * Chờ bao lâu sau phím cuối cùng mới thật sự gọi YouTube.
 *
 * 400 ms là mức cân bằng: ngắn hơn thì gõ nhanh vẫn bắn ra 2–3 request cho cùng một
 * từ, dài hơn thì người dùng thấy ô search "đứng" sau khi ngừng gõ.
 */
private const val SEARCH_DEBOUNCE_MS = 400L

class MainActivity : ComponentActivity() {
    /**
     * Scope sống ngoài vòng đời composition.
     *
     * Trước đây việc lưu phiên nghe dùng `rememberCoroutineScope()`, mà scope đó bị huỷ
     * đúng lúc composition bị dispose — nên lệnh lưu gần như không bao giờ chạy xong.
     */
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private lateinit var preferences: AppPreferences
    private var themeMode by mutableStateOf(AppThemeMode.DARK)
    private var language by mutableStateOf(AppLanguage.ENGLISH)
    private var hapticsEnabled by mutableStateOf(true)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        preferences = AppPreferences(this)
        themeMode = preferences.themeMode
        language = preferences.language
        hapticsEnabled = preferences.hapticsEnabled
        AppLocale.language = language

        enableEdgeToEdge()
        setContent {
            MixtapeTheme(themeMode = themeMode) {
                CompositionLocalProvider(LocalStrings provides appStrings(language)) {
                    MainAppHost(
                        appScope = appScope,
                        themeMode = themeMode,
                        language = language,
                        hapticsEnabled = hapticsEnabled,
                        onThemeChange = { selected ->
                            themeMode = selected
                            preferences.themeMode = selected
                        },
                        onLanguageChange = { selected ->
                            language = selected
                            preferences.language = selected
                            AppLocale.language = selected
                        },
                        onHapticsChange = { enabled ->
                            hapticsEnabled = enabled
                            preferences.hapticsEnabled = enabled
                        }
                    )
                }
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        appScope.cancel()
    }
}

/**
 * Nhãn của một tab trên thanh điều hướng dưới.
 *
 * Màu phải truyền **tường minh** vào `Text`. `NavigationBarItem` đặt màu chữ qua
 * `LocalContentColor`, nhưng `MixtapeTypography.labelSmall` đã ghi cứng
 * `color = textSecondary`, và màu trong `TextStyle` thắng màu ambient — nên tab
 * đang chọn chỉ sáng mỗi icon, còn chữ vẫn xám.
 *
 * Cặp màu ở đây khớp đúng `selectedTextColor` / `unselectedTextColor` trong
 * `NavigationBarItemDefaults.colors(...)` của từng tab.
 */
@Composable
private fun NavBarLabel(text: String, selected: Boolean) {
    Text(
        text = text,
        style = MixtapeTypography.labelSmall,
        color = if (selected) MixtapeTokens.AccentPrimary else MixtapeTokens.TextSecondary
    )
}

@Composable
fun MainAppHost(
    appScope: CoroutineScope,
    themeMode: AppThemeMode,
    language: AppLanguage,
    hapticsEnabled: Boolean = true,
    onThemeChange: (AppThemeMode) -> Unit,
    onLanguageChange: (AppLanguage) -> Unit,
    onHapticsChange: (Boolean) -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val strings = LocalStrings.current

    // Cùng một file SharedPreferences với Activity, nhưng đọc qua instance riêng:
    // Activity không truyền field của nó vào composition được. Đọc đúng một lần
    // lúc mở màn hình là đủ, vì danh sách gần đây chỉ đổi khi chính màn hình này ghi.
    val preferences = remember { AppPreferences(context.applicationContext) }

    val repository = remember { MusicRepository(context.applicationContext) }
    val queueManager = remember { QueueManager() }
    // Phiên YouTube: cookie đã đăng nhập được mã hoá bằng khoá trong Android Keystore.
    val credentialStore = remember { YouTubeCredentialStore(context.applicationContext) }
    var isYouTubeConnected by remember { mutableStateOf(false) }

    // Cookie Google xoay vòng khoảng mỗi giờ (__Secure-1PSIDTS/3PSIDTS); tầng mạng
    // hấp thu Set-Cookie rồi gọi lại đây để phiên lưu trên máy không bị lạc hậu.
    // Gắn ngay lúc dựng màn hình, trước cả khi nạp cookie cũ.
    LaunchedEffect(credentialStore) {
        YouTubeMusicSource.onCookieRotated = { rotated ->
            credentialStore.saveCookie(rotated)
        }
    }

    /**
     * Danh tính đọc từ YouTube cho phiên đang mở.
     *
     * Cần giữ riêng ngoài hồ sơ trong Room: hồ sơ lưu lúc đăng nhập có thể đã thiếu
     * email (bản cũ chỉ đọc tên kênh), và người dùng đã đăng nhập từ trước thì không
     * quay lại màn đăng nhập nữa. Đọc lại một lần lúc mở app sẽ lấp được chỗ trống đó
     * mà không phải bắt đăng nhập lại.
     */
    var youtubeIdentity by remember { mutableStateOf<YouTubeMusicSource.AccountIdentity?>(null) }

    /**
     * Nạp phiên YouTube đã lưu vào tầng mạng, một lần lúc mở app.
     *
     * Đọc từ Keystore là việc IO (giải mã), nên phải ra khỏi main thread. Làm trước
     * khi dựng pool gợi ý là quan trọng: nếu nạp sau, trang đầu tiên của Discover sẽ
     * được xếp hạng bằng phiên ẩn danh và người dùng thấy "app không nhớ gu mình" cho
     * tới lần làm mới thứ hai.
     */
    LaunchedEffect(Unit) {
        val cookie = withContext(Dispatchers.IO) { credentialStore.loadCookie() }
        if (cookie != null) {
            YouTubeMusicSource.setAuthCookie(cookie)
            isYouTubeConnected = true
            // Đọc lại danh tính một lần: hồ sơ cũ có thể thiếu email/ảnh, và đây là
            // chỗ duy nhất biết chắc cookie còn hiệu lực.
            youtubeIdentity = runCatching { YouTubeMusicSource.accountIdentity() }.getOrNull()
        }
    }
    // Bài YouTube lúc tìm kiếm chưa có URL phát (URL đó chỉ lấy được từ
    // /player và sống chừng 6 giờ), nên player cần resolver để lấy URL thật
    // trước khi đưa bài vào queue.
    val playerConnection = remember {
        PlayerConnection(
            context = context,
            queueManager = queueManager,
            // `appScope` chứ không `scope`: resolve URL là việc phải tiếp tục cả khi
            // Activity bị huỷ khi đang phát nền — mất scope là mất khả năng chuyển
            // bài trong nền. Các chỗ chạm player đều bọc `Dispatchers.Main` riêng.
            scope = appScope,
            trackResolver = { track -> repository.prepareForPlayback(track) },
            // Lưu lần nghe xuống đĩa để gu không mất khi tắt app. Dùng `appScope`
            // (sống ngoài vòng đời composition) chứ không `scope`: đóng app ngay sau
            // khi chuyển bài không được làm mất dòng vừa ghi.
            onPlayRecorded = { track, ratio ->
                appScope.launch {
                    runCatching {
                        repository.recordPlayEvent(
                            track = track,
                            completionRatio = ratio,
                            liked = queueManager.likedTrackIds.contains(track.id)
                        )
                    }.onFailure {
                        Log.w("OnsuTaste", "Cannot record the play event", it)
                    }
                }
            }
        )
    }

    // Xác thực thật: Credential Manager cho Google, dịch vụ ngoài cho mã 6 số.
    // Cả hai đều đọc cấu hình từ .env; thiếu cấu hình thì báo lỗi chứ không giả lập.
    // Phải truyền Activity context (LocalContext trong setContent chính là Activity),
    // vì Credential Manager cần một Activity để mở bảng chọn tài khoản hệ thống.
    val authManager = remember { GoogleAuthManager(context, repository) }
    val otpSetup = remember {
        if (AuthConfig.requireOtp) OtpServices.create() else OtpServiceSetup(null, null)
    }

    // `rememberSaveable` cho ba giá trị sống qua xoay máy / process death: xoay máy
    // giữa lúc đang ở Search mà mất cả màn hình + câu tìm là mất trắng công gõ của
    // người dùng. Các trạng thái còn lại khó saveable (Playlist, List<Track>) và có
    // đường khôi phục riêng (queue từ session, library từ Room) nên để `remember`.
    var currentScreen by rememberSaveable { mutableStateOf(AppScreen.AUTH) }
    var selectedPlaylistDetail by remember { mutableStateOf<Playlist?>(null) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    // Nguồn YouTube: tìm kiếm tự động khi gõ (không còn nút bấm tay), tách khỏi kho gợi ý.
    var youtubeResults by remember { mutableStateOf<List<Track>>(emptyList()) }
    var isSearchingYouTube by remember { mutableStateOf(false) }
    var youtubeMessage by remember { mutableStateOf<String?>(null) }
    var searchFilter by rememberSaveable { mutableStateOf(YouTubeMusicSource.SearchFilter.SONG) }
    // Phân trang: YouTube trả 20 dòng/trang. `continuation` là con trỏ tới trang kế;
    // `null` nghĩa là đã hết kết quả (hoặc chưa tìm).
    var searchContinuation by remember { mutableStateOf<String?>(null) }
    var isLoadingMoreSearch by remember { mutableStateOf(false) }
    var recentSearches by remember { mutableStateOf<List<String>>(emptyList()) }
    var isNowPlayingOpen by remember { mutableStateOf(false) }

    /**
     * Lời bài hát của bài đang phát: tải một lần cho mỗi trackId (cache Room trong
     * repository), đổi bài là nạp lại. Loading tách riêng để sheet hiện spinner.
     */
    var nowPlayingLyrics by remember { mutableStateOf<Lyrics?>(null) }
    var lyricsLoading by remember { mutableStateOf(false) }

    /**
     * Màn đăng nhập đang mở WebView vì người dùng bấm "Continue with Google".
     *
     * Khác với bấm "Connect YouTube" trong Settings: lần này đăng nhập xong phải vào
     * thẳng app (bỏ qua màn AUTH), vì người dùng đang ở bước đầu của onboarding chứ
     * không phải đang cấu hình.
     */
    var signInViaWebView by remember { mutableStateOf(false) }

    /**
     * Người dùng đang trong onboarding vì bấm "Làm lại Onboarding" từ Settings.
     *
     * Cùng một màn onboarding có hai lối vào với hai lối back khác nhau: lần đầu
     * (chưa có tài khoản) back phải về màn đăng nhập, còn "làm lại" thì người dùng
     * đã đăng nhập sẵn — back về AUTH là đổ ngược họ vào trang đăng nhập Google
     * giữa lúc cấu hình. True thì Back từ onboarding về Settings.
     */
    var isOnboardingRedo by remember { mutableStateOf(false) }

    var selectedSeedGenres by remember { mutableStateOf(setOf<String>()) }
    var localMusicList by remember { mutableStateOf<List<Track>>(emptyList()) }
    var recommendationPool by remember { mutableStateOf<List<Track>>(emptyList()) }
    var isRefreshingRecommendations by remember { mutableStateOf(false) }
    var canLoadMoreRecommendations by remember { mutableStateOf(true) }
    val audioPermission = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) Manifest.permission.READ_MEDIA_AUDIO
        else Manifest.permission.READ_EXTERNAL_STORAGE
    }
    var hasAudioPermission by remember { mutableStateOf(LocalMusicScanner.hasAudioPermission(context)) }
    var isScanningLocal by remember { mutableStateOf(false) }
    var localScanError by remember { mutableStateOf<String?>(null) }
    var catalogReady by remember { mutableStateOf(false) }
    var localRefreshPending by remember { mutableStateOf(false) }

    // Gợi ý là nội dung online: không có mạng thì màn hình phải nói rõ và để trống,
    // không được lấp bằng kho nhạc dự phòng (người dùng thấy đó là "đề xuất bừa bãi").
    var isOffline by remember { mutableStateOf(!NetworkMonitor.isOnline(context)) }

    val activeQueue by queueManager.queueState.collectAsState()
    val activeQueueIndex by queueManager.currentIndex.collectAsState()

    /**
     * Bài đang phát, lấy từ StateFlow đã collect — **không** đọc `queueManager.currentTrack`.
     *
     * `currentTrack` là getter thường: đọc nó trong composition không tạo subscription,
     * nên khi player tự chuyển bài (hết bài → bài kế) không có gì báo cho composition
     * biết. Hậu quả thấy thật trên máy ảo: sheet Now Playing của bài remix vẫn hiện lời
     * của ILLIT "Magnetic" vừa phát xong, và nút like/tải trỏ sai bài.
     */
    val playingTrack = activeQueue.getOrNull(activeQueueIndex)
    val playingTrackId = playingTrack?.id

    // Khoá theo id bài đang phát thật (StateFlow), nên hết bài tự chuyển là nạp lại lời.
    LaunchedEffect(playingTrackId) {
        nowPlayingLyrics = null
        lyricsLoading = false
        val track = playingTrack ?: return@LaunchedEffect
        if (track.source != TrackSource.YOUTUBE) return@LaunchedEffect
        lyricsLoading = true
        val result = runCatching { repository.lyricsFor(track) }.getOrNull()
        // Người dùng có thể đã đổi bài trong lúc chờ — chỉ áp dụng nếu vẫn là bài đó.
        if (queueManager.currentTrack?.id == track.id) {
            nowPlayingLyrics = result
            lyricsLoading = false
        }
    }
    val activeStyle by queueManager.activeStyle.collectAsState()
    // Vì sao từng bài có mặt trong gợi ý — hiện ở dòng phụ của danh sách Discover.
    val recommendationReasons by queueManager.reasons.collectAsState()
    val isPlaying by playerConnection.isPlaying.collectAsState()
    val currentPositionMs by playerConnection.currentPositionMs.collectAsState()
    val durationMs by playerConnection.durationMs.collectAsState()
    val playbackError by playerConnection.playbackError.collectAsState()

    val likedTracks by repository.likedTracksFlow.collectAsState(initial = emptyList())
    val likedIds = remember(likedTracks) { likedTracks.map { it.id }.toSet() }
    val playlists by repository.playlistsFlow.collectAsState(initial = emptyList())
    val currentUser by repository.userProfileFlow.collectAsState(initial = UserProfile())

    /**
     * Hồ sơ hiển thị: hồ sơ trong Room, bù bằng danh tính vừa đọc từ YouTube.
     *
     * Vì sao cần bù: bản trước lưu hồ sơ với email rỗng (nó chỉ đọc tên kênh). Người
     * dùng đã đăng nhập từ trước sẽ không quay lại màn đăng nhập để sửa, nên nếu chỉ
     * đọc Room thì thẻ tài khoản vẫn trống email vĩnh viễn. Ưu tiên dữ liệu mới nhất:
     * email/ảnh lấy từ [youtubeIdentity] khi có, còn lại giữ nguyên hồ sơ.
     */
    val displayUser = remember(currentUser, youtubeIdentity) {
        val profile = currentUser ?: UserProfile()
        if (!profile.isLoggedIn || youtubeIdentity == null) {
            profile
        } else {
            profile.copy(
                displayName = youtubeIdentity?.name?.takeIf { it.isNotBlank() } ?: profile.displayName,
                email = youtubeIdentity?.email?.takeIf { it.isNotBlank() } ?: profile.email,
                photoUrl = youtubeIdentity?.photoUrl ?: profile.photoUrl
            )
        }
    }

    // Tải nhạc: danh sách bài đã có trên máy + tiến độ các bài đang tải.
    // Bộ đếm tiến độ nằm ngoài danh sách tải vì nó thay đổi liên tục trong lúc tải.
    val downloadedTracks by repository.downloadedTracksFlow.collectAsState(initial = emptyList())
    var downloadProgress by remember { mutableStateOf<Map<String, Float>>(emptyMap()) }
    val downloadState = remember(downloadedTracks, downloadProgress) {
        DownloadUiState(
            downloadedIds = downloadedTracks.mapTo(HashSet()) { it.id },
            progress = downloadProgress
        )
    }

    // Search runs across everything the user owns, including device files.
    val searchPool = remember(localMusicList, recommendationPool) {
        (localMusicList + recommendationPool).distinctBy { it.id }
    }

    // The game picker must also offer the ONLINE songs shown in Discover, even when
    // the async catalog fetch returned nothing (offline at startup, restored queue).
    // Putting activeQueue first guarantees the exact tracks visible on that tab are
    // selectable. See GameSongPool for the de-dupe / playability rules.
    //
    // `gameTrack` is declared up here because the pool below has to contain it.
    var gameTrack by remember { mutableStateOf<Track?>(null) }

    // Bumped after every successful reload so the picker visibly reshuffles.
    var gamePoolSeed by remember { mutableStateOf(0) }

    val gameSongPool = remember(
        activeQueue, recommendationPool, downloadedTracks, likedTracks, localMusicList,
        gamePoolSeed, gameTrack?.id
    ) {
        val pool = GameSongPool.build(
            discoverQueue = activeQueue,
            onlineCatalog = recommendationPool,
            downloaded = downloadedTracks,
            liked = likedTracks,
            local = localMusicList,
            shuffleSeed = gamePoolSeed
        )
        // A song started from a playlist or the library is NOT in the Discover queue,
        // so it would be missing from the picker — the difficulty step would then show
        // a blank song and keep Start disabled. Prepend it so it is always playable.
        GameSongPool.ensureSelectable(pool, gameTrack)
    }

    var trackForPlaylistDialog by remember { mutableStateOf<Track?>(null) }
    var toastMessage by remember { mutableStateOf<String?>(null) }

    // Audition-mode state. Kept here (rather than in a ViewModel) to match the rest of
    // the app: no NavHost / ViewModel / DI, all screen state lives in MainAppHost.
    val chartRepository = remember { ChartRepository(context.applicationContext) }
    var gameDifficulty by remember { mutableStateOf(Difficulty.NORMAL) }
    var gameChart by remember { mutableStateOf<GameChart?>(null) }
    var gameResult by remember { mutableStateOf<ScoreSummary?>(null) }
    var showGameQuitDialog by remember { mutableStateOf(false) }
    // True only when the run was started from the Now Playing shortcut, so the
    // setup screen opens on the difficulty step instead of the song list.
    var gameStartAtDifficulty by remember { mutableStateOf(false) }
    // Pull-to-refresh inside the game song picker (mirrors Discover).
    var isRefreshingGameSongs by remember { mutableStateOf(false) }
    val playbackEnded by playerConnection.playbackEnded.collectAsState()

    // Top 10 for the currently chosen song + difficulty, restricted to the current
    // chart version. An empty songId simply yields no rows before the first pick.
    val gameScoresFlow = remember(gameTrack?.id, gameDifficulty) {
        chartRepository.topScores(
            songId = gameTrack?.id.orEmpty(),
            difficulty = gameDifficulty
        )
    }
    val gameTopScores by gameScoresFlow.collectAsState(initial = emptyList())

    fun startGame(track: Track) {
        // A dedicated loading screen avoids the replay race: clearing gameResult while
        // still on GAME_RESULTS would otherwise hit that branch's null fallback and
        // bounce to GAME_SETUP before the Room read finished.
        if (currentScreen == AppScreen.GAME_LOADING) return
        gameTrack = track
        gameResult = null
        gameChart = null
        showGameQuitDialog = false
        // The shortcut only needs to survive until the run starts; "Choose another
        // song" after the results must land on the song list, not the difficulty step.
        gameStartAtDifficulty = false
        currentScreen = AppScreen.GAME_LOADING
        scope.launch {
            // Generated once and persisted: every replay of this (song, difficulty)
            // reads the exact same chart back from Room.
            val chart = chartRepository.getOrCreate(track.id, track.durationMs, gameDifficulty)
            // The user may have pressed Back while Room was reading. Never yank them
            // back into a run they just cancelled.
            if (currentScreen != AppScreen.GAME_LOADING) return@launch
            gameChart = chart
            // playTracks() replaces the queue first, so the recommendation bridge
            // cannot overwrite the chosen song mid-run.
            playerConnection.playTracks(listOf(track), 0)
            currentScreen = AppScreen.GAME_PLAY
        }
    }

    fun finishGame(summary: ScoreSummary) {
        gameResult = summary
        val track = gameTrack ?: return
        val playerName = currentUser
            ?.takeIf { it.isLoggedIn }
            ?.displayName
            ?.takeIf { it.isNotBlank() }
            ?: strings.guestName
        // Snapshot the name into the score row: `users` holds only one row and is
        // overwritten on sign-in/out, so joining would retroactively rename history.
        appScope.launch {
            chartRepository.saveScore(
                GameScoreEntity(
                    songId = track.id,
                    difficulty = gameDifficulty.name,
                    chartVersion = ChartGenerator.CHART_VERSION,
                    score = summary.score,
                    accuracy = summary.accuracy,
                    maxCombo = summary.maxCombo,
                    playerName = playerName
                )
            )
        }
        playerConnection.pause()
        currentScreen = AppScreen.GAME_RESULTS
    }

    fun quitGame() {
        showGameQuitDialog = false
        playerConnection.pause()
        gameChart = null
        currentScreen = AppScreen.GAME_SETUP
    }

    LaunchedEffect(likedIds) {
        queueManager.syncLikedTracks(likedIds)
    }

    LaunchedEffect(playbackError) {
        playbackError?.let {
            toastMessage = it
            // Nhạc ngưng vì mất mạng: đưa màn hình về đúng trạng thái offline thay vì
            // để danh sách gợi ý cũ nằm đó như thể vẫn dùng được.
            if (!NetworkMonitor.isOnline(context)) isOffline = true
        }
    }

    fun toggleLikeTrack(track: Track) {
        val isLiked = likedIds.contains(track.id)
        scope.launch {
            if (isLiked) {
                repository.removeLikedTrack(track.id)
                queueManager.recordLike(track.id, false)
            } else {
                repository.saveLikedTrack(track)
                queueManager.recordLike(track.id, true)
            }
        }
    }

    /**
     * Tìm bài trên YouTube — tự động, không cần nút bấm.
     *
     * Trước đây phải bấm "Tìm trên YouTube" sau khi gõ, vì mỗi lần gõ đều tốn một
     * request và không ai muốn gõ "s" rồi "sơ" rồi "sơn" đều là một lần tìm. Cách
     * đúng là debounce: đợi người dùng dừng gõ 400 ms rồi mới tìm **một lần**.
     *
     * `searchQuery` là khoá của effect nên lần gõ sau tự huỷ lần tìm đang bay —
     * không có chuyện kết quả của "sơn" đè lên kết quả của "sơn tùng".
     */
    LaunchedEffect(searchQuery, searchFilter) {
        val query = searchQuery.trim()
        if (query.isBlank()) {
            youtubeResults = emptyList()
            youtubeMessage = null
            isSearchingYouTube = false
            searchContinuation = null
            isLoadingMoreSearch = false
            return@LaunchedEffect
        }
        isSearchingYouTube = true
        youtubeMessage = null
        // Đổi từ khoá hoặc đổi chip lọc là một lần tìm mới: con trỏ trang cũ không
        // còn dùng được cho tập kết quả khác.
        searchContinuation = null
        delay(SEARCH_DEBOUNCE_MS)
        val page = try {
            repository.searchYouTubePage(query, searchFilter)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            Log.w("MainActivity", "YouTube search failed", error)
            null
        }
        isSearchingYouTube = false
        if (page == null) {
            youtubeResults = emptyList()
            searchContinuation = null
            youtubeMessage = strings.searchYouTubeFailed
        } else {
            // Lọc trùng ngay tại đây: trang đầu của YouTube có thể trả MỘT videoId ở
            // cả card "Top result" lẫn shelf Songs (gõ đúng tên bài là gặp), mà
            // LazyColumn dùng id làm key — trùng key là crash ngay tại màn search.
            youtubeResults = page.tracks.distinctBy { it.id }
            searchContinuation = page.continuation
            // Tìm THÀNH CÔNG nhưng không có kết quả là chuyện thường (gõ sai chính
            // tả), không phải lỗi mạng — báo đúng nghĩa, không dọa người dùng.
            youtubeMessage = if (page.tracks.isEmpty()) strings.searchYouTubeEmpty else null
        }
    }

    /**
     * Nạp thêm một trang kết quả tìm kiếm.
     *
     * Bảo vệ bằng ba điều kiện: đang không tải (tránh hai request cho cùng một
     * trang), còn token (YouTube đã báo hết), và câu tìm không rỗng.
     */
    fun loadMoreSearchResults() {
        val token = searchContinuation ?: return
        if (isLoadingMoreSearch || isSearchingYouTube) return
        val query = searchQuery.trim()
        if (query.isBlank()) return
        // Chốt cả bộ lọc: load-more là launch độc lập, đổi chip Songs/Videos KHÔNG
        // huỷ nó. Không chốt thì trang cũ của Songs về sau trang đầu của Videos —
        // bài Songs lẫn vào kết quả Videos và continuation bị ghi đè bằng token của
        // lọc cũ, kéo trang sau ra toàn kết quả sai lọc.
        val filter = searchFilter

        isLoadingMoreSearch = true
        scope.launch {
            val page = try {
                repository.searchYouTubePage(query, filter, continuation = token)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                Log.w("MainActivity", "YouTube search page failed", error)
                null
            }
            isLoadingMoreSearch = false
            // Không nối trang nếu người dùng đã đổi câu tìm HOẶC chip lọc trong lúc
            // chờ: kết quả của tổ hợp cũ sẽ nằm lẫn trong danh sách của tổ hợp mới.
            if (searchQuery.trim() != query || searchFilter != filter) return@launch
            val existing = youtubeResults.mapTo(HashSet()) { it.id }
            val fresh = page?.tracks.orEmpty().filter { it.id !in existing }
            if (fresh.isNotEmpty()) {
                // Lọc trùng theo id: các trang của YouTube có thể lặp lại một bài,
                // và LazyColumn dùng id làm key nên trùng key sẽ crash.
                youtubeResults = youtubeResults + fresh
            }
            // Trang không mang về bài mới thì **dừng hẳn**, không chỉ giữ token cũ.
            //
            // Đây là chỗ từng gây ANR: khi trang chỉ trả về bài đã có, danh sách không
            // dài thêm nên điều kiện "đã gần cuối" vẫn đúng; cờ `isLoadingMore` vừa hạ
            // xuống là effect trong màn hình gọi lại ngay — thành vòng request vô hạn,
            // mỗi vòng thêm một lần dựng lại danh sách và cuối cùng treo main thread.
            searchContinuation = if (fresh.isEmpty()) null else page?.continuation
        }
    }

    /** Ghi nhận cụm từ người dùng thực sự chọn, để lần sau bấm lại được. */
    fun rememberSearch(query: String) {
        val trimmed = query.trim()
        if (trimmed.length < 2) return
        preferences.rememberSearch(trimmed)
        recentSearches = preferences.recentSearches
    }

    /**
     * Mã của lần tải đang chạy cho mỗi bài.
     *
     * **Vì sao cần:** callback tiến độ chạy trên luồng IO và đẩy cập nhật về main
     * bằng `scope.launch`, nên lần báo cuối (`onProgress(1f)`) thường **xếp sau**
     * dòng dọn `downloadProgress`. Không có mã này, cập nhật đó chạy lại sau khi đã
     * dọn và **thêm lại** khoá vào map: vòng tiến độ quay mãi ở 100%, nút tải bị khoá
     * vì `isDownloading` vẫn đúng, và người dùng không xoá hay tải lại được — đúng
     * hiện tượng "tải xong mà icon vẫn quay".
     *
     * So sánh theo **danh tính** (`===`) chứ không theo id: lần tải thứ hai cho cùng
     * một bài phải có mã khác, để callback sót lại của lần một không ghi đè lần hai.
     */
    val downloadTokens = remember { mutableMapOf<String, Any>() }

    /**
     * Nút tải xuống là công tắc hai chiều: chưa có thì tải về, đã có thì xoá bản tải.
     *
     * Tệp được đưa vào thư mục `Music/Onsu` của máy (MediaStore), nên người dùng thấy
     * bài trong ứng dụng quản lý tệp và nghe được bằng app nhạc khác, không chỉ trong
     * app này.
     */
    fun toggleDownload(track: Track) {
        if (track.source == TrackSource.LOCAL) return
        if (downloadState.isDownloading(track.id)) return

        if (downloadState.isDownloaded(track.id)) {
            scope.launch {
                val deleted = repository.deleteDownload(track.id)
                toastMessage = if (deleted) {
                    strings.deletedDownload.format(track.title)
                } else {
                    strings.deleteDownloadFailed.format(track.title)
                }
            }
            return
        }

        val token = Any()
        downloadTokens[track.id] = token
        downloadProgress = downloadProgress + (track.id to 0f)
        scope.launch {
            val outcome = repository.downloadTrack(track) { value ->
                // Callback chạy trên luồng IO; đẩy cập nhật tiến độ về main thread.
                // Bỏ qua nếu đây là báo cáo của một lần tải đã kết thúc (hoặc bị thay
                // bằng lần tải mới) — xem ghi chú ở [downloadTokens].
                scope.launch {
                    if (downloadTokens[track.id] === token) {
                        downloadProgress = downloadProgress + (track.id to value)
                    }
                }
            }
            // Dọn theo đúng thứ tự: bỏ mã trước, rồi mới xoá tiến độ. Làm ngược lại
            // thì một báo cáo đang xếp hàng vẫn thấy mã còn hiệu lực và ghi lại khoá.
            downloadTokens.remove(track.id)
            downloadProgress = downloadProgress - track.id
            toastMessage = when (outcome) {
                is DownloadOutcome.Success -> {
                    // Định dạng riêng phần số: tên bài có thể chứa '%' và làm hỏng format.
                    val sizeMb = "%.1f".format(outcome.fileSizeBytes.toDouble() / (1024 * 1024))
                    strings.savedDownload.format(track.title, sizeMb)
                }
                is DownloadOutcome.Failure -> outcome.message
            }
        }
    }

    fun proceedAfterAuth() {
        // Đánh dấu đã qua màn đăng nhập để lần mở sau không hỏi lại. Đặt ở đây (chứ
        // không phải lúc lưu hồ sơ) vì chế độ khách đi qua đúng hàm này mà không ghi
        // hồ sơ nào.
        preferences.hasEnteredApp = true
        if (selectedSeedGenres.isNotEmpty()) {
            currentScreen = AppScreen.MAIN
        } else {
            currentScreen = AppScreen.ONBOARDING_SEEDS
        }
    }

    /**
     * Xoá mọi trạng thái gắn với tài khoản đang dùng, cả trong bộ nhớ.
     *
     * Dữ liệu thư viện đã tách theo `ownerId` ở repository, nhưng bộ chấm điểm vẫn giữ
     * like/skip/lịch sử nghe trong RAM — không xoá thì tài khoản mới vẫn bị chấm điểm
     * theo hành vi của người trước dù DB đã đúng.
     */
    fun resetAccountSessionState() {
        // `clearQueue()` giờ xoá luôn gu đã học + seed + pool ứng viên (RAM của
        // QueueManager), còn pool online đã cache ở repository là một slot riêng —
        // cũng phải vứt: đó là ảnh chụp catalog theo gu của người CŨ, giữ lại là
        // chủ mới nhận đúng gợi ý của chủ cũ ngay lần mở đầu.
        repository.invalidateRemotePool()
        queueManager.likedTrackIds.clear()
        queueManager.clearQueue()
        playerConnection.stopAndClear()
        selectedPlaylistDetail = null
        isNowPlayingOpen = false
    }

    /**
     * Chuyển sang tài khoản vừa đăng nhập: dựng lại hàng đợi theo gu của người đó.
     *
     * Tài khoản chưa có gu nhạc thì đưa thẳng vào onboarding — không kế thừa gu của
     * người đăng nhập trước.
     */
    fun applyAccountChange() {
        // Vào app bằng tài khoản khác (hoặc Khách): cũng là "đã qua màn đăng nhập".
        preferences.hasEnteredApp = true
        resetAccountSessionState()
        scope.launch {
            val seeds = repository.getTasteSeeds()
            selectedSeedGenres = seeds.second
            // Pool phải được dựng bằng gu của tài khoản này, nên nạp gu vào bộ nhớ
            // repository trước khi lấy pool.
            repository.primeSeedGenres()

            val pool = queueManager.candidatePool.ifEmpty { repository.loadRecommendationPool() }
            queueManager.updateCandidatePool(pool)

            if (seeds.second.isEmpty()) {
                currentScreen = AppScreen.ONBOARDING_SEEDS
                return@launch
            }

            queueManager.initialize(pool, emptySet(), seeds.second)
            val newQueue = queueManager.queueState.value
            if (newQueue.isNotEmpty()) {
                playerConnection.setQueue(newQueue, 0, 0L, autoPlay = false)
            }
            canLoadMoreRecommendations = true
            currentScreen = AppScreen.MAIN
        }
    }

    // Trước đây chỗ này là một LaunchedEffect theo dõi seed. Nó khiến onboarding tự
    // nhảy vào màn nghe nhạc ngay khi người dùng chọn ô seed đầu tiên — vì điều kiện
    // "đã đăng nhập + có seed" đúng ngay giữa lúc đang chọn, còn queue thì chưa hề
    // được dựng nên màn hình trắng/đen. Việc vào thẳng MAIN giờ chỉ xảy ra một lần,
    // trong lúc khôi phục phiên cũ (xem khối LaunchedEffect bên dưới).

    val playlistTracks by remember(selectedPlaylistDetail) {
        if (selectedPlaylistDetail != null) repository.getTracksForPlaylist(selectedPlaylistDetail!!.id)
        else kotlinx.coroutines.flow.flowOf(emptyList())
    }.collectAsState(initial = emptyList())

    fun refreshLocalAudio() {
        // A permission result can arrive while the old session is still restoring.
        // Defer it so startup cannot overwrite a newly refreshed candidate pool.
        if (!catalogReady) {
            localRefreshPending = true
            return
        }
        if (isScanningLocal) {
            localRefreshPending = true
            return
        }
        isScanningLocal = true
        localScanError = null
        scope.launch {
            try {
                // Scanning the device only refreshes the local library screen. Device
                // audio is never part of the recommendation pool, so this must not
                // rebuild the queue the user is listening to.
                val localTracks = repository.loadLocalTracks(forceRefresh = true)
                hasAudioPermission = LocalMusicScanner.hasAudioPermission(context)
                localMusicList = localTracks
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                Log.e("OnsuLocalMusic", "Cannot refresh local library", error)
                localScanError = strings.localScanError
            } finally {
                isScanningLocal = false
                if (localRefreshPending && coroutineContext[kotlinx.coroutines.Job]?.isActive == true) {
                    localRefreshPending = false
                    refreshLocalAudio()
                }
            }
        }
    }

    /**
     * Pull-to-refresh on the main screen: resample the online catalog into a fresh
     * 20-track page. The song currently playing is kept first so audio is not
     * interrupted by the reload.
     *
     * Không có mạng thì không gọi mạng luôn: chuyển sang trạng thái offline để màn
     * hình trống kèm thông báo, đúng như khi mở app lúc đang offline.
     */
    fun reloadRecommendations() {
        if (isRefreshingRecommendations) return
        if (!NetworkMonitor.isOnline(context)) {
            isOffline = true
            return
        }
        isRefreshingRecommendations = true
        scope.launch {
            try {
                // Keep the indicator on screen long enough to read as a real action.
                kotlinx.coroutines.delay(350)
                if (queueManager.candidatePool.isEmpty()) {
                    val pool = repository.loadRecommendationPool()
                    recommendationPool = pool
                    queueManager.updateCandidatePool(pool)
                }
                if (queueManager.candidatePool.isEmpty()) {
                    // Không lấy được bài nào: coi như đang offline, không dựng gợi ý rác.
                    isOffline = true
                    return@launch
                }

                // Mở app lúc offline rồi mới có mạng: hàng đợi chưa từng được dựng, nên
                // phải khởi tạo theo gu đã chọn thay vì chỉ làm mới danh sách rỗng.
                if (queueManager.queueState.value.isEmpty() && selectedSeedGenres.isNotEmpty()) {
                    queueManager.initialize(
                        pool = queueManager.candidatePool,
                        artists = emptySet(),
                        genres = selectedSeedGenres
                    )
                    val rebuilt = queueManager.queueState.value
                    if (rebuilt.isNotEmpty()) {
                        playerConnection.setQueue(rebuilt, 0, 0L, autoPlay = false)
                    }
                    canLoadMoreRecommendations = rebuilt.isNotEmpty()
                    isOffline = false
                    return@launch
                }

                isOffline = false
                val refreshed = queueManager.refreshRecommendations()
                canLoadMoreRecommendations = refreshed.isNotEmpty()
            } catch (error: CancellationException) {
                throw error
            } finally {
                isRefreshingRecommendations = false
            }
        }
    }

    /**
     * Lưu cookie vừa lấy được từ WebView và bật phiên tài khoản.
     *
     * Cookie chỉ được lưu khi thật sự có `SAPISID`/`SID`: một chuỗi cookie ẩn danh
     * không làm gợi ý tốt hơn mà lại khiến người dùng tưởng đã đăng nhập.
     *
     * Đăng nhập bằng cookie là **một** tài khoản Google, nên hồ sơ trong Room cũng
     * được cập nhật theo — nếu không, màn Cài đặt vẫn hiện "Khách" dù đã có phiên
     * YouTube, và hai chỗ trong app nói hai chuyện khác nhau.
     *
     * **Thứ tự có chủ ý:** đọc danh tính và lưu hồ sơ xong mới đổi màn hình. Bản
     * trước gọi `proceedAfterAuth()` ngay, trong khi hồ sơ còn đang được ghi ở một
     * coroutine khác — nếu tiến trình bị dừng đúng lúc đó, lần mở app kế tiếp thấy
     * "chưa đăng nhập" dù cookie đã có, và người dùng bị đưa về màn đăng nhập lần nữa.
     */
    fun connectYouTube(cookie: String) {
        val signingIn = signInViaWebView
        when {
            cookie.isBlank() -> {
                toastMessage = strings.youtubeSignInNoCookie
                return
            }
            !credentialStore.saveCookie(cookie) -> {
                toastMessage = strings.youtubeSignInFailed
                return
            }
        }

        YouTubeMusicSource.setAuthCookie(cookie)
        isYouTubeConnected = true
        toastMessage = strings.youtubeSignInSuccess

        scope.launch {
            // Danh tính đọc từ YouTube chứ không hỏi người dùng: đây là tài khoản
            // Google thật đang mở trong WebView. `accountIdentity` trả cả tên, email
            // và ảnh — thiếu email thì hai tài khoản cùng tên không phân biệt được.
            val identity = runCatching { YouTubeMusicSource.accountIdentity() }.getOrNull()
            youtubeIdentity = identity
            identity?.name?.takeIf { it.isNotBlank() }?.let { credentialStore.displayName = it }

            // Luôn ghi hồ sơ, không chỉ khi đăng nhập từ màn AUTH. Kết nối YouTube từ
            // Settings cũng là "đã có tài khoản": không ghi thì thẻ tài khoản vẫn hiện
            // "Khách" trong khi dòng dưới nói "Đã đăng nhập YouTube" — hai câu trái
            // nhau trên cùng một thẻ, và người dùng không thấy tên/email của chính mình
            // dù vừa đăng nhập xong.
            //
            // Không đọc được danh tính (YouTube đổi bố cục) thì vẫn phải có một tên
            // trung tính — không được lấy nhãn của nút bấm ("Use guest mode") làm tên.
            val display = identity?.name?.takeIf { it.isNotBlank() }
                ?: strings.signedInAccount

            // Định danh chủ sở hữu phải **bền vững**, không lấy theo tên hiển thị:
            // hai tài khoản khác nhau có thể trùng tên kênh (thư viện của họ bị trộn
            // lẫn vào nhau), và kênh đổi tên là thư viện cũ "mất tích" âm thầm. Email
            // là định danh ổn định nhất mà `accountIdentity` cung cấp; không có email
            // mới lùi theo tên kênh.
            val identityOwnerId = identity?.email?.takeIf(String::isNotBlank)
                ?.let { "google_" + it.lowercase().trim() }
                ?: identity?.name?.takeIf(String::isNotBlank)
                    ?.let { "google_" + it.lowercase().replace(" ", "_") }

            // Giữ nguyên chủ sở hữu khi đang là khách kết nối từ Settings: đổi id sẽ
            // đổi luôn `ownerId` của thư viện, và người dùng mất sạch bài thích /
            // playlist ngay trước mắt sau khi bấm "đăng nhập" — trong khi họ chỉ muốn
            // gợi ý tốt hơn. Cũng giữ nguyên khi KHÔNG đọc được danh tính: đoán một
            // id từ chuỗi dự phòng là cách trộn dữ liệu của những người không liên quan.
            val previousOwnerId = repository.currentOwnerIdForProfile()
            val ownerId = when {
                !signingIn || identityOwnerId == null -> previousOwnerId
                else -> identityOwnerId
            }

            authManager.saveProfile(
                UserProfile(
                    id = ownerId,
                    email = identity?.email.orEmpty(),
                    displayName = display,
                    photoUrl = identity?.photoUrl,
                    isLoggedIn = true,
                    isGuest = false
                )
            )

            // Đăng nhập từ màn AUTH mà owner thật sự đổi (guest → tài khoản) thì phải
            // dọn sạch trạng thái RAM + hàng đợi của chủ cũ TRƯỚC khi nạp dữ liệu của
            // chủ mới: like trong RAM, gu đã học, queue đang phát, pool online đã
            // cache. Hai đường đăng nhập còn lại đều đi qua
            // `resetAccountSessionState()` — bỏ bước này là guest vừa đăng nhập kế
            // thừa nguyên trạng thái của guest.
            if (signingIn && identityOwnerId != null && previousOwnerId != ownerId) {
                resetAccountSessionState()
                // `selectedSeedGenres` vẫn là gu của chủ cũ sau reset. Nạp lại seed
                // của chủ mới ngay: chủ mới chưa chọn gu thì proceedAfterAuth phải
                // đưa vào onboarding (seed rỗng), không phải dựng queue bằng gu cũ.
                val seeds = repository.getTasteSeeds()
                selectedSeedGenres = seeds.second
                repository.primeSeedGenres()
            }

            // Nạp lịch sử của tài khoản vừa kết nối rồi mới làm mới gợi ý: làm mới
            // trước sẽ dựng pool bằng gu cũ, và người dùng vừa đăng nhập xong lại
            // thấy đúng những gì mình đã thấy trước đó.
            runCatching {
                queueManager.seedFromAccountHistory(repository.loadAccountHistory())
            }.onFailure {
                Log.w("OnsuTaste", "Cannot seed from the account history", it)
            }
            reloadRecommendations()

            // Bấm từ màn AUTH thì phải đi tiếp vào app (hoặc onboarding), không quay
            // về Settings — người dùng chưa từng ở đó. Đổi màn ở đây, sau khi hồ sơ
            // đã nằm trong Room, để lần khôi phục sau đọc được đúng trạng thái.
            if (signingIn) {
                signInViaWebView = false
                proceedAfterAuth()
            }
        }

        // Kết nối từ Settings thì phải quay lại Settings ngay: người dùng mở màn này
        // từ một nút bấm, không phải từ luồng onboarding. Việc đọc danh tính chạy tiếp
        // ở trên và tự cập nhật thẻ tài khoản khi xong.
        if (!signingIn) currentScreen = AppScreen.SETTINGS
    }

    /**
     * Ngắt kết nối: xoá cookie trên máy và quay lại phiên ẩn danh.
     *
     * @param notify false khi việc này là **hệ quả** của một thao tác khác (đăng xuất,
     *   vào chế độ khách). Bật thông báo ở đó sẽ hiện "Đã ngắt kết nối YouTube" ngay
     *   sau "Đã đăng xuất" — hai câu cho một việc, và câu thứ hai nghe như lỗi.
     */
    fun disconnectYouTube(notify: Boolean = true) {
        // Thứ tự bắt buộc: gỡ cookie khỏi tầng mạng TRƯỚC khi xoá kho lưu. Cơ chế
        // hấp-thu-cookie-xoay-vòng chốt bằng so sánh với `authCookie` lúc gửi request
        // — nếu vẫn thấy cookie cũ thì response đang bay về sau lệnh đăng xuất được
        // phép ghi lại, và `saveCookie` HỒI SINH đúng cookie vừa bị xoá (lần mở app
        // sau lại báo "đã kết nối YouTube" với tài khoản vừa đăng xuất).
        YouTubeMusicSource.setAuthCookie(null)
        credentialStore.clear()
        // Xoá luôn phiên Google của WebView: kho cookie đó được giữ lại có chủ đích để
        // lần đăng nhập sau chỉ là một chạm, nhưng nếu ngắt kết nối mà vẫn giữ thì mở
        // lại màn đăng nhập sẽ tự đăng nhập lại đúng tài khoản vừa ngắt.
        clearWebViewAccountSession()
        isYouTubeConnected = false
        youtubeIdentity = null
        reloadRecommendations()
        if (notify) toastMessage = strings.youtubeSignOutAction
    }

    /**
     * Pull-to-refresh inside the game song picker. Same gesture as Discover, but
     * deliberately narrower: it only refetches the online catalog and republishes it
     * as the candidate pool. It never calls `refreshRecommendations()`, so the queue
     * the user is currently listening to is not reshuffled underneath them.
     */
    fun refreshGameSongs() {
        if (isRefreshingGameSongs) return
        if (!NetworkMonitor.isOnline(context)) {
            isOffline = true
            return
        }
        isRefreshingGameSongs = true
        scope.launch {
            try {
                // Same minimum spinner time as Discover, so the gesture reads as work.
                kotlinx.coroutines.delay(350)
                val pool = repository.loadRecommendationPool(forceRefresh = true)
                if (pool.isEmpty()) {
                    isOffline = true
                    return@launch
                }
                isOffline = false
                recommendationPool = pool
                queueManager.updateCandidatePool(pool)
                // The remote "trending" chart can legitimately return the same
                // tracks twice, and the Discover queue at the head of the pool never
                // changes. Bumping the seed reshuffles the online half so the list
                // visibly differs after every pull.
                gamePoolSeed++
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                Log.e("OnsuGameCatalog", "Cannot refresh online songs for the game", error)
            } finally {
                isRefreshingGameSongs = false
            }
        }
    }

    // Có mạng trở lại thì tự nạp gợi ý, để người dùng không phải kéo làm mới lần nữa.
    DisposableEffect(Unit) {
        val callback = NetworkMonitor.observe(
            context,
            onAvailable = {
                // Callback chạy trên luồng của hệ thống; scope của composition là main.
                scope.launch { if (isOffline) reloadRecommendations() }
            }
        )
        onDispose { callback?.let { NetworkMonitor.stopObserving(context, it) } }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        hasAudioPermission = LocalMusicScanner.hasAudioPermission(context)
        refreshLocalAudio()
    }

    LaunchedEffect(currentScreen) {
        if (currentScreen == AppScreen.LOCAL_MUSIC) refreshLocalAudio()
    }

    // Opening the game picker is an explicit request for playable songs. If startup
    // was offline (or the remote catalog failed) the catalog may still be empty even
    // though the network is back, which used to leave only device audio in the list.
    // Retry once here; the Discover queue is always merged in by GameSongPool.
    LaunchedEffect(currentScreen, isOffline) {
        if (currentScreen != AppScreen.GAME_SETUP || isOffline) return@LaunchedEffect
        if (GameSongPool.hasOnline(gameSongPool)) return@LaunchedEffect
        if (!NetworkMonitor.isOnline(context)) return@LaunchedEffect
        val pool = try {
            repository.loadRecommendationPool(forceRefresh = true)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            Log.e("OnsuGameCatalog", "Cannot load online songs for the game", error)
            emptyList()
        }
        if (pool.isNotEmpty()) {
            recommendationPool = pool
            queueManager.updateCandidatePool(pool)
        }
    }

    LaunchedEffect(Unit) {
        val permissionsToRequest = mutableListOf<String>()
        if (!hasAudioPermission) permissionsToRequest.add(audioPermission)
        // Android 9 trở xuống không có scoped storage: muốn ghi bài đã tải vào thư mục
        // Music của máy thì phải có quyền ghi bộ nhớ.
        if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.P &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED
        ) {
            permissionsToRequest.add(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            permissionsToRequest.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        if (permissionsToRequest.isNotEmpty()) permissionLauncher.launch(permissionsToRequest.toTypedArray())

        // 1. Connect to Media3 Service
        playerConnection.connectAsync {
            scope.launch {
                // 2. Restore seeds, pool, likes and last session
                // Nạp bảng tra cứu tệp đã tải trước khi dựng queue, để bài tải sẵn được
                // phát từ đĩa ngay từ lần mở app đầu tiên (kể cả khi đang không có mạng).
                try {
                    repository.refreshDownloadRegistry()
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    Log.e("OnsuDownloads", "Cannot index downloaded tracks", error)
                }

                val seeds = repository.getTasteSeeds()
                selectedSeedGenres = seeds.second
                // Danh sách "tìm gần đây" đọc từ đĩa ngay khi mở app, để màn hình
                // search có nội dung thay vì trống trơn ở lần mở đầu tiên.
                recentSearches = preferences.recentSearches
                // Pool lấy từ YouTube được seed theo đúng thể loại đã chọn, nên phải
                // nạp gu vào bộ nhớ repository trước lần gọi pool đầu tiên.
                repository.primeSeedGenres()

                // Khôi phục gu đã học từ các phiên trước, TRƯỚC khi dựng hàng đợi:
                // nếu dựng trước thì 20 bài đầu tiên của mỗi lần mở app lại là gợi ý
                // của người mới, và cảm giác "app nhớ gu mình" biến mất.
                runCatching {
                    val history = repository.restorePlayHistory()
                    queueManager.restoreHistory(
                        history.map {
                            QueueManager.HistoryEntry(
                                trackId = it.trackId,
                                artistKey = it.artistKey,
                                artistName = it.artistName,
                                genreKey = it.genreKey,
                                completionRatio = it.completionRatio,
                                liked = it.liked,
                                playedAtMs = it.playedAtMs
                            )
                        }
                    )
                    // Dọn log quá cũ nhân lúc khởi động, không phải lúc đang phát.
                    repository.prunePlayHistory()
                }.onFailure {
                    Log.w("OnsuTaste", "Cannot restore the listening history", it)
                }

                // Offline ngay từ đầu: bỏ hẳn bước lấy catalog. Gọi mạng lúc này chỉ
                // trả về rỗng, và UI hiện thông báo offline thay vì gợi ý rác.
                val online = NetworkMonitor.isOnline(context)
                if (!online) isOffline = true

                // Lịch sử nghe của tài khoản YouTube — tín hiệu gu **có từ trước khi
                // cài app**. Nạp SAU `restoreHistory` để bằng chứng thu trên máy giữ ưu
                // thế (xem `AffinityModel.seedFromHistory`), và TRƯỚC khi dựng pool để
                // 20 bài đầu tiên đã được xếp theo gu thật. Chỉ chạy khi đã kết nối.
                if (online && isYouTubeConnected) {
                    runCatching {
                        val accountHistory = repository.loadAccountHistory()
                        queueManager.seedFromAccountHistory(accountHistory)
                    }.onFailure {
                        Log.w("OnsuTaste", "Cannot seed from the account history", it)
                    }
                }

                val pool = if (!online) {
                    emptyList()
                } else {
                    try {
                        repository.loadRecommendationPool()
                    } catch (error: CancellationException) {
                        throw error
                    } catch (error: Exception) {
                        // loadRecommendationPool trả rỗng khi mạng hỏng, nên tới đây chỉ
                        // khi có lỗi lập trình — đừng báo nhầm thành lỗi thư viện máy.
                        Log.e("OnsuRecommendations", "Cannot load the online catalog", error)
                        emptyList()
                    }
                }
                recommendationPool = pool
                hasAudioPermission = LocalMusicScanner.hasAudioPermission(context)
                localMusicList = try {
                    repository.loadLocalTracks()
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    Log.e("OnsuLocalMusic", "Cannot scan device audio", error)
                    emptyList()
                }
                queueManager.updateCandidatePool(pool)
                canLoadMoreRecommendations = pool.isNotEmpty()

                val storedLikes = repository.likedTracksFlow.first().map { it.id }.toSet()
                val restoredSession = repository.restorePlaybackSession()

                // Local files are still resolvable here so a queue the service is
                // already playing keeps working after the Activity is recreated.
                val adoptedServiceQueue = playerConnection.adoptExistingQueue(pool + localMusicList)
                if (!adoptedServiceQueue && pool.isNotEmpty() && seeds.second.isNotEmpty()) {
                    // Nạp like trước khi dựng queue để điểm số lần đầu đã tính tới chúng.
                    queueManager.likedTrackIds.clear()
                    queueManager.likedTrackIds.addAll(storedLikes)

                    queueManager.initialize(
                        pool = pool,
                        artists = emptySet(),
                        genres = seeds.second,
                        style = restoredSession?.playlistMode ?: TasteLevel.BALANCED,
                        restoredTrackId = restoredSession?.trackId
                    )

                    // 3. Đưa queue lên player (không tự phát) và khôi phục đúng vị trí đã nghe dở.
                    val restoredQueue = queueManager.queueState.value
                    if (restoredQueue.isNotEmpty()) {
                        playerConnection.setQueue(
                            tracks = restoredQueue,
                            startIndex = queueManager.currentIndex.value,
                            initialPositionMs = if (queueManager.currentTrack?.id == restoredSession?.trackId)
                                restoredSession?.positionMs ?: 0L else 0L,
                            autoPlay = false
                        )
                    }
                }

                // 4. Gắn cầu nối queue → player sau khi queue ban đầu đã dựng xong.
                playerConnection.attachQueue()

                // 5. Chỉ ở lần khôi phục này mới được phép bỏ qua màn hình đăng nhập.
                //
                // Điều kiện là **đã đi qua màn đăng nhập** chứ không phải "đã đăng nhập
                // Google": chế độ khách không để lại hồ sơ nào trong Room, nên bản
                // trước đẩy người dùng khách về màn đăng nhập mỗi lần mở app và bắt họ
                // chọn lại thể loại — dù gu nhạc vẫn còn nguyên trong DB.
                if (preferences.hasEnteredApp && currentScreen == AppScreen.AUTH) {
                    currentScreen = if (seeds.second.isNotEmpty()) {
                        AppScreen.MAIN
                    } else {
                        AppScreen.ONBOARDING_SEEDS
                    }
                }
                catalogReady = true
                if (localRefreshPending) {
                    localRefreshPending = false
                    refreshLocalAudio()
                }
            }
        }
    }

    val lifecycleOwner = LocalLifecycleOwner.current

    // Chụp lại phiên nghe hiện tại. Phải đọc state trên main thread rồi mới launch,
    // vì queue và player đều chỉ được đọc an toàn từ main thread.
    fun persistSession() {
        val track = queueManager.currentTrack ?: return
        val snapshot = PlaybackSession(
            trackId = track.id,
            title = track.title,
            artist = track.artist,
            album = track.album,
            artworkUrl = track.artworkUrl,
            streamUrl = track.audioUrl,
            source = track.source,
            sourceId = track.sourceId,
            durationMs = track.durationMs,
            genre = track.genre,
            positionMs = playerConnection.currentPositionMs.value,
            playlistMode = queueManager.activeStyle.value
        )
        appScope.launch { repository.savePlaybackSession(snapshot) }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            // Lưu khi app bị đẩy xuống nền — đây mới là thời điểm chắc chắn còn cơ hội ghi DB.
            if (event == Lifecycle.Event.ON_STOP) persistSession()
            if (event == Lifecycle.Event.ON_RESUME) {
                // Quay lại app sau khi mất mạng: màn gợi ý phải hiện thông báo offline
                // ngay, giống như khi thoát ra vào lại.
                if (!NetworkMonitor.isOnline(context)) isOffline = true
                val granted = LocalMusicScanner.hasAudioPermission(context)
                if (granted != hasAudioPermission || currentScreen == AppScreen.LOCAL_MUSIC) {
                    hasAudioPermission = granted
                    refreshLocalAudio()
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)

        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            persistSession()
            playerConnection.release()
        }
    }

    BackHandler(enabled = currentScreen != AppScreen.MAIN && currentScreen != AppScreen.AUTH) {
        when (currentScreen) {
            AppScreen.ONBOARDING_SEEDS -> currentScreen = if (isOnboardingRedo) {
                AppScreen.SETTINGS
            } else {
                AppScreen.AUTH
            }
            AppScreen.ONBOARDING_FOLDER -> currentScreen = AppScreen.ONBOARDING_SEEDS
            AppScreen.PLAYLIST_DETAIL -> currentScreen = AppScreen.LIBRARY
            // Thư viện là tab cấp 1, nên Back từ đây về Discover — không phải về
            // Settings như khi nó còn là một mục lồng trong Settings.
            AppScreen.LIBRARY -> currentScreen = AppScreen.MAIN
            AppScreen.SEARCH -> currentScreen = AppScreen.MAIN
            AppScreen.LOCAL_MUSIC -> currentScreen = AppScreen.SETTINGS
            AppScreen.PROFILE -> currentScreen = AppScreen.SETTINGS
            AppScreen.YOUTUBE_LOGIN -> currentScreen = AppScreen.SETTINGS
            AppScreen.GAME_SETUP -> currentScreen = AppScreen.MAIN
            AppScreen.GAME_LOADING -> currentScreen = AppScreen.GAME_SETUP
            AppScreen.GAME_RESULTS -> currentScreen = AppScreen.GAME_SETUP
            AppScreen.GAME_PLAY -> showGameQuitDialog = true
            else -> currentScreen = AppScreen.MAIN
        }
    }

    Scaffold(
        containerColor = MixtapeTokens.BgBase,
        contentWindowInsets = WindowInsets.statusBars,
        bottomBar = {
            // Màn đăng nhập WebView cũng ẩn thanh điều hướng: nó là một tác vụ riêng
            // (người dùng đang gõ mật khẩu trong trang của Google), và để thanh tab ở
            // đó vừa ăn mất một phần trang vừa mời người dùng bỏ dở giữa chừng.
            if (currentScreen != AppScreen.ONBOARDING_SEEDS &&
                currentScreen != AppScreen.ONBOARDING_FOLDER &&
                currentScreen != AppScreen.AUTH &&
                currentScreen != AppScreen.YOUTUBE_LOGIN &&
                currentScreen != AppScreen.GAME_LOADING &&
                currentScreen != AppScreen.GAME_PLAY &&
                currentScreen != AppScreen.GAME_RESULTS
            ) {
                Column(modifier = Modifier.fillMaxWidth().background(MixtapeTokens.BgSurface)) {
                    val curTrack = playingTrack?.let { it.copy(isLiked = likedIds.contains(it.id)) }
                    if (curTrack != null) {
                        MiniPlayer(
                            track = curTrack,
                            isPlaying = isPlaying,
                            currentPosMs = currentPositionMs,
                            durationMs = durationMs,
                            onPlayPause = { playerConnection.togglePlayPause() },
                            onNext = { playerConnection.skipNext() },
                            onOpenNowPlaying = { isNowPlayingOpen = true }
                        )
                    }

                    // Tính trạng thái chọn của từng tab **một lần**, dùng chung cho cả
                    // `selected` lẫn nhãn. Trước đây hai chỗ tự tính lại biểu thức nên
                    // rất dễ lệch nhau khi thêm màn con.
                    val discoverSelected = currentScreen == AppScreen.MAIN
                    val librarySelected = currentScreen == AppScreen.LIBRARY ||
                        currentScreen == AppScreen.PLAYLIST_DETAIL
                    val searchSelected = currentScreen == AppScreen.SEARCH
                    val settingsSelected = currentScreen == AppScreen.SETTINGS ||
                        currentScreen == AppScreen.LOCAL_MUSIC ||
                        currentScreen == AppScreen.PROFILE
                    val gameSelected = currentScreen == AppScreen.GAME_SETUP ||
                        currentScreen == AppScreen.GAME_LOADING ||
                        currentScreen == AppScreen.GAME_PLAY ||
                        currentScreen == AppScreen.GAME_RESULTS

                    val tabColors = NavigationBarItemDefaults.colors(
                        selectedIconColor = MixtapeTokens.AccentPrimary,
                        selectedTextColor = MixtapeTokens.AccentPrimary,
                        unselectedIconColor = MixtapeTokens.TextSecondary,
                        unselectedTextColor = MixtapeTokens.TextSecondary,
                        indicatorColor = MixtapeTokens.BgRaised
                    )

                    NavigationBar(
                        containerColor = MixtapeTokens.BgSurface,
                        // Không đặt height cứng: NavigationBar tự cộng thêm inset của thanh
                        // điều hướng hệ thống. Trước đây height(56.dp) làm inset ăn vào phần
                        // thân, khiến nhãn tab bị thanh gesture che mất.
                        modifier = Modifier.fillMaxWidth().testTag("bottom_nav_bar")
                    ) {
                        NavigationBarItem(
                            selected = discoverSelected,
                            onClick = { currentScreen = AppScreen.MAIN },
                            icon = { Icon(Icons.Default.Explore, contentDescription = strings.navDiscover) },
                            label = { NavBarLabel(strings.navDiscover, discoverSelected) },
                            colors = tabColors
                        )
                        NavigationBarItem(
                            selected = librarySelected,
                            onClick = { currentScreen = AppScreen.LIBRARY },
                            icon = { Icon(Icons.Default.LibraryMusic, contentDescription = strings.navLibrary) },
                            label = { NavBarLabel(strings.navLibrary, librarySelected) },
                            colors = tabColors
                        )
                        NavigationBarItem(
                            selected = searchSelected,
                            onClick = { currentScreen = AppScreen.SEARCH },
                            icon = { Icon(Icons.Default.Search, contentDescription = strings.navSearch) },
                            label = { NavBarLabel(strings.navSearch, searchSelected) },
                            colors = tabColors
                        )
                        NavigationBarItem(
                            // Library không còn nằm trong Settings, nên tab Settings chỉ
                            // sáng cho chính nó và các màn con của nó.
                            selected = settingsSelected,
                            onClick = { currentScreen = AppScreen.SETTINGS },
                            icon = { Icon(Icons.Default.Settings, contentDescription = strings.navSettings) },
                            label = { NavBarLabel(strings.navSettings, settingsSelected) },
                            colors = tabColors
                        )
                        NavigationBarItem(
                            selected = gameSelected,
                            onClick = {
                                // Tapping the tab always restarts at the song list.
                                gameStartAtDifficulty = false
                                currentScreen = AppScreen.GAME_SETUP
                            },
                            icon = { Icon(Icons.Default.SportsEsports, contentDescription = strings.navGame) },
                            label = { NavBarLabel(strings.navGame, gameSelected) },
                            colors = tabColors
                        )
                    }
                }
            }
        }
    ) { innerPadding ->
        Box(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
            when (currentScreen) {
                AppScreen.ONBOARDING_SEEDS -> OnboardingSeedsScreen(
                    selectedGenres = selectedSeedGenres,
                    canProceed = selectedSeedGenres.size in 3..5,
                    onToggleGenre = { g ->
                        selectedSeedGenres = if (selectedSeedGenres.contains(g)) selectedSeedGenres - g else selectedSeedGenres + g
                    },
                    onProceed = { currentScreen = AppScreen.ONBOARDING_FOLDER }
                )

                AppScreen.ONBOARDING_FOLDER -> OnboardingFolderGuideScreen(
                    onOpenFileManager = {
                        scope.launch {
                            repository.saveTasteSeeds(emptySet(), selectedSeedGenres)
                            val pool = repository.loadRecommendationPool()
                            recommendationPool = pool
                            queueManager.updateCandidatePool(pool)
                            queueManager.initialize(pool, emptySet(), selectedSeedGenres)
                            val tracks = queueManager.queueState.value
                            // Không tự phát: người dùng vừa cấu hình xong, chưa chọn
                            // bài nào. Nhạc vang lên "tự động" ngay lúc này giống như
                            // app hành xử ngoài ý muốn — queue đã sẵn sàng, họ tự bấm
                            // bài họ muốn (bài đầu đã được resolve + prepare, phát
                            // ngay khi bấm nút play).
                            playerConnection.setQueue(tracks, 0, 0L, autoPlay = false)
                            canLoadMoreRecommendations = true
                            isOnboardingRedo = false
                            currentScreen = AppScreen.MAIN
                        }
                    },
                    onSkip = {
                        scope.launch {
                            repository.saveTasteSeeds(emptySet(), selectedSeedGenres)
                            val pool = repository.loadRecommendationPool()
                            recommendationPool = pool
                            queueManager.updateCandidatePool(pool)
                            queueManager.initialize(pool, emptySet(), selectedSeedGenres)
                            val tracks = queueManager.queueState.value
                            // Như trên: nút "Later" càng không được phép bật nhạc.
                            playerConnection.setQueue(tracks, 0, 0L, autoPlay = false)
                            canLoadMoreRecommendations = true
                            isOnboardingRedo = false
                            currentScreen = AppScreen.MAIN
                        }
                    }
                )

                AppScreen.MAIN -> MainAutoPlaylistScreen(
                    queue = activeQueue,
                    currentTrackId = queueManager.currentTrack?.id,
                    isPlaying = isPlaying,
                    activeStyle = activeStyle,
                    user = displayUser,
                    reasons = recommendationReasons,
                    isRefreshing = isRefreshingRecommendations,
                    canLoadMore = canLoadMoreRecommendations,
                    isOffline = isOffline,
                    onRefresh = { reloadRecommendations() },
                    onLoadMore = {
                        // Appending a page is synchronous; a 0 result means the online
                        // catalog has been exhausted for this session.
                        if (queueManager.loadMore() == 0) canLoadMoreRecommendations = false
                    },
                    onSelectStyle = { newStyle ->
                        // Chỉ cần đổi gu trong queue; cầu nối sẽ tự thay phần đuôi của player.
                        queueManager.switchTasteStyle(newStyle)
                        canLoadMoreRecommendations = true
                    },
                    onPlayTrackIndex = { idx ->
                        queueManager.selectTrackIndex(idx)
                        playerConnection.playTrackAtIndex(idx)
                    },
                    onToggleLike = { track -> toggleLikeTrack(track) },
                    onToggleDownload = { track -> toggleDownload(track) },
                    downloadState = downloadState,
                    onAddToPlaylist = { track -> trackForPlaylistDialog = track },
                    onOpenSearch = { query ->
                        // Ô search trên Discover chỉ mang câu hỏi sang đây; việc tìm
                        // do effect debounce ở trên lo, nên không gọi mạng ở đây.
                        searchQuery = query
                        rememberSearch(query)
                        currentScreen = AppScreen.SEARCH
                    },
                    onFetchSuggestions = { input ->
                        // Gợi ý = (1) từ khoá bạn từng tìm khớp câu đang gõ (tối đa 2,
                        // vì đó chắc chắn là cái bạn muốn) + (2) gợi ý của YouTube —
                        // khi đã đăng nhập, YouTube xếp hạng theo chính lịch sử nghe của
                        // người dùng. Gộp, bỏ trùng, giới hạn 8.
                        val query = input.trim()
                        val recent = recentSearches
                            .filter {
                                it.contains(query, ignoreCase = true) &&
                                    !it.equals(query, ignoreCase = true)
                            }
                            .take(2)
                        val remote = repository.searchSuggestions(input)
                        val merged = recent + remote.filter { item ->
                            recent.none { it.equals(item, ignoreCase = true) }
                        }
                        merged.distinctBy { it.lowercase() }.take(8)
                    },
                    onOpenSettings = { currentScreen = AppScreen.SETTINGS }
                )

                AppScreen.LIBRARY -> LibraryScreen(
                    likedTracks = likedTracks,
                    playlists = playlists,
                    downloadedTracks = downloadedTracks,
                    downloadState = downloadState,
                    currentTrackId = queueManager.currentTrack?.id,
                    isPlaying = isPlaying,
                    onPlayTrack = { track ->
                        val idx = activeQueue.indexOfFirst { it.id == track.id }
                        val downloadedIdx = downloadedTracks.indexOfFirst { it.id == track.id }
                        when {
                            idx >= 0 -> {
                                queueManager.selectTrackIndex(idx)
                                playerConnection.playTrackAtIndex(idx)
                            }
                            // Bài trong tab "Đã tải": phát cả danh sách đã tải để next/prev
                            // vẫn chạy, và tất cả đều đọc từ tệp cục bộ.
                            downloadedIdx >= 0 ->
                                playerConnection.playTracks(downloadedTracks, downloadedIdx)
                            else -> playerConnection.playTracks(listOf(track), 0)
                        }
                    },
                    onToggleLike = { track -> toggleLikeTrack(track) },
                    onToggleDownload = { track -> toggleDownload(track) },
                    onOpenPlaylist = { pl ->
                        selectedPlaylistDetail = pl
                        currentScreen = AppScreen.PLAYLIST_DETAIL
                    },
                    onCreatePlaylist = { title ->
                        scope.launch { repository.createPlaylist(title) }
                    },
                    onAddToPlaylist = { track -> trackForPlaylistDialog = track }
                )

                AppScreen.PLAYLIST_DETAIL -> PlaylistDetailScreen(
                    playlist = selectedPlaylistDetail,
                    tracks = playlistTracks,
                    currentTrackId = queueManager.currentTrack?.id,
                    isPlaying = isPlaying,
                    onBack = { currentScreen = AppScreen.LIBRARY },
                    onPlayTrack = { track ->
                        playerConnection.playTracks(playlistTracks, playlistTracks.indexOf(track))
                    },
                    onRemoveTrack = { trId ->
                        selectedPlaylistDetail?.let { pl ->
                            scope.launch { repository.removeTrackFromPlaylist(pl.id, trId) }
                        }
                    },
                    onToggleLike = { track -> toggleLikeTrack(track) },
                    downloadState = downloadState,
                    onToggleDownload = { track -> toggleDownload(track) }
                )

                AppScreen.SEARCH -> SearchScreen(
                    query = searchQuery,
                    onQueryChange = { searchQuery = it },
                    // Search is an explicit user query, so device audio stays findable
                    // here even though it is never recommended automatically.
                    candidatePool = searchPool,
                    currentTrackId = queueManager.currentTrack?.id,
                    isPlaying = isPlaying,
                    // Bấm một kết quả phải phát **cả danh sách kết quả** từ vị trí đó,
                    // không phải đúng một bài: trước đây hàng đợi bị thay bằng một phần
                    // tử, nên nghe hết bài là im và nút Next không có gì để chuyển —
                    // trong khi người dùng vừa nhìn thấy 20 bài cùng tên tìm kiếm.
                    onPlayTrack = { track ->
                        val fromYouTube = youtubeResults.indexOfFirst { it.id == track.id }
                        if (fromYouTube >= 0) {
                            playerConnection.playTracks(youtubeResults, fromYouTube)
                        } else {
                            // Bài trong máy: phát theo đúng danh sách đang hiện, để next
                            // cũng đi trong kết quả chứ không nhảy về Discover.
                            val visible = searchPool.filter {
                                it.title.contains(searchQuery, ignoreCase = true) ||
                                    it.artist.contains(searchQuery, ignoreCase = true)
                            }
                            val index = visible.indexOfFirst { it.id == track.id }
                            playerConnection.playTracks(
                                if (visible.isEmpty()) listOf(track) else visible,
                                index.coerceAtLeast(0)
                            )
                        }
                    },
                    onToggleLike = { track -> toggleLikeTrack(track) },
                    onAddToPlaylist = { track -> trackForPlaylistDialog = track },
                    downloadState = downloadState,
                    onToggleDownload = { track -> toggleDownload(track) },
                    youtubeResults = youtubeResults,
                    isSearchingYouTube = isSearchingYouTube,
                    isLoadingMoreYouTube = isLoadingMoreSearch,
                    hasMoreYouTube = searchContinuation != null,
                    onLoadMoreYouTube = { loadMoreSearchResults() },
                    youtubeMessage = youtubeMessage,
                    filter = searchFilter,
                    onSelectFilter = { searchFilter = it },
                    recentQueries = recentSearches,
                    onClearRecent = {
                        preferences.recentSearches = emptyList()
                        recentSearches = emptyList()
                    },
                    onSubmitQuery = { rememberSearch(searchQuery) }
                )

                AppScreen.LOCAL_MUSIC -> LocalMusicScreen(
                    localTracks = localMusicList,
                    currentTrackId = queueManager.currentTrack?.id,
                    isPlaying = isPlaying,
                    onPlayTrack = { track ->
                        val playable = localMusicList.filter { it.isPlayable }
                        val index = playable.indexOfFirst { it.id == track.id }
                        if (index >= 0) playerConnection.playTracks(playable, index)
                    },
                    onToggleLike = { track -> toggleLikeTrack(track) },
                    onAddToPlaylist = { track -> trackForPlaylistDialog = track },
                    onScanMusic = {
                        if (LocalMusicScanner.hasAudioPermission(context)) refreshLocalAudio()
                        else permissionLauncher.launch(arrayOf(audioPermission))
                    },
                    onBack = { currentScreen = AppScreen.SETTINGS },
                    hasAudioPermission = hasAudioPermission,
                    isScanning = isScanningLocal || !catalogReady,
                    errorMessage = localScanError ?: playbackError,
                    onOpenPermissionSettings = {
                        context.startActivity(Intent(
                            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.parse("package:${context.packageName}")
                        ))
                    }
                )

                AppScreen.SETTINGS -> SettingsScreen(
                    user = displayUser,
                    themeMode = themeMode,
                    language = language,
                    onSelectTheme = onThemeChange,
                    onSelectLanguage = onLanguageChange,
                    hapticsEnabled = hapticsEnabled,
                    onToggleHaptics = onHapticsChange,
                    onOpenProfile = { currentScreen = AppScreen.PROFILE },
                    onOpenLocalMusic = { currentScreen = AppScreen.LOCAL_MUSIC },
                    youtubeConnected = isYouTubeConnected,
                    onConnectYouTube = { currentScreen = AppScreen.YOUTUBE_LOGIN },
                    onDisconnectYouTube = { disconnectYouTube() },
                    onResetOnboarding = {
                        isOnboardingRedo = true
                        currentScreen = AppScreen.ONBOARDING_SEEDS
                    }
                )

                AppScreen.PROFILE -> ProfileScreen(
                    user = displayUser,
                    ytConnected = isYouTubeConnected,
                    onBack = { currentScreen = AppScreen.SETTINGS },
                    onSignIn = { currentScreen = AppScreen.AUTH },
                    onSignOut = {
                        scope.launch {
                            authManager.signOut()
                            // Phiên YouTube là cùng một tài khoản: đăng xuất mà để lại
                            // cookie thì app vẫn xin được luồng phát của người vừa
                            // đăng xuất, và gợi ý vẫn theo gu của họ.
                            disconnectYouTube(notify = false)
                            resetAccountSessionState()
                            // Đăng xuất là lần duy nhất được đặt lại cờ này: lần mở sau
                            // phải hỏi lại "đăng nhập hay dùng khách".
                            preferences.hasEnteredApp = false
                            currentScreen = AppScreen.AUTH
                        }
                    }
                )

                AppScreen.YOUTUBE_LOGIN -> YouTubeLoginScreen(
                    // Email thật đã biết: ưu tiên tài khoản YouTube đọc được từ lần
                    // trước, sau đó là tài khoản Google vừa đăng nhập app (đã được
                    // Credential Manager xác thực, không phải email tự gõ). Truyền
                    // vào để bước chọn tài khoản của hệ thống có sẵn lựa chọn đúng.
                    prefillEmail = youtubeIdentity?.email?.takeIf { it.isNotBlank() }
                        ?: currentUser?.takeIf { it.isLoggedIn && !it.isGuest }
                            ?.email?.takeIf { it.isNotBlank() },
                    onCookieCaptured = { cookie -> connectYouTube(cookie) },
                    onCancel = {
                        // Huỷ từ màn đăng nhập thì quay lại đúng chỗ đã mở nó.
                        val wasSigningIn = signInViaWebView
                        signInViaWebView = false
                        currentScreen = if (wasSigningIn) AppScreen.AUTH else AppScreen.SETTINGS
                    }
                )

                AppScreen.AUTH -> GoogleAuthScreen(
                    currentUser = currentUser,
                    onGoogleSignIn = { authManager.signIn() },
                    onWebViewSignIn = {
                        signInViaWebView = true
                        currentScreen = AppScreen.YOUTUBE_LOGIN
                    },
                    requireOtp = AuthConfig.requireOtp,
                    otpService = otpSetup.service,
                    otpConfigError = otpSetup.error,
                    onSignInSuccess = { user ->
                        scope.launch {
                            authManager.saveProfile(user)
                            // Đổi tài khoản phải dựng lại hàng đợi theo gu của người mới,
                            // không giữ bài đang phát của người trước.
                            applyAccountChange()
                        }
                    },
                    onGuestLogin = {
                        scope.launch {
                            // Vào chế độ khách phải thực sự rời tài khoản đang đăng nhập,
                            // nếu không người dùng vẫn thấy thư viện của tài khoản đó.
                            repository.clearUser()
                            // Và phải bỏ luôn phiên YouTube: giữ cookie thì gợi ý vẫn
                            // xếp theo gu của người vừa rời đi, còn UI thì nói "Khách".
                            disconnectYouTube(notify = false)
                            applyAccountChange()
                        }
                    },
                    onProceedToApp = { proceedAfterAuth() },
                    onSignOut = {
                        scope.launch {
                            authManager.signOut()
                            disconnectYouTube(notify = false)
                            resetAccountSessionState()
                            // Đăng xuất ở đây (màn AUTH mở lại từ Profile) phải khớp
                            // hành vi của đăng xuất từ Profile: lần mở app sau phải
                            // hỏi lại "đăng nhập hay dùng khách", không nhảy thẳng
                            // vào MAIN với tư cách Khách.
                            preferences.hasEnteredApp = false
                        }
                    },
                    onBack = { currentScreen = AppScreen.SETTINGS }
                )

                AppScreen.GAME_SETUP -> GameSetupScreen(
                    songs = gameSongPool,
                    selectedSongId = gameTrack?.id,
                    difficulty = gameDifficulty,
                    topScores = gameTopScores,
                    startAtDifficulty = gameStartAtDifficulty,
                    isRefreshingSongs = isRefreshingGameSongs,
                    onRefreshSongs = { refreshGameSongs() },
                    onSelectSong = { gameTrack = it },
                    onSelectDifficulty = { gameDifficulty = it },
                    onStart = { gameTrack?.let { startGame(it) } }
                )

                AppScreen.GAME_LOADING -> Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator(color = MixtapeTokens.AccentPrimary)
                        Spacer(modifier = Modifier.height(MixtapeTokens.Space3))
                        Text(
                            strings.gameLoading,
                            style = MixtapeTypography.bodyMedium,
                            color = MixtapeTokens.TextSecondary
                        )
                    }
                }

                AppScreen.GAME_PLAY -> {
                    val chart = gameChart
                    val track = gameTrack
                    if (chart != null && track != null) {
                        GamePlayScreen(
                            songTitle = track.title,
                            difficulty = gameDifficulty,
                            chart = chart,
                            songEnded = playbackEnded,
                            onFinish = { finishGame(it) },
                            onPauseAudio = { playerConnection.pause() },
                            onResumeAudio = { playerConnection.play() },
                            onQuitRequest = { showGameQuitDialog = true },
                            hapticsEnabled = hapticsEnabled
                        )
                    } else {
                        // Process death / rotation lost the in-memory chart: fall back
                        // to setup rather than showing an empty play screen.
                        LaunchedEffect(Unit) { currentScreen = AppScreen.GAME_SETUP }
                    }
                }

                AppScreen.GAME_RESULTS -> {
                    val result = gameResult
                    val track = gameTrack
                    if (result != null && track != null) {
                        GameResultsScreen(
                            songTitle = track.title,
                            difficulty = gameDifficulty,
                            summary = result,
                            topScores = gameTopScores,
                            onReplay = { startGame(track) },
                            onBack = { currentScreen = AppScreen.GAME_SETUP }
                        )
                    } else {
                        LaunchedEffect(Unit) { currentScreen = AppScreen.GAME_SETUP }
                    }
                }
            }

            // Now Playing Sheet
            if (isNowPlayingOpen &&
                currentScreen != AppScreen.GAME_LOADING &&
                currentScreen != AppScreen.GAME_PLAY &&
                currentScreen != AppScreen.GAME_RESULTS &&
                queueManager.currentTrack != null && playingTrack != null
            ) {
                // `playingTrack` chứ không phải `queueManager.currentTrack`: khi player
                // tự chuyển bài, getter thường không kích hoạt recomposition nên sheet
                // sẽ vẽ lại bằng dữ liệu cũ (lời, trạng thái like/tải của bài trước).
                val curTrack = playingTrack.let {
                    it.copy(
                        isLiked = likedIds.contains(it.id),
                        isDownloaded = downloadState.isDownloaded(it.id)
                    )
                }
                NowPlayingSheet(
                    track = curTrack,
                    isPlaying = isPlaying,
                    currentPosMs = currentPositionMs,
                    durationMs = durationMs,
                    playlists = playlists,
                    onDismiss = { isNowPlayingOpen = false },
                    onPlayPause = { playerConnection.togglePlayPause() },
                    onNext = { playerConnection.skipNext() },
                    onPrev = { playerConnection.skipPrevious() },
                    onSeek = { pos -> playerConnection.seekTo(pos) },
                    onToggleLike = { toggleLikeTrack(curTrack) },
                    onToggleDownload = { toggleDownload(curTrack) },
                    isDownloading = downloadState.isDownloading(curTrack.id),
                    downloadProgress = downloadState.progressOf(curTrack.id) ?: 0f,
                    lyrics = nowPlayingLyrics,
                    lyricsLoading = lyricsLoading,
                    positionProvider = { playerConnection.interpolatedPositionMs },
                    onPlayGame = {
                        // "This song is nice — let me play Onsu! with it."
                        gameTrack = curTrack
                        gameStartAtDifficulty = true
                        isNowPlayingOpen = false
                        currentScreen = AppScreen.GAME_SETUP
                    },
                    onAddToPlaylist = { plId ->
                        scope.launch {
                            val pl = playlists.find { it.id == plId }
                            repository.addTrackToPlaylist(plId, curTrack)
                            toastMessage = strings.addedToPlaylist.format(curTrack.title, pl?.title ?: "playlist")
                        }
                    },
                    onCreatePlaylistAndAdd = { newName ->
                        scope.launch {
                            val newId = repository.createPlaylist(newName)
                            repository.addTrackToPlaylist(newId, curTrack)
                            toastMessage = strings.createdPlaylistAndAdded.format(newName)
                        }
                    }
                )
            }

            // Add To Playlist Dialog
            if (trackForPlaylistDialog != null) {
                val targetTrack = trackForPlaylistDialog!!
                AddToPlaylistDialog(
                    playlists = playlists,
                    onSelect = { plId ->
                        scope.launch {
                            val pl = playlists.find { it.id == plId }
                            repository.addTrackToPlaylist(plId, targetTrack)
                            toastMessage = strings.addedToPlaylist.format(targetTrack.title, pl?.title ?: "playlist")
                            trackForPlaylistDialog = null
                        }
                    },
                    onCreateAndSelect = { newName ->
                        scope.launch {
                            val newId = repository.createPlaylist(newName)
                            repository.addTrackToPlaylist(newId, targetTrack)
                            toastMessage = strings.createdPlaylistAndAdded.format(newName)
                            trackForPlaylistDialog = null
                        }
                    },
                    onDismiss = { trackForPlaylistDialog = null }
                )
            }

            // Feedback Toast Banner
            if (toastMessage != null) {
                LaunchedEffect(toastMessage) {
                    kotlinx.coroutines.delay(2200)
                    toastMessage = null
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 16.dp, start = 16.dp, end = 16.dp)
                ) {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MixtapeTokens.BgRaised),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.align(Alignment.TopCenter)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                        ) {
                            Icon(Icons.Default.CheckCircle, contentDescription = null, tint = MixtapeTokens.AccentPrimary, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(toastMessage!!, style = MixtapeTypography.bodyMedium, color = MixtapeTokens.TextPrimary)
                        }
                    }
                }
            }

            // Quit-confirm for an in-progress run (back button or the play screen).
            if (showGameQuitDialog) {
                GameQuitDialog(
                    onConfirm = { quitGame() },
                    onDismiss = { showGameQuitDialog = false }
                )
            }
        }
    }
}

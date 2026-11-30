package com.onsu.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.QueueMusic
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.WifiOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import coil.compose.AsyncImage
import com.onsu.data.auth.GoogleAccount
import com.onsu.data.auth.GoogleSignInResult
import com.onsu.data.auth.OtpResult
import com.onsu.data.auth.OtpService
import com.onsu.data.auth.toUserProfile
import com.onsu.data.models.Playlist
import com.onsu.data.models.TasteLevel
import com.onsu.data.models.Track
import com.onsu.data.models.UserProfile
import com.onsu.data.remote.YouTubeMusicSource.SearchFilter
import com.onsu.i18n.AppLanguage
import com.onsu.i18n.AppStrings
import com.onsu.i18n.LocalStrings
import com.onsu.i18n.reasonLabel
import com.onsu.i18n.tasteLabel
import com.onsu.scoring.AffinityModel
import com.onsu.ui.DownloadUiState
import com.onsu.ui.components.CharacterBubble
import com.onsu.ui.components.DownloadAwareTrackRow
import com.onsu.ui.components.TrackRow
import com.onsu.ui.components.rememberBottomOverscrollRefresh
import com.onsu.ui.theme.AppThemeMode
import com.onsu.ui.theme.MixtapeTokens
import com.onsu.ui.theme.MixtapeTypography
import com.onsu.ui.theme.inheritColor
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Calendar
import java.util.Date

val AvailableSeedGenres = listOf(
    "Pop", "Indie", "Ballad", "Hip-hop", "R&B",
    "Lo-Fi", "Rock", "Acoustic", "EDM", "Electronic"
)

@Composable
fun OnboardingSeedsScreen(
    selectedGenres: Set<String>,
    canProceed: Boolean,
    onToggleGenre: (String) -> Unit,
    onProceed: () -> Unit
) {
    val strings = LocalStrings.current
    val totalSelected = selectedGenres.size

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(MixtapeTokens.Space4)
            .testTag("screen_onboarding_seeds")
    ) {
        Row(
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
        ) {
            Text(
                text = strings.stepLabel.format("1"),
                style = MixtapeTypography.labelSmall.copy(fontWeight = FontWeight.Bold),
                color = MixtapeTokens.AccentPrimary
            )
            Text(strings.stepCounter, style = MixtapeTypography.labelSmall, color = MixtapeTokens.TextSecondary)
        }

        Spacer(modifier = Modifier.height(16.dp))

        CharacterBubble(message = strings.seedsBubble)

        Spacer(modifier = Modifier.height(20.dp))

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
        ) {
            Text(
                text = strings.favoriteGenres,
                style = MixtapeTypography.titleLarge,
                color = MixtapeTokens.TextPrimary
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = strings.genresHint,
                style = MixtapeTypography.labelSmall,
                color = MixtapeTokens.TextSecondary
            )
            Spacer(modifier = Modifier.height(12.dp))
            ChipsGrid(
                items = AvailableSeedGenres,
                selected = selectedGenres,
                onToggle = onToggleGenre
            )
        }

        Spacer(modifier = Modifier.height(8.dp))

        Text(
            text = strings.selectedCount.format(totalSelected),
            style = MixtapeTypography.bodyMedium,
            color = if (canProceed) MixtapeTokens.StateSuccess else MixtapeTokens.TextSecondary,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )

        Spacer(modifier = Modifier.height(12.dp))

        Button(
            onClick = onProceed,
            enabled = canProceed,
            colors = ButtonDefaults.buttonColors(
                containerColor = MixtapeTokens.AccentPrimary,
                disabledContainerColor = MixtapeTokens.BgRaised
            ),
            shape = RoundedCornerShape(24.dp),
            modifier = Modifier.fillMaxWidth().height(48.dp).testTag("onboarding_continue_button")
        ) {
            Text(
                text = if (canProceed) strings.continueLabel else strings.selectAtLeastThree,
                // Nút bị vô hiệu hoá cho tới khi chọn đủ 3 thể loại. `inheritColor` để
                // nút tự cấp màu disabled chuẩn của Material (`onSurface` mờ 38%) thay
                // vì tự đoán bằng `TextDisabled` — ở theme sáng, nền disabled là
                // `BgRaised` gần trắng nên màu đoán tay rất dễ chìm.
                style = MixtapeTypography.bodyLarge.copy(fontWeight = FontWeight.Bold).inheritColor
            )
        }
    }
}

@Composable
fun ChipsGrid(items: List<String>, selected: Set<String>, onToggle: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items.chunked(2).forEach { rowItems ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                rowItems.forEach { item ->
                    val isChecked = selected.contains(item)
                    FilterChip(
                        selected = isChecked,
                        onClick = { onToggle(item) },
                        // `inheritColor` để chip tự cấp màu chữ theo trạng thái
                        // (`selectedLabelColor` / `labelColor` ngay bên dưới). Không truyền
                        // `color` tường minh: màu ghi trong `MixtapeTypography.bodyMedium`
                        // sẽ thắng màu của `FilterChipDefaults`, làm chip đã chọn hiện chữ
                        // xám mờ trên nền tím.
                        label = {
                            Text(
                                text = item,
                                style = MixtapeTypography.bodyMedium.inheritColor
                            )
                        },
                        leadingIcon = if (isChecked) {
                            {
                                Icon(
                                    Icons.Default.Check,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        } else null,
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MixtapeTokens.AccentPrimary,
                            selectedLabelColor = Color.White,
                            containerColor = MixtapeTokens.BgSurface,
                            labelColor = MixtapeTokens.TextPrimary
                        ),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f).height(48.dp).testTag("chip_${item.replace(" ", "_")}")
                    )
                }
                if (rowItems.size == 1) {
                    Spacer(modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
fun OnboardingFolderGuideScreen(
    onOpenFileManager: () -> Unit,
    onSkip: () -> Unit
) {
    val strings = LocalStrings.current

    Column(
        modifier = Modifier.fillMaxSize().padding(MixtapeTokens.Space4).testTag("screen_onboarding_folder")
    ) {
        Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
            Text(
                text = strings.stepLabel.format("2"),
                style = MixtapeTypography.labelSmall.copy(fontWeight = FontWeight.Bold),
                color = MixtapeTokens.AccentPrimary
            )
            Text("2/2", style = MixtapeTypography.labelSmall, color = MixtapeTokens.TextSecondary)
        }

        Spacer(modifier = Modifier.height(16.dp))
        CharacterBubble(message = strings.folderBubble)
        Spacer(modifier = Modifier.height(28.dp))

        Card(
            colors = CardDefaults.cardColors(containerColor = MixtapeTokens.BgSurface),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp)
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    text = strings.folderStandardLocation,
                    style = MixtapeTypography.labelSmall.copy(fontWeight = FontWeight.Bold),
                    color = MixtapeTokens.TextSecondary
                )
                Spacer(modifier = Modifier.height(16.dp))

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Folder, contentDescription = null, tint = MixtapeTokens.StateSuccess)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Music/", style = MixtapeTypography.bodyLarge.copy(fontWeight = FontWeight.Bold))
                    Spacer(modifier = Modifier.weight(1f))
                    Text(strings.folderPutHere, style = MixtapeTypography.labelSmall, color = MixtapeTokens.StateSuccess)
                }

                HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp), color = MixtapeTokens.BgRaised)

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Folder, contentDescription = null, tint = MixtapeTokens.TextSecondary)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Download/", style = MixtapeTypography.bodyMedium)
                }

                HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp), color = MixtapeTokens.BgRaised)

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Folder, contentDescription = null, tint = MixtapeTokens.TextDisabled)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("App_Cache/", style = MixtapeTypography.bodyMedium, color = MixtapeTokens.TextDisabled)
                    Spacer(modifier = Modifier.weight(1f))
                    Text(strings.folderNotVisible, style = MixtapeTypography.labelSmall, color = MixtapeTokens.TextDisabled)
                }
            }
        }

        Spacer(modifier = Modifier.weight(1f))

        Button(
            onClick = onOpenFileManager,
            colors = ButtonDefaults.buttonColors(containerColor = MixtapeTokens.AccentPrimary),
            shape = RoundedCornerShape(24.dp),
            modifier = Modifier.fillMaxWidth().height(48.dp).testTag("folder_open_manager_button")
        ) {
            Text(strings.startListening, style = MixtapeTypography.bodyLarge.copy(fontWeight = FontWeight.Bold).inheritColor)
        }

        Spacer(modifier = Modifier.height(12.dp))

        OutlinedButton(
            onClick = onSkip,
            shape = RoundedCornerShape(24.dp),
            modifier = Modifier.fillMaxWidth().height(48.dp).testTag("folder_skip_button")
        ) {
            Text(strings.later, style = MixtapeTypography.bodyLarge.inheritColor)
        }
        Spacer(modifier = Modifier.height(16.dp))
    }
}

/**
 * Ô search ngang trên trang Discover.
 *
 * Typeahead có debounce 300 ms vì endpoint gợi ý được gọi theo từng phím gõ: không có
 * debounce thì "sơn tùng" tốn 8 request, và cái sau luôn về muộn hơn cái trước nên kết
 * quả hiển thị sẽ là của tiền tố ngắn nhất chứ không phải của từ người dùng đã gõ xong.
 *
 * **Gợi ý nằm trong luồng bố cục, ngay dưới ô nhập** — không phải `DropdownMenu`.
 * `DropdownMenu` là một cửa sổ popup canh theo ô neo, nên trên máy thật nó vẽ **đè
 * lên** chính ô nhập (che mất chữ đang gõ) và cướp focus khỏi `TextField`, làm bàn
 * phím bị đóng giữa lúc gõ. Một danh sách thường không có hai hệ quả đó: nó chỉ đẩy
 * phần nội dung phía dưới xuống, đúng như mọi app có autocomplete.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun InlineSearchBar(
    query: String,
    onQueryChange: (String) -> Unit,
    onFetchSuggestions: suspend (String) -> List<String>,
    onSubmit: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val strings = LocalStrings.current
    var loading by remember { mutableStateOf(false) }
    // Danh sách gợi ý thuộc về **ô nhập này**, không phải của màn hình cha: cha không
    // bao giờ cần đọc nó, và khi nó nằm ở cha thì rất dễ quên gán kết quả trả về —
    // đúng lỗi đã xảy ra ở đây (dropdown mở ra nhưng rỗng, vì state ở cha không được
    // cập nhật).
    var suggestions by remember { mutableStateOf<List<String>>(emptyList()) }

    // Debounce: mỗi lần `query` đổi thì effect cũ bị huỷ, nên chỉ lần gõ cuối cùng
    // thực sự đi tới mạng. `delay` nằm trong effect nên việc huỷ là miễn phí.
    LaunchedEffect(query) {
        val trimmed = query.trim()
        if (trimmed.length < 2) {
            loading = false
            suggestions = emptyList()
            return@LaunchedEffect
        }
        loading = true
        delay(300)
        val fetched = onFetchSuggestions(trimmed)
        loading = false
        // Không hiện gợi ý nếu người dùng đã xoá hết hoặc đổi từ trong lúc chờ.
        suggestions = if (query.trim() == trimmed) fetched else emptyList()
    }

    // Ẩn danh sách khi ô nhập mất focus: người dùng bấm sang chỗ khác thì gợi ý
    // không còn là thứ họ đang quan tâm, và để nguyên sẽ chiếm chỗ của danh sách nhạc.
    var focused by remember { mutableStateOf(false) }

    Column(modifier = modifier) {
        OutlinedTextField(
            value = query,
            onValueChange = onQueryChange,
            placeholder = { Text(strings.searchInlineHint, color = MixtapeTokens.TextSecondary) },
            leadingIcon = {
                Icon(Icons.Default.Search, contentDescription = null, tint = MixtapeTokens.TextSecondary)
            },
            trailingIcon = {
                when {
                    loading -> CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = MixtapeTokens.AccentPrimary
                    )
                    query.isNotBlank() -> IconButton(onClick = { onQueryChange("") }) {
                        Icon(Icons.Default.Clear, contentDescription = strings.close, tint = MixtapeTokens.TextSecondary)
                    }
                }
            },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = {
                suggestions = emptyList()
                onSubmit(query)
            }),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = MixtapeTokens.BgSurface,
                unfocusedContainerColor = MixtapeTokens.BgSurface,
                focusedBorderColor = MixtapeTokens.AccentPrimary,
                unfocusedBorderColor = MixtapeTokens.BgRaised
            ),
            shape = RoundedCornerShape(24.dp),
            modifier = Modifier
                .fillMaxWidth()
                .onFocusChanged { focused = it.isFocused }
                .testTag("discover_search_input")
        )

        if (focused && suggestions.isNotEmpty()) {
            // Nền riêng + bo góc: danh sách này nằm ngay trên danh sách nhạc, không có
            // nền thì hai loại dòng trông giống nhau và không rõ đâu là gợi ý.
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp)
                    .background(MixtapeTokens.BgSurface, RoundedCornerShape(16.dp))
                    .border(1.dp, MixtapeTokens.BgRaised, RoundedCornerShape(16.dp))
                    .testTag("discover_search_suggestions")
            ) {
                // Giới hạn 6 dòng: đủ để chọn, không đẩy danh sách nhạc xuống quá xa.
                suggestions.take(6).forEachIndexed { index, suggestion ->
                    if (index > 0) {
                        HorizontalDivider(color = MixtapeTokens.BgRaised.copy(alpha = 0.5f))
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                // Xoá gợi ý ngay: giữ lại thì danh sách cũ vẫn nằm đó
                                // trong lúc màn hình Search đang mở.
                                suggestions = emptyList()
                                onQueryChange(suggestion)
                                onSubmit(suggestion)
                            }
                            .padding(horizontal = 14.dp, vertical = 12.dp)
                    ) {
                        Icon(
                            Icons.Default.Search,
                            contentDescription = null,
                            tint = MixtapeTokens.TextSecondary,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = suggestion,
                            style = MixtapeTypography.bodyMedium,
                            color = MixtapeTokens.TextPrimary
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainAutoPlaylistScreen(
    queue: List<Track>,
    currentTrackId: String?,
    isPlaying: Boolean,
    activeStyle: TasteLevel,
    onSelectStyle: (TasteLevel) -> Unit,
    /** Hồ sơ đang đăng nhập — chỉ dùng cho avatar ở góc phải. */
    user: UserProfile = UserProfile(),
    /** Vì sao từng bài có mặt — lấy từ `QueueManager.reasons`. */
    reasons: Map<String, AffinityModel.Reason> = emptyMap(),
    onPlayTrackIndex: (Int) -> Unit,
    onToggleLike: (Track) -> Unit,
    onToggleDownload: (Track) -> Unit,
    downloadState: DownloadUiState = DownloadUiState.Empty,
    onAddToPlaylist: (Track) -> Unit = {},
    onOpenSearch: (String) -> Unit,
    onOpenSettings: () -> Unit,
    /** Lấy gợi ý cụm từ khi đang gõ. Trả rỗng nếu mất mạng. */
    onFetchSuggestions: suspend (String) -> List<String> = { emptyList() },
    isRefreshing: Boolean = false,
    canLoadMore: Boolean = true,
    isOffline: Boolean = false,
    onRefresh: () -> Unit = {},
    onLoadMore: () -> Unit = {}
) {
    val strings = LocalStrings.current
    val listState = rememberLazyListState()

    // Ô search ở đây chỉ là **cửa vào**: nó giữ chữ người dùng đang gõ và đưa nguyên
    // câu đó sang màn hình Search. Không giữ kết quả ở lại đây, vì nếu giữ thì cùng
    // một truy vấn sẽ có hai bản sao state (một ở Discover, một ở Search) và chúng
    // sẽ lệch nhau ngay lần đầu người dùng quay lại Discover.
    var inlineQuery by remember { mutableStateOf("") }

    // `queue` is a new list on every emission, so the size has to be tracked as state
    // for the derived value below to stay fresh inside a long-lived LazyListState.
    val queueSize by rememberUpdatedState(queue.size)

    val reachedEnd by remember {
        derivedStateOf {
            val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
            queueSize > 0 && lastVisible >= queueSize - 2
        }
    }

    // Only one page per distinct tail: after appending, the last id changes, so the
    // next page can only be requested by scrolling again. Without this guard a short
    // screen would request pages in a loop.
    var loadedAnchor by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(reachedEnd, canLoadMore, queue.size) {
        if (!canLoadMore || !reachedEnd) return@LaunchedEffect
        val anchor = queue.lastOrNull()?.id ?: return@LaunchedEffect
        if (anchor == loadedAnchor) return@LaunchedEffect
        loadedAnchor = anchor
        onLoadMore()
    }

    // Mirror of pull-to-refresh at the other end: once the list is exhausted, an
    // extra upward drag reloads the suggestions.
    val bottomRefresh = rememberBottomOverscrollRefresh(
        enabled = !isRefreshing,
        onRefresh = onRefresh
    )

    // "Chọn nhanh" lấy 8 bài đầu — đúng thứ tự hàng đợi đã xếp theo gu, không
    // xếp lại. Phần shelf lấy từ **lý do có thật** của QueueManager: nếu có bài
    // "Vì bạn hay nghe X" thì gom X thành một shelf; không có thì lấy phần kế
    // tiếp của hàng đợi. Nhờ vậy không phải bịa thêm dữ liệu hay gọi mạng.
    val quickPicks = remember(queue) { queue.take(8) }
    val quickPickIds = remember(quickPicks) { quickPicks.map { it.id }.toSet() }
    val shelfArtist = remember(reasons) {
        reasons.values.filterIsInstance<AffinityModel.Reason.FromArtist>()
            .firstOrNull()?.artist
    }
    val shelfCandidates = remember(queue, quickPickIds) {
        queue.filterNot { it.id in quickPickIds }
    }
    val artistShelf = remember(shelfCandidates, reasons, shelfArtist) {
        if (shelfArtist == null) emptyList()
        else shelfCandidates.filter {
            (reasons[it.id] as? AffinityModel.Reason.FromArtist)?.artist == shelfArtist
        }
    }
    val useArtistShelf = artistShelf.size >= 4
    val shelfTracks = remember(useArtistShelf, artistShelf, shelfCandidates) {
        if (useArtistShelf) artistShelf.take(12) else shelfCandidates.take(10)
    }

    Column(modifier = Modifier.fillMaxSize().testTag("screen_main_auto_playlist")) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = MixtapeTokens.Space4, end = MixtapeTokens.Space2, top = 10.dp, bottom = 2.dp)
        ) {
            Text(
                text = strings.appName,
                style = MixtapeTypography.displayLarge.copy(
                    fontSize = 30.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = (-0.6).sp
                ),
                color = MixtapeTokens.TextPrimary,
                modifier = Modifier.weight(1f)
            )

            IconButton(onClick = onOpenSettings, modifier = Modifier.size(48.dp)) {
                Icon(Icons.Default.Settings, contentDescription = strings.settingsAction, tint = MixtapeTokens.TextPrimary)
            }

            // Avatar là lối tắt vào hồ sơ/Cài đặt. Chỉ hiện chữ cái đầu thay cho ảnh:
            // ảnh Google có thể chưa tải hoặc người dùng đang ở chế độ khách.
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .background(MixtapeTokens.BgRaised)
                    .border(1.dp, MixtapeTokens.BgRaised, CircleShape)
                    .clickable { onOpenSettings() }
                    .testTag("discover_avatar")
            ) {
                Text(
                    text = userInitial(user),
                    style = MixtapeTypography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = MixtapeTokens.TextPrimary
                )
            }
            Spacer(modifier = Modifier.width(MixtapeTokens.Space2))
        }

        // Lời chào + ngày. Đây là thứ khiến màn hình đọc như "nhà" chứ không phải
        // một bảng xếp hạng: câu chữ đổi theo giờ, nhưng dữ liệu bên dưới vẫn là
        // đúng hàng đợi cũ.
        val greeting = remember(strings) { greetingFor(strings) }
        val today = remember(strings) {
            DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date())
        }
        Row(
            verticalAlignment = Alignment.Bottom,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = MixtapeTokens.Space4, vertical = 2.dp)
        ) {
            Text(
                text = greeting,
                style = MixtapeTypography.bodyMedium,
                color = MixtapeTokens.TextSecondary,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = today,
                style = MixtapeTypography.labelSmall,
                color = MixtapeTokens.TextSecondary
            )
        }

        // Ô search ngang, cố định ngay dưới tiêu đề. Trước đây chỉ có một icon kính lúp
        // nằm cạnh icon Settings — hai icon cùng kích thước, cùng màu, nên không ai
        // đoán được cái nào để tìm nhạc. Một ô có chữ gợi ý thì tự nó nói lên công dụng.
        InlineSearchBar(
            query = inlineQuery,
            onQueryChange = { inlineQuery = it },
            onFetchSuggestions = onFetchSuggestions,
            onSubmit = { onOpenSearch(it) },
            modifier = Modifier.padding(horizontal = MixtapeTokens.Space4, vertical = 6.dp)
        )

        TasteChips(
            currentLevel = activeStyle,
            onSelectLevel = onSelectStyle,
            modifier = Modifier.padding(horizontal = MixtapeTokens.Space4)
        )

        if (isOffline) {
            // Mất mạng thì không có gợi ý nào để hiện: để trống và nói rõ lý do, thay
            // vì lấp bằng kho nhạc dự phòng. Vẫn kéo xuống được để thử lại.
            OfflineNotice(
                isRetrying = isRefreshing,
                onRetry = onRefresh,
                modifier = Modifier.weight(1f).fillMaxWidth()
            )
        } else if (queue.isEmpty()) {
            // Trước đây hàng đợi rỗng dẫn tới một khoảng đen không có chữ nào, không
            // phân biệt được "đang tải" với "lỗi". Giờ nói rõ trạng thái và cho lối thoát.
            Box(
                modifier = Modifier.weight(1f).fillMaxWidth().testTag("main_empty_state"),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(horizontal = MixtapeTokens.Space6)
                ) {
                    Text(
                        text = strings.emptyQueueTitle,
                        style = MixtapeTypography.bodyLarge,
                        color = MixtapeTokens.TextPrimary,
                        textAlign = TextAlign.Center
                    )
                    Text(
                        text = strings.emptyQueueBody,
                        style = MixtapeTypography.labelSmall,
                        color = MixtapeTokens.TextSecondary,
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    OutlinedButton(
                        onClick = onRefresh,
                        enabled = !isRefreshing,
                        shape = RoundedCornerShape(24.dp),
                        modifier = Modifier.testTag("main_empty_refresh_button")
                    ) {
                        if (isRefreshing) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = MixtapeTokens.AccentPrimary
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                        }
                        Text(
                            if (isRefreshing) strings.reloading else strings.reloadSuggestions,
                            style = MixtapeTypography.bodyMedium.inheritColor
                        )
                    }
                }
            }
        } else {
            PullToRefreshBox(
                isRefreshing = isRefreshing,
                onRefresh = onRefresh,
                modifier = Modifier.weight(1f).fillMaxWidth().testTag("main_pull_to_refresh")
            ) {
                LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(bottom = 80.dp),
                    modifier = Modifier.fillMaxSize().nestedScroll(bottomRefresh)
                ) {
                    item(key = "discover_quick_picks") {
                        QuickPicksSection(
                            tracks = quickPicks,
                            currentTrackId = currentTrackId,
                            isPlaying = isPlaying,
                            onPlayIndex = onPlayTrackIndex
                        )
                    }

                    if (shelfTracks.isNotEmpty()) {
                        item(key = "discover_artist_shelf") {
                            DiscoverShelf(
                                title = if (useArtistShelf && shelfArtist != null) {
                                    strings.reasonFromArtist.format(shelfArtist)
                                } else {
                                    strings.discoverForYou
                                },
                                tracks = shelfTracks,
                                currentTrackId = currentTrackId,
                                isPlaying = isPlaying,
                                onPlayTrack = { track ->
                                    val index = queue.indexOfFirst { it.id == track.id }
                                    if (index >= 0) onPlayTrackIndex(index)
                                }
                            )
                        }
                    }

                    item(key = "discover_all_header") {
                        DiscoverSectionHeader(title = strings.discoverAllSuggestions)
                    }

                    items(queue.size, key = { index -> queue[index].id }) { index ->
                        val track = queue[index]
                        DownloadAwareTrackRow(
                            track = track,
                            downloadState = downloadState,
                            isCurrentTrack = track.id == currentTrackId,
                            isPlaying = isPlaying,
                            onClick = { onPlayTrackIndex(index) },
                            onToggleLike = { onToggleLike(track) },
                            onToggleDownload = { onToggleDownload(track) },
                            onAddToPlaylist = { onAddToPlaylist(track) },
                            reason = reasons[track.id]?.let { strings.reasonLabel(it) }
                        )
                    }

                    item(key = "main_paging_footer") {
                        Box(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            // A bottom-overscroll reload happens at the BOTTOM of the
                            // list, where the top pull indicator is not visible. Show
                            // the progress here instead.
                            if (isRefreshing) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(16.dp),
                                        strokeWidth = 2.dp,
                                        color = MixtapeTokens.AccentPrimary
                                    )
                                    Text(
                                        text = strings.reloading,
                                        style = MixtapeTypography.labelSmall,
                                        color = MixtapeTokens.TextSecondary
                                    )
                                }
                            } else {
                                Text(
                                    text = if (canLoadMore) strings.pagingMore else strings.pagingEnd,
                                    style = MixtapeTypography.labelSmall,
                                    color = MixtapeTokens.TextSecondary,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Chữ cái đầu cho avatar — không tải ảnh mạng, không cần quyền. */
private fun userInitial(user: UserProfile): String =
    (user.displayName.trim().firstOrNull() ?: user.email.trim().firstOrNull())
        ?.uppercaseChar()?.toString() ?: "?"

private fun greetingFor(strings: AppStrings): String {
    val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
    return when {
        hour < 12 -> strings.discoverGreetingMorning
        hour < 18 -> strings.discoverGreetingAfternoon
        else -> strings.discoverGreetingEvening
    }
}

/**
 * Ba mức gu dạng chip cuộn ngang, thay cho segmented control kín cả chiều rộng.
 *
 * Chip cho phép thêm lựa chọn sau này (thể loại, tâm trạng) mà không phải chia
 * đều ba phần; đồng thời nhường chỗ cho phần "Chọn nhanh" ngay dưới.
 */
@Composable
private fun TasteChips(
    currentLevel: TasteLevel,
    onSelectLevel: (TasteLevel) -> Unit,
    modifier: Modifier = Modifier
) {
    val strings = LocalStrings.current
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .testTag("level_chip_row")
    ) {
        TasteLevel.values().forEach { level ->
            val selected = level == currentLevel
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .clip(RoundedCornerShape(18.dp))
                    .background(if (selected) MixtapeTokens.BgRaised else Color.Transparent)
                    .border(
                        1.dp,
                        if (selected) Color.Transparent else MixtapeTokens.BgRaised,
                        RoundedCornerShape(18.dp)
                    )
                    .clickable { onSelectLevel(level) }
                    .padding(horizontal = 13.dp, vertical = 8.dp)
                    .testTag("level_chip_${level.name}")
            ) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(if (selected) MixtapeTokens.AccentPrimary else MixtapeTokens.TextDisabled)
                )
                Spacer(modifier = Modifier.width(7.dp))
                Text(
                    text = strings.tasteLabel(level),
                    style = MixtapeTypography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = if (selected) MixtapeTokens.TextPrimary else MixtapeTokens.TextSecondary
                )
            }
        }
    }
}

/** Tiêu đề một nhóm trên Discover; giữ cùng nhịp với các shelf của app lớn. */
@Composable
private fun DiscoverSectionHeader(title: String) {
    Text(
        text = title,
        style = MixtapeTypography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
        color = MixtapeTokens.TextPrimary,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = MixtapeTokens.Space4, vertical = 10.dp)
    )
}

/**
 * Lưới 2×4 "Chọn nhanh": tám bài đầu của hàng đợi, bấm là phát ngay.
 *
 * Dùng Row/Column thay vì LazyVerticalGrid vì lưới này nằm trong một LazyColumn;
 * lồng hai vùng cuộn cùng chiều sẽ làm cử chỉ kéo bị giành giật.
 */
@Composable
private fun QuickPicksSection(
    tracks: List<Track>,
    currentTrackId: String?,
    isPlaying: Boolean,
    onPlayIndex: (Int) -> Unit
) {
    val strings = LocalStrings.current
    if (tracks.isEmpty()) return

    Column(modifier = Modifier.fillMaxWidth().testTag("discover_quick_picks")) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = MixtapeTokens.Space4, vertical = 6.dp)
        ) {
            Text(
                text = strings.discoverQuickPicks,
                style = MixtapeTypography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                color = MixtapeTokens.TextPrimary
            )
        }

        Column(
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.padding(horizontal = MixtapeTokens.Space4)
        ) {
            tracks.chunked(4).forEachIndexed { rowIndex, row ->
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    row.forEachIndexed { columnIndex, track ->
                        QuickPickTile(
                            track = track,
                            index = rowIndex * 4 + columnIndex,
                            isCurrent = track.id == currentTrackId,
                            isPlaying = isPlaying,
                            onPlay = onPlayIndex,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    repeat(4 - row.size) {
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

@Composable
private fun QuickPickTile(
    track: Track,
    index: Int,
    isCurrent: Boolean,
    isPlaying: Boolean,
    onPlay: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clickable { onPlay(index) }
            .testTag("quick_pick_${track.id}")
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(10.dp))
                .background(MixtapeTokens.BgSurface)
        ) {
            TrackArtwork(track = track, modifier = Modifier.fillMaxSize())

            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(6.dp)
                    .size(26.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.55f))
            ) {
                Icon(
                    imageVector = if (isCurrent && isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                    contentDescription = if (isCurrent && isPlaying) LocalStrings.current.pause else LocalStrings.current.play,
                    tint = Color.White,
                    modifier = Modifier.size(14.dp)
                )
            }
        }

        Spacer(modifier = Modifier.height(7.dp))
        Text(
            text = track.title,
            style = MixtapeTypography.labelSmall.copy(
                fontWeight = FontWeight.SemiBold,
                fontSize = 12.5.sp,
                lineHeight = 16.sp
            ),
            color = if (isCurrent) MixtapeTokens.AccentPrimary else MixtapeTokens.TextPrimary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = track.artist.ifBlank { track.album },
            style = MixtapeTypography.labelSmall,
            color = MixtapeTokens.TextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/** Shelf ngang các bài cùng một lý do; artwork là điểm nhấn, không phải danh sách. */
@Composable
private fun DiscoverShelf(
    title: String,
    tracks: List<Track>,
    currentTrackId: String?,
    isPlaying: Boolean,
    onPlayTrack: (Track) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth().testTag("discover_shelf")) {
        DiscoverSectionHeader(title = title)
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(horizontal = MixtapeTokens.Space4),
            modifier = Modifier.fillMaxWidth()
        ) {
            items(tracks, key = { it.id }) { track ->
                ShelfTrackCard(
                    track = track,
                    isCurrent = track.id == currentTrackId,
                    isPlaying = isPlaying,
                    onClick = { onPlayTrack(track) }
                )
            }
        }
    }
}

@Composable
private fun ShelfTrackCard(
    track: Track,
    isCurrent: Boolean,
    isPlaying: Boolean,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .width(138.dp)
            .clickable(onClick = onClick)
            .testTag("shelf_card_${track.id}")
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(12.dp))
                .background(MixtapeTokens.BgSurface)
        ) {
            TrackArtwork(track = track, modifier = Modifier.fillMaxSize())
            if (isCurrent) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(7.dp)
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.58f))
                ) {
                    Icon(
                        imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                        contentDescription = if (isPlaying) LocalStrings.current.pause else LocalStrings.current.play,
                        tint = Color.White,
                        modifier = Modifier.size(15.dp)
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = track.title,
            style = MixtapeTypography.labelSmall.copy(
                fontWeight = FontWeight.SemiBold,
                fontSize = 13.sp,
                lineHeight = 17.sp
            ),
            color = if (isCurrent) MixtapeTokens.AccentPrimary else MixtapeTokens.TextPrimary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = track.artist.ifBlank { track.album },
            style = MixtapeTypography.labelSmall,
            color = MixtapeTokens.TextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun TrackArtwork(track: Track, modifier: Modifier = Modifier) {
    if (!track.artworkUrl.isNullOrBlank()) {
        AsyncImage(
            model = track.artworkUrl,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = modifier
        )
    } else {
        Box(
            contentAlignment = Alignment.Center,
            modifier = modifier.background(MixtapeTokens.BgSurface)
        ) {
            Icon(
                imageVector = Icons.Default.MusicNote,
                contentDescription = null,
                tint = MixtapeTokens.AccentPrimary,
                modifier = Modifier.size(24.dp)
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun OfflineNotice(
    isRetrying: Boolean,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier
) {
    val strings = LocalStrings.current

    // Nằm trong PullToRefreshBox để thao tác "kéo xuống từ đầu danh sách" vẫn dùng
    // được khi đang offline — người dùng không phải thoát ra vào lại app.
    PullToRefreshBox(
        isRefreshing = isRetrying,
        onRefresh = onRetry,
        modifier = modifier.testTag("main_offline_state")
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = MixtapeTokens.Space6),
            contentAlignment = Alignment.Center
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.WifiOff,
                    contentDescription = null,
                    tint = MixtapeTokens.TextSecondary,
                    modifier = Modifier.size(40.dp)
                )
                Text(
                    text = strings.offlineTitle,
                    style = MixtapeTypography.bodyLarge,
                    color = MixtapeTokens.TextPrimary,
                    textAlign = TextAlign.Center
                )
                Text(
                    text = strings.offlineBody,
                    style = MixtapeTypography.labelSmall,
                    color = MixtapeTokens.TextSecondary,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(4.dp))
                OutlinedButton(
                    onClick = onRetry,
                    enabled = !isRetrying,
                    shape = RoundedCornerShape(24.dp),
                    modifier = Modifier.testTag("main_offline_retry_button")
                ) {
                    if (isRetrying) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = MixtapeTokens.AccentPrimary
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                    }
                    Text(
                        if (isRetrying) strings.retrying else strings.retry,
                        style = MixtapeTypography.bodyMedium.inheritColor
                    )
                }
            }
        }
    }
}

@Composable
fun LibraryScreen(
    likedTracks: List<Track>,
    playlists: List<Playlist>,
    downloadedTracks: List<Track> = emptyList(),
    downloadState: DownloadUiState = DownloadUiState.Empty,
    currentTrackId: String?,
    isPlaying: Boolean,
    onPlayTrack: (Track) -> Unit,
    onToggleLike: (Track) -> Unit,
    onToggleDownload: (Track) -> Unit = {},
    onOpenPlaylist: (Playlist) -> Unit,
    onCreatePlaylist: (String) -> Unit,
    onAddToPlaylist: ((Track) -> Unit)? = null,
    /**
     * Quay lại Settings. Thư viện không còn là tab dưới đáy nên phải có đường về —
     * nếu không, mở từ Settings xong là mắc kẹt, chỉ thoát được bằng nút Back hệ thống.
     */
    onBack: (() -> Unit)? = null
) {
    val strings = LocalStrings.current
    var selectedTab by remember { mutableIntStateOf(0) }
    var showCreateDialog by remember { mutableStateOf(false) }

    Column(modifier = Modifier.fillMaxSize().testTag("screen_library")) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth().padding(horizontal = MixtapeTokens.Space4, vertical = 12.dp)
        ) {
            if (onBack != null) {
                IconButton(onClick = onBack, modifier = Modifier.size(40.dp).testTag("library_back")) {
                    Icon(
                        Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = strings.close,
                        tint = MixtapeTokens.TextPrimary
                    )
                }
                Spacer(modifier = Modifier.width(4.dp))
            }
            Text(
                text = strings.libraryTitle,
                style = MixtapeTypography.titleLarge.copy(fontSize = 24.sp),
                color = MixtapeTokens.TextPrimary,
                modifier = Modifier.weight(1f)
            )
            if (selectedTab == 1) {
                IconButton(onClick = { showCreateDialog = true }, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Default.Add, contentDescription = strings.createPlaylistTitle, tint = MixtapeTokens.AccentPrimary)
                }
            }
        }

        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = MixtapeTokens.Space4, vertical = 4.dp)
        ) {
            val tabs = listOf(
                strings.tabLiked.format(likedTracks.size),
                strings.tabPlaylists.format(playlists.size),
                strings.tabDownloads.format(downloadedTracks.size)
            )
            tabs.forEachIndexed { index, title ->
                FilterChip(
                    selected = selectedTab == index,
                    onClick = { selectedTab = index },
                    label = {
                        Text(
                            text = title,
                            // `inheritColor`: xem ghi chú ở chip lọc của màn Search —
                            // màu ghi trong TextStyle sẽ thắng màu của chip.
                            style = MixtapeTypography.bodyMedium.inheritColor
                        )
                    },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MixtapeTokens.AccentPrimary,
                        selectedLabelColor = Color.White
                    ),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.height(48.dp)
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        if (selectedTab == 0) {
            if (likedTracks.isEmpty()) {
                EmptyPlaceholder(strings.emptyLikedTitle, strings.emptyLikedBody)
            } else {
                LazyColumn(contentPadding = PaddingValues(bottom = 80.dp)) {
                    items(likedTracks, key = { it.id }) { track ->
                        DownloadAwareTrackRow(
                            track = track,
                            downloadState = downloadState,
                            isCurrentTrack = track.id == currentTrackId,
                            isPlaying = isPlaying,
                            onClick = { onPlayTrack(track) },
                            onToggleLike = { onToggleLike(track) },
                            onToggleDownload = { onToggleDownload(track) },
                            onAddToPlaylist = onAddToPlaylist?.let { cb -> { cb(track) } }
                        )
                    }
                }
            }
        } else if (selectedTab == 1) {
            if (playlists.isEmpty()) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                    modifier = Modifier.fillMaxWidth().padding(32.dp)
                ) {
                    EmptyPlaceholder(
                        title = strings.emptyPlaylistsTitle,
                        subtitle = strings.emptyPlaylistsBody
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Button(
                        onClick = { showCreateDialog = true },
                        colors = ButtonDefaults.buttonColors(containerColor = MixtapeTokens.AccentPrimary),
                        shape = RoundedCornerShape(20.dp)
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(strings.createFirstPlaylist)
                    }
                }
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(horizontal = MixtapeTokens.Space4, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.padding(bottom = 80.dp)
                ) {
                    items(playlists, key = { it.id }) { playlist ->
                        Card(
                            colors = CardDefaults.cardColors(containerColor = MixtapeTokens.BgSurface),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth().clickable { onOpenPlaylist(playlist) }
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(12.dp)) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier.size(52.dp).clip(RoundedCornerShape(8.dp)).background(MixtapeTokens.BgRaised)
                                ) {
                                    Icon(Icons.Default.QueueMusic, contentDescription = null, tint = MixtapeTokens.AccentPrimary, modifier = Modifier.size(28.dp))
                                }
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(playlist.title, style = MixtapeTypography.bodyLarge.copy(fontWeight = FontWeight.SemiBold))
                                    Spacer(modifier = Modifier.height(2.dp))
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Default.Lock, contentDescription = null, tint = MixtapeTokens.TextSecondary, modifier = Modifier.size(12.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text(strings.privatePlaylist, style = MixtapeTypography.labelSmall, color = MixtapeTokens.TextSecondary)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        } else {
            if (downloadedTracks.isEmpty()) {
                EmptyPlaceholder(strings.emptyDownloadsTitle, strings.emptyDownloadsBody)
            } else {
                val totalMb = "%.1f".format(downloadedTracks.sumOf { it.fileSizeBytes }.toDouble() / (1024 * 1024))
                LazyColumn(contentPadding = PaddingValues(bottom = 80.dp)) {
                    item(key = "downloads_summary") {
                        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = MixtapeTokens.Space4, vertical = 8.dp)) {
                            Text(
                                text = strings.downloadsSummary.format(downloadedTracks.size, totalMb),
                                style = MixtapeTypography.labelSmall,
                                color = MixtapeTokens.TextSecondary,
                                modifier = Modifier.testTag("downloads_summary")
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            // Nói rõ tệp nằm ở đâu để người dùng mở được bằng ứng dụng
                            // quản lý tệp hoặc app nhạc khác, không chỉ trong app này.
                            Text(
                                text = strings.downloadsLocation,
                                style = MixtapeTypography.labelSmall,
                                color = MixtapeTokens.TextSecondary,
                                modifier = Modifier.testTag("downloads_location_hint")
                            )
                        }
                    }
                    items(downloadedTracks, key = { it.id }) { track ->
                        DownloadAwareTrackRow(
                            track = track,
                            downloadState = downloadState,
                            isCurrentTrack = track.id == currentTrackId,
                            isPlaying = isPlaying,
                            onClick = { onPlayTrack(track) },
                            onToggleLike = { onToggleLike(track) },
                            onToggleDownload = { onToggleDownload(track) },
                            onAddToPlaylist = onAddToPlaylist?.let { cb -> { cb(track) } }
                        )
                    }
                }
            }
        }
    }

    if (showCreateDialog) {
        CreatePlaylistDialog(onCreate = { onCreatePlaylist(it); showCreateDialog = false }, onDismiss = { showCreateDialog = false })
    }
}

@Composable
fun PlaylistDetailScreen(
    playlist: Playlist?,
    tracks: List<Track>,
    currentTrackId: String?,
    isPlaying: Boolean,
    onBack: () -> Unit,
    onPlayTrack: (Track) -> Unit,
    onRemoveTrack: (String) -> Unit,
    onToggleLike: (Track) -> Unit = {},
    downloadState: DownloadUiState = DownloadUiState.Empty,
    onToggleDownload: (Track) -> Unit = {}
) {
    val strings = LocalStrings.current
    if (playlist == null) return

    Column(modifier = Modifier.fillMaxSize().testTag("screen_playlist_detail")) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(8.dp)) {
            IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = strings.back, tint = MixtapeTokens.TextPrimary)
            }
            Text(strings.playlistDetailTitle, style = MixtapeTypography.titleLarge, color = MixtapeTokens.TextPrimary)
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().padding(horizontal = MixtapeTokens.Space4, vertical = 8.dp)
                .background(MixtapeTokens.BgSurface, RoundedCornerShape(16.dp)).padding(16.dp)
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.size(64.dp).clip(RoundedCornerShape(12.dp)).background(MixtapeTokens.AccentPrimary.copy(alpha = 0.2f))
            ) {
                Icon(Icons.Default.QueueMusic, contentDescription = null, tint = MixtapeTokens.AccentPrimary, modifier = Modifier.size(32.dp))
            }
            Spacer(modifier = Modifier.width(16.dp))
            Column {
                Text(playlist.title, style = MixtapeTypography.titleLarge)
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = strings.playlistMeta.format(tracks.size),
                    style = MixtapeTypography.labelSmall,
                    color = MixtapeTokens.TextSecondary
                )
            }
        }

        LazyColumn(contentPadding = PaddingValues(bottom = 80.dp), modifier = Modifier.weight(1f)) {
            items(tracks, key = { it.id }) { track ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    DownloadAwareTrackRow(
                        track = track,
                        downloadState = downloadState,
                        isCurrentTrack = track.id == currentTrackId,
                        isPlaying = isPlaying,
                        onClick = { onPlayTrack(track) },
                        onToggleLike = { onToggleLike(track) },
                        onToggleDownload = { onToggleDownload(track) },
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = { onRemoveTrack(track.id) }, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Default.Delete, contentDescription = strings.removeTrack, tint = MixtapeTokens.TextDisabled)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchScreen(
    query: String,
    onQueryChange: (String) -> Unit,
    candidatePool: List<Track>,
    currentTrackId: String?,
    isPlaying: Boolean,
    onPlayTrack: (Track) -> Unit,
    onToggleLike: (Track) -> Unit,
    onAddToPlaylist: ((Track) -> Unit)? = null,
    downloadState: DownloadUiState = DownloadUiState.Empty,
    onToggleDownload: (Track) -> Unit = {},
    /** Kết quả tìm trên YouTube, đã lọc theo [filter]. */
    youtubeResults: List<Track> = emptyList(),
    isSearchingYouTube: Boolean = false,
    /** Đang nạp thêm một trang kết quả (cuộn tới cuối danh sách). */
    isLoadingMoreYouTube: Boolean = false,
    /** Còn trang kế để nạp hay đã hết kết quả. */
    hasMoreYouTube: Boolean = false,
    /** Gọi khi cuộn gần cuối danh sách kết quả YouTube. */
    onLoadMoreYouTube: () -> Unit = {},
    /** Thông báo lỗi / rỗng của tìm kiếm YouTube. */
    youtubeMessage: String? = null,
    /** Loại kết quả đang chọn. */
    filter: SearchFilter = SearchFilter.SONG,
    onSelectFilter: (SearchFilter) -> Unit = {},
    /** Cụm từ đã tìm trước đó (lưu trên máy, không gửi lên mạng). */
    recentQueries: List<String> = emptyList(),
    onClearRecent: () -> Unit = {},
    /** Gọi khi người dùng gõ xong và muốn tìm — dùng cho phím Search trên bàn phím. */
    onSubmitQuery: () -> Unit = {}
) {
    val strings = LocalStrings.current

    // Kho trong máy vẫn lọc cục bộ được, nên giữ lại: nó trả kết quả tức thì trong
    // khi kết quả YouTube còn đang bay về. Nhưng nó chỉ là **phần phụ** — nguồn chính
    // bây giờ là YouTube, và kết quả YouTube nằm ở mục riêng bên dưới.
    val filtered = remember(query, candidatePool) {
        if (query.isBlank()) emptyList()
        else candidatePool.filter {
            it.title.contains(query, ignoreCase = true) || it.artist.contains(query, ignoreCase = true)
        }
    }

    Column(modifier = Modifier.fillMaxSize().testTag("screen_search")) {
        OutlinedTextField(
            value = query,
            onValueChange = onQueryChange,
            placeholder = { Text(strings.searchPlaceholder, color = MixtapeTokens.TextSecondary) },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = MixtapeTokens.TextSecondary) },
            trailingIcon = {
                if (query.isNotBlank()) {
                    IconButton(onClick = { onQueryChange("") }) {
                        Icon(Icons.Default.Clear, contentDescription = strings.close, tint = MixtapeTokens.TextSecondary)
                    }
                }
            },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { onSubmitQuery() }),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = MixtapeTokens.BgSurface,
                unfocusedContainerColor = MixtapeTokens.BgSurface,
                focusedBorderColor = MixtapeTokens.AccentPrimary,
                unfocusedBorderColor = MixtapeTokens.BgRaised
            ),
            shape = RoundedCornerShape(24.dp),
            modifier = Modifier.fillMaxWidth().padding(horizontal = MixtapeTokens.Space4, vertical = 8.dp).testTag("search_text_input")
        )

        // Hai chip lọc, không phải bốn: album và nghệ sĩ trả về dòng không có `videoId`
        // nên bấm vào không phát được gì. Thà thiếu một chip còn hơn một chip dẫn tới
        // danh sách mà mọi dòng đều là ngõ cụt.
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = MixtapeTokens.Space4, vertical = 4.dp)
        ) {
            SearchFilter.entries.forEach { option ->
                val selected = option == filter
                FilterChip(
                    selected = selected,
                    onClick = { onSelectFilter(option) },
                    enabled = query.isNotBlank(),
                    label = {
                        Text(
                            text = when (option) {
                                SearchFilter.SONG -> strings.searchChipSongs
                                SearchFilter.VIDEO -> strings.searchChipVideos
                            },
                            // `inheritColor`: `MixtapeTypography.labelSmall` mang sẵn
                            // `color = textSecondary`, và màu đó **thắng** mọi màu chip
                            // đặt. Bỏ màu tường minh để chip tự quyết cả bốn trạng thái
                            // (chọn / không chọn / vô hiệu hoá / hover).
                            style = MixtapeTypography.labelSmall.inheritColor
                        )
                    },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MixtapeTokens.AccentPrimary,
                        // Nhãn phải là màu sáng: `BgBase` là nền gần đen, đặt trên
                        // AccentPrimary thì gần như không đọc được — đúng lỗi thấy
                        // trên máy ảo ở chip "Bài hát" đang chọn.
                        selectedLabelColor = Color.White,
                        labelColor = MixtapeTokens.TextSecondary,
                        disabledLabelColor = MixtapeTokens.TextSecondary.copy(alpha = 0.4f),
                        disabledContainerColor = Color.Transparent
                    ),
                    modifier = Modifier.testTag("search_filter_" + option.name.lowercase())
                )
            }
        }

        if (youtubeMessage != null && !isSearchingYouTube) {
            Text(
                text = youtubeMessage,
                style = MixtapeTypography.labelSmall,
                color = MixtapeTokens.StateWarn,
                modifier = Modifier
                    .padding(horizontal = MixtapeTokens.Space4, vertical = 4.dp)
                    .testTag("search_youtube_message")
            )
        }

        when {
            query.isBlank() && recentQueries.isNotEmpty() -> RecentSearches(
                queries = recentQueries,
                title = strings.searchRecentTitle,
                clearLabel = strings.searchClearRecent,
                onPick = onQueryChange,
                onClear = onClearRecent
            )

            query.isBlank() -> EmptyPlaceholder(strings.searchEmptyTitle, strings.searchEmptyBody)

            else -> {
                val listState = rememberLazyListState()

                // Nạp trang kế khi người dùng cuộn tới gần cuối. Ngưỡng 3 dòng để
                // trang mới về trước khi người dùng chạm đáy — chờ tới đáy thật thì
                // luôn có một khoảng trống nhìn thấy được.
                //
                // `hasMoreYouTube` chặn vòng lặp khi YouTube đã báo hết. Nhưng nó
                // **không đủ**: một trang chỉ trả về bài trùng thì danh sách không dài
                // thêm, "gần cuối" vẫn đúng, và màn hình gọi lại ngay khi cờ tải vừa hạ
                // — vòng request vô hạn, cuối cùng treo main thread. Vì vậy còn một
                // chốt theo **mốc cuối danh sách**: mỗi mốc chỉ được dùng một lần, nên
                // muốn tải tiếp thì danh sách phải thật sự dài ra.
                var loadedTail by remember { mutableStateOf<String?>(null) }
                val nearEnd by remember {
                    derivedStateOf {
                        val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
                        val total = listState.layoutInfo.totalItemsCount
                        total > 0 && lastVisible >= total - 3
                    }
                }
                val tailKey = youtubeResults.lastOrNull()?.id
                LaunchedEffect(nearEnd, hasMoreYouTube, isLoadingMoreYouTube, tailKey) {
                    if (!nearEnd || !hasMoreYouTube || isLoadingMoreYouTube) return@LaunchedEffect
                    if (tailKey == null || tailKey == loadedTail) return@LaunchedEffect
                    loadedTail = tailKey
                    onLoadMoreYouTube()
                }

                LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(bottom = 80.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    // Kho trong máy: khớp tức thì, không cần chờ mạng.
                    items(filtered, key = { it.id }) { track ->
                        DownloadAwareTrackRow(
                            track = track,
                            downloadState = downloadState,
                            isCurrentTrack = track.id == currentTrackId,
                            isPlaying = isPlaying,
                            onClick = { onPlayTrack(track) },
                            onToggleLike = { onToggleLike(track) },
                            onToggleDownload = { onToggleDownload(track) },
                            onAddToPlaylist = onAddToPlaylist?.let { cb -> { cb(track) } }
                        )
                    }

                    if (isSearchingYouTube) {
                        item(key = "search_loading") {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = MixtapeTokens.Space4, vertical = 16.dp)
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = MixtapeTokens.AccentPrimary
                                )
                                Text(
                                    text = strings.searchYouTubeSearching,
                                    style = MixtapeTypography.labelSmall,
                                    color = MixtapeTokens.TextSecondary
                                )
                            }
                        }
                    }

                    if (youtubeResults.isNotEmpty()) {
                        item(key = "youtube_header") {
                            Text(
                                text = strings.searchYouTubeTitle,
                                style = MixtapeTypography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = MixtapeTokens.AccentPrimary,
                                modifier = Modifier.padding(
                                    start = MixtapeTokens.Space4,
                                    end = MixtapeTokens.Space4,
                                    top = 16.dp,
                                    bottom = 4.dp
                                )
                            )
                        }
                        items(youtubeResults, key = { it.id }) { track ->
                            DownloadAwareTrackRow(
                                track = track,
                                downloadState = downloadState,
                                isCurrentTrack = track.id == currentTrackId,
                                isPlaying = isPlaying,
                                onClick = { onPlayTrack(track) },
                                onToggleLike = { onToggleLike(track) },
                                onToggleDownload = { onToggleDownload(track) },
                                onAddToPlaylist = onAddToPlaylist?.let { cb -> { cb(track) } }
                            )
                        }

                        // Chân danh sách: nói rõ đang tải thêm hay đã hết, thay vì
                        // im lặng để người dùng tưởng app treo.
                        item(key = "youtube_footer") {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 16.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                if (isLoadingMoreYouTube) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(16.dp),
                                            strokeWidth = 2.dp,
                                            color = MixtapeTokens.AccentPrimary
                                        )
                                        Text(
                                            text = strings.searchLoadingMore,
                                            style = MixtapeTypography.labelSmall,
                                            color = MixtapeTokens.TextSecondary
                                        )
                                    }
                                } else if (!hasMoreYouTube) {
                                    Text(
                                        text = strings.searchAllResultsShown,
                                        style = MixtapeTypography.labelSmall,
                                        color = MixtapeTokens.TextSecondary
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Danh sách cụm từ đã tìm gần đây — bấm là điền lại vào ô search. */
@Composable
private fun RecentSearches(
    queries: List<String>,
    title: String,
    clearLabel: String,
    onPick: (String) -> Unit,
    onClear: () -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth().testTag("search_recent_block")) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = MixtapeTokens.Space4, end = MixtapeTokens.Space2, top = 8.dp)
        ) {
            Text(
                text = title,
                style = MixtapeTypography.labelSmall.copy(fontWeight = FontWeight.Bold),
                color = MixtapeTokens.TextSecondary,
                modifier = Modifier.weight(1f)
            )
            TextButton(onClick = onClear, modifier = Modifier.testTag("search_clear_recent")) {
                Text(clearLabel, style = MixtapeTypography.labelSmall, color = MixtapeTokens.AccentPrimary)
            }
        }

        LazyColumn(contentPadding = PaddingValues(bottom = 80.dp)) {
            items(queries, key = { it }) { text ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onPick(text) }
                        .padding(horizontal = MixtapeTokens.Space4, vertical = 12.dp)
                ) {
                    Icon(
                        Icons.Default.Search,
                        contentDescription = null,
                        tint = MixtapeTokens.TextSecondary,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Text(
                        text = text,
                        style = MixtapeTypography.bodyMedium,
                        color = MixtapeTokens.TextPrimary,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable
fun LocalMusicScreen(
    localTracks: List<Track>,
    currentTrackId: String?,
    isPlaying: Boolean,
    onPlayTrack: (Track) -> Unit,
    onToggleLike: (Track) -> Unit = {},
    onAddToPlaylist: ((Track) -> Unit)? = null,
    onScanMusic: () -> Unit,
    onBack: () -> Unit,
    hasAudioPermission: Boolean = true,
    isScanning: Boolean = false,
    errorMessage: String? = null,
    onOpenPermissionSettings: () -> Unit = {}
) {
    val strings = LocalStrings.current

    Column(modifier = Modifier.fillMaxSize().testTag("screen_local_music")) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(8.dp)) {
            IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = strings.back, tint = MixtapeTokens.TextPrimary)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(strings.localTitle, style = MixtapeTypography.titleLarge)
                Text(
                    if (!hasAudioPermission) strings.localNoPermission
                    else if (isScanning) strings.localScanning
                    else strings.localFound.format(localTracks.size),
                    style = MixtapeTypography.labelSmall,
                    color = MixtapeTokens.TextSecondary
                )
            }
            IconButton(
                onClick = onScanMusic,
                enabled = !isScanning || !hasAudioPermission,
                modifier = Modifier.size(48.dp).testTag("local_scan_button")
            ) {
                Icon(Icons.Default.Refresh, contentDescription = strings.scanAgain, tint = MixtapeTokens.AccentPrimary)
            }
        }

        errorMessage?.let {
            Text(
                it,
                style = MixtapeTypography.bodyMedium,
                color = MixtapeTokens.TextPrimary,
                modifier = Modifier.fillMaxWidth().padding(16.dp).testTag("local_audio_error")
            )
        }

        if (!hasAudioPermission) {
            Column(modifier = Modifier.fillMaxWidth().padding(20.dp).testTag("local_permission_required")) {
                Text(strings.localPermissionBody)
                Spacer(Modifier.height(12.dp))
                Button(onClick = onScanMusic) { Text(strings.grantAudioPermission) }
                TextButton(onClick = onOpenPermissionSettings) { Text(strings.openAppSettings) }
            }
        } else if (isScanning && localTracks.isEmpty()) {
            Box(modifier = Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = MixtapeTokens.AccentPrimary)
            }
        } else if (localTracks.isEmpty()) {
            EmptyPlaceholder(strings.localEmptyTitle, strings.localEmptyBody)
        } else {
            LazyColumn(contentPadding = PaddingValues(bottom = 80.dp), modifier = Modifier.weight(1f)) {
                items(localTracks, key = { it.id }) { track ->
                    TrackRow(
                        track = track,
                        isCurrentTrack = track.id == currentTrackId,
                        isPlaying = isPlaying,
                        onClick = { onPlayTrack(track) },
                        onToggleLike = { onToggleLike(track) },
                        onToggleDownload = {},
                        onAddToPlaylist = onAddToPlaylist?.let { cb -> { cb(track) } }
                    )
                }
            }
        }
    }
}

@Composable
fun SettingsScreen(
    user: UserProfile?,
    themeMode: AppThemeMode,
    language: AppLanguage,
    onSelectTheme: (AppThemeMode) -> Unit,
    onSelectLanguage: (AppLanguage) -> Unit,
    onOpenProfile: () -> Unit,
    onOpenLocalMusic: () -> Unit,
    /** Đã lưu cookie phiên YouTube hay chưa. */
    youtubeConnected: Boolean = false,
    onConnectYouTube: () -> Unit = {},
    onDisconnectYouTube: () -> Unit = {},
    onResetOnboarding: () -> Unit,
    hapticsEnabled: Boolean = true,
    onToggleHaptics: (Boolean) -> Unit = {}
) {
    val strings = LocalStrings.current

    LazyColumn(
        contentPadding = PaddingValues(horizontal = MixtapeTokens.Space4, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize().testTag("screen_settings")
    ) {
        item {
            Text(
                text = strings.settingsTitle,
                style = MixtapeTypography.titleLarge.copy(fontSize = 24.sp),
                modifier = Modifier.padding(bottom = 4.dp)
            )
        }

        // Một thẻ duy nhất cho tài khoản. Trước đây tách làm hai: thẻ hồ sơ ở trên và
        // một thẻ "Connect YouTube" riêng ở dưới, khiến người dùng phải hiểu hai thứ
        // khác nhau là gì. Trên thực tế đăng nhập Google trong app này **chính là**
        // phiên YouTube — không có tài khoản onsu riêng. Gộp lại thì chỉ còn một chỗ
        // để xem mình đang là ai và một chỗ để đăng nhập/ngắt kết nối.
        item {
            AccountCard(
                user = user,
                youtubeConnected = youtubeConnected,
                onOpenProfile = onOpenProfile,
                onConnectYouTube = onConnectYouTube,
                onDisconnectYouTube = onDisconnectYouTube
            )
        }

        item {
            SectionLabel(strings.preferencesLabel)
        }

        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MixtapeTokens.BgSurface),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = strings.languageLabel,
                        style = MixtapeTypography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                        color = MixtapeTokens.TextPrimary
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        SettingChoice(
                            label = strings.languageEnglish,
                            selected = language == AppLanguage.ENGLISH,
                            onClick = { onSelectLanguage(AppLanguage.ENGLISH) },
                            modifier = Modifier.weight(1f).testTag("language_english")
                        )
                        SettingChoice(
                            label = strings.languageVietnamese,
                            selected = language == AppLanguage.VIETNAMESE,
                            onClick = { onSelectLanguage(AppLanguage.VIETNAMESE) },
                            modifier = Modifier.weight(1f).testTag("language_vietnamese")
                        )
                    }

                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = 16.dp),
                        color = MixtapeTokens.BgRaised
                    )

                    Text(
                        text = strings.themeLabel,
                        style = MixtapeTypography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                        color = MixtapeTokens.TextPrimary
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        SettingChoice(
                            label = strings.themeDark,
                            selected = themeMode == AppThemeMode.DARK,
                            onClick = { onSelectTheme(AppThemeMode.DARK) },
                            modifier = Modifier.weight(1f).testTag("theme_dark")
                        )
                        SettingChoice(
                            label = strings.themeLight,
                            selected = themeMode == AppThemeMode.LIGHT,
                            onClick = { onSelectTheme(AppThemeMode.LIGHT) },
                            modifier = Modifier.weight(1f).testTag("theme_light")
                        )
                    }

                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = 16.dp),
                        color = MixtapeTokens.BgRaised
                    )

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = strings.hapticsLabel,
                                style = MixtapeTypography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                                color = MixtapeTokens.TextPrimary
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = strings.hapticsBody,
                                style = MixtapeTypography.bodyMedium,
                                color = MixtapeTokens.TextSecondary
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Switch(
                            checked = hapticsEnabled,
                            onCheckedChange = onToggleHaptics,
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Color.White,
                                checkedTrackColor = MixtapeTokens.AccentPrimary,
                                uncheckedThumbColor = MixtapeTokens.TextSecondary,
                                uncheckedTrackColor = MixtapeTokens.BgRaised
                            ),
                            modifier = Modifier.testTag("haptics_toggle")
                        )
                    }
                }
            }
        }

        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MixtapeTokens.BgSurface),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth().clickable { onOpenLocalMusic() }
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(16.dp)) {
                    Icon(Icons.Default.Folder, contentDescription = null, tint = MixtapeTokens.AccentPrimary)
                    Spacer(modifier = Modifier.width(12.dp))
                    Text(
                        text = strings.manageLocalMusic,
                        style = MixtapeTypography.bodyMedium,
                        color = MixtapeTokens.TextPrimary,
                        modifier = Modifier.weight(1f)
                    )
                    Icon(Icons.Default.ChevronRight, contentDescription = null, tint = MixtapeTokens.TextSecondary)
                }
            }
        }

        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MixtapeTokens.BgSurface),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = strings.tasteSectionTitle,
                        style = MixtapeTypography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = MixtapeTokens.AccentPrimary
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = strings.tasteSectionBody,
                        style = MixtapeTypography.bodyMedium,
                        color = MixtapeTokens.TextSecondary
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Button(
                        onClick = onResetOnboarding,
                        colors = ButtonDefaults.buttonColors(containerColor = MixtapeTokens.BgRaised),
                        modifier = Modifier.fillMaxWidth().height(48.dp).testTag("reset_onboarding_button")
                    ) {
                        Icon(Icons.Default.Refresh, contentDescription = null, tint = MixtapeTokens.AccentPrimary)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(strings.redoOnboarding, color = MixtapeTokens.TextPrimary)
                    }
                }
            }
        }

        // Không còn nút "Đăng xuất Google" ở đây: nó đã nằm trong màn Hồ sơ, mở bằng
        // cách bấm vào thẻ tài khoản ở trên. Hai nút cùng một việc ở hai màn khiến
        // người dùng phải nghĩ xem chúng có khác nhau không.
    }
}

/**
 * Thẻ tài khoản duy nhất trong Settings.
 *
 * Gộp hồ sơ và phiên YouTube vì trong app này chúng là một: đăng nhập Google chính
 * là đăng nhập YouTube (cookie phiên). Bản trước tách làm hai thẻ, và thẻ "Connect
 * YouTube" lặp lại đúng thông tin vừa hiện ở thẻ trên — người dùng đọc hai lần cùng
 * một câu mà vẫn phải đoán xem có phải làm cả hai bước không.
 *
 * Thông tin hiển thị: tên, email, và một dòng trạng thái. Thiếu email là lỗi thật
 * (không phải thiếu dữ liệu để hiển thị) — hai tài khoản Google có thể cùng tên
 * hiển thị, và khi đó người dùng không biết mình đang ở tài khoản nào.
 */
@Composable
private fun AccountCard(
    user: UserProfile?,
    youtubeConnected: Boolean,
    onOpenProfile: () -> Unit,
    onConnectYouTube: () -> Unit,
    onDisconnectYouTube: () -> Unit
) {
    val strings = LocalStrings.current
    val loggedIn = user?.isLoggedIn == true
    // Tên/email của hồ sơ khách là dữ liệu giả (`Người nghe` / `guest@mixtape.local`)
    // — hiện nguyên văn thì người dùng tưởng mình đã có tài khoản trong app. Chỉ dùng
    // hồ sơ khi thật sự đã đăng nhập.
    val name = if (loggedIn) {
        user?.displayName?.takeIf { it.isNotBlank() } ?: strings.signedInAccount
    } else {
        strings.guestName
    }
    val email = if (loggedIn) user?.email?.takeIf { it.isNotBlank() } else null

    Card(
        colors = CardDefaults.cardColors(containerColor = MixtapeTokens.BgSurface),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            // Một hành động duy nhất cho mỗi trạng thái.
            //
            // Chưa đăng nhập: bấm cả hàng để đăng nhập, không thêm nút thứ hai —
            // bản trước vừa ghi "Chạm để đăng nhập" vừa có nút "Kết nối YouTube"
            // ngay dưới, mà hai thứ đó là **cùng một việc** trong app này. Người dùng
            // phải tự đoán xem chúng có khác nhau không.
            //
            // Đã đăng nhập: bấm hàng để mở Hồ sơ (đổi tài khoản, đăng xuất), còn nút
            // bên dưới để ngắt phiên YouTube — hai việc khác nhau nên tách vùng bấm.
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { if (loggedIn) onOpenProfile() else onConnectYouTube() }
                    .testTag("settings_account_card")
            ) {
                AccountAvatar(user = user, size = 48.dp)
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = name,
                        style = MixtapeTypography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                        color = MixtapeTokens.TextPrimary,
                        maxLines = 1
                    )
                    // Email thay cho câu mời đăng nhập khi đã đăng nhập; chưa có email
                    // (YouTube không trả) thì mới rơi về trạng thái.
                    Text(
                        text = email ?: if (loggedIn) {
                            strings.signedInAccount
                        } else {
                            strings.tapToSignIn
                        },
                        style = MixtapeTypography.labelSmall,
                        color = MixtapeTokens.TextSecondary,
                        maxLines = 1
                    )
                }
                Icon(Icons.Default.ChevronRight, contentDescription = null, tint = MixtapeTokens.TextSecondary)
            }

            // Khi đã đăng nhập: hiện trạng thái phiên + nút đối ứng.
            //
            // Nút **bật lại** cũng phải có, không chỉ nút ngắt: người dùng bấm "Ngắt
            // kết nối YouTube" xong mà không còn đường bật lại thì phải đăng xuất rồi
            // đăng nhập lại — một hình phạt không tương xứng với một thao tác đảo ngược
            // được.
            if (loggedIn) {
                Spacer(modifier = Modifier.height(12.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = if (youtubeConnected) {
                            strings.youtubeSignInSuccess
                        } else {
                            strings.youtubeLoginShort
                        },
                        style = MixtapeTypography.labelSmall,
                        color = if (youtubeConnected) MixtapeTokens.AccentPrimary else MixtapeTokens.TextSecondary,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    if (youtubeConnected) {
                        OutlinedButton(
                            onClick = onDisconnectYouTube,
                            shape = RoundedCornerShape(20.dp),
                            modifier = Modifier.testTag("settings_youtube_disconnect")
                        ) {
                            Text(strings.youtubeSignOutAction)
                        }
                    } else {
                        Button(
                            onClick = onConnectYouTube,
                            shape = RoundedCornerShape(20.dp),
                            modifier = Modifier.testTag("settings_youtube_connect")
                        ) {
                            Text(strings.youtubeConnectAction)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text = text,
        style = MixtapeTypography.labelSmall.copy(fontWeight = FontWeight.Bold),
        color = MixtapeTokens.TextSecondary,
        modifier = Modifier.padding(start = 4.dp, top = 4.dp)
    )
}

@Composable
private fun SettingChoice(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .height(40.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) MixtapeTokens.AccentPrimary else MixtapeTokens.BgRaised)
            .clickable { onClick() }
    ) {
        Text(
            text = label,
            style = MixtapeTypography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
            color = if (selected) Color.White else MixtapeTokens.TextSecondary,
            maxLines = 1
        )
    }
}

@Composable
private fun AccountAvatar(user: UserProfile?, size: Dp) {
    val photo = user?.photoUrl
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(MixtapeTokens.BgRaised)
            .testTag("settings_avatar")
    ) {
        when {
            user?.isLoggedIn == true && !photo.isNullOrBlank() -> AsyncImage(
                model = photo,
                contentDescription = user.displayName,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            user?.isLoggedIn == true -> Text(
                text = user.displayName.trim().take(1).uppercase().ifEmpty { "?" },
                style = MixtapeTypography.titleLarge.copy(fontWeight = FontWeight.Bold, fontSize = (size.value / 2.6).sp),
                color = MixtapeTokens.AccentPrimary
            )
            else -> Icon(
                Icons.Default.Person,
                contentDescription = null,
                tint = MixtapeTokens.AccentPrimary,
                modifier = Modifier.size(size * 0.45f)
            )
        }
    }
}

@Composable
fun ProfileScreen(
    user: UserProfile?,
    onBack: () -> Unit,
    onSignIn: () -> Unit,
    onSignOut: (() -> Unit)? = null,
    /** Đã lưu cookie phiên YouTube hay chưa — cùng một tài khoản với hồ sơ. */
    ytConnected: Boolean = false
) {
    val strings = LocalStrings.current
    val loggedIn = user?.isLoggedIn == true
    // Hồ sơ khách mang email giả (`guest@mixtape.local`); chỉ đọc khi đã đăng nhập.
    val email = if (loggedIn) user?.email?.takeIf { it.isNotBlank() } else null

    Column(modifier = Modifier.fillMaxSize().testTag("screen_profile")) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(8.dp)) {
            IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = strings.back, tint = MixtapeTokens.TextPrimary)
            }
            Text(strings.profileTitle, style = MixtapeTypography.titleLarge, color = MixtapeTokens.TextPrimary)
        }

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 24.dp)
        ) {
            AccountAvatar(user = user, size = 96.dp)
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = if (loggedIn) user?.displayName.orEmpty() else strings.guestName,
                style = MixtapeTypography.titleLarge.copy(fontSize = 24.sp, fontWeight = FontWeight.Bold),
                color = MixtapeTokens.TextPrimary,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(4.dp))
            // Email là thứ phân biệt hai tài khoản cùng tên hiển thị. Trước đây chỗ này
            // luôn rỗng vì `accountIdentity()` chỉ đọc tên kênh từ YouTube Music; giờ
            // email được lấy từ `account/account_menu` nên hiện được.
            Text(
                text = when {
                    email != null -> email
                    loggedIn -> strings.signedInAccount
                    else -> strings.notSignedIn
                },
                style = MixtapeTypography.bodyMedium,
                color = MixtapeTokens.TextSecondary,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(16.dp))
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(20.dp))
                    .background(
                        if (loggedIn && ytConnected) {
                            MixtapeTokens.AccentPrimary.copy(alpha = 0.12f)
                        } else {
                            MixtapeTokens.BgRaised
                        }
                    )
                    .padding(horizontal = 14.dp, vertical = 8.dp)
            ) {
                Text(
                    text = when {
                        loggedIn && ytConnected -> strings.accountGoogle
                        loggedIn -> strings.youtubeLoginShort
                        else -> strings.accountGuest
                    },
                    style = MixtapeTypography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = if (loggedIn && ytConnected) MixtapeTokens.AccentPrimary else MixtapeTokens.TextSecondary,
                    textAlign = TextAlign.Center
                )
            }
        }

        Spacer(modifier = Modifier.weight(1f))

        Column(
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxWidth().padding(horizontal = MixtapeTokens.Space4)
        ) {
            if (loggedIn) {
                OutlinedButton(
                    onClick = onSignIn,
                    shape = RoundedCornerShape(24.dp),
                    border = BorderStroke(1.dp, MixtapeTokens.BgRaised),
                    modifier = Modifier.fillMaxWidth().height(48.dp).testTag("profile_switch_account")
                ) {
                    Text(strings.switchAccount, color = MixtapeTokens.TextPrimary)
                }
                if (onSignOut != null) {
                    Button(
                        onClick = onSignOut,
                        colors = ButtonDefaults.buttonColors(containerColor = MixtapeTokens.BgSurface),
                        shape = RoundedCornerShape(24.dp),
                        modifier = Modifier.fillMaxWidth().height(48.dp).testTag("profile_sign_out")
                    ) {
                        Icon(Icons.Default.Clear, contentDescription = null, tint = MixtapeTokens.StateWarn)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(strings.signOutAction, color = MixtapeTokens.StateWarn)
                    }
                }
            } else {
                Button(
                    onClick = onSignIn,
                    colors = ButtonDefaults.buttonColors(containerColor = MixtapeTokens.AccentPrimary),
                    shape = RoundedCornerShape(24.dp),
                    modifier = Modifier.fillMaxWidth().height(48.dp).testTag("profile_sign_in")
                ) {
                    // Không đặt `tint`/`color` cho icon và nhãn: để nút tự cấp màu chữ
                    // (trắng khi bật, mờ khi tắt). Ghi cứng `Color.White` sẽ đè luôn màu
                    // disabled, khiến nút bị vô hiệu hoá trông như vẫn bấm được.
                    Icon(Icons.Default.Person, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(strings.continueWithGoogle, fontWeight = FontWeight.Bold)
                }
            }
        }

        Spacer(modifier = Modifier.height(32.dp))
    }
}

enum class GoogleAuthStep {
    NONE,
    VERIFY_OTP
}

/**
 * Đăng nhập bằng tài khoản Google thật.
 *
 * Luồng: Credential Manager mở bảng chọn tài khoản của hệ thống → Google trả về ID
 * token → lấy email thật trong token → (tuỳ cấu hình) dịch vụ OTP gửi mã 6 số tới
 * chính email đó.
 */
@Composable
fun GoogleAuthScreen(
    currentUser: UserProfile?,
    onSignInSuccess: (UserProfile) -> Unit,
    onGuestLogin: () -> Unit,
    onProceedToApp: () -> Unit = onGuestLogin,
    onSignOut: (() -> Unit)? = null,
    onBack: (() -> Unit)? = null,
    onGoogleSignIn: suspend () -> GoogleSignInResult = {
        GoogleSignInResult.Failed("Google Sign-In is not connected.")
    },
    /**
     * Đăng nhập bằng WebView khi chưa cấu hình OAuth Client ID.
     *
     * Hai luồng cho cùng một việc, khác nhau ở thứ thu được: OAuth trả **ID token**
     * (có email, cần Client ID trên Google Cloud); WebView trả **cookie phiên** (có
     * luôn quyền nghe theo tài khoản, không cần cấu hình gì). Thiếu Client ID mà chỉ
     * có OAuth thì nút này luôn báo lỗi, nên khi đó phải rơi về cookie — người dùng
     * vẫn đăng nhập được ngay thay vì bị chặn bởi một bước cấu hình của lập trình viên.
     */
    onWebViewSignIn: (() -> Unit)? = null,
    requireOtp: Boolean = true,
    otpService: OtpService? = null,
    otpConfigError: String? = null
) {
    val strings = LocalStrings.current
    val scrollState = rememberScrollState()
    val scope = rememberCoroutineScope()

    var authStep by remember { mutableStateOf(GoogleAuthStep.NONE) }
    var pendingAccount by remember { mutableStateOf<GoogleAccount?>(null) }
    var otpInput by remember { mutableStateOf("") }
    var otpError by remember { mutableStateOf<String?>(null) }
    var resendCountdown by remember { mutableIntStateOf(0) }
    var isSigningIn by remember { mutableStateOf(false) }
    var isSendingOtp by remember { mutableStateOf(false) }
    var isVerifying by remember { mutableStateOf(false) }
    var signInError by remember { mutableStateOf<String?>(null) }

    // Máy không có tài khoản Google nào dùng được: không tự chuyển sang Khách (sẽ che
    // lỗi cấu hình SHA-1/package), chỉ làm nổi bật nút Khách để người dùng chủ động chọn.
    var noCredential by remember { mutableStateOf(false) }

    LaunchedEffect(authStep, resendCountdown) {
        if (authStep == GoogleAuthStep.VERIFY_OTP && resendCountdown > 0) {
            kotlinx.coroutines.delay(1000L)
            resendCountdown -= 1
        }
    }

    fun sendOtp() {
        val account = pendingAccount ?: return
        val service = otpService
        if (service == null) {
            otpError = otpConfigError ?: strings.otpNotConfigured
            return
        }
        scope.launch {
            isSendingOtp = true
            otpError = null
            when (val result = service.requestCode(account.email)) {
                OtpResult.Sent -> resendCountdown = 60
                is OtpResult.Failed -> otpError = result.message
                OtpResult.Verified -> Unit
            }
            isSendingOtp = false
        }
    }

    fun startGoogleSignIn() {
        scope.launch {
            isSigningIn = true
            signInError = null
            noCredential = false
            when (val result = onGoogleSignIn()) {
                is GoogleSignInResult.Success -> {
                    if (requireOtp) {
                        pendingAccount = result.account
                        otpInput = ""
                        otpError = null
                        authStep = GoogleAuthStep.VERIFY_OTP
                        sendOtp()
                    } else {
                        // Google đã xác thực chủ tài khoản và ký ID token, nên đăng nhập
                        // được ngay. Không phụ thuộc dịch vụ gửi mail, không giới hạn
                        // số người đăng nhập — phù hợp khi demo cho nhiều tài khoản.
                        onSignInSuccess(result.account.toUserProfile())
                    }
                }
                // Người dùng tự đóng bảng chọn: ở lại màn hình đăng nhập, không làm gì.
                GoogleSignInResult.Cancelled -> Unit
                is GoogleSignInResult.Failed -> {
                    // OAuth không dùng được (thiếu Client ID, hoặc máy không có tài
                    // khoản trong Play Services) nhưng WebView thì luôn dùng được:
                    // chuyển sang đó thay vì bắt người dùng đọc một thông báo cấu hình
                    // mà họ không thể tự sửa.
                    if (onWebViewSignIn != null) {
                        onWebViewSignIn()
                    } else {
                        signInError = result.message
                        noCredential = result.noCredential
                    }
                }
            }
            isSigningIn = false
        }
    }

    fun verifyAndCompleteLogin() {
        val account = pendingAccount ?: return
        val service = otpService
        if (service == null) {
            otpError = otpConfigError ?: strings.otpNotConfigured
            return
        }
        val code = otpInput.trim()
        if (code.length != 6) {
            otpError = strings.otpLengthError
            return
        }
        scope.launch {
            isVerifying = true
            otpError = null
            when (val result = service.verifyCode(account.email, code)) {
                OtpResult.Verified -> {
                    authStep = GoogleAuthStep.NONE
                    onSignInSuccess(account.toUserProfile())
                }
                is OtpResult.Failed -> otpError = result.message
                OtpResult.Sent -> Unit
            }
            isVerifying = false
        }
    }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
            .padding(MixtapeTokens.Space4)
            .testTag("screen_auth")
    ) {
        if (onBack != null) {
            Row(modifier = Modifier.fillMaxWidth()) {
                IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = strings.back, tint = MixtapeTokens.TextPrimary)
                }
            }
        } else {
            Spacer(modifier = Modifier.height(16.dp))
        }

        Spacer(modifier = Modifier.height(16.dp))

        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.size(72.dp).background(MixtapeTokens.AccentPrimary, CircleShape)
        ) {
            Icon(Icons.Default.MusicNote, contentDescription = null, tint = Color.White, modifier = Modifier.size(40.dp))
        }

        Spacer(modifier = Modifier.height(16.dp))

        Text(strings.appName, style = MixtapeTypography.displayLarge.copy(fontSize = 32.sp, fontWeight = FontWeight.Bold))
        Text(strings.authTagline, style = MixtapeTypography.bodyMedium, color = MixtapeTokens.TextSecondary)

        Spacer(modifier = Modifier.height(28.dp))

        if (currentUser?.isLoggedIn == true) {
            Card(
                colors = CardDefaults.cardColors(containerColor = MixtapeTokens.BgSurface),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.CheckCircle, contentDescription = null, tint = MixtapeTokens.StateSuccess, modifier = Modifier.size(24.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(strings.accountVerified, style = MixtapeTypography.titleMedium, color = MixtapeTokens.StateSuccess)
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(currentUser.displayName, style = MixtapeTypography.titleLarge.copy(fontWeight = FontWeight.Bold))
                    Text(currentUser.email, style = MixtapeTypography.bodyMedium, color = MixtapeTokens.TextSecondary)

                    Spacer(modifier = Modifier.height(20.dp))

                    Button(
                        onClick = onProceedToApp,
                        colors = ButtonDefaults.buttonColors(containerColor = MixtapeTokens.AccentPrimary),
                        shape = RoundedCornerShape(24.dp),
                        modifier = Modifier.fillMaxWidth().height(48.dp).testTag("auth_proceed_button")
                    ) {
                        Text(strings.enterApp, style = MixtapeTypography.bodyLarge.copy(fontWeight = FontWeight.Bold).inheritColor)
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    Row(
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        TextButton(onClick = { startGoogleSignIn() }, enabled = !isSigningIn) {
                            Text(strings.switchAccount, color = MixtapeTokens.AccentPrimary, style = MixtapeTypography.labelMedium)
                        }
                        if (onSignOut != null) {
                            Spacer(modifier = Modifier.width(16.dp))
                            TextButton(onClick = onSignOut) {
                                Text(strings.signOutAction, color = MixtapeTokens.StateWarn, style = MixtapeTypography.labelMedium)
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(24.dp))
        } else {
            // Action 1: đăng nhập Google thật (Credential Manager, OTP tuỳ cấu hình).
            Button(
                onClick = { startGoogleSignIn() },
                enabled = !isSigningIn,
                colors = ButtonDefaults.buttonColors(containerColor = MixtapeTokens.AccentPrimary),
                shape = RoundedCornerShape(24.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("auth_google_button")
                    .semantics { contentDescription = strings.continueWithGoogle }
            ) {
                if (isSigningIn) {
                    // Nút đang bị vô hiệu hoá trong lúc chờ Google: vòng xoay phải lấy
                    // màu theo trạng thái của nút, không được ghi cứng màu trắng —
                    // ở theme sáng, nền disabled gần như trắng nên sẽ mất hút.
                    CircularProgressIndicator(
                        color = LocalContentColor.current,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(strings.openingGoogle, style = MixtapeTypography.bodyLarge.inheritColor)
                } else {
                    Icon(Icons.Default.Person, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(strings.continueWithGoogle, style = MixtapeTypography.bodyLarge.copy(fontWeight = FontWeight.Bold).inheritColor)
                }
            }

            if (signInError != null) {
                Spacer(modifier = Modifier.height(10.dp))
                Card(
                    colors = CardDefaults.cardColors(containerColor = MixtapeTokens.BgRaised),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth().testTag("auth_sign_in_error")
                ) {
                    Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.Top) {
                        Icon(Icons.Default.Warning, contentDescription = null, tint = MixtapeTokens.StateWarn, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = signInError!!,
                            style = MixtapeTypography.labelSmall,
                            color = MixtapeTokens.StateWarn
                        )
                    }
                }
            }

            // Cảnh báo cấu hình: hiện trước khi người dùng bấm, để không phải đoán
            // vì sao không có email nào tới hộp thư.
            if (requireOtp && otpConfigError != null) {
                Spacer(modifier = Modifier.height(10.dp))
                Card(
                    colors = CardDefaults.cardColors(containerColor = MixtapeTokens.BgRaised),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth().testTag("auth_otp_config_warning")
                ) {
                    Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.Top) {
                        Icon(Icons.Default.Info, contentDescription = null, tint = MixtapeTokens.StateWarn, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = strings.otpConfigWarning.format(otpConfigError),
                            style = MixtapeTypography.labelSmall,
                            color = MixtapeTokens.TextSecondary
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Action 2: chế độ Khách (dùng offline). Khi máy không có tài khoản Google,
            // nút này được làm nổi bật để người dùng thấy ngay lối đi tiếp — nhưng vẫn
            // phải tự bấm, app không tự chuyển.
            OutlinedButton(
                onClick = onGuestLogin,
                shape = RoundedCornerShape(24.dp),
                colors = if (noCredential) {
                    ButtonDefaults.outlinedButtonColors(contentColor = MixtapeTokens.AccentPrimary)
                } else {
                    ButtonDefaults.outlinedButtonColors(contentColor = MixtapeTokens.TextSecondary)
                },
                border = BorderStroke(
                    width = if (noCredential) 1.5.dp else 1.dp,
                    color = if (noCredential) MixtapeTokens.AccentPrimary else MixtapeTokens.BgRaised
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("auth_guest_button")
                    .semantics { contentDescription = strings.guestMode }
            ) {
                Text(
                    text = strings.guestMode,
                    color = if (noCredential) MixtapeTokens.AccentPrimary else MixtapeTokens.TextSecondary
                )
            }

            Spacer(modifier = Modifier.height(28.dp))

            Card(
                colors = CardDefaults.cardColors(containerColor = MixtapeTokens.BgSurface),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(modifier = Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Lock, contentDescription = null, tint = MixtapeTokens.AccentPrimary, modifier = Modifier.size(20.dp))
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = if (requireOtp) strings.privacyOtp else strings.privacyGoogle,
                        style = MixtapeTypography.bodySmall,
                        color = MixtapeTokens.TextSecondary
                    )
                }
            }
        }
    }

    // DIALOG BƯỚC 2: NHẬP VÀ XÁC THỰC MÃ OTP 6 CHỮ SỐ
    if (authStep == GoogleAuthStep.VERIFY_OTP) {
        Dialog(onDismissRequest = { authStep = GoogleAuthStep.NONE }) {
            Card(
                colors = CardDefaults.cardColors(containerColor = MixtapeTokens.BgSurface),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(20.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier.size(36.dp).background(MixtapeTokens.AccentPrimary.copy(alpha = 0.15f), CircleShape)
                        ) {
                            Icon(Icons.Default.Lock, contentDescription = null, tint = MixtapeTokens.AccentPrimary, modifier = Modifier.size(20.dp))
                        }
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(strings.otpTitle, style = MixtapeTypography.titleMedium.copy(fontWeight = FontWeight.Bold))
                    }

                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = if (isSendingOtp) strings.otpSendingTo else strings.otpSentTo,
                        style = MixtapeTypography.bodySmall,
                        color = MixtapeTokens.TextSecondary
                    )
                    Text(
                        text = pendingAccount?.email.orEmpty(),
                        style = MixtapeTypography.bodyMedium.copy(fontWeight = FontWeight.Bold),
                        color = MixtapeTokens.AccentPrimary
                    )

                    if (isSendingOtp) {
                        Spacer(modifier = Modifier.height(12.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(
                                color = MixtapeTokens.AccentPrimary,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(strings.sendingEmail, style = MixtapeTypography.labelSmall, color = MixtapeTokens.TextSecondary)
                        }
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    // 6 ô số hiển thị trực quan
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        for (i in 0 until 6) {
                            val digit = otpInput.getOrNull(i)?.toString() ?: ""
                            val isFocused = otpInput.length == i
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .background(MixtapeTokens.BgRaised, RoundedCornerShape(8.dp))
                                    .border(
                                        width = if (isFocused) 2.dp else 1.dp,
                                        color = if (isFocused) MixtapeTokens.AccentPrimary else MixtapeTokens.BgRaised,
                                        shape = RoundedCornerShape(8.dp)
                                    )
                            ) {
                                Text(
                                    text = digit,
                                    style = MixtapeTypography.titleLarge.copy(fontWeight = FontWeight.Bold),
                                    color = MixtapeTokens.TextPrimary
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    // TextField ẩn/nhập số 6 chữ số
                    OutlinedTextField(
                        value = otpInput,
                        onValueChange = {
                            if (it.length <= 6 && it.all { char -> char.isDigit() }) {
                                otpInput = it
                                otpError = null
                            }
                        },
                        placeholder = { Text(strings.otpPlaceholder, style = MixtapeTypography.bodySmall) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        isError = otpError != null,
                        supportingText = if (otpError != null) { { Text(otpError!!, color = MixtapeTokens.StateWarn) } } else null,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Spacer(modifier = Modifier.height(8.dp))

                    // Bộ đếm đếm ngược và nút gửi lại
                    Row(
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        if (resendCountdown > 0) {
                            Text(
                                text = strings.resendIn.format(resendCountdown),
                                style = MixtapeTypography.labelSmall,
                                color = MixtapeTokens.TextSecondary
                            )
                        } else {
                            TextButton(
                                onClick = { sendOtp() },
                                enabled = !isSendingOtp
                            ) {
                                Text(strings.resend, color = MixtapeTokens.AccentPrimary, style = MixtapeTypography.labelSmall)
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(16.dp))
                    Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                        TextButton(onClick = { authStep = GoogleAuthStep.NONE }) {
                            Text(strings.close, color = MixtapeTokens.TextSecondary)
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Button(
                            onClick = { verifyAndCompleteLogin() },
                            enabled = otpInput.length == 6 && !isVerifying && !isSendingOtp,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MixtapeTokens.AccentPrimary,
                                disabledContainerColor = MixtapeTokens.BgRaised
                            ),
                            modifier = Modifier.testTag("otp_confirm_button")
                        ) {
                            if (isVerifying) {
                                CircularProgressIndicator(
                                    color = LocalContentColor.current,
                                    strokeWidth = 2.dp,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(strings.checking)
                            } else {
                                Text(strings.confirmSignIn)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun CreatePlaylistDialog(onCreate: (String) -> Unit, onDismiss: () -> Unit) {
    val strings = LocalStrings.current
    var name by remember { mutableStateOf("") }

    Dialog(onDismissRequest = onDismiss) {
        Card(colors = CardDefaults.cardColors(containerColor = MixtapeTokens.BgSurface), shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(20.dp)) {
                Text(strings.createPlaylistTitle, style = MixtapeTypography.titleLarge)
                Spacer(modifier = Modifier.height(12.dp))
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    placeholder = { Text(strings.playlistName) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(16.dp))
                Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                    TextButton(onClick = onDismiss) { Text(strings.cancel, color = MixtapeTokens.TextSecondary) }
                    Spacer(modifier = Modifier.width(8.dp))
                    Button(
                        onClick = { onCreate(name) },
                        enabled = name.isNotBlank(),
                        colors = ButtonDefaults.buttonColors(containerColor = MixtapeTokens.AccentPrimary)
                    ) {
                        Text(strings.create)
                    }
                }
            }
        }
    }
}

@Composable
fun EmptyPlaceholder(title: String, subtitle: String) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = Modifier.fillMaxWidth().padding(32.dp)
    ) {
        Icon(Icons.Default.Info, contentDescription = null, tint = MixtapeTokens.TextDisabled, modifier = Modifier.size(48.dp))
        Spacer(modifier = Modifier.height(12.dp))
        Text(title, style = MixtapeTypography.titleLarge, textAlign = TextAlign.Center)
        Spacer(modifier = Modifier.height(4.dp))
        Text(subtitle, style = MixtapeTypography.bodyMedium, color = MixtapeTokens.TextSecondary, textAlign = TextAlign.Center)
    }
}

package com.onsu.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import com.onsu.ui.icons.Icons
import com.onsu.ui.icons.OnsuIcons
import androidx.compose.runtime.LaunchedEffect

import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.onsu.data.models.Playlist
import com.onsu.data.models.TasteLevel
import com.onsu.data.models.Track
import com.onsu.data.remote.LyricLine
import com.onsu.data.remote.Lyrics
import com.onsu.data.models.TrackSource
import com.onsu.game.chart.Difficulty
import com.onsu.i18n.LocalStrings
import com.onsu.i18n.difficultyLabel
import com.onsu.i18n.tasteLabel
import com.onsu.player.KaraokeMode
import com.onsu.ui.DownloadUiState
import com.onsu.ui.theme.MixtapeTokens
import com.onsu.ui.theme.MixtapeTypography
import com.onsu.ui.theme.inheritColor

@Composable
fun CharacterBubble(
    message: String,
    modifier: Modifier = Modifier
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .background(MixtapeTokens.BgSurface, RoundedCornerShape(16.dp))
            .border(1.dp, MixtapeTokens.BgRaised, RoundedCornerShape(16.dp))
            .padding(MixtapeTokens.Space3)
            .testTag("mixo_character_bubble")
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(44.dp)
                .background(MixtapeTokens.AccentPrimary, CircleShape)
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(modifier = Modifier.size(5.dp).background(Color.White, CircleShape))
                Box(modifier = Modifier.size(5.dp).background(Color.White, CircleShape))
            }
        }

        Spacer(modifier = Modifier.width(MixtapeTokens.Space3))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "Mixo",
                style = MixtapeTypography.labelSmall.copy(fontWeight = FontWeight.Bold),
                color = MixtapeTokens.AccentPrimary
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = message,
                style = MixtapeTypography.bodyMedium,
                color = MixtapeTokens.TextPrimary
            )
        }
    }
}

@Composable
fun TrackRow(
    track: Track,
    isCurrentTrack: Boolean,
    isPlaying: Boolean,
    onClick: () -> Unit,
    onToggleLike: () -> Unit,
    onToggleDownload: () -> Unit,
    onAddToPlaylist: (() -> Unit)? = null,
    isDownloading: Boolean = false,
    downloadProgress: Float = 0f,
    /** Thay chỗ của nhãn nguồn khi có — xem [DownloadAwareTrackRow.reason]. */
    reason: String? = null,
    modifier: Modifier = Modifier
) {
    val strings = LocalStrings.current
    val alpha = if (track.isPlayable) 1f else 0.45f

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .height(MixtapeTokens.TrackRowHeight)
            .clip(RoundedCornerShape(8.dp))
            .background(if (isCurrentTrack) MixtapeTokens.BgRaised else Color.Transparent)
            .clickable(enabled = track.isPlayable) { onClick() }
            .padding(horizontal = MixtapeTokens.Space4)
            .testTag("track_row_${track.id}")
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(44.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(MixtapeTokens.BgSurface)
        ) {
            if (!track.isPlayable) {
                Icon(
                    Icons.Default.Warning,
                    contentDescription = strings.unplayable,
                    tint = MixtapeTokens.StateWarn,
                    modifier = Modifier.size(24.dp)
                )
            } else if (!track.artworkUrl.isNullOrBlank()) {
                AsyncImage(
                    model = ImageRequest.Builder(LocalContext.current)
                        .data(track.artworkUrl)
                        .crossfade(true)
                        .build(),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else if (isCurrentTrack && isPlaying) {
                EqualizerIndicator()
            } else {
                Icon(
                    Icons.Default.MusicNote,
                    contentDescription = null,
                    tint = if (isCurrentTrack) MixtapeTokens.AccentPrimary else MixtapeTokens.TextSecondary,
                    modifier = Modifier.size(22.dp)
                )
            }
        }

        Spacer(modifier = Modifier.width(MixtapeTokens.Space3))

        Column(
            modifier = Modifier
                .weight(1f)
                .padding(vertical = 4.dp)
        ) {
            Text(
                text = track.title,
                style = MixtapeTypography.bodyLarge.copy(
                    fontWeight = if (isCurrentTrack) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (isCurrentTrack) MixtapeTokens.AccentPrimary else MixtapeTokens.TextPrimary.copy(alpha = alpha)
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            Spacer(modifier = Modifier.height(2.dp))

            Row(verticalAlignment = Alignment.CenterVertically) {
                // Có lý do thì lý do thay chỗ nhãn nguồn: cùng một dòng, cùng chiều
                // cao, nhưng nói được điều người dùng chưa biết thay vì lặp lại "YT".
                // Không thêm icon riêng — màu nhấn đã đủ tách nó khỏi dòng phụ thường.
                if (reason == null) {
                    SourceBadge(source = track.source)
                    Spacer(modifier = Modifier.width(6.dp))
                }
                Text(
                    text = when {
                        !track.isPlayable -> track.unplayableReason ?: strings.trackUnplayableFallback
                        // Bài vẫn phát được, nhưng YouTube chỉ phục vụ một phần.
                        track.streamWarning != null -> track.streamWarning
                        reason != null -> reason
                        else -> "${track.artist} · ${track.durationFormatted}"
                    },
                    style = MixtapeTypography.labelSmall,
                    color = when {
                        !track.isPlayable || track.streamWarning != null -> MixtapeTokens.StateWarn
                        // Lý do được tô màu nhấn: nó là thông tin về *gu của người dùng*,
                        // không phải metadata của bài, và cần đọc ra ngay khi liếc.
                        reason != null -> MixtapeTokens.AccentPrimary
                        else -> MixtapeTokens.TextSecondary
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        if (track.isPlayable) {
            IconButton(
                onClick = onToggleLike,
                modifier = Modifier.size(40.dp).testTag("like_button_${track.id}")
            ) {
                Icon(
                    imageVector = if (track.isLiked) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                    contentDescription = if (track.isLiked) strings.unlike else strings.like,
                    tint = if (track.isLiked) Color(0xFFFF3366) else MixtapeTokens.TextSecondary,
                    modifier = Modifier.size(20.dp)
                )
            }

            if (onAddToPlaylist != null) {
                IconButton(
                    onClick = onAddToPlaylist,
                    modifier = Modifier.size(40.dp).testTag("playlist_add_button_${track.id}")
                ) {
                    Icon(
                        imageVector = Icons.Default.PlaylistAdd,
                        contentDescription = strings.addToPlaylistAction,
                        tint = MixtapeTokens.TextSecondary,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }

            // Bài trong máy vốn đã nằm trên thiết bị nên không có gì để tải.
            if (track.source != TrackSource.LOCAL) {
                IconButton(
                    onClick = onToggleDownload,
                    enabled = !isDownloading,
                    modifier = Modifier.size(40.dp).testTag("download_button_${track.id}")
                ) {
                    if (isDownloading) {
                        if (downloadProgress > 0f) {
                            CircularProgressIndicator(
                                progress = { downloadProgress.coerceIn(0f, 1f) },
                                color = MixtapeTokens.AccentPrimary,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(18.dp)
                            )
                        } else {
                            CircularProgressIndicator(
                                color = MixtapeTokens.AccentPrimary,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    } else {
                        Icon(
                            imageVector = if (track.isDownloaded) Icons.Default.DownloadDone else Icons.Default.Download,
                            contentDescription = if (track.isDownloaded) {
                                strings.removeDownloadAction
                            } else {
                                strings.downloadAction
                            },
                            tint = if (track.isDownloaded) MixtapeTokens.StateSuccess else MixtapeTokens.TextSecondary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }
    }
}

/**
 * [TrackRow] đã hợp nhất trạng thái tải nhạc của bài hát.
 *
 * `queue`, `likedTracks`, kết quả tìm kiếm đều là ảnh chụp dữ liệu từ nguồn khác
 * nhau, nên cờ `isDownloaded` được áp tại chỗ hiển thị thay vì phải sửa từng danh sách.
 */
@Composable
fun DownloadAwareTrackRow(
    track: Track,
    downloadState: DownloadUiState,
    isCurrentTrack: Boolean,
    isPlaying: Boolean,
    onClick: () -> Unit,
    onToggleLike: () -> Unit,
    onToggleDownload: () -> Unit,
    onAddToPlaylist: (() -> Unit)? = null,
    /**
     * Câu giải thích vì sao bài này có mặt ("Vì bạn hay nghe Sơn Tùng").
     *
     * Chỉ truyền ở danh sách gợi ý. Ở đó mọi bài đều là YouTube, nên nhãn nguồn "YT"
     * lặp lại 20 lần mà không nói thêm gì — thay nó bằng lý do là dùng đúng chỗ trống
     * sẵn có, không phải thêm dòng và không phải tăng chiều cao hàng.
     */
    reason: String? = null,
    modifier: Modifier = Modifier
) {
    val downloaded = downloadState.isDownloaded(track.id)
    TrackRow(
        track = if (downloaded) track.copy(isDownloaded = true) else track,
        isCurrentTrack = isCurrentTrack,
        isPlaying = isPlaying,
        onClick = onClick,
        onToggleLike = onToggleLike,
        onToggleDownload = onToggleDownload,
        onAddToPlaylist = onAddToPlaylist,
        isDownloading = downloadState.isDownloading(track.id),
        downloadProgress = downloadState.progressOf(track.id) ?: 0f,
        reason = reason,
        modifier = modifier
    )
}

@Composable
fun SourceBadge(source: TrackSource) {
    val strings = LocalStrings.current

    when (source) {
        TrackSource.LOCAL -> {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .clip(CircleShape)
                    .background(MixtapeTokens.SourceLocal.copy(alpha = 0.15f))
                    .padding(horizontal = 4.dp, vertical = 1.dp)
            ) {
                Box(
                    modifier = Modifier.size(6.dp).background(MixtapeTokens.SourceLocal, CircleShape)
                )
                Spacer(modifier = Modifier.width(3.dp))
                Text(
                    text = strings.onDeviceBadge,
                    style = MixtapeTypography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
                    color = MixtapeTokens.SourceLocal
                )
            }
        }
        else -> {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .clip(RoundedCornerShape(3.dp))
                    .background(MixtapeTokens.SourceOnline.copy(alpha = 0.15f))
                    .padding(horizontal = 4.dp, vertical = 1.dp)
            ) {
                Box(
                    modifier = Modifier.size(6.dp).background(MixtapeTokens.SourceOnline, RoundedCornerShape(1.dp))
                )
                Spacer(modifier = Modifier.width(3.dp))
                Text(
                    text = when (source) {
                        TrackSource.YOUTUBE -> "YT"
                        // Nguồn đã gỡ: chỉ còn dòng DB cũ trỏ tới chúng.
                        TrackSource.AUDIUS, TrackSource.JAMENDO -> "—"
                        TrackSource.LOCAL -> strings.onDeviceBadge
                    },
                    style = MixtapeTypography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
                    color = MixtapeTokens.SourceOnline
                )
            }
        }
    }
}

@Composable
fun EqualizerIndicator() {
    val transition = rememberInfiniteTransition(label = "eq")
    val bar1 by transition.animateFloat(
        initialValue = 0.3f, targetValue = 0.9f,
        animationSpec = infiniteRepeatable(tween(350, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "b1"
    )
    val bar2 by transition.animateFloat(
        initialValue = 0.7f, targetValue = 0.2f,
        animationSpec = infiniteRepeatable(tween(420, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "b2"
    )
    val bar3 by transition.animateFloat(
        initialValue = 0.4f, targetValue = 1.0f,
        animationSpec = infiniteRepeatable(tween(280, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "b3"
    )

    Row(
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.Bottom,
        modifier = Modifier.height(16.dp)
    ) {
        Box(modifier = Modifier.width(3.dp).height((16 * bar1).dp).background(MixtapeTokens.AccentPrimary, RoundedCornerShape(1.dp)))
        Box(modifier = Modifier.width(3.dp).height((16 * bar2).dp).background(MixtapeTokens.AccentPrimary, RoundedCornerShape(1.dp)))
        Box(modifier = Modifier.width(3.dp).height((16 * bar3).dp).background(MixtapeTokens.AccentPrimary, RoundedCornerShape(1.dp)))
    }
}

@Composable
fun LevelSegmented(
    currentLevel: TasteLevel,
    onSelectLevel: (TasteLevel) -> Unit,
    modifier: Modifier = Modifier
) {
    val strings = LocalStrings.current

    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(48.dp)
            .background(MixtapeTokens.BgSurface, RoundedCornerShape(24.dp))
            .border(1.dp, MixtapeTokens.BgRaised, RoundedCornerShape(24.dp))
            .padding(4.dp)
            .testTag("level_segmented_control")
    ) {
        TasteLevel.values().forEach { level ->
            val isSelected = level == currentLevel
            val bgCol by animateColorAsState(
                targetValue = if (isSelected) MixtapeTokens.AccentPrimary else Color.Transparent,
                label = "seg_bg"
            )
            val textCol by animateColorAsState(
                targetValue = if (isSelected) Color.White else MixtapeTokens.TextSecondary,
                label = "seg_txt"
            )

            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxSize()
                    .clip(RoundedCornerShape(20.dp))
                    .background(bgCol)
                    .clickable { onSelectLevel(level) }
                    .testTag("level_button_${level.name}")
            ) {
                Text(
                    text = strings.tasteLabel(level),
                    style = MixtapeTypography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = textCol
                )
            }
        }
    }
}

@Composable
fun MiniPlayer(
    track: Track,
    isPlaying: Boolean,
    currentPosMs: Long,
    durationMs: Long,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    onOpenNowPlaying: () -> Unit,
    modifier: Modifier = Modifier
) {
    val strings = LocalStrings.current
    val progress = if (durationMs > 0) (currentPosMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f

    Column(
        modifier = modifier
            .fillMaxWidth()
            .height(MixtapeTokens.MiniPlayerHeight)
            .background(MixtapeTokens.BgRaised)
            .clickable { onOpenNowPlaying() }
            .testTag("mini_player")
    ) {
        Box(
            modifier = Modifier.fillMaxWidth().height(2.dp).background(MixtapeTokens.SliderTrack)
        ) {
            Box(
                modifier = Modifier.fillMaxWidth(progress).height(2.dp).background(MixtapeTokens.AccentPrimary)
            )
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxSize().padding(horizontal = MixtapeTokens.Space4)
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(MixtapeTokens.BgSurface)
            ) {
                if (!track.artworkUrl.isNullOrBlank()) {
                    AsyncImage(
                        model = track.artworkUrl,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Icon(
                        Icons.Default.MusicNote,
                        contentDescription = null,
                        tint = MixtapeTokens.AccentPrimary,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.width(MixtapeTokens.Space3))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = track.title,
                    style = MixtapeTypography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = MixtapeTokens.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${track.artist} · ${formatTime(currentPosMs)} / ${track.durationFormatted}",
                    style = MixtapeTypography.labelSmall,
                    color = MixtapeTokens.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            IconButton(
                onClick = onPlayPause,
                modifier = Modifier.size(48.dp).testTag("mini_play_pause")
            ) {
                Icon(
                    imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                    contentDescription = if (isPlaying) strings.pause else strings.play,
                    tint = MixtapeTokens.TextPrimary,
                    modifier = Modifier.size(28.dp)
                )
            }

            IconButton(
                onClick = onNext,
                modifier = Modifier.size(48.dp).testTag("mini_skip_next")
            ) {
                Icon(
                    imageVector = Icons.Default.SkipNext,
                    contentDescription = strings.nextTrack,
                    tint = MixtapeTokens.TextSecondary,
                    modifier = Modifier.size(26.dp)
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NowPlayingSheet(
    track: Track,
    isPlaying: Boolean,
    currentPosMs: Long,
    durationMs: Long,
    playlists: List<Playlist>,
    onDismiss: () -> Unit,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    onPrev: () -> Unit,
    onSeek: (Long) -> Unit,
    onToggleLike: () -> Unit,
    onToggleDownload: () -> Unit,
    onAddToPlaylist: (String) -> Unit,
    onCreatePlaylistAndAdd: ((String) -> Unit)? = null,
    isDownloading: Boolean = false,
    downloadProgress: Float = 0f,
    /** Jumps into Onsu! with this exact track. Null hides the shortcut. */
    onPlayGame: (() -> Unit)? = null,
    /** Lời bài hát đã tải (cache/mạng). Null khi chưa tải được. */
    lyrics: Lyrics? = null,
    lyricsLoading: Boolean = false,
    /**
     * Vị trí phát nội suy mượt (giữa các tick 250ms) — dùng cho hiệu ứng karaoke
     * chạy chữ. Null thì dùng `currentPosMs` thô.
     */
    positionProvider: (() -> Long)? = null
) {
    val strings = LocalStrings.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var showAddToPlaylistDialog by remember { mutableStateOf(false) }
    var showFullLyrics by remember { mutableStateOf(false) }
    val vocalsRemoved by KaraokeMode.enabled.collectAsState()

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MixtapeTokens.BgBase,
        scrimColor = Color.Black.copy(alpha = 0.6f),
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(vertical = 12.dp)
                    .width(40.dp)
                    .height(4.dp)
                    .clip(CircleShape)
                    .background(MixtapeTokens.BgRaised)
            )
        },
        modifier = Modifier.testTag("now_playing_sheet")
    ) {
        if (showFullLyrics && lyrics?.synced == true) {
            FullLyricsPage(
                lines = lyrics.lines,
                isPlaying = isPlaying,
                positionProvider = positionProvider ?: { currentPosMs },
                vocalsRemoved = vocalsRemoved,
                onToggleVocals = { KaraokeMode.toggle() },
                onSeekLine = onSeek,
                onBack = { showFullLyrics = false }
            )
        } else {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .fillMaxWidth()
                // The sheet is taller than a short phone. Without this the Column is
                // measured against the remaining sheet height and the last child (the
                // Play Onsu! button) gets squeezed to a sliver with clipped text.
                .verticalScroll(rememberScrollState())
                .padding(horizontal = MixtapeTokens.Space6)
                .padding(bottom = 32.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                IconButton(onClick = onDismiss) {
                    Icon(
                        Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = strings.closePlayer,
                        tint = MixtapeTokens.TextSecondary
                    )
                }

                Text(
                    text = strings.nowPlaying,
                    style = MixtapeTypography.labelSmall.copy(letterSpacing = 1.sp, fontWeight = FontWeight.SemiBold),
                    color = MixtapeTokens.TextSecondary
                )

                SourceBadge(source = track.source)
            }

            Spacer(modifier = Modifier.height(24.dp))

            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(216.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .background(MixtapeTokens.BgSurface)
                    .border(1.dp, MixtapeTokens.BgRaised, RoundedCornerShape(24.dp))
            ) {
                if (!track.artworkUrl.isNullOrBlank()) {
                    AsyncImage(
                        model = track.artworkUrl,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(100.dp)
                                .background(MixtapeTokens.AccentPrimary.copy(alpha = 0.15f), CircleShape)
                        ) {
                            Icon(
                                Icons.Default.MusicNote,
                                contentDescription = null,
                                tint = MixtapeTokens.AccentPrimary,
                                modifier = Modifier.size(52.dp)
                            )
                        }
                        Spacer(modifier = Modifier.height(16.dp))
                        Text(
                            text = track.genre,
                            style = MixtapeTypography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = MixtapeTokens.AccentPrimary
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(24.dp))

            Text(
                text = track.title,
                style = MixtapeTypography.displayLarge,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )

            Spacer(modifier = Modifier.height(4.dp))

            Text(
                text = "${track.artist} · ${track.album}",
                style = MixtapeTypography.bodyMedium,
                textAlign = TextAlign.Center,
                color = MixtapeTokens.TextSecondary
            )

            // YouTube có thể chỉ phục vụ ~1 MiB đầu bài. Báo ngay ở đây (nơi người
            // dùng đang nghe) để bài không tự dừng giữa chừng mà không có lý do.
            if (track.streamWarning != null) {
                Spacer(modifier = Modifier.height(8.dp))

                Text(
                    text = track.streamWarning,
                    style = MixtapeTypography.labelSmall,
                    textAlign = TextAlign.Center,
                    color = MixtapeTokens.StateWarn
                )
            }

            // Lời bài hát: đồng bộ thì highlight theo vị trí phát (bấm dòng để seek),
            // plain thì hiển thị văn bản. Không có lời → một dòng thông báo, không chiếm
            // nhiều chỗ. Không đặt tiêu đề "Lyrics": chính dòng chạy chữ đã nói lên điều đó.
            Spacer(modifier = Modifier.height(20.dp))

            when {
                lyricsLoading -> {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = MixtapeTokens.AccentPrimary
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = strings.lyricsLoading,
                            style = MixtapeTypography.labelSmall,
                            color = MixtapeTokens.TextSecondary
                        )
                    }
                }

                lyrics == null -> {
                    Text(
                        text = strings.lyricsEmpty,
                        style = MixtapeTypography.labelSmall,
                        color = MixtapeTokens.TextSecondary,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                lyrics.synced -> LyricsPreview(
                    lines = lyrics.lines,
                    isPlaying = isPlaying,
                    positionProvider = positionProvider ?: { currentPosMs },
                    onOpenFull = { showFullLyrics = true }
                )

                else -> {
                    Text(
                        text = lyrics.plainText,
                        style = MixtapeTypography.bodyMedium,
                        color = MixtapeTokens.TextPrimary,
                        maxLines = 6,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            // Karaoke: triệt giọng hát ở giữa. Chỉ hiện khi có lời đồng bộ — ngoài
            // ngữ cảnh hát theo thì nút này chỉ làm người dùng bối rối.
            if (lyrics?.synced == true && lyrics.lines.isNotEmpty()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Spacer(modifier = Modifier.weight(1f))
                    LyricsPageIndicator(
                        lyricsSelected = false,
                        onSelectNowPlaying = {},
                        onSelectLyrics = { showFullLyrics = true }
                    )
                    Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                        KaraokeToggle(
                            vocalsRemoved = vocalsRemoved,
                            onToggle = { KaraokeMode.toggle() }
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(24.dp))

            DurationSeekBar(
                currentPosMs = currentPosMs,
                durationMs = durationMs,
                onSeek = onSeek
            )

            Spacer(modifier = Modifier.height(24.dp))

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceEvenly,
                modifier = Modifier.fillMaxWidth()
            ) {
                IconButton(
                    onClick = onPrev,
                    modifier = Modifier.size(48.dp).testTag("seek_prev_button")
                ) {
                    Icon(
                        Icons.Default.SkipPrevious,
                        contentDescription = strings.previousTrack,
                        tint = MixtapeTokens.TextPrimary,
                        modifier = Modifier.size(34.dp)
                    )
                }

                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(68.dp)
                        .clip(CircleShape)
                        .background(MixtapeTokens.AccentPrimary)
                        .clickable { onPlayPause() }
                        .testTag("seek_play_pause_button")
                ) {
                    Icon(
                        imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                        contentDescription = if (isPlaying) strings.pause else strings.play,
                        tint = Color.White,
                        modifier = Modifier.size(38.dp)
                    )
                }

                IconButton(
                    onClick = onNext,
                    modifier = Modifier.size(48.dp).testTag("seek_next_button")
                ) {
                    Icon(
                        Icons.Default.SkipNext,
                        contentDescription = strings.nextTrack,
                        tint = MixtapeTokens.TextPrimary,
                        modifier = Modifier.size(34.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(24.dp))

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceEvenly,
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MixtapeTokens.BgSurface, RoundedCornerShape(16.dp))
                    .padding(vertical = 8.dp)
            ) {
                IconButton(onClick = onToggleLike, modifier = Modifier.size(48.dp)) {
                    Icon(
                        imageVector = if (track.isLiked) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                        contentDescription = if (track.isLiked) strings.unlike else strings.like,
                        tint = if (track.isLiked) Color(0xFFFF3366) else MixtapeTokens.TextSecondary,
                        modifier = Modifier.size(24.dp)
                    )
                }

                IconButton(onClick = onToggleDownload, enabled = !isDownloading, modifier = Modifier.size(48.dp)) {
                    if (isDownloading) {
                        if (downloadProgress > 0f) {
                            CircularProgressIndicator(
                                progress = { downloadProgress.coerceIn(0f, 1f) },
                                color = MixtapeTokens.AccentPrimary,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(22.dp)
                            )
                        } else {
                            CircularProgressIndicator(
                                color = MixtapeTokens.AccentPrimary,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    } else {
                        Icon(
                            imageVector = if (track.isDownloaded) Icons.Default.DownloadDone else Icons.Default.Download,
                            contentDescription = if (track.isDownloaded) {
                                strings.removeDownloadAction
                            } else {
                                strings.downloadAction
                            },
                            tint = if (track.isDownloaded) MixtapeTokens.StateSuccess else MixtapeTokens.TextSecondary,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }

                IconButton(onClick = { showAddToPlaylistDialog = true }, modifier = Modifier.size(48.dp)) {
                    Icon(
                        Icons.Default.PlaylistAdd,
                        contentDescription = strings.addToPlaylistAction,
                        tint = MixtapeTokens.TextSecondary,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }

            // "This one's nice — let me play Onsu! with it." Straight into the
            // rhythm game with the song already selected, on the difficulty step.
            if (onPlayGame != null) {
                Spacer(modifier = Modifier.height(16.dp))
                Button(
                    onClick = onPlayGame,
                    shape = RoundedCornerShape(24.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MixtapeTokens.AccentPrimary,
                        contentColor = Color.White
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp)
                        .testTag("now_playing_play_game")
                ) {
                    Icon(
                        Icons.Default.SportsEsports,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        strings.gamePlayFromPlayer,
                        style = MixtapeTypography.bodyLarge.copy(fontWeight = FontWeight.Bold).inheritColor
                    )
                }
            }
        }
        }
    }

    if (showAddToPlaylistDialog) {
        AddToPlaylistDialog(
            playlists = playlists,
            onSelect = {
                onAddToPlaylist(it)
                showAddToPlaylistDialog = false
            },
            onCreateAndSelect = { newName ->
                onCreatePlaylistAndAdd?.invoke(newName)
                showAddToPlaylistDialog = false
            },
            onDismiss = { showAddToPlaylistDialog = false }
        )
    }
}

@Composable
fun DurationSeekBar(
    currentPosMs: Long,
    durationMs: Long,
    onSeek: (Long) -> Unit
) {
    var isDragging by remember { mutableStateOf(false) }
    var dragPosition by remember { mutableStateOf(0f) }

    val safeDuration = durationMs.coerceAtLeast(1000L).toFloat()
    val sliderValue = if (isDragging) dragPosition else (currentPosMs.toFloat() / safeDuration).coerceIn(0f, 1f)

    Column(modifier = Modifier.fillMaxWidth().testTag("duration_seek_bar")) {
        Slider(
            value = sliderValue,
            onValueChange = {
                isDragging = true
                dragPosition = it
            },
            onValueChangeFinished = {
                isDragging = false
                onSeek((dragPosition * safeDuration).toLong())
            },
            colors = SliderDefaults.colors(
                thumbColor = MixtapeTokens.SliderThumb,
                activeTrackColor = MixtapeTokens.AccentPrimary,
                inactiveTrackColor = MixtapeTokens.SliderTrack
            ),
            modifier = Modifier.fillMaxWidth()
        )

        Row(
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp)
        ) {
            val displayedCurrentMs = if (isDragging) (dragPosition * safeDuration).toLong() else currentPosMs
            Text(
                text = formatTime(displayedCurrentMs),
                style = MixtapeTypography.labelSmall,
                color = MixtapeTokens.TextSecondary
            )
            Text(
                text = formatTime(durationMs),
                style = MixtapeTypography.labelSmall,
                color = MixtapeTokens.TextSecondary
            )
        }
    }
}

@Composable
fun AddToPlaylistDialog(
    playlists: List<Playlist>,
    onSelect: (String) -> Unit,
    onCreateAndSelect: ((String) -> Unit)? = null,
    onDismiss: () -> Unit
) {
    val strings = LocalStrings.current
    var isCreating by remember { mutableStateOf(false) }
    var newPlaylistName by remember { mutableStateOf("") }

    Dialog(onDismissRequest = onDismiss) {
        Card(
            colors = CardDefaults.cardColors(containerColor = MixtapeTokens.BgSurface),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth().testTag("dialog_add_to_playlist")
        ) {
            Column(modifier = Modifier.padding(20.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(strings.addToPlaylistTitle, style = MixtapeTypography.titleLarge)
                    if (!isCreating && onCreateAndSelect != null) {
                        TextButton(onClick = { isCreating = true }) {
                            Icon(Icons.Default.Add, contentDescription = null, tint = MixtapeTokens.AccentPrimary, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(strings.newPlaylist, color = MixtapeTokens.AccentPrimary, style = MixtapeTypography.labelMedium)
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                if (isCreating) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(MixtapeTokens.BgRaised, RoundedCornerShape(12.dp))
                            .padding(12.dp)
                    ) {
                        Text(strings.newPlaylistName, style = MixtapeTypography.labelMedium, color = MixtapeTokens.TextSecondary)
                        Spacer(modifier = Modifier.height(6.dp))
                        OutlinedTextField(
                            value = newPlaylistName,
                            onValueChange = { newPlaylistName = it },
                            placeholder = { Text(strings.playlistNameExample) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                            TextButton(onClick = { isCreating = false; newPlaylistName = "" }) {
                                Text(strings.cancel, color = MixtapeTokens.TextSecondary)
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            Button(
                                onClick = {
                                    if (newPlaylistName.isNotBlank()) {
                                        onCreateAndSelect?.invoke(newPlaylistName.trim())
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = MixtapeTokens.AccentPrimary),
                                enabled = newPlaylistName.isNotBlank()
                            ) {
                                Text(strings.createAndAdd)
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                }

                if (playlists.isEmpty() && !isCreating) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 16.dp)
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(strings.noPlaylists, style = MixtapeTypography.bodyMedium, color = MixtapeTokens.TextSecondary)
                            Spacer(modifier = Modifier.height(8.dp))
                            if (onCreateAndSelect != null) {
                                Button(
                                    onClick = { isCreating = true },
                                    colors = ButtonDefaults.buttonColors(containerColor = MixtapeTokens.AccentPrimary)
                                ) {
                                    Text(strings.createFirstPlaylistShort)
                                }
                            }
                        }
                    }
                } else if (!isCreating) {
                    LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 240.dp)) {
                        items(playlists, key = { it.id }) { pl ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable { onSelect(pl.id) }
                                    .padding(vertical = 10.dp, horizontal = 8.dp)
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier.size(36.dp).clip(RoundedCornerShape(6.dp)).background(MixtapeTokens.BgRaised)
                                ) {
                                    Icon(Icons.Default.QueueMusic, contentDescription = null, tint = MixtapeTokens.AccentPrimary, modifier = Modifier.size(20.dp))
                                }
                                Spacer(modifier = Modifier.width(12.dp))
                                Text(pl.title, style = MixtapeTypography.bodyLarge, modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))
                TextButton(onClick = onDismiss, modifier = Modifier.align(Alignment.End)) {
                    Text(strings.close, color = MixtapeTokens.TextSecondary)
                }
            }
        }
    }
}

@Composable
fun DeleteBatchConfirmDialog(
    tracksToDelete: List<Track>,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    val strings = LocalStrings.current
    val totalSizeMb = tracksToDelete.sumOf { it.fileSizeBytes }.toDouble() / (1024 * 1024)

    Dialog(onDismissRequest = onDismiss) {
        Card(
            colors = CardDefaults.cardColors(containerColor = MixtapeTokens.BgSurface),
            shape = RoundedCornerShape(20.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(20.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Warning, contentDescription = null, tint = MixtapeTokens.StateDanger)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(strings.deleteBrokenTitle, style = MixtapeTypography.titleLarge, color = MixtapeTokens.TextPrimary)
                }

                Spacer(modifier = Modifier.height(12.dp))

                Text(
                    text = strings.deleteBrokenBody.format(tracksToDelete.size, "%.1f".format(totalSizeMb)),
                    style = MixtapeTypography.bodyMedium,
                    color = MixtapeTokens.TextSecondary
                )

                Spacer(modifier = Modifier.height(8.dp))

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MixtapeTokens.BgRaised, RoundedCornerShape(8.dp))
                        .padding(8.dp)
                ) {
                    tracksToDelete.forEach { track ->
                        Text(
                            text = "• ${track.title} (${track.fileSizeMbFormatted})",
                            style = MixtapeTypography.labelSmall,
                            color = MixtapeTokens.TextPrimary
                        )
                    }
                }

                Spacer(modifier = Modifier.height(20.dp))

                Row(
                    horizontalArrangement = Arrangement.End,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    TextButton(onClick = onDismiss) {
                        Text(strings.cancel, style = MixtapeTypography.bodyMedium, color = MixtapeTokens.TextSecondary)
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Button(
                        onClick = onConfirm,
                        colors = ButtonDefaults.buttonColors(containerColor = MixtapeTokens.StateDanger)
                    ) {
                        Text(strings.deleteForReal, style = MixtapeTypography.bodyMedium.copy(fontWeight = FontWeight.Bold).inheritColor)
                    }
                }
            }
        }
    }
}

fun formatTime(ms: Long): String {
    val totalSeconds = (ms / 1000).coerceAtLeast(0)
    val minutes = totalSeconds / 60
    val seconds = totalSeconds % 60
    return "%02d:%02d".format(minutes, seconds)
}

/*
 * ---------------------------------------------------------------------------
 * Audition-mode rhythm game components
 * ---------------------------------------------------------------------------
 * Judged inputs must NOT use `clickable`: its callback fires on pointer UP, which
 * can be tens of milliseconds after the touch and would wreck a ±20 ms Perfect
 * window. [gameTap] reads `System.nanoTime()` inside the DOWN event instead.
 *
 * `pointerInput(Unit)` keeps ONE gesture-detector coroutine alive across
 * recompositions. A plain lambda capture would therefore freeze `enabled` and
 * `onDown` at their FIRST composition values: the pad starts disabled (the state
 * machine is still IDLE on the first frame), so every later tap would be silently
 * dropped even after the phase turns to ARROWS. `rememberUpdatedState` lets the
 * long-lived coroutine read the CURRENT values instead (see GameInputTapTest).
 */
@Composable
private fun Modifier.gameTap(enabled: Boolean, onDown: (Long) -> Unit): Modifier {
    val currentEnabled by rememberUpdatedState(enabled)
    val currentOnDown by rememberUpdatedState(onDown)
    return this.pointerInput(Unit) {
        detectTapGestures(
            onPress = { if (currentEnabled) currentOnDown(System.nanoTime()) }
        )
    }
}

/** Direction codes clockwise from Up: 0=Up, 1=UpRight, ... 7=UpLeft. -1 = centre. */
private val GAME_PAD_GRID = arrayOf(
    intArrayOf(7, 0, 1),
    intArrayOf(6, -1, 2),
    intArrayOf(5, 4, 3)
)

/**
 * Độ dài ước lượng cho dòng cuối khi nguồn không cấp mốc kết thúc: dòng cuối không có
 * "đầu dòng kế" để chặn, nên nếu để trống thì vệt chạy chữ bò tới hết bài.
 */
private const val SWEEP_FALLBACK_LINE_MS = 5000L

@Composable
fun DifficultySegmented(
    /** Null means "nothing chosen yet": all four segments render unselected. */
    current: Difficulty?,
    onSelect: (Difficulty) -> Unit,
    modifier: Modifier = Modifier
) {
    val strings = LocalStrings.current

    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(48.dp)
            .background(MixtapeTokens.BgSurface, RoundedCornerShape(24.dp))
            .border(1.dp, MixtapeTokens.BgRaised, RoundedCornerShape(24.dp))
            .padding(4.dp)
            .testTag("game_difficulty_segmented")
    ) {
        Difficulty.entries.forEach { difficulty ->
            val isSelected = difficulty == current
            val bgCol by animateColorAsState(
                targetValue = if (isSelected) MixtapeTokens.AccentPrimary else Color.Transparent,
                label = "game_seg_bg"
            )
            val textCol by animateColorAsState(
                targetValue = if (isSelected) Color.White else MixtapeTokens.TextSecondary,
                label = "game_seg_txt"
            )
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxSize()
                    .clip(RoundedCornerShape(20.dp))
                    .background(bgCol)
                    // `selectable` (not just clickable) exposes the Selected state to
                    // accessibility and to tests, which is how "none chosen yet" is
                    // verifiable.
                    .selectable(
                        selected = isSelected,
                        role = Role.RadioButton,
                        onClick = { onSelect(difficulty) }
                    )
                    .testTag("game_difficulty_${difficulty.name}")
            ) {
                Text(
                    text = strings.difficultyLabel(difficulty),
                    style = MixtapeTypography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = textCol,
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}

/**
 * 3x3 pad. 4-direction difficulties show a cross (cardinals); asian enables the
 * four diagonal corners as well. The centre cell shows the live combo.
 */
@Composable
fun DirectionPad(
    directions: Int,
    enabled: Boolean,
    combo: Int,
    onDirection: (Int, Long) -> Unit,
    modifier: Modifier = Modifier
) {
    BoxWithConstraints(
        modifier = modifier.fillMaxWidth(),
        contentAlignment = Alignment.Center
    ) {
        val cell = minOf(maxWidth / 3f - MixtapeTokens.Space1, 88.dp)
            .coerceAtLeast(MixtapeTokens.MinTouchTarget)

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(MixtapeTokens.Space1)
        ) {
            GAME_PAD_GRID.forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(MixtapeTokens.Space1)) {
                    row.forEach { code ->
                        when {
                            code < 0 -> PadCentre(cell = cell, combo = combo)
                            directions == 4 && code % 2 == 1 -> Spacer(modifier = Modifier.size(cell))
                            else -> PadButton(
                                code = code,
                                cell = cell,
                                enabled = enabled,
                                onDirection = onDirection
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PadButton(
    code: Int,
    cell: Dp,
    enabled: Boolean,
    onDirection: (Int, Long) -> Unit
) {
    val shape = RoundedCornerShape(14.dp)
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(cell)
            .sizeIn(
                minWidth = MixtapeTokens.MinTouchTarget,
                minHeight = MixtapeTokens.MinTouchTarget
            )
            .clip(shape)
            .background(
                if (enabled) MixtapeTokens.BgRaised else MixtapeTokens.BgSurface,
                shape
            )
            .border(
                1.dp,
                if (enabled) MixtapeTokens.AccentPrimary else MixtapeTokens.BgRaised,
                shape
            )
            .gameTap(enabled = enabled) { tapNs -> onDirection(code, tapNs) }
            .testTag("game_pad_$code")
    ) {
        Text(
            text = "↑",
            modifier = Modifier.rotate(code * 45f),
            fontSize = 30.sp,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
            color = if (enabled) MixtapeTokens.TextPrimary else MixtapeTokens.TextDisabled
        )
    }
}

@Composable
private fun PadCentre(cell: Dp, combo: Int) {
    val strings = LocalStrings.current
    Box(contentAlignment = Alignment.Center, modifier = Modifier.size(cell)) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = combo.toString(),
                style = MixtapeTypography.titleLarge,
                color = MixtapeTokens.AccentPrimary
            )
            Text(
                text = strings.gameCombo,
                style = MixtapeTypography.labelSmall,
                color = MixtapeTokens.TextSecondary
            )
        }
    }
}

/**
 * Sweeping metronome. The bright band is the COOL window, the inner band the
 * PERFECT window; the red line is the beat target. `progress` is the ball position
 * within the current phrase slot (0..1), never media position.
 */
@Composable
fun BeatBar(
    progress: Float,
    targetRatio: Float,
    coolRatio: Float,
    perfectRatio: Float,
    modifier: Modifier = Modifier
) {
    // Token getters are @Composable, but Canvas' DrawScope lambda is not — capture
    // the resolved colours here.
    val accent = MixtapeTokens.AccentPrimary
    val danger = MixtapeTokens.StateDanger
    val disabled = MixtapeTokens.TextDisabled
    val surface = MixtapeTokens.BgSurface
    val shape = RoundedCornerShape(12.dp)

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(56.dp)
            .clip(shape)
            .background(surface, shape)
            .testTag("game_beat_bar")
    ) {
        val w = size.width
        val h = size.height

        val coolLeft = (targetRatio - coolRatio).coerceIn(0f, 1f) * w
        val coolRight = (targetRatio + coolRatio).coerceIn(0f, 1f) * w
        drawRect(
            color = accent.copy(alpha = 0.20f),
            topLeft = Offset(coolLeft, 0f),
            size = Size((coolRight - coolLeft).coerceAtLeast(0f), h)
        )

        val perfectLeft = (targetRatio - perfectRatio).coerceIn(0f, 1f) * w
        val perfectRight = (targetRatio + perfectRatio).coerceIn(0f, 1f) * w
        drawRect(
            color = accent.copy(alpha = 0.40f),
            topLeft = Offset(perfectLeft, 0f),
            size = Size((perfectRight - perfectLeft).coerceAtLeast(0f), h)
        )

        drawLine(
            color = disabled.copy(alpha = 0.45f),
            start = Offset(0f, h / 2f),
            end = Offset(w, h / 2f),
            strokeWidth = 3f
        )

        val targetX = (targetRatio * w).coerceIn(0f, w)
        drawLine(
            color = danger,
            start = Offset(targetX, 0f),
            end = Offset(targetX, h),
            strokeWidth = 4f
        )

        val ballX = (progress * w).coerceIn(0f, w)
        drawCircle(color = accent, radius = h * 0.22f, center = Offset(ballX, h / 2f))
        drawCircle(
            color = Color.White.copy(alpha = 0.9f),
            radius = h * 0.09f,
            center = Offset(ballX, h / 2f)
        )
    }
}

@Composable
fun BeatButton(
    label: String,
    enabled: Boolean,
    onBeat: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(18.dp)
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .fillMaxWidth()
            .height(96.dp)
            .sizeIn(minHeight = MixtapeTokens.MinTouchTarget)
            .clip(shape)
            .background(
                if (enabled) MixtapeTokens.AccentPrimary else MixtapeTokens.BgRaised,
                shape
            )
            .border(
                2.dp,
                if (enabled) MixtapeTokens.AccentPrimary else MixtapeTokens.BgSurface,
                shape
            )
            .gameTap(enabled = enabled) { tapNs -> onBeat(tapNs) }
            .testTag("game_beat_button")
    ) {
        Text(
            text = label,
            style = MixtapeTypography.titleLarge.copy(fontWeight = FontWeight.Bold),
            color = if (enabled) Color.White else MixtapeTokens.TextDisabled
        )
    }
}

/**
 * "Keep scrolling at the bottom" = reload.
 *
 * Pull-to-refresh only covers the top of a list. This is the mirror gesture: once
 * the list cannot scroll any further, an extra upward drag accumulates and fires
 * [onRefresh] past [threshold]. Attach it to the scrollable content with
 * `Modifier.nestedScroll(rememberBottomOverscrollRefresh(...))`.
 *
 * Only real user drags count — fling (side-effect) scrolling is ignored, otherwise
 * simply throwing the list to its end would reload it.
 */
@Composable
fun rememberBottomOverscrollRefresh(
    enabled: Boolean,
    onRefresh: () -> Unit,
    threshold: Dp = 96.dp
): NestedScrollConnection {
    val currentEnabled by rememberUpdatedState(enabled)
    val currentOnRefresh by rememberUpdatedState(onRefresh)
    val thresholdPx = with(LocalDensity.current) { threshold.toPx() }

    // Not snapshot state on purpose: it is pure gesture bookkeeping and must not
    // trigger a recomposition while the finger is moving.
    val accumulator = remember(thresholdPx) { OverscrollAccumulator(thresholdPx) }

    return remember(thresholdPx) {
        object : NestedScrollConnection {
            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource
            ): Offset {
                if (!currentEnabled) {
                    accumulator.reset()
                    return Offset.Zero
                }
                if (source != NestedScrollSource.UserInput) return Offset.Zero
                if (accumulator.onDrag(available.y)) currentOnRefresh()
                return Offset.Zero
            }
        }
    }
}

/**
 * Pure trigger rule behind [rememberBottomOverscrollRefresh], kept free of Compose
 * types so it can be unit-tested without simulating a gesture.
 *
 * A drag of `dy < 0` means the finger moved up with nothing left to scroll: that
 * distance accumulates. Crossing the threshold fires once and resets, so holding
 * the overscroll cannot machine-gun refreshes.
 */
class OverscrollAccumulator(private val thresholdPx: Float) {

    var value: Float = 0f
        private set

    /** @return true exactly when this drag crossed the threshold. */
    fun onDrag(dy: Float): Boolean {
        if (dy < 0f) {
            value += -dy
            if (value >= thresholdPx) {
                value = 0f
                return true
            }
        } else if (dy > 0f) {
            value = 0f
        }
        return false
    }

    fun reset() {
        value = 0f
    }
}


/**
 * Một dòng lời ngay trong player, thay cho cả khối lời cuộn.
 *
 * Dòng này cập nhật theo từng khung hình và tô từng từ khi nguồn có timing; gạt
 * sang phải (hoặc chạm) mở màn lời đầy đủ. Danh sách đầy đủ vẫn nằm trong
 * [SyncedLyricsList], chỉ không chiếm chỗ trên màn player nữa.
 */
@Composable
private fun LyricsPreview(
    lines: List<LyricLine>,
    isPlaying: Boolean,
    positionProvider: () -> Long,
    onOpenFull: () -> Unit
) {
    val density = LocalDensity.current
    val swipeThreshold = with(density) { 48.dp.toPx() }
    var framePositionMs by remember { mutableLongStateOf(0L) }
    var dragTotal by remember { mutableStateOf(0f) }

    LaunchedEffect(lines, isPlaying, positionProvider) {
        while (isPlaying) {
            withFrameNanos { }
            framePositionMs = positionProvider()
        }
        framePositionMs = positionProvider()
    }

    val activeIndex = activeLyricIndex(lines, framePositionMs)
    val activeLine = lines.getOrNull(activeIndex)
    val displayLine = activeLine ?: lines.firstOrNull()
    val accent = MixtapeTokens.AccentPrimary
    val dim = MixtapeTokens.TextSecondary

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .fillMaxWidth()
            .pointerInput(lines, swipeThreshold) {
                detectHorizontalDragGestures(
                    onDragStart = { dragTotal = 0f },
                    onHorizontalDrag = { _, dragAmount -> dragTotal += dragAmount },
                    onDragEnd = {
                        if (dragTotal > swipeThreshold) onOpenFull()
                    }
                )
            }
            .clickable { onOpenFull() }
            .testTag("lyrics_preview")
    ) {
        Text(
            text = when {
                displayLine == null -> AnnotatedString("")
                displayLine.words.isNotEmpty() ->
                    annotatedLyricLine(displayLine, framePositionMs, accent, dim)
                else -> AnnotatedString(displayLine.text)
            },
            style = MixtapeTypography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
            color = when {
                activeLine == null -> MixtapeTokens.TextSecondary
                activeLine.words.isNotEmpty() -> Color.Unspecified
                else -> accent
            },
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)
        )
    }
}

/**
 * Màn lời đầy đủ, nằm ngay trong sheet để giữ nhạc đang phát.
 *
 * Mở từ dòng lời bằng gạt sang phải; gạt sang phải lần nữa để quay lại player.
 * Chạm một câu để tua — cùng hành vi với danh sách lời cũ.
 */
@Composable
private fun FullLyricsPage(
    lines: List<LyricLine>,
    isPlaying: Boolean,
    positionProvider: () -> Long,
    vocalsRemoved: Boolean,
    onToggleVocals: () -> Unit,
    onSeekLine: (Long) -> Unit,
    onBack: () -> Unit
) {
    val strings = LocalStrings.current
    val density = LocalDensity.current
    val swipeThreshold = with(density) { 48.dp.toPx() }
    var dragTotal by remember { mutableStateOf(0f) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 520.dp, max = 720.dp)
            .pointerInput(swipeThreshold) {
                detectHorizontalDragGestures(
                    onDragStart = { dragTotal = 0f },
                    onHorizontalDrag = { _, dragAmount -> dragTotal += dragAmount },
                    onDragEnd = {
                        if (dragTotal > swipeThreshold) onBack()
                    }
                )
            }
            .testTag("lyrics_full_page")
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp)
        ) {
            IconButton(onClick = onBack, modifier = Modifier.size(48.dp).testTag("lyrics_back")) {
                Icon(
                    OnsuIcons.ArrowBack,
                    contentDescription = strings.close,
                    tint = MixtapeTokens.TextPrimary,
                    modifier = Modifier.size(20.dp)
                )
            }
            Spacer(modifier = Modifier.weight(1f))
            // Thay cho tiêu đề "Lyrics": hai vạch cho biết đang ở trang nào.
            LyricsPageIndicator(
                lyricsSelected = true,
                onSelectNowPlaying = onBack,
                onSelectLyrics = {}
            )
            Spacer(modifier = Modifier.weight(1f))
            KaraokeToggle(
                vocalsRemoved = vocalsRemoved,
                onToggle = onToggleVocals,
                testTag = "lyrics_vocal_toggle"
            )
        }

        SyncedLyricsList(
            lines = lines,
            isPlaying = isPlaying,
            positionProvider = positionProvider,
            onSeekLine = onSeekLine,
            modifier = Modifier.fillMaxWidth().weight(1f)
        )

        Spacer(modifier = Modifier.height(8.dp))
    }
}

/**
 * Hai vạch chỉ trang: trái là Now Playing, phải là lời đầy đủ.
 *
 * Vạch của trang đang xem dài và sáng; vạch còn lại ngắn và mờ. Cả hai đều bấm
 * được (role Tab) nên không cần dòng chữ "gạt sang phải..." nữa.
 */
@Composable
private fun LyricsPageIndicator(
    lyricsSelected: Boolean,
    onSelectNowPlaying: () -> Unit,
    onSelectLyrics: () -> Unit,
    modifier: Modifier = Modifier
) {
    val strings = LocalStrings.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        modifier = modifier.testTag("lyrics_page_indicator")
    ) {
        PageBar(
            selected = !lyricsSelected,
            label = strings.nowPlaying,
            onClick = onSelectNowPlaying,
            testTag = "page_bar_now_playing"
        )
        PageBar(
            selected = lyricsSelected,
            label = strings.lyricsTitle,
            onClick = onSelectLyrics,
            testTag = "page_bar_lyrics"
        )
    }
}

@Composable
private fun PageBar(
    selected: Boolean,
    label: String,
    onClick: () -> Unit,
    testTag: String
) {
    val width by animateDpAsState(
        targetValue = if (selected) 26.dp else 10.dp,
        animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing),
        label = "pageBarWidth"
    )
    val color by animateColorAsState(
        targetValue = if (selected) {
            MixtapeTokens.TextPrimary
        } else {
            MixtapeTokens.TextSecondary.copy(alpha = 0.45f)
        },
        animationSpec = tween(durationMillis = 220),
        label = "pageBarColor"
    )

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(width = 32.dp, height = 40.dp)
            .selectable(selected = selected, role = Role.Tab, onClick = onClick)
            .semantics { contentDescription = label }
            .testTag(testTag)
    ) {
        Box(
            modifier = Modifier
                .width(width)
                .height(3.dp)
                .clip(CircleShape)
                .background(color)
        )
    }
}

/** Nút micro của karaoke: chỉ icon, xám khi tắt, đỏ khi bật. */
@Composable
private fun KaraokeToggle(
    vocalsRemoved: Boolean,
    onToggle: () -> Unit,
    testTag: String = "vocal_toggle"
) {
    val strings = LocalStrings.current
    val tint by animateColorAsState(
        targetValue = if (vocalsRemoved) MixtapeTokens.StateDanger else MixtapeTokens.TextSecondary,
        animationSpec = tween(durationMillis = 180),
        label = "karaokeTint"
    )

    IconButton(
        onClick = onToggle,
        modifier = Modifier
            .size(44.dp)
            .background(
                color = if (vocalsRemoved) {
                    MixtapeTokens.StateDanger.copy(alpha = 0.14f)
                } else {
                    Color.Transparent
                },
                shape = CircleShape
            )
            .testTag(testTag)
    ) {
        Icon(
            imageVector = OnsuIcons.Mic,
            contentDescription = if (vocalsRemoved) strings.vocalOn else strings.vocalOff,
            tint = tint,
            modifier = Modifier.size(21.dp)
        )
    }
}

/** Chỉ số dòng đang hát tại [positionMs]; -1 khi chưa tới dòng đầu. */
internal fun activeLyricIndex(lines: List<LyricLine>, positionMs: Long): Int {
    var found = -1
    for (i in lines.indices) {
        val time = lines[i].timeMs ?: continue
        if (time <= positionMs) found = i else break
    }
    return found
}

/**
 * Dựng chuỗi lời với màu từng từ theo mốc thời gian của chính từ đó.
 *
 * Đây là phần sửa lỗi "chữ chạy không khớp": trước đây cả câu dùng một vệt
 * gradient chia đều theo thời lượng dòng, nên chữ chạy nhanh/chậm hơn giọng hát.
 */
internal fun annotatedLyricLine(
    line: LyricLine,
    positionMs: Long,
    sungColor: Color,
    pendingColor: Color
): AnnotatedString {
    if (line.words.isEmpty()) return AnnotatedString(line.text)
    // Nguồn Apple/KPOE tách từng âm tiết: "conver" + "sation" (không cách) nhưng
    // "And " + "you " (có cách ở cuối từ). Nếu dữ liệu đã mang khoảng trắng thì
    // ghép nguyên văn; nếu không, tự thêm một dấu cách giữa các từ.
    val wordsCarrySpacing = line.words.any { word -> word.text.any { it.isWhitespace() } }
    val separator = if (!wordsCarrySpacing && line.text.contains(' ')) " " else ""
    return buildAnnotatedString {
        line.words.forEachIndexed { index, word ->
            if (index > 0) append(separator)
            withStyle(
                SpanStyle(color = if (positionMs >= word.timeMs) sungColor else pendingColor)
            ) {
                append(word.text)
            }
        }
    }
}

/**
 * Danh sách lời đồng bộ: dòng đang phát tô màu nhấn, auto-scroll theo vị trí phát,
 * bấm một dòng để seek tới đó. `positionMs` thay đổi 250 ms/lần từ position ticker.
 */
@Composable
private fun SyncedLyricsList(
    lines: List<LyricLine>,
    isPlaying: Boolean,
    positionProvider: () -> Long,
    onSeekLine: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val listState = rememberLazyListState()

    // Vị trí phát cập nhật theo từng khung hình (16ms) từ provider nội suy — không
    // phụ thuộc tick 250ms của player, nhờ vậy highlight và vệt chạy chữ trôi mượt
    // đúng nhịp. Pause thì đóng băng ở vị trí hiện tại.
    var framePositionMs by remember { mutableLongStateOf(0L) }
    LaunchedEffect(lines, isPlaying, positionProvider) {
        while (isPlaying) {
            withFrameNanos { }
            framePositionMs = positionProvider()
        }
        framePositionMs = positionProvider()
    }

    val activeIndex = remember(framePositionMs, lines) {
        activeLyricIndex(lines, framePositionMs)
    }

    // Vệt chạy chữ: đầu dòng đến vị trí phát hiện tại tô màu nhấn, phần còn lại mờ.
    //
    // Điểm kết thúc lấy từ mốc kết thúc THẬT của dòng khi nguồn có cấp (`endTimeMs`,
    // limusic và TTML đều có). Trước đây luôn kéo dài tới đầu dòng kế: với nhạc có
    // khoảng lặng dài giữa hai câu, vệt bò rất chậm và lệch hẳn so với giọng hát —
    // người dùng thấy chữ "chạy không khớp nhạc". Không có endTimeMs mới ước lượng
    // theo độ dài câu (không vượt quá đầu dòng kế).
    val activeLine = lines.getOrNull(activeIndex)
    val activeStart = activeLine?.timeMs ?: 0L
    val nextStart = lines.getOrNull(activeIndex + 1)?.timeMs
    val sweepEnd = activeLine?.endTimeMs
        ?: nextStart
        ?: (if (activeStart > 0L) activeStart + SWEEP_FALLBACK_LINE_MS else 0L)
    val sweepFraction = if (activeIndex >= 0 && sweepEnd > activeStart) {
        // Chặn ở 0.999 thay vì 1.0: hai color stop trùng vị trí trong brush gradient
        // không cho kết quả ổn định, còn 0.999 mắt thường không phân biệt được.
        ((framePositionMs - activeStart).toFloat() / (sweepEnd - activeStart).toFloat())
            .coerceIn(0f, 0.999f)
    } else {
        0f
    }
    var lineWidthPx by remember { mutableLongStateOf(0L) }

    LaunchedEffect(activeIndex) {
        if (activeIndex >= 0) {
            if (activeIndex > 1) listState.animateScrollToItem(activeIndex - 1)
            else listState.animateScrollToItem(0)
        }
    }

    LazyColumn(
        state = listState,
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(MixtapeTokens.BgSurface)
            .padding(vertical = 8.dp)
    ) {
        itemsIndexed(lines) { index, line ->
            val active = index == activeIndex
            val base = Modifier
                .fillMaxWidth()
                .onSizeChanged { lineWidthPx = it.width.toLong() }
                .clickable {
                    line.timeMs?.let(onSeekLine)
                }
                .padding(horizontal = 16.dp, vertical = 8.dp)
            // Có timing từng từ thì tô đúng từ đang hát; không có mới rơi về vệt
            // chạy chữ theo thời lượng dòng.
            if (active && line.words.isNotEmpty()) {
                Text(
                    text = annotatedLyricLine(
                        line = line,
                        positionMs = framePositionMs,
                        sungColor = MixtapeTokens.AccentPrimary,
                        pendingColor = MixtapeTokens.TextSecondary
                    ),
                    style = TextStyle(
                        fontSize = MixtapeTypography.bodyLarge.fontSize,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    modifier = base
                )
            } else if (active && isPlaying && lineWidthPx > 0L) {
                val accent = MixtapeTokens.AccentPrimary
                val dim = MixtapeTokens.TextSecondary
                val stops = arrayOf(
                    0f to accent,
                    sweepFraction to accent,
                    sweepFraction to dim,
                    1f to dim,
                )
                Text(
                    text = line.text,
                    style = TextStyle(
                        brush = Brush.horizontalGradient(
                            colorStops = stops,
                            startX = 0f,
                            endX = lineWidthPx.toFloat(),
                        ),
                        fontSize = MixtapeTypography.bodyLarge.fontSize,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    modifier = base
                )
            } else {
                Text(
                    text = line.text,
                    style = if (active) {
                        MixtapeTypography.bodyLarge.copy(fontWeight = FontWeight.SemiBold)
                    } else {
                        MixtapeTypography.bodyMedium
                    },
                    color = if (active) MixtapeTokens.AccentPrimary else MixtapeTokens.TextSecondary,
                    modifier = base
                )
            }
        }
    }
}

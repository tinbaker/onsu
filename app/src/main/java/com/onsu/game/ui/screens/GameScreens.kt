package com.onsu.game.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.onsu.data.local.entities.GameScoreEntity
import com.onsu.data.models.Track
import com.onsu.data.models.TrackSource
import com.onsu.game.audio.GameSoundPlayer
import com.onsu.game.audio.rememberGameSoundPlayer
import com.onsu.game.chart.Arrow
import com.onsu.game.chart.Difficulty
import com.onsu.game.chart.DifficultySpec
import com.onsu.game.chart.GameChart
import com.onsu.game.chart.spec
import com.onsu.game.engine.GamePhase
import com.onsu.game.engine.GameSnapshot
import com.onsu.game.engine.GameStateMachine
import com.onsu.game.engine.Rank
import com.onsu.game.engine.GameRank
import com.onsu.game.engine.ScoreCalculator
import com.onsu.game.engine.ScoreSummary
import com.onsu.game.haptics.GameHaptics
import com.onsu.game.haptics.rememberGameHaptics
import com.onsu.game.timing.ChoreographerFrameSource
import com.onsu.game.timing.FrameSource
import com.onsu.game.timing.GameClock
import com.onsu.i18n.LocalStrings
import com.onsu.i18n.difficultyLabel
import com.onsu.ui.components.BeatBar
import com.onsu.ui.components.BeatButton
import com.onsu.ui.components.DifficultySegmented
import com.onsu.ui.components.DirectionPad
import com.onsu.ui.components.SourceBadge
import com.onsu.ui.components.formatTime
import com.onsu.ui.components.rememberBottomOverscrollRefresh
import com.onsu.ui.theme.MixtapeTokens
import com.onsu.ui.theme.MixtapeTypography
import com.onsu.ui.theme.inheritColor

/** Source filter for the game's song picker: exactly two categories, no "All". */
private enum class GameSongFilter { ONLINE, DEVICE }

/** The setup is a two-step wizard: choose a song, then choose its difficulty. */
private enum class GameSetupStep { SONG, DIFFICULTY }

/**
 * Song + difficulty picker, reached from the 5th bottom-nav "Game" tab.
 *
 * `songs` already merges device audio with the online catalog AND the Discover
 * queue (see `GameSongPool`). Search and the two source chips only narrow what is
 * displayed; they never decide what can be played.
 *
 * Search is hidden by default, like on the Discover screen: only a small icon at
 * the TOP LEFT is shown, and tapping it expands the field inline. Step 1 lists the
 * songs; picking one moves to step 2, which asks for a difficulty, shows the Top 10
 * for that song+difficulty, and enables Start once a difficulty is picked. The
 * step is local state, so re-entering the Game tab always starts again at step 1.
 */
@Composable
fun GameSetupScreen(
    songs: List<Track>,
    selectedSongId: String?,
    difficulty: Difficulty,
    onSelectSong: (Track) -> Unit,
    onSelectDifficulty: (Difficulty) -> Unit,
    onStart: () -> Unit,
    topScores: List<GameScoreEntity> = emptyList(),
    /** Entering from Now Playing already knows the song, so skip straight to step 2. */
    startAtDifficulty: Boolean = false,
    isRefreshingSongs: Boolean = false,
    onRefreshSongs: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val strings = LocalStrings.current
    var query by remember { mutableStateOf("") }
    var sourceFilter by remember { mutableStateOf(GameSongFilter.ONLINE) }
    var step by remember {
        mutableStateOf(
            if (startAtDifficulty && selectedSongId != null) GameSetupStep.DIFFICULTY
            else GameSetupStep.SONG
        )
    }
    var difficultyPicked by remember { mutableStateOf(false) }
    var searchExpanded by remember { mutableStateOf(false) }

    val shown = remember(songs, query, sourceFilter) {
        val q = query.trim()
        songs.filter { track ->
            val matchesQuery = q.isEmpty() ||
                track.title.contains(q, ignoreCase = true) ||
                track.artist.contains(q, ignoreCase = true)
            val matchesSource = when (sourceFilter) {
                GameSongFilter.ONLINE -> track.source != TrackSource.LOCAL
                GameSongFilter.DEVICE -> track.source == TrackSource.LOCAL
            }
            matchesQuery && matchesSource
        }
    }
    val selectedSong = remember(songs, selectedSongId) {
        songs.firstOrNull { it.id == selectedSongId }
    }

    fun backToSongs() {
        step = GameSetupStep.SONG
        difficultyPicked = false
        searchExpanded = false
    }

    // Nested handler wins over the host's GAME_SETUP -> MAIN handler, so Back on
    // step 2 returns to the song list instead of leaving the Game tab.
    BackHandler(enabled = step == GameSetupStep.DIFFICULTY) { backToSongs() }

    Column(modifier = modifier.fillMaxSize().padding(MixtapeTokens.Space4)) {
        // Discover-style header: search affordance is just a small icon on the LEFT,
        // never a permanently visible search bar. The title comes from strings
        // (currently "Onsu!").
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            IconButton(
                onClick = {
                    when {
                        step == GameSetupStep.DIFFICULTY -> {
                            backToSongs()
                            searchExpanded = true
                        }
                        searchExpanded -> {
                            searchExpanded = false
                            query = ""
                        }
                        else -> searchExpanded = true
                    }
                },
                modifier = Modifier.size(48.dp).testTag("game_open_search")
            ) {
                Icon(
                    Icons.Default.Search,
                    contentDescription = strings.gameSearch,
                    tint = MixtapeTokens.TextPrimary
                )
            }
            Text(
                strings.gameSetupTitle,
                style = MixtapeTypography.displayLarge,
                modifier = Modifier.weight(1f).testTag("game_title")
            )
        }

        if (step == GameSetupStep.SONG) {
            Spacer(modifier = Modifier.height(MixtapeTokens.Space2))
            Text(
                strings.gameSetupSubtitle,
                style = MixtapeTypography.bodyMedium,
                color = MixtapeTokens.TextSecondary
            )
        }

        when (step) {
            GameSetupStep.SONG -> GameSongPicker(
                songs = songs,
                shown = shown,
                query = query,
                searchExpanded = searchExpanded,
                onCloseSearch = { searchExpanded = false },
                onQueryChange = { query = it },
                sourceFilter = sourceFilter,
                onFilterChange = { sourceFilter = it },
                selectedSongId = selectedSongId,
                isRefreshing = isRefreshingSongs,
                onRefresh = onRefreshSongs,
                onSelectSong = { track ->
                    onSelectSong(track)
                    difficultyPicked = false
                    searchExpanded = false
                    step = GameSetupStep.DIFFICULTY
                },
                modifier = Modifier.weight(1f)
            )

            GameSetupStep.DIFFICULTY -> GameDifficultyPicker(
                song = selectedSong,
                difficulty = difficulty,
                picked = difficultyPicked,
                topScores = topScores,
                onSelectDifficulty = {
                    onSelectDifficulty(it)
                    difficultyPicked = true
                },
                onChangeSong = { backToSongs() },
                onStart = onStart,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

/**
 * Step 1: two source chips + song list. The search field only appears on demand.
 *
 * The list is wrapped in a [PullToRefreshBox] mirroring the Discover tab: pulling
 * down from the top force-reloads the online catalog so the picker offers a fresh
 * set of songs without leaving the Game tab.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GameSongPicker(
    songs: List<Track>,
    shown: List<Track>,
    query: String,
    searchExpanded: Boolean,
    onCloseSearch: () -> Unit,
    onQueryChange: (String) -> Unit,
    sourceFilter: GameSongFilter,
    onFilterChange: (GameSongFilter) -> Unit,
    selectedSongId: String?,
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
    onSelectSong: (Track) -> Unit,
    modifier: Modifier = Modifier
) {
    val strings = LocalStrings.current
    // Same gesture as Discover: exhausting the list and pulling further reloads.
    val bottomRefresh = rememberBottomOverscrollRefresh(
        enabled = !isRefreshing,
        onRefresh = onRefresh
    )
    Column(modifier = modifier.fillMaxWidth()) {
        Spacer(modifier = Modifier.height(MixtapeTokens.Space4))
        Text(
            strings.gamePickSong,
            style = MixtapeTypography.labelSmall,
            color = MixtapeTokens.TextSecondary
        )
        Spacer(modifier = Modifier.height(MixtapeTokens.Space2))

        if (searchExpanded) {
            OutlinedTextField(
                value = query,
                onValueChange = onQueryChange,
                placeholder = { Text(strings.searchPlaceholder, maxLines = 1) },
                singleLine = true,
                trailingIcon = {
                    IconButton(onClick = {
                        onQueryChange("")
                        onCloseSearch()
                    }) {
                        Icon(Icons.Default.Close, contentDescription = strings.gameSearch)
                    }
                },
                modifier = Modifier.fillMaxWidth().testTag("game_song_search")
            )
            Spacer(modifier = Modifier.height(MixtapeTokens.Space2))
        }
        GameSourceFilterRow(current = sourceFilter, onSelect = onFilterChange)
        Spacer(modifier = Modifier.height(MixtapeTokens.Space2))

        if (shown.isEmpty()) {
            PullToRefreshBox(
                isRefreshing = isRefreshing,
                onRefresh = onRefresh,
                modifier = Modifier.weight(1f).fillMaxWidth().testTag("game_pull_to_refresh")
            ) {
                // Must be scrollable for the pull gesture to be delivered, exactly
                // like the Discover offline state.
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .nestedScroll(bottomRefresh)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = MixtapeTokens.Space4),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        when {
                            songs.isEmpty() -> strings.gameNoSongs
                            query.isNotBlank() -> strings.gameNoMatches
                            sourceFilter == GameSongFilter.ONLINE -> strings.gameNoOnlineSongs
                            else -> strings.gameNoMatches
                        },
                        style = MixtapeTypography.bodyMedium,
                        color = MixtapeTokens.TextSecondary,
                        textAlign = TextAlign.Center
                    )
                }
            }
        } else {
            PullToRefreshBox(
                isRefreshing = isRefreshing,
                onRefresh = onRefresh,
                modifier = Modifier.weight(1f).fillMaxWidth().testTag("game_pull_to_refresh")
            ) {
                LazyColumn(
                    modifier = Modifier.fillMaxSize().nestedScroll(bottomRefresh).testTag("game_song_list"),
                    verticalArrangement = Arrangement.spacedBy(MixtapeTokens.Space1)
                ) {
                    items(shown, key = { it.id }) { track ->
                        GameSongRow(
                            track = track,
                            selected = track.id == selectedSongId,
                            onClick = { onSelectSong(track) }
                        )
                    }

                    // End-of-list reload feedback: the top pull indicator is off
                    // screen when the user triggers the refresh from the bottom.
                    item(key = "game_refresh_footer") {
                        Box(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            if (isRefreshing) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = MixtapeTokens.AccentPrimary
                                )
                            } else {
                                Text(
                                    text = strings.pagingEnd,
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

        Spacer(modifier = Modifier.height(MixtapeTokens.Space2))
        Text(
            strings.gamePickSongHint,
            style = MixtapeTypography.labelSmall,
            color = MixtapeTokens.TextSecondary,
            modifier = Modifier.testTag("game_pick_song_hint")
        )
    }
}

/** Step 2: selected song + "pick a difficulty" + Top 10 for that key + Start. */
@Composable
private fun GameDifficultyPicker(
    song: Track?,
    difficulty: Difficulty,
    picked: Boolean,
    topScores: List<GameScoreEntity>,
    onSelectDifficulty: (Difficulty) -> Unit,
    onChangeSong: () -> Unit,
    onStart: () -> Unit,
    modifier: Modifier = Modifier
) {
    val strings = LocalStrings.current
    // One LazyColumn for ALL step-2 content: on a short phone the selected song,
    // difficulty chips and all ten leaderboard rows stay reachable by scrolling,
    // while the two action buttons remain pinned at the bottom. A nested
    // LazyColumn inside a weighted Box would get squeezed to zero height.
    Column(modifier = modifier.fillMaxWidth()) {
        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth().testTag("game_setup_leaderboard"),
            verticalArrangement = Arrangement.spacedBy(MixtapeTokens.Space2)
        ) {
            item(key = "selected_song") {
                Column(modifier = Modifier.fillMaxWidth().testTag("game_selected_song")) {
                    Text(
                        strings.gameSelectedSong,
                        style = MixtapeTypography.labelSmall,
                        color = MixtapeTokens.TextSecondary
                    )
                    Spacer(modifier = Modifier.height(MixtapeTokens.Space1))
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MixtapeTokens.BgSurface),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth().padding(MixtapeTokens.Space3)
                        ) {
                            Icon(
                                Icons.Default.MusicNote,
                                contentDescription = null,
                                tint = MixtapeTokens.AccentPrimary,
                                modifier = Modifier.size(24.dp)
                            )
                            Spacer(modifier = Modifier.width(MixtapeTokens.Space3))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    song?.title.orEmpty(),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    style = MixtapeTypography.bodyLarge,
                                    color = MixtapeTokens.TextPrimary
                                )
                                Text(
                                    song?.artist.orEmpty(),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    style = MixtapeTypography.labelSmall,
                                    color = MixtapeTokens.TextSecondary
                                )
                            }
                            if (song != null) {
                                Spacer(modifier = Modifier.width(MixtapeTokens.Space2))
                                SourceBadge(source = song.source)
                            }
                        }
                    }
                }
            }

            item(key = "difficulty") {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        strings.gamePickDifficulty,
                        style = MixtapeTypography.titleLarge.copy(fontWeight = FontWeight.Bold),
                        color = MixtapeTokens.AccentPrimary,
                        modifier = Modifier.testTag("game_difficulty_prompt")
                    )
                    Spacer(modifier = Modifier.height(MixtapeTokens.Space2))
                    DifficultySegmented(
                        // Nothing is preselected: while `picked` is false all four
                        // segments stay off, so it is obvious a choice is required.
                        current = if (picked) difficulty else null,
                        onSelect = onSelectDifficulty
                    )
                    Spacer(modifier = Modifier.height(MixtapeTokens.Space1))
                    Text(
                        if (picked) strings.gameHowTo else strings.gamePickDifficultyHint,
                        style = MixtapeTypography.bodyMedium,
                        color = if (picked) MixtapeTokens.AccentPrimary else MixtapeTokens.TextSecondary,
                        modifier = Modifier.testTag("game_difficulty_hint")
                    )
                }
            }

            // No difficulty chosen yet => no leaderboard. Showing the Top 10 of a
            // default tier while every segment is off would contradict the UI.
            if (picked) {
                item(key = "leaderboard_title") {
                    Text(
                        strings.gameLeaderboard + " · " + strings.difficultyLabel(difficulty),
                        style = MixtapeTypography.labelSmall,
                        color = MixtapeTokens.TextSecondary,
                        modifier = Modifier.testTag("game_setup_leaderboard_title")
                    )
                }

                // Top 10 for the CURRENT (song, difficulty, chart version). The host's
                // Flow is keyed by those values, so tapping a difficulty chip refreshes it.
                if (topScores.isEmpty()) {
                    item(key = "no_scores") {
                        Text(
                            strings.gameNoScores,
                            style = MixtapeTypography.bodyMedium,
                            color = MixtapeTokens.TextSecondary
                        )
                    }
                } else {
                    itemsIndexed(topScores, key = { _, row -> "score_${row.id}" }) { index, row ->
                        LeaderboardRow(rank = index + 1, row = row)
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(MixtapeTokens.Space2))
        TextButton(
            onClick = onChangeSong,
            modifier = Modifier.fillMaxWidth().testTag("game_change_song")
        ) {
            Text(strings.gameBackToSongs)
        }
        Button(
            onClick = onStart,
            enabled = picked && song != null,
            modifier = Modifier.fillMaxWidth().height(56.dp).testTag("game_start_button")
        ) {
            // `inheritColor` để nút tự quyết màu chữ: khi chưa chọn bài, nút bị vô hiệu
            // hoá và phải mờ đi. Màu ghi sẵn trong style sẽ đè cả màu disabled, khiến
            // nút trông như vẫn bấm được.
            Text(
                strings.gameStart,
                style = MixtapeTypography.bodyLarge.copy(fontWeight = FontWeight.Bold).inheritColor
            )
        }
    }
}

@Composable
private fun GameSourceFilterRow(
    current: GameSongFilter,
    onSelect: (GameSongFilter) -> Unit
) {
    val strings = LocalStrings.current
    val shape = RoundedCornerShape(12.dp)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(40.dp)
            .background(MixtapeTokens.BgSurface, shape)
            .border(1.dp, MixtapeTokens.BgRaised, shape)
            .padding(3.dp)
            .testTag("game_source_filter")
    ) {
        GameSongFilter.entries.forEach { filter ->
            val selected = filter == current
            val label = when (filter) {
                GameSongFilter.ONLINE -> strings.gameFilterOnline
                GameSongFilter.DEVICE -> strings.gameFilterDevice
            }
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxSize()
                    .clip(RoundedCornerShape(9.dp))
                    .background(if (selected) MixtapeTokens.AccentPrimary else Color.Transparent)
                    .clickable { onSelect(filter) }
                    .testTag("game_source_${filter.name}")
            ) {
                Text(
                    label,
                    style = MixtapeTypography.labelSmall,
                    color = if (selected) Color.White else MixtapeTokens.TextSecondary,
                    textAlign = TextAlign.Center,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun GameSongRow(track: Track, selected: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(10.dp)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .height(MixtapeTokens.TrackRowHeight)
            .clip(shape)
            .background(
                if (selected) MixtapeTokens.BgRaised else MixtapeTokens.BgSurface,
                shape
            )
            .border(
                1.dp,
                if (selected) MixtapeTokens.AccentPrimary else Color.Transparent,
                shape
            )
            .clickable(onClick = onClick)
            .padding(horizontal = MixtapeTokens.Space3)
            .testTag("game_song_${track.id}")
    ) {
        Icon(
            Icons.Default.MusicNote,
            contentDescription = null,
            tint = if (selected) MixtapeTokens.AccentPrimary else MixtapeTokens.TextSecondary,
            modifier = Modifier.size(22.dp)
        )
        Spacer(modifier = Modifier.width(MixtapeTokens.Space3))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                track.title,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MixtapeTypography.bodyLarge,
                color = MixtapeTokens.TextPrimary
            )
            Text(
                track.artist,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MixtapeTypography.labelSmall,
                color = MixtapeTokens.TextSecondary
            )
        }
        Spacer(modifier = Modifier.width(MixtapeTokens.Space2))
        SourceBadge(source = track.source)
        Spacer(modifier = Modifier.width(MixtapeTokens.Space2))
        Text(
            if (track.durationMs > 0L) track.durationFormatted else formatTime(0L),
            style = MixtapeTypography.labelSmall,
            color = MixtapeTokens.TextSecondary
        )
    }
}

/** Production frame source. Tests inject a no-op one to avoid a live frame loop. */
@Composable
private fun rememberGameFrameSource(): FrameSource = remember { ChoreographerFrameSource() }

/**
 * Live gameplay.
 *
 * The Choreographer loop only drives rendering and slot boundaries; every judged
 * input passes a `System.nanoTime()` value taken at pointer DOWN into
 * [GameClock.elapsedMs], preserving sub-frame precision for the beat judgment.
 * Pausing re-anchors that clock to `GameStateMachine.frozenElapsedMs`.
 */
@Composable
fun GamePlayScreen(
    songTitle: String,
    difficulty: Difficulty,
    chart: GameChart,
    songEnded: Boolean,
    onFinish: (ScoreSummary) -> Unit,
    onPauseAudio: () -> Unit,
    onResumeAudio: () -> Unit,
    onQuitRequest: () -> Unit,
    soundPlayer: GameSoundPlayer = rememberGameSoundPlayer(),
    frameSource: FrameSource = rememberGameFrameSource(),
    /** Settings toggle: when false the phone never vibrates on a BEAT press. */
    hapticsEnabled: Boolean = false,
    haptics: GameHaptics = rememberGameHaptics(),
    modifier: Modifier = Modifier
) {
    val strings = LocalStrings.current
    val spec = difficulty.spec

    val machine = remember(chart, difficulty) { GameStateMachine(chart, spec) }
    val finishGuard = remember(machine) { mutableStateOf(false) }
    var snapshot by remember(machine) { mutableStateOf(machine.snapshot()) }
    // Kept as a State object (not `by`) so only LiveBeatBar subscribes to the
    // 60 Hz frame value; the pad, arrow row and HUD stay out of that recomposition.
    val frameMs = remember(machine) { mutableStateOf(0.0) }
    var paused by remember(machine) { mutableStateOf(false) }

    val currentOnFinish by rememberUpdatedState(onFinish)
    val currentOnQuitRequest by rememberUpdatedState(onQuitRequest)
    val currentPauseAudio by rememberUpdatedState(onPauseAudio)
    val currentResumeAudio by rememberUpdatedState(onResumeAudio)

    // Cumulative score over the WHOLE chart, so it climbs on every judged beat
    // instead of reporting a relative average. Only recomputed when a phrase is
    // added to the outcome list — never on the 60 Hz frame loop.
    var liveScore by remember(machine) { mutableStateOf(0) }
    var judgedCount by remember(machine) { mutableStateOf(0) }
    fun refreshLiveScore() {
        val outcomes = machine.outcomesSnapshot
        if (outcomes.size != judgedCount) {
            judgedCount = outcomes.size
            liveScore = ScoreCalculator.liveScore(outcomes, chart.phraseCount)
        }
    }

    val clock = remember(machine) {
        GameClock(frameSource = frameSource) { elapsed ->
            machine.onTick(elapsed)
            frameMs.value = elapsed
            // GameSnapshot is a data class: an unchanged snapshot is skipped by
            // mutableStateOf's structural equality, so only the beat bar recomposes
            // on most frames.
            snapshot = machine.snapshot()
            // A missed/expired beat is finalized by onTick, not by a tap.
            refreshLiveScore()
        }
    }

    fun finishRun() {
        if (finishGuard.value) return
        finishGuard.value = true
        clock.pause()
        currentOnFinish(machine.summary())
    }

    fun pauseGame() {
        if (paused || finishGuard.value) return
        paused = true
        machine.pause()
        clock.pause()
        currentPauseAudio()
        snapshot = machine.snapshot()
    }

    fun resumeGame() {
        if (!paused || finishGuard.value) return
        paused = false
        val frozen = machine.frozenElapsedMs
        machine.resume()
        clock.resume(frozen)
        currentResumeAudio()
        snapshot = machine.snapshot()
    }

    LaunchedEffect(machine) {
        machine.start()
        snapshot = machine.snapshot()
        clock.start()
    }

    DisposableEffect(machine) {
        onDispose { clock.stop() }
    }

    LaunchedEffect(snapshot.phase) {
        if (snapshot.phase == GamePhase.FINISHED) finishRun()
    }

    // Media3 STATE_ENDED: end the run early and normalize over the phrases actually
    // completed. This is a real playback signal, not a guess from the 250 ms ticker.
    LaunchedEffect(songEnded) {
        if (songEnded && !finishGuard.value) {
            machine.finishEarly()
            snapshot = machine.snapshot()
            finishRun()
        }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, machine) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) pauseGame()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    Box(modifier = modifier.fillMaxSize().background(MixtapeTokens.BgBase)) {
        Column(modifier = Modifier.fillMaxSize().padding(MixtapeTokens.Space4)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        songTitle,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MixtapeTypography.titleLarge,
                        color = MixtapeTokens.TextPrimary
                    )
                    Text(
                        strings.difficultyLabel(difficulty) + " · " +
                            strings.gamePhrase.format(snapshot.phraseIndex + 1, snapshot.phraseCount),
                        style = MixtapeTypography.labelSmall,
                        color = MixtapeTokens.TextSecondary
                    )
                }
                TextButton(onClick = { if (!paused) pauseGame() }) {
                    Text(strings.pause, style = MixtapeTypography.labelSmall.inheritColor)
                }
                TextButton(onClick = { currentOnQuitRequest() }) {
                    Text(
                        strings.gameQuit,
                        style = MixtapeTypography.labelSmall,
                        color = MixtapeTokens.StateDanger
                    )
                }
            }

            Spacer(modifier = Modifier.height(MixtapeTokens.Space2))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                HudValue(strings.gameCombo, snapshot.combo.toString())
                HudValue(strings.gameMaxCombo, snapshot.maxCombo.toString())
                Text(
                    snapshot.lastGrade?.name.orEmpty(),
                    style = MixtapeTypography.titleLarge.copy(fontWeight = FontWeight.Bold),
                    color = if (snapshot.lastGrade?.name == "PERFECT") {
                        MixtapeTokens.StateSuccess
                    } else {
                        MixtapeTokens.TextSecondary
                    }
                )
            }

            // Live score: refreshed whenever a phrase is judged (BEAT press, wrong
            // arrow or an expired slot), normalized over the full chart length.
            Spacer(modifier = Modifier.height(MixtapeTokens.Space2))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(MixtapeTokens.BgSurface)
                    .padding(horizontal = MixtapeTokens.Space3, vertical = MixtapeTokens.Space2)
            ) {
                Text(
                    strings.gameScoreLabel,
                    style = MixtapeTypography.labelSmall,
                    color = MixtapeTokens.TextSecondary
                )
                Text(
                    "%,d".format(liveScore),
                    style = MixtapeTypography.titleLarge.copy(fontWeight = FontWeight.Bold),
                    color = MixtapeTokens.AccentPrimary,
                    modifier = Modifier.testTag("game_live_score")
                )
            }

            Spacer(modifier = Modifier.height(MixtapeTokens.Space3))

            ArrowRow(
                arrows = snapshot.arrows,
                nextIndex = snapshot.nextArrowIndex,
                active = snapshot.phase == GamePhase.ARROWS && !paused
            )

            Spacer(modifier = Modifier.height(MixtapeTokens.Space3))

            LiveBeatBar(
                frameMs = frameMs,
                machine = machine,
                spec = spec,
                snapshot = snapshot
            )

            Spacer(modifier = Modifier.height(MixtapeTokens.Space3))

            Box(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                DirectionPad(
                    directions = spec.directions,
                    enabled = snapshot.phase == GamePhase.ARROWS && !paused,
                    combo = snapshot.combo,
                    onDirection = { code, tapNs ->
                        if (!paused && !finishGuard.value) {
                            machine.onArrow(code, clock.elapsedMs(tapNs))
                            // Feedback on the DOWN event, alongside the judged input,
                            // so the sound is not delayed by a frame or a recomposition.
                            soundPlayer.playArrow(code)
                            snapshot = machine.snapshot()
                            // A wrong arrow finalizes the phrase with a MISS, so the
                            // score must move even though no BEAT was pressed.
                            refreshLiveScore()
                        }
                    }
                )
            }

            Spacer(modifier = Modifier.height(MixtapeTokens.Space3))

            BeatButton(
                label = strings.gameBeat,
                enabled = snapshot.beatEnabled && !paused,
                onBeat = { tapNs ->
                    if (!paused && !finishGuard.value) {
                        val grade = machine.onBeat(clock.elapsedMs(tapNs))
                        // Pitch/volume follows the grade, so a PERFECT sounds brighter
                        // than a MISS without needing extra audio assets.
                        soundPlayer.playBeat(grade)
                        // Haptic on the same DOWN event as the sound and the judgment.
                        if (hapticsEnabled) haptics.beatHit()
                        snapshot = machine.snapshot()
                        refreshLiveScore()
                    }
                }
            )
        }

        if (paused) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.72f))
                    .testTag("game_pause_overlay"),
                contentAlignment = Alignment.Center
            ) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MixtapeTokens.BgSurface),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth().padding(MixtapeTokens.Space6)
                ) {
                    Column(
                        modifier = Modifier.padding(MixtapeTokens.Space6),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(strings.gamePaused, style = MixtapeTypography.displayLarge)
                        Spacer(modifier = Modifier.height(MixtapeTokens.Space4))
                        Button(
                            onClick = { resumeGame() },
                            modifier = Modifier.fillMaxWidth().height(52.dp)
                        ) {
                            Text(strings.gameResume, fontWeight = FontWeight.Bold)
                        }
                        Spacer(modifier = Modifier.height(MixtapeTokens.Space2))
                        TextButton(onClick = { currentOnQuitRequest() }) {
                            Text(strings.gameQuit, color = MixtapeTokens.StateDanger)
                        }
                    }
                }
            }
        }
    }
}

/**
 * Isolated frame-rate read. `frameMs.value` is observed only here, so the sweeping
 * bar animates at 60 Hz without recomposing the pad, arrow row or HUD each frame.
 */
@Composable
private fun LiveBeatBar(
    frameMs: State<Double>,
    machine: GameStateMachine,
    spec: DifficultySpec,
    snapshot: GameSnapshot
) {
    val slot = snapshot.slotMs.toFloat()
    BeatBar(
        progress = (machine.elapsedInPhraseMs(frameMs.value) / snapshot.slotMs)
            .toFloat().coerceIn(0f, 1f),
        targetRatio = snapshot.targetOffsetMs / slot,
        coolRatio = spec.coolWindowMs / slot,
        perfectRatio = spec.perfectWindowMs / slot
    )
}

@Composable
private fun HudValue(label: String, value: String) {
    Column {
        Text(label, style = MixtapeTypography.labelSmall, color = MixtapeTokens.TextSecondary)
        Text(
            value,
            style = MixtapeTypography.titleLarge,
            color = MixtapeTokens.TextPrimary,
            fontWeight = FontWeight.SemiBold
        )
    }
}

/**
 * Shows the DISPLAYED arrow direction. A red/reverse arrow is answered with the
 * opposite direction (`Arrow.requiredDirection`), matching Audition's red arrows.
 */
@Composable
private fun ArrowRow(arrows: List<Arrow>, nextIndex: Int, active: Boolean) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(MixtapeTokens.Space1),
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .height(64.dp)
            .background(MixtapeTokens.BgSurface, RoundedCornerShape(12.dp))
            .padding(horizontal = MixtapeTokens.Space2)
            .testTag("game_arrow_row")
    ) {
        arrows.forEachIndexed { index, arrow ->
            val done = index < nextIndex
            val current = index == nextIndex && active
            val shape = RoundedCornerShape(8.dp)
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .clip(shape)
                    .background(
                        if (current) MixtapeTokens.AccentPrimary.copy(alpha = 0.18f) else Color.Transparent
                    )
                    .border(
                        1.dp,
                        if (current) MixtapeTokens.AccentPrimary else Color.Transparent,
                        shape
                    )
            ) {
                val tint = when {
                    arrow.reverse -> MixtapeTokens.StateDanger
                    done -> MixtapeTokens.TextDisabled
                    current -> MixtapeTokens.AccentPrimary
                    else -> MixtapeTokens.TextPrimary
                }
                Text(
                    text = "↑",
                    modifier = Modifier.rotate(arrow.direction * 45f),
                    fontSize = 26.sp,
                    fontWeight = FontWeight.Bold,
                    color = tint
                )
            }
        }
    }
}

/** Final score, accuracy, max combo and the device-wide Top 10 for this chart. */
@Composable
fun GameResultsScreen(
    songTitle: String,
    difficulty: Difficulty,
    summary: ScoreSummary,
    topScores: List<GameScoreEntity>,
    onReplay: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val strings = LocalStrings.current

    Column(modifier = modifier.fillMaxSize().padding(MixtapeTokens.Space4)) {
        Text(strings.gameResultsTitle, style = MixtapeTypography.displayLarge)
        Text(
            songTitle + " · " + strings.difficultyLabel(difficulty),
            style = MixtapeTypography.bodyMedium,
            color = MixtapeTokens.TextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(modifier = Modifier.height(MixtapeTokens.Space4))

        Card(
            colors = CardDefaults.cardColors(containerColor = MixtapeTokens.BgSurface),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth().testTag("game_result_card")
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(MixtapeTokens.Space4),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                val rank = GameRank.from(summary)
                Text(
                    strings.gameRankLabel,
                    style = MixtapeTypography.labelSmall,
                    color = MixtapeTokens.TextSecondary
                )
                Text(
                    rank.label,
                    style = MixtapeTypography.displayLarge.copy(
                        fontSize = 56.sp,
                        fontWeight = FontWeight.Bold
                    ),
                    color = rankColor(rank),
                    modifier = Modifier.testTag("game_result_rank")
                )
                Spacer(modifier = Modifier.height(MixtapeTokens.Space3))
                Text(
                    strings.gameScoreLabel,
                    style = MixtapeTypography.labelSmall,
                    color = MixtapeTokens.TextSecondary
                )
                Text(
                    "%,d".format(summary.score),
                    style = MixtapeTypography.displayLarge.copy(fontWeight = FontWeight.Bold),
                    color = MixtapeTokens.AccentPrimary
                )
                Spacer(modifier = Modifier.height(MixtapeTokens.Space3))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    ResultStat(strings.gameAccuracy, "%.1f%%".format(summary.accuracy * 100.0))
                    ResultStat(strings.gameMaxCombo, summary.maxCombo.toString())
                    ResultStat(strings.gamePhrases, summary.phrases.toString())
                }
            }
        }

        Spacer(modifier = Modifier.height(MixtapeTokens.Space4))
        Text(
            strings.gameLeaderboard,
            style = MixtapeTypography.labelSmall,
            color = MixtapeTokens.TextSecondary
        )
        Spacer(modifier = Modifier.height(MixtapeTokens.Space2))

        if (topScores.isEmpty()) {
            Box(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    strings.gameNoScores,
                    style = MixtapeTypography.bodyMedium,
                    color = MixtapeTokens.TextSecondary,
                    textAlign = TextAlign.Center
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth().testTag("game_leaderboard"),
                verticalArrangement = Arrangement.spacedBy(MixtapeTokens.Space1)
            ) {
                itemsIndexed(topScores, key = { _, row -> row.id }) { index, row ->
                    LeaderboardRow(rank = index + 1, row = row)
                }
            }
        }

        Spacer(modifier = Modifier.height(MixtapeTokens.Space3))
        Button(
            onClick = onReplay,
            modifier = Modifier.fillMaxWidth().height(52.dp).testTag("game_replay_button")
        ) {
            Text(strings.gameReplay, fontWeight = FontWeight.Bold)
        }
        Spacer(modifier = Modifier.height(MixtapeTokens.Space1))
        TextButton(onClick = onBack, modifier = Modifier.fillMaxWidth()) {
            Text(strings.gameBackToSongs)
        }
    }
}

@Composable
private fun rankColor(rank: Rank): Color = when (rank) {
    Rank.SS, Rank.S -> MixtapeTokens.AccentPrimary
    Rank.A, Rank.B -> MixtapeTokens.StateSuccess
    Rank.C -> MixtapeTokens.StateWarn
    Rank.D -> MixtapeTokens.StateDanger
}

@Composable
private fun ResultStat(label: String, value: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, style = MixtapeTypography.titleLarge, color = MixtapeTokens.TextPrimary)
        Text(label, style = MixtapeTypography.labelSmall, color = MixtapeTokens.TextSecondary)
    }
}

@Composable
private fun LeaderboardRow(rank: Int, row: GameScoreEntity) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .height(44.dp)
            .background(MixtapeTokens.BgSurface, RoundedCornerShape(8.dp))
            .padding(horizontal = MixtapeTokens.Space3)
    ) {
        Text(
            "#$rank",
            style = MixtapeTypography.labelSmall,
            color = MixtapeTokens.AccentPrimary,
            modifier = Modifier.width(32.dp)
        )
        Text(
            row.playerName,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = MixtapeTypography.bodyMedium,
            color = MixtapeTokens.TextPrimary,
            modifier = Modifier.weight(1f)
        )
        Text(
            "%,d".format(row.score),
            style = MixtapeTypography.bodyLarge.copy(fontWeight = FontWeight.Bold),
            color = MixtapeTokens.TextPrimary
        )
    }
}

@Composable
fun GameQuitDialog(onConfirm: () -> Unit, onDismiss: () -> Unit) {
    val strings = LocalStrings.current
    Dialog(onDismissRequest = onDismiss) {
        Card(
            colors = CardDefaults.cardColors(containerColor = MixtapeTokens.BgSurface),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth().testTag("game_quit_dialog")
        ) {
            Column(modifier = Modifier.padding(MixtapeTokens.Space6)) {
                Text(strings.gameQuitTitle, style = MixtapeTypography.titleLarge)
                Spacer(modifier = Modifier.height(MixtapeTokens.Space3))
                Text(
                    strings.gameQuitBody,
                    style = MixtapeTypography.bodyMedium,
                    color = MixtapeTokens.TextSecondary
                )
                Spacer(modifier = Modifier.height(MixtapeTokens.Space4))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(onClick = onDismiss) {
                        Text(strings.cancel, color = MixtapeTokens.TextSecondary)
                    }
                    Spacer(modifier = Modifier.width(MixtapeTokens.Space2))
                    Button(
                        onClick = onConfirm,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MixtapeTokens.StateDanger
                        )
                    ) {
                        Text(strings.gameQuit)
                    }
                }
            }
        }
    }
}

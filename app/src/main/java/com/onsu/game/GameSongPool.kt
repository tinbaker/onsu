package com.onsu.game

import com.onsu.data.models.Track
import com.onsu.data.models.TrackSource

/**
 * Songs offered by the rhythm-game picker.
 *
 * The game used to receive only the SEARCH pool (`device audio + online catalog`).
 * That catalog is fetched asynchronously and can legitimately be empty (offline at
 * startup, remote API failure) while the Discover queue is still populated from a
 * restored playback session — so the picker showed device files only even though
 * online songs were visible one tab away.
 *
 * The Discover queue comes first so the exact tracks the user just saw are always
 * offered, followed by the full online catalog, downloaded/liked copies and device
 * audio. `distinctBy(id)` keeps the first (richest) copy of any duplicate.
 */
object GameSongPool {

    fun build(
        discoverQueue: List<Track>,
        onlineCatalog: List<Track>,
        downloaded: List<Track>,
        liked: List<Track>,
        local: List<Track>,
        /**
         * 0 keeps the natural order (first render). Any other value reshuffles the
         * online half, so an explicit pull-to-refresh visibly changes the list even
         * when the remote catalog hands back the same tracks.
         */
        shuffleSeed: Int = 0
    ): List<Track> {
        val merged = (discoverQueue + onlineCatalog + downloaded + liked + local)
            .filter { it.isPlayable }
            .distinctBy { it.id }

        if (shuffleSeed == 0) return merged

        // Device files keep their scan order at the end; only the online half is
        // resampled, which is what "new suggestions" means here.
        val online = merged.filter { it.source != TrackSource.LOCAL }
        val device = merged.filter { it.source == TrackSource.LOCAL }
        return online.shuffled(java.util.Random(shuffleSeed.toLong())) + device
    }

    /**
     * The song the user chose outside the picker (Now Playing, a playlist, the
     * library) must always be selectable, even when it is not in the catalog or the
     * Discover queue — otherwise the difficulty step shows a blank song and Start
     * stays disabled.
     */
    fun ensureSelectable(pool: List<Track>, selected: Track?): List<Track> {
        if (selected == null || pool.any { it.id == selected.id }) return pool
        return listOf(selected) + pool
    }

    fun hasOnline(tracks: List<Track>): Boolean =
        tracks.any { it.source != TrackSource.LOCAL }
}

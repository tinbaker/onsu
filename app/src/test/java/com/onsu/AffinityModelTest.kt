package com.onsu

import com.onsu.data.models.TasteLevel
import com.onsu.data.models.Track
import com.onsu.data.models.TrackSource
import com.onsu.scoring.AffinityModel
import com.onsu.scoring.artistKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/**
 * Test mô hình gu.
 *
 * Ba nhóm hành vi được kiểm tra, theo thứ tự quan trọng:
 *
 * 1. **Reward liên tục** — tỉ lệ hoàn thành phải cho ra điểm khác nhau. Đây là toàn bộ
 *    lý do thay `ScoringEngine`: bản cũ chấm "bỏ ở giây 8" và "bỏ ở phút thứ tư" giống
 *    nhau.
 * 2. **Học được** — sau vài lần nghe trọn một nghệ sĩ, nghệ sĩ đó phải lên đầu.
 * 3. **Ba chế độ khác nhau về bản chất** — cùng một dữ liệu, `EXPLORE` phải đẩy bài
 *    chưa nghe lên so với `FAMILIAR`.
 */
class AffinityModelTest {

    private fun track(
        id: String,
        artist: String,
        genre: String = "Pop",
        liked: Boolean = false,
        artistId: String = ""
    ) = Track(
        id = id,
        title = "Song $id",
        artist = artist,
        artistId = artistId,
        durationMs = 200_000L,
        genre = genre,
        source = TrackSource.YOUTUBE,
        sourceId = "vid_$id",
        isLiked = liked
    )

    private fun event(
        trackId: String,
        artist: String,
        genre: String = "Pop",
        completion: Float,
        liked: Boolean = false,
        atMs: Long = NOW,
        artistId: String = ""
    ) = AffinityModel.PlayEvent(
        track = track(trackId, artist, genre, liked, artistId),
        completionRatio = completion,
        liked = liked,
        playedAtMs = atMs
    )

    /**
     * Số ngẫu nhiên cố định để test tất định.
     *
     * Không dùng `Random(seed)` của Kotlin: nó vẫn phụ thuộc thứ tự gọi, nên một thay
     * đổi nhỏ ở chỗ khác (ví dụ thêm một lần lấy mẫu) sẽ làm hỏng test mà không liên
     * quan gì tới hành vi đang kiểm. Ở đây trả về hằng 0.5 cho mọi lần gọi — đủ để mẫu
     * Beta ra giá trị trung bình, tức test kiểm tra *thứ tự do dữ liệu quyết định*,
     * không phải do ngẫu nhiên.
     */
    /**
     * Mô hình tất định: mẫu Beta = trung bình, và đồng hồ đứng yên.
     *
     * Đồng hồ đứng yên ở [NOW] là mấu chốt: `rank()` mặc định đọc `System.currentTimeMillis()`,
     * nên nếu event được ghi ở mốc 1_000_000 (1970) mà chấm điểm ở mốc thật (2026) thì
     * mọi bằng chứng đã decay về 0 và mô hình "quên" sạch — đúng như thiết kế, nhưng
     * làm test đo sai thứ. Test nào muốn kiểm tra decay thì tự truyền mốc thời gian.
     */
    private fun deterministicModel() = AffinityModel(
        sampler = { a, b -> a / (a + b) },
        clock = { NOW }
    )

    private companion object {
        /** Mốc thời gian cố định cho mọi test. */
        const val NOW = 1_000_000_000_000L
    }

    // ---- Reward liên tục ----

    @Test
    fun `skipping at the start teaches less than finishing the song`() {
        val model = deterministicModel()

        model.observe(event("a", "Artist A", completion = 0.05f))
        model.observe(event("b", "Artist B", completion = 1.0f))

        val candidates = listOf(track("a", "Artist A"), track("b", "Artist B"))
        val ranked = model.rank(candidates, TasteLevel.BALANCED)

        assertEquals("b", ranked.first().track.id)
    }

    @Test
    fun `a late skip is not punished like an early one`() {
        val model = deterministicModel()

        // Cùng là "bỏ", nhưng ở 80% thì gần như đã nghe trọn.
        model.observe(event("early", "Early Artist", completion = 0.10f))
        model.observe(event("late", "Late Artist", completion = 0.80f))

        val candidates = listOf(track("early", "Early Artist"), track("late", "Late Artist"))
        val ranked = model.rank(candidates, TasteLevel.BALANCED)

        assertEquals("late", ranked.first().track.id)
    }

    @Test
    fun `a like lifts a track even when it was skipped early`() {
        val model = deterministicModel()

        model.observe(event("liked", "Liked Artist", completion = 0.05f, liked = true))
        model.observe(event("plain", "Plain Artist", completion = 0.05f, liked = false))

        val ranked = model.rank(
            listOf(track("liked", "Liked Artist"), track("plain", "Plain Artist")),
            TasteLevel.BALANCED
        )

        assertEquals("liked", ranked.first().track.id)
    }

    @Test
    fun `repeating a song within a day counts as a strong positive`() {
        val model = deterministicModel()
        val hour = 60 * 60 * 1000L

        // Nghe dở lần đầu, rồi nghe lại trong cùng ngày: repeat là tín hiệu dương.
        model.observe(event("repeat", "Repeat Artist", completion = 0.30f, atMs = NOW))
        model.observe(event("repeat", "Repeat Artist", completion = 0.30f, atMs = NOW + hour))
        model.observe(event("once", "Once Artist", completion = 0.30f, atMs = NOW))

        val ranked = model.rank(
            listOf(track("repeat", "Repeat Artist"), track("once", "Once Artist")),
            TasteLevel.BALANCED
        )

        assertEquals("repeat", ranked.first().track.id)
    }

    // ---- Học ----

    @Test
    fun `an artist listened to completion outranks an untouched one`() {
        val model = deterministicModel()
        repeat(3) { index ->
            model.observe(event("a$index", "Loved", completion = 1.0f, atMs = NOW + index))
        }

        val ranked = model.rank(
            listOf(track("x", "Loved"), track("y", "Never heard")),
            TasteLevel.BALANCED
        )

        assertEquals("Loved", ranked.first().track.artist)
    }

    @Test
    fun `skipping an artist repeatedly pushes it below an untouched one`() {
        val model = deterministicModel()
        repeat(5) { index ->
            model.observe(event("s$index", "Skipped", completion = 0.02f, atMs = NOW + index))
        }

        val ranked = model.rank(
            listOf(track("s", "Skipped"), track("u", "Untouched")),
            TasteLevel.BALANCED
        )

        assertEquals("Untouched", ranked.first().track.artist)
    }

    @Test
    fun `old evidence fades so a new taste can take over`() {
        val model = deterministicModel()
        val day = 24 * 60 * 60 * 1000L

        // Mê "Old" rất nhiều, nhưng từ 6 tháng trước.
        repeat(6) { index ->
            model.observe(event("o$index", "Old", completion = 1.0f, atMs = NOW - 180L * day + index))
        }
        // "New" chỉ 2 lần, nhưng gần đây.
        val sixMonths = NOW
        repeat(2) { index ->
            model.observe(
                event("n$index", "New", completion = 1.0f, atMs = sixMonths + index)
            )
        }

        val ranked = model.rank(
            listOf(track("o", "Old"), track("n", "New")),
            TasteLevel.BALANCED,
            nowMs = sixMonths + 1_000L
        )

        assertEquals(
            "Evidence older than a few half-lives must not outweigh recent listening",
            "New",
            ranked.first().track.artist
        )
    }

    @Test
    fun `name variants of the same artist share one arm when the id matches`() {
        val model = deterministicModel()
        model.observe(event("a", "Son Tung M-TP", completion = 1.0f, artistId = "UCsonTung"))
        model.observe(event("b", "Son Tung MTP", completion = 1.0f, artistId = "UCsonTung"))

        // Cùng artistId nhưng tên hiển thị khác — phải được chấm như một nghệ sĩ.
        val renamed = track("c", "Son Tung MTP", artistId = "UCsonTung")
        val other = track("d", "Someone Else", artistId = "UCother")

        val ranked = model.rank(listOf(renamed, other), TasteLevel.BALANCED)

        assertEquals("c", ranked.first().track.id)
    }

    @Test
    fun `artist key falls back to a normalised name when no id exists`() {
        assertEquals("sơn tùng m-tp", track("x", "  Sơn Tùng M-TP ").artistKey)
        assertEquals("UC123", track("y", "Whatever", artistId = "UC123").artistKey)
    }

    // ---- Ba chế độ ----

    @Test
    fun `explore mode favours unheard tracks over familiar ones`() {
        // Hai mô hình giống nhau, chỉ khác chế độ: cùng dữ liệu, khác thứ tự.
        fun rankedFor(style: TasteLevel): List<String> {
            val model = deterministicModel()
            // Chính bài "known" đã được nghe trọn nhiều lần -> vừa quen, vừa cũ.
            // "fresh" là nghệ sĩ hoàn toàn mới, chưa từng phát.
            repeat(3) { index ->
                model.observe(event("known", "Known", completion = 1.0f, atMs = NOW + index))
            }
            return model.rank(
                listOf(
                    track("known", "Known"),
                    track("fresh", "Never Heard")
                ),
                style,
                nowMs = NOW + 3
            ).map { it.track.id }
        }

        assertEquals("known", rankedFor(TasteLevel.FAMILIAR).first())
        assertEquals("fresh", rankedFor(TasteLevel.EXPLORE).first())
    }

    @Test
    fun `repeatedly exposed tracks lose novelty`() {
        val model = deterministicModel()
        repeat(5) { model.markExposed("stale", atMs = NOW + it) }

        val ranked = model.rank(
            listOf(track("stale", "A"), track("fresh", "B")),
            TasteLevel.EXPLORE
        )

        assertEquals("fresh", ranked.first().track.id)
    }

    // ---- Lý do ----

    @Test
    fun `reason names the artist once there is evidence for them`() {
        val model = deterministicModel()
        repeat(3) { index ->
            model.observe(event("a$index", "Vũ.", completion = 1.0f, atMs = NOW + index))
        }

        val scored = model.rank(listOf(track("a", "Vũ.")), TasteLevel.BALANCED).single()

        assertTrue(
            "Expected a FromArtist reason, got ${scored.reason}",
            scored.reason is AffinityModel.Reason.FromArtist
        )
    }

    @Test
    fun `reason is new-for-you when there is no evidence`() {
        val model = deterministicModel()
        val scored = model.rank(listOf(track("a", "Nobody")), TasteLevel.BALANCED).single()
        assertEquals(AffinityModel.Reason.NewForYou, scored.reason)
    }

    @Test
    fun `a liked track that has not played recently is explained as loved before`() {
        val model = deterministicModel()
        val scored = model.rank(
            listOf(track("a", "Artist", liked = true)),
            TasteLevel.BALANCED
        ).single()
        assertEquals(AffinityModel.Reason.LovedBefore, scored.reason)
    }

    // ---- Tính tất định ----

    @Test
    fun `ranking is stable within one call so the list does not jump while scrolling`() {
        val model = deterministicModel()
        val candidates = (1..10).map { track("t$it", "Artist $it") }

        val first = model.rank(candidates, TasteLevel.BALANCED).map { it.track.id }
        // Cùng tập dữ liệu nhưng đầu vào đảo thứ tự: kết quả phải y hệt.
        val second = model.rank(candidates.reversed(), TasteLevel.BALANCED).map { it.track.id }

        assertEquals("Same data must produce the same order", first, second)
    }

    @Test
    fun `reset forgets everything learned`() {
        val model = deterministicModel()
        repeat(3) { index ->
            model.observe(event("a$index", "Loved", completion = 1.0f, atMs = NOW + index))
        }
        model.reset()

        val ranked = model.rank(
            listOf(track("x", "Loved"), track("y", "Other")),
            TasteLevel.BALANCED
        )
        // Sau reset không còn bằng chứng nào: lý do phải quay về "mới cho bạn".
        assertTrue(ranked.all { it.reason == AffinityModel.Reason.NewForYou })
        assertEquals(0, model.observationCount)
    }

    @Test
    fun `random model still ranks every candidate exactly once`() {
        val model = AffinityModel(random = Random(42), clock = { NOW })
        // Có dữ liệu thật cho một nghệ sĩ, nếu không mọi lý do đều là "mới" — đúng
        // nhưng không kiểm tra được điều gì.
        repeat(4) { index ->
            model.observe(event("seed$index", "Artist 0", completion = 1.0f, atMs = NOW + index))
        }
        val candidates = (1..30).map { track("t$it", "Artist ${it % 7}") }

        val ranked = model.rank(candidates, TasteLevel.BALANCED, nowMs = NOW + 10)

        assertEquals(30, ranked.size)
        assertEquals(30, ranked.map { it.track.id }.distinct().size)
        // Có bằng chứng cho "Artist 0" thì phải có ít nhất một lý do cụ thể.
        assertNotEquals(
            "An artist with 4 completed plays must produce a concrete reason",
            0,
            ranked.count { it.reason !is AffinityModel.Reason.NewForYou }
        )
    }

    // ---- Nạp gu từ lịch sử tài khoản YouTube ----


    /**
     * Recency must matter at equal volume. (A pile of old plays legitimately outweighs a
     * single recent one — that is what volume means — so the comparison here is one
     * recent entry against one older entry, not one against a hundred.)
     */
    @Test
    fun `a recent entry weighs more than an equally frequent older one`() {
        val entries = buildList {
            add(track("r1", "Recent Artist"))
            repeat(30) { index -> add(track("pad" + index, "Padding " + index)) }
            add(track("old1", "Older Artist"))
        }

        val model = deterministicModel().apply { seedFromHistory(entries) }

        val recent = track("c1", "Recent Artist")
        val older = track("c2", "Older Artist")
        val ranked = model.rank(listOf(recent, older), TasteLevel.BALANCED, NOW)

        assertEquals("c1", ranked.first().track.id)
    }

    /**
     * The cap has to be observable on the **artist** arm. Comparing whole scores would be
     * misleading here: every track shares one genre, so a candidate would still score
     * higher purely from genre evidence even with its artist arm untouched.
     */
    @Test
    fun `entries beyond the cap are ignored`() {
        val entries = buildList {
            repeat(120) { index -> add(track("filler" + index, "Filler " + index, genre = "Pop")) }
            add(track("deep", "Buried Artist", genre = "Jazz"))
        }

        val seeded = deterministicModel().apply { seedFromHistory(entries) }
        val untouched = deterministicModel()

        // Both the artist AND the genre must be unseen for the comparison to isolate the
        // cap: genre evidence alone would lift the score even with the artist arm cold.
        val candidate = track("x", "Buried Artist", genre = "Jazz")

        assertEquals(
            untouched.rank(listOf(candidate), TasteLevel.BALANCED, NOW).single().score,
            seeded.rank(listOf(candidate), TasteLevel.BALANCED, NOW).single().score,
            1e-6f
        )

        // Sanity check that the model really was fed something: a candidate in the
        // seeded genre must score higher than in the untouched model.
        val shared = track("y", "Filler 0", genre = "Pop")
        assertTrue(
            seeded.rank(listOf(shared), TasteLevel.BALANCED, NOW).single().score >
                untouched.rank(listOf(shared), TasteLevel.BALANCED, NOW).single().score
        )
    }

    /**
     * A one-entry history is the weakest possible signal: the user may have opened the
     * app once. It must never outweigh one completed listen.
     */
    @Test
    fun `a single history entry is weaker than one completed listen`() {
        val history = deterministicModel().apply {
            seedFromHistory(listOf(track("h1", "Son Tung")))
        }
        val listen = deterministicModel().apply {
            observeKeyed(
                trackId = "h1",
                artistKey = "son tung",
                genreKey = "pop",
                completionRatio = 1f,
                liked = false,
                playedAtMs = NOW
            )
        }

        val candidate = track("x", "Son Tung")
        assertTrue(
            history.rank(listOf(candidate), TasteLevel.BALANCED, NOW).single().score <
                listen.rank(listOf(candidate), TasteLevel.BALANCED, NOW).single().score
        )
    }

    @Test
    fun `empty history changes nothing`() {
        val model = deterministicModel()
        val before = model.rank(listOf(track("x", "A")), TasteLevel.BALANCED, NOW).single().score

        model.seedFromHistory(emptyList())

        val after = model.rank(listOf(track("x", "A")), TasteLevel.BALANCED, NOW).single().score
        assertEquals(before, after, 1e-6f)
    }
}

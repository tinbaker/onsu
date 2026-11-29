package com.onsu.scoring

import com.onsu.data.models.TasteLevel
import com.onsu.data.models.Track
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Mô hình gu nhạc của onsu: học từ hành vi nghe, không phải từ trọng số cố định.
 *
 * ## Vì sao phải thay `ScoringEngine`
 *
 * Bản cũ cộng 7 trọng số cố định (genre +0.40, artist +0.50, like +0.30, skip −0.25…).
 * Cách đó có ba lỗi không sửa được bằng cách chỉnh số:
 *
 * 1. **Tín hiệu nhị phân làm mất thông tin.** "Bỏ qua ở giây thứ 8" và "bỏ qua ở phút
 *    thứ tư" bị chấm cùng −0.25, dù ý nghĩa trái ngược: cái đầu là "không phải gu tôi",
 *    cái sau là "gần hết bài nhưng tôi phải đi". Mô hình này chấm theo **tỉ lệ hoàn
 *    thành**, nên hai trường hợp đó ra hai điểm khác nhau.
 *
 * 2. **Trọng số cố định không bao giờ già đi.** Một thể loại bạn mê năm ngoái vẫn được
 *    +0.40 mãi mãi. Ở đây bằng chứng được **giảm dần theo thời gian** (half-life 21
 *    ngày), nên gu hiện tại lấn dần gu cũ mà không cần reset tay.
 *
 * 3. **Không có khái niệm "chưa biết".** Mọi bài đều được chấm như nhau dù đã nghe 9
 *    lần hay chưa từng thấy. Ở đây mỗi nghệ sĩ/thể loại giữ một phân phối Beta, nên
 *    "nghe 2 lần, thích cả 2" khác hẳn "nghe 9 lần, thích 5" — dù điểm trung bình gần
 *    nhau. Đó chính là điều Thompson sampling cần để biết khi nào nên thử.
 *
 * ## Ba chế độ là ba trọng số, không phải ba tỉ lệ random
 *
 * Bản cũ chia pool thành 3 tier theo phân vị điểm rồi bốc 70/20/10 hay 40/40/20. Vì
 * điểm gần như trùng nhau (xem ghi chú về metadata ở `YouTubeMusicSource`), ba chế độ
 * chỉ khác nhau ở chỗ bốc ngẫu nhiên nhiều hay ít trên **cùng một thứ tự**.
 *
 * Ở đây [TasteLevel] điều khiển `noveltyWeight`, tức **mức độ ưu tiên cái mới so với
 * cái chắc chắn thích**. Khác biệt là về bản chất: chế độ Khám phá thật sự đẩy những
 * bài chưa từng phát lên, chứ không chỉ xáo trộn danh sách quen thuộc.
 *
 * ## Không dùng Random cho thứ tự hiển thị
 *
 * Thompson sampling được lấy mẫu **một lần cho mỗi lô** ([rank]), không lấy mẫu lại
 * cho từng bài. Nhờ vậy thứ tự trong một lô là tất định (cùng dữ liệu → cùng kết quả),
 * còn giữa các lô thì khác nhau. Nếu lấy mẫu từng bài, danh sách sẽ nhảy loạn mỗi lần
 * cuộn và người dùng mất cảm giác "app nhớ gu mình".
 */
class AffinityModel(
    private val random: Random = Random.Default,
    private val clock: () -> Long = System::currentTimeMillis,
    /**
     * Cách lấy một mẫu từ Beta(alpha, beta). `null` = Thompson sampling thật.
     *
     * Cho phép cắm vào để test kiểm tra **thứ tự do dữ liệu quyết định** thay vì kiểm
     * tra một chuỗi ngẫu nhiên cụ thể. Test truyền `{ a, b -> a / (a + b) }` (lấy giá
     * trị trung bình), nhờ vậy cùng dữ liệu luôn ra cùng thứ tự và assertion nói đúng
     * điều cần nói: "nghe trọn phải xếp trên bỏ ngang", không phải "một seed nào đó ra
     * thứ tự này".
     */
    private val sampler: ((alpha: Double, beta: Double) -> Double)? = null
) {

    /** Trọng số bằng chứng giảm một nửa sau mỗi 21 ngày. */
    private val halfLifeMs = 21.0 * 24 * 60 * 60 * 1000

    /**
     * Phân phối Beta của một "arm" (một nghệ sĩ hoặc một thể loại).
     *
     * `alpha` = 1 + tổng reward đã giảm dần; `beta` = 1 + tổng (1 − reward) đã giảm
     * dần. Khởi đầu Beta(1, 1) = đều, nghĩa là "chưa biết gì" — đúng trạng thái của
     * một nghệ sĩ chưa từng nghe.
     *
     * `decayedAtMs` để mỗi lần đọc chỉ phải giảm phần chênh lệch kể từ lần trước,
     * thay vì duyệt lại toàn bộ lịch sử nghe (O(1) thay vì O(số lần nghe)).
     */
    private class Arm(
        var alpha: Double = 1.0,
        var beta: Double = 1.0,
        var decayedAtMs: Long = 0L
    ) {
        fun decayTo(nowMs: Long, halfLifeMs: Double) {
            if (decayedAtMs == 0L) {
                decayedAtMs = nowMs
                return
            }
            val elapsed = (nowMs - decayedAtMs).toDouble()
            if (elapsed <= 0.0) return
            val factor = exp(-elapsed / halfLifeMs)
            // Chỉ phần "bằng chứng" (phần vượt quá prior 1.0) bị già đi; prior thì
            // không bao giờ mất, nếu không một arm lâu không gặp sẽ quay về 0 và mất
            // tính chất phân phối.
            alpha = 1.0 + (alpha - 1.0) * factor
            beta = 1.0 + (beta - 1.0) * factor
            decayedAtMs = nowMs
        }

        val mean: Double get() = alpha / (alpha + beta)
    }

    /** Lịch sử của một bài cụ thể: lần nghe cuối và số lần đã được đưa ra gợi ý. */
    private class TrackMemory(
        var lastPlayedMs: Long = 0L,
        var exposures: Int = 0,
        var exposuresWindowStartMs: Long = 0L
    )

    private val artistArms = mutableMapOf<String, Arm>()
    private val genreArms = mutableMapOf<String, Arm>()
    private val trackMemory = mutableMapOf<String, TrackMemory>()

    /** Tổng số quan sát, dùng cho bonus khám phá và để biết mô hình còn "non" không. */
    var observationCount: Int = 0
        private set

    // ---- Học ----

    /**
     * Một lần nghe đã kết thúc, kèm đủ ngữ cảnh để chấm điểm.
     *
     * Nhận **cả `Track`** chứ không nhận chuỗi `artistKey`/`genreKey` rời: cách cũ dễ
     * dẫn tới chỗ gọi truyền `track.artist` (tên thô) ở chỗ này và `track.artistKey`
     * (đã chuẩn hoá) ở chỗ khác, khiến cùng một nghệ sĩ bị tách thành hai arm. Lấy
     * khoá từ chính `Track` thì không thể lệch.
     */
    data class PlayEvent(
        val track: Track,
        val completionRatio: Float,
        val liked: Boolean,
        val playedAtMs: Long = System.currentTimeMillis()
    )

    /**
     * Ghi nhận một lần nghe và cập nhật gu.
     *
     * Reward không phải cờ nhị phân mà là một điểm liên tục trong 0..1:
     *
     * | Hoàn thành | Reward | Diễn giải |
     * |---|---|---|
     * | < 15%  | 0.00 | bỏ ngay — tín hiệu âm mạnh nhất |
     * | < 50%  | 0.35 | không hợp nhưng đã thử |
     * | < 85%  | 0.70 | nghe dở, có thể do bận |
     * | ≥ 85%  | 1.00 | nghe trọn — tín hiệu dương |
     *
     * Thả tim nâng sàn lên 0.85 chứ không cộng dồn: một bài bị bỏ ở giây 10 rồi được
     * thả tim là chuyện hiếm, và nếu có thì "thích" mới là ý định thật của người dùng.
     *
     * Nghe lại trong 24 giờ được cộng thêm: repeat là tín hiệu dương mạnh hơn like,
     * vì nó tốn thời gian thật chứ không chỉ một cú bấm.
     */
    fun observe(event: PlayEvent) {
        observeKeyed(
            trackId = event.track.id,
            artistKey = event.track.artistKey,
            genreKey = event.track.genreKey,
            completionRatio = event.completionRatio,
            liked = event.liked,
            playedAtMs = event.playedAtMs
        )
    }

    /**
     * Ghi nhận một lần nghe khi đã có sẵn **khoá đã chuẩn hoá**.
     *
     * Cần đường riêng này để nạp lại lịch sử từ DB: lúc đó chỉ có khoá đã lưu, không có
     * `Track` đầy đủ. Nhồi khoá vào `Track.artistId` để đi qua [observe] sẽ chạy được
     * nhưng nói dối về ý nghĩa trường (`UC…` không phải `son tung m-tp`), và người đọc
     * sau sẽ không biết cái nào là thật.
     */
    fun observeKeyed(
        trackId: String,
        artistKey: String,
        genreKey: String,
        completionRatio: Float,
        liked: Boolean,
        playedAtMs: Long
    ) {
        val at = playedAtMs
        val memory = trackMemory.getOrPut(trackId) { TrackMemory() }
        val isRepeatWithinDay = memory.lastPlayedMs > 0L &&
            at - memory.lastPlayedMs in 1..(24 * 60 * 60 * 1000L)

        var reward = when {
            completionRatio < 0.15f -> 0.0f
            completionRatio < 0.50f -> 0.35f
            completionRatio < 0.85f -> 0.70f
            else -> 1.0f
        }
        if (liked) reward = maxOf(reward, 0.85f)
        if (isRepeatWithinDay) reward = (reward + 0.15f).coerceAtMost(1.0f)

        applyReward(artistArms, artistKey, reward, at)
        applyReward(genreArms, genreKey, reward, at)

        memory.lastPlayedMs = at
        observationCount++
    }

    private fun applyReward(arms: MutableMap<String, Arm>, key: String, reward: Float, atMs: Long) {
        if (key.isBlank()) return
        val arm = arms.getOrPut(key) { Arm(decayedAtMs = atMs) }
        arm.decayTo(atMs, halfLifeMs)
        arm.alpha += reward
        arm.beta += (1.0 - reward)
    }

    /**
     * Nạp gu ban đầu từ lựa chọn của người dùng (onboarding) hoặc từ danh sách nghệ sĩ
     * đã thích.
     *
     * Đây là **prior**, không phải quan sát: một thể loại được chọn lúc onboarding nhận
     * Beta(1.6, 1) thay vì Beta(1, 1). Nó đủ để thứ tự ban đầu nghiêng về đúng hướng,
     * nhưng chỉ vài lần nghe thật là đã lấn át được — đúng ý "ban đầu đoán, sau đó học".
     */
    fun seed(artists: Set<String>, genres: Set<String>) {
        val now = clock()
        genres.map { it.trim().lowercase() }.filter { it.isNotBlank() }.forEach { genre ->
            val arm = genreArms.getOrPut(genre) { Arm(decayedAtMs = now) }
            arm.decayTo(now, halfLifeMs)
            arm.alpha += SEED_WEIGHT.toDouble()
        }
        artists.map { it.trim().lowercase() }.filter { it.isNotBlank() }.forEach { artist ->
            val arm = artistArms.getOrPut(artist) { Arm(decayedAtMs = now) }
            arm.decayTo(now, halfLifeMs)
            arm.alpha += SEED_WEIGHT.toDouble()
        }
    }

    /**
     * Nạp gu từ **lịch sử nghe của tài khoản YouTube** (`FEmusic_history`).
     *
     * Khác [observe] ở chỗ quan trọng: lịch sử chỉ nói "bài này đã được nghe", **không**
     * nói đã nghe bao nhiêu phần. Không được coi đó là nghe hết — một bài bị bỏ sau 10
     * giây vẫn nằm trong lịch sử, và thưởng nó 1.0 sẽ dạy mô hình đúng cái sai.
     *
     * **Tổng ảnh hưởng bị chặn, không phụ thuộc số dòng.** Đây là điểm dễ làm sai nhất:
     * nếu mỗi dòng cộng thẳng vào alpha thì 100 dòng cũ (0.175 mỗi dòng) cộng lại thành
     * ~37 — nhiều hơn hẳn vài chục lần nghe thật trên máy, tức lịch sử từ xa nhấn chìm
     * đúng tín hiệu mới nhất. Thay vào đó cả danh sách chia nhau một ngân sách cố định
     * [HISTORY_TOTAL_BUDGET], và trọng số giảm dần theo **nửa đời tính bằng số dòng**:
     * bài mới nhất nặng nhất, càng cũ càng nhẹ, và dù có 20 hay 500 dòng thì tổng vẫn
     * chỉ bằng ngân sách đó.
     *
     * @param entries bài đã nghe, **mới nhất đứng đầu** (đúng thứ tự YouTube trả về).
     */
    fun seedFromHistory(entries: List<Track>, nowMs: Long = clock()) {
        val recent = entries.take(HISTORY_SEED_LIMIT)
        if (recent.isEmpty()) return

        // Trọng số thô: HISTORY_REWARD * 0.5^(i/halfLife) — giảm một nửa sau mỗi
        // `HISTORY_HALF_LIFE_ENTRIES` dòng, và **không bao giờ** vượt quá HISTORY_REWARD.
        // Điều kiện thứ hai quan trọng: một lịch sử chỉ có 1 dòng phải nhẹ hơn một lần
        // nghe trọn vẹn (alpha 1.0), chứ không được mạnh hơn chỉ vì nó là dòng duy nhất.
        val rawWeights = recent.indices.map { index ->
            HISTORY_REWARD * Math.pow(0.5, index.toDouble() / HISTORY_HALF_LIFE_ENTRIES)
        }
        val rawTotal = rawWeights.sum()
        if (rawTotal <= 0.0) return

        // Nếu tổng vượt ngân sách thì mới hạ xuống cho vừa — không bao giờ nâng lên.
        // Nhờ vậy lịch sử ngắn giữ đúng trọng số nhẹ của nó, còn lịch sử dài bị chặn
        // trần thay vì áp đảo bằng chứng thu trên máy.
        val scale = if (rawTotal > HISTORY_TOTAL_BUDGET) {
            HISTORY_TOTAL_BUDGET / rawTotal
        } else {
            1.0
        }

        recent.forEachIndexed { index, track ->
            val reward = rawWeights[index] * scale
            if (reward <= 0.0) return@forEachIndexed
            val artistKey = track.artistKey
            val genreKey = track.genreKey
            if (artistKey.isNotBlank()) {
                val arm = artistArms.getOrPut(artistKey) { Arm(decayedAtMs = nowMs) }
                arm.decayTo(nowMs, halfLifeMs)
                arm.alpha += reward
            }
            if (genreKey.isNotBlank()) {
                val arm = genreArms.getOrPut(genreKey) { Arm(decayedAtMs = nowMs) }
                arm.decayTo(nowMs, halfLifeMs)
                arm.alpha += reward
            }
        }
    }

    /**
     * Ghi nhận rằng một bài đã được đưa ra cho người dùng thấy.
     *
     * Cần riêng khỏi [observe] vì "đã hiện trong danh sách" khác "đã nghe": một bài
     * hiện 5 lần mà không ai bấm là tín hiệu rằng nó không hấp dẫn, kể cả khi chưa có
     * dữ liệu nghe nào.
     */
    fun markExposed(trackId: String, atMs: Long = clock()) {
        val memory = trackMemory.getOrPut(trackId) { TrackMemory() }
        val windowStart = memory.exposuresWindowStartMs
        if (windowStart == 0L || atMs - windowStart > EXPOSURE_WINDOW_MS) {
            memory.exposures = 0
            memory.exposuresWindowStartMs = atMs
        }
        memory.exposures++
    }

    /**
     * Xoá toàn bộ gu đã học.
     *
     * Gọi khi đổi tài khoản: gu nằm trong RAM, còn thư viện đã tách theo `ownerId` ở
     * repository. Không xoá thì tài khoản mới vẫn bị gợi ý theo hành vi của người
     * trước, dù dữ liệu trong DB đã đúng.
     */
    fun reset() {
        artistArms.clear()
        genreArms.clear()
        trackMemory.clear()
        observationCount = 0
    }

    // ---- Chấm điểm ----

    /** Một bài đã được chấm, kèm lý do để UI hiển thị được. */
    data class Scored(
        val track: Track,
        val score: Float,
        val reason: Reason
    )

    /**
     * Vì sao bài này được gợi ý.
     *
     * Không phải trang trí: khi thuật toán nói được lý do, người dùng kiểm tra được nó
     * đúng hay sai. Đây là chế độ "explain" của Spotify (BaRT, RecSys'18) và là thứ
     * rẻ nhất để biến một hộp đen thành thứ đáng tin.
     */
    sealed interface Reason {
        /** "Vì bạn hay nghe {artist}" */
        data class FromArtist(val artist: String) : Reason

        /** "Cùng thể loại {genre}" */
        data class FromGenre(val genre: String) : Reason

        /** "Bài mới cho bạn" — chưa đủ dữ liệu về nghệ sĩ này. */
        data object NewForYou : Reason

        /** "Nghe lại bài bạn thích" — bài đã thích và lâu chưa phát. */
        data object LovedBefore : Reason
    }

    /**
     * Chấm và sắp xếp một lô ứng viên.
     *
     * Mỗi lần gọi là một "phiên" Thompson sampling: mỗi arm được lấy mẫu **một lần**,
     * rồi mọi bài dùng chung mẫu đó. Nhờ vậy:
     *
     * - Trong cùng một lô, thứ tự là tất định (test được, và không nhảy khi cuộn).
     * - Giữa các lô, mẫu khác nhau nên kéo-để-làm-mới thật sự cho danh sách khác.
     * - Arm có phương sai lớn (ít dữ liệu) thỉnh thoảng được mẫu cao → tự động khám
     *   phá, không cần tham số epsilon.
     */
    fun rank(
        tracks: List<Track>,
        style: TasteLevel,
        nowMs: Long = clock()
    ): List<Scored> {
        if (tracks.isEmpty()) return emptyList()

        val noveltyWeight = style.noveltyWeight
        val affinityWeight = 1f - noveltyWeight

        val artistSamples = mutableMapOf<String, Double>()
        val genreSamples = mutableMapOf<String, Double>()

        return tracks.map { track ->
            val artistTheta = artistSamples.getOrPut(track.artistKey) {
                sample(artistArms[track.artistKey], nowMs)
            }
            // Genre phải chuẩn hoá giống hệt lúc `observe`: nếu không, "Pop" ghi vào
            // lúc nghe và "pop" đọc ra lúc chấm là hai arm khác nhau, và thể loại sẽ
            // không bao giờ học được gì.
            val genreKey = track.genreKey
            val genreTheta = if (genreKey.isBlank()) {
                null
            } else {
                genreSamples.getOrPut(genreKey) { sample(genreArms[genreKey], nowMs) }
            }

            // Nghệ sĩ nặng hơn thể loại: thể loại trên YouTube Music thưa và do tầng
            // gọi gán theo seed, còn nghệ sĩ là dữ liệu thật của từng bài.
            val affinity = (if (genreTheta == null) {
                artistTheta
            } else {
                artistTheta * 0.65 + genreTheta * 0.35
            }).toFloat()

            val memory = trackMemory[track.id]
            val freshness = freshnessOf(memory, nowMs)
            val novelty = noveltyOf(memory)

            // Hai thành phần được **trộn theo tỉ lệ cộng lại bằng 1**, không cộng dồn.
            //
            // Cộng dồn (bản trước) làm chế độ chỉ đổi độ lớn chứ không đổi tỉ lệ: điểm
            // nào cũng bị đẩy lên cùng một lượng, nên thứ tự gần như không đổi và
            // "Khám phá" không khám phá gì. Trộn theo tỉ lệ thì mỗi chế độ thật sự đánh
            // đổi cái này lấy cái kia.
            //
            // Thành phần "mới" bị nhân với `(0.4 + 0.6 * affinity)`: một bài hoàn toàn
            // lạc không được thưởng chỉ vì nó mới. Nghe mới chỉ đáng giá khi vẫn còn
            // liên quan tới gu — nếu không, "Khám phá" sẽ thành "phát bừa".
            val noveltySignal = freshness * novelty * (0.4f + 0.6f * affinity)
            val blended = affinity * affinityWeight + noveltySignal * noveltyWeight

            // Bài đã thích nhưng lâu không phát: cộng nhẹ để nó quay lại. Không dùng
            // để thay thế gu — chỉ là một hơi đẩy, nên hệ số nhỏ.
            val lovedBoost = if (track.isLiked && freshness > 0.8f) 0.05f else 0f

            Scored(
                track = track,
                score = blended + lovedBoost,
                reason = reasonFor(track, artistArms, genreArms, memory, nowMs)
            )
        }
            // Điểm bằng nhau thì xếp theo id. Không có bước này, `sortedByDescending`
            // (stable sort) sẽ giữ thứ tự *đầu vào* của pool — mà pool đến từ mạng, nên
            // thứ tự có thể đổi giữa hai lần tải và danh sách sẽ nhảy dù dữ liệu y hệt.
            .sortedWith(compareByDescending<Scored> { it.score }.thenBy { it.track.id })
    }

    /**
     * Mức "tươi" của một bài theo lần nghe cuối.
     *
     * **1.0 = chưa từng nghe (hoặc nghe rất lâu rồi), tiến về 0 khi vừa nghe xong.**
     *
     * Công thức là `1 − exp(−elapsed/H)` chứ không phải `exp(−elapsed/H)`. Bản trước
     * viết ngược: vừa phát xong một bài thì `elapsed = 0` và hàm trả **1.0**, tức là
     * bài vừa nghe bị coi là "mới nhất" — đúng cái ngược lại với ý muốn. Hệ quả là
     * chế độ Khám phá đẩy đúng những bài vừa phát lên đầu.
     *
     * Half-life 21 ngày, cùng hằng số với decay của arm — để "bài này cũ rồi" và
     * "gu này cũ rồi" già đi cùng một nhịp, nếu không hai tín hiệu sẽ lệch pha.
     */
    private fun freshnessOf(memory: TrackMemory?, nowMs: Long): Float {
        if (memory == null || memory.lastPlayedMs == 0L) return 1f
        val elapsed = (nowMs - memory.lastPlayedMs).toDouble().coerceAtLeast(0.0)
        return (1.0 - exp(-elapsed / halfLifeMs)).toFloat()
    }

    /**
     * Độ mới so với số lần đã được đưa ra: 1.0 = chưa thấy bao giờ, 0 = đã thấy 5 lần
     * trong 30 ngày.
     *
     * Sàn 0 chứ không âm: bài đã hiện nhiều lần vẫn có thể được gợi ý nếu gu rất khớp,
     * chỉ là không còn được ưu tiên vì "mới".
     */
    private fun noveltyOf(memory: TrackMemory?): Float {
        val exposures = memory?.exposures ?: 0
        return (1f - exposures / EXPOSURE_SATURATION.toFloat()).coerceIn(0f, 1f)
    }

    private fun reasonFor(
        track: Track,
        artists: Map<String, Arm>,
        genres: Map<String, Arm>,
        memory: TrackMemory?,
        nowMs: Long
    ): Reason {
        if (track.isLiked && freshnessOf(memory, nowMs) > 0.8f) return Reason.LovedBefore

        val artistMean = artists[track.artistKey]?.mean ?: 0.0
        val genreMean = if (track.genreKey.isBlank()) 0.0 else genres[track.genreKey]?.mean ?: 0.0

        return when {
            // 0.62 ≈ Beta(1,1) trung bình cộng một chút bằng chứng dương. Dưới ngưỡng
            // này thì chưa có gì để nói về nghệ sĩ, đừng bịa ra lý do.
            artistMean > 0.62 -> Reason.FromArtist(track.artist)
            genreMean > 0.62 && track.genre.isNotBlank() -> Reason.FromGenre(track.genre)
            else -> Reason.NewForYou
        }
    }

    // ---- Thompson sampling ----

    /**
     * Lấy một mẫu từ Beta(alpha, beta) của arm.
     *
     * Arm chưa có dữ liệu trả về giá trị ngẫu nhiên quanh 0.5 với phương sai lớn — đó
     * chính là cơ chế khám phá: nghệ sĩ lạ thỉnh thoảng được mẫu cao và lọt vào danh
     * sách, và lần nghe sau sẽ cho biết có nên giữ hay không.
     */
    /**
     * Lấy một mẫu từ Beta(alpha, beta) của arm.
     *
     * Arm chưa có dữ liệu là Beta(1, 1) — phân phối đều. Đi qua **cùng** đường lấy mẫu
     * với arm đã có dữ liệu, thay vì gọi `random.nextDouble()` riêng: nhờ vậy khi test
     * cắm một sampler tất định thì mọi arm (kể cả chưa biết) đều tất định, và thứ tự
     * trong một lô không nhảy giữa hai lần gọi.
     *
     * Về mặt hành vi thì hai cách tương đương: mẫu từ Beta(1,1) chính là U(0,1). Đó
     * cũng là cơ chế khám phá — nghệ sĩ lạ thỉnh thoảng được mẫu cao và lọt vào danh
     * sách, lần nghe sau sẽ cho biết có nên giữ hay không.
     */
    private fun sample(arm: Arm?, nowMs: Long): Double {
        arm?.decayTo(nowMs, halfLifeMs)
        val a = arm?.alpha ?: 1.0
        val b = arm?.beta ?: 1.0
        sampler?.let { return it(a, b).coerceIn(0.0, 1.0) }
        if (arm == null) return random.nextDouble()
        val x = gammaSample(a)
        val y = gammaSample(b)
        val total = x + y
        return if (total <= 0.0) 0.5 else x / total
    }

    /**
     * Mẫu Gamma(shape, 1) bằng Marsaglia–Tsang.
     *
     * Cần vì Beta = Gamma(a) / (Gamma(a) + Gamma(b)), mà Kotlin không có sẵn mẫu Gamma.
     * Với `shape < 1` dùng phép nâng bậc chuẩn (`Gamma(s) = Gamma(s+1) · U^(1/s)`).
     */
    private fun gammaSample(shape: Double): Double {
        if (shape < 1.0) {
            val u = random.nextDouble().coerceAtLeast(1e-12)
            return gammaSample(shape + 1.0) * Math.pow(u, 1.0 / shape)
        }
        val d = shape - 1.0 / 3.0
        val c = 1.0 / sqrt(9.0 * d)
        while (true) {
            var x: Double
            var v: Double
            do {
                x = random.nextGaussian()
                v = 1.0 + c * x
            } while (v <= 0.0)
            v *= v * v
            val u = random.nextDouble()
            if (u < 1.0 - 0.0331 * x * x * x * x) return d * v
            if (ln(u) < 0.5 * x * x + d * (1.0 - v + ln(v))) return d * v
        }
    }

    /** Box–Muller: `Random` của Kotlin không có sẵn phân phối chuẩn. */
    private fun Random.nextGaussian(): Double {
        var u1 = nextDouble()
        while (u1 <= 1e-12) u1 = nextDouble()
        val u2 = nextDouble()
        return sqrt(-2.0 * ln(u1)) * kotlin.math.cos(2.0 * Math.PI * u2)
    }

    companion object {
        /**
         * Hệ số prior khi nạp gu từ onboarding. 0.6 đủ để nghiêng thứ tự ban đầu,
         * nhưng ba bốn lần nghe thật là lấn được — "ban đầu đoán, sau đó học".
         */
        private const val SEED_WEIGHT = 0.6f

        /**
         * Thưởng cho một bài trong lịch sử tài khoản.
         *
         * 0.7 chứ không phải 1.0: lịch sử chỉ nói "đã nghe", không nói đã nghe hết.
         * Một bài bị bỏ sau 10 giây vẫn nằm trong lịch sử.
         */
        private const val HISTORY_REWARD = 0.7f

        /**
         * Tổng alpha mà **cả** lịch sử tài khoản được phép đóng góp.
         *
         * 6.0 ≈ mười lần nghe trọn vẹn. Đủ để gu có sẵn từ trước khi cài app nghiêng
         * hẳn thứ tự ngay lần mở đầu, nhưng vẫn kém xa hàng chục lần nghe thật tích
         * luỹ trên máy — tức là "lịch sử gợi ý ban đầu, nghe thật mới là quyết định".
         *
         * Chặn theo **tổng** chứ không theo từng dòng: nếu để mỗi dòng tự cộng thì số
         * dòng quyết định ảnh hưởng, và một tài khoản nghe nhiều sẽ áp đảo mọi thứ khác.
         */
        private const val HISTORY_TOTAL_BUDGET = 6.0

        /**
         * Sau bao nhiêu dòng thì trọng số giảm còn một nửa.
         *
         * 12 dòng ≈ vài ngày nghe gần nhất. Những bài cũ hơn vẫn được tính nhưng rất nhẹ,
         * đúng với việc gu thay đổi theo thời gian.
         */
        private const val HISTORY_HALF_LIFE_ENTRIES = 12.0

        /**
         * Chỉ lấy [HISTORY_SEED_LIMIT] bài gần nhất từ lịch sử.
         *
         * Có giới hạn để không phải tải và chấm một lịch sử hàng nghìn dòng; phần cũ
         * hơn nữa cũng gần như không còn trọng số sau khi giảm theo nửa đời.
         */
        private const val HISTORY_SEED_LIMIT = 100

        /** Đã hiện 5 lần trong 30 ngày thì hết được coi là "mới". */
        private const val EXPOSURE_SATURATION = 5

        private const val EXPOSURE_WINDOW_MS = 30L * 24 * 60 * 60 * 1000

        /**
         * Mức ưu tiên cái mới của từng chế độ, và tổng với trọng số gu luôn bằng 1.
         *
         * Đây là toàn bộ khác biệt giữa ba chế độ — không còn quota tier. Con số chỉ có
         * ý nghĩa tương đối với nhau.
         *
         * | Chế độ | Gu | Mới |
         * |---|---|---|
         * | Quen thuộc | 0.85 | 0.15 |
         * | Cân bằng | 0.55 | 0.45 |
         * | Khám phá | 0.25 | 0.75 |
         */
        val TasteLevel.noveltyWeight: Float
            get() = when (this) {
                TasteLevel.FAMILIAR -> 0.15f
                TasteLevel.BALANCED -> 0.45f
                TasteLevel.EXPLORE -> 0.75f
            }
    }
}

/**
 * Khoá để gộp các biến thể tên của cùng một nghệ sĩ.
 *
 * YouTube hiển thị cùng một người dưới nhiều tên ("Sơn Tùng M-TP", "Son Tung MTP").
 * `artistId` (`UC…`) ổn định nên dùng nó khi có; chỉ khi nguồn không cấp id mới rơi về
 * tên đã chuẩn hoá.
 *
 * Chuẩn hoá: chữ thường + gộp khoảng trắng. Cố ý **không** bỏ dấu tiếng Việt — "Sơn
 * Tùng" và "Son Tung" là hai cách viết của cùng một người, nhưng bỏ dấu sẽ gộp cả
 * những nghệ sĩ thật sự khác nhau mà chỉ khác dấu. Khi có `artistId` thì vấn đề này
 * biến mất, và đó là lý do `artistId` được ưu tiên.
 */
val Track.artistKey: String
    get() = artistId.ifBlank { artist.trim().lowercase().replace(Regex("\\s+"), " ") }

/**
 * Khoá thể loại, chuẩn hoá giống hệt nhau ở chỗ ghi và chỗ đọc.
 *
 * Phải là một thuộc tính dùng chung thay vì mỗi nơi tự `trim().lowercase()`: một bên
 * quên là thể loại tách thành hai arm và không bao giờ học được gì. Đây là loại lỗi
 * im lặng — không crash, chỉ là gợi ý không tốt lên.
 */
val Track.genreKey: String
    get() = genre.trim().lowercase()

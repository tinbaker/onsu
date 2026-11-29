package com.onsu

import com.onsu.data.remote.YouTubeMusicSource
import com.onsu.data.models.TrackSource
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Test parser radio (`/next`) bằng chính response thật đã dump từ YouTube Music.
 *
 * Fixture dưới đây là **response rút gọn nhưng giữ nguyên cấu trúc** đo được ngày
 * 2026-11-27 (xem `tools/probe_radio.py`): đường dẫn
 * `contents.singleColumnMusicWatchNextResultsRenderer.tabbedRenderer.
 * watchNextTabbedResultsRenderer.tabs[0].tabRenderer.content.musicQueueRenderer.
 * content.playlistPanelRenderer.contents[]`, mỗi dòng là `playlistPanelVideoRenderer`
 * với `title.runs`, `longBylineText.runs`, `lengthText.runs`, `videoId`.
 *
 * Test này tồn tại vì parser viết theo trí nhớ về shape là cách chắc chắn nhất để
 * hỏng âm thầm: nó trả rỗng, `seededPool` rơi về search, và không ai biết radio đã
 * chết. Có fixture thì lần YouTube đổi bố cục sẽ lộ ra ngay.
 *
 * Chạy bằng Robolectric: `org.json` của Android là stub trong unit test thuần JVM
 * ("Method optJSONObject not mocked"), còn Robolectric cấp implementation thật.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class YouTubeRadioParserTest {

    private fun radioResponse(vararg rows: String): JSONObject {
        val contents = rows.joinToString(",")
        return JSONObject(
            """
            {
              "contents": {
                "singleColumnMusicWatchNextResultsRenderer": {
                  "tabbedRenderer": {
                    "watchNextTabbedResultsRenderer": {
                      "tabs": [
                        {
                          "tabRenderer": {
                            "content": {
                              "musicQueueRenderer": {
                                "content": {
                                  "playlistPanelRenderer": {
                                    "contents": [$contents]
                                  }
                                }
                              }
                            }
                          }
                        }
                      ]
                    }
                  }
                }
              }
            }
            """.trimIndent()
        )
    }

    private fun row(
        videoId: String,
        title: String,
        artist: String,
        album: String,
        length: String,
        artistBrowseId: String? = null
    ): String {
        val artistRun = if (artistBrowseId == null) {
            """{"text": "$artist"}"""
        } else {
            """{"text": "$artist", "navigationEndpoint": {"browseEndpoint": {"browseId": "$artistBrowseId",
               "browseEndpointContextSupportedConfigs": {"browseEndpointContextMusicConfig":
               {"pageType": "MUSIC_PAGE_TYPE_ARTIST"}}}}}"""
        }
        return """
            {
              "playlistPanelVideoRenderer": {
                "videoId": "$videoId",
                "title": {"runs": [{"text": "$title"}]},
                "longBylineText": {"runs": [
                  $artistRun,
                  {"text": " • "},
                  {"text": "$album"},
                  {"text": " • "},
                  {"text": "$length"}
                ]},
                "lengthText": {"runs": [{"text": "$length"}]}
              }
            }
        """.trimIndent()
    }

    @Test
    fun `radio rows become playable youtube tracks with no audio url`() {
        val root = radioResponse(
            row("YtkgtlfKaxM", "Như Ngày Hôm Qua", "Sơn Tùng M-TP", "m-tp M-TP", "3:43"),
            row("t-cKtOItdhc", "Em Của Ngày Hôm Qua", "Sơn Tùng M-TP", "Em Của Ngày Hôm Qua", "3:46")
        )

        val tracks = YouTubeMusicSource.parsePlaylistPanel(root, limit = 10)

        assertEquals(2, tracks.size)
        val first = tracks[0]
        assertEquals("yt_YtkgtlfKaxM", first.id)
        assertEquals("Như Ngày Hôm Qua", first.title)
        assertEquals("Sơn Tùng M-TP", first.artist)
        assertEquals("m-tp M-TP", first.album)
        assertEquals(3 * 60_000L + 43_000L, first.durationMs)
        assertEquals(TrackSource.YOUTUBE, first.source)
        assertEquals("YtkgtlfKaxM", first.sourceId)
        // URL phát chỉ có sau khi gọi /player — lúc lấy radio thì phải rỗng.
        assertEquals("", first.audioUrl)
        assertTrue(first.isPlayable)
    }

    @Test
    fun `radio keeps the artist id so name variants do not split one artist`() {
        val root = radioResponse(
            row("abc", "Mất La Bàn", "TINH HÀ", "SAY HI", "4:01", artistBrowseId = "UCtinha123")
        )

        val track = YouTubeMusicSource.parsePlaylistPanel(root, limit = 5).single()

        assertEquals("TINH HÀ", track.artist)
        assertEquals("UCtinha123", track.artistId)
    }

    @Test
    fun `radio without an artist endpoint leaves the artist id empty`() {
        val root = radioResponse(row("abc", "Song", "Some Channel", "Album", "2:50"))

        val track = YouTubeMusicSource.parsePlaylistPanel(root, limit = 5).single()

        assertEquals("", track.artistId)
    }

    @Test
    fun `rows without a video id are skipped instead of becoming broken tracks`() {
        val root = radioResponse(
            row("", "No id", "Artist", "Album", "3:00"),
            row("good", "Has id", "Artist", "Album", "3:10")
        )

        val tracks = YouTubeMusicSource.parsePlaylistPanel(root, limit = 10)

        assertEquals(1, tracks.size)
        assertEquals("yt_good", tracks[0].id)
    }

    @Test
    fun `limit stops parsing early`() {
        val rows = (1..20).map { row("v$it", "Track $it", "Artist", "Album", "3:00") }
        val root = radioResponse(*rows.toTypedArray())

        val tracks = YouTubeMusicSource.parsePlaylistPanel(root, limit = 3)

        assertEquals(3, tracks.size)
    }

    @Test
    fun `a response with no playlist panel yields nothing rather than throwing`() {
        val tracks = YouTubeMusicSource.parsePlaylistPanel(JSONObject("""{"contents":{}}"""), limit = 10)
        assertTrue(tracks.isEmpty())
    }
}

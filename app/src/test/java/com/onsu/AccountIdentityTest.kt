package com.onsu

import com.onsu.data.remote.YouTubeMusicSource
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Đọc danh tính tài khoản từ `account/account_menu`.
 *
 * **Vì sao cần test này:** bản trước đọc `musicAccountHeaderRenderer` từ
 * `browse FEmusic_account` của YouTube Music. Renderer đó **chỉ có tên kênh** —
 * không email, không ảnh — nên hồ sơ lưu lại luôn thiếu email, và màn Cài đặt hiện
 * một dòng trống dưới tên người dùng. Lỗi này không ném ngoại lệ, không ghi log,
 * nên chỉ test với đúng shape response mới bắt được.
 *
 * Fixture giữ nguyên cấu trúc thật: header nằm sâu trong
 * `actions[0].openPopupAction.popup.multiPageMenuRenderer.sections[0]` — đường dẫn
 * này đổi vài lần giữa các phiên bản client, nên parser tìm theo **tên renderer**
 * chứ không theo đường dẫn tuyệt đối.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AccountIdentityTest {

    private fun menuResponse(header: String) = JSONObject(
        """
        {
          "actions": [
            {
              "openPopupAction": {
                "popup": {
                  "multiPageMenuRenderer": {
                    "sections": [
                      { "activeAccountHeaderRenderer": $header }
                    ]
                  }
                }
              }
            }
          ],
          "responseContext": {
            "visitorData": "CgtTESTVISITOR"
          }
        }
        """.trimIndent()
    )

    @Test
    fun `reads name, email and the largest avatar from the account menu`() {
        val root = menuResponse(
            """
            {
              "accountName": { "runs": [{ "text": "Personal channel" }] },
              "channelHandle": { "runs": [{ "text": "@personal" }] },
              "email": { "runs": [{ "text": "listener@example.invalid" }] },
              "accountPhoto": {
                "thumbnails": [
                  { "url": "https://example.invalid/avatar-small.jpg" },
                  { "url": "https://example.invalid/avatar-large.jpg" }
                ]
              }
            }
            """.trimIndent()
        )

        val identity = YouTubeMusicSource.parseAccountIdentity(root)

        assertEquals("Personal channel", identity?.name)
        assertEquals("listener@example.invalid", identity?.email)
        assertEquals("https://example.invalid/avatar-large.jpg", identity?.photoUrl)
    }

    /**
     * Một số client trả `simpleText` thay cho `runs`. Chỉ đọc `runs` thì mất cả tên
     * lẫn email — đúng kiểu hỏng âm thầm cần chặn.
     */
    @Test
    fun `reads simpleText fields too`() {
        val root = menuResponse(
            """
            {
              "accountName": { "simpleText": "Personal channel" },
              "email": { "simpleText": "listener@example.invalid" }
            }
            """.trimIndent()
        )

        val identity = YouTubeMusicSource.parseAccountIdentity(root)

        assertEquals("Personal channel", identity?.name)
        assertEquals("listener@example.invalid", identity?.email)
        assertNull(identity?.photoUrl)
    }

    /**
     * Chưa đăng nhập: response không có header. Phải trả `null` để nơi gọi dùng tên
     * dự phòng, chứ không lưu một hồ sơ rỗng.
     */
    @Test
    fun `returns null when the response has no account header`() {
        val root = JSONObject("""{"responseContext":{"visitorData":"CgtTEST"}}""")

        assertNull(YouTubeMusicSource.parseAccountIdentity(root))
    }

    /**
     * Có header nhưng không có tên lẫn email (đăng nhập một kênh thương hiệu trống):
     * cũng trả `null`, không tạo hồ sơ toàn chuỗi rỗng.
     */
    @Test
    fun `returns null when both name and email are empty`() {
        val root = menuResponse("""{ "channelHandle": { "runs": [{ "text": "@brand" }] } }""")

        assertNull(YouTubeMusicSource.parseAccountIdentity(root))
    }

    /** Chỉ có email, không có tên kênh: tên hiển thị lấy phần trước `@`. */
    @Test
    fun `falls back to the email local part when the channel name is missing`() {
        val root = menuResponse(
            """{ "email": { "runs": [{ "text": "listener@example.invalid" }] } }"""
        )

        val identity = YouTubeMusicSource.parseAccountIdentity(root)

        assertEquals("listener", identity?.name)
        assertEquals("listener@example.invalid", identity?.email)
    }
}

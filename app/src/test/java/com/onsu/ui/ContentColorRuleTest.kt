package com.onsu.ui

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Nhãn chữ nằm trong component **tự tô màu** (`Button`, `TextButton`, `OutlinedButton`,
 * `FilterChip`, `NavigationBarItem`, `Tab`…) phải để chính component đó quyết định màu.
 *
 * Vì sao cần luật này: mọi style trong `MixtapeTypography` đều ghi cứng `color`, mà màu
 * nằm trong `TextStyle` lại **thắng** `LocalContentColor` (`Text` chỉ rơi về màu ambient
 * khi `style.color` là `Color.Unspecified`). Hệ quả là nhãn không đổi màu theo trạng
 * thái nữa: chip đang chọn hiện chữ xám mờ trên nền tím, nhãn tab đang chọn vẫn xám dù
 * icon đã sáng, nút bị vô hiệu hoá vẫn trông như đang bật.
 *
 * Lỗi này đã quay lại **bốn lần** — chip lọc ở màn Search, chip thể loại lúc onboarding,
 * nhãn tab ở thanh dưới, rồi nhãn nút — nên giờ có test canh.
 *
 * Cách viết đúng, chọn một trong hai:
 * * `style = MixtapeTypography.labelSmall.inheritColor` — để component tự cấp màu;
 * * truyền một token tường minh: `color = MixtapeTokens.X` / `LocalContentColor.current`.
 *
 * Test này đọc **mã nguồn** chứ không render UI. Cố ý: cái sai nằm ở cách viết, không
 * nằm ở pixel, và đọc mã nguồn thì bắt được cả những màn chưa có test UI nào.
 */
class ContentColorRuleTest {

    @Test
    fun `nhan chu trong component tu to mau phai lay mau tu component`() {
        val files = sourceRoot().walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .toList()
        assertTrue("Không đọc được file .kt nào trong ${sourceRoot()}", files.isNotEmpty())

        val violations = mutableListOf<String>()
        files.forEach { file ->
            val lines = file.readLines()
            textBlocks(lines).forEach { (index, block) ->
                if (!block.contains("MixtapeTypography.")) return@forEach
                val host = enclosingCalls(lines, index).firstOrNull { it in RECOLOURING_COMPONENTS }
                    ?: return@forEach
                if (!HONOURS_COMPONENT_COLOR.containsMatchIn(block)) {
                    violations += "${file.name}:${index + 1} — nhãn nằm trong $host " +
                        "nhưng không nhường màu cho nó: ${lines[index].trim()}"
                }
            }
        }

        assertTrue(
            buildString {
                append("Nhãn chữ trong các component sau phải dùng `.inheritColor` ")
                append("hoặc một token màu tường minh: ")
                append(RECOLOURING_COMPONENTS.sorted().joinToString(", "))
                append(".\nNếu không, màu ghi cứng trong `MixtapeTypography` sẽ đè màu ")
                append("theo trạng thái (đang chọn / bị vô hiệu hoá).\n")
                violations.forEach { append("  • ").append(it).append('\n') }
            },
            violations.isEmpty()
        )
    }

    /**
     * Nhãn tab ở thanh dưới được bọc trong `NavBarLabel`, nên luật ở trên không nhìn thấy
     * `Text` bên trong. Canh riêng đúng chỗ đó — đây là một trong bốn lần lỗi đã xảy ra.
     */
    @Test
    fun `nhan tab o thanh duoi phai truyen mau tuong minh`() {
        val file = sourceRoot().walkTopDown()
            .firstOrNull { it.isFile && it.name == "MainActivity.kt" }
            ?: error("Không tìm thấy MainActivity.kt trong ${sourceRoot()}")
        val body = functionBody(file.readLines(), "NavBarLabel")
            ?: error("Không tìm thấy hàm NavBarLabel trong ${file.name}")

        assertTrue(
            "NavBarLabel phải truyền `color` tường minh cho Text: " +
                "`MixtapeTypography.labelSmall` đã ghi cứng `color = textSecondary`, " +
                "nên nhãn tab đang chọn sẽ vẫn xám dù icon đã đổi màu.\n$body",
            Regex("""(?<![\w.])color\s*=""").containsMatchIn(body)
        )
    }

    // ---------------------------------------------------------------- tiện ích

    /**
     * Thư mục mã nguồn. Gradle chạy unit test với thư mục làm việc là thư mục module
     * (`app/`), nhưng vẫn thử đường dẫn từ gốc repo để chạy được từ IDE.
     */
    private fun sourceRoot(): File = listOf(
        File("src/main/java/com/onsu"),
        File("app/src/main/java/com/onsu")
    ).firstOrNull { it.isDirectory }
        ?: error(
            "Không tìm thấy thư mục mã nguồn (thư mục làm việc hiện tại: " +
                File("").absolutePath + ")"
        )

    /** Mọi lời gọi `Text(` cùng toàn bộ nội dung trong ngoặc của nó, kèm chỉ số dòng. */
    private fun textBlocks(lines: List<String>): List<Pair<Int, String>> {
        val result = mutableListOf<Pair<Int, String>>()
        var i = 0
        while (i < lines.size) {
            if (!TEXT_CALL.containsMatchIn(lines[i])) {
                i++
                continue
            }
            var depth = 0
            var opened = false
            var j = i
            val buffer = mutableListOf<String>()
            while (j < lines.size) {
                val line = lines[j]
                buffer += line
                depth += line.count { it == '(' } - line.count { it == ')' }
                if (line.contains('(')) opened = true
                if (opened && depth <= 0) break
                j++
            }
            result += i to buffer.joinToString("\n")
            i = j + 1
        }
        return result
    }

    /**
     * Các lời gọi bao quanh dòng [index], đi từ gần ra xa.
     *
     * Chỉ nhận những dòng mở lambda có thụt lề **nhỏ hơn** dòng đang xét, nên không bắt
     * nhầm lời gọi của một nhánh anh em đứng trước.
     */
    private fun enclosingCalls(lines: List<String>, index: Int): List<String> {
        val names = mutableListOf<String>()
        var limit = lines[index].takeWhile { it == ' ' }.length
        for (k in (index - 1) downTo maxOf(0, index - LOOK_BEHIND_LINES)) {
            val raw = lines[k]
            val trimmed = raw.trim()
            if (trimmed.isEmpty() || trimmed.startsWith("//") ||
                trimmed.startsWith("*") || trimmed.startsWith("/*")
            ) {
                continue
            }
            val indent = raw.takeWhile { it == ' ' }.length
            if (indent >= limit) continue

            val match = LAMBDA_CALL.find(raw)
            if (match != null) {
                names += match.groupValues[1]
                limit = indent
            } else if (trimmed.first().isLetter()) {
                // Một dòng khác cũng nằm ngoài dòng hiện tại (ví dụ `modifier = ...`):
                // hạ mốc xuống để không nhận nhầm lời gọi ở tít trên kia làm tổ tiên.
                limit = indent
            }
        }
        return names
    }

    /** Toàn bộ thân của `fun [name](` đầu tiên, tính theo độ sâu ngoặc nhọn. */
    private fun functionBody(lines: List<String>, name: String): String? {
        val start = lines.indexOfFirst { Regex("""\bfun\s+$name\s*\(""").containsMatchIn(it) }
        if (start < 0) return null
        var depth = 0
        var opened = false
        val buffer = mutableListOf<String>()
        for (i in start until lines.size) {
            val line = lines[i]
            buffer += line
            depth += line.count { it == '{' } - line.count { it == '}' }
            if (line.contains('{')) opened = true
            if (opened && depth <= 0) break
        }
        return buffer.joinToString("\n")
    }

    private companion object {
        /** Component tự đặt màu nội dung, nên ghi cứng màu vào nhãn là sai. */
        val RECOLOURING_COMPONENTS = setOf(
            "Button", "TextButton", "OutlinedButton", "ElevatedButton", "FilledTonalButton",
            "FilterChip", "AssistChip", "InputChip", "SuggestionChip",
            "NavigationBarItem", "Tab", "ListItem", "SegmentedButton", "FloatingActionButton"
        )

        /** Cách viết chấp nhận được: nhường màu cho component, hoặc dùng token. */
        val HONOURS_COMPONENT_COLOR = Regex(
            """\.inheritColor|(?<![\w.])color\s*=\s*(MixtapeTokens\.|LocalContentColor|Color\.Unspecified)"""
        )

        val TEXT_CALL = Regex("""(?<![\w.])Text\(""")

        /** `Foo(` kết thúc dòng, hoặc `Foo(...) {` cùng dòng. */
        val LAMBDA_CALL = Regex("""^\s*([A-Z][A-Za-z0-9]*)\((?:\s*$|.*\)\s*\{\s*$)""")

        const val LOOK_BEHIND_LINES = 90
    }
}

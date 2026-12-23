package cn.edu.sicnu.scnujw.core.update

import cn.edu.sicnu.scnujw.BuildConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 更新日志是发版文案的一部分：当前版本必须有分组、非空、简短的条目，
 * 且不能出现「抓包/会话文件/接口/原生」这类实现视角的词。
 */
class ReleaseNotesTest {
    @Test
    fun currentVersionHasReadableNotes() {
        val entry = ReleaseNotes.current()
        assertEquals(BuildConfig.VERSION_CODE, entry.versionCode)
        assertTrue(entry.sections.isNotEmpty())
        assertTrue(entry.sections.all { it.title.isNotBlank() && it.items.isNotEmpty() })
        assertTrue(entry.invitation.isNotBlank())

        val items = entry.sections.flatMap { it.items }
        assertTrue(items.isNotEmpty())
        assertTrue(items.size <= 16)
        assertTrue(items.all { it.isNotBlank() })
        assertTrue(items.all { it.length <= 120 })

        val implementationWords = listOf("抓包", "会话文件", "接口", "原生")
        assertTrue(
            items.none { line -> implementationWords.any { word -> line.contains(word) } },
        )
    }
}

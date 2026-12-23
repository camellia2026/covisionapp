package cn.edu.sicnu.scnujw.core.jwcxk

import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class JwcxkPublicCacheTest {

    private val dir: File = Files.createTempDirectory("ref_cache_test").toFile()

    @After
    fun cleanup() {
        dir.deleteRecursively()
    }

    @Test
    fun `write and read roundtrip adds schema and fetchedAt`() {
        val ok = JwcxkPublicCache.writeRoot(dir, "semesters", JSONObject().put("x", 1))
        assertTrue(ok)
        val f = File(dir, "semesters.json")
        assertTrue(f.exists())
        val o = JSONObject(f.readText())
        assertEquals(JwcxkPublicCache.SCHEMA_VERSION, o.optInt("schemaVersion"))
        assertTrue(o.optLong("fetchedAt") > 0)
        assertNotNull(JwcxkPublicCache.readRoot(dir, "semesters"))
        assertFalse(File(dir, "semesters.json.tmp").exists())
    }

    @Test
    fun `corrupt json is deleted and treated as miss`() {
        File(dir, "bad.json").writeText("{not json")
        assertNull(JwcxkPublicCache.readRoot(dir, "bad"))
        assertFalse(File(dir, "bad.json").exists())
    }

    @Test
    fun `schema mismatch is deleted`() {
        File(dir, "old.json").writeText("""{"schemaVersion":2,"fetchedAt":1}""")
        assertNull(JwcxkPublicCache.readRoot(dir, "old"))
        assertFalse(File(dir, "old.json").exists())
    }

    @Test
    fun `missing fetchedAt is treated as corrupt`() {
        File(dir, "nofetch.json").writeText("""{"schemaVersion":1}""")
        assertNull(JwcxkPublicCache.readRoot(dir, "nofetch"))
        assertFalse(File(dir, "nofetch.json").exists())
    }

    @Test
    fun `rename failure leaves old target and removes temp`() {
        // 目标位置先占成目录：rename 无法覆盖，函数必须返回 false 且清理 tmp
        File(dir, "blocked.json").mkdirs()
        val ok = JwcxkPublicCache.writeRoot(dir, "blocked", JSONObject().put("x", 1))
        assertFalse(ok)
        assertTrue(File(dir, "blocked.json").isDirectory)
        assertFalse(File(dir, "blocked.json.tmp").exists())
    }

    @Test
    fun `ttl freshness`() {
        val now = 1_000_000_000_000L
        assertTrue(JwcxkPublicCache.isFresh(now - 1000, 5000, now))
        assertFalse(JwcxkPublicCache.isFresh(now - 6000, 5000, now))
        assertFalse(JwcxkPublicCache.isFresh(null, 5000, now))
        assertFalse(JwcxkPublicCache.isFresh(0, 5000, now))
        // 未来时间视为不可信
        assertFalse(JwcxkPublicCache.isFresh(now + 1000, 5000, now))
    }

    @Test
    fun `prune keeps newest two semesters`() {
        val base = 2_000_000_000_000L
        fun touch(name: String, mtime: Long) {
            val f = File(dir, name)
            f.writeText("{}")
            f.setLastModified(mtime)
        }
        touch("class_list_153.json", base + 3000)
        touch("class_timetable_153_1.json", base + 3000)
        touch("room_153_12.json", base + 3000)
        touch("class_list_133.json", base + 2000)
        touch("class_list_113.json", base + 1000)
        touch("semesters.json", base + 500)

        JwcxkPublicCache.pruneSemesters(dir, 2)

        assertTrue(File(dir, "class_list_153.json").exists())
        assertTrue(File(dir, "class_list_133.json").exists())
        assertFalse(File(dir, "class_list_113.json").exists())
        // 全局文件不参与学期淘汰
        assertTrue(File(dir, "semesters.json").exists())
    }

    @Test
    fun `prune lru removes oldest over max`() {
        val base = 2_000_000_000_000L
        for (i in 0 until 205) {
            val f = File(dir, "class_timetable_153_$i.json")
            f.writeText("{}")
            f.setLastModified(base + i)
        }
        JwcxkPublicCache.pruneLru(dir, "class_timetable_", 200)
        assertEquals(200, dir.listFiles()!!.count {
            it.name.startsWith("class_timetable_") && it.name.endsWith(".json")
        })
        for (i in 0 until 5) {
            assertFalse("old file $i should be deleted", File(dir, "class_timetable_153_$i.json").exists())
        }
        assertTrue(File(dir, "class_timetable_153_204.json").exists())
    }

    @Test
    fun `prune room occupancy is scoped to semester`() {
        val base = 2_000_000_000_000L
        for (i in 1..8) {
            File(dir, "room_153_$i.json").apply {
                writeText("{}")
                setLastModified(base + i)
            }
        }
        File(dir, "room_133_1.json").apply {
            writeText("{}")
            setLastModified(base)
        }
        JwcxkPublicCache.pruneLru(dir, "room_153_", 6)
        assertEquals(6, dir.listFiles()!!.count { it.name.startsWith("room_153_") })
        assertTrue(File(dir, "room_133_1.json").exists())
    }

    @Test
    fun `admin class null campus roundtrips as null`() {
        val micro = AdminClass(
            id = 7908,
            code = "V20260101",
            nameZh = "微2026-公文素养与中文写作",
            grade = "2026",
            stdCount = 20,
            campusId = null,
            campusName = "",
            departmentId = null,
            departmentName = "舞蹈学院",
            majorName = "所有专业",
            cultivateTypeName = "微专业",
            stdTypeName = "微专业",
        )
        val json = JwcxkPublicCache.classToJson(micro)
        // 新缓存写空串，不写 JSONObject.NULL（Android optString 会把 null 读成 "null"）
        assertEquals("", json.optString("campusId"))
        assertEquals("", json.optString("departmentId"))
        assertFalse(json.isNull("campusId"))
        assertFalse(json.isNull("departmentId"))

        val back = JwcxkPublicCache.classFromJson(json)
        assertNull(back.campusId)
        assertNull(back.departmentId)
        assertTrue(back.isMicroMajor)

        // 旧版本缓存写过 JSON null；Android 平台 optString 会返回字面量 "null"
        val legacy = JSONObject()
            .put("id", 1)
            .put("nameZh", "微班")
            .put("campusId", JSONObject.NULL)
            .put("departmentId", JSONObject.NULL)
        assertNull(JwcxkPublicCache.classFromJson(legacy).campusId)
        assertNull(JwcxkPublicCache.classFromJson(legacy).departmentId)

        // 模拟 Android org.json 已经读出的字面量 "null"
        val literal = JSONObject()
            .put("id", 1)
            .put("nameZh", "微班")
            .put("campusId", "null")
            .put("departmentId", "null")
        assertNull(JwcxkPublicCache.classFromJson(literal).campusId)
        assertNull(JwcxkPublicCache.classFromJson(literal).departmentId)
        assertTrue(JwcxkPublicCache.classFromJson(literal).isMicroMajor)
    }
}

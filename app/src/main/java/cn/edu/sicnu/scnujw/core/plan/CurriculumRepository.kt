package cn.edu.sicnu.scnujw.core.plan

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * 培养计划数据源：内置 assets（不联网）。
 *
 * 2.1.0 先只带 **2025 级信息与计算科学** 一份（`assets/curriculum/xxjs_2025.json`，
 * 87 门课 / 6 模块 / 毕业 158.5 学分），由项目组桌面端 `resources/curricula/` 原样复制。
 * 桌面端已有的 `/api/curricula` 云端方案库本版不接：校内网不通时它没有意义，
 * 离线内置数据更符合「管理员本地测试」的定位。
 *
 * 校验策略：解析失败直接抛异常，页面显示错误态。不做「坏数据静默降级」——
 * 培养计划是学分依据，宁可报错也不显示一份残缺的方案。
 */
object CurriculumRepository {

    const val ASSET = "curriculum/xxjs_2025.json"

    /** 目前内置的方案 id；切换专业时从这里换。 */
    const val DEFAULT_SCHEME_ID = "xxjs_2025"

    fun load(ctx: Context, asset: String = ASSET): CurriculumScheme {
        val raw = ctx.assets.open(asset).bufferedReader().use { it.readText() }
        return parse(raw)
    }

    /** 纯字符串解析（单测直接喂 JSON 文本，不碰 Context）。 */
    fun parse(raw: String): CurriculumScheme {
        val root = JSONObject(raw)

        val modules = ArrayList<ModuleRequirement>()
        val moduleArr = root.getJSONArray("modules")
        for (i in 0 until moduleArr.length()) {
            val o = moduleArr.getJSONObject(i)
            modules += ModuleRequirement(
                code = o.getString("code"),
                name = o.getString("name"),
                minCredits = o.getDouble("minCredits"),
                isElective = o.optBoolean("isElective", false),
            )
        }

        val courses = ArrayList<CurriculumCourse>()
        val courseArr = root.getJSONArray("courses")
        for (i in 0 until courseArr.length()) {
            val o = courseArr.getJSONObject(i)
            courses += CurriculumCourse(
                id = o.getString("id"),
                name = o.getString("name"),
                categoryCode = o.getString("categoryCode"),
                credits = o.getDouble("credits"),
                semester = o.optInt("semester", 0),
                theoryHours = o.optInt("theoryHours", 0),
                labHours = o.optInt("labHours", 0),
                totalHours = o.optInt("totalHours", 0),
                isExam = o.optBoolean("isExam", false),
                isCore = o.optBoolean("isCore", false),
            )
        }

        val metaObj = root.optJSONObject("meta")
        val meta = SchemeMeta(
            source = metaObj?.optString("source").orEmpty(),
            sourceFile = metaObj?.optString("sourceFile").orEmpty(),
            verified = metaObj?.optBoolean("verified", false) ?: false,
        )

        val scheme = CurriculumScheme(
            id = root.getString("id"),
            college = root.optString("college"),
            major = root.optString("major"),
            grade = root.optInt("grade", 0),
            totalMinCredits = root.getDouble("totalMinCredits"),
            modules = modules,
            courses = courses,
            meta = meta,
        )
        validate(scheme)
        return scheme
    }

    /** 结构性校验：模块码不重复、课程都挂在已声明的模块上、学分非负。 */
    private fun validate(scheme: CurriculumScheme) {
        require(scheme.modules.isNotEmpty()) { "培养计划没有模块" }
        val codes = scheme.modules.map { it.code }
        require(codes.toSet().size == codes.size) { "模块码重复：$codes" }
        val declared = codes.toSet()
        val orphan = scheme.courses.firstOrNull { it.categoryCode !in declared }
        require(orphan == null) {
            "课程 ${orphan?.name} 的模块码 ${orphan?.categoryCode} 未在 modules 中声明"
        }
        require(scheme.courses.all { it.credits >= 0 }) { "存在负学分课程" }
    }

    /** 内置方案清单（产能扩展时直接在这里加）。 */
    fun builtinSchemes(): List<Pair<String, String>> = listOf(
        DEFAULT_SCHEME_ID to "2025 级 · 信息与计算科学",
    )

    /** 供测试与调试：把进度序列化成可读的 JSON（不含成绩以外的个人信息）。 */
    internal fun encodeProgress(progress: Map<String, CourseProgress>): String {
        val arr = JSONArray()
        progress.forEach { (id, p) ->
            val o = JSONObject()
            o.put("id", id)
            o.put("status", p.status.name)
            p.grade?.let { o.put("grade", it) }
            if (p.notes.isNotBlank()) o.put("notes", p.notes)
            arr.put(o)
        }
        return arr.toString()
    }

    internal fun decodeProgress(raw: String?): Map<String, CourseProgress> {
        if (raw.isNullOrBlank()) return emptyMap()
        return runCatching {
            val arr = JSONArray(raw)
            val out = LinkedHashMap<String, CourseProgress>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val id = o.optString("id").takeIf { it.isNotBlank() } ?: continue
                val status = runCatching {
                    CourseStatus.valueOf(o.optString("status"))
                }.getOrDefault(CourseStatus.PENDING)
                val grade = if (o.has("grade")) o.optDouble("grade").takeIf { !it.isNaN() } else null
                out[id] = CourseProgress(
                    status = status,
                    grade = grade?.coerceIn(0.0, 100.0),
                    notes = o.optString("notes"),
                )
            }
            out
        }.getOrDefault(emptyMap())
    }
}

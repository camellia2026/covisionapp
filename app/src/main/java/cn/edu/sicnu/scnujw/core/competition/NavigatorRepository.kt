package cn.edu.sicnu.scnujw.core.competition

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * 竞赛指南 · 学院导航数据源（内置 assets，不联网）。
 *
 * `navigator.json` 由「学院竞赛导航仪」网页里的 `COMPETITIONS` / `COLLEGES` / `MAJOR_FOCUS`
 * 三份数组合并而来：
 *  - 206 项赛事（含 9 条获奖认定条款 `entryType = catalogClause`）；
 *  - 28 个学院 / 88 个本科专业；
 *  - 204 条学院级推荐（核心 / 重点 / 拓展）与 88 份专业级推荐。
 *
 * 与 `competitions.json` 的分工：那份是「一张平铺目录」，用来做全量检索；
 * 这份带**学院与专业的适配关系**，用来回答「我是 XX 学院的，我该打哪些」。
 *
 * 解析原则：单条字段坏了只跳过该条，不整页白屏。
 */
object NavigatorRepository {

    const val JSON_ASSET = "competition/navigator.json"

    fun load(ctx: Context): NavigatorCatalog {
        val raw = ctx.assets.open(JSON_ASSET).bufferedReader().use { it.readText() }
        return parse(raw)
    }

    fun parse(raw: String): NavigatorCatalog {
        val root = JSONObject(raw)

        val metaObj = root.optJSONObject("meta") ?: JSONObject()
        val meta = NavigatorMeta(
            catalog = metaObj.optString("catalog"),
            built = metaObj.optString("built"),
            source = metaObj.optString("source"),
            collegeCount = metaObj.optInt("collegeCount", 0),
            competitionCount = metaObj.optInt("competitionCount", 0),
            catalogYear = metaObj.optInt("catalogYear", 0),
        )

        val competitions = ArrayList<NavCompetition>()
        root.optJSONArray("competitions")?.forEachObj { o ->
            val id = o.optString("id")
            if (id.isBlank()) return@forEachObj
            competitions += NavCompetition(
                id = id,
                name = o.optString("name"),
                shortName = o.optString("shortName"),
                level = o.optString("level"),
                subjects = o.optJSONArray("subjects").toStringList(),
                organizer = o.optString("organizer"),
                summary = o.optString("summary"),
                requirements = o.optString("requirements"),
                assessment = o.optString("assessment"),
                registration = o.optJSONObject("registration")?.let {
                    NavWindow(
                        start = it.optString("start"),
                        end = it.optString("end"),
                        status = it.optString("status"),
                        note = it.optString("note"),
                    )
                },
                stages = o.optJSONArray("stages").mapObj {
                    NavStage(
                        type = it.optString("type"),
                        start = it.optString("start"),
                        end = it.optString("end"),
                        status = it.optString("status"),
                        note = it.optString("note"),
                    )
                },
                links = o.optJSONArray("links").mapObj {
                    NavLink(
                        type = it.optString("type"),
                        label = it.optString("label"),
                        url = it.optString("url"),
                        status = it.optString("status"),
                    )
                },
                entryType = o.optString("entryType", "competition"),
                season = o.optString("season"),
                verifiedAt = o.optString("verifiedAt"),
                foreignFeature = o.optBoolean("foreignFeature", false),
                tagline = o.optString("tagline"),
                grades = o.optString("grades"),
                format = o.optString("format"),
                catalogYear = o.optInt("catalogYear", 0),
                catalogNote = o.optString("catalogNote"),
            )
        }

        val colleges = ArrayList<NavCollege>()
        root.optJSONArray("colleges")?.forEachObj { o ->
            val id = o.optString("id")
            if (id.isBlank()) return@forEachObj
            colleges += NavCollege(
                id = id,
                name = o.optString("name"),
                campus = o.optString("campus"),
                site = o.optString("site"),
                majors = o.optJSONArray("majors").mapObj {
                    NavMajor(
                        id = it.optString("id"),
                        name = it.optString("name"),
                        level = it.optString("level"),
                        note = it.optString("note"),
                    )
                },
                positioning = o.optString("positioning"),
                primary = o.optJSONArray("primary").mapObj {
                    NavRecommendation(
                        id = it.optString("id"),
                        reason = it.optString("reason"),
                        fit = it.optString("fit"),
                    )
                },
                secondary = o.optJSONArray("secondary").toStringList(),
                notes = o.optString("notes"),
            )
        }

        val majorFocus = LinkedHashMap<String, NavMajorFocus>()
        root.optJSONObject("majorFocus")?.let { obj ->
            obj.keys().forEach { key ->
                val o = obj.optJSONObject(key) ?: return@forEach
                majorFocus[key] = NavMajorFocus(
                    majorId = o.optString("majorId", key),
                    major = o.optString("major"),
                    college = o.optString("college"),
                    emphasis = o.optString("emphasis"),
                    top = o.optJSONArray("top").mapObj {
                        NavMajorPick(id = it.optString("id"), why = it.optString("why"))
                    },
                    also = o.optJSONArray("also").toStringList(),
                )
            }
        }

        return NavigatorCatalog(
            meta = meta,
            competitions = competitions,
            colleges = colleges,
            majorFocus = majorFocus,
        )
    }
}

/* ───────────── org.json 的小工具：空值一律给空集合，不抛 ───────────── */

private inline fun JSONArray?.forEachObj(block: (JSONObject) -> Unit) {
    if (this == null) return
    for (i in 0 until length()) {
        optJSONObject(i)?.let(block)
    }
}

private inline fun <T> JSONArray?.mapObj(block: (JSONObject) -> T): List<T> {
    if (this == null) return emptyList()
    val out = ArrayList<T>(length())
    for (i in 0 until length()) {
        optJSONObject(i)?.let { out += block(it) }
    }
    return out
}

private fun JSONArray?.toStringList(): List<String> {
    if (this == null) return emptyList()
    val out = ArrayList<String>(length())
    for (i in 0 until length()) {
        val s = optString(i)
        if (s.isNotBlank()) out += s
    }
    return out
}

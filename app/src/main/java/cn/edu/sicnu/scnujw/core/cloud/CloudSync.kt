package cn.edu.sicnu.scnujw.core.cloud

import android.content.Context
import java.time.Instant

/**
 * 一次同步的编排：拉 → 应用 → 算差分 → 推 → 应用回退 → 存快照。
 *
 * 顺序不能换。先拉是为了让服务端的最新版本先落到本机，
 * 再算差分才不会把「别的设备刚改过、本机还没看见」的条目当成「本机新改」推上去。
 *
 * 差分的基线是**上次同步时存下的内容快照**（[SyncState]），不是本次 pull 的结果 ——
 * 后者是增量的，拿它当基线会让每次同步都重推全量。见 [SyncState] 的说明。
 *
 * 与桌面端 `src/renderer/app/sync.ts` 是同一套算法，但**不共用 kind**：
 * AFP 用 `covision.*` 前缀，见 [CloudRecords] 的说明。
 */
class CloudSync(
    private val client: CloudClient = CloudClient(),
) {
    /**
     * 跑一轮。
     *
     * [state] 是上次同步留下的快照（首次传 [SyncState.EMPTY]）。
     * 返回新的状态与本次做了什么，界面据此显示结果。
     *
     * [choice] 只在**首次同步**（基线为空）时有意义，由用户在账号页选：
     *  - [FirstSyncPolicy.Choice.MERGE]（默认）：拉下来应用，再把本机差分推上去 ——
     *    也就是下面这套正常流程；
     *  - [LOCAL_ONLY]：**不拉**，把本机全部记录当作工整推上去；
     *  - [REMOTE_ONLY]：只拉、只应用，不推本机任何东西。
     *
     * 后两者是「本机与云端都已有数据」时用户明确表态的结果，
     * 界面上都写清了代价（谁会被覆盖）。
     */
    suspend fun run(
        ctx: Context,
        session: CloudSession,
        state: SyncState,
        owner: String?,
        choice: FirstSyncPolicy.Choice = FirstSyncPolicy.Choice.MERGE,
    ): Result {
        val stamp = Instant.now().toString()
        // 「只用本地」连拉都不拉：如果先拉后推，远端的内容会被应用到本机，
        // 与本机内容冲突时还要按 LWW 逐条裁决 —— 那已经不再是「以本机为准」了。
        val skipPull = choice == FirstSyncPolicy.Choice.LOCAL_ONLY
        val skipPush = choice == FirstSyncPolicy.Choice.REMOTE_ONLY

        // ── 1. 拉：把服务端比 rev 新的记录取回来 ──
        val remote = ArrayList<CloudRecord>()
        var rev = state.rev
        var round = 0
        while (!skipPull && round < MAX_PULL_ROUNDS) {
            val page = client.pull(session.baseUrl, session.token, rev)
            remote += page.records
            rev = page.rev
            if (!page.hasMore) break
            round++
        }

        // ── 2. 应用远端（服务端已做过 LWW，到达的就是最终版）──
        val applied = CloudRecords.apply(ctx, owner, remote)

        // ── 3. 算差分：本机现状 vs **上次同步时的快照** ──
        val local = CloudRecords.export(ctx, owner, stamp)
        val localByKey = local.associateBy { keyOf(it) }
        val remoteDeleted = remote
            .filter { it.deleted }
            .associateBy { keyOf(it) }

        val upserts = ArrayList<CloudRecord>()
        local.forEach { l ->
            val key = keyOf(l)
            val fp = SyncState.fingerprintOf(l)
            val lastFp = state.fingerprints[key]
            // 上次同步时有的键，现在还在 → 内容变了才推；上次没有的 → 一定是新的，推
            if (lastFp == null || lastFp != fp) {
                upserts += l
            } else if (remoteDeleted.containsKey(key)) {
                // 别处删了、本机内容没变 → 尊重墓碑，不复活；本机明确改过才覆盖
                // （走不到这里：内容没变就不该复活，让删除生效）
            }
        }

        // 本地已经没有、上次同步时有的 → 删除（墓碑）
        val deletes = ArrayList<CloudRecord>()
        state.fingerprints.keys.forEach { key ->
            if (!localByKey.containsKey(key)) {
                val (kind, id) = splitKey(key)
                deletes += CloudRecord(
                    kind = kind, id = id, payloadJson = "null",
                    updatedAt = stamp, deletedAt = stamp,
                )
            }
        }

        // ── 4. 推：服务端单次上限 500 条（upserts / deletes 各自计数），分批 ──
        var pushed = 0
        var newRev = rev
        val rejectedAll = ArrayList<CloudRecord>()
        (if (skipPush) emptyList() else upserts.chunked(MAX_BATCH) + deletes.chunked(MAX_BATCH)).forEach { batch ->
            if (batch.isEmpty()) return@forEach
            val ups = batch.filter { it.deletedAt == null }
            val dels = batch.filter { it.deletedAt != null }
            val res = client.push(session.baseUrl, session.token, ups, dels)
            pushed += res.applied
            rejectedAll += res.rejected
            newRev = maxOf(newRev, res.rev)
        }

        // ── 5. 被服务端退回的（它那份更新）写回本机 ──
        var rejectedApplied = false
        if (rejectedAll.isNotEmpty()) {
            rejectedApplied = CloudRecords.apply(ctx, owner, rejectedAll).any
        }

        // ── 6. 重存快照：以**最终的本机状态**为准 ──
        // 第 5 步可能刚把退回的版本写回本机，所以必须在它之后再取一次。
        val finalLocal = CloudRecords.export(ctx, owner, stamp)
        val newState = SyncState(
            rev = newRev,
            fingerprints = finalLocal.associate { keyOf(it) to SyncState.fingerprintOf(it) },
        )

        return Result(
            state = newState,
            pulled = remote.size,
            pushed = pushed,
            rejected = rejectedAll.size,
            applied = applied,
            rejectedApplied = rejectedApplied,
            hadBaseline = state.fingerprints.isNotEmpty(),
        )
    }

    data class Result(
        val state: SyncState,
        val pulled: Int,
        val pushed: Int,
        val rejected: Int,
        val applied: CloudRecords.Applied,
        val rejectedApplied: Boolean,
        val hadBaseline: Boolean,
    ) {
        /** 这一轮到底动没动本机数据。 */
        val changedLocal: Boolean get() = applied.any || rejectedApplied

        val summary: String
            get() = when {
                pulled == 0 && pushed == 0 && rejected == 0 -> "已是最新"
                else -> buildString {
                    if (pulled > 0) append("取回 $pulled 条")
                    if (pushed > 0) {
                        if (isNotEmpty()) append("，")
                        append("发送 $pushed 条")
                    }
                    if (rejected > 0) append("，$rejected 条以服务器为准")
                    if (isEmpty()) append("已是最新")
                }
            }
    }

    private fun keyOf(r: CloudRecord): String = "${r.kind}\u0000${r.id}"

    private fun splitKey(key: String): Pair<String, String> {
        val i = key.indexOf('\u0000')
        return if (i < 0) "" to key else key.substring(0, i) to key.substring(i + 1)
    }

    private companion object {
        /** 服务端 `limit` 上限 1000，留余量用 500。 */
        const val MAX_BATCH = 500

        /** 首次全量拉取最多翻这么多页，防止异常数据把内存吃干。 */
        const val MAX_PULL_ROUNDS = 40
    }
}

package cn.edu.sicnu.scnujw.core.cloud

/**
 * 教务登录成功后要不要顺手把学号关联到云账号（2.2.13）。
 *
 * ## 背景
 *
 * 服务端 `/api/auth/bind-student` 从 2.0.0 就有：拿一张一次性学工票据
 * 去学校真实验一次，拿到真学号才写 `users.student_no`（唯一索引，一对一）。
 * 桌面端一直在用它，AFP 从来没调过 —— 所以 AFP 用户的云账号永远「未关联教务」。
 *
 * 2.2.13 在教务登录落地的末尾补一次调用。它必须是**尽力而为**的：
 * 失败、超时、票据过期、学号已被别的账号占用，都不该影响教务登录本身。
 * 教务登录是进门条件，关联学号只是顺带把资料补齐。
 *
 * ## 为什么单独抽成纯函数
 *
 * 判定有五六个条件，散在一段 coroutine 里既难读也难测。抽出来之后
 * 这里能穷举真值表，而触发点只剩一句 `if (shouldAttempt(...))`。
 */
object AccountBindPolicy {

    /**
     * 现在就试一次绑定吗。
     *
     * @param cloudLoggedIn 已登录 Dreamcamellia 账号（没有账号就无处可绑）
     * @param cloudBaseUrl 云账号的服务器地址
     * @param cloudToken 云账号的会话令牌
     * @param alreadyLinked 该账号已有学号（再绑一次只会 409）
     * @param localAdminMode 当前是「管理员本地测试」会话 —— 它**不是**教务登录，
     *   没有真实学籍可取，发请求只会得到一次无意义的失败日志
     * @param justLoggedInSystem 刚刚完成登录的系统名（目前只有 ZHGX 能换学工票据）
     */
    fun shouldAttempt(
        cloudLoggedIn: Boolean,
        cloudBaseUrl: String,
        cloudToken: String,
        alreadyLinked: Boolean,
        localAdminMode: Boolean,
        justLoggedInSystem: String,
    ): Boolean {
        if (!cloudLoggedIn) return false
        if (cloudBaseUrl.isBlank() || cloudToken.isBlank()) return false
        // 已经关联过就别再打一次：服务端只会回 409，白占一次 CAS 换票额度
        if (alreadyLinked) return false
        if (localAdminMode) return false
        // 学工（zhxg）的票据才能换到学号。正方/树维的票换不出学籍，
        // 而一张票只能用一次，拿错系统的票去换等于把它浪费掉。
        return justLoggedInSystem.equals("ZHGX", ignoreCase = true)
    }
}

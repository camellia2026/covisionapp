package cn.edu.sicnu.scnujw.ui.common

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast

/**
 * 反馈群唯一来源：群号、QQ 群卡片 scheme、复制/打开兜底。
 *
 * 版本更新后「读完日志关闭」的入口与「我的」页脚「反馈群」共用这一份，避免两处群号漂移。
 * 打开失败（未装 QQ / scheme 不被识别）时只复制群号，由用户自行搜索加入。
 */
object QqGroup {
    /**
     * 反馈群号（用户 2026-12-10 换群，旧群 1073600385 已停用）。
     *
     * 唯一来源：页脚、首次安装引导、更新日志邀请语都从这里取，
     * 不得在别处再写一遍字面量 —— 上次换群就是因为二十多处各写一份，改不干净。
     */
    const val NUMBER = "860045007"

    private const val SCHEME =
        "mqqapi://card/show_pslcard?src_type=internal&version=1&card_type=group&uin=$NUMBER"

    private val packages = listOf(
        "com.tencent.mobileqq",
        "com.tencent.tim",
        "com.tencent.mobileqqi",
    )

    /**
     * 复制群号并尝试拉起 QQ 群卡片。
     *
     * @param afterUpdate true = 读完更新日志关闭后加入，Toast 文案区分于手动点击。
     * @return 是否成功拉起 QQ（false 时群号已复制）。
     */
    fun open(ctx: Context, afterUpdate: Boolean = false): Boolean {
        ctx.getSystemService(ClipboardManager::class.java)
            ?.setPrimaryClip(ClipData.newPlainText("QQ群号", NUMBER))

        val uri = Uri.parse(SCHEME)
        val opened = packages.any { pkg ->
            val intent = Intent(Intent.ACTION_VIEW, uri).setPackage(pkg)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (intent.resolveActivity(ctx.packageManager) == null) {
                false
            } else {
                runCatching { ctx.startActivity(intent) }.isSuccess
            }
        }

        val message = when {
            afterUpdate && opened -> "已更新到新版本，正在打开反馈群 $NUMBER"
            afterUpdate -> "群号 $NUMBER 已复制，请安装 QQ 后搜索加入"
            opened -> "群号已复制，正在打开 QQ"
            else -> "群号已复制，请安装 QQ 后搜索加入"
        }
        Toast.makeText(ctx, message, Toast.LENGTH_LONG).show()
        return opened
    }
}

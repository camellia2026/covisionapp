package cn.edu.sicnu.scnujw

import android.app.Application
import com.itos.coui.material3.CouiMaterial3Style
import com.itos.coui.theme.Coui

/**
 * 进程级初始化。
 *
 * COUI 的默认策略只能设置一次：这里选择 `CouiMaterial3Style`，让 COUI 组件在消费处
 * 读取 `MaterialTheme` 的配色与字体族。颜色仍由 [cn.edu.sicnu.scnujw.ui.theme.ScnuJwTheme]
 * 提供，因此本分支保留「瓶绿 / 银杏金」色板，只替换组件与动效语言。
 */
class ScnuJwApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Coui.initialize(defaultStyle = CouiMaterial3Style())
    }
}

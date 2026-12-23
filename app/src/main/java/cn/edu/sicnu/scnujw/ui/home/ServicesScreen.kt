package cn.edu.sicnu.scnujw.ui.home

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import androidx.compose.ui.unit.dp
import cn.edu.sicnu.scnujw.core.pickup.PickupSites
import cn.edu.sicnu.scnujw.core.pickup.openExternalUrl
import cn.edu.sicnu.scnujw.ui.common.LocalScnuNavBarInset
import cn.edu.sicnu.scnujw.ui.common.LocalScnuTopBarInset
import cn.edu.sicnu.scnujw.ui.common.ScnuButtonVariant
import cn.edu.sicnu.scnujw.ui.common.ScnuDialog
import cn.edu.sicnu.scnujw.ui.common.ScnuNotice
import cn.edu.sicnu.scnujw.ui.common.ScnuNoticeTone
import cn.edu.sicnu.scnujw.ui.common.ScnuPage
import cn.edu.sicnu.scnujw.ui.common.ScnuPrimaryButton
import cn.edu.sicnu.scnujw.ui.common.TabPrefs
import cn.edu.sicnu.scnujw.ui.openFeatureRoute
import cn.edu.sicnu.scnujw.ui.theme.ScnuSpace
import com.itos.coui.scroll.couiVerticalScroll

/**
 * 生活服务（原首页「生活服务」六张快捷卡，2.1.0 起搬到「我的 → 生活服务」）。
 *
 * 卡片本体一行没改（[HomeQuickCards]，含长按拖拽排序与显隐），这里只补页面壳：
 *  - 顶栏提供「恢复默认 / 完成」进入编辑态；
 *  - 编辑态下系统返回先弹「放弃编辑？」确认，与首页旧行为一致；
 *  - 底部让位并进滚动内容，浮层底栏才不会压住最后一张卡。
 *
 * 之所以不做成「我的」页里直接内嵌：HomeQuickCards 一组合就会并发拉 4 路网络
 * （淋浴 / 图书馆 / 电费 / 一卡通），塞进「我的」会让一个本地页面也变慢。
 */
@Composable
fun ServicesScreen(
    nav: NavController,
    vm: ServicesViewModel = viewModel(),
) {
    val ctx = LocalContext.current
    LaunchedEffect(Unit) { vm.load(ctx) }
    var confirmDiscard by remember { mutableStateOf(false) }

    BackHandler(enabled = vm.editing) {
        if (vm.cardDirty) confirmDiscard = true else vm.cancelEdit()
    }

    ScnuPage(
        title = if (vm.editing) "编辑生活服务" else "生活服务",
        wideMaxWidth = 1100.dp,
        // 二级页：浏览态也要有页头返回（ScnuPage 目前不渲染 onBack，统一走系统返回，
        // 但底栏在这一页是挂着的，没有返回会让用户以为它是个 tab）。
        onBack = {
            if (vm.editing) {
                if (vm.cardDirty) confirmDiscard = true else vm.cancelEdit()
            } else {
                nav.navigateUp()
            }
        },
        largeTitle = false,
        actions = {
            if (vm.editing) {
                ScnuPrimaryButton(
                    text = "恢复默认",
                    onClick = { vm.resetCards() },
                    variant = ScnuButtonVariant.Text,
                )
                ScnuPrimaryButton(
                    text = "完成",
                    onClick = { vm.finishEdit(ctx) },
                    variant = ScnuButtonVariant.Text,
                )
            }
        },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .couiVerticalScroll(rememberScrollState())
                .padding(
                    PaddingValues(
                        start = ScnuSpace.m,
                        end = ScnuSpace.m,
                        top = LocalScnuTopBarInset.current + ScnuSpace.s,
                        bottom = ScnuSpace.xl + LocalScnuNavBarInset.current,
                    ),
                ),
            verticalArrangement = Arrangement.spacedBy(ScnuSpace.l),
        ) {
            HomeQuickCards(
                // 顶栏已经写着「生活服务」，组件内不再重复画小节标题。
                showSectionTitle = false,
                order = vm.quickOrder,
                hidden = vm.quickHidden,
                editing = vm.editing,
                onBeginEdit = { vm.beginEdit(ctx) },
                onOrderChange = vm::setQuickOrder,
                onToggleHidden = vm::toggleQuickHidden,
                onOpenShower = { nav.navigate("shower") },
                onOpenElectricity = { nav.navigate("wsl/electricity") },
                onOpenVcard = { nav.navigate("wallet") },
                onOpenVcardCode = { nav.navigate("wallet/code") },
                onOpenWater = { nav.navigate("water") },
                // 卡头只进应用内身份码页；品牌磁贴才允许拉起外部 App。
                onOpenPickup = { tab -> nav.navigate("pickup?tab=$tab") },
                onOpenPickupJd = {
                    if (!openExternalUrl(ctx, PickupSites.jdAppLink())) {
                        nav.navigate("pickup?tab=jd")
                    }
                },
                onOpenPickupCainiao = {
                    if (!PickupSites.openTaobaoIdentity(ctx)) {
                        nav.navigate("pickup?tab=cainiao")
                    }
                },
                onOpenPickupSf = { nav.navigate("pickup?tab=sf") },
                onOpenPickupPdd = {
                    openExternalUrl(ctx, PickupSites.pinduoduoAppLink())
                },
                onWslBind = { nav.navigate("wsl/bind") },
            )
            if (vm.editing && vm.cardMessage != null) {
                ScnuNotice(text = vm.cardMessage!!, tone = ScnuNoticeTone.Info)
            }
            Spacer(Modifier.height(ScnuSpace.xs))
        }
    }

    if (confirmDiscard) {
        ScnuDialog(
            visible = true,
            onDismissRequest = { confirmDiscard = false },
            title = "放弃编辑？",
            message = "改动尚未保存",
            confirmText = "放弃",
            onConfirm = {
                confirmDiscard = false
                vm.cancelEdit()
            },
            dismissText = "继续编辑",
            destructive = true,
        )
    }
}

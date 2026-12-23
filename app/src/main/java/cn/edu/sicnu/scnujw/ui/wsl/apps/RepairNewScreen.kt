package cn.edu.sicnu.scnujw.ui.wsl.apps

import android.content.Context
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import com.itos.coui.scroll.couiVerticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import cn.edu.sicnu.scnujw.core.wsl.WslSessionStore
import cn.edu.sicnu.scnujw.core.wsl.repair.RepairAreaOption
import cn.edu.sicnu.scnujw.core.wsl.repair.RepairClient
import cn.edu.sicnu.scnujw.core.wsl.repair.RepairFormDefaults
import cn.edu.sicnu.scnujw.core.wsl.repair.RepairSubmission
import cn.edu.sicnu.scnujw.core.wsl.repair.RepairTypeOption
import cn.edu.sicnu.scnujw.ui.common.CANCEL
import cn.edu.sicnu.scnujw.ui.common.ScnuButtonVariant
import cn.edu.sicnu.scnujw.ui.common.ScnuDialog
import cn.edu.sicnu.scnujw.ui.common.ScnuDivider
import cn.edu.sicnu.scnujw.ui.common.ScnuGroup
import cn.edu.sicnu.scnujw.ui.common.ScnuNotice
import cn.edu.sicnu.scnujw.ui.common.ScnuNoticeTone
import cn.edu.sicnu.scnujw.ui.common.ScnuOption
import cn.edu.sicnu.scnujw.ui.common.ScnuOptionDialog
import cn.edu.sicnu.scnujw.ui.common.ScnuPage
import cn.edu.sicnu.scnujw.ui.common.scnuTopInset
import cn.edu.sicnu.scnujw.ui.common.ScnuPickerRow
import cn.edu.sicnu.scnujw.ui.common.ScnuPrimaryButton
import cn.edu.sicnu.scnujw.ui.common.ScnuSectionTitle
import cn.edu.sicnu.scnujw.ui.common.ScnuSegmented
import cn.edu.sicnu.scnujw.ui.common.ScnuTextField
import cn.edu.sicnu.scnujw.ui.common.WSL_UNBOUND_HINT
import cn.edu.sicnu.scnujw.ui.theme.ScnuGeometry
import cn.edu.sicnu.scnujw.ui.theme.ScnuSpace
import cn.edu.sicnu.scnujw.ui.theme.ScnuType
import kotlinx.coroutines.launch

private const val MAX_IMAGE_BYTES = 8 * 1024 * 1024

/**
 * 提交报修（route `wsl/repair/new`）。
 *
 * 版式：位置 → 联系人与描述 → 照片 → 不可撤销提示 → 二次确认。
 * 字段与校验顺序照官方前端。图片是服务端硬要求：先 `POST /api/wechat/upload`（multipart）
 * 拿 `fileId`，再用 `fileIds` 逗号串提交。
 *
 * **这条链路一次都没有真跑过**（工单提交后无法撤销），首次使用请先拿真实问题试。
 * 写操作结果走 Toast，失败不用 Dialog 盖住页面内容，输入保留在表单里。
 */
@Composable
fun RepairNewScreen(nav: NavController) {
    val ctx = LocalContext.current
    val vm: RepairFormViewModel = viewModel()
    LaunchedEffect(Unit) { vm.load(ctx) }
    var confirm by remember { mutableStateOf(false) }
    var picker by remember { mutableStateOf<PickerKind?>(null) }

    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) vm.addPhoto(ctx, uri)
    }
    // 表单里最后一个文本框会抢焦点，导致进页就被滚到「问题描述」；进页先清焦点并回到顶部
    val focus = LocalFocusManager.current
    val scroll = rememberScrollState()
    LaunchedEffect(Unit) {
        focus.clearFocus()
        scroll.scrollTo(0)
    }

    ScnuPage(
        title = "提交报修",
        wideMaxWidth = 720.dp,
        onBack = { nav.navigateUp() },
        largeTitle = false,
        bottomAction = {
            Box(Modifier.fillMaxWidth().imePadding()) {
                ScnuPrimaryButton(
                    text = if (vm.sending) "提交中" else "提交报修",
                    onClick = { confirm = true },
                    enabled = vm.canSubmit && !vm.sending && !vm.uploading,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .couiVerticalScroll(scroll),
        ) {
            Column(Modifier.padding(horizontal = ScnuGeometry.PageMargin)) {
                Spacer(Modifier.height(scnuTopInset() + ScnuSpace.xs))

                /* ── 报修位置：区域类型 / 楼栋 / 类别 ── */
                ScnuSectionTitle(title = "报修位置")
                Spacer(Modifier.height(ScnuSpace.xs))
                ScnuSegmented(
                    options = listOf(1, 2),
                    selected = vm.areaType,
                    onSelect = { vm.pickAreaType(ctx, it) },
                    label = { if (it == 1) "宿舍区域" else "公共区域" },
                )
                Spacer(Modifier.height(ScnuSpace.xs))
                ScnuGroup {
                    ScnuPickerRow(
                        label = "楼栋",
                        value = vm.areaName.ifBlank { "请选择" },
                        onClick = { picker = PickerKind.AREA },
                        enabled = vm.canChangeArea,
                    )
                    ScnuDivider(startIndent = ScnuGeometry.CardInset)
                    ScnuPickerRow(
                        label = "类别",
                        value = vm.typeName.ifBlank { "请选择" },
                        onClick = { picker = PickerKind.TYPE },
                    )
                }

                /* ── 联系人与描述 ── */
                Spacer(Modifier.height(ScnuSpace.m))
                ScnuSectionTitle(title = "联系人与描述")
                Spacer(Modifier.height(ScnuSpace.xs))
                ScnuGroup {
                    Column(
                        Modifier.padding(ScnuGeometry.CardInset),
                        verticalArrangement = Arrangement.spacedBy(ScnuSpace.s),
                    ) {
                        ScnuTextField(
                            value = vm.name,
                            onValueChange = { vm.name = it },
                            label = "报修人",
                            placeholder = "填写姓名",
                        )
                        ScnuTextField(
                            value = vm.phone,
                            onValueChange = { vm.phone = it.filter { c -> c.isDigit() }.take(11) },
                            label = "手机号",
                            placeholder = "11 位手机号",
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                        )
                        ScnuTextField(
                            value = vm.address,
                            onValueChange = { vm.address = it },
                            label = "详细地址",
                            placeholder = "楼栋 + 房间",
                        )
                        ScnuTextField(
                            value = vm.content,
                            onValueChange = { vm.content = it },
                            label = "问题描述",
                            placeholder = "写清现象，便于派单",
                            singleLine = false,
                            minLines = 4,
                        )
                    }
                }

                /* ── 现场照片 ── */
                Spacer(Modifier.height(ScnuSpace.m))
                ScnuGroup(title = "现场照片", footer = "${vm.photos.size} 张，至少 1 张") {
                    Column(Modifier.padding(ScnuGeometry.CardInset)) {
                        if (vm.photos.isNotEmpty()) {
                            val cs = MaterialTheme.colorScheme
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(ScnuSpace.xs),
                            ) {
                                vm.photos.forEach { photo ->
                                    Box {
                                        RemoteThumb(photo.path, size = 72.dp)
                                        Box(
                                            Modifier
                                                .align(Alignment.TopEnd)
                                                .padding(ScnuSpace.xxs)
                                                .size(28.dp)
                                                .clip(CircleShape)
                                                .background(cs.surfaceVariant.copy(alpha = 0.92f))
                                                .clickable(role = Role.Button) { vm.removePhoto(photo.fileId) },
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Icon(
                                                Icons.Filled.Close,
                                                contentDescription = "移除照片",
                                                tint = cs.onSurfaceVariant,
                                                modifier = Modifier.size(14.dp),
                                            )
                                        }
                                    }
                                }
                            }
                            Spacer(Modifier.height(ScnuSpace.s))
                        }
                        ScnuPrimaryButton(
                            text = when {
                                vm.uploading -> "上传中"
                                vm.photos.isEmpty() -> "添加照片"
                                else -> "再加一张"
                            },
                            onClick = { imagePicker.launch("image/*") },
                            enabled = !vm.uploading,
                            variant = ScnuButtonVariant.Secondary,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }

                if (vm.error != null) {
                    Spacer(Modifier.height(ScnuSpace.s))
                    ScnuNotice(vm.error, tone = ScnuNoticeTone.Error)
                }

                /* ── 不可撤销提示 ── */
                Spacer(Modifier.height(ScnuSpace.m))
                ScnuNotice("提交后不能撤销", tone = ScnuNoticeTone.Warning)
                if (vm.missing.isNotEmpty()) {
                    Spacer(Modifier.height(ScnuSpace.xs))
                    Text(
                        "还差：" + vm.missing.joinToString("、"),
                        style = ScnuType.Description,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                // 底部固定按钮占了 48dp + 16dp；内容留出同等空间，最后一行不被压住
                Spacer(Modifier.height(96.dp))
            }
        }
    }

    val kind = picker
    if (kind != null) {
        val options: List<ScnuOption> = when (kind) {
            PickerKind.AREA -> vm.areas.map { ScnuOption(id = it.id, label = it.path) }
            PickerKind.TYPE -> vm.types.map { ScnuOption(id = it.id, label = it.path) }
        }
        ScnuOptionDialog(
            visible = true,
            title = if (kind == PickerKind.AREA) "选择楼栋" else "选择类别",
            options = options,
            selected = when (kind) {
                PickerKind.AREA -> vm.areaId
                PickerKind.TYPE -> vm.typeId
            },
            onSelect = { id ->
                when (kind) {
                    PickerKind.AREA -> vm.pickArea(id)
                    PickerKind.TYPE -> vm.pickType(id)
                }
                picker = null
            },
            onDismissRequest = { picker = null },
            emptyText = if (kind == PickerKind.AREA) "没有匹配的楼栋" else "没有匹配的类别",
        )
    }

    if (confirm) {
        ScnuDialog(
            visible = true,
            onDismissRequest = { confirm = false },
            title = "确认提交",
            message = "${if (vm.areaType == 1) "宿舍区域" else "公共区域"}  ${vm.areaName}\n" +
                "类别：${vm.typeName}\n地址：${vm.address}\n照片 ${vm.photos.size} 张\n\n" +
                "提交后工单会进入派单流程，不能自行撤销。",
            confirmText = "确认提交",
            onConfirm = {
                confirm = false
                vm.submit(
                    ctx = ctx,
                    onSuccess = {
                        Toast.makeText(ctx, "已提交报修", Toast.LENGTH_SHORT).show()
                        nav.previousBackStackEntry?.savedStateHandle?.set("repair_refresh", true)
                        nav.popBackStack()
                    },
                    onError = { msg ->
                        focus.clearFocus()
                        Toast.makeText(ctx, msg, Toast.LENGTH_LONG).show()
                    },
                )
            },
            dismissText = CANCEL,
            onDismiss = { confirm = false },
            confirmEnabled = !vm.sending,
        )
    }
}

private enum class PickerKind { AREA, TYPE }

class RepairFormViewModel : ViewModel() {
    var areaType by mutableStateOf(1)
        private set
    var areas by mutableStateOf<List<RepairAreaOption>>(emptyList())
        private set
    var types by mutableStateOf<List<RepairTypeOption>>(emptyList())
        private set
    var areaId by mutableStateOf("")
        private set
    var areaName by mutableStateOf("")
        private set
    var typeId by mutableStateOf("")
        private set
    var typeName by mutableStateOf("")
        private set
    var name by mutableStateOf("")
    var phone by mutableStateOf("")
    var address by mutableStateOf("")
    var content by mutableStateOf("")
    var canChangeArea by mutableStateOf(true)
        private set
    var photos by mutableStateOf<List<Photo>>(emptyList())
        private set
    var uploading by mutableStateOf(false)
        private set
    var sending by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    data class Photo(val fileId: String, val path: String)

    val canSubmit: Boolean
        get() = name.isNotBlank() && phone.length == 11 && areaId.isNotBlank() &&
            typeId.isNotBlank() && address.isNotBlank() && content.isNotBlank() && photos.isNotEmpty()

    /** 提交按钮禁用时，按字段顺序告诉用户还差什么 */
    val missing: List<String>
        get() = buildList {
            if (name.isBlank()) add("报修人")
            if (phone.length != 11) add("11 位手机号")
            if (areaId.isBlank()) add("楼栋")
            if (typeId.isBlank()) add("类别")
            if (address.isBlank()) add("详细地址")
            if (content.isBlank()) add("问题描述")
            if (photos.isEmpty()) add("现场照片")
        }

    private var token: Pair<String, Int>? = null
    private var defaults: RepairFormDefaults? = null

    fun load(ctx: Context) {
        val session = WslSessionStore.load(ctx) ?: run {
            error = WSL_UNBOUND_HINT
            return
        }
        viewModelScope.launch {
            runCatching {
                val user = RepairClient.login(session.tenantCode, session.userCode)
                token = session.userCode to user.userId
                val d = RepairClient.formDefaults(session.userCode, user.userId)
                val typeList = RepairClient.typeOptions(session.userCode, user.userId)
                val areaList = RepairClient.areaOptions(session.userCode, user.userId, d.areaType)
                Triple(d, typeList, areaList)
            }.onSuccess { (d, typeList, areaList) ->
                defaults = d
                name = d.name
                phone = d.phone
                address = d.address
                canChangeArea = d.canChangeArea
                areaType = d.areaType
                types = typeList
                areas = areaList
                if (d.areaId > 0) {
                    areaId = d.areaId.toString()
                    areaName = d.areaName
                }
            }.onFailure { error = it.message?.takeIf { m -> m.isNotBlank() } ?: "表单初始化失败" }
        }
    }

    fun pickAreaType(ctx: Context, value: Int) {
        if (areaType == value) return
        areaType = value
        areaId = ""
        areaName = ""
        val (openId, userId) = token ?: return
        viewModelScope.launch {
            runCatching { RepairClient.areaOptions(openId, userId, value) }
                .onSuccess { areas = it }
                .onFailure { error = "楼栋列表读取失败" }
        }
    }

    fun pickArea(id: String) {
        areaId = id
        areaName = areas.firstOrNull { it.id == id }?.path.orEmpty()
    }

    fun pickType(id: String) {
        typeId = id
        typeName = types.firstOrNull { it.id == id }?.path.orEmpty()
    }

    fun addPhoto(ctx: Context, uri: Uri) {
        val (openId, userId) = token ?: return
        uploading = true
        error = null
        viewModelScope.launch {
            runCatching {
                val bytes = ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                    ?: error("读不到图片")
                if (bytes.size > MAX_IMAGE_BYTES) error("图片超过 8MB")
                val mime = ctx.contentResolver.getType(uri) ?: "image/jpeg"
                val ext = if (mime.contains("png")) "png" else "jpg"
                RepairClient.upload(openId, userId, "repair_${System.currentTimeMillis()}.$ext", mime, bytes)
            }.onSuccess { photos = photos + Photo(it.fileId, it.filePath) }
                .onFailure { error = it.message?.takeIf { m -> m.isNotBlank() } ?: "图片上传失败" }
            uploading = false
        }
    }

    fun removePhoto(fileId: String) {
        photos = photos.filterNot { it.fileId == fileId }
    }

    fun submit(ctx: Context, onSuccess: (Int) -> Unit, onError: (String) -> Unit) {
        val (openId, userId) = token ?: run {
            error = "登录状态丢失"
            onError("登录状态丢失，请返回重进本页")
            return
        }
        if (sending) return
        sending = true
        error = null
        viewModelScope.launch {
            runCatching {
                RepairClient.submit(
                    openId = openId,
                    userId = userId,
                    form = RepairSubmission(
                        name = name.trim(),
                        phone = phone.trim(),
                        areaType = areaType,
                        areaTypeName = if (areaType == 1) "宿舍区域" else "公共区域",
                        areaId = areaId,
                        areaName = areaName,
                        typeId = typeId,
                        typeName = typeName,
                        address = address.trim(),
                        content = content.trim(),
                        fileIds = photos.map { it.fileId },
                    ),
                )
            }.onSuccess { onSuccess(it) }
                .onFailure {
                    val msg = it.message?.takeIf { m -> m.isNotBlank() } ?: "提交失败"
                    error = msg
                    onError(msg)
                }
            sending = false
        }
    }
}

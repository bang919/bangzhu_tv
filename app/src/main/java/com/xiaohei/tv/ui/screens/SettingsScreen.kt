package com.xiaohei.tv.ui.screens

import android.app.Activity
import android.content.ActivityNotFoundException
import android.net.VpnService
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.kr328.clash.core.util.trafficDownload
import com.github.kr328.clash.core.util.trafficUpload
import com.xiaohei.tv.MainActivity
import com.xiaohei.tv.MainViewModel
import com.xiaohei.tv.clash.ClashController
import com.xiaohei.tv.clash.ClashNodes
import com.xiaohei.tv.clash.ClashPhase
import com.xiaohei.tv.data.vpnTimeLabel
import com.xiaohei.tv.ui.components.AutoFocus
import com.xiaohei.tv.ui.components.Chip
import com.xiaohei.tv.ui.components.ScreenHeader
import com.xiaohei.tv.ui.components.ScreenPad
import com.xiaohei.tv.ui.components.SectionTitle
import com.xiaohei.tv.ui.components.TvButton
import com.xiaohei.tv.ui.components.TvTextField
import com.xiaohei.tv.ui.components.formatDate
import com.xiaohei.tv.ui.friendlyMessage
import com.xiaohei.tv.ui.theme.Accent
import com.xiaohei.tv.ui.theme.Danger
import com.xiaohei.tv.ui.theme.Gold
import com.xiaohei.tv.ui.theme.Success
import com.xiaohei.tv.ui.theme.SurfaceDark
import com.xiaohei.tv.ui.theme.TextDim
import com.xiaohei.tv.ui.theme.TextMain
import kotlinx.coroutines.launch
import java.time.LocalTime

@Composable
fun SettingsScreen(viewModel: MainViewModel, vpnVisible: Boolean) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val status by viewModel.clashStatus.collectAsStateWithLifecycle()
    val transitionLabel = status.transitionLabel
    val traffic by viewModel.clashTraffic.collectAsStateWithLifecycle()
    val nodes by viewModel.clashNodes.collectAsStateWithLifecycle()
    val profileUpdatedAt by viewModel.profileUpdatedAt.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val isTv = (context as? MainActivity)?.isTvDevice == true
    var editSubscription by rememberSaveable { mutableStateOf<String?>(null) }
    val editNameFocus = remember { FocusRequester() }
    val editUrlFocus = remember { FocusRequester() }

    var subscriptionName by remember(settings.subscriptionName) { mutableStateOf(settings.subscriptionName) }
    var subscriptionUrl by remember(settings.subscriptionUrl) { mutableStateOf(settings.subscriptionUrl) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var editStartTime by rememberSaveable { mutableStateOf<Boolean?>(null) }
    val usesAppProxy = remember(context) { ClashController.usesAppProxy(context) }
    var needsVpnPermission by remember(context) { mutableStateOf(!usesAppProxy && VpnService.prepare(context) != null) }
    LifecycleResumeEffect(context) {
        needsVpnPermission = !usesAppProxy && VpnService.prepare(context) != null
        onPauseOrDispose {}
    }
    val saveSubscriptionFocus = remember { FocusRequester() }
    val vpnToggleFocus = remember { FocusRequester() }
    AutoFocus(vpnToggleFocus)

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            needsVpnPermission = false
            scope.launch {
                busy = true
                val connectResult = viewModel.connectClash()
                busy = false
                message = connectResult.exceptionOrNull()?.friendlyMessage()
            }
        } else {
            message = "需要授予 VPN 权限才能使用 Clash"
        }
    }

    editStartTime?.let { editingStart ->
        val window = settings.vpnTimeWindow
        VpnTimeDialog(
            title = if (editingStart) "选择开始时间" else "选择结束时间",
            time = if (editingStart) window.start else window.end,
            otherTime = if (editingStart) window.end else window.start,
            onDismiss = { editStartTime = null },
            onSave = { time ->
                editStartTime = null
                scope.launch {
                    viewModel.saveVpnTimeWindow(
                        if (editingStart) window.copy(start = time) else window.copy(end = time)
                    )
                }
            },
        )
    }

    editSubscription?.let { field ->
        val isName = field == "名称"
        val buttonFocus = if (isName) editNameFocus else editUrlFocus
        fun dismiss() {
            editSubscription = null
            runCatching { buttonFocus.requestFocus() }
        }
        SubscriptionEditDialog(
            field = field,
            value = if (isName) subscriptionName else subscriptionUrl,
            onDismiss = ::dismiss,
            onSave = {
                if (isName) subscriptionName = it else subscriptionUrl = it
                dismiss()
            },
        )
    }

    fun connect() {
        if (!settings.vpnEnabled) return
        if (busy || transitionLabel != null) return
        val permissionIntent = if (usesAppProxy) null else VpnService.prepare(context)
        if (permissionIntent != null) {
            try {
                permissionLauncher.launch(permissionIntent)
            } catch (_: ActivityNotFoundException) {
                message = "此设备的系统缺少 VPN 授权界面，无法连接 VPN。"
            }
        } else {
            scope.launch {
                busy = true
                val result = viewModel.connectClash()
                busy = false
                message = result.exceptionOrNull()?.friendlyMessage()
            }
        }
    }

    LaunchedEffect(settings.vpnEnabled) {
        if (settings.vpnEnabled && viewModel.clash.hasProfile) {
            viewModel.refreshClashNodes()
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF0B0D10)),
        contentPadding = PaddingValues(start = ScreenPad, end = ScreenPad, top = 24.dp, bottom = 40.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item(key = "header") {
            ScreenHeader(
                title = "设置",
                subtitle = "Clash VPN；VPN 默认关闭，可按需开启",
            )
        }

        if (vpnVisible) {
        item(key = "vpn-toggle") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(SurfaceDark)
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                SectionTitle(
                    title = "VPN / Clash",
                    trailing = transitionLabel ?: if (settings.vpnEnabled) "已开启" else "已关闭",
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    TvButton(
                        text = if (settings.vpnEnabled) "VPN 功能：开" else "VPN 功能：关",
                        onClick = {
                            if (busy || viewModel.clashStatus.value.transitionLabel != null) return@TvButton
                            scope.launch {
                                val enable = !settings.vpnEnabled
                                viewModel.saveVpnEnabled(enable)
                                message = null
                            }
                        },
                        primary = settings.vpnEnabled,
                        focusRequester = vpnToggleFocus,
                    )
                    Text(
                        text = if (settings.vpnEnabled) {
                            "开启后，在 VPN 时段内打开 App 即可自动连接。"
                        } else {
                            "不开启不影响影视浏览与播放；开启后才能配置和使用 Clash。"
                        },
                        color = TextDim,
                        fontSize = 12.sp,
                    )
                }
                if (!settings.vpnEnabled) {
                    message?.let {
                        Text(it, color = TextDim, fontSize = 12.sp)
                    }
                }
            }
        }

        if (settings.vpnEnabled) {
            if (usesAppProxy) {
                item(key = "proxy-mode") {
                    Text("此设备使用应用内代理覆盖浏览和播放。", color = TextDim, fontSize = 13.sp)
                }
            }
            item(key = "status") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(SurfaceDark)
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    androidx.compose.foundation.layout.Box(
                        Modifier
                            .width(10.dp)
                            .height(10.dp)
                            .clip(CircleShape)
                            .background(
                                when (status.phase) {
                                    ClashPhase.Running -> Success
                                    ClashPhase.Connecting, ClashPhase.Preparing, ClashPhase.Disconnecting -> Gold
                                    ClashPhase.Error -> Danger
                                    ClashPhase.Stopped -> TextDim
                                }
                            ),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = when (status.phase) {
                            ClashPhase.Running -> if (usesAppProxy) "应用内代理已连接" else "VPN 已连接"
                            ClashPhase.Connecting -> "正在打开 VPN…"
                            ClashPhase.Disconnecting -> "正在关闭 VPN…"
                            ClashPhase.Preparing -> "正在准备配置"
                            ClashPhase.Error -> "连接异常"
                            ClashPhase.Stopped -> "VPN 未连接"
                        },
                        color = if (status.phase == ClashPhase.Error) Danger else TextMain,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Spacer(Modifier.width(12.dp))
                    Text(status.message, color = TextDim, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                    Text("当前 ↑ ${traffic.now.trafficUpload()}/s", color = TextDim, fontSize = 13.sp)
                    Text("当前 ↓ ${traffic.now.trafficDownload()}/s", color = TextDim, fontSize = 13.sp)
                    Text("累计 ↑ ${traffic.total.trafficUpload()}", color = TextDim, fontSize = 13.sp)
                    Text("累计 ↓ ${traffic.total.trafficDownload()}", color = TextDim, fontSize = 13.sp)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (status.phase == ClashPhase.Running) {
                        TvButton("断开连接", onClick = {
                            if (!busy && viewModel.clashStatus.value.phase == ClashPhase.Running) {
                                viewModel.clash.disconnect()
                            }
                        })
                    } else {
                        TvButton(
                            text = transitionLabel ?: "连接 VPN",
                            onClick = { connect() },
                            primary = true,
                        )
                    }
                    TvButton(
                        text = "刷新节点",
                        onClick = {
                            scope.launch {
                                val result = viewModel.refreshClashNodes()
                                message = result.exceptionOrNull()?.friendlyMessage()
                                    ?: "节点状态已刷新"
                            }
                        },
                    )
                }
                message?.let {
                    Text(it, color = if (it.contains("失败") || it.contains("异常")) Danger else TextDim, fontSize = 12.sp)
                }
            }
        }

        item(key = "options") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(SurfaceDark)
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                SectionTitle(title = "VPN 时段", trailing = settings.vpnTimeWindow.label())
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    TvButton("开始 ${settings.vpnTimeWindow.start.vpnTimeLabel()}", onClick = { editStartTime = true })
                    TvButton("结束 ${settings.vpnTimeWindow.end.vpnTimeLabel()}", onClick = { editStartTime = false })
                }
                Text(
                    text = "App 在前台且处于所选时段时自动连接，切到后台或到点时断开。",
                    color = TextDim,
                    fontSize = 12.sp,
                )
                if (needsVpnPermission) {
                    TvButton("授权 VPN", onClick = ::connect)
                }
            }
        }

        item(key = "subscription") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(SurfaceDark)
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                SectionTitle(title = "订阅设置")
                if (isTv) {
                    SubscriptionField("名称", subscriptionName, editNameFocus) { editSubscription = "名称" }
                    SubscriptionField("地址", subscriptionUrl, editUrlFocus) { editSubscription = "地址" }
                } else {
                    TvTextField(
                        value = subscriptionName,
                        onValueChange = { subscriptionName = it },
                        onSearch = {},
                        placeholder = "订阅名称",
                        modifier = Modifier.fillMaxWidth(),
                    )
                    TvTextField(
                        value = subscriptionUrl,
                        onValueChange = { subscriptionUrl = it },
                        onSearch = {},
                        placeholder = "订阅地址",
                        modifier = Modifier.fillMaxWidth().focusProperties { down = saveSubscriptionFocus },
                    )
                }
                TvButton(
                    text = "保存并更新订阅",
                    focusRequester = saveSubscriptionFocus,
                    onClick = {
                        if (busy || viewModel.clashStatus.value.transitionLabel != null) return@TvButton
                        scope.launch {
                            busy = true
                            val result = viewModel.updateClashSubscription(subscriptionName, subscriptionUrl)
                            busy = false
                            message = result.exceptionOrNull()?.friendlyMessage() ?: "订阅已更新"
                        }
                    },
                    primary = true,
                )
                Text(
                    text = "配置更新时间：${formatDate(profileUpdatedAt).ifBlank { "尚未下载" }}",
                    color = TextDim,
                    fontSize = 12.sp,
                )
                Text(
                    text = "首次连接时会自动下载此订阅。订阅地址包含访问令牌，请勿分享。",
                    color = TextDim,
                    fontSize = 12.sp,
                )
            }
        }

        item(key = "nodes") {
            NodePicker(nodes) { node ->
                scope.launch {
                    viewModel.selectClashNode(node).exceptionOrNull()?.let { message = it.friendlyMessage() }
                }
            }
        }

        item(key = "tips") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(0xFF121722))
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text("使用说明", color = Gold, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Text("• 连接后，帮主 TV 的浏览与播放流量统一走所选节点。", color = TextDim, fontSize = 12.sp)
                Text("• 首次使用请允许系统的 VPN 连接请求；若被拒绝，可再次点击连接。", color = TextDim, fontSize = 12.sp)
                Text("• 默认订阅为 iKuuu_V2，可在上方替换为自己的订阅地址。", color = TextDim, fontSize = 12.sp)
            }
        }
        }
        }
    }
}

@Composable
private fun VpnTimeDialog(
    title: String,
    time: LocalTime,
    otherTime: LocalTime,
    onDismiss: () -> Unit,
    onSave: (LocalTime) -> Unit,
) {
    var hour by rememberSaveable { mutableStateOf(time.hour) }
    var minute by rememberSaveable { mutableStateOf(time.minute) }
    val selectedTime = LocalTime.of(hour, minute)
    val hourFocus = remember { FocusRequester() }
    Dialog(onDismissRequest = onDismiss) {
        AutoFocus(hourFocus)
        Column(
            modifier = Modifier
                .width(320.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(SurfaceDark)
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(title, color = TextMain, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
            Text(selectedTime.vpnTimeLabel(), color = TextMain, fontSize = 26.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                TvButton("小时 −", onClick = { hour = (hour + 23) % 24 }, focusRequester = hourFocus)
                TvButton("小时 +", onClick = { hour = (hour + 1) % 24 })
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                TvButton("分钟 −", onClick = { minute = (minute + 59) % 60 })
                TvButton("分钟 +", onClick = { minute = (minute + 1) % 60 })
            }
            if (selectedTime == otherTime) {
                Text("开始和结束时间须不同", color = Danger, fontSize = 12.sp)
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End),
            ) {
                TvButton("取消", onClick = onDismiss)
                TvButton("保存", onClick = { if (selectedTime != otherTime) onSave(selectedTime) }, primary = true)
            }
        }
    }
}

@Composable
private fun SubscriptionField(
    label: String,
    value: String,
    focusRequester: FocusRequester,
    onEdit: () -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(label, color = TextDim, fontSize = 13.sp)
        Text(
            value.ifBlank { "未设置" },
            color = TextMain,
            fontSize = 15.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        TvButton("修改", onClick = onEdit, focusRequester = focusRequester)
    }
}

@Composable
private fun SubscriptionEditDialog(
    field: String,
    value: String,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
) {
    var draft by rememberSaveable(field, value) { mutableStateOf(value) }
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    Dialog(onDismissRequest = onDismiss) {
        LaunchedEffect(Unit) {
            focus.requestFocus()
            keyboard?.show()
        }
        Column(
            modifier = Modifier
                .width(480.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(SurfaceDark)
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("修改订阅$field", color = TextMain, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
            TvTextField(
                value = draft,
                onValueChange = { draft = it },
                onSearch = { onSave(draft) },
                modifier = Modifier.fillMaxWidth(),
                placeholder = "订阅$field",
                focusRequester = focus,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End),
            ) {
                TvButton("取消", onClick = onDismiss)
                TvButton("确定", onClick = { onSave(draft) }, primary = true)
            }
        }
    }
}

@Composable
private fun NodePicker(nodes: ClashNodes, onSelect: (String) -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(SurfaceDark)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        SectionTitle(title = "节点选择", trailing = nodes.selected.orEmpty())
        if (nodes.names.isEmpty()) {
            Text("保存并更新订阅后可选择节点。", color = TextDim, fontSize = 13.sp)
        } else {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(nodes.names, key = { it }) { name ->
                    Chip(text = name, selected = name == nodes.selected, onClick = { onSelect(name) })
                }
            }
        }
    }
}

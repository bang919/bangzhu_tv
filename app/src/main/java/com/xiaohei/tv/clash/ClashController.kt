package com.xiaohei.tv.clash

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.VpnService
import android.util.Log
import com.github.kr328.clash.core.Clash
import com.github.kr328.clash.core.model.ProxySort
import com.github.kr328.clash.core.model.TunnelState
import com.xiaohei.tv.data.AppSettings
import com.xiaohei.tv.data.net.TlsCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.util.UUID
import java.time.LocalTime
import java.util.concurrent.TimeUnit

enum class ClashPhase { Stopped, Preparing, Connecting, Running, Disconnecting, Error }

data class ClashStatus(
    val phase: ClashPhase = ClashPhase.Stopped,
    val message: String = "未连接",
) {
    val transitionLabel: String?
        get() = when (phase) {
            ClashPhase.Preparing -> message
            ClashPhase.Connecting -> "正在打开 VPN…"
            ClashPhase.Disconnecting -> "正在关闭 VPN…"
            else -> null
        }
}

data class TrafficSnapshot(
    val now: Long = 0,
    val total: Long = 0,
)

data class ClashNodes(
    val names: List<String> = emptyList(),
    val selected: String? = null,
)

class ClashController(context: Context, private val onNetworkChanged: () -> Unit) {
    private val appContext = context.applicationContext
    private val profileDir = File(appContext.filesDir, "clash")
    private val configFile = File(profileDir, "config.yaml")
    private val subscriptionFile = File(profileDir, "subscription.yaml")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val http = TlsCompat.configure(
        OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .followRedirects(true)
    ).build()

    private val _status = MutableStateFlow(ClashStatus())
    val status: StateFlow<ClashStatus> = _status.asStateFlow()

    private val _vpnRouteRevision = MutableStateFlow(0L)
    val vpnRouteRevision: StateFlow<Long> = _vpnRouteRevision.asStateFlow()

    private val _traffic = MutableStateFlow(TrafficSnapshot())
    val traffic: StateFlow<TrafficSnapshot> = _traffic.asStateFlow()

    private val _nodes = MutableStateFlow(ClashNodes())
    val nodes: StateFlow<ClashNodes> = _nodes.asStateFlow()

    private val _profileUpdatedAt = MutableStateFlow(if (subscriptionFile.exists()) subscriptionFile.lastModified() else configFile.lastModified())
    val profileUpdatedAt: StateFlow<Long> = _profileUpdatedAt.asStateFlow()

    private var trafficJob: Job? = null
    private var disconnectJob: Job? = null
    private val operationMutex = Mutex()
    private var appInForeground = false
    private var connectionGeneration = 0L
    private var vpnService: ClashVpnService? = null

    @Volatile
    var isCoreLoaded = false
        private set

    val hasProfile: Boolean
        get() = subscriptionFile.length() > 0 || configFile.length() > 0

    fun updateStatus(phase: ClashPhase, message: String) {
        _status.value = ClashStatus(phase, message)
        if (phase == ClashPhase.Running) startTrafficPolling()
        if (phase == ClashPhase.Stopped || phase == ClashPhase.Disconnecting || phase == ClashPhase.Error) stopTrafficPolling()
    }

    internal fun setAppInForeground(inForeground: Boolean) {
        appInForeground = inForeground
        if (!inForeground) disconnect()
    }

    internal fun acceptsConnection(generation: Long): Boolean =
        appInForeground && generation == connectionGeneration

    internal fun attachService(service: ClashVpnService) {
        vpnService = service
    }

    internal fun detachService(service: ClashVpnService) {
        if (vpnService === service) vpnService = null
    }

    suspend fun connect(settings: AppSettings): Result<Unit> = withContext(Dispatchers.Main.immediate) {
        val generation = connectionGeneration
        disconnectJob?.join()
        operationMutex.withLock {
            if (!acceptsConnection(generation)) {
                return@withLock Result.failure(IllegalStateException("VPN 只能在 App 前台连接"))
            }
            if (!settings.vpnEnabled) {
                return@withLock Result.failure(IllegalStateException("VPN 功能已关闭，请先在设置中开启"))
            }
            if (!settings.vpnTimeWindow.contains(LocalTime.now())) {
                return@withLock Result.failure(IllegalStateException("当前不在 VPN 时段内（${settings.vpnTimeWindow.label()}）"))
            }
            if (_status.value.phase == ClashPhase.Running || _status.value.phase == ClashPhase.Connecting) {
                return@withLock Result.success(Unit)
            }
            runCatching {
                updateStatus(ClashPhase.Preparing, "正在打开 VPN，准备订阅配置…")
                if (!hasProfile) downloadSubscription(settings.subscriptionUrl)
                openConnection(settings, generation)
            }.onFailure { error ->
                if (error is CancellationException) {
                    if (acceptsConnection(generation)) updateStatus(ClashPhase.Stopped, "未连接")
                    throw error
                }
                if (acceptsConnection(generation)) {
                    Log.e(TAG, "connect failed", error)
                    updateStatus(ClashPhase.Error, error.message ?: "连接失败（${error.javaClass.simpleName}）")
                }
            }
        }
    }

    fun disconnect() {
        if (_status.value.phase == ClashPhase.Disconnecting) return
        connectionGeneration++
        if (vpnService == null && AppProxy.endpoint == null && _status.value.phase != ClashPhase.Connecting) {
            updateStatus(ClashPhase.Stopped, "未连接")
            return
        }
        val generation = connectionGeneration
        updateStatus(ClashPhase.Disconnecting, "正在关闭 VPN…")
        disconnectJob = scope.launch(Dispatchers.Main.immediate) {
            stopConnection()
            if (generation == connectionGeneration) updateStatus(ClashPhase.Stopped, "未连接")
        }
    }

    internal suspend fun awaitSystemRoute(vpn: Boolean) {
        val connectivity = appContext.getSystemService(ConnectivityManager::class.java)
        // The tunnel descriptor changes before Android finishes updating routes and DNS.
        delay(350)
        withTimeoutOrNull(2_000) {
            while (true) {
                val capabilities = connectivity.getNetworkCapabilities(connectivity.activeNetwork)
                if (capabilities != null && capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == vpn) break
                delay(100)
            }
        }
    }

    suspend fun awaitStableRoute() {
        status.first { it.transitionLabel == null }
    }

    private suspend fun openConnection(settings: AppSettings, generation: Long) {
        if (!usesAppProxy(appContext)) {
            loadProfile(settings.groupSelections)
            if (acceptsConnection(generation)) {
                updateStatus(ClashPhase.Connecting, "正在启动 VPN…")
                startVpnService(generation)
            }
            return
        }

        val endpoint = withContext(Dispatchers.IO) {
            ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use {
                AppProxyEndpoint(it.localPort, UUID.randomUUID().toString())
            }
        }
        updateStatus(ClashPhase.Connecting, "正在启动应用内代理…")
        // The native load cannot be canceled. Finish it before tearing down a stale listener.
        withContext(NonCancellable) {
            try {
                isCoreLoaded = false
                loadProfile(settings.groupSelections, endpoint)
                withContext(Dispatchers.IO) { endpoint.checkListener() }
                if (acceptsConnection(generation) && settings.vpnTimeWindow.contains(LocalTime.now())) {
                    AppProxy.endpoint = endpoint
                    onVpnRouteChanged()
                    updateStatus(ClashPhase.Running, "应用内代理已连接")
                } else {
                    resetAppProxy()
                }
            } catch (error: Exception) {
                resetAppProxy()
                throw error
            }
        }
    }

    private suspend fun resetAppProxy() {
        AppProxy.endpoint = null
        onVpnRouteChanged()
        withContext(Dispatchers.IO) { Clash.reset() }
        isCoreLoaded = false
    }

    private suspend fun stopConnection() {
        if (AppProxy.endpoint != null) resetAppProxy()
        else {
            stopVpnService()
            awaitSystemRoute(vpn = false)
        }
    }

    private fun stopVpnService() {
        val service = vpnService
        if (service != null) service.stopVpn()
        else appContext.stopService(Intent(appContext, ClashVpnService::class.java))
    }

    suspend fun updateSubscription(settings: AppSettings): Result<Unit> = operationMutex.withLock {
        runCatching {
            val wasRunning = _status.value.phase == ClashPhase.Running
            val generation = connectionGeneration
            updateStatus(ClashPhase.Preparing, "正在更新订阅…")
            downloadSubscription(settings.subscriptionUrl)
            if (wasRunning && acceptsConnection(generation)) {
                stopConnection()
            }
            isCoreLoaded = false
            if (wasRunning && acceptsConnection(generation) && settings.vpnTimeWindow.contains(LocalTime.now())) {
                openConnection(settings, generation)
            } else {
                loadProfile(settings.groupSelections)
                if (generation == connectionGeneration) updateStatus(ClashPhase.Stopped, "订阅已更新")
            }
        }.onFailure { error ->
            Log.e(TAG, "update subscription failed", error)
            updateStatus(ClashPhase.Error, error.message ?: "订阅更新失败")
        }
    }

    suspend fun refreshNodes(settings: AppSettings): Result<ClashNodes> = operationMutex.withLock {
        runCatching {
            if (!hasProfile) throw IllegalStateException("请先下载订阅")
            loadProfile(settings.groupSelections)
            queryNodes().also { _nodes.value = it }
        }.onFailure { if (it is CancellationException) throw it }
    }

    suspend fun selectNode(name: String, save: suspend () -> Unit): Result<Unit> = operationMutex.withLock {
        runCatching {
            check(isCoreLoaded) { "请先加载订阅" }
            check(name in _nodes.value.names) { "节点已不可用" }
            setGlobalNode(name)
            _nodes.value = _nodes.value.copy(selected = name)
            save()
        }.onFailure { if (it is CancellationException) throw it }
    }

    internal fun onVpnRouteChanged() {
        scope.launch { onNetworkChanged() }
        _vpnRouteRevision.value++
    }

    internal fun onVpnRunning() {
        updateStatus(ClashPhase.Running, "已连接")
    }

    internal fun onVpnStopped(error: String? = null) {
        if (error != null) updateStatus(ClashPhase.Error, error)
        else if (_status.value.phase != ClashPhase.Preparing && _status.value.phase != ClashPhase.Disconnecting) {
            updateStatus(ClashPhase.Stopped, "未连接")
        }
    }

    private suspend fun loadProfile(selections: Map<String, String>, endpoint: AppProxyEndpoint? = null) {
        if (isCoreLoaded) return
        withContext(Dispatchers.IO) {
            if (!subscriptionFile.exists() && configFile.exists()) {
                // Preserve existing subscriptions before replacing the core's runtime profile.
                replaceFile(subscriptionFile, configFile.readText())
            }
            check(subscriptionFile.length() > 0) { "尚未下载订阅配置" }
            replaceFile(configFile, globalVpnProfile(subscriptionFile.readText(), endpoint))
            Clash.load(profileDir).await()
            check(Clash.queryTunnelState().mode == TunnelState.Mode.Global) { "VPN 无法启用全局模式" }
            val available = queryNodes()
            val selected = (sequenceOf(selections[GLOBAL_PROXY], available.selected) +
                selections.values.asSequence() + available.names.asSequence())
                .firstOrNull { it != null && it in available.names }
                ?: throw IllegalStateException("订阅中没有可用节点")
            setGlobalNode(selected)
            _nodes.value = available.copy(selected = selected)
            isCoreLoaded = true
        }
    }

    private fun replaceFile(file: File, content: String) {
        val temporary = File(file.parentFile, "${file.name}.tmp")
        temporary.writeText(content)
        check(temporary.renameTo(file)) { "无法保存 VPN 配置" }
    }

    private suspend fun downloadSubscription(url: String) {
        if (url.isBlank()) throw IllegalArgumentException("订阅地址为空")
        withContext(Dispatchers.IO) {
            profileDir.mkdirs()
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", "clash.meta")
                .header("Accept", "*/*")
                .build()
            http.newCall(request).execute().use { response ->
                if (!response.isSuccessful) throw IllegalStateException("订阅下载失败：HTTP ${response.code}")
                val body = response.body?.bytes() ?: throw IllegalStateException("订阅内容为空")
                val text = body.toString(Charsets.UTF_8)
                globalVpnProfile(text)
                replaceFile(subscriptionFile, text)
            }
            isCoreLoaded = false
            _profileUpdatedAt.value = subscriptionFile.lastModified()
        }
    }

    private fun queryNodes(): ClashNodes {
        val group = Clash.queryGroup(GLOBAL_PROXY, ProxySort.Default)
        val names = group.proxies
            .filterNot { it.isGroup || it.type.lowercase() in nonProxyTypes }
            .map { it.name }
            .distinct()
        return ClashNodes(names, group.now.takeIf { it in names })
    }

    private fun setGlobalNode(name: String) {
        check(Clash.patchSelector(GLOBAL_PROXY, name) && queryNodes().selected == name) { "无法选择该节点" }
    }

    private fun startVpnService(generation: Long) {
        val intent = Intent(appContext, ClashVpnService::class.java)
            .setAction(ClashVpnService.ACTION_CONNECT)
            .putExtra(ClashVpnService.EXTRA_CONNECTION_GENERATION, generation)
        androidx.core.content.ContextCompat.startForegroundService(appContext, intent)
    }

    private fun startTrafficPolling() {
        if (trafficJob?.isActive == true) return
        trafficJob = scope.launch {
            while (true) {
                runCatching {
                    _traffic.value = TrafficSnapshot(
                        now = Clash.queryTrafficNow(),
                        total = Clash.queryTrafficTotal(),
                    )
                }
                delay(1000)
            }
        }
    }

    private fun stopTrafficPolling() {
        trafficJob?.cancel()
        trafficJob = null
        _traffic.value = TrafficSnapshot()
    }

    companion object {
        private val nonProxyTypes = setOf("direct", "reject", "rejectdrop", "reject-drop", "compatible", "pass", "passrule", "pass-rule")
        private const val TAG = "ClashController"

        fun vpnPermissionIntent(context: Context): Intent? = VpnService.prepare(context)

        fun usesAppProxy(context: Context): Boolean {
            val permission = vpnPermissionIntent(context) ?: return false
            val component = permission.component ?: return permission.resolveActivity(context.packageManager) == null
            return try {
                val activity = context.packageManager.getActivityInfo(component, 0)
                !activity.enabled || !activity.applicationInfo.enabled
            } catch (_: PackageManager.NameNotFoundException) {
                true
            }
        }
    }
}

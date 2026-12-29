package com.xiaohei.tv

import com.xiaohei.tv.clash.AppProxy
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.map

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.xiaohei.tv.data.AppSettings
import com.xiaohei.tv.data.SkipTimes
import com.xiaohei.tv.data.VpnTimeWindow
import com.xiaohei.tv.data.local.HistoryEntry
import com.xiaohei.tv.data.provider.InterfaceModuleStore
import com.xiaohei.tv.data.local.EpisodeProgress
import com.xiaohei.tv.data.model.CategoryPage
import com.xiaohei.tv.data.model.CategorySort
import com.xiaohei.tv.data.model.HomeData
import com.xiaohei.tv.data.model.ProviderInfo
import com.xiaohei.tv.data.model.RankingSort
import com.xiaohei.tv.data.model.StreamInfo
import com.xiaohei.tv.data.model.VideoCard
import com.xiaohei.tv.data.model.VideoDetail
import com.xiaohei.tv.data.model.VideoType
import com.xiaohei.tv.clash.ClashNodes
import com.xiaohei.tv.clash.GLOBAL_PROXY
import com.xiaohei.tv.clash.ClashStatus
import com.xiaohei.tv.clash.TrafficSnapshot
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val container = (application as XiaoheiApp).container
    private val repository = container.repository
    private val settingsStore = container.settings
    val clash = container.clash
    private val modules = container.interfaceModules
    private val interfaceUpdateMutex = Mutex()
    private val _interfaceUpdateCount = MutableStateFlow(0)
    val interfaceUpdateCount = _interfaceUpdateCount.asStateFlow()
    private val _interfaceGeneration = MutableStateFlow(0)
    val interfaceGeneration = _interfaceGeneration.asStateFlow()

    init {
        viewModelScope.launch {
            interfaceUpdateMutex.withLock {
                withContext(Dispatchers.IO) { modules.restore() }
                repository.clearSourceCaches()
                _interfaceGeneration.value++
                runCatching { installInterfaceUpdates(activateNow = false) }
            }
        }
    }

    suspend fun updateInterfaces(): Result<Int> = runCatching {
        interfaceUpdateMutex.withLock { installInterfaceUpdates(activateNow = true) }
    }

    private suspend fun installInterfaceUpdates(activateNow: Boolean): Int {
        val signed = modules.client.check()
        val updates = signed.manifest.updates(modules.installedVersions(), InterfaceModuleStore.HOST_ABI)
        var installed = 0
        try {
            for (module in updates) {
                modules.install(signed, module, activateNow)
                installed++
            }
        } finally {
            _interfaceUpdateCount.value = updates.size - installed
            if (activateNow && installed > 0) {
                repository.clearSourceCaches()
                _interfaceGeneration.value++
            }
        }
        return installed
    }

    val history: StateFlow<List<HistoryEntry>> = container.historyDao.observeAll()
        .map { entries -> entries.filterNot { it.providerId == "modu" } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val settings: StateFlow<AppSettings> = settingsStore.data
        .onEach { settings ->
            // Evicting idle HTTPS connections can perform TLS shutdown on the calling thread.
            withContext(Dispatchers.IO) {
                AppProxy.enabledSources = if (settings.vpnEnabled) settings.vpnProviderIds else emptySet()
            }
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, AppSettings())

    val clashStatus: StateFlow<ClashStatus> = clash.status
    val clashTraffic: StateFlow<TrafficSnapshot> = clash.traffic
    val clashNodes: StateFlow<ClashNodes> = clash.nodes
    val profileUpdatedAt: StateFlow<Long> = clash.profileUpdatedAt

    val categorySorts: List<CategorySort> get() = repository.categorySorts(activeProviderId)
    val rankingSorts: List<RankingSort> get() = repository.rankingSorts(activeProviderId)
    val defaultProviderId: String get() = repository.defaultProviderId
    val activeProviderId: String get() = settings.value.providerId.ifBlank { defaultProviderId }
    val providerInfos: List<ProviderInfo> get() = repository.providerInfos
    val supportsRanking: Boolean get() = repository.supportsRanking(activeProviderId)
    val supportsSearchFilters: Boolean get() = repository.supportsSearchFilters(activeProviderId)

    fun supportsType(type: VideoType): Boolean = repository.supportsType(type, activeProviderId)

    fun setProvider(providerId: String) {
        viewModelScope.launch { settingsStore.setProviderId(providerId) }
    }

    fun categoryHref(type: VideoType, sort: CategorySort, providerId: String? = null): String =
        repository.categoryHref(type, sort, providerId ?: activeProviderId)

    fun categorySortOf(href: String?, providerId: String? = null): CategorySort =
        repository.categorySortOf(href, providerId ?: activeProviderId)

    fun refererFor(providerId: String?): String = repository.referer(providerId ?: activeProviderId)

    suspend fun loadHome(force: Boolean = false): HomeData = withStableNetwork {
        repository.loadHome(activeProviderId, force = force)
    }

    suspend fun loadCategory(type: VideoType, href: String? = null): CategoryPage = withStableNetwork {
        repository.loadCategory(type, href, activeProviderId)
    }

    suspend fun loadRanking(type: VideoType, sort: RankingSort, href: String? = null): CategoryPage = withStableNetwork {
        repository.loadRanking(type, sort, activeProviderId, href)
    }

    fun searchAll(keyword: String, page: Int, sourceIds: Set<String>) =
        repository.searchAll(keyword, page, sourceIds) { id ->
            if (id in AppProxy.enabledSources) clash.awaitStableRoute()
        }

    suspend fun loadDetail(videoId: String, providerId: String? = null): VideoDetail = withStableNetwork(providerId ?: activeProviderId) {
        repository.loadDetail(videoId, providerId ?: activeProviderId)
    }

    suspend fun loadVersions(detail: VideoDetail): List<VideoCard> = withStableNetwork(detail.providerId) {
        repository.loadVersions(detail)
    }

    suspend fun resolveStream(episodeHref: String, providerId: String? = null): StreamInfo = withStableNetwork(providerId ?: activeProviderId) {
        repository.resolveStream(episodeHref, providerId ?: activeProviderId)
    }

    private suspend fun <T> withStableNetwork(id: String = activeProviderId, request: suspend () -> T): T {
        if (id !in AppProxy.enabledSources) return request()
        clash.awaitStableRoute()
        val revision = clash.vpnRouteRevision.value
        return try {
            request()
        } catch (error: java.io.IOException) {
            if (revision == clash.vpnRouteRevision.value && clash.status.value.transitionLabel == null) throw error
            clash.awaitStableRoute()
            request()
        }
    }

    fun episodeProgress(providerId: String, videoId: String) = container.historyDao.observeEpisodes(providerId, videoId)

    private val progressMutex = kotlinx.coroutines.sync.Mutex()

    fun saveProgress(
        detail: VideoDetail,
        sourceIndex: Int,
        episodeIndex: Int,
        positionMs: Long,
        durationMs: Long,
        watchedDeltaMs: Long = 0,
    ) {
        val episode = detail.sources.getOrNull(sourceIndex)?.episodes?.getOrNull(episodeIndex) ?: return
        viewModelScope.launch {
            progressMutex.lock()
            try {
            val previous = container.historyDao.findEpisode(detail.providerId, detail.id, episode.href)
            container.historyDao.upsertEpisode(EpisodeProgress(detail.providerId, detail.id, episode.href, positionMs.coerceAtLeast(0), durationMs.coerceAtLeast(0), (previous?.watchedMs ?: 0L) + watchedDeltaMs.coerceAtLeast(0)))
            container.historyDao.upsert(
                HistoryEntry(
                    videoId = detail.id,
                    title = detail.title,
                    poster = detail.poster,
                    typeName = detail.typeName,
                    remarks = detail.remarks,
                    sourceIndex = sourceIndex,
                    episodeIndex = episodeIndex,
                    episodeName = episode.name,
                    episodeHref = episode.href,
                    positionMs = positionMs,
                    durationMs = durationMs,
                    updatedAt = System.currentTimeMillis(),
                    providerId = detail.providerId,
                )
            )
            } finally { progressMutex.unlock() }
        }
    }

    fun deleteHistory(entry: HistoryEntry) {
        viewModelScope.launch { container.historyDao.delete(entry.providerId, entry.videoId) }
    }

    fun clearHistory() {
        viewModelScope.launch { container.historyDao.clear() }
    }

    suspend fun saveSubscription(name: String, url: String) {
        settingsStore.setSubscription(name, url)
    }

    suspend fun saveVpnTimeWindow(window: VpnTimeWindow) {
        settingsStore.setVpnTimeWindow(window)
    }

    fun skipTimesFor(videoId: String): SkipTimes =
        settings.value.skipTimes[videoId] ?: SkipTimes()

    fun saveSkipTimes(videoId: String, times: SkipTimes) {
        viewModelScope.launch { settingsStore.saveSkipTimes(videoId, times) }
    }

    suspend fun toggleVpnSource(id: String) = settingsStore.toggleVpnSource(id)

    suspend fun saveVpnEnabled(enabled: Boolean) {
        settingsStore.setVpnEnabled(enabled)
        if (!enabled) clash.disconnect()
    }

    suspend fun connectClash(): Result<Unit> = clash.connect(settingsStore.data.first())

    suspend fun updateClashSubscription(name: String, url: String): Result<Unit> {
        val updated = settingsStore.data.first().copy(subscriptionName = name.trim(), subscriptionUrl = url.trim())
        return clash.updateSubscription(updated).onSuccess { settingsStore.setSubscription(name, url) }
    }

    suspend fun refreshClashNodes(): Result<ClashNodes> = clash.refreshNodes(settingsStore.data.first())

    suspend fun selectClashNode(name: String): Result<Unit> =
        clash.selectNode(name) { settingsStore.saveSelection(GLOBAL_PROXY, name) }
}

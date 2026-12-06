package com.xiaohei.tv.clash

import com.xiaohei.tv.data.SettingsStore
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.ZonedDateTime

internal suspend fun observeVpnSchedule(
    settingsStore: SettingsStore,
    clash: ClashController,
) {
    settingsStore.data
        .map { settings -> settings.vpnTimeWindow.takeIf { settings.vpnEnabled } }
        .distinctUntilChanged()
        .collectLatest { window ->
            if (window == null) return@collectLatest
            coroutineScope {
                var wasInside: Boolean? = null
                var connection: Job? = null
                while (true) {
                    val now = ZonedDateTime.now()
                    val inside = window.contains(now.toLocalTime())
                    if (inside != wasInside) {
                        wasInside = inside
                        if (!inside) {
                            connection?.cancel()
                            clash.disconnect()
                        } else {
                            connection = launch { clash.connect(settingsStore.data.first()) }
                        }
                    }
                    val untilBoundary = Duration.between(now, window.nextBoundary(now)).toMillis()
                    // Check periodically so wall-clock or time-zone changes take effect in the foreground.
                    delay(untilBoundary.coerceIn(1, 30_000))
                }
            }
        }
}

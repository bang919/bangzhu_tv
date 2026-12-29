package com.xiaohei.tv.clash

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import okhttp3.Credentials
import okhttp3.OkHttpClient
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ProxySelector
import java.net.Socket
import java.net.SocketAddress
import java.net.URI

internal data class AppProxyEndpoint(val port: Int, val password: String) {
    val address = InetSocketAddress("127.0.0.1", port)

    fun checkListener() {
        Socket().use { socket ->
            socket.connect(address, 1_000)
            socket.soTimeout = 1_000
            socket.getOutputStream().write(
                "CONNECT 127.0.0.1:1 HTTP/1.1\r\nHost: 127.0.0.1:1\r\n\r\n".toByteArray()
            )
            check(socket.getInputStream().bufferedReader().readLine()?.split(' ')?.getOrNull(1) == "407") {
                "应用内代理未启用身份验证"
            }
        }
    }
}

internal object AppProxy {
    private val cleanup = CoroutineScope(Dispatchers.IO)
    private val pools = java.util.WeakHashMap<okhttp3.ConnectionPool, String>()
    private val system = ProxySelector.getDefault()

    @Volatile
    var endpoint: AppProxyEndpoint? = null
        set(value) {
            field = value
            val ids = enabledSources
            if (ids.isNotEmpty()) cleanup.launch { evict(ids) }
        }

    @Volatile
    var enabledSources: Set<String> = emptySet()
        set(value) {
            val changed = (field - value) + (value - field)
            field = value
            if (changed.isNotEmpty()) evict(changed)
        }

    private fun evict(ids: Set<String>) {
        val stale = synchronized(pools) { pools.filterValues { it in ids }.keys }
        stale.forEach { it.evictAll() }
    }

    fun configure(builder: OkHttpClient.Builder) = configure(builder, "")

    fun configure(builder: OkHttpClient.Builder, id: String): OkHttpClient.Builder {
        val pool = okhttp3.ConnectionPool()
        synchronized(pools) { pools[pool] = id }
        return builder.connectionPool(pool).proxySelector(object : ProxySelector() {
            override fun select(uri: URI): List<Proxy> {
                val active = endpoint
                if (active != null && id in enabledSources) {
                    return listOf(Proxy(Proxy.Type.HTTP, active.address))
                }
                return system?.select(uri).orEmpty().ifEmpty { listOf(Proxy.NO_PROXY) }
            }

            override fun connectFailed(uri: URI, address: SocketAddress, error: IOException) {
                if (address != endpoint?.address) system?.connectFailed(uri, address, error)
            }
        })
        .proxyAuthenticator { route, response ->
            val current = endpoint?.takeIf { id in enabledSources && it.address == route?.proxy?.address() }
            if (current == null || response.request.header("Proxy-Authorization") != null) {
                null
            } else {
                response.request.newBuilder()
                    .header("Proxy-Authorization", Credentials.basic("bangzhu", current.password))
                    .build()
            }
        }
    }
}

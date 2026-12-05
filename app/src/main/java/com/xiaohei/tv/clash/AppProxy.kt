package com.xiaohei.tv.clash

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

internal object AppProxy : ProxySelector() {
    @Volatile
    var endpoint: AppProxyEndpoint? = null

    private val system = getDefault()

    override fun select(uri: URI): List<Proxy> = endpoint?.let {
        listOf(Proxy(Proxy.Type.HTTP, it.address))
    } ?: system?.select(uri).orEmpty().ifEmpty { listOf(Proxy.NO_PROXY) }

    override fun connectFailed(uri: URI, address: SocketAddress, error: IOException) {
        if (address != endpoint?.address) system?.connectFailed(uri, address, error)
    }

    fun configure(builder: OkHttpClient.Builder): OkHttpClient.Builder = builder
        .proxySelector(this)
        .proxyAuthenticator { route, response ->
            val current = endpoint?.takeIf { it.address == route?.proxy?.address() }
            if (current == null || response.request.header("Proxy-Authorization") != null) {
                null
            } else {
                response.request.newBuilder()
                    .header("Proxy-Authorization", Credentials.basic("bangzhu", current.password))
                    .build()
            }
        }
}

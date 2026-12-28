package com.xiaohei.tv.clash

import com.xiaohei.tv.data.AppSettings
import okhttp3.OkHttpClient
import org.junit.Assert.*
import org.junit.Test
import java.net.URI

class SourceProxyTest {
    @Test fun onlySelectedSourceUsesConnectedApplicationProxy() {
        assertTrue(AppSettings().vpnProviderIds.isEmpty())
        val uri = URI("https://example.org/video")
        fun client(id: String) = AppProxy.configure(OkHttpClient.Builder(), id).build().proxySelector
        val a = client("youknow")
        val b = client("diediao")
        val normal = a.select(uri)
        val endpoint = AppProxyEndpoint(17781, "test")
        try {
            AppProxy.endpoint = endpoint
            assertEquals(normal, a.select(uri))
            AppProxy.enabledSources = setOf("youknow")
            assertEquals(endpoint.address, a.select(uri).single().address())
            assertEquals(normal, b.select(uri))
            AppProxy.enabledSources = setOf("diediao")
            assertEquals(normal, a.select(uri))
            assertEquals(endpoint.address, b.select(uri).single().address())
            AppProxy.endpoint = null
            assertEquals(normal, b.select(uri))
        } finally {
            AppProxy.endpoint = null
            AppProxy.enabledSources = emptySet()
        }
    }
}

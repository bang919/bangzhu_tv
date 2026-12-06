package com.xiaohei.tv.clash

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.snakeyaml.engine.v2.api.Load
import org.snakeyaml.engine.v2.api.LoadSettings

class GlobalVpnProfileTest {
    @Test
    fun overridesSubscriptionRoutingAndReplacesCustomGlobalGroup() {
        val profile = parse("""
            mode: direct
            allow-lan: true
            mixed-port: 7890
            tun: {enable: true}
            proxies:
              - {name: 香港, type: socks5, server: proxy.example, port: 1080, dialer-proxy: Relay}
            proxy-groups:
              - {name: GLOBAL, type: select, proxies: [DIRECT]}
              - {name: Relay, type: select, proxies: [DIRECT]}
            rule-providers:
              foreign: {type: http, url: https://example.org/rules}
            rules: [MATCH,DIRECT]
            dns:
              enable: true
              nameserver: [223.5.5.5]
              nameserver-policy: {rule-set:foreign: '8.8.8.8'}
              respect-rules: true
        """)

        assertEquals("global", profile["mode"])
        assertEquals(false, profile["allow-lan"])
        assertEquals(0, profile["mixed-port"])
        assertEquals(mapOf("enable" to false), profile["tun"])
        assertEquals(emptyList<String>(), profile["rules"])
        assertFalse(profile.containsKey("rule-providers"))
        val proxy = (profile["proxies"] as List<*>).single() as Map<*, *>
        assertEquals("香港", proxy["name"])
        assertEquals("Relay", proxy["dialer-proxy"])
        val groups = (profile["proxy-groups"] as List<*>).filterIsInstance<Map<*, *>>()
        assertEquals(listOf("Relay", "GLOBAL"), groups.map { it["name"] })
        assertEquals(true, groups.last()["include-all"])
        val dns = profile["dns"] as Map<*, *>
        assertEquals(listOf("223.5.5.5"), dns["nameserver"])
        assertFalse(dns.containsKey("nameserver-policy"))
    }

    @Test
    fun supportsSubscriptionsWithOnlyProxyProviders() {
        val profile = parse("""
            proxy-providers:
              subscribed:
                type: inline
                payload:
                  - {name: HK, type: socks5, server: proxy.example, port: 1080}
        """)
        assertTrue((profile["proxy-providers"] as Map<*, *>).containsKey("subscribed"))
        val global = (profile["proxy-groups"] as List<*>).single() as Map<*, *>
        assertEquals("GLOBAL", global["name"])
        assertEquals(true, global["include-all"])
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsSubscriptionWithoutNodes() {
        globalVpnProfile("mode: direct")
    }

    private fun parse(subscription: String): Map<*, *> =
        Load(LoadSettings.builder().build()).loadFromString(globalVpnProfile(subscription.trimIndent())) as Map<*, *>
}

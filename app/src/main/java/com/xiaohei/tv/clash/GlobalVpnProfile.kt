package com.xiaohei.tv.clash

import org.snakeyaml.engine.v2.api.Dump
import org.snakeyaml.engine.v2.api.DumpSettings
import org.snakeyaml.engine.v2.api.Load
import org.snakeyaml.engine.v2.api.LoadSettings
import org.snakeyaml.engine.v2.common.FlowStyle
import org.snakeyaml.engine.v2.schema.CoreSchema

internal const val GLOBAL_PROXY = "GLOBAL"

internal fun globalVpnProfile(subscription: String, endpoint: AppProxyEndpoint? = null): String {
    val schema = CoreSchema()
    val raw = try {
        Load(LoadSettings.builder().setSchema(schema).build()).loadFromString(subscription) as? Map<*, *>
    } catch (_: RuntimeException) {
        null
    }
    require(raw != null) { "订阅内容不是有效的 Clash 配置" }
    require(
        (raw["proxies"] as? List<*>)?.isNotEmpty() == true ||
            (raw["proxy-providers"] as? Map<*, *>)?.isNotEmpty() == true
    ) { "订阅中没有可用节点" }

    val config = raw.toMutableMap()
    val groups = (raw["proxy-groups"] as? List<*>).orEmpty()
    // Retain groups referenced by node dialer-proxy settings.
    config["proxy-groups"] = groups.filterNot { (it as? Map<*, *>)?.get("name") == GLOBAL_PROXY } +
        mapOf("name" to GLOBAL_PROXY, "type" to "select", "include-all" to true)
    config["mode"] = "global"
    config["rules"] = emptyList<String>()
    config.remove("sub-rules")
    config.remove("rule-providers")
    (raw["dns"] as? Map<*, *>)?.let { dns ->
        config["dns"] = dns.toMutableMap().apply {
            // Destination DNS follows this profile's upstream resolvers without subscription routing rules.
            remove("nameserver-policy")
            remove("proxy-server-nameserver-policy")
            remove("fallback")
            remove("fallback-filter")
            put("respect-rules", false)
        }
    }
    config["tun"] = mapOf("enable" to false)
    config["allow-lan"] = false
    listOf("port", "socks-port", "mixed-port", "redir-port", "tproxy-port").forEach { config[it] = 0 }
    listOf("listeners", "tunnels", "external-controller", "external-controller-tls",
        "external-controller-unix", "external-controller-pipe", "external-doh-server").forEach(config::remove)
    if (endpoint != null) {
        config["listeners"] = listOf(mapOf(
            "name" to "bangzhu",
            "type" to "http",
            "listen" to "127.0.0.1",
            "port" to endpoint.port,
            "users" to listOf(mapOf("username" to "bangzhu", "password" to endpoint.password)),
        ))
    }
    val settings = DumpSettings.builder().setSchema(schema).setDefaultFlowStyle(FlowStyle.BLOCK).build()
    return Dump(settings).dumpToString(config)
}

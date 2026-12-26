package app.nova.downloader.net

import android.content.Context
import android.os.Build
import androidx.webkit.ProxyConfig
import androidx.webkit.ProxyController
import androidx.webkit.WebViewFeature
import okhttp3.Dns
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.dnsoverhttps.DnsOverHttps
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.PasswordAuthentication
import java.net.Proxy
import java.util.concurrent.Executor

/** How Nova reaches the network: directly, or through a proxy the user configured. */
enum class ProxyMode { OFF, HTTP, SOCKS5 }

/** DNS used by Nova's own HTTP stack (downloads + extraction). The WebView keeps the system resolver. */
enum class DohProvider(val label: String, val url: String?) {
    SYSTEM("System", null),
    CLOUDFLARE("Cloudflare", "https://cloudflare-dns.com/dns-query"),
    GOOGLE("Google", "https://dns.google/dns-query"),
    QUAD9("Quad9", "https://dns.quad9.net/dns-query"),
    ADGUARD("AdGuard", "https://dns.adguard-dns.com/dns-query"),
}

data class ProxySettings(
    val mode: ProxyMode = ProxyMode.OFF,
    val host: String = "",
    val port: Int = 0,
    val user: String = "",
    val password: String = "",
    val doh: DohProvider = DohProvider.SYSTEM,
    val proxyDownloads: Boolean = true,
    val proxyBrowser: Boolean = true,
) {
    val valid: Boolean get() = mode != ProxyMode.OFF && host.isNotBlank() && port in 1..65535
    val needsAuth: Boolean get() = valid && user.isNotBlank()
}

/**
 * Builds the networking pieces for the current privacy settings.
 *
 * Nova routes through an ordinary proxy the user supplies (HTTP or SOCKS5): OkHttp (downloads,
 * extraction, probes) via [java.net.Proxy], and the WebView via androidx.webkit's ProxyController,
 * which Chromium applies to every page request. No VpnService and no system-wide change.
 */
object Routing {

    /** Pure function, unit tested: the Chromium proxy rule for these settings, or null for "direct". */
    fun proxyRule(s: ProxySettings): String? {
        if (!s.valid) return null
        return when (s.mode) {
            ProxyMode.OFF -> null
            ProxyMode.HTTP -> "http://${s.host}:${s.port}"
            ProxyMode.SOCKS5 -> "socks5://${s.host}:${s.port}"
        }
    }

    fun javaProxy(s: ProxySettings): Proxy? {
        if (!s.valid) return null
        val type = if (s.mode == ProxyMode.SOCKS5) Proxy.Type.SOCKS else Proxy.Type.HTTP
        return runCatching { Proxy(type, InetSocketAddress.createUnresolved(s.host, s.port)) }.getOrNull()
    }

    /** DNS-over-HTTPS resolver for OkHttp, or the system resolver. */
    fun dns(s: ProxySettings, bootstrap: OkHttpClient): Dns {
        val url = s.doh.url ?: return Dns.SYSTEM
        return runCatching {
            DnsOverHttps.Builder().client(bootstrap).url(url.toHttpUrl()).includeIPv6(true).post(false).build()
        }.getOrDefault(Dns.SYSTEM)
    }

    /** Applies proxy + DoH to an OkHttp builder. Authentication is sent pre-emptively for HTTP proxies. */
    fun apply(builder: OkHttpClient.Builder, s: ProxySettings, bootstrap: OkHttpClient): OkHttpClient.Builder {
        builder.dns(dns(s, bootstrap))
        if (!s.valid || !s.proxyDownloads) return builder.proxy(null)
        builder.proxy(javaProxy(s))
        if (s.mode == ProxyMode.HTTP && s.needsAuth) {
            val credential = okhttp3.Credentials.basic(s.user, s.password)
            builder.proxyAuthenticator { _, response ->
                if (response.request.header("Proxy-Authorization") != null) null
                else response.request.newBuilder().header("Proxy-Authorization", credential).build()
            }
        }
        if (s.mode == ProxyMode.SOCKS5 && s.needsAuth) {
            // SOCKS5 user/password goes through the JDK authenticator.
            java.net.Authenticator.setDefault(object : java.net.Authenticator() {
                override fun getPasswordAuthentication(): PasswordAuthentication? =
                    if (requestingHost.equals(s.host, true)) PasswordAuthentication(s.user, s.password.toCharArray()) else null
            })
        }
        return builder
    }

    /** True when this device's WebView can be proxied at all. */
    fun webViewProxySupported(): Boolean =
        runCatching { WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE) }.getOrDefault(false)

    /**
     * Points the WebView at the proxy (or back to direct). Returns true when the override was applied.
     * Chromium cannot prompt for proxy credentials, so an authenticated proxy only covers downloads.
     */
    fun applyWebView(ctx: Context, s: ProxySettings, executor: Executor): Boolean {
        if (!webViewProxySupported()) return false
        val controller = runCatching { ProxyController.getInstance() }.getOrNull() ?: return false
        val rule = proxyRule(s).takeIf { s.proxyBrowser }
        return runCatching {
            if (rule == null) {
                controller.clearProxyOverride(executor) {}
            } else {
                val cfg = ProxyConfig.Builder()
                    .addProxyRule(rule)
                    .addDirect()                      // fall back to direct if the proxy refuses
                    .bypassSimpleHostnames()
                    .build()
                controller.setProxyOverride(cfg, executor) {}
            }
            true
        }.getOrDefault(false)
    }

    /** Host of a local resolver check; kept pure for tests. */
    fun describe(s: ProxySettings): String = when {
        !s.valid -> "direct"
        s.mode == ProxyMode.SOCKS5 -> "socks5 ${s.host}:${s.port}"
        else -> "http ${s.host}:${s.port}"
    }

    /**
     * A ProxySelector that re-reads the user's settings for every connection, so switching the
     * privacy toggle takes effect immediately without rebuilding the HTTP client.
     */
    fun dynamicProxySelector(settings: () -> ProxySettings): java.net.ProxySelector = object : java.net.ProxySelector() {
        override fun select(uri: java.net.URI?): MutableList<Proxy> {
            val s = settings()
            val p = if (s.proxyDownloads) javaProxy(s) else null
            return mutableListOf(p ?: Proxy.NO_PROXY)
        }
        override fun connectFailed(uri: java.net.URI?, sa: java.net.SocketAddress?, ioe: java.io.IOException?) = Unit
    }

    /** DNS that follows the current DoH choice; falls back to the system resolver on any failure. */
    fun dynamicDns(settings: () -> ProxySettings, bootstrap: () -> OkHttpClient): Dns = object : Dns {
        private var cachedUrl: String? = null
        private var delegate: Dns = Dns.SYSTEM
        override fun lookup(hostname: String): List<InetAddress> {
            val want = settings().doh.url
            if (want != cachedUrl) {
                cachedUrl = want
                delegate = if (want == null) Dns.SYSTEM else dns(settings(), bootstrap())
            }
            return runCatching { delegate.lookup(hostname) }.getOrElse { Dns.SYSTEM.lookup(hostname) }
        }
    }

    @Suppress("unused")
    fun localhost(): InetAddress = InetAddress.getByName("127.0.0.1")

    val supportsWebViewProxy: Boolean get() = Build.VERSION.SDK_INT >= 21 && webViewProxySupported()
}

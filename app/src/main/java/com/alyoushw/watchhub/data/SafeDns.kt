package com.alyoushw.watchhub.data

import okhttp3.Dns
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.dnsoverhttps.DnsOverHttps
import java.net.InetAddress
import java.util.concurrent.TimeUnit

/**
 * Some internet providers hide film sites by answering their name with a wrong address. For those
 * sites only, the address is asked over an encrypted line (Cloudflare, then Google) instead; if
 * that fails, the phone's normal lookup is used as before. Every other site is looked up as usual.
 */
object SafeDns : Dns {
    /** Sites (and their sub-domains) looked up over the encrypted line. */
    private val hidden = listOf("egybest.co.in", "egybestvid.com")

    private val bootstrap = OkHttpClient.Builder().connectTimeout(6, TimeUnit.SECONDS).readTimeout(6, TimeUnit.SECONDS).build()

    private val resolvers: List<Dns> by lazy {
        listOf(
            "https://cloudflare-dns.com/dns-query" to listOf("1.1.1.1", "1.0.0.1"),
            "https://dns.google/dns-query" to listOf("8.8.8.8", "8.8.4.4"),
        ).mapNotNull { (url, ips) ->
            try {
                DnsOverHttps.Builder().client(bootstrap).url(url.toHttpUrl())
                    .bootstrapDnsHosts(ips.map { InetAddress.getByName(it) }).includeIPv6(false).build()
            } catch (_: Exception) { null }
        }
    }

    private fun isHidden(host: String) = hidden.any { host == it || host.endsWith(".$it") }

    /** Whether [host] is one of the sites looked up over the encrypted line. */
    fun handles(host: String) = isHidden(host.lowercase())

    override fun lookup(hostname: String): List<InetAddress> {
        if (isHidden(hostname.lowercase())) {
            for (r in resolvers) {
                try { r.lookup(hostname).takeIf { it.isNotEmpty() }?.let { return it } } catch (_: Exception) {}
            }
        }
        return Dns.SYSTEM.lookup(hostname)
    }
}

package com.ipvio.stream

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import javax.net.ssl.SSLPeerUnverifiedException

/**
 * Some providers deliver a certificate that does not belong to their address (wrong or expired domain, shared default
 * certificate: "Hostname x not verified, certificate is for y"). Playlist, live TV and movies then fail although the
 * server itself works. Do not silently send credentials over HTTP when HTTPS verification fails.
 * Explicit HTTP provider URLs remain supported.
 * Core logic without Android, testable.
 */
object TlsFallback {
    private val broken: MutableSet<String> = ConcurrentHashMap.newKeySet()

    /** Host name is in [url] (null = unparsable). */
    private fun hostOf(url: String): String? = url.toHttpUrlOrNull()?.host?.lowercase()

    /** Is the error (or one of its causes) "certificate does not match the host name"? */
    fun isHostMismatch(e: Throwable?): Boolean {
        var t = e
        var depth = 0
        while (t != null && depth < 8) {
            if (t is SSLPeerUnverifiedException) return true
            t = t.cause
            depth++
        }
        return false
    }

    fun markBroken(host: String) { broken.add(host.lowercase()) }
    fun isBroken(host: String): Boolean = broken.contains(host.lowercase())
    fun isBrokenUrl(url: String): Boolean = hostOf(url)?.let { broken.contains(it) } ?: false

    /** https address -> same address over http (default port 443 becomes 80, a special port stays). null = not applicable. */
    fun downgradeUrl(url: String): String? {
        val u = url.toHttpUrlOrNull() ?: return null
        if (!u.isHttps) return null
        val port = if (u.port == 443) 80 else u.port
        return u.newBuilder().scheme("http").port(port).build().toString()
    }

    /** HTTPS provider connections fail closed. A user may explicitly enter an HTTP provider URL if needed. */
    fun interceptor(): Interceptor = Interceptor { chain ->
        try { chain.proceed(chain.request()) }
        catch (e: IOException) {
            if (isHostMismatch(e)) Diag.report("Provider certificate does not match; HTTPS connection refused")
            throw e
        }
    }
}

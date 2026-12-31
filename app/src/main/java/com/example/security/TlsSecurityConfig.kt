package com.example.security

import okhttp3.OkHttpClient
import java.security.KeyStore
import java.security.MessageDigest
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

/**
 * Builds OkHttp clients with strict system CA certificate verification by default.
 * Optional per-device SHA-256 certificate pinning is supported for local cameras with
 * self-signed HTTPS certificates explicitly pinned by the user.
 */
object TlsSecurityConfig {

    fun buildStandardClient(
        timeoutMs: Long = 6_000L,
        targetUrl: String? = null
    ): OkHttpClient {
        val builder = OkHttpClient.Builder()
            .connectTimeout(timeoutMs, TimeUnit.MILLISECONDS)
            .readTimeout(timeoutMs, TimeUnit.MILLISECONDS)
            .writeTimeout(timeoutMs, TimeUnit.MILLISECONDS)
            .retryOnConnectionFailure(false)
        com.example.network.LocalNetworkHelper.createSocketFactoryForUrl(targetUrl)?.let { sf ->
            builder.socketFactory(sf)
        }
        return builder.build()
    }

    fun buildPinnedOrStandardClient(
        pinnedSha256Hex: String?,
        timeoutMs: Long = 6_000L,
        targetUrl: String? = null
    ): OkHttpClient {
        val cleanPin = pinnedSha256Hex?.replace(":", "")?.trim()?.uppercase()
        if (cleanPin.isNullOrEmpty()) return buildStandardClient(timeoutMs, targetUrl)

        val defaultTmf = TrustManagerFactory.getInstance(
            TrustManagerFactory.getDefaultAlgorithm()
        ).apply { init(null as KeyStore?) }
        val systemTrustManager = defaultTmf.trustManagers
            .filterIsInstance<X509TrustManager>()
            .firstOrNull()

        val pinningManager = object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {
                systemTrustManager?.checkClientTrusted(chain, authType)
            }

            override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {
                if (chain.isNullOrEmpty()) {
                    throw CertificateException("Empty server certificate chain")
                }
                val leafHex = sha256Hex(chain[0].encoded)
                if (leafHex.equals(cleanPin, ignoreCase = true)) {
                    return
                }
                // Fallback to strict system CA chain if pin does not match self-signed leaf
                systemTrustManager?.checkServerTrusted(chain, authType)
                    ?: throw CertificateException("Certificate fingerprint mismatch")
            }

            override fun getAcceptedIssuers(): Array<X509Certificate> {
                return systemTrustManager?.acceptedIssuers ?: emptyArray()
            }
        }

        val sslContext = SSLContext.getInstance("TLS").apply {
            init(null, arrayOf(pinningManager), null)
        }

        val builder = OkHttpClient.Builder()
            .sslSocketFactory(sslContext.socketFactory, pinningManager)
            .connectTimeout(timeoutMs, TimeUnit.MILLISECONDS)
            .readTimeout(timeoutMs, TimeUnit.MILLISECONDS)
            .writeTimeout(timeoutMs, TimeUnit.MILLISECONDS)
            .retryOnConnectionFailure(false)
        com.example.network.LocalNetworkHelper.createSocketFactoryForUrl(targetUrl)?.let { sf ->
            builder.socketFactory(sf)
        }
        return builder.build()
    }

    fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString("") { "%02X".format(it) }
    }
}

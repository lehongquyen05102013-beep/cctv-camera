package com.example.device

import android.util.Base64
import com.example.security.TlsSecurityConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import okhttp3.RequestBody
import java.security.MessageDigest
import java.security.SecureRandom

data class VendorHttpResponse(
    val code: Int,
    val body: String,
    val serverBanner: String = "",
    val requiresAuth: Boolean = false
) {
    val isSuccess: Boolean get() = code in 200..299
}

/**
 * Shared RFC 7616 HTTP Digest (MD5 / SHA-256) + Basic helper used by independent vendor adapters
 * (ISAPI, Dahua CGI, SUNAPI, Panasonic CGI, Reolink CGI).
 */
object VendorHttpClient {

    suspend fun get(
        url: String,
        username: String,
        password: String,
        certPinSha256: String? = null,
        timeoutMs: Long = 3500L
    ): Result<VendorHttpResponse> = execute("GET", url, null, username, password, certPinSha256, timeoutMs)

    suspend fun request(
        method: String,
        url: String,
        body: RequestBody?,
        username: String,
        password: String,
        certPinSha256: String? = null,
        timeoutMs: Long = 3500L
    ): Result<VendorHttpResponse> = execute(method, url, body, username, password, certPinSha256, timeoutMs)

    private suspend fun execute(
        method: String,
        url: String,
        body: RequestBody?,
        username: String,
        password: String,
        certPinSha256: String?,
        timeoutMs: Long
    ): Result<VendorHttpResponse> = withContext(Dispatchers.IO) {
        runCatching {
            val host = com.example.network.LocalNetworkHelper.extractHost(url).orEmpty()
            if (com.example.network.LocalNetworkHelper.isLocalHost(host) && !com.example.network.LocalNetworkHelper.hasPermission()) {
                throw SecurityException(com.example.network.LocalNetworkHelper.friendlyErrorMessage(error = null, host = host))
            }
            val client = TlsSecurityConfig.buildPinnedOrStandardClient(certPinSha256, timeoutMs, targetUrl = url)
            val req1 = Request.Builder().url(url).method(method, body).build()
            client.newCall(req1).execute().use { r1 ->
                val banner = r1.header("Server").orEmpty()
                if (r1.code != 401 || username.isBlank()) {
                    return@runCatching VendorHttpResponse(
                        code = r1.code,
                        body = r1.body?.string().orEmpty(),
                        serverBanner = banner,
                        requiresAuth = r1.code == 401
                    )
                }
                val wwwAuth = r1.headers("WWW-Authenticate")
                val digestHeader = wwwAuth.firstOrNull { it.startsWith("Digest", true) }
                val authValue = if (digestHeader != null) {
                    buildDigestHeader(method, url, username, password, digestHeader)
                } else {
                    val raw = "$username:$password".toByteArray(Charsets.UTF_8)
                    "Basic " + Base64.encodeToString(raw, Base64.NO_WRAP)
                }
                val req2 = Request.Builder()
                    .url(url)
                    .method(method, body)
                    .header("Authorization", authValue)
                    .build()
                client.newCall(req2).execute().use { r2 ->
                    VendorHttpResponse(
                        code = r2.code,
                        body = r2.body?.string().orEmpty(),
                        serverBanner = r2.header("Server").orEmpty().ifBlank { banner },
                        requiresAuth = r2.code == 401
                    )
                }
            }
        }
    }

    private fun buildDigestHeader(
        method: String,
        fullUrl: String,
        username: String,
        password: String,
        challenge: String
    ): String {
        val realm = extractParam(challenge, "realm")
        val nonce = extractParam(challenge, "nonce")
        val opaque = extractParam(challenge, "opaque")
        val qopRaw = extractParam(challenge, "qop")
        val algoRaw = extractParam(challenge, "algorithm").ifBlank { "MD5" }
        val isSha256 = algoRaw.startsWith("SHA-256", ignoreCase = true)
        val digestAlgo = if (isSha256) "SHA-256" else "MD5"

        val pathAndQuery = runCatching {
            val u = java.net.URI(fullUrl)
            val p = u.rawPath?.takeIf { it.isNotBlank() } ?: "/"
            val q = u.rawQuery?.let { "?$it" }.orEmpty()
            "$p$q"
        }.getOrDefault("/")

        val ha1Base = hash(digestAlgo, "$username:$realm:$password")
        val cnonceBytes = ByteArray(8).also { SecureRandom().nextBytes(it) }
        val cnonce = cnonceBytes.joinToString("") { "%02x".format(it) }
        val nc = "00000001"
        val ha1 = if (algoRaw.endsWith("-sess", ignoreCase = true)) {
            hash(digestAlgo, "$ha1Base:$nonce:$cnonce")
        } else {
            ha1Base
        }
        val ha2 = hash(digestAlgo, "$method:$pathAndQuery")
        val useAuthQop = qopRaw.split(",").map { it.trim().lowercase() }.contains("auth")
        val response = if (useAuthQop) {
            hash(digestAlgo, "$ha1:$nonce:$nc:$cnonce:auth:$ha2")
        } else {
            hash(digestAlgo, "$ha1:$nonce:$ha2")
        }
        return buildString {
            append("Digest username=\"$username\", realm=\"$realm\", nonce=\"$nonce\", uri=\"$pathAndQuery\", ")
            append("algorithm=$algoRaw, response=\"$response\"")
            if (useAuthQop) {
                append(", qop=auth, nc=$nc, cnonce=\"$cnonce\"")
            }
            if (opaque.isNotBlank()) {
                append(", opaque=\"$opaque\"")
            }
        }
    }

    internal fun extractParam(header: String, name: String): String {
        val quoted = Regex("""\b$name\s*=\s*"([^"]*)"""", RegexOption.IGNORE_CASE).find(header)
        if (quoted != null) return quoted.groupValues[1]
        val bare = Regex("""\b$name\s*=\s*([^,\s]+)""", RegexOption.IGNORE_CASE).find(header)
        return bare?.groupValues?.getOrNull(1).orEmpty()
    }

    private fun hash(algorithm: String, input: String): String {
        val md = MessageDigest.getInstance(algorithm)
        return md.digest(input.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
    }
}

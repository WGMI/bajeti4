package com.example.bajeti

import android.util.Base64
import android.util.Log
import android.webkit.CookieManager
import android.webkit.WebView
import com.clerk.api.Clerk
import com.clerk.api.network.serialization.onFailure
import com.clerk.api.network.serialization.onSuccess
import com.clerk.api.session.fetchToken
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.security.MessageDigest
import kotlin.math.min

/**
 * Best-effort sync of native Clerk session into the WebView by setting the same cookies
 * clerk-js uses on your app origin: [__session], [__client_uat], and (dev) [__clerk_db_jwt],
 * including publishable-key-suffixed names per [@clerk/shared getCookieSuffix].
 *
 * Clerk does not officially document hybrid WebView handoff; this follows community workarounds
 * aligned with clerk-js cookie layout.
 */
object ClerkWebViewBridge {
    private const val TAG = "ClerkWebViewBridge"

    /**
     * Mirrors [packages/shared/src/keys.ts](https://github.com/clerk/javascript/blob/main/packages/shared/src/keys.ts) `getCookieSuffix`.
     */
    fun cookieSuffixForPublishableKey(publishableKey: String): String? {
        if (publishableKey.isBlank()) return null
        val digest = MessageDigest.getInstance("SHA-1").digest(publishableKey.toByteArray(Charsets.UTF_8))
        val b64 = Base64.encodeToString(digest, Base64.NO_WRAP)
            .replace('+', '-')
            .replace('/', '_')
        return b64.substring(0, min(8, b64.length))
    }

    private fun String?.publishableKeyForCookies(): String {
        val embedded = this?.trim()?.takeIf { it.isNotEmpty() }
        val fromClerk = Clerk.publishableKey?.trim()?.takeIf { it.isNotEmpty() }
        return embedded ?: fromClerk.orEmpty()
    }

    private fun computeClientUatSeconds(): Long {
        val now = System.currentTimeMillis() / 1000
        val raw = runCatching { Clerk.client.updatedAt }.getOrNull()?.takeIf { it > 0 }
            ?: Clerk.activeUser?.updatedAt?.takeIf { it > 0 }
            ?: Clerk.activeUser?.lastSignInAt
            ?: Clerk.activeUser?.createdAt
            ?: return now
        val seconds = if (raw > 10_000_000_000L) raw / 1000 else raw
        return seconds.coerceIn(0L, now)
    }

    private suspend fun fetchSessionJwt(): String? {
        val session = Clerk.session ?: return null
        var jwt: String? = null
        session.fetchToken()
            .onSuccess { jwt = it.jwt }
            .onFailure { Log.w(TAG, "fetchToken failed for WebView bridge") }
        return jwt?.takeIf { it.isNotBlank() }
    }

    private fun setPair(cm: CookieManager, originUrl: String, baseName: String?, value: String) {
        if (baseName.isNullOrEmpty()) return
        val attrs = "Path=/; Secure; SameSite=Lax"
        cm.setCookie(originUrl, "$baseName=$value; $attrs")
    }

    private fun applySessionCookies(
        originUrl: String,
        jwt: String,
        clientUatSeconds: Long,
        publishableKey: String
    ) {
        val cm = CookieManager.getInstance()
        val uat = clientUatSeconds.toString()
        val key = publishableKey.publishableKeyForCookies()
        val suffix = key.takeIf { it.isNotEmpty() }?.let { cookieSuffixForPublishableKey(it) }
        val isDevKey = key.startsWith("pk_test_") || key.startsWith("test_")

        fun applyForBase(base: String) {
            setPair(cm, originUrl, base, jwt)
        }

        applyForBase("__session")
        setPair(cm, originUrl, "__client_uat", uat)

        if (suffix != null) {
            applyForBase("__session_$suffix")
            setPair(cm, originUrl, "__client_uat_$suffix", uat)
        }

        if (isDevKey) {
            applyForBase("__clerk_db_jwt")
            if (suffix != null) applyForBase("__clerk_db_jwt_$suffix")
        }
    }

    suspend fun prepareAndLoadWebApp(
        webView: WebView,
        baseUrl: String,
        publishableKey: String = BuildConfig.CLERK_PUBLISHABLE_KEY
    ) {
        withContext(Dispatchers.Main) {
            CookieManager.getInstance().apply {
                setAcceptCookie(true)
                setAcceptThirdPartyCookies(webView, true)
            }
        }

        val jwt = withContext(Dispatchers.IO) { fetchSessionJwt() }
        if (jwt == null) {
            Log.w(TAG, "No JWT; opening WebView without session cookies")
            withContext(Dispatchers.Main) {
                webView.loadUrl(baseUrl)
            }
            return
        }

        val clientUat = computeClientUatSeconds()
        withContext(Dispatchers.Main) {
            applySessionCookies(baseUrl, jwt, clientUat, publishableKey)
            CookieManager.getInstance().flush()
            webView.loadUrl(baseUrl)
        }
    }

    fun clearSessionCookies(
        originUrl: String,
        publishableKey: String = BuildConfig.CLERK_PUBLISHABLE_KEY
    ) {
        try {
            val cm = CookieManager.getInstance()
            val key = publishableKey.publishableKeyForCookies()
            val suffix = key.takeIf { it.isNotEmpty() }?.let { cookieSuffixForPublishableKey(it) }
            val isDevKey = key.startsWith("pk_test_") || key.startsWith("test_")
            val names = buildSet {
                add("__session")
                add("__client_uat")
                if (isDevKey) add("__clerk_db_jwt")
                if (suffix != null) {
                    add("__session_$suffix")
                    add("__client_uat_$suffix")
                    if (isDevKey) add("__clerk_db_jwt_$suffix")
                }
            }
            val expire = "Path=/; Max-Age=0; Secure; SameSite=Lax"
            for (name in names) {
                cm.setCookie(originUrl, "$name=; $expire")
            }
            cm.flush()
        } catch (e: Exception) {
            Log.w(TAG, "clearSessionCookies failed", e)
        }
    }
}

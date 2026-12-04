package com.micov.wxxyshall.data.remote

import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl

class MemoryCookieJar : CookieJar {
    private val cookies = linkedMapOf<String, Cookie>()

    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        synchronized(this.cookies) {
            cookies.forEach {
                val key = "${it.name}|${it.domain}|${it.path}"
                if (it.expiresAt <= System.currentTimeMillis()) this.cookies.remove(key)
                else this.cookies[key] = it
                while (this.cookies.size > 256) this.cookies.remove(this.cookies.keys.first())
            }
        }
    }

    override fun loadForRequest(url: HttpUrl): List<Cookie> =
        synchronized(cookies) {
            val now = System.currentTimeMillis()
            cookies.entries.removeAll { it.value.expiresAt <= now }
            cookies.values.filter { cookie -> cookie.expiresAt > now && cookie.matches(url) }
        }
}

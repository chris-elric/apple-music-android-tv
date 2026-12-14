package com.megarohas.amtv.player

import org.json.JSONObject
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

/** Apple's catalogue, playlists and license service, with the page's own tokens. */
internal object AppleHttp {
    private fun open(url: String, devToken: String, userToken: String): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 8000
            readTimeout = 12000
            setRequestProperty("Authorization", "Bearer $devToken")
            setRequestProperty("Media-User-Token", userToken)
            setRequestProperty("X-Apple-Music-User-Token", userToken)
            setRequestProperty("Origin", "https://music.apple.com")
            setRequestProperty("Referer", "https://music.apple.com/")
        }

    private fun body(c: HttpURLConnection): String {
        val s: InputStream? = if (c.responseCode >= 400) c.errorStream else c.inputStream
        return s?.use { it.readBytes().toString(Charsets.UTF_8) } ?: ""
    }

    fun getText(url: String, devToken: String, userToken: String): String {
        val c = open(url, devToken, userToken)
        try {
            c.requestMethod = "GET"
            c.setRequestProperty("Music-User-Token", userToken)
            return body(c)
        } finally {
            c.disconnect()
        }
    }

    fun postJson(url: String, payload: JSONObject, devToken: String, userToken: String): JSONObject {
        val c = open(url, devToken, userToken)
        try {
            c.requestMethod = "POST"
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json")
            c.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
            return JSONObject(body(c))
        } finally {
            c.disconnect()
        }
    }
}

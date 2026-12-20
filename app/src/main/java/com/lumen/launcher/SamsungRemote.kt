package com.lumen.launcher

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.util.Log
import android.widget.Toast
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

/**
 * Sends one remote key (KEY_HOME by default) to a Samsung Tizen TV over its local
 * WebSocket API (wss://<ip>:8002). The TV asks once to allow "Lumen"; the token it then
 * hands out is kept in its own SharedPreferences ("samsung"), outside the exported settings.
 */
object SamsungRemote {
    private const val TAG = "LumenSamsung"
    private const val CLIENT_NAME = "Lumen"

    private val main = Handler(Looper.getMainLooper())
    @Volatile private var busy = false

    private val client: OkHttpClient by lazy {
        // The TV uses a self-signed certificate; accept it (local network only).
        val trustAll = object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) {}
            override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {}
            override fun getAcceptedIssuers(): Array<X509Certificate> = arrayOf()
        }
        val ssl = SSLContext.getInstance("TLS").apply { init(null, arrayOf<TrustManager>(trustAll), SecureRandom()) }
        OkHttpClient.Builder()
            .sslSocketFactory(ssl.socketFactory, trustAll)
            .hostnameVerifier { _, _ -> true }
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.MILLISECONDS)
            .build()
    }

    fun sendKey(context: Context, ip: String, key: String = "KEY_HOME") {
        val app = context.applicationContext
        fun toast(t: String) = main.post { Toast.makeText(app, t, Toast.LENGTH_LONG).show() }

        if (ip.isBlank()) {
            toast("Set your Samsung TV's address in Lumen settings → Home screen")
            return
        }
        if (busy) return
        busy = true

        val sp = app.getSharedPreferences("samsung", Context.MODE_PRIVATE)
        if (sp.getString("ip", null) != ip) sp.edit().clear().putString("ip", ip).apply()   // other TV → pair again
        val token = sp.getString("token", null)
        if (token == null) toast("Choose Allow on your Samsung TV to let Lumen switch inputs")

        val name = Base64.encodeToString(CLIENT_NAME.toByteArray(), Base64.NO_WRAP)
        val url = "wss://$ip:8002/api/v2/channels/samsung.remote.control?name=$name" +
            (token?.let { "&token=$it" } ?: "")

        var socket: WebSocket? = null
        var finished = false
        fun finish(error: String?) = main.post {
            if (finished) return@post
            finished = true
            busy = false
            socket?.close(1000, null)
            error?.let { Toast.makeText(app, it, Toast.LENGTH_LONG).show() }
        }
        main.postDelayed({ finish("Samsung TV didn't answer ($ip)") }, if (token == null) 40_000 else 8_000)

        socket = client.newWebSocket(Request.Builder().url(url).build(), object : WebSocketListener() {
            override fun onMessage(webSocket: WebSocket, text: String) {
                Log.i(TAG, "TV: $text")
                val msg = runCatching { JSONObject(text) }.getOrNull() ?: return
                when (msg.optString("event")) {
                    "ms.channel.connect" -> {
                        msg.optJSONObject("data")?.optString("token")?.takeIf { it.isNotEmpty() }?.let {
                            sp.edit().putString("token", it).apply()
                        }
                        webSocket.send(JSONObject()
                            .put("method", "ms.remote.control")
                            .put("params", JSONObject()
                                .put("Cmd", "Click")
                                .put("DataOfCmd", key)
                                .put("Option", "false")
                                .put("TypeOfRemote", "SendRemoteKey"))
                            .toString())
                        main.postDelayed({ finish(null) }, 500)
                    }
                    "ms.channel.unauthorized" -> {
                        sp.edit().remove("token").apply()
                        finish("The Samsung TV refused Lumen (allow it under Device Connection Manager)")
                    }
                    "ms.channel.timeOut" -> finish("No answer on the Samsung TV's prompt, try again")
                }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                Log.i(TAG, "failure", t)
                finish("Can't reach the Samsung TV at $ip (is it on?)")
            }
        })
    }
}

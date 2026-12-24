package com.humanapi.app

import android.content.Context
import org.json.JSONObject
import java.net.Inet4Address
import java.net.NetworkInterface
import java.util.Collections
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * حالة مشتركة: الخادم المحلي، المفتاح، التخزين، وجسر التشغيل مع الواجهة.
 */
object ApiManager {
    const val DEFAULT_PORT = 8080

    private var appContext: Context? = null
    private var store: FlowStore? = null
    private var server: ApiServer? = null
    private var port: Int = DEFAULT_PORT
    private var token: String = ""

    /**
     * تضبطه الـ MainActivity. يستقبل (التدفق، المدخلات، دالة النتيجة).
     */
    @Volatile
    var runner: ((flow: JSONObject, input: JSONObject, done: (JSONObject) -> Unit) -> Unit)? = null

    fun init(context: Context) {
        if (appContext != null) return
        val ctx = context.applicationContext
        appContext = ctx
        store = FlowStore(ctx)
        val prefs = ctx.getSharedPreferences("humanapi", Context.MODE_PRIVATE)
        port = prefs.getInt("port", DEFAULT_PORT)
        val saved = prefs.getString("token", null)
        if (saved != null && saved.isNotEmpty()) {
            token = saved
        } else {
            val t = UUID.randomUUID().toString().replace("-", "").substring(0, 24)
            prefs.edit().putString("token", t).apply()
            token = t
        }
    }

    fun store(): FlowStore = store!!

    fun apiKey(): String = token

    fun listenPort(): Int = port

    @Synchronized
    fun startServer(): Boolean {
        if (server != null) return true
        val st = store ?: return false
        var ok = false
        val latch = CountDownLatch(1)
        Thread({
            try {
                val s = ApiServer(port, token, st)
                s.start()
                server = s
                ok = true
            } catch (e: Exception) {
                server = null
            }
            latch.countDown()
        }, "humanapi-start").start()
        try {
            latch.await(3, TimeUnit.SECONDS)
        } catch (_: Exception) {
        }
        return ok
    }

    @Synchronized
    fun stopServer() {
        try {
            server?.stop()
        } catch (_: Exception) {
        }
        server = null
    }

    @Synchronized
    fun isRunning(): Boolean = server != null

    fun localIp(): String? {
        try {
            val ifs = NetworkInterface.getNetworkInterfaces() ?: return null
            for (nif in Collections.list(ifs)) {
                if (!nif.isUp || nif.isLoopback) continue
                for (addr in Collections.list(nif.inetAddresses)) {
                    if (addr is Inet4Address && !addr.isLoopbackAddress) return addr.hostAddress
                }
            }
        } catch (_: Exception) {
        }
        return null
    }

    fun baseUrl(): String {
        val ip = localIp() ?: "127.0.0.1"
        return "http://$ip:$port"
    }
}

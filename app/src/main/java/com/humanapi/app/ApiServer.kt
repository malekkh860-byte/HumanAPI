package com.humanapi.app

import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * خادم HTTP محلي صغير بلا مكتبات خارجية.
 * يعمل على المنفذ 8080 ويستدعي التدفقات داخل WebView التطبيق.
 */
class ApiServer(private val port: Int, private val token: String, private val store: FlowStore) {

    @Volatile
    private var running = false
    private var serverSocket: ServerSocket? = null

    fun start() {
        val s = ServerSocket()
        s.reuseAddress = true
        s.bind(InetSocketAddress("0.0.0.0", port))
        serverSocket = s
        running = true
        Thread({
            while (running) {
                try {
                    val client = s.accept()
                    Thread({ handle(client) }, "humanapi-client").start()
                } catch (e: Exception) {
                    if (!running) break
                }
            }
        }, "humanapi-server").start()
    }

    fun stop() {
        running = false
        try {
            serverSocket?.close()
        } catch (_: Exception) {
        }
    }

    private fun handle(client: Socket) {
        try {
            client.soTimeout = 30000
            val input = BufferedInputStream(client.getInputStream())
            val out = client.getOutputStream()
            val head = readHead(input)
            if (head == null) return
            val lines = head.split("\r\n")
            if (lines.isEmpty()) return
            val parts = lines[0].split(" ")
            if (parts.size < 2) return
            val method = parts[0].uppercase()
            val target = parts[1]
            val path = target.substringBefore("?")
            val query = if (target.contains("?")) target.substringAfter("?") else ""

            var contentLength = 0
            var headerKey = ""
            for (i in 1 until lines.size) {
                val line = lines[i]
                val idx = line.indexOf(':')
                if (idx <= 0) continue
                val name = line.substring(0, idx).trim()
                val value = line.substring(idx + 1).trim()
                if (name.equals("Content-Length", true)) contentLength = value.toIntOrNull() ?: 0
                if (name.equals("X-API-Key", true)) headerKey = value
            }
            val size = contentLength.coerceIn(0, 1_000_000)
            val bodyBytes = ByteArray(size)
            var got = 0
            while (got < size) {
                val n = input.read(bodyBytes, got, size - got)
                if (n < 0) break
                got += n
            }
            val body = String(bodyBytes, 0, got, Charsets.UTF_8)

            if (method == "OPTIONS") {
                respond(out, 204, "")
                return
            }

            val provided = queryParam(query, "key") ?: headerKey
            if (token.isNotEmpty() && provided != token) {
                respond(out, 401, errorJson("مفتاح API غير صحيح. أرسل الترويسة X-API-Key أو المعامل ?key="))
                return
            }

            if (method == "GET" && (path == "/" || path == "/health")) {
                val obj = JSONObject()
                obj.put("ok", true)
                obj.put("name", "HumanAPI")
                obj.put("flows", flowSummary())
                obj.put("endpoints", JSONArray()
                    .put("GET /flows")
                    .put("GET /flows/{id}")
                    .put("POST /flows/{id}/run  body: {\"input\":{...}}"))
                respond(out, 200, obj.toString())
                return
            }

            if (method == "GET" && path == "/flows") {
                respond(out, 200, JSONObject().put("ok", true).put("flows", flowSummary()).toString())
                return
            }

            if (method == "GET" && path.startsWith("/flows/")) {
                val id = path.removePrefix("/flows/").trim('/')
                val flow = store.get(id)
                if (flow == null) respond(out, 404, errorJson("التدفق غير موجود"))
                else respond(out, 200, JSONObject().put("ok", true).put("flow", flow).toString())
                return
            }

            if (method == "POST" && path.startsWith("/flows/") && path.endsWith("/run")) {
                val id = path.removePrefix("/flows/").removeSuffix("/run").trim('/')
                val flow = store.get(id)
                if (flow == null) {
                    respond(out, 404, errorJson("التدفق غير موجود"))
                    return
                }
                val reqInput = try {
                    if (body.trim().isEmpty()) JSONObject()
                    else (JSONObject(body).optJSONObject("input") ?: JSONObject())
                } catch (e: Exception) {
                    respond(out, 400, errorJson("صيغة JSON غير صحيحة"))
                    return
                }
                val runner = ApiManager.runner
                if (runner == null) {
                    respond(out, 503, errorJson("افتح تطبيق HumanAPI واتركه مفتوحاً في الواجهة"))
                    return
                }
                val latch = CountDownLatch(1)
                val holder = arrayOfNulls<JSONObject>(1)
                try {
                    runner(flow, reqInput) { result ->
                        holder[0] = result
                        latch.countDown()
                    }
                } catch (e: Exception) {
                    respond(out, 503, errorJson("تعذر بدء التشغيل"))
                    return
                }
                val finished = latch.await(120, TimeUnit.SECONDS)
                val res = holder[0]
                if (!finished || res == null) {
                    respond(out, 504, errorJson("انتهت المهلة قبل انتهاء التدفق"))
                } else if (res.optBoolean("ok")) {
                    val outObj = JSONObject()
                    outObj.put("ok", true)
                    outObj.put("output", res.optJSONObject("output") ?: JSONObject())
                    respond(out, 200, outObj.toString())
                } else {
                    respond(out, 422, errorJson(res.optString("error", "فشل تشغيل التدفق")))
                }
                return
            }

            respond(out, 404, errorJson("المسار غير معروف"))
        } catch (e: Exception) {
            // تجاهل الاتصال المقطوع
        } finally {
            try {
                client.close()
            } catch (_: Exception) {
            }
        }
    }

    private fun flowSummary(): JSONArray {
        val arr = JSONArray()
        val src = store.all()
        for (i in 0 until src.length()) {
            val f = src.optJSONObject(i) ?: continue
            val o = JSONObject()
            o.put("id", f.optString("id"))
            o.put("name", f.optString("name"))
            o.put("startUrl", f.optString("startUrl"))
            o.put("steps", f.optJSONArray("steps")?.length() ?: 0)
            arr.put(o)
        }
        return arr
    }

    private fun readHead(input: BufferedInputStream): String? {
        val buf = StringBuilder()
        var last4 = 0
        while (buf.length < 65536) {
            val b = input.read()
            if (b < 0) return if (buf.isEmpty()) null else buf.toString()
            buf.append(b.toChar())
            last4 = (last4 shl 8) or b
            if (last4 == 0x0D0A0D0A) return buf.toString().substring(0, buf.length - 4)
        }
        return buf.toString()
    }

    private fun respond(out: OutputStream, code: Int, json: String) {
        val bodyBytes = json.toByteArray(Charsets.UTF_8)
        val status = when (code) {
            200 -> "OK"
            204 -> "No Content"
            400 -> "Bad Request"
            401 -> "Unauthorized"
            404 -> "Not Found"
            422 -> "Unprocessable Entity"
            503 -> "Service Unavailable"
            504 -> "Gateway Timeout"
            else -> "OK"
        }
        val head = "HTTP/1.1 $code $status\r\n" +
            "Content-Type: application/json; charset=utf-8\r\n" +
            "Content-Length: ${bodyBytes.size}\r\n" +
            "Access-Control-Allow-Origin: *\r\n" +
            "Access-Control-Allow-Methods: GET, POST, OPTIONS\r\n" +
            "Access-Control-Allow-Headers: Content-Type, X-API-Key\r\n" +
            "Connection: close\r\n\r\n"
        out.write(head.toByteArray(Charsets.UTF_8))
        if (bodyBytes.isNotEmpty()) out.write(bodyBytes)
        out.flush()
    }

    private fun errorJson(msg: String): String {
        return JSONObject().put("ok", false).put("error", msg).toString()
    }

    private fun queryParam(query: String, name: String): String? {
        if (query.isEmpty()) return null
        for (pair in query.split("&")) {
            val idx = pair.indexOf('=')
            if (idx <= 0) continue
            val k = pair.substring(0, idx)
            if (k == name) {
                val v = pair.substring(idx + 1)
                return try {
                    URLDecoder.decode(v, "UTF-8")
                } catch (e: Exception) {
                    v
                }
            }
        }
        return null
    }
}

package com.humanapi.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * تخزين التدفقات في ملف JSON داخل التطبيق.
 */
class FlowStore(context: Context) {
    private val file = File(context.filesDir, "flows.json")

    @Synchronized
    fun all(): JSONArray {
        if (!file.exists()) return JSONArray()
        return try {
            JSONArray(file.readText(Charsets.UTF_8))
        } catch (e: Exception) {
            JSONArray()
        }
    }

    @Synchronized
    fun saveAll(arr: JSONArray) {
        try {
            file.writeText(arr.toString(2), Charsets.UTF_8)
        } catch (_: Exception) {
        }
    }

    @Synchronized
    fun add(flow: JSONObject) {
        val arr = all()
        arr.put(flow)
        saveAll(arr)
    }

    @Synchronized
    fun get(id: String): JSONObject? {
        val arr = all()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            if (o.optString("id") == id) return o
        }
        return null
    }

    @Synchronized
    fun update(flow: JSONObject) {
        val arr = all()
        val id = flow.optString("id")
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            if (o.optString("id") == id) {
                arr.put(i, flow)
                break
            }
        }
        saveAll(arr)
    }

    @Synchronized
    fun remove(id: String) {
        val arr = all()
        val out = JSONArray()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            if (o.optString("id") != id) out.put(o)
        }
        saveAll(out)
    }
}

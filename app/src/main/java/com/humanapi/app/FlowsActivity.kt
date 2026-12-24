package com.humanapi.app

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.text.InputType
import android.util.TypedValue
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject

class FlowsActivity : Activity() {

    private lateinit var list: LinearLayout
    private lateinit var store: FlowStore

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ApiManager.init(applicationContext)
        store = ApiManager.store()

        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(Color.WHITE)
        root.fitsSystemWindows = true
        root.layoutDirection = View.LAYOUT_DIRECTION_RTL

        val title = TextView(this)
        title.text = "التدفقات"
        title.textSize = 20f
        title.setTextColor(Color.parseColor("#111111"))
        title.setPadding(dp(12), dp(12), dp(12), dp(4))
        root.addView(title)

        val info = TextView(this)
        info.textSize = 12f
        info.setTextColor(Color.parseColor("#555555"))
        info.text = "API: " + ApiManager.baseUrl() + "\nX-API-Key: " + ApiManager.apiKey()
        info.setTextIsSelectable(true)
        info.setPadding(dp(12), 0, dp(12), dp(8))
        root.addView(info)

        val scroll = ScrollView(this)
        list = LinearLayout(this)
        list.orientation = LinearLayout.VERTICAL
        list.setPadding(dp(8), dp(4), dp(8), dp(16))
        scroll.addView(list)
        root.addView(scroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))

        setContentView(root)
    }

    override fun onResume() {
        super.onResume()
        render()
    }

    private fun dp(v: Int): Int {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics).toInt()
    }

    private fun smallButton(label: String): Button {
        val b = Button(this)
        b.text = label
        b.textSize = 12f
        b.isAllCaps = false
        b.setPadding(dp(4), dp(4), dp(4), dp(4))
        b.minWidth = 0
        b.minimumWidth = 0
        b.minHeight = 0
        b.minimumHeight = 0
        return b
    }

    private fun render() {
        list.removeAllViews()
        val arr = store.all()
        if (arr.length() == 0) {
            val empty = TextView(this)
            empty.text = "لا توجد تدفقات بعد.\nارجع إلى المتصفح، اضغط «تسجيل»، تنقّل في الموقع ثم احفظ التدفق."
            empty.textSize = 14f
            empty.setTextColor(Color.parseColor("#333333"))
            empty.setPadding(dp(8), dp(24), dp(8), dp(8))
            list.addView(empty)
            return
        }
        for (i in 0 until arr.length()) {
            val flow = arr.optJSONObject(i) ?: continue
            list.addView(buildCard(flow))
        }
    }

    private fun buildCard(flow: JSONObject): View {
        val card = LinearLayout(this)
        card.orientation = LinearLayout.VERTICAL
        card.setBackgroundColor(Color.parseColor("#F3F4F6"))
        card.setPadding(dp(10), dp(10), dp(10), dp(8))
        val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        lp.setMargins(dp(2), dp(6), dp(2), dp(2))
        card.layoutParams = lp

        val name = TextView(this)
        name.text = flow.optString("name", "بدون اسم")
        name.textSize = 16f
        name.setTextColor(Color.parseColor("#111111"))
        card.addView(name)

        val url = TextView(this)
        url.text = flow.optString("startUrl", "-")
        url.textSize = 11f
        url.setTextColor(Color.parseColor("#666666"))
        card.addView(url)

        val steps = TextView(this)
        steps.text = stepsSummary(flow.optJSONArray("steps") ?: JSONArray())
        steps.textSize = 12f
        steps.setTextColor(Color.parseColor("#333333"))
        steps.setPadding(0, dp(4), 0, dp(6))
        card.addView(steps)

        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        val runBtn = smallButton("تشغيل")
        val editBtn = smallButton("تعديل")
        val delBtn = smallButton("حذف")
        val curlBtn = smallButton("curl")
        runBtn.setOnClickListener { runFlow(flow) }
        editBtn.setOnClickListener { editFlow(flow) }
        delBtn.setOnClickListener { confirmDelete(flow) }
        curlBtn.setOnClickListener { showCurl(flow) }
        row.addView(runBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(editBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(delBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(curlBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        card.addView(row)

        return card
    }

    private fun stepsSummary(steps: JSONArray): String {
        val sb = StringBuilder()
        for (i in 0 until steps.length()) {
            val s = steps.optJSONObject(i) ?: continue
            val t = s.optString("type")
            sb.append(i + 1).append(") ").append(t).append(": ")
            when (t) {
                "wait" -> sb.append(s.optLong("ms", 1000)).append("ms")
                "type" -> {
                    sb.append(s.optString("selector"))
                    val p = s.optString("param", "")
                    if (p.isNotEmpty()) sb.append(" ← [").append(p).append("]")
                    else sb.append(" ← \"").append(s.optString("value")).append("\"")
                }
                "extract" -> sb.append(s.optString("selector")).append(" → ").append(s.optString("name"))
                    .append(" (").append(s.optString("attr", "text")).append(")")
                else -> sb.append(s.optString("selector"))
            }
            sb.append("\n")
        }
        return sb.toString().trim()
    }

    // ------------------------------------------------------------------
    // تشغيل
    // ------------------------------------------------------------------

    private fun runFlow(flow: JSONObject) {
        val name = flow.optString("name", "")
        val steps = flow.optJSONArray("steps") ?: JSONArray()
        val params = LinkedHashSet<String>()
        for (i in 0 until steps.length()) {
            val s = steps.optJSONObject(i) ?: continue
            if (s.optString("type") == "type") {
                val p = s.optString("param", "")
                if (p.isNotEmpty()) params.add(p)
            }
        }
        if (params.isEmpty()) {
            launchRun(flow, JSONObject())
            return
        }
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(dp(20), dp(8), dp(20), dp(8))
        val fields = LinkedHashMap<String, EditText>()
        for (p in params) {
            val tv = TextView(this)
            tv.text = p
            tv.textSize = 13f
            val et = EditText(this)
            et.hint = p
            et.inputType = InputType.TYPE_CLASS_TEXT
            box.addView(tv)
            box.addView(et)
            fields[p] = et
        }
        val scroll = ScrollView(this)
        scroll.addView(box)
        AlertDialog.Builder(this)
            .setTitle("مدخلات: $name")
            .setView(scroll)
            .setPositiveButton("تشغيل") { _, _ ->
                val input = JSONObject()
                for ((k, v) in fields) input.put(k, v.text.toString())
                launchRun(flow, input)
            }
            .setNegativeButton("إلغاء", null)
            .show()
    }

    private fun launchRun(flow: JSONObject, input: JSONObject) {
        val i = Intent(this, MainActivity::class.java)
        i.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        i.putExtra("runFlowId", flow.optString("id"))
        i.putExtra("runInput", input.toString())
        startActivity(i)
    }

    // ------------------------------------------------------------------
    // تعديل / حذف / مثال curl
    // ------------------------------------------------------------------

    private fun editFlow(flow: JSONObject) {
        val et = EditText(this)
        et.setText(flow.toString(2))
        et.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
        et.setHorizontallyScrolling(false)
        et.minLines = 10
        et.textSize = 12f
        val scroll = ScrollView(this)
        scroll.addView(et)
        AlertDialog.Builder(this)
            .setTitle("تعديل JSON")
            .setMessage("لجعل قيمة الحقل مُدخلاً من الطلب: احذف value وأضف \"param\": \"اسم_المعامل\" داخل خطوة type.\nلتحديد عنصر بنصه استخدم: text=النص")
            .setView(scroll)
            .setPositiveButton("حفظ") { _, _ ->
                try {
                    val updated = JSONObject(et.text.toString())
                    if (updated.optString("id").isEmpty()) updated.put("id", flow.optString("id"))
                    store.update(updated)
                    render()
                    Toast.makeText(this, "تم الحفظ", Toast.LENGTH_SHORT).show()
                } catch (e: Exception) {
                    Toast.makeText(this, "JSON غير صحيح: " + e.message, Toast.LENGTH_LONG).show()
                }
            }
            .setNegativeButton("إلغاء", null)
            .show()
    }

    private fun confirmDelete(flow: JSONObject) {
        AlertDialog.Builder(this)
            .setTitle("حذف التدفق")
            .setMessage("هل تريد حذف \"" + flow.optString("name") + "\"؟")
            .setPositiveButton("حذف") { _, _ ->
                store.remove(flow.optString("id"))
                render()
            }
            .setNegativeButton("إلغاء", null)
            .show()
    }

    private fun showCurl(flow: JSONObject) {
        val id = flow.optString("id")
        val steps = flow.optJSONArray("steps") ?: JSONArray()
        val sample = JSONObject()
        for (i in 0 until steps.length()) {
            val s = steps.optJSONObject(i) ?: continue
            val p = s.optString("param", "")
            if (s.optString("type") == "type" && p.isNotEmpty() && !sample.has(p)) sample.put(p, "")
        }
        val body = JSONObject().put("input", sample).toString()
        val text = "curl -X POST \"" + ApiManager.baseUrl() + "/flows/" + id + "/run\" \\\n" +
            "  -H \"Content-Type: application/json\" \\\n" +
            "  -H \"X-API-Key: " + ApiManager.apiKey() + "\" \\\n" +
            "  -d '" + body + "'"
        AlertDialog.Builder(this)
            .setTitle("مثال curl")
            .setMessage(text)
            .setPositiveButton("نسخ") { _, _ ->
                try {
                    val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText("curl", text))
                    Toast.makeText(this, "تم النسخ", Toast.LENGTH_SHORT).show()
                } catch (_: Exception) {
                }
            }
            .setNegativeButton("إغلاق", null)
            .show()
    }
}

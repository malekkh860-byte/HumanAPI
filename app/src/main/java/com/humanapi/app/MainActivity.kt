package com.humanapi.app

import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.InputType
import android.util.TypedValue
import android.view.View
import android.view.inputmethod.EditorInfo
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener

class MainActivity : Activity() {

    private lateinit var webView: WebView
    private lateinit var urlBar: EditText
    private lateinit var progress: ProgressBar
    private lateinit var statusText: TextView
    private lateinit var recordButton: Button

    private val handler = Handler(Looper.getMainLooper())
    private val store: FlowStore by lazy { ApiManager.store() }

    // حالة التسجيل
    private var recording = false
    private var recordMode = "click"
    private var recordStartUrl = ""
    private var recordSteps = JSONArray()

    // حالة التشغيل
    private var running = false
    private var runOutputs = JSONObject()
    private var runSteps: JSONArray = JSONArray()
    private var runInput: JSONObject = JSONObject()
    private var runIndex = 0
    private var runTimeoutMs = 20000L
    private var runCallback: ((JSONObject) -> Unit)? = null
    private var waitingPageLoad = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ApiManager.init(applicationContext)
        ApiManager.startServer()
        buildUi()
        setupWebView()
        ApiManager.runner = { flow, input, done ->
            runOnUiThread { startRun(flow, input, done) }
        }
        updateStatus()
        handleAutoRun(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleAutoRun(intent)
    }

    override fun onPause() {
        super.onPause()
        try {
            CookieManager.getInstance().flush()
        } catch (_: Exception) {
        }
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        ApiManager.runner = null
        try {
            webView.destroy()
        } catch (_: Exception) {
        }
        super.onDestroy()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (webView.canGoBack()) webView.goBack() else super.onBackPressed()
    }

    // ------------------------------------------------------------------
    // الواجهة
    // ------------------------------------------------------------------

    private fun dp(v: Int): Int {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics).toInt()
    }

    private fun makeSmallButton(label: String): Button {
        val b = Button(this)
        b.text = label
        b.textSize = 13f
        b.isAllCaps = false
        b.setPadding(dp(6), dp(4), dp(6), dp(4))
        b.minWidth = 0
        b.minimumWidth = 0
        b.minHeight = 0
        b.minimumHeight = 0
        return b
    }

    @SuppressLint("SetTextI18n")
    private fun buildUi() {
        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(Color.WHITE)
        root.fitsSystemWindows = true
        root.layoutDirection = View.LAYOUT_DIRECTION_RTL

        // الشريط العلوي
        val top = LinearLayout(this)
        top.orientation = LinearLayout.HORIZONTAL
        top.setPadding(dp(6), dp(6), dp(6), dp(4))

        val backBtn = makeSmallButton("رجوع")
        val fwdBtn = makeSmallButton("تقدم")
        urlBar = EditText(this)
        urlBar.hint = "https://example.com"
        urlBar.setSingleLine(true)
        urlBar.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
        urlBar.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        urlBar.imeOptions = EditorInfo.IME_ACTION_GO
        val goBtn = makeSmallButton("افتح")

        val wrap = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        top.addView(backBtn, wrap)
        top.addView(fwdBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        top.addView(urlBar, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        top.addView(goBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal)
        progress.max = 100
        progress.visibility = View.GONE

        webView = WebView(this)

        statusText = TextView(this)
        statusText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
        statusText.setTextColor(Color.parseColor("#444444"))
        statusText.setPadding(dp(8), dp(2), dp(8), dp(2))
        statusText.setTextIsSelectable(true)

        // الشريط السفلي
        val bottom = LinearLayout(this)
        bottom.orientation = LinearLayout.HORIZONTAL
        bottom.setPadding(dp(4), dp(4), dp(4), dp(6))

        recordButton = makeSmallButton("تسجيل")
        val pickButton = makeSmallButton("التقاط إخراج")
        val flowsButton = makeSmallButton("التدفقات")
        val serverButton = makeSmallButton("الخادم")
        bottom.addView(recordButton, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        bottom.addView(pickButton, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        bottom.addView(flowsButton, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        bottom.addView(serverButton, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

        root.addView(top, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        root.addView(progress, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(3)))
        root.addView(webView, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        root.addView(statusText, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        root.addView(bottom, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        setContentView(root)

        backBtn.setOnClickListener { if (webView.canGoBack()) webView.goBack() }
        fwdBtn.setOnClickListener { if (webView.canGoForward()) webView.goForward() }
        goBtn.setOnClickListener { openUrlFromBar() }
        urlBar.setOnEditorActionListener { _, _, _ ->
            openUrlFromBar()
            true
        }
        recordButton.setOnClickListener { toggleRecording() }
        pickButton.setOnClickListener { captureOutput() }
        flowsButton.setOnClickListener { startActivity(Intent(this, FlowsActivity::class.java)) }
        serverButton.setOnClickListener { toggleServer() }
    }

    private fun openUrlFromBar() {
        var u = urlBar.text.toString().trim()
        if (u.isEmpty()) return
        if (!u.startsWith("http://") && !u.startsWith("https://")) u = "https://$u"
        webView.loadUrl(u)
    }

    private fun toggleServer() {
        if (ApiManager.isRunning()) {
            ApiManager.stopServer()
            toast("تم إيقاف الخادم")
        } else {
            val ok = ApiManager.startServer()
            toast(if (ok) "تم تشغيل الخادم" else "فشل تشغيل الخادم. قد يكون المنفذ مستخدماً")
        }
        updateStatus()
    }

    // ------------------------------------------------------------------
    // WebView
    // ------------------------------------------------------------------

    @SuppressLint("SetJavaScriptEnabled", "AddJavascriptInterface")
    private fun setupWebView() {
        val s = webView.settings
        s.javaScriptEnabled = true
        s.domStorageEnabled = true
        s.databaseEnabled = true
        s.loadWithOverviewMode = true
        s.useWideViewPort = true
        s.setSupportZoom(true)
        s.builtInZoomControls = true
        s.displayZoomControls = false
        s.cacheMode = WebSettings.LOAD_DEFAULT
        s.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE

        try {
            CookieManager.getInstance().setAcceptCookie(true)
            CookieManager.getInstance().setAcceptThirdPartyCookies(webView, true)
        } catch (_: Exception) {
        }

        webView.addJavascriptInterface(this, "HA_NATIVE")

        webView.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                if (newProgress >= 100) {
                    progress.visibility = View.GONE
                } else {
                    progress.visibility = View.VISIBLE
                    progress.progress = newProgress
                }
            }
        }

        webView.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                if (url != null && !urlBar.hasFocus()) urlBar.setText(url)
                if (recording) injectRecorder(recordMode)
                if (waitingPageLoad && running) {
                    waitingPageLoad = false
                    handler.postDelayed({ runNextStep() }, 900)
                }
            }

            override fun shouldOverrideUrlLoading(view: WebView?, request: android.webkit.WebResourceRequest?): Boolean {
                return false
            }
        }

        webView.loadUrl("about:blank")
    }

    @JavascriptInterface
    fun record(json: String) {
        handler.post { onRecorded(json) }
    }

    @JavascriptInterface
    fun pick(json: String) {
        handler.post { onPicked(json) }
    }

    // ------------------------------------------------------------------
    // التسجيل
    // ------------------------------------------------------------------

    private fun injectRecorder(mode: String) {
        if (webView.url == null || webView.url == "about:blank") return
        webView.evaluateJavascript(Scripts.recorderJs(mode), null)
    }

    private fun toggleRecording() {
        if (running) {
            toast("انتظر انتهاء التشغيل الحالي")
            return
        }
        if (!recording) {
            recording = true
            recordMode = "click"
            recordSteps = JSONArray()
            recordStartUrl = webView.url ?: ""
            if (recordStartUrl == "about:blank") recordStartUrl = ""
            injectRecorder("click")
            recordButton.text = "إيقاف"
            updateStatus()
            toast("بدأ التسجيل. تنقّل في الموقع واضغط الأزرار واكتب في الحقول.")
        } else {
            recording = false
            recordButton.text = "تسجيل"
            updateStatus()
            if (recordSteps.length() == 0) {
                toast("لم يُسجَّل أي إجراء")
                return
            }
            finishRecording()
        }
    }

    private fun captureOutput() {
        if (!recording) {
            toast("ابدأ التسجيل أولاً بزر «تسجيل»")
            return
        }
        recordMode = "output"
        injectRecorder("output")
        updateStatus()
        toast("اضغط على العنصر الذي تريد قراءة قيمته من الموقع")
    }

    private fun onRecorded(json: String) {
        if (!recording || recordMode != "click") return
        try {
            val step = JSONObject(json)
            val type = step.optString("type")
            if (type != "click" && type != "type") return
            if (type == "type" && recordSteps.length() > 0) {
                val last = recordSteps.optJSONObject(recordSteps.length() - 1)
                if (last != null && last.optString("type") == "type" && last.optString("selector") == step.optString("selector")) {
                    last.put("value", step.optString("value"))
                    updateStatus()
                    return
                }
            }
            recordSteps.put(step)
            updateStatus()
        } catch (_: Exception) {
        }
    }

    private fun countExtracts(): Int {
        var c = 0
        for (i in 0 until recordSteps.length()) {
            val s = recordSteps.optJSONObject(i) ?: continue
            if (s.optString("type") == "extract") c++
        }
        return c
    }

    private fun onPicked(json: String) {
        if (!recording) return
        val obj = try {
            JSONObject(json)
        } catch (e: Exception) {
            return
        }
        val sel = obj.optString("selector")
        if (sel.isEmpty()) return

        // ارجع لوضع التسجيل العادي
        recordMode = "click"
        injectRecorder("click")

        val input = EditText(this)
        input.hint = "اسم الحقل (بالإنجليزية)"
        input.setText("value" + (countExtracts() + 1))
        AlertDialog.Builder(this)
            .setTitle("اسم القيمة المستخرجة")
            .setView(input)
            .setPositiveButton("حفظ") { _, _ ->
                var name = input.text.toString().trim()
                if (name.isEmpty()) name = "value" + (countExtracts() + 1)
                try {
                    val step = JSONObject()
                    step.put("type", "extract")
                    step.put("selector", sel)
                    step.put("name", name)
                    step.put("attr", if (obj.optBoolean("isField", false)) "value" else "text")
                    recordSteps.put(step)
                    updateStatus()
                } catch (_: Exception) {
                }
            }
            .setNegativeButton("إلغاء", null)
            .show()
    }

    private fun finishRecording() {
        val nameInput = EditText(this)
        nameInput.hint = "اسم التدفق"
        var host = ""
        try {
            host = Uri.parse(recordStartUrl).host ?: ""
        } catch (_: Exception) {
        }
        nameInput.setText(if (host.isNotEmpty()) "تدفق $host" else "تدفق جديد")
        val stepsToSave = recordSteps
        AlertDialog.Builder(this)
            .setTitle("حفظ التدفق")
            .setView(nameInput)
            .setCancelable(false)
            .setPositiveButton("حفظ") { _, _ ->
                var name = nameInput.text.toString().trim()
                if (name.isEmpty()) name = "تدفق جديد"
                try {
                    val flow = JSONObject()
                    flow.put("id", "f" + System.currentTimeMillis())
                    flow.put("name", name)
                    flow.put("startUrl", recordStartUrl)
                    flow.put("steps", stepsToSave)
                    flow.put("createdAt", System.currentTimeMillis())
                    store.add(flow)
                } catch (_: Exception) {
                }
                recordSteps = JSONArray()
                updateStatus()
                toast("تم حفظ التدفق. افتح «التدفقات» لتعيين المعاملات وعرض رابط الاستدعاء.")
            }
            .setNegativeButton("إلغاء") { _, _ ->
                recordSteps = JSONArray()
                updateStatus()
            }
            .show()
    }

    // ------------------------------------------------------------------
    // تشغيل التدفقات
    // ------------------------------------------------------------------

    private fun handleAutoRun(intent: Intent?) {
        val id = intent?.getStringExtra("runFlowId") ?: return
        intent.removeExtra("runFlowId")
        val flow = store.get(id) ?: return
        val inputJson = intent.getStringExtra("runInput") ?: "{}"
        val input = try {
            JSONObject(inputJson)
        } catch (e: Exception) {
            JSONObject()
        }
        handler.postDelayed({
            startRun(flow, input) { res ->
                val text = if (res.optBoolean("ok")) {
                    "النتيجة:\n" + (res.optJSONObject("output")?.toString(2) ?: "{}")
                } else {
                    "فشل: " + res.optString("error")
                }
                AlertDialog.Builder(this)
                    .setTitle(flow.optString("name", "تشغيل"))
                    .setMessage(text)
                    .setPositiveButton("حسناً", null)
                    .show()
            }
        }, 600)
    }

    private fun sameUrl(a: String, b: String): Boolean {
        return a.trim().removeSuffix("/") == b.trim().removeSuffix("/")
    }

    private fun startRun(flow: JSONObject, input: JSONObject, callback: (JSONObject) -> Unit) {
        if (running) {
            callback(fail("التطبيق مشغول بتشغيل تدفق آخر"))
            return
        }
        if (recording) {
            callback(fail("أوقف التسجيل أولاً"))
            return
        }
        running = true
        runInput = input
        runOutputs = JSONObject()
        runSteps = flow.optJSONArray("steps") ?: JSONArray()
        runIndex = 0
        runCallback = callback
        runTimeoutMs = flow.optLong("stepTimeout", 20000L).coerceIn(2000L, 60000L)
        val startUrl = flow.optString("startUrl", "")
        val current = webView.url ?: ""
        if (startUrl.isNotEmpty() && !sameUrl(startUrl, current)) {
            waitingPageLoad = true
            webView.loadUrl(startUrl)
        } else {
            handler.postDelayed({ runNextStep() }, 300)
        }
    }

    private fun fail(msg: String): JSONObject {
        return JSONObject().put("ok", false).put("error", msg)
    }

    private fun finishRun(failure: JSONObject? = null) {
        if (!running) return
        running = false
        waitingPageLoad = false
        val result = failure ?: JSONObject().put("ok", true).put("output", runOutputs)
        val cb = runCallback
        runCallback = null
        if (cb != null) cb(result)
    }

    private fun decodeJsString(raw: String?): String? {
        if (raw == null || raw == "null") return null
        return try {
            val v = JSONTokener(raw).nextValue()
            if (v is String) v else v?.toString()
        } catch (e: Exception) {
            null
        }
    }

    private fun waitForSelector(selector: String, timeoutMs: Long, cb: (Boolean) -> Unit) {
        val started = SystemClock.uptimeMillis()
        val js = Scripts.pollJs(selector)
        fun poll() {
            if (isFinishing || isDestroyed || !running) {
                cb(false)
                return
            }
            webView.evaluateJavascript(js) { raw ->
                if (raw == "true") {
                    cb(true)
                } else if (SystemClock.uptimeMillis() - started > timeoutMs) {
                    cb(false)
                } else {
                    handler.postDelayed({ poll() }, 350)
                }
            }
        }
        poll()
    }

    private fun runNextStep() {
        if (!running) return
        if (runIndex >= runSteps.length()) {
            finishRun()
            return
        }
        val step = runSteps.optJSONObject(runIndex)
        runIndex++
        if (step == null) {
            runNextStep()
            return
        }
        val type = step.optString("type")
        when (type) {
            "wait" -> {
                val ms = step.optLong("ms", 1000L).coerceIn(0L, 30000L)
                handler.postDelayed({ runNextStep() }, ms)
            }
            "click" -> {
                val sel = step.optString("selector")
                waitForSelector(sel, runTimeoutMs) { found ->
                    if (!found) {
                        finishRun(fail("لم يظهر العنصر: $sel"))
                        return@waitForSelector
                    }
                    webView.evaluateJavascript(Scripts.clickJs(sel)) { raw ->
                        val r = decodeJsString(raw)
                        if (r == "not_found") {
                            finishRun(fail("لم يظهر العنصر: $sel"))
                        } else {
                            handler.postDelayed({ runNextStep() }, 700)
                        }
                    }
                }
            }
            "type" -> {
                val sel = step.optString("selector")
                val param = step.optString("param", "")
                if (param.isNotEmpty() && !runInput.has(param)) {
                    finishRun(fail("المعامل المطلوب غير موجود في input: $param"))
                    return
                }
                val value = if (param.isNotEmpty()) runInput.optString(param, "") else step.optString("value", "")
                waitForSelector(sel, runTimeoutMs) { found ->
                    if (!found) {
                        finishRun(fail("لم يظهر حقل الإدخال: $sel"))
                        return@waitForSelector
                    }
                    webView.evaluateJavascript(Scripts.typeJs(sel, value)) { raw ->
                        val r = decodeJsString(raw)
                        if (r == "not_found") {
                            finishRun(fail("لم يظهر حقل الإدخال: $sel"))
                        } else {
                            handler.postDelayed({ runNextStep() }, 350)
                        }
                    }
                }
            }
            "extract" -> {
                val sel = step.optString("selector")
                val name = step.optString("name", "value")
                val attr = step.optString("attr", "text")
                waitForSelector(sel, runTimeoutMs) { found ->
                    if (!found) {
                        finishRun(fail("لم يظهر العنصر المطلوب قراءته: $sel"))
                        return@waitForSelector
                    }
                    webView.evaluateJavascript(Scripts.extractJs(sel, attr)) { raw ->
                        val inner = decodeJsString(raw)
                        val obj = try {
                            if (inner != null) JSONObject(inner) else null
                        } catch (e: Exception) {
                            null
                        }
                        if (obj == null || !obj.optBoolean("ok")) {
                            finishRun(fail("فشلت قراءة العنصر: $sel"))
                            return@evaluateJavascript
                        }
                        try {
                            runOutputs.put(name, obj.optString("value"))
                        } catch (_: Exception) {
                        }
                        handler.postDelayed({ runNextStep() }, 200)
                    }
                }
            }
            else -> handler.postDelayed({ runNextStep() }, 100)
        }
    }

    // ------------------------------------------------------------------

    private fun updateStatus() {
        val sb = StringBuilder()
        if (recording) {
            if (recordMode == "output") sb.append("وضع الالتقاط: اضغط على عنصر في الصفحة")
            else sb.append("يسجّل الآن")
            sb.append(" | الخطوات: ").append(recordSteps.length())
        } else {
            sb.append("غير مسجّل")
        }
        if (ApiManager.isRunning()) {
            sb.append("\nAPI: ").append(ApiManager.baseUrl())
            sb.append(" | X-API-Key: ").append(ApiManager.apiKey())
        } else {
            sb.append("\nالخادم متوقف")
        }
        statusText.text = sb.toString()
    }

    private fun toast(msg: String) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
    }
}

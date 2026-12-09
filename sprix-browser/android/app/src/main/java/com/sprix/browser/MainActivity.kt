package com.sprix.browser

import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.inputmethod.EditorInfo
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.*
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.net.HttpURLConnection
import java.net.URL

class MainActivity : Activity() {

    private val home = "https://sprix-portal.com"
    private lateinit var web: WebView
    private lateinit var urlBar: EditText
    private lateinit var progress: ProgressBar
    private lateinit var panel: LinearLayout
    private lateinit var chatText: TextView
    private lateinit var chatScroll: ScrollView
    private lateinit var withPage: CheckBox
    private val chat = mutableListOf<Pair<String, String>>()
    private val prefs by lazy { getSharedPreferences("sprix", MODE_PRIVATE) }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun btn(label: String, onClick: () -> Unit) = Button(this).apply {
        text = label
        isAllCaps = false
        minWidth = 0; minimumWidth = 0
        setPadding(dp(8), 0, dp(8), 0)
        layoutParams = LinearLayout.LayoutParams(dp(42), dp(42))
        setOnClickListener { onClick() }
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = FrameLayout(this)
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            fitsSystemWindows = true
            setBackgroundColor(Color.parseColor("#111827"))
        }

        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(6), dp(6), dp(6), dp(6))
            setBackgroundColor(Color.parseColor("#1f2937"))
            layoutDirection = View.LAYOUT_DIRECTION_LTR
        }
        urlBar = EditText(this).apply {
            setSingleLine()
            hint = "ابحث أو اكتب رابط"
            setTextColor(Color.WHITE); setHintTextColor(Color.GRAY)
            textSize = 14f
            inputType = InputType.TYPE_TEXT_VARIATION_URI
            imeOptions = EditorInfo.IME_ACTION_GO
            setBackgroundColor(Color.parseColor("#111827"))
            setPadding(dp(12), 0, dp(12), 0)
            layoutParams = LinearLayout.LayoutParams(0, dp(42), 1f)
            setOnEditorActionListener { _, _, _ -> load(text.toString()); true }
            setOnFocusChangeListener { v, f -> if (f) (v as EditText).selectAll() }
        }
        bar.addView(btn("◀") { if (web.canGoBack()) web.goBack() })
        bar.addView(btn("▶") { if (web.canGoForward()) web.goForward() })
        bar.addView(btn("⟳") { web.reload() })
        bar.addView(urlBar)
        bar.addView(btn("⌂") { load(home) })
        bar.addView(btn("⚙") { settingsDialog() })

        progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, dp(3))
        }

        web = WebView(this).apply {
            layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f)
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.loadWithOverviewMode = true
            settings.useWideViewPort = true
            settings.builtInZoomControls = true
            settings.displayZoomControls = false
            CookieManager.getInstance().setAcceptCookie(true)
            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest): Boolean {
                    val u = r.url
                    if (u.scheme == "http" || u.scheme == "https") return false
                    try { startActivity(Intent(Intent.ACTION_VIEW, u)) } catch (_: Exception) {}
                    return true
                }
                override fun onPageStarted(v: WebView, url: String, f: android.graphics.Bitmap?) {
                    urlBar.setText(url); progress.visibility = View.VISIBLE
                }
                override fun onPageFinished(v: WebView, url: String) {
                    urlBar.setText(url); progress.visibility = View.GONE
                    CookieManager.getInstance().flush()
                }
            }
            webChromeClient = object : WebChromeClient() {
                override fun onProgressChanged(v: WebView, p: Int) { progress.progress = p }
            }
            setDownloadListener { url, _, _, _, _ ->
                try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } catch (_: Exception) {}
            }
        }

        column.addView(bar); column.addView(progress); column.addView(web)
        root.addView(column, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))

        val fab = Button(this).apply {
            text = "✦"; textSize = 22f; setTextColor(Color.WHITE)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                colors = intArrayOf(Color.parseColor("#60a5fa"), Color.parseColor("#a78bfa"))
            }
            setOnClickListener { panel.visibility = View.VISIBLE }
        }
        root.addView(fab, FrameLayout.LayoutParams(dp(56), dp(56), Gravity.BOTTOM or Gravity.START).apply {
            setMargins(dp(14), 0, 0, dp(18))
        })

        panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setBackgroundColor(Color.parseColor("#1f2937"))
            setPadding(dp(10), dp(8), dp(10), dp(8))
        }
        val head = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        head.addView(TextView(this).apply {
            text = "Gemini"; setTextColor(Color.WHITE); textSize = 16f
            layoutParams = LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f)
        })
        withPage = CheckBox(this).apply {
            text = "اقرأ الصفحة"; isChecked = true; setTextColor(Color.LTGRAY)
        }
        head.addView(withPage)
        head.addView(Button(this).apply {
            text = "✕"; setOnClickListener { panel.visibility = View.GONE }
        })
        chatText = TextView(this).apply {
            setTextColor(Color.WHITE); textSize = 15f; setTextIsSelectable(true)
            setPadding(dp(4), dp(4), dp(4), dp(4))
        }
        chatScroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f)
            addView(chatText)
        }
        val input = EditText(this).apply {
            hint = "اسأل Gemini..."
            setTextColor(Color.WHITE); setHintTextColor(Color.GRAY)
            layoutParams = LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f)
            maxLines = 3
        }
        val sendBtn = Button(this).apply {
            text = "إرسال"
            setOnClickListener {
                val q = input.text.toString().trim()
                if (q.isNotEmpty()) { input.setText(""); ask(q) }
            }
        }
        val inputRow = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        inputRow.addView(input); inputRow.addView(sendBtn)
        panel.addView(head); panel.addView(chatScroll); panel.addView(inputRow)
        root.addView(panel, FrameLayout.LayoutParams(MATCH_PARENT, (resources.displayMetrics.heightPixels * 0.62).toInt(), Gravity.BOTTOM))

        setContentView(root)
        load(savedInstanceState?.getString("url") ?: home)
    }

    private fun normalize(t0: String): String {
        val t = t0.trim()
        if (t.isEmpty()) return home
        if (Regex("^https?://", RegexOption.IGNORE_CASE).containsMatchIn(t)) return t
        if (Regex("^[\\w-]+(\\.[\\w-]+)+(/.*)?$").matches(t)) return "https://$t"
        return "https://www.google.com/search?q=" + Uri.encode(t)
    }

    private fun load(t: String) {
        web.loadUrl(normalize(t))
        urlBar.clearFocus()
    }

    private fun settingsDialog() {
        val lay = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(10), dp(20), 0) }
        val api = EditText(this).apply { hint = "رابط Railway https://xxxx.up.railway.app"; setText(prefs.getString("api", "")) }
        val key = EditText(this).apply { hint = "ACCESS_KEY"; setText(prefs.getString("key", "")) }
        lay.addView(api); lay.addView(key)
        AlertDialog.Builder(this).setTitle("إعدادات Gemini").setView(lay)
            .setPositiveButton("حفظ") { _, _ ->
                prefs.edit().putString("api", api.text.toString().trim().trimEnd('/'))
                    .putString("key", key.text.toString().trim()).apply()
            }.setNegativeButton("إلغاء", null).show()
    }

    private fun append(s: String) {
        chatText.append(s)
        chatScroll.post { chatScroll.fullScroll(View.FOCUS_DOWN) }
    }

    private fun ask(q: String) {
        val api = prefs.getString("api", "") ?: ""
        val key = prefs.getString("key", "") ?: ""
        if (api.isEmpty()) { settingsDialog(); return }
        append("أنت: $q\n\n")
        val send = { pageText: String ->
            val sent = if (pageText.isNotEmpty())
                "الصفحة الحالية (${web.url}):\n$pageText\n\nالسؤال: $q" else q
            val msgs = JSONArray()
            chat.takeLast(18).forEach { msgs.put(JSONObject().put("role", it.first).put("text", it.second)) }
            msgs.put(JSONObject().put("role", "user").put("text", sent))
            Thread {
                try {
                    val c = URL("$api/api/gemini").openConnection() as HttpURLConnection
                    c.requestMethod = "POST"; c.doOutput = true
                    c.connectTimeout = 15000; c.readTimeout = 60000
                    c.setRequestProperty("content-type", "application/json")
                    c.setRequestProperty("x-key", key)
                    c.outputStream.use { it.write(JSONObject().put("messages", msgs).toString().toByteArray()) }
                    val code = c.responseCode
                    val body = (if (code < 400) c.inputStream else c.errorStream).bufferedReader().readText()
                    val j = JSONObject(body)
                    runOnUiThread {
                        if (code < 400) {
                            val t = j.getString("text")
                            chat.add("user" to q); chat.add("model" to t)
                            append("Gemini: $t\n\n")
                        } else append("خطأ: ${j.optString("error", code.toString())}\n\n")
                    }
                } catch (e: Exception) {
                    runOnUiThread { append("خطأ: ${e.message}\n\n") }
                }
            }.start()
        }
        if (withPage.isChecked) {
            web.evaluateJavascript("document.body ? document.body.innerText : ''") { raw ->
                val txt = try { (JSONTokener(raw).nextValue() as? String) ?: "" } catch (_: Exception) { "" }
                send(txt.replace(Regex("\\s+"), " ").trim().take(15000))
            }
        } else send("")
    }

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out); out.putString("url", web.url)
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        when {
            panel.visibility == View.VISIBLE -> panel.visibility = View.GONE
            web.canGoBack() -> web.goBack()
            else -> super.onBackPressed()
        }
    }
}

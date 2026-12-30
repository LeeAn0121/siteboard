package com.jongwook.siteboard

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.view.View
import android.view.ViewGroup
import android.webkit.*
import android.widget.*
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.WeakHashMap
import java.util.concurrent.ConcurrentHashMap

/** Web controls and native operations share the existing activities' validation and lifecycle. */
internal class WebFormPage(private val host: SiteboardActivity, private val controls: View, private val container: FrameLayout) {
    private val browser = WebView(host)
    private val surface = FrameLayout(host)
    private val store = WebScreenStore(host, "forms")
    private val keys = WeakHashMap<View,Int>()
    private val targets = mutableMapOf<Int,View>()
    private val pictures = ConcurrentHashMap<String,Drawable>()
    private var nextId = 0
    private var last = ""
    private var loaded = false
    private var closed = false
    private var html = store.current()
    private val address = "https://appassets.androidplatform.net/forms.html"
    private val back = object : androidx.activity.OnBackPressedCallback(true) {
        override fun handleOnBackPressed() {
            browser.evaluateJavascript("(()=>{const dialog=document.querySelector('dialog[open]');if(dialog){dialog.close();return true}return false})()") { handled ->
                if (!closed && handled != "true") {
                    isEnabled = false
                    try { host.onBackPressedDispatcher.onBackPressed() } finally { isEnabled = true }
                }
            }
        }
    }
    private val frame = object : Runnable {
        override fun run() {
            if (closed) return
            if (loaded && host.hasWindowFocus() && browser.isShown) publish()
            browser.postDelayed(this, 350)
        }
    }

    init {
        browser.settings.apply {
            javaScriptEnabled = true
            allowContentAccess = false
            allowFileAccess = false
            blockNetworkLoads = true
            setSupportMultipleWindows(false)
        }
        browser.addJavascriptInterface(Events(),"SiteboardForm")
        browser.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = true
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse {
                val uri = request.url
                if (request.method == "GET" && uri.scheme == "https" && uri.authority == "appassets.androidplatform.net") {
                    if (request.isForMainFrame && uri.path == "/forms.html") return reply("text/html",html.toByteArray())
                    if (!request.isForMainFrame && uri.path == "/PretendardVariable.woff2") return WebResourceResponse("font/woff2", null, host.assets.open("web/PretendardVariable.woff2"))
                    if (uri.pathSegments.firstOrNull() == "picture") {
                        val drawable = pictures[uri.lastPathSegment]
                        if (drawable != null) image(drawable)?.let { return reply("image/png",it) }
                    }
                }
                return WebResourceResponse("text/plain","UTF-8",404,"Missing",emptyMap(),null)
            }
        }
        controls.alpha = 0f
        controls.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        if (controls is ViewGroup) controls.descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
        surface.addView(browser,FrameLayout.LayoutParams(-1,-1))
        container.addView(surface,FrameLayout.LayoutParams(-1,-1))
        ViewCompat.setOnApplyWindowInsetsListener(surface) { v,i ->
            val bars = i.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime() or WindowInsetsCompat.Type.displayCutout())
            v.setPadding(bars.left,bars.top,bars.right,bars.bottom)
            i
        }
        ViewCompat.requestApplyInsets(surface)
        host.onBackPressedDispatcher.addCallback(host,back)
        browser.loadUrl(address)
        browser.post(frame)
        browser.postDelayed({
            if (!closed && !loaded && html != store.builtIn()) {
                store.rejected(html); html = store.builtIn(); browser.reload()
            }
        },8000)
        host.lifecycleScope.launch(Dispatchers.IO) { runCatching { store.fetch() } }
    }

    private fun reply(type: String, bytes: ByteArray) = WebResourceResponse(type,if(type=="text/html") "UTF-8" else null,200,"OK",
        mapOf("Content-Security-Policy" to "default-src 'none'; script-src 'unsafe-inline'; style-src 'unsafe-inline'; font-src 'self'; img-src 'self'; frame-src 'none'; form-action 'none'; base-uri 'none'",
            "X-Content-Type-Options" to "nosniff"),ByteArrayInputStream(bytes))

    private fun image(d: Drawable): ByteArray? = runCatching {
        val copy = d.constantState?.newDrawable(host.resources)?.mutate() ?: return null
        val w = copy.intrinsicWidth.coerceAtLeast(1)
        val h = copy.intrinsicHeight.coerceAtLeast(1)
        val scale = minOf(1f,1000f/maxOf(w,h))
        val b = Bitmap.createBitmap((w*scale).toInt().coerceAtLeast(1),(h*scale).toInt().coerceAtLeast(1),Bitmap.Config.ARGB_8888)
        try {
            copy.setBounds(0,0,b.width,b.height)
            if (android.os.Build.VERSION.SDK_INT >= 26 && copy is BitmapDrawable && copy.bitmap.config == Bitmap.Config.HARDWARE) {
                val software = copy.bitmap.copy(Bitmap.Config.ARGB_8888,false)
                try { Canvas(b).drawBitmap(software,null,copy.bounds,android.graphics.Paint(2)) } finally { software.recycle() }
            } else copy.draw(Canvas(b))
            ByteArrayOutputStream().use { b.compress(Bitmap.CompressFormat.PNG,100,it); it.toByteArray() }
        } finally { b.recycle() }
    }.getOrNull()

    private fun publish() {
        (host as? SubActivity)?.refreshPhotoWatermarkPreview()
        val active = mutableMapOf<Int,View>()
        val assets = mutableMapOf<String,Drawable>()
        val tree = node(controls,active,assets) ?: return
        val model = JSONObject().put("screen",host.javaClass.simpleName.removeSuffix("Activity"))
            .put("theme",AppAppearance.current(host).key)
            .put("nativeTrashConfirmation",true)
            .put("nativeWatermarkPreview",host is SubActivity)
            .put("systemDark", host.applicationContext.resources.configuration.isNightModeActiveCompat())
            .put("root",tree).toString()
        targets.clear(); targets.putAll(active)
        pictures.putAll(assets); pictures.keys.retainAll(assets.keys)
        if (last != model) {
            last = model
            browser.evaluateJavascript("window.showPage($model)",null)
        }
    }

    private fun node(v: View, active: MutableMap<Int,View>, assets: MutableMap<String,Drawable>): JSONObject? {
        if (v.visibility != View.VISIBLE) return null
        val key = keys.getOrPut(v) { ++nextId }
        val name = if (v.id > 0) runCatching { host.resources.getResourceEntryName(v.id) }.getOrDefault("") else ""
        val j = JSONObject().put("key",key).put("name",name)
        val label = v.contentDescription?.toString().orEmpty()
        if (label.isNotEmpty()) j.put("label",label)
        val kind = when(v) {
            is Spinner -> {
                val list = JSONArray()
                for (i in 0 until v.count) list.put(v.getItemAtPosition(i).toString())
                j.put("options",list).put("value",v.selectedItemPosition); "select"
            }
            is EditText -> {
                (v.tag as? String)?.let { j.put("fieldId", it) }
                j.put("value",v.text.toString()).put("hint",v.hint?.toString().orEmpty()).put("error",v.error?.toString().orEmpty())
                if (v is AutoCompleteTextView && v.adapter != null) {
                    val names = JSONArray()
                    for (i in 0 until minOf(v.adapter.count,250)) names.put(v.adapter.getItem(i).toString())
                    j.put("suggestions",names)
                }
                j.put("lines",v.inputType and android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE != 0)
                j.put("numeric",v.inputType and 15 == android.text.InputType.TYPE_CLASS_NUMBER); "input"
            }
            is CompoundButton -> { j.put("interactive", v.isClickable).put("value",v.isChecked).put("text",v.text.toString()); "check" }
            is SeekBar -> { j.put("max",v.max).put("value",v.progress); "range" }
            is ProgressBar -> "progress"
            is TextView -> {
                j.put("text",v.text.toString()).put("size",v.textSize / host.resources.displayMetrics.scaledDensity)
                if (v is Button || v.hasOnClickListeners()) "button" else "text"
            }
            is ImageView -> {
                val d = v.drawable
                if (d != null) {
                    val id = "${key}_${System.identityHashCode(d)}"
                    assets[id] = d; j.put("src","/picture/$id")
                }
                if (v.hasOnClickListeners()) "imageButton" else "image"
            }
            is ViewGroup -> {
                val children = JSONArray()
                for (i in 0 until v.childCount) node(v.getChildAt(i),active,assets)?.let(children::put)
                if (children.length() == 0 && !v.hasOnClickListeners()) return null
                j.put("children",children).put("horizontal",v is LinearLayout && v.orientation == LinearLayout.HORIZONTAL)
                if (v is RecyclerView) {
                    j.put("prev",v.canScrollVertically(-1)).put("next",v.canScrollVertically(1))
                    j.put("grid",(v.layoutManager as? androidx.recyclerview.widget.GridLayoutManager)?.spanCount ?: 1)
                }
                "group"
            }
            else -> if (v.hasOnClickListeners()) "button" else return null
        }
        active[key] = v
        return j.put("kind",kind).put("enabled",v.isEnabled).put("click",v.hasOnClickListeners())
            .put("long",v.isLongClickable && (v !is TextView || v.hasOnClickListeners()))
            .put("selected",v.isSelected)
    }

    private inner class Events {
        @JavascriptInterface fun ready() = host.runOnUiThread {
            if (!closed) { loaded = true; last = ""; publish(); store.confirmed(html) }
        }
        @JavascriptInterface fun back() = host.runOnUiThread { if (!closed) host.onBackPressedDispatcher.onBackPressed() }
        @JavascriptInterface fun change(id: Int, event: String, value: String) = host.runOnUiThread {
            val v = targets[id] ?: return@runOnUiThread
            if (closed || !v.isShown || !v.isEnabled || !host.hasWindowFocus()) return@runOnUiThread
            when(event) {
                "tap" -> v.performClick()
                "hold" -> v.performLongClick()
                "input" -> if (v is EditText && value != v.text.toString()) v.setText(value)
                "option" -> if (v is Spinner) value.toIntOrNull()?.takeIf { it in 0 until v.count }?.let { v.setSelection(it) }
                "range" -> if (v is SeekBar) value.toIntOrNull()?.let { progress ->
                    val args = android.os.Bundle().apply { putFloat(android.view.accessibility.AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE,progress.coerceIn(0,v.max).toFloat()) }
                    v.performAccessibilityAction(android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.id,args)
                }
                "page" -> if (v is RecyclerView) v.scrollBy(0,(if(value=="prev") -1 else 1) * (v.height * .85f).toInt().coerceAtLeast(1))
                "move" -> if (host is FieldSettingsActivity) host.moveField(v, value == "up")
            }
            browser.post { if (!closed && loaded) publish() }
        }
    }
    fun close() {
        closed = true
        browser.removeCallbacks(frame); browser.removeJavascriptInterface("SiteboardForm")
        surface.removeView(browser); container.removeView(surface); browser.destroy(); pictures.clear(); targets.clear()
    }
}

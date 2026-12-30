package com.jongwook.siteboard

import android.net.Uri
import android.os.Bundle
import android.util.Base64
import android.webkit.*
import androidx.activity.OnBackPressedCallback
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.File

/** This bridge belongs only to the bundled workspace. No remote pages or frames can load here. */
class StudioActivity : SiteboardActivity() {
    private val db by lazy { AppDatabase.getDatabase(applicationContext) }
    private val dao by lazy { db.postDao() }
    private var logoCallback: ValueCallback<Array<Uri>>? = null
    private val selectLogo = registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.GetContent()) { uri ->
        logoCallback?.onReceiveValue(uri?.takeIf { it.scheme == "content" }?.let { arrayOf(it) })
        logoCallback = null
    }
    private lateinit var browser: WebView
    private val snapshots = java.util.concurrent.ConcurrentHashMap<Int,PostEntity>()
    private val types = mapOf(
        "jpg" to "image/jpeg", "png" to "image/png", "pdf" to "application/pdf",
        "xlsx" to "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
        "docx" to "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
    )
    private var output: File? = null
    private var ext = ""
    private val origin = "https://studio.siteboard.invalid"
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        browser = WebView(this)
        val frame = android.widget.FrameLayout(this)
        frame.addView(browser)
        setContentView(frame)
        ViewCompat.setOnApplyWindowInsetsListener(frame) { v, ins ->
            val pad=ins.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout() or WindowInsetsCompat.Type.ime())
            v.setPadding(pad.left,pad.top,pad.right,pad.bottom)
            ins
        }
        browser.settings.apply {
            javaScriptEnabled=true
            domStorageEnabled=true
            allowFileAccess=false
            allowContentAccess=false
            blockNetworkLoads=true
            mixedContentMode=WebSettings.MIXED_CONTENT_NEVER_ALLOW
        }
        browser.webChromeClient=object: WebChromeClient() {
            override fun onShowFileChooser(view: WebView, callback: ValueCallback<Array<Uri>>, params: FileChooserParams): Boolean {
                logoCallback?.onReceiveValue(null)
                logoCallback = callback
                selectLogo.launch("image/*")
                return true
            }
        }
        browser.webViewClient=object:WebViewClient(){
            override fun shouldOverrideUrlLoading(view: WebView,request: WebResourceRequest)=true
            override fun shouldInterceptRequest(view: WebView,request: WebResourceRequest):WebResourceResponse {
                val u=request.url
                fun deny()=WebResourceResponse("text/plain","UTF-8",404,"Missing",emptyMap(),null)
                if(u.scheme!="https"||u.authority!="studio.siteboard.invalid"||request.method!="GET")return deny()
                return try {
                    val path=u.path.orEmpty()
                    if(request.isForMainFrame && path=="/"){
                        val html="""<!doctype html><html lang="ko"><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><link rel="stylesheet" href="studio.css"><body><script src="studio.js"></script></body></html>"""
                        WebResourceResponse("text/html","UTF-8",200,"OK",mapOf(
                            "Content-Security-Policy" to "default-src 'none'; script-src 'self'; connect-src 'self' data: blob:; img-src 'self' data: blob:; style-src 'self' 'unsafe-inline'; font-src 'self'; base-uri 'none'; form-action 'none'",
                            "Cache-Control" to "no-store"),ByteArrayInputStream(html.toByteArray()))
                    }else if(!request.isForMainFrame && path in setOf("/studio.css","/studio.js","/office.js","/PretendardVariable.woff2")){
                        val mime=when(path.substringAfterLast('.')){"css"->"text/css";"js"->"application/javascript";else->"font/woff2"}
                        WebResourceResponse(mime,if(mime=="font/woff2")null else "UTF-8",assets.open("web$path"))
                    }else if(!request.isForMainFrame && path.startsWith("/original/")){
                        val id=u.lastPathSegment?.toIntOrNull()?:return deny()
                        val post=snapshots[id]?:return deny()
                        val uri=Uri.parse(post.imageUri)
                        if(uri.scheme!="content"||dao.getById(id)?.imageUri!=post.imageUri)return deny()
                        WebResourceResponse("image/jpeg",null,200,"OK",mapOf("Cache-Control" to "no-store"),contentResolver.openInputStream(uri)?:return deny())
                    }else deny()
                }catch(_:Exception){deny()}
            }
        }
        browser.addJavascriptInterface(Bridge(),"StudioHost")
        browser.loadUrl("$origin/")
        onBackPressedDispatcher.addCallback(this,object:OnBackPressedCallback(true){
            override fun handleOnBackPressed(){
                browser.evaluateJavascript("document.querySelector('dialog')?.dispatchEvent(new Event('cancel',{cancelable:true}))"){ if(it=="null") finish() }
            }
        })
    }
    private inner class Bridge {
        @JavascriptInterface fun read():String {
            val posts=JSONArray()
            val fields=FieldDefManager.activeFields(applicationContext).map { it.id }
            dao.getAllPostsOnce().forEach {p->
                snapshots[p.id]=p
                val extra=FieldDefManager.readExtraValues(p.extraFields)
                val desc=p.description.takeIf {FieldDefManager.ID_DESC in fields}.orEmpty()
                posts.put(JSONObject().put("id",p.id).put("site",p.title).put("description",desc)
                    .put("caption",desc.ifBlank{p.title}).put("date",p.date)
                    .put("location",p.detailLocation.takeIf {FieldDefManager.ID_DETAIL_LOC in fields}.orEmpty())
                    .put("memo",p.memo.takeIf {FieldDefManager.ID_MEMO in fields}.orEmpty())
                    .put("group",extra["sb_group"]).put("phase",extra["sb_phase"]))
            }
            val ids=intent.getStringExtra("ids").orEmpty().split(',').mapNotNull{it.toIntOrNull()}.filter{snapshots.containsKey(it)}.distinct().take(200)
            return JSONObject().put("posts",posts).put("site",intent.getStringExtra("site").orEmpty()).put("ids",JSONArray(ids)).toString()
        }
        @JavascriptInterface fun update(json:String):String = runCatching {
            val input=JSONObject(json)
            val ids=input.getJSONArray("ids")
            require(ids.length() in 1..200)
            val patch=input.getJSONObject("data")
            fun field(key:String)=patch.optString(key).trim().takeIf{it.isNotEmpty()}?.also{require(it.length<=500)}
            val updated=mutableListOf<PostEntity>()
            db.runInTransaction {
                repeat(ids.length()){i->
                    val id=ids.getInt(i)
                    val old=checkNotNull(dao.getById(id))
                    check(old==snapshots[id])
                    val extras=JSONObject(old.extraFields?.takeIf{it.isNotBlank()}?:"{}")
                    field("group")?.let{extras.put("sb_group",it)}
                    field("phase")?.let{extras.put("sb_phase",it)}
                    val row=old.copy(description=field("description")?:old.description,
                        detailLocation=field("location")?:old.detailLocation,memo=field("memo")?:old.memo,
                        updatedAt=RecordDates.now(),extraFields=extras.toString())
                    dao.update(row);updated.add(row)
                }
            }
            updated.forEach{snapshots[it.id]=it}
            AppDatabase.backupNow(applicationContext)
            SiteboardWidgetManager.refreshAll(applicationContext)
            "ok"
        }.getOrDefault("error")
        @JavascriptInterface fun begin(extension:String){
            require(extension in types)
            output?.delete()
            output=File.createTempFile("report-",".tmp",cacheDir)
            ext=extension
        }
        @JavascriptInterface fun append(data:String){
            val f=checkNotNull(output)
            require(data.length<=65536 && f.length()<256L*1024*1024)
            f.appendBytes(Base64.decode(data,Base64.NO_WRAP))
        }
        @JavascriptInterface fun finish():Boolean {
            val f=output?:return false
            return try{
                check(f.length()>0)
                DownloadsExport.write(applicationContext,"Siteboard_${System.currentTimeMillis()}.$ext",types.getValue(ext)){out->f.inputStream().use{it.copyTo(out)}}
                true
            }catch(_:Exception){false}finally{f.delete();output=null}
        }
        @JavascriptInterface fun exit(){runOnUiThread{this@StudioActivity.finish()}}
    }
    override fun onDestroy(){
        browser.removeJavascriptInterface("StudioHost")
        browser.destroy()
        output?.delete()
        super.onDestroy()
    }
}

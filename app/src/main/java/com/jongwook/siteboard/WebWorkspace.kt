package com.jongwook.siteboard

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.webkit.*
import androidx.appcompat.app.AlertDialog
import androidx.lifecycle.lifecycleScope
import com.google.android.material.snackbar.Snackbar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

internal class WebWorkspace(private val host: MainActivity, val view: WebView) {
    private val context = host.applicationContext
    private val store = WebScreenStore(context)
    private val dao = AppDatabase.getDatabase(context).postDao()
    @Volatile private var html = store.current()
    private val galleryImport by lazy { GalleryRecordImport(host) { message ->
        refresh()
        Snackbar.make(view, message, Snackbar.LENGTH_LONG).show()
    } }
    private val pdfFlow by lazy { ProjectPdfFlow(host) }
    private var ready = false
    private var generation = 0
    private var lastRoute = "home"
    private val origin = "https://appassets.androidplatform.net"
    private val tools = mapOf(
        "appearance" to AppearanceSettingsActivity::class.java, "schedule" to InspectionScheduleActivity::class.java,
        "calendar" to InspectionCalendarActivity::class.java, "fields" to FieldSettingsActivity::class.java,
        "watermark" to WatermarkMenuActivity::class.java, "cloud" to CloudBackupActivity::class.java,
        "backup" to SettingsBackupActivity::class.java, "privacy" to CapturePrivacySettingsActivity::class.java,
        "notifications" to NotificationSettingsActivity::class.java, "templates" to TemplateManagerActivity::class.java,
        "dataTools" to DataManagementActivity::class.java, "info" to AppInfoActivity::class.java
    )

    fun start(route: String) {
        view.settings.apply {
            javaScriptEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            blockNetworkLoads = true
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        }
        view.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(v: WebView, request: WebResourceRequest): WebResourceResponse {
                val uri = request.url
                if (uri.scheme != "https" || uri.authority != "appassets.androidplatform.net" || request.method != "GET")
                    return missing()
                return try {
                    when {
                        request.isForMainFrame && uri.path == "/index.html" -> response("text/html", html.toByteArray())
                        !request.isForMainFrame && uri.path == "/PretendardVariable.woff2" -> WebResourceResponse("font/woff2", null, host.assets.open("web/PretendardVariable.woff2"))
                        uri.path == "/state" -> response("application/json", state().toString().toByteArray())
                        uri.pathSegments.size == 2 && uri.pathSegments.first() == "photo" -> {
                            val post = uri.lastPathSegment?.toIntOrNull()?.let(dao::getById) ?: return missing()
                            val bitmap = PhotoThumbnails.decode(context, post.imageUri) ?: return missing()
                            val bytes = ByteArrayOutputStream()
                            try { bitmap.compress(Bitmap.CompressFormat.JPEG, 84, bytes) } finally { bitmap.recycle() }
                            response("image/jpeg", bytes.toByteArray())
                        }
                        else -> missing()
                    }
                } catch (_: Exception) { missing() }
            }

            override fun shouldOverrideUrlLoading(v: WebView, req: WebResourceRequest): Boolean {
                val uri = req.url
                if (req.isForMainFrame && uri.scheme == "https" && uri.authority == "appassets.androidplatform.net" &&
                    uri.path == "/index.html" && uri.fragment != null) return false
                if (req.isForMainFrame && req.hasGesture() && uri.scheme == "https" &&
                    uri.authority == "appassets.androidplatform.net" && uri.path == "/action")
                    act(uri)
                return true
            }
        }
        view.webChromeClient = object : WebChromeClient() {
            override fun onReceivedTitle(v: WebView, title: String?) {
                if (title == "Siteboard ready") {
                    ready = true
                    store.confirmed(html)
                }
            }
        }
        load(route)
        host.lifecycleScope.launch(Dispatchers.IO) {
            runCatching { WebScreenStore(context, "forms").fetch() }
        }
    }

    fun resume() {
        refresh()
        host.lifecycleScope.launch {
            val latest = withContext(Dispatchers.IO) {
                runCatching { store.fetch() }
                store.current()
            }
            val currentRoute = route()
            if (latest == html || currentRoute !in setOf("home", "settings") || !host.hasWindowFocus()) return@launch
            val currentGeneration = generation
            view.evaluateJavascript("!document.querySelector('dialog[open]') && !document.activeElement?.matches('input,textarea,select')") { idle ->
                if (idle == "true" && generation == currentGeneration && route() == currentRoute && host.hasWindowFocus()) {
                    html = latest
                    load(currentRoute, reload = true)
                }
            }
        }
    }

    private fun load(route: String, reload: Boolean = false) {
        lastRoute = route.takeIf { it.substringBefore('?') in setOf("home","sites","records","settings","tools","site","appearance","privacy","calendar","trash","recordForm") } ?: "home"
        val token = ++generation
        ready = false
        if (reload) view.reload() else view.loadUrl("$origin/index.html#$lastRoute")
        view.postDelayed({
            if (token == generation && !ready && !host.isDestroyed) {
                if (html != store.builtIn()) {
                    store.rejected(html)
                    html = store.fallback()
                    load(lastRoute)
                } else host.openClassic(MainActivity.TAB_HOME)
            }
        }, 15000)
    }

    fun route(): String = view.url?.substringAfter('#', lastRoute) ?: lastRoute
    fun refresh() { if (ready) view.evaluateJavascript("window.reloadWorkspace?.()", null) }
    fun back() {
        view.evaluateJavascript("(()=>{const d=document.querySelector('dialog[open]');if(d){d.close();return true}return false})()") { closed ->
            if (closed != "true") {
                if (view.canGoBack()) view.goBack() else if (route() != "home") homeRoute() else host.finish()
            }
        }
    }
    private fun homeRoute() { view.evaluateJavascript("location.replace('#home')",null) }
    fun dispose() { generation++; view.stopLoading(); view.destroy() }

    private fun response(type: String, bytes: ByteArray) = WebResourceResponse(type,
        if (type == "image/jpeg") null else "UTF-8", 200, "OK", mapOf(
            "Cache-Control" to "no-store", "X-Content-Type-Options" to "nosniff",
            "Content-Security-Policy" to "default-src 'none'; script-src 'unsafe-inline'; style-src 'unsafe-inline'; font-src 'self'; img-src 'self'; connect-src 'self'; frame-src 'none'; form-action 'none'; base-uri 'none'; worker-src 'none'"
        ), ByteArrayInputStream(bytes))

    private fun missing() = WebResourceResponse("text/plain","UTF-8",404,"Not found",emptyMap(),null)

    private fun state(): JSONObject {
        val posts = JSONArray()
        val activeFields = FieldDefManager.activeFields(context)
        val activeIds = activeFields.map { it.id }.toSet()
        val prefs = context.getSharedPreferences("SiteboardPrefs", Context.MODE_PRIVATE)
        val gpsEnabled = prefs.getBoolean("gps_enabled", false)
        dao.getAllPostsOnce().sortedByDescending { RecordDates.parse(it.date)?.time }.forEach { post ->
            val values = FieldDefManager.recordValues(post)
            val searchable = activeFields.filterNot { FieldDefManager.isBuiltIn(it.id) }.mapNotNull { values[it.id] }
            posts.put(JSONObject().put("id",post.id).put("site",post.title)
                .put("caption", if (FieldDefManager.ID_DESC in activeIds) RecordActions.caption(post) else post.title)
                .put("description", values[FieldDefManager.ID_DESC].orEmpty().takeIf { FieldDefManager.ID_DESC in activeIds }.orEmpty())
                .put("memo", values[FieldDefManager.ID_MEMO].orEmpty().takeIf { FieldDefManager.ID_MEMO in activeIds }.orEmpty())
                .put("fields", JSONArray(searchable))
                .put("date",post.date).put("location",post.detailLocation?.takeIf { FieldDefManager.ID_DETAIL_LOC in activeIds && it.isNotBlank() }
                    ?: RecordLocation.addressOrNull(post.location).takeIf { gpsEnabled }.orEmpty()))
        }
        val schedule = JSONArray()
        InspectionScheduleStore.getUpcoming(context,Int.MAX_VALUE).forEach {
            schedule.put(JSONObject().put("id",it.entry.id).put("site",it.entry.projectTitle)
                .put("note",it.entry.note).put("date",it.nextDateText))
        }
        val site = context.getSharedPreferences("SiteboardPrefs", Context.MODE_PRIVATE).getString("current_site","")
        val privacy = JSONObject()
        for (key in listOf("gps_enabled","privacy_blur_mode","pdf_multi_mode")) privacy.put(key,prefs.getBoolean(key,false))
        val trash = JSONArray()
        dao.trashedRecords().forEach { post ->
            trash.put(JSONObject().put("id", post.id).put("site", post.title)
                .put("caption", RecordActions.caption(post)).put("date", post.date))
        }
        return JSONObject().put("trash",trash).put("webFeatures",11).put("drafts", JSONArray(context.getSharedPreferences("record_drafts_v1", Context.MODE_PRIVATE).all.keys.toList())).put("privacy",privacy)
            .put("meta",ProjectMetaStore.exportStatusSummary(context)).put("posts",posts).put("schedule",schedule).put("mode",AppAppearance.current(context).key)
            .put("site",site)
            .put("systemDark", context.resources.configuration.isNightModeActiveCompat())
    }

    private fun act(uri: Uri) {
        val site = uri.getQueryParameter("site").orEmpty().take(1024)
        val action = uri.getQueryParameter("do") ?: return
        tools[action]?.let { host.startActivity(Intent(host,it)); return }
        when (action) {
            "studio" -> host.startActivity(Intent(host,StudioActivity::class.java).putExtra("site",site).putExtra("ids",uri.getQueryParameter("ids")))
            "saveTheme" -> AppearanceMode.values().find { it.key == uri.getQueryParameter("mode") }?.let {
                AppAppearance.select(context,it); refresh()
            }
            "setPrivacy" -> uri.getQueryParameter("field")?.takeIf { it in setOf("gps_enabled","privacy_blur_mode","pdf_multi_mode") }?.let {
                context.getSharedPreferences("SiteboardPrefs",Context.MODE_PRIVATE).edit().putBoolean(it,uri.getQueryParameter("value") == "true").apply(); refresh()
            }
            "projectOption" -> if (site.isNotBlank()) {
                val value = uri.getQueryParameter("value").orEmpty()
                when(uri.getQueryParameter("field")) {
                    "favorite" -> ProjectMetaStore.setFavorite(context,site,value == "true")
                    "status" -> if (value in ProjectMeta.ALL_STATUSES) ProjectMetaStore.setStatus(context,site,value)
                    "hour" -> value.toIntOrNull()?.takeIf { it in 0..23 }?.let { ProjectMetaStore.setReminderHour(context,site,it) }
                }
                SiteboardWidgetManager.refreshAll(context); refresh()
            }
            "compose" -> RecordActions.capture(host, site)
            "registerSite", "renameSite" -> editSiteName(if (action == "renameSite") site else null)
            "trashSite" -> if (site.isNotBlank()) {
                AlertDialog.Builder(host).setTitle("‘$site’ 현장을 삭제할까요?")
                    .setMessage("이 현장의 사진 기록은 휴지통으로 이동합니다. 현장 설정과 점검 일정은 삭제되며 사진 복구 시 되살아나지 않습니다.")
                    .setNegativeButton("취소", null).setPositiveButton("현장 삭제") { _, _ ->
                        host.lifecycleScope.launch {
                            withContext(Dispatchers.IO) { dao.trashSite(site, System.currentTimeMillis()) }
                            ProjectMetaStore.remove(context, site)
                            context.getSharedPreferences("record_drafts_v1", Context.MODE_PRIVATE).edit().remove(site).apply()
                            InspectionScheduleStore.getAll(context).filter { it.projectTitle == site }
                                .forEach { InspectionScheduleStore.delete(context, it.id) }
                            val prefs = context.getSharedPreferences("SiteboardPrefs", Context.MODE_PRIVATE)
                            if (prefs.getString("current_site", "") == site) prefs.edit().remove("current_site").apply()
                            homeRoute()
                            afterRecordChange("현장을 삭제했습니다.")
                        }
                    }.show()
            }
            "restoreRecord" -> uri.getQueryParameter("id")?.toIntOrNull()?.let { id ->
                host.lifecycleScope.launch {
                    val moved = withContext(Dispatchers.IO) { dao.restoreRecord(id) }
                    if (moved > 0) afterRecordChange("원래 현장으로 사진 기록을 복구했습니다.") else refresh()
                }
            }
            "projectPdf" -> if (site.isNotBlank()) pdfFlow.choose(site)
            "selectedPdf" -> {
                val ids = uri.getQueryParameter("ids")?.takeIf { it.length <= 2200 }
                    ?.split(',')?.mapNotNull { it.toIntOrNull()?.takeIf { id -> id > 0 } }?.distinct()
                val perPage = uri.getQueryParameter("perPage")?.toIntOrNull()
                if (ids != null && ids.size in 1..200 && (perPage == 2 || perPage == 4)) {
                    pdfFlow.chooseSelected(ids, perPage)
                }
            }
            "importSiteboardAlbum" -> galleryImport.scan(site.takeIf(String::isNotBlank))
            "importPhoto" -> RecordActions.capture(host, site, SubActivity.SOURCE_IMPORT_PHOTO)
            "camera", "gallery" -> RecordActions.capture(host,site,if(action=="camera") SubActivity.SOURCE_CAMERA else SubActivity.SOURCE_GALLERY)
            "select" -> { context.getSharedPreferences("SiteboardPrefs",Context.MODE_PRIVATE).edit().putString("current_site",site).apply(); refresh() }
            "site" -> if (site.isNotBlank()) RecordActions.openSite(host,site)
            "detail" -> uri.getQueryParameter("id")?.toIntOrNull()?.let { id ->
                host.lifecycleScope.launch { withContext(Dispatchers.IO) { dao.getById(id) }?.let { RecordActions.open(host,it) } }
            }
            "trashRecords" -> {
                val ids = uri.getQueryParameter("ids")?.split(',')?.map {
                    it.toIntOrNull()?.takeIf { id -> id > 0 } ?: return
                }?.distinct() ?: return
                if (ids.size !in 1..200) return
                AlertDialog.Builder(host)
                    .setTitle("기록 ${ids.size}건을 휴지통으로 옮길까요?")
                    .setMessage("기록 탭의 휴지통에서 복구할 수 있습니다.")
                    .setNegativeButton("취소", null)
                    .setPositiveButton("휴지통으로 이동") { _, _ ->
                        host.lifecycleScope.launch {
                            val moved = withContext(Dispatchers.IO) {
                                dao.trashRecords(ids, System.currentTimeMillis())
                            }
                            afterRecordChange("기록 ${moved}건을 휴지통으로 옮겼습니다.")
                        }
                    }.show()
            }
            "manageRecords" -> host.openClassic("records")
            "manageSites" -> host.startActivity(Intent(host,SitesActivity::class.java))
            "complete" -> uri.getQueryParameter("id")?.toLongOrNull()?.let(::complete)
            "csv" -> DataExportManager.showCsvExport(host, site.ifBlank { null })
        }
    }

    private fun editSiteName(old: String?) {
        val input = android.widget.EditText(host).apply {
            hint = "현장 이름"
            setSingleLine()
            filters = arrayOf(android.text.InputFilter.LengthFilter(1024))
            setText(old.orEmpty())
            selectAll()
        }
        val dialog = AlertDialog.Builder(host)
            .setTitle(if (old == null) "현장 등록" else "현장 이름 수정")
            .setView(input).setNegativeButton("취소", null).setPositiveButton("저장", null).show()
        val save = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
        save.setOnClickListener {
            val name = input.text.toString().trim()
            if (name.isBlank()) { input.error = "현장 이름을 입력하세요"; return@setOnClickListener }
            if (name == old) { dialog.dismiss(); return@setOnClickListener }
            save.isEnabled = false
            host.lifecycleScope.launch {
                try {
                    val duplicate = withContext(Dispatchers.IO) {
                        if (dao.hasSite(name) || ProjectMetaStore.contains(context, name)) true
                        else {
                            if (old == null) ProjectMetaStore.setStatus(context, name, ProjectMeta.STATUS_NORMAL)
                            else {
                                dao.renameSite(old, name, RecordDates.now())
                                ProjectMetaStore.rename(context, old, name)
                                InspectionScheduleStore.getAll(context).filter { it.projectTitle == old }
                                    .forEach { InspectionScheduleStore.save(context, it.copy(projectTitle = name)) }
                                RecordTemplateStore.getAll(context).filter { it.title == old }
                                    .forEach { RecordTemplateStore.save(context, it.copy(title = name)) }
                                val drafts = context.getSharedPreferences("record_drafts_v1", Context.MODE_PRIVATE)
                                drafts.getString(old, null)?.let {
                                    val draft = JSONObject(it)
                                    val fields = draft.optJSONObject("fields")
                                    if (fields?.optString(FieldDefManager.ID_TITLE) == old) fields.put(FieldDefManager.ID_TITLE, name)
                                    drafts.edit().remove(old).putString(name, draft.toString()).apply()
                                }
                                WidgetPreferences.renameProject(context, old, name)
                                val prefs = context.getSharedPreferences("SiteboardPrefs", Context.MODE_PRIVATE)
                                if (prefs.getString("current_site", "") == old) prefs.edit().putString("current_site", name).apply()
                            }
                            false
                        }
                    }
                    if (duplicate) input.error = "기존 기록 또는 휴지통에서 사용 중인 이름입니다."
                    else {
                        dialog.dismiss()
                        view.evaluateJavascript("location.replace(" + JSONObject.quote("#site?site=" + Uri.encode(name)) + ")", null)
                        afterRecordChange("현장을 저장했습니다.")
                    }
                } catch (e: Exception) {
                    Snackbar.make(view, "현장 저장 중 오류가 발생했습니다.", Snackbar.LENGTH_LONG).show()
                } finally { save.isEnabled = true }
            }
        }
    }

    private suspend fun afterRecordChange(message: String) {
        refresh()
        Snackbar.make(view, message, Snackbar.LENGTH_LONG).show()
        withContext(Dispatchers.IO) {
            AppDatabase.backupNow(context)
            SiteboardWidgetManager.refreshAll(context)
        }
    }

    private fun complete(id: Long) {
        val before = InspectionScheduleStore.getAll(context).find { it.id == id } ?: return
        fun changed() {
            refresh()
            host.lifecycleScope.launch(Dispatchers.IO) { SiteboardWidgetManager.refreshAll(context) }
        }
        AlertDialog.Builder(host).setTitle("점검을 완료할까요?").setMessage(before.projectTitle)
            .setNegativeButton("취소",null).setPositiveButton("완료") { _,_ ->
                if (InspectionScheduleStore.markCompleted(context,id) != null) {
                    changed()
                    Snackbar.make(view,"점검을 완료했습니다.",Snackbar.LENGTH_LONG).setAction("실행 취소") {
                        InspectionScheduleStore.save(context,before); changed()
                    }.show()
                }
            }.show()
    }
}

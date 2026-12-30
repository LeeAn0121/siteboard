package com.jongwook.siteboard

import android.content.Context
import android.util.Log
import com.google.android.gms.common.api.Scope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object CloudBackupManager {

    private const val PREFS_NAME = "SiteboardPrefs"
    private const val KEY_BACKUP_FOLDER_NAME = "cloud_backup_folder_name"
    private const val KEY_BACKUP_FOLDER_ID = "cloud_backup_folder_id"
    private const val DEFAULT_FOLDER_NAME = "SITEBOARD"
    private const val SETTINGS_FOLDER_NAME = "settings"
    private const val IMAGES_FOLDER_NAME = "images"
    val DRIVE_SCOPE = Scope("https://www.googleapis.com/auth/drive.file")

    private val backupLock = Mutex()

    data class DriveFile(
        val id: String,
        val name: String,
        val createdTime: String,
        val size: Long
    )

    data class BackupFolders(
        val rootId: String,
        val settingsId: String,
        val imagesId: String
    )

    // ── 백업 폴더 설정 ─────────────────────────────────────────────────────────
    fun getBackupFolderName(context: Context): String =
        prefs(context).getString(KEY_BACKUP_FOLDER_NAME, DEFAULT_FOLDER_NAME) ?: DEFAULT_FOLDER_NAME

    fun setBackupFolderName(context: Context, name: String) {
        prefs(context).edit()
            .putString(KEY_BACKUP_FOLDER_NAME, name.trim().ifEmpty { DEFAULT_FOLDER_NAME })
            .remove(KEY_BACKUP_FOLDER_ID) // 폴더명 변경 시 캐시 초기화
            .apply()
    }

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun triggerAutoBackup(context: Context) = DriveBackupWorker.changed(context)

    private fun digest(bytes: ByteArray) = java.security.MessageDigest.getInstance("SHA-256")
        .digest(bytes).joinToString("") { "%02x".format(it) }

    suspend fun backup(context: Context, token: String, automatic: Boolean,
                       progress: (Int, Int) -> Unit): BackupImages = backupLock.withLock {
        progress(0, 0)
        val posts = AppDatabase.getDatabase(context).postDao().getAllPostsOnce()
        val folders = findOrCreateBackupFolders(context, token)
        val images = uploadImages(context, token, folders.imagesId, posts, progress)
        val settings = SettingsBackupManager.buildSettingsBackupJson(context)
        val records = buildSiteListJson(images)
        val signature = digest((folders.settingsId + records +
            JSONObject(settings).getJSONObject("preferences").toString()).toByteArray())
        val state = DriveBackupWorker.prefs(context)
        val last = state.getString("snapshot", null)
        progress(images.driveIds.size, images.driveIds.size)
        if (automatic && last != null && state.getString("digest", null) == signature &&
            (posts.isEmpty() || findFileByName(token, "siteboard_sites_$last.json", folders.settingsId) != null) &&
            findFileByName(token, "siteboard_settings_$last.json", folders.settingsId) != null) {
            return@withLock images
        }
        val ts = SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(Date())
        // A snapshot becomes visible to readers only after its photos and settings are available.
        upload(token, "siteboard_settings_$ts.json", settings, folders.settingsId)
        progress(images.driveIds.size, images.driveIds.size)
        // Do not hide an existing backup with an empty database from a new installation.
        if (!automatic || posts.isNotEmpty()) upload(token, "siteboard_sites_$ts.json", records, folders.settingsId)
        state.edit().putString("digest", signature).putString("snapshot", ts).apply()
        images
    }

    private fun imageIndex(token: String, folder: String): MutableMap<String, String> {
        val result = mutableMapOf<String, String>()
        val q = java.net.URLEncoder.encode("'$folder' in parents and trashed=false and name contains 'sb_photo_'", "UTF-8")
        var page = ""
        do {
            val url = "https://www.googleapis.com/drive/v3/files?q=$q&fields=nextPageToken,files(id,name)&pageSize=1000" +
                if (page.isEmpty()) "" else "&pageToken=" + java.net.URLEncoder.encode(page, "UTF-8")
            val conn = java.net.URL(url).openConnection() as java.net.HttpURLConnection
            try {
                conn.connectTimeout = 15000
                conn.readTimeout = 30000
                conn.setRequestProperty("Authorization", "Bearer $token")
                if (conn.responseCode !in 200..299) throw java.io.IOException("Drive HTTP ${conn.responseCode}")
                val root = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
                val files = root.getJSONArray("files")
                for (i in 0 until files.length()) {
                    val file = files.getJSONObject(i)
                    result[file.getString("name")] = file.getString("id")
                }
                page = root.optString("nextPageToken")
            } finally { conn.disconnect() }
        } while (page.isNotEmpty())
        return result
    }

    suspend fun findOrCreateFolder(context: Context, token: String): String {
        val folderName = getBackupFolderName(context)
        return findFolder(token, folderName) ?: createFolderOnDrive(token, folderName)
    }

    private fun queryName(name: String) = name.replace("\\", "\\\\").replace("'", "\\'")

    private fun findFolder(token: String, name: String): String? {
        return findFolder(token, name, null)
    }

    private fun findFolder(token: String, name: String, parentFolderId: String?): String? {
        val query = buildString {
            append("name='${queryName(name)}' and mimeType='application/vnd.google-apps.folder' and trashed=false")
            if (parentFolderId != null) append(" and '$parentFolderId' in parents")
        }
        val q = java.net.URLEncoder.encode(
            query,
            "UTF-8"
        )
        val url = java.net.URL(
            "https://www.googleapis.com/drive/v3/files?q=$q&fields=files(id)&pageSize=1"
        )
        val conn = url.openConnection() as java.net.HttpURLConnection
        return try {
            conn.connectTimeout = 15_000
            conn.readTimeout = 15_000
            conn.setRequestProperty("Authorization", "Bearer $token")
            if (conn.responseCode !in 200..299) throw java.io.IOException("Drive HTTP ${conn.responseCode}")
            val files = JSONObject(conn.inputStream.bufferedReader().readText())
                .optJSONArray("files")
            if (files != null && files.length() > 0) files.getJSONObject(0).getString("id")
            else null
        } finally {
            conn.disconnect()
        }
    }

    suspend fun findOrCreateBackupFolders(context: Context, token: String): BackupFolders {
        val rootId = findOrCreateFolder(context, token)
        val settingsId = findFolder(token, SETTINGS_FOLDER_NAME, rootId)
            ?: createFolderOnDrive(token, SETTINGS_FOLDER_NAME, rootId)
        val imagesId = findFolder(token, IMAGES_FOLDER_NAME, rootId)
            ?: createFolderOnDrive(token, IMAGES_FOLDER_NAME, rootId)
        return BackupFolders(rootId = rootId, settingsId = settingsId, imagesId = imagesId)
    }

    fun findFileByName(token: String, name: String): String? {
        return findFileByName(token, name, null)
    }

    fun findFileByName(token: String, name: String, parentFolderId: String?): String? {
        val query = buildString {
            append("name='${queryName(name)}' and trashed=false")
            if (parentFolderId != null) append(" and '$parentFolderId' in parents")
        }
        val q = java.net.URLEncoder.encode(
            query,
            "UTF-8"
        )
        val url = java.net.URL(
            "https://www.googleapis.com/drive/v3/files?q=$q&fields=files(id)&pageSize=1"
        )
        val conn = url.openConnection() as java.net.HttpURLConnection
        return try {
            conn.connectTimeout = 15000
            conn.readTimeout = 30000
            conn.setRequestProperty("Authorization", "Bearer $token")
            if (conn.responseCode !in 200..299) throw java.io.IOException("Drive HTTP ${conn.responseCode}")
            val files = JSONObject(conn.inputStream.bufferedReader().readText())
                .optJSONArray("files")
            if (files != null && files.length() > 0) files.getJSONObject(0).getString("id")
            else null
        } finally {
            conn.disconnect()
        }
    }

    private fun createFolderOnDrive(token: String, name: String): String {
        return createFolderOnDrive(token, name, null)
    }

    private fun createFolderOnDrive(token: String, name: String, parentFolderId: String?): String {
        val url = java.net.URL("https://www.googleapis.com/drive/v3/files?fields=id")
        val conn = url.openConnection() as java.net.HttpURLConnection
        try {
            conn.requestMethod = "POST"
            conn.doOutput = true
            conn.connectTimeout = 15_000
            conn.readTimeout = 15_000
            conn.setRequestProperty("Authorization", "Bearer $token")
            conn.setRequestProperty("Content-Type", "application/json")
            val body = JSONObject().put("name", name).put("mimeType", "application/vnd.google-apps.folder")
                .apply { if (parentFolderId != null) put("parents", JSONArray().put(parentFolderId)) }.toString()
            conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            if (conn.responseCode !in 200..299) {
                val error = conn.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
                if (error.contains("storageQuotaExceeded")) throw java.io.IOException("storageQuotaExceeded")
                throw java.io.IOException("Drive HTTP ${conn.responseCode}")
            }
            return JSONObject(conn.inputStream.bufferedReader().readText()).getString("id")
        } finally {
            conn.disconnect()
        }
    }

    // ── Drive 파일 목록 조회 ──────────────────────────────────────────────────
    suspend fun listSiteBackups(context: Context, token: String): List<DriveFile> {
        val settingsFolderId = findOrCreateBackupFolders(context, token).settingsId
        val q = java.net.URLEncoder.encode(
            "name contains 'siteboard_sites_' and trashed=false and '$settingsFolderId' in parents",
            "UTF-8"
        )
        val url = java.net.URL(
            "https://www.googleapis.com/drive/v3/files" +
            "?q=$q" +
            "&orderBy=createdTime+desc" +
            "&fields=files(id,name,createdTime,size)" +
            "&pageSize=20"
        )
        val conn = url.openConnection() as java.net.HttpURLConnection
        try {
            conn.requestMethod = "GET"
            conn.connectTimeout = 15_000
            conn.readTimeout = 15_000
            conn.setRequestProperty("Authorization", "Bearer $token")
            if (conn.responseCode !in 200..299) throw Exception("HTTP ${conn.responseCode}")
            val root = JSONObject(conn.inputStream.bufferedReader().readText())
            val files = root.optJSONArray("files") ?: return emptyList()
            return (0 until files.length()).map { i ->
                val f = files.getJSONObject(i)
                DriveFile(
                    id = f.getString("id"),
                    name = f.getString("name"),
                    createdTime = f.optString("createdTime", ""),
                    size = f.optLong("size", 0L)
                )
            }
        } finally {
            conn.disconnect()
        }
    }

    suspend fun listSettingsBackups(context: Context, token: String): List<DriveFile> {
        val settingsFolderId = findOrCreateBackupFolders(context, token).settingsId
        val q = java.net.URLEncoder.encode(
            "name contains 'siteboard_settings_' and trashed=false and '$settingsFolderId' in parents",
            "UTF-8"
        )
        val url = java.net.URL(
            "https://www.googleapis.com/drive/v3/files" +
                "?q=$q" +
                "&orderBy=createdTime+desc" +
                "&fields=files(id,name,createdTime,size)" +
                "&pageSize=20"
        )
        val conn = url.openConnection() as java.net.HttpURLConnection
        try {
            conn.requestMethod = "GET"
            conn.connectTimeout = 15_000
            conn.readTimeout = 15_000
            conn.setRequestProperty("Authorization", "Bearer $token")
            if (conn.responseCode !in 200..299) throw Exception("HTTP ${conn.responseCode}")
            val root = JSONObject(conn.inputStream.bufferedReader().readText())
            val files = root.optJSONArray("files") ?: return emptyList()
            return (0 until files.length()).map { i ->
                val f = files.getJSONObject(i)
                DriveFile(
                    id = f.getString("id"),
                    name = f.getString("name"),
                    createdTime = f.optString("createdTime", ""),
                    size = f.optLong("size", 0L)
                )
            }
        } finally {
            conn.disconnect()
        }
    }

    suspend fun findLatestSettingsBackup(context: Context, token: String): DriveFile? =
        listSettingsBackups(context, token).firstOrNull()

    // ── Drive 파일 다운로드 (텍스트) ──────────────────────────────────────────
    suspend fun downloadFile(token: String, fileId: String): String {
        val url = java.net.URL(
            "https://www.googleapis.com/drive/v3/files/$fileId?alt=media"
        )
        val conn = url.openConnection() as java.net.HttpURLConnection
        try {
            conn.requestMethod = "GET"
            conn.connectTimeout = 15_000
            conn.readTimeout = 30_000
            conn.setRequestProperty("Authorization", "Bearer $token")
            if (conn.responseCode !in 200..299) throw Exception("HTTP ${conn.responseCode}")
            return conn.inputStream.bufferedReader().readText()
        } finally {
            conn.disconnect()
        }
    }

    // ── Drive 파일 다운로드 (바이너리) ────────────────────────────────────────
    private fun downloadFileBytes(token: String, fileId: String): ByteArray {
        val url = java.net.URL(
            "https://www.googleapis.com/drive/v3/files/$fileId?alt=media"
        )
        val conn = url.openConnection() as java.net.HttpURLConnection
        try {
            conn.requestMethod = "GET"
            conn.connectTimeout = 15_000
            conn.readTimeout = 60_000
            conn.setRequestProperty("Authorization", "Bearer $token")
            if (conn.responseCode !in 200..299) throw Exception("HTTP ${conn.responseCode}")
            return conn.inputStream.use { it.readBytes() }
        } finally {
            conn.disconnect()
        }
    }

    // ── 이미지 업로드 (postId → driveFileId 맵 반환) ─────────────────────────
    data class BackupImages(val posts: List<PostEntity>, val driveIds: Map<Int, String>, val missing: Int, val hashes: Map<Int, String> = emptyMap())

    private fun readBackupPhoto(context: Context, uri: String): ByteArray? {
        return try {
            context.contentResolver.openInputStream(android.net.Uri.parse(uri))?.use { it.readBytes() }
                ?.takeIf { it.isNotEmpty() }
        } catch (_: java.io.FileNotFoundException) {
            null
        } catch (e: RuntimeException) {
            // MediaProvider may wrap a missing item when passing the exception through Binder.
            if (e.cause is java.io.FileNotFoundException ||
                e.message.orEmpty().startsWith("java.io.FileNotFoundException:")) null else throw e
        }
    }

    fun uploadImages(
        context: Context,
        token: String,
        parentFolderId: String,
        posts: List<PostEntity> = AppDatabase.getDatabase(context).postDao().getAllPostsOnce(),
        onProgress: ((current: Int, total: Int) -> Unit)? = null
    ): BackupImages {
        val result = mutableMapOf<Int, String>()
        val hashes = mutableMapOf<Int, String>()
        val total = posts.count { it.imageUri.isNotEmpty() }
        val known = if (total > 0) imageIndex(token, parentFolderId) else mutableMapOf()
        var current = 0
        posts.forEach { post ->
            if (post.imageUri.isEmpty()) return@forEach
            onProgress?.invoke(current, total)
            val bytes = readBackupPhoto(context, post.imageUri)
            if (bytes != null) {
                hashes[post.id] = digest(bytes)
                val key = "sb_photo_${hashes[post.id]}.jpg"
                result[post.id] = known.getOrPut(key) {
                    uploadBinaryFile(token, key, "image/jpeg", bytes, parentFolderId)
                }
            }
            current++
            onProgress?.invoke(current, total)
        }
        return BackupImages(posts, result, total - result.size, hashes)
    }

    // ── 바이너리 파일 Drive 업로드 (이미지용) ────────────────────────────────
    private fun uploadBinaryFile(
        token: String,
        fileName: String,
        mimeType: String,
        data: ByteArray,
        parentFolderId: String
    ): String {
        val boundary = "sb_mp_bdry"
        val url = java.net.URL(
            "https://www.googleapis.com/upload/drive/v3/files?uploadType=multipart&fields=id"
        )
        val conn = url.openConnection() as java.net.HttpURLConnection
        try {
            conn.requestMethod = "POST"
            conn.doOutput = true
            conn.connectTimeout = 30_000
            conn.readTimeout = 60_000
            conn.setRequestProperty("Authorization", "Bearer $token")
            conn.setRequestProperty("Content-Type", "multipart/related; boundary=$boundary")
            val meta = """{"name":"$fileName","mimeType":"$mimeType","parents":["$parentFolderId"]}"""
            val header = ("--$boundary\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n" +
                "$meta\r\n--$boundary\r\nContent-Type: $mimeType\r\n\r\n").toByteArray(Charsets.UTF_8)
            val footer = "\r\n--$boundary--".toByteArray(Charsets.UTF_8)
            conn.outputStream.use { out ->
                out.write(header)
                out.write(data)
                out.write(footer)
            }
            if (conn.responseCode !in 200..299) {
                val error = conn.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
                if (error.contains("storageQuotaExceeded")) throw java.io.IOException("storageQuotaExceeded")
                throw java.io.IOException("Drive HTTP ${conn.responseCode}")
            }
            return JSONObject(conn.inputStream.bufferedReader().readText()).getString("id")
        } finally {
            conn.disconnect()
        }
    }

    // ── DB 복원 ───────────────────────────────────────────────────────────────
    suspend fun restoreFromJson(
        context: Context,
        json: String,
        token: String? = null
    ): Int {
        val arr = JSONArray(json)
        require(arr.length() > 0) { "빈 백업입니다. 현재 기록을 유지합니다." }
        val db = AppDatabase.getDatabase(context)
        val restored = mutableListOf<PostEntity>()
        var count = 0
        for (i in 0 until arr.length()) {
            val obj = arr.getJSONObject(i)
            var imageUri = obj.optString("imageUri", "")

            if (token != null && (imageUri.isNotBlank() || obj.optString("driveImageFileId").isNotBlank())) {
                val expected = obj.optString("driveImageSha256")
                val local = if (imageUri.startsWith("content://")) runCatching { readBackupPhoto(context, imageUri) }.getOrNull() else null
                if (local == null || (expected.isNotBlank() && digest(local) != expected)) {
                    val driveId = obj.optString("driveImageFileId")
                    require(driveId.isNotBlank()) { "사진이 누락돼 복원을 중단했습니다. 현재 기록을 유지합니다." }
                    imageUri = restoreImageFromDrive(context, token, driveId, "restore_${count}.jpg", expected)
                        ?: throw java.io.IOException("백업 사진을 확인할 수 없습니다. 현재 기록을 유지합니다.")
                }
            }

            restored.add(
                PostEntity(
                    title = obj.getString("title"),
                    description = obj.getString("description"),
                    location = obj.optString("location").ifEmpty { null },
                    imageUri = imageUri,
                    date = obj.getString("date"),
                    updatedAt = obj.optString("updatedAt", "").takeUnless { it.isBlank() || it == "null" },
                    detailLocation = obj.optString("detailLocation").ifEmpty { null },
                    memo = obj.optString("memo").ifEmpty { null },
                    originalUri = obj.optString("originalUri").ifEmpty { null },
                    originalFileName = obj.optString("originalFileName").ifEmpty { null },
                    extraFields = obj.optString("extraFields").ifEmpty { null }
                )
            )
            count++
        }
        db.runInTransaction {
            db.postDao().deleteActiveRecords()
            restored.forEach(db.postDao()::insert)
        }
        AppDatabase.backupNow(context)
        SiteboardWidgetManager.refreshAll(context)
        return count
    }

    private fun restoreImageFromDrive(
        context: Context,
        token: String,
        driveFileId: String,
        fileName: String,
        expected: String
    ): String? {
        return try {
            val bytes = downloadFileBytes(token, driveFileId)
            if (bytes.isEmpty() || (expected.isNotBlank() && digest(bytes) != expected)) return null
            saveImageToMediaStore(context, fileName, bytes)
        } catch (e: Exception) {
            Log.e("CloudBackup", "Image restore failed: ${e.message}")
            null
        }
    }

    private fun saveImageToMediaStore(
        context: Context,
        fileName: String,
        bytes: ByteArray
    ): String? {
        val resolver = context.contentResolver
        val cv = android.content.ContentValues().apply {
            put(android.provider.MediaStore.Images.Media.DISPLAY_NAME, fileName)
            put(android.provider.MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                put(android.provider.MediaStore.MediaColumns.RELATIVE_PATH, "Pictures/SITEBOARD")
                put(android.provider.MediaStore.MediaColumns.IS_PENDING, 1)
            }
        }
        val uri = resolver.insert(
            android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cv
        ) ?: return null
        resolver.openOutputStream(uri)?.use { it.write(bytes) }
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
            cv.clear()
            cv.put(android.provider.MediaStore.MediaColumns.IS_PENDING, 0)
            resolver.update(uri, cv, null, null)
        }
        return uri.toString()
    }

    // ── 내부 유틸 ─────────────────────────────────────────────────────────────
    fun upload(
        token: String,
        fileName: String,
        content: String,
        parentFolderId: String? = null
    ) {
        val boundary = "sb_mp_bdry"
        val url = java.net.URL(
            "https://www.googleapis.com/upload/drive/v3/files?uploadType=multipart"
        )
        val conn = url.openConnection() as java.net.HttpURLConnection
        try {
            conn.requestMethod = "POST"
            conn.doOutput = true
            conn.connectTimeout = 15_000
            conn.readTimeout = 30_000
            conn.setRequestProperty("Authorization", "Bearer $token")
            conn.setRequestProperty("Content-Type", "multipart/related; boundary=$boundary")
            val meta = if (parentFolderId != null)
                """{"name":"$fileName","mimeType":"application/json","parents":["$parentFolderId"]}"""
            else
                """{"name":"$fileName","mimeType":"application/json"}"""
            val body = "--$boundary\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n" +
                "$meta\r\n--$boundary\r\nContent-Type: application/json\r\n\r\n" +
                "$content\r\n--$boundary--"
            conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            if (code !in 200..299)
                throw Exception(conn.errorStream?.bufferedReader()?.readText() ?: "HTTP $code")
        } finally {
            conn.disconnect()
        }
    }

    fun deleteFile(token: String, fileId: String) {
        val url = java.net.URL("https://www.googleapis.com/drive/v3/files/$fileId")
        val conn = url.openConnection() as java.net.HttpURLConnection
        try {
            conn.requestMethod = "DELETE"
            conn.connectTimeout = 15_000
            conn.readTimeout = 15_000
            conn.setRequestProperty("Authorization", "Bearer $token")
            val code = conn.responseCode
            if (code !in 200..299 && code != 204) {
                throw Exception(conn.errorStream?.bufferedReader()?.readText() ?: "HTTP $code")
            }
        } finally {
            conn.disconnect()
        }
    }

    fun buildSiteListJson(images: BackupImages): String {
        val arr = JSONArray()
        images.posts.forEach { post ->
            arr.put(JSONObject().apply {
                put("title", post.title)
                put("description", post.description)
                put("location", post.location ?: "")
                put("date", post.date)
                put("updatedAt", post.updatedAt)
                put("detailLocation", post.detailLocation ?: "")
                put("memo", post.memo ?: "")
                put("imageUri", post.imageUri)
                put("originalUri", post.originalUri ?: "")
                put("originalFileName", post.originalFileName ?: "")
                put("extraFields", post.extraFields ?: "")
                put("driveImageSha256", images.hashes[post.id] ?: "")
                put("driveImageFileId", images.driveIds[post.id] ?: "")
            })
        }
        return arr.toString(2)
    }
}

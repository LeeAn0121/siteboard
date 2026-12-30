package com.jongwook.siteboard

import android.content.ContentUris
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal class GalleryRecordImport(
    private val host: AppCompatActivity,
    private val notify: (String) -> Unit
) {
    private val context = host.applicationContext
    private var job: Job? = null
    private var confirmation: AlertDialog? = null

    private data class Candidate(val uri: Uri, val site: String, val savedAt: Long)

    fun scan(site: String?) {
        if (job?.isActive == true || confirmation?.isShowing == true) return
        job = host.lifecycleScope.launch {
            val candidates = try {
                withContext(Dispatchers.IO) {
                    findCandidates(AppDatabase.getDatabase(context).postDao(), site)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                notify("SITEBOARD 앨범을 읽지 못했습니다.")
                return@launch
            }
            if (candidates.isEmpty()) {
                notify("SITEBOARD 앨범에 등록할 새 사진이 없습니다.")
                return@launch
            }
            if (host.isFinishing || host.isDestroyed) return@launch
            val counts = candidates.groupingBy { it.site }.eachCount().toSortedMap()
            val summary = counts.entries.joinToString("\n") { (name, count) -> "$name · ${count}장" }
            confirmation = AlertDialog.Builder(host)
                .setTitle("앨범 사진 ${candidates.size}장 등록")
                .setMessage("$summary\n\n파일명에서 확인한 현장명과 날짜로 기록을 만듭니다.")
                .setNegativeButton("취소", null)
                .setPositiveButton("기록으로 등록") { _, _ -> save(candidates) }
                .show()
        }
    }

    private fun findCandidates(dao: PostDao, scope: String?): List<Candidate> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return emptyList()
        val existing = recordedImageIds(dao)
        val knownSites = dao.activeRecordSites().toSet()
        val images = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        return context.contentResolver.query(
            images,
            arrayOf(MediaStore.Images.Media._ID, MediaStore.MediaColumns.DISPLAY_NAME),
            "${MediaStore.MediaColumns.RELATIVE_PATH} = ? AND ${MediaStore.MediaColumns.MIME_TYPE} = ? " +
                "AND ${MediaStore.MediaColumns.IS_PENDING} = 0 AND ${MediaStore.MediaColumns.SIZE} > 0",
            arrayOf("Pictures/SITEBOARD/", "image/jpeg"),
            null
        )?.use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    val id = cursor.getLong(0)
                    if (id in existing) continue
                    val match = filename.matchEntire(cursor.getString(1).orEmpty()) ?: continue
                    val savedAt = match.groupValues[2].toLong()
                    val name = match.groupValues[1]
                    val site = if (name.endsWith("_batch") && name !in knownSites) name.removeSuffix("_batch") else name
                    if (site.isBlank() || scope != null && scope != site) continue
                    add(Candidate(ContentUris.withAppendedId(images, id), site, savedAt))
                }
            }
        } ?: emptyList()
    }

    private fun save(candidates: List<Candidate>) {
        job = host.lifecycleScope.launch {
            val message = try {
                withContext(Dispatchers.IO) {
                    val db = AppDatabase.getDatabase(context)
                    val readable = candidates.filter { candidate ->
                        runCatching {
                            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                            context.contentResolver.openInputStream(candidate.uri)?.use {
                                BitmapFactory.decodeStream(it, null, bounds)
                            }
                            bounds.outWidth > 0 && bounds.outHeight > 0
                        }.getOrDefault(false)
                    }
                    val date = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT)
                    val count = db.runInTransaction<Int> {
                        val dao = db.postDao()
                        val existing = recordedImageIds(dao)
                        val fresh = readable.filter { imageId(it.uri) !in existing }.map { candidate ->
                            PostEntity(
                                title = candidate.site, description = "", location = null,
                                imageUri = candidate.uri.toString(), date = date.format(Date(candidate.savedAt))
                            )
                        }
                        if (fresh.isNotEmpty()) dao.insertAll(fresh)
                        fresh.size
                    }
                    if (count > 0) {
                        AppDatabase.backupToDownloads(context)
                        SiteboardWidgetManager.refreshAll(context)
                    }
                    val skipped = candidates.size - count
                    if (count == 0) "등록 가능한 새 사진이 없습니다."
                    else "${count}장의 사진을 기록으로 등록했습니다." +
                        if (skipped > 0) " ${skipped}장은 이미 등록됐거나 읽을 수 없어 제외했습니다." else ""
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                "앨범 사진을 등록하지 못했습니다."
            }
            notify(message)
        }
    }

    private fun recordedImageIds(dao: PostDao): Set<Long> =
        dao.recordImageReferences().mapNotNull { imageId(Uri.parse(it)) }.toSet()

    private fun imageId(uri: Uri): Long? =
        if (uri.authority == "media" && uri.pathSegments.drop(1).take(2) == listOf("images", "media"))
            uri.lastPathSegment?.toLongOrNull() else null

    private companion object {
        val filename = Regex("(.+)_([0-9]{13})(?: \\(\\d+\\))?\\.jpg", RegexOption.IGNORE_CASE)
    }
}

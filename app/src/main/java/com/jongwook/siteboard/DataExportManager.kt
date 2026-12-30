package com.jongwook.siteboard

import android.content.Context
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object DataExportManager {
    fun showCsvExport(host: FragmentActivity, selectedSite: String? = null) {
        host.lifecycleScope.launch {
            val sites = try {
                withContext(Dispatchers.IO) { AppDatabase.getDatabase(host).postDao().activeRecordSites() }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                Toast.makeText(host, "현장 목록을 불러오지 못했습니다.", Toast.LENGTH_LONG).show()
                return@launch
            }
            if (host.isFinishing || host.isDestroyed) return@launch
            val scopes = listOf<String?>(null) + sites
            var selected = scopes.indexOf(selectedSite)
            if (selected < 0) {
                Toast.makeText(host, "이 현장에 내보낼 기록이 없습니다.", Toast.LENGTH_SHORT).show()
                return@launch
            }
            val labels = scopes.map { if (it == null) "전체 현장" else "현장 · $it" }.toTypedArray()
            AlertDialog.Builder(host)
                .setTitle("기록 CSV 내보내기")
                .setSingleChoiceItems(labels, selected) { _, which -> selected = which }
                .setNegativeButton("취소", null)
                .setPositiveButton("내보내기") { _, _ ->
                    val site = scopes[selected]
                    host.lifecycleScope.launch {
                        val message = try {
                            val saved = withContext(Dispatchers.IO) { exportPostsToCsv(host.applicationContext, site) }
                            if (saved) "다운로드/SITEBOARD에 CSV를 저장했습니다."
                            else "내보낼 기록이 없습니다."
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            "CSV를 저장하지 못했습니다."
                        }
                        Toast.makeText(host, message, Toast.LENGTH_LONG).show()
                    }
                }.show()
        }
    }

    fun exportPostsToCsv(context: Context, site: String? = null): Boolean {
        val dao = AppDatabase.getDatabase(context).postDao()
        val posts = if (site == null) dao.getAllPostsOnce() else dao.siteRecords(site)
        if (posts.isEmpty()) return false
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(Date())
        val sitePart = site?.let { "${it.take(48)}_" }.orEmpty()
        DownloadsExport.write(context, "Siteboard_Data_$sitePart$stamp.csv", "text/csv") { stream ->
            val writer = stream.bufferedWriter(Charsets.UTF_8)
            val active = FieldDefManager.activeFields(context)
            fun writeRow(values: List<String>) {
                writer.append(values.joinToString(",") { "\"" + it.replace("\"", "\"\"") + "\"" })
                writer.append("\r\n")
            }
            writer.append('\uFEFF')
            writeRow(listOf("ID") + active.map { it.label } + listOf("위치(GPS)", "등록일", "마지막 수정일", "원본파일명"))
            for (post in posts) {
                val values = FieldDefManager.recordValues(post)
                writeRow(listOf(post.id.toString()) + active.map { values[it.id].orEmpty() } +
                    listOf(post.location.orEmpty(), post.date, post.updatedAt.orEmpty(), post.originalFileName.orEmpty()))
            }
            writer.flush()
        }
        return true
    }
}

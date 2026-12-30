package com.jongwook.siteboard

import android.app.DatePickerDialog
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Calendar
import java.util.Date

internal class ProjectPdfFlow(private val host: AppCompatActivity) {
    private var job: Job? = null

    fun choose(site: String) {
        if (job?.isActive == true) { notice("보고서를 준비하고 있습니다."); return }
        val today = RecordDates.key(Date())
        AlertDialog.Builder(host).setTitle("$site · PDF 내보내기")
            .setItems(arrayOf("오늘", "기간 선택", "전체 기록")) { _, index ->
                when (index) {
                    0 -> preview(site, today, today)
                    1 -> pickDay("시작일", null) { first ->
                        pickDay("종료일", first) { last -> preview(site, RecordDates.key(first), RecordDates.key(last)) }
                    }
                    else -> preview(site, null, null)
                }
            }.setNegativeButton("취소", null).show()
    }

    private fun pickDay(title: String, min: Date?, selected: (Date) -> Unit) {
        val day = Calendar.getInstance()
        if (min != null) day.time = min
        DatePickerDialog(host, { _, y, m, d ->
            day.clear()
            day.set(y, m, d)
            selected(day.time)
        }, day.get(Calendar.YEAR), day.get(Calendar.MONTH), day.get(Calendar.DAY_OF_MONTH)).apply {
            setTitle(title)
            if (min != null) datePicker.minDate = min.time
        }.show()
    }

    private fun preview(site: String, start: String?, end: String?) {
        val range = start?.let { if (it == end) it else "$it ~ $end" } ?: "전체 기간"
        confirm(range, null, site) {
            AppDatabase.getDatabase(host).postDao().siteRecords(site).filter {
                start == null || RecordDates.parse(it.date)?.let(RecordDates::key)?.let { day -> day >= start && day <= end!! } == true
            }
        }
    }

    fun chooseSelected(ids: List<Int>, perPage: Int) {
        confirm("선택한 기록", perPage, null) {
            val records = AppDatabase.getDatabase(host).postDao().recordsByIds(ids).associateBy { it.id }
            check(records.size == ids.size)
            ids.map(records::getValue)
        }
    }

    private fun confirm(
        range: String,
        perPage: Int?,
        site: String?,
        load: () -> List<PostEntity>
    ) {
        if (job?.isActive == true) { notice("보고서를 준비하고 있습니다."); return }
        job = host.lifecycleScope.launch {
            try {
                val (posts, missing) = withContext(Dispatchers.IO) {
                    val records = load()
                    val unavailable = records.filter { post ->
                        !runCatching {
                            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                            host.contentResolver.openInputStream(Uri.parse(post.imageUri)).use {
                                BitmapFactory.decodeStream(it, null, bounds)
                            }
                            bounds.outWidth > 0 && bounds.outHeight > 0
                        }.getOrDefault(false)
                    }
                    records to unavailable
                }
                val title = site ?: posts.map { it.title }.distinct().singleOrNull() ?: "선택한 현장 기록"
                val layout = perPage?.let { " · A4 페이지당 ${it}장" }.orEmpty()
                val summary = "$range$layout\n기록 ${posts.size}건 · 불러올 수 없는 사진 ${missing.size}장"
                AlertDialog.Builder(host).setTitle("$title · 내보내기 확인").setMessage(summary)
                    .setNegativeButton("닫기", null).apply {
                        if (posts.isNotEmpty()) {
                            if (perPage == null) setPositiveButton("페이지 배치 선택") { _, _ -> chooseLayout(title, posts) }
                            else setPositiveButton("PDF 만들기") { _, _ -> export(title, posts, perPage) }
                        }
                        if (missing.isNotEmpty()) setNeutralButton("누락 기록 확인") { _, _ ->
                            AlertDialog.Builder(host).setTitle("사진을 확인할 기록")
                                .setItems(missing.map { "${it.date} · ${RecordActions.caption(it)}" }.toTypedArray()) { _, i ->
                                    RecordActions.open(host, missing[i])
                                }.setNegativeButton("닫기", null).show()
                        }
                    }.show()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                if (!host.isDestroyed) notice("기록을 다시 불러온 다음 내보내기를 시도하세요.")
            }
        }
    }

    private fun chooseLayout(site: String, records: List<PostEntity>) {
        var photosPerPage = 2
        AlertDialog.Builder(host)
            .setTitle("A4 사진대지 배치")
            .setSingleChoiceItems(arrayOf("페이지당 2장 · 세로 배치", "페이지당 4장 · 2열 배치"), 0) { _, index ->
                photosPerPage = if (index == 0) 2 else 4
            }
            .setPositiveButton("PDF 만들기") { _, _ -> export(site, records, photosPerPage) }
            .setNegativeButton("취소", null)
            .show()
    }

    private fun export(site: String, records: List<PostEntity>, photosPerPage: Int) {
        if (job?.isActive == true) return
        notice("PDF를 만들고 있습니다.")
        job = host.lifecycleScope.launch {
            try {
                val uri = withContext(Dispatchers.IO) { SiteboardPdfExporter.exportProjectPdf(host, site, records, photosPerPage) }
                AlertDialog.Builder(host).setTitle("PDF 저장 완료").setMessage("다운로드/SITEBOARD")
                    .setPositiveButton("PDF 열기") { _, _ -> open(uri, false) }
                    .setNeutralButton("공유") { _, _ -> open(uri, true) }.setNegativeButton("닫기", null).show()
            } catch (e: Exception) { if (!host.isDestroyed) notice("PDF를 저장할 수 없습니다.") }
        }
    }

    private fun open(uri: Uri, share: Boolean) {
        val intent = if (share) Intent(Intent.ACTION_SEND).apply {
            type = "application/pdf"; putExtra(Intent.EXTRA_STREAM, uri)
        } else Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/pdf")
        intent.clipData = android.content.ClipData.newRawUri("PDF", uri)
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        try { host.startActivity(if (share) Intent.createChooser(intent, "PDF 공유") else intent) }
        catch (_: android.content.ActivityNotFoundException) { notice("PDF를 처리할 앱이 없습니다.") }
    }

    private fun notice(message: String) = Toast.makeText(host, message, Toast.LENGTH_SHORT).show()
}

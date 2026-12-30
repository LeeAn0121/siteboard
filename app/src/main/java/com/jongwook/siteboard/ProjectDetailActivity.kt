package com.jongwook.siteboard

import android.graphics.Color
import android.text.format.DateFormat
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.pdf.PdfDocument
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import com.google.android.material.snackbar.Snackbar
import com.jongwook.siteboard.databinding.ActivityProjectDetailBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class ProjectDetailActivity : SiteboardActivity() {
    private lateinit var binding: ActivityProjectDetailBinding
    private lateinit var postAdapter: PostAdapter
    private lateinit var db: AppDatabase
    private var projectPosts: List<PostEntity> = emptyList()
    private lateinit var projectTitle: String

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityProjectDetailBinding.inflate(layoutInflater)
        setContentView(binding.root)

        // 시스템 상단바 간격 처리
        ViewCompat.setOnApplyWindowInsetsListener(binding.layoutTop) { v, insets ->
            val sb = insets.getInsets(WindowInsetsCompat.Type.statusBars())
            v.updatePadding(top = sb.top + (8 * resources.displayMetrics.density).toInt())
            insets
        }

        projectTitle = intent.getStringExtra("PROJECT_TITLE") ?: "알 수 없는 현장"
        binding.tvProjectTitle.text = projectTitle
        binding.btnExportProjectPdf.setOnClickListener {
            if (projectPosts.isEmpty()) {
                Toast.makeText(this, "내보낼 기록이 없습니다.", Toast.LENGTH_SHORT).show()
            } else {
                pdfFlow.choose(projectTitle)
            }
        }
        binding.btnAddRecord.setOnClickListener {
            startActivity(android.content.Intent(this, SubActivity::class.java)
                .putExtra(SubActivity.EXTRA_PREFILL_TITLE, projectTitle)
                .putExtra(SubActivity.EXTRA_SOURCE, SubActivity.SOURCE_CAMERA))
        }
        binding.btnProjectMore.setOnClickListener {
            val meta = ProjectMetaStore.get(this, projectTitle)
            val actions = arrayOf(if (meta.favorite) "즐겨찾기 해제" else "즐겨찾기에 추가", "현장 상태 변경 · ${meta.status}", "알림 시간 · ${meta.reminderHour}시")
            androidx.appcompat.app.AlertDialog.Builder(this).setTitle("현장 관리").setItems(actions) { _, which ->
                when (which) { 0 -> toggleFavorite(); 1 -> openStatusDialog(); 2 -> openReminderHourDialog() }
            }.setNegativeButton("닫기", null).show()
        }

        // 2. 뒤로가기 버튼 동작
        binding.btnBack.setOnClickListener { finish() }

        // 3. 종욱님의 PostAdapter 재활용! (격자 세팅)
        // 💡 어댑터가 요구하는 필수 파라미터(콜백)를 넣어줍니다.
        postAdapter = PostAdapter(onSelectionChanged = { }, selectionEnabled = false, onStatusChanged = { renderProjectMeta() })
        binding.rvProjectPosts.layoutManager = GridLayoutManager(this, 2)
        binding.rvProjectPosts.adapter = postAdapter

        // 4. DB에서 해당 프로젝트명과 일치하는 데이터만 걸러서 보여주기
        db = AppDatabase.getDatabase(this)
        lifecycleScope.launch {
            db.postDao().getAllPosts().collect { allPosts ->
                // 전체 데이터 중 제목이 클릭한 프로젝트명과 똑같은 것만 필터링!
                projectPosts = allPosts.filter { it.title == projectTitle }.sortedByDescending { it.id }
                postAdapter.submitList(projectPosts)

                binding.tvProjectMeta.text = "기록 ${projectPosts.size}개"
                val recentPost = projectPosts.firstOrNull()
                binding.tvProjectSubMeta.text = if (recentPost == null) {
                    "아직 저장된 기록이 없습니다."
                } else {
                    "최근 기록 ${recentPost.date} · ${
                        recentPost.detailLocation?.takeIf { it.isNotBlank() }
                            ?: recentPost.location?.takeIf { it.isNotBlank() }
                            ?: "위치 미입력"
                    }"
                }
                renderProjectMeta()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (::postAdapter.isInitialized) postAdapter.notifyDataSetChanged()
        if (::projectTitle.isInitialized) renderProjectMeta()
    }

    private fun renderProjectMeta() {
        val meta = ProjectMetaStore.get(this, projectTitle)
        binding.tvProjectMeta.text = buildList {
            add("기록 ${projectPosts.size}개")
            add(meta.status)
            if (meta.favorite) add("즐겨찾기")
        }.joinToString(" · ")
    }

    private fun toggleFavorite() {
        val meta = ProjectMetaStore.get(this, projectTitle)
        ProjectMetaStore.setFavorite(this, projectTitle, !meta.favorite)
        renderProjectMeta()
        SiteboardWidgetManager.refreshAll(applicationContext)
    }

    private fun openStatusDialog() {
        val statuses = ProjectMeta.ALL_STATUSES.toTypedArray()
        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle("현장 상태")
            .setItems(statuses) { _, which ->
                ProjectMetaStore.setStatus(this, projectTitle, statuses[which])
                renderProjectMeta()
                SiteboardWidgetManager.refreshAll(applicationContext)
            }
            .show()
    }

    private fun openReminderHourDialog() {
        val hours = (6..21).map { "${it}시" }.toTypedArray()
        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle("현장별 알림 시간")
            .setItems(hours) { _, which ->
                ProjectMetaStore.setReminderHour(this, projectTitle, which + 6)
                renderProjectMeta()
            }
            .show()
    }

    private val pdfFlow by lazy { ProjectPdfFlow(this) }
}

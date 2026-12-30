package com.jongwook.siteboard

import android.content.Intent
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.pdf.PdfDocument
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.animation.AnimationUtils
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updateLayoutParams
import androidx.core.view.updatePadding
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.GridLayoutManager
import androidx.transition.AutoTransition
import androidx.transition.TransitionManager
import com.google.android.material.chip.Chip
import com.google.android.material.snackbar.Snackbar
import com.jongwook.siteboard.databinding.FragmentHomeBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class HomeFragment : Fragment() {
    private var _binding: FragmentHomeBinding? = null
    private val binding get() = _binding!!

    private lateinit var postAdapter: PostAdapter
    private lateinit var db: AppDatabase
    private var allPosts: List<PostEntity> = emptyList()
    private var filteredPosts: List<PostEntity> = emptyList()
    private var currentFilter = HomeFilter.ALL
    private var currentSort = HomeSort.RECENT
    private var isFilterExpanded = false

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentHomeBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        savedInstanceState?.let { state ->
            currentFilter = runCatching { HomeFilter.valueOf(state.getString("filter").orEmpty()) }.getOrDefault(HomeFilter.ALL)
            currentSort = runCatching { HomeSort.valueOf(state.getString("sort").orEmpty()) }.getOrDefault(HomeSort.RECENT)
            isFilterExpanded = state.getBoolean("filters_expanded")
        }

        ViewCompat.setOnApplyWindowInsetsListener(binding.layoutTop) { v, insets ->
            val statusBars = insets.getInsets(WindowInsetsCompat.Type.statusBars())
            v.updatePadding(top = statusBars.top + (20 * resources.displayMetrics.density).toInt())
            insets
        }
        ViewCompat.setOnApplyWindowInsetsListener(binding.layoutSelectionMode) { v, insets ->
            val statusBars = insets.getInsets(WindowInsetsCompat.Type.statusBars())
            v.updateLayoutParams<ViewGroup.MarginLayoutParams> {
                topMargin = statusBars.top + (10 * resources.displayMetrics.density).toInt()
            }
            insets
        }

        db = AppDatabase.getDatabase(requireContext())
        postAdapter = PostAdapter { updateSelectionUi(it) }

        binding.rvPostList.layoutManager = GridLayoutManager(requireContext(), 2)
        binding.rvPostList.adapter = postAdapter
        binding.rvPostList.layoutAnimation =
            AnimationUtils.loadLayoutAnimation(requireContext(), R.anim.layout_rise_stagger)

        binding.btnOpenSub.bringToFront()
        binding.btnOpenSub.setOnClickListener {
            openSubActivity()
        }
        binding.btnExportPdf.setOnClickListener {
            if (filteredPosts.isEmpty()) {
                Toast.makeText(requireContext(), "추출할 현장 기록이 없습니다.", Toast.LENGTH_SHORT).show()
            } else {
                exportToPdf()
            }
        }
        binding.btnClearSearch.setOnClickListener { binding.etSearch.text?.clear() }
        binding.etSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                binding.btnClearSearch.visibility = if (s.isNullOrEmpty()) View.GONE else View.VISIBLE
                applyFilters()
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })

        binding.btnCancelSelection.setOnClickListener { postAdapter.exitSelectionMode() }
        binding.btnSelectAll.setOnClickListener { postAdapter.toggleSelectAll(filteredPosts) }
        binding.btnDeleteSelected.setOnClickListener { confirmDeleteSelected() }

        setupFilterChips()
        setupSortControls()
        setupFilterPanel()

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                postAdapter.notifyDataSetChanged()
                db.postDao().getAllPosts().collect { postList ->
                    allPosts = postList
                    applyFilters()
                }
            }
        }
    }

    private fun setupFilterPanel() {
        binding.layoutFilterHeader.setOnClickListener {
            isFilterExpanded = !isFilterExpanded
            renderFilterPanel()
        }
        renderFilterPanel()
    }

    private fun setupFilterChips() {
        binding.chipFilterAll.setOnClickListener { setFilter(HomeFilter.ALL) }
        binding.chipFilterFavorite.setOnClickListener { setFilter(HomeFilter.FAVORITE) }
        setFilter(currentFilter)
    }

    private fun setupSortControls() {
        binding.toggleSort.check(when (currentSort) {
            HomeSort.NAME -> R.id.btnSortName
            HomeSort.OLDEST -> R.id.btnSortOldest
            else -> R.id.btnSortRecent
        })
        binding.toggleSort.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (!isChecked) return@addOnButtonCheckedListener
            currentSort = when (checkedId) {
                R.id.btnSortName -> HomeSort.NAME
                R.id.btnSortOldest -> HomeSort.OLDEST
                else -> HomeSort.RECENT
            }
            applyFilters()
        }
    }

    private fun setFilter(filter: HomeFilter) {
        currentFilter = filter
        updateChipState(binding.chipFilterAll, filter == HomeFilter.ALL)
        updateChipState(binding.chipFilterFavorite, filter == HomeFilter.FAVORITE)
        applyFilters()
    }

    private fun updateChipState(chip: Chip, checked: Boolean) {
        chip.isChecked = checked
        val bgColor = if (checked) R.color.orange_primary else R.color.surface_dark
        val textColor = if (checked) R.color.bg_dark else R.color.text_primary
        chip.chipBackgroundColor = android.content.res.ColorStateList.valueOf(AppAppearance.color(chip.context, bgColor))
        chip.setTextColor(AppAppearance.color(requireContext(), textColor))
    }

    private fun renderFilterPanel() {
        TransitionManager.beginDelayedTransition(binding.layoutTop, AutoTransition().apply {
            duration = 220
        })
        binding.layoutFilterContent.visibility = if (isFilterExpanded) View.VISIBLE else View.GONE
        binding.tvFilterToggle.setText(when {
            isFilterExpanded -> R.string.filter_close
            currentFilter != HomeFilter.ALL -> R.string.filter_active
            else -> R.string.filter_open
        })
        binding.layoutFilterHeader.contentDescription = getString(R.string.filter_label) + ", " + binding.tvFilterToggle.text
    }

    private fun applyFilters() {
        val query = binding.etSearch.text?.toString()?.trim().orEmpty()
        val searchFiltered = allPosts.filter { post ->
            query.isBlank() ||
                post.title.contains(query, ignoreCase = true) ||
                post.description.contains(query, ignoreCase = true) ||
                (post.location?.contains(query, ignoreCase = true) == true) ||
                (post.detailLocation?.contains(query, ignoreCase = true) == true) ||
                (post.memo?.contains(query, ignoreCase = true) == true) ||
                post.date.contains(query, ignoreCase = true)
        }

        val filterApplied = searchFiltered.filter { post ->
            when (currentFilter) {
                HomeFilter.ALL -> true
                HomeFilter.FAVORITE -> ProjectMetaStore.get(context = requireContext(), projectTitle = post.title).favorite
            }
        }

        filteredPosts = when (currentSort) {
            HomeSort.RECENT -> filterApplied.sortedByDescending { it.id }
            HomeSort.NAME -> filterApplied.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.title })
            HomeSort.OLDEST -> filterApplied.sortedBy { it.id }
        }

        postAdapter.syncSelection(filteredPosts)
        postAdapter.submitList(filteredPosts)

        val isEmpty = filteredPosts.isEmpty()
        binding.btnOpenSub.visibility = if (isEmpty || postAdapter.isSelectionMode) View.GONE else View.VISIBLE
        binding.layoutEmpty.visibility = if (isEmpty) View.VISIBLE else View.GONE
        binding.rvPostList.visibility = if (isEmpty) View.GONE else View.VISIBLE
        renderEmptyState(isEmpty, query)
        binding.tvFilterToggle.setText(when {
            isFilterExpanded -> R.string.filter_close
            currentFilter != HomeFilter.ALL -> R.string.filter_active
            else -> R.string.filter_open
        })
        binding.layoutFilterHeader.contentDescription = getString(R.string.filter_label) + ", " + binding.tvFilterToggle.text
        binding.tvResultSummary.text =
            getString(R.string.records_summary, filteredPosts.size, currentSort.label)
    }

    private fun renderEmptyState(isEmpty: Boolean, query: String) {
        if (!isEmpty) return
        val hasQuery = query.isNotBlank()
        val hasFilter = currentFilter != HomeFilter.ALL
        binding.tvEmptyTitle.setText(when {
            hasQuery -> R.string.search_empty_title
            hasFilter -> R.string.favorite_empty_title
            else -> R.string.first_record_title
        })
        binding.tvEmptyDescription.setText(when {
            hasQuery -> R.string.search_empty_desc
            hasFilter -> R.string.favorite_empty_desc
            else -> R.string.first_record_desc
        })
        binding.btnEmptyAction.setText(if (hasQuery || hasFilter) R.string.reset_filters else R.string.empty_action_add)
        binding.btnEmptyAction.setOnClickListener {
            if (hasQuery || hasFilter) {
                binding.etSearch.text?.clear()
                setFilter(HomeFilter.ALL)
            } else { openSubActivity() }
        }
    }

    private fun updateSelectionUi(selectedCount: Int) {
        if (selectedCount > 0) {
            binding.layoutSelectionMode.visibility = View.VISIBLE
            binding.layoutTop.visibility = View.INVISIBLE
            binding.btnOpenSub.visibility = View.GONE
            binding.tvSelectedCount.text = "${selectedCount}개 선택됨"
            binding.btnSelectAll.text = if (selectedCount == filteredPosts.size && filteredPosts.isNotEmpty()) "해제" else "전체"
        } else {
            binding.layoutSelectionMode.visibility = View.GONE
            binding.layoutTop.visibility = View.VISIBLE
            binding.btnOpenSub.visibility = if (filteredPosts.isEmpty()) View.GONE else View.VISIBLE
        }
    }

    private fun confirmDeleteSelected() {
        val postsToDelete = postAdapter.selectedItems.toList()
        if (postsToDelete.isEmpty()) return

        val dialog = android.app.AlertDialog.Builder(requireContext())
            .setTitle("일괄 삭제")
            .setMessage("선택한 ${postsToDelete.size}개의 사진 기록을 휴지통으로 옮길까요? 설정에서 복구할 수 있습니다.")
            .setPositiveButton("삭제") { _, _ ->
                viewLifecycleOwner.lifecycleScope.launch(Dispatchers.IO) {
                    val ids = postsToDelete.map { it.id }
                    val moved = db.runInTransaction<Int> {
                        ids.chunked(500).sumOf { db.postDao().trashRecords(it, System.currentTimeMillis()) }
                    }
                    AppDatabase.backupNow(requireContext().applicationContext)
                    SiteboardWidgetManager.refreshAll(requireContext().applicationContext)
                    withContext(Dispatchers.Main) {
                        postAdapter.exitSelectionMode()
                        Toast.makeText(requireContext(), "${moved}개를 휴지통으로 옮겼습니다.", Toast.LENGTH_SHORT).show()
                    }
                }
            }
            .setNegativeButton("취소", null)
            .create()

        dialog.setOnShowListener {
            val accentColor = AppAppearance.color(requireContext(), R.color.orange_primary)
            dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE)?.setTextColor(accentColor)
            dialog.getButton(android.app.AlertDialog.BUTTON_NEGATIVE)?.setTextColor(accentColor)
        }
        dialog.show()
    }

    private fun exportToPdf() {
        Toast.makeText(requireContext(), "PDF 보고서를 생성 중입니다. 잠시만 기다려주세요...", Toast.LENGTH_LONG).show()

        val posts = filteredPosts.toList()
        viewLifecycleOwner.lifecycleScope.launch(Dispatchers.IO) {
            try {
                val context = requireContext().applicationContext
                SiteboardPdfExporter.exportProjectPdf(context, "사진 기록", posts)
                val siteboardDir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "SITEBOARD")

                withContext(Dispatchers.Main) {
                    val snackbar = Snackbar.make(requireView(), "PDF 보고서가 저장되었습니다! 📄", Snackbar.LENGTH_LONG)
                    snackbar.setAction("폴더 열기") { openSiteboardFolder(siteboardDir) }
                    snackbar.setActionTextColor(AppAppearance.color(requireContext(), R.color.orange_primary))
                    snackbar.show()
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    Toast.makeText(requireContext(), "PDF 생성 실패: ${e.message}", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun loadBitmap(imageUri: String): android.graphics.Bitmap? {
        return if (imageUri.startsWith("content://") || imageUri.startsWith("file://")) {
            val uri = android.net.Uri.parse(imageUri)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                ImageDecoder.decodeBitmap(ImageDecoder.createSource(requireContext().contentResolver, uri)) { decoder, _, _ ->
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                }
            } else {
                @Suppress("DEPRECATION")
                MediaStore.Images.Media.getBitmap(requireContext().contentResolver, uri)
            }
        } else {
            android.graphics.BitmapFactory.decodeFile(imageUri)
        }
    }

    private fun openSiteboardFolder(siteboardDir: File) {
        var isOpened = false
        if (siteboardDir.exists()) {
            try {
                val intent = Intent("samsung.myfiles.intent.action.LAUNCH_MY_FILES")
                intent.putExtra("samsung.myfiles.intent.extra.START_PATH", siteboardDir.absolutePath)
                intent.flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
                if (intent.resolveActivity(requireContext().packageManager) != null) {
                    startActivity(intent)
                    isOpened = true
                }
            } catch (_: Exception) {
                isOpened = false
            }
        }

        if (!isOpened) {
            try {
                val fallbackIntent = Intent(android.app.DownloadManager.ACTION_VIEW_DOWNLOADS)
                fallbackIntent.flags = Intent.FLAG_ACTIVITY_NEW_TASK
                startActivity(fallbackIntent)
                Toast.makeText(requireContext(), "목록에서 [SITEBOARD] 폴더를 확인하세요.", Toast.LENGTH_SHORT).show()
            } catch (_: Exception) {
                Toast.makeText(requireContext(), "파일 관리자 앱을 찾을 수 없습니다.", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun openSubActivity() {
        startActivity(Intent(requireContext(), SubActivity::class.java))
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("filter", currentFilter.name)
        outState.putString("sort", currentSort.name)
        outState.putBoolean("filters_expanded", isFilterExpanded)
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}

private enum class HomeFilter(val label: String) {
    ALL("전체"),
    FAVORITE("즐겨찾기")
}

private enum class HomeSort(val label: String) {
    RECENT("최신순"),
    NAME("이름순"),
    OLDEST("오래된순")
}

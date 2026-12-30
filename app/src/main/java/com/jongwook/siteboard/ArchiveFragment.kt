package com.jongwook.siteboard

import android.content.Intent
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.appcompat.app.AlertDialog
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.ConcatAdapter
import androidx.recyclerview.widget.LinearLayoutManager
import com.jongwook.siteboard.databinding.FragmentArchiveBinding
import kotlinx.coroutines.launch

/** Site workspace: resume a job, add a photo, or open its history. */
class ArchiveFragment : Fragment() {
    private var _binding: FragmentArchiveBinding? = null
    private val binding get() = _binding!!
    private lateinit var projectAdapter: ArchiveProjectAdapter
    private lateinit var headerAdapter: WorkspaceHeaderAdapter
    private var projects = emptyList<ProjectSummary>()
    private var currentFilter = "ALL"
    private var sort = 0
    private var loaded = false
    private val recent get() = projects.maxByOrNull { it.recentPostId }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentArchiveBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        currentFilter = savedInstanceState?.getString("filter") ?: arguments?.getString(ARG_INITIAL_FILTER) ?: "ALL"
        sort = savedInstanceState?.getInt("sort") ?: 0
        ViewCompat.setOnApplyWindowInsetsListener(binding.layoutHeader) { v, insets ->
            v.updatePadding(top = insets.getInsets(WindowInsetsCompat.Type.statusBars()).top + (16 * resources.displayMetrics.density).toInt())
            insets
        }
        projectAdapter = ArchiveProjectAdapter(
            onOpenProject = { openProject(it) },
            onAddRecord = { capture(it.title, SubActivity.SOURCE_CAMERA) }
        )
        projectAdapter.stateRestorationPolicy = androidx.recyclerview.widget.RecyclerView.Adapter.StateRestorationPolicy.PREVENT_WHEN_EMPTY
        headerAdapter = WorkspaceHeaderAdapter(
            onCapture = { capture(null, it, true) },
            onContinue = { capture(recent?.title, SubActivity.SOURCE_CAMERA) },
            onDetails = { recent?.let(::openProject) },
            onFilter = { currentFilter = it; render() },
            onSort = { showSort() },
            onReset = { binding.etSearch.text.clear(); currentFilter = "ALL"; render() }
        )
        binding.rvProjects.layoutManager = LinearLayoutManager(requireContext())
        binding.rvProjects.adapter = ConcatAdapter(headerAdapter, projectAdapter)
        binding.btnNewSite.setOnClickListener { capture(null, null, true) }
        binding.etSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun afterTextChanged(s: Editable?) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = render()
        })
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                AppDatabase.getDatabase(requireContext()).postDao().getAllPosts().collect { posts ->
                    projects = posts.groupBy { it.title }.map { (title, items) ->
                        val latest = items.maxBy { it.id }
                        val meta = ProjectMetaStore.get(requireContext(), title)
                        ProjectSummary(title, items.size, latest.date,
                            latest.detailLocation?.takeIf(String::isNotBlank) ?: latest.location.orEmpty(),
                            latest.id, items.sortedByDescending { it.id }, meta.favorite, meta.status)
                    }
                    loaded = true
                    render()
                }
            }
        }
    }

    private fun capture(title: String?, source: String?, newSite: Boolean = false) {
        startActivity(Intent(requireContext(), SubActivity::class.java).apply {
            title?.let { putExtra(SubActivity.EXTRA_PREFILL_TITLE, it) }
            source?.let { putExtra(SubActivity.EXTRA_SOURCE, it) }
            putExtra(SubActivity.EXTRA_NEW_SITE, newSite)
        })
    }

    private fun openProject(project: ProjectSummary) {
        startActivity(Intent(requireContext(), ProjectDetailActivity::class.java).putExtra("PROJECT_TITLE", project.title))
    }

    private fun showSort() {
        val labels = arrayOf("최근 기록순", "현장 이름순", "오래된 기록순")
        AlertDialog.Builder(requireContext()).setTitle("현장 정렬").setSingleChoiceItems(labels, sort) { dialog, which ->
            sort = which
            render()
            dialog.dismiss()
        }.setNegativeButton("닫기", null).show()
    }

    private fun render() {
        if (!::headerAdapter.isInitialized) return
        val query = binding.etSearch.text.toString().trim()
        val matches = projects.filter { project ->
            (query.isEmpty() || project.title.contains(query, true) || project.recentLocation.contains(query, true)) && when (currentFilter) {
                "FAVORITE" -> project.favorite
                "REPAIR" -> project.status == ProjectMeta.STATUS_REPAIR
                "CHECK" -> project.status == ProjectMeta.STATUS_CHECK
                else -> true
            }
        }
        val sorted = when (sort) {
            1 -> matches.sortedBy { it.title.lowercase() }
            2 -> matches.sortedBy { it.recentPostId }
            else -> matches.sortedByDescending { it.recentPostId }
        }
        with(headerAdapter) {
            hasSites = projects.isNotEmpty()
            recent = this@ArchiveFragment.recent
            count = sorted.size
            filter = currentFilter
            sortLabel = listOf("최근 기록순", "현장 이름순", "오래된 기록순")[sort.coerceIn(0, 2)]
            showRecent = query.isEmpty() && currentFilter == "ALL"
            emptyTitle = when {
                !loaded || matches.isNotEmpty() -> ""
                query.isNotEmpty() -> "일치하는 현장이 없어요"
                currentFilter == "FAVORITE" -> "즐겨찾기한 현장이 없어요"
                currentFilter != "ALL" -> "해당 상태의 현장이 없어요"
                else -> "사진 한 장으로 시작하세요"
            }
            emptyDescription = when {
                query.isNotEmpty() -> "현장 이름이나 위치를 바꿔 검색해보세요."
                currentFilter != "ALL" -> "전체 현장을 보거나 현장 상세에서 상태를 변경할 수 있어요."
                else -> "위에서 사진을 찍거나 불러온 뒤 현장 이름만 입력하면 돼요.\n저장한 기록은 현장별로 모아집니다."
            }
            showReset = query.isNotEmpty() || currentFilter != "ALL"
            notifyItemChanged(0)
        }
        binding.etSearch.visibility = if (loaded && projects.isEmpty()) View.GONE else View.VISIBLE
        projectAdapter.submitList(sorted) {
            if (loaded) projectAdapter.stateRestorationPolicy = androidx.recyclerview.widget.RecyclerView.Adapter.StateRestorationPolicy.ALLOW
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("filter", currentFilter)
        outState.putInt("sort", sort)
    }
    override fun onDestroyView() { binding.rvProjects.adapter = null; _binding = null; super.onDestroyView() }
    companion object {
        private const val ARG_INITIAL_FILTER = "initial_filter"
        fun newInstance(filter: String?) = ArchiveFragment().apply {
            arguments = Bundle().apply { putString(ARG_INITIAL_FILTER, filter) }
        }
    }
}

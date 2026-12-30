package com.jongwook.siteboard

import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.LinearLayout
import androidx.appcompat.app.AlertDialog
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.updatePadding
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.button.MaterialButton
import com.google.android.material.snackbar.Snackbar
import com.jongwook.siteboard.databinding.FragmentNotebookBinding
import com.jongwook.siteboard.databinding.FragmentJournalBinding
import com.jongwook.siteboard.databinding.FragmentInspectionHomeBinding
import com.jongwook.siteboard.databinding.ItemNotebookRecordBinding
import com.jongwook.siteboard.databinding.ItemInspectionDueBinding
import com.jongwook.siteboard.databinding.ItemInspectionUpcomingBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

class ConceptHomeFragment : Fragment() {
    private var notebook: FragmentNotebookBinding? = null
    private var journal: FragmentJournalBinding? = null
    private var inspection: FragmentInspectionHomeBinding? = null
    private lateinit var mode: AppearanceMode
    private var settings = HomeSettings()
    private var posts = emptyList<PostEntity>()
    private var loaded = false
    private var selectedSite = ""
    private var selectedDay = Date()
    private var todayKey = RecordDates.key(Date())
    private var journalAdapter: JournalAdapter? = null
    private val prefs get() = requireContext().getSharedPreferences("SiteboardPrefs",Context.MODE_PRIVATE)

    override fun onCreateView(inflater: LayoutInflater,container: ViewGroup?,savedInstanceState: Bundle?): View {
        mode = AppAppearance.current(requireContext())
        selectedSite = prefs.getString("current_site",null) ?: prefs.getString("last_site_name","").orEmpty()
        selectedDay = Date(savedInstanceState?.getLong("selected_day") ?: System.currentTimeMillis())
        return when (mode) {
            AppearanceMode.NOTEBOOK -> FragmentNotebookBinding.inflate(inflater,container,false).also { notebook = it }.root
            AppearanceMode.JOURNAL -> FragmentJournalBinding.inflate(inflater,container,false).also { journal = it }.root
            AppearanceMode.INSPECTION -> FragmentInspectionHomeBinding.inflate(inflater,container,false).also { inspection = it }.root
        }
    }
    override fun onViewCreated(view: View,savedInstanceState: Bundle?) {
        val top = view.findViewById<View>(R.id.layoutTop)
        val initial = top.paddingTop
        ViewCompat.setOnApplyWindowInsetsListener(top) { v,insets ->
            v.updatePadding(top = initial + insets.getInsets(WindowInsetsCompat.Type.statusBars()).top);insets
        }
        notebook?.apply {
            btnSearch.setOnClickListener { (activity as? MainActivity)?.openRecords() }
            btnSettings.setOnClickListener { (activity as? MainActivity)?.openSettings() }
            btnSelectSite.setOnClickListener { chooseSite(false) }
            btnCapture.setOnClickListener { capture(SubActivity.SOURCE_CAMERA) }
            btnGallery.setOnClickListener { capture(SubActivity.SOURCE_GALLERY) }
            btnSeeAll.setOnClickListener { if(selectedSite.isNotEmpty()) RecordActions.openSite(requireContext(),selectedSite) }
        }
        journal?.apply {
            journalAdapter = JournalAdapter(viewLifecycleOwner).apply { stateRestorationPolicy = RecyclerView.Adapter.StateRestorationPolicy.PREVENT }
            val restoredQuery = savedInstanceState?.getString("journal_query").orEmpty()
            if(restoredQuery.isNotEmpty()) etJournalSearch.setText(restoredQuery)
            etJournalSearch.visibility = if(savedInstanceState?.getBoolean("journal_search_open") == true || restoredQuery.isNotEmpty()) View.VISIBLE else View.GONE
            val adapter = journalAdapter!!
            rvJournal.layoutManager = GridLayoutManager(requireContext(),settings.journalColumns).apply {
                spanSizeLookup = object : GridLayoutManager.SpanSizeLookup() { override fun getSpanSize(position: Int) = if(adapter.getItemViewType(position)==0) spanCount else 1 }
            }
            rvJournal.adapter = adapter
            btnSelectSite.setOnClickListener { chooseSite(true) };btnChangeSite.setOnClickListener { chooseSite(true) }
            btnCapture.setOnClickListener { capture(SubActivity.SOURCE_CAMERA) };btnGallery.setOnClickListener { capture(SubActivity.SOURCE_GALLERY) }
            btnSearch.setOnClickListener {
                val opening = etJournalSearch.visibility != View.VISIBLE
                etJournalSearch.visibility = if(opening) View.VISIBLE else View.GONE
                if(opening) { etJournalSearch.requestFocus();WindowInsetsControllerCompat(requireActivity().window,view).show(WindowInsetsCompat.Type.ime()) }
                else { etJournalSearch.text.clear();WindowInsetsControllerCompat(requireActivity().window,view).hide(WindowInsetsCompat.Type.ime()) }
            }
            etJournalSearch.doAfterTextChanged { renderJournal() }
            etJournalSearch.setOnEditorActionListener { _,action,_ ->
                if(action == EditorInfo.IME_ACTION_SEARCH) { WindowInsetsControllerCompat(requireActivity().window,view).hide(WindowInsetsCompat.Type.ime());true } else false
            }
            btnClearSearch.setOnClickListener { etJournalSearch.text.clear() }
        }
        inspection?.apply {
            btnSearch.setOnClickListener { (activity as? MainActivity)?.openRecords() }
            btnManageSchedules.setOnClickListener { openSchedules() }
            btnAddSchedule.setOnClickListener { openSchedules() }
            btnAllSchedules.setOnClickListener { openSchedules() }
            btnOtherRecord.setOnClickListener { RecordActions.capture(requireContext(),null) }
        }
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                AppDatabase.getDatabase(requireContext()).postDao().getAllPosts().collect { result ->
                    posts = withContext(Dispatchers.Default) {
                        result.map { it to (RecordDates.parse(it.date)?.time ?: Long.MIN_VALUE) }
                            .sortedWith(compareByDescending<Pair<PostEntity,Long>> { it.second }.thenByDescending { it.first.id }).map { it.first }
                    }
                    loaded = true
                    if(mode == AppearanceMode.NOTEBOOK && posts.isNotEmpty() && posts.none { it.title == selectedSite }) selectedSite = posts.first().title
                    if(mode == AppearanceMode.JOURNAL && selectedSite.isNotEmpty() && posts.none { it.title == selectedSite }) selectedSite = ""
                    render()
                }
            }
        }
    }
    override fun onResume() {
        super.onResume()
        val context = requireContext().applicationContext
        settings = HomeSettingsStore.cached(context)
        notebook?.apply {
            arrange(settings.notebookSections, mapOf("photo" to photoSection, "recent" to recentSection))
            btnCapture.text = settings.notebookAction
            btnCapture.backgroundTintList = ColorStateList.valueOf(HomeSettingsStore.color(settings.notebookAccent))
        }
        journal?.apply {
            (rvJournal.layoutManager as GridLayoutManager).spanCount = settings.journalColumns
            btnCapture.text = settings.journalAction
            btnCapture.backgroundTintList = ColorStateList.valueOf(HomeSettingsStore.color(settings.journalAccent))
        }
        inspection?.apply {
            arrange(settings.inspectionSections, mapOf("due" to dueSection, "upcoming" to upcomingSection))
            btnManageSchedules.visibility = if ("upcoming" in settings.inspectionSections) View.GONE else View.VISIBLE
            btnAddSchedule.backgroundTintList = ColorStateList.valueOf(HomeSettingsStore.color(settings.inspectionAccent))
        }
        render()
        viewLifecycleOwner.lifecycleScope.launch(Dispatchers.IO) { HomeSettingsStore.refresh(context) }
    }

    private fun arrange(order: List<String>, sections: Map<String, View>) {
        val parent = sections.values.first().parent as LinearLayout
        val start = sections.values.minOf { parent.indexOfChild(it) }
        sections.values.forEach { parent.removeView(it) }
        (order + (sections.keys - order.toSet())).forEachIndexed { index, key ->
            val section = sections.getValue(key)
            section.visibility = if (key in order) View.VISIBLE else View.GONE
            parent.addView(section, start + index)
        }
    }

    private fun capture(source: String) = RecordActions.capture(requireContext(),selectedSite.takeIf { it.isNotEmpty() },source)
    private fun chooseSite(allowAll: Boolean) {
        val names = posts.map { it.title }.distinct()
        if(names.isEmpty()) { RecordActions.capture(requireContext(),null);return }
        val labels = if(allowAll) listOf("전체 현장")+names else names
        val selected = if(allowAll && selectedSite.isEmpty()) 0 else labels.indexOf(selectedSite)
        AlertDialog.Builder(requireContext()).setTitle("현장 선택").setSingleChoiceItems(labels.toTypedArray(),selected) { dialog,which ->
            selectedSite = if(allowAll && which==0) "" else labels[which]
            prefs.edit().putString("current_site",selectedSite).apply()
            render();dialog.dismiss()
        }.setNeutralButton("현장 목록") { _,_ -> startActivity(Intent(requireContext(),SitesActivity::class.java)) }
            .setNegativeButton("닫기",null).show()
    }
    private fun render() { renderNotebook();renderJournal();renderInspection() }
    private fun renderNotebook() {
        val ui = notebook ?: return
        val sitePosts = posts.filter { it.title == selectedSite }
        val latest = sitePosts.firstOrNull()
        ui.btnSelectSite.text = selectedSite.ifEmpty { "첫 현장 기록" }
        ui.btnSelectSite.contentDescription = "${ui.btnSelectSite.text}, 현장 선택"
        ui.tvSiteLocation.visibility = if(latest != null) View.VISIBLE else View.GONE
        ui.tvSiteLocation.text = latest?.detailLocation?.takeIf { it.isNotBlank() } ?: latest?.location?.takeIf { it.isNotBlank() } ?: "위치 미입력"
        ui.ivHero.visibility = if(latest != null) View.VISIBLE else View.GONE
        ui.tvLastRecord.visibility = if(latest != null) View.VISIBLE else View.GONE
        ui.layoutEmpty.visibility = if(loaded && latest == null) View.VISIBLE else View.GONE
        if(latest != null) {
            PhotoThumbnails.load(viewLifecycleOwner,ui.ivHero,latest.imageUri)
            ui.ivHero.setOnClickListener { RecordActions.open(requireContext(),latest) }
            ui.tvLastRecord.text = "마지막 기록 · ${RecordDates.timeLabel(latest.date)}"
        }
        (ui.btnSeeAll.parent as View).visibility = if(latest != null) View.VISIBLE else View.GONE
        ui.dividerRecent.visibility = if(latest != null) View.VISIBLE else View.GONE
        ui.recentRecords.removeAllViews()
        sitePosts.take(settings.recentCount).forEach { post ->
            val row = ItemNotebookRecordBinding.inflate(layoutInflater,ui.recentRecords,false)
            row.tvCaption.text = RecordActions.caption(post);row.tvDate.text = RecordDates.timeLabel(post.date)
            PhotoThumbnails.load(viewLifecycleOwner,row.ivThumbnail,post.imageUri)
            row.root.setOnClickListener { RecordActions.open(requireContext(),post) }
            ui.recentRecords.addView(row.root)
        }
    }
    private fun renderJournal() {
        val ui = journal ?: return
        if(journalAdapter == null) return
        val query = ui.etJournalSearch.text.toString().trim()
        ui.btnSelectSite.text = if(posts.isEmpty()) "등록된 현장 없음" else selectedSite.ifEmpty { "전체 현장" }
        ui.btnSelectSite.isEnabled = posts.isNotEmpty()
        ui.btnChangeSite.visibility = if(posts.isEmpty()) View.GONE else View.VISIBLE
        ui.btnSelectSite.contentDescription = "${ui.btnSelectSite.text}, 현장 선택"
        val visible = posts.filter { (selectedSite.isEmpty() || it.title == selectedSite) &&
            (query.isEmpty() || listOfNotNull(it.title,it.description,it.location,it.detailLocation,it.memo,it.date).any { value -> value.contains(query,true) }) }
        val rows = mutableListOf<JournalRow>()
        visible.groupBy { RecordDates.key(RecordDates.parse(it.date)) }.forEach { (key,items) ->
            val date = RecordDates.parse(items.first().date)
            rows.add(JournalRow.Day(key,RecordDates.dayTitle(date),date?.let(RecordDates::fullDay).orEmpty()))
            items.forEach { rows.add(JournalRow.Photo(it,date != null && RecordDates.sameDay(date,Date()))) }
        }
        journalAdapter?.submitList(rows) { if(loaded) journalAdapter?.stateRestorationPolicy = RecyclerView.Adapter.StateRestorationPolicy.ALLOW }
        ui.layoutEmpty.visibility = if(loaded && rows.isEmpty()) View.VISIBLE else View.GONE
        ui.tvEmptyTitle.text = if(query.isNotEmpty()) "검색 결과가 없어요" else "사진 한 장으로 시작하세요"
        ui.tvEmptyDescription.text = if(query.isNotEmpty()) "작업 내용이나 위치를 바꿔 검색해보세요." else "사진을 남기면 날짜별로 모아 볼 수 있어요."
        ui.btnClearSearch.visibility = if(query.isNotEmpty()) View.VISIBLE else View.GONE
    }
    private fun renderInspection() {
        val ui = inspection ?: return
        val now = Date()
        val newTodayKey = RecordDates.key(now)
        if(RecordDates.key(selectedDay) == todayKey && todayKey != newTodayKey) selectedDay = now
        todayKey = newTodayKey
        val isToday = RecordDates.sameDay(selectedDay,now)
        ui.tvHeading.text = if(isToday) "오늘 할 일" else "예정된 점검"
        ui.tvDate.text = RecordDates.fullDay(selectedDay)
        ui.weekDays.removeAllViews()
        val week = Calendar.getInstance().apply { time = now;add(Calendar.DATE,-((get(Calendar.DAY_OF_WEEK)+5)%7)) }
        repeat(7) {
            val day = week.time
            val chosen = RecordDates.sameDay(day,selectedDay)
            ui.weekDays.addView(MaterialButton(requireContext(),null,com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
                layoutParams = LinearLayout.LayoutParams(0,dp(64),1f).apply { marginEnd = if(it == 6) 0 else dp(2) }
                minWidth = 0;minimumWidth = 0;setPadding(0,0,0,0);insetTop = 0;insetBottom = 0
                text = SimpleDateFormat("E\nd",Locale.KOREAN).format(day);textSize = 14f;isAllCaps = false
                cornerRadius = dp(10);strokeWidth = 0
                backgroundTintList = ColorStateList.valueOf(AppAppearance.attr(context,if(chosen) R.attr.sbAccent else R.attr.sbCanvas))
                setTextColor(AppAppearance.attr(context,if(chosen) R.attr.sbOnAccent else R.attr.sbMuted))
                contentDescription = RecordDates.fullDay(day) + if(chosen) ", 선택됨" else ""
                isSelected = chosen
                setOnClickListener { selectedDay = day;renderInspection() }
            })
            week.add(Calendar.DATE,1)
        }
        val snapshots = InspectionScheduleStore.getUpcoming(requireContext(),Int.MAX_VALUE)
        val due = snapshots.filter { RecordDates.sameDay(it.nextDate,selectedDay) }
        ui.tvDueHeading.text = (if(isToday) "오늘 점검할 현장" else "선택한 날의 점검") + if(due.isEmpty()) "" else " ${due.size}"
        ui.layoutEmpty.visibility = if(due.isEmpty()) View.VISIBLE else View.GONE
        ui.tvEmptyTitle.text = if(isToday) "예정된 점검이 없어요" else "이날 예정된 점검이 없어요"
        ui.dueItems.removeAllViews()
        due.forEach { snapshot ->
            val row = ItemInspectionDueBinding.inflate(layoutInflater,ui.dueItems,false)
            row.tvDueLabel.text = if(isToday) "오늘 예정" else SimpleDateFormat("M월 d일 예정",Locale.KOREAN).format(snapshot.nextDate)
            row.tvProject.text = snapshot.entry.projectTitle;row.tvNote.text = snapshot.entry.note
            val photo = posts.firstOrNull { it.title == snapshot.entry.projectTitle }
            row.ivPhoto.visibility = if(photo != null) View.VISIBLE else View.GONE
            if(photo != null) PhotoThumbnails.load(viewLifecycleOwner,row.ivPhoto,photo.imageUri)
            row.btnRecord.text = settings.inspectionAction
            row.btnRecord.backgroundTintList = ColorStateList.valueOf(HomeSettingsStore.color(settings.inspectionAccent))
            row.btnRecord.setOnClickListener { RecordActions.capture(requireContext(),snapshot.entry.projectTitle,SubActivity.SOURCE_CAMERA) }
            row.btnComplete.setOnClickListener { confirmComplete(snapshot.entry) }
            ui.dueItems.addView(row.root)
        }
        val upcoming = snapshots.filter { it.nextDate.after(selectedDay) && !RecordDates.sameDay(it.nextDate,selectedDay) }.take(settings.upcomingCount)
        ui.upcomingItems.removeAllViews()
        ui.tvNoUpcoming.visibility = if(upcoming.isEmpty()) View.VISIBLE else View.GONE
        upcoming.forEach { snapshot ->
            val row = ItemInspectionUpcomingBinding.inflate(layoutInflater,ui.upcomingItems,false)
            row.tvDate.text = SimpleDateFormat("MM.dd",Locale.KOREAN).format(snapshot.nextDate)
            row.tvWeekDay.text = SimpleDateFormat("E",Locale.KOREAN).format(snapshot.nextDate)
            row.tvProject.text = snapshot.entry.projectTitle;row.tvNote.text = snapshot.entry.note
            row.root.setOnClickListener { openSchedules() }
            ui.upcomingItems.addView(row.root)
        }
    }
    private fun confirmComplete(entry: InspectionScheduleEntry) {
        AlertDialog.Builder(requireContext()).setTitle("점검을 완료할까요?")
            .setMessage("${entry.projectTitle}\n완료하면 다음 정기 점검 일정으로 넘어갑니다.")
            .setNegativeButton("취소",null).setPositiveButton("점검 완료") { _,_ ->
                val before = InspectionScheduleStore.getAll(requireContext()).firstOrNull { it.id == entry.id } ?: return@setPositiveButton
                InspectionScheduleStore.markCompleted(requireContext(),entry.id)
                renderInspection();refreshWidgets()
                Snackbar.make(requireView(),"점검을 완료했습니다.",Snackbar.LENGTH_LONG).setAction("실행 취소") {
                    InspectionScheduleStore.save(requireContext(),before);renderInspection();refreshWidgets()
                }.show()
            }.show()
    }
    private fun refreshWidgets() {
        val context = requireContext().applicationContext
        viewLifecycleOwner.lifecycleScope.launch(Dispatchers.IO) { SiteboardWidgetManager.refreshAll(context) }
    }
    private fun openSchedules() = startActivity(Intent(requireContext(),InspectionScheduleActivity::class.java))
    private fun dp(value: Int) = (value*resources.displayMetrics.density).toInt()
    override fun onViewStateRestored(savedInstanceState: Bundle?) {
        super.onViewStateRestored(savedInstanceState)
        journal?.let { if(it.etJournalSearch.text.isNotEmpty()) it.etJournalSearch.visibility = View.VISIBLE }
    }
    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putLong("selected_day",selectedDay.time)
        journal?.let {
            outState.putString("journal_query",it.etJournalSearch.text.toString())
            outState.putBoolean("journal_search_open",it.etJournalSearch.visibility == View.VISIBLE)
        }
    }
    override fun onDestroyView() {
        journal?.rvJournal?.adapter = null
        journalAdapter = null;notebook = null;journal = null;inspection = null
        super.onDestroyView()
    }
}

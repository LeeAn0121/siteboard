package com.jongwook.siteboard

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.chip.Chip
import com.jongwook.siteboard.databinding.ItemWorkspaceHeaderBinding

class WorkspaceHeaderAdapter(
    private val onCapture: (String) -> Unit,
    private val onContinue: () -> Unit,
    private val onDetails: () -> Unit,
    private val onFilter: (String) -> Unit,
    private val onSort: () -> Unit,
    private val onReset: () -> Unit
) : RecyclerView.Adapter<WorkspaceHeaderAdapter.Holder>() {
    var recent: ProjectSummary? = null
    var count = 0
    var hasSites = false
    var filter = "ALL"
    var sortLabel = "최근 기록순"
    var showRecent = true
    var emptyTitle = ""
    var emptyDescription = ""
    var showReset = false

    inner class Holder(private val binding: ItemWorkspaceHeaderBinding) : RecyclerView.ViewHolder(binding.root) {
        fun bind() = with(binding) {
            btnCapture.setOnClickListener { onCapture(SubActivity.SOURCE_CAMERA) }
            btnGallery.setOnClickListener { onCapture(SubActivity.SOURCE_GALLERY) }
            layoutContinue.visibility = if (recent != null && showRecent) View.VISIBLE else View.GONE
            tvRecentTitle.text = recent?.title.orEmpty()
            tvRecentMeta.text = recent?.let { "기록 ${it.count}개 · ${it.recentDate}" }.orEmpty()
            btnContinue.setOnClickListener { onContinue() }
            btnRecentDetails.setOnClickListener { onDetails() }
            layoutSiteHeading.visibility = if (hasSites) View.VISIBLE else View.GONE
            layoutSiteFilters.visibility = if (hasSites) View.VISIBLE else View.GONE
            tvSectionTitle.text = "내 현장 $count"
            btnSort.text = sortLabel
            btnSort.setOnClickListener { onSort() }
            listOf(chipAll to "ALL", chipFavorite to "FAVORITE", chipRepair to "REPAIR", chipCheck to "CHECK").forEach { (chip, value) ->
                chip.isChecked = filter == value
                chip.chipBackgroundColor = android.content.res.ColorStateList.valueOf(AppAppearance.color(chip.context, if (filter == value) R.color.orange_primary else R.color.surface_dark))
                chip.setTextColor(AppAppearance.color(chip.context, if (filter == value) R.color.bg_dark else R.color.text_secondary))
                chip.setOnClickListener { onFilter(value) }
            }
            layoutEmpty.visibility = if (emptyTitle.isEmpty()) View.GONE else View.VISIBLE
            tvEmptyTitle.text = emptyTitle
            tvEmptyDescription.text = emptyDescription
            btnReset.visibility = if (showReset) View.VISIBLE else View.GONE
            btnReset.setOnClickListener { onReset() }
        }
    }
    override fun getItemCount() = 1
    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = Holder(ItemWorkspaceHeaderBinding.inflate(LayoutInflater.from(parent.context), parent, false))
    override fun onBindViewHolder(holder: Holder, position: Int) = holder.bind()
}

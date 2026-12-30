package com.jongwook.siteboard

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.lifecycle.LifecycleOwner
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.jongwook.siteboard.databinding.ItemJournalDayBinding
import com.jongwook.siteboard.databinding.ItemJournalPhotoBinding
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

sealed class JournalRow {
    data class Day(val key: String, val title: String, val date: String) : JournalRow()
    data class Photo(val post: PostEntity, val today: Boolean) : JournalRow()
}
class JournalAdapter(private val owner: LifecycleOwner) : ListAdapter<JournalRow,RecyclerView.ViewHolder>(object : DiffUtil.ItemCallback<JournalRow>() {
    override fun areItemsTheSame(a: JournalRow,b: JournalRow) = when {
        a is JournalRow.Day && b is JournalRow.Day -> a.key == b.key
        a is JournalRow.Photo && b is JournalRow.Photo -> a.post.id == b.post.id
        else -> false
    }
    override fun areContentsTheSame(a: JournalRow,b: JournalRow) = a == b
}) {
    class DayHolder(val binding: ItemJournalDayBinding) : RecyclerView.ViewHolder(binding.root)
    class PhotoHolder(val binding: ItemJournalPhotoBinding) : RecyclerView.ViewHolder(binding.root)
    override fun getItemViewType(position: Int) = if (getItem(position) is JournalRow.Day) 0 else 1
    override fun onCreateViewHolder(parent: ViewGroup,type: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return if(type == 0) DayHolder(ItemJournalDayBinding.inflate(inflater,parent,false)) else PhotoHolder(ItemJournalPhotoBinding.inflate(inflater,parent,false))
    }
    override fun onBindViewHolder(holder: RecyclerView.ViewHolder,position: Int) {
        when (val row = getItem(position)) {
            is JournalRow.Day -> (holder as DayHolder).binding.apply { tvDay.text = row.title;tvFullDate.text = row.date }
            is JournalRow.Photo -> (holder as PhotoHolder).binding.apply {
                ivPhoto.aspectRatio = if(row.today) 0.95f else 1.35f
                tvCaption.text = RecordActions.caption(row.post)
                val parsed = RecordDates.parse(row.post.date)
                tvTime.text = if(row.today && parsed != null) SimpleDateFormat("HH:mm",Locale.KOREAN).format(parsed) else RecordDates.timeLabel(row.post.date)
                PhotoThumbnails.load(owner,ivPhoto,row.post.imageUri)
                root.contentDescription = "${tvCaption.text}, ${tvTime.text}, 기록 보기"
                root.setOnClickListener { RecordActions.open(root.context,row.post) }
            }
        }
    }
}

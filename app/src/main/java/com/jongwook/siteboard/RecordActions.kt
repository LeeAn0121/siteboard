package com.jongwook.siteboard

import android.content.Context
import android.content.Intent

object RecordActions {
    fun capture(context: Context, title: String?, source: String? = null) {
        context.startActivity(Intent(context, SubActivity::class.java).apply {
            if (!title.isNullOrBlank()) putExtra(SubActivity.EXTRA_PREFILL_TITLE, title)
            else putExtra(SubActivity.EXTRA_NEW_SITE, true)
            source?.let { putExtra(SubActivity.EXTRA_SOURCE, it) }
        })
    }
    fun open(context: Context, post: PostEntity) {
        context.startActivity(Intent(context, DetailActivity::class.java).apply {
            putExtra("id", post.id); putExtra("title", post.title); putExtra("desc", post.description)
            putExtra("loc", post.location); putExtra("imageUri", post.imageUri); putExtra("date", post.date)
            putExtra("updatedAt", post.updatedAt)
            putExtra("detailLoc", post.detailLocation); putExtra("memo", post.memo)
            putExtra("originalFileName", post.originalFileName); putExtra("originalUri", post.originalUri.orEmpty())
            putExtra("extraFields", post.extraFields.orEmpty())
        })
    }
    fun openSite(context: Context, title: String) {
        context.startActivity(Intent(context, ProjectDetailActivity::class.java).putExtra("PROJECT_TITLE", title))
    }
    fun caption(post: PostEntity) = post.description.lineSequence().firstOrNull { it.isNotBlank() }?.trim() ?: post.title
}

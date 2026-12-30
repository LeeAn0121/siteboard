package com.jongwook.siteboard

import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.net.Uri
import android.os.Build
import android.util.LruCache
import android.widget.ImageView
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.WeakHashMap

object PhotoThumbnails {
    private val cache = object : LruCache<String, Bitmap>(16 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = maxOf(1, value.byteCount / 1024)
    }
    private val jobs = WeakHashMap<ImageView, Job>()
    fun load(owner: LifecycleOwner, view: ImageView, uri: String) {
        jobs.remove(view)?.cancel()
        view.tag = uri
        view.imageTintList = null
        view.setImageDrawable(null)
        view.backgroundTintList = ColorStateList.valueOf(AppAppearance.attr(view.context, R.attr.sbRaised))
        cache.get(uri)?.let { view.scaleType = ImageView.ScaleType.CENTER_CROP; view.setImageBitmap(it); return }
        jobs[view] = owner.lifecycleScope.launch {
            val bitmap = withContext(Dispatchers.IO) {
                runCatching {
                    decode(view.context.applicationContext, uri)
                }.getOrNull()
            }
            if (view.tag != uri) return@launch
            if (bitmap != null) {
                cache.put(uri, bitmap)
                view.imageTintList = null
                view.scaleType = ImageView.ScaleType.CENTER_CROP
                view.setImageBitmap(bitmap)
            } else {
                view.scaleType = ImageView.ScaleType.CENTER
                view.setImageResource(R.drawable.ic_image_outline)
                view.imageTintList = ColorStateList.valueOf(AppAppearance.attr(view.context, R.attr.sbSubtle))
            }
            jobs.remove(view)
        }
    }
    internal fun decode(context: android.content.Context, uri: String): Bitmap? {
        val resolver = context.contentResolver
        val source = Uri.parse(uri)
        return if (Build.VERSION.SDK_INT >= 28) {
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, source)) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val longest = maxOf(info.size.width, info.size.height)
                if (longest > 1000) decoder.setTargetSampleSize(maxOf(1, longest / 1000))
            }
        } else {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            resolver.openInputStream(source).use { BitmapFactory.decodeStream(it, null, bounds) }
            val sample = Integer.highestOneBit(maxOf(1, maxOf(bounds.outWidth, bounds.outHeight) / 1000))
            val bitmap = resolver.openInputStream(source).use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) }
            val orientation = runCatching { resolver.openInputStream(source).use { android.media.ExifInterface(it!!).getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION, 1) } }.getOrDefault(1)
            val matrix = Matrix().apply { when (orientation) {
                2 -> setScale(-1f, 1f); 3 -> setRotate(180f); 4 -> setScale(1f, -1f)
                5 -> { setRotate(90f); postScale(-1f, 1f) }; 6 -> setRotate(90f)
                7 -> { setRotate(270f); postScale(-1f, 1f) }; 8 -> setRotate(270f)
            } }
            bitmap?.let { Bitmap.createBitmap(it, 0, 0, it.width, it.height, matrix, true) }
        }
    }
}

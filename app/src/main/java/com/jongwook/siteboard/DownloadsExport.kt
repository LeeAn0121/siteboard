package com.jongwook.siteboard

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File
import java.io.OutputStream

/** Publish to Downloads/SITEBOARD only after the complete document is written. */
internal object DownloadsExport {
    fun write(context: Context, name: String, mime: String, body: (OutputStream) -> Unit): android.net.Uri {
        val safeName = name.replace(Regex("[/\\\\:\\p{Cntrl}]"), "_")
        if (Build.VERSION.SDK_INT < 29) {
            val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "SITEBOARD")
            dir.mkdirs()
            val tmp = File.createTempFile("export-", ".tmp", dir)
            try {
                tmp.outputStream().use(body)
                check(tmp.renameTo(File(dir, safeName)))
            } finally { tmp.delete() }
            return androidx.core.content.FileProvider.getUriForFile(context, context.packageName + ".fileprovider", File(dir, safeName))
        }
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, safeName)
            put(MediaStore.Downloads.MIME_TYPE, mime)
            put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/SITEBOARD/")
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val uri = requireNotNull(resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values))
        try {
            requireNotNull(resolver.openOutputStream(uri)).use(body)
            values.clear()
            values.put(MediaStore.Downloads.IS_PENDING, 0)
            check(resolver.update(uri, values, null, null) == 1)
            return uri
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            throw e
        }
    }
}

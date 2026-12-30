package com.jongwook.siteboard

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.test.platform.app.InstrumentationRegistry
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.korean.KoreanTextRecognizerOptions
import kotlinx.coroutines.runBlocking
import org.json.JSONException
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.TimeUnit

class UpgradeRegressionTest {
    @Test fun missingPhotoKeepsRecordInBackupAndReportsPartialResult() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val post = PostEntity(22, "현장", "기록", null, "file://${context.cacheDir}/absent-photo-test.jpg", "2026-12-01")
        val absentMedia = post.copy(id = 23, imageUri = "content://media/external/images/media/9223372036854775807")
        val result = CloudBackupManager.uploadImages(context, "", "", listOf(post, absentMedia))
        assertEquals(2, result.missing)
        assertTrue(result.driveIds.isEmpty())
        val item = org.json.JSONArray(CloudBackupManager.buildSiteListJson(result)).getJSONObject(0)
        assertEquals("기록", item.getString("description"))
        assertEquals("", item.getString("driveImageFileId"))
    }

    @Test fun versionFourRecordsRemainVisibleAfterTrashMigration() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "migration-${java.util.UUID.randomUUID()}.db"
        try {
            ctx.openOrCreateDatabase(name, 0, null).use { old ->
                old.execSQL("CREATE TABLE site_posts (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, title TEXT NOT NULL, description TEXT NOT NULL, location TEXT, imageUri TEXT NOT NULL, date TEXT NOT NULL, detailLocation TEXT, memo TEXT, originalUri TEXT, originalFileName TEXT, extraFields TEXT)")
                old.execSQL("CREATE TABLE preference_snapshots (prefName TEXT NOT NULL PRIMARY KEY, jsonPayload TEXT NOT NULL)")
                old.execSQL("INSERT INTO site_posts (title, description, imageUri, date) VALUES ('기존 현장', '기록', 'file:///photo', '2026-12-01')")
                old.version = 4
            }
            val migrated = androidx.room.Room.databaseBuilder(ctx, AppDatabase::class.java, name)
                .addMigrations(MIGRATION_4_5, MIGRATION_5_6).build()
            try {
                assertEquals("기존 현장", migrated.postDao().getAllPostsOnce().single().title)
                assertTrue(migrated.postDao().trashedRecords().isEmpty())
            } finally { migrated.close() }
        } finally { ctx.deleteDatabase(name) }
    }

    @Test fun deletingSiteAndRestoringOnePhotoPreservesItsMetadata() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = androidx.room.Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        try {
            val dao = db.postDao()
            val post = PostEntity(1, "A", "현장 기록", null, "file:///photo", "2026-12-01", memo = "메모")
            dao.insert(post)
            dao.insert(post.copy(id = 2))
            dao.insert(post.copy(id = 3, title = "B"))
            assertEquals(2, dao.trashSite("A", 100))
            assertEquals(1, dao.countPosts())
            assertNull(dao.getById(1))
            assertEquals(2, dao.trashedRecords().size)
            assertEquals(1, dao.restoreRecord(1))
            assertEquals(post, dao.getById(1))
            assertEquals(0, dao.restoreRecord(1))
        } finally { db.close() }
    }

    @Test fun malformedDriveBackupPreservesEveryExistingRecord() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val dao = AppDatabase.getDatabase(context).postDao()
        val before = dao.getAllPostsOnce()
        try {
            runBlocking { CloudBackupManager.restoreFromJson(context,
                """[{"title":"partial","date":"2026-01-01","description":"one"},{}]""") }
            fail("Incomplete backup was accepted")
        } catch (_: JSONException) {
            assertEquals(before, dao.getAllPostsOnce())
        }
    }

    @Test fun corruptLocalBackupPreservesExistingDatabase() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val dao = AppDatabase.getDatabase(context).postDao()
        val before = dao.getAllPostsOnce()
        val backup = java.io.File.createTempFile("broken-backup", ".db", context.cacheDir)
        try {
            backup.writeText("incomplete SQLite backup")
            assertFalse(AppDatabase.restoreFromBackup(context, android.net.Uri.fromFile(backup)))
            assertEquals(before, dao.getAllPostsOnce())
        } finally {
            backup.delete()
        }
    }

    @Test fun faceAndKoreanOcrModelsProcessAnImage() {
        val bitmap = Bitmap.createBitmap(640,240,Bitmap.Config.ARGB_8888)
        Canvas(bitmap).apply {
            drawColor(Color.WHITE)
            drawText("현장 1234",30f,145f,Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; textSize = 82f })
        }
        val image = InputImage.fromBitmap(bitmap,0)
        val face = FaceDetection.getClient(FaceDetectorOptions.Builder().build())
        val ocr = TextRecognition.getClient(KoreanTextRecognizerOptions.Builder().build())
        try {
            assertTrue(Tasks.await(face.process(image),45,TimeUnit.SECONDS).isEmpty())
            assertTrue(Tasks.await(ocr.process(image),45,TimeUnit.SECONDS).text.contains("1234"))
        } finally {
            face.close()
            ocr.close()
            bitmap.recycle()
        }
    }
}

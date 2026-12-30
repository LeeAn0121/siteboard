package com.jongwook.siteboard

import android.content.Context
import androidx.work.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

class DriveBackupWorker(ctx: Context, parameters: WorkerParameters) : CoroutineWorker(ctx, parameters) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val ctx = applicationContext
        val name = DriveConnection.account(ctx) ?: return@withContext Result.success()
        val job = currentCoroutineContext()
        fun checkAccount() {
            job.ensureActive()
            if (!enabled(ctx) || name != DriveConnection.account(ctx)) throw CancellationException()
        }
        fun status(text: String) {
            checkAccount()
            prefs(ctx).edit().putString("status", text).apply()
        }
        if (!enabled(ctx)) return@withContext Result.success()
        try {
            val token = DriveConnection.backgroundToken(ctx, name)
            if (token.isNullOrBlank()) {
                status("Drive 권한 확인 필요 · 목록을 새로고침하세요")
                return@withContext Result.success()
            }
            checkAccount()
            val images = CloudBackupManager.backup(ctx, token, automatic = true) { _, _ -> checkAccount() }
            val time = java.text.SimpleDateFormat("MM.dd HH:mm", java.util.Locale.KOREA).format(java.util.Date())
            val info = if (images.posts.isEmpty()) "설정만 백업 · 기록 없음" else if (images.missing == 0) "사진 ${images.driveIds.size}장 · 설정" else "사진 ${images.missing}장 누락"
            status("최근 확인 $time · $info")
            Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val full = e.message.orEmpty().contains("storageQuotaExceeded", true)
            if (full) runCatching { SiteboardNotificationManager.showStorageFullNotification(ctx) }
            val retry = !full && runAttemptCount < 3
            status(if (full) "Drive 저장 공간 부족" else if (retry) "백업 실패 · 재시도 대기 중" else "백업 실패 · 수동 백업으로 확인하세요")
            if (retry) Result.retry() else Result.success()
        }
    }

    companion object {
        private const val PERIODIC = "drive.periodic"
        private const val CHANGES = "drive.changes"
        private fun network(ctx: Context) = Constraints.Builder().setRequiredNetworkType(if (prefs(ctx).getBoolean("unmetered", false)) NetworkType.UNMETERED else NetworkType.CONNECTED).build()
        fun prefs(ctx: Context) = ctx.getSharedPreferences("DriveSchedule", Context.MODE_PRIVATE)
        fun enabled(ctx: Context) = prefs(ctx).getBoolean("enabled", true) && DriveConnection.account(ctx) != null
        fun schedule(ctx: Context) {
            val work = WorkManager.getInstance(ctx)
            if (!enabled(ctx)) {
                work.cancelUniqueWork(PERIODIC)
                work.cancelUniqueWork(CHANGES)
                return
            }
            work.enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.UPDATE,
                PeriodicWorkRequestBuilder<DriveBackupWorker>(6, TimeUnit.HOURS)
                    .setConstraints(network(ctx)).setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 5, TimeUnit.MINUTES).build())
        }
        fun changed(ctx: Context) {
            if (!enabled(ctx)) return
            WorkManager.getInstance(ctx).enqueueUniqueWork(CHANGES, ExistingWorkPolicy.REPLACE,
                OneTimeWorkRequestBuilder<DriveBackupWorker>().setInitialDelay(1, TimeUnit.MINUTES)
                    .setConstraints(network(ctx)).setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 5, TimeUnit.MINUTES).build())
        }
    }
}

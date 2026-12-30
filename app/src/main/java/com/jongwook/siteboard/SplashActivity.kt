package com.jongwook.siteboard

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class SplashActivity : SiteboardActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Reopening the launcher returns to the current task, including an unsaved record.
        if (!isTaskRoot && intent.action == Intent.ACTION_MAIN && intent.hasCategory(Intent.CATEGORY_LAUNCHER)) {
            finish()
            return
        }
        setContentView(R.layout.activity_splash)
        setupIntroMotion()

        lifecycleScope.launch {
            val isFirstInstall = AppDatabase.isFirstInstall(applicationContext)
            val backupJob = async(Dispatchers.IO) {
                if (isFirstInstall)
                    AppDatabase.findDownloadsBackup(applicationContext)
                else null
            }
            val backupUri = backupJob.await()

            if (isFinishing) return@launch

            if (backupUri != null) {
                restoreBackupAndNavigate(backupUri)
            } else {
                if (isFirstInstall) {
                    Toast.makeText(
                        this@SplashActivity,
                        "복원 가능한 백업 파일을 찾지 못했습니다. 새로 시작합니다.",
                        Toast.LENGTH_SHORT
                    ).show()
                }
                checkPermissionsAndNavigate()
            }
        }
    }

    private fun setupIntroMotion() {
        val splashCard = findViewById<View>(R.id.layoutSplashCard)
        val splashCaption = findViewById<View>(R.id.tvSplashCaption)

        splashCard.alpha = 0f
        splashCard.translationY = 28f
        splashCard.animate()
            .alpha(1f)
            .translationY(0f)
            .setDuration(520L)
            .start()

        splashCaption.alpha = 0f
        splashCaption.translationY = 16f
        splashCaption.animate()
            .alpha(1f)
            .translationY(0f)
            .setStartDelay(120L)
            .setDuration(420L)
            .start()
    }

    private fun restoreBackupAndNavigate(backupUri: Uri) {
        lifecycleScope.launch {
            val success = withContext(Dispatchers.IO) {
                AppDatabase.restoreFromBackup(applicationContext, backupUri)
            }
            Toast.makeText(
                this@SplashActivity,
                if (success) "이전 기록 데이터를 자동으로 복원했습니다." else "복원에 실패했습니다. 새로 시작합니다.",
                Toast.LENGTH_SHORT
            ).show()
            checkPermissionsAndNavigate()
        }
    }

    private fun checkPermissionsAndNavigate() {
        val requiredPermissions = arrayOf(
            Manifest.permission.CAMERA,
            if (android.os.Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_IMAGES else Manifest.permission.READ_EXTERNAL_STORAGE
        )
        val allGranted = requiredPermissions.all {
            ContextCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED
        }
        val destination = Intent(this, if (allGranted || getPreferences(MODE_PRIVATE).getBoolean("permissionsIntroduced", false)) MainActivity::class.java else PermissionActivity::class.java)
        if (allGranted) {
            destination.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        if (destination.component?.className == PermissionActivity::class.java.name) getPreferences(MODE_PRIVATE).edit().putBoolean("permissionsIntroduced", true).apply()
        startActivity(destination)
        overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
        finish()
    }
}

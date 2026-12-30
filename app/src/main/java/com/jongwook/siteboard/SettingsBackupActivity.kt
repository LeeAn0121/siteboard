package com.jongwook.siteboard

import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.lifecycle.lifecycleScope
import com.jongwook.siteboard.databinding.ActivitySettingsBackupBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class SettingsBackupActivity : SiteboardActivity() {
    private lateinit var binding: ActivitySettingsBackupBinding
    private val drive = DriveConnection(this) { action, token ->
        if (action == "export") exportSettingsToDrive(token) else importSettingsFromDrive(token)
    }

    private val exportSettingsLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) exportSettingsToUri(uri)
    }

    private val importSettingsLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) importSettingsFromUri(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySettingsBackupBinding.inflate(layoutInflater)
        setContentView(binding.root)

        ViewCompat.setOnApplyWindowInsetsListener(binding.layoutTop) { v, insets ->
            val statusBars = insets.getInsets(WindowInsetsCompat.Type.statusBars())
            v.updatePadding(top = statusBars.top + (8 * resources.displayMetrics.density).toInt())
            insets
        }

        drive.restore()
        binding.btnBack.setOnClickListener { finish() }
        binding.btnExportSettings.setOnClickListener {
            val name = "siteboard_settings_${SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(Date())}.json"
            exportSettingsLauncher.launch(name)
        }
        binding.btnDriveExportSettings.setOnClickListener {
            drive.start("export")
        }
        binding.btnImportSettings.setOnClickListener {
            importSettingsLauncher.launch(arrayOf("application/json", "*/*"))
        }
        binding.btnDriveImportSettings.setOnClickListener {
            drive.start("import")
        }
    }

    private fun exportSettingsToUri(uri: Uri) {
        lifecycleScope.launch(Dispatchers.IO) {
            try {
                val json = SettingsBackupManager.buildSettingsBackupJson(this@SettingsBackupActivity)
                contentResolver.openOutputStream(uri, "wt")?.use { out ->
                    out.write(json.toByteArray(Charsets.UTF_8))
                } ?: throw IllegalStateException("출력 스트림을 열 수 없습니다.")
                withContext(Dispatchers.Main) {
                    Toast.makeText(this@SettingsBackupActivity, "설정 파일을 저장했습니다.", Toast.LENGTH_SHORT).show()
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    Toast.makeText(this@SettingsBackupActivity, "설정 내보내기 실패: ${e.message}", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun importSettingsFromUri(uri: Uri) {
        lifecycleScope.launch(Dispatchers.IO) {
            try {
                val raw = contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                    ?: throw IllegalStateException("파일을 읽을 수 없습니다.")
                applyImportedSettings(raw)
                withContext(Dispatchers.Main) {
                    Toast.makeText(this@SettingsBackupActivity, "설정을 불러왔습니다.", Toast.LENGTH_SHORT).show()
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    Toast.makeText(this@SettingsBackupActivity, "설정 불러오기 실패: ${e.message}", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun exportSettingsToDrive(token: String) {
        lifecycleScope.launch(Dispatchers.IO) {
            try {
                val folders = CloudBackupManager.findOrCreateBackupFolders(applicationContext, token)
                val ts = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(Date())
                CloudBackupManager.upload(
                    token,
                    "siteboard_settings_$ts.json",
                    SettingsBackupManager.buildSettingsBackupJson(applicationContext),
                    folders.settingsId
                )
                withContext(Dispatchers.Main) {
                    Toast.makeText(this@SettingsBackupActivity, "Drive에 설정을 백업했습니다.", Toast.LENGTH_SHORT).show()
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    Toast.makeText(this@SettingsBackupActivity, "Drive 백업 실패: ${e.message}", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun importSettingsFromDrive(token: String) {
        lifecycleScope.launch(Dispatchers.IO) {
            try {
                val latest = CloudBackupManager.findLatestSettingsBackup(applicationContext, token)
                    ?: throw IllegalStateException("Drive 설정 백업 파일이 없습니다.")
                val raw = CloudBackupManager.downloadFile(token, latest.id)
                applyImportedSettings(raw)
                withContext(Dispatchers.Main) {
                    Toast.makeText(this@SettingsBackupActivity, "Drive에서 최신 설정을 복원했습니다.", Toast.LENGTH_SHORT).show()
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    Toast.makeText(this@SettingsBackupActivity, "Drive 복원 실패: ${e.message}", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun applyImportedSettings(raw: String) {
        SettingsBackupManager.applySettingsBackupJson(this@SettingsBackupActivity, raw)
        ReminderScheduler.setEnabled(
            applicationContext,
            ReminderScheduler.isEnabled(applicationContext)
        )
        SiteboardWidgetManager.refreshAll(applicationContext)
        AppDatabase.backupNow(applicationContext)
    }
}

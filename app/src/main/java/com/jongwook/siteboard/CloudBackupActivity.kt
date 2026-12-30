package com.jongwook.siteboard

import kotlin.coroutines.resume
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.lifecycle.lifecycleScope
import com.jongwook.siteboard.databinding.ActivityCloudBackupBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

class CloudBackupActivity : SiteboardActivity() {

    private lateinit var binding: ActivityCloudBackupBinding
    private var listRequest = 0
    private val statusListener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> renderStatus() }

    override fun onStart() {
        super.onStart()
        DriveBackupWorker.prefs(this).registerOnSharedPreferenceChangeListener(statusListener)
        renderStatus()
    }

    override fun onStop() {
        DriveBackupWorker.prefs(this).unregisterOnSharedPreferenceChangeListener(statusListener)
        super.onStop()
    }

    private fun renderStatus() {
        val prefs = DriveBackupWorker.prefs(this)
        binding.switchWifiOnly.apply {
            setOnCheckedChangeListener(null)
            isChecked = prefs.getBoolean("unmetered", false)
            setOnCheckedChangeListener { _, value ->
                prefs.edit().putBoolean("unmetered", value).apply()
                DriveBackupWorker.schedule(this@CloudBackupActivity)
                DriveBackupWorker.changed(this@CloudBackupActivity)
            }
        }
        binding.autoStatus.text = if (!DriveBackupWorker.enabled(this)) "수동 백업만 사용 중" else
            DriveBackupWorker.prefs(this).getString("status", "변경 후 및 6시간 주기로 자동 백업")
    }

    private val drive = DriveConnection(this) { action, token ->
        updateUI(DriveConnection.account(this))
        when (action.substringBefore(':')) {
            "upload" -> performUpload(token)
            "restore", "delete" -> {
                val (_, id, name) = action.split(':', limit = 3)
                val file = CloudBackupManager.DriveFile(id, name, "", 0L)
                if (action.startsWith("restore:")) performRestore(file, token) else performDelete(file, token)
            }
            else -> loadBackupList(token)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityCloudBackupBinding.inflate(layoutInflater)
        setContentView(binding.root)

        ViewCompat.setOnApplyWindowInsetsListener(binding.layoutHeader) { v, insets ->
            val sb = insets.getInsets(WindowInsetsCompat.Type.statusBars())
            v.updatePadding(top = sb.top + (8 * resources.displayMetrics.density).toInt())
            insets
        }

        drive.restore()
        binding.btnBack.setOnClickListener { finish() }
        binding.btnSignIn.setOnClickListener { drive.start("list", choose = true) }
        binding.btnSignOut.setOnClickListener {
            if (!drive.busy && binding.btnUpload.isEnabled) {
                DriveConnection.disconnect(this)
                updateUI(null)
            } else Toast.makeText(this, "진행 중인 작업이 끝나면 연결을 해제할 수 있습니다.", Toast.LENGTH_SHORT).show()
        }
        binding.btnUpload.setOnClickListener { drive.start("upload") }
        binding.btnRefreshList.setOnClickListener { drive.start("list") }
        binding.etFolderName.setText(CloudBackupManager.getBackupFolderName(this))
        binding.btnSaveFolder.setOnClickListener {
            CloudBackupManager.setBackupFolderName(this,binding.etFolderName.text.toString())
            if (DriveConnection.account(this) != null) drive.start("list")
        }
        val name = DriveConnection.account(this)
        updateUI(name)
        if (name != null && (savedInstanceState == null || !drive.busy)) drive.start("list")
    }

    private fun updateUI(account: String?) {
        binding.layoutFolderSetting.visibility = if (account == null) View.GONE else View.VISIBLE
        if (account != null) {
            binding.layoutSignedOut.visibility = View.GONE
            binding.layoutSignedIn.visibility = View.VISIBLE
            binding.layoutUpload.visibility = View.VISIBLE
            binding.layoutBackupList.visibility = View.VISIBLE
            binding.tvDisplayName.text = account
            binding.tvEmail.text = "Google Drive"
            binding.autoBackup.setOnCheckedChangeListener(null)
            binding.autoBackup.isChecked = DriveBackupWorker.enabled(this)
            binding.autoBackup.setOnCheckedChangeListener { _, checked ->
                DriveBackupWorker.prefs(this).edit().putBoolean("enabled", checked).remove("status").apply()
                DriveBackupWorker.schedule(applicationContext)
                renderStatus()
            }
            renderStatus()
        } else {
            listRequest++
            binding.containerBackupItems.removeAllViews()
            binding.layoutSignedOut.visibility = View.VISIBLE
            binding.layoutSignedIn.visibility = View.GONE
            binding.layoutUpload.visibility = View.GONE
            binding.layoutBackupList.visibility = View.GONE
        }
    }

    private fun performUpload(token: String) {
        binding.layoutProgress.visibility = View.VISIBLE
        binding.tvProgressMessage.text = "업로드 중..."
        binding.btnUpload.isEnabled = false

        lifecycleScope.launch(Dispatchers.IO) {
            try {
                
                val images = CloudBackupManager.backup(applicationContext, token, automatic = false) { current, total ->
                    if (total > 0) lifecycleScope.launch(Dispatchers.Main) {
                        binding.tvProgressMessage.text = "사진 확인 중… ($current/$total)"
                    }
                }

                withContext(Dispatchers.Main) {
                    binding.layoutProgress.visibility = View.GONE
                    binding.btnUpload.isEnabled = true
                    if (images.missing > 0) {
                        AlertDialog.Builder(this@CloudBackupActivity)
                            .setTitle("일부 사진을 제외하고 백업했습니다")
                            .setMessage("기록 ${images.posts.size}건과 사진 ${images.driveIds.size}장을 저장했습니다. 기기에서 읽을 수 없는 사진 ${images.missing}장은 이번 백업으로 복구할 수 없습니다.")
                            .setPositiveButton("확인", null).show()
                    } else {
                        Toast.makeText(this@CloudBackupActivity, "Google Drive 백업 완료", Toast.LENGTH_LONG).show()
                    }
                    loadBackupList(token)
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    binding.layoutProgress.visibility = View.GONE
                    binding.btnUpload.isEnabled = true
                    val msg = e.message ?: ""
                    if (msg.contains("quota", ignoreCase = true) || msg.contains("full", ignoreCase = true)) {
                        SiteboardNotificationManager.showStorageFullNotification(this@CloudBackupActivity)
                        Toast.makeText(this@CloudBackupActivity, "드라이브 용량이 부족합니다.", Toast.LENGTH_LONG).show()
                    } else {
                        Toast.makeText(this@CloudBackupActivity, "업로드 실패: $msg", Toast.LENGTH_LONG).show()
                    }
                }
            }
        }
    }

    private fun loadBackupList(token: String) {
        val request = ++listRequest
        binding.containerBackupItems.removeAllViews()
        binding.tvNoBackups.visibility = View.GONE

        lifecycleScope.launch(Dispatchers.IO) {
            try {
                val files = CloudBackupManager.listSiteBackups(applicationContext, token)

                withContext(Dispatchers.Main) {
                    if (request != listRequest) return@withContext
                    if (files.isEmpty()) {
                        binding.tvNoBackups.text = "저장된 백업이 없습니다."
                        binding.tvNoBackups.visibility = View.VISIBLE
                    } else {
                        files.forEach { file -> addBackupItem(file) }
                    }
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    if (request != listRequest) return@withContext
                    binding.tvNoBackups.text = "목록을 불러오지 못했습니다. ${e.localizedMessage.orEmpty().take(160)}"
                    binding.tvNoBackups.visibility = View.VISIBLE
                }
            }
        }
    }

    private fun addBackupItem(file: CloudBackupManager.DriveFile) {
        val dp = resources.displayMetrics.density
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).also { it.topMargin = (10 * dp).toInt() }
        }

        val infoLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }

        val nameView = TextView(this).apply {
            text = file.name
            setTextColor(AppAppearance.color(this@CloudBackupActivity, R.color.text_primary))
            textSize = 13f
        }

        val dateStr = formatBackupTimestamp(file)

        val dateView = TextView(this).apply {
            text = dateStr
            setTextColor(AppAppearance.color(this@CloudBackupActivity, R.color.text_secondary))
            textSize = 11f
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).also { it.topMargin = (2 * dp).toInt() }
        }

        infoLayout.addView(nameView)
        infoLayout.addView(dateView)

        val restoreBtn = Button(this).apply {
            text = "복원"
            textSize = 12f
            setTextColor(AppAppearance.color(this@CloudBackupActivity, R.color.orange_primary))
            background = null
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                (36 * dp).toInt()
            )
            setOnClickListener { confirmRestore(file) }
        }

        val deleteBtn = Button(this).apply {
            text = "삭제"
            textSize = 12f
            setTextColor(AppAppearance.color(this@CloudBackupActivity, android.R.color.holo_red_light))
            background = null
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                (36 * dp).toInt()
            ).also { it.marginStart = (4 * dp).toInt() }
            setOnClickListener { confirmDelete(file) }
        }

        row.addView(infoLayout)
        row.addView(restoreBtn)
        row.addView(deleteBtn)

        // Divider above item (except first)
        if (binding.containerBackupItems.childCount > 0) {
            val divider = View(this).apply {
                setBackgroundColor(0x20808080)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, (1 * dp).toInt()
                ).also { it.topMargin = (4 * dp).toInt() }
            }
            binding.containerBackupItems.addView(divider)
        }

        binding.containerBackupItems.addView(row)
    }

    private fun formatBackupTimestamp(file: CloudBackupManager.DriveFile): String {
        val fileNameTimestamp = file.name
            .substringAfter("siteboard_sites_", "")
            .substringBefore(".json", "")

        try {
            if (fileNameTimestamp.matches(Regex("\\d{8}_\\d{6}"))) {
                val parsed = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault())
                    .parse(fileNameTimestamp)
                if (parsed != null) {
                    return SimpleDateFormat("yyyy.MM.dd HH:mm:ss", Locale.getDefault()).format(parsed)
                }
            }
        } catch (_: Exception) {
        }

        return try {
            val sdf = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US).apply {
                timeZone = TimeZone.getTimeZone("UTC")
            }
            val parsed = sdf.parse(file.createdTime)
            SimpleDateFormat("yyyy.MM.dd HH:mm:ss", Locale.getDefault()).format(parsed ?: Date())
        } catch (_: Exception) {
            file.createdTime
        }
    }

    private fun confirmRestore(file: CloudBackupManager.DriveFile) {
        drive.start("restore:${file.id}:${file.name}")
    }

    private fun performRestore(file: CloudBackupManager.DriveFile, token: String) {
        binding.layoutProgress.visibility = View.VISIBLE
        binding.tvProgressMessage.text = "복원 중..."
        binding.btnUpload.isEnabled = false

        lifecycleScope.launch(Dispatchers.IO) {
            try {
                // 1. 데이터 복원 (Posts)
                val json = CloudBackupManager.downloadFile(token, file.id)
                var settingsJson: String? = null

                // 2. 설정 복원 시도 (파일명에서 타임스탬프 추출)
                val ts = file.name.substringAfter("siteboard_sites_", "").substringBefore(".json", "")
                if (ts.isNotEmpty()) {
                    val settingsFileName = "siteboard_settings_$ts.json"
                    val settingsFolderId = CloudBackupManager.findOrCreateBackupFolders(applicationContext, token).settingsId
                    val settingsFile = CloudBackupManager.findFileByName(token, settingsFileName, settingsFolderId)
                    if (settingsFile != null) {
                        settingsJson = CloudBackupManager.downloadFile(token, settingsFile)
                        org.json.JSONObject(settingsJson)
                    }
                }

                val records = org.json.JSONArray(json)
                require(records.length() > 0) { "빈 백업입니다. 현재 기록을 유지합니다." }
                val current = AppDatabase.getDatabase(applicationContext).postDao().getAllPostsOnce().size
                val items = (0 until records.length()).map { records.getJSONObject(it) }
                val sites = items.map { it.optString("title") }.distinct().size
                val photos = items.count { it.optString("driveImageFileId").isNotBlank() }
                val approved = withContext(Dispatchers.Main) {
                    kotlinx.coroutines.suspendCancellableCoroutine<Boolean> { continuation ->
                        fun done(value: Boolean) { if (continuation.isActive) continuation.resume(value) }
                        val dialog = AlertDialog.Builder(this@CloudBackupActivity)
                            .setTitle("백업 복원 전 확인")
                            .setMessage("${file.name}\n현장 ${sites}곳 · 사진 ${photos}장 · 설정 ${if (settingsJson == null) "없음" else "포함"}\n현재 기록 ${current}건을 백업 기록 ${records.length()}건으로 교체합니다.")
                            .setPositiveButton("교체 및 복원") { _, _ -> done(true) }
                            .setNegativeButton("취소") { _, _ -> done(false) }
                            .setOnCancelListener { done(false) }.show()
                        continuation.invokeOnCancellation { runOnUiThread { dialog.dismiss() } }
                    }
                }
                if (!approved) {
                    withContext(Dispatchers.Main) {
                        binding.layoutProgress.visibility = View.GONE
                        binding.btnUpload.isEnabled = true
                    }
                    return@launch
                }
                val count = CloudBackupManager.restoreFromJson(applicationContext, json, token)
                settingsJson?.let { SettingsBackupManager.applySettingsBackupJson(applicationContext, it) }
                val summary = if (settingsJson == null) "기록 ${count}건 복원 · 연결된 설정 파일 없음" else "기록 ${count}건과 설정 복원 완료"
                withContext(Dispatchers.Main) {
                    binding.layoutProgress.visibility = View.GONE
                    binding.btnUpload.isEnabled = true
                    Toast.makeText(this@CloudBackupActivity,
                        summary, Toast.LENGTH_LONG).show()
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    binding.layoutProgress.visibility = View.GONE
                    binding.btnUpload.isEnabled = true
                    Toast.makeText(this@CloudBackupActivity,
                        "복원 실패: ${e.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun confirmDelete(file: CloudBackupManager.DriveFile) {
        AlertDialog.Builder(this)
            .setTitle("백업 삭제")
            .setMessage("'${file.name}'\n\n이 백업 파일을 정말 삭제하시겠습니까? 이 작업은 되돌릴 수 없습니다.")
            .setPositiveButton("삭제") { _, _ -> drive.start("delete:${file.id}:${file.name}") }
            .setNegativeButton("취소", null)
            .show()
    }

    private fun performDelete(file: CloudBackupManager.DriveFile, token: String) {
        binding.layoutProgress.visibility = View.VISIBLE
        binding.tvProgressMessage.text = "삭제 중..."
        binding.btnUpload.isEnabled = false

        lifecycleScope.launch(Dispatchers.IO) {
            try {
                CloudBackupManager.deleteFile(token, file.id)

                // 연결된 settings 파일도 삭제 시도
                val ts = file.name.substringAfter("siteboard_sites_", "").substringBefore(".json", "")
                if (ts.isNotEmpty()) {
                    val settingsFileName = "siteboard_settings_$ts.json"
                    val settingsFolderId = CloudBackupManager.findOrCreateBackupFolders(applicationContext, token).settingsId
                    val settingsFileId = CloudBackupManager.findFileByName(token, settingsFileName, settingsFolderId)
                    if (settingsFileId != null) {
                        CloudBackupManager.deleteFile(token, settingsFileId)
                    }
                }

                withContext(Dispatchers.Main) {
                    binding.layoutProgress.visibility = View.GONE
                    binding.btnUpload.isEnabled = true
                    Toast.makeText(this@CloudBackupActivity,
                        "백업 파일 삭제 완료: ${file.name}", Toast.LENGTH_LONG).show()
                    drive.start("list")
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    binding.layoutProgress.visibility = View.GONE
                    binding.btnUpload.isEnabled = true
                    Toast.makeText(this@CloudBackupActivity,
                        "백업 파일 삭제 실패: ${e.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }
}

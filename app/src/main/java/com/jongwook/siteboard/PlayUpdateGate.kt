package com.jongwook.siteboard

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.lifecycle.lifecycleScope
import com.google.android.play.core.appupdate.AppUpdateInfo
import com.google.android.play.core.appupdate.AppUpdateManagerFactory
import com.google.android.play.core.appupdate.AppUpdateOptions
import com.google.android.play.core.install.model.AppUpdateType
import com.google.android.play.core.install.model.UpdateAvailability
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull

/** Shared across the app's activities, including widget and restored-task entry points. */
internal class PlayUpdateGate(private val host: SiteboardActivity) {
    private companion object {
        // Activity lifecycle callbacks and Play results run on the main thread.
        var startedScreens = 0
        var checkedThisVisit = false
        const val REQUIRED_VERSION = "required_version"
    }

    private val prefs by lazy { host.getSharedPreferences("play_update", Context.MODE_PRIVATE) }
    private val manager by lazy { AppUpdateManagerFactory.create(host.applicationContext) }
    private val immediate = AppUpdateOptions.newBuilder(AppUpdateType.IMMEDIATE).build()
    private var check: Job? = null
    private var dialog: AlertDialog? = null
    private var declined = false
    private val launcher = host.registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) {
        declined = it.resultCode != Activity.RESULT_OK
        checkedThisVisit = false
    }

    fun onStart() {
        startedScreens++
    }

    fun onStop() {
        if (--startedScreens == 0) checkedThisVisit = false
    }

    fun onPause() {
        check?.cancel()
        dialog?.dismiss()
        dialog = null
    }

    fun onResume() {
        if (declined) {
            declined = false
            showRequired()
        } else if (!checkedThisVisit || updateRequired()) {
            checkPlay()
        }
    }

    private fun updateRequired() = prefs.getInt(REQUIRED_VERSION, 0) > BuildConfig.VERSION_CODE

    private fun checkPlay() {
        check?.cancel()
        dialog?.dismiss()
        dialog = AlertDialog.Builder(host)
            .setMessage("Google Play에서 최신 버전을 확인하고 있어요.")
            .setCancelable(false)
            .show()
        check = host.lifecycleScope.launch {
            val info = try {
                withTimeoutOrNull(5000L) { manager.appUpdateInfo.await() }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
            if (host.isFinishing || host.isDestroyed) return@launch
            when (info?.updateAvailability()) {
                UpdateAvailability.UPDATE_AVAILABLE,
                UpdateAvailability.DEVELOPER_TRIGGERED_UPDATE_IN_PROGRESS -> requireUpdate(info)
                UpdateAvailability.UPDATE_NOT_AVAILABLE -> {
                    // A withdrawn release should not leave testers locked out.
                    prefs.edit().remove(REQUIRED_VERSION).apply()
                    allowUse()
                }
                else -> if (updateRequired()) showRequired() else allowUse()
            }
        }
    }

    private fun allowUse() {
        checkedThisVisit = true
        dialog?.dismiss()
        dialog = null
    }

    private fun requireUpdate(info: AppUpdateInfo) {
        checkedThisVisit = false
        val target = info.availableVersionCode().coerceAtLeast(BuildConfig.VERSION_CODE + 1)
        prefs.edit().putInt(REQUIRED_VERSION, target).apply()
        val resuming = info.updateAvailability() == UpdateAvailability.DEVELOPER_TRIGGERED_UPDATE_IN_PROGRESS
        if (resuming || info.isUpdateTypeAllowed(immediate)) {
            val launched = runCatching {
                manager.startUpdateFlowForResult(info, launcher, immediate)
            }.getOrDefault(false)
            if (launched) return
        }
        showRequired()
    }

    private fun showRequired() {
        dialog?.dismiss()
        dialog = AlertDialog.Builder(host)
            .setTitle("사이트보드 업데이트가 필요해요")
            .setMessage("최신 버전을 설치한 후 사용할 수 있어요. 업데이트가 끝나면 앱을 다시 열어 주세요.")
            .setCancelable(false)
            .setPositiveButton("업데이트 다시 시도") { _, _ -> checkPlay() }
            .setNeutralButton("Play 스토어 열기") { _, _ -> openStore() }
            .setNegativeButton("종료") { _, _ -> host.finishAffinity() }
            .show()
    }

    private fun openStore() {
        val url = Uri.parse("https://play.google.com/store/apps/details?id=${host.packageName}")
        val intent = Intent(Intent.ACTION_VIEW, url)
        val opened = runCatching {
            host.startActivity(intent.setPackage("com.android.vending"))
        }.recoverCatching {
            host.startActivity(intent.setPackage(null))
        }
        if (opened.isFailure) showRequired()
    }
}

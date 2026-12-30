package com.jongwook.siteboard

import android.accounts.Account
import android.accounts.AccountManager
import android.app.Activity
import android.content.Context
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.lifecycle.lifecycleScope
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.CommonStatusCodes
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.gms.tasks.Tasks
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Keeps Google account selection and Drive consent outside the application WebView. */
internal class DriveConnection(
    private val host: SiteboardActivity,
    private val authorized: (String, String) -> Unit
) {
    private var operation = ""
    val busy get() = operation.isNotEmpty()
    private var selected = ""
    private var awaitingToken = false
    private var retriedAuthorization = false
    private val client get() = Identity.getAuthorizationClient(host)
    private val consent = host.registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) {
        if (it.resultCode == Activity.RESULT_OK || it.data != null) runCatching {
            finish(client.getAuthorizationResultFromIntent(it.data).accessToken)
        }.onFailure { failed(it, "Drive 동의 결과") }
        else failed(IllegalStateException("Drive 접근 동의가 취소되었습니다."), "Drive 동의 결과")
    }
    private val chooser = host.registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (it.resultCode == Activity.RESULT_OK) {
            selected = it.data?.getStringExtra(AccountManager.KEY_ACCOUNT_NAME).orEmpty()
            if (selected.isBlank()) failed(IllegalStateException("선택한 계정 정보를 받지 못했습니다."))
            else authorize()
        } else operation = ""
    }
    init {
        host.savedStateRegistry.registerSavedStateProvider("driveConnection") {
            android.os.Bundle().apply { putString("action", operation); putString("account", selected); putBoolean("awaiting",awaitingToken); putBoolean("retried",retriedAuthorization) }
        }
    }
    fun restore() {
        host.savedStateRegistry.consumeRestoredStateForKey("driveConnection")?.let {
            operation = it.getString("action").orEmpty()
            selected = it.getString("account").orEmpty()
            retriedAuthorization = it.getBoolean("retried")
            if (it.getBoolean("awaiting") && selected.isNotEmpty() && operation.isNotEmpty()) authorize()
        }
    }
    fun start(action: String, choose: Boolean = false) {
        if (operation.isNotEmpty()) return
        operation = action
        retriedAuthorization = false
        selected = account(host).orEmpty()
        if (choose || selected.isEmpty()) {
            runCatching { chooser.launch(AccountManager.newChooseAccountIntent(null,null,arrayOf("com.google"),null,null,null,null)) }.onFailure { failed(it, "Google 계정 선택") }
        } else authorize()
    }
    private fun authorize() {
        awaitingToken = true
        client.authorize(request(selected)).addOnSuccessListener { result ->
            if (host.isDestroyed || host.isFinishing) return@addOnSuccessListener
            awaitingToken = false
            runCatching {
                if (result.hasResolution()) consent.launch(IntentSenderRequest.Builder(requireNotNull(result.pendingIntent)).build())
                else finish(result.accessToken)
            }.onFailure { failed(it, "Drive 승인 요청") }
        }.addOnFailureListener { error ->
            if (host.isDestroyed || host.isFinishing) return@addOnFailureListener
            if ((error as? ApiException)?.statusCode == CommonStatusCodes.INTERNAL_ERROR && !retriedAuthorization) {
                retriedAuthorization = true
                host.lifecycleScope.launch {
                    delay(750)
                    if (!host.isFinishing && operation.isNotEmpty()) authorize()
                }
            } else {
                failed(error, "Drive 승인 요청")
            }
        }
    }
    private fun finish(token: String?) {
        require(!token.isNullOrEmpty()) { "Google에서 Drive 접근 권한을 받지 못했습니다." }
        host.getSharedPreferences(PREF,0).edit().putString("name",selected).apply()
        DriveBackupWorker.schedule(host.applicationContext)
        val action = operation
        operation = ""
        authorized(action,token)
    }
    private fun failed(error: Throwable, stage: String = "Google 계정 선택") {
        awaitingToken = false
        operation = ""
        val code = (error as? ApiException)?.statusCode
        val message = when(code) {
            CommonStatusCodes.INTERNAL_ERROR -> "Google Play 서비스에서 Drive 연결을 완료하지 못했습니다. 다시 연결해 주세요. 오류 코드 8"
            10 -> "앱의 Google 인증 설정을 확인해야 합니다. 오류 코드 10"
            7 -> "네트워크 연결을 확인한 뒤 다시 시도해 주세요. 오류 코드 7"
            else -> error.localizedMessage ?: "다시 시도해 주세요."
        }
        val dialog = AlertDialog.Builder(host).setTitle("Google Drive 연결 실패").setMessage(message).setPositiveButton("확인",null)
        if (code != null) dialog.setNeutralButton("오류 정보 복사") { _,_ ->
            val details = "Google Drive 인증 · $stage · 오류 $code · ${host.packageName} · ${BuildConfig.VERSION_NAME_FULL}"
            val clipboard = host.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
            clipboard.setPrimaryClip(android.content.ClipData.newPlainText("로그인 오류",details))
        }
        dialog.show()
    }

    companion object {
        private const val PREF = "DriveAccount"
        fun account(ctx: Context): String? {
            val prefs = ctx.getSharedPreferences(PREF,0)
            return if (prefs.contains("name")) prefs.getString("name",null)?.ifBlank { null }
                else GoogleSignIn.getLastSignedInAccount(ctx)?.email
        }
        fun disconnect(ctx: Context) {
            ctx.getSharedPreferences(PREF,0).edit().putString("name","").apply()
            DriveBackupWorker.schedule(ctx)
            DriveBackupWorker.prefs(ctx).edit().remove("status").remove("snapshot").remove("digest").apply()
        }
        private fun request(name: String) = AuthorizationRequest.builder().setAccount(Account(name,"com.google"))
            .setRequestedScopes(listOf(CloudBackupManager.DRIVE_SCOPE)).build()
        fun backgroundToken(ctx: Context, name: String): String? {
            val result = Tasks.await(Identity.getAuthorizationClient(ctx).authorize(request(name)),30,java.util.concurrent.TimeUnit.SECONDS)
            return if (result.hasResolution()) null else result.accessToken
        }
    }
}

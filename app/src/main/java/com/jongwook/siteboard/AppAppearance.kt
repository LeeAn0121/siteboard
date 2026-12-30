package com.jongwook.siteboard

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.util.TypedValue
import androidx.annotation.AttrRes
import androidx.annotation.ColorRes
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat

enum class AppearanceMode(val key: String, val title: String, val description: String, val style: Int, val preview: Int) {
    NOTEBOOK("notebook", "현장 노트", "화이트 · 인디고\n현장별 기록을 한눈에", R.style.Theme_Siteboard_Notebook, R.drawable.theme_preview_notebook),
    JOURNAL("journal", "사진 작업일지", "페이퍼 · 그린\n사진과 날짜 중심", R.style.Theme_Siteboard_Journal, R.drawable.theme_preview_journal),
    INSPECTION("inspection", "오늘의 점검", "라이트 블루\n오늘의 점검과 일정", R.style.Theme_Siteboard_Inspection, R.drawable.theme_preview_inspection)
}

object AppAppearance {
    private const val KEY = "appearance_mode"
    fun current(context: Context): AppearanceMode {
        val key = context.getSharedPreferences("SiteboardPrefs", Context.MODE_PRIVATE).getString(KEY, AppearanceMode.NOTEBOOK.key)
        return AppearanceMode.values().firstOrNull { it.key == key } ?: AppearanceMode.NOTEBOOK
    }
    fun select(context: Context, mode: AppearanceMode) {
        context.getSharedPreferences("SiteboardPrefs", Context.MODE_PRIVATE).edit().putString(KEY, mode.key).apply()
    }
    fun attr(context: Context, @AttrRes id: Int): Int {
        val value = TypedValue()
        check(context.theme.resolveAttribute(id, value, true)) { "Missing appearance attribute $id" }
        return if (value.resourceId != 0) ContextCompat.getColor(context, value.resourceId) else value.data
    }
    /** Legacy UI resource IDs map to the shared theme; widget and exported-image colors stay fixed. */
    fun color(context: Context, @ColorRes id: Int): Int {
        val role = when (id) {
            R.color.orange_primary -> R.attr.sbAccent
            R.color.orange_deep -> R.attr.sbAccentStrong
            R.color.orange_soft_overlay -> R.attr.sbAccentSoft
            R.color.surface_dark -> R.attr.sbSurface
            R.color.surface_elevated, R.color.surface_glass -> R.attr.sbRaised
            R.color.text_primary -> R.attr.sbText
            R.color.text_secondary -> R.attr.sbMuted
            R.color.text_tertiary -> R.attr.sbSubtle
            R.color.stroke_subtle -> R.attr.sbStroke
            R.color.danger_accent, android.R.color.holo_red_light, android.R.color.holo_red_dark -> R.attr.sbDanger
            R.color.mint_accent, R.color.teal_accent -> R.attr.sbSuccess
            R.color.surface_overlay -> R.attr.sbOverlay
            // Existing imperative controls use this as text on a primary/status fill.
            R.color.bg_dark -> R.attr.sbOnAccent
            else -> return ContextCompat.getColor(context, id)
        }
        return attr(context, role)
    }
}

/** Apply the selected palette before any view or restored fragment is inflated. */
open class SiteboardActivity : AppCompatActivity() {
    private val playUpdates = PlayUpdateGate(this)

    override fun onStart() {
        super.onStart()
        playUpdates.onStart()
    }

    override fun onPostResume() {
        super.onPostResume()
        if (!isFinishing && this !is SplashActivity) playUpdates.onResume()
    }

    override fun onPause() {
        playUpdates.onPause()
        super.onPause()
    }

    override fun onStop() {
        playUpdates.onStop()
        super.onStop()
    }

    private lateinit var appliedAppearance: AppearanceMode
    override fun onCreate(savedInstanceState: Bundle?) {
        appliedAppearance = AppAppearance.current(this)
        setTheme(appliedAppearance.style)
        super.onCreate(savedInstanceState)
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = true
            isAppearanceLightNavigationBars = true
        }
    }
    private var formPage: WebFormPage? = null
    override fun onPostCreate(savedInstanceState: Bundle?) {
        super.onPostCreate(savedInstanceState)
        if (this is StudioActivity || this is SplashActivity || (this is MainActivity && !intent.getBooleanExtra("classic_workspace", false))) return
        val content = findViewById<android.widget.FrameLayout>(android.R.id.content)
        val controls = content.getChildAt(0) ?: return
        formPage = WebFormPage(this, controls, content)
    }
    override fun onDestroy() {
        formPage?.close()
        super.onDestroy()
    }
    override fun onResume() {
        super.onResume()
        if (::appliedAppearance.isInitialized && appliedAppearance != AppAppearance.current(this) && !isFinishing) recreate()
    }
}

internal fun android.content.res.Configuration.isNightModeActiveCompat(): Boolean =
    uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK == android.content.res.Configuration.UI_MODE_NIGHT_YES

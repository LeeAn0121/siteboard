package com.jongwook.siteboard

import android.content.res.ColorStateList
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.TextView
import androidx.appcompat.view.ContextThemeWrapper
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import com.google.android.material.card.MaterialCardView
import com.jongwook.siteboard.databinding.ActivityAppearanceSettingsBinding

class AppearanceSettingsActivity : SiteboardActivity() {
    private lateinit var binding: ActivityAppearanceSettingsBinding
    private var selected = AppearanceMode.NOTEBOOK
    private val rows = mutableMapOf<AppearanceMode, Pair<MaterialCardView, RadioButton>>()
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        binding = ActivityAppearanceSettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)
        selected = AppearanceMode.values().firstOrNull { it.key == savedInstanceState?.getString("selected") } ?: AppAppearance.current(this)
        ViewCompat.setOnApplyWindowInsetsListener(binding.layoutTop) { view, insets ->
            view.updatePadding(top = insets.getInsets(WindowInsetsCompat.Type.statusBars()).top + dp(12)); insets
        }
        ViewCompat.setOnApplyWindowInsetsListener(binding.layoutBottom) { view, insets ->
            view.updatePadding(bottom = insets.getInsets(WindowInsetsCompat.Type.navigationBars()).bottom + dp(16)); insets
        }
        binding.btnBack.setOnClickListener { finish() }
        AppearanceMode.values().forEach { mode -> addOption(mode) }
        binding.btnApplyTheme.setOnClickListener {
            AppAppearance.select(this, selected)
            setResult(RESULT_OK)
            finish()
        }
        renderSelection()
    }
    private fun addOption(mode: AppearanceMode) {
        val wrapped = ContextThemeWrapper(this, mode.style)
        val accent = AppAppearance.attr(wrapped, R.attr.sbAccent)
        val card = MaterialCardView(this).apply {
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(14) }
            radius = dp(14).toFloat(); cardElevation = 0f
            setCardBackgroundColor(AppAppearance.attr(wrapped, R.attr.sbCanvas))
            isClickable = true; isFocusable = true
            contentDescription = "${mode.title}, ${mode.description}"
            setOnClickListener { selected = mode; renderSelection() }
        }
        val content = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(14),dp(14),dp(14),dp(14)) }
        content.addView(ImageView(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(76),dp(164))
            scaleType = ImageView.ScaleType.FIT_CENTER; setImageResource(mode.preview)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        })
        content.addView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0,-2,1f).apply { marginStart = dp(18); marginEnd = dp(8) }
            addView(TextView(this@AppearanceSettingsActivity).apply {
                text = mode.title; textSize = 18f; setTypeface(typeface,android.graphics.Typeface.BOLD)
                setTextColor(AppAppearance.attr(wrapped,R.attr.sbText))
            })
            addView(TextView(this@AppearanceSettingsActivity).apply {
                text = mode.description; textSize = 13f; setLineSpacing(dp(4).toFloat(),1f)
                setTextColor(AppAppearance.attr(wrapped,R.attr.sbMuted))
                layoutParams = LinearLayout.LayoutParams(-1,-2).apply { topMargin = dp(8) }
            })
        })
        val radio = RadioButton(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(32),dp(48)); buttonTintList = ColorStateList.valueOf(accent)
            isClickable = false; isFocusable = false; importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        content.addView(radio);card.addView(content);binding.themeOptions.addView(card);rows[mode] = card to radio
    }
    private fun renderSelection() {
        rows.forEach { (mode,pair) ->
            val accent = AppAppearance.attr(ContextThemeWrapper(this,mode.style),R.attr.sbAccent)
            pair.first.strokeWidth = dp(if(mode == selected) 2 else 1)
            pair.first.strokeColor = if(mode == selected) accent else AppAppearance.attr(this,R.attr.sbStroke)
            pair.second.isChecked = mode == selected
            pair.first.isSelected = mode == selected
            pair.first.contentDescription = "${mode.title}, ${mode.description}" + if(mode == selected) ", 선택됨" else ""
        }
        binding.btnApplyTheme.isEnabled = selected != AppAppearance.current(this)
        binding.btnApplyTheme.alpha = if(binding.btnApplyTheme.isEnabled) 1f else 0.5f
        binding.btnApplyTheme.text = if(selected == AppAppearance.current(this)) "사용 중인 테마" else "${selected.title} 적용"
    }
    override fun onSaveInstanceState(outState: Bundle) { super.onSaveInstanceState(outState);outState.putString("selected",selected.key) }
    private fun dp(value: Int) = (value*resources.displayMetrics.density).toInt()
}

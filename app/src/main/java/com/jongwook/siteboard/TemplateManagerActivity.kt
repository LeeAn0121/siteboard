package com.jongwook.siteboard

import android.os.Bundle
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import com.jongwook.siteboard.databinding.ActivityTemplateManagerBinding

class TemplateManagerActivity : SiteboardActivity() {
    private lateinit var binding: ActivityTemplateManagerBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityTemplateManagerBinding.inflate(layoutInflater)
        setContentView(binding.root)

        ViewCompat.setOnApplyWindowInsetsListener(binding.layoutTop) { v, insets ->
            val statusBars = insets.getInsets(WindowInsetsCompat.Type.statusBars())
            v.updatePadding(top = statusBars.top + (8 * resources.displayMetrics.density).toInt())
            insets
        }

        binding.btnBack.setOnClickListener { finish() }
        renderTemplates()
    }

    override fun onResume() {
        super.onResume()
        renderTemplates()
    }

    private fun renderTemplates() {
        val items = RecordTemplateStore.getAll(this)
        binding.layoutTemplateItems.removeAllViews()
        binding.tvTemplateEmpty.visibility = if (items.isEmpty()) View.VISIBLE else View.GONE
        binding.layoutTemplateItems.addView(android.widget.Button(this).apply {
            text = "템플릿 만들기"
            setOnClickListener { editTemplate(null) }
        })
        items.forEach { template ->
            binding.layoutTemplateItems.addView(
                LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    background = ContextCompat.getDrawable(this@TemplateManagerActivity, R.drawable.bg_action_row)
                    setPadding(dp(16), dp(14), dp(16), dp(14))
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply {
                        topMargin = dp(10)
                    }
                    addView(TextView(context).apply {
                        text = template.name
                        textSize = 16f
                        setTypeface(typeface, android.graphics.Typeface.BOLD)
                        setTextColor(AppAppearance.color(context, R.color.text_primary))
                    })
                    addView(TextView(context).apply {
                        text = "${template.title.ifBlank { "현장명 미지정" }} · ${template.description.take(40)}"
                        textSize = 12f
                        setPadding(0, dp(4), 0, 0)
                        setTextColor(AppAppearance.color(context, R.color.text_secondary))
                    })
                    addView(android.widget.Button(context).apply {
                        text = "수정"
                        contentDescription = "${template.name} 템플릿 수정"
                        setOnClickListener { editTemplate(template) }
                    })
                    addView(android.widget.Button(context).apply {
                        text = "삭제"
                        contentDescription = "${template.name} 템플릿 삭제"
                        setOnClickListener {
                        androidx.appcompat.app.AlertDialog.Builder(this@TemplateManagerActivity)
                            .setTitle("템플릿 삭제")
                            .setMessage("${template.name} 템플릿을 삭제할까요?")
                            .setPositiveButton("삭제") { _, _ ->
                                RecordTemplateStore.delete(this@TemplateManagerActivity, template.id)
                                renderTemplates()
                            }
                            .setNegativeButton("취소", null)
                            .show()
                        }
                    })
                }
            )
        }
    }

    private fun editTemplate(template: RecordTemplate?) {
        val fields = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), dp(8))
        }
        fun field(label: String, value: String?, multiline: Boolean = false): android.widget.EditText {
            val input = android.widget.EditText(this).apply {
                id = View.generateViewId()
                setSingleLine(!multiline)
                setText(value.orEmpty())
            }
            fields.addView(TextView(this).apply { text = label; labelFor = input.id })
            fields.addView(input)
            return input
        }
        val name = field("템플릿 이름 (필수)", template?.name)
        val savedValues = template?.values().orEmpty()
        val editors = FieldDefManager.activeFields(this).associate { definition ->
            definition.id to field(definition.label, savedValues[definition.id],
                definition.id == FieldDefManager.ID_DESC || definition.id == FieldDefManager.ID_MEMO)
        }
        val dialog = androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle(if (template == null) "템플릿 만들기" else "템플릿 수정")
            .setView(android.widget.ScrollView(this).apply { addView(fields) })
            .setNegativeButton("취소", null).setPositiveButton("저장", null).show()
        dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            if (name.text.isBlank()) { name.error = "이름을 입력하세요"; name.requestFocus() }
            else {
                val nameText = name.text.toString().trim()
                val updated = (template ?: RecordTemplate(RecordTemplateStore.nextId(), nameText, "", "", "", ""))
                    .copy(name = nameText).withValues(savedValues + editors.mapValues { it.value.text.toString().trim() })
                RecordTemplateStore.save(this, updated)
                dialog.dismiss()
                renderTemplates()
            }
        }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}

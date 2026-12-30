package com.jongwook.siteboard

import android.content.Intent
import android.graphics.Matrix
import android.net.Uri
import android.os.Bundle
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.lifecycle.lifecycleScope
import com.jongwook.siteboard.databinding.ActivityDetailBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class DetailActivity : SiteboardActivity() {
    private lateinit var binding: ActivityDetailBinding
    private val db by lazy { AppDatabase.getDatabase(this) }

    private val imgMatrix = Matrix()
    private var curScale = 1f
    private var lastX = 0f
    private var lastY = 0f
    private var pointerId = MotionEvent.INVALID_POINTER_ID

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityDetailBinding.inflate(layoutInflater)
        setContentView(binding.root)

        // 시스템바 인셋 처리
        ViewCompat.setOnApplyWindowInsetsListener(binding.layoutHeader) { v, insets ->
            val sb = insets.getInsets(WindowInsetsCompat.Type.statusBars())
            v.updatePadding(top = sb.top + (8 * resources.displayMetrics.density).toInt())
            insets
        }
        ViewCompat.setOnApplyWindowInsetsListener(binding.layoutBottom) { v, insets ->
            val nb = insets.getInsets(WindowInsetsCompat.Type.navigationBars())
            v.updatePadding(bottom = nb.bottom + (14 * resources.displayMetrics.density).toInt())
            insets
        }

        val id              = intent.getIntExtra("id", -1)
        val title           = intent.getStringExtra("title") ?: "제목 없음"
        val desc            = intent.getStringExtra("desc") ?: ""
        val loc             = intent.getStringExtra("loc") ?: ""
        val imageUri        = intent.getStringExtra("imageUri") ?: ""
        val date            = intent.getStringExtra("date") ?: ""
        val detailLoc       = intent.getStringExtra("detailLoc") ?: ""
        val memo            = intent.getStringExtra("memo") ?: ""
        val originalUri     = intent.getStringExtra("originalUri") ?: ""
        val extraFields     = intent.getStringExtra("extraFields") ?: ""

        binding.tvDetailTitle.text    = title
        val updatedAt = intent.getStringExtra("updatedAt").orEmpty()
        binding.tvDetailDate.text = "등록일 · $date\n마지막 수정일 · ${updatedAt.ifBlank { "기록 없음" }}"
        bindCaptureLocation(loc)

        binding.layoutDesc.visibility = android.view.View.GONE
        binding.layoutDetailLocation.visibility = android.view.View.GONE
        binding.layoutMemo.visibility = android.view.View.GONE
        val values = FieldDefManager.readExtraValues(extraFields) + mapOf(
            FieldDefManager.ID_DESC to desc, FieldDefManager.ID_DETAIL_LOC to detailLoc, FieldDefManager.ID_MEMO to memo
        )
        for (field in FieldDefManager.activeFields(this)) {
            values[field.id]?.takeIf { it.isNotBlank() }?.let { addExtraFieldCard(field.label, it) }
        }

        if (imageUri.isNotEmpty()) {
            try { binding.ivDetailImage.setImageURI(Uri.parse(imageUri)) }
            catch (e: Exception) { e.printStackTrace() }
        }

        binding.ivDetailImage.post { initMatrix() }

        binding.btnBack.setOnClickListener { finish() }
        binding.btnOpenOriginal.setOnClickListener {
            val targetUri = when {
                originalUri.isNotBlank() -> Uri.parse(originalUri)
                imageUri.isNotBlank() -> Uri.parse(imageUri)
                else -> null
            }

            if (targetUri == null) {
                Toast.makeText(this, "표시할 원본 이미지가 없습니다.", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }

            val openIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(targetUri, "image/*")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }

            try {
                startActivity(openIntent)
            } catch (e: Exception) {
                Toast.makeText(this, "원본 이미지를 열 수 없습니다.", Toast.LENGTH_SHORT).show()
            }
        }

        setupZoom()

        binding.btnShare.setOnClickListener {
            if (imageUri.isEmpty()) {
                Toast.makeText(this, "공유할 이미지가 없습니다.", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                type = "image/jpeg"
                putExtra(Intent.EXTRA_STREAM, Uri.parse(imageUri))
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(shareIntent, "SITEBOARD 현장 기록 공유"))
        }

        binding.btnEdit.setOnClickListener {
            startActivity(Intent(this, SubActivity::class.java).apply {
                putExtra("edit_id", id)
                putExtra("edit_title", title)
                putExtra("edit_desc", desc)
                putExtra("edit_loc", loc)
                putExtra("edit_detail_loc", detailLoc)
                putExtra("edit_memo", memo)
                putExtra("edit_imageUri", imageUri)
                putExtra("edit_originalUri", originalUri)
                putExtra("edit_date", date)
                putExtra("edit_extraFields", extraFields)
            })
            finish()
        }

        binding.btnDelete.setOnClickListener {
            if (id == -1) return@setOnClickListener
            androidx.appcompat.app.AlertDialog.Builder(this)
                .setTitle("사진을 휴지통으로 옮길까요?")
                .setMessage("설정의 사진 휴지통에서 이 기록을 복구할 수 있습니다.")
                .setNegativeButton("취소", null)
                .setPositiveButton("옮기기") { _, _ ->
                    lifecycleScope.launch {
                        val moved = withContext(Dispatchers.IO) {
                            db.postDao().trashRecords(listOf(id), System.currentTimeMillis())
                        }
                        if (moved > 0) withContext(Dispatchers.IO) {
                            AppDatabase.backupNow(applicationContext)
                            SiteboardWidgetManager.refreshAll(applicationContext)
                        }
                        finish()
                    }
                }.show()
        }
    }

    private fun bindCaptureLocation(location: String) {
        val enabled = getSharedPreferences("SiteboardPrefs", MODE_PRIVATE).getBoolean("gps_enabled", false)
        val address = RecordLocation.addressOrNull(location)
        binding.tvDetailLocation.visibility = if (enabled && address != null) View.VISIBLE else View.GONE
        if (!enabled || address == null) return

        binding.tvDetailLocation.text = address
        binding.tvDetailLocation.setOnClickListener {
            val geoUri = Uri.parse("geo:0,0?q=${Uri.encode(address)}")
            try {
                startActivity(Intent(Intent.ACTION_VIEW, geoUri))
            } catch (_: android.content.ActivityNotFoundException) {
                Toast.makeText(this, "실행할 수 있는 지도 앱이 없습니다.", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun addExtraFieldCard(label: String, value: String) {
        val dp = resources.displayMetrics.density
        val card = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            layoutParams = android.widget.LinearLayout.LayoutParams(
                android.widget.LinearLayout.LayoutParams.MATCH_PARENT,
                android.widget.LinearLayout.LayoutParams.WRAP_CONTENT
            ).also { it.topMargin = (14 * dp).toInt() }
            background = androidx.core.content.ContextCompat.getDrawable(
                this@DetailActivity, R.drawable.bg_surface_card_soft)
            val p = (14 * dp).toInt()
            setPadding(p, p, p, p)
        }
        val labelView = android.widget.TextView(this).apply {
            text = label
            setTextColor(AppAppearance.color(
                this@DetailActivity, R.color.orange_primary))
            textSize = 11f
            setTypeface(null, android.graphics.Typeface.BOLD)
        }
        val valueView = android.widget.TextView(this).apply {
            this.text = value
            setTextColor(AppAppearance.color(
                this@DetailActivity, R.color.text_primary))
            textSize = 15f
            layoutParams = android.widget.LinearLayout.LayoutParams(
                android.widget.LinearLayout.LayoutParams.MATCH_PARENT,
                android.widget.LinearLayout.LayoutParams.WRAP_CONTENT
            ).also { it.topMargin = (6 * dp).toInt() }
            setLineSpacing(4f * dp, 1f)
        }
        card.addView(labelView)
        card.addView(valueView)
        binding.containerExtraFields.addView(card)
    }

    /** 이미지를 고정 영역(fitCenter)에 맞게 초기 matrix 세팅 */
    private fun initMatrix() {
        val iv = binding.ivDetailImage
        val drawable = iv.drawable ?: return
        val dW = drawable.intrinsicWidth.toFloat()
        val dH = drawable.intrinsicHeight.toFloat()
        val vW = iv.width.toFloat()
        val vH = iv.height.toFloat()
        if (dW <= 0 || dH <= 0 || vW <= 0 || vH <= 0) return

        val scale = minOf(vW / dW, vH / dH)
        imgMatrix.setScale(scale, scale)
        imgMatrix.postTranslate((vW - dW * scale) / 2f, (vH - dH * scale) / 2f)
        curScale = scale
        iv.imageMatrix = imgMatrix
    }

    private fun setupZoom() {
        val iv = binding.ivDetailImage

        val scaleDetector = ScaleGestureDetector(this,
            object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
                override fun onScaleBegin(detector: ScaleGestureDetector): Boolean {
                    // 스크롤뷰가 터치를 가로채지 못하도록
                    binding.scrollAll.requestDisallowInterceptTouchEvent(true)
                    return true
                }
                override fun onScale(detector: ScaleGestureDetector): Boolean {
                    val drawable = iv.drawable ?: return true
                    val dW = drawable.intrinsicWidth.toFloat()
                    val dH = drawable.intrinsicHeight.toFloat()
                    val vW = iv.width.toFloat()
                    val vH = iv.height.toFloat()
                    val minScale = minOf(vW / dW, vH / dH)   // fitCenter 기준 최소 배율
                    val maxScale = minScale * 5f

                    val newScale = (curScale * detector.scaleFactor).coerceIn(minScale, maxScale)
                    val ratio = newScale / curScale
                    imgMatrix.postScale(ratio, ratio, detector.focusX, detector.focusY)
                    curScale = newScale
                    iv.imageMatrix = imgMatrix
                    return true
                }
                override fun onScaleEnd(detector: ScaleGestureDetector) {
                    // 최소 배율이면 중앙으로 복귀
                    val drawable = iv.drawable ?: return
                    val dW = drawable.intrinsicWidth.toFloat()
                    val dH = drawable.intrinsicHeight.toFloat()
                    val minScale = minOf(iv.width / dW, iv.height / dH)
                    if (curScale <= minScale * 1.05f) initMatrix()
                }
            })

        iv.setOnTouchListener { _, event ->
            scaleDetector.onTouchEvent(event)
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    lastX = event.x
                    lastY = event.y
                    pointerId = event.getPointerId(0)
                }
                MotionEvent.ACTION_MOVE -> {
                    // 확대 상태에서만 패닝, 단일 터치일 때
                    if (!scaleDetector.isInProgress && event.pointerCount == 1) {
                        val idx = event.findPointerIndex(pointerId)
                        if (idx >= 0) {
                            imgMatrix.postTranslate(event.getX(idx) - lastX, event.getY(idx) - lastY)
                            iv.imageMatrix = imgMatrix
                            lastX = event.getX(idx)
                            lastY = event.getY(idx)
                        }
                    }
                }
                MotionEvent.ACTION_POINTER_DOWN -> {
                    // 두 번째 손가락이 닿으면 스크롤 막기
                    binding.scrollAll.requestDisallowInterceptTouchEvent(true)
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    pointerId = MotionEvent.INVALID_POINTER_ID
                    binding.scrollAll.requestDisallowInterceptTouchEvent(false)
                }
            }
            true
        }
    }
}

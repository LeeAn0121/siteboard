package com.jongwook.siteboard

import androidx.core.widget.doAfterTextChanged
import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.*
import android.location.Geocoder
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.util.Log
import android.view.MotionEvent
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.lifecycleScope
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import com.google.mlkit.vision.text.TextRecognition
import com.jongwook.siteboard.databinding.ActivitySubBinding
import org.json.JSONObject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.tasks.await
import java.io.InputStream
import java.text.SimpleDateFormat
import java.util.*

class SubActivity : SiteboardActivity() {
    private lateinit var binding: ActivitySubBinding

    // 동적 필드 EditText – binding 대신 직접 참조
    private lateinit var etTitle: EditText
    private lateinit var etDesc: EditText
    private lateinit var etDetailLocation: EditText
    private lateinit var etMemo: EditText
    private val customFieldEdits = mutableMapOf<String, EditText>()

    private var currentPhotoUri: Uri? = null
    private var selectedPhotoUri: Uri? = null
    private var composerSource: Bitmap? = null
    private var lastWatermarkPreview: WatermarkPreviewState? = null
    private var watermarkTime = System.currentTimeMillis()
    private data class WatermarkPreviewState(
        val source: Bitmap, val fields: Map<String, String>, val position: String, val settings: Map<String, *>
    )

    internal fun refreshPhotoWatermarkPreview() {
        val source = composerSource ?: return
        if (isSaving) return
        val fields = collectFieldValues()
        val location = locationForSave()
        val settings = getSharedPreferences("WatermarkPrefs", MODE_PRIVATE).all
        val state = WatermarkPreviewState(source, fields, location, settings)
        if (state == lastWatermarkPreview) return
        val rendered = stampTextOnBitmap(source, fields, location, watermarkTime)
        lastWatermarkPreview = state
        binding.ivPhotoPreview.setImageBitmap(rendered)
    }

    private fun gpsEnabled() = getSharedPreferences("SiteboardPrefs", MODE_PRIVATE).getBoolean("gps_enabled", false)
    private fun locationForSave() = currentLocation.takeIf { gpsEnabled() }.orEmpty()

    private var isSaving = false
    private var photoReady = false
    private var previewJob: kotlinx.coroutines.Job? = null
    private var initialFieldValues: Map<String, String> = emptyMap()
    private val db by lazy { AppDatabase.getDatabase(this) }

    private val draftPrefs by lazy { getSharedPreferences("record_drafts_v1", MODE_PRIVATE) }
    private var draftKey = ""
    private var draftClosed = false
    private val defaults by lazy { getSharedPreferences("site_templates", MODE_PRIVATE) }
    private val saveDraftTask = Runnable { persistDraft() }

    private fun persistDraft() {
        if (isEditMode || draftClosed || !::etTitle.isInitialized) return
        val fields = collectFieldValues()
        if (fields == initialFieldValues && selectedPhotoUri == null) {
            draftPrefs.edit().remove(draftKey).apply()
            return
        }
        val draft = JSONObject().put("fields", JSONObject(fields))
            .put("photo", selectedPhotoUri?.toString().orEmpty()).put("camera", isCameraPhoto)
        draftPrefs.edit().putString(draftKey, draft.toString()).apply()
    }

    override fun onPause() {
        persistDraft()
        super.onPause()
    }

    private fun clearDraft() {
        if (!isEditMode) draftPrefs.edit().remove(draftKey).apply()
        draftClosed = true
    }

    private var isEditMode = false
    private var editPostId = 0
    private var isCameraPhoto = false

    private var previewBitmap: Bitmap? = null
    private var currentLocation: String = ""

    // 수정 모드에서 사용할 기존 이미지 URI 정보
    private var editImageUri: String = ""
    private var editOriginalUri: String = ""
    private var editOriginalFileName: String = ""
    private var editPreviewIsOriginal = false

    private val requestCameraPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) launchCamera() else Toast.makeText(this, "카메라 권한이 필요합니다.", Toast.LENGTH_SHORT).show()
    }

    private val takePictureLauncher = registerForActivityResult(ActivityResultContracts.TakePicture()) { isSuccess ->
        if (isSuccess) currentPhotoUri?.let { selectPhoto(it, true) }
    }

    private val pickImageLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument(), ::useGalleryPhoto)
    private val importPhotoLauncher = registerForActivityResult(ActivityResultContracts.PickVisualMedia(), ::useGalleryPhoto)
    private val pickAlbumLauncher = registerForActivityResult(ActivityResultContracts.PickMultipleVisualMedia()) { uris ->
        when (uris.size) {
            0 -> Unit
            1 -> useGalleryPhoto(uris.single())
            else -> openBatchEditor(uris)
        }
    }
    private val pickMultipleImagesLauncher = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments(), ::openBatchEditor)

    private fun useGalleryPhoto(uri: Uri?) {
        if (uri == null) return
        retainPhotoAccess(uri)
        selectPhoto(uri, false)
    }

    private fun retainPhotoAccess(uri: Uri) {
        try {
            contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (_: SecurityException) { }
    }

    private fun openBatchEditor(uris: List<Uri>) {
        if (uris.isEmpty()) return
        uris.forEach(::retainPhotoAccess)
        val batchIntent = Intent(this, BatchEditActivity::class.java)
        batchIntent.putParcelableArrayListExtra("selected_uris", ArrayList(uris))
        batchIntent.putExtra("edit_title", etTitle.text.toString().trim())
        batchIntent.putExtra("edit_desc", etDesc.text.toString().trim())
        batchIntent.putExtra("edit_loc", locationForSave())
        batchIntent.putExtra("edit_detail_loc", etDetailLocation.text.toString().trim())
        batchIntent.putExtra("edit_memo", etMemo.text.toString().trim())
        batchIntent.putExtra("edit_extra_fields", buildCustomFieldsJson(collectFieldValues()))
        startActivity(batchIntent)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        binding = ActivitySubBinding.inflate(layoutInflater)
        setContentView(binding.root)

        // 상단 시스템바 높이만큼 헤더에 패딩 추가
        ViewCompat.setOnApplyWindowInsetsListener(binding.layoutSubHeader) { v, insets ->
            val sb = insets.getInsets(WindowInsetsCompat.Type.statusBars())
            v.updatePadding(top = sb.top + (16 * resources.displayMetrics.density).toInt())
            insets
        }
        // 하단 네비게이션바 패딩
        ViewCompat.setOnApplyWindowInsetsListener(binding.layoutBottom) { v, insets ->
            val nb = insets.getInsets(WindowInsetsCompat.Type.navigationBars() or WindowInsetsCompat.Type.ime())
            v.updatePadding(bottom = nb.bottom + (16 * resources.displayMetrics.density).toInt())
            insets
        }

        initFieldViews()

        if (intent.hasExtra("edit_id")) {
            isEditMode = true
            editPostId = intent.getIntExtra("edit_id", 0)
            etTitle.setText(intent.getStringExtra("edit_title"))
            etDesc.setText(intent.getStringExtra("edit_desc"))
            etDetailLocation.setText(intent.getStringExtra("edit_detail_loc") ?: "")
            etMemo.setText(intent.getStringExtra("edit_memo") ?: "")
            currentLocation = intent.getStringExtra("edit_loc") ?: ""
            binding.tvGpsLocation.text = if (currentLocation.isEmpty()) "위치 정보 없음" else currentLocation

            // 기존 이미지 URI 저장
            editImageUri = intent.getStringExtra("edit_imageUri") ?: ""
            editOriginalUri = intent.getStringExtra("edit_originalUri") ?: ""
            editOriginalFileName = intent.getStringExtra("edit_originalFileName") ?: ""

            // 원본 사진(원본 URI) 우선 로드, 없으면 워터마크 이미지 사용
            val uriToLoad = if (editOriginalUri.isNotEmpty()) editOriginalUri else editImageUri
            editPreviewIsOriginal = editOriginalUri.isNotEmpty()
            if (uriToLoad.isNotEmpty()) {
                lifecycleScope.launch(Dispatchers.IO) {
                    var bmp = try { loadOrientedBitmapFromUri(Uri.parse(uriToLoad)) } catch (e: Exception) { null }
                    // 원본 로드 실패 시 워터마크 이미지로 폴백
                    if (bmp == null && editOriginalUri.isNotEmpty() && editImageUri.isNotEmpty()) {
                        editPreviewIsOriginal = false
                        bmp = try { loadOrientedBitmapFromUri(Uri.parse(editImageUri)) } catch (e: Exception) { null }
                    }
                    withContext(Dispatchers.Main) {
                        if (bmp != null) {
                            previewBitmap = bmp
                            if (selectedPhotoUri == null) {
                                val width = minOf(720, bmp.width)
                                val height = maxOf(1, (bmp.height.toLong() * width / bmp.width).toInt())
                                composerSource = Bitmap.createScaledBitmap(bmp, width, height, true)
                                refreshPhotoWatermarkPreview()
                                renderPhotoState()
                            }
                        }
                    }
                }
            }

        } else {
            val prefs = getSharedPreferences("SiteboardPrefs", Context.MODE_PRIVATE)
            val savedSiteName = prefs.getString("last_site_name", "")
            if (!intent.getBooleanExtra(EXTRA_NEW_SITE, false) && !savedSiteName.isNullOrEmpty()) etTitle.setText(savedSiteName)
            val prefillTitle = intent.getStringExtra(EXTRA_PREFILL_TITLE).orEmpty()
            if (prefillTitle.isNotBlank()) {
                etTitle.setText(prefillTitle)
                etTitle.setSelection(prefillTitle.length)
            }
        }

        applyFieldLabels()

        // 수정 모드: 커스텀 필드값 복원 (applyFieldLabels() 이후에 customFieldEdits가 생성됨)
        if (isEditMode) {
            val extraJson = intent.getStringExtra("edit_extraFields")
            if (!extraJson.isNullOrEmpty()) {
                try {
                    val obj = org.json.JSONObject(extraJson)
                    for ((id, et) in customFieldEdits) {
                        if (obj.has(id)) et.setText(obj.getString(id))
                    }
                } catch (_: Exception) { }
            }
        }

        binding.tvHeader.text = if (isEditMode) "기록 수정" else "새 기록"
        initialFieldValues = collectFieldValues()
        draftKey = intent.getStringExtra(EXTRA_PREFILL_TITLE) ?: etTitle.text.toString()
        if (!isEditMode && savedInstanceState == null) {
            val draft = draftPrefs.getString(draftKey, null)?.let { runCatching { JSONObject(it) }.getOrNull() }
            if (draft == null && draftKey.isNotBlank()) {
                RecordTemplateStore.getAll(this).firstOrNull { it.id.toString() == defaults.getString("site:$draftKey", null) }
                    ?.let { restoreFieldValues(JSONObject(it.values()).put(FieldDefManager.ID_TITLE, draftKey)) }
            }
            draft?.optJSONObject("fields")?.let(::restoreFieldValues)
            draft?.optString("photo")?.takeIf { it.isNotBlank() }?.let { selectPhoto(Uri.parse(it), draft.optBoolean("camera")) }
        }
        savedInstanceState?.let { state ->
            currentPhotoUri = state.getString("camera_uri")?.let(Uri::parse)
            currentLocation = state.getString("location").orEmpty()
            watermarkTime = state.getLong("watermark_time", watermarkTime)
            state.getString("draft_fields")?.let { restoreFieldValues(JSONObject(it)) }
            val selected = state.getString("selected_uri")
            if (selected != null) selectPhoto(Uri.parse(selected), state.getBoolean("selected_camera"))
        }
        binding.btnBack.setOnClickListener { onBackPressedDispatcher.onBackPressed() }
        if (!isEditMode) (listOf(etTitle,etDesc,etMemo,etDetailLocation) + customFieldEdits.values).forEach {
            it.doAfterTextChanged {
                etTitle.removeCallbacks(saveDraftTask)
                etTitle.postDelayed(saveDraftTask, 450)
            }
        }
        binding.btnApplyTemplate.setOnClickListener { showTemplatePicker() }
        binding.btnMore.setOnClickListener { showRecordTools() }
        binding.btnCamera.setOnClickListener { if (validateInputs()) { persistDraft(); requestCamera() } }
        binding.btnGallery.setOnClickListener {
            if (!validateInputs()) return@setOnClickListener
            if (isEditMode) {
                pickImageLauncher.launch(arrayOf("image/*"))
            } else {
                pickAlbumLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            }
        }
        binding.btnSaveKeepPhoto.setOnClickListener {
            if (!validateInputs() || isSaving) return@setOnClickListener
            val selected = selectedPhotoUri
            when {
                selected != null -> processAndSaveImage(selected)
                isEditMode -> saveWithExistingPhoto()
            }
        }
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (isSaving) return
                if (selectedPhotoUri == null && collectFieldValues() == initialFieldValues) {
                    finish()
                } else {
                    AlertDialog.Builder(this@SubActivity).setTitle("작성 중인 기록을 닫을까요?")
                        .setMessage(if (isEditMode) "저장하지 않은 수정 사항을 버릴까요?" else "이 현장에서 나중에 작성을 이어갈 수 있습니다.")
                        .apply { if (!isEditMode) setNeutralButton("초안 보관") { _, _ -> persistDraft(); finish() } }
                        .setPositiveButton("변경 버리기") { _, _ -> clearDraft(); finish() }
                        .setNegativeButton("계속 작성", null).show()
                }
            }
        })
        renderPhotoState()
        lifecycleScope.launch(Dispatchers.IO) {
            val metadata = ProjectMetaStore.exportStatusSummary(this@SubActivity)
            val names = (db.postDao().getAllPostsOnce().map { it.title } +
                (0 until metadata.length()).map { metadata.getJSONObject(it).getString("title") })
                .distinct().sorted().toTypedArray()
            withContext(Dispatchers.Main) {
                (etTitle as? android.widget.AutoCompleteTextView)?.setAdapter(
                    android.widget.ArrayAdapter(this@SubActivity, android.R.layout.simple_dropdown_item_1line, names)
                )
            }
        }
        applyGpsSetting()
        fetchCurrentLocationAndAddress()
        if (savedInstanceState == null && !isEditMode && intent.getStringExtra(EXTRA_SOURCE) == SOURCE_IMPORT_PHOTO) {
            importPhotoLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        }
    }

    private fun requestCamera() {
        if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) launchCamera()
        else requestCameraPermission.launch(Manifest.permission.CAMERA)
    }

    private fun selectPhoto(uri: Uri, fromCamera: Boolean) {
        selectedPhotoUri = uri
        composerSource = null
        lastWatermarkPreview = null
        photoReady = false
        isCameraPhoto = fromCamera
        binding.tvPhotoState.text = "사진을 불러오고 있어요…"
        renderPhotoState()
        previewJob?.cancel()
        previewJob = lifecycleScope.launch {
            val bitmap = withContext(Dispatchers.IO) {
                runCatching {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        ImageDecoder.decodeBitmap(ImageDecoder.createSource(contentResolver, uri)) { decoder, info, _ ->
                            val longest = maxOf(info.size.width, info.size.height)
                            if (longest > 1000) decoder.setTargetSampleSize(maxOf(1, longest / 1000))
                        }
                    } else {
                    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    contentResolver.openInputStream(uri).use { BitmapFactory.decodeStream(it, null, options) }
                    val sample = maxOf(1, maxOf(options.outWidth, options.outHeight) / 1000)
                    val decoded = contentResolver.openInputStream(uri).use {
                        BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = Integer.highestOneBit(sample) })
                    }
                    val orientation = runCatching { contentResolver.openInputStream(uri).use {
                        android.media.ExifInterface(it!!).getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION, 1)
                    } }.getOrDefault(1)
                    val matrix = Matrix().apply {
                        when (orientation) {
                            2 -> setScale(-1f, 1f)
                            3 -> setRotate(180f)
                            4 -> setScale(1f, -1f)
                            5 -> { setRotate(90f); postScale(-1f, 1f) }
                            6 -> setRotate(90f)
                            7 -> { setRotate(270f); postScale(-1f, 1f) }
                            8 -> setRotate(270f)
                        }
                    }
                    decoded?.let { Bitmap.createBitmap(it, 0, 0, it.width, it.height, matrix, true) }
                    }
                }.getOrNull()
            }
            if (selectedPhotoUri != uri) return@launch
            if (bitmap == null) {
                selectedPhotoUri = null
                binding.tvPhotoState.text = "사진을 불러오지 못했어요. 다시 선택해주세요."
            } else {
                photoReady = true
                composerSource = bitmap
                refreshPhotoWatermarkPreview()
            }
            renderPhotoState()
        }
    }

    private fun renderPhotoState() {
        val hasPhoto = if (selectedPhotoUri != null) photoReady else (isEditMode && previewBitmap != null)
        binding.ivPhotoPreview.visibility = if (hasPhoto) View.VISIBLE else View.GONE
        binding.layoutPhotoPlaceholder.visibility = if (hasPhoto) View.GONE else View.VISIBLE
        binding.btnSaveKeepPhoto.isEnabled = hasPhoto && !isSaving
        binding.btnSaveKeepPhoto.alpha = if (hasPhoto) 1f else 0.45f
        binding.btnCamera.text = if (hasPhoto) "다시 촬영" else "사진 촬영"
        binding.btnGallery.text = if (hasPhoto) "사진 바꾸기" else "사진 선택"
        if (hasPhoto) binding.tvPhotoState.text = "아직 저장 전이에요. 내용을 확인하고 저장하세요."
    }

    private fun showRecordTools() {
        val actions = arrayOf("템플릿 적용", "입력 내용을 템플릿으로 저장", "템플릿 관리", "워터마크 설정", "여러 사진 한 번에 추가", "이전 작업으로 빈칸 채우기", "현장 기본 템플릿", "사진 저장 화질")
        AlertDialog.Builder(this).setTitle("기록 도구").setItems(actions) { _, which ->
            when (which) {
                0 -> showTemplatePicker()
                1 -> saveCurrentAsTemplate()
                2 -> startActivity(android.content.Intent(this, TemplateManagerActivity::class.java))
                3 -> startActivity(android.content.Intent(this, WatermarkSettingsActivity::class.java))
                4 -> if (validateInputs()) pickMultipleImagesLauncher.launch(arrayOf("image/*"))
                5 -> lifecycleScope.launch {
                    val site = etTitle.text.toString().trim()
                    val previous = withContext(Dispatchers.IO) {
                        AppDatabase.getDatabase(applicationContext).postDao().getAllPostsOnce().firstOrNull { it.title == site }
                    }
                    if (previous == null) Toast.makeText(this@SubActivity, "이 현장의 이전 기록이 없습니다.", Toast.LENGTH_SHORT).show()
                    else if (site == etTitle.text.toString().trim()) {
                        if (etDesc.text.isBlank()) etDesc.setText(previous.description)
                        if (etDetailLocation.text.isBlank()) etDetailLocation.setText(previous.detailLocation)
                        if (etMemo.text.isBlank()) etMemo.setText(previous.memo)
                    }
                }
                6 -> {
                    val site = etTitle.text.toString().trim()
                    val templates = RecordTemplateStore.getAll(this)
                    if (site.isBlank()) Toast.makeText(this, "현장명을 입력하세요.", Toast.LENGTH_SHORT).show()
                    else AlertDialog.Builder(this).setTitle("$site · 다음 기록부터 적용")
                        .setItems((listOf("기본값 해제") + templates.map { it.name }).toTypedArray()) { _, index ->
                            defaults.edit().putString("site:$site", templates.getOrNull(index - 1)?.id?.toString()).apply()
                        }.show()
                }
                7 -> {
                    val levels = listOf(80, 90, 95)
                    AlertDialog.Builder(this).setTitle("사진 저장 화질")
                        .setSingleChoiceItems(arrayOf("용량 절약", "표준", "고화질"), levels.indexOf(defaults.getInt("jpegQuality", 95))) { dialog, index ->
                            defaults.edit().putInt("jpegQuality",levels[index]).apply()
                            dialog.dismiss()
                        }.show()
                }
            }
        }.setNegativeButton("닫기", null).show()
    }

    private fun restoreFieldValues(values: JSONObject) {
        mapOf(FieldDefManager.ID_TITLE to etTitle, FieldDefManager.ID_DESC to etDesc,
            FieldDefManager.ID_DETAIL_LOC to etDetailLocation, FieldDefManager.ID_MEMO to etMemo)
            .plus(customFieldEdits).forEach { (id, edit) ->
                if (values.has(id)) edit.setText(values.optString(id))
            }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("draft_fields", JSONObject(collectFieldValues()).toString())
        outState.putString("selected_uri", selectedPhotoUri?.toString())
        outState.putString("camera_uri", currentPhotoUri?.toString())
        outState.putBoolean("selected_camera", isCameraPhoto)
        outState.putString("location", locationForSave())
        outState.putLong("watermark_time", watermarkTime)
    }

    private fun applyFieldLabels() {
        val fields = FieldDefManager.getFields(this)
        val container = binding.containerFields
        container.removeAllViews()
        binding.containerExtraFields.removeAllViews()
        val dp4  = dpToPx(4)
        val dp12 = dpToPx(12)
        var visibleCount = 0

        for (field in fields) {
            if (!field.enabled && !FieldDefManager.isRequired(field.id)) continue

            val labelView = TextView(this).apply {
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
                text = field.label + if (FieldDefManager.isRequired(field.id)) " · 필수" else " · 선택"
                setTextColor(AppAppearance.color(this@SubActivity, R.color.text_secondary))
                textSize = 12f
                setTypeface(null, android.graphics.Typeface.BOLD)
            }

            val editView: EditText = when (field.id) {
                FieldDefManager.ID_TITLE      -> etTitle
                FieldDefManager.ID_DESC       -> etDesc
                FieldDefManager.ID_DETAIL_LOC -> etDetailLocation
                FieldDefManager.ID_MEMO       -> etMemo
                else -> customFieldEdits.getOrPut(field.id) {
                    createSingleLineEditText("여기에 입력하세요").also { setupClearButton(it) }
                }
            }

            if (editView.id == View.NO_ID) editView.id = View.generateViewId()
            labelView.labelFor = editView.id
            editView.tag = field.id
            // 기존 부모에서 먼저 분리 (IllegalStateException 방지)
            (editView.parent as? android.view.ViewGroup)?.removeView(editView)

            val group = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).also { if (visibleCount > 0) it.topMargin = dp12 }
            }
            group.addView(labelView)
            group.addView(editView)
            container.addView(group)
            visibleCount++
        }

        // 더 이상 필드 목록에 없는 커스텀 EditText 정리
        val activeIds = fields.map { it.id }.toSet()
        customFieldEdits.keys.retainAll(activeIds)
    }

    private fun initFieldViews() {
        etTitle = createSingleLineEditText("예: ○○아파트 신축 현장", true)
        etDesc  = createMultiLineEditText("무슨 작업을 했나요? 비워둬도 괜찮아요", 80, 3)
        etDetailLocation = createSingleLineEditText("동/호수, 층, 구역 등 상세 위치")
        etMemo  = createMultiLineEditText("특이사항, 참고내용 등", 96, 4)
        setupClearButton(etTitle)
        etTitle.doAfterTextChanged { if (!it.isNullOrBlank()) etTitle.error = null }
        setupClearButton(etDesc)
        setupClearButton(etDetailLocation)
        setupClearButton(etMemo)
    }

    private fun createSingleLineEditText(hint: String, suggestSites: Boolean = false): EditText =
        (if (suggestSites) androidx.appcompat.widget.AppCompatAutoCompleteTextView(this).apply { threshold = 1 }
        else EditText(this)).apply {
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, dpToPx(52)
        ).also { it.topMargin = dpToPx(4) }
        background = androidx.core.content.ContextCompat.getDrawable(this@SubActivity, R.drawable.bg_input_panel)
        this.hint = hint
        inputType  = android.text.InputType.TYPE_CLASS_TEXT
        isSingleLine = true
        setPadding(dpToPx(14), 0, dpToPx(14), 0)
        gravity = android.view.Gravity.CENTER_VERTICAL
        setTextColor(AppAppearance.color(this@SubActivity, R.color.text_primary))
        setHintTextColor(AppAppearance.color(this@SubActivity, R.color.text_tertiary))
        textSize = 15f
    }

    private fun createMultiLineEditText(hint: String, heightDp: Int, maxLinesCount: Int): EditText = EditText(this).apply {
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, dpToPx(heightDp)
        ).also { it.topMargin = dpToPx(4) }
        background = androidx.core.content.ContextCompat.getDrawable(this@SubActivity, R.drawable.bg_input_panel)
        this.hint  = hint
        inputType  = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE
        maxLines   = maxLinesCount
        gravity    = android.view.Gravity.TOP
        setPadding(dpToPx(14), dpToPx(14), dpToPx(14), dpToPx(14))
        setTextColor(AppAppearance.color(this@SubActivity, R.color.text_primary))
        setHintTextColor(AppAppearance.color(this@SubActivity, R.color.text_tertiary))
        textSize = 15f
    }

    private fun dpToPx(dp: Int): Int = (dp * resources.displayMetrics.density).toInt()

    private fun applyGpsSetting() {
        val gpsEnabled = gpsEnabled()
        binding.layoutGpsSection.visibility = if (gpsEnabled) View.VISIBLE else View.GONE
        if (!gpsEnabled) {
            currentLocation = ""
        }
    }

    override fun onResume() {
        super.onResume()
        applyFieldLabels()
        applyGpsSetting()
        refreshPhotoWatermarkPreview()
    }

    private fun resolveTypeface(fontType: String): Typeface = when (fontType) {
        "SERIF"            -> Typeface.create(Typeface.SERIF, Typeface.BOLD)
        "MONOSPACE"        -> Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        "SANS_SERIF_LIGHT" -> Typeface.create("sans-serif-light", Typeface.BOLD)
        "SANS_SERIF_BLACK" -> Typeface.create("sans-serif-black", Typeface.BOLD)
        "CURSIVE"          -> Typeface.create("cursive", Typeface.BOLD)
        else               -> Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }

    private fun scaleBitmapCenterCrop(src: Bitmap, targetW: Int, targetH: Int): Bitmap {
        val srcRatio = src.width.toFloat() / src.height.toFloat()
        val dstRatio = targetW.toFloat() / targetH.toFloat()
        val scaledW: Int; val scaledH: Int
        if (srcRatio > dstRatio) { scaledH = targetH; scaledW = (targetH * srcRatio).toInt() }
        else { scaledW = targetW; scaledH = (targetW / srcRatio).toInt() }
        val scaled = Bitmap.createScaledBitmap(src, scaledW, scaledH, true)
        val x = (scaledW - targetW) / 2; val y = (scaledH - targetH) / 2
        val cropped = Bitmap.createBitmap(scaled, x, y, targetW, targetH)
        if (scaled != cropped) scaled.recycle()
        return cropped
    }

    private fun validateInputs(): Boolean {
        if (etTitle.text.toString().trim().isEmpty()) {
            val label = FieldDefManager.getLabel(this, FieldDefManager.ID_TITLE)
            etTitle.error = "${label}을 입력해주세요"
            etTitle.requestFocus()
            Toast.makeText(this, etTitle.error, Toast.LENGTH_SHORT).show()
            return false
        }
        etTitle.error = null
        return true
    }

    private fun collectFieldValues(): Map<String, String> {
        val map = mutableMapOf<String, String>()
        map[FieldDefManager.ID_TITLE]      = etTitle.text.toString().trim()
        map[FieldDefManager.ID_DESC]       = etDesc.text.toString().trim()
        map[FieldDefManager.ID_DETAIL_LOC] = etDetailLocation.text.toString().trim()
        map[FieldDefManager.ID_MEMO]       = etMemo.text.toString().trim()
        for ((id, et) in customFieldEdits) map[id] = et.text.toString().trim()
        return map
    }

    private fun buildCustomFieldsJson(values: Map<String, String>): String? {
        val previous = if (isEditMode) FieldDefManager.readExtraValues(intent.getStringExtra("edit_extraFields")) else emptyMap()
        val entries = (previous + values).entries.filter { !FieldDefManager.isBuiltIn(it.key) && it.value.isNotEmpty() }
        if (entries.isEmpty()) return null
        val obj = JSONObject()
        entries.forEach { (k, v) -> obj.put(k, v) }
        return obj.toString()
    }

    private fun launchCamera() {
        try {
            val tempFile = java.io.File(cacheDir, "capture_${System.currentTimeMillis()}.jpg")
            currentPhotoUri = androidx.core.content.FileProvider.getUriForFile(this, "com.jongwook.siteboard.fileprovider", tempFile)
            currentPhotoUri?.let { takePictureLauncher.launch(it) }
        } catch (e: Exception) {
            Toast.makeText(this, "카메라 실행 오류", Toast.LENGTH_SHORT).show()
        }
    }

    private fun processAndSaveImage(uri: Uri) {
        if (isSaving) return
        isSaving = true
        binding.btnSaveKeepPhoto.isEnabled = false
        val fieldValues = collectFieldValues()
        val title     = fieldValues[FieldDefManager.ID_TITLE]      ?: ""
        val desc      = fieldValues[FieldDefManager.ID_DESC]        ?: ""
        val loc       = locationForSave()
        val detailLoc = fieldValues[FieldDefManager.ID_DETAIL_LOC] ?: ""
        val memo      = fieldValues[FieldDefManager.ID_MEMO]        ?: ""
        // 원본 삭제 여부는 설정에서 읽어옴
        val shouldDeleteOriginal = getSharedPreferences("SiteboardPrefs", Context.MODE_PRIVATE)
            .getBoolean("delete_original_mode", false)

        lifecycleScope.launch(Dispatchers.IO) {
            try {
                withContext(Dispatchers.Main) {
                    binding.layoutLoading.visibility = View.VISIBLE
                    Toast.makeText(this@SubActivity, "보안 처리 및 이미지 저장 중...", Toast.LENGTH_SHORT).show()
                }

                // 1. 원본 저장 (카메라 사진 → 갤러리 영구 보존)
                val originalUri: Uri?
                val originalFileName: String
                if (isCameraPhoto) {
                    originalUri = saveOriginalToGallery(uri, title)
                    originalFileName = originalUri?.let { getFileNameFromUri(it) } ?: ""
                } else {
                    originalUri = uri
                    originalFileName = getFileNameFromUri(uri)
                }

                // 2. 방향 보정 원본 비트맵 로드
                val orientedBitmap = loadOrientedBitmapFromUri(uri) ?: throw Exception("이미지 로드 실패")

                // 3. 개인정보 블러 처리
                val isPrivacyBlurEnabled = getSharedPreferences("SiteboardPrefs", Context.MODE_PRIVATE)
                    .getBoolean("privacy_blur_mode", false)
                val bitmapToStamp = if (isPrivacyBlurEnabled) {
                    val blurred = detectAndBlurPrivacy(orientedBitmap)
                    if (orientedBitmap != blurred && !orientedBitmap.isRecycled) orientedBitmap.recycle()
                    blurred
                } else orientedBitmap

                // 4. 워터마크 적용 (복사본에만)
                val stampedBitmap = stampTextOnBitmap(bitmapToStamp, fieldValues, loc, watermarkTime)
                if (bitmapToStamp != stampedBitmap && !bitmapToStamp.isRecycled) bitmapToStamp.recycle()

                // 5. 워터마크 복사본 갤러리 저장
                val newSavedUri = saveBitmapToGallery(stampedBitmap, title) ?: throw Exception("저장 실패")
                if (!stampedBitmap.isRecycled) stampedBitmap.recycle()

                // 6. 원본 삭제 옵션 (사용자가 명시적 ON한 경우만)
                if (shouldDeleteOriginal && originalUri != null) {
                    try { contentResolver.delete(originalUri, null, null) } catch (e: Exception) { }
                }

                // 7. DB 저장
                val currentDate = RecordDates.now()
                val post = PostEntity(
                    id = if (isEditMode) editPostId else 0,
                    title = title, description = desc,
                    location = loc.ifEmpty { null },
                    imageUri = newSavedUri.toString(),
                    date = if (isEditMode) intent.getStringExtra("edit_date") ?: currentDate else currentDate,
                    updatedAt = currentDate.takeIf { isEditMode },
                    detailLocation = detailLoc.ifEmpty { null },
                    memo = memo.ifEmpty { null },
                    originalUri = if (shouldDeleteOriginal) null else originalUri?.toString(),
                    originalFileName = originalFileName.ifEmpty { null },
                    extraFields = buildCustomFieldsJson(fieldValues)
                )
                val savedPost = if (isEditMode) { db.postDao().update(post); post }
                    else post.copy(id = db.postDao().insert(post).toInt())
                AppDatabase.backupNow(applicationContext)
                SiteboardWidgetManager.refreshAll(applicationContext)

                getSharedPreferences("SiteboardPrefs", Context.MODE_PRIVATE).edit()
                    .putString("current_site", title)
                    .putString("last_site_name", title)
                    .putString("last_work_content", desc)
                    .putString("last_detail_loc", detailLoc)
                    .apply()

                withContext(Dispatchers.Main) {
                    binding.layoutLoading.visibility = View.GONE
                    clearDraft()
                    setResult(RESULT_OK)
                    AlertDialog.Builder(this@SubActivity).setTitle("기기에 저장했습니다")
                        .setMessage("$title · ${RecordActions.caption(savedPost)}")
                        .apply {
                            if (!isEditMode) setNeutralButton("이어서 촬영") { _, _ ->
                                draftClosed = false
                                isSaving = false
                                selectedPhotoUri = null
                                currentPhotoUri = null
                                composerSource = null
                                lastWatermarkPreview = null
                                photoReady = false
                                watermarkTime = System.currentTimeMillis()
                                binding.tvPhotoState.text = "같은 정보로 이어서 촬영합니다"
                                renderPhotoState()
                                persistDraft()
                                requestCamera()
                            }
                        }
                        .setPositiveButton("저장한 기록 보기") { _, _ -> RecordActions.open(this@SubActivity, savedPost); finish() }
                        .setNegativeButton("완료") { _, _ -> finish() }.setOnCancelListener { finish() }.show()
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    Toast.makeText(this@SubActivity, "오류: ${e.message}", Toast.LENGTH_SHORT).show()
                    binding.layoutLoading.visibility = View.GONE
                    isSaving = false
                    renderPhotoState()
                }
            }
        }
    }

    // 수정 모드: 새 사진 없이 현재 미리보기 사진으로 워터마크를 새로 찍어 저장
    private fun saveWithExistingPhoto() {
        if (isSaving) return
        val source = previewBitmap
        if (source == null) {
            Toast.makeText(this, "미리보기 사진이 없습니다. 사진을 촬영하거나 선택해주세요.", Toast.LENGTH_SHORT).show()
            return
        }
        isSaving = true
        binding.btnSaveKeepPhoto.isEnabled = false
        val fieldValues = collectFieldValues()
        val title     = fieldValues[FieldDefManager.ID_TITLE]      ?: ""
        val desc      = fieldValues[FieldDefManager.ID_DESC]        ?: ""
        val loc       = locationForSave()
        val detailLoc = fieldValues[FieldDefManager.ID_DETAIL_LOC] ?: ""
        val memo      = fieldValues[FieldDefManager.ID_MEMO]        ?: ""

        lifecycleScope.launch(Dispatchers.IO) {
            try {
                withContext(Dispatchers.Main) {
                    binding.layoutLoading.visibility = View.VISIBLE
                }
                val bmp = source.copy(Bitmap.Config.ARGB_8888, true) ?: error("사진을 준비하지 못했어요")
                // 원본 사진인 경우 개인정보 블러 재적용, 이미 워터마크된 이미지면 건너뜀
                val isPrivacyBlurEnabled = getSharedPreferences("SiteboardPrefs", Context.MODE_PRIVATE)
                    .getBoolean("privacy_blur_mode", false)
                val bitmapToStamp = if (editPreviewIsOriginal && isPrivacyBlurEnabled) {
                    val blurred = detectAndBlurPrivacy(bmp)
                    if (bmp != blurred && !bmp.isRecycled) bmp.recycle()
                    blurred
                } else bmp

                // 워터마크 적용 후 갤러리 저장
                val stampedBitmap = stampTextOnBitmap(bitmapToStamp, fieldValues, loc, watermarkTime)
                if (bitmapToStamp != stampedBitmap && !bitmapToStamp.isRecycled) bitmapToStamp.recycle()

                val newSavedUri = saveBitmapToGallery(stampedBitmap, title) ?: throw Exception("저장 실패")
                if (!stampedBitmap.isRecycled) stampedBitmap.recycle()

                // 기존 워터마크 이미지 갤러리에서 삭제
                if (editImageUri.isNotEmpty()) {
                    try { contentResolver.delete(Uri.parse(editImageUri), null, null) } catch (e: Exception) { }
                }

                // DB 업데이트
                val currentDate = RecordDates.now()
                val post = PostEntity(
                    id = editPostId,
                    title = title, description = desc,
                    location = loc.ifEmpty { null },
                    imageUri = newSavedUri.toString(),
                    date = intent.getStringExtra("edit_date") ?: currentDate,
                    updatedAt = currentDate,
                    detailLocation = detailLoc.ifEmpty { null },
                    memo = memo.ifEmpty { null },
                    originalUri = editOriginalUri.ifEmpty { null },
                    originalFileName = editOriginalFileName.ifEmpty { null },
                    extraFields = buildCustomFieldsJson(fieldValues)
                )
                db.postDao().update(post)
                AppDatabase.backupNow(applicationContext)
                SiteboardWidgetManager.refreshAll(applicationContext)

                getSharedPreferences("SiteboardPrefs", Context.MODE_PRIVATE).edit()
                    .putString("current_site", title)
                    .putString("last_site_name", title)
                    .putString("last_work_content", desc)
                    .putString("last_detail_loc", detailLoc)
                    .apply()

                withContext(Dispatchers.Main) {
                    binding.layoutLoading.visibility = View.GONE
                    Toast.makeText(this@SubActivity, "현장 기록이 안전하게 저장되었습니다.", Toast.LENGTH_SHORT).show()
                    setResult(RESULT_OK)
                    finish()
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    Toast.makeText(this@SubActivity, "오류: ${e.message}", Toast.LENGTH_SHORT).show()
                    binding.layoutLoading.visibility = View.GONE
                    isSaving = false
                    renderPhotoState()
                }
            }
        }
    }

    private fun saveOriginalToGallery(srcUri: Uri, titleText: String): Uri? {
        return try {
            val fileName = "ORIG_${titleText}_${System.currentTimeMillis()}.jpg"
            val contentValues = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q)
                    put(MediaStore.MediaColumns.RELATIVE_PATH, "Pictures/SITEBOARD_ORIGINALS")
            }
            val destUri = contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, contentValues) ?: return null
            try {
                requireNotNull(contentResolver.openInputStream(srcUri)).use { input ->
                    requireNotNull(contentResolver.openOutputStream(destUri)).use { out -> input.copyTo(out) }
                }
                if (!gpsEnabled()) {
                    requireNotNull(contentResolver.openFileDescriptor(destUri, "rw")).use { descriptor ->
                        val exif = android.media.ExifInterface(descriptor.fileDescriptor)
                        val gpsTags = listOf("GPSVersionID", "GPSLatitude", "GPSLatitudeRef", "GPSLongitude",
                            "GPSLongitudeRef", "GPSAltitude", "GPSAltitudeRef", "GPSTimeStamp", "GPSSatellites",
                            "GPSStatus", "GPSMeasureMode", "GPSDOP", "GPSSpeed", "GPSSpeedRef", "GPSTrack",
                            "GPSTrackRef", "GPSImgDirection", "GPSImgDirectionRef", "GPSMapDatum", "GPSDestLatitude",
                            "GPSDestLatitudeRef", "GPSDestLongitude", "GPSDestLongitudeRef", "GPSDestBearing",
                            "GPSDestBearingRef", "GPSDestDistance", "GPSDestDistanceRef", "GPSProcessingMethod",
                            "GPSAreaInformation", "GPSDateStamp", "GPSDifferential", "GPSHPositioningError")
                        gpsTags.forEach { exif.setAttribute(it, null) }
                        exif.saveAttributes()
                    }
                }
            } catch (e: Exception) {
                contentResolver.delete(destUri, null, null)
                throw e
            }
            destUri
        } catch (e: Exception) { Log.e("SubActivity", "원본 저장 실패", e); null }
    }

    private fun getFileNameFromUri(uri: Uri): String {
        return when (uri.scheme) {
            "content" -> contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) cursor.getString(idx) else ""
                } else ""
            } ?: ""
            "file" -> java.io.File(uri.path ?: "").name
            else -> ""
        }
    }

    private fun loadOrientedBitmapFromUri(uri: Uri): Bitmap? {
        var inputStream: InputStream? = null
        return try {
            inputStream = contentResolver.openInputStream(uri)
            val originalBitmap = BitmapFactory.decodeStream(inputStream)
            inputStream?.close()
            if (originalBitmap == null) return null
            inputStream = contentResolver.openInputStream(uri)
            val exif = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N)
                android.media.ExifInterface(inputStream!!) else null
            inputStream?.close()
            val orientation = exif?.getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION,
                android.media.ExifInterface.ORIENTATION_NORMAL) ?: android.media.ExifInterface.ORIENTATION_NORMAL
            rotateBitmap(originalBitmap, orientation)
        } catch (e: Exception) { Log.e("SubActivity", "이미지 회전 실패", e); null }
        finally { inputStream?.close() }
    }

    private fun rotateBitmap(bitmap: Bitmap, orientation: Int): Bitmap {
        val matrix = Matrix()
        when (orientation) {
            android.media.ExifInterface.ORIENTATION_ROTATE_90  -> matrix.setRotate(90f)
            android.media.ExifInterface.ORIENTATION_ROTATE_180 -> matrix.setRotate(180f)
            android.media.ExifInterface.ORIENTATION_ROTATE_270 -> matrix.setRotate(270f)
            android.media.ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.setScale(-1f, 1f)
            android.media.ExifInterface.ORIENTATION_FLIP_VERTICAL   -> matrix.setScale(1f, -1f)
            else -> return bitmap
        }
        return try {
            val rotated = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
            if (bitmap != rotated) bitmap.recycle()
            rotated
        } catch (e: Exception) { e.printStackTrace(); bitmap }
    }

    private fun stampTextOnBitmap(
        bitmap: Bitmap, fieldValues: Map<String, String>, loc: String, watermarkTime: Long
    ): Bitmap {
        val resultBitmap = bitmap.copy(Bitmap.Config.ARGB_8888, true)
        val canvas = Canvas(resultBitmap)
        val prefs = getSharedPreferences("WatermarkPrefs", Context.MODE_PRIVATE)
        val isTop        = prefs.getBoolean("wm_is_top", false)
        val isLeft       = prefs.getBoolean("wm_is_left", true)
        val baseMarginX  = prefs.getInt("wm_margin_x", 10)
        val baseMarginY  = prefs.getInt("wm_margin_y", 50)
        val baseFontSize = prefs.getFloat("wm_font_size", 30f)
        val useBgBox     = prefs.getBoolean("wm_use_bg", true)
        val textColorCode= prefs.getInt("wm_color", Color.WHITE)
        val fontType     = prefs.getString("wm_font", "DEFAULT") ?: "DEFAULT"

        val scaleX = resultBitmap.width / 1000f
        val scaleY = resultBitmap.height / 800f
        val actualFontSize = baseFontSize * scaleX
        val actualMarginX  = baseMarginX * scaleX
        val actualMarginY  = baseMarginY * scaleY

        // FieldDefManager 순서대로 워터마크 라인 구성
        val fields = FieldDefManager.getFields(this)
        val lines = mutableListOf<String>()
        for (field in fields) {
            if (!field.enabled && !FieldDefManager.isRequired(field.id)) continue
            val value = fieldValues[field.id] ?: ""
            if (value.isNotEmpty()) lines.add("${field.label} : ${value.replace("\n", " ")}")
        }
        if (loc.isNotEmpty()) lines.add("위치(GPS) : $loc")
        if (lines.isEmpty()) lines.add(fieldValues[FieldDefManager.ID_TITLE] ?: "")
        lines.add("날짜 : " + SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date(watermarkTime)))

        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = textColorCode; textSize = actualFontSize
            typeface = resolveTypeface(fontType)
            setShadowLayer(5f * scaleX, 3f * scaleX, 3f * scaleX, Color.BLACK)
        }
        val fm = textPaint.fontMetrics
        val singleH   = fm.descent - fm.ascent
        val spacing   = actualFontSize * 0.5f
        val totalH    = lines.size * singleH + (lines.size - 1) * spacing
        val maxW      = lines.maxOf { textPaint.measureText(it) }
        val startX    = if (isLeft) actualMarginX else resultBitmap.width - actualMarginX - maxW
        val startY    = if (isTop) actualMarginY else resultBitmap.height - actualMarginY - totalH
        val padding   = actualFontSize * 0.4f

        if (useBgBox) {
            val bgPaint = Paint().apply { color = Color.parseColor("#66000000") }
            canvas.drawRoundRect(RectF(startX - padding, startY - padding,
                startX + maxW + padding, startY + totalH + padding), 10f * scaleX, 10f * scaleX, bgPaint)
        }
        var textDrawY = startY - fm.ascent
        for (line in lines) { canvas.drawText(line, startX, textDrawY, textPaint); textDrawY += singleH + spacing }
        return resultBitmap
    }

    private fun showTemplatePicker() {
        val templates = RecordTemplateStore.getAll(this)
        if (templates.isEmpty()) {
            Toast.makeText(this, "저장된 템플릿이 없습니다.", Toast.LENGTH_SHORT).show()
            return
        }
        val names = templates.map { it.name + it.description.lineSequence().firstOrNull()?.take(40).orEmpty().let { line -> if (line.isBlank()) "" else "\n$line" } }.toTypedArray()
        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle("템플릿 적용")
            .setItems(names) { _, which ->
                applyTemplate(templates[which])
            }
            .setNeutralButton("관리") { _, _ ->
                startActivity(android.content.Intent(this, TemplateManagerActivity::class.java))
            }
            .show()
    }

    private fun applyTemplate(template: RecordTemplate) {
        val editors = mapOf(
            FieldDefManager.ID_TITLE to etTitle, FieldDefManager.ID_DESC to etDesc,
            FieldDefManager.ID_DETAIL_LOC to etDetailLocation, FieldDefManager.ID_MEMO to etMemo
        ) + customFieldEdits
        val values = template.values()
        val entries = FieldDefManager.activeFields(this).mapNotNull { field ->
            val editor = editors[field.id] ?: return@mapNotNull null
            val value = values[field.id]?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            Triple(field.label, editor, value)
        }
        if (entries.isEmpty()) {
            Toast.makeText(this, "현재 입력 항목에 적용할 값이 없습니다.", Toast.LENGTH_SHORT).show()
            return
        }
        val selected = BooleanArray(entries.size) { i -> entries[i].second !== etTitle && entries[i].second.text.isBlank() }
        val labels = entries.map { (label, field, value) ->
            val current = field.text.toString()
            if (current.isBlank()) "$label · $value" else "$label · $current → $value"
        }.toTypedArray()
        AlertDialog.Builder(this).setTitle("${template.name} · 적용할 항목")
            .setMultiChoiceItems(labels, selected) { _, i, checked -> selected[i] = checked }
            .setNegativeButton("취소", null).setPositiveButton("선택 항목 적용") { _, _ ->
                val changes = entries.filterIndexed { index, _ -> selected[index] }
                    .map { (_, field, value) -> Triple(field, field.text.toString(), value) }
                changes.forEach { (field, _, value) -> field.setText(value) }
                if (changes.isNotEmpty()) com.google.android.material.snackbar.Snackbar
                    .make(findViewById(android.R.id.content), "템플릿을 적용했습니다.", com.google.android.material.snackbar.Snackbar.LENGTH_LONG)
                    .setAction("실행 취소") { changes.forEach { (field, previous, applied) ->
                        if (field.text.toString() == applied) field.setText(previous)
                    } }.show()
            }.show()
    }

    private fun saveCurrentAsTemplate() {
        val current = collectFieldValues()
        val templateValues = FieldDefManager.activeFields(this).associate { it.id to current[it.id].orEmpty() }
        if (templateValues.values.none { it.isNotBlank() }) {
            Toast.makeText(this, "템플릿에 넣을 내용을 먼저 입력해 주세요.", Toast.LENGTH_SHORT).show()
            return
        }
        val input = EditText(this).apply {
            hint = "예: 월간 점검"
            setText(etTitle.text?.toString()?.trim().orEmpty().ifBlank { "새 템플릿" })
        }
        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle("템플릿 저장")
            .setView(input)
            .setPositiveButton("저장") { _, _ ->
                val name = input.text.toString().trim().ifBlank { "새 템플릿" }
                RecordTemplateStore.save(
                    this,
                    RecordTemplate(RecordTemplateStore.nextId(), name, "", "", "", "").withValues(templateValues)
                )
                Toast.makeText(this, "템플릿을 저장했습니다.", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("취소", null)
            .show()
    }

    private fun fetchCurrentLocationAndAddress() {
        if (isEditMode) return

        // 설정에서 GPS 수집이 꺼져 있으면 스킵
        if (!gpsEnabled()) {
            binding.tvGpsLocation.text = "GPS 수집 꺼짐 (설정에서 켜기)"
            currentLocation = ""
            return
        }

        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED &&
            ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            binding.tvGpsLocation.text = "위치 권한 없음"
            return
        }
        binding.tvGpsLocation.text = "위치를 가져오는 중..."
        val fusedClient = LocationServices.getFusedLocationProviderClient(this)
        fusedClient.lastLocation.addOnSuccessListener { lastLoc ->
            if (!gpsEnabled() || isDestroyed) return@addOnSuccessListener
            if (lastLoc != null) {
                if (isMockLocation(lastLoc)) { setGpsLocation("위치 조작 감지됨"); Toast.makeText(this, "가짜 위치(Fake GPS) 앱 사용이 감지되었습니다.", Toast.LENGTH_LONG).show() }
                else convertLocationToAddress(lastLoc.latitude, lastLoc.longitude)
            } else {
                fusedClient.getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, null)
                    .addOnSuccessListener { loc ->
                        if (loc != null) {
                            if (isMockLocation(loc)) setGpsLocation("위치 조작 감지됨")
                            else convertLocationToAddress(loc.latitude, loc.longitude)
                        } else setGpsLocation("GPS 신호 없음")
                    }.addOnFailureListener { setGpsLocation("GPS 오류") }
            }
        }.addOnFailureListener { setGpsLocation("GPS 오류") }
    }

    private fun setGpsLocation(loc: String, address: Boolean = false) {
        if (isDestroyed || !gpsEnabled()) return
        currentLocation = if (address) loc else ""
        binding.tvGpsLocation.text = loc
        refreshPhotoWatermarkPreview()
    }

    private fun convertLocationToAddress(lat: Double, lng: Double) {
        val geocoder = Geocoder(this, Locale.KOREAN)
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                geocoder.getFromLocation(lat, lng, 1, object : Geocoder.GeocodeListener {
                    override fun onGeocode(addresses: MutableList<android.location.Address>) {
                        if (addresses.isNotEmpty()) {
                            val clean = addresses[0].getAddressLine(0).replace("대한민국 ", "")
                            runOnUiThread { setGpsLocation(clean, address = true) }
                        }
                    }
                    override fun onError(errorMessage: String?) { runOnUiThread { setGpsLocation("주소 변환 실패") } }
                })
            } else {
                val addresses = geocoder.getFromLocation(lat, lng, 1)
                if (!addresses.isNullOrEmpty()) {
                    setGpsLocation(addresses[0].getAddressLine(0).replace("대한민국 ", ""), address = true)
                }
            }
        } catch (e: Exception) { Log.e("SubActivity", "주소 변환 실패", e) }
    }

    private fun saveBitmapToGallery(bitmap: Bitmap, titleText: String): Uri? {
        val fileName = "${titleText}_${System.currentTimeMillis()}.jpg"
        val contentValues = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
            put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q)
                put(MediaStore.MediaColumns.RELATIVE_PATH, "Pictures/SITEBOARD")
        }
        val uri = contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, contentValues)
        uri?.let { contentResolver.openOutputStream(it)?.use { out -> bitmap.compress(Bitmap.CompressFormat.JPEG, defaults.getInt("jpegQuality", 95), out) } }
        return uri
    }

    private fun isMockLocation(location: android.location.Location): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) location.isMock else location.isFromMockProvider

    private suspend fun detectAndBlurPrivacy(originalBitmap: Bitmap): Bitmap = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        val blurredBitmap = originalBitmap.copy(Bitmap.Config.ARGB_8888, true)
        val canvas = Canvas(blurredBitmap)
        val imageForMlKit = InputImage.fromBitmap(originalBitmap, 0)

        // ACCURATE 모드 + 작은 얼굴(이미지 너비 4% 이상)까지 감지
        val faceDetector = FaceDetection.getClient(
            FaceDetectorOptions.Builder()
                .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_ACCURATE)
                .setMinFaceSize(0.04f)
                .build()
        )
        val textRecognizer = TextRecognition.getClient(
            com.google.mlkit.vision.text.korean.KoreanTextRecognizerOptions.Builder().build()
        )

        // 한국 번호판 패턴 (공백 제거 후 매칭)
        // 예) 12가1234 / 123가1234 / 가나12다3456 (영업용/이륜차 등)
        val platePatterns = listOf(
            "^\\d{2,3}[가-힣]\\d{4}$".toRegex(),         // 일반 승용: 12가1234, 123가1234
            "^[가-힣]{2}\\d{2,3}[가-힣]\\d{4}$".toRegex() // 영업/특수: 서울12가1234 류
        )

        try {
            val faces      = faceDetector.process(imageForMlKit).await()
            val textResult = textRecognizer.process(imageForMlKit).await()

            // 얼굴: bounding box를 가로 15%, 세로 20%(이마 포함) 확장
            for (face in faces) {
                val box     = face.boundingBox
                val padX    = (box.width()  * 0.15f).toInt()
                val padY    = (box.height() * 0.20f).toInt()
                val expanded = android.graphics.Rect(
                    maxOf(0, box.left   - padX),
                    maxOf(0, box.top    - padY),
                    minOf(originalBitmap.width,  box.right  + padX),
                    minOf(originalBitmap.height, box.bottom + padY)
                )
                blurBitmapArea(blurredBitmap, canvas, expanded)
            }

            // 번호판: 패턴 매칭만 사용 (오탐 방지)
            for (block in textResult.textBlocks) {
                for (line in block.lines) {
                    val text = line.text.replace(" ", "").replace("\n", "")
                    if (platePatterns.any { text.matches(it) }) {
                        val box  = line.boundingBox ?: continue
                        val padX = (box.width()  * 0.10f).toInt()
                        val padY = (box.height() * 0.15f).toInt()
                        val expanded = android.graphics.Rect(
                            maxOf(0, box.left   - padX),
                            maxOf(0, box.top    - padY),
                            minOf(originalBitmap.width,  box.right  + padX),
                            minOf(originalBitmap.height, box.bottom + padY)
                        )
                        blurBitmapArea(blurredBitmap, canvas, expanded)
                    }
                }
            }
        } catch (e: Exception) {
            Log.e("SubActivity", "개인정보 감지 실패: ${e.message}")
            return@withContext originalBitmap
        } finally {
            faceDetector.close()
            textRecognizer.close()
        }
        blurredBitmap
    }

    private fun setupClearButton(et: EditText) {
        val clearIcon = ContextCompat.getDrawable(this, R.drawable.ic_clear_text)
        et.compoundDrawablePadding = (8 * resources.displayMetrics.density).toInt()

        fun sync() {
            val icon = if (et.hasFocus() && et.text.isNotEmpty()) clearIcon else null
            et.setCompoundDrawablesRelativeWithIntrinsicBounds(null, null, icon, null)
        }

        et.setOnFocusChangeListener { _, _ -> sync() }
        et.addTextChangedListener(object : android.text.TextWatcher {
            override fun afterTextChanged(s: android.text.Editable?) = sync()
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
        })
        et.setOnTouchListener { v, event ->
            if (event.action == MotionEvent.ACTION_UP) {
                val d = (v as EditText).compoundDrawablesRelative[2]
                if (d != null && event.x >= v.width - v.paddingEnd - d.intrinsicWidth) {
                    v.text.clear()
                    return@setOnTouchListener true
                }
            }
            false
        }
    }

    private fun blurBitmapArea(bitmap: Bitmap, canvas: Canvas, bounds: Rect?) {
        if (bounds == null) return
        val sl = maxOf(0, bounds.left); val st = maxOf(0, bounds.top)
        val sw = minOf(bounds.width(), bitmap.width - sl); val sh = minOf(bounds.height(), bitmap.height - st)
        if (sw <= 0 || sh <= 0) return
        val cropped = Bitmap.createBitmap(bitmap, sl, st, sw, sh)
        val scale = 50
        val small = Bitmap.createScaledBitmap(cropped, maxOf(1, sw / scale), maxOf(1, sh / scale), false)
        val final_ = Bitmap.createScaledBitmap(small, sw, sh, false)
        canvas.drawBitmap(final_, sl.toFloat(), st.toFloat(), null)
        cropped.recycle(); small.recycle(); final_.recycle()
    }

    companion object {
        const val EXTRA_PREFILL_TITLE = "prefill_title"
        const val EXTRA_SOURCE = "capture_source"
        const val EXTRA_NEW_SITE = "start_new_site"
        const val SOURCE_CAMERA = "camera"
        const val SOURCE_GALLERY = "gallery"
        const val SOURCE_IMPORT_PHOTO = "import_photo"
    }
}

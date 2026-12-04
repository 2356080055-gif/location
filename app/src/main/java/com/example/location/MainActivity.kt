package com.example.location

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.graphics.Color
import android.location.Geocoder
import android.os.Build
import android.os.Bundle
import android.util.Rational
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.*
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.cardview.widget.CardView
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.example.location.location.OfflineLocationEngine
import com.example.location.location.OfflineLocationSnapshot
import com.example.location.storage.CaptureEntity
import com.example.location.storage.MultiFlowStorageManager
import com.example.location.sync.OfflineSyncWorker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.*
import kotlin.coroutines.resume
import kotlin.math.abs
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import androidx.camera.core.Camera
import androidx.camera.core.FocusMeteringAction
import java.util.concurrent.TimeUnit
import android.content.ContentValues
import android.os.Environment
import android.provider.MediaStore
class MainActivity : AppCompatActivity() {

    private lateinit var viewFinder: PreviewView
    private lateinit var ivCapturedPreview: ImageView
    private lateinit var tvOverlayPill: TextView
    private lateinit var btnDeleteLast: ImageButton
    private lateinit var galleryOverlay: LinearLayout
    private lateinit var rvGallery: RecyclerView
    // Ô vuông hiển thị vị trí lấy nét
    private lateinit var focusBox: View
    // Giao diện sau khi chụp ảnh
    private lateinit var layoutControls: View
    private lateinit var layoutPreviewActions: View
    private lateinit var btnRetake: View
    private lateinit var btnRecognize: View
    // Nút lưu ảnh vào thư viện điện thoại
    private lateinit var btnSaveImage: ImageButton

    // Đường dẫn ảnh vừa chụp
    private var lastCapturedPhotoFile: File? = null
    private var imageCapture: ImageCapture? = null
    private var cameraSelector = CameraSelector.DEFAULT_BACK_CAMERA
    private var flashMode = ImageCapture.FLASH_MODE_OFF
    // Camera đang hoạt động, dùng cho zoom và lấy nét
    private var activeCamera: Camera? = null


    private lateinit var locationEngine: OfflineLocationEngine
    private lateinit var storageManager: MultiFlowStorageManager

    private var lastCapturedEntity: CaptureEntity? = null
    private var isShowingCapturedPhoto = false

    private val requiredPermissions = arrayOf(
        Manifest.permission.CAMERA,
        Manifest.permission.ACCESS_FINE_LOCATION,
        Manifest.permission.ACCESS_COARSE_LOCATION,
        Manifest.permission.READ_PHONE_STATE
    )

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { granted ->
        if (granted.values.all { it }) {
            startCamera()
            locationEngine.startTracking()
            refreshLiveLocationPill()
        } else {
            Toast.makeText(
                this,
                "Cần cấp quyền Camera & Vị trí",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        // ==========================================
        // TỰ ĐỘNG ĐIỀU CHỈNH THANH TRẠNG THÁI
        // VÀ THANH ĐIỀU HƯỚNG
        // ==========================================

        // Cho phép giao diện hiển thị Edge-to-Edge
        WindowCompat.setDecorFitsSystemWindows(window, false)

        // Lấy vùng nội dung chính của Activity
        val safeContent = findViewById<View>(android.R.id.content)

        // Lưu padding ban đầu
        val initialLeft = safeContent.paddingLeft
        val initialTop = safeContent.paddingTop
        val initialRight = safeContent.paddingRight
        val initialBottom = safeContent.paddingBottom

        // Tự động nhận diện vùng an toàn màn hình
        ViewCompat.setOnApplyWindowInsetsListener(
            safeContent
        ) { view, windowInsets ->

            val systemBars = windowInsets.getInsets(
                WindowInsetsCompat.Type.systemBars() or
                        WindowInsetsCompat.Type.displayCutout()
            )

            // Điều chỉnh khoảng trống cho giao diện
            view.setPadding(
                initialLeft + systemBars.left,
                initialTop + systemBars.top,
                initialRight + systemBars.right,
                initialBottom + systemBars.bottom
            )

            windowInsets
        }

        // Yêu cầu Android cập nhật vùng an toàn
        ViewCompat.requestApplyInsets(safeContent)

        // ==========================================
        // KẾT THÚC WINDOW INSETS
        // ==========================================

        viewFinder = findViewById(R.id.viewFinder)
        ivCapturedPreview = findViewById(R.id.ivCapturedPreview)
        tvOverlayPill = findViewById(R.id.tvOverlayPill)
        btnDeleteLast = findViewById(R.id.btnDeleteLast)
        galleryOverlay = findViewById(R.id.galleryOverlay)
        rvGallery = findViewById(R.id.rvGallery)
        // Ánh xạ ô vuông lấy nét
        focusBox = findViewById(R.id.focusBox)
        // Ánh xạ giao diện sau khi chụp ảnh
        layoutControls = findViewById(R.id.layoutControls)
        layoutPreviewActions = findViewById(R.id.layoutPreviewActions)

        btnRetake = findViewById(R.id.btnRetake)
        btnRecognize = findViewById(R.id.btnRecognize)
        btnSaveImage = findViewById(R.id.btnSaveImage)

        btnSaveImage.setOnClickListener {
            saveCapturedImageToGallery()
        }

        rvGallery.layoutManager = GridLayoutManager(this, 2)

        locationEngine = OfflineLocationEngine(this)
        storageManager = MultiFlowStorageManager(this)
        // Nút chụp lại
        btnRetake.setOnClickListener {
            returnToLiveCamera()
        }

        // Nút nhận diện
        // Hiện tại chưa tích hợp MobileNetV3
        btnRecognize.setOnClickListener {
            Toast.makeText(
                this,
                "Chức năng nhận diện sẽ được tích hợp sau",
                Toast.LENGTH_SHORT
            ).show()
        }
        // Nút giữa: Chụp ảnh
        // Hoặc quay lại camera nếu đang xem ảnh vừa chụp
        findViewById<CardView>(R.id.btnCapture).setOnClickListener {
            if (isShowingCapturedPhoto) {
                returnToLiveCamera()
            } else {
                takePhoto()
            }
        }

        // Chạm vào ảnh vừa chụp cũng quay lại camera trực tiếp
       // ivCapturedPreview.setOnClickListener {
         //   if (isShowingCapturedPhoto) {
           //     returnToLiveCamera()
            //}
        //}

        // Nút bên phải: Xóa ảnh mới chụp
        btnDeleteLast.setOnClickListener {
            val target = lastCapturedEntity
                ?: return@setOnClickListener

            lifecycleScope.launch(Dispatchers.IO) {
                storageManager.deleteCaptureCompletely(target)

                withContext(Dispatchers.Main) {
                    lastCapturedEntity = null
                    setDeleteButtonActive(false)
                    returnToLiveCamera()

                    Toast.makeText(
                        this@MainActivity,
                        "Đã xóa ảnh mới chụp",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }

        // Nút bên trái: Hiện thư viện ảnh đã chụp
        findViewById<ImageButton>(R.id.btnGallery).setOnClickListener {
            openPhotoGallery()
        }

        // Đóng thư viện ảnh
        findViewById<ImageButton>(R.id.btnCloseGallery).setOnClickListener {
            galleryOverlay.visibility = View.GONE
        }

        // Đổi camera trước / sau
        findViewById<ImageButton>(R.id.btnSwitchCamera).setOnClickListener {
            cameraSelector =
                if (cameraSelector == CameraSelector.DEFAULT_BACK_CAMERA) {
                    CameraSelector.DEFAULT_FRONT_CAMERA
                } else {
                    CameraSelector.DEFAULT_BACK_CAMERA
                }

            returnToLiveCamera()
            startCamera()
        }

        // Bật / tắt Flash
        findViewById<ImageButton>(R.id.btnFlash).setOnClickListener {
            flashMode =
                if (flashMode == ImageCapture.FLASH_MODE_OFF) {
                    ImageCapture.FLASH_MODE_ON
                } else {
                    ImageCapture.FLASH_MODE_OFF
                }

            imageCapture?.flashMode = flashMode

            Toast.makeText(
                this,
                if (flashMode == ImageCapture.FLASH_MODE_ON)
                    "Bật Flash"
                else
                    "Tắt Flash",
                Toast.LENGTH_SHORT
            ).show()
        }

        // Kiểm tra quyền và khởi động Camera + GPS
        if (allPermissionsGranted()) {
            startCamera()
            locationEngine.startTracking()
            refreshLiveLocationPill()
        } else {
            permissionLauncher.launch(requiredPermissions)
        }
    }

    // ==========================================
    // KHỞI ĐỘNG CAMERA
    // ==========================================

    private fun startCamera() {
        val cameraProviderFuture =
            ProcessCameraProvider.getInstance(this)

        cameraProviderFuture.addListener({

            val cameraProvider = cameraProviderFuture.get()

            val preview = Preview.Builder().build().also {
                it.surfaceProvider = viewFinder.surfaceProvider
            }

            imageCapture = ImageCapture.Builder()
                .setCaptureMode(
                    ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY
                )
                .setFlashMode(flashMode)
                .build()

            val viewPort = ViewPort.Builder(
                Rational(9, 16),
                viewFinder.display.rotation
            ).build()

            val useCaseGroup = UseCaseGroup.Builder()
                .addUseCase(preview)
                .addUseCase(imageCapture!!)
                .setViewPort(viewPort)
                .build()

            cameraProvider.unbindAll()

            // Gắn Camera vào vòng đời Activity
            activeCamera = cameraProvider.bindToLifecycle(
                this,
                cameraSelector,
                useCaseGroup
            )

            // Thiết lập thao tác zoom và lấy nét
            setupCameraGestures()

        }, ContextCompat.getMainExecutor(this))
    }

    // ==========================================
    // CHỤP ẢNH
    // ==========================================
    // ==========================================
// ZOOM BẰNG HAI NGÓN TAY VÀ CHẠM ĐỂ LẤY NÉT
// ==========================================

    private fun setupCameraGestures() {

        // Bộ nhận diện thao tác kéo hai ngón tay
        val scaleGestureDetector = ScaleGestureDetector(
            this,
            object : ScaleGestureDetector.SimpleOnScaleGestureListener() {

                override fun onScale(
                    detector: ScaleGestureDetector
                ): Boolean {

                    val camera = activeCamera ?: return false

                    // Lấy mức zoom hiện tại
                    val zoomState = camera.cameraInfo.zoomState.value
                        ?: return false

                    val currentZoom = zoomState.zoomRatio

                    // Tính mức zoom mới
                    val newZoom = currentZoom * detector.scaleFactor

                    // Giới hạn zoom theo khả năng của thiết bị
                    val minZoom = zoomState.minZoomRatio
                    val maxZoom = zoomState.maxZoomRatio

                    val finalZoom = newZoom.coerceIn(
                        minZoom,
                        maxZoom
                    )

                    // Thực hiện zoom
                    camera.cameraControl.setZoomRatio(finalZoom)

                    return true
                }
            }
        )

        // Bộ nhận diện thao tác chạm một ngón tay
        val gestureDetector = GestureDetector(
            this,
            object : GestureDetector.SimpleOnGestureListener() {

                override fun onDown(e: MotionEvent): Boolean {
                    return true
                }

                override fun onSingleTapUp(e: MotionEvent): Boolean {

                    val camera = activeCamera ?: return false
                    showFocusBox(e.x, e.y)
                    // Xác định vị trí người dùng chạm trên khung camera
                    val factory = viewFinder.meteringPointFactory

                    val point = factory.createPoint(
                        e.x,
                        e.y
                    )

                    // Tạo lệnh lấy nét và đo sáng
                    val focusAction = FocusMeteringAction.Builder(point)
                        .setAutoCancelDuration(3, TimeUnit.SECONDS)
                        .build()

                    // Yêu cầu camera lấy nét
                    camera.cameraControl.startFocusAndMetering(
                        focusAction
                    )

                    viewFinder.performClick()

                    return true
                }
            }
        )

        // Nhận sự kiện chạm trên màn hình camera
        viewFinder.setOnTouchListener { view, event ->

            // Xử lý thao tác zoom
            scaleGestureDetector.onTouchEvent(event)

            // Chỉ xử lý lấy nét khi người dùng chạm một ngón tay
            if (
                event.pointerCount == 1 &&
                !scaleGestureDetector.isInProgress
            ) {
                gestureDetector.onTouchEvent(event)
            }

            true
        }
    }
    // ==========================================
// HIỂN THỊ Ô VUÔNG LẤY NÉT
// ==========================================

    private fun showFocusBox(x: Float, y: Float) {

        // Đưa ô vuông đến vị trí người dùng chạm
        focusBox.x = x - focusBox.width / 2f
        focusBox.y = y - focusBox.height / 2f

        // Hiện ô vuông
        focusBox.visibility = View.VISIBLE

        // Đặt lại kích thước ban đầu
        focusBox.scaleX = 1f
        focusBox.scaleY = 1f

        // Hiệu ứng thu nhỏ rồi phóng nhẹ
        focusBox.animate()
            .scaleX(0.85f)
            .scaleY(0.85f)
            .setDuration(120)
            .withEndAction {
                focusBox.animate()
                    .scaleX(1f)
                    .scaleY(1f)
                    .setDuration(120)
                    .start()
            }
            .start()

        // Tự ẩn sau 1 giây
        focusBox.removeCallbacks(hideFocusBoxRunnable)
        focusBox.postDelayed(hideFocusBoxRunnable, 1000)
    }

    private val hideFocusBoxRunnable = Runnable {
        focusBox.visibility = View.GONE
    }
    private fun takePhoto() {
        val capture = imageCapture ?: return

        val photoFile = File(
            filesDir,
            "LCK_${System.currentTimeMillis()}.jpg"
        )

        val outputOptions =
            ImageCapture.OutputFileOptions.Builder(photoFile).build()

        capture.takePicture(
            outputOptions,
            ContextCompat.getMainExecutor(this),

            object : ImageCapture.OnImageSavedCallback {

                override fun onImageSaved(
                    output: ImageCapture.OutputFileResults
                ) {
                // Ghi nhớ đường dẫn ảnh vừa chụp để dùng cho nút lưu
                    lastCapturedPhotoFile = photoFile
                    val locSnapshot =
                        locationEngine.captureBestLocationSnapshot()

                    // Hiển thị ảnh vừa chụp
                    val bitmap =
                        BitmapFactory.decodeFile(photoFile.absolutePath)

                    ivCapturedPreview.setImageBitmap(bitmap)
                    ivCapturedPreview.visibility = View.VISIBLE

                    // Ẩn các nút điều khiển camera
                    layoutControls.visibility = View.GONE

                    // Hiện hai nút Chụp lại và Nhận diện
                    layoutPreviewActions.visibility = View.VISIBLE

                    isShowingCapturedPhoto = true
                    lifecycleScope.launch(Dispatchers.IO) {

                        val cleanLabel =
                            buildCleanPhotoLabel(locSnapshot)

                        val savedEntity =
                            storageManager.saveCaptureAllFlows(
                                imageFile = photoFile,
                                loc = locSnapshot,
                                placeLabel = cleanLabel,
                                alsoExportToGallery = false
                            )

                        OfflineSyncWorker.enqueueSync(
                            this@MainActivity
                        )

                        withContext(Dispatchers.Main) {
                            tvOverlayPill.text = cleanLabel
                            lastCapturedEntity = savedEntity
                            setDeleteButtonActive(true)
                        }
                    }
                }

                override fun onError(exc: ImageCaptureException) {
                    Toast.makeText(
                        this@MainActivity,
                        "Lỗi chụp ảnh: ${exc.message}",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        )
    }

    private fun saveCapturedImageToGallery() {

        val sourceFile = lastCapturedPhotoFile

        if (sourceFile == null || !sourceFile.exists()) {
            Toast.makeText(
                this,
                "Không tìm thấy ảnh cần lưu",
                Toast.LENGTH_SHORT
            ).show()
            return
        }

        lifecycleScope.launch(Dispatchers.IO) {

            try {
                val values = ContentValues().apply {
                    put(
                        MediaStore.Images.Media.DISPLAY_NAME,
                        sourceFile.name
                    )
                    put(
                        MediaStore.Images.Media.MIME_TYPE,
                        "image/jpeg"
                    )
                    put(
                        MediaStore.Images.Media.RELATIVE_PATH,
                        Environment.DIRECTORY_PICTURES + "/EcoApp"
                    )
                    put(
                        MediaStore.Images.Media.IS_PENDING,
                        1
                    )
                }

                val resolver = contentResolver

                val imageUri = resolver.insert(
                    MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                    values
                ) ?: throw Exception("Không tạo được tệp ảnh")

                resolver.openOutputStream(imageUri)?.use { output ->
                    sourceFile.inputStream().use { input ->
                        input.copyTo(output)
                    }
                } ?: throw Exception("Không thể ghi ảnh")

                val finishValues = ContentValues().apply {
                    put(MediaStore.Images.Media.IS_PENDING, 0)
                }

                resolver.update(
                    imageUri,
                    finishValues,
                    null,
                    null
                )

                withContext(Dispatchers.Main) {
                    Toast.makeText(
                        this@MainActivity,
                        "Đã lưu ảnh vào Pictures/EcoApp",
                        Toast.LENGTH_SHORT
                    ).show()
                }

            } catch (e: Exception) {

                withContext(Dispatchers.Main) {
                    Toast.makeText(
                        this@MainActivity,
                        "Lưu ảnh thất bại: ${e.message}",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }
    }

    // ==========================================
    // QUAY LẠI CAMERA TRỰC TIẾP
    // ==========================================

    private fun returnToLiveCamera() {

        // Ẩn ảnh vừa chụp
        ivCapturedPreview.visibility = View.GONE
        ivCapturedPreview.setImageDrawable(null)

        // Hiện lại camera
        viewFinder.visibility = View.VISIBLE

        // Ẩn hai nút Chụp lại và Nhận diện
        layoutPreviewActions.visibility = View.GONE

        // Hiện lại các nút điều khiển camera
        layoutControls.visibility = View.VISIBLE

        isShowingCapturedPhoto = false

        // Cập nhật lại thông tin vị trí
        refreshLiveLocationPill()
    }

    // ==========================================
    // NÚT XÓA ẢNH
    // ==========================================

    private fun setDeleteButtonActive(active: Boolean) {
        btnDeleteLast.isEnabled = active
        btnDeleteLast.alpha = if (active) 1.0f else 0.35f
    }

    // ==========================================
    // CẬP NHẬT VỊ TRÍ TRÊN CAMERA
    // ==========================================

    private fun refreshLiveLocationPill() {
        lifecycleScope.launch(Dispatchers.IO) {

            val snap =
                locationEngine.captureBestLocationSnapshot()

            val label = buildCleanPhotoLabel(snap)

            withContext(Dispatchers.Main) {
                if (!isShowingCapturedPhoto) {
                    tvOverlayPill.text = label
                }
            }
        }
    }

    // ==========================================
    // TẠO NHÃN VỊ TRÍ VÀ THỜI GIAN
    // ==========================================

    private suspend fun buildCleanPhotoLabel(
        loc: OfflineLocationSnapshot
    ): String {

        val timeStr = SimpleDateFormat(
            "HH:mm",
            Locale.getDefault()
        ).format(Date(loc.timestamp))

        val lat = loc.latitude
        val lon = loc.longitude

        if (lat == null || lon == null) {
            return "📍 Đã định vị • $timeStr"
        }

        // Thử dịch tên địa danh nếu đang Online
        if (locationEngine.hasStrongNetwork()) {

            val placeName = reverseGeocodeName(lat, lon)

            if (!placeName.isNullOrBlank()) {
                return "📍 $placeName • $timeStr"
            }
        }

        // Khi Offline: Hiển thị tọa độ
        val latDir = if (lat >= 0) "N" else "S"
        val lonDir = if (lon >= 0) "E" else "W"

        val coordText = String.format(
            Locale.US,
            "%.4f°%s, %.4f°%s",
            abs(lat),
            latDir,
            abs(lon),
            lonDir
        )

        return "📍 $coordText • $timeStr"
    }

    // ==========================================
    // CHUYỂN TỌA ĐỘ THÀNH TÊN ĐỊA DANH
    // ==========================================

    private suspend fun reverseGeocodeName(
        lat: Double,
        lon: Double
    ): String? {

        return try {

            val geocoder = Geocoder(
                this,
                Locale.getDefault()
            )

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {

                suspendCancellableCoroutine { cont ->

                    geocoder.getFromLocation(lat, lon, 1) { addresses ->

                        val addr = addresses.firstOrNull()

                        val name =
                            addr?.subAdminArea
                                ?: addr?.locality
                                ?: addr?.adminArea

                        cont.resume(name)
                    }
                }

            } else {

                @Suppress("DEPRECATION")

                val addr = geocoder.getFromLocation(
                    lat,
                    lon,
                    1
                )?.firstOrNull()

                addr?.subAdminArea
                    ?: addr?.locality
                    ?: addr?.adminArea
            }

        } catch (_: Exception) {
            null
        }
    }

    // ==========================================
    // THƯ VIỆN ẢNH
    // ==========================================

    private fun openPhotoGallery() {

        lifecycleScope.launch(Dispatchers.IO) {

            val photos = storageManager.getAllSavedPhotos()

            withContext(Dispatchers.Main) {

                rvGallery.adapter =
                    PhotoGalleryAdapter(photos)

                galleryOverlay.visibility = View.VISIBLE
            }
        }
    }

    // ==========================================
    // KIỂM TRA QUYỀN
    // ==========================================

    private fun allPermissionsGranted() =
        requiredPermissions.all {
            ContextCompat.checkSelfPermission(
                baseContext,
                it
            ) == PackageManager.PERMISSION_GRANTED
        }

    // ==========================================
    // HỦY TRACKING KHI ĐÓNG ACTIVITY
    // ==========================================

    override fun onDestroy() {
        super.onDestroy()
        locationEngine.stopTracking()
    }

    // ==========================================
    // ADAPTER HIỂN THỊ LƯỚI ẢNH
    // ==========================================

    private class PhotoGalleryAdapter(
        private val items: List<CaptureEntity>
    ) : RecyclerView.Adapter<PhotoGalleryAdapter.PhotoVH>() {

        class PhotoVH(
            val container: FrameLayout,
            val image: ImageView,
            val label: TextView
        ) : RecyclerView.ViewHolder(container)

        override fun onCreateViewHolder(
            parent: ViewGroup,
            viewType: Int
        ): PhotoVH {

            val context = parent.context

            val size =
                (parent.resources.displayMetrics.widthPixels - 64) / 2

            val card = CardView(context).apply {

                layoutParams =
                    ViewGroup.MarginLayoutParams(size, size).apply {
                        setMargins(8, 8, 8, 8)
                    }

                radius = 36f

                setCardBackgroundColor(
                    Color.parseColor("#1A1A1A")
                )
            }

            val frame = FrameLayout(context)

            val img = ImageView(context).apply {

                layoutParams = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )

                scaleType = ImageView.ScaleType.CENTER_CROP
            }

            val tv = TextView(context).apply {

                layoutParams = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
                ).apply {
                    bottomMargin = 16
                }

                setBackgroundColor(
                    Color.parseColor("#99000000")
                )

                setTextColor(Color.WHITE)
                textSize = 11f
                setPadding(16, 6, 16, 6)
            }

            frame.addView(img)
            frame.addView(tv)

            card.addView(frame)

            return PhotoVH(frame, img, tv)
        }

        override fun onBindViewHolder(
            holder: PhotoVH,
            position: Int
        ) {

            val item = items[position]

            holder.image.setImageBitmap(
                BitmapFactory.decodeFile(item.imagePath)
            )

            holder.label.text = item.placeLabel
        }

        override fun getItemCount(): Int = items.size
    }
}
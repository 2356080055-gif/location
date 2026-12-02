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

class MainActivity : AppCompatActivity() {

    private lateinit var viewFinder: PreviewView
    private lateinit var ivCapturedPreview: ImageView
    private lateinit var tvOverlayPill: TextView
    private lateinit var btnDeleteLast: ImageButton
    private lateinit var galleryOverlay: LinearLayout
    private lateinit var rvGallery: RecyclerView

    private var imageCapture: ImageCapture? = null
    private var cameraSelector = CameraSelector.DEFAULT_BACK_CAMERA
    private var flashMode = ImageCapture.FLASH_MODE_OFF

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
            Toast.makeText(this, "Cần cấp quyền Camera & Vị trí", Toast.LENGTH_LONG).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        viewFinder = findViewById(R.id.viewFinder)
        ivCapturedPreview = findViewById(R.id.ivCapturedPreview)
        tvOverlayPill = findViewById(R.id.tvOverlayPill)
        btnDeleteLast = findViewById(R.id.btnDeleteLast)
        galleryOverlay = findViewById(R.id.galleryOverlay)
        rvGallery = findViewById(R.id.rvGallery)

        rvGallery.layoutManager = GridLayoutManager(this, 2)
        locationEngine = OfflineLocationEngine(this)
        storageManager = MultiFlowStorageManager(this)

        // Nút giữa: Chụp ảnh (hoặc quay lại camera nếu đang xem ảnh vừa chụp)
        findViewById<CardView>(R.id.btnCapture).setOnClickListener {
            if (isShowingCapturedPhoto) {
                returnToLiveCamera()
            } else {
                takePhoto()
            }
        }

        // Chạm vào ảnh vừa chụp cũng quay lại camera trực tiếp
        ivCapturedPreview.setOnClickListener {
            if (isShowingCapturedPhoto) returnToLiveCamera()
        }

        // Nút bên phải: Xóa ảnh mới chụp
        btnDeleteLast.setOnClickListener {
            val target = lastCapturedEntity ?: return@setOnClickListener
            lifecycleScope.launch(Dispatchers.IO) {
                storageManager.deleteCaptureCompletely(target)
                withContext(Dispatchers.Main) {
                    lastCapturedEntity = null
                    setDeleteButtonActive(false)
                    returnToLiveCamera()
                    Toast.makeText(this@MainActivity, "Đã xóa ảnh mới chụp", Toast.LENGTH_SHORT).show()
                }
            }
        }

        // Nút bên trái: Hiện thư viện ảnh đã chụp
        findViewById<ImageButton>(R.id.btnGallery).setOnClickListener {
            openPhotoGallery()
        }

        findViewById<ImageButton>(R.id.btnCloseGallery).setOnClickListener {
            galleryOverlay.visibility = View.GONE
        }

        findViewById<ImageButton>(R.id.btnSwitchCamera).setOnClickListener {
            cameraSelector = if (cameraSelector == CameraSelector.DEFAULT_BACK_CAMERA)
                CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
            returnToLiveCamera()
            startCamera()
        }

        findViewById<ImageButton>(R.id.btnFlash).setOnClickListener {
            flashMode = if (flashMode == ImageCapture.FLASH_MODE_OFF)
                ImageCapture.FLASH_MODE_ON else ImageCapture.FLASH_MODE_OFF
            imageCapture?.flashMode = flashMode
            Toast.makeText(
                this,
                if (flashMode == ImageCapture.FLASH_MODE_ON) "Bật Flash" else "Tắt Flash",
                Toast.LENGTH_SHORT
            ).show()
        }

        if (allPermissionsGranted()) {
            startCamera()
            locationEngine.startTracking()
            refreshLiveLocationPill()
        } else {
            permissionLauncher.launch(requiredPermissions)
        }
    }

    private fun startCamera() {
        val cameraProviderFuture = ProcessCameraProvider.getInstance(this)
        cameraProviderFuture.addListener({
            val cameraProvider = cameraProviderFuture.get()
            val preview = Preview.Builder().build().also {
                it.surfaceProvider = viewFinder.surfaceProvider
            }

            imageCapture = ImageCapture.Builder()
                .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                .setFlashMode(flashMode)
                .build()

            val viewPort = ViewPort.Builder(Rational(1, 1), viewFinder.display.rotation).build()
            val useCaseGroup = UseCaseGroup.Builder()
                .addUseCase(preview)
                .addUseCase(imageCapture!!)
                .setViewPort(viewPort)
                .build()

            cameraProvider.unbindAll()
            cameraProvider.bindToLifecycle(this, cameraSelector, useCaseGroup)
        }, ContextCompat.getMainExecutor(this))
    }

    private fun takePhoto() {
        val capture = imageCapture ?: return
        val photoFile = File(filesDir, "LCK_${System.currentTimeMillis()}.jpg")
        val outputOptions = ImageCapture.OutputFileOptions.Builder(photoFile).build()

        capture.takePicture(
            outputOptions,
            ContextCompat.getMainExecutor(this),
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(output: ImageCapture.OutputFileResults) {
                    val locSnapshot = locationEngine.captureBestLocationSnapshot()

                    // Hiển thị ảnh vừa chụp đè lên khung 1:1 (giống Locket)
                    val bitmap = BitmapFactory.decodeFile(photoFile.absolutePath)
                    ivCapturedPreview.setImageBitmap(bitmap)
                    ivCapturedPreview.visibility = View.VISIBLE
                    isShowingCapturedPhoto = true

                    lifecycleScope.launch(Dispatchers.IO) {
                        val cleanLabel = buildCleanPhotoLabel(locSnapshot)
                        val savedEntity = storageManager.saveCaptureAllFlows(
                            imageFile = photoFile,
                            loc = locSnapshot,
                            placeLabel = cleanLabel,
                            alsoExportToGallery = false
                        )
                        OfflineSyncWorker.enqueueSync(this@MainActivity)

                        withContext(Dispatchers.Main) {
                            tvOverlayPill.text = cleanLabel
                            lastCapturedEntity = savedEntity
                            setDeleteButtonActive(true)
                        }
                    }
                }

                override fun onError(exc: ImageCaptureException) {
                    Toast.makeText(this@MainActivity, "Lỗi chụp ảnh: ${exc.message}", Toast.LENGTH_SHORT).show()
                }
            }
        )
    }

    private fun returnToLiveCamera() {
        ivCapturedPreview.visibility = View.GONE
        ivCapturedPreview.setImageDrawable(null)
        isShowingCapturedPhoto = false
        refreshLiveLocationPill()
    }

    private fun setDeleteButtonActive(active: Boolean) {
        btnDeleteLast.isEnabled = active
        btnDeleteLast.alpha = if (active) 1.0f else 0.35f
    }

    private fun refreshLiveLocationPill() {
        lifecycleScope.launch(Dispatchers.IO) {
            val snap = locationEngine.captureBestLocationSnapshot()
            val label = buildCleanPhotoLabel(snap)
            withContext(Dispatchers.Main) {
                if (!isShowingCapturedPhoto) {
                    tvOverlayPill.text = label
                }
            }
        }
    }

    /**
     * Tạo nhãn hiển thị sạch trên ảnh (Tên địa danh hoặc tọa độ + giờ chụp).
     * Không bao giờ hiển thị chữ "vị trí lưu tạm" hay "lưu về database".
     */
    private suspend fun buildCleanPhotoLabel(loc: OfflineLocationSnapshot): String {
        val timeStr = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(loc.timestamp))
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

        // Khi Offline hoặc chưa phân giải được tên đường: hiển thị tọa độ chuẩn gọn gàng
        val latDir = if (lat >= 0) "N" else "S"
        val lonDir = if (lon >= 0) "E" else "W"
        val coordText = String.format(Locale.US, "%.4f°%s, %.4f°%s", abs(lat), latDir, abs(lon), lonDir)
        return "📍 $coordText • $timeStr"
    }

    private suspend fun reverseGeocodeName(lat: Double, lon: Double): String? {
        return try {
            val geocoder = Geocoder(this, Locale.getDefault())
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                suspendCancellableCoroutine { cont ->
                    geocoder.getFromLocation(lat, lon, 1) { addresses ->
                        val addr = addresses.firstOrNull()
                        val name = addr?.subAdminArea ?: addr?.locality ?: addr?.adminArea
                        cont.resume(name)
                    }
                }
            } else {
                @Suppress("DEPRECATION")
                val addr = geocoder.getFromLocation(lat, lon, 1)?.firstOrNull()
                addr?.subAdminArea ?: addr?.locality ?: addr?.adminArea
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun openPhotoGallery() {
        lifecycleScope.launch(Dispatchers.IO) {
            val photos = storageManager.getAllSavedPhotos()
            withContext(Dispatchers.Main) {
                rvGallery.adapter = PhotoGalleryAdapter(photos)
                galleryOverlay.visibility = View.VISIBLE
            }
        }
    }

    private fun allPermissionsGranted() = requiredPermissions.all {
        ContextCompat.checkSelfPermission(baseContext, it) == PackageManager.PERMISSION_GRANTED
    }

    override fun onDestroy() {
        super.onDestroy()
        locationEngine.stopTracking()
    }

    // Adapter hiển thị lưới ảnh đã chụp
    private class PhotoGalleryAdapter(
        private val items: List<CaptureEntity>
    ) : RecyclerView.Adapter<PhotoGalleryAdapter.PhotoVH>() {

        class PhotoVH(val container: FrameLayout, val image: ImageView, val label: TextView) :
            RecyclerView.ViewHolder(container)

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): PhotoVH {
            val context = parent.context
            val size = (parent.resources.displayMetrics.widthPixels - 64) / 2

            val card = CardView(context).apply {
                layoutParams = ViewGroup.MarginLayoutParams(size, size).apply {
                    setMargins(8, 8, 8, 8)
                }
                radius = 36f
                setCardBackgroundColor(Color.parseColor("#1A1A1A"))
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
                ).apply { bottomMargin = 16 }
                setBackgroundColor(Color.parseColor("#99000000"))
                setTextColor(Color.WHITE)
                textSize = 11f
                setPadding(16, 6, 16, 6)
            }

            frame.addView(img)
            frame.addView(tv)
            card.addView(frame)
            return PhotoVH(frame, img, tv)
        }

        override fun onBindViewHolder(holder: PhotoVH, position: Int) {
            val item = items[position]
            holder.image.setImageBitmap(BitmapFactory.decodeFile(item.imagePath))
            holder.label.text = item.placeLabel
        }

        override fun getItemCount(): Int = items.size
    }
}

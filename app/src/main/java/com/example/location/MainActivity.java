package com.example.location;

import android.Manifest;
import android.content.ContentValues;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.location.Address;
import android.location.Geocoder;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.util.Rational;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.camera.core.Camera;
import androidx.camera.core.CameraSelector;
import androidx.camera.core.FocusMeteringAction;
import androidx.camera.core.ImageCapture;
import androidx.camera.core.ImageCaptureException;
import androidx.camera.core.MeteringPoint;
import androidx.camera.core.MeteringPointFactory;
import androidx.camera.core.Preview;
import androidx.camera.core.UseCaseGroup;
import androidx.camera.core.ViewPort;
import androidx.camera.core.ZoomState;
import androidx.camera.lifecycle.ProcessCameraProvider;
import androidx.camera.view.PreviewView;
import androidx.cardview.widget.CardView;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.example.location.location.OfflineLocationEngine;
import com.example.location.location.OfflineLocationSnapshot;
import com.example.location.storage.CaptureEntity;
import com.example.location.storage.MultiFlowStorageManager;
import com.example.location.sync.OfflineSyncWorker;
import com.google.common.util.concurrent.ListenableFuture;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

public class MainActivity extends AppCompatActivity {

    private PreviewView viewFinder;
    private ImageView ivCapturedPreview;
    private TextView tvOverlayPill;
    private ImageButton btnDeleteLast;
    private LinearLayout galleryOverlay;
    private RecyclerView rvGallery;

    private View focusBox;
    private View layoutControls;
    private View layoutPreviewActions;
    private View btnRetake;
    private View btnRecognize;
    private ImageButton btnSaveImage;

    private File lastCapturedPhotoFile = null;
    private ImageCapture imageCapture = null;
    private CameraSelector cameraSelector = CameraSelector.DEFAULT_BACK_CAMERA;
    private int flashMode = ImageCapture.FLASH_MODE_OFF;
    private Camera activeCamera = null;

    private OfflineLocationEngine locationEngine;
    private MultiFlowStorageManager storageManager;

    private CaptureEntity lastCapturedEntity = null;
    private boolean isShowingCapturedPhoto = false;

    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private final String[] requiredPermissions = new String[]{
            Manifest.permission.CAMERA,
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION,
            Manifest.permission.READ_PHONE_STATE
    };

    private final ActivityResultLauncher<String[]> permissionLauncher =
            registerForActivityResult(new ActivityResultContracts.RequestMultiplePermissions(), granted -> {
                boolean allGranted = true;
                for (Boolean isGranted : granted.values()) {
                    if (isGranted == null || !isGranted) {
                        allGranted = false;
                        break;
                    }
                }
                if (allGranted) {
                    startCamera();
                    locationEngine.startTracking();
                    refreshLiveLocationPill();
                } else {
                    Toast.makeText(
                            MainActivity.this,
                            "Cần cấp quyền Camera & Vị trí",
                            Toast.LENGTH_LONG
                    ).show();
                }
            });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);

        View safeContent = findViewById(android.R.id.content);

        int initialLeft = safeContent.getPaddingLeft();
        int initialTop = safeContent.getPaddingTop();
        int initialRight = safeContent.getPaddingRight();
        int initialBottom = safeContent.getPaddingBottom();

        ViewCompat.setOnApplyWindowInsetsListener(safeContent, (view, windowInsets) -> {
            Insets systemBars = windowInsets.getInsets(
                    WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout()
            );

            view.setPadding(
                    initialLeft + systemBars.left,
                    initialTop + systemBars.top,
                    initialRight + systemBars.right,
                    initialBottom + systemBars.bottom
            );

            return windowInsets;
        });

        ViewCompat.requestApplyInsets(safeContent);

        viewFinder = findViewById(R.id.viewFinder);
        ivCapturedPreview = findViewById(R.id.ivCapturedPreview);
        tvOverlayPill = findViewById(R.id.tvOverlayPill);
        btnDeleteLast = findViewById(R.id.btnDeleteLast);
        galleryOverlay = findViewById(R.id.galleryOverlay);
        rvGallery = findViewById(R.id.rvGallery);
        focusBox = findViewById(R.id.focusBox);
        layoutControls = findViewById(R.id.layoutControls);
        layoutPreviewActions = findViewById(R.id.layoutPreviewActions);
        btnRetake = findViewById(R.id.btnRetake);
        btnRecognize = findViewById(R.id.btnRecognize);
        btnSaveImage = findViewById(R.id.btnSaveImage);

        btnSaveImage.setOnClickListener(v -> saveCapturedImageToGallery());

        rvGallery.setLayoutManager(new GridLayoutManager(this, 2));

        locationEngine = new OfflineLocationEngine(this);
        storageManager = new MultiFlowStorageManager(this);

        btnRetake.setOnClickListener(v -> returnToLiveCamera());

        btnRecognize.setOnClickListener(v -> Toast.makeText(
                MainActivity.this,
                "Chức năng nhận diện sẽ được tích hợp sau",
                Toast.LENGTH_SHORT
        ).show());

        findViewById(R.id.btnCapture).setOnClickListener(v -> {
            if (isShowingCapturedPhoto) {
                returnToLiveCamera();
            } else {
                takePhoto();
            }
        });

        btnDeleteLast.setOnClickListener(v -> {
            CaptureEntity target = lastCapturedEntity;
            if (target == null) return;

            executor.execute(() -> {
                storageManager.deleteCaptureCompletely(target);

                mainHandler.post(() -> {
                    lastCapturedEntity = null;
                    setDeleteButtonActive(false);
                    returnToLiveCamera();

                    Toast.makeText(
                            MainActivity.this,
                            "Đã xóa ảnh mới chụp",
                            Toast.LENGTH_SHORT
                    ).show();
                });
            });
        });

        findViewById(R.id.btnGallery).setOnClickListener(v -> openPhotoGallery());

        findViewById(R.id.btnCloseGallery).setOnClickListener(v -> galleryOverlay.setVisibility(View.GONE));

        findViewById(R.id.btnSwitchCamera).setOnClickListener(v -> {
            cameraSelector = CameraSelector.DEFAULT_BACK_CAMERA.equals(cameraSelector)
                    ? CameraSelector.DEFAULT_FRONT_CAMERA
                    : CameraSelector.DEFAULT_BACK_CAMERA;

            returnToLiveCamera();
            startCamera();
        });

        findViewById(R.id.btnFlash).setOnClickListener(v -> {
            flashMode = (flashMode == ImageCapture.FLASH_MODE_OFF)
                    ? ImageCapture.FLASH_MODE_ON
                    : ImageCapture.FLASH_MODE_OFF;

            if (imageCapture != null) {
                imageCapture.setFlashMode(flashMode);
            }

            Toast.makeText(
                    MainActivity.this,
                    flashMode == ImageCapture.FLASH_MODE_ON ? "Bật Flash" : "Tắt Flash",
                    Toast.LENGTH_SHORT
            ).show();
        });

        if (allPermissionsGranted()) {
            startCamera();
            locationEngine.startTracking();
            refreshLiveLocationPill();
        } else {
            permissionLauncher.launch(requiredPermissions);
        }
    }

    private void startCamera() {
        viewFinder.post(() -> {
            ListenableFuture<ProcessCameraProvider> cameraProviderFuture =
                    ProcessCameraProvider.getInstance(this);

            cameraProviderFuture.addListener(() -> {
                try {
                    ProcessCameraProvider cameraProvider = cameraProviderFuture.get();

                    Preview preview = new Preview.Builder().build();
                    preview.setSurfaceProvider(viewFinder.getSurfaceProvider());

                    imageCapture = new ImageCapture.Builder()
                            .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                            .setFlashMode(flashMode)
                            .build();

                    int rotation = android.view.Surface.ROTATION_0;
                    if (viewFinder.getDisplay() != null) {
                        rotation = viewFinder.getDisplay().getRotation();
                    } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && getDisplay() != null) {
                        rotation = getDisplay().getRotation();
                    }

                    ViewPort viewPort = new ViewPort.Builder(
                            new Rational(9, 16),
                            rotation
                    ).build();

                    UseCaseGroup useCaseGroup = new UseCaseGroup.Builder()
                            .addUseCase(preview)
                            .addUseCase(imageCapture)
                            .setViewPort(viewPort)
                            .build();

                    cameraProvider.unbindAll();

                    activeCamera = cameraProvider.bindToLifecycle(
                            MainActivity.this,
                            cameraSelector,
                            useCaseGroup
                    );

                    setupCameraGestures();

                } catch (Exception ignored) {
                }
            }, ContextCompat.getMainExecutor(this));
        });
    }

    private void setupCameraGestures() {
        ScaleGestureDetector scaleGestureDetector = new ScaleGestureDetector(
                this,
                new ScaleGestureDetector.SimpleOnScaleGestureListener() {
                    @Override
                    public boolean onScale(@NonNull ScaleGestureDetector detector) {
                        if (activeCamera == null) return false;

                        ZoomState zoomState = activeCamera.getCameraInfo().getZoomState().getValue();
                        if (zoomState == null) return false;

                        float currentZoom = zoomState.getZoomRatio();
                        float newZoom = currentZoom * detector.getScaleFactor();

                        float minZoom = zoomState.getMinZoomRatio();
                        float maxZoom = zoomState.getMaxZoomRatio();

                        float finalZoom = Math.max(minZoom, Math.min(maxZoom, newZoom));

                        activeCamera.getCameraControl().setZoomRatio(finalZoom);
                        return true;
                    }
                }
        );

        GestureDetector gestureDetector = new GestureDetector(
                this,
                new GestureDetector.SimpleOnGestureListener() {
                    @Override
                    public boolean onDown(@NonNull MotionEvent e) {
                        return true;
                    }

                    @Override
                    public boolean onSingleTapUp(@NonNull MotionEvent e) {
                        if (activeCamera == null) return false;
                        showFocusBox(e.getX(), e.getY());

                        MeteringPointFactory factory = viewFinder.getMeteringPointFactory();
                        MeteringPoint point = factory.createPoint(e.getX(), e.getY());

                        FocusMeteringAction focusAction = new FocusMeteringAction.Builder(point)
                                .setAutoCancelDuration(3, TimeUnit.SECONDS)
                                .build();

                        activeCamera.getCameraControl().startFocusAndMetering(focusAction);
                        viewFinder.performClick();
                        return true;
                    }
                }
        );

        viewFinder.setOnTouchListener((v, event) -> {
            scaleGestureDetector.onTouchEvent(event);

            if (event.getPointerCount() == 1 && !scaleGestureDetector.isInProgress()) {
                gestureDetector.onTouchEvent(event);
            }
            return true;
        });
    }

    private void showFocusBox(float x, float y) {
        focusBox.setX(x - focusBox.getWidth() / 2f);
        focusBox.setY(y - focusBox.getHeight() / 2f);

        focusBox.setVisibility(View.VISIBLE);

        focusBox.setScaleX(1f);
        focusBox.setScaleY(1f);

        focusBox.animate()
                .scaleX(0.85f)
                .scaleY(0.85f)
                .setDuration(120)
                .withEndAction(() -> focusBox.animate()
                        .scaleX(1f)
                        .scaleY(1f)
                        .setDuration(120)
                        .start())
                .start();

        focusBox.removeCallbacks(hideFocusBoxRunnable);
        focusBox.postDelayed(hideFocusBoxRunnable, 1000);
    }

    private final Runnable hideFocusBoxRunnable = () -> focusBox.setVisibility(View.GONE);

    private void takePhoto() {
        if (imageCapture == null) return;

        File photoFile = new File(
                getFilesDir(),
                "LCK_" + System.currentTimeMillis() + ".jpg"
        );

        ImageCapture.OutputFileOptions outputOptions =
                new ImageCapture.OutputFileOptions.Builder(photoFile).build();

        imageCapture.takePicture(
                outputOptions,
                ContextCompat.getMainExecutor(this),
                new ImageCapture.OnImageSavedCallback() {
                    @Override
                    public void onImageSaved(@NonNull ImageCapture.OutputFileResults output) {
                        lastCapturedPhotoFile = photoFile;
                        OfflineLocationSnapshot locSnapshot = locationEngine.captureBestLocationSnapshot();

                        Bitmap bitmap = BitmapFactory.decodeFile(photoFile.getAbsolutePath());
                        ivCapturedPreview.setImageBitmap(bitmap);
                        ivCapturedPreview.setVisibility(View.VISIBLE);

                        layoutControls.setVisibility(View.GONE);
                        layoutPreviewActions.setVisibility(View.VISIBLE);

                        isShowingCapturedPhoto = true;

                        executor.execute(() -> {
                            String cleanLabel = buildCleanPhotoLabelSync(locSnapshot);

                            CaptureEntity savedEntity = storageManager.saveCaptureAllFlows(
                                    photoFile,
                                    locSnapshot,
                                    cleanLabel,
                                    false
                            );

                            OfflineSyncWorker.enqueueSync(MainActivity.this);

                            mainHandler.post(() -> {
                                tvOverlayPill.setText(cleanLabel);
                                lastCapturedEntity = savedEntity;
                                setDeleteButtonActive(true);
                            });
                        });
                    }

                    @Override
                    public void onError(@NonNull ImageCaptureException exc) {
                        Toast.makeText(
                                MainActivity.this,
                                "Lỗi chụp ảnh: " + exc.getMessage(),
                                Toast.LENGTH_SHORT
                        ).show();
                    }
                }
        );
    }

    private void saveCapturedImageToGallery() {
        File sourceFile = lastCapturedPhotoFile;

        if (sourceFile == null || !sourceFile.exists()) {
            Toast.makeText(this, "Không tìm thấy ảnh cần lưu", Toast.LENGTH_SHORT).show();
            return;
        }

        executor.execute(() -> {
            try {
                ContentValues values = new ContentValues();
                values.put(MediaStore.Images.Media.DISPLAY_NAME, sourceFile.getName());
                values.put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg");
                values.put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/EcoApp");
                values.put(MediaStore.Images.Media.IS_PENDING, 1);

                android.content.ContentResolver resolver = getContentResolver();
                android.net.Uri imageUri = resolver.insert(
                        MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                        values
                );

                if (imageUri == null) {
                    throw new Exception("Không tạo được tệp ảnh");
                }

                try (OutputStream output = resolver.openOutputStream(imageUri);
                     InputStream input = new FileInputStream(sourceFile)) {
                    if (output == null) {
                        throw new Exception("Không thể ghi ảnh");
                    }
                    byte[] buffer = new byte[8192];
                    int len;
                    while ((len = input.read(buffer)) > 0) {
                        output.write(buffer, 0, len);
                    }
                }

                ContentValues finishValues = new ContentValues();
                finishValues.put(MediaStore.Images.Media.IS_PENDING, 0);

                resolver.update(imageUri, finishValues, null, null);

                mainHandler.post(() -> Toast.makeText(
                        MainActivity.this,
                        "Đã lưu ảnh vào Pictures/EcoApp",
                        Toast.LENGTH_SHORT
                ).show());

            } catch (Exception e) {
                mainHandler.post(() -> Toast.makeText(
                        MainActivity.this,
                        "Lưu ảnh thất bại: " + e.getMessage(),
                        Toast.LENGTH_LONG
                ).show());
            }
        });
    }

    private void returnToLiveCamera() {
        ivCapturedPreview.setVisibility(View.GONE);
        ivCapturedPreview.setImageDrawable(null);

        viewFinder.setVisibility(View.VISIBLE);

        layoutPreviewActions.setVisibility(View.GONE);
        layoutControls.setVisibility(View.VISIBLE);

        isShowingCapturedPhoto = false;

        refreshLiveLocationPill();
    }

    private void setDeleteButtonActive(boolean active) {
        btnDeleteLast.setEnabled(active);
        btnDeleteLast.setAlpha(active ? 1.0f : 0.35f);
    }

    private void refreshLiveLocationPill() {
        executor.execute(() -> {
            OfflineLocationSnapshot snap = locationEngine.captureBestLocationSnapshot();
            String label = buildCleanPhotoLabelSync(snap);

            mainHandler.post(() -> {
                if (!isShowingCapturedPhoto) {
                    tvOverlayPill.setText(label);
                }
            });
        });
    }

    private String buildCleanPhotoLabelSync(OfflineLocationSnapshot loc) {
        String timeStr = new SimpleDateFormat("HH:mm", Locale.getDefault()).format(new Date(loc.getTimestamp()));

        Double lat = loc.getLatitude();
        Double lon = loc.getLongitude();

        if (lat == null || lon == null) {
            return "📍 Đã định vị • " + timeStr;
        }

        if (locationEngine.hasStrongNetwork()) {
            String placeName = reverseGeocodeNameSync(lat, lon);
            if (placeName != null && !placeName.trim().isEmpty()) {
                return "📍 " + placeName + " • " + timeStr;
            }
        }

        String latDir = lat >= 0 ? "N" : "S";
        String lonDir = lon >= 0 ? "E" : "W";

        String coordText = String.format(
                Locale.US,
                "%.4f°%s, %.4f°%s",
                Math.abs(lat),
                latDir,
                Math.abs(lon),
                lonDir
        );

        return "📍 " + coordText + " • " + timeStr;
    }

    private String reverseGeocodeNameSync(double lat, double lon) {
        try {
            Geocoder geocoder = new Geocoder(this, Locale.getDefault());

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                CountDownLatch latch = new CountDownLatch(1);
                AtomicReference<String> resultRef = new AtomicReference<>(null);

                geocoder.getFromLocation(lat, lon, 1, addresses -> {
                    if (addresses != null && !addresses.isEmpty()) {
                        Address addr = addresses.get(0);
                        String name = addr.getSubAdminArea();
                        if (name == null) name = addr.getLocality();
                        if (name == null) name = addr.getAdminArea();
                        resultRef.set(name);
                    }
                    latch.countDown();
                });

                try {
                    latch.await(3, TimeUnit.SECONDS);
                } catch (InterruptedException ignored) {
                }
                return resultRef.get();

            } else {
                @SuppressWarnings("deprecation")
                List<Address> addresses = geocoder.getFromLocation(lat, lon, 1);
                if (addresses != null && !addresses.isEmpty()) {
                    Address addr = addresses.get(0);
                    String name = addr.getSubAdminArea();
                    if (name == null) name = addr.getLocality();
                    if (name == null) name = addr.getAdminArea();
                    return name;
                }
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    private void openPhotoGallery() {
        executor.execute(() -> {
            List<CaptureEntity> photos = storageManager.getAllSavedPhotos();

            mainHandler.post(() -> {
                rvGallery.setAdapter(new PhotoGalleryAdapter(photos));
                galleryOverlay.setVisibility(View.VISIBLE);
            });
        });
    }

    private boolean allPermissionsGranted() {
        for (String permission : requiredPermissions) {
            if (ContextCompat.checkSelfPermission(getBaseContext(), permission) != PackageManager.PERMISSION_GRANTED) {
                return false;
            }
        }
        return true;
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (locationEngine != null) {
            locationEngine.stopTracking();
        }
        executor.shutdown();
    }

    private static class PhotoGalleryAdapter extends RecyclerView.Adapter<PhotoGalleryAdapter.PhotoVH> {

        private final List<CaptureEntity> items;

        static class PhotoVH extends RecyclerView.ViewHolder {
            final FrameLayout container;
            final ImageView image;
            final TextView label;

            PhotoVH(FrameLayout container, ImageView image, TextView label) {
                super(container);
                this.container = container;
                this.image = image;
                this.label = label;
            }
        }

        PhotoGalleryAdapter(List<CaptureEntity> items) {
            this.items = items;
        }

        @NonNull
        @Override
        public PhotoVH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            android.content.Context context = parent.getContext();
            int size = (parent.getResources().getDisplayMetrics().widthPixels - 64) / 2;

            CardView card = new CardView(context);
            ViewGroup.MarginLayoutParams marginParams = new ViewGroup.MarginLayoutParams(size, size);
            marginParams.setMargins(8, 8, 8, 8);
            card.setLayoutParams(marginParams);
            card.setRadius(36f);
            card.setCardBackgroundColor(Color.parseColor("#1A1A1A"));

            FrameLayout frame = new FrameLayout(context);

            ImageView img = new ImageView(context);
            img.setLayoutParams(new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
            ));
            img.setScaleType(ImageView.ScaleType.CENTER_CROP);

            TextView tv = new TextView(context);
            FrameLayout.LayoutParams tvParams = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL
            );
            tvParams.bottomMargin = 16;
            tv.setLayoutParams(tvParams);
            tv.setBackgroundColor(Color.parseColor("#99000000"));
            tv.setTextColor(Color.WHITE);
            tv.setTextSize(11f);
            tv.setPadding(16, 6, 16, 6);

            frame.addView(img);
            frame.addView(tv);

            card.addView(frame);

            return new PhotoVH(frame, img, tv);
        }

        @Override
        public void onBindViewHolder(@NonNull PhotoVH holder, int position) {
            CaptureEntity item = items.get(position);

            holder.image.setImageBitmap(
                    BitmapFactory.decodeFile(item.getImagePath())
            );

            holder.label.setText(item.getPlaceLabel());
        }

        @Override
        public int getItemCount() {
            return items != null ? items.size() : 0;
        }
    }
}

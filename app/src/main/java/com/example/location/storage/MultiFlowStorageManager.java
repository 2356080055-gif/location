package com.example.location.storage;

import android.content.ContentValues;
import android.content.Context;
import android.net.Uri;
import android.os.Build;
import android.provider.MediaStore;

import androidx.exifinterface.media.ExifInterface;

import com.example.location.location.OfflineLocationSnapshot;
import com.google.gson.Gson;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;

public class MultiFlowStorageManager {

    private final Context context;
    private final Gson gson = new Gson();
    private final CaptureDao dao;

    public MultiFlowStorageManager(Context context) {
        this.context = context;
        this.dao = AppDatabase.get(context).captureDao();
    }

    public CaptureEntity saveCaptureAllFlows(
            File imageFile,
            OfflineLocationSnapshot loc,
            String placeLabel,
            boolean alsoExportToGallery
    ) {
        embedExifMetadata(imageFile, loc);

        String nameWithoutExt = getFileNameWithoutExtension(imageFile.getName());
        File sidecarFile = new File(imageFile.getParent(), nameWithoutExt + ".json");
        try (FileOutputStream out = new FileOutputStream(sidecarFile)) {
            out.write(gson.toJson(loc).getBytes());
        } catch (Exception ignored) {
        }

        String initialStatus = (loc.isTemporary() && loc.getRfFingerprint() != null)
                ? SyncStatus.PENDING_LOCATION_RESOLVE.name()
                : SyncStatus.PENDING_UPLOAD.name();

        CaptureEntity entity = new CaptureEntity(
                imageFile.getAbsolutePath(),
                sidecarFile.getAbsolutePath(),
                loc.getLatitude(),
                loc.getLongitude(),
                loc.getAccuracyMeters(),
                loc.getSource().name(),
                loc.isTemporary(),
                gson.toJson(loc.getRfFingerprint()),
                placeLabel,
                loc.getTimestamp(),
                initialStatus
        );

        long insertedId = dao.insert(entity);
        entity.setId(insertedId);

        if (alsoExportToGallery) {
            exportToMediaStore(imageFile);
        }

        return entity;
    }

    public List<CaptureEntity> getAllSavedPhotos() {
        List<CaptureEntity> all = dao.getAllCaptures();
        List<CaptureEntity> result = new ArrayList<>();
        if (all != null) {
            for (CaptureEntity entity : all) {
                if (entity.getImagePath() != null && new File(entity.getImagePath()).exists()) {
                    result.add(entity);
                }
            }
        }
        return result;
    }

    public void deleteCaptureCompletely(CaptureEntity entity) {
        if (entity == null) return;
        dao.deleteById(entity.getId());
        try {
            if (entity.getImagePath() != null) {
                File img = new File(entity.getImagePath());
                if (img.exists()) img.delete();
            }
            if (entity.getSidecarJsonPath() != null) {
                File sidecar = new File(entity.getSidecarJsonPath());
                if (sidecar.exists()) sidecar.delete();
            }
        } catch (Exception ignored) {
        }
    }

    private void embedExifMetadata(File file, OfflineLocationSnapshot loc) {
        try {
            ExifInterface exif = new ExifInterface(file.getAbsolutePath());
            if (loc.getLatitude() != null && loc.getLongitude() != null) {
                exif.setLatLong(loc.getLatitude(), loc.getLongitude());
            }
            exif.setAttribute(ExifInterface.TAG_USER_COMMENT, gson.toJson(loc));
            exif.saveAttributes();
        } catch (Exception ignored) {
        }
    }

    private void exportToMediaStore(File sourceFile) {
        try {
            ContentValues values = new ContentValues();
            values.put(MediaStore.Images.Media.DISPLAY_NAME, sourceFile.getName());
            values.put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg");
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                values.put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/LocketOffline");
            }

            Uri uri = context.getContentResolver().insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values);
            if (uri != null) {
                try (OutputStream out = context.getContentResolver().openOutputStream(uri);
                     InputStream in = new FileInputStream(sourceFile)) {
                    byte[] buffer = new byte[8192];
                    int len;
                    while ((len = in.read(buffer)) > 0) {
                        out.write(buffer, 0, len);
                    }
                }
            }
        } catch (Exception ignored) {
        }
    }

    private String getFileNameWithoutExtension(String fileName) {
        int dotIndex = fileName.lastIndexOf('.');
        return (dotIndex == -1) ? fileName : fileName.substring(0, dotIndex);
    }
}

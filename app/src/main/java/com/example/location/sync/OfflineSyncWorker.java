package com.example.location.sync;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.exifinterface.media.ExifInterface;
import androidx.work.BackoffPolicy;
import androidx.work.Constraints;
import androidx.work.ExistingWorkPolicy;
import androidx.work.NetworkType;
import androidx.work.OneTimeWorkRequest;

import androidx.work.WorkManager;
import androidx.work.Worker;
import androidx.work.WorkerParameters;

import com.example.location.storage.AppDatabase;
import com.example.location.storage.CaptureDao;
import com.example.location.storage.CaptureEntity;
import com.example.location.storage.SyncStatus;

import java.io.File;
import java.util.List;
import java.util.concurrent.TimeUnit;

public class OfflineSyncWorker extends Worker {

    public OfflineSyncWorker(@NonNull Context context, @NonNull WorkerParameters workerParams) {
        super(context, workerParams);
    }

    @NonNull
    @Override
    public Result doWork() {
        CaptureDao dao = AppDatabase.get(getApplicationContext()).captureDao();
        List<CaptureEntity> pendingItems = dao.getPendingCaptures();

        if (pendingItems != null) {
            for (CaptureEntity item : pendingItems) {
                try {
                    Double finalLat = item.getLatitude();
                    Double finalLon = item.getLongitude();

                    if (SyncStatus.PENDING_LOCATION_RESOLVE.name().equals(item.getSyncStatus())
                            && item.getRfFingerprintJson() != null) {
                        double[] resolved = resolveRfFingerprintViaApi(item.getRfFingerprintJson());
                        if (resolved != null && resolved.length >= 2) {
                            finalLat = resolved[0];
                            finalLon = resolved[1];
                            dao.updateResolvedLocation(item.getId(), finalLat, finalLon, SyncStatus.PENDING_UPLOAD.name());

                            File file = new File(item.getImagePath());
                            if (file.exists() && finalLat != null && finalLon != null) {
                                ExifInterface exif = new ExifInterface(file.getAbsolutePath());
                                exif.setLatLong(finalLat, finalLon);
                                exif.saveAttributes();
                            }
                        }
                    }

                    boolean uploaded = uploadPhotoToServer(new File(item.getImagePath()), finalLat, finalLon);
                    if (uploaded) {
                        dao.markSynced(item.getId());
                    } else {
                        return Result.retry();
                    }
                } catch (Exception e) {
                    return Result.retry();
                }
            }
        }
        return Result.success();
    }

    private double[] resolveRfFingerprintViaApi(String rfJson) {
        return null;
    }

    private boolean uploadPhotoToServer(File file, Double lat, Double lon) {
        return true;
    }

    public static void enqueueSync(Context context) {
        Constraints constraints = new Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build();

        OneTimeWorkRequest request = new OneTimeWorkRequest.Builder(OfflineSyncWorker.class)
                .setConstraints(constraints)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .build();

        WorkManager.getInstance(context).enqueueUniqueWork(
                "locket_offline_sync",
                ExistingWorkPolicy.KEEP,
                request
        );
    }
}

package com.example.location.sync

import android.content.Context
import androidx.exifinterface.media.ExifInterface
import androidx.work.*
import com.example.location.storage.AppDatabase
import com.example.location.storage.SyncStatus
import java.io.File
import java.util.concurrent.TimeUnit

class OfflineSyncWorker(appContext: Context, params: WorkerParameters) :
    CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val dao = AppDatabase.get(applicationContext).captureDao()
        val pendingItems = dao.getPendingCaptures()

        for (item in pendingItems) {
            try {
                var finalLat = item.latitude
                var finalLon = item.longitude

                if (item.syncStatus == SyncStatus.PENDING_LOCATION_RESOLVE.name && item.rfFingerprintJson != null) {
                    val resolved = resolveRfFingerprintViaApi(item.rfFingerprintJson)
                    if (resolved != null) {
                        finalLat = resolved.first
                        finalLon = resolved.second
                        dao.updateResolvedLocation(item.id, finalLat, finalLon, SyncStatus.PENDING_UPLOAD.name)

                        val file = File(item.imagePath)
                        if (file.exists()) {
                            val exif = ExifInterface(file.absolutePath)
                            exif.setLatLong(finalLat, finalLon)
                            exif.saveAttributes()
                        }
                    }
                }

                val uploaded = uploadPhotoToServer(File(item.imagePath), finalLat, finalLon)
                if (uploaded) {
                    dao.markSynced(item.id)
                } else {
                    return Result.retry()
                }
            } catch (e: Exception) {
                return Result.retry()
            }
        }
        return Result.success()
    }

    private suspend fun resolveRfFingerprintViaApi(rfJson: String): Pair<Double, Double>? {
        return null
    }

    private suspend fun uploadPhotoToServer(file: File, lat: Double?, lon: Double?): Boolean {
        return true
    }

    companion object {
        fun enqueueSync(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()

            val request = OneTimeWorkRequestBuilder<OfflineSyncWorker>()
                .setConstraints(constraints)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .build()

            WorkManager.getInstance(context).enqueueUniqueWork(
                "locket_offline_sync",
                ExistingWorkPolicy.KEEP,
                request
            )
        }
    }
}

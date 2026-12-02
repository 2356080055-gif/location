package com.example.location.storage

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.provider.MediaStore
import androidx.exifinterface.media.ExifInterface
import androidx.room.*
import com.example.location.location.OfflineLocationSnapshot
import com.google.gson.Gson
import java.io.File

enum class SyncStatus {
    PENDING_LOCATION_RESOLVE,
    PENDING_UPLOAD,
    SYNCED
}

@Entity(tableName = "captures")
data class CaptureEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val imagePath: String,
    val sidecarJsonPath: String,
    val latitude: Double?,
    val longitude: Double?,
    val accuracyMeters: Float,
    val locationSource: String,
    val isTemporaryLocation: Boolean,
    val rfFingerprintJson: String?,
    val placeLabel: String,
    val capturedAt: Long,
    val syncStatus: String
)

@Dao
interface CaptureDao {
    @Insert
    suspend fun insert(capture: CaptureEntity): Long

    @Query("SELECT * FROM captures ORDER BY capturedAt DESC")
    suspend fun getAllCaptures(): List<CaptureEntity>

    @Query("SELECT * FROM captures WHERE syncStatus != 'SYNCED' ORDER BY capturedAt ASC")
    suspend fun getPendingCaptures(): List<CaptureEntity>

    @Query("UPDATE captures SET latitude = :lat, longitude = :lon, isTemporaryLocation = 0, syncStatus = :status WHERE id = :id")
    suspend fun updateResolvedLocation(id: Long, lat: Double, lon: Double, status: String)

    @Query("UPDATE captures SET syncStatus = 'SYNCED' WHERE id = :id")
    suspend fun markSynced(id: Long)

    @Query("DELETE FROM captures WHERE id = :id")
    suspend fun deleteById(id: Long)
}

@Database(entities = [CaptureEntity::class], version = 2)
abstract class AppDatabase : RoomDatabase() {
    abstract fun captureDao(): CaptureDao

    companion object {
        @Volatile private var INSTANCE: AppDatabase? = null
        fun get(context: Context): AppDatabase = INSTANCE ?: synchronized(this) {
            Room.databaseBuilder(context.applicationContext, AppDatabase::class.java, "locket_offline.db")
                .fallbackToDestructiveMigration()
                .build().also { INSTANCE = it }
        }
    }
}

class MultiFlowStorageManager(private val context: Context) {
    private val gson = Gson()
    private val dao = AppDatabase.get(context).captureDao()

    suspend fun saveCaptureAllFlows(
        imageFile: File,
        loc: OfflineLocationSnapshot,
        placeLabel: String,
        alsoExportToGallery: Boolean = false
    ): CaptureEntity {
        embedExifMetadata(imageFile, loc)

        val sidecarFile = File(imageFile.parent, "${imageFile.nameWithoutExtension}.json")
        sidecarFile.writeText(gson.toJson(loc))

        val initialStatus = if (loc.isTemporary && loc.rfFingerprint != null) {
            SyncStatus.PENDING_LOCATION_RESOLVE.name
        } else {
            SyncStatus.PENDING_UPLOAD.name
        }

        val entity = CaptureEntity(
            imagePath = imageFile.absolutePath,
            sidecarJsonPath = sidecarFile.absolutePath,
            latitude = loc.latitude,
            longitude = loc.longitude,
            accuracyMeters = loc.accuracyMeters,
            locationSource = loc.source.name,
            isTemporaryLocation = loc.isTemporary,
            rfFingerprintJson = gson.toJson(loc.rfFingerprint),
            placeLabel = placeLabel,
            capturedAt = loc.timestamp,
            syncStatus = initialStatus
        )
        val insertedId = dao.insert(entity)

        if (alsoExportToGallery) {
            exportToMediaStore(imageFile)
        }

        return entity.copy(id = insertedId)
    }

    suspend fun getAllSavedPhotos(): List<CaptureEntity> {
        return dao.getAllCaptures().filter { File(it.imagePath).exists() }
    }

    suspend fun deleteCaptureCompletely(entity: CaptureEntity) {
        dao.deleteById(entity.id)
        try {
            val img = File(entity.imagePath)
            if (img.exists()) img.delete()
            val sidecar = File(entity.sidecarJsonPath)
            if (sidecar.exists()) sidecar.delete()
        } catch (_: Exception) {}
    }

    private fun embedExifMetadata(file: File, loc: OfflineLocationSnapshot) {
        val exif = ExifInterface(file.absolutePath)
        if (loc.latitude != null && loc.longitude != null) {
            exif.setLatLong(loc.latitude, loc.longitude)
        }
        exif.setAttribute(ExifInterface.TAG_USER_COMMENT, gson.toJson(loc))
        exif.saveAttributes()
    }

    private fun exportToMediaStore(sourceFile: File) {
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, sourceFile.name)
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/LocketOffline")
            }
        }
        val uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
        uri?.let {
            context.contentResolver.openOutputStream(it)?.use { out ->
                sourceFile.inputStream().use { input -> input.copyTo(out) }
            }
        }
    }
}

package com.example.location.storage;

import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.Query;

import java.util.List;

@Dao
public interface CaptureDao {

    @Insert
    long insert(CaptureEntity capture);

    @Query("SELECT * FROM captures ORDER BY capturedAt DESC")
    List<CaptureEntity> getAllCaptures();

    @Query("SELECT * FROM captures WHERE syncStatus != 'SYNCED' ORDER BY capturedAt ASC")
    List<CaptureEntity> getPendingCaptures();

    @Query("UPDATE captures SET latitude = :lat, longitude = :lon, isTemporaryLocation = 0, syncStatus = :status WHERE id = :id")
    void updateResolvedLocation(long id, Double lat, Double lon, String status);

    @Query("UPDATE captures SET syncStatus = 'SYNCED' WHERE id = :id")
    void markSynced(long id);

    @Query("DELETE FROM captures WHERE id = :id")
    void deleteById(long id);
}

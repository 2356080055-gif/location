package com.example.location.storage;

import androidx.room.Entity;
import androidx.room.Ignore;
import androidx.room.PrimaryKey;

@Entity(tableName = "captures")
public class CaptureEntity {
    @PrimaryKey(autoGenerate = true)
    private long id;
    private String imagePath;
    private String sidecarJsonPath;
    private Double latitude;
    private Double longitude;
    private float accuracyMeters;
    private String locationSource;
    private boolean isTemporaryLocation;
    private String rfFingerprintJson;
    private String placeLabel;
    private long capturedAt;
    private String syncStatus;

    public CaptureEntity() {
    }

    @Ignore
    public CaptureEntity(long id,
                         String imagePath,
                         String sidecarJsonPath,
                         Double latitude,
                         Double longitude,
                         float accuracyMeters,
                         String locationSource,
                         boolean isTemporaryLocation,
                         String rfFingerprintJson,
                         String placeLabel,
                         long capturedAt,
                         String syncStatus) {
        this.id = id;
        this.imagePath = imagePath;
        this.sidecarJsonPath = sidecarJsonPath;
        this.latitude = latitude;
        this.longitude = longitude;
        this.accuracyMeters = accuracyMeters;
        this.locationSource = locationSource;
        this.isTemporaryLocation = isTemporaryLocation;
        this.rfFingerprintJson = rfFingerprintJson;
        this.placeLabel = placeLabel;
        this.capturedAt = capturedAt;
        this.syncStatus = syncStatus;
    }

    @Ignore
    public CaptureEntity(String imagePath,
                         String sidecarJsonPath,
                         Double latitude,
                         Double longitude,
                         float accuracyMeters,
                         String locationSource,
                         boolean isTemporaryLocation,
                         String rfFingerprintJson,
                         String placeLabel,
                         long capturedAt,
                         String syncStatus) {
        this(0, imagePath, sidecarJsonPath, latitude, longitude, accuracyMeters, locationSource, isTemporaryLocation, rfFingerprintJson, placeLabel, capturedAt, syncStatus);
    }

    public long getId() {
        return id;
    }

    public void setId(long id) {
        this.id = id;
    }

    public String getImagePath() {
        return imagePath;
    }

    public void setImagePath(String imagePath) {
        this.imagePath = imagePath;
    }

    public String getSidecarJsonPath() {
        return sidecarJsonPath;
    }

    public void setSidecarJsonPath(String sidecarJsonPath) {
        this.sidecarJsonPath = sidecarJsonPath;
    }

    public Double getLatitude() {
        return latitude;
    }

    public void setLatitude(Double latitude) {
        this.latitude = latitude;
    }

    public Double getLongitude() {
        return longitude;
    }

    public void setLongitude(Double longitude) {
        this.longitude = longitude;
    }

    public float getAccuracyMeters() {
        return accuracyMeters;
    }

    public void setAccuracyMeters(float accuracyMeters) {
        this.accuracyMeters = accuracyMeters;
    }

    public String getLocationSource() {
        return locationSource;
    }

    public void setLocationSource(String locationSource) {
        this.locationSource = locationSource;
    }

    public boolean isTemporaryLocation() {
        return isTemporaryLocation;
    }

    public void setTemporaryLocation(boolean temporaryLocation) {
        isTemporaryLocation = temporaryLocation;
    }

    public String getRfFingerprintJson() {
        return rfFingerprintJson;
    }

    public void setRfFingerprintJson(String rfFingerprintJson) {
        this.rfFingerprintJson = rfFingerprintJson;
    }

    public String getPlaceLabel() {
        return placeLabel;
    }

    public void setPlaceLabel(String placeLabel) {
        this.placeLabel = placeLabel;
    }

    public long getCapturedAt() {
        return capturedAt;
    }

    public void setCapturedAt(long capturedAt) {
        this.capturedAt = capturedAt;
    }

    public String getSyncStatus() {
        return syncStatus;
    }

    public void setSyncStatus(String syncStatus) {
        this.syncStatus = syncStatus;
    }
}

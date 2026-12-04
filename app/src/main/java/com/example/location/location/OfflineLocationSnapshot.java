package com.example.location.location;

public class OfflineLocationSnapshot {
    private final Double latitude;
    private final Double longitude;
    private final float accuracyMeters;
    private final LocationSource source;
    private final boolean isTemporary;
    private final long timestamp;
    private final RfFingerprint rfFingerprint;
    private final int stepsSinceLastFix;

    public OfflineLocationSnapshot(Double latitude,
                                  Double longitude,
                                  float accuracyMeters,
                                  LocationSource source,
                                  boolean isTemporary,
                                  long timestamp,
                                  RfFingerprint rfFingerprint,
                                  int stepsSinceLastFix) {
        this.latitude = latitude;
        this.longitude = longitude;
        this.accuracyMeters = accuracyMeters;
        this.source = source;
        this.isTemporary = isTemporary;
        this.timestamp = timestamp;
        this.rfFingerprint = rfFingerprint;
        this.stepsSinceLastFix = stepsSinceLastFix;
    }

    public OfflineLocationSnapshot(Double latitude,
                                  Double longitude,
                                  float accuracyMeters,
                                  LocationSource source,
                                  boolean isTemporary,
                                  RfFingerprint rfFingerprint) {
        this(latitude, longitude, accuracyMeters, source, isTemporary, System.currentTimeMillis(), rfFingerprint, 0);
    }

    public OfflineLocationSnapshot(Double latitude,
                                  Double longitude,
                                  float accuracyMeters,
                                  LocationSource source,
                                  boolean isTemporary) {
        this(latitude, longitude, accuracyMeters, source, isTemporary, System.currentTimeMillis(), null, 0);
    }

    public Double getLatitude() {
        return latitude;
    }

    public Double getLongitude() {
        return longitude;
    }

    public float getAccuracyMeters() {
        return accuracyMeters;
    }

    public LocationSource getSource() {
        return source;
    }

    public boolean isTemporary() {
        return isTemporary;
    }

    public long getTimestamp() {
        return timestamp;
    }

    public RfFingerprint getRfFingerprint() {
        return rfFingerprint;
    }

    public int getStepsSinceLastFix() {
        return stepsSinceLastFix;
    }
}

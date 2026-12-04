package com.example.location.location;

import android.annotation.SuppressLint;
import android.content.Context;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;
import android.net.wifi.ScanResult;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.telephony.CellIdentityGsm;
import android.telephony.CellIdentityLte;
import android.telephony.CellIdentityNr;
import android.telephony.CellInfo;
import android.telephony.CellInfoGsm;
import android.telephony.CellInfoLte;
import android.telephony.CellInfoNr;
import android.telephony.TelephonyManager;

import androidx.annotation.NonNull;

import java.util.ArrayList;
import java.util.List;

public class OfflineLocationEngine implements SensorEventListener, LocationListener {

    private final Context context;
    private final LocationManager locationManager;
    private final SensorManager sensorManager;
    private final TelephonyManager telephonyManager;
    private final WifiManager wifiManager;

    private Location lastGnssLocation = null;
    private long lastGnssTimestamp = 0L;
    private Double pdrLat = null;
    private Double pdrLon = null;
    private int stepsSinceAnchor = 0;
    private float currentAzimuthRad = 0f;

    private static final double STEP_LENGTH_METERS = 0.72;
    private static final double EARTH_RADIUS_METERS = 6378137.0;

    public OfflineLocationEngine(Context context) {
        this.context = context;
        this.locationManager = (LocationManager) context.getSystemService(Context.LOCATION_SERVICE);
        this.sensorManager = (SensorManager) context.getSystemService(Context.SENSOR_SERVICE);
        this.telephonyManager = (TelephonyManager) context.getSystemService(Context.TELEPHONY_SERVICE);
        this.wifiManager = (WifiManager) context.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
    }

    @SuppressLint("MissingPermission")
    public void startTracking() {
        if (locationManager != null && locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
            locationManager.requestLocationUpdates(
                    LocationManager.GPS_PROVIDER, 2000L, 2f, this
            );
        }
        if (locationManager != null) {
            lastGnssLocation = locationManager.getLastKnownLocation(LocationManager.GPS_PROVIDER);
            if (lastGnssLocation != null) {
                pdrLat = lastGnssLocation.getLatitude();
                pdrLon = lastGnssLocation.getLongitude();
            }
        }

        if (sensorManager != null) {
            Sensor stepSensor = sensorManager.getDefaultSensor(Sensor.TYPE_STEP_DETECTOR);
            Sensor rotationSensor = sensorManager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR);

            if (stepSensor != null) {
                sensorManager.registerListener(this, stepSensor, SensorManager.SENSOR_DELAY_FASTEST);
            }
            if (rotationSensor != null) {
                sensorManager.registerListener(this, rotationSensor, SensorManager.SENSOR_DELAY_UI);
            }
        }
    }

    public void stopTracking() {
        if (locationManager != null) {
            locationManager.removeUpdates(this);
        }
        if (sensorManager != null) {
            sensorManager.unregisterListener(this);
        }
    }

    @Override
    public void onLocationChanged(@NonNull Location location) {
        lastGnssLocation = location;
        lastGnssTimestamp = System.currentTimeMillis();
        pdrLat = location.getLatitude();
        pdrLon = location.getLongitude();
        stepsSinceAnchor = 0;
    }

    @Override
    public void onSensorChanged(SensorEvent event) {
        if (event.sensor.getType() == Sensor.TYPE_ROTATION_VECTOR) {
            float[] rotationMatrix = new float[9];
            float[] orientation = new float[3];
            SensorManager.getRotationMatrixFromVector(rotationMatrix, event.values);
            SensorManager.getOrientation(rotationMatrix, orientation);
            currentAzimuthRad = orientation[0];
        } else if (event.sensor.getType() == Sensor.TYPE_STEP_DETECTOR) {
            if (pdrLat != null && pdrLon != null) {
                stepsSinceAnchor++;
                double dLat = (STEP_LENGTH_METERS * Math.cos(currentAzimuthRad)) / EARTH_RADIUS_METERS;
                double dLon = (STEP_LENGTH_METERS * Math.sin(currentAzimuthRad)) /
                        (EARTH_RADIUS_METERS * Math.cos(Math.toRadians(pdrLat)));
                pdrLat = pdrLat + Math.toDegrees(dLat);
                pdrLon = pdrLon + Math.toDegrees(dLon);
            }
        }
    }

    @Override
    public void onAccuracyChanged(Sensor sensor, int accuracy) {
    }

    public OfflineLocationSnapshot captureBestLocationSnapshot() {
        long now = System.currentTimeMillis();
        RfFingerprint rf = collectRfFingerprint();

        Location gnss = lastGnssLocation;
        if (gnss != null && (now - lastGnssTimestamp) < 15000L) {
            return new OfflineLocationSnapshot(
                    gnss.getLatitude(),
                    gnss.getLongitude(),
                    gnss.getAccuracy(),
                    LocationSource.GNSS_LIVE,
                    false,
                    now,
                    rf,
                    0
            );
        }

        if (pdrLat != null && pdrLon != null && stepsSinceAnchor > 0) {
            float estimatedDrift = (gnss != null ? gnss.getAccuracy() : 15f) + (stepsSinceAnchor * 0.15f);
            return new OfflineLocationSnapshot(
                    pdrLat,
                    pdrLon,
                    estimatedDrift,
                    LocationSource.PDR_ESTIMATED,
                    true,
                    now,
                    rf,
                    stepsSinceAnchor
            );
        }

        if (rf != null && (!rf.getCellTowers().isEmpty() || !rf.getWifiBssids().isEmpty())) {
            return new OfflineLocationSnapshot(
                    gnss != null ? gnss.getLatitude() : null,
                    gnss != null ? gnss.getLongitude() : null,
                    500f,
                    LocationSource.RF_FINGERPRINT_ONLY,
                    true,
                    now,
                    rf,
                    0
            );
        }

        return new OfflineLocationSnapshot(
                gnss != null ? gnss.getLatitude() : null,
                gnss != null ? gnss.getLongitude() : null,
                gnss != null ? gnss.getAccuracy() : -1f,
                LocationSource.LAST_KNOWN_CACHE,
                true,
                now,
                null,
                0
        );
    }

    @SuppressLint("MissingPermission")
    private RfFingerprint collectRfFingerprint() {
        List<String> cells = new ArrayList<>();
        try {
            if (telephonyManager != null && telephonyManager.getAllCellInfo() != null) {
                for (CellInfo info : telephonyManager.getAllCellInfo()) {
                    if (info instanceof CellInfoLte) {
                        CellIdentityLte id = ((CellInfoLte) info).getCellIdentity();
                        cells.add("LTE:" + getMcc(id) + ":" + getMnc(id) + ":" + id.getTac() + ":" + id.getCi() + ":" + ((CellInfoLte) info).getCellSignalStrength().getDbm());
                    } else if (info instanceof CellInfoGsm) {
                        CellIdentityGsm id = ((CellInfoGsm) info).getCellIdentity();
                        cells.add("GSM:" + getMcc(id) + ":" + getMnc(id) + ":" + id.getLac() + ":" + id.getCid() + ":" + ((CellInfoGsm) info).getCellSignalStrength().getDbm());
                    } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && info instanceof CellInfoNr) {
                        CellIdentityNr id = (CellIdentityNr) ((CellInfoNr) info).getCellIdentity();
                        cells.add("NR:" + id.getMccString() + ":" + id.getMncString() + ":" + id.getTac() + ":" + id.getNci() + ":" + ((CellInfoNr) info).getCellSignalStrength().getDbm());
                    }
                }
            }
        } catch (Exception ignored) {
        }

        List<String> wifis = new ArrayList<>();
        try {
            if (wifiManager != null && wifiManager.getScanResults() != null) {
                List<ScanResult> results = wifiManager.getScanResults();
                int count = Math.min(10, results.size());
                for (int i = 0; i < count; i++) {
                    ScanResult scan = results.get(i);
                    wifis.add(scan.BSSID + ":" + scan.level);
                }
            }
        } catch (Exception ignored) {
        }

        return new RfFingerprint(cells, wifis);
    }

    private String getMcc(CellIdentityLte id) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            return id.getMccString();
        } else {
            @SuppressWarnings("deprecation")
            int mcc = id.getMcc();
            return mcc != Integer.MAX_VALUE ? String.valueOf(mcc) : null;
        }
    }

    private String getMnc(CellIdentityLte id) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            return id.getMncString();
        } else {
            @SuppressWarnings("deprecation")
            int mnc = id.getMnc();
            return mnc != Integer.MAX_VALUE ? String.valueOf(mnc) : null;
        }
    }

    private String getMcc(CellIdentityGsm id) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            return id.getMccString();
        } else {
            @SuppressWarnings("deprecation")
            int mcc = id.getMcc();
            return mcc != Integer.MAX_VALUE ? String.valueOf(mcc) : null;
        }
    }

    private String getMnc(CellIdentityGsm id) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            return id.getMncString();
        } else {
            @SuppressWarnings("deprecation")
            int mnc = id.getMnc();
            return mnc != Integer.MAX_VALUE ? String.valueOf(mnc) : null;
        }
    }

    public boolean hasStrongNetwork() {
        if (context == null) return false;
        ConnectivityManager cm = (ConnectivityManager) context.getSystemService(Context.CONNECTIVITY_SERVICE);
        if (cm == null) return false;
        NetworkCapabilities caps = cm.getNetworkCapabilities(cm.getActiveNetwork());
        if (caps == null) return false;
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED);
    }
}

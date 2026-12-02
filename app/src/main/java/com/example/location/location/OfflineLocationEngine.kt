package com.example.location.location

import android.annotation.SuppressLint
import android.content.Context
import android.hardware.*
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.Build
import android.telephony.*
import kotlin.math.*

enum class LocationSource {
    GNSS_LIVE,
    PDR_ESTIMATED,
    RF_FINGERPRINT_ONLY,
    LAST_KNOWN_CACHE
}

data class RfFingerprint(
    val cellTowers: List<String>,
    val wifiBssids: List<String>
)

data class OfflineLocationSnapshot(
    val latitude: Double?,
    val longitude: Double?,
    val accuracyMeters: Float,
    val source: LocationSource,
    val isTemporary: Boolean,
    val timestamp: Long = System.currentTimeMillis(),
    val rfFingerprint: RfFingerprint? = null,
    val stepsSinceLastFix: Int = 0
)

class OfflineLocationEngine(private val context: Context) : SensorEventListener, LocationListener {

    private val locationManager = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val telephonyManager = context.getSystemService(Context.TELEPHONY_SERVICE) as TelephonyManager
    private val wifiManager = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager

    private var lastGnssLocation: Location? = null
    private var lastGnssTimestamp: Long = 0L
    private var pdrLat: Double? = null
    private var pdrLon: Double? = null
    private var stepsSinceAnchor: Int = 0
    private var currentAzimuthRad: Float = 0f

    private val stepLengthMeters = 0.72
    private val earthRadiusMeters = 6378137.0

    @SuppressLint("MissingPermission")
    fun startTracking() {
        if (locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
            locationManager.requestLocationUpdates(
                LocationManager.GPS_PROVIDER, 2000L, 2f, this
            )
        }
        lastGnssLocation = locationManager.getLastKnownLocation(LocationManager.GPS_PROVIDER)
        lastGnssLocation?.let {
            pdrLat = it.latitude
            pdrLon = it.longitude
        }

        val stepSensor = sensorManager.getDefaultSensor(Sensor.TYPE_STEP_DETECTOR)
        val rotationSensor = sensorManager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
        stepSensor?.let { sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_FASTEST) }
        rotationSensor?.let { sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_UI) }
    }

    fun stopTracking() {
        locationManager.removeUpdates(this)
        sensorManager.unregisterListener(this)
    }

    override fun onLocationChanged(location: Location) {
        lastGnssLocation = location
        lastGnssTimestamp = System.currentTimeMillis()
        pdrLat = location.latitude
        pdrLon = location.longitude
        stepsSinceAnchor = 0
    }

    override fun onSensorChanged(event: SensorEvent) {
        when (event.sensor.type) {
            Sensor.TYPE_ROTATION_VECTOR -> {
                val rotationMatrix = FloatArray(9)
                val orientation = FloatArray(3)
                SensorManager.getRotationMatrixFromVector(rotationMatrix, event.values)
                SensorManager.getOrientation(rotationMatrix, orientation)
                currentAzimuthRad = orientation[0]
            }
            Sensor.TYPE_STEP_DETECTOR -> {
                if (pdrLat != null && pdrLon != null) {
                    stepsSinceAnchor++
                    val dLat = (stepLengthMeters * cos(currentAzimuthRad.toDouble())) / earthRadiusMeters
                    val dLon = (stepLengthMeters * sin(currentAzimuthRad.toDouble())) /
                            (earthRadiusMeters * cos(Math.toRadians(pdrLat!!)))
                    pdrLat = pdrLat!! + Math.toDegrees(dLat)
                    pdrLon = pdrLon!! + Math.toDegrees(dLon)
                }
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    fun captureBestLocationSnapshot(): OfflineLocationSnapshot {
        val now = System.currentTimeMillis()
        val rf = collectRfFingerprint()

        val gnss = lastGnssLocation
        if (gnss != null && (now - lastGnssTimestamp) < 15_000L) {
            return OfflineLocationSnapshot(
                latitude = gnss.latitude,
                longitude = gnss.longitude,
                accuracyMeters = gnss.accuracy,
                source = LocationSource.GNSS_LIVE,
                isTemporary = false,
                rfFingerprint = rf
            )
        }

        if (pdrLat != null && pdrLon != null && stepsSinceAnchor > 0) {
            val estimatedDrift = (gnss?.accuracy ?: 15f) + (stepsSinceAnchor * 0.15f)
            return OfflineLocationSnapshot(
                latitude = pdrLat,
                longitude = pdrLon,
                accuracyMeters = estimatedDrift,
                source = LocationSource.PDR_ESTIMATED,
                isTemporary = true,
                rfFingerprint = rf,
                stepsSinceLastFix = stepsSinceAnchor
            )
        }

        if (rf.cellTowers.isNotEmpty() || rf.wifiBssids.isNotEmpty()) {
            return OfflineLocationSnapshot(
                latitude = gnss?.latitude,
                longitude = gnss?.longitude,
                accuracyMeters = 500f,
                source = LocationSource.RF_FINGERPRINT_ONLY,
                isTemporary = true,
                rfFingerprint = rf
            )
        }

        return OfflineLocationSnapshot(
            latitude = gnss?.latitude,
            longitude = gnss?.longitude,
            accuracyMeters = gnss?.accuracy ?: -1f,
            source = LocationSource.LAST_KNOWN_CACHE,
            isTemporary = true
        )
    }

    @SuppressLint("MissingPermission")
    private fun collectRfFingerprint(): RfFingerprint {
        val cells = mutableListOf<String>()
        try {
            telephonyManager.allCellInfo?.forEach { info ->
                when (info) {
                    is CellInfoLte -> {
                        val id = info.cellIdentity
                        cells.add("LTE:${id.mccString}:${id.mncString}:${id.tac}:${id.ci}:${info.cellSignalStrength.dbm}")
                    }
                    is CellInfoGsm -> {
                        val id = info.cellIdentity
                        cells.add("GSM:${id.mccString}:${id.mncString}:${id.lac}:${id.cid}:${info.cellSignalStrength.dbm}")
                    }
                    is CellInfoNr -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        val id = info.cellIdentity as CellIdentityNr
                        cells.add("NR:${id.mccString}:${id.mncString}:${id.tac}:${id.nci}:${info.cellSignalStrength.dbm}")
                    }
                }
            }
        } catch (_: Exception) {}

        val wifis = mutableListOf<String>()
        try {
            wifiManager.scanResults?.take(10)?.forEach { scan ->
                wifis.add("${scan.BSSID}:${scan.level}")
            }
        } catch (_: Exception) {}

        return RfFingerprint(cells, wifis)
    }

    fun hasStrongNetwork(): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
               caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }
}

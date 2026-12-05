package android.location

/**
 * `android.location.*`. Windows location needs the WinRT geolocator, which this build
 * does not bind; upstream's location offload already tolerates "no provider", so
 * [LocationManager] reports no provider and never delivers a fix. Geocoding returns
 * an empty list rather than failing.
 */
class Location(private val provider: String) {

    var latitude: Double = 0.0
    var longitude: Double = 0.0
    var altitude: Double = 0.0
    var accuracy: Float = 0f
    var time: Long = 0L
    var isFromMockProvider: Boolean = false

    fun getProvider(): String = provider
    fun getLatitude(): Double = latitude
    fun getLongitude(): Double = longitude
    fun getAltitude(): Double = altitude
    fun getAccuracy(): Float = accuracy
    fun getTime(): Long = time
    fun hasAccuracy(): Boolean = accuracy > 0
    fun distanceTo(dest: Location): Float {
        val results = FloatArray(1)
        android.location.Location.distanceBetween(latitude, longitude, dest.latitude, dest.longitude, results)
        return results[0]
    }

    override fun toString(): String = "Location($provider, $latitude, $longitude)"

    companion object {
        @JvmStatic
        fun distanceBetween(
            startLatitude: Double,
            startLongitude: Double,
            endLatitude: Double,
            endLongitude: Double,
            results: FloatArray,
        ) {
            val r = 6_371_000.0
            val dLat = Math.toRadians(endLatitude - startLatitude)
            val dLon = Math.toRadians(endLongitude - startLongitude)
            val a = Math.sin(dLat / 2) * Math.sin(dLat / 2) +
                Math.cos(Math.toRadians(startLatitude)) * Math.cos(Math.toRadians(endLatitude)) *
                Math.sin(dLon / 2) * Math.sin(dLon / 2)
            results[0] = (2 * r * Math.asin(Math.sqrt(a))).toFloat()
        }
    }
}

open class LocationManager {

    open fun isProviderEnabled(provider: String?): Boolean = false

    open fun isLocationEnabled(): Boolean = false

    open fun getLastKnownLocation(provider: String?): Location? = null

    open fun getAllProviders(): List<String> = emptyList()

    open fun getProviders(isEnabledOnly: Boolean): List<String> = emptyList()

    open fun getBestProvider(criteria: Any?, enabledOnly: Boolean): String? = null

    open fun requestLocationUpdates(provider: String?, minTimeMs: Long, minDistanceM: Float, listener: Any?) {}

    open fun removeUpdates(listener: Any?) {}

    open fun getProvider(provider: String?): Any? = null

    companion object {
        const val GPS_PROVIDER = "gps"
        const val NETWORK_PROVIDER = "network"
        const val PASSIVE_PROVIDER = "passive"
        const val FUSED_PROVIDER = "fused"
        const val KEY_LOCATION_CHANGED = "location"
    }
}

/** Reverse geocoding has no offline database on Windows; the list comes back empty. */
class Geocoder(private val context: android.content.Context?) {

    fun getFromLocation(latitude: Double, longitude: Double, maxResults: Int): List<Any> = emptyList()

    fun getFromLocationName(locationName: String?, maxResults: Int): List<Any> = emptyList()

    fun getFromLocationName(
        locationName: String?,
        maxResults: Int,
        lowerLeftLatitude: Double,
        lowerLeftLongitude: Double,
        upperRightLatitude: Double,
        upperRightLongitude: Double,
    ): List<Any> = emptyList()

    fun isPresent(): Boolean = false
}

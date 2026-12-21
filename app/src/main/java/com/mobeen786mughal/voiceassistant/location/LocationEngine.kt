package com.mobeen786mughal.voiceassistant.location

import android.annotation.SuppressLint
import android.content.Context
import android.location.Address
import android.location.Geocoder
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import com.mobeen786mughal.voiceassistant.brain.HttpClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import okhttp3.Request
import org.json.JSONObject
import java.net.URLEncoder
import java.util.Locale
import kotlin.math.roundToInt

data class NavStep(val instruction: String, val distanceMeters: Double, val lat: Double, val lon: Double)

class LocationEngine(private val context: Context) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val locationManager = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
    private var listener: LocationListener? = null

    @Volatile private var navSteps: List<NavStep> = emptyList()
    @Volatile private var currentStepIndex: Int = 0
    @Volatile private var navDestinationLat: Double? = null
    @Volatile private var navDestinationLon: Double? = null
    @Volatile private var lastSpokenStepIndex: Int = -1
    @Volatile private var navigationActive: Boolean = false

    var onGuidance: ((String) -> Unit)? = null

    fun stopNavigation() {
        navigationActive = false
        navSteps = emptyList()
        currentStepIndex = 0
        lastSpokenStepIndex = -1
        removeUpdates()
    }

    @SuppressLint("MissingPermission")
    private fun getBestLastKnown(): Location? {
        val providers = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER, LocationManager.PASSIVE_PROVIDER)
        var best: Location? = null
        for (p in providers) {
            try {
                val loc = locationManager.getLastKnownLocation(p)
                if (loc != null && (best == null || loc.time > best.time)) best = loc
            } catch (_: Exception) {}
        }
        return best
    }

    @SuppressLint("MissingPermission")
    private fun requestFreshLocation(callback: (Location?) -> Unit) {
        val last = getBestLastKnown()
        if (last != null) { callback(last); return }
        val provider = when {
            locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER) -> LocationManager.GPS_PROVIDER
            locationManager.isProviderEnabled(LocationManager.NETWORK_PROVIDER) -> LocationManager.NETWORK_PROVIDER
            else -> null
        }
        if (provider == null) { callback(null); return }

        var done = false
        val tempListener = object : LocationListener {
            override fun onLocationChanged(location: Location) {
                if (!done) {
                    done = true
                    try { locationManager.removeUpdates(this) } catch (_: Exception) {}
                    callback(location)
                }
            }
            override fun onProviderDisabled(provider: String) { if (!done) { done = true; callback(getBestLastKnown()) } }
            @Deprecated("Deprecated") override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
            override fun onProviderEnabled(provider: String) {}
        }
        try { locationManager.requestSingleUpdate(provider, tempListener, Looper.getMainLooper()) }
        catch (_: Exception) { callback(getBestLastKnown()); return }

        mainHandler.postDelayed({
            if (!done) {
                done = true
                try { locationManager.removeUpdates(tempListener) } catch (_: Exception) {}
                callback(getBestLastKnown())
            }
        }, 3500)
    }

    fun getWhereAmI(onResult: (String) -> Unit) {
        scope.launch {
            var loc: Location? = null
            val latch = java.util.concurrent.CountDownLatch(1)
            mainHandler.post { requestFreshLocation { loc = it; latch.countDown() } }
            latch.await()
            val location = loc
            if (location == null) {
                mainHandler.post { onResult("Location abhi available nahi hai. GPS on karo.") }
                return@launch
            }
            val readable = reverseGeocode(location.latitude, location.longitude)
            val acc = location.accuracy.roundToInt()
            val msg = "Aap abhi yahan hain: $readable. Coordinates: ${"%.5f".format(location.latitude)}, ${"%.5f".format(location.longitude)}, accuracy lagbhag $acc meter."
            mainHandler.post { onResult(msg) }
        }
    }

    fun startNavigation(destinationQuery: String, onResult: (String) -> Unit) {
        scope.launch {
            var startLoc = getBestLastKnown()
            if (startLoc == null) {
                val latch = java.util.concurrent.CountDownLatch(1)
                mainHandler.post { requestFreshLocation { startLoc = it; latch.countDown() } }
                latch.await()
            }
            val loc = startLoc
            if (loc == null) {
                mainHandler.post { onResult("Pehle GPS location chahiye. Location on karo.") }
                return@launch
            }
            val dest = forwardGeocode(destinationQuery)
            if (dest == null) {
                mainHandler.post { onResult("Destination nahi mila: $destinationQuery") }
                return@launch
            }
            val url = "https://router.project-osrm.org/route/v1/driving/${loc.longitude},${loc.latitude};${dest.second},${dest.first}?overview=false&steps=true"
            try {
                val req = Request.Builder().url(url).header("User-Agent", "MyraVoiceAssistant/3.2").build()
                val raw = HttpClient.client.newCall(req).execute().use { if (it.isSuccessful) it.body?.string().orEmpty() else "" }
                val route = JSONObject(raw).optJSONArray("routes")?.optJSONObject(0)
                if (route == null) { mainHandler.post { onResult("Route nahi mila.") }; return@launch }
                val distKm = route.optDouble("distance", 0.0) / 1000.0
                val durMin = route.optDouble("duration", 0.0) / 60.0
                val stepsJson = route.optJSONArray("legs")?.optJSONObject(0)?.optJSONArray("steps")
                val parsed = ArrayList<NavStep>()
                if (stepsJson != null) {
                    for (i in 0 until stepsJson.length()) {
                        val s = stepsJson.optJSONObject(i) ?: continue
                        val man = s.optJSONObject("maneuver")
                        val type = man?.optString("type").orEmpty()
                        val mod = man?.optString("modifier").orEmpty()
                        val road = s.optString("name").ifBlank { "road" }
                        val dist = s.optDouble("distance", 0.0)
                        val locArr = man?.optJSONArray("location")
                        val lon = locArr?.optDouble(0, dest.second) ?: dest.second
                        val lat = locArr?.optDouble(1, dest.first) ?: dest.first
                        val txt = buildInstruction(type, mod, road, dist)
                        parsed.add(NavStep(txt, dist, lat, lon))
                    }
                }
                navSteps = parsed
                currentStepIndex = 0
                lastSpokenStepIndex = -1
                navDestinationLat = dest.first
                navDestinationLon = dest.second
                navigationActive = true
                startContinuousUpdates()
                val summary = "Destination set: ${dest.third}. Total ${"%.1f".format(distKm)} km, lagbhag ${durMin.roundToInt()} minute. " +
                    if (parsed.isNotEmpty()) "Pehla step: ${parsed[0].instruction}" else "Chalna shuru karo."
                mainHandler.post { onResult(summary) }
            } catch (e: Exception) {
                mainHandler.post { onResult("Navigation error: ${e.localizedMessage}") }
            }
        }
    }

    private fun buildInstruction(type: String, modifier: String, road: String, distMeters: Double): String {
        val dStr = if (distMeters >= 1000) "${"%.1f".format(distMeters / 1000.0)} km" else "${distMeters.roundToInt()} meter"
        return when {
            type == "arrive" -> "Manzil par pohanch jayein"
            modifier.contains("left") -> "$dStr baad left turn lein, $road par"
            modifier.contains("right") -> "$dStr baad right turn lein, $road par"
            type == "roundabout" -> "$dStr baad roundabout se niklein"
            type == "merge" -> "$dStr baad $road par merge karein"
            else -> "Aage badhein $road par, $dStr"
        }
    }

    @SuppressLint("MissingPermission")
    private fun startContinuousUpdates() {
        removeUpdates()
        val provider = when {
            locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER) -> LocationManager.GPS_PROVIDER
            locationManager.isProviderEnabled(LocationManager.NETWORK_PROVIDER) -> LocationManager.NETWORK_PROVIDER
            else -> null
        } ?: return
        val l = object : LocationListener {
            override fun onLocationChanged(location: Location) { handleLocationUpdate(location) }
            @Deprecated("Deprecated") override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
            override fun onProviderEnabled(provider: String) {}
            override fun onProviderDisabled(provider: String) {}
        }
        listener = l
        try { locationManager.requestLocationUpdates(provider, 2500L, 4f, l, Looper.getMainLooper()) } catch (_: Exception) {}
    }

    private fun removeUpdates() {
        listener?.let { try { locationManager.removeUpdates(it) } catch (_: Exception) {} }
        listener = null
    }

    private fun handleLocationUpdate(loc: Location) {
        if (!navigationActive) return
        val steps = navSteps
        val dLat = navDestinationLat
        val dLon = navDestinationLon
        if (dLat != null && dLon != null) {
            val distArr = FloatArray(1)
            Location.distanceBetween(loc.latitude, loc.longitude, dLat, dLon, distArr)
            if (distArr[0] < 35f) {
                navigationActive = false
                removeUpdates()
                onGuidance?.invoke("Aap manzil par pohanch gaye hain.")
                return
            }
        }
        if (steps.isEmpty() || currentStepIndex >= steps.size) return
        val step = steps[currentStepIndex]
        val res = FloatArray(1)
        Location.distanceBetween(loc.latitude, loc.longitude, step.lat, step.lon, res)
        val dist = res[0]
        if (lastSpokenStepIndex != currentStepIndex && dist < 120f) {
            lastSpokenStepIndex = currentStepIndex
            onGuidance?.invoke("Ab: ${step.instruction}")
            if (dist < 25f && currentStepIndex < steps.size - 1) currentStepIndex++
        } else if (dist < 20f && currentStepIndex < steps.size - 1) {
            currentStepIndex++
            lastSpokenStepIndex = currentStepIndex
            onGuidance?.invoke("Agla step: ${steps[currentStepIndex].instruction}")
        }
    }

    private suspend fun reverseGeocode(lat: Double, lon: Double): String {
        try {
            val url = "https://nominatim.openstreetmap.org/reverse?format=jsonv2&lat=$lat&lon=$lon&zoom=18&addressdetails=1"
            val req = Request.Builder().url(url).header("User-Agent", "MyraVoiceAssistant/3.2").build()
            val raw = HttpClient.client.newCall(req).execute().use { if (it.isSuccessful) it.body?.string() else null }
            if (!raw.isNullOrBlank()) {
                val obj = JSONObject(raw)
                val addr = obj.optJSONObject("address")
                if (addr != null) {
                    val parts = listOf(
                        addr.optString("road"),
                        addr.optString("neighbourhood").ifBlank { addr.optString("suburb") },
                        addr.optString("city").ifBlank { addr.optString("town") }.ifBlank { addr.optString("village") },
                        addr.optString("state"),
                        addr.optString("postcode"),
                        addr.optString("country")
                    ).filter { it.isNotBlank() }.distinct()
                    if (parts.isNotEmpty()) return parts.joinToString(", ")
                }
                val disp = obj.optString("display_name")
                if (disp.isNotBlank()) return disp
            }
        } catch (_: Exception) {}
        return try {
            @Suppress("DEPRECATION")
            val list = Geocoder(context, Locale.getDefault()).getFromLocation(lat, lon, 1)
            val a: Address? = list?.firstOrNull()
            if (a != null) listOfNotNull(a.thoroughfare, a.subLocality ?: a.locality, a.adminArea, a.postalCode, a.countryName).distinct().joinToString(", ") else "Unknown location"
        } catch (_: Exception) { "Unknown location" }
    }

    private suspend fun forwardGeocode(query: String): Triple<Double, Double, String>? {
        return try {
            val encoded = URLEncoder.encode(query, "UTF-8")
            val url = "https://nominatim.openstreetmap.org/search?format=jsonv2&q=$encoded&limit=1"
            val req = Request.Builder().url(url).header("User-Agent", "MyraVoiceAssistant/3.2").build()
            val raw = HttpClient.client.newCall(req).execute().use { if (it.isSuccessful) it.body?.string() else null }
            if (raw.isNullOrBlank()) return null
            val arr = JSONObject("{\"a\":$raw}").optJSONArray("a") ?: return null
            val first = arr.optJSONObject(0) ?: return null
            val lat = first.optString("lat").toDoubleOrNull() ?: return null
            val lon = first.optString("lon").toDoubleOrNull() ?: return null
            val name = first.optString("display_name").ifBlank { query }
            Triple(lat, lon, name)
        } catch (_: Exception) { null }
    }
}

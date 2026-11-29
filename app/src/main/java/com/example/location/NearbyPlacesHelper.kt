package com.example.location

import com.example.BuildConfig
import com.example.domain.model.NearbyPlaceItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL

enum class NearbyDiscoveryCategory(
    val label: String,
    val placesTypes: List<String>,
    val mapsQuery: String
) {
    PARKS("Parks", listOf("park"), "parks near me"),
    RUNNING_TRACKS("Running Tracks", listOf("athletic_field", "park"), "running tracks near me"),
    SPORTS_CENTRES("Sports Centres", listOf("sports_complex", "gym"), "sports centres near me"),
    LIBRARIES("Libraries", listOf("library"), "public libraries near me"),
    EDUCATIONAL_CENTRES("Educational Centres", listOf("university", "school"), "educational centres near me")
}

sealed interface NearbyDiscoveryResult {
    data class Success(val category: NearbyDiscoveryCategory, val places: List<NearbyPlaceItem>) : NearbyDiscoveryResult
    data class ApiUnavailable(val category: NearbyDiscoveryCategory, val reason: String) : NearbyDiscoveryResult
}

/**
 * Queries Google Places API (New) searchNearby when MAPS_API_KEY is configured,
 * and returns a transparent ApiUnavailable state when the key is missing or Places API is not enabled
 * so the UI can cleanly offer direct Google Maps external discovery without fabricating places.
 */
object NearbyPlacesHelper {

    fun isMapsKeyConfigured(): Boolean {
        val key = BuildConfig.MAPS_API_KEY
        return key.isNotBlank() && key != "YOUR_GOOGLE_MAPS_API_KEY"
    }

    suspend fun searchNearby(
        lat: Double,
        lng: Double,
        category: NearbyDiscoveryCategory,
        radiusMeters: Double = 5000.0
    ): NearbyDiscoveryResult = withContext(Dispatchers.IO) {
        if (!isMapsKeyConfigured()) {
            return@withContext NearbyDiscoveryResult.ApiUnavailable(
                category = category,
                reason = "Add MAPS_API_KEY in the AI Studio Secrets panel (with Places API enabled) to list nearby ${category.label.lowercase()} in-app, or open directly in Google Maps."
            )
        }

        var conn: HttpURLConnection? = null
        try {
            val url = URL("https://places.googleapis.com/v1/places:searchNearby")
            conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 10_000
                readTimeout = 10_000
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                setRequestProperty("X-Goog-Api-Key", BuildConfig.MAPS_API_KEY)
                setRequestProperty("X-Goog-FieldMask", "places.id,places.displayName,places.formattedAddress,places.location")
            }

            val payload = JSONObject().apply {
                put("includedTypes", JSONArray(category.placesTypes))
                put("maxResultCount", 8)
                put("locationRestriction", JSONObject().apply {
                    put("circle", JSONObject().apply {
                        put("center", JSONObject().apply {
                            put("latitude", lat)
                            put("longitude", lng)
                        })
                        put("radius", radiusMeters)
                    })
                })
            }

            OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { writer ->
                writer.write(payload.toString())
                writer.flush()
            }

            val statusCode = conn.responseCode
            val stream = if (statusCode in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.let { s ->
                BufferedReader(InputStreamReader(s, Charsets.UTF_8)).use { it.readText() }
            }.orEmpty()

            if (statusCode !in 200..299) {
                return@withContext NearbyDiscoveryResult.ApiUnavailable(
                    category = category,
                    reason = "Places API returned HTTP $statusCode. Ensure Places API (New) is enabled for your MAPS_API_KEY, or search directly in Google Maps."
                )
            }

            val json = JSONObject(body)
            val placesArr = json.optJSONArray("places") ?: JSONArray()
            val results = mutableListOf<NearbyPlaceItem>()
            for (i in 0 until placesArr.length()) {
                val obj = placesArr.optJSONObject(i) ?: continue
                val loc = obj.optJSONObject("location") ?: continue
                val pLat = loc.optDouble("latitude", Double.NaN)
                val pLng = loc.optDouble("longitude", Double.NaN)
                if (pLat.isNaN() || pLng.isNaN()) continue
                val displayName = obj.optJSONObject("displayName")?.optString("text").orEmpty().ifBlank { category.label }
                val address = obj.optString("formattedAddress", "")
                val id = obj.optString("id", "${category.name}_$i")
                results.add(
                    NearbyPlaceItem(
                        id = id,
                        name = displayName,
                        category = category.label,
                        address = address,
                        lat = pLat,
                        lng = pLng
                    )
                )
            }
            NearbyDiscoveryResult.Success(category = category, places = results)
        } catch (e: Exception) {
            NearbyDiscoveryResult.ApiUnavailable(
                category = category,
                reason = "Could not query Places service (${e.localizedMessage ?: "network error"}). You can still open nearby ${category.label.lowercase()} in Google Maps."
            )
        } finally {
            conn?.disconnect()
        }
    }
}

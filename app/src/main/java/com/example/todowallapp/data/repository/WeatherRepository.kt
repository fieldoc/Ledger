package com.example.todowallapp.data.repository

import android.content.Context
import android.util.Log
import androidx.core.content.edit
import com.example.todowallapp.data.model.WeatherCondition
import com.example.todowallapp.security.WeatherKeyStore
import com.example.todowallapp.util.suspendRunCatching
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

class WeatherRepository(
    private val context: Context,
    private val keyStore: WeatherKeyStore
) {
    private val prefs by lazy {
        context.getSharedPreferences("weather_cache", Context.MODE_PRIVATE)
    }

    /**
     * Returns an 8-day forecast map. Uses cache if fresh (< 3 hours old).
     * Returns empty map if no API key or location configured, or on error.
     */
    suspend fun getForecast(): Map<LocalDate, WeatherCondition> {
        val apiKey = keyStore.getApiKey()
        if (apiKey == null) {
            Log.d(TAG, "No API key configured — skipping weather fetch")
            return emptyMap()
        }
        val location = keyStore.getLocation()
        if (location == null) {
            Log.d(TAG, "No location configured — skipping weather fetch")
            return emptyMap()
        }

        // Check cache
        val cached = loadCache()
        if (cached != null) {
            Log.d(TAG, "Using cached forecast (${cached.size} days)")
            return cached
        }

        // Fetch from API
        return withContext(Dispatchers.IO) {
            suspendRunCatching { fetchAndCache(apiKey, location) }.getOrElse {
                Log.w(TAG, "Weather fetch failed: ${it.describe(apiKey)}")
                emptyMap()
            }
        }
    }

    /** Geocodes [location], fetches the forecast and caches it. Empty if geocoding finds nothing. */
    private suspend fun fetchAndCache(apiKey: String, location: String): Map<LocalDate, WeatherCondition> {
        val coords = geocodeCity(apiKey, location)
        if (coords == null) {
            Log.w(TAG, "Geocode failed for '$location' — no coordinates returned")
            return emptyMap()
        }
        Log.d(TAG, "Geocoded '$location' → (${coords.first}, ${coords.second})")

        val forecast = fetchForecast(apiKey, coords.first, coords.second)
        if (forecast.isNotEmpty()) {
            saveCache(forecast)
            Log.d(TAG, "Fetched forecast: ${forecast.size} days")
        } else {
            Log.w(TAG, "Forecast fetch returned empty map")
        }
        return forecast
    }

    data class CitySuggestion(val name: String, val state: String?, val country: String)

    /**
     * Search for city names via OWM Geocoding API. Returns up to 5 suggestions.
     * Returns empty list if no API key or on error.
     */
    suspend fun searchCities(query: String): List<CitySuggestion> {
        if (query.length < 2) return emptyList()
        val apiKey = keyStore.getApiKey() ?: return emptyList()
        return withContext(Dispatchers.IO) {
            suspendRunCatching {
                val encoded = URLEncoder.encode(query, "UTF-8")
                val url = URL("https://api.openweathermap.org/geo/1.0/direct?q=$encoded&limit=5&appid=$apiKey")
                val connection = url.openConnection() as HttpURLConnection
                connection.connectTimeout = 5_000
                connection.readTimeout = 5_000
                try {
                    val response = connection.inputStream.bufferedReader().readText()
                    val array = JSONArray(response)
                    buildList {
                        for (i in 0 until array.length()) {
                            val obj = array.getJSONObject(i)
                            add(CitySuggestion(
                                name = obj.getString("name"),
                                state = obj.optString("state", "").takeIf { it.isNotEmpty() },
                                country = obj.getString("country")
                            ))
                        }
                    }
                } finally {
                    connection.disconnect()
                }
            }.getOrElse {
                Log.w(TAG, "City search failed: ${it.describe(apiKey)}")
                emptyList()
            }
        }
    }

    private fun geocodeCity(apiKey: String, city: String): Pair<Double, Double>? {
        val encodedCity = URLEncoder.encode(city, "UTF-8")
        val url = URL("https://api.openweathermap.org/geo/1.0/direct?q=$encodedCity&limit=1&appid=$apiKey")
        val connection = url.openConnection() as HttpURLConnection
        connection.connectTimeout = 10_000
        connection.readTimeout = 10_000
        return try {
            val response = connection.inputStream.bufferedReader().readText()
            val array = JSONArray(response)
            if (array.length() == 0) return null
            val first = array.getJSONObject(0)
            first.getDouble("lat") to first.getDouble("lon")
        } finally {
            connection.disconnect()
        }
    }

    /**
     * Tries OneCall 3.0 first (paid), then falls back to free 2.5 forecast API.
     */
    private suspend fun fetchForecast(apiKey: String, lat: Double, lon: Double): Map<LocalDate, WeatherCondition> {
        // Try OneCall 3.0 first
        val oneCallResult = tryOneCall3(apiKey, lat, lon)
        if (oneCallResult != null) return oneCallResult

        // Fall back to free 2.5 forecast API
        return tryForecast25(apiKey, lat, lon)
    }

    /**
     * OneCall 3.0 — requires paid subscription. Returns null on auth/HTTP failure.
     */
    private suspend fun tryOneCall3(apiKey: String, lat: Double, lon: Double): Map<LocalDate, WeatherCondition>? {
        val url = URL(
            "https://api.openweathermap.org/data/3.0/onecall?lat=$lat&lon=$lon&exclude=minutely,hourly,alerts&units=metric&appid=$apiKey"
        )
        val connection = url.openConnection() as HttpURLConnection
        connection.connectTimeout = 10_000
        connection.readTimeout = 10_000
        return try {
            suspendRunCatching {
                val code = connection.responseCode
                if (code != 200) {
                    Log.d(TAG, "OneCall 3.0 returned HTTP $code — falling back to 2.5")
                    null
                } else {
                    val response = connection.inputStream.bufferedReader().readText()
                    parseOneCallResponse(response)
                }
            }.getOrElse {
                Log.d(TAG, "OneCall 3.0 failed: ${it.describe(apiKey)} — falling back to 2.5")
                null
            }
        } finally {
            connection.disconnect()
        }
    }

    /**
     * Free 2.5 forecast API — 5-day / 3-hour forecast, grouped to daily.
     */
    private suspend fun tryForecast25(apiKey: String, lat: Double, lon: Double): Map<LocalDate, WeatherCondition> {
        val url = URL(
            "https://api.openweathermap.org/data/2.5/forecast?lat=$lat&lon=$lon&units=metric&appid=$apiKey"
        )
        val connection = url.openConnection() as HttpURLConnection
        connection.connectTimeout = 10_000
        connection.readTimeout = 10_000
        return try {
            suspendRunCatching {
                val code = connection.responseCode
                if (code != 200) {
                    val errorBody = connection.errorStream?.bufferedReader()?.readText() ?: "no body"
                    Log.w(TAG, "Forecast 2.5 returned HTTP $code: $errorBody")
                    emptyMap()
                } else {
                    val response = connection.inputStream.bufferedReader().readText()
                    parseForecast25Response(response)
                }
            }.getOrElse {
                Log.w(TAG, "Forecast 2.5 failed: ${it.describe(apiKey)}")
                emptyMap()
            }
        } finally {
            connection.disconnect()
        }
    }

    /** Non-suspend parsing of our own cache, so the catch-all cannot swallow a cancellation. */
    private fun loadCache(): Map<LocalDate, WeatherCondition>? {
        val cacheTime = prefs.getLong("cache_time", 0L)
        val threeHoursAgo = System.currentTimeMillis() - 3 * 60 * 60 * 1000
        if (cacheTime < threeHoursAgo) return null

        val raw = prefs.getString("cache_data", null) ?: return null
        return try {
            val json = JSONObject(raw)
            buildMap {
                json.keys().forEach { key ->
                    val date = LocalDate.parse(key)
                    val condition = WeatherCondition.valueOf(json.getString(key))
                    put(date, condition)
                }
            }
        } catch (e: Exception) {
            // A corrupt or outdated cache just means we refetch.
            null
        }
    }

    private fun saveCache(forecast: Map<LocalDate, WeatherCondition>) {
        val json = JSONObject()
        forecast.forEach { (date, condition) ->
            json.put(date.toString(), condition.name)
        }
        prefs.edit {
            putString("cache_data", json.toString())
            putLong("cache_time", System.currentTimeMillis())
        }
    }

    /** Exception text with the API key removed: failed requests put the full URL, key included, in the message. */
    private fun Throwable.describe(apiKey: String): String =
        "${javaClass.simpleName}: ${message?.replace(apiKey, "***")}"

    companion object {
        private const val TAG = "WeatherRepository"
    }
}

/** One forecast data point: when it applies (epoch seconds) and its OpenWeatherMap condition id. */
internal data class OwmForecastEntry(val epochSeconds: Long, val conditionCode: Int)

internal fun parseOneCallResponse(
    response: String,
    zone: ZoneId = ZoneId.systemDefault()
): Map<LocalDate, WeatherCondition> {
    val daily = JSONObject(response).getJSONArray("daily")
    return oneCallConditions(daily.toForecastEntries(), zone)
}

internal fun parseForecast25Response(
    response: String,
    zone: ZoneId = ZoneId.systemDefault()
): Map<LocalDate, WeatherCondition> {
    val list = JSONObject(response).getJSONArray("list")
    return dominantDailyConditions(list.toForecastEntries(), zone)
}

private fun JSONArray.toForecastEntries(): List<OwmForecastEntry> =
    (0 until length()).map { i ->
        val entry = getJSONObject(i)
        OwmForecastEntry(
            epochSeconds = entry.getLong("dt"),
            conditionCode = entry.getJSONArray("weather").getJSONObject(0).getInt("id")
        )
    }

/**
 * Maps OneCall 3.0 `daily` entries to one condition per day. Each entry is already a whole day,
 * so a later entry for the same local date replaces an earlier one.
 */
internal fun oneCallConditions(
    entries: List<OwmForecastEntry>,
    zone: ZoneId = ZoneId.systemDefault()
): Map<LocalDate, WeatherCondition> = buildMap {
    entries.forEach { put(it.localDate(zone), WeatherCondition.fromOwmCode(it.conditionCode)) }
}

/**
 * The 2.5 forecast returns 3-hour intervals over 5 days.
 * We pick the most frequent condition per day (mode) to get a daily summary.
 * On a tie the condition seen first that day wins.
 */
internal fun dominantDailyConditions(
    entries: List<OwmForecastEntry>,
    zone: ZoneId = ZoneId.systemDefault()
): Map<LocalDate, WeatherCondition> =
    entries
        .groupBy({ it.localDate(zone) }, { it.conditionCode })
        .mapValues { (_, codes) ->
            val dominantCode = codes.groupingBy { it }.eachCount().maxBy { it.value }.key
            WeatherCondition.fromOwmCode(dominantCode)
        }

private fun OwmForecastEntry.localDate(zone: ZoneId): LocalDate =
    Instant.ofEpochSecond(epochSeconds).atZone(zone).toLocalDate()

package com.example.todowallapp.data.repository

import com.example.todowallapp.data.model.WeatherCondition
import org.json.JSONException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

/**
 * Pins how OpenWeatherMap forecast entries become one [WeatherCondition] per day.
 *
 * The JSON tests run against the real org.json (a test dependency), because android.jar only has
 * stubs that throw in plain unit tests.
 */
class WeatherParsingTest {

    private val utc = ZoneOffset.UTC
    private val mar15 = LocalDate.of(2026, 3, 15)
    private val mar16 = LocalDate.of(2026, 3, 16)
    private val mar17 = LocalDate.of(2026, 3, 17)

    // 12:00 UTC on 15, 16 and 17 March 2026.
    private val mar15Noon = 1773576000L
    private val mar16Noon = 1773662400L
    private val mar17Noon = 1773748800L

    private fun entry(epochSeconds: Long, code: Int) = OwmForecastEntry(epochSeconds, code)

    @Test
    fun `OneCall JSON response is parsed into one condition per day`() {
        val json = """
            {"lat": 48.4, "lon": -123.4, "timezone": "America/Vancouver",
             "daily": [
               {"dt": $mar15Noon, "temp": {"day": 9.5}, "weather": [{"id": 800, "main": "Clear"}]},
               {"dt": $mar16Noon, "temp": {"day": 7.1}, "weather": [{"id": 502, "main": "Rain"}, {"id": 701}]}
             ]}
        """.trimIndent()

        assertEquals(
            mapOf(mar15 to WeatherCondition.CLEAR, mar16 to WeatherCondition.RAIN),
            parseOneCallResponse(json, utc)
        )
    }

    @Test
    fun `forecast 2_5 JSON response is reduced to the dominant condition per day`() {
        val json = """
            {"cod": "200", "cnt": 3,
             "list": [
               {"dt": ${mar15Noon - 3 * 3600}, "main": {"temp": 6.0}, "weather": [{"id": 500}]},
               {"dt": $mar15Noon, "main": {"temp": 8.0}, "weather": [{"id": 804}]},
               {"dt": ${mar15Noon + 3 * 3600}, "main": {"temp": 7.0}, "weather": [{"id": 804}]}
             ],
             "city": {"name": "Victoria"}}
        """.trimIndent()

        assertEquals(mapOf(mar15 to WeatherCondition.CLOUDY), parseForecast25Response(json, utc))
    }

    @Test
    fun `JSON response without the expected array fails`() {
        assertThrows(JSONException::class.java) { parseOneCallResponse("""{"cod": 401}""", utc) }
        assertThrows(JSONException::class.java) { parseForecast25Response("not json", utc) }
    }

    @Test
    fun `OneCall maps each daily entry to its date and condition`() {
        val result = oneCallConditions(listOf(entry(mar15Noon, 800), entry(mar16Noon, 502)), utc)

        assertEquals(mapOf(mar15 to WeatherCondition.CLEAR, mar16 to WeatherCondition.RAIN), result)
    }

    @Test
    fun `OneCall lets a later entry for the same date replace an earlier one`() {
        val result = oneCallConditions(listOf(entry(mar15Noon, 800), entry(mar15Noon + 60, 601)), utc)

        assertEquals(mapOf(mar15 to WeatherCondition.SNOW), result)
    }

    @Test
    fun `forecast 2_5 picks the most frequent condition of each day`() {
        val result = dominantDailyConditions(
            listOf(
                entry(mar15Noon - 12 * 3600, 500),
                entry(mar15Noon - 9 * 3600, 804),
                entry(mar15Noon, 804),
                entry(mar16Noon, 600)
            ),
            utc
        )

        assertEquals(mapOf(mar15 to WeatherCondition.CLOUDY, mar16 to WeatherCondition.SNOW), result)
    }

    @Test
    fun `forecast 2_5 breaks a tie with the condition seen first that day`() {
        val result = dominantDailyConditions(listOf(entry(mar17Noon, 200), entry(mar17Noon + 3 * 3600, 800)), utc)

        assertEquals(mapOf(mar17 to WeatherCondition.STORM), result)
    }

    @Test
    fun `entries are grouped by the date in the given zone`() {
        // 23:30 UTC on 15 March is already 16 March at UTC+2.
        val lateEvening = listOf(entry(mar15Noon + 11 * 3600 + 30 * 60, 800))

        assertEquals(setOf(mar15), dominantDailyConditions(lateEvening, utc).keys)
        assertEquals(setOf(mar16), dominantDailyConditions(lateEvening, ZoneOffset.ofHours(2)).keys)
    }

    @Test
    fun `no entries give an empty map`() {
        assertEquals(emptyMap<LocalDate, WeatherCondition>(), dominantDailyConditions(emptyList(), utc))
        assertEquals(emptyMap<LocalDate, WeatherCondition>(), oneCallConditions(emptyList(), utc))
    }

    @Test
    fun `condition codes map to the simplified conditions`() {
        assertEquals(WeatherCondition.STORM, WeatherCondition.fromOwmCode(211))
        assertEquals(WeatherCondition.RAIN, WeatherCondition.fromOwmCode(301))
        assertEquals(WeatherCondition.RAIN, WeatherCondition.fromOwmCode(521))
        assertEquals(WeatherCondition.SNOW, WeatherCondition.fromOwmCode(616))
        assertEquals(WeatherCondition.CLOUDY, WeatherCondition.fromOwmCode(741))
        assertEquals(WeatherCondition.STORM, WeatherCondition.fromOwmCode(781))
        assertEquals(WeatherCondition.CLEAR, WeatherCondition.fromOwmCode(800))
        assertEquals(WeatherCondition.PARTLY_CLOUDY, WeatherCondition.fromOwmCode(801))
        assertEquals(WeatherCondition.CLOUDY, WeatherCondition.fromOwmCode(804))
        assertEquals(WeatherCondition.PARTLY_CLOUDY, WeatherCondition.fromOwmCode(999))
    }
}

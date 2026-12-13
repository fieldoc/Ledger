package com.example.todowallapp.data.model

import androidx.compose.ui.graphics.Color

/**
 * Weather for a calendar day.
 *
 * The tints are opaque, very quiet shifts of the calendar page colour (`surfaceBackground`:
 * `#15110F` dark, `#F4EEEB` light, the same as the tasks page), a hint of the day's weather rather
 * than a coloured block. Dark tints sit a touch lighter than the page. In light theme clear and
 * snow sit a touch lighter and cloud, rain and storm a touch darker, all within 1.14:1 of the
 * page. Every tint keeps primary text above 13:1 and the calendar's muted text above 5:1, and
 * none of them is coral, amber or the today marker's blush fill.
 *
 * The icon itself is drawn in the UI layer (`WeatherCondition.iconVector()` in
 * `ui/components/CalendarMonthView.kt`) as a monochrome Material icon tinted with a text colour.
 * [icon] is a plain-text fallback only.
 */
enum class WeatherCondition(
    val lightTintColor: Color,
    val darkTintColor: Color,
    val icon: String
) {
    CLEAR(Color(0xFFFAF1E1), Color(0xFF221A11), "Sun"),            // warm cream / warm umber
    PARTLY_CLOUDY(Color.Transparent, Color.Transparent, "Partly cloudy"), // no tint (neutral default)
    CLOUDY(Color(0xFFEFEAE8), Color(0xFF1B1816), "Cloud"),         // warm grey, barely off the page
    RAIN(Color(0xFFF0E7E5), Color(0xFF1D1817), "Rain"),            // warm taupe
    SNOW(Color(0xFFFAF7F6), Color(0xFF231F1E), "Snow"),            // lightest warm shift
    STORM(Color(0xFFEADFD9), Color(0xFF251B17), "Storm");          // deepest warm shift

    /** Theme-aware tint, drawn as the day's cell or column background. */
    fun tintColor(isDark: Boolean): Color = if (isDark) darkTintColor else lightTintColor

    @Deprecated("Use tintColor(isDark) for theme-aware tinting", ReplaceWith("tintColor(isDark)"))
    val tintColor: Color get() = lightTintColor

    companion object {
        /**
         * Map OpenWeatherMap condition codes to our simplified enum.
         * See: https://openweathermap.org/weather-conditions
         */
        fun fromOwmCode(code: Int): WeatherCondition = when (code) {
            in 200..299 -> STORM        // Thunderstorm
            in 300..399 -> RAIN         // Drizzle
            in 500..599 -> RAIN         // Rain
            in 600..699 -> SNOW         // Snow
            in 700..762 -> CLOUDY       // Atmosphere (mist, fog, haze)
            771, 781 -> STORM           // Squall, tornado
            800 -> CLEAR                // Clear sky
            801 -> PARTLY_CLOUDY        // Few clouds
            in 802..804 -> CLOUDY       // Scattered/broken/overcast clouds
            else -> PARTLY_CLOUDY
        }
    }
}

package com.example.todowallapp.data.model

import androidx.compose.ui.graphics.Color

/**
 * Weather for a calendar day.
 *
 * The tints are opaque, very quiet shifts of the calendar page colour (`surfaceBlack`: `#0A0A0A`
 * dark, `#E6DFDB` light), a hint of the day's weather rather than a coloured block. Light theme
 * tints sit slightly lighter than the page so they read as a soft raised surface, never as a
 * disabled grey. Every tint keeps primary text above 12:1 and the calendar's muted text above
 * 4.5:1, and none of them is coral, amber or the today marker's blush fill.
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
    CLEAR(Color(0xFFF3EADB), Color(0xFF1E1810), "Sun"),            // warm cream / warm umber
    PARTLY_CLOUDY(Color.Transparent, Color.Transparent, "Partly cloudy"), // no tint (neutral default)
    CLOUDY(Color(0xFFECE6E3), Color(0xFF161413), "Cloud"),         // warm grey, barely off the page
    RAIN(Color(0xFFEBE2E0), Color(0xFF1B1716), "Rain"),            // warm taupe
    SNOW(Color(0xFFF5F1EF), Color(0xFF201C1B), "Snow"),            // lightest warm shift
    STORM(Color(0xFFE2D6D0), Color(0xFF1F1714), "Storm");          // deepest warm shift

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

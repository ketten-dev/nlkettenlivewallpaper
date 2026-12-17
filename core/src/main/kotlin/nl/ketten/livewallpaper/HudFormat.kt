package nl.ketten.livewallpaper

import java.time.LocalDate
import java.time.LocalTime
import java.util.Locale

/** HUD texts (SDD §3.2, REQ-10). Pure functions, called only when a value changes, never per frame. */
object HudFormat {
    private val MONTHS_NL = arrayOf("JAN", "FEB", "MRT", "APR", "MEI", "JUN", "JUL", "AUG", "SEP", "OKT", "NOV", "DEC")
    private val MONTHS_EN = arrayOf("JAN", "FEB", "MAR", "APR", "MAY", "JUN", "JUL", "AUG", "SEP", "OCT", "NOV", "DEC")

    /** "HH:mm", 24-hour. */
    fun time(t: LocalTime): String = String.format(Locale.ROOT, "%02d:%02d", t.hour, t.minute)

    /** "17 MRT 2026" when the app language is Dutch, "17 MAR 2026" for every other language. */
    fun date(d: LocalDate, languageCode: String): String {
        val months = if (languageCode.equals("nl", ignoreCase = true)) MONTHS_NL else MONTHS_EN
        return "${d.dayOfMonth} ${months[d.monthValue - 1]} ${d.year}"
    }

    /** "BAT 73%", or "BAT --%" when unknown (-1, or anything outside 0..100). */
    fun battery(percent: Int): String = if (percent in 0..100) "BAT $percent%" else "BAT --%"
}

package nl.ketten.livewallpaper

import java.time.LocalDate
import java.time.LocalTime
import kotlin.test.Test
import kotlin.test.assertEquals

/** REQ-10: HUD formats. */
class HudFormatTest {
    @Test fun timeIs24HourWithLeadingZeros() {
        assertEquals("00:00", HudFormat.time(LocalTime.of(0, 0)))
        assertEquals("07:05", HudFormat.time(LocalTime.of(7, 5)))
        assertEquals("13:30", HudFormat.time(LocalTime.of(13, 30)))
        assertEquals("23:59", HudFormat.time(LocalTime.of(23, 59)))
    }

    @Test fun dateUsesDutchMonthsForDutch() {
        assertEquals("17 MRT 2026", HudFormat.date(LocalDate.of(2026, 3, 17), "nl"))
        assertEquals("1 MEI 2026", HudFormat.date(LocalDate.of(2026, 5, 1), "nl"))
        assertEquals("31 OKT 2026", HudFormat.date(LocalDate.of(2026, 10, 31), "NL"))
    }

    @Test fun dateUsesEnglishMonthsForEveryOtherLanguage() {
        assertEquals("17 MAR 2026", HudFormat.date(LocalDate.of(2026, 3, 17), "en"))
        assertEquals("1 MAY 2026", HudFormat.date(LocalDate.of(2026, 5, 1), "de"))
        assertEquals("31 OCT 2026", HudFormat.date(LocalDate.of(2026, 10, 31), "zh"))
    }

    @Test fun allTwelveMonths() {
        val nl = (1..12).map { HudFormat.date(LocalDate.of(2026, it, 1), "nl").split(" ")[1] }
        val en = (1..12).map { HudFormat.date(LocalDate.of(2026, it, 1), "en").split(" ")[1] }
        assertEquals("JAN FEB MRT APR MEI JUN JUL AUG SEP OKT NOV DEC", nl.joinToString(" "))
        assertEquals("JAN FEB MAR APR MAY JUN JUL AUG SEP OCT NOV DEC", en.joinToString(" "))
    }

    @Test fun battery() {
        assertEquals("BAT 73%", HudFormat.battery(73))
        assertEquals("BAT 0%", HudFormat.battery(0))
        assertEquals("BAT 100%", HudFormat.battery(100))
        assertEquals("BAT --%", HudFormat.battery(-1))
        assertEquals("BAT --%", HudFormat.battery(101))
    }
}

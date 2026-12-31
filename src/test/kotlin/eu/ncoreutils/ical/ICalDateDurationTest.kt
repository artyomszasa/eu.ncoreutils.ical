package eu.ncoreutils.ical

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.GregorianCalendar
import java.util.TimeZone

/** [ICalValueParser.parseDate] / [ICalValueParser.parseDuration] and the [DateValue] packing. */
class ICalDateDurationTest {

    private val HOUR = 3_600_000L
    private val DAY = 24 * HOUR

    /** Deterministic zones: floating times are New York, only Europe/Budapest is a known TZID. */
    private val provider = object : TimeZoneProvider {
        override val utc: TimeZone = TimeZone.getTimeZone("UTC")
        override val defaultTimeZone: TimeZone = TimeZone.getTimeZone("America/New_York")
        override fun findTimeZone(id: String): TimeZone? =
            if (id == "Europe/Budapest") TimeZone.getTimeZone(id) else null
    }

    private val parser = ICalValueParser(provider)

    private fun millis(zone: String, year: Int, month: Int, day: Int, hour: Int = 0, minute: Int = 0, second: Int = 0) =
        GregorianCalendar(TimeZone.getTimeZone(zone)).apply {
            clear()
            set(year, month - 1, day, hour, minute, second)
        }.timeInMillis

    private fun date(raw: String, value: String? = null, tzid: String? = null) = parser.parseDate(raw, value, tzid)

    private fun assertDate(expectedMillis: Long, expectedDateOnly: Boolean, actual: DateValue) {
        assertTrue("value expected", actual.isPresent)
        assertEquals(expectedMillis, actual.millis)
        assertEquals(expectedDateOnly, actual.isDateOnly)
    }

    private fun assertNoDate(actual: DateValue) = assertFalse("no value expected, got $actual", actual.isPresent)

    // ----- date-time forms -----

    @Test
    fun utcDateTime() = assertDate(millis("UTC", 2026, 12, 24, 10, 30, 15), false, date("20261224T103015Z"))

    @Test
    fun utcDateTimeWithoutSeconds() = assertDate(millis("UTC", 2026, 12, 24, 10, 30), false, date("20261224T1030Z"))

    @Test
    fun lowercaseMarkers() = assertDate(millis("UTC", 2026, 12, 24, 10, 30, 15), false, date("20261224t103015z"))

    @Test
    fun floatingUsesDefaultTimeZone() =
        assertDate(millis("America/New_York", 2026, 12, 24, 10), false, date("20261224T100000"))

    @Test
    fun knownTzid() =
        assertDate(millis("Europe/Budapest", 2026, 12, 24, 18), false, date("20261224T180000", tzid = "Europe/Budapest"))

    @Test
    fun unknownTzidFallsBackToDefault() =
        assertDate(millis("America/New_York", 2026, 12, 24, 18), false, date("20261224T180000", tzid = "Custom Zone"))

    @Test
    fun utcMarkerWinsOverTzid() =
        assertDate(millis("UTC", 2026, 12, 24, 18), false, date("20261224T180000Z", tzid = "Europe/Budapest"))

    @Test
    fun leapSecondIsAccepted() = assertTrue(date("20261231T235960Z").isPresent)

    // ----- date forms -----

    @Test
    fun dateIsUtcMidnight() = assertDate(millis("UTC", 2026, 12, 24), true, date("20261224"))

    @Test
    fun valueDateUsesTheFirstEightCharacters() {
        for (raw in listOf("20261224", "20261224T100000", "20261224T100000Z", "202612245")) {
            assertDate(millis("UTC", 2026, 12, 24), true, date(raw, value = "DATE"))
        }
    }

    @Test
    fun valueDateIsCaseInsensitive() = assertDate(millis("UTC", 2026, 12, 24), true, date("20261224", value = "date"))

    @Test
    fun valueDateTimeDoesNotForceADate() =
        assertDate(millis("UTC", 2026, 12, 24, 10), false, date("20261224T100000Z", value = "DATE-TIME"))

    // ----- rejected values -----

    @Test
    fun invalidValuesAreEmpty() {
        for (raw in listOf(
            "", "Z", "2026122", "2026-12-24", "20261224Z", "20261224T10Z", "20261224T10301Z", "20261224T1030151Z",
            "20261224X100000", "2026122aT100000", "20261324T100000", "20261232T100000", "20261224T240000",
            "20261224T106000", "20261224T100061", "20261200", "20260024",
        )) {
            assertNoDate(date(raw))
        }
    }

    @Test
    fun dayMustExistInTheMonth() {
        for (raw in listOf("20260229", "20250229", "21000229", "19000229", "20260230", "20260431", "20260631",
            "20260931", "20261131", "20260229T100000Z")) {
            assertNoDate(date(raw))
        }
        assertDate(millis("UTC", 2028, 2, 29), true, date("20280229"))
        assertDate(millis("UTC", 2000, 2, 29), true, date("20000229"))
        assertDate(millis("UTC", 2028, 2, 29, 10), false, date("20280229T100000Z"))
        for ((month, last) in listOf(1 to 31, 3 to 31, 4 to 30, 5 to 31, 6 to 30, 7 to 31, 8 to 31, 9 to 30,
            10 to 31, 11 to 30, 12 to 31)) {
            assertDate(millis("UTC", 2026, month, last), true, date("2026%02d%02d".format(month, last)))
        }
    }

    /** Proleptic Gregorian: no Julian dates and no missing days around the 1582 switch. */
    @Test
    fun oldDatesAreGregorian() {
        fun iso(year: Int, month: Int, day: Int) =
            java.time.LocalDate.of(year, month, day).atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toEpochMilli()
        assertDate(iso(1000, 1, 1), true, date("10000101"))
        assertDate(iso(1582, 10, 10), true, date("15821010"))
        assertDate(iso(1582, 10, 4), true, date("15821004"))
        assertDate(iso(1, 1, 1), true, date("00010101"))
        assertDate(iso(1600, 2, 29), true, date("16000229"))
        assertNoDate(date("15000229")) // leap year in Julian, not in Gregorian
        assertDate(iso(1000, 1, 1) + 10 * HOUR, false, date("10000101T100000Z"))
    }

    @Test
    fun leapSecondRollsIntoTheNextMinute() =
        assertDate(millis("UTC", 2027, 1, 1), false, date("20261231T235960Z"))

    @Test
    fun shortValueDateIsEmpty() = assertNoDate(date("2026122", value = "DATE"))

    @Test
    fun companionUsesTheDefaultProvider() =
        assertDate(millis("UTC", 2026, 12, 24, 10), false, ICalValueParser.parseDate("20261224T100000Z", null, null))

    // ----- DateValue packing -----

    @Test
    fun dateValueKeepsNegativeMillis() {
        val before1970 = millis("UTC", 1900, 1, 1)
        assertDate(before1970, true, DateValue.of(before1970, true))
        assertDate(-1L, false, DateValue.of(-1L, false))
    }

    @Test
    fun emptyDateValueThrowsOnAccess() {
        assertFalse(DateValue.EMPTY.isPresent)
        assertThrows(NoSuchElementException::class.java) { DateValue.EMPTY.millis }
        assertThrows(NoSuchElementException::class.java) { DateValue.EMPTY.isDateOnly }
    }

    @Test
    fun dateValueRejectsMillisOutsideItsRange() {
        assertThrows(IllegalArgumentException::class.java) { DateValue.of(Long.MAX_VALUE, false) }
        assertThrows(IllegalArgumentException::class.java) { DateValue.of(Long.MIN_VALUE, false) }
    }

    // ----- durations -----

    private fun duration(raw: String) = ICalValueParser.parseDuration(raw)

    @Test
    fun durations() {
        assertEquals(DAY, duration("P1D").value)
        assertEquals(14 * DAY, duration("P2W").value)
        assertEquals(HOUR + 30 * 60_000L, duration("PT1H30M").value)
        assertEquals(DAY + 2 * HOUR + 3 * 60_000L + 4_000L, duration("P1DT2H3M4S").value)
        assertEquals(-30 * 60_000L, duration("-PT30M").value)
        assertEquals(7 * DAY, duration("+P1W").value)
        assertEquals(0L, duration("PT0S").value)
    }

    @Test
    fun durationFromABuilder() = assertEquals(HOUR, ICalValueParser.parseDuration(StringBuilder("PT1H")).value)

    @Test
    fun invalidDurationsAreEmpty() {
        for (raw in listOf("", "P", "+", "-", "+P", "-P", "P1", "P1H", "PT1D", "PTT1H", "-+P1D", "1D", "p1d", "P1X")) {
            assertFalse(raw, duration(raw).isPresent)
        }
    }

    /**
     * Current (inherited) behaviour, not RFC 5545: a `T` without any time element after it is accepted. The RFC
     * requires at least one of H, M or S after `T`.
     */
    @Test
    fun emptyTimePartIsAccepted() {
        assertEquals(0L, duration("PT").value)
        assertEquals(0L, duration("-PT").value)
        assertEquals(DAY, duration("P1DT").value)
    }

    /** Documented leniency: weeks mixed with other units, any order, repeated units. */
    @Test
    fun lenientUnitCombinationsAreSummed() {
        assertEquals(9 * DAY, duration("P1W2D").value)
        assertEquals(HOUR + 1_000L, duration("PT1S1H").value)
        assertEquals(2 * DAY, duration("P1D1D").value)
    }

    @Test
    fun instanceParseDurationMatchesCompanion() = assertEquals(duration("P1DT1H").value, parser.parseDuration("P1DT1H").value)
}

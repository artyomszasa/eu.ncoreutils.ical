package eu.ncoreutils.ical

import java.util.TimeZone

/**
 * An abstraction of handling time zones when parsing ICAL date/time values. Useful for testing, providing
 * platform specific implementation and/or optimized solution when needed without modifying the parsing logic.
 */
interface TimeZoneProvider {
    /**
     * Returns zone of UTC date-times (`Z` suffix) and of dates (`VALUE=DATE`). The returned object is not adjusted by
     * the library thus unless modified somewhere else can be treated as an immutable value.
     */
    val utc: TimeZone

    /**
     * Zone of floating date-times: no `Z` suffix and no TZID, or a TZID [findTimeZone] does not know (e.g. a custom
     * VTIMEZONE name). Read once per such value, so it may change between calls.
     */
    val defaultTimeZone: TimeZone

    /**
     * The zone for a TZID parameter value, or `null` if the id is unknown (then [defaultTimeZone] is used). The
     * returned object is not adjusted by the library thus unless modified somewhere else can be treated as an
     * immutable value.
     */
    fun findTimeZone(id: String): TimeZone?
}

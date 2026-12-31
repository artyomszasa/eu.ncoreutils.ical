package eu.ncoreutils.ical

import java.util.Date
import java.util.GregorianCalendar
import java.util.TimeZone

/**
 * Provides helpers for parsing ICAL values.
 */
class ICalValueParser(val timeZoneProvider: TimeZoneProvider) {

    /**
     * Provides default, platform agnostic implementation of [TimeZoneProvider].
     */
    object DefaultTimeZoneProvider : TimeZoneProvider {
        private val UTC: TimeZone = TimeZone.getTimeZone("UTC")

        override val utc get() = UTC

        /** The JVM default zone, read on every access so a later `TimeZone.setDefault` is honoured. */
        override val defaultTimeZone: TimeZone get() = TimeZone.getDefault()

        override fun findTimeZone(id: String): TimeZone? =
            TimeZone.getTimeZone(id).takeIf { it.id == id || id == "GMT" }
    }

    /**
     * Shared by all conversions (guarded by `synchronized`). Pure (proleptic) Gregorian, as RFC 5545 requires:
     * without changing [GregorianCalendar.setGregorianChange] dates before 1582-10-15 would use the Julian calendar.
     */
    private val calendar = GregorianCalendar(timeZoneProvider.utc).apply { gregorianChange = Date(Long.MIN_VALUE) }

    @Suppress("NOTHING_TO_INLINE")
    private inline fun a2n(ch: Char): OptionalUInt  {
        val digit = ch.code.toUInt() - 48u // '0'
        return if (digit <= 9u) OptionalUInt(digit) else OptionalUInt.EMPTY
    }

    @Suppress("NOTHING_TO_INLINE")
    private inline fun num2(raw: CharSequence, offset: Int): OptionalUInt {
        if (raw.length < offset + 2) {
            return OptionalUInt.EMPTY
        }
        a2n(raw[offset]).ifPresent { n0 ->
            a2n(raw[offset + 1]).ifPresent {
                return OptionalUInt(n0 * 10u + it)
            }
        }
        return OptionalUInt.EMPTY
    }

    @Suppress("NOTHING_TO_INLINE")
    private inline fun num4(raw: CharSequence, offset: Int): OptionalUInt {
        if (raw.length < offset + 4) {
            return OptionalUInt.EMPTY
        }
        a2n(raw[offset]).ifPresent { n0 ->
            a2n(raw[offset + 1]).ifPresent { n1 ->
                a2n(raw[offset + 2]).ifPresent { n2 ->
                    a2n(raw[offset + 3]).ifPresent {
                        return OptionalUInt(n0 * 1000u + n1 * 100u + n2 * 10u + it)
                    }
                }
            }
        }
        return OptionalUInt.EMPTY
    }

    private fun toMillis(raw: CharSequence, hour: UInt, minute: UInt, second: UInt, timeZone: TimeZone): OptionalLong {
        num4(raw, 0).ifPresent { year ->
            num2(raw, 4).ifPresent { month ->
                num2(raw, 6).ifPresent { day ->
                    // NOTE: isValidDayOfMonth return false also for invalid months
                    if (!isValidDayOfMonth(year, month, day) || hour > 23u || minute > 59u || second > 60u) {
                        return OptionalLong.EMPTY
                    }
                    synchronized(calendar) {
                        calendar.timeZone = timeZone
                        calendar.clear()
                        calendar.set(year.toInt(), (month - 1u).toInt(), day.toInt(), hour.toInt(), minute.toInt(), second.toInt())
                        return OptionalLong(calendar.timeInMillis)
                    }
                }
            }
        }
        return OptionalLong.EMPTY
    }

    /**
     * Parses an RFC 5545 DATE (3.3.4) or DATE-TIME (3.3.5) value. Returns [DateValue.EMPTY] when the value cannot be
     * parsed. [raw] is used as given (it is not trimmed).
     *
     * **Date** (`yyyyMMdd`): used when [valueParameter] is `DATE` (case-insensitive) or [raw] is exactly 8
     * characters long. The result is midnight in [TimeZoneProvider.utc], with [DateValue.isDateOnly] set. With
     * `VALUE=DATE` only the first 8 characters are read, so `20261224T100000Z` gives the date 2026-12-24.
     *
     * **Date-time** (`yyyyMMdd'T'HHmmss`, optionally followed by `Z`): used otherwise, whatever other value
     * [valueParameter] has. The zone is chosen as follows:
     * - `Z` suffix: [TimeZoneProvider.utc] ([tzidParameter] is ignored);
     * - [tzidParameter] known by [TimeZoneProvider.findTimeZone]: that zone;
     * - no TZID, or an unknown one (e.g. a custom VTIMEZONE name): [TimeZoneProvider.defaultTimeZone], i.e. the value
     *   is treated as floating local time.
     *
     * The fields are validated: month 1..12, day within the month (leap years included), hour 0..23, minute 0..59,
     * second 0..60. The proleptic Gregorian calendar is used for every year (no Julian dates before 1582).
     *
     * **More lenient than the RFC:**
     * - the `T` and `Z` markers are case-insensitive (the RFC allows this as well, see RFC 5234 §2.3);
     * - the seconds may be omitted (`yyyyMMdd'T'HHmm`, then 0);
     * - a leap second (`60`) is accepted but cannot be represented, so it becomes the first second of the next
     *   minute (`20261231T235960Z` is `2027-01-01T00:00:00Z`).
     *
     * Thread-safe: the calendar used for the conversion is shared and guarded by `synchronized`.
     */
    fun parseDate(raw: CharSequence, valueParameter: String?, tzidParameter: String?): DateValue {
        val isDateOnly = valueParameter.equals("DATE", ignoreCase = true) || raw.length == 8
        if (isDateOnly) {
            if (raw.length < 8) {
                return DateValue.EMPTY
            }
            toMillis(raw, 0u, 0u, 0u, timeZoneProvider.utc).ifPresent { return DateValue.of(it, true) }
            return DateValue.EMPTY
        }
        val isUtc = raw.endsWith('Z', ignoreCase = true)
        // Length without the trailing 'Z': the 'Z' stays in [raw] but is never read, because every field below lies
        // within the first [length] characters.
        val length = if (isUtc) raw.length - 1 else raw.length
        // yyyyMMdd'T'HHmm[ss]
        if ((length != 15 && length != 13) || raw[8] != 'T' && raw[8] != 't') {
            return DateValue.EMPTY
        }
        num2(raw, 9).ifPresent { hour ->
            num2(raw, 11).ifPresent { minute ->
                val sec = if (length == 15) num2(raw, 13) else OptionalUInt(0u)
                sec.ifPresent { second ->
                    val timeZone = when {
                        isUtc -> timeZoneProvider.utc
                        // Unknown ids (e.g. custom VTIMEZONE names) --> treat as floating local time.
                        else -> tzidParameter?.let { timeZoneProvider.findTimeZone(it) } ?: timeZoneProvider.defaultTimeZone
                    }
                    toMillis(raw, hour, minute, second, timeZone).ifPresent { return DateValue.of(it, false) }
                    return DateValue.EMPTY
                }
            }
        }
        return DateValue.EMPTY
    }

    /** Same as the companion's [ICalValueParser.Companion.parseDuration]; see there for the accepted syntax. */
    fun parseDuration(raw: CharSequence): OptionalLong = ICalValueParser.parseDuration(raw)

    companion object {
        private const val HOUR = 3_600_000L
        private const val DAY = 24 * HOUR

        private val default = ICalValueParser(DefaultTimeZoneProvider)

        /**
         * Whether [ch] occurs in this sequence. Unlike the builtin `contains(Char)` that does some allocation in
         * `indexOfAny(charArrayOf(ch))` for non-[String] receivers, this function never allocates anything.
         */
        private fun CharSequence.containsChar(ch: Char): Boolean {
            @Suppress("ReplaceManualRangeWithIndicesCalls")
            for (i in 0..<length) {
                if (this[i] == ch) {
                    return true
                }
            }
            return false
        }

        private fun isValidDayOfMonth(year: UInt, month: UInt, day: UInt): Boolean {
            if (day < 1u) {
                return false
            }
            return when (month) {
                1u, 3u, 5u, 7u, 8u, 10u, 12u -> day <= 31u
                4u, 6u, 9u, 11u -> day <= 30u
                2u -> day <= (if ((year % 4u == 0u && year % 100u != 0u) || (year % 400u == 0u)) 29u else 28u)
                else -> false
            }
        }

        /**
         * Gets the default implementation of the ICalValueParser (that uses [DefaultTimeZoneProvider]).
         *
         * All static calls go through the default implementation.
         */
        fun getDefault() = default

        /** The instance [ICalValueParser.parseDate] of [getDefault]; see there for the accepted syntax. */
        fun parseDate(raw: CharSequence, valueParameter: String?, tzidParameter: String?): DateValue
            = getDefault().parseDate(raw, valueParameter, tzidParameter)

        /**
         * Parses an RFC 5545 DURATION value (3.3.6), `[+-]P[nW]` or `[+-]P[nD][T[nH][nM][nS]]`, into milliseconds.
         * Returns [OptionalLong.EMPTY] when the value cannot be parsed.
         *
         * **Intentionally more lenient than the RFC.** Every valid uppercase form is accepted, and so are these:
         * - an empty time part: `PT` and `-PT` are 0, `P1DT` is one day (the RFC requires at least one of H, M or S
         *   after `T`);
         * - weeks combined with other units, e.g. `P1W2D` is 9 days (the RFC allows `W` only on its own);
         * - units in any order and repeated, summed up: `PT1S1H`, `P1D1D` (two days).
         *
         * **Stricter or simpler than the RFC:**
         * - the markers are case-sensitive: `p1d` is rejected, although the RFC allows lowercase markers;
         * - numbers are not checked for overflow: a huge number gives a wrong value instead of [OptionalLong.EMPTY];
         * - weeks and days are converted as exactly 7 × 24 and 24 hours. The RFC defines them as nominal (calendar)
         *   units, so across a daylight-saving change `P1D` should be 23 or 25 hours; the result here is always 24.
         *
         * Callers that want to reject the empty time part can check whether the value ends with `T` before calling
         * this; the other lenient forms need a stricter parser.
         */
        fun parseDuration(raw: CharSequence): OptionalLong {
            // Index of the 'P': the optional sign is skipped by index, not by copying (substring allocates a String).
            var start = 0
            var sign = 1L
            if (raw.startsWith('+') || raw.startsWith('-')) {
                if (raw[0] == '-') sign = -1L
                start = 1
            }
            if (raw.length - start < 2 || raw[start] != 'P') {
                return OptionalLong.EMPTY
            }
            var inTime = false
            var number = 0L
            var hasNumber = false
            var value = 0L
            for (i in start + 1..<raw.length) {
                val ch = raw[i]
                if (ch in '0'..'9') {
                    number = number * 10 + (ch - '0')
                    hasNumber = true
                    continue
                }
                if (ch == 'T' && !inTime && !hasNumber) {
                    inTime = true
                    continue
                }
                if (!hasNumber) {
                    return OptionalLong.EMPTY
                }
                value += number * when {
                    ch == 'W' && !inTime -> 7 * DAY
                    ch == 'D' && !inTime -> DAY
                    ch == 'H' && inTime -> HOUR
                    ch == 'M' && inTime -> 60_000L
                    ch == 'S' && inTime -> 1_000L
                    else -> return OptionalLong.EMPTY
                }
                number = 0
                hasNumber = false
            }
            return if (hasNumber) OptionalLong.EMPTY else OptionalLong(sign * value)
        }

        /**
         * Decodes an RFC 5545 TEXT value (3.3.11): `\\`, `\;`, `\,` become the character after the backslash, and
         * `\n` / `\N` become a line break when [newlines] is `true` (as the RFC requires). A trailing lone backslash
         * is kept.
         *
         * Returns `null` when the text is empty or blank (whitespace only), either as given or after unescaping
         * (e.g. `\n` alone), so callers get `null` instead of a useless empty string.
         */
        fun unescape(input: CharSequence, newlines: Boolean = true): String? {
            input.ifBlank { return null }
            if (!input.containsChar('\\')) { return input.toString() }
            val builder = StringBuilder(input.length)
            var i = 0
            while (i < input.length) {
                val ch = input[i]
                if (ch == '\\' && i + 1 < input.length) {
                    val next = input[++i]
                    builder.append(if (newlines && (next == 'n' || next == 'N')) '\n' else next)
                } else {
                    builder.append(ch)
                }
                ++i
            }
            builder.ifBlank { return null }
            return builder.toString()
        }
    }
}
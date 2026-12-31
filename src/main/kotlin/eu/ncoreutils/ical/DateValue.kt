package eu.ncoreutils.ical

/**
 * Optional date / date-time packed into a single [Long] to avoid heap allocation:
 *
 * - bit 0: presence ([EMPTY] is `0L`),
 * - bit 1: date-only (`VALUE=DATE`),
 * - bits 2..63: epoch milliseconds, signed (62 bits ≈ ±73 million years; iCal years 0000..9999 need 49).
 *
 * NOTE: The real value is stored with `shl 2` and read back with `shr 2` to make negative values (before 1970)
 * keep their sign.
 */
@JvmInline
value class DateValue private constructor(private val raw: Long) {
    /** When `true` the wrapped value should be considered not empty */
    val isPresent: Boolean get() = (raw and PRESENT) != 0L

    /**
     * When `true` the wrapped value represents a date (without time), throws [NoSuchElementException] when no value
     * is present
     */
    val isDateOnly: Boolean get() = if (isPresent) (raw and DATE_ONLY) != 0L else throw NoSuchElementException()

    /** Returns the value (milliseconds) when present or throws [NoSuchElementException] otherwise */
    val millis: Long get() = if (isPresent) raw shr 2 else throw NoSuchElementException()

    /** Calls the [whenPresent] lambda if value is present, otherwise does nothing */
    inline fun ifPresent(whenPresent: (Long, Boolean) -> Unit) {
        if (isPresent) whenPresent(millis, isDateOnly)
    }

    /**
     * Returns the original value only if the value is present and satisfies the [predicate], otherwise returns
     * [EMPTY]
     */
    inline fun filter(predicate: (Long, Boolean) -> Boolean)
        = if (isPresent && predicate(millis, isDateOnly)) this else EMPTY

    /** Returns the result of call to [whenPresent] or [whenAbsent] depending on whether a value is present */
    inline fun <T> accept(whenPresent: (Long, Boolean) -> T, whenAbsent: () -> T)
        = if (isPresent) whenPresent(millis, isDateOnly) else whenAbsent()

    override fun toString(): String = if (isPresent) "DateValue(millis=$millis, isDateOnly=$isDateOnly)" else "DateValue.EMPTY"

    companion object {
        private const val PRESENT = 1L
        private const val DATE_ONLY = 2L
        private const val MIN_MILLIS = Long.MIN_VALUE shr 2
        private const val MAX_MILLIS = Long.MAX_VALUE shr 2

        /** Represents the NULL/empty value */
        val EMPTY = DateValue(0L)

        /** Provides a safe unified way to wrap values */
        fun of(millis: Long, isDateOnly: Boolean): DateValue {
            if (millis !in MIN_MILLIS..MAX_MILLIS) {
                throw IllegalArgumentException("millis out of the 62-bit range: $millis")
            }
            return DateValue((millis shl 2) or PRESENT or (if (isDateOnly) DATE_ONLY else 0L))
        }
    }
}
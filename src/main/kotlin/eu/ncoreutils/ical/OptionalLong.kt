package eu.ncoreutils.ical

/**
 * Allocation-free [Long] wrapper that sacrifices a single value ([Long.MIN_VALUE]) to represent NULL
 * (avoiding heap allocation of a nullable [Long]?).
 */
@JvmInline
value class OptionalLong internal constructor(@PublishedApi internal val raw: Long) {
    /** When `true` the wrapped value should be considered not empty */
    val isPresent: Boolean get() = raw != Long.MIN_VALUE

    /** Returns the value when present or throws [NoSuchElementException] otherwise */
    val value: Long get() = if (isPresent) raw else throw NoSuchElementException()

    /** Calls the [whenPresent] lambda if value is present, otherwise does nothing */
    inline fun ifPresent(whenPresent: (Long) -> Unit) {
        if (isPresent) whenPresent(raw)
    }

    /**
     * Returns the original value only if the value is present and satisfies the [predicate], otherwise returns
     * [EMPTY]
     */
    inline fun filter(predicate: (Long) -> Boolean)
        = if (isPresent && predicate(raw)) this else EMPTY

    /** Returns the result of call to [whenPresent] or [whenAbsent] depending on whether a value is present */
    inline fun <T> accept(whenPresent: (Long) -> T, whenAbsent: () -> T)
        = if (isPresent) whenPresent(raw) else whenAbsent()

    companion object {
        /** Represents the NULL/empty value */
        val EMPTY = OptionalLong(Long.MIN_VALUE)

        /** Provides a safe unified way to wrap values */
        fun of(value: Long): OptionalLong = if (value == Long.MIN_VALUE) throw IllegalArgumentException("Unsupported value") else OptionalLong(value)
    }
}
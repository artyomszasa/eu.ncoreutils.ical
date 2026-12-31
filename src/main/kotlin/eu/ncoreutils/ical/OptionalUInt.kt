package eu.ncoreutils.ical

/**
 * Allocation-free [UInt] wrapper that sacrifices a single value ([UInt.MAX_VALUE]) to represent NULL
 * (avoiding heap allocation of a nullable [UInt]?).
 */
@JvmInline
value class OptionalUInt internal constructor(@PublishedApi internal val raw: UInt) {
    /** When `true` the wrapped value should be considered not empty */
    val isPresent: Boolean get() = raw != UInt.MAX_VALUE

    /** Returns the value when present or throws [NoSuchElementException] otherwise */
    val value: UInt get() = if (isPresent) raw else throw NoSuchElementException()

    /** Calls the [whenPresent] lambda if value is present, otherwise does nothing */
    inline fun ifPresent(whenPresent: (UInt) -> Unit) {
        if (isPresent) whenPresent(raw)
    }

    /**
     * Returns the original value only if the value is present and satisfies the [predicate], otherwise returns
     * [EMPTY]
     */
    inline fun filter(predicate: (UInt) -> Boolean)
        = if (isPresent && predicate(raw)) this else EMPTY

    /** Returns the result of call to [whenPresent] or [whenAbsent] depending on whether a value is present */
    inline fun <T> accept(whenPresent: (UInt) -> T, whenAbsent: () -> T)
        = if (isPresent) whenPresent(raw) else whenAbsent()

    companion object {
        /** Represents the NULL/empty value */
        val EMPTY = OptionalUInt(UInt.MAX_VALUE)

        /** Provides a safe unified way to wrap values */
        fun of(value: UInt): OptionalUInt = if (value == UInt.MAX_VALUE) throw IllegalArgumentException("Unsupported value") else OptionalUInt(value)
    }
}
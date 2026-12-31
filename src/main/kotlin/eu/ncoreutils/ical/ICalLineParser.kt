package eu.ncoreutils.ical

/**
 * Implementation of this interface is returned by the [ICalParser] to provide implementation of handling an ICAL line
 * based on the property name.
 */
interface ICalLineParser {
    /** If true the parameters are skipped (but validated) and [onParameter] is never called.  */
    val ignoreParameters: Boolean

    /**
     * Called when a parameter is read (and [ignoreParameters] is false). [name] and [value] are only valid during the
     * call and should never be stored.
     */
    fun onParameter(name: CharSequence, value: CharSequence): Unit

    /**
     * Called when a value is read. [value] is only valid during the call and should never be stored.
     */
    fun onValue(value: CharSequence): Unit

    companion object {
        /**
         * Line parser for lines the caller is not interested in: parameters are skipped (still validated) and the
         * value is ignored. Stateless, so it can be shared between readers and threads.
         */
        val SKIP: ICalLineParser get() = SkipICalLineParser
    }
}

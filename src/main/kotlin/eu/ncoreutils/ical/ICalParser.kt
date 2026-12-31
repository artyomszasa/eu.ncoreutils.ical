package eu.ncoreutils.ical

/**
 * Implementation of this interface is passed to the [ICalReader] and defines how ICAL lines read by the reader are
 * processed.
 */
interface ICalParser {
    /**
     * Called when a property name is read. [name] is only valid during the call and should never be stored.
     */
    fun onProperty(name: CharSequence): ICalLineParser

    /**
     * Called when a line cannot be parsed (may be called after [onProperty] if the invalid syntax is found after the
     * name). [line] is only valid during the call and should never be stored.
     */
    fun onInvalid(line: CharSequence, name: String?, reason: String): Unit
}

package eu.ncoreutils.ical

internal interface ReusableTextBuffer : CharSequence, Appendable {
    /** Returns the available space i.e. how many chars can be written without growing the buffer  */
    val availableCapacity: Int
    fun clear(): Unit
}
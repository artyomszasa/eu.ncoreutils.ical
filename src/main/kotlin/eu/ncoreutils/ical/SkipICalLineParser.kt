package eu.ncoreutils.ical

/** The implementation behind [ICalLineParser.SKIP]: ignores everything, so the reader skips the parameters. */
internal object SkipICalLineParser : ICalLineParser {
    override val ignoreParameters: Boolean get() = true
    override fun onParameter(name: CharSequence, value: CharSequence) { /* noop */ }
    override fun onValue(value: CharSequence) { /* noop */ }
}

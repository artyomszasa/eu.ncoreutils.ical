package eu.ncoreutils.ical

import org.junit.Assert.assertEquals
import org.junit.Test

/** The line-level contract of [ICalReader.read]: what it reports to its [ICalParser] / [ICalLineParser]. */
class ICalReaderTest {

    /**
     * Records every completed line as `NAME[;PARAM=value...]:value` (parameters in source order) and every invalid
     * line as `INVALID(name) line`. The reader's arguments are reused buffers, so they are copied immediately.
     * Properties named in [skip] get a line parser that records nothing (only `SKIPPED(NAME)` is logged).
     * Properties named in [ignore] are recorded with [ignoreParameters] set, so they are logged without parameters;
     * an `onParameter` call for them fails the test.
     */
    private class Recorder(
        private val skip: Set<String> = emptySet(),
        private val ignore: Set<String> = emptySet(),
    ) : ICalParser, ICalLineParser {
        val calls = ArrayList<String>()
        private var pending: StringBuilder? = null
        private var ignoring = false

        override val ignoreParameters: Boolean get() = ignoring

        private val skipping = object : ICalLineParser {
            override val ignoreParameters: Boolean get() = true
            override fun onParameter(name: CharSequence, value: CharSequence) = error("onParameter on a skipped line")
            override fun onValue(value: CharSequence) {}
        }

        override fun onProperty(name: CharSequence): ICalLineParser {
            val n = name.toString()
            if (n in skip) {
                pending = null
                calls += "SKIPPED($n)"
                return skipping
            }
            ignoring = n in ignore
            pending = StringBuilder(n)
            return this
        }

        override fun onParameter(name: CharSequence, value: CharSequence) {
            check(!ignoring) { "onParameter on a line that ignores parameters" }
            pending!!.append(';').append(name).append('=').append(value)
        }

        override fun onValue(value: CharSequence) {
            calls += pending!!.append(':').append(value).toString()
            pending = null
        }

        override fun onInvalid(line: CharSequence, name: String?, reason: String) {
            pending = null
            calls += "INVALID($name) $line"
        }
    }

    private fun read(
        vararg lines: String,
        separator: String = "\r\n",
        skip: Set<String> = emptySet(),
        ignore: Set<String> = emptySet(),
    ): List<String> =
        withinTimeout {
            Recorder(skip, ignore).also { ICalReader.read(lines.joinToString(separator), it) }.calls
        }

    /** Component boundaries and VERSION are ordinary properties for the reader: the parser decides what they mean. */
    @Test
    fun componentLinesAreProperties() = assertEquals(
        listOf("BEGIN:VCALENDAR", "VERSION:2.0", "BEGIN:VEVENT", "END:VEVENT", "END:VCALENDAR"),
        read("BEGIN:VCALENDAR", "VERSION:2.0", "BEGIN:VEVENT", "END:VEVENT", "END:VCALENDAR"),
    )

    @Test
    fun simpleValue() = assertEquals(listOf("SUMMARY:Hello world"), read("SUMMARY:Hello world"))

    @Test
    fun valueWithColons() = assertEquals(listOf("URL:https://example.com:8080/a"), read("URL:https://example.com:8080/a"))

    @Test
    fun emptyValue() = assertEquals(listOf("SUMMARY:"), read("SUMMARY:"))

    @Test
    fun unquotedParameter() = assertEquals(
        listOf("DTSTART;TZID=Europe/Budapest:20261224T180000"),
        read("DTSTART;TZID=Europe/Budapest:20261224T180000"),
    )

    @Test
    fun quotedParameter() = assertEquals(
        listOf("LOCATION;ALTREP=https://example.com/a;b:c:Hall"),
        read("LOCATION;ALTREP=\"https://example.com/a;b:c\":Hall"),
    )

    // ----- Quoted parameter values: no backslash escapes, RFC 6868 caret encoding -----

    @Test
    fun quotedBackslashIsLiteral() = assertEquals(
        listOf("ATTACH;ALTREP=C:\\temp\\n.txt:x"),
        read("ATTACH;ALTREP=\"C:\\temp\\n.txt\":x"),
    )

    @Test
    fun caretEncodedQuote() =
        assertEquals(listOf("ATTENDEE;CN=Joe \"Jr\":x"), read("ATTENDEE;CN=\"Joe ^'Jr^'\":x"))

    @Test
    fun caretEncodedNewline() = assertEquals(
        listOf("LOCATION;X-ADDRESS=Line 1\nLine 2\nLine 3:x"),
        read("LOCATION;X-ADDRESS=\"Line 1^nLine 2^NLine 3\":x"),
    )

    @Test
    fun caretEncodedCaret() = assertEquals(listOf("A;B=x^y:1"), read("A;B=\"x^^y\":1"))

    @Test
    fun otherCaretIsLiteral() = assertEquals(listOf("A;B=x^ay:1"), read("A;B=\"x^ay\":1"))

    /** A caret right before the closing quote is literal: it does not escape the quote. */
    @Test
    fun caretBeforeClosingQuote() = assertEquals(listOf("A;B=x^:1"), read("A;B=\"x^\":1"))

    @Test
    fun emptyQuotedValue() = assertEquals(listOf("A;B=:1"), read("A;B=\"\":1"))

    // ----- Unquoted parameter values: RFC 6868 caret encoding as well -----

    @Test
    fun unquotedCaretEncodedNewline() =
        assertEquals(listOf("ATTENDEE;CN=Joe\nSmith\nJr:x"), read("ATTENDEE;CN=Joe^nSmith^NJr:x"))

    @Test
    fun unquotedCaretEncodedQuote() = assertEquals(listOf("ATTENDEE;CN=Joe \"Jr\":x"), read("ATTENDEE;CN=Joe ^'Jr^':x"))

    @Test
    fun unquotedCaretEncodedCaret() = assertEquals(listOf("A;B=x^y:1"), read("A;B=x^^y:1"))

    @Test
    fun unquotedOtherCaretIsLiteral() = assertEquals(listOf("A;B=x^ay:1"), read("A;B=x^ay:1"))

    /** A caret right before `:` / `;` is literal: it does not escape the delimiter. */
    @Test
    fun unquotedCaretBeforeColon() = assertEquals(listOf("A;B=x^:1"), read("A;B=x^:1"))

    @Test
    fun unquotedCaretBeforeSemicolon() = assertEquals(listOf("A;B=x^;C=y:1"), read("A;B=x^;C=y:1"))

    @Test
    fun unquotedBackslashIsLiteral() = assertEquals(listOf("A;B=x\\ny:1"), read("A;B=x\\ny:1"))

    /** Property and parameter names are case-insensitive, so they are reported uppercase; values keep their case. */
    @Test
    fun namesAreUppercased() = assertEquals(
        listOf("DTSTART;TZID=Europe/Budapest:20261224t180000", "X-CUSTOM:Mixed Case"),
        read("dtStart;tzId=Europe/Budapest:20261224t180000", "x-Custom:Mixed Case"),
    )

    /** Component names in values keep their case: matching them case-insensitively is the parser's job. */
    @Test
    fun componentValuesKeepTheirCase() = assertEquals(
        listOf("BEGIN:vcalendar", "BEGIN:vEvent", "END:VEVENT", "END:vcalendar"),
        read("begin:vcalendar", "Begin:vEvent", "end:VEVENT", "END:vcalendar"),
    )

    @Test
    fun componentLikeValueKeepsItsCase() = assertEquals(
        listOf("SUMMARY:vevent", "DESCRIPTION:VCalendar"),
        read("SUMMARY:vevent", "DESCRIPTION:VCalendar"),
    )

    // ----- Values are passed exactly as in the source: trimming is the parser's decision -----

    @Test
    fun valueIsNotTrimmed() =
        assertEquals(listOf("SUMMARY: \tInner  spaces kept  "), read("SUMMARY: \tInner  spaces kept  "))

    @Test
    fun whitespaceOnlyValueIsKept() = assertEquals(listOf("SUMMARY:   "), read("SUMMARY:   "))

    @Test
    fun componentValuesWithWhitespaceAreKept() = assertEquals(
        listOf("BEGIN: VCALENDAR", "VERSION:2.0 ", "BEGIN:VEVENT\t", "END:  vevent  "),
        read("BEGIN: VCALENDAR", "VERSION:2.0 ", "BEGIN:VEVENT\t", "END:  vevent  "),
    )

    @Test
    fun severalParametersInSourceOrder() = assertEquals(
        listOf("DTSTART;VALUE=DATE-TIME;TZID=Europe/Budapest:20261224T180000"),
        read("DTSTART;VALUE=DATE-TIME;TZID=Europe/Budapest:20261224T180000"),
    )

    /** Every parameter is reported, a repeated one too: which one wins is the parser's decision. */
    @Test
    fun repeatedParameterIsReportedTwice() =
        assertEquals(listOf("DTSTART;TZID=A;TZID=B:x"), read("DTSTART;TZID=A;TZID=B:x"))

    // ----- The line parser returned by onProperty receives that line's parameters and value -----

    @Test
    fun skippedPropertyReachesOnlyItsOwnLineParser() = assertEquals(
        listOf("SKIPPED(ATTENDEE)", "SUMMARY;LANGUAGE=en:Hi"),
        read("ATTENDEE;CN=Joe;RSVP=TRUE:mailto:joe@example.com", "SUMMARY;LANGUAGE=en:Hi", skip = setOf("ATTENDEE")),
    )

    @Test
    fun invalidSkippedLineIsStillReported() = assertEquals(
        listOf("SKIPPED(ATTENDEE)", "INVALID(ATTENDEE) ATTENDEE;CN=\"open", "A:1"),
        read("ATTENDEE;CN=\"open", "A:1", skip = setOf("ATTENDEE")),
    )

    // ----- Nothing may carry over from one line to the next -----

    @Test
    fun emptyValueAfterComponentLine() =
        assertEquals(listOf("BEGIN:VEVENT", "SUMMARY:"), read("BEGIN:VEVENT", "SUMMARY:"))

    @Test
    fun emptyValueAfterValue() =
        assertEquals(listOf("SUMMARY:One", "LOCATION:"), read("SUMMARY:One", "LOCATION:"))

    @Test
    fun parametersDoNotCarryOver() = assertEquals(
        listOf("DTSTART;TZID=Europe/Budapest:20261224T180000", "DTEND:20261224T190000"),
        read("DTSTART;TZID=Europe/Budapest:20261224T180000", "DTEND:20261224T190000"),
    )

    @Test
    fun componentLineAfterParameterLine() = assertEquals(
        listOf("DTSTART;TZID=Europe/Budapest:20261224T180000", "END:VEVENT"),
        read("DTSTART;TZID=Europe/Budapest:20261224T180000", "END:VEVENT"),
    )

    // ----- Unfolding -----

    @Test
    fun unfoldCrlfSpace() = assertEquals(listOf("SUMMARY:Folded"), read("SUMMARY:Fol", " ded"))

    @Test
    fun unfoldLfTab() = assertEquals(listOf("SUMMARY:Folded"), read("SUMMARY:Fol", "\tded", separator = "\n"))

    @Test
    fun blankLinesAreSkipped() = assertEquals(listOf("A:1", "B:2"), read("A:1", "", "", "B:2"))

    @Test
    fun trailingNewline() = assertEquals(listOf("A:1"), read("A:1", ""))

    // ----- Lines whose parser sets ignoreParameters: parameters are skipped, but still validated -----

    @Test
    fun ignoredParametersAreNotReported() = assertEquals(
        listOf("SUMMARY:Hi", "DTSTART;TZID=Europe/Budapest:20261224T180000"),
        read("SUMMARY;LANGUAGE=en;X-A=\"q\":Hi", "DTSTART;TZID=Europe/Budapest:20261224T180000", ignore = setOf("SUMMARY")),
    )

    @Test
    fun ignoredQuotedParameterCanContainDelimiters() = assertEquals(
        listOf("SUMMARY:Hi: there", "A:1"),
        read("SUMMARY;X-A=\"a;b:c\";X-B=^':Hi: there", "A:1", ignore = setOf("SUMMARY")),
    )

    @Test
    fun ignoredParameterCaretDoesNotEscapeDelimiters() = assertEquals(
        listOf("SUMMARY:v", "LOCATION:w"),
        read("SUMMARY;X-A=\"x^\":v", "LOCATION;X-A=x^:w", ignore = setOf("SUMMARY", "LOCATION")),
    )

    @Test
    fun ignoredUnclosedQuoteIsInvalid() = assertEquals(
        listOf("INVALID(SUMMARY) SUMMARY;X-A=\"open:v", "A:1"),
        read("SUMMARY;X-A=\"open:v", "A:1", ignore = setOf("SUMMARY")),
    )

    @Test
    fun ignoredBadParameterNameIsInvalid() = assertEquals(
        listOf("INVALID(SUMMARY) SUMMARY;X A=1:v", "A:1"),
        read("SUMMARY;X A=1:v", "A:1", ignore = setOf("SUMMARY")),
    )

    @Test
    fun ignoredTextAfterQuotedValueIsInvalid() = assertEquals(
        listOf("INVALID(SUMMARY) SUMMARY;X-A=\"x\"y:v", "A:1"),
        read("SUMMARY;X-A=\"x\"y:v", "A:1", ignore = setOf("SUMMARY")),
    )

    @Test
    fun ignoredParametersWithoutValueAreInvalid() = assertEquals(
        listOf("INVALID(SUMMARY) SUMMARY;X-A=1", "INVALID(SUMMARY) SUMMARY;X-A", "A:1"),
        read("SUMMARY;X-A=1", "SUMMARY;X-A", "A:1", ignore = setOf("SUMMARY")),
    )

    /** The same lines read with and without ignoreParameters are accepted or rejected alike. */
    @Test
    fun ignoringParametersKeepsValidity() {
        val lines = arrayOf(
            "P;A=1;B=\"x;y\":v", "P;=x:v", "P;A=:v", "P;A=\"\":v", "P;A=^n^^:v", "P;A=1;:v", "P;A=1", "P;a-b=1:v",
            "P;A=\"x", "P;A=\"x\";B=2:v", "P;A\"=1:v", "P;A=1;B:v", "P;",
        )
        val read = read(*lines).map { if (it.startsWith("INVALID")) it else it.replace(Regex(";[^:]*(?=:)"), "") }
        val ignored = read(*lines, ignore = setOf("P"))
        assertEquals(read, ignored)
    }

    // ----- Malformed input: arbitrary QR content must neither throw nor hang; bad lines are reported, then skipped -----

    @Test
    fun freeTextLine() = assertEquals(listOf("INVALID(null) Hello world", "A:1"), read("Hello world", "A:1"))

    @Test
    fun underscoreInName() = assertEquals(listOf("INVALID(null) X_NAME:1", "A:1"), read("X_NAME:1", "A:1"))

    @Test
    fun missingName() = assertEquals(listOf("INVALID(null) :1", "A:1"), read(":1", "A:1"))

    @Test
    fun nameWithoutColon() = assertEquals(listOf("INVALID(DTSTART) DTSTART", "A:1"), read("DTSTART", "A:1"))

    @Test
    fun parametersWithoutColon() = assertEquals(
        listOf("INVALID(DTSTART) DTSTART;TZID=Europe/Budapest", "A:1"),
        read("DTSTART;TZID=Europe/Budapest", "A:1"),
    )

    @Test
    fun parameterNameAtEndOfLine() = assertEquals(listOf("INVALID(A) A;B", "C:2"), read("A;B", "C:2"))

    @Test
    fun unclosedQuote() = assertEquals(listOf("INVALID(A) A;B=\"open:1", "C:2"), read("A;B=\"open:1", "C:2"))

    @Test
    fun parameterWithoutEquals() = assertEquals(listOf("INVALID(A) A;B:1", "C:2"), read("A;B:1", "C:2"))

    @Test
    fun junkAfterQuotedParameter() =
        assertEquals(listOf("INVALID(A) A;B=\"x\"y:1", "C:2"), read("A;B=\"x\"y:1", "C:2"))

    /** Only the bad line is dropped: the line after it is read as if the bad one had never been there. */
    @Test
    fun invalidLineDoesNotAffectTheNextOne() = assertEquals(
        listOf("BEGIN:VEVENT", "INVALID(DTSTART) DTSTART;TZID=\"x:1", "DTSTART:20261224T100000Z", "END:VEVENT"),
        read("BEGIN:VEVENT", "DTSTART;TZID=\"x:1", "DTSTART:20261224T100000Z", "END:VEVENT"),
    )

    // ----- Values longer than the remaining buffer are passed as a view over the line -----

    @Test
    fun longValueIsPassedWhole() {
        val long = "x".repeat(300) + " tail "
        assertEquals(listOf("DESCRIPTION;X-A=1:$long", "A:1"), read("DESCRIPTION;X-A=1:$long", "A:1"))
    }

    @Test
    fun longFoldedValueIsPassedWhole() {
        val parts = List(10) { "part$it-" + "y".repeat(60) }
        assertEquals(listOf("DESCRIPTION:" + parts.joinToString(""), "A:1"),
            read("DESCRIPTION:" + parts.joinToString("\r\n "), "A:1"))
    }

    @Test
    fun valueAroundBufferCapacityIsPassedWhole() {
        // Crosses the point where the reader switches from its buffer to a view.
        for (n in 100..300) {
            val v = "v".repeat(n)
            assertEquals("length $n", listOf("SUMMARY:$v", "A:1"), read("SUMMARY:$v", "A:1"))
        }
    }
}

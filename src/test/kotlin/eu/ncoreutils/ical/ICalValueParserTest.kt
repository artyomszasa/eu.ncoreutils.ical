package eu.ncoreutils.ical

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** TEXT unescaping in [ICalValueParser.unescape] and the shared [ICalLineParser.SKIP]. */
class ICalValueParserTest {

    // ----- unescape: inputs without a backslash are copied as they are -----

    @Test
    fun plainStringIsKept() = assertEquals("Team meeting", ICalValueParser.unescape("Team meeting", true))

    @Test
    fun plainBuilderIsKept() = assertEquals("Team meeting", ICalValueParser.unescape(StringBuilder("Team meeting"), true))

    // ----- unescape: backslash escapes at any position -----

    @Test
    fun escapeAtStart() = assertEquals(",ab", ICalValueParser.unescape("\\,ab", true))

    @Test
    fun escapeInTheMiddle() = assertEquals("a;b", ICalValueParser.unescape(StringBuilder("a\\;b"), true))

    @Test
    fun trailingBackslashIsKept() = assertEquals("ab\\", ICalValueParser.unescape("ab\\", true))

    @Test
    fun escapedBackslash() = assertEquals("a\\b", ICalValueParser.unescape("a\\\\b", true))

    @Test
    fun newlinesOnlyWhenAsked() {
        assertEquals("a\nb\nc", ICalValueParser.unescape("a\\nb\\Nc", newlines = true))
        assertEquals("anbNc", ICalValueParser.unescape("a\\nb\\Nc", newlines = false))
    }

    @Test
    fun newlinesByDefault() = assertEquals("a\nb", ICalValueParser.unescape("a\\nb"))

    // ----- unescape: blank results are null -----

    @Test
    fun emptyIsNull() = assertNull(ICalValueParser.unescape("", true))

    @Test
    fun blankIsNull() = assertNull(ICalValueParser.unescape("  \t ", true))

    @Test
    fun blankAfterUnescapingIsNull() = assertNull(ICalValueParser.unescape("\\n\\ ", true))

    // ----- ICalLineParser.SKIP -----

    @Test
    fun skipIgnoresParameters() = assertTrue(ICalLineParser.SKIP.ignoreParameters)

    @Test
    fun skipIsShared() = assertTrue(ICalLineParser.SKIP === ICalLineParser.SKIP)

    /** Lines handed to SKIP are still validated: a broken parameter is reported, the next line is read normally. */
    @Test
    fun skippedLinesAreStillValidated() {
        val calls = ArrayList<String>()
        val parser = object : ICalParser {
            override fun onProperty(name: CharSequence): ICalLineParser =
                if (name.contentEquals("A")) recording(calls) else ICalLineParser.SKIP
            override fun onInvalid(line: CharSequence, name: String?, reason: String) { calls += "INVALID($name)" }
        }
        withinTimeout { ICalReader.read("X;P=\"open:v\r\nX;P=1:ok\r\nA:1", parser) }
        assertEquals(listOf("INVALID(X)", "A:1"), calls)
    }

    private fun recording(calls: MutableList<String>) = object : ICalLineParser {
        override val ignoreParameters = false
        override fun onParameter(name: CharSequence, value: CharSequence) {}
        override fun onValue(value: CharSequence) { calls += "A:$value" }
    }
}

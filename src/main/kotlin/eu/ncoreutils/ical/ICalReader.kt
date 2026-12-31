package eu.ncoreutils.ical

/**
 * Implements reading ICAL format line by line and calls the passed implementation of [ICalParser] that decides what
 * to do with the lines read (i.e. how the lines are processed).
 */
object ICalReader {

    private class CharSequenceView(val source: CharSequence, val offset: Int, val count: Int) : CharSequence {
        override val length get() = count

        override fun get(index: Int): Char {
            if (index !in 0..<count) {
                throw IndexOutOfBoundsException("index: $index, length: $count")
            }
            return source[index + offset]
        }

        override fun subSequence(startIndex: Int, endIndex: Int): CharSequence {
            if (startIndex < 0 || endIndex > count || startIndex > endIndex) {
                throw IndexOutOfBoundsException("start: $startIndex, end: $endIndex, length: $count")
            }
            return source.subSequence(startIndex + offset, endIndex + offset)
        }

        override fun toString(): String = source.subSequence(offset, offset + count).toString()
    }

    /** A malformed content line: reported through [ICalParser.onInvalid], never thrown out of [read]. */
    private class InvalidLineException(val reason: String, val name: String? = null) : Exception(reason)

    private enum class UnlfoldStash {
        NONE,
        CR,
        CRLF,
        LF
    }

    private inline fun unfold(input: String, char: (ch: Char) -> Unit) {
        var stash = UnlfoldStash.NONE
        for (ch in input) {
            when (stash) {
                UnlfoldStash.NONE -> when (ch) {
                    '\n' -> stash = UnlfoldStash.LF
                    '\r' -> stash = UnlfoldStash.CR
                    else -> char(ch)
                }
                UnlfoldStash.CR -> when (ch) {
                    '\n' -> stash = UnlfoldStash.CRLF
                    '\r' -> char('\r') // keep UnlfoldStash.CRLF
                    else -> { char('\r'); char(ch); stash = UnlfoldStash.NONE }
                }
                UnlfoldStash.CRLF -> when (ch) {
                    ' ', '\t' -> stash = UnlfoldStash.NONE // swallow the fold
                    '\r' -> { char('\r'); char('\n'); stash = UnlfoldStash.CR }
                    '\n' -> { char('\r'); char('\n'); stash = UnlfoldStash.LF }
                    else -> { char('\r'); char('\n'); char(ch); stash = UnlfoldStash.NONE }
                }
                UnlfoldStash.LF -> when (ch) {
                    ' ', '\t' -> stash = UnlfoldStash.NONE // swallow the fold
                    '\r' -> { char('\n'); stash = UnlfoldStash.CR }
                    '\n' -> { char('\n'); stash = UnlfoldStash.LF }
                    else -> { char('\n'); char(ch); stash = UnlfoldStash.NONE }
                }
            }
        }
        when (stash) {
            UnlfoldStash.NONE -> { }
            UnlfoldStash.CR -> char('\r')
            UnlfoldStash.CRLF -> { char('\r'); char('\n') }
            UnlfoldStash.LF -> char('\n')
        }
    }

    /**
     * Finds size of the largest unfolded line.
     */
    private fun maxUnfoldedLineLength(input: String): Int {
        var max = 0
        var current = 0
        var i = 0
        while (i < input.length) {
            if ('\n' == input[i]) {
                val next = i + 1
                if (next < input.length && (' ' == input[next] || '\t' == input[next])) {
                    // fold: the logical line continues after the whitespace
                    i += 2
                    continue
                }
                if (current > max) max = current
                current = 0
            } else {
                ++current
            }
            ++i
        }
        return if (current > max) current else max
    }

    private inline fun unfoldLines(input: String, line: (line: CharSequence) -> Unit) {
        val sb = StringBuilder(maxUnfoldedLineLength(input))
        var crStashed = false
        unfold(input) {
            when (it) {
                '\n' -> { line(sb); sb.clear(); crStashed = false }
                '\r' -> { crStashed = true }
                else -> {
                    if (crStashed) {
                        sb.append('\r')
                        crStashed = false
                    }
                    sb.append(it)
                }
            }
        }
        if (sb.isNotEmpty()) {
            line(sb)
        }
    }

    private enum class PropertyReadState {
        NAME,
        PARAMETERS,
        VALUE,
        DONE
    }

    private inline fun readPropertyName(input: CharSequence, sb: ReusableTextBuffer, retPos: (Int) -> Unit): PropertyReadState {
        // unquoted name
        var pos = 0
        while (pos < input.length) {
            when (val ch = input[pos]) {
                in 'A'..'Z', in '0'..'9', '-' -> sb.append(ch)
                in 'a'..'z' -> sb.append(ch.uppercaseChar()) // names are case-insensitive (RFC 5545 3.1)
                ':' -> { retPos(pos + 1); return PropertyReadState.VALUE }
                ';' -> { retPos(pos + 1); return PropertyReadState.PARAMETERS }
                else -> throw InvalidLineException("Expected identifier at index $pos")
            }
            ++pos
        }
        return PropertyReadState.DONE
    }

    private fun readParameterName(
        input: CharSequence,
        pos0: Int,
        sb: ReusableTextBuffer): Int {
        // unquoted name
        var pos = pos0
        while (pos < input.length) {
            when (val ch = input[pos]) {
                in 'A'..'Z', in '0'..'9', '-' -> sb.append(ch)
                in 'a'..'z' -> sb.append(ch.uppercaseChar()) // names are case-insensitive (RFC 5545 3.1)
                '=' -> return pos + 1
                else -> throw InvalidLineException("Expected parameter name at index $pos")
            }
            ++pos
        }
        return pos
    }

    /**
     * Appends the character a `^` stands for together with the following [ch] (RFC 6868 caret encoding): `^n` /
     * `^N` is a line break, `^^` is `^` and `^'` is `"`; any other `^` is literal (both characters are kept).
     */
    private fun appendCaretEscaped(sb: ReusableTextBuffer, ch: Char) {
        when (ch) {
            'n', 'N' -> sb.append('\n')
            '^' -> sb.append('^')
            '\'' -> sb.append('"') // "
            else -> { sb.append('^'); sb.append(ch) }
        }
    }

    /**
     * Reads a quoted parameter value; [pos0] must point to the first character after the opening quote.
     *
     * NOTE:
     *
     * RFC 5545 3.1: the value runs to the next `"` (it cannot contain one) and has no backslash escapes.
     * RFC 6868 caret encoding: `^n` / `^N` is a line break, `^^` is `^` and `^'` is `"`; any other `^` is literal.
     */
    private fun readQuotedParamValue(
        input: CharSequence,
        pos0: Int,
        sb: ReusableTextBuffer
    ): Int {
        var pos = pos0
        var caret = false
        while (pos < input.length) {
            val ch = input[pos]
            if (caret) {
                caret = false
                if ('"' == ch) { // "
                    // A caret right before the closing quote is literal: it does not escape the quote.
                    sb.append('^')
                    return pos + 1
                }
                appendCaretEscaped(sb, ch)
            } else {
                when (ch) {
                    '^' -> caret = true
                    '"' -> return pos + 1 // "
                    else -> sb.append(ch)
                }
            }
            ++pos
        }
        throw InvalidLineException("Unclosed quoted parameter value at index $pos")
    }

    /**
     * Reads an unquoted parameter value; [pos0] must point to its first character. The value runs to the next `:`
     * or `;` (returned position) and is RFC 6868 caret-decoded like a quoted one (see [appendCaretEscaped]).
     */
    private fun readUnquotedParamValue(
        input: CharSequence,
        pos0: Int,
        sb: ReusableTextBuffer
    ): Int {
        var pos = pos0
        var caret = false
        while (pos < input.length) {
            val ch = input[pos]
            if (caret) {
                caret = false
                if (':' == ch || ';' == ch) {
                    // A caret right before the delimiter is literal: it does not escape the delimiter.
                    sb.append('^')
                    return pos
                }
                appendCaretEscaped(sb, ch)
            } else {
                when (ch) {
                    '^' -> caret = true
                    ':', ';' -> return pos
                    else -> sb.append(ch)
                }
            }
            ++pos
        }
        if (caret) {
            sb.append('^')
        }
        return pos
    }

    private inline fun readParameter(
        input: CharSequence,
        pos0: Int,
        sb: ReusableTextBuffer,
        parser: ICalLineParser,
        retPos: (Int) -> Unit
    ): PropertyReadState {
        var pos = readParameterName(input, pos0, sb)
        if (pos >= input.length) {
            parser.onParameter(sb, "")
            sb.clear()
            retPos(pos)
            return PropertyReadState.DONE
        }
        val name = if (sb.isEmpty()) "" else sb.toString()
        sb.clear()
        pos = if ('"' == input[pos]) { // "
            // read quoted
            readQuotedParamValue(input, pos + 1, sb)
        } else {
            // read unquoted
            readUnquotedParamValue(input, pos, sb)
        }
        parser.onParameter(name, sb)
        sb.clear()
        if (pos >= input.length) {
            retPos(pos)
            return PropertyReadState.DONE
        }
        retPos(pos + 1)
        return when (input[pos]) {
            ':' -> PropertyReadState.VALUE
            ';' -> PropertyReadState.PARAMETERS
            else -> throw InvalidLineException("Unexpected value at index $pos")
        }
    }

    private inline fun readParameters(
        input: CharSequence,
        pos0: Int,
        sb: ReusableTextBuffer,
        parser: ICalLineParser,
        retPos: (Int) -> Unit
    ): PropertyReadState {
        var pos = pos0
        while (pos < input.length) {
            when (val res = readParameter(input, pos, sb, parser) { pos = it }) {
                PropertyReadState.PARAMETERS -> { }
                else -> {
                    retPos(pos)
                    return res
                }
            }
        }
        retPos(pos)
        return PropertyReadState.DONE
    }

    /** Same validation as [readParameterName], without collecting the name. */
    private fun skipParameterName(input: CharSequence, pos0: Int): Int {
        var pos = pos0
        while (pos < input.length) {
            when (input[pos]) {
                in 'A'..'Z', in 'a'..'z', in '0'..'9', '-' -> { }
                '=' -> return pos + 1
                else -> throw InvalidLineException("Expected parameter name at index $pos")
            }
            ++pos
        }
        return pos
    }

    /**
     * Same end position as [readQuotedParamValue]: a caret never escapes the closing quote, so the value simply
     * runs to the next `"`.
     */
    private fun skipQuotedParamValue(input: CharSequence, pos0: Int): Int {
        var pos = pos0
        while (pos < input.length) {
            if ('"' == input[pos]) { // "
                return pos + 1
            }
            ++pos
        }
        throw InvalidLineException("Unclosed quoted parameter value at index $pos")
    }

    /**
     * Same end position as [readUnquotedParamValue]: a caret never escapes a delimiter, so the value simply runs
     * to the next `:` or `;`.
     */
    private fun skipUnquotedParamValue(input: CharSequence, pos0: Int): Int {
        var pos = pos0
        while (pos < input.length) {
            when (input[pos]) {
                ':', ';' -> return pos
            }
            ++pos
        }
        return pos
    }

    private inline fun skipParameter(
        input: CharSequence,
        pos0: Int,
        retPos: (Int) -> Unit
    ): PropertyReadState {
        var pos = skipParameterName(input, pos0)
        if (pos >= input.length) {
            retPos(pos)
            return PropertyReadState.DONE
        }
        pos = if ('"' == input[pos]) { // "
            skipQuotedParamValue(input, pos + 1)
        } else {
            skipUnquotedParamValue(input, pos)
        }
        if (pos >= input.length) {
            retPos(pos)
            return PropertyReadState.DONE
        }
        retPos(pos + 1)
        return when (input[pos]) {
            ':' -> PropertyReadState.VALUE
            ';' -> PropertyReadState.PARAMETERS
            else -> throw InvalidLineException("Unexpected value at index $pos")
        }
    }

    /** Like [readParameters] (same syntax checks and errors) but reports nothing to the line parser. */
    private inline fun skipParameters(
        input: CharSequence,
        pos0: Int,
        retPos: (Int) -> Unit
    ): PropertyReadState {
        var pos = pos0
        while (pos < input.length) {
            when (val res = skipParameter(input, pos) { pos = it }) {
                PropertyReadState.PARAMETERS -> { }
                else -> {
                    retPos(pos)
                    return res
                }
            }
        }
        retPos(pos)
        return PropertyReadState.DONE
    }

    private fun readParametersAndValue(
        input: CharSequence,
        pos0: Int,
        state0: PropertyReadState,
        sb: ReusableTextBuffer,
        parser: ICalLineParser
    ) {
        var pos = pos0
        var state = state0
        sb.clear()
        // read parameters (if any)
        if (state == PropertyReadState.PARAMETERS) {
            if (parser.ignoreParameters) {
                state = skipParameters(input, pos) { pos = it }
            } else {
                state = readParameters(
                    input,
                    pos,
                    sb,
                    parser
                ) { pos = it }
            }
        }
        // Every content line has a value part, even an empty one: `NAME[;PARAM=...]:[value]`.
        if (PropertyReadState.DONE == state) {
            throw InvalidLineException("Missing ':' before the value")
        }
        // read value (if any)
        sb.clear()
        // if value fits into the buffer without growing it then the buffer is used..
        if (input.length - pos <= sb.availableCapacity) {
            for (i in pos..<input.length) {
                sb.append(input[i])
            }
            parser.onValue(sb)
            sb.clear()
        } else {
            // ...otherwise creating a view object on the original buffer allocates less
            parser.onValue(CharSequenceView(input, pos, input.length - pos))
        }
    }

    private fun readProperty(input: CharSequence, buffer: PrefixStringBuilder, parser: ICalParser) {
        // read name
        var pos = 0
        var state = readPropertyName(input, buffer) { pos = it }
        if (buffer.isEmpty()) {
            throw InvalidLineException("Missing property name")
        }
        val lineParser = parser.onProperty(buffer)
        buffer.freezePrefix()
        try {
            readParametersAndValue(input, pos, state, buffer, lineParser)
        } catch (e: InvalidLineException) {
            throw InvalidLineException(e.reason, buffer.getPrefix())
        } finally {
            buffer.restorePrefix()
            buffer.clear()
        }
    }

    fun read(input: String, parser: ICalParser) {
        val buffer = PrefixStringBuilder(128)
        unfoldLines(input) {
            if (it.isEmpty()) {
                return@unfoldLines
            }
            try {
                readProperty(it, buffer, parser)
            } catch (e: InvalidLineException) {
                parser.onInvalid(it, e.name, e.reason)
                return@unfoldLines
            } finally {
                buffer.clear()
            }
        }
    }
}
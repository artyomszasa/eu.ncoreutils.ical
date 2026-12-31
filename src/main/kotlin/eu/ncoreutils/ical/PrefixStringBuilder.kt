package eu.ncoreutils.ical

internal class PrefixStringBuilder(initialCapacity: Int) : ReusableTextBuffer {

    private companion object {
        private fun nextPowerOfTwo(n: Int): Int {
            if (n > (1 shl 30)) {
                return Int.MAX_VALUE
            }
            val highestBit = n.takeHighestOneBit()
            return if (n == highestBit) n else highestBit shl 1
        }

        fun nextCapacity(minimumCapacity: Int): Int {
            require(minimumCapacity >= 0) { "Capacity must be non-negative" }
            return when {
                minimumCapacity <= 4 -> 4
                minimumCapacity <= 64 -> 64
                else -> nextPowerOfTwo(minimumCapacity)
            }
        }
    }

    var data = CharArray(initialCapacity)
    var pos = 0
    var prefix = -1

    override val length get () = if (-1 == prefix) pos else pos - prefix

    /** Index of the first visible character in [data]: the frozen prefix is not part of the sequence. */
    private val offset get() = if (-1 == prefix) 0 else prefix

    override val availableCapacity: Int
        get() = data.size - pos

    override fun get(index: Int): Char {
        if (index !in indices) {
            throw IndexOutOfBoundsException("index: $index, length: $length")
        }
        return data[offset + index]
    }

    override fun subSequence(startIndex: Int, endIndex: Int): CharSequence {
        if (startIndex < 0 || endIndex > length || startIndex > endIndex) {
            throw IndexOutOfBoundsException("start: $startIndex, end: $endIndex, length: $length")
        }
        return String(data, offset + startIndex, endIndex - startIndex)
    }

    private fun ensureCapacity(minimumCapacity: Int) {
        if (data.size < minimumCapacity) {
            val desiredCapacity = nextCapacity(minimumCapacity)
            data = data.copyOf(desiredCapacity)
        }
    }

    override fun append(value: Char): Appendable {
        ensureCapacity(pos + 1)
        data[pos++] = value
        return this
    }

    override fun append(value: CharSequence?): Appendable {
        val text = value ?: "null"
        ensureCapacity(pos + text.length)
        for (ch in text) {
            data[pos++] = ch
        }
        return this
    }

    override fun append(value: CharSequence?, startIndex: Int, endIndex: Int): Appendable {
        val text = value ?: "null"
        ensureCapacity(pos + (endIndex - startIndex))
        for (i in startIndex until endIndex) {
            data[pos++] = text[i]
        }
        return this
    }

    override fun clear() {
        pos = if (-1 == prefix) 0 else prefix
    }

    fun freezePrefix() {
        if (-1 != prefix) {
            throw IllegalStateException("Already frozen")
        }
        prefix = pos
    }

    fun restorePrefix() {
        if (-1 == prefix) {
            throw IllegalStateException("Not frozen")
        }
        pos = prefix
        prefix = -1
    }

    fun getPrefix(): String {
        if (-1 == prefix) {
            throw IllegalStateException("Not frozen")
        }
        return String(data, 0, prefix)
    }

    override fun toString(): String {
        return if (-1 == prefix) {
            String(data, 0, pos)
        } else {
            String(data, prefix, pos - prefix)
        }
    }
}
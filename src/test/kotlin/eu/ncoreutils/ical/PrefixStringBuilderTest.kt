package eu.ncoreutils.ical

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** [PrefixStringBuilder] as a [CharSequence] / [Appendable], with and without a frozen prefix. */
class PrefixStringBuilderTest {

    private fun buffer(text: String = "", capacity: Int = 16) = PrefixStringBuilder(capacity).apply { append(text) }

    private fun frozen(prefix: String, rest: String) = buffer(prefix).apply {
        freezePrefix()
        append(rest)
    }

    private inline fun <reified T : Throwable> assertThrows(block: () -> Unit) {
        try {
            block()
        } catch (e: Throwable) {
            assertTrue("Expected ${T::class.simpleName}, got $e", e is T)
            return
        }
        throw AssertionError("Expected ${T::class.simpleName}, nothing was thrown")
    }

    // ----- Without prefix -----

    @Test
    fun appendAndRead() {
        val b = buffer("abc")
        assertEquals(3, b.length)
        assertEquals('b', b[1])
        assertEquals("abc", b.toString())
    }

    @Test
    fun appendRange() = assertEquals("cd", PrefixStringBuilder(4).apply { append("abcdef", 2, 4) }.toString())

    @Test
    fun clearEmpties() = assertEquals("", buffer("abc").apply { clear() }.toString())

    @Test
    fun growsPastInitialCapacity() {
        val text = "x".repeat(1000)
        assertEquals(text, buffer(text, capacity = 1).toString())
    }

    @Test
    fun zeroInitialCapacity() = assertEquals("ab", buffer("ab", capacity = 0).toString())

    @Test
    fun contentEqualsString() = assertTrue(buffer("BEGIN").contentEquals("BEGIN"))

    @Test
    fun subSequence() = assertEquals("cd", buffer("abcdef").subSequence(2, 4).toString())

    /** [CharSequence.get] past [length] must throw, not return what an earlier, longer content left behind. */
    @Test
    fun getPastLengthThrows() {
        val b = buffer("abc").apply {
            clear()
            append("x")
        }
        assertThrows<IndexOutOfBoundsException> { b[1] }
    }

    // ----- With a frozen prefix -----

    @Test
    fun prefixIsHidden() {
        val b = frozen("NAME", "value")
        assertEquals(5, b.length)
        assertEquals('v', b[0])
        assertEquals("value", b.toString())
        assertTrue(b.contentEquals("value"))
    }

    @Test
    fun emptyAfterFreeze() = assertTrue(frozen("NAME", "").isEmpty())

    @Test
    fun getPrefix() = assertEquals("NAME", frozen("NAME", "value").getPrefix())

    @Test
    fun clearKeepsPrefix() {
        val b = frozen("NAME", "value").apply {
            clear()
            append("x")
        }
        assertEquals("x", b.toString())
        assertEquals("NAME", b.getPrefix())
    }

    @Test
    fun restoreDropsTheBufferedPart() = assertEquals("NAME", frozen("NAME", "value").apply { restorePrefix() }.toString())

    @Test
    fun restoreThenClearEmpties() = assertEquals("", frozen("NAME", "value").apply { restorePrefix(); clear() }.toString())

    @Test
    fun subSequenceWithPrefix() = assertEquals("al", frozen("NAME", "value").subSequence(1, 3).toString())

    /** Index -1 must not reach into the frozen prefix. */
    @Test
    fun negativeIndexThrows() {
        val b = frozen("NAME", "value")
        assertThrows<IndexOutOfBoundsException> { b[-1] }
    }

    // ----- Misuse -----

    @Test
    fun freezeTwiceThrows() {
        val b = frozen("NAME", "")
        assertThrows<IllegalStateException> { b.freezePrefix() }
    }

    @Test
    fun restoreWithoutFreezeThrows() = assertThrows<IllegalStateException> { buffer("x").restorePrefix() }

    @Test
    fun getPrefixWithoutFreezeThrows() = assertThrows<IllegalStateException> { buffer("x").getPrefix() }
}

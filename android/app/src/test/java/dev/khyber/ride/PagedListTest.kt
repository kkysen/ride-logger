package dev.khyber.ride

import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PagedListTest {
    /** Random edits, against plain lists. */
    @Test
    fun matchesAPlainList() {
        val random = Random(1)
        val max = PagedList.Max<Int> { it.toDouble() }
        var paged = PagedList.empty<Int>()
        var plain = emptyList<Int>()
        assertNull(max.of(paged))
        repeat(500) {
            // Mostly near the end, sometimes from anywhere; often right at a page's edge.
            val from = when (random.nextInt(4)) {
                0 -> random.nextInt(plain.size + 1)
                1 -> plain.size / 256 * 256
                else -> maxOf(0, plain.size - random.nextInt(20))
            }
            val tail = List(random.nextInt(300)) { random.nextInt(1000) }
            val edited = paged.replacingFrom(from, tail)
            val expected = plain.subList(0, from) + tail
            assertEquals(expected, edited.toList())
            assertEquals("the old list is unchanged", plain, paged.toList())
            assertEquals(expected.zip(plain).takeWhile { (a, b) -> a == b }.size, edited.commonPrefix(paged))
            assertEquals(expected.maxOrNull()?.toDouble(), max.of(edited))
            paged = edited
            plain = expected
        }
    }

    @Test
    fun findsTheFirstAtOrAfter() {
        val l = listOf(1L, 3L, 3L, 5L)
        assertEquals(listOf(0, 0, 1, 1, 3, 3, 4), (0L..6L).map { ns -> l.firstIndexAtOrAfter(ns) { it } })
    }
}

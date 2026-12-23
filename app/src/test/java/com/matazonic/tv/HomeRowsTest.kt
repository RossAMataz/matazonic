package com.matazonic.tv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeRowsTest {
    @Test fun emptyMeansDefaultOrder() {
        val rows = HomeRows.parse("")
        assertEquals(HomeRows.all.map { it.first }, rows.map { it.id })
        assertFalse(rows.first { it.id == "rediscover" }.shown)
        assertTrue(rows.first { it.id == "mixes" }.shown)
    }

    @Test fun savedOrderAndHiddenRowsSurviveARoundTrip() {
        val moved = HomeRows.move(HomeRows.parse(""), 3, -2)
        val hidden = HomeRows.toggle(moved, 0)
        val again = HomeRows.parse(HomeRows.encode(hidden))
        assertEquals(hidden, again)
    }

    @Test fun unknownRowsAreDroppedAndNewOnesAdded() {
        val rows = HomeRows.parse("mixes:0,nonsense:1,top:1")
        assertEquals("mixes", rows[0].id)
        assertFalse(rows[0].shown)
        assertEquals(HomeRows.all.size, rows.size)
        assertTrue(rows.none { it.id == "nonsense" })
    }

    @Test fun movingPastTheEndsChangesNothing() {
        val rows = HomeRows.parse("")
        assertEquals(rows, HomeRows.move(rows, 0, -1))
        assertEquals(rows, HomeRows.move(rows, rows.lastIndex, 1))
    }
}

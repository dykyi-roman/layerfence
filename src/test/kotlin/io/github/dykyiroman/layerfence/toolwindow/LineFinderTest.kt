package io.github.dykyiroman.layerfence.toolwindow

import org.junit.Assert.assertEquals
import org.junit.Test

class LineFinderTest {
    private val lines = listOf("<?php", "", "use App\\Db;", "class Order", "}")

    @Test
    fun `an unchanged line is taken as reported`() {
        assertEquals(2, LineFinder.find(lines, 3, "use App\\Db;"))
    }

    @Test
    fun `a line that moved is found by its text`() {
        assertEquals(2, LineFinder.find(lines, 5, "use App\\Db;"))
        assertEquals(2, LineFinder.find(lines, 40, "use App\\Db;"))
    }

    @Test
    fun `a text that is there twice or not at all leaves the reported line`() {
        assertEquals(3, LineFinder.find(lines + "use App\\Db;", 4, "use App\\Db;"))
        assertEquals(3, LineFinder.find(lines, 4, "gone"))
    }

    @Test
    fun `without a text or a line nothing is searched`() {
        assertEquals(3, LineFinder.find(lines, 4, null))
        assertEquals(0, LineFinder.find(lines, null, "}"))
        assertEquals(4, LineFinder.find(lines, 90, null))
        assertEquals(0, LineFinder.find(emptyList(), 3, "x"))
    }
}

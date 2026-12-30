package com.aktivesolutions.dalan.player

import com.aktivesolutions.dalan.player.StoryMath.Cell
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StoryMathTest {
    @Test fun sheetsAndCells() {
        val m = StoryMath(2_000, 5, 4, 95_000) // 48 frames: two full sheets of 20 and one with 8
        assertEquals(Cell(0, 0, 0), m.at(0)); assertEquals(Cell(0, 0, 0), m.at(1_999)); assertEquals(Cell(0, 0, 1), m.at(2_000))
        assertEquals(Cell(0, 1, 0), m.at(10_000)); assertEquals(Cell(0, 3, 4), m.at(39_999)); assertEquals(Cell(1, 0, 0), m.at(40_000))
        assertEquals(Cell(2, 1, 2), m.at(94_999))
        assertEquals("the end belongs to the last frame", Cell(2, 1, 2), m.at(95_000)); assertEquals(Cell(2, 1, 2), m.at(500_000))
        assertEquals(Cell(0, 0, 0), m.at(-5))
        assertEquals("no frame after the last one", Cell(0, 3, 4), StoryMath(2_000, 5, 4, 40_000).at(40_000))
    }

    @Test fun unusable() {
        assertTrue(StoryMath(2_000, 5, 5, 1).isValid)
        for (m in listOf(StoryMath(0, 10, 10, 60_000), StoryMath(2_000, 0, 5, 60_000), StoryMath(2_000, 5, 0, 60_000), StoryMath(2_000, 5, 5, 0))) assertFalse(m.isValid)
    }
}

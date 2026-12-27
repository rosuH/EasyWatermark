package me.rosuh.easywatermark.render

import androidx.compose.ui.geometry.Offset
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.min
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class WatermarkRepeatGridTest {

    /** One axis; the other one has a cell that fits. */
    private fun start(photo: Float, cell: Int, offset: Float) = repeatOrigin(photo, 10f, cell, 10, offset, 0f, null).x

    private fun center(photo: Float, cell: Int, offset: Float) = start(photo, cell, offset) + cell / 2f

    private fun offsetFor(photo: Float, cell: Int, center: Float, index: Int) =
        repeatOffsetFor(photo, 10f, cell, 10, Offset(center, 5f), index, 0, null).x

    private fun spots(at: FloatArray, reachX: Float, reachY: Float) = rotated(at, 2 * reachX, 2 * reachY, degree = 0f)

    /** The four sides of a frame, with nothing between them. */
    private fun frame(half: Float, reach: Float = 10f) =
        spots(floatArrayOf(0f, -half, -half, 0f, half, 0f, 0f, half), reach, reach)

    @Test
    fun aCellNoLargerThanThePhoto_startsAtTheOffset() {
        val spots = spots(floatArrayOf(400f, 400f), 100f, 100f)
        for (cell in listOf(1, 60, 999, 1000)) for (offset in listOf(0f, .3f, -.7f, 5.123f)) {
            val origin = repeatOrigin(1000f, 2000f, cell, 2 * cell, offset, -offset, spots)
            assertEquals(Offset(offset * 1000f, -offset * 2000f), origin)
        }
        // Nor does the axis that fits move because the other one does not.
        assertEquals(.3f * 1000f, repeatOrigin(1000f, 300f, 900, 2000, .3f, 0f, spots).x)
    }

    @Test
    fun aLargerCell_isCentredOnAWholePixel() {
        assertEquals(-500f, start(1000f, 2000, 0f))
        for (photo in listOf(999f, 1000f)) for (cell in listOf(1001, 1002, 3482, 3483)) {
            val start = start(photo, cell, 0f)
            assertEquals(floor(start), start, "$photo $cell")
            assertTrue(abs(start + cell / 2f - photo / 2f) <= .5f, "$photo $cell")
        }
    }

    @Test
    fun growingPastThePhoto_doesNotMoveTheGrid() {
        for (offset in listOf(0f, .2f, .4f, -.3f, .9f, 2.6f)) {
            val before = start(1000f, 1000, offset)
            val after = start(1000f, 1001, offset)
            val apart = abs(before - after) % 1000f
            assertTrue(min(apart, 1000f - apart) <= 4f, "offset $offset: $before to $after")
        }
    }

    /** Smaller cells store offsets of more than half a photo. They must not pass from edge to edge. */
    @Test
    fun aGrowingCell_leavesItsMarkInPlace() {
        for (offset in listOf(0f, .5f, -.5f, .58f, -.6f, .9f, 1.5f, -2.3f)) {
            val first = center(1000f, 1001, offset)
            assertTrue(first in -1f..1001f, "offset $offset: $first")
            for (cell in 1002..4000) assertEquals(first, center(1000f, cell, offset), 1f, "offset $offset cell $cell")
            // A preview of another size shows the same place.
            assertEquals(first / 1000f, center(360f, 500, offset) / 360f, .004f, "offset $offset")
        }
    }

    @Test
    fun theOffsetOfAPlace_givesThatPlaceBack() {
        val random = Random(11)
        repeat(20_000) {
            val photo = random.nextInt(1, 5000).toFloat()
            // Also one pixel more than the photo, where the marks at both edges are as near.
            val cell = photo.toInt() + if (it % 4 == 0) 1 else random.nextInt(1, 60_000)
            val wanted = if (it % 3 == 0) photo else random.nextFloat() * photo
            val offset = offsetFor(photo, cell, wanted, index = random.nextInt(-3, 4))
            assertEquals(wanted, center(photo, cell, offset), .51f, "photo $photo cell $cell")
        }
        // Cells that fit keep the column they had.
        assertEquals((130f - 2.5f * 60f) / 300f, offsetFor(300f, 60, 130f, index = 2))
        // Beyond the edge the stored offset is that of the edge.
        assertEquals(.5f, offsetFor(300f, 1000, 340f, index = 0))
        assertEquals(-.5f, offsetFor(300f, 1000, -340f, index = 0))
    }

    @Test
    fun aHeldMark_isTheNextOneOnlyOnceThatIsInThePhoto() {
        assertEquals(250f, heldMarkCenter(300f, 1000, 250f))
        assertEquals(700f, heldMarkCenter(300f, 1000, 700f))
        assertEquals(-650f, heldMarkCenter(300f, 1000, -650f))
        assertEquals(20f, heldMarkCenter(300f, 1000, 1020f))
        assertEquals(290f, heldMarkCenter(300f, 1000, -710f))
        assertEquals(120f, heldMarkCenter(300f, 1000, -2880f))
        // Cells that fit are not held back.
        assertEquals(1150f, heldMarkCenter(300f, 300, 1150f))
    }

    /** The centre of a line on the rising diagonal, in the corner that the line passes outside. */
    @Test
    fun aLineThatPassesTheCorner_movesInByOneCharacter() {
        val line = spots(FloatArray(22) { i -> (i / 2 - 5) * if (i % 2 == 0) 40f else -40f }, 25f, 25f)
        val origin = repeatOrigin(1000f, 1000f, 1600, 1600, -.5f, -.5f, line)
        assertEquals(Offset(25f, 25f), origin + Offset(800f, 800f))
        // In the other two corners it runs into the photo as far as its next character.
        val runsIn = repeatOrigin(1000f, 1000f, 1600, 1600, -.5f, .5f, line) + Offset(800f, 800f)
        assertTrue(runsIn.x <= 40f && runsIn.y >= 960f, "$runsIn")
        // Nothing moves where a character shows.
        assertEquals(Offset(-300f, -300f), repeatOrigin(1000f, 1000f, 1600, 1600, 0f, 0f, line))
    }

    @Test
    fun anEmptyMiddle_movesByTheLeastThatShowsASide() {
        assertEquals(Offset(-500f, -500f), repeatOrigin(1000f, 1000f, 2000, 2000, 0f, 0f, frame(480f)))
        // The upper side, 100 px outside, and its reach of 10; in every size of the photo the same side.
        for (scale in listOf(1f, .36f, 2.7f)) {
            val cell = (2000 * scale).toInt()
            val origin = repeatOrigin(1000f * scale, 1000f * scale, cell, cell, 0f, 0f, frame(600f * scale, 10f * scale))
            assertEquals(-500f, origin.x / scale, 2f)
            assertEquals(-390f, origin.y / scale, 4f)
            assertEquals(floor(origin.y), origin.y)
        }
    }

    @Test
    fun aSpotAlwaysShows_andTheStoredOffsetShowsTheSamePlace() {
        val random = Random(19)
        repeat(20_000) {
            val width = random.nextInt(20, 4000).toFloat()
            val height = random.nextInt(20, 4000).toFloat()
            val cellWidth = (width * (.6f + random.nextFloat() * 5f)).toInt()
            val cellHeight = (height * (.6f + random.nextFloat() * 5f)).toInt()
            val spots = spots(
                FloatArray(2 * random.nextInt(1, 9)) { i -> (random.nextFloat() - .5f) * if (i % 2 == 0) cellWidth else cellHeight },
                random.nextFloat() * 60f, random.nextFloat() * 60f,
            )
            val case = "$width x $height, cell $cellWidth x $cellHeight, ${spots.at.toList()}"
            fun origin(offset: Offset) = repeatOrigin(width, height, cellWidth, cellHeight, offset.x, offset.y, spots)
            fun shows(origin: Offset) = (0 until spots.at.size / 2).any { i ->
                fun inside(photo: Float, cell: Int, at: Float) = cell <= photo || at.mod(cell.toFloat()) in 0f..photo
                inside(width, cellWidth, origin.x + cellWidth / 2f + spots.at[2 * i]) &&
                    inside(height, cellHeight, origin.y + cellHeight / 2f + spots.at[2 * i + 1])
            }
            val dragged = Offset(random.nextFloat() * width, random.nextFloat() * height)
            val offset = repeatOffsetFor(width, height, cellWidth, cellHeight, dragged, 0, 0, spots)
            val shown = origin(offset)
            assertTrue(shows(shown), "$dragged $case")
            assertTrue(shows(origin(Offset(random.nextFloat() * 6f - 3f, random.nextFloat() * 6f - 3f))), case)
            // The next drag starts there. A centre outside the photo cannot be stored exactly.
            val center = shown + Offset(cellWidth / 2f, cellHeight / 2f)
            if (center.x !in 0f..width || center.y !in 0f..height) return@repeat
            val again = origin(repeatOffsetFor(width, height, cellWidth, cellHeight, center, 0, 0, spots))
            assertTrue((again - shown).getDistance() <= 1f, "$shown then $again: $case")
        }
    }
}

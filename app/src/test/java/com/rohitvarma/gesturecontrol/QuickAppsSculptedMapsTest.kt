package com.rohitvarma.gesturecontrol

import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The baked maps themselves, read from the PNGs: sizes, packing, mirror and measured edges. */
class QuickAppsSculptedMapsTest {
    private val folder = listOf(File("src/main/res/drawable-nodpi"), File("app/src/main/res/drawable-nodpi"))
        .first(File::isDirectory)

    private fun map(name: String, rows: Int): BufferedImage {
        val file = File(folder, "qa_sculpted_$name${if (rows == 4) "" else "_rows$rows"}.png")
        return checkNotNull(ImageIO.read(file)) { "Cannot read $file" }
    }

    private fun alpha(image: BufferedImage, x: Int, y: Int) = image.getRGB(x, y) ushr 24

    private val names = mapOf(
        SculptedInteriorKind.SPIRAL to listOf("spiral"),
        SculptedInteriorKind.CORE to listOf("core"),
        SculptedInteriorKind.CANTILEVER to listOf("cantilever", "cantilever_mirrored"),
        SculptedInteriorKind.TENSION to listOf("tension"),
        SculptedInteriorKind.LATTICE to listOf("lattice"),
    )

    @Test
    fun everyMapIsTwiceItsSourceSizeWithNoGrain() {
        for (name in names.values.flatten()) for (rows in 1..4) {
            val image = map(name, rows)
            assertEquals(name, SculptedInteriorGeometry.SOURCE_WIDTH * 2, image.width.toFloat(), 0f)
            assertEquals(name, SculptedInteriorGeometry.sourceHeight(rows) * 2, image.height.toFloat(), 0f)
            // Blue carried grain worth at most 0.3 of a step; it is zero so the maps compress.
            for (y in 0 until image.height step 7) for (x in 0 until image.width step 7) {
                assertEquals("$name $rows at $x,$y", 0, image.getRGB(x, y) and 0xFF)
            }
        }
    }

    @Test
    fun mirroredCantileverIsTheSameOutlineReflected() {
        // The mirrored maps were baked later, in a newer Chrome: its shadow blur differs by up
        // to 4 of 255 in coverage. The outline itself is identical.
        for (rows in 1..4) {
            val plain = map("cantilever", rows)
            val mirrored = map("cantilever_mirrored", rows)
            for (y in 0 until plain.height) for (x in 0 until plain.width) {
                val difference = alpha(plain, plain.width - 1 - x, y) - alpha(mirrored, x, y)
                assertTrue("rows $rows at $x,$y: $difference", kotlin.math.abs(difference) <= 4)
            }
        }
    }

    @Test
    fun bodyEdgesMatchTheMaps() {
        // Above 200 is the solid body; the cast shadow never exceeds two thirds coverage.
        for ((kind, kindNames) in names) {
            var top = Float.MAX_VALUE
            for (name in kindNames) for (rows in 1..4) {
                val image = map(name, rows)
                for (x in (image.width * 0.1f).toInt() until (image.width * 0.9f).toInt()) {
                    val y = (0 until image.height).firstOrNull { alpha(image, x, it) > 200 } ?: continue
                    top = minOf(top, y / 2f)
                }
            }
            assertEquals(kind.name, kind.bodyTop, top, 0.5f)

            val image = map(kindNames.first(), 4)
            var bottom = 0f
            for (x in (image.width * 0.42f).toInt() until (image.width * 0.58f).toInt()) {
                val y = (image.height - 1 downTo 0).firstOrNull { alpha(image, x, it) > 200 } ?: continue
                bottom = maxOf(bottom, y / 2f)
            }
            val lastRow = SculptedInteriorGeometry.SOURCE_FIRST_Y + 3 * SculptedInteriorGeometry.SOURCE_ROW_STEP
            assertEquals(kind.name, kind.bodyBottom, bottom - lastRow, 0.5f)
        }
    }

    @Test
    fun tensionSidesClearASquareIconInTheOuterColumns() {
        // A square icon at 115% on the Pixel's card reaches 29 draft px from the side.
        for (rows in 1..4) {
            val image = map("tension", rows)
            for (row in 0 until rows) {
                val y = ((SculptedInteriorGeometry.SOURCE_FIRST_Y + row * SculptedInteriorGeometry.SOURCE_ROW_STEP) * 2).toInt()
                val left = (0 until image.width).first { alpha(image, it, y) > 200 } / 2f
                val right = (image.width - 1 downTo 0).first { alpha(image, it, y) > 200 } / 2f
                assertTrue("rows $rows row $row left $left", left <= 29f)
                assertTrue("rows $rows row $row right $right", right >= SculptedInteriorGeometry.SOURCE_WIDTH - 29f)
            }
        }
    }

    @Test
    fun floorFillsEveryOpeningBetweenTheApps() {
        for ((kind, kindNames) in names) {
            if (!kind.hasOpenings) continue
            for (name in kindNames) for (rows in 1..4) {
                val image = map(name, rows)
                val width = image.width / 2
                val height = image.height / 2
                // As the app does: the solid body at the drafts' own pixels.
                val body = BooleanArray(width * height) { index ->
                    val x = (index % width) * 2
                    val y = (index / width) * 2
                    (0..1).any { dy -> (0..1).any { dx -> alpha(image, x + dx, y + dy) > SculptedFloor.BODY_ALPHA } }
                }
                val floor = SculptedFloor.coverage(body, width, height)
                val xs = listOf(65f, 168f, 272f, 375f)
                val ys = (0 until rows).map { SculptedInteriorGeometry.SOURCE_FIRST_Y + it * SculptedInteriorGeometry.SOURCE_ROW_STEP }
                // Every point between neighbouring apps is either the shape or its floor.
                val between = xs.zipWithNext { a, b -> (a + b) / 2 }.flatMap { x -> ys.map { y -> x to y } } +
                    ys.zipWithNext { a, b -> (a + b) / 2 }.flatMap { y -> xs.map { x -> x to y } } +
                    xs.zipWithNext { a, b -> (a + b) / 2 }.flatMap { x -> ys.zipWithNext { a, b -> x to (a + b) / 2 } }
                for ((x, y) in between) {
                    val index = y.toInt() * width + x.toInt()
                    assertTrue("$name $rows at $x,$y", body[index] || (floor[index].toInt() and 0xFF) == 255)
                }
                // Notches in the outline itself stay open: outside the body, floor lies only
                // within the apps' rows, or between the shelves and spiral turns that run past them.
                for (index in floor.indices) {
                    if (body[index] || floor[index].toInt() == 0) continue
                    val x = index % width
                    val y = index / width
                    val withinRows = y >= ys.first() - 6 && y <= ys.last() + 6
                    val withinColumns = x >= xs.first() - 6 && x <= xs.last() + 6
                    when (kind) {
                        SculptedInteriorKind.LATTICE -> assertTrue("$name $rows notch at $x,$y", withinRows && withinColumns)
                        SculptedInteriorKind.CORE -> assertTrue("$name $rows notch at $x,$y", rows > 1)
                        else -> Unit
                    }
                }
                // Nothing of the floor reaches the image's edge, where only shadow may lie.
                for (x in 0 until width) {
                    assertEquals("$name $rows top", 0, floor[x].toInt())
                    assertEquals("$name $rows bottom", 0, floor[(height - 1) * width + x].toInt())
                }
            }
        }
    }

    @Test
    fun distanceTransformIsExact() {
        val random = java.util.Random(7)
        val width = 23
        val height = 17
        val target = BooleanArray(width * height) { random.nextInt(9) == 0 }
        val distances = SculptedFloor.squaredDistances(target, width, height)
        for (index in target.indices) {
            var best = Float.MAX_VALUE
            for (other in target.indices) if (target[other]) {
                val dx = (index % width - other % width).toFloat()
                val dy = (index / width - other / width).toFloat()
                best = minOf(best, dx * dx + dy * dy)
            }
            assertEquals("cell $index", best, distances[index], 0.001f)
        }
    }

    @Test
    fun folderHeaderRestsOnTheEdgeAndClearsTheIcons() {
        for (kind in SculptedInteriorKind.entries) for (room in listOf(0f, 10f, 16f)) {
            for (iconScale in listOf(0.6f, 1f, 1.15f)) {
                val first = room + 25f
                val iconHalf = 21f * iconScale
                val drop = SculptedInteriorGeometry.folderHeaderDrop(kind.bodyTop, first, 10f, 8f, iconHalf)
                val bottom = -8f + drop // relative to the grid's top
                val edge = -10f + kind.bodyTop / SculptedInteriorGeometry.SOURCE_FIRST_Y * (first + 10f)
                assertTrue("$kind $room $iconScale", drop >= 0f)
                assertTrue("$kind $room $iconScale", bottom <= first - iconHalf - 2f + 0.001f)
                assertTrue("$kind $room $iconScale", bottom <= edge + 2f + 0.001f)
            }
        }
        // Rohit's Tension (room 16, icons 105%): the header comes 15 dp down, onto the edge.
        assertEquals(14.95f, SculptedInteriorGeometry.folderHeaderDrop(17f, 41f, 10f, 8f, 22.05f), 0.01f)
    }

    @Test
    fun pageDotsSitUnderTheEdgeAndClearTheLastRow() {
        for (kind in SculptedInteriorKind.entries) for (room in listOf(0f, 10f, 16f)) {
            for (iconScale in listOf(0.6f, 1f, 1.15f)) {
                val iconHalf = 21f * iconScale
                val lift = SculptedInteriorGeometry.pageDotsLift(
                    kind.bodyBottom, room + 25f, 58f, 4 * 58f + room * 2, 14f, iconHalf,
                )
                val lastRow = room + 25f + 3 * 58f - (4 * 58f + room * 2)
                assertTrue("$kind $room $iconScale", lift <= 0f)
                assertTrue("$kind $room $iconScale", lift >= lastRow + iconHalf + 2f - 0.001f)
            }
        }
        // Rohit's Tension: the dots rise 24 dp, to 2 dp under the shape's lowest middle.
        assertEquals(-24.09f, SculptedInteriorGeometry.pageDotsLift(28f, 41f, 58f, 264f, 14f, 22.05f), 0.01f)
    }
}

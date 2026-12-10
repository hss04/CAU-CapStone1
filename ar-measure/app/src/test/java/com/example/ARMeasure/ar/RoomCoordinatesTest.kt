package com.example.ARMeasure.ar

import org.junit.Assert.*
import org.junit.Test
import com.example.ARMeasure.ar.RoomAreaCalculator.WorldPoint as W

class RoomCoordinatesTest {
    private val world = listOf(W(10.0, 1.8, 20.0), W(13.0, 0.2, 20.0),
        W(13.0, 2.4, 24.0), W(10.0, -1.0, 24.0))

    @Test fun firstCornerIsExactlyOriginAndAllHeightsAreZero() {
        val points = RoomCoordinates.normalize(world)
        assertEquals(0.0, points[0].x, 0.0)
        assertEquals(0.0, points[0].y, 0.0)
        assertEquals(0.0, points[0].z, 0.0)
        assertTrue(points.all { it.y == 0.0 })
        assertEquals(listOf(0, 1, 2, 3), points.map { it.orderIndex })
        assertEquals(listOf(0.0, 3.0, 3.0, 0.0), points.map { it.x })
        assertEquals(listOf(0.0, 0.0, 4.0, 4.0), points.map { it.z })
    }
    @Test fun translatedWorldCoordinatesGiveTheSameLocalRoom() {
        val moved = world.map { W(it.x - 100.0, it.y + 200.0, it.z + 300.0) }
        assertEquals(RoomCoordinates.normalize(world), RoomCoordinates.normalize(moved))
    }
    @Test fun normalizationPreservesAreaAndPerimeter() {
        val local = RoomCoordinates.normalize(world).map { it.floorPoint() }
        val result = RoomAreaCalculator.calculate(local)!!
        assertEquals(12.0, result.areaSquareMeters, 1e-9)
        assertEquals(14.0, result.perimeterMeters, 1e-9)
    }
    @Test fun negativeRelativeCoordinatesArePreserved() {
        val local = RoomCoordinates.normalize(listOf(W(4.0, 10.0, 5.0), W(1.0, 0.0, 2.0)))
        assertEquals(-3.0, local[1].x, 0.0)
        assertEquals(-3.0, local[1].z, 0.0)
    }
    @Test fun emptyAndInProgressRoomsHaveCorrectOrigins() {
        assertTrue(RoomCoordinates.normalize(emptyList()).isEmpty())
        assertEquals(listOf(RoomCoordinates.Corner(0, 0.0, 0.0)),
            RoomCoordinates.normalize(world.take(1)))
    }
    @Test fun restartingWithAnotherFirstPointChangesTheOrigin() {
        val local = RoomCoordinates.normalize(world.drop(1))
        assertEquals(RoomCoordinates.Corner(0, 0.0, 0.0), local[0])
        assertEquals(-3.0, local.last().x, 0.0)
        assertEquals(4.0, local.last().z, 0.0)
    }
}

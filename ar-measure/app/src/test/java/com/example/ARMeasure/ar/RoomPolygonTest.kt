package com.example.ARMeasure.ar

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import com.example.ARMeasure.ar.RoomAreaCalculator.FloorPoint as P
import com.example.ARMeasure.ar.RoomAreaCalculator.WorldPoint as W

class RoomPolygonTest {
    private val lRoom = listOf(P(0.0, 0.0), P(4.0, 0.0), P(4.0, 2.0),
        P(2.0, 2.0), P(2.0, 4.0), P(0.0, 4.0))

    @Test fun sixCornerLRoomHasCorrectAreaAndPerimeter() {
        val result = RoomAreaCalculator.calculate(lRoom)!!
        assertEquals(12.0, result.areaSquareMeters, 1e-9)
        assertEquals(16.0, result.perimeterMeters, 1e-9)
        assertEquals(6, result.edgeMeters.size)
        assertEquals(4.0, result.edgeMeters.last(), 1e-9)
    }
    @Test fun eightCornerURoomHasCorrectAreaAndPerimeter() {
        val uRoom = listOf(P(0.0, 0.0), P(6.0, 0.0), P(6.0, 6.0), P(4.0, 6.0),
            P(4.0, 2.0), P(2.0, 2.0), P(2.0, 6.0), P(0.0, 6.0))
        val result = RoomAreaCalculator.calculate(uRoom)!!
        assertEquals(28.0, result.areaSquareMeters, 1e-9)
        assertEquals(32.0, result.perimeterMeters, 1e-9)
    }
    @Test fun fiveCornerRoomDoesNotStopAtFourthPoint() {
        val points = listOf(P(0.0, 0.0), P(4.0, 0.0), P(4.0, 2.0), P(2.0, 4.0), P(0.0, 2.0))
        assertEquals(12.0, RoomAreaCalculator.calculate(points)!!.areaSquareMeters, 1e-9)
        assertEquals(5, RoomAreaCalculator.calculate(points)!!.edgeMeters.size)
    }
    @Test fun clockwiseAndCounterclockwiseConcaveBoundariesAgree() {
        assertEquals(12.0, RoomAreaCalculator.calculate(lRoom.reversed())!!.areaSquareMeters, 1e-9)
    }
    @Test fun openBoundaryDoesNotPrematurelyCloseToOrigin() {
        val incomplete = listOf(P(0.0, 0.0), P(4.0, 0.0), P(4.0, 4.0),
            P(0.0, 4.0), P(0.0, 1.0), P(3.0, 1.0), P(3.0, 3.0))
        assertNull(RoomAreaCalculator.validate(incomplete, closed = false))
        assertEquals(RoomAreaCalculator.Error.CROSSED_EDGES,
            RoomAreaCalculator.validate(incomplete, closed = true))
    }
    @Test fun crossingAnEarlierEdgeIsRejectedDuringPlacement() {
        val crossed = listOf(P(0.0, 0.0), P(4.0, 0.0), P(4.0, 4.0), P(0.0, 4.0), P(2.0, -1.0))
        assertEquals(RoomAreaCalculator.Error.CROSSED_EDGES,
            RoomAreaCalculator.validate(crossed, closed = false))
    }
    @Test fun manyPointsKeepOrderOriginAndZeroHeights() {
        val count = 64
        val world = (0 until count).map { i ->
            val angle = 2.0 * PI * i / count
            W(10.0 + 5.0 * cos(angle), i.toDouble(), 20.0 + 5.0 * sin(angle))
        }
        val local = RoomCoordinates.normalize(world)
        assertEquals(count, local.size)
        assertEquals((0 until count).toList(), local.map { it.orderIndex })
        assertEquals(RoomCoordinates.Corner(0, 0.0, 0.0), local.first())
        assertTrue(local.all { it.y == 0.0 })
        val result = RoomAreaCalculator.calculate(local.map { it.floorPoint() })!!
        val expectedArea = count * 25.0 * sin(2.0 * PI / count) / 2.0
        assertEquals(expectedArea, result.areaSquareMeters, 1e-8)
        assertEquals(count, result.edgeMeters.size)
    }
    @Test fun fewerThanFourPointsCannotCompleteMeasurement() {
        assertNull(RoomAreaCalculator.calculate(listOf(P(0.0, 0.0), P(4.0, 0.0), P(0.0, 3.0))))
    }
}

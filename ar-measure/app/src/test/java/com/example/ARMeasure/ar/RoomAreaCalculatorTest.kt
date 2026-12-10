package com.example.ARMeasure.ar

import org.junit.Assert.*
import org.junit.Test
import com.example.ARMeasure.ar.RoomAreaCalculator.FloorPoint as P

class RoomAreaCalculatorTest {
    private val rectangle = listOf(P(0.0, 0.0), P(3.0, 0.0), P(3.0, 4.0), P(0.0, 4.0))

    @Test fun rectangleHasAreaAndFourClosingEdges() {
        val result = RoomAreaCalculator.calculate(rectangle)!!
        assertEquals(12.0, result.areaSquareMeters, 1e-9)
        assertEquals(listOf(3.0, 4.0, 3.0, 4.0), result.edgeMeters)
        assertEquals(14.0, result.perimeterMeters, 1e-9)
    }
    @Test fun differentCornerHeightsDoNotAffectFloorAreaOrLengths() {
        val varyingHeights = listOf(-1.0, 0.6, 2.4, 10.0)
        val projected = rectangle.mapIndexed { i, p ->
            RoomAreaCalculator.projectToFloor(RoomAreaCalculator.WorldPoint(p.x, varyingHeights[i], p.z))
        }
        assertEquals(rectangle, projected)
        assertEquals(RoomAreaCalculator.calculate(rectangle), RoomAreaCalculator.calculate(projected))
        assertEquals(12.0, RoomAreaCalculator.calculate(projected)!!.areaSquareMeters, 1e-9)
        assertEquals(14.0, RoomAreaCalculator.calculate(projected)!!.perimeterMeters, 1e-9)
    }
    @Test fun sameHorizontalCornerAtDifferentHeightsIsStillDuplicate() {
        val points = listOf(
            RoomAreaCalculator.WorldPoint(1.0, 0.0, 2.0),
            RoomAreaCalculator.WorldPoint(1.0, 3.0, 2.0)
        ).map(RoomAreaCalculator::projectToFloor)
        assertEquals(RoomAreaCalculator.Error.TOO_CLOSE, RoomAreaCalculator.validate(points))
    }
    @Test fun clockwiseAndCounterclockwiseAgree() {
        assertEquals(12.0, RoomAreaCalculator.calculate(rectangle.reversed())!!.areaSquareMeters, 1e-9)
    }
    @Test fun arbitraryQuadrilateralUsesPolygonArea() {
        val points = listOf(P(0.0, 0.0), P(4.0, 0.0), P(3.0, 3.0), P(1.0, 3.0))
        assertEquals(9.0, RoomAreaCalculator.calculate(points)!!.areaSquareMeters, 1e-9)
    }
    @Test fun concaveRoomBoundaryIsAccepted() {
        val points = listOf(P(0.0, 0.0), P(4.0, 0.0), P(1.0, 1.0), P(0.0, 4.0))
        assertEquals(4.0, RoomAreaCalculator.calculate(points)!!.areaSquareMeters, 1e-9)
    }
    @Test fun rotationAndTranslationPreserveArea() {
        val rotated = rectangle.map { P(1000.0 - it.z, -2000.0 + it.x) }
        assertEquals(12.0, RoomAreaCalculator.calculate(rotated)!!.areaSquareMeters, 1e-9)
    }
    @Test fun crossedEdgesCannotReportMisleadingArea() {
        val crossed = listOf(rectangle[0], rectangle[2], rectangle[1], rectangle[3])
        assertEquals(RoomAreaCalculator.Error.CROSSED_EDGES, RoomAreaCalculator.validate(crossed))
        assertNull(RoomAreaCalculator.calculate(crossed))
    }
    @Test fun duplicateAndNearDuplicateCornersAreRejected() {
        assertEquals(RoomAreaCalculator.Error.TOO_CLOSE,
            RoomAreaCalculator.validate(rectangle.take(3) + rectangle[0]))
        assertEquals(RoomAreaCalculator.Error.TOO_CLOSE,
            RoomAreaCalculator.validate(listOf(P(0.0, 0.0), P(0.02, 0.01))))
    }
    @Test fun collinearCornersAreRejected() {
        assertEquals(RoomAreaCalculator.Error.DEGENERATE,
            RoomAreaCalculator.validate(listOf(P(0.0, 0.0), P(1.0, 1.0), P(2.0, 2.0))))
    }
    @Test fun incompleteMeasurementDoesNotShowArea() {
        for (size in 0..3) assertNull(RoomAreaCalculator.calculate(rectangle.take(size)))
    }
    @Test fun undoAndReplacingFourthCornerRecomputesArea() {
        val undone = rectangle.dropLast(1)
        assertNull(RoomAreaCalculator.calculate(undone))
        assertEquals(9.0, RoomAreaCalculator.calculate(undone + P(0.0, 2.0))!!.areaSquareMeters, 1e-9)
    }
    @Test fun invalidNumericalDataAndTinyAreaAreRejected() {
        assertEquals(RoomAreaCalculator.Error.DEGENERATE,
            RoomAreaCalculator.validate(listOf(P(Double.NaN, 1.0))))
        assertNull(RoomAreaCalculator.calculate(listOf(P(0.0, 0.0), P(0.06, 0.0),
            P(0.06, 0.06), P(0.0, 0.06))))
    }
}

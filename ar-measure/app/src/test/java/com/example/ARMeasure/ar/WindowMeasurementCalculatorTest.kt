package com.example.ARMeasure.ar

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin
import com.example.ARMeasure.ar.WindowMeasurementCalculator.Point3 as P
import com.example.ARMeasure.ar.RoomCoordinates.Corner as C

class WindowMeasurementCalculatorTest {
    private val room=listOf(C(0,0.0,0.0),C(1,4.0,0.0),C(2,4.0,3.0),C(3,0.0,3.0))
    private val wall=WindowMeasurementCalculator.wall(room,0)!!
    private val points=listOf(P(2.0,0.0,0.0),P(1.0,0.8,0.0),P(3.0,0.8,0.0),P(3.0,2.0,0.0),P(1.0,2.0,0.0))
    @Test fun widthHeightSillAndTopAreSeparateValues() {
        val w=WindowMeasurementCalculator.calculate(wall,points,0,"window-test")!!
        assertEquals(0.8,w.sillHeightMeters,0.0)
        assertEquals(2.0,w.widthMeters,0.0)
        assertEquals(1.2,w.heightMeters,1e-9)
        assertEquals(2.0,w.topHeightMeters,0.0)
        assertEquals(2.4,w.areaSquareMeters,1e-9)
        assertEquals(0,w.wallIndex)
        assertEquals(listOf(0,1,2,3),w.corners.map { it.orderIndex })
        assertEquals(listOf(0.8,0.8,2.0,2.0),w.corners.map { it.y })
    }
    @Test fun everyIntermediateStepIsValid() {
        for (count in 1..5) assertNull(WindowMeasurementCalculator.validate(wall,points.take(count)))
    }
    @Test fun incompleteWindowIsNotSaved() {
        for (count in 0..4) assertNull(WindowMeasurementCalculator.calculate(wall,points.take(count),0))
    }
    @Test fun reversedBottomEdgeIsRejectedWithUsefulError() {
        assertEquals(WindowMeasurementCalculator.Error.WRONG_LEFT_RIGHT,
            WindowMeasurementCalculator.validate(wall,listOf(points[0],points[2],points[1])))
    }
    @Test fun clockwiseRoomUsesPhysicalLeftAndRightCorrectly() {
        val reversed=listOf(room[0],room[3],room[2],room[1]).mapIndexed { i,v->C(i,v.x,v.z) }
        val other=WindowMeasurementCalculator.wall(reversed,3)!!
        assertEquals(-1.0,other.leftToRightSign,0.0)
        assertNull(WindowMeasurementCalculator.validate(other,points))
        assertEquals(2.0,WindowMeasurementCalculator.calculate(other,points,0)!!.widthMeters,1e-9)
    }
    @Test fun allFourWallDirectionsCanBeMeasured() {
        for (index in room.indices) {
            val side=WindowMeasurementCalculator.wall(room,index)!!
            val left=if(side.leftToRightSign>0) 0.5 else side.length-0.5
            val right=left+side.leftToRightSign*1.0
            val input=listOf(side.point(1.0,0.0),side.point(left,0.9),side.point(right,0.9),side.point(right,2.1),side.point(left,2.1))
            val w=WindowMeasurementCalculator.calculate(side,input,0)!!
            assertEquals(1.0,w.widthMeters,1e-9)
            assertEquals(1.2,w.heightMeters,1e-9)
            assertEquals(0.9,w.sillHeightMeters,1e-9)
        }
    }
    @Test fun wallSelectionChecksIndexAndGeometry() {
        assertNull(WindowMeasurementCalculator.wall(room,-1))
        assertNull(WindowMeasurementCalculator.wall(room,4))
        assertNull(WindowMeasurementCalculator.wall(emptyList(),0))
    }
    @Test fun floorReferenceMustBeZeroHeight() {
        assertEquals(WindowMeasurementCalculator.Error.BELOW_FLOOR,
            WindowMeasurementCalculator.validate(wall,listOf(P(1.0,1.0,0.0))))
    }
    @Test fun floorPointOnWrongWallIsRejected() {
        assertEquals(WindowMeasurementCalculator.Error.OFF_WALL,
            WindowMeasurementCalculator.validate(wall,listOf(P(1.0,0.0,1.0))))
    }
    @Test fun pointBeyondWallEndIsRejected() {
        assertEquals(WindowMeasurementCalculator.Error.OUTSIDE_WALL,
            WindowMeasurementCalculator.validate(wall,listOf(P(4.5,0.0,0.0))))
    }
    @Test fun cornerBelowRealFloorIsRejected() {
        assertEquals(WindowMeasurementCalculator.Error.BELOW_FLOOR,
            WindowMeasurementCalculator.validate(wall,listOf(points[0],P(1.0,-0.1,0.0))))
    }
    @Test fun wrongUpperRightCornerIsRejected() {
        val invalid=points.take(3)+P(1.5,2.0,0.0)
        assertEquals(WindowMeasurementCalculator.Error.MISALIGNED,WindowMeasurementCalculator.validate(wall,invalid))
    }
    @Test fun upperLeftBelowTheWindowIsRejected() {
        val invalid=points.take(4)+P(1.0,0.5,0.0)
        assertEquals(WindowMeasurementCalculator.Error.TOO_SMALL,WindowMeasurementCalculator.validate(wall,invalid))
    }
    @Test fun duplicateBottomPointsCannotBecomeAWindow() {
        assertEquals(WindowMeasurementCalculator.Error.TOO_SMALL,
            WindowMeasurementCalculator.validate(wall,listOf(points[0],points[1],points[1])))
    }
    @Test fun nonFiniteDataIsRejected() {
        assertEquals(WindowMeasurementCalculator.Error.NON_FINITE,
            WindowMeasurementCalculator.validate(wall,listOf(P(Double.NaN,0.0,0.0))))
    }
    @Test fun smallNoiseIsProjectedToARectangularOpening() {
        val noisy=listOf(P(2.0,0.0,0.1),P(1.01,0.81,0.03),P(2.99,0.79,-0.02),P(3.01,2.01,0.01),P(0.99,1.99,-0.02))
        val w=WindowMeasurementCalculator.calculate(wall,noisy,0)!!
        assertEquals(2.0,w.widthMeters,1e-9)
        assertEquals(1.2,w.heightMeters,1e-9)
        assertTrue(w.corners.all { it.z==0.0 })
        assertEquals(0.1,w.maxPlaneResidualMeters,1e-9)
        assertEquals(noisy.drop(1),w.measuredCorners)
    }
    @Test fun translatedAndRotatedRoomsPreserveWindowDimensions() {
        for(angle in listOf(0.0,0.4,1.2,2.7,4.5)) {
            fun rotate(v:P)=P(10+v.x*cos(angle)-v.z*sin(angle),v.y,20+v.x*sin(angle)+v.z*cos(angle))
            val transformedRoom=room.map { c->rotate(P(c.x,0.0,c.z)) }.mapIndexed { i,v->C(i,v.x,v.z) }
            val transformedWall=WindowMeasurementCalculator.wall(transformedRoom,0)!!
            val w=WindowMeasurementCalculator.calculate(transformedWall,points.map { rotate(it) },0)!!
            assertEquals(2.0,w.widthMeters,0.002)
            assertEquals(1.2,w.heightMeters,0.001)
            assertEquals(0.8,w.sillHeightMeters,0.001)
        }
    }
    @Test fun firstRoomCornerHeightDoesNotSetWindowFloor() {
        val floorY=3.5
        val raw=points.map { P(it.x,it.y+floorY,it.z) }
        val local=raw.map { P(it.x,it.y-raw.first().y,it.z) }
        assertEquals(0.8,WindowMeasurementCalculator.calculate(wall,local,0)!!.sillHeightMeters,1e-9)
    }
    @Test fun undoThenReplaceLastCornerHasNoOldValueLeak() {
        val incomplete=points.dropLast(1)
        assertNull(WindowMeasurementCalculator.calculate(wall,incomplete,0))
        val corrected=incomplete+P(1.0,2.04,0.0)
        assertEquals(1.22,WindowMeasurementCalculator.calculate(wall,corrected,0)!!.heightMeters,1e-9)
    }
    @Test fun twoWindowsCanShareOneWallWithDistinctIds() {
        val a=WindowMeasurementCalculator.calculate(wall,points,0,"a")!!
        val b=WindowMeasurementCalculator.calculate(wall,points.map { P(it.x*0.5,it.y,it.z) },0,"b")!!
        val saved=RoomCoordinates.SavedRoom(room,0,listOf(a,b))
        assertEquals(2,saved.windows.size)
        assertNotEquals(saved.windows[0].windowId,saved.windows[1].windowId)
        assertEquals(2.0,a.widthMeters,1e-9)
        assertEquals(1.0,b.widthMeters,1e-9)
    }
    @Test fun concaveSixCornerRoomCanContainAWindow() {
        val l=listOf(C(0,0.0,0.0),C(1,4.0,0.0),C(2,4.0,2.0),C(3,2.0,2.0),C(4,2.0,4.0),C(5,0.0,4.0))
        assertNotNull(WindowMeasurementCalculator.calculate(WindowMeasurementCalculator.wall(l,0)!!,points,0))
    }
    @Test fun wallRayCalculatesTrueVerticalHeightRatherThanSlantDistance() {
        val hit=WindowMeasurementCalculator.intersectRay(wall,P(2.0,1.5,2.0),P(0.0,-0.35,-1.0))!!
        assertEquals(2.0,hit.x,1e-9)
        assertEquals(0.8,hit.y,1e-9)
        assertEquals(0.0,hit.z,1e-9)
    }
    @Test fun rayPointingAwayFromWallIsRejected() {
        assertNull(WindowMeasurementCalculator.intersectRay(wall,P(2.0,1.5,2.0),P(0.0,0.0,1.0)))
    }
    @Test fun rayParallelToWallIsRejected() {
        assertNull(WindowMeasurementCalculator.intersectRay(wall,P(2.0,1.5,2.0),P(1.0,0.0,0.0)))
    }
    @Test fun excessivelyDistantRayIsRejected() {
        assertNull(WindowMeasurementCalculator.intersectRay(wall,P(2.0,1.5,25.0),P(0.0,0.0,-1.0)))
    }
}

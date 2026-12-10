package com.example.ARMeasure.ar

import kotlin.math.abs

/** Room-local axes keep ARCore's horizontal orientation; point 1 becomes the origin. */
object RoomCoordinates {
    data class Corner(val orderIndex: Int, val x: Double, val z: Double) {
        val y: Double get() = 0.0
        fun floorPoint() = RoomAreaCalculator.FloorPoint(x, z)
    }
    data class SavedRoom(val corners: List<Corner>, val savedAtMillis: Long,
        val windows: List<WindowMeasurementCalculator.Measurement> = emptyList())

    fun normalize(points: List<RoomAreaCalculator.WorldPoint>): List<Corner> {
        require(points.all { it.x.isFinite() && it.z.isFinite() })
        val origin = points.firstOrNull() ?: return emptyList()
        fun withoutNegativeZero(value: Double) = if (abs(value) < 1e-9) 0.0 else value
        return points.mapIndexed { index, point ->
            Corner(index, withoutNegativeZero(point.x - origin.x),
                withoutNegativeZero(point.z - origin.z))
        }
    }
}

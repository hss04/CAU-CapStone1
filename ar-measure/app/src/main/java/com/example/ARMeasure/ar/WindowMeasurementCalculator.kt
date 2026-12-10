package com.example.ARMeasure.ar

import kotlin.math.abs
import kotlin.math.hypot
import java.util.UUID

/** Heights are relative to a separately selected real floor, never the first room anchor. */
object WindowMeasurementCalculator {
    data class Point3(val x: Double, val y: Double, val z: Double) {
        fun finite() = x.isFinite() && y.isFinite() && z.isFinite()
    }
    data class Corner(val orderIndex: Int, val x: Double, val y: Double, val z: Double) {
        fun point() = Point3(x, y, z)
    }
    data class Wall(val index: Int, val startX: Double, val startZ: Double,
        val ux: Double, val uz: Double, val length: Double, val leftToRightSign: Double) {
        fun along(point: Point3) = (point.x - startX) * ux + (point.z - startZ) * uz
        fun offset(point: Point3) = (point.x - startX) * -uz + (point.z - startZ) * ux
        fun point(along: Double, height: Double) = Point3(startX + along * ux, height, startZ + along * uz)
    }
    data class Measurement(
        val windowId: String, val wallIndex: Int, val floorReference: Point3,
        val corners: List<Corner>, val measuredCorners: List<Point3>,
        val maxPlaneResidualMeters: Double, val savedAtMillis: Long
    ) {
        val sillHeightMeters: Double get() = corners[0].y
        val widthMeters: Double get() = hypot(corners[1].x - corners[0].x, corners[1].z - corners[0].z)
        val heightMeters: Double get() = corners[3].y - corners[0].y
        val topHeightMeters: Double get() = corners[3].y
        val areaSquareMeters: Double get() = widthMeters * heightMeters
    }
    enum class Error { INVALID_WALL, NON_FINITE, OFF_WALL, OUTSIDE_WALL, BELOW_FLOOR,
        WRONG_LEFT_RIGHT, TOO_SMALL, MISALIGNED, WRONG_POINT_COUNT }
    const val MAX_PLANE_OFFSET_METERS = 0.35
    const val MAX_ALIGNMENT_ERROR_METERS = 0.15
    const val MIN_SIZE_METERS = 0.05

    fun wall(room: List<RoomCoordinates.Corner>, index: Int): Wall? {
        if (room.size < 4 || index !in room.indices ||
            RoomAreaCalculator.calculate(room.map { it.floorPoint() }) == null) return null
        val a = room[index]; val b = room[(index + 1) % room.size]
        val length = hypot(b.x - a.x, b.z - a.z)
        if (length < MIN_SIZE_METERS) return null
        val areaSign = room.indices.sumOf { i ->
            val c = room[i]; val d = room[(i + 1) % room.size]
            c.x * d.z - d.x * c.z
        }
        // From inside looking outward, screen-right is outward cross up.
        val sign = if (areaSign > 0.0) 1.0 else -1.0
        return Wall(index, a.x, a.z, (b.x-a.x)/length, (b.z-a.z)/length, length, sign)
    }

    /** points[0] is the floor reference with y=0; then LL, LR, UR, UL in that order. */
    fun validate(wall: Wall, points: List<Point3>): Error? {
        if (points.size > 5) return Error.WRONG_POINT_COUNT
        if (points.any { !it.finite() }) return Error.NON_FINITE
        if (points.isNotEmpty() && points[0].y != 0.0) return Error.BELOW_FLOOR
        if (points.any { abs(wall.offset(it)) > MAX_PLANE_OFFSET_METERS + 0.0011 }) return Error.OFF_WALL
        if (points.any { wall.along(it) < -0.0311 || wall.along(it) > wall.length + 0.0311 }) return Error.OUTSIDE_WALL
        if (points.drop(1).any { it.y < 0.0 }) return Error.BELOW_FLOOR
        if (points.size >= 3) {
            val bottomWidth = (wall.along(points[2]) - wall.along(points[1])) * wall.leftToRightSign
            if (bottomWidth < 0.0) return Error.WRONG_LEFT_RIGHT
            if (bottomWidth < MIN_SIZE_METERS) return Error.TOO_SMALL
            if (abs(points[2].y - points[1].y) > MAX_ALIGNMENT_ERROR_METERS + 0.0011) return Error.MISALIGNED
        }
        if (points.size >= 4) {
            if (points[3].y - points[2].y < MIN_SIZE_METERS) return Error.TOO_SMALL
            if (abs(wall.along(points[3]) - wall.along(points[2])) > MAX_ALIGNMENT_ERROR_METERS + 0.0011) return Error.MISALIGNED
        }
        if (points.size == 5) {
            if (points[4].y - points[1].y < MIN_SIZE_METERS) return Error.TOO_SMALL
            if (abs(wall.along(points[4]) - wall.along(points[1])) > MAX_ALIGNMENT_ERROR_METERS + 0.0011 ||
                abs(points[4].y - points[3].y) > MAX_ALIGNMENT_ERROR_METERS + 0.0011) return Error.MISALIGNED
            if ((wall.along(points[3]) - wall.along(points[4])) * wall.leftToRightSign < MIN_SIZE_METERS) return Error.WRONG_LEFT_RIGHT
        }
        return null
    }

    fun calculate(wall: Wall, points: List<Point3>, savedAtMillis: Long,
        windowId: String = UUID.randomUUID().toString()): Measurement? {
        if (points.size != 5 || validate(wall, points) != null) return null
        // Validate the exact millimetre coordinates that persistence will store as well.
        val quantized = points.map { Point3(round(it.x), round(it.y), round(it.z)) }
        if (validate(wall, quantized) != null) return null
        val measured = quantized.drop(1)
        val left = ((wall.along(measured[0]) + wall.along(measured[3])) / 2.0).coerceIn(0.0, wall.length)
        val right = ((wall.along(measured[1]) + wall.along(measured[2])) / 2.0).coerceIn(0.0, wall.length)
        val bottom = (measured[0].y + measured[1].y) / 2.0
        val top = (measured[2].y + measured[3].y) / 2.0
        val positions = listOf(wall.point(left, bottom), wall.point(right, bottom), wall.point(right, top), wall.point(left, top))
        val corners = positions.mapIndexed { i, v -> Corner(i, round(v.x), round(v.y), round(v.z)) }
        val result = Measurement(windowId, wall.index, wall.point(wall.along(quantized[0]).coerceIn(0.0, wall.length), 0.0),
            corners, measured, points.maxOf { abs(wall.offset(it)) }, savedAtMillis)
        if (result.widthMeters < MIN_SIZE_METERS || result.heightMeters < MIN_SIZE_METERS) return null
        return result
    }

    /** Known wall ray fallback enables frame selection without detecting transparent glass. */
    fun intersectRay(wall: Wall, origin: Point3, direction: Point3): Point3? {
        if (!origin.finite() || !direction.finite()) return null
        val normalX = -wall.uz; val normalZ = wall.ux
        val denominator = direction.x * normalX + direction.z * normalZ
        if (abs(denominator) < 1e-8) return null
        val t = ((wall.startX - origin.x) * normalX + (wall.startZ - origin.z) * normalZ) / denominator
        if (t <= 0.0) return null
        val result = Point3(origin.x + t * direction.x, origin.y + t * direction.y, origin.z + t * direction.z)
        val distance = kotlin.math.sqrt((result.x-origin.x)*(result.x-origin.x) +
            (result.y-origin.y)*(result.y-origin.y) + (result.z-origin.z)*(result.z-origin.z))
        if (distance > 20.0) return null
        return result
    }
    private fun round(value: Double) = java.math.BigDecimal.valueOf(value)
        .setScale(3, java.math.RoundingMode.HALF_UP).toDouble()
}

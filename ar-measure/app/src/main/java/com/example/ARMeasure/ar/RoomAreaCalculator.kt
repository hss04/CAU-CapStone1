package com.example.ARMeasure.ar

import kotlin.math.abs
import kotlin.math.hypot

/** ARCore world coordinates are metres. Ignore height for the horizontal floor area. */
object RoomAreaCalculator {
    data class WorldPoint(val x: Double, val y: Double, val z: Double)
    data class FloorPoint(val x: Double, val z: Double)
    /** Only horizontal coordinates survive. Height never enters area, edges or validation. */
    fun projectToFloor(point: WorldPoint): FloorPoint = FloorPoint(point.x, point.z)
    data class Measurement(val areaSquareMeters: Double, val edgeMeters: List<Double>) {
        val perimeterMeters: Double get() = edgeMeters.sum()
    }
    enum class Error { TOO_CLOSE, CROSSED_EDGES, DEGENERATE }

    fun validate(points: List<FloorPoint>, closed: Boolean = true): Error? {
        if (points.any { !it.x.isFinite() || !it.z.isFinite() }) return Error.DEGENERATE
        for (i in points.indices) {
            for (j in 0 until i) {
                if (distance(points[i], points[j]) < MIN_POINT_SPACING_METERS) {
                    return Error.TOO_CLOSE
                }
            }
        }
        val closeBoundary = closed && points.size >= MIN_CORNERS
        val tripleCount = if (closeBoundary) points.size else (points.size - 2).coerceAtLeast(0)
        for (i in 0 until tripleCount) {
            if (abs(cross(points[i], points[(i + 1) % points.size],
                    points[(i + 2) % points.size])) < EPSILON) return Error.DEGENERATE
        }
        // During placement validate only the open boundary. Closing happens on Finish.
        val edgeCount = if (closeBoundary) points.size else (points.size - 1).coerceAtLeast(0)
        for (i in 0 until edgeCount) {
            for (j in i + 1 until edgeCount) {
                if (j == i + 1 || (closeBoundary && i == 0 && j == edgeCount - 1)) continue
                if (intersects(points[i], points[(i + 1) % points.size],
                        points[j], points[(j + 1) % points.size])) return Error.CROSSED_EDGES
            }
        }
        if (closeBoundary && area(points) < MIN_AREA_SQUARE_METERS) return Error.DEGENERATE
        return null
    }

    fun calculate(points: List<FloorPoint>): Measurement? {
        if (points.size < MIN_CORNERS || validate(points, closed = true) != null) return null
        return Measurement(area(points), points.indices.map {
            distance(points[it], points[(it + 1) % points.size])
        })
    }

    private fun area(points: List<FloorPoint>): Double {
        // Local origin avoids cancellation for translated coordinates.
        val origin = points.first()
        return abs(points.indices.sumOf { i ->
            val a = points[i]
            val b = points[(i + 1) % points.size]
            (a.x - origin.x) * (b.z - origin.z) -
                (b.x - origin.x) * (a.z - origin.z)
        }) / 2.0
    }
    private fun distance(a: FloorPoint, b: FloorPoint) = hypot(a.x - b.x, a.z - b.z)
    private fun cross(a: FloorPoint, b: FloorPoint, c: FloorPoint) =
        (b.x - a.x) * (c.z - a.z) - (b.z - a.z) * (c.x - a.x)

    private fun intersects(a: FloorPoint, b: FloorPoint, c: FloorPoint, d: FloorPoint): Boolean {
        val abC = cross(a, b, c)
        val abD = cross(a, b, d)
        val cdA = cross(c, d, a)
        val cdB = cross(c, d, b)
        if (abC * abD < 0 && cdA * cdB < 0) return true
        fun onSegment(p: FloorPoint, q: FloorPoint, r: FloorPoint) =
            r.x >= minOf(p.x, q.x) - EPSILON && r.x <= maxOf(p.x, q.x) + EPSILON &&
                r.z >= minOf(p.z, q.z) - EPSILON && r.z <= maxOf(p.z, q.z) + EPSILON
        return (abs(abC) < EPSILON && onSegment(a, b, c)) ||
            (abs(abD) < EPSILON && onSegment(a, b, d)) ||
            (abs(cdA) < EPSILON && onSegment(c, d, a)) ||
            (abs(cdB) < EPSILON && onSegment(c, d, b))
    }
    const val MIN_CORNERS = 4
    private const val EPSILON = 1e-8
    private const val MIN_POINT_SPACING_METERS = 0.05
    private const val MIN_AREA_SQUARE_METERS = 0.01
}

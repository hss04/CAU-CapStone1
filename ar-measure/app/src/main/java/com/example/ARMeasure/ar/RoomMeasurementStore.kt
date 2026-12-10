package com.example.ARMeasure.ar

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/** Room and completed windows persist together. No AR poses are reused in a new session. */
class RoomMeasurementStore(context: Context) {
    private val preferences = context.getSharedPreferences("room_coordinates", Context.MODE_PRIVATE)
    fun save(room: RoomCoordinates.SavedRoom) {
        require(room.corners.size >= 4)
        val result = requireNotNull(RoomAreaCalculator.calculate(room.corners.map { it.floorPoint() }))
        val coordinates = JSONArray()
        room.corners.forEach { coordinates.put(JSONObject().put("order_index", it.orderIndex)
            .put("x", round(it.x)).put("y", 0.0).put("z", round(it.z))) }
        val windows = JSONArray()
        room.windows.forEach { w ->
            val wall = requireNotNull(WindowMeasurementCalculator.wall(room.corners, w.wallIndex))
            val points = listOf(w.floorReference) + w.corners.map { it.point() }
            require(WindowMeasurementCalculator.validate(wall, points) == null)
            val wc = JSONArray()
            w.corners.forEach { wc.put(pointJson(it.point()).put("order_index", it.orderIndex)) }
            val raw = JSONArray(); w.measuredCorners.forEach { raw.put(pointJson(it)) }
            windows.put(JSONObject().put("window_id", w.windowId).put("wall_index", w.wallIndex)
                .put("status", "COMPLETE").put("floor_reference", pointJson(w.floorReference))
                .put("floor_measurement_method", "ARCORE_SURFACE_HIT")
                .put("window_measurement_method", "MEASURED_WALL_RAY_INTERSECTION")
                .put("sill_height_m", round(w.sillHeightMeters)).put("width_m", round(w.widthMeters))
                .put("height_m", round(w.heightMeters)).put("top_height_m", round(w.topHeightMeters))
                .put("area_square_meters", round(w.areaSquareMeters)).put("corners", wc)
                .put("measured_corners", raw).put("max_plane_residual_m", round(w.maxPlaneResidualMeters))
                .put("saved_at", timestamp(w.savedAtMillis)))
        }
        val json = JSONObject().put("schema_version", 3).put("unit", "m")
            .put("coordinate_system", "FIRST_CORNER_ORIGIN_AR_HORIZONTAL")
            .put("saved_at", timestamp(room.savedAtMillis)).put("corners", coordinates)
            .put("area_square_meters", round(result.areaSquareMeters))
            .put("perimeter_meters", round(result.perimeterMeters)).put("windows", windows)
        check(preferences.edit().putString("last_completed_room", json.toString()).commit())
    }
    fun load(): RoomCoordinates.SavedRoom? {
        val raw = preferences.getString("last_completed_room", null) ?: return null
        return try {
            val json = JSONObject(raw)
            val version = json.getInt("schema_version")
            if (version !in 1..3 || json.getString("unit") != "m") return null
            val points = json.getJSONArray("corners")
            if (points.length() < 4) return null
            val corners = (0 until points.length()).map { i ->
                val v = points.getJSONObject(i)
                require(v.getInt("order_index") == i && v.getDouble("y") == 0.0)
                RoomCoordinates.Corner(i, v.getDouble("x"), v.getDouble("z"))
            }
            if (RoomAreaCalculator.calculate(corners.map { it.floorPoint() }) == null) return null
            val windows = mutableListOf<WindowMeasurementCalculator.Measurement>()
            val array = json.optJSONArray("windows")
            if (version == 3 && array != null) {
                for (i in 0 until array.length()) {
                    val w = array.getJSONObject(i)
                    val wall = requireNotNull(WindowMeasurementCalculator.wall(corners, w.getInt("wall_index")))
                    val wc = w.getJSONArray("corners")
                    require(wc.length() == 4)
                    val windowCorners = (0 until 4).map { j ->
                        val v = wc.getJSONObject(j); require(v.getInt("order_index") == j)
                        WindowMeasurementCalculator.Corner(j, v.getDouble("x"), v.getDouble("y"), v.getDouble("z"))
                    }
                    val floor = readPoint(w.getJSONObject("floor_reference"))
                    val rawArray = w.getJSONArray("measured_corners")
                    require(rawArray.length() == 4)
                    val rawCorners = (0 until 4).map { j -> readPoint(rawArray.getJSONObject(j)) }
                    require(WindowMeasurementCalculator.validate(wall, listOf(floor) + rawCorners) == null)
                    val measurement = WindowMeasurementCalculator.Measurement(w.getString("window_id"), wall.index,
                        floor, windowCorners, rawCorners, w.getDouble("max_plane_residual_m"), parseTime(w.getString("saved_at")))
                    require(WindowMeasurementCalculator.validate(wall, listOf(floor) + windowCorners.map { it.point() }) == null)
                    require(measurement.widthMeters >= WindowMeasurementCalculator.MIN_SIZE_METERS &&
                        measurement.heightMeters >= WindowMeasurementCalculator.MIN_SIZE_METERS)
                    windows.add(measurement)
                }
            }
            val time = if (version == 1) json.getLong("saved_at_millis") else parseTime(json.getString("saved_at"))
            RoomCoordinates.SavedRoom(corners, time, windows)
        } catch (_: Exception) { null }
    }
    private fun pointJson(p: WindowMeasurementCalculator.Point3) = JSONObject()
        .put("x", round(p.x)).put("y", round(p.y)).put("z", round(p.z))
    private fun readPoint(p: JSONObject) = WindowMeasurementCalculator.Point3(p.getDouble("x"), p.getDouble("y"), p.getDouble("z"))
    private fun round(v: Double) = java.math.BigDecimal.valueOf(v).setScale(3, java.math.RoundingMode.HALF_UP).toDouble()
    private fun timestamp(v: Long) = DateTimeFormatter.ISO_OFFSET_DATE_TIME.format(Instant.ofEpochMilli(v).atOffset(ZoneOffset.ofHours(9)))
    private fun parseTime(v: String) = OffsetDateTime.parse(v).toInstant().toEpochMilli()
}

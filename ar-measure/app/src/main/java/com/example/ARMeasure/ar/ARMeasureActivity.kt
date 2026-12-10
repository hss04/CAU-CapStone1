package com.example.ARMeasure.ar

import androidx.appcompat.app.AlertDialog
import android.widget.Toast
import android.widget.ScrollView
import com.google.ar.core.Pose
import java.util.Locale
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import android.os.SystemClock
import android.os.Bundle
import android.view.Gravity
import android.view.Surface
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.ProgressBar
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.example.ARMeasure.R
import com.google.android.material.button.MaterialButton
import com.google.ar.core.Anchor
import com.google.ar.core.Camera
import com.google.ar.core.Config
import com.google.ar.core.DepthPoint
import com.google.ar.core.Frame
import com.google.ar.core.HitResult
import com.google.ar.core.Plane
import com.google.ar.core.Point
import com.google.ar.core.Session
import com.google.ar.core.TrackingState
import com.google.ar.core.exceptions.CameraNotAvailableException
import android.content.Intent
import java.util.concurrent.ArrayBlockingQueue
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.max

class ARMeasureActivity : AppCompatActivity(), GLSurfaceView.Renderer {
    private lateinit var surfaceView: GLSurfaceView
    private lateinit var overlayView: MeasurementOverlayView
    private lateinit var floorPlanView: FloorPlanView
    private lateinit var statusText: TextView
    private lateinit var surfaceInfoText: TextView
    private lateinit var depthInfoText: TextView
    private lateinit var trackingProgress: ProgressBar
    private lateinit var reticleView: View
    private lateinit var reticleHintText: TextView
    private lateinit var distanceText: TextView
    private lateinit var resultHintText: TextView
    private lateinit var pointCountText: TextView
    private lateinit var coordinatesText: TextView
    private lateinit var roomStore: RoomMeasurementStore
    private var completedRoom: RoomCoordinates.SavedRoom? = null
    private var restoredRoom: RoomCoordinates.SavedRoom? = null
    private lateinit var edgeLengthsText: TextView
    private lateinit var distanceUnitText: TextView
    private lateinit var unitButton: MaterialButton
    private lateinit var undoButton: MaterialButton
    private lateinit var placePointButton: MaterialButton
    private lateinit var finishRoomButton: MaterialButton
    private lateinit var resetButton: MaterialButton
    private lateinit var rescanButton: MaterialButton

    private lateinit var windowElevationView: WindowElevationView
    private lateinit var windowStageText: TextView
    private lateinit var windowValuesText: TextView
    private lateinit var windowCoordinatesText: TextView
    private lateinit var allWindowsText: TextView
    private lateinit var workflowHintText: TextView
    private lateinit var windowListButton: MaterialButton
    private var selectedWallIndex = -1
    private val windowPoints = mutableListOf<MeasurePoint>()
    private var windowReview: WindowMeasurementCalculator.Measurement? = null
    private var selectedSavedWindowIndex = -1
    private var choosingWall = false
    private var wallDialog: AlertDialog? = null
    private var windowFeedback = ""
    private var feedbackUntilMillis = 0L

    private val backgroundRenderer = BackgroundRenderer()
    private val queuedPlacementRequests = ArrayBlockingQueue<PlacementRequest>(16)
    private val measurePoints = mutableListOf<MeasurePoint>()

    private var session: Session? = null
    private var depthEnabled = false
    private var viewportWidth = 0
    private var viewportHeight = 0
    @Volatile private var aimYFraction = 0.5f
    private var lastPostedStatus = 0
    private var lastPostedSurfaceInfo = ""
    private var lastPostedDepthInfo = ""
    private var lastReticleState: ReticleState? = null
    private var reticleTransientUntilMs = 0L
    @Volatile private var selectedUnit = UnitMode.METERS
    private var lastMeasurementUiMs = 0L
    private var measurementTracking = true
    private var unitMenuPopup: PopupWindow? = null

    override fun onCreateOptionsMenu(menu: android.view.Menu): Boolean {
        menu.add("저장한 방 전송").setShowAsAction(android.view.MenuItem.SHOW_AS_ACTION_NEVER)
        return true
    }

    override fun onOptionsItemSelected(item: android.view.MenuItem): Boolean {
        if (item.title == "저장한 방 전송") {
            startActivity(android.content.Intent(this, com.example.ARMeasure.UploadActivity::class.java))
            return true
        }
        return super.onOptionsItemSelected(item)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_ar_measure)

        surfaceView = findViewById(R.id.arSurfaceView)
        overlayView = findViewById(R.id.measurementOverlay)
        floorPlanView = findViewById(R.id.floorPlanView)
        statusText = findViewById(R.id.arStatusText)
        surfaceInfoText = findViewById(R.id.surfaceInfoText)
        depthInfoText = findViewById(R.id.depthInfoText)
        trackingProgress = findViewById(R.id.trackingProgress)
        reticleView = findViewById(R.id.reticleView)
        reticleHintText = findViewById(R.id.reticleHintText)
        resultHintText = findViewById(R.id.resultHint)
        pointCountText = findViewById(R.id.pointCountText)
        coordinatesText = findViewById(R.id.coordinatesText)
        windowElevationView = findViewById(R.id.windowElevationView)
        windowStageText = findViewById(R.id.windowStageText)
        windowValuesText = findViewById(R.id.windowValuesText)
        windowCoordinatesText = findViewById(R.id.windowCoordinatesText)
        allWindowsText = findViewById(R.id.allWindowsText)
        workflowHintText = findViewById(R.id.workflowHintText)
        windowListButton = findViewById(R.id.windowListButton)
        roomStore = RoomMeasurementStore(this)
        restoredRoom = roomStore.load()
        selectedSavedWindowIndex = (restoredRoom?.windows?.size ?: 0) - 1
        edgeLengthsText = findViewById(R.id.edgeLengthsText)
        distanceText = findViewById(R.id.distanceText)
        distanceUnitText = findViewById(R.id.distanceUnitText)
        unitButton = findViewById(R.id.unitButton)
        undoButton = findViewById(R.id.undoButton)
        placePointButton = findViewById(R.id.placePointButton)
        finishRoomButton = findViewById(R.id.finishRoomButton)
        resetButton = findViewById(R.id.resetButton)
        rescanButton = findViewById(R.id.rescanButton)

        // Keep the reticle within the visible camera area above the expanded result panel.
        findViewById<View>(R.id.resultPanel).addOnLayoutChangeListener { panel, _, _, _, _, _, _, _, _ ->
            if (surfaceView.height > 0) {
                val centerY = panel.top / 2f
                aimYFraction = centerY / surfaceView.height
                val shift = centerY - surfaceView.height / 2f
                reticleView.translationY = shift
                reticleHintText.translationY = shift + dp(48)
            }
        }

        surfaceView.setPreserveEGLContextOnPause(true)
        surfaceView.setEGLContextClientVersion(2)
        surfaceView.setRenderer(this)
        surfaceView.renderMode = GLSurfaceView.RENDERMODE_CONTINUOUSLY

        unitButton.setOnClickListener {
            showUnitMenu()
        }

        undoButton.setOnClickListener {
            surfaceView.queueEvent {
                undoLastPoint()
            }
        }

        placePointButton.setOnClickListener {
            // All anchor/list access belongs to the GL thread.
            surfaceView.queueEvent {
                when {
                    choosingWall -> Unit
                    selectedWallIndex >= 0 && windowReview != null -> saveWindow()
                    selectedWallIndex >= 0 -> queueCenterPlacement()
                    restoredRoom != null -> clearMeasurement()
                    completedRoom != null -> chooseWindowWall()
                    else -> queueCenterPlacement()
                }
            }
        }

        finishRoomButton.setOnClickListener { surfaceView.queueEvent { completeRoom() } }

        resetButton.setOnClickListener {
            surfaceView.queueEvent {
                if (selectedWallIndex >= 0) cancelWindow() else clearMeasurement()
            }
        }

        windowListButton.setOnClickListener { surfaceView.queueEvent { showSavedWindowList() } }
        rescanButton.setOnClickListener {
            restartArScreenForFreshScan()
        }
        postMeasurementUi()
    }

    override fun onResume() {
        super.onResume()
        if (session == null) {
            try {
                session = Session(this).also { arSession ->
                    val config = Config(arSession).apply {
                        planeFindingMode = Config.PlaneFindingMode.HORIZONTAL_AND_VERTICAL
                        lightEstimationMode = Config.LightEstimationMode.ENVIRONMENTAL_HDR
                        focusMode = Config.FocusMode.AUTO
                        if (arSession.isDepthModeSupported(Config.DepthMode.AUTOMATIC)) {
                            depthMode = Config.DepthMode.AUTOMATIC
                            depthEnabled = true
                        }
                    }
                    arSession.configure(config)
                }
            } catch (_: Exception) {
                statusText.setText(R.string.ar_status_session_error)
                return
            }
        }

        try {
            session?.resume()
            surfaceView.onResume()
        } catch (_: CameraNotAvailableException) {
            statusText.setText(R.string.ar_status_session_error)
            session = null
        }
    }

    override fun onPause() {
        super.onPause()
        unitMenuPopup?.dismiss()
        surfaceView.onPause()
        session?.pause()
    }

    override fun onDestroy() {
        super.onDestroy()
        unitMenuPopup?.dismiss()
        wallDialog?.dismiss()
        clearWindowAnchors()
        clearAnchorsOnly()
        session?.close()
        session = null
    }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES20.glClearColor(0f, 0f, 0f, 1f)
        backgroundRenderer.createOnGlThread()
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        viewportWidth = width
        viewportHeight = height
        GLES20.glViewport(0, 0, width, height)
    }

    override fun onDrawFrame(gl: GL10?) {
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)

        val arSession = session ?: return
        if (viewportWidth == 0 || viewportHeight == 0) return

        arSession.setCameraTextureName(backgroundRenderer.textureId)
        arSession.setDisplayGeometry(displayRotation, viewportWidth, viewportHeight)

        val frame = try {
            arSession.update()
        } catch (_: CameraNotAvailableException) {
            postStatus(R.string.ar_status_session_error)
            return
        }

        backgroundRenderer.draw(frame)
        handleQueuedPlacement(frame)
        measurementTracking = frame.camera.trackingState == TrackingState.TRACKING &&
            measurePoints.all { it.anchor.trackingState == TrackingState.TRACKING } &&
            windowPoints.all { it.anchor.trackingState == TrackingState.TRACKING }
        postFrameStatus(frame)
        postSurfaceInfo(buildSurfaceInfo(arSession), buildDepthInfo())
        updateOverlay(frame.camera)
        if (SystemClock.uptimeMillis() - lastMeasurementUiMs >= 200L) {
            postMeasurementUi()
        }
    }

    private fun queueCenterPlacement() {
        if (selectedWallIndex >= 0) {
            if (windowReview != null || windowPoints.size >= 5) return
        } else if (completedRoom != null || restoredRoom != null) return
        if (viewportWidth == 0 || viewportHeight == 0) {
            postStatus(R.string.ar_status_scanning)
            postReticleState(ReticleState.SCANNING)
            return
        }
        val centerX = viewportWidth / 2f
        val centerY = viewportHeight * aimYFraction
        queuedPlacementRequests.offer(PlacementRequest(centerX, centerY))
    }

    private fun handleQueuedPlacement(frame: Frame) {
        val request = queuedPlacementRequests.poll() ?: return
        if (selectedWallIndex >= 0) {
            handleWindowPlacement(frame, request)
            return
        }
        if (completedRoom != null || restoredRoom != null) return

        if (frame.camera.trackingState != TrackingState.TRACKING ||
            measurePoints.any { it.anchor.trackingState != TrackingState.TRACKING }) {
            postStatus(R.string.ar_status_tracking_lost)
            postReticleState(ReticleState.SCANNING)
            return
        }

        val selectedHit = selectBestHit(frame.hitTest(request.x, request.y))
        if (selectedHit == null) {
            postStatus(R.string.ar_status_no_hit)
            postReticleState(ReticleState.NO_HIT, TRANSIENT_RETICLE_HOLD_MS)
            return
        }

        val candidate = RoomAreaCalculator.WorldPoint(
            selectedHit.hitResult.hitPose.tx().toDouble(),
            selectedHit.hitResult.hitPose.ty().toDouble(),
            selectedHit.hitResult.hitPose.tz().toDouble()
        )
        // Validate every candidate in one coordinate frame, using the same first-point origin.
        val candidateCorners = RoomCoordinates.normalize(worldPoints() + candidate)
        val error = RoomAreaCalculator.validate(candidateCorners.map { it.floorPoint() }, closed=false)
        if (error != null) {
            postPlacementError(error)
            return
        }
        val anchor = try {
            selectedHit.hitResult.createAnchor()
        } catch (_: Exception) {
            postStatus(R.string.ar_status_no_hit)
            postReticleState(ReticleState.NO_HIT, TRANSIENT_RETICLE_HOLD_MS)
            return
        }
        measurePoints.add(MeasurePoint(anchor, selectedHit.surfaceLabel))
        // Ignore rapid repeated taps, which otherwise place several corners at one position.
        queuedPlacementRequests.clear()
        postStatus(nextPointStatus())
        postMeasurementUi()
        postReticleState(
            ReticleState.POINT_PLACED,
            TRANSIENT_RETICLE_HOLD_MS
        )
    }

    private fun completeRoom() {
        fun round(v: Double) = java.math.BigDecimal.valueOf(v).setScale(3,java.math.RoundingMode.HALF_UP).toDouble()
        val corners = RoomCoordinates.normalize(worldPoints()).map { RoomCoordinates.Corner(it.orderIndex,round(it.x),round(it.z)) }
        if (completedRoom != null || restoredRoom != null || choosingWall || selectedWallIndex >= 0) return
        if (!measurementTracking || measurePoints.any { it.anchor.trackingState != TrackingState.TRACKING }) {
            showWindowError("방 추적이 회복되면 다시 완료해주세요."); return
        }
        val error = RoomAreaCalculator.validate(corners.map { it.floorPoint() },closed=true)
        if (corners.size < MIN_ROOM_POINTS || error != null) {
            if (error != null) postPlacementError(error)
            showWindowError("최소 4개 모서리와 교차하지 않는 닫힌 테두리가 필요합니다. 점을 추가하거나 되돌려주세요."); return
        }
        val snapshot = RoomCoordinates.SavedRoom(corners, System.currentTimeMillis())
        try { roomStore.save(snapshot) } catch (_: Exception) {
            showWindowError("방을 저장하지 못했습니다. ‘방 저장’을 다시 누르세요."); return
        }
        completedRoom = snapshot
        postMeasurementUi()
        chooseWindowWall()
    }

    private fun chooseWindowWall() {
        val room = completedRoom ?: return
        if (restoredRoom != null || selectedWallIndex >= 0 || choosingWall) return
        choosingWall = true
        queuedPlacementRequests.clear()
        val items = room.corners.indices.map { i ->
            val w = WindowMeasurementCalculator.wall(room.corners, i)!!
            String.format(Locale.US, "벽 %d · 모서리 %d→%d · 길이 %.3f m",i+1,i+1,(i+1)%room.corners.size+1,w.length)
        }.toTypedArray()
        postMeasurementUi()
        runOnUiThread {
            if (isFinishing || isDestroyed) return@runOnUiThread
            val dialog = AlertDialog.Builder(this).setTitle("창문이 있는 벽을 선택하세요")
                .setItems(items) { _, index -> surfaceView.queueEvent {
                    selectedWallIndex = index
                    clearWindowAnchors()
                    windowReview = null
                    windowFeedback = ""
                    reticleTransientUntilMs = 0L
                    postMeasurementUi()
                } }.setNegativeButton("나중에",null).create()
            wallDialog = dialog
            dialog.setOnDismissListener {
                wallDialog = null
                surfaceView.queueEvent { choosingWall=false; postMeasurementUi() }
            }
            dialog.show()
        }
    }

    private fun windowInstruction(count: Int) = when (count) {
        0 -> "2단계 · 선택한 벽과 바닥이 만나는 점 F를 찍으세요."
        1 -> "3단계 · 방 안에서 바라본 창문 좌하단(0)을 찍으세요."
        2 -> "4단계 · 창문 우하단(1)을 찍어 가로 폭을 측정하세요."
        3 -> "5단계 · 창문 우상단(2)을 찍어 세로 높이를 측정하세요."
        4 -> "6단계 · 창문 좌상단(3)을 찍으세요."
        else -> "7단계 · 결과를 확인하고 ‘창문 저장’을 누르세요."
    }
    private fun windowAction(count: Int) = when(count) {
        0 -> "바닥점 찍기"; 1 -> "좌하단 찍기"; 2 -> "우하단 찍기"
        3 -> "우상단 찍기"; 4 -> "좌상단 찍기"; else -> "창문 저장"
    }

    private fun windowLocalPoints(): List<WindowMeasurementCalculator.Point3> {
        val roomOrigin = measurePoints.firstOrNull()?.anchor?.pose ?: return emptyList()
        val floor = windowPoints.firstOrNull()?.anchor?.pose ?: return emptyList()
        return windowPoints.map {
            val p = it.anchor.pose
            WindowMeasurementCalculator.Point3((p.tx()-roomOrigin.tx()).toDouble(),
                (p.ty()-floor.ty()).toDouble(),(p.tz()-roomOrigin.tz()).toDouble())
        }
    }

    private fun selectFloorHit(hits: List<HitResult>): SelectedHit? = selectBestHit(hits.filter {
        val plane = it.trackable as? Plane
        plane == null || plane.type == Plane.Type.HORIZONTAL_UPWARD_FACING
    })

    /** Intersect the camera ray with the chosen measured wall; window corners need no glass hit. */
    private fun rayOnSelectedWall(camera: Camera, screenX: Float, screenY: Float): WindowMeasurementCalculator.Point3? {
        val room = completedRoom ?: return null
        val wall = WindowMeasurementCalculator.wall(room.corners, selectedWallIndex) ?: return null
        val first = measurePoints.firstOrNull()?.anchor?.pose ?: return null
        val view = FloatArray(16); val projection = FloatArray(16)
        val combined = FloatArray(16); val inverse = FloatArray(16)
        camera.getViewMatrix(view,0); camera.getProjectionMatrix(projection,0,NEAR_CLIP_METERS,FAR_CLIP_METERS)
        Matrix.multiplyMM(combined,0,projection,0,view,0)
        if (!Matrix.invertM(inverse,0,combined,0)) return null
        val clip = floatArrayOf(2f*screenX/viewportWidth-1f, 1f-2f*screenY/viewportHeight,1f,1f)
        val far = FloatArray(4); Matrix.multiplyMV(far,0,inverse,0,clip,0)
        if (kotlin.math.abs(far[3]) < 1e-8) return null
        val pose = camera.pose
        val origin = WindowMeasurementCalculator.Point3((pose.tx()-first.tx()).toDouble(),pose.ty().toDouble(),(pose.tz()-first.tz()).toDouble())
        val direction = WindowMeasurementCalculator.Point3((far[0]/far[3]-pose.tx()).toDouble(),
            (far[1]/far[3]-pose.ty()).toDouble(),(far[2]/far[3]-pose.tz()).toDouble())
        val local = WindowMeasurementCalculator.intersectRay(wall,origin,direction) ?: return null
        if (wall.along(local) < 0.0 || wall.along(local) > wall.length) return null
        return WindowMeasurementCalculator.Point3(local.x+first.tx(),local.y,local.z+first.tz())
    }

    private fun handleWindowPlacement(frame: Frame, request: PlacementRequest) {
        queuedPlacementRequests.clear()
        if (windowReview != null || windowPoints.size >= 5) return
        if (frame.camera.trackingState != TrackingState.TRACKING ||
            measurePoints.any { it.anchor.trackingState != TrackingState.TRACKING } ||
            windowPoints.any { it.anchor.trackingState != TrackingState.TRACKING }) {
            showWindowError("추적이 회복되면 다시 찍으세요. 이미 본 벽을 천천히 비추세요."); return
        }
        val room = completedRoom ?: return
        val wall = WindowMeasurementCalculator.wall(room.corners, selectedWallIndex) ?: return
        val floorHit = if (windowPoints.isEmpty()) selectFloorHit(frame.hitTest(request.x,request.y)) else null
        val world = if (windowPoints.isEmpty()) floorHit?.hitResult?.hitPose?.let {
            WindowMeasurementCalculator.Point3(it.tx().toDouble(),it.ty().toDouble(),it.tz().toDouble())
        } else rayOnSelectedWall(frame.camera,request.x,request.y)
        if (world == null) {
            showWindowError(if (windowPoints.isEmpty()) "바닥 인식이 필요합니다. 선택한 벽 아래 바닥을 가까이서 천천히 비추세요."
                else "조준점이 선택한 벽을 벗어납니다. 선택한 벽의 창틀을 정면에서 비추세요."); return
        }
        val origin = measurePoints.first().anchor.pose
        val floorY = windowPoints.firstOrNull()?.anchor?.pose?.ty()?.toDouble() ?: world.y
        val candidate = WindowMeasurementCalculator.Point3(world.x-origin.tx(),world.y-floorY,world.z-origin.tz())
        val error = WindowMeasurementCalculator.validate(wall,windowLocalPoints()+candidate)
        if (error != null) { showWindowError(windowErrorMessage(error)); return }
        val anchor = try {
            if (floorHit != null) floorHit.hitResult.createAnchor()
            else session?.createAnchor(Pose.makeTranslation(world.x.toFloat(),world.y.toFloat(),world.z.toFloat()))
        } catch (_: Exception) { null }
        if (anchor == null) { showWindowError("점을 만들지 못했습니다. 벽을 다시 비추고 눌러주세요."); return }
        windowPoints.add(MeasurePoint(anchor,if (floorHit == null) "WALL_RAY" else floorHit.surfaceLabel))
        if (windowPoints.size == 5) {
            windowReview = WindowMeasurementCalculator.calculate(wall,windowLocalPoints(),System.currentTimeMillis())
            if (windowReview == null) {
                windowPoints.removeLast().anchor.detach()
                showWindowError("모서리가 불안정합니다. 마지막 좌상단을 다시 찍으세요."); return
            }
            postStatus(R.string.window_status_review)
            postReticleState(ReticleState.WINDOW_REVIEW,TRANSIENT_RETICLE_HOLD_MS)
        } else {
            postStatus(R.string.window_status_ready)
            postReticleState(ReticleState.POINT_PLACED,350L)
        }
        feedbackUntilMillis = 0L
        postMeasurementUi()
    }

    private fun windowErrorMessage(error: WindowMeasurementCalculator.Error) = when(error) {
        WindowMeasurementCalculator.Error.OFF_WALL -> "선택한 벽에서 너무 멉니다. 해당 벽 아래의 바닥점을 찍으세요."
        WindowMeasurementCalculator.Error.OUTSIDE_WALL -> "선택한 벽의 양 끝을 벗어났습니다. 벽과 창문 위치를 확인하세요."
        WindowMeasurementCalculator.Error.BELOW_FLOOR -> "창문 점이 바닥보다 낮습니다. 바닥 기준점과 조준 위치를 확인하세요."
        WindowMeasurementCalculator.Error.WRONG_LEFT_RIGHT -> "방 안에서 바라볼 때 좌하단→우하단 순서로 찍으세요. ‘되돌리기’로 수정할 수 있습니다."
        WindowMeasurementCalculator.Error.MISALIGNED -> "가로·세로 모서리가 맞지 않습니다. 같은 창틀의 네 모서리를 찍으세요."
        WindowMeasurementCalculator.Error.TOO_SMALL -> "폭 또는 높이가 너무 작습니다. 서로 다른 창문 모서리를 찍으세요."
        else -> "측정값이 올바르지 않습니다. 모서리를 다시 찍으세요."
    }
    private fun showWindowError(message: String) {
        windowFeedback = message; feedbackUntilMillis = SystemClock.uptimeMillis()+4500L
        postMeasurementUi()
        runOnUiThread { Toast.makeText(this,message,Toast.LENGTH_LONG).show() }
    }
    private fun saveWindow() {
        val room = completedRoom ?: return
        val review = windowReview ?: return
        val savedWindow = review.copy(savedAtMillis=System.currentTimeMillis())
        val snapshot = room.copy(windows=room.windows+savedWindow)
        try { roomStore.save(snapshot) } catch (_: Exception) { showWindowError("창문을 저장하지 못했습니다. 다시 눌러주세요."); return }
        completedRoom=snapshot
        selectedSavedWindowIndex=snapshot.windows.lastIndex
        cancelWindow(updateUi=false)
        postMeasurementUi()
        runOnUiThread { Toast.makeText(this,"창문 높이와 크기를 저장했습니다.",Toast.LENGTH_SHORT).show() }
    }
    private fun clearWindowAnchors() {
        windowPoints.forEach { it.anchor.detach() }; windowPoints.clear()
    }
    private fun cancelWindow(updateUi: Boolean = true) {
        clearWindowAnchors(); windowReview=null; selectedWallIndex=-1
        queuedPlacementRequests.clear(); feedbackUntilMillis=0L; reticleTransientUntilMs=0L
        if (updateUi) postMeasurementUi()
    }
    private fun windowSummary(w: WindowMeasurementCalculator.Measurement) = String.format(Locale.US,
        "벽 %d\n바닥→창문 하단: %.3f m\n창문 가로 폭: %.3f m\n창문 세로 높이: %.3f m\n바닥→창문 상단: %.3f m\n창문 면적: %.3f m²",
        w.wallIndex+1,w.sillHeightMeters,w.widthMeters,w.heightMeters,w.topHeightMeters,w.areaSquareMeters)
    private fun windowCoordinateSummary(w: WindowMeasurementCalculator.Measurement): String {
        val labels=listOf("좌하단","우하단","우상단","좌상단")
        return "창문 좌표 (x,y,z) · m · 높이는 실제 바닥 기준\n"+w.corners.joinToString("\n") {
            String.format(Locale.US,"%d %s: (%.3f, %.3f, %.3f)",it.orderIndex,labels[it.orderIndex],it.x,it.y,it.z)
        }
    }
    private fun showSavedWindowList() {
        val room=restoredRoom ?: completedRoom ?: return
        if (selectedWallIndex >= 0 || room.windows.isEmpty()) return
        val windows=room.windows.toList()
        runOnUiThread {
            AlertDialog.Builder(this).setTitle("저장된 창문")
                .setItems(windows.mapIndexed { i,w -> "창문 ${i+1} · 벽 ${w.wallIndex+1}" }.toTypedArray()) { _,index ->
                    surfaceView.queueEvent { selectedSavedWindowIndex=index; postMeasurementUi() }
                    val view=TextView(this).apply { text=windowSummary(windows[index])+"\n\n"+windowCoordinateSummary(windows[index]); setPadding(dp(20),dp(12),dp(20),dp(12)); setTextIsSelectable(true) }
                    AlertDialog.Builder(this).setTitle("창문 ${index+1}")
                        .setView(ScrollView(this).apply { addView(view) }).setPositiveButton("닫기",null)
                        .setNegativeButton("삭제") { _,_ ->
                            AlertDialog.Builder(this).setTitle("이 창문을 삭제할까요?").setMessage("방 좌표는 유지됩니다.")
                                .setNegativeButton("취소",null).setPositiveButton("삭제") { _,_ ->
                                    surfaceView.queueEvent {
                                        val current=restoredRoom ?: completedRoom ?: return@queueEvent
                                        val updated=current.copy(windows=current.windows.filter { it.windowId != windows[index].windowId })
                                        try { roomStore.save(updated) } catch (_: Exception) { showWindowError("삭제 결과를 저장하지 못했습니다."); return@queueEvent }
                                        if (restoredRoom != null) restoredRoom=updated else completedRoom=updated
                                        selectedSavedWindowIndex=updated.windows.lastIndex; postMeasurementUi()
                                    }
                                }.show()
                        }.show()
                }.setNegativeButton("닫기",null).show()
        }
    }

    private fun selectBestHit(hitResults: List<HitResult>): SelectedHit? {
        var bestHit: SelectedHit? = null
        hitResults.forEach { hitResult ->
            val candidate = classifyHit(hitResult) ?: return@forEach
            if (bestHit == null || candidate.priority > bestHit!!.priority) {
                bestHit = candidate
            }
        }
        return bestHit
    }

    private fun classifyHit(hitResult: HitResult): SelectedHit? {
        return when (val trackable = hitResult.trackable) {
            is DepthPoint -> {
                if (trackable.trackingState == TrackingState.TRACKING) {
                    SelectedHit(hitResult, "Depth", HIT_PRIORITY_DEPTH)
                } else {
                    null
                }
            }
            is Plane -> {
                if (
                    trackable.trackingState == TrackingState.TRACKING &&
                    trackable.isPoseInPolygon(hitResult.hitPose)
                ) {
                    SelectedHit(hitResult, planeLabel(trackable), HIT_PRIORITY_PLANE)
                } else {
                    null
                }
            }
            is Point -> {
                if (
                    trackable.trackingState == TrackingState.TRACKING &&
                    trackable.orientationMode == Point.OrientationMode.ESTIMATED_SURFACE_NORMAL
                ) {
                    SelectedHit(hitResult, "Feature", HIT_PRIORITY_POINT)
                } else {
                    null
                }
            }
            else -> null
        }
    }

    private fun postFrameStatus(frame: Frame) {
        if (restoredRoom != null) {
            postStatus(R.string.ar_status_saved)
            postReticleState(ReticleState.SAVED_ROOM)
            return
        }
        if (!measurementTracking) {
            postStatus(R.string.ar_status_tracking_lost)
            postReticleState(ReticleState.SCANNING)
            return
        }
        if (selectedWallIndex >= 0) {
            if (SystemClock.uptimeMillis() < reticleTransientUntilMs) return
            if (windowReview != null) {
                postStatus(R.string.window_status_review)
                postReticleState(ReticleState.WINDOW_REVIEW)
            } else {
                val available = if (windowPoints.isEmpty())
                    selectFloorHit(frame.hitTest(viewportWidth / 2f, viewportHeight * aimYFraction)) != null
                    else rayOnSelectedWall(frame.camera, viewportWidth / 2f, viewportHeight * aimYFraction) != null
                postStatus(if (available) R.string.window_status_ready else R.string.ar_status_no_hit)
                postReticleState(if (available) ReticleState.WINDOW_READY else ReticleState.NO_HIT)
            }
            return
        }
        if (SystemClock.uptimeMillis() < reticleTransientUntilMs) return
        if (completedRoom != null) {
            if (RoomAreaCalculator.calculate(floorPoints()) == null) {
                postStatus(R.string.ar_status_invalid_shape)
                postReticleState(ReticleState.INVALID_SHAPE)
            } else {
                postStatus(R.string.ar_status_measured)
                postReticleState(ReticleState.MEASURED)
            }
            return
        }
        // A detected plane elsewhere does not imply that the reticle can place a point.
        val centerHit = selectBestHit(frame.hitTest(viewportWidth / 2f, viewportHeight * aimYFraction))
        if (centerHit == null) {
            postStatus(R.string.ar_status_no_hit)
            postReticleState(ReticleState.NO_HIT)
        } else {
            postStatus(nextPointStatus())
            postReticleState(when (measurePoints.size) {
                0 -> ReticleState.READY_FIRST
                1 -> ReticleState.READY_SECOND
                2 -> ReticleState.READY_THIRD
                3 -> ReticleState.READY_FOURTH
                else -> ReticleState.READY_MORE
            })
        }
    }

    private fun nextPointStatus(): Int = when (measurePoints.size) {
        0 -> R.string.ar_status_tap_first
        1 -> R.string.ar_status_tap_second
        2 -> R.string.ar_status_tap_third
        3 -> R.string.ar_status_tap_fourth
        else -> R.string.ar_status_more_points
    }

    private fun postPlacementError(error: RoomAreaCalculator.Error) {
        val state = when (error) {
            RoomAreaCalculator.Error.TOO_CLOSE -> ReticleState.TOO_CLOSE
            RoomAreaCalculator.Error.CROSSED_EDGES -> ReticleState.CROSSED_EDGES
            RoomAreaCalculator.Error.DEGENERATE -> ReticleState.INVALID_SHAPE
        }
        postStatus(R.string.ar_status_invalid_shape)
        postReticleState(state, TRANSIENT_RETICLE_HOLD_MS)
    }

    private fun worldPoints(): List<RoomAreaCalculator.WorldPoint> = measurePoints.map {
        val pose = it.anchor.pose
        RoomAreaCalculator.WorldPoint(pose.tx().toDouble(), pose.ty().toDouble(), pose.tz().toDouble())
    }

    private fun localCorners(): List<RoomCoordinates.Corner> =
        restoredRoom?.corners ?: completedRoom?.corners ?: RoomCoordinates.normalize(worldPoints())

    private fun floorPoints(): List<RoomAreaCalculator.FloorPoint> = localCorners().map { it.floorPoint() }

    private fun buildSurfaceInfo(arSession: Session): String {
        val planes = arSession.getAllTrackables(Plane::class.java)
            .filter { it.trackingState == TrackingState.TRACKING && it.subsumedBy == null }

        val upward = planes.count { it.type == Plane.Type.HORIZONTAL_UPWARD_FACING }
        val vertical = planes.count { it.type == Plane.Type.VERTICAL }
        val downward = planes.count { it.type == Plane.Type.HORIZONTAL_DOWNWARD_FACING }

        return when {
            upward > 0 && vertical == 0 && downward == 0 ->
                getString(R.string.ar_surface_info_floor, upward)
            vertical > 0 && upward == 0 && downward == 0 ->
                getString(R.string.ar_surface_info_wall, vertical)
            planes.isNotEmpty() ->
                getString(R.string.ar_surface_info_mixed, planes.size)
            else -> getString(R.string.ar_surface_info_none)
        }
    }

    private fun buildDepthInfo(): String {
        return if (depthEnabled) {
            getString(R.string.ar_depth_on)
        } else {
            getString(R.string.ar_depth_off)
        }
    }

    private fun updateOverlay(camera: Camera) {
        val activeWindow = selectedWallIndex >= 0
        val anchors = if (activeWindow) windowPoints else measurePoints
        val points = anchors.map { point ->
            point.anchor.takeIf { measurementTracking && it.trackingState == TrackingState.TRACKING }?.let {
                val p = it.pose
                projectWorldPoint(floatArrayOf(p.tx(), p.ty(), p.tz()), camera)
            }
        }
        val labels = if (activeWindow) listOf("F", "0", "1", "2", "3") else null
        overlayView.post { overlayView.setMeasurement(points, false, showBoundary = false, pointLabels = labels) }
    }

    private fun projectWorldPoint(
        worldPoint: FloatArray,
        camera: Camera
    ): MeasurementOverlayView.ScreenPoint? {
        val viewMatrix = FloatArray(16)
        val projectionMatrix = FloatArray(16)
        val viewProjectionMatrix = FloatArray(16)
        val worldVector = floatArrayOf(worldPoint[0], worldPoint[1], worldPoint[2], 1f)
        val clipVector = FloatArray(4)

        camera.getViewMatrix(viewMatrix, 0)
        camera.getProjectionMatrix(projectionMatrix, 0, NEAR_CLIP_METERS, FAR_CLIP_METERS)
        Matrix.multiplyMM(viewProjectionMatrix, 0, projectionMatrix, 0, viewMatrix, 0)
        Matrix.multiplyMV(clipVector, 0, viewProjectionMatrix, 0, worldVector, 0)

        val clipW = clipVector[3]
        if (clipW <= 0f) return null

        val ndcX = clipVector[0] / clipW
        val ndcY = clipVector[1] / clipW
        val x = (ndcX + 1f) * 0.5f * overlayView.width
        val y = (1f - ndcY) * 0.5f * overlayView.height
        return MeasurementOverlayView.ScreenPoint(x, y)
    }

    private fun postMeasurementUi() {
        lastMeasurementUiMs = SystemClock.uptimeMillis()
        val corners = localCorners()
        val count = corners.size
        val restored = restoredRoom != null
        val saved = restored || completedRoom != null
        val tracking = saved || measurementTracking
        val footprint = corners.map { it.floorPoint() }
        val measurement = if (saved) RoomAreaCalculator.calculate(footprint) else null
        val unit = selectedUnit
        val room = restoredRoom ?: completedRoom
        val windows = room?.windows ?: emptyList()
        val activeWindow = selectedWallIndex >= 0
        val stepCount = windowPoints.size
        val selecting = choosingWall
        val review = windowReview
        val draft = if (activeWindow) windowLocalPoints() else emptyList()
        val displayWindow = review ?: windows.getOrNull(selectedSavedWindowIndex)
        val displayWall = if (activeWindow) WindowMeasurementCalculator.wall(corners, selectedWallIndex)
            else displayWindow?.let { WindowMeasurementCalculator.wall(corners, it.wallIndex) }
        val stage = if (activeWindow && !measurementTracking && review == null)
            "추적 대기 · 이미 비춘 벽을 천천히 다시 비추세요."
            else if (activeWindow) windowInstruction(stepCount) else if (restored)
            "저장 결과입니다. 창문을 새로 측정하려면 방을 다시 측정하세요."
            else if (saved) "방 입력 완료 · 창문이 있는 벽을 선택하세요."
            else "1단계 · 모서리를 4개 이상 찍고 ‘방 입력 완료’를 누르세요."
        val feedback = if (SystemClock.uptimeMillis() < feedbackUntilMillis) windowFeedback else ""
        runOnUiThread {
            floorPlanView.setFloorPlan(footprint, measurement != null)
            floorPlanView.setWindows(windows, if (activeWindow) selectedWallIndex else displayWall?.index ?: -1)
            undoButton.isEnabled = !selecting && !restored && (if (activeWindow) stepCount > 0 else count > 0 && windows.isEmpty())
            resetButton.isEnabled = count > 0 && !selecting
            resetButton.text = if (activeWindow) "창문 취소" else if (saved) "새 방 측정" else getString(R.string.ar_reset)
            placePointButton.isEnabled = !selecting && (restored || !activeWindow || measurementTracking || review != null)
            finishRoomButton.visibility = if (!saved && !activeWindow) View.VISIBLE else View.GONE
            finishRoomButton.isEnabled = count >= MIN_ROOM_POINTS && !selecting && measurementTracking
            placePointButton.text = when {
                selecting -> "벽 선택 중"
                activeWindow && review != null -> "창문 저장"
                activeWindow -> windowAction(stepCount)
                restored -> "새 방 측정"
                saved -> if (windows.isEmpty()) "창문 측정" else "창문 추가"
                else -> getString(R.string.ar_place_point_number, count + 1)
            }
            workflowHintText.text = if (feedback.isNotEmpty()) feedback else stage
            windowStageText.text = stage
            reticleHintText.text = if (activeWindow) stage else reticleHintText.text
            windowValuesText.text = if (activeWindow && review == null) {
                when {
                    !measurementTracking -> "추적 회복 후 임시 측정값을 표시합니다."
                    stepCount >= 2 -> buildString {
                        append(String.format(Locale.US,"임시값 · 바닥→좌하단: %.3f m",draft[1].y))
                        if (stepCount >= 3 && displayWall != null) {
                            val width = kotlin.math.abs(displayWall.along(draft[2])-displayWall.along(draft[1]))
                            append(String.format(Locale.US,"\n가로 폭: %.3f m",width))
                        }
                        if (stepCount >= 4) append(String.format(Locale.US,"\n세로 높이: %.3f m",draft[3].y-draft[2].y))
                    }
                    stepCount == 1 -> "바닥 기준점 저장됨 · 이제 창문 좌하단을 찍으세요."
                    else -> "바닥이 창문 높이의 0m 기준입니다."
                }
            } else displayWindow?.let { windowSummary(it) } ?: "창문 측정 결과가 여기에 표시됩니다."
            windowCoordinatesText.text = displayWindow?.takeIf { !activeWindow || review != null }?.let { windowCoordinateSummary(it) } ?: ""
            windowElevationView.visibility = if (displayWall != null) View.VISIBLE else View.GONE
            windowElevationView.setWindow(displayWall, if (activeWindow) review else displayWindow, draft)
            allWindowsText.text = windows.mapIndexed { i,w ->
                String.format(Locale.US, "창문 %d · 벽 %d · 하단 %.3f m · 폭 %.3f m · 높이 %.3f m", i+1,w.wallIndex+1,w.sillHeightMeters,w.widthMeters,w.heightMeters)
            }.joinToString("\n")
            windowListButton.visibility = if (windows.isEmpty()) View.GONE else View.VISIBLE
            windowListButton.isEnabled = !activeWindow && !selecting
            pointCountText.text = getString(R.string.ar_point_count, count)
            val coordinateLabel = if (corners.isEmpty()) getString(R.string.ar_coordinates_empty)
                else corners.joinToString("\n") { point ->
                    getString(R.string.ar_coordinate_row, point.orderIndex + 1, point.x, point.y, point.z)
                }
            if (coordinatesText.text.toString() != coordinateLabel) coordinatesText.text = coordinateLabel
            distanceText.text = measurement?.let {
                getString(R.string.ar_area_value, it.areaSquareMeters * unit.squareMeterFactor)
            } ?: getString(R.string.ar_distance_empty)
            distanceUnitText.setText(unit.symbolResId)
            unitButton.setText(unit.nameResId)
            resultHintText.text = when {
                restored -> getString(R.string.ar_saved_room_hint)
                !tracking && count > 0 -> getString(R.string.ar_result_tracking_lost)
                measurement != null -> getString(R.string.ar_perimeter_saved, measurement.perimeterMeters)
                else -> getString(R.string.ar_result_next, count + 1)
            }
            edgeLengthsText.text = measurement?.let {
                it.edgeMeters.mapIndexed { index,length -> String.format(Locale.US,"%d–%d: %.3f m",index+1,(index+1)%count+1,length) }.joinToString("\n")
            } ?: ""
            edgeLengthsText.visibility = if (measurement != null) View.VISIBLE else View.GONE
        }
    }

    private fun showUnitMenu() {
        unitMenuPopup?.dismiss()

        val popupWidth = dp(292)
        val popupContent = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), dp(10), dp(10), dp(10))
            background = getDrawable(R.drawable.bg_unit_dropdown)
            UnitMode.values().forEach { unitMode ->
                addView(createUnitMenuRow(unitMode))
            }
        }

        unitMenuPopup = PopupWindow(
            popupContent,
            popupWidth,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            true
        ).apply {
            isOutsideTouchable = true
            elevation = dp(10).toFloat()
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        }

        popupContent.measure(
            View.MeasureSpec.makeMeasureSpec(popupWidth, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        )

        val anchorLocation = IntArray(2)
        unitButton.getLocationOnScreen(anchorLocation)
        val x = max(dp(12), anchorLocation[0] + unitButton.width - popupWidth)
        val y = max(dp(16), anchorLocation[1] - popupContent.measuredHeight - dp(10))
        unitMenuPopup?.showAtLocation(window.decorView, Gravity.NO_GRAVITY, x, y)
    }

    private fun createUnitMenuRow(unitMode: UnitMode): View {
        val isSelected = unitMode == selectedUnit
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), 0, dp(12), 0)
            if (isSelected) {
                background = getDrawable(R.drawable.bg_unit_dropdown_item_selected)
            }
            setOnClickListener {
                selectedUnit = unitMode
                unitMenuPopup?.dismiss()
                unitMenuPopup = null
                surfaceView.queueEvent { postMeasurementUi() }
            }
        }

        val label = TextView(this).apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            text = getString(unitMode.fullLabelResId)
            setTextColor(
                if (isSelected) {
                    Color.parseColor("#68F08D")
                } else {
                    Color.WHITE
                }
            )
            textSize = 17f
        }

        val check = ImageView(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(24), dp(24))
            setImageResource(R.drawable.ic_check_unit)
            visibility = if (isSelected) View.VISIBLE else View.INVISIBLE
        }

        row.addView(label)
        row.addView(check)
        row.layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            dp(52)
        ).apply {
            bottomMargin = dp(4)
        }
        return row
    }

    private fun dp(value: Int): Int {
        return (value * resources.displayMetrics.density + 0.5f).toInt()
    }

    private fun undoLastPoint() {
        if (choosingWall) return
        if (selectedWallIndex >= 0) {
            windowReview = null
            windowPoints.removeLastOrNull()?.anchor?.detach()
            queuedPlacementRequests.clear()
            feedbackUntilMillis = 0L
            reticleTransientUntilMs = 0L
            postMeasurementUi()
            return
        }
        if (completedRoom?.windows?.isNotEmpty() == true) return
        completedRoom = null
        queuedPlacementRequests.clear()
        measurePoints.removeLastOrNull()?.anchor?.detach()
        reticleTransientUntilMs = 0L
        postMeasurementUi()
    }

    private fun clearMeasurement() {
        cancelWindow(updateUi = false)
        selectedSavedWindowIndex = -1
        completedRoom = null
        restoredRoom = null
        queuedPlacementRequests.clear()
        clearAnchorsOnly()
        measurementTracking = true
        overlayView.post {
            overlayView.clearMeasurement()
        }
        postMeasurementUi()
        postReticleState(ReticleState.SCANNING)
    }

    private fun restartArScreenForFreshScan() {
        startActivity(Intent(this, ARMeasureActivity::class.java))
        finish()
        overridePendingTransition(0, 0)
    }

    private fun clearAnchorsOnly() {
        measurePoints.forEach { it.anchor.detach() }
        measurePoints.clear()
    }

    private fun postStatus(messageResId: Int) {
        if (lastPostedStatus == messageResId) return
        lastPostedStatus = messageResId
        runOnUiThread {
            statusText.setText(messageResId)
        }
    }

    private fun postSurfaceInfo(surfaceMessage: String, depthMessage: String) {
        if (lastPostedSurfaceInfo == surfaceMessage && lastPostedDepthInfo == depthMessage) return
        lastPostedSurfaceInfo = surfaceMessage
        lastPostedDepthInfo = depthMessage
        runOnUiThread {
            surfaceInfoText.text = surfaceMessage
            depthInfoText.text = depthMessage
        }
    }

    private fun postReticleState(state: ReticleState, holdMs: Long = 0L) {
        reticleTransientUntilMs = if (holdMs > 0L) {
            SystemClock.uptimeMillis() + holdMs
        } else {
            0L
        }
        if (lastReticleState == state) return
        lastReticleState = state
        runOnUiThread {
            reticleView.setBackgroundResource(state.backgroundResId)
            reticleHintText.setText(state.hintResId)
            trackingProgress.visibility = if (state == ReticleState.SCANNING) {
                View.VISIBLE
            } else {
                View.GONE
            }
        }
    }

    private fun planeLabel(plane: Plane): String {
        return when (plane.type) {
            Plane.Type.HORIZONTAL_UPWARD_FACING -> "Floor/table"
            Plane.Type.HORIZONTAL_DOWNWARD_FACING -> "Ceiling"
            Plane.Type.VERTICAL -> "Wall/door"
        }
    }

    private val displayRotation: Int
        get() = display?.rotation ?: Surface.ROTATION_0

    private data class MeasurePoint(
        val anchor: Anchor,
        val surfaceLabel: String
    )

    private data class PlacementRequest(
        val x: Float,
        val y: Float
    )

    private data class SelectedHit(
        val hitResult: HitResult,
        val surfaceLabel: String,
        val priority: Int
    )

    private enum class ReticleState(
        val backgroundResId: Int,
        val hintResId: Int
    ) {
        SCANNING(R.drawable.bg_reticle_scanning, R.string.ar_reticle_scanning),
        READY_FIRST(R.drawable.bg_reticle_ready, R.string.ar_reticle_ready_first),
        READY_SECOND(R.drawable.bg_reticle_ready, R.string.ar_reticle_ready_second),
        READY_THIRD(R.drawable.bg_reticle_ready, R.string.ar_reticle_ready_third),
        READY_FOURTH(R.drawable.bg_reticle_ready, R.string.ar_reticle_ready_fourth),
        READY_MORE(R.drawable.bg_reticle_ready, R.string.ar_reticle_ready_more),
        TOO_CLOSE(R.drawable.bg_reticle_error, R.string.ar_error_too_close),
        CROSSED_EDGES(R.drawable.bg_reticle_error, R.string.ar_error_crossed),
        INVALID_SHAPE(R.drawable.bg_reticle_error, R.string.ar_error_shape),
        POINT_PLACED(R.drawable.bg_reticle_placed, R.string.ar_reticle_placed),
        NO_HIT(R.drawable.bg_reticle_error, R.string.ar_reticle_no_hit),
        MEASURED(R.drawable.bg_reticle_placed, R.string.ar_reticle_measured),
        SAVED_ROOM(R.drawable.bg_reticle_placed, R.string.ar_reticle_saved),
        WINDOW_READY(R.drawable.bg_reticle_ready, R.string.window_reticle_ready),
        WINDOW_REVIEW(R.drawable.bg_reticle_placed, R.string.window_reticle_review)
    }

    private enum class UnitMode(
        val symbolResId: Int,
        val nameResId: Int,
        val fullLabelResId: Int,
        val squareMeterFactor: Double
    ) {
        METERS(
            R.string.ar_unit_meters,
            R.string.ar_unit_meters_name,
            R.string.ar_unit_meters_full,
            1.0
        ),
        CENTIMETERS(
            R.string.ar_unit_centimeters,
            R.string.ar_unit_centimeters_name,
            R.string.ar_unit_centimeters_full,
            10000.0
        ),
        FEET(
            R.string.ar_unit_feet,
            R.string.ar_unit_feet_name,
            R.string.ar_unit_feet_full,
            10.7639104167
        ),
        INCHES(
            R.string.ar_unit_inches,
            R.string.ar_unit_inches_name,
            R.string.ar_unit_inches_full,
            1550.0031000062
        )
    }

    companion object {
        private const val MIN_ROOM_POINTS = 4
        private const val NEAR_CLIP_METERS = 0.1f
        private const val FAR_CLIP_METERS = 100f
        private const val HIT_PRIORITY_PLANE = 3
        private const val HIT_PRIORITY_DEPTH = 2
        private const val HIT_PRIORITY_POINT = 1
        private const val TRANSIENT_RETICLE_HOLD_MS = 900L
    }
}

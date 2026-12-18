package dev.local.physicstoolbox.tools

import android.Manifest
import android.content.Context
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import android.os.Handler
import android.os.Looper
import android.view.HapticFeedbackConstants
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.ar.core.ArCoreApk
import com.google.ar.core.Config
import com.google.ar.core.Coordinates2d
import com.google.ar.core.DepthPoint
import com.google.ar.core.Frame
import com.google.ar.core.Plane
import com.google.ar.core.Point
import com.google.ar.core.Session
import com.google.ar.core.TrackingFailureReason
import com.google.ar.core.TrackingState
import dev.local.physicstoolbox.AppEnvironment
import dev.local.physicstoolbox.core.geometry.MeasureGeometry
import dev.local.physicstoolbox.core.physics.Inclinometer
import dev.local.physicstoolbox.core.physics.Rangefinder
import dev.local.physicstoolbox.core.signal.Vec3
import dev.local.physicstoolbox.core.signal.VectorLowPassFilter
import dev.local.physicstoolbox.home.ToolID
import dev.local.physicstoolbox.sensors.CameraFeed
import dev.local.physicstoolbox.ui.Caption
import dev.local.physicstoolbox.ui.Card
import dev.local.physicstoolbox.ui.Palette
import dev.local.physicstoolbox.ui.RequirePermissions
import dev.local.physicstoolbox.ui.Segmented
import dev.local.physicstoolbox.ui.Stat
import dev.local.physicstoolbox.ui.StatGrid
import dev.local.physicstoolbox.ui.Stepper
import dev.local.physicstoolbox.ui.Throttle
import dev.local.physicstoolbox.ui.ToolScaffold
import dev.local.physicstoolbox.ui.degrees
import dev.local.physicstoolbox.ui.displayCompat
import dev.local.physicstoolbox.ui.findActivity
import dev.local.physicstoolbox.ui.fixed
import dev.local.physicstoolbox.ui.tr
import dev.local.physicstoolbox.ui.trf
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round

enum class ARMeasureMode(val title: String, val hint: String, val maxPoints: Int) {
    DISTANCE(dev.local.physicstoolbox.ui.en("Distance"), dev.local.physicstoolbox.ui.en("Add points along a path; each segment and the total are measured."), 30),
    HEIGHT(dev.local.physicstoolbox.ui.en("Height"), dev.local.physicstoolbox.ui.en("Put the first point on the floor, then aim at the top and tap Add."), 2),
    AREA(dev.local.physicstoolbox.ui.en("Area"), dev.local.physicstoolbox.ui.en("Add the corners of a flat shape in order around its edge."), 30),
    ANGLE(dev.local.physicstoolbox.ui.en("Angle"), dev.local.physicstoolbox.ui.en("Add three points: the middle one is the corner of the angle."), 3),
}

class ARRulerModel {
    var mode by mutableStateOf(ARMeasureMode.DISTANCE)
        private set
    var points by mutableStateOf(listOf<Vec3>())
        private set
    /** Where the centre of the screen meets a surface (or, in height mode, the vertical above the first point). */
    var aim by mutableStateOf<Vec3?>(null)
        private set
    /** Screen positions (px) of the points, for the overlay. */
    var screenPoints by mutableStateOf(listOf<Offset>())
        private set
    var aimScreenPoint by mutableStateOf<Offset?>(null)
        private set
    var tracking by mutableStateOf<String?>(tr("Move the phone slowly to find surfaces."))
        private set

    /** Read on the GL thread. */
    @Volatile var pointsSnapshot: List<Vec3> = emptyList()
        private set
    @Volatile var modeSnapshot = ARMeasureMode.DISTANCE
        private set

    fun changeMode(m: ARMeasureMode) {
        mode = m
        modeSnapshot = m
        clear()
    }

    fun update(aim: Vec3?, screenPoints: List<Offset>, aimScreenPoint: Offset?, tracking: String?) {
        this.aim = aim
        this.screenPoints = screenPoints
        this.aimScreenPoint = aimScreenPoint
        this.tracking = tracking
    }

    private fun replacePoints(p: List<Vec3>) {
        points = p
        pointsSnapshot = p
    }

    val canAdd get() = aim != null && points.size < mode.maxPoints
    fun add() { aim?.takeIf { canAdd }?.let { replacePoints(points + it) } }
    fun undo() { if (points.isNotEmpty()) replacePoints(points.dropLast(1)) }
    fun clear() = replacePoints(emptyList())

    /** Points plus the live aim point, as the measurement would be if Add were tapped now. */
    val previewPoints: List<Vec3> get() = aim?.takeIf { points.size < mode.maxPoints }?.let { points + it } ?: points

    val segments get() = MeasureGeometry.segmentLengths(previewPoints)

    val primary: Pair<String, String>?
        get() {
            val p = previewPoints
            return when (mode) {
                ARMeasureMode.DISTANCE -> if (p.size >= 2) length(MeasureGeometry.pathLength(p)) else null
                ARMeasureMode.HEIGHT -> if (p.size == 2) length(abs(p[1].y - p[0].y)) else null
                ARMeasureMode.AREA -> if (p.size >= 3) MeasureGeometry.polygonArea(p).let { a -> if (a < 1) round(a * 10_000).fixed(0) to "cm²" else a.fixed(2) to "m²" } else null
                ARMeasureMode.ANGLE -> if (p.size == 3) MeasureGeometry.angle(p[1], p[0], p[2]).degrees.fixed(1) to "°" else null
            }
        }

    /** Demo measurement of a 1.20 × 0.80 m table top, drawn on a placeholder picture. */
    fun loadDemo(size: IntSize) {
        val corners = listOf(Vec3(0.0, 0.75, 0.0), Vec3(1.2, 0.75, 0.0), Vec3(1.2, 0.75, -0.8), Vec3(0.0, 0.75, -0.8))
        val screen = DEMO_TABLE.map { Offset(it.x * size.width, it.y * size.height) }
        val count = when (mode) {
            ARMeasureMode.ANGLE -> 3
            ARMeasureMode.HEIGHT -> 2
            ARMeasureMode.DISTANCE -> 3
            ARMeasureMode.AREA -> 4
        }
        if (mode == ARMeasureMode.HEIGHT) {
            replacePoints(listOf(Vec3(0.0, 0.0, 0.0)))
            update(Vec3(0.0, 0.75, 0.0), listOf(Offset(size.width * 0.14f, size.height * 0.64f)), screen[0], null)
        } else {
            replacePoints(corners.take(count))
            update(null, screen.take(count), null, null)
        }
    }

    companion object {
        /** Corners of the demo table top as fractions of the view, clear of the controls at the bottom. */
        val DEMO_TABLE = listOf(Offset(0.14f, 0.40f), Offset(0.86f, 0.38f), Offset(0.72f, 0.16f), Offset(0.28f, 0.17f))

        fun length(metres: Double) = if (metres < 1) (metres * 100).fixed(1) to "cm" else metres.fixed(3) to "m"
    }
}

private enum class ARSupport { CHECKING, READY, NEEDS_INSTALL, UNSUPPORTED }

@Composable
fun ARRulerTool(onBack: () -> Unit) {
    val context = LocalContext.current
    val model = remember { ARRulerModel() }
    var support by remember { mutableStateOf(if (AppEnvironment.isSimulated) ARSupport.READY else ARSupport.CHECKING) }
    var useRangefinder by remember { mutableStateOf(false) }
    var sessionError by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        if (AppEnvironment.isSimulated) return@LaunchedEffect
        // Availability may need a moment to be known.
        repeat(20) {
            val a = ArCoreApk.getInstance().checkAvailability(context)
            if (!a.isTransient) {
                support = when (a) {
                    ArCoreApk.Availability.SUPPORTED_INSTALLED -> ARSupport.READY
                    ArCoreApk.Availability.SUPPORTED_APK_TOO_OLD, ArCoreApk.Availability.SUPPORTED_NOT_INSTALLED -> ARSupport.NEEDS_INSTALL
                    else -> ARSupport.UNSUPPORTED
                }
                return@LaunchedEffect
            }
            kotlinx.coroutines.delay(200)
        }
        support = ARSupport.UNSUPPORTED
    }
    val arPossible = support == ARSupport.READY && sessionError == null
    ToolScaffold(ToolID.AR_RULER, onBack, scrolls = false) {
        if (!AppEnvironment.isSimulated) {
            Box(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                Segmented(listOf(false, true), useRangefinder || !arPossible, { if (it) tr("Rangefinder") else "ARCore" }) {
                    if (!it && !arPossible) return@Segmented
                    useRangefinder = it
                }
            }
        }
        when {
            AppEnvironment.isSimulated -> ARMeasureScreen(model, demo = true, onError = {})
            support == ARSupport.CHECKING -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Waiting(tr("Checking for ARCore…")) }
            useRangefinder || !arPossible -> Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
                val reason = when {
                    sessionError != null -> sessionError
                    support == ARSupport.NEEDS_INSTALL -> tr("ARCore (Google Play Services for AR) isn't installed. Install it from your app store for the AR ruler; until then the rangefinder measures with the tilt of the phone.")
                    support == ARSupport.UNSUPPORTED -> tr("ARCore isn't available on this phone (for example without Google services), so the rangefinder measures with the tilt of the phone.")
                    else -> null
                }
                if (reason != null) Caption(reason)
                if (support == ARSupport.NEEDS_INSTALL) {
                    OutlinedButton(onClick = {
                        context.findActivity()?.let { activity ->
                            runCatching {
                                if (ArCoreApk.getInstance().requestInstall(activity, true) == ArCoreApk.InstallStatus.INSTALLED) support = ARSupport.READY
                            }
                        }
                    }) { Text(tr("Install ARCore")) }
                }
                RangefinderTool()
            }
            else -> RequirePermissions(listOf(Manifest.permission.CAMERA), tr("Camera access is off. Allow it to measure with the camera.")) {
                ARMeasureScreen(model, demo = false, onError = { sessionError = it })
            }
        }
    }
}

@Composable
private fun ARMeasureScreen(model: ARRulerModel, demo: Boolean, onError: (String) -> Unit) {
    var size by remember { mutableStateOf(IntSize.Zero) }
    val view = LocalView.current
    Box(Modifier.fillMaxSize().onSizeChanged { size = it }) {
        if (demo) {
            DemoBackground()
            LaunchedEffect(size, model.mode) { if (size != IntSize.Zero) model.loadDemo(size) }
        } else {
            ARCoreView(model, onError)
        }
        MeasurementOverlay(model)
        Crosshair(model.aim != null, Modifier.align(Alignment.Center))
        Column(Modifier.align(Alignment.TopCenter).padding(top = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            model.tracking?.let {
                Surface(shape = CircleShape, color = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f)) {
                    Text(it, Modifier.padding(horizontal = 12.dp, vertical = 6.dp), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                }
            }
            if (demo) {
                Text(
                    tr("AR needs a real phone. Showing a demo measurement."), color = Color.White, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(top = 4.dp).background(Palette.purple.copy(alpha = 0.8f), CircleShape).padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }
        }
        Surface(
            Modifier.align(Alignment.BottomCenter).padding(16.dp).fillMaxWidth(),
            shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
        ) {
            Column(Modifier.padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                val p = model.primary
                if (p != null) {
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(p.first, fontSize = 44.sp, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.width(4.dp))
                        Text(p.second, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(bottom = 8.dp))
                    }
                    if (model.mode == ARMeasureMode.AREA && model.previewPoints.size >= 3) {
                        val perimeter = ARRulerModel.length(MeasureGeometry.perimeter(model.previewPoints))
                        Caption(trf("Perimeter %s %s", perimeter.first, perimeter.second))
                    }
                } else {
                    Text(tr(model.mode.hint), textAlign = TextAlign.Center, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Segmented(ARMeasureMode.entries, model.mode, { tr(it.title) }) { model.changeMode(it) }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedButton(onClick = model::undo, enabled = model.points.isNotEmpty()) {
                        Icon(Icons.AutoMirrored.Filled.Undo, null)
                        Text(" " + tr("Undo"))
                    }
                    Spacer(Modifier.weight(1f))
                    FilledIconButton(
                        onClick = { model.add(); view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY) },
                        enabled = model.canAdd && !demo, modifier = Modifier.size(64.dp),
                    ) { Icon(Icons.Filled.Add, tr("Add"), Modifier.size(36.dp)) }
                    Spacer(Modifier.weight(1f))
                    OutlinedButton(onClick = model::clear, enabled = model.points.isNotEmpty()) {
                        Icon(Icons.Filled.Delete, null)
                        Text(" " + tr("Clear"))
                    }
                }
            }
        }
    }
}

@Composable
private fun DemoBackground() {
    Canvas(Modifier.fillMaxSize()) {
        drawRect(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color(0xFFD9D9D9), Color(0xFF999999))))
        val path = Path()
        ARRulerModel.DEMO_TABLE.forEachIndexed { i, p ->
            val o = Offset(p.x * size.width, p.y * size.height)
            if (i == 0) path.moveTo(o.x, o.y) else path.lineTo(o.x, o.y)
        }
        path.close()
        drawPath(path, Color(0xFFA2845E).copy(alpha = 0.55f))
    }
}

/** Lines and length labels drawn over the camera picture. */
@Composable
private fun MeasurementOverlay(model: ARRulerModel) {
    val measurer = rememberTextMeasurer()
    Canvas(Modifier.fillMaxSize()) {
        val pts = model.screenPoints + listOfNotNull(model.aimScreenPoint)
        val closed = model.mode == ARMeasureMode.AREA && pts.size >= 3
        if (pts.isNotEmpty()) {
            val path = Path()
            pts.forEachIndexed { i, p -> if (i == 0) path.moveTo(p.x, p.y) else path.lineTo(p.x, p.y) }
            if (closed) {
                path.close()
                drawPath(path, Palette.yellow.copy(alpha = 0.2f), style = Fill)
            }
            drawPath(
                path, Palette.yellow,
                style = Stroke(3.dp.toPx(), cap = StrokeCap.Round, pathEffect = if (model.aimScreenPoint != null) PathEffect.dashPathEffect(floatArrayOf(2.dp.toPx(), 6.dp.toPx())) else null),
            )
        }
        model.screenPoints.forEach { p ->
            drawCircle(Color.White, 6.dp.toPx(), p)
            drawCircle(Palette.yellow, 6.dp.toPx(), p, style = Stroke(2.dp.toPx()))
        }
        if (model.mode == ARMeasureMode.DISTANCE || model.mode == ARMeasureMode.AREA) {
            val lengths = model.segments
            for (i in 0 until pts.size - 1) {
                if (i >= lengths.size) break
                val l = ARRulerModel.length(lengths[i])
                val text = measurer.measure("${l.first} ${l.second}", TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color.White))
                val mid = Offset((pts[i].x + pts[i + 1].x) / 2, (pts[i].y + pts[i + 1].y) / 2 - 14.dp.toPx())
                val pad = 6.dp.toPx()
                drawRoundRect(
                    Color.Black.copy(alpha = 0.6f), Offset(mid.x - text.size.width / 2 - pad, mid.y - text.size.height / 2 - 3.dp.toPx()),
                    androidx.compose.ui.geometry.Size(text.size.width + 2 * pad, text.size.height + 6.dp.toPx()), androidx.compose.ui.geometry.CornerRadius(50f),
                )
                drawText(text, topLeft = Offset(mid.x - text.size.width / 2, mid.y - text.size.height / 2))
            }
        }
    }
}

@Composable
private fun Crosshair(active: Boolean, modifier: Modifier = Modifier) {
    val color = if (active) Palette.yellow else Color.White.copy(alpha = 0.7f)
    Canvas(modifier.size(28.dp)) {
        drawCircle(Color.Black.copy(alpha = 0.3f), size.minDimension / 2 + 1.dp.toPx(), style = Stroke(3.dp.toPx()))
        drawCircle(color, size.minDimension / 2 - 1.dp.toPx(), style = Stroke(2.dp.toPx()))
        drawCircle(color, 2.dp.toPx())
    }
}

/** ARCore session drawn into a GLSurfaceView; every frame it hit-tests the screen centre and projects the points. */
@Composable
private fun ARCoreView(model: ARRulerModel, onError: (String) -> Unit) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val session = remember {
        try {
            Session(context).also { s ->
                val config = Config(s).apply {
                    planeFindingMode = Config.PlaneFindingMode.HORIZONTAL_AND_VERTICAL
                    focusMode = Config.FocusMode.AUTO
                    if (s.isDepthModeSupported(Config.DepthMode.AUTOMATIC)) depthMode = Config.DepthMode.AUTOMATIC
                }
                s.configure(config)
            }
        } catch (e: Exception) {
            onError(tr("ARCore couldn't start on this phone, so the rangefinder is used instead.") + " (" + e.javaClass.simpleName + ")")
            null
        }
    } ?: return
    val renderer = remember { ARRenderer(context, session, model) }
    val glView = remember {
        GLSurfaceView(context).apply {
            preserveEGLContextOnPause = true
            setEGLContextClientVersion(2)
            setEGLConfigChooser(8, 8, 8, 8, 16, 0)
            setRenderer(renderer)
            renderMode = GLSurfaceView.RENDERMODE_CONTINUOUSLY
        }
    }
    DisposableEffect(lifecycle) {
        fun resume() = runCatching { session.resume(); glView.onResume() }.onFailure { onError(tr("The camera is in use by another app.")) }
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> resume()
                Lifecycle.Event.ON_PAUSE -> { glView.onPause(); session.pause() }
                else -> {}
            }
        }
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) resume()
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            glView.onPause()
            session.pause()
            session.close()
        }
    }
    AndroidView({ glView }, Modifier.fillMaxSize())
}

private class ARRenderer(context: Context, private val session: Session, private val model: ARRulerModel) : GLSurfaceView.Renderer {
    private val main = Handler(Looper.getMainLooper())
    private val context = context
    private val background = BackgroundRenderer()
    private var width = 1
    private var height = 1
    private val view = FloatArray(16)
    private val projection = FloatArray(16)
    private val viewProjection = FloatArray(16)
    private val throttle = Throttle(30.0)

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES20.glClearColor(0f, 0f, 0f, 1f)
        background.create()
        session.setCameraTextureName(background.textureId)
    }

    override fun onSurfaceChanged(gl: GL10?, w: Int, h: Int) {
        width = w
        height = h
        GLES20.glViewport(0, 0, w, h)
        session.setDisplayGeometry(context.displayCompat()?.rotation ?: 0, w, h)
    }

    override fun onDrawFrame(gl: GL10?) {
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
        val frame = try {
            session.update()
        } catch (e: Exception) {
            return
        }
        background.draw(frame)
        if (!throttle.ready(System.nanoTime() / 1e9)) return
        val camera = frame.camera
        val mode = model.modeSnapshot
        val points = model.pointsSnapshot
        var aim: Vec3? = null
        val tracking: String?
        if (camera.trackingState == TrackingState.TRACKING) {
            camera.getViewMatrix(view, 0)
            camera.getProjectionMatrix(projection, 0, 0.05f, 100f)
            Matrix.multiplyMM(viewProjection, 0, projection, 0, view, 0)
            val base = points.firstOrNull()
            aim = if (mode == ARMeasureMode.HEIGHT && base != null) {
                // Closest point on the vertical through the floor point to the camera's line of sight.
                val pose = camera.pose
                val z = pose.zAxis
                MeasureGeometry.closestPointOnLine(base, Vec3(0.0, 1.0, 0.0), Vec3(pose.tx().toDouble(), pose.ty().toDouble(), pose.tz().toDouble()), Vec3(-z[0].toDouble(), -z[1].toDouble(), -z[2].toDouble()))
            } else {
                hitTest(frame)
            }
            tracking = if (aim == null) tr("Aim at a surface.") else null
        } else {
            tracking = when (camera.trackingFailureReason) {
                TrackingFailureReason.INSUFFICIENT_FEATURES -> tr("Not enough detail: aim at a textured, well-lit surface.")
                TrackingFailureReason.EXCESSIVE_MOTION -> tr("Move the phone more slowly.")
                TrackingFailureReason.INSUFFICIENT_LIGHT -> tr("Too dark: turn on a light.")
                else -> if (camera.trackingState == TrackingState.STOPPED) tr("Tracking isn't available.") else tr("Move the phone slowly to find surfaces.")
            }
        }
        val tracked = camera.trackingState == TrackingState.TRACKING
        val screen = if (tracked) points.mapNotNull { project(it) } else emptyList()
        val aimScreen = if (tracked && points.size < mode.maxPoints) aim?.let { project(it) } else null
        main.post { model.update(aim, screen, aimScreen, tracking) }
    }

    /** Where the centre of the screen meets a surface: a plane, a depth point or a surface feature point. */
    private fun hitTest(frame: Frame): Vec3? {
        for (hit in frame.hitTest(width / 2f, height / 2f)) {
            val t = hit.trackable
            val ok = when (t) {
                is Plane -> t.isPoseInPolygon(hit.hitPose)
                is DepthPoint -> true
                is Point -> t.orientationMode == Point.OrientationMode.ESTIMATED_SURFACE_NORMAL
                else -> false
            }
            if (ok) {
                val p = hit.hitPose
                return Vec3(p.tx().toDouble(), p.ty().toDouble(), p.tz().toDouble())
            }
        }
        return null
    }

    private fun project(p: Vec3): Offset? {
        val clip = FloatArray(4)
        Matrix.multiplyMV(clip, 0, viewProjection, 0, floatArrayOf(p.x.toFloat(), p.y.toFloat(), p.z.toFloat(), 1f), 0)
        if (clip[3] <= 0f) return null
        return Offset((clip[0] / clip[3] + 1) / 2 * width, (1 - clip[1] / clip[3]) / 2 * height)
    }
}

/** Draws the camera image that ARCore writes into an external OES texture. */
private class BackgroundRenderer {
    var textureId = -1
        private set
    private var program = 0
    private var positionAttrib = 0
    private var texCoordAttrib = 0
    private val quad: FloatBuffer = floatBuffer(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f))
    private val texCoords: FloatBuffer = floatBuffer(FloatArray(8))

    fun create() {
        val tex = IntArray(1)
        GLES20.glGenTextures(1, tex, 0)
        textureId = tex[0]
        val target = GLES11Ext.GL_TEXTURE_EXTERNAL_OES
        GLES20.glBindTexture(target, textureId)
        GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        program = GLES20.glCreateProgram().also {
            GLES20.glAttachShader(it, shader(GLES20.GL_VERTEX_SHADER, VERTEX))
            GLES20.glAttachShader(it, shader(GLES20.GL_FRAGMENT_SHADER, FRAGMENT))
            GLES20.glLinkProgram(it)
        }
        positionAttrib = GLES20.glGetAttribLocation(program, "a_Position")
        texCoordAttrib = GLES20.glGetAttribLocation(program, "a_TexCoord")
    }

    fun draw(frame: Frame) {
        if (frame.hasDisplayGeometryChanged()) {
            quad.position(0)
            texCoords.position(0)
            frame.transformCoordinates2d(Coordinates2d.OPENGL_NORMALIZED_DEVICE_COORDINATES, quad, Coordinates2d.TEXTURE_NORMALIZED, texCoords)
        }
        if (frame.timestamp == 0L) return
        quad.position(0)
        texCoords.position(0)
        GLES20.glDisable(GLES20.GL_DEPTH_TEST)
        GLES20.glDepthMask(false)
        GLES20.glUseProgram(program)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, textureId)
        GLES20.glVertexAttribPointer(positionAttrib, 2, GLES20.GL_FLOAT, false, 0, quad)
        GLES20.glVertexAttribPointer(texCoordAttrib, 2, GLES20.GL_FLOAT, false, 0, texCoords)
        GLES20.glEnableVertexAttribArray(positionAttrib)
        GLES20.glEnableVertexAttribArray(texCoordAttrib)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glDisableVertexAttribArray(positionAttrib)
        GLES20.glDisableVertexAttribArray(texCoordAttrib)
        GLES20.glDepthMask(true)
        GLES20.glEnable(GLES20.GL_DEPTH_TEST)
    }

    private fun shader(type: Int, source: String) = GLES20.glCreateShader(type).also {
        GLES20.glShaderSource(it, source)
        GLES20.glCompileShader(it)
    }

    companion object {
        private const val VERTEX = "attribute vec4 a_Position;\nattribute vec2 a_TexCoord;\nvarying vec2 v_TexCoord;\nvoid main() {\n  gl_Position = a_Position;\n  v_TexCoord = a_TexCoord;\n}\n"
        private const val FRAGMENT = "#extension GL_OES_EGL_image_external : require\nprecision mediump float;\nvarying vec2 v_TexCoord;\nuniform samplerExternalOES sTexture;\nvoid main() {\n  gl_FragColor = texture2D(sTexture, v_TexCoord);\n}\n"

        fun floatBuffer(values: FloatArray): FloatBuffer =
            ByteBuffer.allocateDirect(values.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().apply { put(values); position(0) }
    }
}

// Rangefinder: distance and height from the tilt of the phone, when ARCore isn't there.

class RangefinderModel {
    var cameraHeight by mutableDoubleStateOf(1.50)
    var depression by mutableDoubleStateOf(0.0)
        private set
    /** Distance locked by aiming at the foot of an object. */
    var baseDistance by mutableStateOf<Double?>(null)
        private set
    private val filter = VectorLowPassFilter(0.2, 0.01)
    private val throttle = Throttle(20.0)

    fun receive(s: dev.local.physicstoolbox.sensors.MotionSample) {
        val g = filter(s.gravity)
        if (throttle.ready(s.time)) depression = Inclinometer.cameraDepression(g)
    }

    val distance get() = Rangefinder.distance(cameraHeight, depression)
    val height: Double? get() = baseDistance?.let { Rangefinder.height(cameraHeight, it, depression) }

    fun lockBase() { baseDistance = distance }
    fun clearBase() { baseDistance = null }
}

@Composable
private fun RangefinderTool() {
    val model = remember { RangefinderModel() }
    CollectMotion { model.receive(it) }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(vertical = 8.dp)) {
        RequirePermissions(listOf(Manifest.permission.CAMERA), tr("Camera access is off. Allow it to measure with the camera.")) {
            Box(Modifier.fillMaxWidth().height(200.dp).clip(RoundedCornerShape(12.dp)).background(Color.Black)) {
                CameraFeed(Modifier.fillMaxSize()) {}
                Crosshair(true, Modifier.align(Alignment.Center))
            }
        }
        Card {
            val d = model.distance
            val base = model.baseDistance
            if (base == null) {
                Text(tr("Aim the cross at the foot of the object."), style = MaterialTheme.typography.bodySmall)
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(d?.let { ARRulerModel.length(it).first } ?: "—", fontSize = 44.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.width(4.dp))
                    Text(d?.let { ARRulerModel.length(it).second } ?: "m", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(bottom = 8.dp))
                }
                Caption(tr("Distance along the floor"))
                Button(onClick = model::lockBase, enabled = d != null) { Text(tr("Lock distance, then aim at the top")) }
            } else {
                val h = model.height
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(h?.let { ARRulerModel.length(max(0.0, it)).first } ?: "—", fontSize = 44.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.width(4.dp))
                    Text(h?.let { ARRulerModel.length(max(0.0, it)).second } ?: "m", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(bottom = 8.dp))
                }
                Caption(trf("Height of the point under the cross, %s m away.", base.fixed(2)))
                OutlinedButton(onClick = model::clearBase) { Text(tr("Measure a new distance")) }
            }
            StatGrid(2, listOf(Stat(tr("Below the horizon"), model.depression.fixed(1), "°")))
        }
        Card {
            Stepper(
                tr("Camera height above the floor"), "${model.cameraHeight.fixed(2)} m",
                { model.cameraHeight = max(0.2, round((model.cameraHeight - 0.01) * 100) / 100) },
                { model.cameraHeight = min(3.0, round((model.cameraHeight + 0.01) * 100) / 100) },
            )
            Caption(tr("Hold the phone at this height and keep it there while aiming. Accuracy drops for points far away, where the angle is small."))
        }
    }
}

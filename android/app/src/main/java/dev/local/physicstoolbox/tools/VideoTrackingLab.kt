package dev.local.physicstoolbox.tools

import android.Manifest
import android.content.Context
import android.content.Intent
import android.graphics.SurfaceTexture
import android.net.Uri
import android.provider.MediaStore
import android.util.Log
import android.view.TextureView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.local.physicstoolbox.AppEnvironment
import dev.local.physicstoolbox.core.recording.SampleSeries
import dev.local.physicstoolbox.core.tracking.ColorBlobTracker
import dev.local.physicstoolbox.core.tracking.Kinematics
import dev.local.physicstoolbox.core.tracking.PixelOrder
import dev.local.physicstoolbox.core.tracking.TrackPoint
import dev.local.physicstoolbox.home.ToolID
import dev.local.physicstoolbox.sensors.HighSpeedRecorder
import dev.local.physicstoolbox.sensors.SyntheticVideo
import dev.local.physicstoolbox.sensors.VideoFrame
import dev.local.physicstoolbox.sensors.VideoFrameReader
import dev.local.physicstoolbox.sensors.VideoInfo
import dev.local.physicstoolbox.ui.Caption
import dev.local.physicstoolbox.ui.Card
import dev.local.physicstoolbox.ui.ChartSeries
import dev.local.physicstoolbox.ui.LabeledSlider
import dev.local.physicstoolbox.ui.LiveChart
import dev.local.physicstoolbox.ui.Notice
import dev.local.physicstoolbox.ui.Palette
import dev.local.physicstoolbox.ui.RequirePermissions
import dev.local.physicstoolbox.ui.Stat
import dev.local.physicstoolbox.ui.StatGrid
import dev.local.physicstoolbox.ui.Stepper
import dev.local.physicstoolbox.ui.ToolScaffold
import dev.local.physicstoolbox.ui.fixed
import dev.local.physicstoolbox.ui.shareFile
import dev.local.physicstoolbox.ui.signed
import dev.local.physicstoolbox.ui.tr
import dev.local.physicstoolbox.ui.trf
import java.io.File
import kotlin.coroutines.coroutineContext
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface VideoPhase {
    data object Choosing : VideoPhase
    data object Loading : VideoPhase
    data object Ready : VideoPhase
    data class Tracking(val progress: Double) : VideoPhase
    data object Done : VideoPhase
    data class Failed(val message: String) : VideoPhase
}

class VideoTrackingModel(private val context: Context, private val scope: CoroutineScope) {
    companion object {
        const val ANALYSIS_SIZE = 480
    }

    var phase by mutableStateOf<VideoPhase>(VideoPhase.Choosing)
        private set
    var uri by mutableStateOf<Uri?>(null)
        private set
    var info by mutableStateOf<VideoInfo?>(null)
        private set
    var firstFrame by mutableStateOf<VideoFrame?>(null)
        private set
    var image by mutableStateOf<ImageBitmap?>(null)
        private set
    var target by mutableStateOf<Triple<Int, Int, Int>?>(null)
    var tolerance by mutableDoubleStateOf(70.0)
    /** Scale handles in frame pixels. */
    var handleA by mutableStateOf(Offset(80f, 600f))
    var handleB by mutableStateOf(Offset(280f, 600f))
    var scaleLength by mutableDoubleStateOf(0.5)
    /** How many times slower than real time the file plays (1 for a real-time 240 fps file). */
    var slowdown by mutableDoubleStateOf(1.0)
    var track by mutableStateOf(listOf<TrackPoint>())
        private set
    var pixelTrack by mutableStateOf(listOf<Offset>())
        private set
    var fit by mutableStateOf<Kinematics.AccelerationFit?>(null)
        private set
    var exportFile by mutableStateOf<File?>(null)
        private set
    private var job: Job? = null

    fun load(uri: Uri, isSample: Boolean = false) {
        job?.cancel()
        job = scope.launch { loadNow(uri, isSample) }
    }

    private suspend fun loadNow(uri: Uri, isSample: Boolean) {
        phase = VideoPhase.Loading
        this.uri = uri
        track = emptyList()
        pixelTrack = emptyList()
        fit = null
        exportFile = null
        try {
            val (i, first) = withContext(Dispatchers.Default) {
                VideoFrameReader.info(context, uri) to VideoFrameReader.firstFrame(context, uri, ANALYSIS_SIZE)
            }
            first ?: error(tr("The video has no frames."))
            info = i
            firstFrame = first
            image = first.toBitmap().asImageBitmap()
            if (isSample) {
                // The sample clip's scale bar and ball colour.
                val s = first.width.toDouble() / SyntheticVideo.WIDTH
                val (a, b) = SyntheticVideo.scaleBar
                handleA = Offset((a.first * s).toFloat(), (a.second * s).toFloat())
                handleB = Offset((b.first * s).toFloat(), (b.second * s).toFloat())
                scaleLength = 0.5
                slowdown = 1.0
                val ball = SyntheticVideo.ballPosition(0.0)
                target = first.color((ball.first * s).roundToInt(), (ball.second * s).roundToInt())
            } else {
                handleA = Offset(first.width * 0.25f, first.height * 0.9f)
                handleB = Offset(first.width * 0.75f, first.height * 0.9f)
                target = null
                // A slow-motion file that plays back slowed says how fast it was captured.
                val capture = i.captureFrameRate
                slowdown = if (capture != null && capture > i.frameRate * 1.5) (capture / i.frameRate).roundToInt().toDouble().coerceIn(1.0, 16.0) else 1.0
            }
            phase = VideoPhase.Ready
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            Log.w(AppEnvironment.LOG_TAG, "video load", e)
            phase = VideoPhase.Failed(tr("The video couldn't be opened.") + " (" + (e.message ?: e.javaClass.simpleName) + ")")
        }
    }

    fun loadSample(then: (() -> Unit)? = null) {
        job?.cancel()
        job = scope.launch {
            phase = VideoPhase.Loading
            try {
                val file = withContext(Dispatchers.Default) { SyntheticVideo.make(context) }
                loadNow(Uri.fromFile(file), isSample = true)
                if (phase == VideoPhase.Ready) then?.invoke()
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                Log.w(AppEnvironment.LOG_TAG, "sample clip", e)
                phase = VideoPhase.Failed(tr("The sample clip couldn't be made.") + " (" + (e.message ?: e.javaClass.simpleName) + ")")
            }
        }
    }

    fun pickTarget(x: Float, y: Float) {
        val frame = firstFrame ?: return
        target = frame.color(x.roundToInt(), y.roundToInt())
    }

    val metresPerPixel: Double?
        get() = Kinematics.metresPerPixel(handleA.x.toDouble(), handleA.y.toDouble(), handleB.x.toDouble(), handleB.y.toDouble(), scaleLength)

    fun startTracking() {
        val uri = uri ?: return
        val target = target ?: return
        val mpp = metresPerPixel ?: return
        val frame = firstFrame ?: return
        val duration = info?.duration ?: 1.0
        val tolerance = tolerance
        val slowdown = max(slowdown, 1.0)
        val originY = frame.height.toDouble()
        phase = VideoPhase.Tracking(0.0)
        job = scope.launch {
            try {
                val (points, pixels) = withContext(Dispatchers.Default) {
                    track(uri, target, tolerance, mpp, originY, slowdown, duration) { p ->
                        scope.launch { if (phase is VideoPhase.Tracking) phase = VideoPhase.Tracking(p) }
                    }
                }
                finish(points, pixels)
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                phase = VideoPhase.Failed(e.message ?: e.javaClass.simpleName)
            }
        }
    }

    /** Tracks the object through every frame, off the main thread. */
    private suspend fun track(
        uri: Uri, target: Triple<Int, Int, Int>, tolerance: Double, mpp: Double, originY: Double, slowdown: Double, duration: Double,
        progress: (Double) -> Unit,
    ): Pair<List<TrackPoint>, List<Offset>> {
        val tracker = ColorBlobTracker(target, tolerance, searchRadius = 40, minimumPixels = 4)
        val points = ArrayList<TrackPoint>()
        val pixels = ArrayList<Offset>()
        var lastProgress = 0.0
        var firstTime: Double? = null
        val context = coroutineContext
        VideoFrameReader.read(this.context, uri, ANALYSIS_SIZE) { frame ->
            val t0 = firstTime ?: frame.time.also { firstTime = it }
            tracker.locate(frame.pixels, frame.width, frame.height, frame.bytesPerRow, PixelOrder.RGBA)?.let { blob ->
                val (x, y) = Kinematics.metres(blob.x, blob.y, 0.0, originY, mpp)
                points += TrackPoint(frame.time / slowdown, x, y)
                pixels += Offset(blob.x.toFloat(), blob.y.toFloat())
            }
            val fraction = (frame.time - t0) / max(duration, 0.001)
            if (fraction - lastProgress > 0.05) {
                lastProgress = fraction
                progress(min(fraction, 1.0))
            }
            context.isActive
        }
        return points to pixels
    }

    fun cancelTracking() {
        job?.cancel()
        phase = VideoPhase.Ready
    }

    private fun finish(points: List<TrackPoint>, pixels: List<Offset>) {
        // Times from the first detection.
        val t0 = points.firstOrNull()?.time ?: 0.0
        track = points.map { TrackPoint(it.time - t0, it.x, it.y) }
        pixelTrack = pixels
        val f = Kinematics.fitConstantAcceleration(track)
        fit = f
        if (AppEnvironment.autoDemo && f != null) {
            Log.i(
                AppEnvironment.LOG_TAG,
                "VideoTracking: ${(info?.frameRate ?: 0.0).fixed(1)} fps, ${track.size} points, ax ${f.ax.fixed(3)}, ay ${f.ay.fixed(3)}, " +
                    "vx0 ${f.vx0.fixed(3)}, vy0 ${f.vy0.fixed(3)}, r2 ${f.r2y.fixed(5)}",
            )
        }
        val series = SampleSeries(listOf("x (m)", "y (m)", "vx (m/s)", "vy (m/s)"))
        for ((p, v) in track.zip(Kinematics.velocities(track))) series.append(p.time, doubleArrayOf(p.x, p.y, v.vx, v.vy))
        exportFile = runCatching {
            File(File(context.cacheDir, "exports").apply { mkdirs() }, "video-track.csv").apply { writeText(series.csv()) }
        }.getOrNull()
        phase = VideoPhase.Done
    }

    fun reset() {
        job?.cancel()
        phase = VideoPhase.Choosing
        uri = null
        firstFrame = null
        image = null
        track = emptyList()
        pixelTrack = emptyList()
        fit = null
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun VideoTrackingLab(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val model = remember { VideoTrackingModel(context.applicationContext, scope) }
    var showRecorder by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> uri?.let { model.load(it) } }
    val results = remember { BringIntoViewRequester() }
    LaunchedEffect(Unit) {
        if (AppEnvironment.autoDemo && model.phase == VideoPhase.Choosing) model.loadSample { model.startTracking() }
    }
    LaunchedEffect(model.phase) { if (model.phase == VideoPhase.Done) results.bringIntoView() }

    ToolScaffold(ToolID.VIDEO_TRACKING, onBack) {
        when (val phase = model.phase) {
            VideoPhase.Choosing -> {
                Card {
                    Text(tr("Film a moving object side-on from a tripod, with something of known length in the picture (a metre stick works well). A brightly coloured ball against a plain background tracks best."))
                }
                Button(onClick = { showRecorder = true }, enabled = !AppEnvironment.isSimulated, modifier = Modifier.fillMaxWidth().height(52.dp)) {
                    Icon(Icons.Filled.Videocam, null)
                    Text(" " + tr("Record slow motion"))
                }
                OutlinedButton(
                    onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)) },
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                ) {
                    Icon(Icons.Filled.PhotoLibrary, null)
                    Text(" " + tr("Choose a video"))
                }
                OutlinedButton(onClick = { model.loadSample() }, modifier = Modifier.fillMaxWidth().height(52.dp)) {
                    Icon(Icons.Filled.AutoAwesome, null)
                    Text(" " + tr("Try the sample clip"))
                }
            }
            VideoPhase.Loading -> Card { Waiting(tr("Opening the video…")) }
            is VideoPhase.Failed -> Card {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Warning, null, tint = Palette.orange)
                    Text(" " + phase.message, color = Palette.orange)
                }
                TextButton(onClick = model::reset) { Text(tr("Choose another video")) }
            }
            else -> Analysis(model, results)
        }
    }
    if (showRecorder) {
        SlowMotionRecorderDialog { file ->
            showRecorder = false
            file?.let { model.load(Uri.fromFile(it)) }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Analysis(model: VideoTrackingModel, results: BringIntoViewRequester) {
    val context = LocalContext.current
    val frame = model.firstFrame ?: return
    val image = model.image ?: return
    Card {
        FrameEditor(model, frame, image)
        Caption(if (model.target == null) tr("Tap the moving object to pick its colour.") else tr("Drag the blue handles to the ends of the scale object."))
    }
    Card(tr("Setup")) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(tr("Object colour"), Modifier.weight(1f))
            val t = model.target
            if (t != null) {
                Box(Modifier.size(44.dp, 28.dp).background(Color(t.first, t.second, t.third), RoundedCornerShape(6.dp)).border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(6.dp)))
            } else {
                Text(tr("Not set"), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        LabeledSlider(tr("Colour tolerance"), model.tolerance.fixed(0), model.tolerance.toFloat(), 20f..150f) { model.tolerance = it.toDouble() }
        var lengthText by remember(model.uri) { mutableStateOf(model.scaleLength.fixed(2)) }
        OutlinedTextField(
            lengthText,
            { lengthText = it; it.replace(',', '.').toDoubleOrNull()?.takeIf { v -> v > 0 }?.let { v -> model.scaleLength = v } },
            label = { Text(tr("Scale length")) }, suffix = { Text("m") }, singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth(),
        )
        model.info?.let { info ->
            Row(Modifier.fillMaxWidth()) {
                Text(tr("Video"), Modifier.weight(1f))
                Text("${info.frameRate.fixed(0)} fps · ${info.duration.fixed(2)} s")
            }
        }
        Stepper(
            tr("Played slowed down"), "×${model.slowdown.fixed(0)}",
            { model.slowdown = max(1.0, model.slowdown - 1) }, { model.slowdown = min(16.0, model.slowdown + 1) },
        )
        Caption(tr("Leave at ×1 for videos recorded here. Use it for a file that plays back slowed down (for example ×8 for 240 fps saved as 30 fps)."))
    }
    when (val phase = model.phase) {
        is VideoPhase.Tracking -> Card {
            Text(tr("Tracking…"))
            LinearProgressIndicator(progress = { phase.progress.toFloat() }, modifier = Modifier.fillMaxWidth())
            TextButton(onClick = model::cancelTracking) { Text(tr("Cancel")) }
        }
        else -> Button(
            onClick = model::startTracking, enabled = model.target != null && model.metresPerPixel != null,
            modifier = Modifier.fillMaxWidth().height(52.dp),
        ) { Text(tr("Track")) }
    }
    if (model.phase == VideoPhase.Done) {
        Column(Modifier.bringIntoViewRequester(results), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            if (model.track.size < 5) {
                Notice(tr("The object wasn't found in enough frames. Pick its colour again or raise the tolerance."))
            } else {
                Card(tr("Results")) {
                    model.fit?.let { fit ->
                        StatGrid(
                            2,
                            listOf(
                                Stat(tr("Vertical acceleration"), fit.ay.signed(2), "m/s²", Palette.green),
                                Stat(tr("Horizontal acceleration"), fit.ax.signed(2), "m/s²"),
                                Stat(tr("Initial vertical speed"), fit.vy0.signed(2), "m/s"),
                                Stat(tr("Horizontal speed"), fit.vx0.signed(2), "m/s"),
                            ),
                        )
                        Caption(trf("Points tracked: %s. Fit quality R² = %s.", "${model.track.size}", fit.r2y.fixed(4)))
                    }
                    model.exportFile?.let { file ->
                        OutlinedButton(onClick = { shareFile(context, file) }) {
                            Icon(Icons.Filled.Share, null)
                            Text(" CSV")
                        }
                    }
                }
                val times = model.track.map { it.time }.toDoubleArray()
                Card(tr("Height y(t)")) {
                    LiveChart(listOf(ChartSeries("y", Palette.green, times, model.track.map { it.y }.toDoubleArray())), yLabel = "m", height = 160.dp, showLegend = false)
                }
                val v = Kinematics.velocities(model.track)
                Card(tr("Vertical velocity vy(t)")) {
                    LiveChart(listOf(ChartSeries("vy", Palette.orange, v.map { it.time }.toDoubleArray(), v.map { it.vy }.toDoubleArray())), yLabel = "m/s", height = 160.dp, showLegend = false)
                }
                Card(tr("Horizontal position x(t)")) {
                    LiveChart(listOf(ChartSeries("x", Palette.blue, times, model.track.map { it.x }.toDoubleArray())), yLabel = "m", height = 140.dp, showLegend = false)
                }
            }
        }
    }
    OutlinedButton(onClick = model::reset, modifier = Modifier.fillMaxWidth()) { Text(tr("Choose another video")) }
}

/** The first frame with the tracked path, a tap to pick the colour and two draggable scale handles. */
@Composable
private fun FrameEditor(model: VideoTrackingModel, frame: VideoFrame, image: ImageBitmap) {
    var size by remember { mutableStateOf(IntSize.Zero) }
    val aspect = frame.width.toFloat() / frame.height
    // Frame pixels to view pixels: the image fills the box, which has the frame's aspect ratio.
    val scale = if (size.width > 0) size.width.toFloat() / frame.width else 1f
    fun toView(p: Offset) = Offset(p.x * scale, p.y * scale)
    fun toFrame(p: Offset) = Offset((p.x / scale).coerceIn(0f, frame.width.toFloat()), (p.y / scale).coerceIn(0f, frame.height.toFloat()))
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Box(
            Modifier.heightIn(max = 420.dp).aspectRatio(aspect).onSizeChanged { size = it }
                .pointerInput(frame) { detectTapGestures { model.pickTarget(it.x / scale, it.y / scale) } }
                .pointerInput(frame) {
                    var dragging = 0
                    detectDragGestures(
                        onDragStart = { start ->
                            val a = toView(model.handleA)
                            val b = toView(model.handleB)
                            val da = hypot(start.x - a.x, start.y - a.y)
                            val db = hypot(start.x - b.x, start.y - b.y)
                            val reach = 32.dp.toPx()
                            dragging = when {
                                da <= db && da < reach -> 1
                                db < reach -> 2
                                else -> 0
                            }
                        },
                        onDrag = { change, _ ->
                            when (dragging) {
                                1 -> model.handleA = toFrame(change.position)
                                2 -> model.handleB = toFrame(change.position)
                            }
                            if (dragging != 0) change.consume()
                        },
                    )
                },
        ) {
            Image(image, null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
            Canvas(Modifier.fillMaxSize()) {
                model.pixelTrack.forEachIndexed { i, q -> if (i % 3 == 0) drawCircle(Palette.yellow, 2.dp.toPx(), toView(q)) }
                val a = toView(model.handleA)
                val b = toView(model.handleB)
                drawLine(Palette.blue, a, b, 2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx())))
                for (h in listOf(a, b)) {
                    drawCircle(Palette.blue.copy(alpha = 0.3f), 15.dp.toPx(), h)
                    drawCircle(Palette.blue, 15.dp.toPx(), h, style = Stroke(2.dp.toPx()))
                    drawCircle(Palette.blue, 2.dp.toPx(), h)
                }
            }
        }
    }
}

/** Full-screen camera for slow-motion recording, or a pointer to the Camera app where that isn't offered. */
@Composable
private fun SlowMotionRecorderDialog(done: (File?) -> Unit) {
    val context = LocalContext.current
    val mode = remember { HighSpeedRecorder.findMode(context) }
    Dialog(onDismissRequest = { done(null) }, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            if (mode == null) {
                Column(Modifier.align(Alignment.Center).padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Text(
                        tr("This phone doesn't offer slow-motion recording to other apps. Record in the Camera app's Slow motion mode, then come back and choose the video."),
                        color = Color.White,
                    )
                    Button(onClick = {
                        runCatching { context.startActivity(Intent(MediaStore.INTENT_ACTION_VIDEO_CAMERA)) }
                        done(null)
                    }) { Text(tr("Open the Camera app")) }
                    OutlinedButton(onClick = { done(null) }) { Text(tr("Cancel"), color = Color.White) }
                }
            } else {
                RequirePermissions(listOf(Manifest.permission.CAMERA), tr("Camera access is off. Allow it to measure with the camera.")) {
                    HighSpeedCamera(mode, done)
                }
            }
        }
    }
}

@Composable
private fun HighSpeedCamera(mode: HighSpeedRecorder.Mode, done: (File?) -> Unit) {
    val context = LocalContext.current
    val recorder = remember { HighSpeedRecorder(context, mode) }
    var ready by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var recording by remember { mutableStateOf(false) }
    DisposableEffect(Unit) { onDispose { recorder.close() } }
    Box(Modifier.fillMaxSize()) {
        // The sensor's landscape picture shown upright.
        val portraitAspect = if (mode.sensorOrientation % 180 == 0) mode.size.width.toFloat() / mode.size.height else mode.size.height.toFloat() / mode.size.width
        AndroidView(
            factory = { ctx ->
                TextureView(ctx).apply {
                    surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                        override fun onSurfaceTextureAvailable(texture: SurfaceTexture, w: Int, h: Int) {
                            recorder.open(texture) { ok -> post { ready = ok; failed = !ok } }
                        }

                        override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, w: Int, h: Int) {}
                        override fun onSurfaceTextureDestroyed(texture: SurfaceTexture) = true
                        override fun onSurfaceTextureUpdated(texture: SurfaceTexture) {}
                    }
                }
            },
            modifier = Modifier.align(Alignment.Center).fillMaxWidth().aspectRatio(portraitAspect),
        )
        Row(Modifier.fillMaxWidth().padding(16.dp).padding(top = 24.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(onClick = { done(null) }) { Text(tr("Cancel"), color = Color.White) }
            Box(Modifier.weight(1f))
            Text(
                "${mode.fps} fps · ${mode.size.width}×${mode.size.height}", color = Color.White, fontWeight = FontWeight.Bold,
                style = MaterialTheme.typography.labelMedium,
                modifier = Modifier.background(Color.Black.copy(alpha = 0.5f), CircleShape).padding(horizontal = 10.dp, vertical = 4.dp),
            )
        }
        if (failed) Text(tr("The camera couldn't be started."), color = Color.White, modifier = Modifier.align(Alignment.Center))
        Box(
            Modifier.align(Alignment.BottomCenter).padding(bottom = 40.dp).size(76.dp).border(4.dp, Color.White, CircleShape)
                .pointerInput(ready) {
                    detectTapGestures {
                        if (!ready) return@detectTapGestures
                        if (recording) {
                            recording = false
                            done(recorder.stopRecording())
                        } else {
                            recording = recorder.startRecording()
                        }
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            Box(Modifier.size(if (recording) 30.dp else 62.dp).background(Palette.red, RoundedCornerShape(if (recording) 6.dp else 31.dp)))
        }
    }
}

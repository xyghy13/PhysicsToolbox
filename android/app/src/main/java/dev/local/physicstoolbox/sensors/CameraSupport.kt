package dev.local.physicstoolbox.sensors

import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.TotalCaptureResult
import androidx.annotation.OptIn
import androidx.camera.camera2.interop.Camera2Interop
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.local.physicstoolbox.AppEnvironment
import dev.local.physicstoolbox.core.physics.Photometry
import dev.local.physicstoolbox.core.physics.RGBColor
import kotlinx.coroutines.delay
import java.util.concurrent.Executors
import kotlin.math.sin

/** One analysed camera frame. */
data class CameraReading(
    val iso: Double,
    /** Seconds. */
    val exposureDuration: Double,
    val aperture: Double,
    /** Mean colour of a patch in the middle of the frame. */
    val centerColor: RGBColor,
    /** Mean linear luminance of the whole frame, 0…1. */
    val meanLuminance: Double,
) {
    val cameraEV100 get() = Photometry.ev100(aperture, exposureDuration, iso)
    val sceneEV100 get() = Photometry.sceneEV100(cameraEV100, meanLuminance)
}

/** Latest exposure settings from Camera2 capture results (written on the camera thread). */
private class ExposureState {
    @Volatile var iso = 100.0
    @Volatile var exposure = 1 / 60.0
    @Volatile var aperture = 1.6
}

/**
 * Live camera picture plus about 10 readings a second (centre colour, frame luminance and the
 * exposure the camera chose). CameraX with Camera2 interop for the exposure values; with
 * [daylightWhiteBalance] the auto white balance is replaced by the daylight preset, so colours
 * of lights and surfaces are measured rather than corrected. Demo mode: a slowly changing gradient.
 */
@OptIn(ExperimentalCamera2Interop::class)
@Composable
fun CameraFeed(
    modifier: Modifier = Modifier,
    front: Boolean = false,
    daylightWhiteBalance: Boolean = false,
    onReading: (CameraReading) -> Unit,
) {
    val latest by rememberUpdatedState(onReading)
    if (AppEnvironment.isSimulated) {
        SimulatedCameraView(modifier)
        LaunchedEffect(Unit) {
            val start = System.nanoTime()
            while (true) {
                val t = (System.nanoTime() - start) / 1e9
                val ev = 8.2 + 0.8 * sin(t / 3)
                val aperture = 1.6
                val hue = (t * 12) % 360
                latest(CameraReading(100.0, Photometry.exposureDuration(ev, aperture), aperture, RGBColor.fromHsv(hue, 0.55, 0.85), 0.18))
                delay(100)
            }
        }
        return
    }
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    // TextureView mode: a SurfaceView would ignore Compose's clipping and spill past the box.
    val previewView = remember {
        PreviewView(context).apply {
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
            scaleType = PreviewView.ScaleType.FILL_CENTER
        }
    }
    val exposure = remember { ExposureState() }
    val executor = remember { Executors.newSingleThreadExecutor() }
    DisposableEffect(front, daylightWhiteBalance) {
        val providerFuture = ProcessCameraProvider.getInstance(context)
        var provider: ProcessCameraProvider? = null
        val callback = object : CameraCaptureSession.CaptureCallback() {
            override fun onCaptureCompleted(session: CameraCaptureSession, request: CaptureRequest, result: TotalCaptureResult) {
                result.get(CaptureResult.SENSOR_SENSITIVITY)?.let { exposure.iso = it.toDouble() }
                result.get(CaptureResult.SENSOR_EXPOSURE_TIME)?.let { exposure.exposure = it / 1e9 }
                result.get(CaptureResult.LENS_APERTURE)?.let { exposure.aperture = it.toDouble() }
            }
        }
        providerFuture.addListener({
            val p = providerFuture.get()
            provider = p
            val previewBuilder = Preview.Builder()
            Camera2Interop.Extender(previewBuilder).apply {
                setSessionCaptureCallback(callback)
                if (daylightWhiteBalance) setCaptureRequestOption(CaptureRequest.CONTROL_AWB_MODE, CaptureRequest.CONTROL_AWB_MODE_DAYLIGHT)
            }
            val preview = previewBuilder.build().also { it.surfaceProvider = previewView.surfaceProvider }
            val analysisBuilder = ImageAnalysis.Builder()
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
            if (daylightWhiteBalance) Camera2Interop.Extender(analysisBuilder).setCaptureRequestOption(CaptureRequest.CONTROL_AWB_MODE, CaptureRequest.CONTROL_AWB_MODE_DAYLIGHT)
            val analysis = analysisBuilder.build()
            var last = 0L
            analysis.setAnalyzer(executor) { image ->
                val now = System.nanoTime()
                if (now - last >= 100_000_000L) {
                    last = now
                    val reading = analyse(image, exposure)
                    ContextCompat.getMainExecutor(context).execute { latest(reading) }
                }
                image.close()
            }
            val selector = if (front) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
            runCatching {
                p.unbindAll()
                p.bindToLifecycle(lifecycleOwner, selector, preview, analysis)
            }
        }, ContextCompat.getMainExecutor(context))
        onDispose { provider?.unbindAll() }
    }
    DisposableEffect(Unit) { onDispose { executor.shutdown() } }
    AndroidView({ previewView }, modifier)
}

private fun analyse(image: ImageProxy, exposure: ExposureState): CameraReading {
    val plane = image.planes[0]
    val buffer = plane.buffer
    val rowStride = plane.rowStride
    val pixelStride = plane.pixelStride
    val w = image.width
    val h = image.height
    fun byte(i: Int) = buffer.get(i).toInt() and 0xFF
    // Centre patch: 4% of the shorter side.
    val half = maxOf(4, minOf(w, h) / 50)
    var r = 0L
    var g = 0L
    var b = 0L
    var n = 0
    for (y in h / 2 - half until h / 2 + half) {
        for (x in w / 2 - half until w / 2 + half) {
            val p = y * rowStride + x * pixelStride
            r += byte(p); g += byte(p + 1); b += byte(p + 2); n++
        }
    }
    // Whole-frame mean luminance on a sparse grid.
    var luminance = 0.0
    var count = 0
    for (y in 0 until h step 16) {
        for (x in 0 until w step 16) {
            val p = y * rowStride + x * pixelStride
            luminance += RGBColor.fromBytes(byte(p), byte(p + 1), byte(p + 2)).luminance
            count++
        }
    }
    return CameraReading(
        exposure.iso, exposure.exposure, exposure.aperture,
        RGBColor(r.toDouble() / n / 255, g.toDouble() / n / 255, b.toDouble() / n / 255),
        if (count > 0) luminance / count else 0.0,
    )
}

/** Stand-in for the camera picture in demo mode. */
@Composable
fun SimulatedCameraView(modifier: Modifier = Modifier) {
    var t by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) {
        val start = System.nanoTime()
        while (true) {
            withFrameNanos { }
            t = ((System.nanoTime() - start) / 1e9).toFloat()
            delay(100)
        }
    }
    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val h1 = (t / 30f) % 1f
            val h2 = (t / 30f + 0.3f) % 1f
            drawRect(Brush.linearGradient(listOf(Color.hsv(h1 * 360, 0.5f, 0.8f), Color.hsv(h2 * 360, 0.4f, 0.5f))))
        }
        Icon(Icons.Filled.PhotoCamera, null, tint = Color.White.copy(alpha = 0.4f), modifier = Modifier.size(40.dp))
    }
}

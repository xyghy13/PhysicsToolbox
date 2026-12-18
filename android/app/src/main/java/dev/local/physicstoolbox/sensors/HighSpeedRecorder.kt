package dev.local.physicstoolbox.sensors

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraConstrainedHighSpeedCaptureSession
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.params.OutputConfiguration
import android.hardware.camera2.params.SessionConfiguration
import android.media.MediaCodec
import android.media.MediaRecorder
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import android.util.Range
import android.util.Size
import android.view.Surface
import dev.local.physicstoolbox.AppEnvironment
import java.io.File
import java.util.concurrent.Executor

/**
 * Slow-motion recording through a Camera2 constrained high-speed session (the back camera's
 * highest frame rate up to 1080p). Phones that don't offer high-speed capture to other apps
 * return null from [findMode]; the lab then suggests the Camera app's own slow-motion mode.
 */
class HighSpeedRecorder(private val context: Context, val mode: Mode) {
    data class Mode(val cameraId: String, val size: Size, val fps: Int, val sensorOrientation: Int)

    companion object {
        fun findMode(context: Context): Mode? = runCatching {
            val manager = context.getSystemService(CameraManager::class.java)
            var best: Mode? = null
            for (id in manager.cameraIdList) {
                val c = manager.getCameraCharacteristics(id)
                if (c.get(CameraCharacteristics.LENS_FACING) != CameraMetadata.LENS_FACING_BACK) continue
                val caps = c.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES) ?: continue
                if (CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_CONSTRAINED_HIGH_SPEED_VIDEO !in caps) continue
                val map = c.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP) ?: continue
                val orientation = c.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 90
                for (size in map.highSpeedVideoSizes) {
                    if (size.width > 1920 || size.height > 1080) continue
                    for (range in map.getHighSpeedVideoFpsRangesFor(size)) {
                        if (range.lower != range.upper) continue
                        val candidate = Mode(id, size, range.upper, orientation)
                        val b = best
                        if (b == null || candidate.fps > b.fps || (candidate.fps == b.fps && size.width * size.height > b.size.width * b.size.height)) {
                            best = candidate
                        }
                    }
                }
            }
            best
        }.getOrNull()
    }

    private val thread = HandlerThread("camera.highspeed").apply { start() }
    private val handler = Handler(thread.looper)
    private val executor = Executor { handler.post(it) }
    private val file = File(context.cacheDir, "slowmo-${System.currentTimeMillis()}.mp4")
    private val recorderSurface: Surface = MediaCodec.createPersistentInputSurface()
    private var recorder: MediaRecorder? = null
    private var camera: CameraDevice? = null
    private var session: CameraConstrainedHighSpeedCaptureSession? = null
    private var previewSurface: Surface? = null
    var isRecording = false
        private set

    private fun newRecorder() = (if (android.os.Build.VERSION.SDK_INT >= 31) MediaRecorder(context) else @Suppress("DEPRECATION") MediaRecorder()).apply {
        setVideoSource(MediaRecorder.VideoSource.SURFACE)
        setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
        setOutputFile(file.absolutePath)
        setVideoEncodingBitRate(minOf(80_000_000, 12_000_000 * mode.fps / 30))
        setVideoFrameRate(mode.fps)
        setVideoSize(mode.size.width, mode.size.height)
        setVideoEncoder(MediaRecorder.VideoEncoder.H264)
        setInputSurface(recorderSurface)
        setOrientationHint(mode.sensorOrientation)
    }

    /** Opens the camera and shows the preview in [texture]; calls [onReady] with success. */
    @SuppressLint("MissingPermission")
    fun open(texture: SurfaceTexture, onReady: (Boolean) -> Unit) {
        // Sizes the persistent surface for the recording.
        runCatching { newRecorder().apply { prepare(); release() } }.onFailure {
            Log.w(AppEnvironment.LOG_TAG, "high-speed recorder", it)
            onReady(false)
            return
        }
        texture.setDefaultBufferSize(mode.size.width, mode.size.height)
        val preview = Surface(texture).also { previewSurface = it }
        val manager = context.getSystemService(CameraManager::class.java)
        runCatching {
            manager.openCamera(mode.cameraId, executor, object : CameraDevice.StateCallback() {
                override fun onOpened(device: CameraDevice) {
                    camera = device
                    val outputs = listOf(OutputConfiguration(preview), OutputConfiguration(recorderSurface))
                    val config = SessionConfiguration(SessionConfiguration.SESSION_HIGH_SPEED, outputs, executor, object : CameraCaptureSession.StateCallback() {
                        override fun onConfigured(s: CameraCaptureSession) {
                            session = s as CameraConstrainedHighSpeedCaptureSession
                            repeat(record = false)
                            onReady(true)
                        }

                        override fun onConfigureFailed(s: CameraCaptureSession) = onReady(false)
                    })
                    runCatching { device.createCaptureSession(config) }.onFailure { onReady(false) }
                }

                override fun onDisconnected(device: CameraDevice) = device.close()
                override fun onError(device: CameraDevice, error: Int) {
                    device.close()
                    onReady(false)
                }
            })
        }.onFailure { onReady(false) }
    }

    private fun repeat(record: Boolean) {
        val s = session ?: return
        val builder = s.device.createCaptureRequest(CameraDevice.TEMPLATE_RECORD).apply {
            previewSurface?.let(::addTarget)
            if (record) addTarget(recorderSurface)
            set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, Range(mode.fps, mode.fps))
        }
        s.setRepeatingBurst(s.createHighSpeedRequestList(builder.build()), null, handler)
    }

    fun startRecording(): Boolean = runCatching {
        repeat(record = true)
        recorder = newRecorder().apply { prepare(); start() }
        isRecording = true
    }.isSuccess

    /** Stops recording and returns the file, or null if nothing usable was written. */
    fun stopRecording(): File? {
        isRecording = false
        val ok = runCatching { recorder?.stop() }.isSuccess
        recorder?.release()
        recorder = null
        runCatching { repeat(record = false) }
        return if (ok && file.length() > 0) file else null
    }

    fun close() {
        if (isRecording) stopRecording()
        runCatching { session?.close() }
        camera?.close()
        recorderSurface.release()
        previewSurface?.release()
        thread.quitSafely()
    }
}

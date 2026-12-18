package dev.local.physicstoolbox.sensors

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.media.Image
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.net.Uri
import java.io.File
import kotlin.coroutines.coroutineContext
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.ensureActive

/** A decoded, rotated and downscaled video frame (RGBA, top row first). */
class VideoFrame(val time: Double, val width: Int, val height: Int, val pixels: ByteArray) {
    val bytesPerRow get() = width * 4

    /** Mean colour around a pixel. */
    fun color(x: Int, y: Int, radius: Int = 2): Triple<Int, Int, Int> {
        var r = 0
        var g = 0
        var b = 0
        var n = 0
        for (yy in max(0, y - radius)..min(height - 1, y + radius)) {
            for (xx in max(0, x - radius)..min(width - 1, x + radius)) {
                val p = yy * bytesPerRow + xx * 4
                r += pixels[p].toInt() and 0xFF
                g += pixels[p + 1].toInt() and 0xFF
                b += pixels[p + 2].toInt() and 0xFF
                n++
            }
        }
        return if (n == 0) Triple(0, 0, 0) else Triple(r / n, g / n, b / n)
    }

    fun toBitmap(): Bitmap {
        val argb = IntArray(width * height) { i ->
            val p = i * 4
            Color.argb(255, pixels[p].toInt() and 0xFF, pixels[p + 1].toInt() and 0xFF, pixels[p + 2].toInt() and 0xFF)
        }
        return Bitmap.createBitmap(argb, width, height, Bitmap.Config.ARGB_8888)
    }
}

data class VideoInfo(
    val duration: Double,
    /** Frames per second of the file's own timestamps. */
    val frameRate: Double,
    val width: Int,
    val height: Int,
    /** Rate the camera captured at, when the file says (slow-motion files that play back slowed). */
    val captureFrameRate: Double?,
)

/**
 * Reads a movie frame by frame with MediaCodec: YUV output converted to RGBA, turned upright
 * by the track's rotation and scaled so the longer side is at most `maxDimension`.
 */
object VideoFrameReader {
    fun info(context: Context, uri: Uri): VideoInfo {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, uri)
            val rotation = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            val w = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            val h = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            val capture = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_CAPTURE_FRAMERATE)?.toDoubleOrNull()
            // Frame rate from the sample timestamps: exact for variable-rate phone recordings too.
            val extractor = MediaExtractor()
            try {
                extractor.setDataSource(context, uri, null)
                val track = videoTrack(extractor) ?: throw IllegalArgumentException("no video track")
                extractor.selectTrack(track)
                var count = 0
                var first = -1L
                var last = 0L
                while (true) {
                    val t = extractor.sampleTime
                    if (t < 0) break
                    if (first < 0) first = t
                    last = max(last, t)
                    count++
                    if (!extractor.advance()) break
                }
                val span = (last - first) / 1e6
                val rate = if (count > 1 && span > 0) (count - 1) / span else 30.0
                val duration = (retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toDoubleOrNull() ?: (span * 1000)) / 1000
                val swap = rotation % 180 != 0
                return VideoInfo(duration, rate, if (swap) h else w, if (swap) w else h, capture?.takeIf { it > 0 })
            } finally {
                extractor.release()
            }
        } finally {
            retriever.release()
        }
    }

    private fun videoTrack(extractor: MediaExtractor): Int? =
        (0 until extractor.trackCount).firstOrNull { extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true }

    suspend fun firstFrame(context: Context, uri: Uri, maxDimension: Int): VideoFrame? {
        var first: VideoFrame? = null
        read(context, uri, maxDimension) { first = it; false }
        return first
    }

    /** Calls [handler] for each frame in order; return false from it to stop early. */
    suspend fun read(context: Context, uri: Uri, maxDimension: Int, handler: (VideoFrame) -> Boolean) {
        val rotation = MediaMetadataRetriever().let { r ->
            try {
                r.setDataSource(context, uri)
                r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            } finally {
                r.release()
            }
        }
        val extractor = MediaExtractor()
        extractor.setDataSource(context, uri, null)
        val track = videoTrack(extractor) ?: run { extractor.release(); throw IllegalArgumentException("no video track") }
        extractor.selectTrack(track)
        val format = extractor.getTrackFormat(track)
        format.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
        val codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
        try {
            codec.configure(format, null, null, 0)
            codec.start()
            val info = MediaCodec.BufferInfo()
            var inputDone = false
            while (true) {
                coroutineContext.ensureActive()
                if (!inputDone) {
                    val index = codec.dequeueInputBuffer(5_000)
                    if (index >= 0) {
                        val buffer = codec.getInputBuffer(index)!!
                        val size = extractor.readSampleData(buffer, 0)
                        if (size < 0) {
                            codec.queueInputBuffer(index, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            codec.queueInputBuffer(index, 0, size, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }
                val out = codec.dequeueOutputBuffer(info, 5_000)
                if (out >= 0) {
                    val end = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                    var keepGoing = true
                    if (info.size > 0) {
                        codec.getOutputImage(out)?.use { image ->
                            keepGoing = handler(convert(image, info.presentationTimeUs / 1e6, rotation, maxDimension))
                        }
                    }
                    codec.releaseOutputBuffer(out, false)
                    if (end || !keepGoing) return
                }
            }
        } finally {
            runCatching { codec.stop() }
            codec.release()
            extractor.release()
        }
    }

    /** YUV 4:2:0 (BT.601, video range) to upright, downscaled RGBA by nearest-neighbour sampling. */
    private fun convert(image: Image, time: Double, rotation: Int, maxDimension: Int): VideoFrame {
        val crop = image.cropRect
        val cw = crop.width()
        val ch = crop.height()
        val r = ((rotation % 360) + 360) % 360
        val uprightW = if (r % 180 == 0) cw else ch
        val uprightH = if (r % 180 == 0) ch else cw
        val scale = min(1.0, maxDimension.toDouble() / max(uprightW, uprightH))
        val ow = max(1, (uprightW * scale).roundToInt())
        val oh = max(1, (uprightH * scale).roundToInt())
        val (yPlane, uPlane, vPlane) = image.planes
        val yBuf = yPlane.buffer
        val uBuf = uPlane.buffer
        val vBuf = vPlane.buffer
        val yRow = yPlane.rowStride
        val yPix = yPlane.pixelStride
        val uRow = uPlane.rowStride
        val uPix = uPlane.pixelStride
        val vRow = vPlane.rowStride
        val vPix = vPlane.pixelStride
        val out = ByteArray(ow * oh * 4)
        for (oy in 0 until oh) {
            val ry = min(uprightH - 1, ((oy + 0.5) / scale).toInt())
            for (ox in 0 until ow) {
                val rx = min(uprightW - 1, ((ox + 0.5) / scale).toInt())
                val sx: Int
                val sy: Int
                when (r) {
                    90 -> { sx = ry; sy = ch - 1 - rx }
                    180 -> { sx = cw - 1 - rx; sy = ch - 1 - ry }
                    270 -> { sx = cw - 1 - ry; sy = rx }
                    else -> { sx = rx; sy = ry }
                }
                val px = sx + crop.left
                val py = sy + crop.top
                val y = (yBuf.get(py * yRow + px * yPix).toInt() and 0xFF) - 16
                val u = (uBuf.get((py / 2) * uRow + (px / 2) * uPix).toInt() and 0xFF) - 128
                val v = (vBuf.get((py / 2) * vRow + (px / 2) * vPix).toInt() and 0xFF) - 128
                val c = 1.164 * y
                val p = (oy * ow + ox) * 4
                out[p] = clamp(c + 1.596 * v)
                out[p + 1] = clamp(c - 0.813 * v - 0.391 * u)
                out[p + 2] = clamp(c + 2.018 * u)
                out[p + 3] = -1
            }
        }
        return VideoFrame(time, ow, oh, out)
    }

    private fun clamp(v: Double): Byte = v.roundToInt().coerceIn(0, 255).toByte()
}

/**
 * Writes a short 240 fps clip of a ball thrown sideways and falling, with a 0.50 m scale bar,
 * so the tracking lab can be tried without filming (and on the emulator).
 */
object SyntheticVideo {
    const val WIDTH = 368
    const val HEIGHT = 640
    const val METRES_PER_PIXEL = 0.0025
    private const val FPS = 240
    private const val FRAMES = 150 // 0.625 s
    /** Scale bar end points in pixels (0.50 m long). */
    val scaleBar = Pair(80.0 to 600.0, 280.0 to 600.0)

    /** Ball position in pixels at time t: launched at 0.9 m/s sideways, 0.6 m/s up, g = 9.81 m/s². */
    fun ballPosition(t: Double): Pair<Double, Double> =
        (60 + 0.9 * t / METRES_PER_PIXEL) to (120 - (0.6 * t - 0.5 * 9.81 * t * t) / METRES_PER_PIXEL)

    fun make(context: Context): File {
        val file = File(context.cacheDir, "sample-throw-240fps-v1.mp4")
        if (file.exists() && file.length() > 0) return file
        val partial = File(context.cacheDir, "sample-throw-partial.mp4").apply { delete() }
        val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, WIDTH, HEIGHT).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
            setInteger(MediaFormat.KEY_BIT_RATE, 8_000_000)
            // Only a rate-control hint: the timestamps below make the file 240 fps.
            setInteger(MediaFormat.KEY_FRAME_RATE, 30)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        }
        val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        val muxer = MediaMuxer(partial.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        var muxerTrack = -1
        val bitmap = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888)
        val argb = IntArray(WIDTH * HEIGHT)
        try {
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            codec.start()
            val info = MediaCodec.BufferInfo()
            var frame = 0
            var inputDone = false
            while (true) {
                if (!inputDone) {
                    val index = codec.dequeueInputBuffer(5_000)
                    if (index >= 0) {
                        val pts = frame * 1_000_000L / FPS
                        if (frame >= FRAMES) {
                            codec.queueInputBuffer(index, 0, 0, pts, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            draw(bitmap, frame.toDouble() / FPS)
                            bitmap.getPixels(argb, 0, WIDTH, 0, 0, WIDTH, HEIGHT)
                            val image = codec.getInputImage(index) ?: error("encoder has no image input")
                            writeYuv(argb, image)
                            codec.queueInputBuffer(index, 0, WIDTH * HEIGHT * 3 / 2, pts, 0)
                            frame++
                        }
                    }
                }
                val out = codec.dequeueOutputBuffer(info, 5_000)
                when {
                    out == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        muxerTrack = muxer.addTrack(codec.outputFormat)
                        muxer.start()
                    }
                    out >= 0 -> {
                        val buffer = codec.getOutputBuffer(out)!!
                        if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0 && info.size > 0 && muxerTrack >= 0) {
                            buffer.position(info.offset)
                            buffer.limit(info.offset + info.size)
                            muxer.writeSampleData(muxerTrack, buffer, info)
                        }
                        codec.releaseOutputBuffer(out, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                    }
                }
            }
            muxer.stop()
        } finally {
            runCatching { codec.stop() }
            codec.release()
            runCatching { muxer.release() }
            bitmap.recycle()
        }
        if (!partial.renameTo(file)) error("couldn't save the sample clip")
        return file
    }

    private fun draw(bitmap: Bitmap, t: Double) {
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.rgb(209, 214, 219))
        val paint = Paint()
        // Wall grid.
        paint.color = Color.rgb(179, 179, 179)
        paint.strokeWidth = 1f
        for (gx in 0..WIDTH step 40) canvas.drawLine(gx.toFloat(), 0f, gx.toFloat(), HEIGHT.toFloat(), paint)
        for (gy in 0..HEIGHT step 40) canvas.drawLine(0f, gy.toFloat(), WIDTH.toFloat(), gy.toFloat(), paint)
        // Scale bar: 0.50 m, black and white in 0.1 m segments.
        val (ax, ay) = scaleBar.first
        for (k in 0 until 5) {
            paint.color = if (k % 2 == 0) Color.BLACK else Color.WHITE
            val x0 = (ax + k * 40).toFloat()
            canvas.drawRect(x0, (ay - 4).toFloat(), x0 + 40, (ay + 4).toFloat(), paint)
        }
        // Ball.
        val (bx, by) = ballPosition(t)
        paint.isAntiAlias = true
        paint.color = Color.rgb(230, 26, 38)
        canvas.drawCircle(bx.toFloat(), by.toFloat(), 9f, paint)
    }

    /** ARGB to YUV 4:2:0 (BT.601, video range) in whatever plane layout the encoder asked for. */
    private fun writeYuv(argb: IntArray, image: Image) {
        val (yPlane, uPlane, vPlane) = image.planes
        val yBuf = yPlane.buffer
        val uBuf = uPlane.buffer
        val vBuf = vPlane.buffer
        for (y in 0 until HEIGHT) {
            for (x in 0 until WIDTH) {
                val c = argb[y * WIDTH + x]
                val r = (c shr 16) and 0xFF
                val g = (c shr 8) and 0xFF
                val b = c and 0xFF
                yBuf.put(y * yPlane.rowStride + x * yPlane.pixelStride, (16 + 0.257 * r + 0.504 * g + 0.098 * b).roundToInt().coerceIn(0, 255).toByte())
                if (y % 2 == 0 && x % 2 == 0) {
                    uBuf.put((y / 2) * uPlane.rowStride + (x / 2) * uPlane.pixelStride, (128 - 0.148 * r - 0.291 * g + 0.439 * b).roundToInt().coerceIn(0, 255).toByte())
                    vBuf.put((y / 2) * vPlane.rowStride + (x / 2) * vPlane.pixelStride, (128 + 0.439 * r - 0.368 * g - 0.071 * b).roundToInt().coerceIn(0, 255).toByte())
                }
            }
        }
    }
}

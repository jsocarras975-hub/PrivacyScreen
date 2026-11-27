package com.privacyscreen.app

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.ImageFormat
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.media.Image
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import java.nio.ByteBuffer

/**
 * Periodically samples the FRONT camera (low-res) and runs on-device ML Kit face detection.
 * If 2+ faces are seen, [onMultipleFaces] fires. No image is ever stored or transmitted;
 * frames live only in memory long enough to count faces.
 */
class FaceWatcher(private val ctx: Context, private val onMultipleFaces: () -> Unit) {

    private var thread: HandlerThread? = null
    private var handler: Handler? = null
    private var camera: CameraDevice? = null
    private var session: CameraCaptureSession? = null
    private var reader: ImageReader? = null
    private var lastProcessMs = 0L
    @Volatile private var stopped = false

    private var detectorInstance: com.google.mlkit.vision.face.FaceDetector? = null
    @Volatile private var detectorFailed = false

    /** ML Kit init can fail on some devices (missing GMS pieces, model issues).
     *  That must only disable face watching, never crash anything. */
    private fun detector(): com.google.mlkit.vision.face.FaceDetector? {
        if (detectorFailed) return null
        detectorInstance?.let { return it }
        return try {
            val opts = FaceDetectorOptions.Builder()
                .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
                .setClassificationMode(FaceDetectorOptions.CLASSIFICATION_MODE_NONE)
                .build()
            FaceDetection.getClient(opts).also { detectorInstance = it }
        } catch (t: Throwable) {
            detectorFailed = true
            CrashLog.save(ctx, t)
            null
        }
    }

    fun start() {
        try {
            if (ctx.checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) return
            stopped = false
            thread = HandlerThread("face-watcher").also { it.start() }
            handler = Handler(thread!!.looper)
            handler?.post { openCamera() }
        } catch (t: Throwable) {
            CrashLog.save(ctx, t)
            try { stop() } catch (_: Throwable) {}
        }
    }

    fun stop() {
        stopped = true
        try { session?.close() } catch (_: Exception) {}
        try { camera?.close() } catch (_: Exception) {}
        try { reader?.close() } catch (_: Exception) {}
        session = null; camera = null; reader = null
        try { thread?.quitSafely() } catch (_: Exception) {}
        thread = null; handler = null
    }

    @SuppressLint("MissingPermission")
    private fun openCamera() {
        try {
            val cm = ctx.getSystemService(Context.CAMERA_SERVICE) as CameraManager
            var frontId: String? = null
            var sensorOrientation = 0
            for (id in cm.cameraIdList) {
                val chars = cm.getCameraCharacteristics(id)
                val facing = chars.get(CameraCharacteristics.LENS_FACING)
                if (facing == CameraCharacteristics.LENS_FACING_FRONT) {
                    frontId = id
                    sensorOrientation = chars.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 0
                    break
                }
            }
            val camId = frontId ?: return
            val width = 640; val height = 480
            val rdr = ImageReader.newInstance(width, height, ImageFormat.YUV_420_888, 2)
            reader = rdr
            rdr.setOnImageAvailableListener({ r ->
                val image = try { r.acquireLatestImage() } catch (_: Exception) { null }
                if (image != null) {
                    val now = System.currentTimeMillis()
                    if (now - lastProcessMs > 1500 && !stopped) {
                        lastProcessMs = now
                        processImage(image, sensorOrientation)
                    } else {
                        image.close()
                    }
                }
            }, handler)

            cm.openCamera(camId, object : CameraDevice.StateCallback() {
                override fun onOpened(device: CameraDevice) {
                    camera = device
                    try {
                        device.createCaptureSession(
                            listOf(rdr.surface),
                            object : CameraCaptureSession.StateCallback() {
                                override fun onConfigured(s: CameraCaptureSession) {
                                    session = s
                                    try {
                                        val req = device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                                            addTarget(rdr.surface)
                                            set(CaptureRequest.CONTROL_MODE, CaptureRequest.CONTROL_MODE_AUTO)
                                        }
                                        s.setRepeatingRequest(req.build(), null, handler)
                                    } catch (e: Exception) { Log.d("FaceWatcher", "repeating failed: $e") }
                                }
                                override fun onConfigureFailed(s: CameraCaptureSession) { s.close() }
                            },
                            handler
                        )
                    } catch (e: Exception) { Log.d("FaceWatcher", "session failed: $e") }
                }
                override fun onDisconnected(device: CameraDevice) { device.close(); camera = null }
                override fun onError(device: CameraDevice, error: Int) { device.close(); camera = null }
            }, handler)
        } catch (e: Exception) {
            Log.d("FaceWatcher", "open failed: $e")
        }
    }

    private fun processImage(image: Image, rotation: Int) {
        try {
            val nv21 = yuv420ToNv21(image)
            val w = image.width; val h = image.height
            image.close()
            if (nv21 == null || stopped) return
            val det = detector() ?: return
            val input = InputImage.fromByteArray(nv21, w, h, rotation, InputImage.IMAGE_FORMAT_NV21)
            det.process(input)
                .addOnSuccessListener { faces ->
                    if (!stopped && faces.size >= 2) onMultipleFaces()
                }
                .addOnFailureListener { /* ignore frame */ }
        } catch (_: Exception) {
            try { image.close() } catch (_: Exception) {}
        }
    }

    private fun yuv420ToNv21(image: Image): ByteArray? {
        return try {
            val w = image.width; val h = image.height
            val out = ByteArray(w * h * 3 / 2)
            val yPlane = image.planes[0]; val uPlane = image.planes[1]; val vPlane = image.planes[2]
            var pos = 0
            val yBuffer: ByteBuffer = yPlane.buffer
            val yRowStride = yPlane.rowStride
            for (row in 0 until h) {
                yBuffer.position(row * yRowStride)
                yBuffer.get(out, pos, w)
                pos += w
            }
            val uvHeight = h / 2
            val uBuffer: ByteBuffer = uPlane.buffer; val vBuffer: ByteBuffer = vPlane.buffer
            val uRowStride = uPlane.rowStride; val vRowStride = vPlane.rowStride
            val uPixelStride = uPlane.pixelStride; val vPixelStride = vPlane.pixelStride
            for (row in 0 until uvHeight) {
                for (col in 0 until w / 2) {
                    val uIdx = row * uRowStride + col * uPixelStride
                    val vIdx = row * vRowStride + col * vPixelStride
                    out[pos++] = vBuffer.get(vIdx)
                    out[pos++] = uBuffer.get(uIdx)
                }
            }
            out
        } catch (_: Exception) { null }
    }
}

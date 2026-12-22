package panorama.app

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageFormat
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.params.OutputConfiguration
import android.hardware.camera2.params.SessionConfiguration
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import android.util.Size
import android.view.Surface
import android.view.TextureView
import java.io.ByteArrayOutputStream
import java.util.concurrent.Executor
import kotlin.math.max

/**
 * The phone's back camera, shown in `view` (FS-22): opened by [open], while a conversation's
 * screen is in front, and closed by [close] when it is not (FS-28). [take] takes a photo, and
 * gives its JPEG as the sensor wrote it, with the sensor's orientation: [upright] turns it the
 * right way up.
 *
 * Android's Camera2, with no library: a preview at most [PREVIEW_MAX] on its longer side, and
 * photos of [PHOTO_PIXELS] pixels at most, so that turning one fits in the app's memory. The
 * camera writes no orientation into the photo (`JPEG_ORIENTATION` 0) and is given no location.
 */
class BackCamera(private val context: Context, private val view: TextureView, private val problem: (String) -> Unit) {
    private var thread: HandlerThread? = null
    private var handler: Handler? = null
    private var device: CameraDevice? = null
    private var session: CameraCaptureSession? = null
    private var reader: ImageReader? = null
    private var preview: Size? = null
    private var wanted = false

    /** Whether the camera is being opened, or is open: it is opened once until [close]. */
    private var started = false

    /** The sensor's orientation, in degrees clockwise: what a photo is turned by, with the phone's own. */
    var sensor = 90
        private set

    /** Whether the camera's permission is granted. */
    fun allowed() = context.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

    /** Opens the camera, now or once the view can show it. */
    fun open() {
        if (wanted || !allowed()) return
        wanted = true
        thread = HandlerThread("panorama-camera").also { it.start() }
        handler = Handler(thread!!.looper)
        if (view.isAvailable) start() else view.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
                if (wanted) start()
            }

            override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) = fit()
            override fun onSurfaceTextureDestroyed(surface: SurfaceTexture) = true
            override fun onSurfaceTextureUpdated(surface: SurfaceTexture) {}
        }
    }

    /** Closes the camera: it is in use no longer. */
    fun close() {
        wanted = false
        started = false
        runCatching { session?.close() }
        runCatching { device?.close() }
        runCatching { reader?.close() }
        session = null
        device = null
        reader = null
        thread?.quitSafely()
        thread = null
        handler = null
    }

    @SuppressLint("MissingPermission")
    private fun start() {
        if (started) return
        started = true
        val manager = context.getSystemService(CameraManager::class.java)
        val id = runCatching {
            manager.cameraIdList.firstOrNull { manager.getCameraCharacteristics(it).get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK }
        }.getOrNull() ?: return problem("The phone has no back camera panorama can use.")
        val traits = manager.getCameraCharacteristics(id)
        sensor = traits.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 90
        val map = traits.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP) ?: return problem("The camera gives no picture.")
        val photo = photoSize(map.getOutputSizes(ImageFormat.JPEG).orEmpty().map { it.width to it.height }, PHOTO_PIXELS)
            ?.let { Size(it.first, it.second) } ?: return problem("The camera takes no JPEG.")
        val shown = previewSize(map.getOutputSizes(SurfaceTexture::class.java).orEmpty().map { it.width to it.height }, photo.width to photo.height, PREVIEW_MAX)
            ?.let { Size(it.first, it.second) } ?: return problem("The camera gives no preview.")
        preview = shown
        fit()
        val onCamera = handler ?: return
        try {
            manager.openCamera(id, object : CameraDevice.StateCallback() {
                override fun onOpened(camera: CameraDevice) {
                    if (!wanted) return camera.close()
                    device = camera
                    configure(camera, photo, shown)
                }

                override fun onDisconnected(camera: CameraDevice) {
                    camera.close()
                    if (device == camera) device = null
                }

                override fun onError(camera: CameraDevice, error: Int) {
                    camera.close()
                    if (device == camera) device = null
                    Panorama.onMain { problem("The camera could not be opened (error $error): another app may be using it.") }
                }
            }, onCamera)
        } catch (e: Exception) {
            problem("The camera could not be opened: ${e.message ?: e::class.simpleName}")
        }
    }

    private fun configure(camera: CameraDevice, photo: Size, shown: Size) {
        val texture = view.surfaceTexture ?: return
        texture.setDefaultBufferSize(shown.width, shown.height)
        val surface = Surface(texture)
        val photos = ImageReader.newInstance(photo.width, photo.height, ImageFormat.JPEG, 2)
        reader = photos
        val onCamera = handler ?: return
        val executor = Executor { onCamera.post(it) }
        val outputs = listOf(OutputConfiguration(surface), OutputConfiguration(photos.surface))
        camera.createCaptureSession(
            SessionConfiguration(SessionConfiguration.SESSION_REGULAR, outputs, executor, object : CameraCaptureSession.StateCallback() {
                override fun onConfigured(configured: CameraCaptureSession) {
                    if (!wanted) return configured.close()
                    session = configured
                    runCatching {
                        val request = camera.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                            addTarget(surface)
                            set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
                        }
                        configured.setRepeatingRequest(request.build(), null, onCamera)
                    }
                }

                override fun onConfigureFailed(failed: CameraCaptureSession) {
                    Panorama.onMain { problem("The camera could not show its picture.") }
                }
            }),
        )
    }

    /** Takes a photo: `then` is given its JPEG as the sensor wrote it, on the main thread, or null when none was taken. */
    fun take(then: (ByteArray?) -> Unit) {
        val camera = device
        val configured = session
        val photos = reader
        val onCamera = handler
        if (camera == null || configured == null || photos == null || onCamera == null) return then(null)
        photos.setOnImageAvailableListener({ r ->
            val image = runCatching { r.acquireLatestImage() }.getOrNull()
            val bytes = image?.use { got ->
                val buffer = got.planes[0].buffer
                ByteArray(buffer.remaining()).also { buffer.get(it) }
            }
            r.setOnImageAvailableListener(null, null)
            Panorama.onMain { then(bytes) }
        }, onCamera)
        try {
            val request = camera.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE).apply {
                addTarget(photos.surface)
                set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
                set(CaptureRequest.JPEG_ORIENTATION, 0)
                set(CaptureRequest.JPEG_QUALITY, 95.toByte())
            }
            configured.capture(request.build(), null, onCamera)
        } catch (e: Exception) {
            photos.setOnImageAvailableListener(null, null)
            then(null)
        }
    }

    /**
     * Scales the preview so that it fills the view with its proportions kept, cut at its edges.
     * The screen is held upright (the conversation's screen does not turn), and Android turns
     * the camera's picture upright itself: the picture is then the preview's size turned.
     */
    private fun fit() {
        val size = preview ?: return
        Panorama.onMain {
            val w = view.width.toFloat()
            val h = view.height.toFloat()
            if (w <= 0 || h <= 0) return@onMain
            val (cw, ch) = if (sensor % 180 == 0) size.width.toFloat() to size.height.toFloat() else size.height.toFloat() to size.width.toFloat()
            val scale = max(w / cw, h / ch)
            view.setTransform(Matrix().apply { setScale(cw * scale / w, ch * scale / h, w / 2, h / 2) })
        }
    }

    companion object {
        const val PREVIEW_MAX = 1920
        const val PHOTO_PIXELS = 8_400_000L

        /**
         * `jpeg`, as the sensor wrote it, turned `turn` degrees clockwise ([uprightTurn]) and
         * written again as a JPEG: the right way up in its pixels, with no metadata at all, so
         * no orientation and no location (FS-22). Null when it cannot be read.
         */
        fun upright(jpeg: ByteArray, turn: Int): ByteArray? {
            val decoded = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size) ?: return null
            val turned = if (turn % 360 == 0) decoded else Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, Matrix().apply { postRotate(turn.toFloat()) }, true)
            try {
                val out = ByteArrayOutputStream(jpeg.size)
                if (!turned.compress(Bitmap.CompressFormat.JPEG, 92, out)) return null
                return out.toByteArray()
            } finally {
                if (turned !== decoded) turned.recycle()
                decoded.recycle()
            }
        }
    }
}

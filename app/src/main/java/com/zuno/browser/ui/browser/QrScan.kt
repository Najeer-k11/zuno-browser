package com.zuno.browser.ui.browser

import com.zuno.browser.ui.AppIcons

import android.content.Context
import android.graphics.ImageFormat
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.media.ImageReader
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.view.Surface
import android.view.TextureView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.zuno.browser.ui.BigActionButton
import com.zuno.browser.ui.SheetShape
import androidx.core.content.ContextCompat
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.HybridBinarizer
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * QR/barcode scanner sheet: Camera2 preview in a TextureView, frames decoded with ZXing
 * on a background thread. [onResult] fires once with the decoded text.
 */
@Composable
fun QrScanSheet(onDismiss: () -> Unit, onResult: (String) -> Unit) {
    val cs = MaterialTheme.colorScheme
    val context = LocalContext.current
    var hasCamera by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, android.Manifest.permission.CAMERA) ==
                android.content.pm.PackageManager.PERMISSION_GRANTED,
        )
    }
    var handled by remember { mutableStateOf(false) }
    var denied by remember { mutableStateOf(false) }
    val activity = androidx.activity.compose.LocalActivity.current
    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        hasCamera = granted
        denied = !granted
    }
    LaunchedEffect(Unit) {
        if (!hasCamera) permLauncher.launch(android.Manifest.permission.CAMERA)
    }
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME && !hasCamera) {
                hasCamera = ContextCompat.checkSelfPermission(context, android.Manifest.permission.CAMERA) ==
                    android.content.pm.PackageManager.PERMISSION_GRANTED
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val thread = remember { HandlerThread("zuno-qr").apply { start() } }
    val handler = remember(thread) { Handler(thread.looper) }
    var controller by remember { mutableStateOf<QrCameraController?>(null) }
    DisposableEffect(Unit) {
        onDispose {
            controller?.close()
            thread.quitSafely()
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        shape = SheetShape,
    ) {
        SheetBody {
            Text(
                "Scan a QR code",
                style = MaterialTheme.typography.titleLargeEmphasized,
                color = cs.onSurface,
                modifier = Modifier.padding(start = 8.dp),
            )
            Text(
                "Point the camera at a code. Links open, anything else searches.",
                style = MaterialTheme.typography.bodyMedium,
                color = cs.onSurfaceVariant,
                modifier = Modifier.padding(start = 8.dp),
            )
            if (hasCamera) {
                Box(
                    Modifier.fillMaxWidth().height(400.dp).clip(RoundedCornerShape(28.dp)).background(cs.surfaceContainerHigh),
                ) {
                    AndroidView(
                        factory = { ctx ->
                            TextureView(ctx).also { tv ->
                                tv.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                                    override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
                                        val c = QrCameraController(ctx, tv, handler) { text ->
                                            if (!handled) {
                                                handled = true
                                                onResult(text)
                                            }
                                        }
                                        controller = c
                                        c.start()
                                    }

                                    override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) = Unit
                                    override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
                                        controller?.close()
                                        controller = null
                                        return true
                                    }

                                    override fun onSurfaceTextureUpdated(surface: SurfaceTexture) = Unit
                                }
                            }
                        },
                        modifier = Modifier.fillMaxWidth().height(400.dp),
                    )
                    // Viewfinder: where to put the code.
                    Box(
                        Modifier.align(Alignment.Center).size(232.dp)
                            .border(3.dp, cs.primaryContainer, RoundedCornerShape(36.dp)),
                    )
                }
            } else {
                // Once Android stops showing the dialog (denied twice / "don't ask again"),
                // the only way back is the app's system settings page.
                val blocked = denied && activity != null &&
                    !activity.shouldShowRequestPermissionRationale(android.Manifest.permission.CAMERA)
                EmptyState(
                    AppIcons.QrCodeScanner,
                    "Camera access needed",
                    if (blocked) "Allow the camera for Zuno in Android Settings to scan codes."
                    else "Zuno only uses the camera here, to read the code.",
                ) {
                    BigActionButton(
                        if (blocked) "Open settings" else "Allow camera",
                        {
                            if (blocked) {
                                context.startActivity(
                                    android.content.Intent(
                                        android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                        android.net.Uri.fromParts("package", context.packageName, null),
                                    ),
                                )
                            } else permLauncher.launch(android.Manifest.permission.CAMERA)
                        },
                        Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }
}

/** Camera2 plumbing: preview to a TextureView, decode YUV frames from an ImageReader. */
private class QrCameraController(
    private val context: Context,
    private val textureView: TextureView,
    private val handler: Handler,
    private val onText: (String) -> Unit,
) {
    private var device: CameraDevice? = null
    private var session: CameraCaptureSession? = null
    private var reader: ImageReader? = null
    @Volatile private var closed = false
    @Volatile private var lastDecodeMs = 0L

    private val readerThread = Executors.newSingleThreadExecutor()
    private val formats = MultiFormatReader().apply {
        setHints(
            mapOf(
                DecodeHintType.POSSIBLE_FORMATS to listOf(
                    BarcodeFormat.QR_CODE,
                    BarcodeFormat.AZTEC,
                    BarcodeFormat.CODE_128,
                    BarcodeFormat.EAN_13,
                    BarcodeFormat.EAN_8,
                    BarcodeFormat.UPC_A,
                ),
                DecodeHintType.TRY_HARDER to true,
            ),
        )
    }

    /** TextureView stretches the buffer to fill the view; scale it back to a centre crop. */
    private fun centerCrop(bufferW: Int, bufferH: Int) {
        val w = textureView.width.toFloat()
        val h = textureView.height.toFloat()
        if (w <= 0f || h <= 0f) return
        val portrait = context.resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_PORTRAIT
        val cw = (if (portrait) bufferH else bufferW).toFloat()
        val ch = (if (portrait) bufferW else bufferH).toFloat()
        val scale = maxOf(w / cw, h / ch)
        textureView.setTransform(
            android.graphics.Matrix().apply { setScale(cw * scale / w, ch * scale / h, w / 2f, h / 2f) },
        )
    }

    fun start() {
        if (ContextCompat.checkSelfPermission(context, android.Manifest.permission.CAMERA) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED
        ) return
        val manager = context.getSystemService(CameraManager::class.java) ?: return
        val cameraId = findBackCamera(manager) ?: return
        val imageReader = ImageReader.newInstance(1280, 720, ImageFormat.YUV_420_888, 2)
        reader = imageReader
        imageReader.setOnImageAvailableListener({ reader ->
            if (closed) return@setOnImageAvailableListener
            val now = System.currentTimeMillis()
            if (now - lastDecodeMs < 200) {
                reader.acquireLatestImage()?.close()
                return@setOnImageAvailableListener
            }
            lastDecodeMs = now
            val image = reader.acquireLatestImage() ?: return@setOnImageAvailableListener
            try {
                val plane = image.planes[0]
                val buffer = plane.buffer
                val width = image.width
                val height = image.height
                val rowStride = plane.rowStride
                val pixelStride = plane.pixelStride
                val data = ByteArray(width * height)
                if (pixelStride == 1 && rowStride == width) {
                    buffer.get(data)
                } else {
                    var pos = 0
                    for (row in 0 until height) {
                        buffer.position(row * rowStride)
                        val rowBytes = ByteArray(width * pixelStride)
                        buffer.get(rowBytes)
                        for (col in 0 until width) {
                            data[pos++] = rowBytes[col * pixelStride]
                        }
                    }
                }
                val source = PlanarYUVLuminanceSource(data, width, height, 0, 0, width, height, false)
                val bitmap = BinaryBitmap(HybridBinarizer(source))
                val text = runCatching { formats.decode(bitmap) }.getOrNull()?.text
                if (!text.isNullOrBlank()) {
                    Handler(android.os.Looper.getMainLooper()).post { if (!closed) onText(text) }
                }
            } catch (e: Exception) {
                // Frame not decodable (yet) - keep scanning.
            } finally {
                image.close()
            }
        }, handler)

        runCatching {
            manager.openCamera(cameraId, object : CameraDevice.StateCallback() {
                override fun onOpened(camera: CameraDevice) {
                    if (closed) {
                        camera.close()
                        return
                    }
                    device = camera
                    val texture = textureView.surfaceTexture ?: return
                    texture.setDefaultBufferSize(1280, 720)
                    textureView.post { centerCrop(1280, 720) }
                    val previewSurface = Surface(texture)
                    val targets = listOf(previewSurface, imageReader.surface)
                    val captureSessionCallback = object : CameraCaptureSession.StateCallback() {
                        override fun onConfigured(captureSession: CameraCaptureSession) {
                            if (closed) return
                            session = captureSession
                            runCatching {
                                val request = camera.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                                    addTarget(previewSurface)
                                    addTarget(imageReader.surface)
                                    set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
                                }.build()
                                captureSession.setRepeatingRequest(request, null, handler)
                            }
                        }

                        override fun onConfigureFailed(captureSession: CameraCaptureSession) = Unit
                    }
                    if (Build.VERSION.SDK_INT >= 28) {
                        camera.createCaptureSession(targets, captureSessionCallback, handler)
                    } else {
                        @Suppress("DEPRECATION")
                        camera.createCaptureSession(targets, captureSessionCallback, handler)
                    }
                }

                override fun onDisconnected(camera: CameraDevice) {
                    camera.close()
                }

                override fun onError(camera: CameraDevice, error: Int) {
                    camera.close()
                }
            }, handler)
        }
    }

    private fun findBackCamera(manager: CameraManager): String? {
        for (id in manager.cameraIdList) {
            val facing = manager.getCameraCharacteristics(id).get(CameraCharacteristics.LENS_FACING)
            if (facing == CameraCharacteristics.LENS_FACING_BACK) return id
        }
        return manager.cameraIdList.firstOrNull()
    }

    fun close() {
        closed = true
        runCatching { session?.close() }
        runCatching { device?.close() }
        runCatching { reader?.close() }
        session = null
        device = null
        reader = null
        readerThread.shutdownNow()
        try {
            readerThread.awaitTermination(200, TimeUnit.MILLISECONDS)
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
        }
    }
}

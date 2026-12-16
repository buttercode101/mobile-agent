package expo.modules.deviceautomation

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.util.Base64
import android.util.DisplayMetrics
import android.view.WindowManager
import androidx.core.app.NotificationCompat
import java.io.ByteArrayOutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

class DeviceScreenCaptureService : Service() {
  private data class FrameCaptureRequest(
    val initialSensitiveSnapshot: SensitiveBoundsSnapshot,
  )
  private var projection: MediaProjection? = null
  private var virtualDisplay: VirtualDisplay? = null
  private var imageReader: ImageReader? = null
  private var imageThread: HandlerThread? = null
  private var imageHandler: Handler? = null
  private var frameWidth = 0
  private var frameHeight = 0

  override fun onBind(intent: Intent?): IBinder? = null

  override fun onCreate() {
    super.onCreate()
    instance = this
    createNotificationChannel()
  }

  override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
    when (intent?.action) {
      ACTION_START -> startCapture(intent)
      ACTION_STOP -> stopSelf()
    }
    return START_NOT_STICKY
  }

  private fun startCapture(intent: Intent) {
    if (active) {
      reportStartResult(true)
      return
    }
    val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, 0)
    val resultData = if (Build.VERSION.SDK_INT >= 33) {
      intent.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
    } else {
      @Suppress("DEPRECATION")
      intent.getParcelableExtra(EXTRA_RESULT_DATA)
    }
    if (resultCode != android.app.Activity.RESULT_OK || resultData == null) {
      reportStartResult(false)
      stopSelf()
      return
    }

    try {
      val notification = createNotification()
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        startForeground(
          NOTIFICATION_ID,
          notification,
          ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION,
        )
      } else {
        startForeground(NOTIFICATION_ID, notification)
      }

      val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
      val mediaProjection = manager.getMediaProjection(resultCode, resultData)
        ?: throw IllegalStateException("Android did not grant a media projection.")
      projection = mediaProjection
      mediaProjection.registerCallback(object : MediaProjection.Callback() {
        override fun onStop() {
          active = false
          stopSelf()
        }
      }, Handler(mainLooper))

      val metrics = DisplayMetrics()
      @Suppress("DEPRECATION")
      (getSystemService(Context.WINDOW_SERVICE) as WindowManager).defaultDisplay.getRealMetrics(metrics)
      frameWidth = metrics.widthPixels.coerceAtLeast(1)
      frameHeight = metrics.heightPixels.coerceAtLeast(1)

      imageThread = HandlerThread("MobileAgentScreenCapture").also { it.start() }
      imageHandler = Handler(imageThread!!.looper)
      imageReader = ImageReader.newInstance(frameWidth, frameHeight, PixelFormat.RGBA_8888, 2)
      imageReader?.setOnImageAvailableListener({ reader -> handleImage(reader) }, imageHandler)
      virtualDisplay = mediaProjection.createVirtualDisplay(
        "MobileAgentScreenCapture",
        frameWidth,
        frameHeight,
        metrics.densityDpi,
        DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
        imageReader?.surface,
        null,
        imageHandler,
      ) ?: throw IllegalStateException("Android did not create a screen capture display.")
      active = true
      reportStartResult(true)
    } catch (_: Exception) {
      active = false
      reportStartResult(false)
      stopSelf()
    }
  }

  private fun reportStartResult(success: Boolean) {
    val callback = onStartResult
    onStartResult = null
    callback?.invoke(success)
  }

  private fun handleImage(reader: ImageReader) {
    val image = try { reader.acquireLatestImage() } catch (_: Exception) { null } ?: return
    val request = frameRequest.get()
    if (!captureRequested.get() || request == null) {
      image.close()
      return
    }
    if (!captureRequested.compareAndSet(true, false)) {
      image.close()
      return
    }

    try {
      val actor = DeviceActorAccessibilityService.current() ?: return
      val sensitiveSnapshot = actor.sensitiveBoundsSnapshot() ?: return
      if (sensitiveSnapshot.treeVersion != request.initialSensitiveSnapshot.treeVersion) return
      val plane = image.planes.firstOrNull() ?: return
      val pixelStride = plane.pixelStride
      val rowStride = plane.rowStride
      if (pixelStride <= 0 || rowStride <= 0) return
      val rowPadding = rowStride - pixelStride * frameWidth
      val paddedWidth = frameWidth + (rowPadding / pixelStride)
      val bitmap = Bitmap.createBitmap(paddedWidth, frameHeight, Bitmap.Config.ARGB_8888)
      try {
        // Populate the source bitmap before creating a cropped copy.
        bitmap.copyPixelsFromBuffer(plane.buffer)
        val cropped = if (paddedWidth == frameWidth) bitmap else Bitmap.createBitmap(bitmap, 0, 0, frameWidth, frameHeight)
        try {
          if (
            actor.currentTreeVersion() != sensitiveSnapshot.treeVersion ||
            frameRequest.get() !== request
          ) return
          val redactedRegions = redactSensitiveRegions(cropped, sensitiveSnapshot.bounds)
          if (
            actor.currentTreeVersion() != sensitiveSnapshot.treeVersion ||
            frameRequest.get() !== request
          ) return
          val bytes = ByteArrayOutputStream().use { output ->
            cropped.compress(Bitmap.CompressFormat.JPEG, 78, output)
            output.toByteArray()
          }
          synchronized(captureLock) {
            if (
              frameRequest.get() !== request ||
              frameWaiter.get() == null ||
              actor.currentTreeVersion() != sensitiveSnapshot.treeVersion
            ) return
            frameResult.set(mapOf(
              "base64" to Base64.encodeToString(bytes, Base64.NO_WRAP),
              "width" to frameWidth,
              "height" to frameHeight,
              "mimeType" to "image/jpeg",
              "redactedRegions" to redactedRegions,
            ))
          }
        } finally {
          if (cropped !== bitmap) cropped.recycle()
        }
      } finally {
        bitmap.recycle()
      }
    } catch (_: Exception) {
      synchronized(captureLock) {
        if (frameRequest.get() === request) frameResult.set(null)
      }
    } finally {
      image.close()
      synchronized(captureLock) {
        if (frameRequest.get() === request) frameWaiter.get()?.countDown()
      }
    }
  }

  private fun redactSensitiveRegions(bitmap: Bitmap, bounds: List<Rect>): Int {
    if (bounds.isEmpty()) return 0
    val canvas = Canvas(bitmap)
    val paint = Paint().apply {
      color = Color.BLACK
      style = Paint.Style.FILL
      isAntiAlias = false
    }
    var redacted = 0
    for (rect in bounds) {
      // A small margin prevents antialiased glyph edges from surviving the mask.
      val left = (rect.left - 2).coerceIn(0, bitmap.width)
      val top = (rect.top - 2).coerceIn(0, bitmap.height)
      val right = (rect.right + 2).coerceIn(0, bitmap.width)
      val bottom = (rect.bottom + 2).coerceIn(0, bitmap.height)
      if (right > left && bottom > top) {
        canvas.drawRect(left.toFloat(), top.toFloat(), right.toFloat(), bottom.toFloat(), paint)
        redacted++
      }
    }
    return redacted
  }

  private fun createNotification(): Notification {
    val stopIntent = Intent(this, DeviceScreenCaptureService::class.java).apply { action = ACTION_STOP }
    val stopPending = PendingIntent.getService(
      this, 0, stopIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
    return NotificationCompat.Builder(this, CHANNEL_ID)
      .setSmallIcon(applicationInfo.icon)
      .setContentTitle("Mobile Agent can see your screen")
      .setContentText("Screen access is active. Tap Stop to end sharing.")
      .setCategory(NotificationCompat.CATEGORY_SERVICE)
      .setPriority(NotificationCompat.PRIORITY_LOW)
      .setOngoing(true)
      .addAction(android.R.drawable.ic_media_pause, "Stop sharing", stopPending)
      .build()
  }

  private fun createNotificationChannel() {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
    val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    manager.createNotificationChannel(
      NotificationChannel(CHANNEL_ID, "Screen sharing", NotificationManager.IMPORTANCE_LOW).apply {
        description = "Shows while Mobile Agent has user-authorised screen access"
        setSound(null, null)
        enableVibration(false)
      },
    )
  }

  fun captureFrame(timeoutMs: Long): Map<String, Any?>? {
    if (!active) return null
    val actor = DeviceActorAccessibilityService.current() ?: return null
    val sensitiveSnapshot = actor.sensitiveBoundsSnapshot() ?: return null
    val latch = CountDownLatch(1)
    synchronized(captureLock) {
      if (frameWaiter.get() != null) return null
      frameResult.set(null)
      frameWaiter.set(latch)
      frameRequest.set(FrameCaptureRequest(sensitiveSnapshot))
      captureRequested.set(true)
    }
    val completed = try {
      latch.await(timeoutMs.coerceIn(500, 10000), TimeUnit.MILLISECONDS)
    } catch (_: InterruptedException) {
      Thread.currentThread().interrupt()
      false
    }
    return synchronized(captureLock) {
      captureRequested.set(false)
      frameRequest.set(null)
      frameWaiter.set(null)
      if (completed) frameResult.getAndSet(null) else {
        frameResult.set(null)
        null
      }
    }
  }

  override fun onDestroy() {
    active = false
    captureRequested.set(false)
    frameRequest.set(null)
    frameWaiter.getAndSet(null)?.countDown()
    virtualDisplay?.release()
    virtualDisplay = null
    imageReader?.setOnImageAvailableListener(null, null)
    imageReader?.close()
    imageReader = null
    projection?.stop()
    projection = null
    imageThread?.quitSafely()
    imageThread = null
    imageHandler = null
    instance = null
    stopForeground(STOP_FOREGROUND_REMOVE)
    super.onDestroy()
  }

  companion object {
    const val ACTION_START = "expo.modules.deviceautomation.SCREEN_CAPTURE_START"
    const val ACTION_STOP = "expo.modules.deviceautomation.SCREEN_CAPTURE_STOP"
    const val EXTRA_RESULT_CODE = "resultCode"
    const val EXTRA_RESULT_DATA = "resultData"
    private const val CHANNEL_ID = "device-screen-sharing"
    private const val NOTIFICATION_ID = 31002
    private val captureLock = Any()
    private val captureRequested = AtomicBoolean(false)
    private val frameRequest = AtomicReference<FrameCaptureRequest?>(null)
    private val frameWaiter = AtomicReference<CountDownLatch?>(null)
    private val frameResult = AtomicReference<Map<String, Any?>?>(null)
    @Volatile var active = false
      private set
    @Volatile var onStartResult: ((Boolean) -> Unit)? = null
    @Volatile private var instance: DeviceScreenCaptureService? = null

    fun captureLatestFrame(timeoutMs: Long = 4000): Map<String, Any?>? =
      instance?.captureFrame(timeoutMs)
  }
}

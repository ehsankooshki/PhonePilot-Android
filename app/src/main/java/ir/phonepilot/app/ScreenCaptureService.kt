package ir.phonepilot.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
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
import android.view.WindowManager
import java.io.ByteArrayOutputStream

/** User-consented foreground capture. Frames are previewed locally and forwarded only during an explicit authenticated relay session. */
class ScreenCaptureService : Service() {
    private var projection: MediaProjection? = null
    private var reader: ImageReader? = null
    private var display: VirtualDisplay? = null
    private var worker: HandlerThread? = null
    private var handler: Handler? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) { stopCapture(); return START_NOT_STICKY }
        val code = intent?.getIntExtra(EXTRA_RESULT_CODE, 0) ?: 0
        val data = if (Build.VERSION.SDK_INT >= 33) intent?.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
                   else @Suppress("DEPRECATION") intent?.getParcelableExtra(EXTRA_RESULT_DATA)
        if (code == 0 || data == null) { stopSelf(); return START_NOT_STICKY }
        startForegroundNotification()
        try {
            val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            projection = manager.getMediaProjection(code, data)
            beginCapture()
        } catch (_: Exception) { stopCapture() }
        return START_NOT_STICKY
    }

    private fun startForegroundNotification() {
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "PhonePilot screen capture", NotificationManager.IMPORTANCE_LOW)
        )
        val stop = PendingIntent.getService(this, 77, Intent(this, ScreenCaptureService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val builder = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, CHANNEL) else {
            @Suppress("DEPRECATION") Notification.Builder(this)
        }
        val notification = builder.setContentTitle("PhonePilot در حال مشاهده صفحه است")
            .setContentText("برای پایان مشاهده، توقف را بزنید.")
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .addAction(Notification.Action.Builder(android.R.drawable.ic_menu_close_clear_cancel, "توقف", stop).build())
            .setOngoing(true).build()
        if (Build.VERSION.SDK_INT >= 29) startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        else startForeground(NOTIFICATION_ID, notification)
    }

    private fun beginCapture() {
        val metrics = android.util.DisplayMetrics()
        @Suppress("DEPRECATION")
        val window = getSystemService(WINDOW_SERVICE) as WindowManager
        @Suppress("DEPRECATION")
        window.defaultDisplay.getRealMetrics(metrics)
        val w = metrics.widthPixels.coerceAtLeast(1)
        val h = metrics.heightPixels.coerceAtLeast(1)
        worker = HandlerThread("PhonePilotCapture").also { it.start() }
        handler = Handler(worker!!.looper)
        reader = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 2)
        reader!!.setOnImageAvailableListener({ source ->
            val image = try { source.acquireLatestImage() } catch (_: Exception) { null } ?: return@setOnImageAvailableListener
            try {
                val plane = image.planes[0]
                val stride = plane.rowStride / plane.pixelStride
                val full = Bitmap.createBitmap(stride, h, Bitmap.Config.ARGB_8888)
                full.copyPixelsFromBuffer(plane.buffer)
                val cropped = Bitmap.createBitmap(full, 0, 0, w, h)
                val small = Bitmap.createScaledBitmap(cropped, (w / 2).coerceAtLeast(1), (h / 2).coerceAtLeast(1), true)
                val bytes = ByteArrayOutputStream().use { out -> small.compress(Bitmap.CompressFormat.JPEG, 55, out); out.toByteArray() }
                if (small !== cropped) small.recycle()
                if (cropped !== full) cropped.recycle()
                full.recycle()
                sendBroadcast(Intent(ACTION_FRAME).setPackage(packageName).putExtra(EXTRA_FRAME, bytes))
            } catch (_: Exception) { } finally { image.close() }
        }, handler)
        val media = projection ?: return
        media.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() { stopCapture() }
        }, handler)
        display = media.createVirtualDisplay("PhonePilotScreen", w, h, metrics.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, reader!!.surface, null, handler)
    }

    private fun stopCapture() {
        val oldDisplay = display; display = null
        try { oldDisplay?.release() } catch (_: Exception) { }
        val oldReader = reader; reader = null
        try { oldReader?.setOnImageAvailableListener(null, null); oldReader?.close() } catch (_: Exception) { }
        val oldProjection = projection; projection = null
        try { oldProjection?.stop() } catch (_: Exception) { }
        worker?.quitSafely(); worker = null; handler = null
        if (Build.VERSION.SDK_INT >= 24) stopForeground(STOP_FOREGROUND_REMOVE) else {
            @Suppress("DEPRECATION") stopForeground(true)
        }
        stopSelf()
    }

    override fun onDestroy() {
        if (projection != null || reader != null || display != null) stopCapture()
        super.onDestroy()
    }

    companion object {
        const val ACTION_FRAME = "ir.phonepilot.app.SCREEN_FRAME"
        const val EXTRA_FRAME = "frame_jpeg"
        const val ACTION_STOP = "ir.phonepilot.app.STOP_CAPTURE"
        const val EXTRA_RESULT_CODE = "result_code"
        const val EXTRA_RESULT_DATA = "result_data"
        private const val CHANNEL = "phonepilot_capture"
        private const val NOTIFICATION_ID = 721
    }
}
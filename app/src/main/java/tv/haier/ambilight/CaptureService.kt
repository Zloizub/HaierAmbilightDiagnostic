package tv.haier.ambilight

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.util.DisplayMetrics
import android.view.WindowManager
import java.nio.ByteBuffer
import kotlin.math.max
import kotlin.math.min

class CaptureService : Service() {
    companion object {
        const val ACTION_FRAME = "tv.haier.ambilight.FRAME"
        const val EXTRA_RESULT_CODE = "result_code"
        const val EXTRA_RESULT_DATA = "result_data"
        const val EXTRA_PIXELS = "pixels"
        const val EXTRA_RGB = "rgb"
        const val EXTRA_FPS = "fps"
        const val EXTRA_BLACK = "black"
        private const val CHANNEL = "haier_capture"
        private const val W = 160
        private const val H = 90
        private const val LEDS = 138
    }
    private var projection: MediaProjection? = null
    private var display: VirtualDisplay? = null
    private var reader: ImageReader? = null
    private var thread: HandlerThread? = null
    private var handler: Handler? = null
    private var lastTime = 0L
    private var frames = 0
    private var fpsStart = System.currentTimeMillis()
    private var currentFps = 0

    override fun onCreate() {
        super.onCreate()
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = NotificationChannel(CHANNEL, "Screen capture test", NotificationManager.IMPORTANCE_LOW)
            (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).createNotificationChannel(channel)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForeground(78, notification())
        val resultCode = intent?.getIntExtra(EXTRA_RESULT_CODE, 0) ?: 0
        val data = getData(intent) ?: run { stopSelf(); return START_NOT_STICKY }
        try {
            val mgr = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            projection = mgr.getMediaProjection(resultCode, data)
            projection?.registerCallback(object : MediaProjection.Callback() {
                override fun onStop() { stopSelf() }
            }, Handler(mainLooper))
            startReader()
        } catch (_: Exception) { stopSelf() }
        return START_NOT_STICKY
    }

    @Suppress("DEPRECATION")
    private fun getData(intent: Intent?): Intent? = if (intent == null) null else
        if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
        else intent.getParcelableExtra(EXTRA_RESULT_DATA)

    private fun startReader() {
        thread = HandlerThread("HaierCapture").also { it.start() }
        handler = Handler(thread!!.looper)
        val dm = DisplayMetrics()
        @Suppress("DEPRECATION")
        (getSystemService(Context.WINDOW_SERVICE) as WindowManager).defaultDisplay.getRealMetrics(dm)
        reader = ImageReader.newInstance(W, H, PixelFormat.RGBA_8888, 2)
        reader!!.setOnImageAvailableListener({ ir ->
            val img = ir.acquireLatestImage() ?: return@setOnImageAvailableListener
            img.use {
                val now = System.currentTimeMillis()
                if (now - lastTime < 100) return@use // 10 fps is enough for diagnosis
                val pixels = makePreview(it)
                val rgb = sampleZones(it)
                frames++
                if (now - fpsStart >= 1000) {
                    currentFps = frames
                    frames = 0
                    fpsStart = now
                }
                val black = isAlmostBlack(pixels)
                val broadcast = Intent(ACTION_FRAME).setPackage(packageName).apply {
                    putExtra(EXTRA_PIXELS, pixels)
                    putExtra(EXTRA_RGB, rgb)
                    putExtra(EXTRA_FPS, currentFps)
                    putExtra(EXTRA_BLACK, black)
                }
                sendBroadcast(broadcast)
                lastTime = now
            }
        }, handler)
        display = projection?.createVirtualDisplay(
            "HaierAmbilightDiagnostic", W, H, dm.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            reader!!.surface, null, handler
        )
    }

    private fun makePreview(image: Image): IntArray {
        val p = image.planes[0]
        val b = p.buffer
        val out = IntArray(W * H)
        for (y in 0 until H) for (x in 0 until W) {
            val o = y * p.rowStride + x * p.pixelStride
            if (o + 2 < b.limit()) {
                val r = b.get(o).toInt() and 255
                val g = b.get(o + 1).toInt() and 255
                val bl = b.get(o + 2).toInt() and 255
                out[y * W + x] = (0xff shl 24) or (r shl 16) or (g shl 8) or bl
            }
        }
        return out
    }

    private fun sampleZones(image: Image): ByteArray {
        val p = image.planes[0]
        val b = p.buffer
        val out = ByteArray(LEDS * 3)
        val bands = listOf(Zone(44, 0), Zone(25, 1), Zone(44, 2), Zone(25, 3))
        var k = 0
        for (zone in bands) for (i in 0 until zone.count) {
            val rgb = average(b, p.pixelStride, p.rowStride, zone.side, i, zone.count)
            out[k++] = rgb[0].toByte(); out[k++] = rgb[1].toByte(); out[k++] = rgb[2].toByte()
        }
        return out
    }

    private data class Zone(val count: Int, val side: Int)
    private fun average(b: ByteBuffer, ps: Int, rs: Int, side: Int, i: Int, count: Int): IntArray {
        val dx = W / 5; val dy = H / 5
        val horizontal = side == 0 || side == 2
        val start = i * (if (horizontal) W else H) / count
        val end = max(start + 1, (i + 1) * (if (horizontal) W else H) / count)
        val x0: Int; val x1: Int; val y0: Int; val y1: Int
        when (side) {
            0 -> { x0=start; x1=min(W,end); y0=0; y1=dy }
            1 -> { x0=W-dx; x1=W; y0=start; y1=min(H,end) }
            2 -> { x0=W-min(W,end); x1=W-start; y0=H-dy; y1=H }
            else -> { x0=0; x1=dx; y0=H-min(H,end); y1=H-start }
        }
        var r=0L; var g=0L; var bl=0L; var n=0L
        var y=y0
        while (y<y1) { var x=x0; while (x<x1) {
            val o=y*rs+x*ps
            if (o+2<b.limit()) { r+=b.get(o).toInt() and 255; g+=b.get(o+1).toInt() and 255; bl+=b.get(o+2).toInt() and 255; n++ }
            x+=2
        }; y+=2 }
        return if (n==0L) intArrayOf(0,0,0) else intArrayOf((r/n).toInt(),(g/n).toInt(),(bl/n).toInt())
    }

    private fun isAlmostBlack(pixels: IntArray): Boolean {
        var sum=0L
        for (c in pixels) sum += ((c shr 16 and 255) + (c shr 8 and 255) + (c and 255))
        return sum / (pixels.size * 3) < 3
    }

    private fun notification(): Notification {
        val builder = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, CHANNEL)
            else Notification.Builder(this)
        return builder.setContentTitle("Haier Ambilight test")
            .setContentText("Диагностический захват экрана активен")
            .setSmallIcon(android.R.drawable.ic_menu_view).setOngoing(true).build()
    }

    override fun onDestroy() {
        display?.release(); reader?.close(); projection?.stop(); thread?.quitSafely()
        super.onDestroy()
    }
    override fun onBind(intent: Intent?) = null
}

package tv.haier.ambilight
import android.view.View
import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.WindowManager
import android.widget.Button
import android.widget.GridLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.GradientDrawable

class MainActivity : Activity() {
    private lateinit var preview: ImageView
    private lateinit var status: TextView
    private lateinit var metrics: TextView
    private lateinit var zones: GridLayout
    private val zoneViews = ArrayList<View>()
    private val requestCapture = 4101

    private val frameReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action != CaptureService.ACTION_FRAME) return
            val pixels = intent.getIntArrayExtra(CaptureService.EXTRA_PIXELS) ?: return
            val rgb = intent.getByteArrayExtra(CaptureService.EXTRA_RGB) ?: return
            val fps = intent.getIntExtra(CaptureService.EXTRA_FPS, 0)
            val black = intent.getBooleanExtra(CaptureService.EXTRA_BLACK, false)

            val bitmap = Bitmap.createBitmap(pixels, 160, 90, Bitmap.Config.ARGB_8888)
            preview.setImageBitmap(bitmap)
            for (i in 0 until minOf(zoneViews.size, 138)) {
                val r = rgb[i * 3].toInt() and 255
                val g = rgb[i * 3 + 1].toInt() and 255
                val b = rgb[i * 3 + 2].toInt() and 255
                zoneViews[i].background = GradientDrawable().apply {
                    setColor(Color.rgb(r, g, b))
                    cornerRadius = 5f
                }
            }
            metrics.text = "Кадры: ${fps} FPS   •   Зон: 138"
            status.text = if (black) "Получен почти чёрный кадр — возможно, захват ограничен" else "Изображение успешно захватывается"
            status.setTextColor(if (black) Color.rgb(255, 170, 60) else Color.rgb(90, 210, 120))
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(22, 16, 22, 16)
        }
        root.addView(TextView(this).apply {
            text = "HAIER AMBILIGHT — ДИАГНОСТИКА"
            textSize = 21f
            gravity = Gravity.CENTER
        })
        preview = ImageView(this).apply {
            setBackgroundColor(Color.BLACK)
            scaleType = ImageView.ScaleType.FIT_CENTER
            adjustViewBounds = true
        }
        root.addView(preview, LinearLayout.LayoutParams(-1, 0, 1f))

        metrics = TextView(this).apply {
            text = "Ожидание кадров…"
            textSize = 14f
        }
        root.addView(metrics)
        status = TextView(this).apply {
            text = "Нажми «Начать тест»"
            textSize = 14f
            setPadding(0, 5, 0, 8)
        }
        root.addView(status)

        zones = GridLayout(this).apply {
            columnCount = 23
            rowCount = 6
        }
        repeat(138) {
            val cell = View(this).apply {
                background = GradientDrawable().apply {
                    setColor(Color.DKGRAY)
                    cornerRadius = 5f
                }
            }
            zoneViews.add(cell)
            val lp = GridLayout.LayoutParams().apply {
                width = 0
                height = 11
                columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
                setMargins(2, 2, 2, 2)
            }
            zones.addView(cell, lp)
        }
        root.addView(zones)

        root.addView(Button(this).apply {
            text = "Начать тест захвата"
            setOnClickListener {
                val manager = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                @Suppress("DEPRECATION")
                startActivityForResult(manager.createScreenCaptureIntent(), requestCapture)
            }
        })
        root.addView(Button(this).apply {
            text = "Остановить тест"
            setOnClickListener {
                stopService(Intent(this@MainActivity, CaptureService::class.java))
                status.text = "Тест остановлен"
            }
        })
        setContentView(root)
    }

    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == requestCapture && resultCode == RESULT_OK && data != null) {
            val service = Intent(this, CaptureService::class.java).apply {
                putExtra(CaptureService.EXTRA_RESULT_CODE, resultCode)
                putExtra(CaptureService.EXTRA_RESULT_DATA, data)
            }
            startForegroundService(service)
            status.text = "Запускаю захват…"
        } else if (requestCode == requestCapture) {
            status.text = "Разрешение не предоставлено"
        }
    }

    override fun onStart() {
        super.onStart()
        val filter = IntentFilter(CaptureService.ACTION_FRAME)
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(frameReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        else @Suppress("DEPRECATION") registerReceiver(frameReceiver, filter)
    }

    override fun onStop() {
        try { unregisterReceiver(frameReceiver) } catch (_: Exception) {}
        super.onStop()
    }
}

package ca.monsalon.tv

import android.graphics.Color
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.service.dreams.DreamService
import android.view.Gravity
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextClock
import java.util.concurrent.Executors

/** Économiseur d'écran système : photos paysage, écran atténué. */
class PhotoDreamService : DreamService() {

    private val h = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()
    private lateinit var img: ImageView
    private var photos: List<Uri> = emptyList()
    private var i = 0

    private val tick = object : Runnable {
        override fun run() {
            next()
            h.postDelayed(this, HomeActivity.SLEEP_PHOTO_MS)
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        isInteractive = false
        isFullscreen = true
        isScreenBright = false   // mode économie : écran atténué

        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        img = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        root.addView(img, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        val clock = TextClock(this).apply {
            format24Hour = "HH:mm"
            format12Hour = "HH:mm"
            textSize = 36f
            alpha = 0.7f
            setTextColor(Color.WHITE)
            setShadowLayer(8f, 0f, 0f, Color.BLACK)
        }
        root.addView(clock, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM or Gravity.END
        ).apply { setMargins(0, 0, 60, 40) })
        setContentView(root)
    }

    override fun onDreamingStarted() {
        super.onDreamingStarted()
        io.execute {
            val p = Photos.loadLandscape(this)
            h.post {
                photos = p
                h.post(tick)
            }
        }
    }

    override fun onDreamingStopped() {
        h.removeCallbacksAndMessages(null)
        super.onDreamingStopped()
    }

    private fun next() {
        if (photos.isEmpty()) return
        val u = photos[i % photos.size]
        i++
        io.execute {
            val b = Photos.decode(this, u) ?: return@execute
            h.post { img.setImageBitmap(b) }
        }
    }
}

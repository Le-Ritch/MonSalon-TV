package ca.monsalon.tv

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.TextUtils
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextClock
import android.widget.TextView
import java.util.concurrent.Executors

private const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
private const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

class HomeActivity : Activity() {

    companion object {
        const val NETFLIX = "com.netflix.ninja"
        const val YOUTUBE = "com.google.android.youtube.tv"
        const val SPOTIFY = "com.spotify.tv.android"

        const val IDLE_MS = 5 * 60 * 1000L        // passage en veille après 5 min sans toucher la télécommande
        const val HOME_PHOTO_MS = 60 * 1000L      // fond d'accueil : nouvelle photo chaque minute
        const val SLEEP_PHOTO_MS = 20 * 1000L     // veille : nouvelle photo toutes les 20 s
        const val REFRESH_MS = 30 * 60 * 1000L    // météo + actu : toutes les 30 min
        const val SLEEP_BRIGHTNESS = 0.1f         // luminosité en veille (0 à 1)
    }

    private val main = Handler(Looper.getMainLooper())
    private val io = Executors.newFixedThreadPool(2)

    private lateinit var bg: ImageView
    private lateinit var dim: View
    private lateinit var ui: View
    private lateinit var weatherView: TextView
    private lateinit var newsBox: LinearLayout
    private lateinit var hint: TextView
    private lateinit var sleepClock: TextClock
    private lateinit var firstTile: View

    private var photos: List<Uri> = emptyList()
    private var photoIdx = 0
    private var sleeping = false

    private val goSleep = Runnable { enterSleep() }
    private val photoTick = object : Runnable {
        override fun run() {
            showNextPhoto()
            main.postDelayed(this, if (sleeping) SLEEP_PHOTO_MS else HOME_PHOTO_MS)
        }
    }
    private val onlineTick = object : Runnable {
        override fun run() {
            loadOnline()
            main.postDelayed(this, REFRESH_MS)
        }
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Garde l'écran allumé : c'est notre propre veille (photos + luminosité basse) qui s'affiche.
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContentView(buildUi())
        askPhotoPermissionOrLoad()
    }

    override fun onResume() {
        super.onResume()
        if (sleeping) wake() else resetIdle()
        firstTile.requestFocus()
        main.removeCallbacks(onlineTick)
        main.post(onlineTick)
        main.removeCallbacks(photoTick)
        main.post(photoTick)
    }

    override fun onPause() {
        main.removeCallbacks(goSleep)
        main.removeCallbacks(onlineTick)
        main.removeCallbacks(photoTick)
        super.onPause()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (sleeping) wake()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        // On reste sur l'accueil.
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN) {
            if (sleeping) {
                wake()
                return true
            }
            resetIdle()
        }
        return super.dispatchKeyEvent(event)
    }

    /* ---------------- Interface ---------------- */

    private fun buildUi(): View {
        val root = FrameLayout(this).apply { setBackgroundColor(Color.parseColor("#11151C")) }

        bg = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        root.addView(bg, FrameLayout.LayoutParams(MATCH, MATCH))

        root.addView(View(this).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(0x99000000.toInt(), 0x11000000, 0xDD000000.toInt())
            )
        }, FrameLayout.LayoutParams(MATCH, MATCH))

        dim = View(this).apply { setBackgroundColor(Color.BLACK); alpha = 0f }
        root.addView(dim, FrameLayout.LayoutParams(MATCH, MATCH))

        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(56), dp(36), dp(56), dp(36))
        }
        ui = col

        // Haut : heure + date à gauche, météo à droite
        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val left = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        left.addView(clock("HH:mm", 64f))
        left.addView(clock("EEEE d MMMM", 20f))
        hint = label("", 14f).apply { visibility = View.GONE; alpha = 0.85f }
        left.addView(hint)
        top.addView(left, LinearLayout.LayoutParams(0, WRAP, 1f))
        weatherView = label("Météo…", 18f).apply { gravity = Gravity.END; setLineSpacing(dp(4).toFloat(), 1f) }
        top.addView(weatherView, LinearLayout.LayoutParams(WRAP, WRAP))
        col.addView(top)

        col.addView(View(this), LinearLayout.LayoutParams(MATCH, 0, 1f))

        // Actu photo du jour
        col.addView(label("Actu photo du jour", 16f, true).apply { alpha = 0.9f })
        newsBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(6), 0, dp(24))
        }
        col.addView(newsBox)

        // Applications
        val apps = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        firstTile = appTile(NETFLIX, "Netflix")
        apps.addView(firstTile)
        apps.addView(appTile(YOUTUBE, "YouTube"))
        apps.addView(appTile(SPOTIFY, "Spotify"))
        apps.addView(smallTile("Autres applis") { showAllApps() })
        apps.addView(smallTile("Réglages") { showSettingsMenu() })
        col.addView(apps)

        root.addView(col, FrameLayout.LayoutParams(MATCH, MATCH))

        sleepClock = clock("HH:mm", 36f).apply { visibility = View.GONE; alpha = 0.7f }
        root.addView(sleepClock, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.BOTTOM or Gravity.END).apply {
            setMargins(0, 0, dp(48), dp(32))
        })
        return root
    }

    private fun label(s: String, size: Float, bold: Boolean = false) = TextView(this).apply {
        text = s
        textSize = size
        setTextColor(Color.WHITE)
        setShadowLayer(6f, 0f, 1f, Color.BLACK)
        if (bold) typeface = Typeface.DEFAULT_BOLD
    }

    private fun clock(fmt: String, size: Float) = TextClock(this).apply {
        format24Hour = fmt
        format12Hour = fmt
        textSize = size
        setTextColor(Color.WHITE)
        setShadowLayer(6f, 0f, 1f, Color.BLACK)
        typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
    }

    private fun tileBg(focused: Boolean) = GradientDrawable().apply {
        cornerRadius = dp(14).toFloat()
        setColor(if (focused) 0x33FFFFFF else 0x33000000)
        if (focused) setStroke(dp(3), Color.WHITE)
    }

    private fun focusFx(v: View) {
        v.setOnFocusChangeListener { view, f ->
            view.background = tileBg(f)
            view.animate().scaleX(if (f) 1.08f else 1f).scaleY(if (f) 1.08f else 1f).setDuration(150).start()
        }
    }

    private fun appTile(pkg: String, name: String): View {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            isFocusable = true
            isClickable = true
            setPadding(dp(6), dp(6), dp(6), dp(6))
            background = tileBg(false)
        }
        val art = try {
            packageManager.getApplicationBanner(pkg) ?: packageManager.getApplicationIcon(pkg)
        } catch (e: PackageManager.NameNotFoundException) {
            null
        }
        if (art != null) {
            box.addView(ImageView(this).apply {
                setImageDrawable(art)
                scaleType = ImageView.ScaleType.FIT_CENTER
            }, LinearLayout.LayoutParams(dp(200), dp(112)))
        } else {
            box.addView(label(name, 22f, true).apply { gravity = Gravity.CENTER }, LinearLayout.LayoutParams(dp(200), dp(112)))
        }
        box.setOnClickListener { launch(pkg) }
        focusFx(box)
        box.layoutParams = LinearLayout.LayoutParams(WRAP, WRAP).apply { marginEnd = dp(24) }
        return box
    }

    private fun smallTile(name: String, action: () -> Unit): View {
        val t = label(name, 16f).apply {
            isFocusable = true
            isClickable = true
            gravity = Gravity.CENTER
            setPadding(dp(20), dp(14), dp(20), dp(14))
            background = tileBg(false)
            setOnClickListener { action() }
        }
        focusFx(t)
        t.layoutParams = LinearLayout.LayoutParams(WRAP, WRAP).apply { marginEnd = dp(16) }
        return t
    }

    /* ---------------- Applications ---------------- */

    private fun launch(pkg: String) {
        val i = packageManager.getLeanbackLaunchIntentForPackage(pkg) ?: packageManager.getLaunchIntentForPackage(pkg)
        if (i != null) safeStart(i)
        else safeStart(Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$pkg")))
    }

    private fun safeStart(i: Intent) {
        try { startActivity(i) } catch (e: Exception) { }
    }

    private fun showAllApps() {
        val q = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER)
        val apps = packageManager.queryIntentActivities(q, 0)
            .filter { it.activityInfo.packageName != packageName }
            .sortedBy { it.loadLabel(packageManager).toString().lowercase() }
        val names = apps.map { it.loadLabel(packageManager).toString() }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("Toutes les applis")
            .setItems(names) { _, which -> launch(apps[which].activityInfo.packageName) }
            .show()
    }

    private fun showSettingsMenu() {
        val items = arrayOf(
            "Paramètres de la télé",
            "Remplacer l'accueil Google TV (Accessibilité)",
            "Recharger photos, météo et actu"
        )
        AlertDialog.Builder(this)
            .setTitle("Réglages")
            .setItems(items) { _, which ->
                when (which) {
                    0 -> safeStart(Intent(Settings.ACTION_SETTINGS))
                    1 -> safeStart(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                    2 -> { askPhotoPermissionOrLoad(); loadOnline() }
                }
            }
            .show()
    }

    /* ---------------- Photos ---------------- */

    private val photoPerm: String
        get() = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_IMAGES
        else Manifest.permission.READ_EXTERNAL_STORAGE

    private fun askPhotoPermissionOrLoad() {
        if (checkSelfPermission(photoPerm) == PackageManager.PERMISSION_GRANTED) loadPhotos()
        else requestPermissions(arrayOf(photoPerm), 1)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) loadPhotos()
        else showHint("Autorise l'accès aux photos pour les voir en fond d'écran.")
    }

    private fun showHint(s: String) {
        hint.text = s
        hint.visibility = View.VISIBLE
    }

    private fun loadPhotos() {
        io.execute {
            val list = Photos.loadLandscape(this)
            main.post {
                photos = list
                photoIdx = 0
                if (list.isEmpty()) showHint("Aucune photo paysage trouvée : copie-les dans un dossier « MiddleFrame » sur une clé USB branchée à la télé.")
                else hint.visibility = View.GONE
                main.removeCallbacks(photoTick)
                main.post(photoTick)
            }
        }
    }

    private fun showNextPhoto() {
        if (photos.isEmpty()) return
        val uri = photos[photoIdx % photos.size]
        photoIdx++
        io.execute {
            val bmp = Photos.decode(this, uri) ?: return@execute
            main.post {
                bg.animate().alpha(0f).setDuration(600).withEndAction {
                    bg.setImageBitmap(bmp)
                    bg.animate().alpha(1f).setDuration(900).start()
                }.start()
            }
        }
    }

    /* ---------------- Météo + actu ---------------- */

    private fun loadOnline() {
        io.execute {
            val w: Weather? = try { WeatherApi.fetch() } catch (e: Exception) { null }
            val n: List<News> = try { NewsApi.today() } catch (e: Exception) { emptyList() }
            main.post {
                renderWeather(w)
                renderNews(n)
            }
        }
    }

    private fun renderWeather(w: Weather?) {
        if (w == null) {
            weatherView.text = "Météo indisponible"
            return
        }
        val sb = StringBuilder()
        sb.append("${w.city}   ${w.nowTemp}°   ${WeatherApi.label(w.nowCode)}\n")
        for (d in w.days) {
            sb.append("${d.label}   ${d.max}° / ${d.min}°   ${WeatherApi.label(d.code)}")
            if (d.rain >= 30) sb.append("   ☂ ${d.rain} %")
            sb.append("\n")
        }
        weatherView.text = sb.toString().trim()
    }

    private fun renderNews(list: List<News>) {
        newsBox.removeAllViews()
        if (list.isEmpty()) {
            newsBox.addView(label("Pas d'actu photo aujourd'hui.", 15f).apply { alpha = 0.7f })
            return
        }
        for (n in list) {
            newsBox.addView(label("•  ${n.title}  —  ${n.source}", 15f).apply {
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            })
        }
    }

    /* ---------------- Veille ---------------- */

    private fun resetIdle() {
        main.removeCallbacks(goSleep)
        main.postDelayed(goSleep, IDLE_MS)
    }

    private fun enterSleep() {
        if (sleeping) return
        sleeping = true
        ui.animate().alpha(0f).setDuration(800).start()
        dim.animate().alpha(0.25f).setDuration(800).start()
        sleepClock.visibility = View.VISIBLE
        setBrightness(SLEEP_BRIGHTNESS)
        main.removeCallbacks(photoTick)
        main.post(photoTick)
    }

    private fun wake() {
        sleeping = false
        ui.animate().alpha(1f).setDuration(300).start()
        dim.animate().alpha(0f).setDuration(300).start()
        sleepClock.visibility = View.GONE
        setBrightness(WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE)
        firstTile.requestFocus()
        resetIdle()
        main.removeCallbacks(photoTick)
        main.postDelayed(photoTick, HOME_PHOTO_MS)
    }

    private fun setBrightness(v: Float) {
        val lp = window.attributes
        lp.screenBrightness = v
        window.attributes = lp
    }
}

package ca.monsalon.tv

import android.content.ContentUris
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.provider.MediaStore
import android.util.Xml
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

/* ---------------- Photos (uniquement format paysage) ---------------- */

object Photos {
    /** Dossier prioritaire : si un dossier contenant "MiddleFrame" existe, on n'utilise que lui. */
    private const val PREFERRED_FOLDER = "middleframe"

    fun loadLandscape(ctx: Context): List<Uri> {
        val found = mutableListOf<Pair<Uri, String>>()
        val volumes = try {
            MediaStore.getExternalVolumeNames(ctx)
        } catch (e: Exception) {
            setOf(MediaStore.VOLUME_EXTERNAL)
        }
        val proj = arrayOf(
            MediaStore.Images.Media._ID,
            MediaStore.Images.Media.WIDTH,
            MediaStore.Images.Media.HEIGHT,
            MediaStore.Images.Media.ORIENTATION,
            MediaStore.Images.Media.RELATIVE_PATH
        )
        for (vol in volumes) {
            val collection = MediaStore.Images.Media.getContentUri(vol)
            try {
                ctx.contentResolver.query(collection, proj, null, null, null)?.use { c ->
                    val iId = c.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
                    val iW = c.getColumnIndexOrThrow(MediaStore.Images.Media.WIDTH)
                    val iH = c.getColumnIndexOrThrow(MediaStore.Images.Media.HEIGHT)
                    val iO = c.getColumnIndexOrThrow(MediaStore.Images.Media.ORIENTATION)
                    val iP = c.getColumnIndexOrThrow(MediaStore.Images.Media.RELATIVE_PATH)
                    while (c.moveToNext()) {
                        val uri = ContentUris.withAppendedId(collection, c.getLong(iId))
                        var w = c.getInt(iW)
                        var h = c.getInt(iH)
                        if (w <= 0 || h <= 0) {
                            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                            try {
                                ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, o) }
                            } catch (e: Exception) { }
                            w = o.outWidth
                            h = o.outHeight
                        }
                        val rot = c.getInt(iO)
                        if (rot == 90 || rot == 270) { val t = w; w = h; h = t }
                        if (w > 0 && h > 0 && w > h) {
                            found += uri to (c.getString(iP) ?: "")
                        }
                    }
                }
            } catch (e: Exception) { }
        }
        val preferred = found.filter {
            it.second.lowercase(Locale.ROOT).replace(" ", "").replace("-", "").contains(PREFERRED_FOLDER)
        }
        return (if (preferred.isNotEmpty()) preferred else found).map { it.first }.shuffled()
    }

    /** Décode une photo à la taille de l'écran (rotation EXIF gérée automatiquement). */
    fun decode(ctx: Context, uri: Uri, maxW: Int = 1920, maxH: Int = 1080): Bitmap? = try {
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(ctx.contentResolver, uri)) { decoder, info, _ ->
            val s = maxOf(1, minOf(info.size.width / maxW, info.size.height / maxH))
            decoder.setTargetSampleSize(s)
        }
    } catch (e: Throwable) {
        null
    }
}

/* ---------------- Réseau ---------------- */

object Net {
    fun get(url: String): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 8000
        c.readTimeout = 10000
        c.instanceFollowRedirects = true
        c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) MonSalonTV/1.0")
        return try {
            c.inputStream.bufferedReader().use { it.readText() }
        } finally {
            c.disconnect()
        }
    }
}

/* ---------------- Météo (Open-Meteo, gratuit, sans compte) ---------------- */

data class Day(val label: String, val max: Int, val min: Int, val code: Int, val rain: Int)
data class Weather(val city: String, val nowTemp: Int, val nowCode: Int, val days: List<Day>)

object WeatherApi {
    fun fetch(): Weather {
        // Position approximative via l'adresse internet ; Montréal par défaut.
        var lat = 45.5017
        var lon = -73.5673
        var city = "Montréal"
        try {
            val j = JSONObject(Net.get("https://ipwho.is/"))
            if (j.optBoolean("success")) {
                lat = j.getDouble("latitude")
                lon = j.getDouble("longitude")
                city = j.optString("city", city)
            }
        } catch (e: Exception) { }

        val j = JSONObject(
            Net.get(
                "https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon" +
                    "&current=temperature_2m,weather_code" +
                    "&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max" +
                    "&timezone=auto&forecast_days=3"
            )
        )
        val cur = j.getJSONObject("current")
        val d = j.getJSONObject("daily")
        val labels = listOf("Aujourd'hui", "Demain", "Après-demain")
        val days = (0 until 3).map { i ->
            Day(
                labels[i],
                d.getJSONArray("temperature_2m_max").getDouble(i).roundToInt(),
                d.getJSONArray("temperature_2m_min").getDouble(i).roundToInt(),
                d.getJSONArray("weather_code").optInt(i, -1),
                d.getJSONArray("precipitation_probability_max").optInt(i, 0)
            )
        }
        return Weather(city, cur.getDouble("temperature_2m").roundToInt(), cur.optInt("weather_code", -1), days)
    }

    fun label(code: Int): String = when (code) {
        0 -> "Ensoleillé"
        1, 2 -> "Peu nuageux"
        3 -> "Couvert"
        45, 48 -> "Brouillard"
        in 51..57 -> "Bruine"
        in 61..67, in 80..82 -> "Pluie"
        in 71..77, 85, 86 -> "Neige"
        in 95..99 -> "Orage"
        else -> ""
    }
}

/* ---------------- Actu photo du jour (flux RSS) ---------------- */

data class News(val title: String, val source: String, val date: Date)

object NewsApi {
    private val feeds = listOf(
        "Phototrend" to "https://www.phototrend.fr/feed/",
        "Focus Numérique" to "https://www.focus-numerique.com/feed/",
        "PetaPixel" to "https://petapixel.com/feed/"
    )

    /** Articles publiés dans les dernières 24 h ; liste vide s'il n'y en a pas. */
    fun today(): List<News> {
        val since = System.currentTimeMillis() - 24L * 3600 * 1000
        val out = mutableListOf<News>()
        for ((name, url) in feeds) {
            try {
                out += parse(Net.get(url), name).filter { it.date.time >= since }
            } catch (e: Exception) { }
        }
        return out.sortedByDescending { it.date }.take(5)
    }

    private fun parse(xml: String, source: String): List<News> {
        val p = Xml.newPullParser()
        p.setInput(xml.reader())
        val fmt = SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss Z", Locale.ENGLISH)
        val list = mutableListOf<News>()
        var inItem = false
        var tag = ""
        var title = ""
        var date: Date? = null
        while (p.next() != XmlPullParser.END_DOCUMENT) {
            when (p.eventType) {
                XmlPullParser.START_TAG -> {
                    tag = p.name
                    if (tag == "item") { inItem = true; title = ""; date = null }
                }
                XmlPullParser.TEXT -> if (inItem) {
                    if (tag == "title") title += p.text
                    if (tag == "pubDate") date = try { fmt.parse(p.text.trim()) } catch (e: Exception) { null }
                }
                XmlPullParser.END_TAG -> {
                    if (p.name == "item") {
                        inItem = false
                        val d = date
                        if (d != null && title.isNotBlank()) list += News(title.trim(), source, d)
                    }
                    tag = ""
                }
            }
        }
        return list
    }
}

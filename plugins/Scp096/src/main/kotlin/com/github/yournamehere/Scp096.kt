package com.github.yournamehere

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.app.Activity
import android.app.ActivityManager
import android.app.Application
import android.content.Context
import android.content.res.Resources
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.SurfaceTexture
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.media.MediaPlayer
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.util.Log
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import android.view.animation.LinearInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import com.aliucord.Utils
import com.aliucord.annotations.AliucordPlugin
import com.aliucord.api.CommandsAPI
import com.aliucord.entities.Plugin
import com.aliucord.patcher.Hook
import com.discord.api.commands.ApplicationCommandType
import com.discord.stores.StoreStream
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.util.Random

/** SCP-096 drawn in code. rage = 0: hunched, hands over his face. rage = 1: face revealed, screaming, arms out. */
class Scp096Figure(context: Context) : View(context) {

    var rage: Float = 0f
        set(value) {
            field = value
            invalidate()
        }

    private fun mk(col: Int, st: Paint.Style, w: Float): Paint {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.color = col
        p.style = st
        p.strokeWidth = w
        p.strokeCap = Paint.Cap.ROUND
        p.strokeJoin = Paint.Join.ROUND
        return p
    }

    private val skinCol = Color.rgb(228, 224, 214)
    private val edgeCol = Color.rgb(30, 26, 24)
    private val skinFill = mk(skinCol, Paint.Style.FILL, 0f)
    private val outline = mk(edgeCol, Paint.Style.STROKE, 1.1f)
    private val shade = mk(Color.rgb(150, 142, 130), Paint.Style.STROKE, 0.7f)
    private val limbEdge = mk(edgeCol, Paint.Style.STROKE, 5.6f)
    private val limbSkin = mk(skinCol, Paint.Style.STROKE, 4.0f)
    private val fingerEdge = mk(edgeCol, Paint.Style.STROKE, 2.4f)
    private val fingerSkin = mk(skinCol, Paint.Style.STROKE, 1.4f)
    private val black = mk(Color.rgb(8, 2, 2), Paint.Style.FILL, 0f)
    private val socket = mk(Color.rgb(8, 2, 2), Paint.Style.FILL, 0f)
    private val tooth = mk(Color.rgb(235, 230, 215), Paint.Style.STROKE, 0.9f)
    private val path = Path()
    private val rect = RectF()

    private fun limb(c: Canvas, x1: Float, y1: Float, x2: Float, y2: Float, x3: Float, y3: Float) {
        path.reset()
        path.moveTo(x1, y1)
        path.lineTo(x2, y2)
        path.lineTo(x3, y3)
        c.drawPath(path, limbEdge)
        c.drawPath(path, limbSkin)
    }

    private fun hand(c: Canvas, ex: Float, ey: Float, hx: Float, hy: Float) {
        val base = Math.atan2((hy - ey).toDouble(), (hx - ex).toDouble())
        val offs = doubleArrayOf(-0.55, -0.18, 0.18, 0.55)
        for (o in offs) {
            val a = base + o
            val fx = hx + (Math.cos(a) * 10.0).toFloat()
            val fy = hy + (Math.sin(a) * 10.0).toFloat()
            c.drawLine(hx, hy, fx, fy, fingerEdge)
            c.drawLine(hx, hy, fx, fy, fingerSkin)
        }
    }

    override fun onDraw(c: Canvas) {
        val s = minOf(width / 100f, height / 160f)
        if (s <= 0f) return
        val r = rage
        c.save()
        c.translate((width - 100f * s) / 2f, (height - 160f * s) / 2f)
        c.scale(s, s)

        // legs
        limb(c, 43f, 96f, 41f, 124f, 39f, 153f)
        limb(c, 57f, 96f, 59f, 124f, 61f, 153f)

        // torso
        path.reset()
        path.moveTo(35f, 47f)
        path.lineTo(65f, 47f)
        path.lineTo(61f, 72f)
        path.lineTo(58f, 99f)
        path.lineTo(42f, 99f)
        path.lineTo(39f, 72f)
        path.close()
        c.drawPath(path, skinFill)
        c.drawPath(path, outline)
        for (i in 0..3) {
            val y = 56f + i * 8f
            c.drawLine(41f, y, 59f, y, shade)
        }
        c.drawLine(50f, 50f, 50f, 96f, shade)

        // neck + head
        val hy = 35f + (25f - 35f) * r
        val ry = 14f + 3f * r
        val rx = 12.5f
        c.drawLine(50f, 46f, 50f, hy + ry - 3f, limbEdge)
        c.drawLine(50f, 46f, 50f, hy + ry - 3f, limbSkin)

        c.save()
        c.rotate(-14f * (1f - r), 50f, hy)
        rect.set(50f - rx, hy - ry, 50f + rx, hy + ry)
        c.drawOval(rect, skinFill)
        c.drawOval(rect, outline)

        if (r > 0.05f) {
            socket.alpha = (r * 170f).toInt().coerceIn(0, 255)
            c.drawCircle(44.8f, hy - 2f, 3.2f * r + 0.5f, socket)
            c.drawCircle(55.2f, hy - 2f, 3.2f * r + 0.5f, socket)
        }
        c.drawCircle(44.8f, hy - 2f, 1.1f, black)
        c.drawCircle(55.2f, hy - 2f, 1.1f, black)

        if (r > 0.03f) {
            val mw = 2f + 10f * r
            val top = hy + 5f
            val bottom = top + 1.5f + 17f * r
            rect.set(50f - mw, top, 50f + mw, bottom)
            c.drawOval(rect, black)
            if (r > 0.3f) {
                for (i in -3..3) {
                    val x = 50f + i * mw / 3.6f
                    c.drawLine(x, top + 1.2f, x, top + 3.6f, tooth)
                }
            }
        }
        c.restore()

        // arms (drawn last so the hands cover the face when hidden)
        val ex = 27f + (10f - 27f) * r
        val ey = 54f + (84f - 54f) * r
        val hx = 44f + (-6f - 44f) * r
        val hyy = 32f + (118f - 32f) * r
        limb(c, 36f, 50f, ex, ey, hx, hyy)
        hand(c, ex, ey, hx, hyy)
        limb(c, 64f, 50f, 100f - ex, ey, 100f - hx, hyy)
        hand(c, 100f - ex, ey, 100f - hx, hyy)

        c.restore()
    }
}

@AliucordPlugin
class Scp096 : Plugin() {

    private class Overlay(val activity: Activity, val root: FrameLayout) {
        var media: View? = null
        var vignette: View? = null
        var flash: View? = null
        var player: MediaPlayer? = null
        var surface: Surface? = null
        var drawable: Drawable? = null
        var anim: ValueAnimator? = null
        var vibrator: Vibrator? = null
        var audio: AudioTrack? = null
        var started = false
        var armed = false
        var dead = false
    }

    private val tag = "Scp096"
    private val mainHandler = Handler(Looper.getMainLooper())
    private var app: Application? = null
    private var hooked = 0
    private var resumeHooked = false
    private var lastNote = "nothing received yet"
    private var lastFire = 0L
    private var currentActivity: Activity? = null
    private var active: Overlay? = null
    private var queuedFlag = false
    private var queuedUrl: String? = null
    private var queuedAt = 0L
    private val fired = LinkedHashSet<Long>()
    private val eligible = LinkedHashSet<Long>()

    private val lifecycle = object : Application.ActivityLifecycleCallbacks {
        override fun onActivityResumed(activity: Activity) {
            onResumed(activity)
        }

        override fun onActivityPaused(activity: Activity) {
            if (currentActivity === activity) currentActivity = null
            val ov = active
            if (ov != null && ov.activity === activity) dismiss(ov)
        }

        override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
        override fun onActivityStarted(activity: Activity) {}
        override fun onActivityStopped(activity: Activity) {}
        override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
        override fun onActivityDestroyed(activity: Activity) {}
    }

    private fun onResumed(activity: Activity) {
        currentActivity = activity
        if (queuedFlag) {
            queuedFlag = false
            val u = queuedUrl
            if (System.currentTimeMillis() - queuedAt < 300000L) {
                mainHandler.postDelayed({
                    val a = activityNow()
                    if (a != null && active == null) play(a, u)
                }, 800)
            }
        }
    }

    // ---------- helpers ----------
    private fun fld(o: Any?, name: String): Any? {
        var c: Class<*>? = o?.javaClass
        while (c != null) {
            try {
                val f = c.getDeclaredField(name)
                f.isAccessible = true
                return f.get(o)
            } catch (e: NoSuchFieldException) {
            } catch (e: Throwable) {
                return null
            }
            c = c.superclass
        }
        return null
    }

    private fun callArgs(o: Any?, name: String, vararg args: Any?): Any? {
        if (o == null) return null
        return try {
            val m = o.javaClass.methods.firstOrNull { it.name == name && it.parameterTypes.size == args.size }
                ?: return null
            m.invoke(o, *args)
        } catch (e: Throwable) {
            null
        }
    }

    private fun idOfUser(u: Any?): Long? =
        (callArgs(u, "getId") ?: fld(u, "id")) as? Long

    private fun appInForeground(): Boolean {
        val info = ActivityManager.RunningAppProcessInfo()
        ActivityManager.getMyMemoryState(info)
        return info.importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND
    }

    private fun reflectAppActivity(): Activity? = try {
        Class.forName("com.aliucord.Utils").getMethod("getAppActivity").invoke(null) as? Activity
    } catch (e: Throwable) {
        null
    }

    /** Asks Android itself which of our activities is currently on screen. */
    private fun threadActivity(): Activity? {
        return try {
            val at = Class.forName("android.app.ActivityThread")
            val cur = at.getMethod("currentActivityThread").invoke(null)
            val f = at.getDeclaredField("mActivities")
            f.isAccessible = true
            val map = f.get(cur) as? Map<*, *> ?: return null
            for (rec in map.values) {
                if (rec == null) continue
                val rc = rec.javaClass
                val pf = rc.getDeclaredField("paused")
                pf.isAccessible = true
                if (!pf.getBoolean(rec)) {
                    val af = rc.getDeclaredField("activity")
                    af.isAccessible = true
                    return af.get(rec) as? Activity
                }
            }
            null
        } catch (e: Throwable) {
            null
        }
    }

    private fun activityNow(): Activity? {
        val a = currentActivity
        if (a != null) return a
        val t = threadActivity()
        if (t != null) {
            currentActivity = t
            return t
        }
        return if (appInForeground()) reflectAppActivity() else null
    }

    private fun buildupSec(): Int = (settings.getString("buildup", "6").toIntOrNull() ?: 6).coerceIn(2, 30)
    private fun cooldownSec(): Int = (settings.getString("cooldown", "20").toIntOrNull() ?: 20).coerceIn(0, 600)

    private fun ext(url: String): String =
        url.substringBefore('?').substringBefore('#').substringAfterLast('.', "").lowercase()

    private fun isVideoExt(url: String): Boolean {
        val e = ext(url)
        return e == "mp4" || e == "webm" || e == "mov" || e == "m4v"
    }

    private fun hostHint(url: String): Boolean {
        val u = url.lowercase()
        return u.contains("tenor") || u.contains("giphy") || u.contains("gif") || u.contains("imgur")
    }

    private fun customUrl(test: String?): String? {
        val u = if (!test.isNullOrBlank()) test else settings.getString("image", "")
        return if (u.isNullOrBlank() || !u.startsWith("http")) null else u
    }

    private fun screenSize(act: Activity): IntArray {
        val dm = act.resources.displayMetrics
        val decor = act.window.decorView
        val w = if (decor.width > 0) decor.width else dm.widthPixels
        val h = if (decor.height > 0) decor.height else dm.heightPixels
        return intArrayOf(w, h)
    }

    private fun collectUrls(o: Any?, out: MutableList<String>, depth: Int) {
        if (o == null || depth > 4) return
        if (o is String) {
            if (o.startsWith("http")) out.add(o)
            return
        }
        if (o is List<*>) {
            for (x in o) collectUrls(x, out, depth + 1)
            return
        }
        if (!o.javaClass.name.startsWith("com.discord.api")) return
        var c: Class<*>? = o.javaClass
        while (c != null && c != Any::class.java) {
            for (f in c.declaredFields) {
                if (java.lang.reflect.Modifier.isStatic(f.modifiers)) continue
                try {
                    f.isAccessible = true
                    collectUrls(f.get(o), out, depth + 1)
                } catch (e: Throwable) {
                }
            }
            c = c.superclass
        }
    }

    /** True if the message contains a gif (embed, attachment, or a gif link). */
    private fun hasGif(msg: Any?): Boolean {
        val embeds = fld(msg, "embeds") as? List<*>
        if (embeds != null) {
            for (e in embeds) {
                val urls = ArrayList<String>()
                collectUrls(e, urls, 0)
                val type = (fld(e, "type")?.toString() ?: "").lowercase()
                if (type.contains("gif")) return true
                if (urls.any { ext(it) == "gif" || (isVideoExt(it) && hostHint(it)) }) return true
            }
        }
        val atts = fld(msg, "attachments") as? List<*>
        if (atts != null) {
            for (a in atts) {
                val urls = ArrayList<String>()
                collectUrls(a, urls, 0)
                if (urls.any { ext(it) == "gif" }) return true
            }
        }
        val content = fld(msg, "content") as? String
        if (content != null) {
            val lc = content.lowercase()
            if (lc.contains("tenor.com/") || lc.contains("giphy.com/gifs") ||
                lc.contains("giphy.com/media") || lc.contains(".gif")
            ) {
                return true
            }
        }
        return false
    }

    // ---------- message handling ----------
    private fun passesFilters(msg: Any?): Boolean {
        val me = idOfUser(callArgs(StoreStream.getUsers(), "getMe")) ?: return false
        val author = fld(msg, "author")
        if (idOfUser(author) == me && settings.getString("own", "0") != "1") {
            lastNote = "ignored: own message"
            return false
        }
        val type = fld(msg, "type") as? Int
        if (type != null && type != 0 && type != 19 && type != 20) return false

        val chanId = fld(msg, "channelId") as? Long ?: return false
        val ch = callArgs(StoreStream.getChannels(), "getChannel", chanId)
        val chType = fld(ch, "type") as? Int
        val guildId = (fld(msg, "guildId") as? Long) ?: (fld(ch, "guildId") as? Long) ?: 0L
        val isDm = chType == 1 || chType == 3 || (chType == null && guildId == 0L)
        val mentions = fld(msg, "mentions") as? List<*>
        val mentionedMe = mentions?.any { idOfUser(it) == me } == true

        val mode = settings.getString("mode", "all")
        val ok = when (mode) {
            "dm" -> isDm
            "ping" -> isDm || mentionedMe
            else -> true
        }
        if (!ok) {
            lastNote = "ignored: mode is $mode"
            return false
        }
        val kw = settings.getString("keyword", "")
        if (kw.isNotBlank()) {
            val content = (fld(msg, "content") as? String) ?: ""
            if (!content.contains(kw, ignoreCase = true)) {
                lastNote = "ignored: keyword not in message"
                return false
            }
        }
        return true
    }

    private fun onMessage(raw: Any?, isUpdate: Boolean) {
        try {
            var msg = raw
            if (fld(msg, "channelId") == null) msg = fld(msg, "message") ?: msg
            val id = fld(msg, "id") as? Long ?: return
            val ts = (id ushr 22) + 1420070400000L
            if (System.currentTimeMillis() - ts > 120000L) return
            synchronized(fired) { if (fired.contains(id)) return }

            val known = synchronized(eligible) { eligible.contains(id) }
            if (!known) {
                if (isUpdate) return
                if (!passesFilters(msg)) return
                synchronized(eligible) {
                    eligible.add(id)
                    if (eligible.size > 200) eligible.remove(eligible.first())
                }
            }

            if (!hasGif(msg)) {
                lastNote = "no gif in message $id"
                return
            }
            synchronized(fired) {
                if (!fired.add(id)) return
                if (fired.size > 300) fired.remove(fired.first())
            }
            lastNote = "gif detected in message $id"
            fire(false, null)
        } catch (e: Throwable) {
            lastNote = "error: ${e.javaClass.simpleName} ${e.message}"
            Log.e(tag, "onMessage failed", e)
        }
    }

    private fun fire(force: Boolean, testUrl: String?) {
        val now = System.currentTimeMillis()
        if (!force && now - lastFire < cooldownSec() * 1000L) {
            lastNote = "skipped: cooldown"
            return
        }
        mainHandler.post {
            if (active != null) {
                lastNote = "skipped: already running"
            } else {
                val act = activityNow()
                val custom = customUrl(testUrl)
                if (act == null) {
                    queuedFlag = true
                    queuedUrl = custom
                    queuedAt = System.currentTimeMillis()
                    lastNote = "queued: no screen found, will play when the app is opened"
                } else {
                    play(act, custom)
                }
            }
        }
    }

    // ---------- the scare ----------
    private fun play(act: Activity, url: String?) {
        try {
            val decor = act.window.decorView as? ViewGroup
            if (decor == null) {
                lastNote = "play failed: no decor view"
                return
            }
            val dm = act.resources.displayMetrics
            val root = FrameLayout(act)
            root.elevation = 200f * dm.density
            val ov = Overlay(act, root)

            val vig = View(act)
            val gd = GradientDrawable()
            gd.setGradientType(GradientDrawable.RADIAL_GRADIENT)
            gd.setGradientCenter(0.5f, 0.5f)
            gd.setGradientRadius(maxOf(dm.widthPixels, dm.heightPixels) * 0.75f)
            gd.setColors(
                intArrayOf(
                    Color.argb(0, 150, 0, 0),
                    Color.argb(60, 150, 0, 0),
                    Color.argb(230, 130, 0, 0)
                )
            )
            vig.background = gd
            vig.alpha = 0f

            val flash = View(act)
            flash.setBackgroundColor(Color.argb(255, 200, 0, 0))
            flash.alpha = 0f

            root.addView(vig, FrameLayout.LayoutParams(-1, -1))
            root.addView(flash, FrameLayout.LayoutParams(-1, -1))
            ov.vignette = vig
            ov.flash = flash

            decor.addView(root, FrameLayout.LayoutParams(-1, -1))
            active = ov
            lastFire = System.currentTimeMillis()
            lastNote = "playing " + (url ?: "built-in SCP-096") + " on " + act.javaClass.simpleName

            if (url == null) startDrawn(ov) else if (isVideoExt(url)) startVideo(ov, url) else startImage(ov, url)
            mainHandler.postDelayed({ if (!ov.started) dismiss(ov) }, 12000)
        } catch (e: Throwable) {
            lastNote = "play failed: ${e.javaClass.simpleName} ${e.message}"
            Log.e(tag, "play failed", e)
            active?.let { dismiss(it) }
        }
    }

    private fun startDrawn(ov: Overlay) {
        val act = ov.activity
        val density = act.resources.displayMetrics.density
        val sz = screenSize(act)
        val scrW = sz[0]
        val scrH = sz[1]
        val v = Scp096Figure(act)
        v.alpha = 0f
        ov.media = v
        ov.root.addView(v, 0, FrameLayout.LayoutParams(8, 8))
        val fdH = (scrH * 3f).toInt()
        val fdW = (fdH * 5f / 8f).toInt()
        // at the end of the rush his head is centred on the screen
        val cx = scrW / 2f - fdW / 2f
        val cy = scrH / 2f - 0.1625f * fdH
        val s0 = (130f * density) / fdH
        begin(ov, fdW, fdH, cx, cy, s0)
    }

    private fun startVideo(ov: Overlay, url: String) {
        val tv = TextureView(ov.activity)
        tv.alpha = 0.01f
        tv.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) {
                if (ov.dead || ov.player != null) return
                try {
                    val mp = MediaPlayer()
                    ov.player = mp
                    val sf = Surface(st)
                    ov.surface = sf
                    mp.setSurface(sf)
                    mp.setDataSource(url)
                    mp.isLooping = true
                    mp.setVolume(0f, 0f)
                    mp.setOnVideoSizeChangedListener { _, vw, vh -> readyMedia(ov, vw, vh) }
                    mp.setOnPreparedListener { it.start() }
                    mp.setOnErrorListener { _, _, _ ->
                        mainHandler.post { dismiss(ov) }
                        true
                    }
                    mp.prepareAsync()
                } catch (e: Throwable) {
                    Log.e(tag, "video failed", e)
                    dismiss(ov)
                }
            }

            override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) {}
            override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean = true
            override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}
        }
        ov.media = tv
        ov.root.addView(tv, 0, FrameLayout.LayoutParams(8, 8))
    }

    private fun startImage(ov: Overlay, url: String) {
        Thread {
            try {
                val bytes = download(url, 10 * 1024 * 1024)
                val d = if (bytes == null) null else decodeDrawable(bytes)
                mainHandler.post {
                    if (!ov.dead) {
                        if (d == null || d.intrinsicWidth <= 0 || d.intrinsicHeight <= 0) {
                            lastNote = "custom image failed to load"
                            dismiss(ov)
                        } else {
                            val iv = ImageView(ov.activity)
                            iv.scaleType = ImageView.ScaleType.FIT_XY
                            iv.alpha = 0f
                            iv.setImageDrawable(d)
                            ov.drawable = d
                            ov.media = iv
                            if (Build.VERSION.SDK_INT >= 28 && d is AnimatedImageDrawable) {
                                d.repeatCount = AnimatedImageDrawable.REPEAT_INFINITE
                                d.start()
                            }
                            ov.root.addView(iv, 0, FrameLayout.LayoutParams(8, 8))
                            readyMedia(ov, d.intrinsicWidth, d.intrinsicHeight)
                        }
                    }
                }
            } catch (e: Throwable) {
                Log.e(tag, "image failed", e)
                mainHandler.post { dismiss(ov) }
            }
        }.start()
    }

    private fun download(url: String, maxBytes: Int): ByteArray? {
        var c: HttpURLConnection? = null
        try {
            c = URL(url).openConnection() as HttpURLConnection
            c.connectTimeout = 8000
            c.readTimeout = 12000
            c.setRequestProperty("User-Agent", "Mozilla/5.0")
            if (c.responseCode !in 200..299) return null
            val input = c.inputStream
            val out = ByteArrayOutputStream()
            val buf = ByteArray(16384)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                out.write(buf, 0, n)
                if (out.size() > maxBytes) return null
            }
            return out.toByteArray()
        } catch (e: Throwable) {
            return null
        } finally {
            c?.disconnect()
        }
    }

    private fun decodeDrawable(bytes: ByteArray): Drawable? {
        return try {
            if (Build.VERSION.SDK_INT >= 28) {
                decodeApi28(bytes)
            } else {
                val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                if (bmp == null) null else BitmapDrawable(Resources.getSystem(), bmp)
            }
        } catch (e: Throwable) {
            null
        }
    }

    private fun decodeApi28(bytes: ByteArray): Drawable {
        val src = ImageDecoder.createSource(ByteBuffer.wrap(bytes))
        return ImageDecoder.decodeDrawable(src) { decoder, info, _ ->
            val w = info.size.width
            val h = info.size.height
            val m = maxOf(w, h)
            if (m > 640) {
                val s = 640f / m
                decoder.setTargetSize((w * s).toInt().coerceAtLeast(1), (h * s).toInt().coerceAtLeast(1))
            }
        }
    }

    /** Custom picture/video: cover the screen at the end of the rush. */
    private fun readyMedia(ov: Overlay, vw: Int, vh: Int) {
        if (ov.dead || ov.started || vw <= 0 || vh <= 0) return
        val act = ov.activity
        val density = act.resources.displayMetrics.density
        val sz = screenSize(act)
        val scrW = sz[0]
        val scrH = sz[1]
        var sc = maxOf(scrW / vw.toFloat(), scrH / vh.toFloat())
        sc = minOf(sc, 2.5f * scrW / vw)
        val fdW = (vw * sc).toInt().coerceAtLeast(1)
        val fdH = (vh * sc).toInt().coerceAtLeast(1)
        begin(ov, fdW, fdH, (scrW - fdW) / 2f, (scrH - fdH) / 2f, (84f * density) / fdW)
    }

    private fun begin(ov: Overlay, fdW: Int, fdH: Int, cx: Float, cy: Float, s0: Float) {
        if (ov.dead || ov.started) return
        val media = ov.media ?: return
        ov.started = true

        val density = ov.activity.resources.displayMetrics.density
        media.layoutParams = FrameLayout.LayoutParams(fdW, fdH)
        media.pivotX = 0f
        media.pivotY = 0f
        media.alpha = 0f

        val x0 = 6f * density
        val y0 = 40f * density
        media.scaleX = s0
        media.scaleY = s0
        media.translationX = x0
        media.translationY = y0

        val tFade = 900L
        val tCreep = buildupSec() * 1000L
        val tRush = 900L
        val tHold = 1800L
        val tOut = 500L
        val total = tFade + tCreep + tRush + tHold + tOut
        val rushStart = tFade + tCreep
        val holdStart = rushStart + tRush
        val outStart = holdStart + tHold
        val creepEnd = 0.25f

        val rnd = Random()
        val vig = ov.vignette
        val flash = ov.flash
        val figure = media as? Scp096Figure

        val va = ValueAnimator.ofFloat(0f, 1f)
        va.duration = total
        va.interpolator = LinearInterpolator()
        va.addUpdateListener { a ->
            if (ov.dead) return@addUpdateListener
            val e = (a.animatedFraction * total).toLong()
            var t = 0f
            var al = 1f
            var vg = 0f
            var bg = 0f
            var shake = 0f
            if (e < tFade) {
                val f = e / tFade.toFloat()
                al = 0.9f * f
                shake = 1f
            } else if (e < rushStart) {
                val f = (e - tFade) / tCreep.toFloat()
                t = creepEnd * f
                al = 0.9f + 0.1f * f
                vg = 0.8f * f
                bg = 0.25f * f
                shake = 1f + 4f * f
            } else if (e < holdStart) {
                val f = (e - rushStart) / tRush.toFloat()
                t = creepEnd + (1f - creepEnd) * f * f
                vg = 0.8f + 0.2f * f
                bg = 0.25f + 0.65f * f
                shake = 5f + 9f * f
            } else if (e < outStart) {
                t = 1f
                vg = 1f
                bg = 0.9f
                shake = 14f
            } else {
                val f = (e - outStart) / tOut.toFloat()
                t = 1f
                al = 1f - f
                vg = 1f - f
                bg = 0.9f * (1f - f)
                shake = 14f * (1f - f)
            }
            val fl = if (e >= rushStart && e < rushStart + 220L) 0.6f * (1f - (e - rushStart) / 220f) else 0f
            val rg = if (e < rushStart) 0f else ((e - rushStart).toFloat() / (tRush * 0.5f)).coerceAtMost(1f)

            if (e >= rushStart && !ov.armed) {
                ov.armed = true
                ov.root.isClickable = true
                ov.root.setOnClickListener { dismiss(ov) }
                if (settings.getString("sound", "0") == "1") {
                    if (figure != null) playScream(ov) else ov.player?.setVolume(1f, 1f)
                }
            }

            val jx = (rnd.nextFloat() * 2f - 1f) * shake * density
            val jy = (rnd.nextFloat() * 2f - 1f) * shake * density
            val s = s0 + (1f - s0) * t
            media.scaleX = s
            media.scaleY = s
            media.translationX = x0 + (cx - x0) * t + jx
            media.translationY = y0 + (cy - y0) * t + jy
            media.alpha = al
            figure?.rage = rg
            vig?.alpha = vg
            flash?.alpha = fl
            ov.root.setBackgroundColor(Color.argb((bg * 255f).toInt().coerceIn(0, 255), 0, 0, 0))
        }
        va.addListener(object : AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: Animator) {
                dismiss(ov)
            }
        })
        ov.anim = va
        va.start()

        if (settings.getString("vibrate", "1") == "1") {
            vibrateTimeline(ov, tFade, tCreep, tRush + tHold)
        }
    }

    @Suppress("DEPRECATION")
    private fun vibrateTimeline(ov: Overlay, tFade: Long, tCreep: Long, tEnd: Long) {
        try {
            val v = ov.activity.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator ?: return
            if (!v.hasVibrator()) return
            val p = ArrayList<Long>()
            p.add(tFade)
            var t = 0L
            while (t < tCreep - 800L) {
                val f = t / tCreep.toFloat()
                val interval = (1000f - 600f * f).toLong()
                p.add(45L)
                p.add(110L)
                p.add(70L)
                p.add(interval - 225L)
                t += interval
            }
            p.add(tEnd)
            val arr = p.toLongArray()
            if (Build.VERSION.SDK_INT >= 26) {
                v.vibrate(VibrationEffect.createWaveform(arr, -1))
            } else {
                v.vibrate(arr, -1)
            }
            ov.vibrator = v
        } catch (e: Throwable) {
            Log.e(tag, "vibrate failed", e)
        }
    }

    @Suppress("DEPRECATION")
    private fun playScream(ov: Overlay) {
        Thread {
            try {
                val sr = 22050
                val n = sr * 2
                val data = ShortArray(n)
                val rnd = Random()
                var phase = 0.0
                for (i in 0 until n) {
                    val tt = i / sr.toDouble()
                    val f = 520.0 + 380.0 * Math.sin(tt * 9.0) + 600.0 * tt
                    phase += 2.0 * Math.PI * f / sr
                    val v = Math.signum(Math.sin(phase)) * 0.45 + Math.sin(phase * 2.01) * 0.25 +
                        (rnd.nextDouble() * 2.0 - 1.0) * 0.3
                    val env = if (tt < 0.05) tt / 0.05 else if (tt > 1.6) (2.0 - tt) / 0.4 else 1.0
                    data[i] = (v * env * 0.8 * 32767.0).toInt().coerceIn(-32767, 32767).toShort()
                }
                val at = AudioTrack(
                    AudioManager.STREAM_MUSIC, sr, AudioFormat.CHANNEL_OUT_MONO,
                    AudioFormat.ENCODING_PCM_16BIT, n * 2, AudioTrack.MODE_STATIC
                )
                at.write(data, 0, n)
                if (ov.dead) {
                    at.release()
                } else {
                    ov.audio = at
                    at.play()
                }
            } catch (e: Throwable) {
                Log.e(tag, "scream failed", e)
            }
        }.start()
    }

    private fun dismiss(ov: Overlay) {
        if (ov.dead) return
        ov.dead = true
        try { ov.anim?.cancel() } catch (e: Throwable) {}
        try { ov.vibrator?.cancel() } catch (e: Throwable) {}
        try { ov.player?.release() } catch (e: Throwable) {}
        try { ov.surface?.release() } catch (e: Throwable) {}
        try { ov.audio?.release() } catch (e: Throwable) {}
        try {
            val d = ov.drawable
            if (Build.VERSION.SDK_INT >= 28 && d is AnimatedImageDrawable) d.stop()
        } catch (e: Throwable) {}
        try { (ov.root.parent as? ViewGroup)?.removeView(ov.root) } catch (e: Throwable) {}
        if (active === ov) active = null
    }

    // ---------- setup ----------
    private fun hookMessages() {
        var n = 0
        for (cn in listOf("com.discord.stores.StoreMessages", "com.discord.stores.StoreStream")) {
            val cls = try { Class.forName(cn) } catch (e: Throwable) { continue }
            for (m in cls.declaredMethods) {
                if (m.parameterTypes.size != 1) continue
                if (m.name == "handleMessageCreate") {
                    patcher.patch(m, Hook { param -> onMessage(param.args[0], false) })
                    n++
                } else if (m.name == "handleMessageUpdate") {
                    patcher.patch(m, Hook { param -> onMessage(param.args[0], true) })
                    n++
                }
            }
        }
        hooked = n
    }

    /** Hooks Discord's own onResume so we always know which screen is showing. */
    private fun hookResume() {
        try {
            var c: Class<*>? = Class.forName("com.discord.app.AppActivity")
            while (c != null) {
                val m = try { c.getDeclaredMethod("onResume") } catch (e: NoSuchMethodException) { null }
                if (m != null) {
                    patcher.patch(m, Hook { param ->
                        val a = param.thisObject as? Activity
                        if (a != null) onResumed(a)
                    })
                    resumeHooked = true
                    return
                }
                c = c.superclass
            }
        } catch (e: Throwable) {
            Log.e(tag, "resume hook failed", e)
        }
    }

    private fun registerCommands() {
        commands.registerCommand(
            "scp096", "Test: make SCP-096 come at you right now",
            listOf(Utils.createCommandOption(ApplicationCommandType.STRING, "image", "Optional: try a custom picture (direct .png/.gif/.mp4 link)"))
        ) { ctx ->
            val act = activityNow()
            if (act == null) {
                lastNote = "test: no screen found"
                CommandsAPI.CommandResult("I can't find the Discord screen to draw on. Run /scpstatus and send me the Last event line.", null, false)
            } else {
                fire(true, ctx.getString("image"))
                CommandsAPI.CommandResult("Don't look at his face...", null, false)
            }
        }

        commands.registerCommand("scpstop", "Make SCP-096 go away right now", emptyList()) { _ ->
            mainHandler.post { active?.let { dismiss(it) } }
            CommandsAPI.CommandResult("Gone. For now.", null, false)
        }

        commands.registerCommand("scpstatus", "Show what the SCP-096 plugin is doing", emptyList()) { _ ->
            CommandsAPI.CommandResult(
                "Message hooks installed: $hooked\n" +
                    "Resume hook installed: $resumeHooked\n" +
                    "Screen found: ${activityNow()?.javaClass?.simpleName ?: "NO"}\n" +
                    "Mode: ${settings.getString("mode", "all")}\n" +
                    "Keyword: ${settings.getString("keyword", "").ifBlank { "(none)" }}\n" +
                    "Custom image: ${settings.getString("image", "").ifBlank { "(none, using the drawn SCP-096)" }}\n" +
                    "Buildup: ${buildupSec()}s, cooldown: ${cooldownSec()}s\n" +
                    "Own gifs trigger it: ${settings.getString("own", "0") == "1"}\n" +
                    "Vibrate: ${settings.getString("vibrate", "1") == "1"}, sound: ${settings.getString("sound", "0") == "1"}\n" +
                    "Running now: ${active != null}\n" +
                    "Last event: $lastNote",
                null, false
            )
        }

        commands.registerCommand(
            "scpoptions", "SCP-096 options",
            listOf(
                Utils.createCommandOption(ApplicationCommandType.STRING, "mode", "all (default, everywhere), ping (DMs + mentions) or dm"),
                Utils.createCommandOption(ApplicationCommandType.STRING, "keyword", "Only trigger if the message has this word. Type off to clear"),
                Utils.createCommandOption(ApplicationCommandType.STRING, "image", "Custom picture instead of the drawn one. Type off to clear"),
                Utils.createCommandOption(ApplicationCommandType.STRING, "buildup", "Seconds of creeping before the rush (2-30, default 6)"),
                Utils.createCommandOption(ApplicationCommandType.STRING, "cooldown", "Seconds between triggers (0-600, default 20)"),
                Utils.createCommandOption(ApplicationCommandType.BOOLEAN, "own", "Also trigger on gifs you send yourself"),
                Utils.createCommandOption(ApplicationCommandType.BOOLEAN, "vibrate", "Heartbeat vibration"),
                Utils.createCommandOption(ApplicationCommandType.BOOLEAN, "sound", "Screech during the rush")
            )
        ) { ctx ->
            val mode = ctx.getString("mode")?.trim()?.lowercase()
            if (!mode.isNullOrEmpty() && (mode == "dm" || mode == "ping" || mode == "all")) {
                settings.setString("mode", mode)
            }
            val kw = ctx.getString("keyword")?.trim()
            if (kw != null && kw.isNotEmpty()) {
                settings.setString("keyword", if (kw.lowercase() == "off") "" else kw)
            }
            val img = ctx.getString("image")?.trim()
            if (img != null && img.isNotEmpty()) {
                settings.setString("image", if (img.lowercase() == "off") "" else img)
            }
            val bu = ctx.getString("buildup")?.trim()?.toIntOrNull()
            if (bu != null) settings.setString("buildup", bu.coerceIn(2, 30).toString())
            val cd = ctx.getString("cooldown")?.trim()?.toIntOrNull()
            if (cd != null) settings.setString("cooldown", cd.coerceIn(0, 600).toString())

            val own = ctx.getBoolOrDefault("own", settings.getString("own", "0") == "1")
            val vib = ctx.getBoolOrDefault("vibrate", settings.getString("vibrate", "1") == "1")
            val snd = ctx.getBoolOrDefault("sound", settings.getString("sound", "0") == "1")
            settings.setString("own", if (own) "1" else "0")
            settings.setString("vibrate", if (vib) "1" else "0")
            settings.setString("sound", if (snd) "1" else "0")

            CommandsAPI.CommandResult(
                "Saved. mode=${settings.getString("mode", "all")}, keyword=${settings.getString("keyword", "").ifBlank { "(none)" }}, " +
                    "buildup=${buildupSec()}s, cooldown=${cooldownSec()}s, own=$own, vibrate=$vib, sound=$snd",
                null, false
            )
        }
    }

    override fun start(context: Context) {
        app = context.applicationContext as? Application
        try { app?.registerActivityLifecycleCallbacks(lifecycle) } catch (e: Throwable) { Log.e(tag, "lifecycle failed", e) }
        try { currentActivity = threadActivity() } catch (e: Throwable) { Log.e(tag, "activity lookup failed", e) }
        try { hookResume() } catch (e: Throwable) { Log.e(tag, "resume hook failed", e) }
        try { hookMessages() } catch (e: Throwable) { Log.e(tag, "hook failed", e) }
        try { registerCommands() } catch (e: Throwable) { Log.e(tag, "commands failed", e) }
    }

    override fun stop(context: Context) {
        patcher.unpatchAll()
        commands.unregisterAll()
        try { app?.unregisterActivityLifecycleCallbacks(lifecycle) } catch (e: Throwable) {}
        mainHandler.post { active?.let { dismiss(it) } }
    }
}

package com.github.yournamehere

import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.aliucord.Utils
import com.aliucord.annotations.AliucordPlugin
import com.aliucord.api.CommandsAPI
import com.aliucord.entities.Plugin
import com.aliucord.patcher.Hook
import com.discord.api.commands.ApplicationCommandType
import org.json.JSONArray
import org.json.JSONObject
import java.lang.ref.WeakReference
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

@AliucordPlugin
class TranslateButtons : Plugin() {

    private val seenFrags = LinkedHashSet<String>()
    private var inputRoot: WeakReference<View>? = null
    private var emojiRef: WeakReference<View>? = null
    private var btnRef: WeakReference<View>? = null
    private var emojiWidth = 0
    private var lastSetup = "never ran"
    private val ui = Handler(Looper.getMainLooper())

    private var msToken = ""
    private var msTokenAt = 0L

    private val cIcon = 0xFFB5BAC1.toInt()
    private val cBlurple = 0xFF5865F2.toInt()
    private val cText = 0xFFDBDEE1.toInt()
    private val cBg = 0xFF313338.toInt()

    private val langNames = linkedMapOf(
        "english" to "en", "german" to "de", "french" to "fr", "spanish" to "es",
        "italian" to "it", "portuguese" to "pt", "russian" to "ru", "japanese" to "ja",
        "korean" to "ko", "chinese" to "zh-CN", "dutch" to "nl", "polish" to "pl",
        "turkish" to "tr", "swedish" to "sv", "arabic" to "ar", "hindi" to "hi",
        "ukrainian" to "uk"
    )

    // ---------- settings ----------
    private fun inputLang(): String = settings.getString("inputLang", "de")
    private fun hideEmoji(): Boolean = settings.getString("hideEmoji", "1") == "1"
    private fun engine(): String = settings.getString("engine", "microsoft")

    private fun resolveLang(input: String): String? {
        val s = input.trim().lowercase()
        if (s.isEmpty()) return null
        val byName = langNames[s]
        if (byName != null) return byName
        if (!Regex("[a-z]{2,3}(-[a-z]{2,4})?").matches(s)) return null
        if (!s.contains("-")) return s
        val p = s.split("-")
        return p[0] + "-" + p[1].uppercase()
    }

    private fun langName(code: String): String {
        for ((k, v) in langNames) {
            if (v == code) return k.replaceFirstChar { it.uppercase() }
        }
        return code
    }

    // ---------- helpers ----------
    private fun call(o: Any?, name: String): Any? {
        if (o == null) return null
        return try { o.javaClass.getMethod(name).invoke(o) } catch (e: Throwable) { null }
    }

    private fun safe(what: String, block: () -> Unit) {
        try { block() } catch (e: Throwable) { Log.e("TranslateButtons", "$what failed", e) }
    }

    private fun dp(ctx: Context, v: Int) = (v * ctx.resources.displayMetrics.density).toInt()

    private fun toast(ctx: Context, msg: String) {
        Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show()
    }

    private fun idName(v: View): String? {
        if (v.id == View.NO_ID) return null
        return try { v.resources.getResourceEntryName(v.id) } catch (e: Throwable) { null }
    }

    private fun walk(v: View, fn: (View) -> Unit) {
        fn(v)
        if (v is ViewGroup) {
            for (i in 0 until v.childCount) walk(v.getChildAt(i), fn)
        }
    }

    private fun copyParams(lp: ViewGroup.LayoutParams?): ViewGroup.LayoutParams? {
        if (lp == null) return null
        return try {
            lp.javaClass.getConstructor(lp.javaClass).newInstance(lp) as ViewGroup.LayoutParams
        } catch (e: Throwable) {
            ViewGroup.LayoutParams(lp.width, lp.height)
        }
    }

    private fun decor(): View? = try {
        Utils.appActivity?.window?.decorView
    } catch (e: Throwable) {
        null
    }

    private fun byId(root: View, name: String): View? {
        val id = Utils.getResId(name, "id")
        return if (id != 0) root.findViewById(id) else null
    }

    // ---------- translation: Google (fallback) ----------
    private fun translateChunk(text: String, to: String): Array<String> {
        val url = "https://translate.googleapis.com/translate_a/single?client=gtx&sl=auto&tl=" +
            URLEncoder.encode(to, "UTF-8") + "&dt=t&q=" + URLEncoder.encode(text, "UTF-8")
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.requestMethod = "GET"
            conn.connectTimeout = 10000
            conn.readTimeout = 15000
            conn.setRequestProperty("User-Agent", "Mozilla/5.0")
            val code = conn.responseCode
            if (code == 429) throw IllegalStateException("Translate API rate limit reached. Try again later.")
            if (code != 200) throw IllegalStateException("Translate failed (HTTP $code).")
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            val root = JSONArray(body)
            val parts = root.getJSONArray(0)
            val sb = StringBuilder()
            for (i in 0 until parts.length()) {
                val p = parts.optJSONArray(i) ?: continue
                sb.append(p.optString(0, ""))
            }
            val src = if (root.length() > 2) root.optString(2, "auto") else "auto"
            return arrayOf(sb.toString(), src)
        } finally {
            conn.disconnect()
        }
    }

    private fun translateLong(text: String, to: String): Array<String> {
        if (text.length <= 1500) return translateChunk(text, to)
        val out = StringBuilder()
        var src = "auto"
        val buf = StringBuilder()
        for (line in text.split("\n")) {
            if (buf.isNotEmpty() && buf.length + line.length + 1 > 1500) {
                val r = translateChunk(buf.toString(), to)
                out.append(r[0])
                src = r[1]
                buf.setLength(0)
            }
            buf.append(line).append('\n')
        }
        if (buf.isNotEmpty()) {
            val r = translateChunk(buf.toString(), to)
            out.append(r[0])
            src = r[1]
        }
        return arrayOf(out.toString().trimEnd('\n'), src)
    }

    // ---------- translation: Microsoft (used for what you type and send) ----------
    private fun msCode(c: String): String = when (c) {
        "zh-CN" -> "zh-Hans"
        "zh-TW" -> "zh-Hant"
        else -> c
    }

    private fun msAuth(force: Boolean): String {
        val now = System.currentTimeMillis()
        if (!force && msToken.isNotEmpty() && now - msTokenAt < 8 * 60 * 1000L) return msToken
        val conn = URL("https://edge.microsoft.com/translate/auth").openConnection() as HttpURLConnection
        try {
            conn.requestMethod = "GET"
            conn.connectTimeout = 10000
            conn.readTimeout = 10000
            conn.setRequestProperty("User-Agent", "Mozilla/5.0")
            val code = conn.responseCode
            if (code != 200) throw IllegalStateException("Microsoft auth failed (HTTP $code).")
            val t = conn.inputStream.bufferedReader().use { it.readText() }.trim()
            if (t.isEmpty()) throw IllegalStateException("Microsoft auth returned nothing.")
            msToken = t
            msTokenAt = now
            return t
        } finally {
            conn.disconnect()
        }
    }

    private fun msTranslate(text: String, to: String, firstTry: Boolean = true): String {
        val token = msAuth(!firstTry)
        val url = "https://api-edge.cognitive.microsofttranslator.com/translate?api-version=3.0&to=" +
            URLEncoder.encode(msCode(to), "UTF-8")
        val body = JSONArray()
        val item = JSONObject()
        item.put("Text", text)
        body.put(item)

        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.requestMethod = "POST"
            conn.connectTimeout = 10000
            conn.readTimeout = 15000
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json")
            conn.setRequestProperty("Authorization", "Bearer $token")
            conn.setRequestProperty("User-Agent", "Mozilla/5.0")
            conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            if (code == 401 && firstTry) return msTranslate(text, to, false)
            if (code == 429) throw IllegalStateException("Microsoft rate limit reached.")
            if (code != 200) throw IllegalStateException("Microsoft translate failed (HTTP $code).")
            val resp = conn.inputStream.bufferedReader().use { it.readText() }
            val arr = JSONArray(resp)
            val tr = arr.getJSONObject(0).getJSONArray("translations")
            val out = tr.getJSONObject(0).getString("text")
            if (out.isBlank()) throw IllegalStateException("Microsoft returned an empty translation.")
            return out
        } finally {
            conn.disconnect()
        }
    }

    // ---------- dark info box ----------
    private fun showInfo(ctx: Context, title: String, text: String) {
        val dlg = Dialog(ctx)
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val root = LinearLayout(ctx)
        root.orientation = LinearLayout.VERTICAL
        val bg = GradientDrawable()
        bg.setColor(cBg)
        bg.cornerRadius = dp(ctx, 14).toFloat()
        root.background = bg
        val pad = dp(ctx, 16)
        root.setPadding(pad, pad, pad, pad)

        val t = TextView(ctx)
        t.text = title
        t.textSize = 18f
        t.setTextColor(cText)
        t.setTypeface(t.typeface, Typeface.BOLD)
        root.addView(t)

        val tv = TextView(ctx)
        tv.text = text
        tv.textSize = 10f
        tv.setTextColor(cText)
        tv.typeface = Typeface.MONOSPACE
        tv.setTextIsSelectable(true)
        val sv = ScrollView(ctx)
        sv.addView(tv)
        root.addView(sv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        val close = TextView(ctx)
        close.text = "Close"
        close.textSize = 14f
        close.setTextColor(Color.WHITE)
        close.setTypeface(close.typeface, Typeface.BOLD)
        close.gravity = Gravity.CENTER
        val cbg = GradientDrawable()
        cbg.setColor(cBlurple)
        cbg.cornerRadius = dp(ctx, 8).toFloat()
        close.background = cbg
        val cp = dp(ctx, 10)
        close.setPadding(cp, cp, cp, cp)
        close.setOnClickListener { dlg.dismiss() }
        val clp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        clp.topMargin = dp(ctx, 8)
        root.addView(close, clp)

        dlg.setContentView(root)
        dlg.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        dlg.show()
        dlg.window?.setLayout(
            (ctx.resources.displayMetrics.widthPixels * 0.92f).toInt(),
            (ctx.resources.displayMetrics.heightPixels * 0.85f).toInt()
        )
    }

    // ---------- the text-bar button ----------
    private fun findEmoji(root: View): View? {
        var byIdMatch: View? = null
        var byDesc: View? = null
        walk(root) { v ->
            if (v is ImageView) {
                val n = idName(v)?.lowercase() ?: ""
                val d = v.contentDescription?.toString()?.lowercase() ?: ""
                if (byIdMatch == null && (n.contains("emoji") || n == "expression_btn")) byIdMatch = v
                if (byDesc == null && (d.contains("emoji") || d.contains("sticker"))) byDesc = v
            }
        }
        return byIdMatch ?: byDesc
    }

    private fun applyEmojiState() {
        val emoji = emojiRef?.get() ?: return
        val btn = btnRef?.get() ?: return
        val hide = hideEmoji()
        val flows = emoji.parent is LinearLayout
        emoji.visibility = if (hide) (if (flows) View.GONE else View.INVISIBLE) else View.VISIBLE
        val shift = if (emojiWidth > 0) emojiWidth else dp(btn.context, 36)
        btn.translationX = if (hide || flows) 0f else -shift.toFloat()
    }

    private fun translateInput(input: EditText) {
        val ctx = input.context
        val text = input.text.toString()
        if (text.isBlank()) {
            toast(ctx, "Type something first")
            return
        }
        val target = inputLang()
        val useMs = engine() != "google"
        Thread {
            try {
                var out: String
                if (useMs) {
                    try {
                        out = msTranslate(text, target)
                    } catch (e: Throwable) {
                        Log.e("TranslateButtons", "microsoft failed, using google", e)
                        out = translateLong(text, target)[0]
                        ui.post { toast(ctx, "Microsoft failed, used Google (may reword)") }
                    }
                } else {
                    out = translateLong(text, target)[0]
                }
                val result = out
                ui.post {
                    input.setText(result)
                    input.setSelection(input.text.length)
                }
            } catch (e: Throwable) {
                ui.post { toast(ctx, e.message ?: "Translation failed") }
            }
        }.start()
    }

    private fun setupInput(root: View) {
        try {
            val emojiNow = byId(root, "expression_btn")
            val existing = root.findViewWithTag<View>("tb_input")
            if (existing != null && existing.isAttachedToWindow) {
                btnRef = WeakReference(existing)
                if (emojiNow != null) emojiRef = WeakReference(emojiNow)
                applyEmojiState()
                lastSetup = "already installed"
                return
            }

            var input = byId(root, "text_input") as? EditText
            if (input == null) {
                var found: EditText? = null
                walk(root) { v -> if (found == null && v is EditText) found = v }
                input = found
            }
            if (input == null) {
                lastSetup = "text input not found"
                return
            }

            val emoji = emojiNow ?: findEmoji(root)
            if (emoji == null) {
                lastSetup = "emoji button not found"
                return
            }
            val parent = emoji.parent as? ViewGroup
            if (parent == null) {
                lastSetup = "emoji button has no parent"
                return
            }
            val iconId = Utils.getResId("ic_locale_24dp", "drawable")
            if (iconId == 0) {
                lastSetup = "ic_locale_24dp drawable missing"
                return
            }

            val ctx = root.context
            val btn = ImageView(ctx)
            btn.tag = "tb_input"
            btn.setImageDrawable(ctx.getDrawable(iconId)?.mutate())
            btn.setColorFilter(cIcon)
            btn.contentDescription = "Translate"
            if (emoji is ImageView) btn.scaleType = emoji.scaleType
            btn.setPadding(emoji.paddingLeft, emoji.paddingTop, emoji.paddingRight, emoji.paddingBottom)
            val bg = emoji.background?.constantState?.newDrawable()
            if (bg != null) btn.background = bg
            val lp = copyParams(emoji.layoutParams)
            if (lp != null) btn.layoutParams = lp
            val target = input
            btn.setOnClickListener { translateInput(target) }

            emojiWidth = emoji.width
            parent.addView(btn, parent.indexOfChild(emoji) + 1)
            inputRoot = WeakReference(root)
            emojiRef = WeakReference(emoji)
            btnRef = WeakReference(btn)
            emoji.addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
                if (hideEmoji() && v.visibility == View.VISIBLE) v.post { applyEmojiState() }
            }
            applyEmojiState()
            lastSetup = "ok"
        } catch (e: Throwable) {
            lastSetup = "threw: ${e.javaClass.simpleName}: ${e.message}"
            Log.e("TranslateButtons", "setupInput failed", e)
        }
    }

    // ---------- debug ----------
    private fun dump(v: View, depth: Int, sb: StringBuilder) {
        if (depth > 8 || sb.length > 14000) return
        sb.append("  ".repeat(depth)).append(v.javaClass.simpleName)
        val n = idName(v)
        if (n != null) sb.append(" #").append(n)
        if (v.visibility != View.VISIBLE) sb.append(" [hidden]")
        val d = v.contentDescription
        if (d != null) sb.append(" desc=\"").append(d.toString().take(20)).append("\"")
        sb.append('\n')
        if (v is ViewGroup) {
            for (i in 0 until v.childCount) dump(v.getChildAt(i), depth + 1, sb)
        }
    }

    private fun buildDump(): String {
        val sb = StringBuilder()
        sb.append("Emoji button found: ").append(emojiRef?.get() != null).append('\n')
        sb.append("Translate button attached: ").append(btnRef?.get()?.isAttachedToWindow == true).append('\n')
        sb.append("Setup status: ").append(lastSetup).append('\n')
        sb.append("Text-bar engine: ").append(engine()).append('\n')
        sb.append("Fragments seen: ").append(seenFrags.joinToString(", ")).append("\n\n")
        val d = decor()
        val live = if (d != null) byId(d, "chat_input_container") else null
        val r = live ?: inputRoot?.get()
        if (r == null) sb.append("Chat input not seen yet. Open a channel first.") else dump(r, 0, sb)
        return sb.toString()
    }

    // ---------- hooks ----------
    private fun hookInput() {
        val m = Class.forName("androidx.fragment.app.Fragment").getDeclaredMethod("onResume")
        patcher.patch(m, Hook { param ->
            try {
                val frag = param.thisObject ?: return@Hook
                val name = frag.javaClass.name
                if (name.contains("Input", true) || name.contains("Chat", true)) seenFrags.add(name.substringAfterLast('.'))
                if (name.endsWith("WidgetChatInput")) {
                    val v = call(frag, "getView") as? View ?: return@Hook
                    v.post { safe("setup input") { setupInput(v) } }
                }
            } catch (e: Throwable) {
                Log.e("TranslateButtons", "input hook failed", e)
            }
        })
    }

    private fun registerCommands() {
        commands.registerCommand(
            "tblang", "Set the language the text-bar button translates to (default German)",
            listOf(Utils.createCommandOption(ApplicationCommandType.STRING, "language", "Code or name, e.g. de, french", required = true))
        ) { ctx ->
            val code = resolveLang(ctx.getRequiredString("language"))
            if (code == null) {
                CommandsAPI.CommandResult("Unknown language. Use a code like de, fr, es, ja or a name like german.", null, false)
            } else {
                settings.setString("inputLang", code)
                CommandsAPI.CommandResult("Text-bar language set to ${langName(code)} ($code).", null, false)
            }
        }

        commands.registerCommand(
            "tbengine", "Pick the engine the text-bar button uses: microsoft or google",
            listOf(Utils.createCommandOption(ApplicationCommandType.STRING, "engine", "microsoft or google", required = true))
        ) { ctx ->
            val e = ctx.getRequiredString("engine").trim().lowercase()
            if (e != "microsoft" && e != "google") {
                CommandsAPI.CommandResult("Use microsoft or google.", null, false)
            } else {
                settings.setString("engine", e)
                CommandsAPI.CommandResult("Text-bar engine set to $e.", null, false)
            }
        }

        commands.registerCommand(
            "tbemoji", "Show or hide the emoji button next to the translate button",
            listOf(Utils.createCommandOption(ApplicationCommandType.BOOLEAN, "show", "Show the emoji button", required = true))
        ) { ctx ->
            val show = ctx.getBoolOrDefault("show", false)
            settings.setString("hideEmoji", if (show) "0" else "1")
            ui.post { applyEmojiState() }
            CommandsAPI.CommandResult(if (show) "Emoji button shown." else "Emoji button hidden.", null, false)
        }

        commands.registerCommand("tbdump", "Debug: dump the chat input layout", emptyList()) { _ ->
            ui.post {
                val ctx: Context? = inputRoot?.get()?.context ?: decor()?.context
                if (ctx != null) showInfo(ctx, "Chat input layout", buildDump())
            }
            CommandsAPI.CommandResult("Opening dump...", null, false)
        }
    }

    private var running = false
    private val poller = object : Runnable {
        override fun run() {
            if (!running) return
            try {
                ensureInput()
            } catch (e: Throwable) {
                Log.e("TranslateButtons", "ensure failed", e)
            }
            ui.postDelayed(this, 1000)
        }
    }

    private fun ensureInput() {
        val b = btnRef?.get()
        val e = emojiRef?.get()
        if (b != null && e != null && b.isAttachedToWindow && e.isAttachedToWindow && b.parent === e.parent) {
            applyEmojiState()
            return
        }
        val root = decor()
        if (root == null) {
            lastSetup = "no activity window"
            return
        }
        if (byId(root, "text_input") == null && byId(root, "expression_btn") == null) {
            lastSetup = "chat input not on screen"
            return
        }
        setupInput(root)
    }

    override fun start(context: Context) {
        running = true
        ui.post(poller)
        safe("input") { hookInput() }
        safe("commands") { registerCommands() }
    }

    override fun stop(context: Context) {
        running = false
        ui.removeCallbacks(poller)
        patcher.unpatchAll()
        commands.unregisterAll()
    }
}

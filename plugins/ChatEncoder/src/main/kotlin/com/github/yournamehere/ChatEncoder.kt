package com.github.yournamehere

import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewParent
import android.view.Window
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.recyclerview.widget.RecyclerView
import com.aliucord.Utils
import com.aliucord.annotations.AliucordPlugin
import com.aliucord.api.CommandsAPI
import com.aliucord.entities.Plugin
import com.aliucord.patcher.Hook
import com.aliucord.patcher.PreHook
import com.aliucord.patcher.after
import com.discord.api.commands.ApplicationCommandType
import com.discord.stores.StoreStream
import com.discord.widgets.chat.list.adapter.WidgetChatListAdapterItemMessage
import com.discord.widgets.chat.list.entries.ChatListEntry
import com.discord.widgets.chat.list.entries.MessageEntry
import org.json.JSONObject
import java.lang.ref.WeakReference
import java.util.Random

@AliucordPlugin
class ChatEncoder : Plugin() {

    private class Enc(
        val id: String,
        val name: String,
        val group: String,
        val prev: String? = null,
        val fn: (String) -> String
    )

    private val ui = Handler(Looper.getMainLooper())
    private val rnd = Random()
    private val limit = 2000
    private var running = false
    private var btnRef: WeakReference<View>? = null
    private var chatRef: WeakReference<RecyclerView>? = null
    private var hookL1 = 0
    private var hookL2 = 0
    private var hookRenderN = 0
    private var hookConfigureOk = false
    private var renderCalls = 0
    private var renderHits = 0
    private var lastNote = "nothing sent yet"
    private var lastToolbar = "not tried yet"
    private var lastRandom = ""
    private val sent = LinkedHashMap<String, String>()
    private val sentNorm = HashMap<String, String>()

    private val cBg = 0xFF313338.toInt()
    private val cText = 0xFFDBDEE1.toInt()
    private val cGray = 0xFF949BA4.toInt()
    private val cIcon = 0xFFB5BAC1.toInt()
    private val cBlurple = 0xFF5865F2.toInt()
    private val cGreen = 0xFF57F287.toInt()

    private val gFonts = "FANCY FONTS"
    private val gSpeak = "SPEAK LIKE..."
    private val gFun = "EMOJI & FUN"
    private val gScripts = "ALPHABETS"
    private val gCodes = "CODES & CIPHERS"
    private val groups = listOf(gFonts, gSpeak, gFun, gScripts, gCodes)

    // ---------- settings ----------
    private fun isOn(): Boolean = settings.getString("on", "0") == "1"
    private fun mode(): String = settings.getString("mode", "random")
    private fun showEnglish(): Boolean = settings.getString("english", "1") == "1"

    private fun modeName(): String {
        val m = mode()
        if (m == "random") return "Random"
        return encs.firstOrNull { it.id == m }?.name ?: "Random"
    }

    // ---------- small helpers ----------
    private fun call(o: Any?, name: String): Any? {
        if (o == null) return null
        return try { o.javaClass.getMethod(name).invoke(o) } catch (e: Throwable) { null }
    }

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

    private fun safe(what: String, block: () -> Unit) {
        try { block() } catch (e: Throwable) { Log.e("ChatEncoder", "$what failed", e) }
    }

    private fun dp(ctx: Context, v: Int): Int = (v * ctx.resources.displayMetrics.density).toInt()

    private fun toastUi(msg: String) {
        ui.post {
            try {
                val c = Utils.appActivity ?: return@post
                Toast.makeText(c, msg, Toast.LENGTH_SHORT).show()
            } catch (e: Throwable) {
            }
        }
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

    private fun byId(root: View, name: String): View? {
        val id = Utils.getResId(name, "id")
        return if (id != 0) root.findViewById(id) else null
    }

    private fun <T> pick(l: List<T>): T = l[rnd.nextInt(l.size)]

    private fun clip(s: String, n: Int): String {
        if (s.length <= n) return s
        var e = n
        if (e > 0 && Character.isHighSurrogate(s[e - 1])) e--
        return s.substring(0, e) + "…"
    }

    private fun norm(s: String): String {
        val sb = StringBuilder()
        for (c in s) if (!c.isWhitespace()) sb.append(c)
        return sb.toString()
    }

    private fun cps(s: String): List<Int> {
        val out = ArrayList<Int>()
        var i = 0
        while (i < s.length) {
            val cp = s.codePointAt(i)
            out.add(cp)
            i += Character.charCount(cp)
        }
        return out
    }

    private fun mapChars(s: String, map: Map<Char, Char>): String {
        val sb = StringBuilder()
        for (ch in s) sb.append(map[ch.lowercaseChar()] ?: ch)
        return sb.toString()
    }

    private fun mapWords(s: String, f: (String) -> String?): String {
        val out = StringBuilder()
        var i = 0
        while (i < s.length) {
            if (s[i].isLetter()) {
                var j = i
                while (j < s.length && (s[j].isLetter() || s[j] == '\'')) j++
                val w = s.substring(i, j)
                out.append(f(w) ?: w)
                i = j
            } else {
                out.append(s[i])
                i++
            }
        }
        return out.toString()
    }

    private fun matchCase(orig: String, rep: String): String {
        if (rep.isEmpty() || orig.isEmpty()) return rep
        if (orig.length > 1 && orig.all { it.isUpperCase() }) return rep.uppercase()
        if (orig[0].isUpperCase()) return rep.substring(0, 1).uppercase() + rep.substring(1)
        return rep
    }

    private fun dictReplace(s: String, dict: Map<String, String>): String =
        mapWords(s) { w ->
            val r = dict[w.lowercase()]
            if (r == null) null else matchCase(w, r)
        }

    // ---------- FANCY FONTS ----------
    private fun mathAlpha(s: String, upper: Int, lower: Int, digit: Int, holes: Map<Char, Int>?): String {
        val sb = StringBuilder()
        for (ch in s) {
            val special = holes?.get(ch)
            if (special != null) sb.appendCodePoint(special)
            else if (ch in 'A'..'Z') sb.appendCodePoint(upper + (ch - 'A'))
            else if (ch in 'a'..'z') sb.appendCodePoint(lower + (ch - 'a'))
            else if (ch in '0'..'9' && digit >= 0) sb.appendCodePoint(digit + (ch - '0'))
            else sb.append(ch)
        }
        return sb.toString()
    }

    private val doubleHoles: Map<Char, Int> by lazy {
        mapOf('C' to 0x2102, 'H' to 0x210D, 'N' to 0x2115, 'P' to 0x2119, 'Q' to 0x211A, 'R' to 0x211D, 'Z' to 0x2124)
    }

    private val smallCapsMap: Map<Char, Char> by lazy {
        mapOf(
            'a' to 'ᴀ', 'b' to 'ʙ', 'c' to 'ᴄ', 'd' to 'ᴅ', 'e' to 'ᴇ', 'f' to 'ꜰ', 'g' to 'ɢ',
            'h' to 'ʜ', 'i' to 'ɪ', 'j' to 'ᴊ', 'k' to 'ᴋ', 'l' to 'ʟ', 'm' to 'ᴍ', 'n' to 'ɴ',
            'o' to 'ᴏ', 'p' to 'ᴘ', 'q' to 'ǫ', 'r' to 'ʀ', 's' to 'ꜱ', 't' to 'ᴛ', 'u' to 'ᴜ',
            'v' to 'ᴠ', 'w' to 'ᴡ', 'x' to 'x', 'y' to 'ʏ', 'z' to 'ᴢ'
        )
    }

    private val tinyMap: Map<Char, Char> by lazy {
        mapOf(
            'a' to 'ᵃ', 'b' to 'ᵇ', 'c' to 'ᶜ', 'd' to 'ᵈ', 'e' to 'ᵉ', 'f' to 'ᶠ', 'g' to 'ᵍ',
            'h' to 'ʰ', 'i' to 'ⁱ', 'j' to 'ʲ', 'k' to 'ᵏ', 'l' to 'ˡ', 'm' to 'ᵐ', 'n' to 'ⁿ',
            'o' to 'ᵒ', 'p' to 'ᵖ', 'q' to 'ᑫ', 'r' to 'ʳ', 's' to 'ˢ', 't' to 'ᵗ', 'u' to 'ᵘ',
            'v' to 'ᵛ', 'w' to 'ʷ', 'x' to 'ˣ', 'y' to 'ʸ', 'z' to 'ᶻ',
            '0' to '⁰', '1' to '¹', '2' to '²', '3' to '³', '4' to '⁴', '5' to '⁵', '6' to '⁶',
            '7' to '⁷', '8' to '⁸', '9' to '⁹'
        )
    }

    private val animeMap: Map<Char, Char> by lazy {
        mapOf(
            'a' to 'ﾑ', 'b' to '乃', 'c' to 'ᄃ', 'd' to 'り', 'e' to '乇', 'f' to 'ｷ', 'g' to 'ム',
            'h' to 'ん', 'i' to 'ﾉ', 'j' to 'ﾌ', 'k' to 'ズ', 'l' to 'ﾚ', 'm' to 'ﾶ', 'n' to '刀',
            'o' to 'の', 'p' to 'ｱ', 'q' to 'ゐ', 'r' to '尺', 's' to '丂', 't' to 'ｲ', 'u' to 'ひ',
            'v' to '√', 'w' to 'W', 'x' to 'ﾒ', 'y' to 'ﾘ', 'z' to '乙'
        )
    }

    private val chunkyMap: Map<Char, Char> by lazy {
        mapOf(
            'a' to 'ᗩ', 'b' to 'ᗷ', 'c' to 'ᑕ', 'd' to 'ᗪ', 'e' to 'ᗴ', 'f' to 'ᖴ', 'g' to 'Ǥ',
            'h' to 'ᕼ', 'i' to 'ᓰ', 'j' to 'ᒚ', 'k' to 'ᛕ', 'l' to 'ᒪ', 'm' to 'ᗰ', 'n' to 'ᑎ',
            'o' to 'ᗝ', 'p' to 'ᑭ', 'q' to 'ᑫ', 'r' to 'ᖇ', 's' to 'Տ', 't' to 'Ͳ', 'u' to 'ᑌ',
            'v' to 'ᐯ', 'w' to 'ᗯ', 'x' to '᙭', 'y' to 'Ƴ', 'z' to 'ᘔ'
        )
    }

    private val currencyMap: Map<Char, Char> by lazy {
        mapOf(
            'a' to '₳', 'b' to '฿', 'c' to '₵', 'd' to 'Đ', 'e' to 'Ɇ', 'f' to '₣', 'g' to '₲',
            'h' to 'Ⱨ', 'i' to 'ł', 'j' to 'J', 'k' to '₭', 'l' to 'Ⱡ', 'm' to '₥', 'n' to '₦',
            'o' to 'Ø', 'p' to '₱', 'q' to 'Q', 'r' to 'Ɽ', 's' to '₴', 't' to '₮', 'u' to 'Ʉ',
            'v' to 'V', 'w' to '₩', 'x' to 'Ӿ', 'y' to 'Ɏ', 'z' to 'Ⱬ'
        )
    }

    private fun circled(s: String): String {
        val sb = StringBuilder()
        for (ch in s) {
            if (ch in 'a'..'z') sb.append((0x24D0 + (ch - 'a')).toChar())
            else if (ch in 'A'..'Z') sb.append((0x24B6 + (ch - 'A')).toChar())
            else if (ch in '1'..'9') sb.append((0x2460 + (ch - '1')).toChar())
            else if (ch == '0') sb.append('\u24EA')
            else sb.append(ch)
        }
        return sb.toString()
    }

    private fun boxed(s: String): String {
        val sb = StringBuilder()
        for (ch in s) {
            val l = ch.lowercaseChar()
            if (l in 'a'..'z') sb.appendCodePoint(0x1F130 + (l - 'a')) else sb.append(ch)
        }
        return sb.toString()
    }

    private fun parenthesized(s: String): String {
        val sb = StringBuilder()
        for (ch in s) {
            val l = ch.lowercaseChar()
            if (l in 'a'..'z') sb.append((0x249C + (l - 'a')).toChar()) else sb.append(ch)
        }
        return sb.toString()
    }

    private fun combining(s: String, mark: Char): String {
        val sb = StringBuilder()
        for (ch in s) {
            sb.append(ch)
            if (!ch.isWhitespace()) sb.append(mark)
        }
        return sb.toString()
    }

    private fun fullwidth(s: String): String {
        val sb = StringBuilder()
        for (ch in s) {
            val code = ch.code
            if (code in 0x21..0x7E) sb.append((code + 0xFEE0).toChar())
            else if (ch == ' ') sb.append('\u3000')
            else sb.append(ch)
        }
        return sb.toString()
    }

    private val flipMap: Map<Char, Char> by lazy {
        mapOf(
            'a' to 'ɐ', 'b' to 'q', 'c' to 'ɔ', 'd' to 'p', 'e' to 'ǝ', 'f' to 'ɟ', 'g' to 'ƃ',
            'h' to 'ɥ', 'i' to 'ᴉ', 'j' to 'ɾ', 'k' to 'ʞ', 'l' to 'l', 'm' to 'ɯ', 'n' to 'u',
            'o' to 'o', 'p' to 'd', 'q' to 'b', 'r' to 'ɹ', 's' to 's', 't' to 'ʇ', 'u' to 'n',
            'v' to 'ʌ', 'w' to 'ʍ', 'x' to 'x', 'y' to 'ʎ', 'z' to 'z',
            'A' to '∀', 'B' to 'ᗺ', 'C' to 'Ɔ', 'D' to 'ᗡ', 'E' to 'Ǝ', 'F' to 'Ⅎ', 'G' to '⅁',
            'H' to 'H', 'I' to 'I', 'J' to 'ſ', 'K' to '⋊', 'L' to '˥', 'M' to 'W', 'N' to 'N',
            'O' to 'O', 'P' to 'Ԁ', 'Q' to 'Ό', 'R' to 'ᴚ', 'S' to 'S', 'T' to '⊥', 'U' to '∩',
            'V' to 'Λ', 'W' to 'M', 'X' to 'X', 'Y' to '⅄', 'Z' to 'Z',
            '0' to '0', '1' to 'Ɩ', '2' to 'ᄅ', '3' to 'Ɛ', '4' to 'ㄣ', '5' to 'ϛ', '6' to '9',
            '7' to 'ㄥ', '8' to '8', '9' to '6',
            '.' to '˙', ',' to '\'', '\'' to ',', '!' to '¡', '?' to '¿', '(' to ')', ')' to '(',
            '[' to ']', ']' to '[', '{' to '}', '}' to '{', '<' to '>', '>' to '<', '&' to '⅋',
            '_' to '‾', ';' to '؛'
        )
    }

    private fun upsideDown(s: String): String {
        val sb = StringBuilder()
        for (c in s) sb.append(flipMap[c] ?: c)
        return sb.reverse().toString()
    }

    private fun backwards(s: String): String = StringBuilder(s).reverse().toString()

    private fun zalgo(s: String): String {
        val sb = StringBuilder()
        for (ch in s) {
            sb.append(ch)
            if (ch.isLetterOrDigit()) {
                val n = 1 + rnd.nextInt(3)
                for (k in 0 until n) sb.append((0x0300 + rnd.nextInt(0x70)).toChar())
            }
        }
        return sb.toString()
    }

    private fun spaced(s: String): String {
        val sb = StringBuilder()
        for (ch in s) {
            if (ch == ' ') sb.append("   ") else {
                sb.append(ch)
                sb.append(' ')
            }
        }
        return sb.toString().trimEnd()
    }

    // ---------- SPEAK LIKE ----------
    private val pirateDict: Map<String, String> by lazy {
        mapOf(
            "you" to "ye", "your" to "yer", "you're" to "ye be", "my" to "me", "the" to "th'",
            "is" to "be", "are" to "be", "am" to "be", "hello" to "ahoy", "hi" to "ahoy", "hey" to "ahoy",
            "friend" to "matey", "friends" to "mateys", "bro" to "matey", "man" to "matey", "dude" to "matey",
            "yes" to "aye", "yeah" to "aye", "no" to "nay", "stop" to "avast", "money" to "doubloons",
            "food" to "grub", "drink" to "grog", "very" to "mighty", "girl" to "lass", "boy" to "lad",
            "wow" to "blimey", "what" to "wot", "for" to "fer", "of" to "o'", "to" to "t'", "with" to "wit'",
            "and" to "an'", "lol" to "yarr har har", "ship" to "vessel", "gold" to "treasure"
        )
    }

    private fun pirate(s: String): String =
        dictReplace(s, pirateDict) + pick(listOf(" Arrr!", " Yarr!", " Shiver me timbers!", " Yo ho ho!"))

    private val shakeDict: Map<String, String> by lazy {
        mapOf(
            "you" to "thou", "your" to "thy", "yours" to "thine", "are" to "art", "hello" to "hail",
            "hi" to "hail", "hey" to "hail", "yes" to "aye", "no" to "nay", "my" to "mine",
            "do" to "doth", "does" to "doth", "have" to "hast", "has" to "hath", "why" to "wherefore",
            "where" to "whence", "really" to "verily", "very" to "most", "please" to "prithee",
            "thanks" to "gramercy", "stop" to "hold", "good" to "gentle", "bad" to "foul",
            "sorry" to "alas", "wow" to "zounds", "dude" to "good sir", "bro" to "good sir",
            "friend" to "companion", "lol" to "hark, a jest", "it" to "'t", "okay" to "so be it"
        )
    }

    private fun shakespeare(s: String): String =
        dictReplace(s, shakeDict) + pick(listOf(", forsooth.", ", good sir.", ", prithee.", ", verily."))

    private fun mocking(s: String): String {
        val sb = StringBuilder()
        var up = false
        for (ch in s) {
            if (ch.isLetter()) {
                sb.append(if (up) ch.uppercaseChar() else ch.lowercaseChar())
                up = !up
            } else {
                sb.append(ch)
            }
        }
        return sb.toString()
    }

    private fun doge(s: String): String =
        s.lowercase() + " " + pick(listOf("wow", "such text", "much language", "very speak", "so cool", "amaze"))

    private fun robot(s: String): String = "BEEP BOOP. " + s.uppercase() + ". END OF TRANSMISSION."

    private fun animalWords(s: String, words: List<String>): String =
        mapWords(s) { w -> matchCase(w, words[(w.length - 1).coerceAtLeast(0) % words.size]) }

    private fun cat(s: String): String = animalWords(s, listOf("mew", "meow", "mrrp", "mrow", "purrr", "meeeow"))

    private fun dog(s: String): String = animalWords(s, listOf("woof", "bork", "arf", "bark", "ruff", "borf"))

    private fun caveman(s: String): String {
        val stop = listOf("the", "a", "an", "is", "are", "am", "of", "to", "and")
        val parts = s.split(" ").filter { it.lowercase() !in stop }
        return parts.joinToString(" ").uppercase() + " UGH."
    }

    private fun shout(s: String): String = s.uppercase() + "!!!"

    private fun whisper(s: String): String = "*whispers* " + s.lowercase() + "..."

    private fun drunk(s: String): String {
        val sb = StringBuilder()
        for (ch in s) {
            sb.append(ch)
            if ("aeiouAEIOU".indexOf(ch) >= 0 && rnd.nextInt(3) == 0) {
                val n = 1 + rnd.nextInt(3)
                for (k in 0 until n) sb.append(ch)
            } else if (ch == ' ' && rnd.nextInt(6) == 0) {
                sb.append("*hic* ")
            }
        }
        return sb.toString()
    }

    private fun uwu(s: String): String {
        val sb = StringBuilder()
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == 'r' || c == 'l') {
                sb.append('w')
            } else if (c == 'R' || c == 'L') {
                sb.append('W')
            } else if (c == 'n' || c == 'N') {
                sb.append(c)
                if (i + 1 < s.length && "aeiouAEIOU".indexOf(s[i + 1]) >= 0) sb.append(if (c == 'n') 'y' else 'Y')
            } else {
                sb.append(c)
            }
            i++
        }
        return sb.toString() + " " + pick(listOf("UwU", "OwO", ">w<", "^w^", ":3", "nya~", "(´• ω •`)"))
    }

    // ---------- EMOJI & FUN ----------
    private val emojiDict: Map<String, String> by lazy {
        mapOf(
            "love" to "❤️", "heart" to "❤️", "happy" to "😄", "sad" to "😢", "angry" to "😡", "mad" to "😡",
            "fire" to "🔥", "hot" to "🥵", "cold" to "🥶", "cool" to "😎", "pizza" to "🍕", "food" to "🍔",
            "burger" to "🍔", "drink" to "🥤", "coffee" to "☕", "beer" to "🍺", "cake" to "🎂",
            "dog" to "🐶", "cat" to "🐱", "fish" to "🐟", "bird" to "🐦", "sun" to "☀️", "moon" to "🌙",
            "star" to "⭐", "rain" to "🌧️", "snow" to "❄️", "water" to "💧", "tree" to "🌳",
            "flower" to "🌸", "money" to "💰", "car" to "🚗", "plane" to "✈️", "train" to "🚆",
            "home" to "🏠", "house" to "🏠", "school" to "🏫", "game" to "🎮", "music" to "🎵",
            "song" to "🎶", "phone" to "📱", "computer" to "💻", "book" to "📖", "time" to "⏰",
            "sleep" to "😴", "tired" to "😴", "lol" to "😂", "lmao" to "😂", "laugh" to "😂", "cry" to "😭",
            "kiss" to "😘", "yes" to "✅", "no" to "❌", "ok" to "👌", "okay" to "👌", "good" to "👍",
            "bad" to "👎", "wow" to "😮", "think" to "🤔", "idea" to "💡", "ghost" to "👻",
            "skull" to "💀", "dead" to "💀", "devil" to "😈", "angel" to "😇", "party" to "🎉",
            "gift" to "🎁", "king" to "👑", "queen" to "👸", "eyes" to "👀", "look" to "👀",
            "strong" to "💪", "run" to "🏃", "win" to "🏆", "bomb" to "💣", "rocket" to "🚀",
            "robot" to "🤖", "alien" to "👽", "poop" to "💩", "hi" to "👋", "hello" to "👋",
            "hey" to "👋", "bye" to "👋", "sorry" to "🙏", "please" to "🙏", "thanks" to "🙏",
            "friend" to "🤝", "sword" to "⚔️", "sus" to "🤨"
        )
    }

    private fun emojify(s: String): String =
        mapWords(s) { w ->
            val l = w.lowercase()
            emojiDict[l] ?: (if (l.endsWith("s") && l.length > 2) emojiDict[l.substring(0, l.length - 1)] else null)
        }

    private fun clap(s: String): String = s.trim().replace(" ", " 👏 ")

    private fun sparkle(s: String): String = "✨ " + s.trim().replace(" ", " ✨ ") + " ✨"

    private fun hearts(s: String): String = s.trim().replace(" ", " 💖 ")

    private fun kawaii(s: String): String = "✧･ﾟ: *✧･ﾟ:* " + s.trim() + " *:･ﾟ✧*:･ﾟ✧"

    private val stormPool = listOf("✨", "🔥", "💀", "😂", "🥺", "😎", "🤩", "👀", "💯", "🎉", "🌈", "🍕", "🐸", "👻", "💖", "⚡")

    private fun storm(s: String): String {
        val out = StringBuilder()
        var i = 0
        while (i < s.length) {
            if (s[i].isLetterOrDigit()) {
                var j = i
                while (j < s.length && (s[j].isLetterOrDigit() || s[j] == '\'')) j++
                out.append(s.substring(i, j)).append(' ').append(pick(stormPool))
                i = j
            } else {
                out.append(s[i])
                i++
            }
        }
        return out.toString()
    }

    private fun tiles(s: String): String {
        val sb = StringBuilder()
        for (ch in s) {
            val l = ch.lowercaseChar()
            if (l in 'a'..'z') {
                sb.appendCodePoint(0x1F1E6 + (l - 'a'))
                sb.append(' ')
            } else if (ch == ' ') {
                sb.append("  ")
            } else {
                sb.append(ch)
            }
        }
        return sb.toString().trimEnd()
    }

    private fun stutter(s: String): String =
        mapWords(s) { w ->
            if (w.length >= 3 && rnd.nextInt(2) == 0) "${w[0]}-${w[0].lowercaseChar()}-$w" else null
        }

    private val fontRows: Map<Char, List<String>> by lazy {
        mapOf(
            'A' to listOf(" X ", "X X", "XXX", "X X", "X X"),
            'B' to listOf("XX ", "X X", "XX ", "X X", "XX "),
            'C' to listOf(" XX", "X  ", "X  ", "X  ", " XX"),
            'D' to listOf("XX ", "X X", "X X", "X X", "XX "),
            'E' to listOf("XXX", "X  ", "XX ", "X  ", "XXX"),
            'F' to listOf("XXX", "X  ", "XX ", "X  ", "X  "),
            'G' to listOf(" XX", "X  ", "X X", "X X", " XX"),
            'H' to listOf("X X", "X X", "XXX", "X X", "X X"),
            'I' to listOf("XXX", " X ", " X ", " X ", "XXX"),
            'J' to listOf("  X", "  X", "  X", "X X", " X "),
            'K' to listOf("X X", "X X", "XX ", "X X", "X X"),
            'L' to listOf("X  ", "X  ", "X  ", "X  ", "XXX"),
            'M' to listOf("X X", "XXX", "XXX", "X X", "X X"),
            'N' to listOf("XX ", "X X", "X X", "X X", "X X"),
            'O' to listOf(" X ", "X X", "X X", "X X", " X "),
            'P' to listOf("XX ", "X X", "XX ", "X  ", "X  "),
            'Q' to listOf(" X ", "X X", "X X", "XXX", " XX"),
            'R' to listOf("XX ", "X X", "XX ", "X X", "X X"),
            'S' to listOf(" XX", "X  ", " X ", "  X", "XX "),
            'T' to listOf("XXX", " X ", " X ", " X ", " X "),
            'U' to listOf("X X", "X X", "X X", "X X", "XXX"),
            'V' to listOf("X X", "X X", "X X", "X X", " X "),
            'W' to listOf("X X", "X X", "XXX", "XXX", "X X"),
            'X' to listOf("X X", "X X", " X ", "X X", "X X"),
            'Y' to listOf("X X", "X X", " X ", " X ", " X "),
            'Z' to listOf("XXX", "  X", " X ", "X  ", "XXX"),
            '0' to listOf("XXX", "X X", "X X", "X X", "XXX"),
            '1' to listOf(" X ", "XX ", " X ", " X ", "XXX"),
            '2' to listOf("XX ", "  X", " X ", "X  ", "XXX"),
            '3' to listOf("XX ", "  X", " X ", "  X", "XX "),
            '4' to listOf("X X", "X X", "XXX", "  X", "  X"),
            '5' to listOf("XXX", "X  ", "XX ", "  X", "XX "),
            '6' to listOf(" XX", "X  ", "XXX", "X X", "XXX"),
            '7' to listOf("XXX", "  X", " X ", " X ", " X "),
            '8' to listOf("XXX", "X X", "XXX", "X X", "XXX"),
            '9' to listOf("XXX", "X X", "XXX", "  X", "XX "),
            '!' to listOf(" X ", " X ", " X ", "   ", " X "),
            '?' to listOf("XX ", "  X", " X ", "   ", " X "),
            '.' to listOf("   ", "   ", "   ", "   ", " X ")
        )
    }

    private fun banner(s: String): String {
        val chars = ArrayList<Char>()
        for (ch in s.uppercase()) {
            if (fontRows.containsKey(ch) || ch == ' ') chars.add(ch)
        }
        if (chars.isEmpty()) return s
        val sb = StringBuilder("```\n")
        var i = 0
        var first = true
        while (i < chars.size) {
            val chunk = chars.subList(i, minOf(i + 7, chars.size))
            val block = StringBuilder()
            for (r in 0 until 5) {
                val line = StringBuilder()
                for (c in chunk) {
                    val rows = if (c == ' ') null else fontRows[c]
                    val cells = rows?.get(r) ?: "   "
                    for (x in cells) line.append(if (x == 'X') '█' else ' ')
                    line.append(' ')
                }
                block.append(line.toString().trimEnd()).append('\n')
            }
            if (!first && sb.length + block.length + 8 > limit - 20) break
            if (!first) sb.append('\n')
            sb.append(block)
            first = false
            i += chunk.size
        }
        sb.append("```")
        return sb.toString()
    }

    // ---------- ALPHABETS ----------
    private val brailleLetters = "⠁⠃⠉⠙⠑⠋⠛⠓⠊⠚⠅⠇⠍⠝⠕⠏⠟⠗⠎⠞⠥⠧⠺⠭⠽⠵"

    private fun braille(s: String): String {
        val sb = StringBuilder()
        var inNum = false
        for (ch in s) {
            val lower = ch.lowercaseChar()
            if (lower in 'a'..'z') {
                inNum = false
                if (ch.isUpperCase()) sb.append('⠠')
                sb.append(brailleLetters[lower - 'a'])
            } else if (ch in '0'..'9') {
                if (!inNum) {
                    sb.append('⠼')
                    inNum = true
                }
                val d = if (ch == '0') 9 else ch - '1'
                sb.append(brailleLetters[d])
            } else {
                inNum = false
                val p = when (ch) {
                    '.' -> '⠲'
                    ',' -> '⠂'
                    ';' -> '⠆'
                    ':' -> '⠒'
                    '!' -> '⠖'
                    '?' -> '⠦'
                    '\'' -> '⠄'
                    '-' -> '⠤'
                    '(' -> '⠶'
                    ')' -> '⠶'
                    else -> ch
                }
                sb.append(p)
            }
        }
        return sb.toString()
    }

    private val runeLetters = "ᚨᛒᚲᛞᛖᚠᚷᚺᛁᛃᚲᛚᛗᚾᛟᛈᚲᚱᛊᛏᚢᚡᚹᚲᛃᛉ"

    private fun runes(s: String): String {
        val sb = StringBuilder()
        for (ch in s) {
            val l = ch.lowercaseChar()
            val idx = l - 'a'
            if (l in 'a'..'z' && idx < runeLetters.length) sb.append(runeLetters[idx]) else sb.append(ch)
        }
        return sb.toString()
    }

    // ---------- CODES & CIPHERS ----------
    private val morse: Map<Char, String> by lazy {
        mapOf(
            'a' to ".-", 'b' to "-...", 'c' to "-.-.", 'd' to "-..", 'e' to ".", 'f' to "..-.",
            'g' to "--.", 'h' to "....", 'i' to "..", 'j' to ".---", 'k' to "-.-", 'l' to ".-..",
            'm' to "--", 'n' to "-.", 'o' to "---", 'p' to ".--.", 'q' to "--.-", 'r' to ".-.",
            's' to "...", 't' to "-", 'u' to "..-", 'v' to "...-", 'w' to ".--", 'x' to "-..-",
            'y' to "-.--", 'z' to "--..",
            '0' to "-----", '1' to ".----", '2' to "..---", '3' to "...--", '4' to "....-",
            '5' to ".....", '6' to "-....", '7' to "--...", '8' to "---..", '9' to "----.",
            '.' to ".-.-.-", ',' to "--..--", '?' to "..--..", '\'' to ".----.", '!' to "-.-.--",
            '/' to "-..-.", '(' to "-.--.", ')' to "-.--.-", '&' to ".-...", ':' to "---...",
            ';' to "-.-.-.", '=' to "-...-", '+' to ".-.-.", '-' to "-....-", '_' to "..--.-",
            '"' to ".-..-.", '@' to ".--.-."
        )
    }

    private fun morseEnc(s: String): String {
        val parts = ArrayList<String>()
        for (ch in s) {
            if (ch == ' ') {
                parts.add("/")
            } else {
                val m = morse[ch.lowercaseChar()]
                parts.add(m ?: ch.toString())
            }
        }
        return parts.joinToString(" ")
    }

    private fun binaryEnc(s: String): String =
        s.toByteArray(Charsets.UTF_8).joinToString(" ") { Integer.toBinaryString(it.toInt() and 0xFF).padStart(8, '0') }

    private fun hexEnc(s: String): String =
        s.toByteArray(Charsets.UTF_8).joinToString(" ") { "%02X".format(it.toInt() and 0xFF) }

    private fun octalEnc(s: String): String =
        s.toByteArray(Charsets.UTF_8).joinToString(" ") { Integer.toOctalString(it.toInt() and 0xFF).padStart(3, '0') }

    private fun decimalEnc(s: String): String = cps(s).joinToString(" ") { it.toString() }

    private fun b64Enc(s: String): String =
        Base64.encodeToString(s.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)

    private fun rot13(s: String): String {
        val sb = StringBuilder()
        for (c in s) {
            if (c in 'a'..'z') sb.append('a' + (c - 'a' + 13) % 26)
            else if (c in 'A'..'Z') sb.append('A' + (c - 'A' + 13) % 26)
            else sb.append(c)
        }
        return sb.toString()
    }

    private fun atbash(s: String): String {
        val sb = StringBuilder()
        for (c in s) {
            if (c in 'a'..'z') sb.append('z' - (c - 'a'))
            else if (c in 'A'..'Z') sb.append('Z' - (c - 'A'))
            else sb.append(c)
        }
        return sb.toString()
    }

    private fun leet(s: String): String {
        val sb = StringBuilder()
        for (c in s) {
            val r = when (c.lowercaseChar()) {
                'a' -> '4'
                'e' -> '3'
                'i' -> '1'
                'o' -> '0'
                's' -> '5'
                't' -> '7'
                'b' -> '8'
                'g' -> '9'
                'z' -> '2'
                else -> c
            }
            sb.append(r)
        }
        return sb.toString()
    }

    private fun pigWord(w: String): String {
        val vowels = "aeiouAEIOU"
        if (w.isEmpty()) return w
        if (vowels.indexOf(w[0]) >= 0) return w + "way"
        var k = 0
        while (k < w.length && vowels.indexOf(w[k]) < 0) k++
        if (k >= w.length) return w + "ay"
        return w.substring(k) + w.substring(0, k) + "ay"
    }

    private fun pigLatin(s: String): String = mapWords(s) { pigWord(it) }

    private val nato = listOf(
        "Alfa", "Bravo", "Charlie", "Delta", "Echo", "Foxtrot", "Golf", "Hotel", "India", "Juliett",
        "Kilo", "Lima", "Mike", "November", "Oscar", "Papa", "Quebec", "Romeo", "Sierra", "Tango",
        "Uniform", "Victor", "Whiskey", "Xray", "Yankee", "Zulu"
    )
    private val digitWords = listOf("Zero", "One", "Two", "Three", "Four", "Five", "Six", "Seven", "Eight", "Nine")

    private fun natoEnc(s: String): String {
        val parts = ArrayList<String>()
        for (ch in s) {
            val l = ch.lowercaseChar()
            if (l in 'a'..'z') parts.add(nato[l - 'a'])
            else if (ch in '0'..'9') parts.add(digitWords[ch - '0'])
            else if (ch == ' ') parts.add("/")
            else parts.add(ch.toString())
        }
        return parts.joinToString(" ")
    }

    // ---------- the list ----------
    private val encs: List<Enc> by lazy {
        listOf(
            Enc("gothic", "Gothic", gFonts) { mathAlpha(it, 0x1D56C, 0x1D586, -1, null) },
            Enc("script", "Cursive script", gFonts) { mathAlpha(it, 0x1D4D0, 0x1D4EA, -1, null) },
            Enc("double", "Double-struck", gFonts) { mathAlpha(it, 0x1D538, 0x1D552, 0x1D7D8, doubleHoles) },
            Enc("mono", "Monospace", gFonts) { mathAlpha(it, 0x1D670, 0x1D68A, 0x1D7F6, null) },
            Enc("boldsans", "Bold sans", gFonts) { mathAlpha(it, 0x1D5D4, 0x1D5EE, 0x1D7EC, null) },
            Enc("bolditalic", "Bold italic", gFonts) { mathAlpha(it, 0x1D468, 0x1D482, -1, null) },
            Enc("smallcaps", "Small caps", gFonts) { mapChars(it, smallCapsMap) },
            Enc("tiny", "Tiny superscript", gFonts) { mapChars(it, tinyMap) },
            Enc("bubbles", "Bubble letters", gFonts) { circled(it) },
            Enc("boxed", "Boxed letters", gFonts) { boxed(it) },
            Enc("paren", "Parenthesized", gFonts) { parenthesized(it) },
            Enc("strike", "Strikethrough", gFonts) { combining(it, '\u0336') },
            Enc("underline", "Underlined", gFonts) { combining(it, '\u0332') },
            Enc("fullwidth", "Fullwidth", gFonts) { fullwidth(it) },
            Enc("upside", "Upside down", gFonts) { upsideDown(it) },
            Enc("backwards", "Backwards", gFonts) { backwards(it) },
            Enc("zalgo", "Zalgo (cursed)", gFonts) { zalgo(it) },
            Enc("spaced", "Spaced out", gFonts) { spaced(it) },
            Enc("anime", "Anime katakana", gFonts) { mapChars(it, animeMap) },
            Enc("chunky", "Chunky", gFonts) { mapChars(it, chunkyMap) },
            Enc("currency", "Currency", gFonts) { mapChars(it, currencyMap) },

            Enc("uwu", "UwU speak", gSpeak) { uwu(it) },
            Enc("pirate", "Pirate", gSpeak) { pirate(it) },
            Enc("shakespeare", "Shakespeare", gSpeak) { shakespeare(it) },
            Enc("mocking", "mOcKiNg", gSpeak) { mocking(it) },
            Enc("doge", "Doge", gSpeak) { doge(it) },
            Enc("robot", "Robot", gSpeak) { robot(it) },
            Enc("cat", "Cat", gSpeak) { cat(it) },
            Enc("dog", "Dog", gSpeak) { dog(it) },
            Enc("caveman", "Caveman", gSpeak) { caveman(it) },
            Enc("shout", "SHOUTING", gSpeak) { shout(it) },
            Enc("whisper", "Whisper", gSpeak) { whisper(it) },
            Enc("drunk", "Drunk", gSpeak) { drunk(it) },

            Enc("emojify", "Emojify (words become emoji)", gFun) { emojify(it) },
            Enc("clap", "Clap 👏 back", gFun) { clap(it) },
            Enc("sparkle", "Sparkle", gFun) { sparkle(it) },
            Enc("kawaii", "Kawaii", gFun) { kawaii(it) },
            Enc("hearts", "Hearts", gFun) { hearts(it) },
            Enc("storm", "Emoji storm", gFun) { storm(it) },
            Enc("tiles", "Letter tiles", gFun) { tiles(it) },
            Enc("stutter", "Stutter", gFun) { stutter(it) },
            Enc("banner", "Block banner (big letters)", gFun, "big pixel letters in a code block") { banner(it) },

            Enc("braille", "Braille", gScripts) { braille(it) },
            Enc("runes", "Runes", gScripts) { runes(it) },

            Enc("morse", "Morse code", gCodes) { morseEnc(it) },
            Enc("binary", "Binary", gCodes) { binaryEnc(it) },
            Enc("hex", "Hexadecimal", gCodes) { hexEnc(it) },
            Enc("octal", "Octal", gCodes) { octalEnc(it) },
            Enc("decimal", "Decimal codes", gCodes) { decimalEnc(it) },
            Enc("base64", "Base64", gCodes) { b64Enc(it) },
            Enc("rot13", "ROT13", gCodes) { rot13(it) },
            Enc("atbash", "Atbash cipher", gCodes) { atbash(it) },
            Enc("leet", "1337 speak", gCodes) { leet(it) },
            Enc("piglatin", "Pig Latin", gCodes) { pigLatin(it) },
            Enc("nato", "NATO alphabet", gCodes) { natoEnc(it) }
        )
    }

    // ---------- encoding a whole message (mentions, emoji and links are left alone) ----------
    private fun at(text: String, i: Int, p: String): Boolean =
        text.length >= i + p.length && text.substring(i, i + p.length) == p

    private fun isToken(text: String, i: Int): Boolean =
        at(text, i, "<@") || at(text, i, "<#") || at(text, i, "<:") ||
            at(text, i, "<a:") || at(text, i, "<t:") || at(text, i, "</")

    private fun encodeText(text: String, fn: (String) -> String): String {
        val out = StringBuilder()
        val plain = StringBuilder()
        val n = text.length
        var i = 0
        while (i < n) {
            val c = text[i]
            if (c == '\n') {
                if (plain.isNotEmpty()) {
                    out.append(fn(plain.toString()))
                    plain.setLength(0)
                }
                out.append('\n')
                i++
                continue
            }
            var keepEnd = -1
            if (c == '<') {
                val end = text.indexOf('>', i)
                if (end > i && end - i < 80 && isToken(text, i)) keepEnd = end + 1
            }
            if (keepEnd < 0 && (at(text, i, "http://") || at(text, i, "https://"))) {
                var j = i
                while (j < n && !text[j].isWhitespace()) j++
                keepEnd = j
            }
            if (keepEnd > 0) {
                if (plain.isNotEmpty()) {
                    out.append(fn(plain.toString()))
                    plain.setLength(0)
                }
                out.append(text, i, keepEnd)
                i = keepEnd
                continue
            }
            plain.append(c)
            i++
        }
        if (plain.isNotEmpty()) out.append(fn(plain.toString()))
        return out.toString()
    }

    // returns the encoded text, or null when nothing should change
    private fun produce(text: String): String? {
        if (text.isBlank()) return null
        if (sentNorm.containsKey(norm(text))) return null
        val m = mode()
        var out: String? = null
        var used = ""
        if (m != "random") {
            val e = encs.firstOrNull { it.id == m }
            if (e != null) {
                out = encodeText(text, e.fn)
                used = e.name
            }
        }
        if (out == null) {
            val list = ArrayList<Enc>(encs)
            java.util.Collections.shuffle(list, rnd)
            if (list.size > 1 && list[0].id == lastRandom) {
                val tmp = list[0]
                list[0] = list[1]
                list[1] = tmp
            }
            for (e in list) {
                val o = encodeText(text, e.fn)
                if (o.length <= limit) {
                    out = o
                    used = e.name
                    lastRandom = e.id
                    break
                }
            }
            if (out == null) {
                val b = encs.first { it.id == "braille" }
                out = encodeText(text, b.fn)
                used = b.name
            }
        }
        var res: String = out ?: return null
        if (res.length > limit) {
            res = clip(res, limit - 1)
            toastUi("Too long for $used, cut at $limit characters")
        }
        if (res == text) return null
        sent[res] = text
        sentNorm[norm(res)] = text
        saveSent()
        lastNote = "encoded with $used"
        return res
    }

    // ---------- remembering what you typed (so your own messages can show as English) ----------
    private fun loadSent() {
        try {
            val o = JSONObject(settings.getString("hist", "{}"))
            val keys = o.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val v = o.getString(k)
                sent[k] = v
                sentNorm[norm(k)] = v
            }
        } catch (e: Throwable) {
            Log.e("ChatEncoder", "load history failed", e)
        }
    }

    private fun dropOldest() {
        val iter = sent.keys.iterator()
        if (iter.hasNext()) {
            val k = iter.next()
            iter.remove()
            sentNorm.remove(norm(k))
        }
    }

    private fun toJson(): String {
        val o = JSONObject()
        for ((k, v) in sent) o.put(k, v)
        return o.toString()
    }

    private fun saveSent() {
        try {
            while (sent.size > 150) dropOldest()
            var json = toJson()
            while (json.length > 200000 && sent.size > 1) {
                dropOldest()
                json = toJson()
            }
            settings.setString("hist", json)
        } catch (e: Throwable) {
            Log.e("ChatEncoder", "save history failed", e)
        }
    }

    // ---------- hook 1: change what gets sent ----------
    private fun onContentArgs(args: Array<*>) {
        if (!isOn()) return
        for (a in args) {
            if (a == null) continue
            if (!a.javaClass.name.endsWith("MessageContent")) continue
            var f: java.lang.reflect.Field? = null
            for (fl in a.javaClass.declaredFields) {
                if (fl.type == String::class.java) {
                    if (fl.name == "textContent") {
                        f = fl
                        break
                    }
                    if (f == null) f = fl
                }
            }
            if (f == null) {
                lastNote = "MessageContent has no text field"
                continue
            }
            f.isAccessible = true
            val text = f.get(a) as? String ?: continue
            val out = produce(text) ?: continue
            f.set(a, out)
            lastNote = lastNote + " (layer 1)"
        }
    }

    private fun hookSend() {
        try {
            val cls = Class.forName("com.discord.widgets.chat.input.ChatInputViewModel")
            for (m in cls.declaredMethods) {
                if (m.parameterTypes.any { it.name.endsWith("MessageContent") }) {
                    patcher.patch(m, PreHook { param ->
                        try {
                            onContentArgs(param.args)
                        } catch (e: Throwable) {
                            lastNote = "layer 1 error: ${e.javaClass.simpleName} ${e.message}"
                        }
                    })
                    hookL1++
                }
            }
        } catch (e: Throwable) {
            Log.e("ChatEncoder", "layer 1 failed", e)
        }

        try {
            val mc = Class.forName("com.discord.restapi.RestAPIParams\$Message")
            for (ctor in mc.declaredConstructors) {
                val pts = ctor.parameterTypes
                if (pts.isEmpty() || pts[0] != String::class.java) continue
                patcher.patch(ctor, PreHook { param ->
                    try {
                        if (!isOn()) return@PreHook
                        val a0 = param.args[0] as? String ?: return@PreHook
                        // edits have no nonce, leave those alone
                        if (pts.size > 1 && pts[1] == String::class.java && param.args[1] == null) return@PreHook
                        val out = produce(a0) ?: return@PreHook
                        param.args[0] = out
                        lastNote = lastNote + " (layer 2)"
                    } catch (e: Throwable) {
                        lastNote = "layer 2 error: ${e.javaClass.simpleName} ${e.message}"
                    }
                })
                hookL2++
            }
        } catch (e: Throwable) {
            Log.e("ChatEncoder", "layer 2 failed", e)
        }
    }

    // ---------- hook 2: show your own messages as English ----------
    private fun trackChat(v: View) {
        val cur = chatRef?.get()
        if (cur != null && cur.isAttachedToWindow) return
        var p: ViewParent? = v.parent
        while (p != null && p !is RecyclerView) p = p.parent
        if (p is RecyclerView) chatRef = WeakReference(p)
    }

    private fun refreshChat() {
        ui.post {
            try {
                chatRef?.get()?.adapter?.notifyDataSetChanged()
            } catch (e: Throwable) {
                Log.e("ChatEncoder", "refresh failed", e)
            }
        }
    }

    private fun applyEnglish(tv: TextView, entry: MessageEntry) {
        renderCalls++
        if (!showEnglish()) return
        if (sentNorm.isEmpty()) return
        val candidates = ArrayList<String>()
        val c1 = call(entry.message, "getContent") as? String
        if (c1 != null) candidates.add(c1)
        val c2 = fld(entry.message, "content") as? String
        if (c2 != null) candidates.add(c2)
        candidates.add(tv.text.toString())
        for (c in candidates) {
            val orig = sentNorm[norm(c)]
            if (orig != null) {
                if (tv.text.toString() != orig) tv.text = orig
                renderHits++
                return
            }
        }
    }

    private fun hookRender() {
        var n = 0
        for (m in WidgetChatListAdapterItemMessage::class.java.declaredMethods) {
            if (m.name != "processMessageText") continue
            patcher.patch(m, Hook { param ->
                try {
                    val tv = param.args.firstOrNull { it is TextView } as? TextView ?: return@Hook
                    val entry = param.args.firstOrNull { it is MessageEntry } as? MessageEntry ?: return@Hook
                    trackChat(tv)
                    applyEnglish(tv, entry)
                } catch (e: Throwable) {
                    Log.e("ChatEncoder", "render hook failed", e)
                }
            })
            n++
        }
        hookRenderN = n

        patcher.after<WidgetChatListAdapterItemMessage>(
            "onConfigure", Int::class.java, ChatListEntry::class.java
        ) { param ->
            try {
                val entry = param.args[1] as? MessageEntry ?: return@after
                val root = (param.thisObject as RecyclerView.ViewHolder).itemView
                trackChat(root)
                val tv = root.findViewById<TextView>(Utils.getResId("chat_list_adapter_item_text", "id"))
                    ?: return@after
                if (tv.visibility == View.VISIBLE) applyEnglish(tv, entry)
            } catch (e: Throwable) {
                Log.e("ChatEncoder", "configure hook failed", e)
            }
        }
        hookConfigureOk = true
    }

    // ---------- the header button ----------
    private fun findToolbar(root: View): ViewGroup? {
        var best: ViewGroup? = null
        walk(root) { v ->
            if (v is ViewGroup && v.isShown && v.width > 0 && v.javaClass.name.contains("Toolbar")) {
                val loc = IntArray(2)
                v.getLocationInWindow(loc)
                if (loc[1] < dp(v.context, 200)) {
                    val b = best
                    if (b == null || v.width > b.width) best = v
                }
            }
        }
        return best
    }

    private fun toolbarParams(tb: ViewGroup, w: Int, h: Int): ViewGroup.LayoutParams {
        val base = ViewGroup.MarginLayoutParams(w, h)
        try {
            val gm = ViewGroup::class.java.getDeclaredMethod("generateLayoutParams", ViewGroup.LayoutParams::class.java)
            gm.isAccessible = true
            val lp = gm.invoke(tb, base) as ViewGroup.LayoutParams
            try {
                val g = lp.javaClass.getField("gravity")
                g.setInt(lp, Gravity.END or Gravity.CENTER_VERTICAL)
            } catch (e: Throwable) {
            }
            return lp
        } catch (e: Throwable) {
            return base
        }
    }

    private fun updateButton(btn: View) {
        val c = if (isOn()) cGreen else cIcon
        if (btn is ImageView) btn.setColorFilter(c)
        else if (btn is TextView) btn.setTextColor(c)
    }

    private fun refreshButton() {
        val b = btnRef?.get()
        if (b != null) updateButton(b)
    }

    private fun toggleOn(ctx: Context) {
        settings.setString("on", if (isOn()) "0" else "1")
        refreshButton()
        Toast.makeText(ctx, if (isOn()) "Encoder ON: ${modeName()}" else "Encoder OFF", Toast.LENGTH_SHORT).show()
    }

    private fun makeButton(ctx: Context): View {
        val iconId = Utils.getResId("ic_locale_24dp", "drawable")
        val btn: View
        if (iconId != 0) {
            val iv = ImageView(ctx)
            iv.setImageDrawable(ctx.getDrawable(iconId)?.mutate())
            iv.scaleType = ImageView.ScaleType.CENTER_INSIDE
            iv.setPadding(dp(ctx, 10), dp(ctx, 10), dp(ctx, 10), dp(ctx, 10))
            btn = iv
        } else {
            val tv = TextView(ctx)
            tv.text = "⠿"
            tv.textSize = 24f
            tv.gravity = Gravity.CENTER
            btn = tv
        }
        btn.tag = "enc_btn"
        btn.contentDescription = "Chat Encoder"
        try {
            val ta = ctx.obtainStyledAttributes(intArrayOf(android.R.attr.selectableItemBackgroundBorderless))
            btn.background = ta.getDrawable(0)
            ta.recycle()
        } catch (e: Throwable) {
        }
        btn.setOnClickListener { toggleOn(btn.context) }
        btn.setOnLongClickListener {
            showMenu(btn.context)
            true
        }
        updateButton(btn)
        return btn
    }

    private fun ensureButton() {
        val act = Utils.appActivity ?: return
        val root = act.window?.decorView ?: return
        val input = byId(root, "text_input")
        val showing = input != null && input.isShown
        var btn = btnRef?.get()
        if (!showing) {
            if (btn != null) btn.visibility = View.GONE
            return
        }
        val tb = findToolbar(root)
        if (tb == null) {
            lastToolbar = "toolbar not found"
            return
        }
        if (btn != null && btn.parent === tb && btn.isAttachedToWindow) {
            btn.visibility = View.VISIBLE
            updateButton(btn)
            return
        }
        (btn?.parent as? ViewGroup)?.removeView(btn)
        val found = tb.findViewWithTag<View>("enc_btn")
        if (found != null) (found.parent as? ViewGroup)?.removeView(found)
        val ctx = tb.context
        btn = makeButton(ctx)
        tb.addView(btn, toolbarParams(tb, dp(ctx, 44), dp(ctx, 44)))
        btnRef = WeakReference(btn)
        lastToolbar = "button added to " + tb.javaClass.simpleName
    }

    private val poller = object : Runnable {
        override fun run() {
            if (!running) return
            try {
                ensureButton()
            } catch (e: Throwable) {
                lastToolbar = "error: ${e.javaClass.simpleName} ${e.message}"
                Log.e("ChatEncoder", "ensure failed", e)
            }
            ui.postDelayed(this, 700)
        }
    }

    // ---------- the long-press menu ----------
    private fun row(
        ctx: Context, title: String, sub: String?, selected: Boolean, titleColor: Int, onClick: () -> Unit
    ): View {
        val ll = LinearLayout(ctx)
        ll.orientation = LinearLayout.VERTICAL
        val bg = GradientDrawable()
        bg.cornerRadius = dp(ctx, 8).toFloat()
        bg.setColor(if (selected) Color.argb(70, 88, 101, 242) else Color.argb(0, 0, 0, 0))
        ll.background = bg
        val p = dp(ctx, 12)
        ll.setPadding(p, p, p, p)
        val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        lp.bottomMargin = dp(ctx, 4)
        ll.layoutParams = lp

        val t = TextView(ctx)
        t.text = (if (selected) "✓  " else "") + title
        t.textSize = 15f
        t.setTextColor(titleColor)
        ll.addView(t)
        if (sub != null) {
            val s = TextView(ctx)
            s.text = sub
            s.textSize = 11f
            s.setTextColor(cGray)
            ll.addView(s)
        }
        ll.setOnClickListener { onClick() }
        return ll
    }

    private fun header(ctx: Context, text: String): View {
        val h = TextView(ctx)
        h.text = text
        h.textSize = 11f
        h.setTextColor(cGray)
        h.setTypeface(h.typeface, Typeface.BOLD)
        h.setPadding(dp(ctx, 4), dp(ctx, 12), 0, dp(ctx, 4))
        return h
    }

    private fun fillMenu(ctx: Context, box: LinearLayout, dlg: Dialog) {
        box.removeAllViews()
        val on = isOn()
        box.addView(
            row(ctx, "Encoder: " + (if (on) "ON" else "OFF"), "Tap to turn it " + (if (on) "off" else "on"), false, if (on) cGreen else cText) {
                settings.setString("on", if (on) "0" else "1")
                refreshButton()
                fillMenu(ctx, box, dlg)
            }
        )
        val eng = showEnglish()
        box.addView(
            row(
                ctx, "My messages show as: " + (if (eng) "English" else "As sent"),
                "Tap to switch. English shows what you typed, As sent shows the encoded text.", false, cText
            ) {
                settings.setString("english", if (eng) "0" else "1")
                refreshChat()
                fillMenu(ctx, box, dlg)
            }
        )
        box.addView(header(ctx, "RANDOM"))
        box.addView(
            row(ctx, "🎲  Random", "A different one every message", mode() == "random", cText) {
                settings.setString("mode", "random")
                Toast.makeText(ctx, "Encoding with a random language each message", Toast.LENGTH_SHORT).show()
                dlg.dismiss()
            }
        )
        for (g in groups) {
            box.addView(header(ctx, g))
            for (e in encs) {
                if (e.group != g) continue
                val prev = e.prev ?: try { clip(encodeText("hello world", e.fn), 40) } catch (x: Throwable) { "" }
                box.addView(
                    row(ctx, e.name, prev, mode() == e.id, cText) {
                        settings.setString("mode", e.id)
                        Toast.makeText(ctx, "Encoding with ${e.name}", Toast.LENGTH_SHORT).show()
                        dlg.dismiss()
                    }
                )
            }
        }
    }

    private fun showMenu(ctx: Context) {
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
        t.text = "Chat Encoder"
        t.textSize = 18f
        t.setTextColor(cText)
        t.setTypeface(t.typeface, Typeface.BOLD)
        root.addView(t)

        val box = LinearLayout(ctx)
        box.orientation = LinearLayout.VERTICAL
        val sv = ScrollView(ctx)
        sv.addView(box)
        val slp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        slp.topMargin = dp(ctx, 8)
        root.addView(sv, slp)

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

        fillMenu(ctx, box, dlg)
        dlg.setContentView(root)
        dlg.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        dlg.show()
        dlg.window?.setLayout(
            (ctx.resources.displayMetrics.widthPixels * 0.92f).toInt(),
            (ctx.resources.displayMetrics.heightPixels * 0.85f).toInt()
        )
    }

    // ---------- debug ----------
    private fun dumpView(v: View, depth: Int, sb: StringBuilder) {
        if (depth > 6 || sb.length > 9000) return
        sb.append("  ".repeat(depth)).append(v.javaClass.simpleName)
        val n = idName(v)
        if (n != null) sb.append(" #").append(n)
        if (v.visibility != View.VISIBLE) sb.append(" [hidden]")
        sb.append('\n')
        if (v is ViewGroup) {
            for (i in 0 until v.childCount) dumpView(v.getChildAt(i), depth + 1, sb)
        }
    }

    private fun sendDiag(): String {
        val sb = StringBuilder()
        try {
            val cls = Class.forName("com.discord.widgets.chat.input.ChatInputViewModel")
            sb.append("ChatInputViewModel methods about sending:\n")
            for (m in cls.declaredMethods) {
                if (m.name.contains("send", true) || m.name.contains("message", true)) {
                    sb.append("  ").append(m.name).append("(")
                        .append(m.parameterTypes.joinToString(",") { it.simpleName }).append(")\n")
                }
            }
        } catch (e: Throwable) {
            sb.append("ChatInputViewModel: ").append(e.javaClass.simpleName).append('\n')
        }
        try {
            val mc = Class.forName("com.discord.restapi.RestAPIParams\$Message")
            sb.append("RestAPIParams.Message constructors:\n")
            for (c in mc.declaredConstructors) {
                sb.append("  (").append(c.parameterTypes.joinToString(",") { it.simpleName }).append(")\n")
            }
        } catch (e: Throwable) {
            sb.append("RestAPIParams.Message: ").append(e.javaClass.simpleName).append('\n')
        }
        return sb.toString()
    }

    private fun statusText(): String {
        val sb = StringBuilder()
        sb.append("Encoder: ").append(if (isOn()) "ON" else "OFF").append(", language: ").append(modeName()).append('\n')
        sb.append("My messages show as: ").append(if (showEnglish()) "English" else "as sent").append('\n')
        sb.append("Send hook, layer 1 (message content): ").append(hookL1).append(" patched\n")
        sb.append("Send hook, layer 2 (REST params): ").append(hookL2).append(" patched\n")
        sb.append("Display hooks: ").append(hookRenderN).append(" text hooks, configure hook ")
            .append(if (hookConfigureOk) "installed" else "NOT installed").append('\n')
        sb.append("Display: ran ").append(renderCalls).append(" times, swapped ").append(renderHits).append(" messages\n")
        sb.append("Header button: ").append(lastToolbar).append('\n')
        sb.append("Remembered messages: ").append(sent.size).append('\n')
        sb.append("Last send: ").append(lastNote)
        return sb.toString()
    }

    private fun showDump() {
        ui.post {
            try {
                val act = Utils.appActivity ?: return@post
                val root = act.window?.decorView ?: return@post
                val sb = StringBuilder()
                sb.append(statusText()).append("\n\n")
                sb.append(sendDiag()).append('\n')
                val tb = findToolbar(root)
                if (tb == null) sb.append("Toolbar: not found\n") else {
                    sb.append("Toolbar layout:\n")
                    dumpView(tb, 0, sb)
                }
                val ctx: Context = act
                val dlg = Dialog(ctx)
                dlg.requestWindowFeature(Window.FEATURE_NO_TITLE)
                val ll = LinearLayout(ctx)
                ll.orientation = LinearLayout.VERTICAL
                val bg = GradientDrawable()
                bg.setColor(cBg)
                bg.cornerRadius = dp(ctx, 14).toFloat()
                ll.background = bg
                ll.setPadding(dp(ctx, 16), dp(ctx, 16), dp(ctx, 16), dp(ctx, 16))
                val tv = TextView(ctx)
                tv.text = sb.toString()
                tv.textSize = 10f
                tv.setTextColor(cText)
                tv.typeface = Typeface.MONOSPACE
                tv.setTextIsSelectable(true)
                val sv = ScrollView(ctx)
                sv.addView(tv)
                ll.addView(sv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
                val close = TextView(ctx)
                close.text = "Close"
                close.setTextColor(Color.WHITE)
                close.gravity = Gravity.CENTER
                val cbg = GradientDrawable()
                cbg.setColor(cBlurple)
                cbg.cornerRadius = dp(ctx, 8).toFloat()
                close.background = cbg
                close.setPadding(dp(ctx, 10), dp(ctx, 10), dp(ctx, 10), dp(ctx, 10))
                close.setOnClickListener { dlg.dismiss() }
                val clp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                clp.topMargin = dp(ctx, 8)
                ll.addView(close, clp)
                dlg.setContentView(ll)
                dlg.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
                dlg.show()
                dlg.window?.setLayout(
                    (ctx.resources.displayMetrics.widthPixels * 0.92f).toInt(),
                    (ctx.resources.displayMetrics.heightPixels * 0.85f).toInt()
                )
            } catch (e: Throwable) {
                Log.e("ChatEncoder", "dump failed", e)
            }
        }
    }

    // ---------- commands (backup if the button ever hides) ----------
    private fun registerCommands() {
        commands.registerCommand(
            "enc", "Chat Encoder: turn on/off, pick the language, show English or as sent",
            listOf(
                Utils.createCommandOption(ApplicationCommandType.BOOLEAN, "on", "Turn encoding on or off"),
                Utils.createCommandOption(ApplicationCommandType.STRING, "mode", "random, uwu, pirate, gothic, emojify, banner, braille, morse ..."),
                Utils.createCommandOption(ApplicationCommandType.BOOLEAN, "english", "True: my messages show as English. False: as sent")
            )
        ) { ctx ->
            val msg = StringBuilder()
            val on = ctx.getBoolOrDefault("on", isOn())
            settings.setString("on", if (on) "1" else "0")
            val m = ctx.getString("mode")?.trim()?.lowercase()
            if (!m.isNullOrEmpty()) {
                val e = encs.firstOrNull { it.id == m || it.name.lowercase().startsWith(m) }
                if (m == "random") {
                    settings.setString("mode", "random")
                } else if (e != null) {
                    settings.setString("mode", e.id)
                } else {
                    msg.append("Unknown language '$m'. Options: random, ").append(encs.joinToString(", ") { it.id }).append('\n')
                }
            }
            val eng = ctx.getBoolOrDefault("english", showEnglish())
            settings.setString("english", if (eng) "1" else "0")
            ui.post {
                refreshButton()
                refreshChat()
            }
            msg.append("Encoder ").append(if (on) "ON" else "OFF").append(", language: ").append(modeName())
                .append(", my messages show as: ").append(if (eng) "English" else "as sent")
            CommandsAPI.CommandResult(msg.toString(), null, false)
        }

        commands.registerCommand("encstatus", "Show what the Chat Encoder is doing", emptyList()) { _ ->
            CommandsAPI.CommandResult(statusText(), null, false)
        }

        commands.registerCommand("encdump", "Debug: show hook and header layout details", emptyList()) { _ ->
            showDump()
            CommandsAPI.CommandResult("Opening debug info...", null, false)
        }
    }

    override fun start(context: Context) {
        loadSent()
        running = true
        ui.post(poller)
        safe("send hook") { hookSend() }
        safe("display hook") { hookRender() }
        safe("commands") { registerCommands() }
    }

    override fun stop(context: Context) {
        running = false
        ui.removeCallbacks(poller)
        patcher.unpatchAll()
        commands.unregisterAll()
        ui.post {
            try {
                val b = btnRef?.get()
                (b?.parent as? ViewGroup)?.removeView(b)
            } catch (e: Throwable) {
            }
        }
    }
}

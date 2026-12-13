package com.github.yournamehere

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.widget.Toast
import com.aliucord.Utils
import com.aliucord.annotations.AliucordPlugin
import com.aliucord.api.CommandsAPI
import com.aliucord.entities.Plugin
import com.aliucord.patcher.PreHook
import com.discord.api.commands.ApplicationCommandType
import java.util.Random

@AliucordPlugin
class DrunkSpeak : Plugin() {

    private val rnd = Random()
    private val ui = Handler(Looper.getMainLooper())
    private val limit = 2000
    private val handled = LinkedHashSet<String>()

    @Volatile
    private var active = false

    private fun level(): Int = settings.getString("level", "3").toIntOrNull() ?: 3

    private fun strength(): Double = when (level()) {
        1 -> 0.35
        2 -> 0.65
        else -> 1.0
    }

    private fun levelName(): String = when (level()) {
        1 -> "tipsy"
        2 -> "drunk"
        else -> "wasted"
    }

    private fun levelFrom(s: String): Int? = when {
        s.startsWith("t") || s == "1" -> 1
        s.startsWith("d") || s == "2" -> 2
        s.startsWith("w") || s == "3" -> 3
        else -> null
    }

    private fun <T> pick(l: List<T>): T = l[rnd.nextInt(l.size)]

    private fun norm(s: String): String {
        val sb = StringBuilder()
        for (c in s) if (!c.isWhitespace()) sb.append(c)
        return sb.toString()
    }

    private fun toast(msg: String) {
        ui.post {
            try {
                val c = Utils.appActivity ?: return@post
                Toast.makeText(c, msg, Toast.LENGTH_SHORT).show()
            } catch (e: Throwable) {
            }
        }
    }

    private fun matchCase(orig: String, rep: String): String {
        if (rep.isEmpty() || orig.isEmpty()) return rep
        if (orig.length > 1 && orig.all { it.isUpperCase() }) return rep.uppercase()
        if (orig[0].isUpperCase()) return rep.substring(0, 1).uppercase() + rep.substring(1)
        return rep
    }

    private fun phraseReplace(s: String, pairs: List<Pair<String, String>>): String {
        val out = StringBuilder()
        var i = 0
        while (i < s.length) {
            var hit = false
            val prevOk = i == 0 || (!s[i - 1].isLetter() && s[i - 1] != '@' && s[i - 1] != '#' && s[i - 1] != ':')
            if (prevOk) {
                for (p in pairs) {
                    val from = p.first
                    val end = i + from.length
                    if (end <= s.length && s.substring(i, end).equals(from, ignoreCase = true) &&
                        (end == s.length || !s[end].isLetter())
                    ) {
                        out.append(matchCase(s.substring(i, end), p.second))
                        i = end
                        hit = true
                        break
                    }
                }
            }
            if (!hit) {
                out.append(s[i])
                i++
            }
        }
        return out.toString()
    }

    private val phrases: List<Pair<String, String>> by lazy {
        listOf(
            "i love you" to "i luuv yoou",
            "i miss you" to "i mish yoou",
            "thank you" to "thankyoooou",
            "oh my god" to "ohmygaaad",
            "oh my gosh" to "ohmygoosh",
            "my god" to "mah gaad",
            "what the hell" to "wtf",
            "what are you doing" to "wat r u doin",
            "what are you" to "wat r u",
            "how are you" to "howr u",
            "are you" to "ru",
            "you are" to "ur",
            "going to" to "gonna",
            "want to" to "wanna",
            "got to" to "gotta",
            "have to" to "hafta",
            "kind of" to "kinda",
            "sort of" to "sorta",
            "out of" to "outta",
            "a lot" to "alot",
            "let me" to "lemme",
            "give me" to "gimme",
            "i don't know" to "idunno",
            "i do not know" to "idunno",
            "don't you" to "dontcha",
            "do you" to "dya",
            "you know" to "ya kno",
            "to be honest" to "tbh",
            "right now" to "rite nao",
            "good night" to "gnite",
            "i am" to "im",
            "i'm" to "im",
            "i will" to "ill",
            "it is" to "its",
            "that is" to "thatsh",
            "shut up" to "shuddup",
            "come on" to "comon",
            "no way" to "noooo wai",
            "for real" to "fo reel",
            "i think" to "i fink"
        ).sortedByDescending { it.first.length }
    }

    private val kbAdj: Map<Char, String> by lazy {
        mapOf(
            'q' to "wa", 'w' to "qes", 'e' to "wrd", 'r' to "etf", 't' to "ryg", 'y' to "tuh", 'u' to "yij",
            'i' to "uok", 'o' to "ipl", 'p' to "ol", 'a' to "qsz", 's' to "awdx", 'd' to "sefc", 'f' to "drgv",
            'g' to "fthb", 'h' to "gyjn", 'j' to "hukm", 'k' to "jil", 'l' to "kop", 'z' to "asx", 'x' to "zsc",
            'c' to "xdv", 'v' to "cfb", 'b' to "vgn", 'n' to "bhm", 'm' to "nj"
        )
    }

    private val wordMap: Map<String, List<String>> by lazy {
        mapOf(
            "you" to listOf("u", "yoou", "ya", "yu"),
            "your" to listOf("ur", "yer", "yur"),
            "you're" to listOf("ur", "yer", "yure"),
            "you'll" to listOf("youll", "yull"),
            "the" to listOf("da", "teh", "tha", "thhe"),
            "this" to listOf("dis", "thish", "thiss"),
            "that" to listOf("dat", "thash", "taht"),
            "they" to listOf("dey", "thay"),
            "them" to listOf("dem", "thum"),
            "there" to listOf("dere", "thare"),
            "their" to listOf("der", "thair"),
            "these" to listOf("dese", "theesh"),
            "those" to listOf("dose", "thoshe"),
            "then" to listOf("den", "thenn"),
            "than" to listOf("dan", "thann"),
            "with" to listOf("wit", "wiff", "wihth"),
            "without" to listOf("witout", "withoot"),
            "what" to listOf("wha", "whut", "wat", "whaaat"),
            "when" to listOf("wen", "whenn"),
            "where" to listOf("wher", "whare"),
            "who" to listOf("hoo", "whoo"),
            "why" to listOf("whyyy", "wy", "whhy"),
            "how" to listOf("howww", "hwo", "hoow"),
            "which" to listOf("wich", "whishh"),
            "because" to listOf("cuz", "becuz", "bcuz"),
            "about" to listOf("bout", "aboot", "abuot"),
            "and" to listOf("n", "an", "annd"),
            "are" to listOf("r", "arr", "ahr"),
            "to" to listOf("2", "ta", "tooo"),
            "too" to listOf("2", "tooo", "tu"),
            "for" to listOf("fer", "4", "foor"),
            "of" to listOf("uv", "ov", "off"),
            "my" to listOf("mah", "mmy", "mai"),
            "me" to listOf("meee", "mee", "meh"),
            "we" to listOf("wee", "weee"),
            "i" to listOf("i", "iii"),
            "i'm" to listOf("im", "imm", "imma"),
            "i'll" to listOf("ill", "iil"),
            "i've" to listOf("ive", "iv"),
            "it's" to listOf("its", "itsh", "itz"),
            "is" to listOf("iz", "ish", "iss"),
            "was" to listOf("wuz", "wass", "waz"),
            "were" to listOf("wer", "weer"),
            "be" to listOf("bee", "b"),
            "been" to listOf("bin", "beeen"),
            "have" to listOf("hav", "haf", "haave"),
            "has" to listOf("haz", "hass"),
            "had" to listOf("hadd", "hed"),
            "do" to listOf("doo", "d", "dooo"),
            "does" to listOf("duz", "dose"),
            "did" to listOf("didd", "dit"),
            "doing" to listOf("doin", "doinn"),
            "don't" to listOf("dont", "doooon't", "dnt"),
            "doesn't" to listOf("doesnt", "dusnt"),
            "didn't" to listOf("didnt", "dint"),
            "can't" to listOf("cant", "caaan't", "cnat"),
            "can" to listOf("cann", "kan"),
            "won't" to listOf("wont", "woont"),
            "wouldn't" to listOf("wouldnt", "wudnt"),
            "couldn't" to listOf("couldnt", "cudnt"),
            "shouldn't" to listOf("shouldnt", "shudnt"),
            "would" to listOf("wud", "woould"),
            "could" to listOf("cud", "coould"),
            "should" to listOf("shud", "shoould"),
            "just" to listOf("jus", "jusht", "juuust"),
            "so" to listOf("sho", "soo", "soooo"),
            "very" to listOf("vry", "verry", "vewy"),
            "really" to listOf("rly", "reeeally", "reely", "realy"),
            "want" to listOf("wan", "wannt", "wantt"),
            "wanna" to listOf("wannaa", "wana"),
            "going" to listOf("goin", "goinn", "gonna"),
            "gonna" to listOf("gunna", "gonnaa"),
            "get" to listOf("git", "gettt", "ged"),
            "got" to listOf("gotz", "gott", "godd"),
            "go" to listOf("goo", "gooo"),
            "know" to listOf("kno", "knoww", "noe"),
            "think" to listOf("fink", "thinkk", "thnik"),
            "like" to listOf("liek", "lyke", "likee"),
            "love" to listOf("luv", "loove", "looove"),
            "need" to listOf("neeed", "nede", "ned"),
            "make" to listOf("mak", "maek"),
            "take" to listOf("tak", "taek"),
            "come" to listOf("cum", "comee"),
            "see" to listOf("sea", "seee"),
            "look" to listOf("loook", "luk"),
            "say" to listOf("sai", "sayy"),
            "said" to listOf("sed", "sayed"),
            "tell" to listOf("tel", "tellll"),
            "thing" to listOf("fing", "thng"),
            "things" to listOf("fings", "thinks"),
            "something" to listOf("sumthin", "shomething", "somethin"),
            "anything" to listOf("anythin", "enythin"),
            "everything" to listOf("evrything", "evrythin", "everythiiing"),
            "nothing" to listOf("nuthin", "nothinn"),
            "everyone" to listOf("evryone", "everywun"),
            "everybody" to listOf("evrybody", "evrybuddy"),
            "someone" to listOf("sumone", "somewun"),
            "people" to listOf("peeple", "pepple", "ppl"),
            "friend" to listOf("frend", "freind", "frennd"),
            "friends" to listOf("frends", "freinds", "frennds"),
            "best" to listOf("bessst", "beshht", "bestest"),
            "good" to listOf("gud", "goood", "gooood"),
            "great" to listOf("graet", "greeat", "grate"),
            "bad" to listOf("baad", "bd"),
            "nice" to listOf("nise", "niice"),
            "cool" to listOf("coool", "kewl"),
            "awesome" to listOf("awsome", "awsum", "awesooome"),
            "amazing" to listOf("amazzzing", "amaazing", "ahmazing"),
            "beautiful" to listOf("bewtiful", "beautifulll", "beutiful"),
            "pretty" to listOf("pritty", "prettyyy"),
            "crazy" to listOf("craaazy", "crzy", "craszy"),
            "drunk" to listOf("drunkk", "drnk", "druuunk"),
            "drink" to listOf("drinkk", "drrink", "dinnk"),
            "drinks" to listOf("drinkss", "drrinks"),
            "beer" to listOf("beeer", "bear", "beeeer"),
            "shot" to listOf("shotttt", "shhot", "shoot"),
            "shots" to listOf("shotz", "shhots"),
            "wine" to listOf("wiiine", "whine"),
            "vodka" to listOf("vodkaaa", "vodkkka"),
            "party" to listOf("paaarty", "partyyy", "pahty"),
            "home" to listOf("hoooome", "hom", "hoem"),
            "tonight" to listOf("tonite", "tonighttt", "2nite"),
            "night" to listOf("nite", "niiight", "nigth"),
            "tomorrow" to listOf("tmrw", "tomorow", "tomoro"),
            "today" to listOf("2day", "todai", "todayyy"),
            "now" to listOf("nao", "nowww", "noww"),
            "right" to listOf("rite", "righht"),
            "okay" to listOf("okayyy", "okie", "okshay", "k"),
            "ok" to listOf("okayyy", "okshay", "k", "okie"),
            "yes" to listOf("yesh", "yeeesh", "yaaas", "yass"),
            "yeah" to listOf("yeahhh", "yeeah", "yah"),
            "no" to listOf("nooo", "nuh", "noooo", "nah"),
            "nope" to listOf("nopee", "nuh"),
            "hello" to listOf("helloooo", "hhhey", "hellooo", "hullo"),
            "hi" to listOf("hiiii", "heyyy", "hhi"),
            "hey" to listOf("heyyy", "heeey", "hhey"),
            "bro" to listOf("brooo", "bruh", "broo"),
            "dude" to listOf("duuude", "dud", "dood"),
            "man" to listOf("maaan", "mannn"),
            "guys" to listOf("guuys", "gyus", "guyz"),
            "girl" to listOf("gurl", "giirl"),
            "boy" to listOf("boii", "booy"),
            "please" to listOf("pleeease", "plz", "pleasee"),
            "sorry" to listOf("sorryyy", "sowwy", "sorrrry"),
            "thanks" to listOf("thankss", "thanx", "thankiesh"),
            "thank" to listOf("thankk", "thnk"),
            "wait" to listOf("waaait", "wiat", "waitt"),
            "stop" to listOf("stoppp", "stap"),
            "help" to listOf("helpp", "halp"),
            "sure" to listOf("shure", "sher", "sureee"),
            "maybe" to listOf("mayybe", "mabye", "maybeee"),
            "never" to listOf("neverrr", "nevr", "nevver"),
            "always" to listOf("allways", "alwayss", "alwaaays"),
            "again" to listOf("agen", "agaaain", "agin"),
            "more" to listOf("moar", "moree"),
            "much" to listOf("mush", "muuuch"),
            "many" to listOf("meny", "manyy"),
            "little" to listOf("litle", "lil", "littel"),
            "big" to listOf("biig", "bigg"),
            "long" to listOf("loong", "lng"),
            "time" to listOf("tiiime", "tym"),
            "day" to listOf("daaay", "dai"),
            "way" to listOf("wai", "waay"),
            "mom" to listOf("mommm", "mum", "momm"),
            "dad" to listOf("daad", "dadd"),
            "mine" to listOf("miiine", "mien"),
            "here" to listOf("heer", "hear", "heeere"),
            "out" to listOf("owt", "outt"),
            "off" to listOf("offf", "of"),
            "over" to listOf("ovr", "ovah"),
            "into" to listOf("intoo", "inta"),
            "from" to listOf("frum", "fron"),
            "after" to listOf("afta", "aftr"),
            "before" to listOf("b4", "befor"),
            "work" to listOf("wrk", "wurk"),
            "school" to listOf("skool", "shcool"),
            "sleep" to listOf("sleeep", "sleap", "slep"),
            "tired" to listOf("tirred", "tyred", "tiiired"),
            "hungry" to listOf("hungrry", "hunry"),
            "food" to listOf("fooood", "fud"),
            "pizza" to listOf("piiizza", "pizzzzza"),
            "money" to listOf("munny", "monney", "moneee"),
            "phone" to listOf("fone", "phoen"),
            "text" to listOf("txt", "tezt"),
            "game" to listOf("gaaame", "gaem"),
            "play" to listOf("plai", "playy"),
            "music" to listOf("muzic", "musik"),
            "song" to listOf("soong", "sogn"),
            "lol" to listOf("lolll", "loll", "lool"),
            "lmao" to listOf("lmaooo", "lmaoo"),
            "haha" to listOf("hahaha", "hahahaha", "hhaha"),
            "omg" to listOf("omggg", "omgg", "ommg"),
            "wtf" to listOf("wtffff", "wtff"),
            "wow" to listOf("woww", "waow", "wooow"),
            "damn" to listOf("dammn", "daaamn")
        )
    }

    private fun slurS(w: String): String {
        val idx = w.indexOf('s')
        if (idx < 0 || idx == w.length - 1 || w[idx + 1] == 'h') return w
        return w.substring(0, idx) + "sh" + w.substring(idx + 1)
    }

    private fun scramble(base: String, lv: Double): String {
        val sb = StringBuilder()
        var i = 0
        while (i < base.length) {
            val c = base[i]
            if (!c.isLetter()) {
                sb.append(c)
                i++
                continue
            }
            val vowel = "aeiou".indexOf(c) >= 0
            if (vowel && i > 0 && base.length > 3 && rnd.nextDouble() < 0.02 + 0.05 * lv) {
                i++
                continue
            }
            if (base.length > 2 && rnd.nextDouble() < 0.03 + 0.08 * lv) {
                val adj = kbAdj[c]
                if (adj != null) {
                    sb.append(adj[rnd.nextInt(adj.length)])
                    i++
                    continue
                }
            }
            if (base.length > 2 && i + 1 < base.length && base[i + 1].isLetter() && rnd.nextDouble() < 0.02 + 0.05 * lv) {
                sb.append(base[i + 1]).append(c)
                i += 2
                continue
            }
            if (vowel && rnd.nextDouble() < 0.08 + 0.2 * lv) {
                val n = 1 + rnd.nextInt(2 + (2 * lv).toInt())
                repeat(n + 1) { sb.append(c) }
                i++
                continue
            }
            sb.append(c)
            i++
        }
        if (sb.isNotEmpty() && sb.last() in 'a'..'z' && rnd.nextDouble() < 0.08 + 0.25 * lv) {
            val lc = sb.last()
            repeat(1 + rnd.nextInt(3)) { sb.append(lc) }
        }
        return sb.toString()
    }

    private fun finish(orig: String, out: String, lv: Double): String {
        if (out.isEmpty()) return orig
        var r: String
        val allCaps = orig.length > 1 && orig.all { !it.isLetter() || it.isUpperCase() }
        if (allCaps || rnd.nextDouble() < 0.04 + 0.1 * lv) {
            r = out.uppercase()
        } else {
            val sb = StringBuilder()
            for (ch in out) sb.append(if (rnd.nextDouble() < 0.02 + 0.05 * lv) ch.uppercaseChar() else ch)
            r = sb.toString()
            if (orig[0].isUpperCase() && rnd.nextDouble() < 0.4) r = r.substring(0, 1).uppercase() + r.substring(1)
        }
        val first = r[0]
        if (orig.length >= 3 && r.length >= 2 && (first in 'a'..'z' || first in 'A'..'Z') && rnd.nextDouble() < 0.03 + 0.1 * lv) {
            val h = r.substring(0, 1)
            r = if (r == r.uppercase()) h + "-" + r else h + "-" + h.lowercase() + r.substring(1)
        }
        return r
    }

    private fun drunkWord(w: String, lv: Double): String {
        var base = w.lowercase().replace('’', '\'')
        val opts = wordMap[base]
        if (opts != null && rnd.nextDouble() < 0.6 + 0.35 * lv) {
            base = pick(opts)
        } else if (base.length > 5 && base.endsWith("ing") && rnd.nextDouble() < 0.4 + 0.45 * lv) {
            base = base.substring(0, base.length - 1)
        }
        if (rnd.nextDouble() < 0.6) base = base.replace("'", "")
        if (rnd.nextDouble() < 0.15 + 0.5 * lv) base = slurS(base)
        base = scramble(base, lv)
        return finish(w, base, lv)
    }

    private fun drunk(text: String, lv: Double): String {
        val t = phraseReplace(text, phrases)
        val out = StringBuilder()
        var i = 0
        while (i < t.length) {
            val c = t[i]
            if (c.isLetter()) {
                var j = i
                while (j < t.length && (t[j].isLetter() || t[j] == '\'' || t[j] == '’')) j++
                while (j > i + 1 && (t[j - 1] == '\'' || t[j - 1] == '’')) j--
                val w = t.substring(i, j)
                val prev = if (i > 0) t[i - 1] else ' '
                if (prev == '@' || prev == '#' || prev == ':' || prev == '\\') out.append(w) else out.append(drunkWord(w, lv))
                i = j
            } else if (c == ' ') {
                val glue = out.isNotEmpty() && out.last().isLetter() && i + 1 < t.length && t[i + 1].isLetter() &&
                    rnd.nextDouble() < 0.02 + 0.06 * lv
                if (!glue) out.append(c)
                i++
            } else if (c == '.' && (i + 1 >= t.length || t[i + 1] == ' ') && (i == 0 || t[i - 1] != '.') &&
                rnd.nextDouble() < 0.3 * lv
            ) {
                out.append("...")
                i++
            } else if ((c == '!' || c == '?') && (i + 1 >= t.length || t[i + 1] != c) && (i == 0 || t[i - 1] != c) &&
                rnd.nextDouble() < 0.5 * lv
            ) {
                out.append(c).append(c).append(c)
                i++
            } else {
                out.append(c)
                i++
            }
        }
        return out.toString()
    }

    private fun at(text: String, i: Int, p: String): Boolean =
        text.length >= i + p.length && text.substring(i, i + p.length) == p

    private fun isToken(text: String, i: Int): Boolean =
        at(text, i, "<@") || at(text, i, "<#") || at(text, i, "<:") ||
            at(text, i, "<a:") || at(text, i, "<t:") || at(text, i, "</")

    private fun rewrite(text: String, lv: Double): String {
        val out = StringBuilder()
        val plain = StringBuilder()
        val n = text.length
        var i = 0
        while (i < n) {
            var keepEnd = -1
            if (at(text, i, "```")) {
                val e = text.indexOf("```", i + 3)
                keepEnd = if (e >= 0) e + 3 else n
            } else if (text[i] == '`') {
                val e = text.indexOf('`', i + 1)
                if (e > i) keepEnd = e + 1
            } else if (text[i] == '<') {
                val e = text.indexOf('>', i)
                if (e > i && e - i < 80 && isToken(text, i)) keepEnd = e + 1
            } else if (at(text, i, "http://") || at(text, i, "https://")) {
                var j = i
                while (j < n && !text[j].isWhitespace()) j++
                keepEnd = j
            }
            if (keepEnd > 0) {
                if (plain.isNotEmpty()) {
                    out.append(drunk(plain.toString(), lv))
                    plain.setLength(0)
                }
                out.append(text, i, keepEnd)
                i = keepEnd
            } else {
                plain.append(text[i])
                i++
            }
        }
        if (plain.isNotEmpty()) out.append(drunk(plain.toString(), lv))
        return out.toString()
    }

    private fun produce(text: String): String? {
        if (!active || text.isBlank()) return null
        if (text.startsWith("/")) return null
        synchronized(handled) {
            if (handled.contains(norm(text))) return null
        }
        var lv = strength()
        var out = rewrite(text, lv)
        var tries = 0
        while (out.length > limit && tries < 2) {
            lv *= 0.5
            out = rewrite(text, lv)
            tries++
        }
        if (out.length > limit) {
            toast("Too long to drunkify, sent normally")
            out = text
        }
        synchronized(handled) {
            handled.add(norm(out))
            while (handled.size > 40) {
                val iter = handled.iterator()
                iter.next()
                iter.remove()
            }
        }
        return out
    }

    private fun rewriteContent(args: Array<*>) {
        if (!active) return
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
            if (f == null) continue
            f.isAccessible = true
            val text = f.get(a) as? String ?: continue
            val out = produce(text) ?: continue
            f.set(a, out)
        }
    }

    private fun hookSend() {
        try {
            val cls = Class.forName("com.discord.widgets.chat.input.ChatInputViewModel")
            for (m in cls.declaredMethods) {
                if (m.parameterTypes.any { it.name.endsWith("MessageContent") }) {
                    patcher.patch(m, PreHook { param ->
                        try {
                            rewriteContent(param.args)
                        } catch (e: Throwable) {
                            Log.e("DrunkSpeak", "layer 1 failed", e)
                        }
                    })
                }
            }
        } catch (e: Throwable) {
            Log.e("DrunkSpeak", "layer 1 setup failed", e)
        }

        try {
            val mc = Class.forName("com.discord.restapi.RestAPIParams\$Message")
            for (ctor in mc.declaredConstructors) {
                val pts = ctor.parameterTypes
                if (pts.isEmpty() || pts[0] != String::class.java) continue
                patcher.patch(ctor, PreHook { param ->
                    try {
                        if (!active) return@PreHook
                        val a0 = param.args[0] as? String ?: return@PreHook
                        if (pts.size > 1 && pts[1] == String::class.java && param.args[1] == null) return@PreHook
                        val out = produce(a0) ?: return@PreHook
                        param.args[0] = out
                    } catch (e: Throwable) {
                        Log.e("DrunkSpeak", "layer 2 failed", e)
                    }
                })
            }
        } catch (e: Throwable) {
            Log.e("DrunkSpeak", "layer 2 setup failed", e)
        }
    }

    private fun registerCommands() {
        commands.registerCommand(
            "drunk",
            "Toggle drunk text. Everything you type comes out hammered",
            listOf(
                Utils.createCommandOption(ApplicationCommandType.BOOLEAN, "on", "Force on or off instead of toggling"),
                Utils.createCommandOption(ApplicationCommandType.STRING, "level", "tipsy, drunk or wasted")
            )
        ) { ctx ->
            active = ctx.getBoolOrDefault("on", !active)
            val lvl = ctx.getString("level")?.trim()?.lowercase()
            var note = ""
            if (!lvl.isNullOrEmpty()) {
                val n = levelFrom(lvl)
                if (n != null) {
                    settings.setString("level", n.toString())
                } else {
                    note = "\nUnknown level '$lvl'. Use tipsy, drunk or wasted."
                }
            }
            val msg = if (active) {
                "Drunk mode ON (${levelName()}). Everything you type is now hammered."
            } else {
                "Drunk mode OFF. Back to sober."
            }
            CommandsAPI.CommandResult(msg + note, null, false)
        }
    }

    override fun start(context: Context) {
        active = false
        try {
            hookSend()
        } catch (e: Throwable) {
            Log.e("DrunkSpeak", "hook failed", e)
        }
        try {
            registerCommands()
        } catch (e: Throwable) {
            Log.e("DrunkSpeak", "commands failed", e)
        }
    }

    override fun stop(context: Context) {
        active = false
        patcher.unpatchAll()
        commands.unregisterAll()
    }
}

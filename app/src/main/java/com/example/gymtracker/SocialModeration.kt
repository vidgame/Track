package com.example.gymtracker

import android.content.Context
import org.json.JSONObject
import java.text.Normalizer
import java.util.Locale

/**
 * Modération des textes de la fonction Amis (pseudos, noms d'exercices) : les mots interdits
 * (insultes, menaces, termes obscènes en français et en anglais), les liens et les numéros
 * de téléphone sont remplacés par des arobases.
 *
 * Appliquée avant la publication ([cleanName]) et de nouveau à l'affichage ([displayName]) :
 * tous les lecteurs passent par l'application, donc un texte écrit par un client modifié
 * reste affiché censuré. Liste : moderation/assets/blocklist.json ; cas de test :
 * moderation/test-vectors.json.
 */
internal class TextModerator(blocklistJson: String) {
    private val single = HashSet<String>()
    private val phrases = ArrayList<List<String>>()
    private val roots: List<String>

    init {
        val json = JSONObject(blocklistJson)
        val terms = json.getJSONArray("terms")
        for (i in 0 until terms.length()) {
            val parts = tokenize(terms.getString(i)).map { it.norm }
            when {
                parts.size == 1 -> single += parts[0]
                parts.size > 1 -> phrases += parts
            }
        }
        val rootArray = json.getJSONArray("roots")
        roots = (0 until rootArray.length()).map { normalizeToken(rootArray.getString(it)) }
    }

    private class Token(val start: Int, val end: Int, val norm: String)

    private fun tokenize(text: String): List<Token> =
        TOKEN.findAll(text).map { Token(it.range.first, it.range.last + 1, normalizeToken(it.value)) }.toList()

    private fun isBad(norm: String): Boolean =
        variants(norm).any { v -> v in single || roots.any { v.contains(it) } }

    fun censor(text: String?): String {
        if (text.isNullOrEmpty()) return ""
        // NFKC : les variantes de compatibilité (𝐟𝐮𝐜𝐤, ｆｕｃｋ, ﬁ, ²) deviennent les lettres simples.
        val joined = Normalizer.normalize(text, Normalizer.Form.NFKC)
        val mask = BooleanArray(joined.length)
        fun hide(start: Int, end: Int) { for (i in start until end) mask[i] = true }

        val tokens = tokenize(joined)
        tokens.forEach { if (isBad(it.norm)) hide(it.start, it.end) }

        for (i in tokens.indices) {
            for (phrase in phrases) {
                if (i + phrase.size > tokens.size) continue
                if (phrase.indices.all { k -> phrase[k] in variants(tokens[i + k].norm) }) {
                    hide(tokens[i].start, tokens[i + phrase.size - 1].end)
                }
            }
        }

        // Lettres espacées : « f u c k ».
        var i = 0
        while (i < tokens.size) {
            var j = i
            while (j < tokens.size && tokens[j].norm.length == 1) j++
            if (j - i >= 3 && isBad(tokens.subList(i, j).joinToString("") { it.norm })) hide(tokens[i].start, tokens[j - 1].end)
            i = maxOf(j, i + 1)
        }

        URL_PATTERN.findAll(joined).forEach { hide(it.range.first, it.range.last + 1) }
        NUMBER_RUN.findAll(joined).forEach { match ->
            if (match.value.count { it in '0'..'9' } >= MIN_HIDDEN_DIGITS) hide(match.range.first, match.range.last + 1)
        }

        return buildString(joined.length) {
            joined.forEachIndexed { index, c -> append(if (mask[index] && !c.isWhitespace()) CENSOR else c) }
        }
    }

    /** Texte prêt à publier : caractères admis, espaces réduits, [maxLength] caractères, censuré. */
    fun cleanName(value: String?, maxLength: Int): String = censor(plain(value, maxLength, PUBLISH_DISALLOWED))

    /** Texte reçu d'un ami, prêt à afficher : mêmes bornes, « @ » (texte déjà masqué) conservé. */
    fun displayName(value: String?, maxLength: Int): String = censor(plain(value, maxLength, DISPLAY_DISALLOWED))

    private fun plain(value: String?, maxLength: Int, disallowed: Regex): String {
        if (value == null) return ""
        val spaced = SPACES.replace(disallowed.replace(Normalizer.normalize(value, Normalizer.Form.NFKC), " "), " ").trim()
        val points = spaced.codePoints().limit(maxLength.toLong()).toArray()
        return String(points, 0, points.size).trim()
    }

    internal companion object {
        /**
         * Lettres latines (accents compris, après NFKC) et chiffres 0-9 : les autres alphabets,
         * dont les lettres cyrilliques ou grecques qui imitent les latines (« sаlope » avec un
         * « а » cyrillique), sont remplacés par des espaces. Même jeu que validSocialText
         * (firestore.rules) : ASCII, Latin-1, Latin étendu A et B, Latin étendu additionnel.
         */
        internal const val LATIN_LETTERS = "A-Za-z\u00C0-\u00D6\u00D8-\u00F6\u00F8-\u024F\u1E00-\u1EFF"
        private val PUBLISH_DISALLOWED = Regex("[^${LATIN_LETTERS}0-9 \\-'.,()/+&]")
        private val DISPLAY_DISALLOWED = Regex("[^${LATIN_LETTERS}0-9 \\-'.,()/+&@]")
        private val SPACES = Regex("\\s+")
        private const val CENSOR = '@'
        private const val MIN_HIDDEN_DIGITS = 7
        private val TOKEN = Regex("[\\p{L}\\p{M}\\p{N}@$]+")
        private val MARKS = Regex("\\p{M}+")
        private val REPEATS = Regex("(.)\\1{2,}")
        private const val B = "(?<![\\p{L}\\p{N}])"
        private const val E = "(?![\\p{L}\\p{N}])"
        private val URL_PATTERN = Regex(
            "$B(https?|www)$E|[\\p{L}\\p{N}-]+\\s*(\\.|${B}dot$E|${B}point$E)\\s*(com|fr|net|org|io|gg|ly|xyz|app|link|tv|uk)$E",
            setOf(RegexOption.IGNORE_CASE)
        )
        private val NUMBER_RUN = Regex("\\d[\\d\\s.-]*\\d")
        private val LEET = mapOf('0' to 'o', '1' to 'i', '3' to 'e', '4' to 'a', '5' to 's', '7' to 't', '@' to 'a', '$' to 's')

        /**
         * Lettres qui imitent une lettre latine simple sans s'y décomposer : latines admises à la
         * publication (ı, ł, ø…), puis cyrilliques et grecques, filtrées à la publication mais
         * reconnues quand même si elles arrivent jusqu'ici.
         */
        private val LOOKALIKES: Map<Char, Char> = buildMap {
            // Chaque paire : sosie, puis lettre latine.
            fun pairs(list: String) = list.split(' ').forEach { require(it.length == 2) { it }; put(it[0], it[1]) }
            pairs("ıi łl ŀl øo đd ħh ŧt ƀb ƚl ǀl ȷj ɨi ʉu ƶz ȥz")
            // Cyrillique.
            pairs("аa вb сc еe һh іi јj кk мm нh оo рp ѕs тt уy хx ԁd ԛq ԝw ӏl ґr џu ёe їi")
            // Grec.
            pairs("αa βb εe ηn ιi κk νv οo ρp τt υu χx ζz μu")
        }

        fun normalizeToken(token: String): String {
            val folded = Normalizer.normalize(token, Normalizer.Form.NFKC).lowercase(Locale.ROOT)
            val stripped = MARKS.replace(Normalizer.normalize(folded, Normalizer.Form.NFD), "")
            return buildString(stripped.length) { stripped.forEach { append(LEET[it] ?: LOOKALIKES[it] ?: it) } }
        }

        /** « fuuuuck » → « fuck » et « fuuck » : seules les répétitions de 3 lettres ou plus sont réduites. */
        fun variants(normalized: String): Set<String> = linkedSetOf(
            normalized,
            REPEATS.replace(normalized, "$1"),
            REPEATS.replace(normalized, "$1$1"),
        )
    }
}

internal object SocialModeration {
    @Volatile private var moderator: TextModerator? = null

    /** Modérateur chargé depuis les assets ; sans liste lisible, les textes sont masqués entièrement. */
    fun get(context: Context): TextModerator? = moderator ?: synchronized(this) {
        moderator ?: runCatching {
            TextModerator(context.applicationContext.assets.open("blocklist.json").bufferedReader().use { it.readText() })
        }.getOrNull()?.also { moderator = it }
    }

    /** Sans liste lisible, rien n'est affiché en clair. */
    fun displayName(context: Context, text: String?, maxLength: Int): String =
        get(context)?.displayName(text, maxLength) ?: "@".repeat(minOf(text?.length ?: 0, maxLength))

    fun cleanName(context: Context, text: String?, maxLength: Int): String? = get(context)?.cleanName(text, maxLength)
}

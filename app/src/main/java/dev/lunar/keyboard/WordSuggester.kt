package dev.lunar.keyboard

import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import dev.lunar.keyboard.R
import java.util.concurrent.Executors
import java.util.zip.GZIPInputStream
import kotlin.math.abs
import kotlin.math.min

/**
 * Pure-Kotlin EN + DE word and movie/TV title suggestion engine backed by the bundled
 * AOSP frequency wordlists and CC0 Wikidata title lists. Everything is loaded once on a
 * single background executor; suggestions never touch disk or block the main thread.
 */
class WordSuggester(context: Context) {

    private val appContext = context.applicationContext
    private val resources = appContext.resources
    private val learnedPrefs: SharedPreferences =
        appContext.getSharedPreferences(PREFS_LEARNED, Context.MODE_PRIVATE)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val executor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "lunar-word-suggester").apply { isDaemon = true }
    }

    private class DictionaryData(
        val words: Array<String>,
        val folded: Array<String>,
        val sortedIndices: IntArray,
        val topFolded: HashSet<String>,
    )

    private class TitleData(
        val titles: Array<String>,
        val folded: Array<String>,
        val sortedIndices: IntArray,
        val strippedFolded: Array<String?>,
        val sortedStrippedIndices: IntArray,
    )

    private class RawCandidate(
        val word: String,
        val exactFold: Boolean,
        val exactDiacritic: Boolean,
        val rank: Int,
    )

    private class TitleMatch(
        val text: String,
        val idx: Int,
        val exact: Boolean,
    )

    private class PhraseMatch(
        val matches: List<TitleMatch>,
        val matchedLength: Int,
    )

    private val learnedWords = LinkedHashMap<String, Int>()

    @Volatile
    private var loaded = false
    private var notifiedLoaded = false
    @Volatile
    private var dictDe: DictionaryData? = null
    @Volatile
    private var dictEn: DictionaryData? = null
    @Volatile
    private var titlesDe: TitleData? = null
    @Volatile
    private var titlesEn: TitleData? = null

    private var onLoadedCallback: (() -> Unit)? = null

    var onLoaded: (() -> Unit)?
        get() = onLoadedCallback
        set(value) {
            onLoadedCallback = value
            if (value != null && loaded && !notifiedLoaded) {
                scheduleLoadedNotification()
            }
        }

    init {
        loadLearnedWords()
        executor.execute {
            val de = buildDictionary(R.raw.dict_de)
            val en = buildDictionary(R.raw.dict_en)
            val tDe = buildTitleData(R.raw.titles_de)
            val tEn = buildTitleData(R.raw.titles_en)
            dictDe = de
            dictEn = en
            titlesDe = tDe
            titlesEn = tEn
            loaded = true
            scheduleLoadedNotification()
        }
    }

    private fun scheduleLoadedNotification() {
        mainHandler.post {
            if (!loaded || notifiedLoaded) return@post
            notifiedLoaded = true
            onLoadedCallback?.invoke()
        }
    }

    fun close() {
        executor.shutdownNow()
    }

    /**
     * Returns up to [maxResults] suggestions for the text before the cursor [textBeforeCursor].
     * Combines movie/TV title matches (including multi-word phrases) with regular word suggestions.
     * Returns an empty list until the wordlists are ready.
     */
    fun suggest(
        textBeforeCursor: String,
        locale: KeyboardLayoutLocale,
        maxResults: Int = 4,
    ): List<SuggestionItem> {
        if (textBeforeCursor.isEmpty() || maxResults <= 0 || !loaded) return emptyList()
        val dict = when (locale) {
            KeyboardLayoutLocale.DE -> dictDe
            KeyboardLayoutLocale.EN -> dictEn
        } ?: return emptyList()
        val titleData = when (locale) {
            KeyboardLayoutLocale.DE -> titlesDe
            KeyboardLayoutLocale.EN -> titlesEn
        }

        val currentWord = trailingWordToken(textBeforeCursor)
        if (currentWord.isEmpty()) return emptyList()
        val queryFolded = foldAscii(currentWord)
        if (queryFolded.isEmpty()) return emptyList()

        val phrasePrefix = extractPhrasePrefix(textBeforeCursor)
        val phraseMatch = if (titleData != null && shouldSearchTitles(phrasePrefix)) {
            findBestPhraseTitleMatch(titleData, phrasePrefix)
        } else {
            null
        }

        val regularWords = buildWordSuggestions(currentWord, dict, maxResults)
            .map { SuggestionItem(text = it, replaceLength = currentWord.length, isTitle = false) }

        val out = ArrayList<SuggestionItem>(maxResults)
        val seen = HashSet<String>(maxResults * 2)

        fun add(item: SuggestionItem) {
            if (out.size >= maxResults) return
            if (seen.add(item.text.lowercase())) out.add(item)
        }

        if (phraseMatch != null && phraseMatch.matches.isNotEmpty()) {
            val matchedLength = phraseMatch.matchedLength
            val titleItems = phraseMatch.matches.map {
                SuggestionItem(text = it.text, replaceLength = matchedLength, isTitle = true)
            }

            if (matchedLength > currentWord.length) {
                // Case A: multi-word phrase match (e.g. "breaking b" -> "Breaking Bad").
                var titlesAdded = 0
                for (item in titleItems) {
                    if (titlesAdded >= 2) break
                    val beforeSize = out.size
                    add(item)
                    if (out.size > beforeSize) titlesAdded++
                }
                for (item in regularWords) add(item)
            } else if (queryFolded in dict.topFolded) {
                // Case B: exact top everyday word — keep top regular word at #1, title at most at #2.
                if (regularWords.isNotEmpty()) add(regularWords[0])
                for (item in titleItems) {
                    val beforeSize = out.size
                    add(item)
                    if (out.size > beforeSize) break
                }
                for (i in 1 until regularWords.size) add(regularWords[i])
            } else {
                // Case B: non-top word — titles first (after any higher-priority learned word).
                val hasLearned = hasLearnedPrefix(queryFolded)
                var wordStart = 0
                if (hasLearned && regularWords.isNotEmpty()) {
                    add(regularWords[0])
                    wordStart = 1
                }
                var titlesAdded = 0
                for (item in titleItems) {
                    if (titlesAdded >= 2) break
                    val beforeSize = out.size
                    add(item)
                    if (out.size > beforeSize) titlesAdded++
                }
                for (i in wordStart until regularWords.size) add(regularWords[i])
            }
        } else {
            for (item in regularWords) add(item)
        }

        // Safety net: always fill up to maxResults with remaining regular words if space remains.
        if (out.size < maxResults) {
            for (item in regularWords) add(item)
        }
        return out
    }

    private fun buildWordSuggestions(
        currentWord: String,
        dict: DictionaryData,
        maxResults: Int,
    ): List<String> {
        val queryFolded = foldAscii(currentWord)
        if (queryFolded.isEmpty()) return emptyList()

        val allCaps = currentWord.length >= 2 &&
            currentWord.all { !it.isLetter() || it.isUpperCase() }
        val capitalizeFirst = !allCaps && currentWord.first().isUpperCase()
        val prefixHasDiacritic = currentWord.any { isDiacriticChar(it) }

        val raw = ArrayList<RawCandidate>(16)

        // 1. Personal learned words (highest priority), most-used first.
        if (learnedWords.isNotEmpty()) {
            val ordered = learnedWords.entries.sortedByDescending { it.value }
            for (entry in ordered) {
                if (raw.size >= maxResults) break
                val candidateWord = entry.key
                val foldedWord = foldAscii(candidateWord)
                if (foldedWord.startsWith(queryFolded)) {
                    raw.add(
                        RawCandidate(
                            word = candidateWord,
                            exactFold = foldedWord == queryFolded,
                            exactDiacritic = false,
                            rank = -1,
                        ),
                    )
                }
            }
        }

        // 2. Binary-search prefix range in the folded, lexicographically sorted index.
        val words = dict.words
        val folded = dict.folded
        val sorted = dict.sortedIndices
        var lo = 0
        var hi = sorted.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (folded[sorted[mid]] < queryFolded) lo = mid + 1 else hi = mid
        }

        val dictCandidates = ArrayList<RawCandidate>(64)
        var pos = lo
        var hits = 0
        while (pos < sorted.size && hits < PREFIX_SCAN_LIMIT) {
            val idx = sorted[pos]
            val f = folded[idx]
            if (!f.startsWith(queryFolded)) break
            hits++
            val word = words[idx]
            val exactFold = f == queryFolded
            val exactDiacritic = prefixHasDiacritic && word.startsWith(currentWord, ignoreCase = true)
            dictCandidates.add(RawCandidate(word, exactFold, exactDiacritic, idx))
            pos++
        }

        dictCandidates.sortWith(candidateComparator)
        raw.addAll(dictCandidates)

        var result = materialize(raw, currentWord, allCaps, capitalizeFirst, maxResults)
        if (result.size >= maxResults || queryFolded.length < 3) return result

        // 3. One-edit Damerau-Levenshtein typo fallback over the most frequent words.
        val scanLimit = min(TYPO_SCAN_LIMIT, words.size)
        val qLen = queryFolded.length
        val q0 = queryFolded[0]
        val q1 = if (qLen >= 2) queryFolded[1] else '\u0000'
        val typoRaw = ArrayList<RawCandidate>(maxResults + 4)
        for (idx in 0 until scanLimit) {
            val f = folded[idx]
            if (f.isEmpty() || abs(f.length - qLen) > 1) continue
            val firstCharMatches = f[0] == q0
            val firstTwoSwapped = f.length >= 2 && qLen >= 2 && f[0] == q1 && f[1] == q0
            if (!firstCharMatches && !firstTwoSwapped) continue
            if (!isDamerauDistanceOne(queryFolded, f)) continue
            typoRaw.add(RawCandidate(word = words[idx], exactFold = false, exactDiacritic = false, rank = idx))
            if (typoRaw.size >= maxResults + 6) break
        }
        if (typoRaw.isNotEmpty()) {
            val combined = ArrayList<RawCandidate>(raw.size + typoRaw.size)
            combined.addAll(raw)
            combined.addAll(typoRaw)
            result = materialize(combined, currentWord, allCaps, capitalizeFirst, maxResults)
        }
        return result
    }

    private fun hasLearnedPrefix(queryFolded: String): Boolean {
        if (learnedWords.isEmpty()) return false
        for (key in learnedWords.keys) {
            if (foldAscii(key).startsWith(queryFolded)) return true
        }
        return false
    }

    private fun trailingWordToken(text: String): String {
        var start = text.length
        while (start > 0) {
            val c = text[start - 1]
            if (c.isLetterOrDigit() || c == '\'' || c == '-' || c == '\u2019') {
                start--
            } else {
                break
            }
        }
        return text.substring(start)
    }

    private fun extractPhrasePrefix(text: String): String {
        var i = text.length
        var start = i
        var words = 0
        var inWord = false
        var consumed = 0
        while (i > 0 && consumed < MAX_PHRASE_CHARS) {
            val c = text[i - 1]
            if (c == '\n' || c in ".!?,;:/") break
            val isWord = c.isLetterOrDigit() || c == '\'' || c == '-' || c == '\u2019'
            if (isWord) {
                if (!inWord) {
                    if (words >= MAX_PHRASE_WORDS) break
                    words++
                    inWord = true
                }
                start = i - 1
                i--
                consumed++
            } else if (c == ' ' || c == '\t') {
                if (words == 0) break
                inWord = false
                i--
                consumed++
            } else {
                break
            }
        }
        if (start >= text.length) return ""
        return text.substring(start).trim()
    }

    private fun shouldSearchTitles(phrasePrefix: String): Boolean {
        if (phrasePrefix.isEmpty()) return false
        return phrasePrefix.length >= 3 || (phrasePrefix.contains(' ') && phrasePrefix.length >= 2)
    }

    private fun startsWithArticle(folded: String): Boolean {
        for (article in ARTICLES) {
            if (folded.startsWith(article)) return true
        }
        return false
    }

    private fun findBestPhraseTitleMatch(data: TitleData, phrasePrefix: String): PhraseMatch? {
        // Generate suffixes of the phrase from longest to shortest (most recent 1..4 words).
        val starts = ArrayList<Int>(4)
        starts.add(0)
        for (i in 1 until phrasePrefix.length) {
            if (phrasePrefix[i - 1] == ' ' && phrasePrefix[i] != ' ') starts.add(i)
        }
        for (suffixStart in starts) {
            val suffix = phrasePrefix.substring(suffixStart).trim()
            if (!shouldSearchTitles(suffix)) continue
            val query = foldAscii(suffix)
            if (query.isEmpty()) continue
            val allowStripped = !suffix.contains(' ') || !startsWithArticle(query)
            val matches = findTitleMatches(data, query, allowStripped)
            if (matches.isNotEmpty()) {
                return PhraseMatch(matches, suffix.length)
            }
        }
        return null
    }

    private fun findTitleMatches(
        data: TitleData,
        queryFolded: String,
        allowStripped: Boolean,
    ): List<TitleMatch> {
        val found = HashMap<Int, TitleMatch>(32)
        collectPrefixHits(
            keys = data.folded,
            sorted = data.sortedIndices,
            query = queryFolded,
            onHit = { idx ->
                val exact = data.folded[idx] == queryFolded
                found[idx] = TitleMatch(data.titles[idx], idx, exact)
            },
        )
        if (allowStripped) {
            collectPrefixHits(
                keys = data.strippedFolded,
                sorted = data.sortedStrippedIndices,
                query = queryFolded,
                onHit = { idx ->
                    if (idx !in found) {
                        val key = data.strippedFolded[idx]
                        val exact = key == queryFolded
                        found[idx] = TitleMatch(data.titles[idx], idx, exact)
                    }
                },
            )
        }
        if (found.isEmpty()) return emptyList()
        val list = ArrayList<TitleMatch>(found.values)
        list.sortWith(titleComparator)
        return list
    }

    private fun collectPrefixHits(
        keys: Array<out String?>,
        sorted: IntArray,
        query: String,
        onHit: (Int) -> Unit,
    ) {
        var lo = 0
        var hi = sorted.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            val key = keys[sorted[mid]] ?: ""
            if (key < query) lo = mid + 1 else hi = mid
        }
        var pos = lo
        var hits = 0
        while (pos < sorted.size && hits < TITLE_SCAN_LIMIT) {
            val idx = sorted[pos]
            val key = keys[idx] ?: break
            if (!key.startsWith(query)) break
            onHit(idx)
            hits++
            pos++
        }
    }

    fun learnWord(word: String) {
        if (!isValidLearnableWord(word)) return
        val next = ((learnedWords.remove(word) ?: 0) + 1).coerceAtMost(1_000_000)
        learnedWords[word] = next
        trimLearnedWords()
        val payload = buildString {
            for ((key, count) in learnedWords) {
                append(key).append('\t').append(count).append('\n')
            }
        }
        executor.execute {
            try {
                learnedPrefs.edit().putString(KEY_LEARNED, payload).apply()
            } catch (_: Throwable) {
                // Persistence is best-effort; keep the in-memory learning.
            }
        }
    }

    private fun materialize(
        raw: List<RawCandidate>,
        prefix: String,
        allCaps: Boolean,
        capitalizeFirst: Boolean,
        maxResults: Int,
    ): List<String> {
        if (raw.isEmpty()) return emptyList()
        val out = ArrayList<String>(maxResults)
        val seen = HashSet<String>(maxResults * 2)
        for (candidate in raw) {
            val transformed = when {
                allCaps -> candidate.word.uppercase()
                capitalizeFirst -> candidate.word.replaceFirstChar { it.uppercase() }
                else -> candidate.word
            }
            if (seen.add(transformed.lowercase())) {
                out.add(transformed)
                if (out.size >= maxResults) break
            }
        }
        return out
    }

    private fun loadLearnedWords() {
        val raw = try {
            learnedPrefs.getString(KEY_LEARNED, null)
        } catch (_: Throwable) {
            null
        } ?: return
        if (raw.isEmpty()) return
        for (line in raw.lineSequence()) {
            if (line.isEmpty()) continue
            val tab = line.lastIndexOf('\t')
            if (tab <= 0) continue
            val word = line.substring(0, tab)
            val count = line.substring(tab + 1).toIntOrNull() ?: 1
            if (isValidLearnableWord(word)) {
                learnedWords[word] = (learnedWords[word] ?: 0) + count.coerceAtLeast(1)
            }
        }
        trimLearnedWords()
    }

    private fun trimLearnedWords() {
        while (learnedWords.size > MAX_LEARNED) {
            var victimKey: String? = null
            var victimCount = Int.MAX_VALUE
            for ((key, count) in learnedWords) {
                if (count < victimCount) {
                    victimCount = count
                    victimKey = key
                }
            }
            if (victimKey == null) break
            learnedWords.remove(victimKey)
        }
    }

    private fun isValidLearnableWord(word: String): Boolean {
        if (word.length < 3 || word.length > 30) return false
        if (!word.first().isLetter()) return false
        for (ch in word) {
            if (!ch.isLetter() && ch != '\'' && ch != ' ' && ch != '-' && ch != ':' && ch != '!' && ch != '?' && ch != '&' && ch != '.') {
                return false
            }
        }
        return true
    }

    private fun buildDictionary(rawResId: Int): DictionaryData {
        val wordList = ArrayList<String>(30000)
        try {
            resources.openRawResource(rawResId).use { rawStream ->
                GZIPInputStream(rawStream).bufferedReader(Charsets.UTF_8).use { reader ->
                    while (true) {
                        val line = reader.readLine() ?: break
                        val trimmed = line.trim()
                        if (trimmed.isNotEmpty()) wordList.add(trimmed)
                    }
                }
            }
        } catch (_: Throwable) {
            // Fall through with whatever was read; an empty dictionary degrades gracefully.
        }
        val words = wordList.toTypedArray()
        val folded = Array(words.size) { foldAscii(words[it]) }
        val sorted = sortIndicesByFolded(folded)
        val topFolded = HashSet<String>(TOP_WORD_COUNT * 2)
        val topCount = min(TOP_WORD_COUNT, folded.size)
        for (i in 0 until topCount) topFolded.add(folded[i])
        return DictionaryData(words, folded, sorted, topFolded)
    }

    private fun buildTitleData(rawResId: Int): TitleData {
        val titleList = ArrayList<String>(7000)
        try {
            resources.openRawResource(rawResId).use { rawStream ->
                GZIPInputStream(rawStream).bufferedReader(Charsets.UTF_8).use { reader ->
                    while (true) {
                        val line = reader.readLine() ?: break
                        val trimmed = line.trim()
                        if (trimmed.isNotEmpty()) titleList.add(trimmed)
                    }
                }
            }
        } catch (_: Throwable) {
            // Missing title list degrades gracefully to word suggestions only.
        }
        val titles = titleList.toTypedArray()
        val folded = Array(titles.size) { foldAscii(titles[it]) }
        val sorted = sortIndicesByFolded(folded)

        val strippedFolded = arrayOfNulls<String>(titles.size)
        val strippedIndicesList = ArrayList<Int>(titles.size)
        for (i in folded.indices) {
            val f = folded[i]
            var stripped: String? = null
            for (article in ARTICLES) {
                if (f.startsWith(article) && f.length > article.length) {
                    stripped = f.substring(article.length)
                    break
                }
            }
            if (stripped != null) {
                strippedFolded[i] = stripped
                strippedIndicesList.add(i)
            }
        }
        val strippedIndices = strippedIndicesList.toIntArray()
        if (strippedIndices.size > 1) {
            val boxed = strippedIndices.sortedWith(Comparator { a, b ->
                (strippedFolded[a] ?: "").compareTo(strippedFolded[b] ?: "")
            })
            for (i in boxed.indices) strippedIndices[i] = boxed[i]
        }
        return TitleData(titles, folded, sorted, strippedFolded, strippedIndices)
    }

    private fun sortIndicesByFolded(folded: Array<String>): IntArray {
        val n = folded.size
        val indices = IntArray(n) { it }
        if (n <= 1) return indices
        val tmp = IntArray(n)
        mergeSort(folded, indices, tmp, 0, n)
        return indices
    }

    private fun mergeSort(
        folded: Array<String>,
        indices: IntArray,
        tmp: IntArray,
        lo: Int,
        hi: Int,
    ) {
        if (hi - lo <= 1) return
        val mid = (lo + hi) ushr 1
        mergeSort(folded, indices, tmp, lo, mid)
        mergeSort(folded, indices, tmp, mid, hi)
        var i = lo
        var j = mid
        var k = lo
        while (i < mid && j < hi) {
            if (folded[indices[i]] <= folded[indices[j]]) {
                tmp[k++] = indices[i++]
            } else {
                tmp[k++] = indices[j++]
            }
        }
        while (i < mid) tmp[k++] = indices[i++]
        while (j < hi) tmp[k++] = indices[j++]
        for (t in lo until hi) indices[t] = tmp[t]
    }

    private companion object {
        const val PREFS_LEARNED = "lunar_keyboard_learned_words"
        const val KEY_LEARNED = "words"
        const val MAX_LEARNED = 300
        const val PREFIX_SCAN_LIMIT = 600
        const val TYPO_SCAN_LIMIT = 5000
        const val TOP_WORD_COUNT = 600
        const val TITLE_SCAN_LIMIT = 800
        const val MAX_PHRASE_CHARS = 28
        const val MAX_PHRASE_WORDS = 4
        val ARTICLES = arrayOf("the ", "der ", "die ", "das ")

        val candidateComparator = Comparator<RawCandidate> { a, b ->
            if (a.exactFold != b.exactFold) return@Comparator if (a.exactFold) -1 else 1
            if (a.exactDiacritic != b.exactDiacritic) {
                return@Comparator if (a.exactDiacritic) -1 else 1
            }
            a.rank.compareTo(b.rank)
        }

        val titleComparator = Comparator<TitleMatch> { a, b ->
            if (a.exact != b.exact) return@Comparator if (a.exact) -1 else 1
            a.idx.compareTo(b.idx)
        }
    }
}

internal fun foldAscii(text: String): String {
    val sb = StringBuilder(text.length + 4)
    for (raw in text) {
        when (val c = raw.lowercaseChar()) {
            'ä', 'á', 'à', 'â' -> sb.append('a')
            'ö', 'ó', 'ò', 'ô' -> sb.append('o')
            'ü', 'ú', 'ù', 'û' -> sb.append('u')
            'ß' -> sb.append("ss")
            'é', 'è', 'ê' -> sb.append('e')
            'í', 'ì', 'î' -> sb.append('i')
            'ñ' -> sb.append('n')
            'ç' -> sb.append('c')
            else -> sb.append(c)
        }
    }
    return sb.toString()
}

private fun isDiacriticChar(ch: Char): Boolean = when (ch.lowercaseChar()) {
    'ä', 'ö', 'ü', 'ß', 'é', 'è', 'ê', 'á', 'à', 'â',
    'í', 'ì', 'î', 'ó', 'ò', 'ô', 'ú', 'ù', 'û', 'ñ', 'ç',
    -> true

    else -> false
}

/**
 * Returns true iff [a] and [b] differ by exactly one Damerau-Levenshtein edit
 * (one substitution, insertion, deletion, or adjacent transposition).
 */
private fun isDamerauDistanceOne(a: String, b: String): Boolean {
    if (a == b) return false
    val la = a.length
    val lb = b.length
    if (abs(la - lb) > 1) return false
    if (la == lb) {
        var i = 0
        while (i < la && a[i] == b[i]) i++
        if (i == la) return false
        // Single substitution.
        var j = i + 1
        while (j < la && a[j] == b[j]) j++
        if (j == la) return true
        // Adjacent transposition.
        if (i + 1 < la && a[i] == b[i + 1] && a[i + 1] == b[i]) {
            var k = i + 2
            while (k < la && a[k] == b[k]) k++
            if (k == la) return true
        }
        return false
    }
    val short = if (la < lb) a else b
    val long = if (la < lb) b else a
    var i = 0
    while (i < short.length && short[i] == long[i]) i++
    var j = i
    while (j < short.length && short[j] == long[j + 1]) j++
    return j == short.length
}

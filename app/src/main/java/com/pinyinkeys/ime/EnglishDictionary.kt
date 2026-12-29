package com.pinyinkeys.ime

import android.content.Context
import android.util.Log

/**
 * Offline English word list for suggestions and autocorrect.
 * Data: assets/en_words.txt (words from AOSP LatinIME, Apache 2.0; frequencies from
 * wordfreq, CC BY-SA 4.0; see DICTIONARY_NOTICE.txt), "word<TAB>frequency" per line, most common first. Everything stays in memory.
 */
class EnglishDictionary private constructor(
    /** lowercase word -> (word as written, frequency 0-255) */
    private val byLower: HashMap<String, Pair<String, Int>>,
    /** all lowercase words, sorted, for prefix search */
    private val sorted: Array<String>,
) {
    /** Words you always write with a capital (names...), lowercase; learned on the phone. */
    @Volatile var capWords: Set<String> = emptySet()

    /** Words the user chose to keep (e.g. by undoing an autocorrect); never "corrected". */
    @Volatile var userWords: Set<String> = emptySet()

    /** Compact flat-array Prefix Trie for fast spatial beam search & fuzzy prefix completion. */
    private val trie: WordTrie by lazy { WordTrie.build(byLower) }

    /** Pre-builds the Prefix Trie off the UI thread during keyboard startup. */
    fun warmTrie() { trie }

    /** Optional real measured key centers (in normalized key-width units), updated from Compose layout. */
    @Volatile private var measuredKeyPos: Map<Char, Pair<Float, Float>>? = null

    /** Updates spatial key positions from real measured Compose key Rects (adapts to one-handed / tall keys). */
    fun updateKeyGeometry(rects: Map<Char, androidx.compose.ui.geometry.Rect>) {
        if (rects.size < 20) return
        val avgW = rects.values.map { it.width }.average().toFloat()
        val avgH = rects.values.map { it.height }.average().toFloat()
        if (avgW <= 1f || avgH <= 1f) return
        val ref = rects['q'] ?: rects.values.first()
        val map = HashMap<Char, Pair<Float, Float>>(rects.size + 10)
        for ((ch, r) in rects) {
            map[ch] = ((r.center.x - ref.center.x) / avgW + 0.5f) to ((r.center.y - ref.center.y) / avgH)
        }
        // Keep number-row positions just above the top letter row.
        "1234567890".forEachIndexed { idx, c ->
            val below = "qwertyuiop"[idx]
            val p = map[below]
            map[c] = if (p != null) p.first to (p.second - 1f) else (idx + 0.5f to -1f)
        }
        measuredKeyPos = map
    }

    private fun keyPos(c: Char): Pair<Float, Float>? = measuredKeyPos?.get(c) ?: KEY_POS[c]

    /** Every word (as written) with its frequency, plus your own words; for glide typing. */
    fun forEachWord(action: (String, Int) -> Unit) {
        for ((w, f) in byLower.values) action(w, f)
        for (u in userWords) if (u !in byLower) action(u, 120)
    }

    fun frequency(word: String): Int = byLower[word.lowercase()]?.second ?: -1
    fun isWord(word: String) = word.lowercase().let { it in byLower || it in userWords }

    /**
     * Contractions typed without the apostrophe ("arent" -> "aren't", "im" -> "I'm").
     * Covers both unambiguous contractions (even if an obscure homograph exists in the
     * dictionary, like "cant" / "wont") and general single-apostrophe insertions.
     */
    private fun apostropheFix(lower: String): String? {
        ALWAYS_CONTRACTIONS[lower]?.let { return it }
        if (lower.length < 2) return null
        var best: Pair<String, Int>? = null
        for (i in 1 until lower.length) {
            val w = lower.substring(0, i) + "'" + lower.substring(i)
            val f = byLower[w]?.second ?: continue
            if (best == null || f > best.second) best = w to f
        }
        return best?.first
    }

    /** Context-dependent contraction partner when [lower] is also a real word ("ill" <-> "I'll"). */
    fun ambiguousContraction(lower: String): String? = AMBIGUOUS_CONTRACTIONS[lower]

    /**
     * Checks if two adjacent words [prev] + [curr] were an accidental space inside a common
     * compound word ("to gether" -> "together", "be cause" -> "because", "some thing" -> "something").
     */
    fun compoundMerge(prev: String, curr: String, lmPairCount: ((String, String) -> Int)? = null): String? {
        val p = prev.lowercase()
        val c = curr.lowercase()
        val merged = COMPOUND_MERGES["$p $c"] ?: return null
        if (p in userWords && c in userWords) return null
        // Never merge if the two-word phrase itself is genuinely frequent in the LM.
        val pairCount = lmPairCount?.invoke(p, c) ?: 0
        if (pairCount >= 40) return null
        return matchCase(written(merged), prev)
    }

    /** Single-pass result returned by [analyze], eliminating duplicate suggest + autocorrect work. */
    data class WordAnalysis(
        val suggestions: List<String>,
        val autocorrect: String?,
        /** Top scored hypotheses (lowercase word -> base score in nats) for retroactive post-space fix. */
        val hypotheses: List<Pair<String, Double>>,
    )

    /**
     * Your personal touch habits: for each letter, how far off-centre you usually hit it
     * (learned from words you didn't correct). Taps are judged relative to that, not the
     * key's exact centre.
     */
    @Volatile var touchBias: Map<Char, Touch> = emptyMap()

    /**
     * Words with digits are left alone (numbers, "2nd", "covid19"), except one digit in
     * the middle or at the end of a word of letters: that's a slip onto the number row.
     */
    private fun isWordWithSlip(typed: String): Boolean {
        val digits = typed.count { it.isDigit() }
        return digits == 0 || (digits == 1 && !typed[0].isDigit() && typed.count { it.isLetter() } >= 2)
    }

    /** Words you picked over what you typed (typed -> picked): shown first next time. */
    @Volatile var preferred: Map<String, String> = emptyMap()

    /** Typos you've fixed yourself before (typed -> what you picked), learned on the phone. */
    @Volatile var learnedFixes: Map<String, String> = emptyMap()

    /*
     * How words are scored ("noisy channel", like other keyboards): every candidate gets
     *   log-likelihood of the word itself (how common it is, [logP])
     * + how well it fits the sentence so far ([boost], from NextWords; in the same units)
     * - how unlikely your taps are if you meant it ([COST] x the edit cost below).
     * Units are "nats" (natural log); +1 nat means about 2.7x more likely.
     */

    /** How common [w] is, in nats. The file's 0-255 column is (zipf - 1) x 40. */
    private fun logP(lower: String): Double =
        (byLower[lower]?.second ?: if (lower in userWords) USER_WORD_FREQ else 0).toDouble() / FREQ_PER_NAT

    private fun written(lower: String) =
        if (lower in capWords) lower.replaceFirstChar { it.uppercaseChar() } else byLower[lower]?.first ?: lower

    /**
     * Up to [n] suggestions for a partly typed [typed] word, best first: your own past
     * fixes and picks, likely corrections (using where you actually tapped, [touches]),
     * completions and word splits ("ofthe" -> "of the"), ranked as described above.
     */
    fun suggest(
        typed: String,
        n: Int = 3,
        boost: Map<String, Double> = emptyMap(),
        touches: List<Touch?> = emptyList(),
        lm: ((String) -> Double)? = null,
        bigramScore: ((String, String) -> Double)? = null,
    ): List<String> = analyze(
        typed = typed,
        n = n,
        boost = boost,
        touches = touches,
        lm = lm,
        bigramScore = bigramScore,
        computeAutocorrect = false,
    ).suggestions

    /**
     * Single-pass suggestion + autocorrect + hypothesis ranking for [typed].
     * Runs `corrections()`, `spatialMatch()`, and `bestSplit()` once instead of twice per keystroke.
     */
    fun analyze(
        typed: String,
        n: Int = 3,
        boost: Map<String, Double> = emptyMap(),
        touches: List<Touch?> = emptyList(),
        lm: ((String) -> Double)? = null,
        bigramScore: ((String, String) -> Double)? = null,
        computeAutocorrect: Boolean = true,
        useLearned: Boolean = true,
    ): WordAnalysis {
        if (typed.isEmpty() || !isWordWithSlip(typed)) return WordAnalysis(emptyList(), null, emptyList())
        val lower = typed.lowercase()
        val known = lower in byLower
        val scores = HashMap<String, Double>()
        // Blend personal/phrase boosts with NgramModel without double-counting Tatoeba.
        fun ctx(w: String): Double {
            val b = boost[w] ?: 0.0
            val l = (lm?.invoke(w) ?: 0.0) * LM_WEIGHT
            return if (b > 0.0 && l > 0.0) maxOf(b, l) + 0.35 * minOf(b, l) else b + l
        }
        fun consider(w: String, score: Double) {
            if (score > (scores[w] ?: Double.NEGATIVE_INFINITY)) scores[w] = score
        }

        preferred[lower]?.let { consider(it, logP(it) + 8.0 + ctx(it)) }
        learnedFixes[lower]?.let { consider(it, logP(it) + 6.0 + ctx(it)) }
        if (known || lower in userWords) consider(lower, logP(lower) + 2.5 + ctx(lower))
        if (lower in userWords) consider(lower, 20.0)
        apostropheFix(lower)?.let { c -> consider(c.lowercase(), logP(c.lowercase()) + 3.5 + ctx(c.lowercase())) }
        ambiguousContraction(lower)?.let { c -> consider(c.lowercase(), logP(c.lowercase()) + 2.0 + ctx(c.lowercase())) }

        // Completions: words starting with what's typed (a small cost per missing letter).
        var i = lowerBound(lower)
        var seen = 0
        var bestCompletion: Pair<String, Double>? = null
        var bestCompletionCost = 0.0
        while (i < sorted.size && sorted[i].startsWith(lower) && seen < 3000) {
            val w = sorted[i]
            if (w != lower) {
                val missing = w.length - lower.length
                val compScore = logP(w) - COMPLETION_COST * missing + ctx(w)
                consider(w, compScore)
                if (!known && lower.length >= 3 && missing <= 4 && (byLower[w]?.second ?: 0) >= MIN_FIX_FREQ) {
                    val cost = 0.25 * missing
                    val acScore = logP(w) - cost * COST + ctx(w)
                    if (bestCompletion == null || acScore > bestCompletion.second) {
                        bestCompletion = w to acScore
                        bestCompletionCost = cost
                    }
                }
            }
            i++; seen++
        }

        // Single-pass Trie spatial beam search: produces whole-word corrections, multi-slip
        // matches ("domerhinf" -> "something"), AND fuzzy prefix completions ("tommor" -> "tomorrow")
        // in <1.5 ms without scanning all 79k words or allocating thousands of strings.
        val beamMaxCost = if (lower.length >= 5) (0.6 + 0.3 * lower.length).coerceAtMost(2.4) else 1.85
        val beamMatches = if (lower.length >= 2) {
            trie.search(
                typed = lower,
                touches = touches,
                subCost = ::subCost,
                isNeighbour = { a, b -> b in (NEIGHBOURS[a] ?: "") },
                maxCost = beamMaxCost,
                beamWidth = 56,
                includeCompletions = true,
            )
        } else emptyList()

        val corr = ArrayList<Pair<String, Double>>(beamMatches.size)
        for (m in beamMatches) {
            if (m.missing == 0) {
                corr += m.word to m.cost
                consider(m.word, logP(m.word) - m.cost * COST + ctx(m.word))
            } else {
                // Fuzzy prefix completion: e.g. "tommor" -> "tomorrow", "becu" -> "because".
                consider(m.word, logP(m.word) - m.cost * COST - COMPLETION_COST * m.missing + ctx(m.word))
            }
        }
        val split = if (lower.length >= 2 && !known) bestSplit(lower, boost, bigramScore) else null
        split?.let { (w, s) -> consider(w, s) }

        for ((w, b) in boost) {
            if (w.startsWith(lower) && w != lower && w !in scores) {
                consider(w, logP(w).coerceAtLeast(USER_WORD_FREQ / FREQ_PER_NAT) - COMPLETION_COST * (w.length - lower.length) + b)
            }
        }

        val suggestionList = scores.entries.sortedByDescending { it.value }.take(n)
            .map { matchCase(written(it.key), typed) }

        val auto = if (computeAutocorrect) {
            pickAutocorrect(
                typed = typed,
                lower = lower,
                known = known,
                touches = touches,
                useLearned = useLearned,
                ctx = ::ctx,
                corr = corr,
                bestCompletion = bestCompletion,
                bestCompletionCost = bestCompletionCost,
                spatial = null,
                split = split,
            )
        } else null

        // Build compact top-5 hypotheses for retroactive post-space correction.
        val hyps = buildHypotheses(lower, known, corr, ::ctx)
        return WordAnalysis(suggestionList, auto, hyps)
    }

    /**
     * Retroactive post-space contextual correction (Gboard-style): after the *next* word
     * [nextWord] is finished, re-evaluate the top hypotheses of the previous word using
     * bidirectional context P(nextWord | prevBefore, candidate). Returns the replacement
     * for [committedPrev] if a runner-up clearly beats it, else null.
     */
    fun retroactiveFix(
        committedPrev: String,
        prevHypotheses: List<Pair<String, Double>>,
        prevBefore: List<String>,
        nextWord: String,
        nextBoost: (word: String, before: List<String>) -> Double,
    ): String? {
        if (prevHypotheses.size < 2 || committedPrev.length < 2) return null
        val curLower = committedPrev.lowercase()
        if (curLower in userWords) return null
        val nextLower = nextWord.lowercase()
        if (nextLower.isEmpty() || !nextLower[0].isLetter()) return null

        val prefix = prevBefore.takeLast(1)
        val curBase = prevHypotheses.firstOrNull { it.first == curLower }?.second
            ?: (logP(curLower) + KEEP_BONUS)
        val curTotal = curBase + RETRO_LM_WEIGHT * nextBoost(nextLower, prefix + curLower)

        var bestCand: String? = null
        var bestMargin = 0.0
        for ((cand, baseScore) in prevHypotheses) {
            if (cand == curLower || cand.isEmpty()) continue
            val total = baseScore + RETRO_LM_WEIGHT * nextBoost(nextLower, prefix + cand)
            // Ambiguous contractions and classic confusion pairs use a tighter threshold.
            val isContraction = AMBIGUOUS_CONTRACTIONS[curLower]?.equals(cand, ignoreCase = true) == true
            val isConfusion = CONFUSION_PAIRS[curLower]?.contains(cand) == true
            val needed = when {
                isContraction -> 1.4
                isConfusion -> 1.8
                else -> RETRO_MARGIN
            }
            val margin = total - curTotal
            if (margin >= needed && margin > bestMargin) {
                bestMargin = margin
                bestCand = cand
            }
        }
        return bestCand?.let { matchCase(written(it), committedPrev) }
    }

    private fun buildHypotheses(
        lower: String,
        known: Boolean,
        corr: List<Pair<String, Double>>,
        ctx: (String) -> Double,
    ): List<Pair<String, Double>> {
        val map = HashMap<String, Double>()
        fun offer(w: String, sc: Double) {
            if (sc > (map[w] ?: Double.NEGATIVE_INFINITY)) map[w] = sc
        }
        if (known) offer(lower, logP(lower) + ctx(lower) + KEEP_BONUS)
        // Include ambiguous contraction partner with minimal switching penalty.
        AMBIGUOUS_CONTRACTIONS[lower]?.lowercase()?.let { c ->
            offer(c, logP(c) + ctx(c) + 0.35)
        }
        // Include classic real-word confusion pairs (form/from, to/too, there/their, etc.).
        CONFUSION_PAIRS[lower]?.forEach { alt ->
            if (alt in byLower) offer(alt, logP(alt) + ctx(alt) - 0.6)
        }
        // Include cheap 1-edit real-word neighbors (e.g., spatial slips).
        for ((w, cost) in corr) {
            if (cost <= 0.65 && (byLower[w]?.second ?: 0) >= MIN_FIX_FREQ) {
                offer(w, logP(w) - cost * COST + ctx(w))
            }
        }
        return map.entries.sortedByDescending { it.value }.take(5).map { it.key to it.value }
    }

    /**
     * The word to autocorrect [typed] to when space is pressed, or null to leave it.
     * Order: your own past fix or pick for this typo; unambiguous contraction; context-scored
     * ambiguous contraction; then the best candidate one or two slips away (or two words run
     * together), if it's clearly more likely. A real word you typed is only replaced on strong evidence.
     */
    fun autocorrect(
        typed: String,
        touches: List<Touch?> = emptyList(),
        boost: Map<String, Double> = emptyMap(),
        useLearned: Boolean = true,
        lm: ((String) -> Double)? = null,
        bigramScore: ((String, String) -> Double)? = null,
    ): String? = analyze(
        typed = typed,
        n = 1,
        boost = boost,
        touches = touches,
        lm = lm,
        bigramScore = bigramScore,
        computeAutocorrect = true,
        useLearned = useLearned,
    ).autocorrect

    private fun pickAutocorrect(
        typed: String,
        lower: String,
        known: Boolean,
        touches: List<Touch?>,
        useLearned: Boolean,
        ctx: (String) -> Double,
        corr: List<Pair<String, Double>>,
        bestCompletion: Pair<String, Double>?,
        bestCompletionCost: Double,
        spatial: Pair<String, Double>?,
        split: Pair<String, Double>?,
    ): String? {
        // A name you always capitalise, typed in lowercase: capitalise it.
        if (typed == lower && lower in capWords) return written(lower)
        if (lower in userWords) return null
        if (useLearned) {
            if (!known) preferred[lower]?.let { return matchCase(written(it), typed) }
            learnedFixes[lower]?.let { return matchCase(written(it), typed) }
        }
        // Unambiguous contractions always win (even when an archaic homograph like "cant"/"wont" is in dict).
        ALWAYS_CONTRACTIONS[lower]?.let { return matchCase(it, typed) }
        if (!known) apostropheFix(lower)?.let { return matchCase(written(it), typed) }
        if (typed == "i") return "I"
        // A single letter other than "a"/"I", tapped right next to I or A: you meant that.
        if (lower.length == 1 && lower[0] !in "ai") {
            val t = touches.firstOrNull() ?: return null
            return when {
                subCost(lower[0], 'i', t) <= 0.35 -> "I"
                subCost(lower[0], 'a', t) <= 0.35 -> matchCase("a", typed)
                else -> null
            }
        }
        // "i'm", "i'll", "i've", "i'd" typed with the apostrophe: capital I.
        if (lower.startsWith("i'") && typed.startsWith("i") && known) return "I" + typed.substring(1)
        if (lower.length < 2 || !isWordWithSlip(typed)) return null

        // Ambiguous real-word contraction (ill/I'll, were/we're, well/we'll, its/it's, id/I'd):
        // let left context pick the contraction with a lower switching barrier than arbitrary words.
        AMBIGUOUS_CONTRACTIONS[lower]?.let { contracted ->
            val cLower = contracted.lowercase()
            val keepScore = logP(lower) + ctx(lower)
            val contrScore = logP(cLower) + ctx(cLower)
            if (contrScore - keepScore >= AMBIGUOUS_CONTRACTION_MARGIN) {
                return matchCase(contracted, typed)
            }
        }

        var best: String? = null
        var bestScore = Double.NEGATIVE_INFINITY
        var bestCost = 0.0
        val maxFixAllowed = if (lower.length >= 5) (0.5 + 0.25 * lower.length).coerceAtLeast(MAX_FIX_COST) else MAX_FIX_COST
        for ((w, cost) in corr) {
            val f = byLower[w]?.second ?: continue
            if (f < MIN_FIX_FREQ) continue
            val score = logP(w) - cost * COST + ctx(w)
            if (score > bestScore) { best = w; bestScore = score; bestCost = cost }
        }
        if (bestCompletion != null && bestCompletion.second > bestScore) {
            best = bestCompletion.first
            bestScore = bestCompletion.second
            bestCost = bestCompletionCost
        }
        if (spatial != null) {
            val (w, cost) = spatial
            val score = logP(w) - cost * COST + ctx(w)
            if (score > bestScore) { best = w; bestScore = score; bestCost = minOf(cost, MAX_FIX_COST) }
        }
        if (split != null && split.second > bestScore) {
            best = split.first
            bestScore = split.second
            bestCost = 1.0
        }
        val pick = best ?: return null
        return if (known) {
            val keep = logP(lower) + ctx(lower) + KEEP_BONUS
            if (bestCost <= 0.6 && bestScore - keep >= REAL_WORD_MARGIN) matchCase(written(pick), typed) else null
        } else {
            if (bestCost > maxFixAllowed) null else matchCase(if (' ' in pick) pick else written(pick), typed)
        }
    }

    /**
     * The best same-length word where every typed letter is the intended key or one next
     * to it, with the summed slip cost (at most a quarter per letter plus a half), or null.
     */
    private fun spatialMatch(lower: String, touches: List<Touch?>): Pair<String, Double>? {
        val limit = 0.5 + 0.25 * lower.length
        var best: Pair<String, Double>? = null
        var bestScore = Double.NEGATIVE_INFINITY
        for ((key, entry) in byLower) {
            if (key.length != lower.length || entry.second < MIN_FIX_FREQ) continue
            var cost = 0.0
            for (i in key.indices) {
                val c = key[i]; val t = lower[i]
                if (c == t) continue
                if (c !in (NEIGHBOURS[t] ?: "")) { cost = Double.MAX_VALUE; break }
                cost += subCost(t, c, touches.getOrNull(i))
                if (cost > limit) break
            }
            if (cost > limit) continue
            val score = logP(key) - cost * COST
            if (score > bestScore) { bestScore = score; best = key to cost }
        }
        return best
    }

    /**
     * Invisible key resizing: a tap near the edge between two keys becomes the letter that
     * makes a more likely word. [prefix] is the word typed so far (lowercase letters),
     * [typed] the key that was hit and [touch] where on it. A tap near the key's centre
     * always stays that key; elsewhere the spot (how far from each key) and the words the
     * letter would lead to are weighed together.
     */
    fun resolveTap(prefix: String, typed: Char, touch: Touch): Char {
        val pos = keyPos(typed) ?: return typed
        if (typed !in 'a'..'z' || prefix.any { it !in 'a'..'z' && it != '\'' }) return typed
        val bias = touchBias[typed]
        val x = pos.first + touch.dx - (bias?.dx ?: 0f)
        val y = pos.second + touch.dy - (bias?.dy ?: 0f)
        fun dist2(c: Char): Double {
            val p = keyPos(c) ?: KEY_POS.getValue(c)
            val dx = (x - p.first).toDouble(); val dy = ((y - p.second) * 0.85f).toDouble()
            return dx * dx + dy * dy
        }
        if (dist2(typed) < CENTRE * CENTRE) return typed
        fun score(c: Char) = -dist2(c) / (2 * TAP_SIGMA * TAP_SIGMA) + TAP_PRIOR * kotlin.math.ln(prefixMass(prefix + c) + 1e-3)
        var best = typed
        var bestScore = score(typed)
        for (c in NEIGHBOURS[typed] ?: "") {
            if (c !in 'a'..'z' || dist2(c) > 1.0) continue
            val sc = score(c)
            if (sc > bestScore + TAP_MARGIN) { best = c; bestScore = sc }
        }
        return best
    }

    // Cached "how much of the language starts with this?" (sum of word probabilities).
    private val massCache = java.util.concurrent.ConcurrentHashMap<String, Double>()

    private fun prefixMass(p: String): Double {
        massCache[p]?.let { return it }
        var sum = 0.0
        var i = lowerBound(p)
        var seen = 0
        while (i < sorted.size && sorted[i].startsWith(p) && seen < 20000) {
            sum += kotlin.math.exp(logP(sorted[i]) - 14.0); i++; seen++
        }
        if (massCache.size > 20000) massCache.clear()
        massCache[p] = sum
        return sum
    }

    /**
     * Is [fix] a believable correction of [typo] (worth learning)? It must be a real word
     * reachable by a couple of likely slips, or a completion of a few letters. Rules out
     * one-letter "typos" and unrelated swaps like "v" -> "so".
     */
    fun isPlausibleFix(typo: String, fix: String): Boolean {
        if (typo.length < 2 || typo == fix || !isWord(fix)) return false
        if (fix.startsWith(typo) && fix.length - typo.length <= 4) return true
        val cost = corrections(typo, emptyList()).firstOrNull { it.first == fix }?.second ?: return false
        return cost <= MAX_LEARN_COST
    }

    /** True if autocorrect already turns [typo] into [fix] without being taught. */
    fun fixesOnItsOwn(typo: String, fix: String): Boolean =
        autocorrect(typo, useLearned = false)?.equals(fix, ignoreCase = true) == true

    /**
     * Two words run together or with a slip instead of space: "ofthe" -> "of the",
     * "alot" -> "a lot", "thebcat" -> "the cat" (b/n/v/c/m are next to the space bar).
     * Incorporates [bigramScore] P(r | l) so natural pairs win reliably.
     */
    private fun bestSplit(
        lower: String,
        boost: Map<String, Double>,
        bigramScore: ((String, String) -> Double)? = null,
    ): Pair<String, Double>? {
        if (lower.length < 4 || '\'' in lower) return null
        fun ok(w: String): Boolean {
            val f = byLower[w]?.second ?: return false
            return when {
                w.length == 1 -> w == "a" || w == "i"
                w.length <= 3 -> f >= 170
                else -> f >= 100
            }
        }
        var best: Pair<String, Double>? = null
        fun offer(l: String, r: String, penalty: Double) {
            if (!ok(l) || !ok(r)) return
            val pairSynergy = (bigramScore?.invoke(l, r) ?: 0.0).coerceIn(-1.0, 3.5)
            val s = logP(l) + logP(r) - SECOND_WORD - penalty + (boost[l] ?: 0.0) + pairSynergy
            val words = written(l) + " " + written(r)
            if (best == null || s > best!!.second) best = words to s
        }
        for (i in 1 until lower.length) {
            offer(lower.substring(0, i), lower.substring(i), SPLIT_COST)
            if (i < lower.length - 1 && lower[i] in "cvbnm")
                offer(lower.substring(0, i), lower.substring(i + 1), SPLIT_COST + 1.0)
        }
        return best
    }

    /**
     * Candidate words and how costly the slips are that turn them into what was typed:
     * one slip, plus two slips (only cheap ones for the second) for words of 3+ letters.
     */
    private fun corrections(w: String, touches: List<Touch?>): List<Pair<String, Double>> {
        val best = HashMap<String, Double>(w.length * 120)
        fun add(c: String, cost: Double) { if (cost < (best[c] ?: Double.MAX_VALUE)) best[c] = cost }
        val one = edits(w, touches, cheapOnly = false)
        for ((c, cost) in one) add(c, cost)
        if (w.length >= 3) {
            for ((c1, cost1) in one) {
                if (cost1 > 0.9) continue
                // Touch positions only line up for edits that keep the length.
                val t = if (c1.length == w.length) touches else emptyList()
                for ((c2, cost2) in edits(c1, t, cheapOnly = true)) add(c2, cost1 + cost2 + 0.3)
            }
        }
        return best.entries.map { it.key to it.value }
    }

    /**
     * Words one edit away from [w], with the edit's cost (lower = a more likely slip):
     * missed letter (typed "helo") 0.3 if it's a double letter, else 0.6; extra letter
     * 0.35 if doubled ("helllo"), 0.6 next to a neighbour key, else 0.9; swapped letters
     * 0.5; wrong key by [subCost]. [cheapOnly] keeps just the likely slips.
     */
    private fun edits(w: String, touches: List<Touch?> = emptyList(), cheapOnly: Boolean): List<Pair<String, Double>> {
        val out = ArrayList<Pair<String, Double>>(w.length * 60)
        val letters = "abcdefghijklmnopqrstuvwxyz'"
        for (i in w.indices) {
            // An extra letter typed: drop it.
            val extra = when {
                i > 0 && w[i] == w[i - 1] -> 0.35
                (i > 0 && w[i] in (NEIGHBOURS[w[i - 1]] ?: "")) || (i + 1 < w.length && w[i] in (NEIGHBOURS[w[i + 1]] ?: "")) -> 0.6
                else -> 0.9
            }
            if (!cheapOnly || extra <= 0.6) out += (w.removeRange(i, i + 1) to extra)
            if (i + 1 < w.length && w[i] != w[i + 1]) out += (w.substring(0, i) + w[i + 1] + w[i] + w.substring(i + 2) to 0.5)
            // A wrong key.
            val subs = if (cheapOnly) (NEIGHBOURS[w[i]] ?: "") else letters
            for (c in subs) if (c != w[i]) {
                out += (w.substring(0, i) + c + w.substring(i + 1) to subCost(w[i], c, touches.getOrNull(i)))
            }
        }
        // A missed letter: put it back.
        for (i in 0..w.length) {
            if (cheapOnly) {
                if (i > 0) out += (w.substring(0, i) + w[i - 1] + w.substring(i) to 0.3)  // double letter
                continue
            }
            for (c in letters) {
                val cost = when {
                    c == '\'' -> 0.2
                    (i > 0 && c == w[i - 1]) || (i < w.length && c == w[i]) -> 0.3
                    else -> 0.6
                }
                out += (w.substring(0, i) + c + w.substring(i) to cost)
            }
        }
        return out
    }

    /**
     * How unlikely it is that you meant [meant] when the keyboard got [typed]. With the
     * tap position we measure how far your finger was from [meant]'s key (smoothly: the
     * farther, the less likely); without it, neighbouring keys count as likely slips.
     */
    private fun subCost(typed: Char, meant: Char, touch: Touch?): Double {
        val a = keyPos(typed) ?: return 1.0
        val b = keyPos(meant) ?: return 1.0
        if (touch == null) return if (meant in (NEIGHBOURS[typed] ?: "")) 0.6 else 1.1
        val bias = touchBias[typed]
        val x = a.first + touch.dx - (bias?.dx ?: 0f)
        // Keys are taller than wide, so a vertical miss of one row counts a bit less.
        val y = (a.second + touch.dy - (bias?.dy ?: 0f)) * 0.85f
        val d = kotlin.math.hypot((x - b.first).toDouble(), (y - b.second * 0.85f).toDouble())
        return (0.15 + (d - 0.5).coerceAtLeast(0.0) * 0.9).coerceAtMost(1.3)
    }

    private fun lowerBound(key: String): Int {
        var lo = 0; var hi = sorted.size
        while (lo < hi) { val m = (lo + hi) ushr 1; if (sorted[m] < key) lo = m + 1 else hi = m }
        return lo
    }

    companion object {
        // Scoring constants (see the comment above suggest()); tuned with KeyboardLogicTest.
        /** The frequency column is (zipf - 1) x 40, and one zipf step is ln(10) = 2.3 nats. */
        private const val FREQ_PER_NAT = 40.0 / 2.302585
        /** Nats per unit of edit cost (cost 1.0 = about 1 in 90). */
        private const val COST = 4.5
        /** Per letter still to type in a completion. */
        private const val COMPLETION_COST = 0.12
        /** Your own words count as moderately common (zipf 4). */
        private const val USER_WORD_FREQ = 120
        /** Fix only to words at least this common (zipf 1.75), and up to this total edit cost. */
        private const val MIN_FIX_FREQ = 30
        private const val MAX_FIX_COST = 1.6
        /** Fixes costlier than this aren't learned (too unlike a slip). */
        private const val MAX_LEARN_COST = 2.0
        /** How much the word-sequence model's context counts (see NgramModel). */
        private const val LM_WEIGHT = 1.0
        /** Key resizing: taps this close to a key's centre (in key widths) always count. */
        private const val CENTRE = 0.3
        /** Key resizing: how far taps scatter (key widths), how much words count, and how
         *  much better the other letter must be. */
        private const val TAP_SIGMA = 0.35
        private const val TAP_PRIOR = 0.5
        private const val TAP_MARGIN = 1.5
        /** A real word you typed is kept unless a slip-away word is this much more likely. */
        private const val KEEP_BONUS = 1.0
        private const val REAL_WORD_MARGIN = 3.5
        /** Context-sensitive contractions (ill/I'll, were/we're, its/it's) need a smaller margin. */
        private const val AMBIGUOUS_CONTRACTION_MARGIN = 1.4
        /** Retroactive post-space fix weights & safety margin. */
        private const val RETRO_LM_WEIGHT = 1.25
        private const val RETRO_MARGIN = 2.6
        /** Splitting one typed word into two. */
        private const val SPLIT_COST = 2.5
        /** ln(10^8): converts the second word's frequency into a real probability. */
        private const val SECOND_WORD = 8 * 2.302585

        /** Contractions whose apostrophe-less form is almost never intended in everyday chat. */
        private val ALWAYS_CONTRACTIONS = mapOf(
            "im" to "I'm", "ive" to "I've",
            "cant" to "can't", "wont" to "won't", "dont" to "don't",
            "didnt" to "didn't", "doesnt" to "doesn't", "isnt" to "isn't",
            "arent" to "aren't", "wasnt" to "wasn't", "werent" to "weren't",
            "havent" to "haven't", "hasnt" to "hasn't", "hadnt" to "hadn't",
            "wouldnt" to "wouldn't", "couldnt" to "couldn't", "shouldnt" to "shouldn't",
            "youre" to "you're", "youve" to "you've", "youll" to "you'll",
            "theyre" to "they're", "theyve" to "they've", "theyll" to "they'll",
            "thats" to "that's", "whats" to "what's", "wheres" to "where's",
            "whos" to "who's", "heres" to "here's", "theres" to "there's",
            "weve" to "we've", "hes" to "he's", "shes" to "she's",
            "lets" to "let's",
        )

        /** Ambiguous real-word / contraction pairs resolved by sentence context. */
        private val AMBIGUOUS_CONTRACTIONS = mapOf(
            "ill" to "I'll", "id" to "I'd", "well" to "we'll", "were" to "we're",
            "hell" to "he'll", "its" to "it's", "wed" to "we'd", "shed" to "she'd",
            "shell" to "she'll",
        )

        /** Classic real-word typos/homophones eligible for retroactive post-space context fixes. */
        private val CONFUSION_PAIRS = mapOf(
            "form" to listOf("from"), "from" to listOf("form"),
            "to" to listOf("too"), "too" to listOf("to"),
            "there" to listOf("their", "they're"), "their" to listOf("there", "they're"),
            "your" to listOf("you're"), "you're" to listOf("your"),
            "then" to listOf("than"), "than" to listOf("then"),
            "of" to listOf("off"), "off" to listOf("of"),
            "an" to listOf("and"), "and" to listOf("an"),
            "in" to listOf("is"), "is" to listOf("in"),
            "on" to listOf("in"), "if" to listOf("of", "it"),
            "its" to listOf("it's"), "it's" to listOf("its"),
            "were" to listOf("we're"), "well" to listOf("we'll"),
            "ill" to listOf("I'll"), "id" to listOf("I'd"),
        )

        /** Common accidental space splits between two valid short words. */
        private val COMPOUND_MERGES = mapOf(
            "to gether" to "together",
            "be cause" to "because",
            "some thing" to "something",
            "some one" to "someone",
            "some body" to "somebody",
            "some where" to "somewhere",
            "any thing" to "anything",
            "any one" to "anyone",
            "any body" to "anybody",
            "any way" to "anyway",
            "any where" to "anywhere",
            "every thing" to "everything",
            "every one" to "everyone",
            "every body" to "everybody",
            "every where" to "everywhere",
            "no thing" to "nothing",
            "no body" to "nobody",
            "no where" to "nowhere",
            "with out" to "without",
            "to morrow" to "tomorrow",
            "to night" to "tonight",
            "to day" to "today",
            "al ready" to "already",
            "al ways" to "always",
            "al most" to "almost",
            "how ever" to "however",
            "what ever" to "whatever",
            "when ever" to "whenever",
            "where ever" to "wherever",
            "in stead" to "instead",
            "be fore" to "before",
            "be tween" to "between",
            "be hind" to "behind",
            "under stand" to "understand",
            "week end" to "weekend",
            "birth day" to "birthday",
        )

        /** Centre of each letter key on the QWERTY grid, in key widths / rows. */
        private val KEY_POS: Map<Char, Pair<Float, Float>> = buildMap {
            "qwertyuiop".forEachIndexed { i, c -> put(c, i + 0.5f to 0f) }
            "asdfghjkl".forEachIndexed { i, c -> put(c, i + 1.0f to 1f) }
            "zxcvbnm".forEachIndexed { i, c -> put(c, i + 2.0f to 2f) }
            // The number row, so a digit hit by mistake mid-word ("h5llo") can be fixed.
            "1234567890".forEachIndexed { i, c -> put(c, i + 0.5f to -1f) }
        }

        /** Keys next to each other on QWERTY. */
        private val NEIGHBOURS = mapOf(
            'q' to "wa", 'w' to "qeas", 'e' to "wrsd", 'r' to "etdf", 't' to "ryfg", 'y' to "tugh",
            'u' to "yihj", 'i' to "uojk", 'o' to "ipkl", 'p' to "ol", 'a' to "qwsz", 's' to "awedxz",
            'd' to "serfcx", 'f' to "drtgvc", 'g' to "ftyhbv", 'h' to "gyujnb", 'j' to "huikmn",
            'k' to "jiolm", 'l' to "kop", 'z' to "asx", 'x' to "zsdc", 'c' to "xdfv", 'v' to "cfgb",
            'b' to "vghn", 'n' to "bhjm", 'm' to "njk",
            // Digits sit just above the top letter row.
            '1' to "qw", '2' to "qwe", '3' to "wer", '4' to "ert", '5' to "rty", '6' to "tyu",
            '7' to "yui", '8' to "uio", '9' to "iop", '0' to "op",
        )

        /** Keep a capital first letter (or all caps) the user typed. */
        fun matchCase(word: String, typed: String): String = when {
            typed.length > 1 && typed.all { !it.isLetter() || it.isUpperCase() } -> word.uppercase()
            typed.firstOrNull()?.isUpperCase() == true -> word.replaceFirstChar { it.uppercase() }
            else -> word
        }

        @Volatile private var loaded: EnglishDictionary? = null

        /** Loads once; call off the main thread. */
        fun get(context: Context): EnglishDictionary = loaded ?: synchronized(this) {
            loaded ?: load(context).also { loaded = it }
        }

        private fun load(context: Context): EnglishDictionary =
            context.assets.open("en_words.txt").bufferedReader().useLines { fromLines(it) }

        /** Builds a dictionary from "word<TAB>frequency" lines (also used by unit tests). */
        internal fun fromLines(lines: Sequence<String>): EnglishDictionary {
            val map = HashMap<String, Pair<String, Int>>(100_000)
            lines.forEach { line ->
                val t = line.indexOf('\t')
                if (t > 0) {
                    val w = line.substring(0, t)
                    val key = w.lowercase()
                    if (key !in map) map[key] = w to (line.substring(t + 1).toIntOrNull() ?: 0)
                }
            }
            Log.d("EnglishDictionary", "Loaded ${map.size} words")
            return EnglishDictionary(map, map.keys.sorted().toTypedArray())
        }
    }
}

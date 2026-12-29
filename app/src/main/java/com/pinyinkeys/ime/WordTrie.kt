package com.pinyinkeys.ime

/**
 * Compact flat-array Prefix Trie for fast spatial beam search and fuzzy prefix completion
 * (e.g. "tommor" -> "tomorrow", "becu" -> "because", "domerhinf" -> "something") without
 * allocating thousands of throwaway Strings or scanning all 79k dictionary entries linearly.
 *
 * Each node stores its maximum subtree word frequency so beam pruning and fuzzy completions
 * follow only high-value branches in <1.5 ms per keystroke.
 */
class WordTrie private constructor(
    private val childStart: IntArray,
    private val childCount: IntArray,
    private val edgeChar: CharArray,
    private val edgeTarget: IntArray,
    private val nodeWord: Array<String?>,
    private val nodeFreq: IntArray,
    private val maxSubFreq: IntArray,
) {
    /** One beam search match: [word], edit/spatial [cost], and [missing] suffix chars (0 = whole word). */
    data class Match(val word: String, val cost: Double, val missing: Int)

    /**
     * Runs a spatial beam search over [typed] (lowercase) with optional per-tap [touches].
     * Returns both whole-word corrections ([Match.missing] == 0) and fuzzy prefix completions
     * ([Match.missing] > 0, when [includeCompletions] is true).
     */
    fun search(
        typed: String,
        touches: List<Touch?>,
        subCost: (typed: Char, meant: Char, touch: Touch?) -> Double,
        isNeighbour: (Char, Char) -> Boolean,
        maxCost: Double = 2.0,
        beamWidth: Int = 56,
        includeCompletions: Boolean = true,
    ): List<Match> {
        val len = typed.length
        if (len == 0) return emptyList()

        // Beam state: trie node + accumulated edit/spatial cost.
        // We keep only the best cost per node at each step.
        var cur = HashMap<Int, Double>(64)
        cur[0] = 0.0

        // Expand one skipped/missed letter at the start of the word (rare but valid).
        var i = 0
        while (i < len) {
            val ch = typed[i]
            val touch = touches.getOrNull(i)
            val prevCh = if (i > 0) typed[i - 1] else '\u0000'
            val nextCh = if (i + 1 < len) typed[i + 1] else '\u0000'
            val next = HashMap<Int, Double>(beamWidth * 4)
            fun push(node: Int, cost: Double) {
                if (cost <= maxCost && cost < (next[node] ?: Double.MAX_VALUE)) next[node] = cost
            }

            // Adjacent transposition lookahead (e.g. "teh" -> "the", "becuase" -> "because"):
            // Track nodes that consume both typed[i] and typed[i+1] in swapped order into `swapNext`.
            val swapReady = i + 1 < len && ch != nextCh
            val swapMap = if (swapReady) HashMap<Int, Double>(32) else null

            for ((node, baseCost) in cur) {
                // Match original noisy-channel calibration: each additional edit beyond the first
                // carries a +0.3 surcharge so two-letter deletions ("alot"->"at", "jilt"->"it")
                // don't undercut real words or two-word splits ("a lot").
                val multi = if (baseCost > 0.0) 0.3 else 0.0

                // 1. Extra typed letter (skip typed[i], stay at `node`).
                val extraCost = when {
                    i > 0 && ch == prevCh -> 0.35
                    (i > 0 && isNeighbour(ch, prevCh)) || (i + 1 < len && isNeighbour(ch, nextCh)) -> 0.6
                    else -> 0.9
                }
                push(node, baseCost + multi + extraCost)

                // 2. Walk outgoing Trie edges from `node`.
                val start = childStart[node]
                val end = start + childCount[node]
                for (e in start until end) {
                    val ec = edgeChar[e]
                    val target = edgeTarget[e]
                    if (ec == ch) {
                        // Exact match.
                        push(target, baseCost)
                    } else if (ec == '\'') {
                        // Missing apostrophe: traverse '\'' for almost free, then match `ch` from `target`.
                        val apCost = baseCost + 0.15
                        if (apCost <= maxCost) {
                            val afterAp = findChild(target, ch)
                            if (afterAp >= 0) push(afterAp, apCost)
                        }
                    } else {
                        // Substitution (weighted by real finger proximity).
                        val sc = subCost(ch, ec, touch)
                        if (baseCost + multi + sc <= maxCost) push(target, baseCost + multi + sc)

                        // Missed letter before `ch`: consume edge `ec` as a missed letter, then match `ch`.
                        val missCost = if (ec == ch || ec == prevCh) 0.3 else 0.6
                        if (baseCost + multi + missCost <= maxCost) {
                            val afterMiss = findChild(target, ch)
                            if (afterMiss >= 0) push(afterMiss, baseCost + multi + missCost)
                        }
                    }

                    // Adjacent transposition: match `nextCh` on first edge, then `ch` on second edge.
                    if (swapMap != null && ec == nextCh && baseCost + multi + 0.5 <= maxCost) {
                        val afterSwap = findChild(target, ch)
                        if (afterSwap >= 0) {
                            val c = baseCost + multi + 0.5
                            if (c < (swapMap[afterSwap] ?: Double.MAX_VALUE)) swapMap[afterSwap] = c
                        }
                    }
                }
            }

            // If we have transposition hits, carry them forward to step i+2 via a tiny side-beam.
            if (swapMap != null && swapMap.isNotEmpty()) {
                transpositions.getOrPut(i + 2) { HashMap() }.let { dst ->
                    for ((n, c) in swapMap) if (c < (dst[n] ?: Double.MAX_VALUE)) dst[n] = c
                }
            }

            // Merge any transpositions that landed on step i+1.
            transpositions.remove(i + 1)?.let { arrived ->
                for ((n, c) in arrived) push(n, c)
            }

            // Prune to top `beamWidth` nodes, balancing low edit cost with high subtree frequency.
            cur = if (next.size <= beamWidth) next else {
                val pruned = HashMap<Int, Double>(beamWidth * 2)
                next.entries
                    .sortedBy { (n, c) -> c * 4.5 - maxSubFreq[n] / 17.37 }
                    .take(beamWidth)
                    .forEach { (n, c) -> pruned[n] = c }
                pruned
            }
            i++
        }
        transpositions.clear()

        // Collect whole-word matches (including 1 trailing missed letter, e.g. "helo" -> "hello" / "help")
        // plus fuzzy prefix completions from surviving high-value nodes!
        val results = HashMap<String, Match>(beamWidth * 2)
        fun offer(w: String, cost: Double, missing: Int) {
            val prev = results[w]
            if (prev == null || cost + missing * 0.12 < prev.cost + prev.missing * 0.12) {
                results[w] = Match(w, cost, missing)
            }
        }

        for ((node, cost) in cur) {
            nodeWord[node]?.let { w -> offer(w, cost, 0) }
            // Check 1 trailing missed letter or trailing apostrophe completion.
            val start = childStart[node]
            val end = start + childCount[node]
            for (e in start until end) {
                val t = edgeTarget[e]
                val ec = edgeChar[e]
                val missCost = cost + if (ec == typed.last()) 0.3 else 0.6
                if (missCost <= maxCost) {
                    nodeWord[t]?.let { w -> offer(w, missCost, 0) }
                }
            }
            // Fuzzy prefix completions: for typed prefixes of >= 3 chars, surface top completions
            // under this fuzzy-matched Trie node ("tommor" -> "tomorrow", "becu" -> "because").
            if (includeCompletions && len >= 3 && cost <= 1.25) {
                collectTopCompletions(node, cost, maxExtraChars = 7, limit = 3, offer = ::offer)
            }
        }
        return results.values.toList()
    }

    // Per-call scratch map (thread-local so concurrent suggest/autocorrect calls are thread-safe).
    private val transpositionsLocal = ThreadLocal.withInitial { HashMap<Int, HashMap<Int, Double>>() }
    private val transpositions: HashMap<Int, HashMap<Int, Double>> get() = transpositionsLocal.get()!!

    private fun findChild(node: Int, ch: Char): Int {
        var lo = childStart[node]
        var hi = lo + childCount[node] - 1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            val c = edgeChar[mid]
            when {
                c < ch -> lo = mid + 1
                c > ch -> hi = mid - 1
                else -> return edgeTarget[mid]
            }
        }
        return -1
    }

    /** Greedily expands the highest-`maxSubFreq` children to find top completions in O(depth). */
    private fun collectTopCompletions(
        rootNode: Int,
        baseCost: Double,
        maxExtraChars: Int,
        limit: Int,
        offer: (String, Double, Int) -> Unit,
    ) {
        data class Step(val node: Int, val depth: Int)
        val pq = java.util.PriorityQueue<Step>(compareByDescending { maxSubFreq[it.node] })
        val start = childStart[rootNode]
        val end = start + childCount[rootNode]
        for (e in start until end) pq.add(Step(edgeTarget[e], 1))

        var found = 0
        var expanded = 0
        while (pq.isNotEmpty() && found < limit && expanded < 40) {
            val s = pq.poll()!!
            expanded++
            val w = nodeWord[s.node]
            if (w != null && nodeFreq[s.node] >= 30) {
                offer(w, baseCost, s.depth)
                found++
            }
            if (s.depth < maxExtraChars) {
                val cs = childStart[s.node]
                val ce = cs + childCount[s.node]
                for (e in cs until ce) pq.add(Step(edgeTarget[e], s.depth + 1))
            }
        }
    }

    companion object {
        private class BuildNode {
            var children: MutableMap<Char, BuildNode>? = null
            var word: String? = null
            var freq: Int = 0
            var maxSubFreq: Int = 0
            var id: Int = 0
        }

        /** Builds a compact flat-array Trie from lowercase -> (_, freq) entries in ~30–40 ms. */
        fun build(words: Map<String, Pair<String, Int>>): WordTrie {
            val root = BuildNode()
            var nodeCount = 1
            for ((lower, entry) in words) {
                if (lower.isEmpty() || lower.length > 28) continue
                val freq = entry.second
                var cur = root
                if (freq > cur.maxSubFreq) cur.maxSubFreq = freq
                for (ch in lower) {
                    val map = cur.children ?: HashMap<Char, BuildNode>(4).also { cur.children = it }
                    val next = map[ch] ?: BuildNode().also { map[ch] = it; nodeCount++ }
                    cur = next
                    if (freq > cur.maxSubFreq) cur.maxSubFreq = freq
                }
                cur.word = lower
                cur.freq = freq
            }

            // BFS flatten into cache-friendly primitive arrays with sorted edges per node.
            val queue = ArrayList<BuildNode>(nodeCount)
            root.id = 0
            queue.add(root)
            var edgeTotal = 0
            var qIdx = 0
            while (qIdx < queue.size) {
                val n = queue[qIdx++]
                val kids = n.children ?: continue
                val sortedKeys = kids.keys.sorted()
                edgeTotal += sortedKeys.size
                for (k in sortedKeys) {
                    val child = kids[k]!!
                    child.id = queue.size
                    queue.add(child)
                }
            }

            val childStart = IntArray(nodeCount)
            val childCount = IntArray(nodeCount)
            val edgeChar = CharArray(edgeTotal)
            val edgeTarget = IntArray(edgeTotal)
            val nodeWord = arrayOfNulls<String>(nodeCount)
            val nodeFreq = IntArray(nodeCount)
            val maxSubFreq = IntArray(nodeCount)

            var ePos = 0
            for (n in queue) {
                val id = n.id
                nodeWord[id] = n.word
                nodeFreq[id] = n.freq
                maxSubFreq[id] = n.maxSubFreq
                val kids = n.children
                if (kids != null) {
                    val sortedKeys = kids.keys.sorted()
                    childStart[id] = ePos
                    childCount[id] = sortedKeys.size
                    for (k in sortedKeys) {
                        edgeChar[ePos] = k
                        edgeTarget[ePos] = kids[k]!!.id
                        ePos++
                    }
                }
            }
            return WordTrie(childStart, childCount, edgeChar, edgeTarget, nodeWord, nodeFreq, maxSubFreq)
        }
    }
}

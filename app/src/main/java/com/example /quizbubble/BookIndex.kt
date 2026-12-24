package com.example.quizbubble

import android.content.Context
import java.io.File
import kotlin.math.ln

/** Offline keyword search over the .txt books stored in the app's private folder. */
object BookIndex {
    private class IntList {
        var a = IntArray(4)
        var n = 0
        fun add(v: Int) {
            if (n == a.size) a = a.copyOf(n * 2)
            a[n++] = v
        }
    }

    private val STOP = setOf(
        "the", "and", "for", "are", "but", "not", "you", "all", "can", "was", "were", "his",
        "her", "she", "him", "has", "had", "have", "that", "this", "with", "from", "they",
        "what", "which", "who", "whom", "when", "where", "why", "how", "does", "did", "will",
        "would", "their", "there", "than", "then", "into", "out", "its", "our", "your"
    )

    private var chunks: List<String> = emptyList()
    private var postings: HashMap<String, IntList> = HashMap()
    private var ready = false

    private fun dir(ctx: Context) = File(ctx.filesDir, "books").apply { mkdirs() }

    fun bookCount(ctx: Context): Int = dir(ctx).listFiles()?.size ?: 0

    fun clear(ctx: Context) {
        dir(ctx).listFiles()?.forEach { it.delete() }
        synchronized(this) { ready = false; chunks = emptyList(); postings = HashMap() }
    }

    fun isReady(): Boolean = ready

    fun invalidate() = synchronized(this) { ready = false }

    private fun stem(w: String): String = when {
        w.length > 5 && w.endsWith("ing") -> w.dropLast(3)
        w.length > 4 && w.endsWith("ed") -> w.dropLast(2)
        w.length > 4 && w.endsWith("es") -> w.dropLast(2)
        w.length > 3 && w.endsWith("s") && !w.endsWith("ss") -> w.dropLast(1)
        else -> w
    }

    private fun tokens(s: String): Set<String> =
        Regex("[a-z0-9']+").findAll(s.lowercase()).map { stem(it.value.trim('\'')) }
            .filter { it.length > 2 && it !in STOP }.toSet()

    @Synchronized
    fun load(ctx: Context) {
        if (ready) return
        val list = ArrayList<String>()
        dir(ctx).listFiles()?.sortedBy { it.name }?.forEach { f ->
            val buf = StringBuilder()
            var last = ""
            f.forEachLine { raw ->
                val line = raw.trim()
                if (line.isEmpty()) return@forEachLine
                buf.append(line).append('\n')
                last = line
                if (buf.length > 700) {
                    list.add(buf.toString())
                    buf.setLength(0)
                    buf.append(last).append('\n') // overlap one line
                }
            }
            if (buf.length > 0) list.add(buf.toString())
        }
        val post = HashMap<String, IntList>()
        for ((i, c) in list.withIndex()) {
            for (t in tokens(c)) post.getOrPut(t) { IntList() }.add(i)
        }
        chunks = list
        postings = post
        ready = true
    }

    /** Best passages with their scores. */
    private fun searchScored(ctx: Context, query: String, k: Int): List<Pair<String, Float>> {
        load(ctx)
        val n = chunks.size
        if (n == 0) return emptyList()
        val score = FloatArray(n)
        for (t in tokens(query)) {
            val p = postings[t] ?: continue
            if (p.n > n * 0.3) continue // too common to help
            val idf = ln(1.0 + n.toDouble() / p.n).toFloat()
            for (j in 0 until p.n) score[p.a[j]] += idf
        }
        return score.indices.filter { score[it] > 0f }
            .sortedByDescending { score[it] }.take(k).map { chunks[it] to score[it] }
    }

    /** Returns the best matching passages for the screen text, or "" if no books. */
    fun search(ctx: Context, query: String, k: Int = 6): String =
        searchScored(ctx, query, k).joinToString("\n---\n") { it.first.trim() }

    private fun idf(token: String): Float {
        val n = chunks.size
        val c = postings[token]?.n ?: return 0f
        return ln(1.0 + n.toDouble() / c).toFloat()
    }

    /** Splits screen text into the question and its options (label -> text). */
    fun parse(screen: String): Pair<String, LinkedHashMap<String, String>> {
        val lines = screen.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val optRe = Regex("^\\(?([A-Da-d1-4])[.):\\-]\\s*(.+)$")
        val opts = LinkedHashMap<String, String>()
        val rest = ArrayList<String>()
        for (l in lines) {
            val m = optRe.find(l)
            if (m != null && l.length < 120) opts[m.groupValues[1].uppercase()] = m.groupValues[2]
            else rest.add(l)
        }
        if (opts.size < 2) { // fallback: last 4 short lines are the options
            val short = lines.filter { it.length <= 100 }.takeLast(4)
            if (short.size >= 2) {
                opts.clear()
                short.forEachIndexed { i, t -> opts[('A' + i).toString()] = t }
                rest.clear(); rest.addAll(lines.filter { it !in short })
            }
        }
        val question = rest.joinToString(" ").take(600)
        return question to opts
    }

    /** No-internet answer: scores each option against book passages found for question + option. */
    fun answerOffline(ctx: Context, screen: String, evidence: Boolean = true): String {
        load(ctx)
        if (chunks.isEmpty()) return "Import a book first."
        val (question, opts) = parse(screen)
        val qTok = tokens(question)
        if (opts.size < 2) {
            val top = searchScored(ctx, question, 1)
            return if (top.isEmpty()) "Not found in books." else "Best passage:\n" + top[0].first.trim().take(220)
        }
        val negated = Regex("\\b(not|except|never|incorrect|false)\\b").containsMatchIn(question.lowercase())
        val scores = LinkedHashMap<String, Float>()
        val proof = HashMap<String, String>()
        for ((label, text) in opts) {
            val all = tokens(text)
            val oTok = (all - qTok).ifEmpty { all }
            val phrase = text.lowercase().trim()
            var best = 0f
            var bestChunk = ""
            for ((chunk, _) in searchScored(ctx, "$question $text", 3)) {
                val ct = tokens(chunk)
                var sc = 0f
                for (t in qTok) if (t in ct) sc += idf(t)
                for (t in oTok) if (t in ct) sc += 2f * idf(t)
                if (phrase.length > 2 && chunk.lowercase().contains(phrase)) sc += 3f
                if (sc > best) { best = sc; bestChunk = chunk }
            }
            scores[label] = best
            proof[label] = bestChunk
        }
        val ranked = scores.entries.sortedByDescending { it.value }
        if (ranked[0].value <= 0f) return "Not found in books."
        val pick = if (negated) ranked.last() else ranked[0]
        val sure = ranked.size > 1 && ranked[0].value >= 1.4f * ranked[1].value
        val tag = if (negated) "NOT-question" else if (sure) "sure" else "unsure"
        var out = "${pick.key}. ${opts[pick.key]}\n(offline, $tag)"
        if (evidence) {
            val pt = tokens(opts[pick.key].orEmpty())
            val line = proof[pick.key].orEmpty().lines()
                .maxByOrNull { l -> tokens(l).count { it in pt } }?.trim().orEmpty()
            if (line.isNotEmpty()) out += "\nBook: " + line.take(140)
        }
        return out
    }
}

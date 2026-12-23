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

    fun invalidate() = synchronized(this) { ready = false }

    private fun tokens(s: String): Set<String> =
        Regex("[a-z0-9']+").findAll(s.lowercase()).map { it.value.trim('\'') }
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

    /** Returns the best matching passages for the screen text, or "" if no books. */
    fun search(ctx: Context, query: String, k: Int = 6): String {
        load(ctx)
        val n = chunks.size
        if (n == 0) return ""
        val score = FloatArray(n)
        for (t in tokens(query)) {
            val p = postings[t] ?: continue
            if (p.n > n * 0.3) continue // too common to help
            val idf = ln(1.0 + n.toDouble() / p.n).toFloat()
            for (j in 0 until p.n) score[p.a[j]] += idf
        }
        val top = score.indices.filter { score[it] > 0f }
            .sortedByDescending { score[it] }.take(k)
        return top.joinToString("\n---\n") { chunks[it].trim() }
    }
}

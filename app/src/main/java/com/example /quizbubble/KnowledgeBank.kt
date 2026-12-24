package com.example.quizbubble

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Small local memory of confirmed quiz answers. Matches by question words, not option letters. */
object KnowledgeBank {
    private fun file(ctx: Context) = File(ctx.filesDir, "bank.json")

    private fun toks(s: String): Set<String> =
        Regex("[a-z0-9]+").findAll(s.lowercase()).map { it.value }.toSet()

    private fun norm(s: String) = s.lowercase().replace(Regex("\\s+"), " ").trim()

    private fun readAll(ctx: Context): JSONArray =
        try { JSONArray(file(ctx).readText()) } catch (e: Exception) { JSONArray() }

    fun count(ctx: Context): Int = readAll(ctx).length()

    fun clear(ctx: Context) { file(ctx).delete() }

    @Synchronized
    fun save(ctx: Context, question: String, answerText: String) {
        val t = toks(question)
        if (t.isEmpty()) return
        val key = t.sorted().joinToString(" ")
        val arr = readAll(ctx)
        var found = false
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            if (o.getString("q") == key) { o.put("a", norm(answerText)); found = true }
        }
        if (!found) arr.put(JSONObject().put("q", key).put("a", norm(answerText)))
        file(ctx).writeText(arr.toString())
    }

    /** Returns the option label (A/B/...) whose text matches a saved answer for a similar question. */
    @Synchronized
    fun lookup(ctx: Context, question: String, opts: Map<String, String>): String? {
        val qs = toks(question)
        if (qs.isEmpty() || opts.isEmpty()) return null
        val arr = readAll(ctx)
        var bestSim = 0.7
        var bestLabel: String? = null
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val es = o.getString("q").split(" ").toSet()
            val sim = qs.intersect(es).size.toDouble() / qs.union(es).size
            if (sim < bestSim) continue
            val a = o.getString("a")
            val label = opts.entries.firstOrNull { norm(it.value) == a }?.key ?: continue
            bestSim = sim
            bestLabel = label
        }
        return bestLabel
    }
}

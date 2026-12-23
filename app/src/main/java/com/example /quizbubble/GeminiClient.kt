package com.example.quizbubble

import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

object GeminiClient {
    // If you get a 404 or 429, change only this line to another free model.
    private const val MODEL = "gemini-3.5-flash-lite"

    private const val BOOK_PROMPT =
        "You answer quiz questions about a novel using ONLY the BOOK EXCERPTS given. " +
        "Read the quiz question and options from the SCREEN TEXT. " +
        "Reply ONLY with the correct option letter/number and the short answer in under 10 words. " +
        "If the excerpts do not contain the answer, reply 'Not in books' and then your best guess after a '?'."

    private const val PLAIN_PROMPT =
        "Read the quiz question and options from this screen text. " +
        "Reply ONLY with the correct option letter/number and the short answer in under 10 words."

    private val http = OkHttpClient.Builder().callTimeout(15, TimeUnit.SECONDS).build()

    /** onResult runs on a background thread. */
    fun ask(apiKey: String, screenText: String, excerpts: String, onResult: (String) -> Unit) {
        val system = if (excerpts.isEmpty()) PLAIN_PROMPT else BOOK_PROMPT
        val user = if (excerpts.isEmpty()) screenText
            else "BOOK EXCERPTS:\n$excerpts\n\nSCREEN TEXT:\n$screenText"
        val body = JSONObject()
            .put("system_instruction", JSONObject()
                .put("parts", JSONArray().put(JSONObject().put("text", system))))
            .put("contents", JSONArray().put(JSONObject()
                .put("role", "user")
                .put("parts", JSONArray().put(JSONObject().put("text", user)))))
            .put("generationConfig", JSONObject()
                .put("temperature", 0)
                .put("maxOutputTokens", 512))
        val request = Request.Builder()
            .url("https://generativelanguage.googleapis.com/v1beta/models/$MODEL:generateContent")
            .header("x-goog-api-key", apiKey)
            .post(body.toString().toRequestBody("application/json".toMediaType()))
            .build()

        http.newCall(request).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) =
                onResult("Network error: ${e.message}")

            override fun onResponse(call: Call, response: Response) {
                val result = try {
                    response.use {
                        val text = it.body?.string().orEmpty()
                        when {
                            it.code == 429 -> "Free limit reached. Wait a minute and tap again."
                            !it.isSuccessful -> "API error ${it.code}: ${text.take(150)}"
                            else -> {
                                val parts = JSONObject(text).getJSONArray("candidates")
                                    .getJSONObject(0).getJSONObject("content")
                                    .getJSONArray("parts")
                                val sb = StringBuilder()
                                for (i in 0 until parts.length()) {
                                    sb.append(parts.getJSONObject(i).optString("text"))
                                }
                                sb.toString().trim().ifEmpty { "No answer. Tap again." }
                            }
                        }
                    }
                } catch (e: Exception) {
                    "Error: ${e.message}"
                }
                onResult(result)
            }
        })
    }
}

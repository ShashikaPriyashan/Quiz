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

object GroqClient {
    private const val MODEL = "openai/gpt-oss-20b"
    private const val PROMPT = "Read the quiz question and options from this screen text. " +
        "Reply ONLY with the correct option letter/number and the short answer in under 10 words."

    private val http = OkHttpClient.Builder().callTimeout(8, TimeUnit.SECONDS).build()

    /** onResult runs on a background thread. */
    fun ask(apiKey: String, screenText: String, onResult: (String) -> Unit) {
        val messages = JSONArray()
            .put(JSONObject().put("role", "system").put("content", PROMPT))
            .put(JSONObject().put("role", "user").put("content", screenText))
        val body = JSONObject()
            .put("model", MODEL)
            .put("messages", messages)
            .put("temperature", 0)
            .put("reasoning_effort", "low")
            .put("include_reasoning", false)
            .put("max_completion_tokens", 512)
        val request = Request.Builder()
            .url("https://api.groq.com/openai/v1/chat/completions")
            .header("Authorization", "Bearer $apiKey")
            .post(body.toString().toRequestBody("application/json".toMediaType()))
            .build()

        http.newCall(request).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) =
                onResult("Network error: ${e.message}")

            override fun onResponse(call: Call, response: Response) {
                val result = try {
                    response.use {
                        val text = it.body?.string().orEmpty()
                        if (!it.isSuccessful) "API error ${it.code}: ${text.take(150)}"
                        else JSONObject(text).getJSONArray("choices").getJSONObject(0)
                            .getJSONObject("message").optString("content").trim()
                            .ifEmpty { "No answer. Tap again." }
                    }
                } catch (e: Exception) {
                    "Error: ${e.message}"
                }
                onResult(result)
            }
        })
    }
}

package com.example.quizbubble

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.EditText
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import java.io.File

class MainActivity : Activity() {
    private val pickCode = 42
    private lateinit var stKey: TextView
    private lateinit var stAcc: TextView
    private lateinit var stBooks: TextView
    private lateinit var stBank: TextView
    private lateinit var key: EditText

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        val prefs = getSharedPreferences("quiz", MODE_PRIVATE)
        key = findViewById(R.id.apiKey)
        stKey = findViewById(R.id.stKey)
        stAcc = findViewById(R.id.stAcc)
        stBooks = findViewById(R.id.stBooks)
        stBank = findViewById(R.id.stBank)
        key.setText(prefs.getString("key", ""))

        val swAi = findViewById<Switch>(R.id.swAi)
        val swProof = findViewById<Switch>(R.id.swProof)
        swAi.isChecked = prefs.getBoolean("ai", true)
        swProof.isChecked = prefs.getBoolean("evidence", true)
        swAi.setOnCheckedChangeListener { _, on -> prefs.edit().putBoolean("ai", on).apply() }
        swProof.setOnCheckedChangeListener { _, on -> prefs.edit().putBoolean("evidence", on).apply() }

        findViewById<Button>(R.id.save).setOnClickListener {
            prefs.edit().putString("key", key.text.toString().trim()).apply()
            toast("Saved")
            updateStatus()
        }
        findViewById<Button>(R.id.importBook).setOnClickListener {
            val i = Intent(Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .setType("*/*")
                .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
            startActivityForResult(i, pickCode)
        }
        findViewById<Button>(R.id.clearBooks).setOnClickListener {
            BookIndex.clear(this)
            updateStatus()
        }
        findViewById<Button>(R.id.clearBank).setOnClickListener {
            KnowledgeBank.clear(this)
            updateStatus()
        }
        findViewById<Button>(R.id.accessibility).setOnClickListener {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }
        findViewById<Button>(R.id.start).setOnClickListener {
            prefs.edit().putBoolean("bubble", true).apply()
            val service = QuizService.instance
            if (service == null) toast("Now enable Quiz Bubble in Accessibility Settings")
            else service.showBubble()
        }
        findViewById<Button>(R.id.stop).setOnClickListener {
            prefs.edit().putBoolean("bubble", false).apply()
            QuizService.instance?.hideBubble()
        }
    }

    override fun onResume() {
        super.onResume()
        updateStatus()
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != pickCode || resultCode != RESULT_OK || data == null) return
        val uris = mutableListOf<Uri>()
        data.data?.let { uris.add(it) }
        data.clipData?.let { c -> for (i in 0 until c.itemCount) uris.add(c.getItemAt(i).uri) }
        stBooks.text = "⏳ Importing books…"
        Thread {
            val dir = File(filesDir, "books").apply { mkdirs() }
            for (u in uris) {
                try {
                    val name = "book_${System.currentTimeMillis()}_${u.hashCode()}.txt"
                    contentResolver.openInputStream(u)?.use { input ->
                        File(dir, name).outputStream().use { input.copyTo(it) }
                    }
                } catch (e: Exception) {
                    runOnUiThread { toast("Could not read a file: ${e.message}") }
                }
            }
            BookIndex.invalidate()
            BookIndex.load(this)
            runOnUiThread { updateStatus() }
        }.start()
    }

    private fun updateStatus() {
        val saved = getSharedPreferences("quiz", MODE_PRIVATE).getString("key", "").orEmpty()
        stKey.text = if (saved.isNotEmpty()) "✅ API key saved" else "⚪ No API key (offline mode)"
        stAcc.text = if (QuizService.instance != null) "✅ Accessibility service on" else "❌ Accessibility service off"
        val n = BookIndex.bookCount(this)
        stBank.text = "🧠 Knowledge bank: ${KnowledgeBank.count(this)} saved answers"
        stBooks.text = if (n > 0) "✅ Books loaded: $n" else "❌ No books imported"
    }

    private fun toast(message: String) =
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
}

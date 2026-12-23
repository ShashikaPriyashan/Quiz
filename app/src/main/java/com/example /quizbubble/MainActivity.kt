package com.example.quizbubble

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import java.io.File

class MainActivity : Activity() {
    private val pickCode = 42
    private lateinit var status: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        val prefs = getSharedPreferences("quiz", MODE_PRIVATE)
        val key = findViewById<EditText>(R.id.apiKey)
        status = findViewById(R.id.status)
        key.setText(prefs.getString("key", ""))
        updateStatus()

        findViewById<Button>(R.id.save).setOnClickListener {
            prefs.edit().putString("key", key.text.toString().trim()).apply()
            toast("Saved")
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

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != pickCode || resultCode != RESULT_OK || data == null) return
        val uris = mutableListOf<android.net.Uri>()
        data.data?.let { uris.add(it) }
        data.clipData?.let { c -> for (i in 0 until c.itemCount) uris.add(c.getItemAt(i).uri) }
        status.text = "Importing…"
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
        status.text = "Books loaded: ${BookIndex.bookCount(this)} (.txt only)"
    }

    private fun toast(message: String) =
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
}

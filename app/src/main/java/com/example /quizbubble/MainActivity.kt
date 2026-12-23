package com.example.quizbubble

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.EditText
import android.widget.Toast

class MainActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        val prefs = getSharedPreferences("quiz", MODE_PRIVATE)
        val key = findViewById<EditText>(R.id.apiKey)
        key.setText(prefs.getString("key", ""))

        findViewById<Button>(R.id.save).setOnClickListener {
            prefs.edit().putString("key", key.text.toString().trim()).apply()
            toast("Saved")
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

    private fun toast(message: String) =
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
}

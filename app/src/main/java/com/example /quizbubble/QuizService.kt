package com.example.quizbubble

import android.accessibilityservice.AccessibilityService
import android.annotation.SuppressLint
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import kotlin.math.abs

class QuizService : AccessibilityService() {
    companion object {
        var instance: QuizService? = null
    }

    private val main = Handler(Looper.getMainLooper())
    private val windowManager by lazy { getSystemService(WINDOW_SERVICE) as WindowManager }
    private var bubble: View? = null
    private var card: View? = null
    private var cardText: TextView? = null
    private var curOpts: Map<String, String> = emptyMap()
    private var curQ: String = ""
    private var requestId = 0

    override fun onServiceConnected() {
        instance = this
        Thread { BookIndex.load(this@QuizService) }.start()
        if (getSharedPreferences("quiz", MODE_PRIVATE).getBoolean("bubble", false)) showBubble()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}

    override fun onDestroy() {
        hideBubble()
        instance = null
        super.onDestroy()
    }

    private fun params(x: Int, y: Int) = WindowManager.LayoutParams(
        WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
        PixelFormat.TRANSLUCENT
    ).apply {
        gravity = Gravity.TOP or Gravity.START
        this.x = x
        this.y = y
    }

    @SuppressLint("ClickableViewAccessibility", "InflateParams")
    fun showBubble() {
        if (bubble != null) return
        val view = LayoutInflater.from(this).inflate(R.layout.bubble, null)
        // Explicit size: a root layout's XML size is ignored without a parent.
        val size = (52 * resources.displayMetrics.density).toInt()
        val lp = params(0, 300).apply { width = size; height = size }
        val slop = ViewConfiguration.get(this).scaledTouchSlop
        var downX = 0f
        var downY = 0f
        var startX = 0
        var startY = 0
        var dragged = false
        view.setOnTouchListener { v, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.rawX; downY = e.rawY
                    startX = lp.x; startY = lp.y
                    dragged = false
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - downX
                    val dy = e.rawY - downY
                    if (abs(dx) > slop || abs(dy) > slop) dragged = true
                    if (dragged) {
                        lp.x = startX + dx.toInt()
                        lp.y = startY + dy.toInt()
                        windowManager.updateViewLayout(v, lp)
                    }
                }
                MotionEvent.ACTION_UP -> if (!dragged) answer(lp.x, lp.y + size)
            }
            true
        }
        windowManager.addView(view, lp)
        bubble = view
    }

    fun hideBubble() {
        hideCard()
        bubble?.let { windowManager.removeView(it) }
        bubble = null
    }

    private fun hideCard() {
        requestId++ // ignore any reply still in flight
        card?.let { windowManager.removeView(it) }
        card = null
        cardText = null
    }

    private fun answer(x: Int, y: Int) {
        hideCard()
        val prefs = getSharedPreferences("quiz", MODE_PRIVATE)
        val key = prefs.getString("key", "").orEmpty()
        val useAi = key.isNotEmpty() && prefs.getBoolean("ai", true)
        val ev = prefs.getBoolean("evidence", true)
        val text = readScreen()
        if (text.isEmpty()) return toast("No readable text on this screen")

        showCard("Thinking…", x, y)
        val id = requestId
        Thread {
            val ctx = this@QuizService
            fun show(t: String) = main.post { if (id == requestId) cardText?.text = t }
            val (q, opts) = BookIndex.parse(text)
            curQ = q
            curOpts = opts
            val hit = KnowledgeBank.lookup(ctx, q, opts)
            if (hit != null) {
                show("$hit. ${opts[hit]}\n(from your bank ✅)")
                return@Thread
            }
            if (!BookIndex.isReady() && BookIndex.bookCount(ctx) > 0) show("Loading books (first time only)…")
            if (!useAi) {
                show(BookIndex.answerOffline(ctx, text, ev))
            } else {
                // 1) instant answer from the books, 2) replace it when Gemini answers
                val quick = BookIndex.answerOffline(ctx, text, ev)
                show("$quick\n(quick guess, checking AI…)")
                val excerpts = BookIndex.search(ctx, text)
                GeminiClient.ask(key, text, excerpts) { result ->
                    val failed = listOf("API error", "Network error", "Free limit", "Error:")
                        .any { result.startsWith(it) }
                    show(if (failed) "$quick\n(AI failed, books only)" else result)
                }
            }
        }.start()
    }

    @SuppressLint("InflateParams")
    private fun showCard(message: String, x: Int, y: Int) {
        val view = LayoutInflater.from(this).inflate(R.layout.answer_card, null)
        val answerView = view.findViewById<TextView>(R.id.answerText)
        val actions = view.findViewById<LinearLayout>(R.id.actions)
        answerView.text = message
        view.findViewById<View>(R.id.btnClose).setOnClickListener { hideCard() }
        view.findViewById<View>(R.id.btnSave).setOnClickListener {
            val letter = Regex("^\\(?([A-Da-d1-4])\\b").find(answerView.text.toString())
                ?.groupValues?.get(1)?.uppercase()
            val ans = curOpts[letter]
            if (ans != null) {
                KnowledgeBank.save(this, curQ, ans)
                answerView.text = "Saved to bank ✅\n$letter. $ans"
                actions.visibility = View.GONE
            } else toast("Nothing to save")
        }
        view.findViewById<View>(R.id.btnFix).setOnClickListener {
            actions.removeAllViews()
            for ((label, ans) in curOpts) {
                val b = Button(this)
                b.text = label
                b.setOnClickListener {
                    KnowledgeBank.save(this, curQ, ans)
                    answerView.text = "Saved to bank ✅\n$label. $ans"
                    actions.visibility = View.GONE
                }
                actions.addView(b)
            }
        }
        val lp = params(x, y).apply { width = (260 * resources.displayMetrics.density).toInt() }
        windowManager.addView(view, lp)
        card = view
        cardText = answerView
    }

    private fun readScreen(): String {
        val apps = windows.filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
        val root = (apps.firstOrNull { it.isActive } ?: apps.firstOrNull())?.root
            ?: rootInActiveWindow ?: return ""
        val lines = mutableListOf<String>()
        collect(root, lines)
        return lines.joinToString("\n").take(4000)
    }

    private fun collect(node: AccessibilityNodeInfo, out: MutableList<String>) {
        if (node.isVisibleToUser && !node.isPassword) {
            val value = (node.text ?: node.contentDescription)?.toString()?.trim()
            if (!value.isNullOrEmpty()) out.add(value)
        }
        for (i in 0 until node.childCount) node.getChild(i)?.let { collect(it, out) }
    }

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }
}

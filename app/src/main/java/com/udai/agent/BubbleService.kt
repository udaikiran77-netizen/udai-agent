package com.udai.agent

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Floating assistant (v2.0) — FoneClaw-style bubble + panel:
 *  - Collapsed: edge-docked pill showing the live step; drag to move,
 *    tap to expand, ✕ stops the task.
 *  - Expanded panel (bottom corner): live status, "Get screen" button,
 *    suggestion chips (Stop / Numbers / Open app), and — sabse khaas —
 *    pending APPROVAL ko yahin Confirm/Cancel kar sakte ho, app khole bina.
 */
class BubbleService : Service() {

    private var wm: WindowManager? = null
    private var root: LinearLayout? = null
    private var label: TextView? = null
    private var panel: LinearLayout? = null
    private var panelStatus: TextView? = null
    private var approvalBox: LinearLayout? = null
    private var approvalTitle: TextView? = null
    private var approvalFields: TextView? = null
    private var params: WindowManager.LayoutParams? = null
    private val handler = Handler(Looper.getMainLooper())
    private var lastText = ""
    private var lastApprovalId: Long = -1L
    private var panelOpen = false

    private val ticker = object : Runnable {
        override fun run() {
            val t = if (AgentLog.currentStep.isNotEmpty()) AgentLog.currentStep else "Agent taiyaar hai"
            if (t != lastText) {
                lastText = t
                label?.text = "🤖  $t"
                panelStatus?.text = t
            }
            refreshApprovalSection()
            handler.postDelayed(this, 600)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        startForegroundWithNotification()
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(this)) {
            addBubble()
        }
        handler.post(ticker)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    override fun onDestroy() {
        handler.removeCallbacks(ticker)
        root?.let {
            try { wm?.removeView(it) } catch (e: Exception) { }
        }
        root = null
        super.onDestroy()
    }

    private fun startForegroundWithNotification() {
        val channelId = "agent_bubble"
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            nm.createNotificationChannel(
                NotificationChannel(channelId, "Agent Bubble", NotificationManager.IMPORTANCE_LOW)
            )
        }
        val openIntent = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, channelId)
        } else {
            @Suppress("DEPRECATION") Notification.Builder(this)
        }
        val notif = builder
            .setContentTitle("Phone Agent kaam kar raha hai")
            .setContentText("Bubble screen par hai — tap karke panel kholo, approval bhi wahin milega")
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentIntent(openIntent)
            .build()
        startForeground(42, notif)
    }

    private fun refreshApprovalSection() {
        val req = ApprovalGate.pending.value
        val box = approvalBox ?: return
        if (req == null) {
            if (lastApprovalId != -1L) {
                lastApprovalId = -1L
                box.visibility = View.GONE
            }
            return
        }
        if (req.id != lastApprovalId) {
            lastApprovalId = req.id
            approvalTitle?.text = req.title
            approvalFields?.text = req.fields
                .take(3)
                .joinToString("\n") { "${it.first}: ${it.second}" }
            box.visibility = View.VISIBLE
            // Approval aate hi panel khud khul jaye taaki user turant decide kare.
            if (!panelOpen) togglePanel(true)
        }
    }

    private fun togglePanel(open: Boolean) {
        panelOpen = open
        panel?.visibility = if (open) View.VISIBLE else View.GONE
    }

    /** Floating bar se seedha voice command: app khulta hai aur mic turant ON. */
    private fun openAppWithMic() {
        val open = Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .putExtra("open_mic", true)
        startActivity(open)
    }

    private fun addBubble() {
        wm = getSystemService(WindowManager::class.java)
        val density = resources.displayMetrics.density
        fun dp(v: Int) = (v * density).toInt()

        val pillBg = GradientDrawable().apply {
            setColor(0xE61F1F1F.toInt())
            cornerRadius = dp(24).toFloat()
            setStroke(dp(1), 0xFF5F6368.toInt())
        }
        val panelBg = GradientDrawable().apply {
            setColor(0xF21F1F1F.toInt())
            cornerRadius = dp(20).toFloat()
            setStroke(dp(1), 0xFF5F6368.toInt())
        }
        val approvalBg = GradientDrawable().apply {
            setColor(0xFF3A2408.toInt())
            cornerRadius = dp(14).toFloat()
            setStroke(dp(1), 0xFFFD5602.toInt())
        }

        label = TextView(this).apply {
            text = "🤖  Agent taiyaar hai"
            setTextColor(Color.WHITE)
            textSize = 12.5f
            maxWidth = dp(230)
            setPadding(dp(14), dp(9), dp(8), dp(9))
            isSingleLine = false
            maxLines = 2
        }
        val micBtn = TextView(this).apply {
            text = "🎤"
            setTextColor(Color.WHITE)
            textSize = 15f
            setPadding(dp(4), dp(9), dp(4), dp(9))
            setOnClickListener { openAppWithMic() }
        }
        val stop = TextView(this).apply {
            text = "✕"
            setTextColor(0xFFFF8A80.toInt())
            textSize = 15f
            setPadding(dp(6), dp(9), dp(13), dp(9))
            setOnClickListener {
                StepExecutor.stopRequested = true
                AgentLog.step("Bubble se task roka gaya")
            }
        }
        val pillRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            background = pillBg
            addView(label)
            addView(micBtn)
            addView(stop)
        }

        // ---------- Expanded panel ----------
        panelStatus = TextView(this).apply {
            text = "Agent taiyaar hai"
            setTextColor(0xFFD7DEE5.toInt())
            textSize = 12.5f
            setPadding(0, dp(2), 0, dp(8))
            maxLines = 3
        }
        val panelTitle = TextView(this).apply {
            text = "Phone Agent"
            setTextColor(Color.WHITE)
            textSize = 14f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        }

        approvalTitle = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 13.5f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        }
        approvalFields = TextView(this).apply {
            setTextColor(0xFFFFD9C2.toInt())
            textSize = 12f
            setPadding(0, dp(3), 0, dp(8))
        }
        val approveBtn = Button(this).apply {
            text = "✓ Haan, karo"
            setOnClickListener { ApprovalGate.resolve(true) }
        }
        val rejectBtn = Button(this).apply {
            text = "✕ Nahi"
            setOnClickListener { ApprovalGate.resolve(false) }
        }
        val approvalButtons = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(approveBtn)
            addView(rejectBtn)
        }
        val approvalHeader = TextView(this).apply {
            text = "⏸  APPROVAL CHAHIYE"
            setTextColor(0xFFFD5602.toInt())
            textSize = 11f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setPadding(0, 0, 0, dp(4))
        }
        approvalBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = approvalBg
            setPadding(dp(12), dp(10), dp(12), dp(10))
            visibility = View.GONE
            addView(approvalHeader)
            addView(approvalTitle)
            addView(approvalFields)
            addView(approvalButtons)
        }

        fun chip(text: String, onClick: () -> Unit): TextView {
            val bg = GradientDrawable().apply {
                setColor(0xFF2A3138.toInt())
                cornerRadius = dp(16).toFloat()
                setStroke(dp(1), 0xFF5F6368.toInt())
            }
            return TextView(this).apply {
                this.text = text
                setTextColor(Color.WHITE)
                textSize = 12f
                background = bg
                setPadding(dp(11), dp(7), dp(11), dp(7))
                setOnClickListener { onClick() }
            }
        }
        val micRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(8), 0, 0)
            val micChip = chip("🎤 Bolkar command do") { openAppWithMic() }
            addView(micChip)
        }
        val chipRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(10), 0, 0)
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = dp(7) }
            addView(chip("📺 Screen padho") {
                val svc = AgentAccessibilityService.instance
                if (svc != null) {
                    val text = svc.screenText()
                    if (text.isBlank()) AgentLog.step("Screen par koi text nahi mila")
                    else AgentLog.step("Screen: " + text.replace("\n", " • ").take(220))
                } else {
                    AgentLog.step("Screen padhne ke liye Screen Control ON karo")
                }
            }, lp)
            addView(chip("🔢 Numbers") {
                val svc = AgentAccessibilityService.instance
                if (svc != null) {
                    NumberLabels.setEnabled(svc, !NumberLabels.isEnabled())
                } else {
                    AgentLog.step("Numbers ke liye Screen Control ON karo")
                }
            }, lp)
            addView(chip("⏹ Roko") {
                StepExecutor.stopRequested = true
                AgentLog.step("Panel se task roka gaya")
            }, lp)
        }
        val chipRow2 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(7), 0, 0)
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = dp(7) }
            addView(chip("📱 App kholo") {
                val open = Intent(this@BubbleService, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                startActivity(open)
            }, lp)
            addView(chip("Band karo") { togglePanel(false) }, lp)
        }

        panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = panelBg
            setPadding(dp(14), dp(12), dp(14), dp(12))
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(dp(292), LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(8)
            }
            addView(panelTitle)
            addView(panelStatus)
            addView(approvalBox)
            addView(micRow)
            addView(chipRow)
            addView(chipRow2)
        }

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.END
            addView(panel)
            addView(pillRow)
        }
        root = container

        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE
        }
        params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            x = dp(6)
            y = 0
        }

        var downX = 0f
        var downY = 0f
        var startX = 0
        var startY = 0
        var moved = false
        pillRow.setOnTouchListener { v, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX; downY = event.rawY
                    startX = params!!.x; startY = params!!.y
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - downX).toInt()
                    val dy = (event.rawY - downY).toInt()
                    if (Math.abs(dx) > 12 || Math.abs(dy) > 12) moved = true
                    params!!.x = startX - dx
                    params!!.y = startY + dy
                    try { wm?.updateViewLayout(container, params) } catch (e: Exception) { }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) togglePanel(!panelOpen)
                    true
                }
                else -> false
            }
        }

        try {
            wm?.addView(container, params)
        } catch (e: Exception) {
            root = null
        }
    }
}
